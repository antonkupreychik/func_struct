package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.model.entity.JpaRateChangeHistory;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Acceptance-тест для агрегации стоимости на уровнях TEM / CLS / STR
 * (ТЗ POST 3.4.2 / 3.4.3 / 3.4.4).
 *
 * <p>Прогоняет дерево сценариев через композицию всех калькуляторов:
 * <pre>
 *   RatePeriodResolver
 *       ↓
 *   PsnCostCalculator + PsnPositionCountCalculator
 *       ↓
 *   PsnRowBuilder  (строки ПФС, ТЗ 3.4.1)
 *       ↓
 *   плюс на каждом уровне аггрегации:
 *       directPsns.multiplyCostBy(util).plus(children)
 *       ↓
 *   AggregateRowBuilder (строки TEM/CLS, ТЗ 3.4.2/3)
 * </pre>
 *
 * <p>Эмулирует поведение {@code PluginFuncStructureCalcService.aggregateEntityRecursive}
 * без обращения к Spring/ReadOnlyEntity. Root-узел не пишет строку через
 * {@code AggregateRowBuilder} (в сервисе его обновляет {@code calculate()}),
 * но возвращает финальный {@code AggregateContribution} — это и есть
 * то, что попадёт в root row.
 *
 * <p>Проверяет формулу ТЗ:
 * {@code cost_aggregate = Σ(прямые ПФС) × utilization_rate + Σ(дочерние агрегаты)},
 * где util применяется только к прямым ПФС каждого уровня.
 *
 * <p>Все эталонные числа выверены через decimal-математику отдельно.
 */
class AggregateAcceptanceTest {

    // === Фикстура: период Q1 2026 + производственный календарь РФ ===

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);
    private static final Set<LocalDate> Q1_NON_WORKING = buildQ1NonWorking();
    private static final int Q1_WORK_DAYS = 54;

    private static final BigDecimal UTIL = new BigDecimal("0.92");
    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");
    private static final long USER_ID = 44546L;

    private RatePeriodResolver ratePeriodResolver;
    private PsnCostCalculator psnCostCalculator;
    private PsnPositionCountCalculator psnPositionCountCalculator;
    private PsnRowBuilder psnRowBuilder;
    private AggregateRowBuilder aggregateRowBuilder;
    private WorkingDaysCalculator workingDays;
    private CalculationContext ctx;
    private List<JpaFuncStructCost> costToSave;

    @BeforeEach
    void setup() {
        ratePeriodResolver = new RatePeriodResolver();
        psnCostCalculator = new PsnCostCalculator();
        psnPositionCountCalculator = new PsnPositionCountCalculator();
        psnRowBuilder = new PsnRowBuilder();
        aggregateRowBuilder = new AggregateRowBuilder();

        workingDays = WorkingDaysCalculator.of(PERIOD_START, PERIOD_END, Q1_NON_WORKING);
        costToSave = new ArrayList<>();
        ctx = new CalculationContext(
                PERIOD_START, PERIOD_END,
                "CATALOG-3958", 2026, Boolean.FALSE,
                CALC_ID, costToSave, workingDays, USER_ID, UTIL
        );
    }

    private static Set<LocalDate> buildQ1NonWorking() {
        Set<LocalDate> r = PERIOD_START.datesUntil(PERIOD_END.plusDays(1))
                .filter(d -> d.getDayOfWeek().getValue() >= 6)
                .collect(Collectors.toSet());
        Stream.of(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 6),
                LocalDate.of(2026, 1, 7), LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 1, 9),
                LocalDate.of(2026, 2, 23),
                LocalDate.of(2026, 3, 9)
        ).forEach(r::add);
        return Set.copyOf(r);
    }

    // ============================================================
    // СЦЕНАРИИ
    // ============================================================

    @Test
    @DisplayName("1. 3-уровневое дерево STR → CLS → TEM → 2×PSN: util применяется на TEM, выше не дублируется")
    void threeLevelTree_strClsTemTwoPsns() {
        // Простые рейты для круглых чисел:
        //   PSN-1 (external, rate=100, share=1.0): cost = 100×54×8×1.0 = 43200
        //   PSN-2 (external, rate=200, share=1.0): cost = 200×54×8×1.0 = 86400
        // TEM-1.directPsns: cost=129600, workDays=108, total=2.0
        // TEM-1.own = directPsns × 0.92 = (119232, 108, 2.0)
        // CLS-1.own = zero × 0.92 + TEM = (119232, 108, 2.0)  ← util не повторяется
        // STR-1.own = zero × 0.92 + CLS = (119232, 108, 2.0)
        var stream = stream(1L, "STR-1",
                /* directPsns */ List.of(),
                /* children   */ List.of(
                        cluster(10L, "CLS-1",
                                List.of(),
                                List.of(
                                        team(100L, "TEM-1",
                                                List.of(
                                                        psnExternalFullyCovered(1001L, "PSN-1", "100"),
                                                        psnExternalFullyCovered(1002L, "PSN-2", "200")
                                                ),
                                                List.of())
                                ))
                ));

        AggregateContribution top = run(stream);

        assertBd("119232", top.cost(), "STR.cost = TEM.cost (util ровно один раз)");
        assertBd("108", top.workDays(), "work_days = 54 + 54, util не трогает");
        assertBd("2", top.providedPositionCount(), "provided = 1 + 1");
        assertBd("2", top.externalProvidedPositionCount());
        assertBd("2", top.externalProvidedPositionNoFixPriceCount());
        assertBd("2", top.totalPositionCount());

        // Размер: 2 PSN-строки + 1 TEM-строка + 1 CLS-строка = 4 (root STR не пишется)
        assertEquals(4, costToSave.size(),
                "ожидаем 2×PSN + TEM + CLS строк (root STR обновляется отдельно)");

        // Проверим строку TEM-1: cost = 119232, parent = CLS-1
        var temRow = findRow(100L);
        assertBd("119232", temRow.getCost());
        assertBd("108", temRow.getWorkDays());
        assertBd("8", temRow.getWorkHours());
        assertEquals(10L, temRow.getParentId());
        assertEquals("STR-1.CLS-1.TEM-1", temRow.getPath());
        assertEquals(CalcStatus.DONE, temRow.getStatus());
        assertNull(temRow.getRate(), "rate=null для агрегата");
        assertNull(temRow.getShare(), "share=null для агрегата");

        // CLS-1: тот же cost, но parent = STR
        var clsRow = findRow(10L);
        assertBd("119232", clsRow.getCost());
        assertEquals(1L, clsRow.getParentId());
        assertEquals("STR-1.CLS-1", clsRow.getPath());
    }

    @Test
    @DisplayName("2. Стрим с прямой ПФС + CLS→TEM→PSN: util применяется на обоих уровнях, к разным ПФС")
    void streamWithDirectPsnAndChildCluster() {
        // PSN-direct (rate=50): cost = 50×54×8 = 21600
        // PSN-team   (rate=100): cost = 100×54×8 = 43200
        //
        // TEM.own = 43200 × 0.92 = 39744
        // CLS.own = zero × 0.92 + TEM = 39744
        // STR.own = 21600 × 0.92 + 39744 = 19872 + 39744 = 59616
        // → каждый ПФС учтён с util ровно один раз
        var stream = stream(1L, "STR-1",
                List.of(psnExternalFullyCovered(2001L, "PSN-direct", "50")),
                List.of(
                        cluster(10L, "CLS-1",
                                List.of(),
                                List.of(team(100L, "TEM-1",
                                        List.of(psnExternalFullyCovered(2002L, "PSN-team", "100")),
                                        List.of()))
                        )
                ));

        AggregateContribution top = run(stream);

        assertBd("59616", top.cost(), "STR = direct × util + (TEM × util)");
        assertBd("108", top.workDays(), "PSN-direct (54) + PSN-team (54)");
        assertBd("2", top.providedPositionCount());

        // 1 PSN-direct + 1 PSN-team + TEM + CLS = 4 (STR не пишется)
        assertEquals(4, costToSave.size());
    }

    @Test
    @DisplayName("3. TEM c internal+external ПФС: util применяется только к сумме, internal вносит 0 в cost")
    void teamWithInternalAndExternalPsn() {
        // external (rate=100, share=1.0): cost=43200
        // internal:                       cost=null→0, workDays=54, total=1.0, provided=1.0
        //
        // TEM.directPsns.cost = 43200, workDays = 108, provided = 2.0
        // TEM.own.cost = 43200 × 0.92 = 39744
        var team = team(100L, "TEM-1",
                List.of(
                        psnExternalFullyCovered(3001L, "PSN-ext", "100"),
                        psnInternalAssigned(3002L, "PSN-int")
                ),
                List.of());

        // Запускаем как root для проверки финальной агрегации
        AggregateContribution top = run(team);

        assertBd("39744", top.cost(),
                "internal вносит cost=0; util применяется к сумме, не отдельно");
        assertBd("108", top.workDays(), "оба ПФС живут весь период");
        assertBd("2", top.providedPositionCount(), "оба обеспечены");
        assertBd("1", top.externalProvidedPositionCount(),
                "только external вносит в ext_provided");
        assertBd("1", top.externalProvidedPositionNoFixPriceCount());
        assertBd("2", top.totalPositionCount());

        // 2 PSN-строки. TEM-строка не пишется т.к. он root.
        assertEquals(2, costToSave.size());
    }

    @Test
    @DisplayName("4. Пустой кластер: строка пишется с нулями (решение методолога #5)")
    void emptyCluster_writesRowWithZeros() {
        // Кластер без прямых ПФС и без дочерних команд (любой архивный TEM
        // отфильтровался выше — здесь его просто нет в дереве)
        var stream = stream(1L, "STR-1",
                List.of(),
                List.of(
                        cluster(10L, "CLS-empty", List.of(), List.of())
                ));

        AggregateContribution top = run(stream);

        // STR.own = zero (только пустой CLS внутри)
        assertBd("0", top.cost());
        assertBd("0", top.workDays());
        assertBd("0", top.totalPositionCount());

        // Строка CLS-empty всё равно пишется (решение #5)
        assertEquals(1, costToSave.size(), "пустой CLS пишет строку с нулями");

        var clsRow = findRow(10L);
        assertNotNull(clsRow);
        assertBd("0", clsRow.getCost());
        assertBd("0", clsRow.getWorkDays());
        assertBd("0", clsRow.getTotalPositionCount());
        assertBd("8", clsRow.getWorkHours(), "константы заполняются даже у пустого");
        assertEquals(UTIL, clsRow.getUtilizationRate());
        assertEquals(CalcStatus.DONE, clsRow.getStatus());
        assertNull(clsRow.getRate());
        assertNull(clsRow.getShare());
    }

    @Test
    @DisplayName("5. Кластер с прямыми ПФС + командами: util применяется к прямым ПФС CLS, не к дочерним TEM")
    void clusterWithDirectPsnsAndChildTeam() {
        // Прямая на CLS (rate=50): cost = 21600
        // TEM-1 → PSN (rate=100):   cost = 43200
        //
        // TEM-1.own = 43200 × 0.92 = 39744
        // CLS.directPsns × util = 21600 × 0.92 = 19872
        // CLS.own = 19872 + 39744 = 59616
        var cluster = cluster(10L, "CLS-1",
                List.of(psnExternalFullyCovered(4001L, "PSN-on-cluster", "50")),
                List.of(team(100L, "TEM-1",
                        List.of(psnExternalFullyCovered(4002L, "PSN-on-team", "100")),
                        List.of())));

        AggregateContribution top = run(cluster);

        assertBd("59616", top.cost(),
                "CLS.cost = direct × util + TEM (util не повторяется)");
        assertBd("108", top.workDays());
        assertBd("2", top.providedPositionCount());
        assertBd("2", top.totalPositionCount());

        // 2 PSN-строки + TEM-строка. CLS — root этого сценария, не пишется.
        assertEquals(3, costToSave.size());
    }

    @Test
    @DisplayName("6. Стрим со всеми типами детей (CLS + TEM + прямая ПФС): три источника складываются")
    void streamWithAllChildTypes() {
        // PSN-on-stream (rate=10): cost = 4320
        // TEM-on-stream → PSN (rate=20): cost = 8640
        // CLS-on-stream → TEM → PSN (rate=30): cost = 12960
        //
        // TEM-direct.own = 8640 × 0.92 = 7948.8
        // CLS.own = (0 × util) + TEM-inside.own
        //         TEM-inside.own = 12960 × 0.92 = 11923.2
        //         CLS = 11923.2
        // STR.own = (PSN-on-stream × util) + TEM-direct.own + CLS.own
        //         = (4320 × 0.92) + 7948.8 + 11923.2
        //         = 3974.4 + 7948.8 + 11923.2
        //         = 23846.4
        var stream = stream(1L, "STR-1",
                List.of(psnExternalFullyCovered(5001L, "PSN-direct", "10")),
                List.of(
                        team(100L, "TEM-direct",
                                List.of(psnExternalFullyCovered(5002L, "PSN-in-tem", "20")),
                                List.of()),
                        cluster(10L, "CLS-1",
                                List.of(),
                                List.of(team(101L, "TEM-in-cls",
                                        List.of(psnExternalFullyCovered(5003L, "PSN-in-cls-tem", "30")),
                                        List.of())))
                ));

        AggregateContribution top = run(stream);

        assertBd("23846.4", top.cost(), "все три источника учтены с util ровно один раз");
        assertBd("162", top.workDays(), "3 × 54");
        assertBd("3", top.totalPositionCount(), "три ПФС обеспечены");

        // 3 PSN + 2 TEM + 1 CLS = 6 (STR root не пишется)
        assertEquals(6, costToSave.size());
    }

    // ============================================================
    // Pipeline (эмулирует логику PluginFuncStructureCalcService)
    // ============================================================

    /**
     * Запуск pipeline для root-узла. Возвращает финальный
     * {@link AggregateContribution}. Root в строки не пишется
     * (его обновляет {@code calculate()} в сервисе).
     */
    private AggregateContribution run(AggregateSpec root) {
        return runAggregate(root, /* parentId */ null, /* parentPath */ null, /* isRoot */ true);
    }

    private AggregateContribution runAggregate(AggregateSpec agg, Long parentId,
                                                 String parentPath, boolean isRoot) {
        String path = parentPath == null ? agg.number()
                : parentPath + "." + agg.number();

        // 1. Прямые ПФС
        AggregateContribution directPsns = AggregateContribution.zero();
        for (PsnSpec p : agg.directPsns()) {
            directPsns = directPsns.plus(runPsn(p, agg.entityId(), path));
        }

        // 2. Дочерние агрегаты
        AggregateContribution children = AggregateContribution.zero();
        for (AggregateSpec c : agg.childAggregates()) {
            children = children.plus(runAggregate(c, agg.entityId(), path, false));
        }

        // 3. util к прямым ПФС, прибавить детей (у которых util уже внутри)
        AggregateContribution own = directPsns.multiplyCostBy(ctx.utilizationRate())
                .plus(children);

        // 4. Сохранить строку через AggregateRowBuilder для не-root узлов
        if (!isRoot) {
            var input = new AggregateRowBuilder.AggregateRowInput(
                    agg.entityId(), parentId, path);
            costToSave.add(
                    aggregateRowBuilder.build(input, own, ctx, USER_ID, ctx.utilizationRate()));
        }
        return own;
    }

    private AggregateContribution runPsn(PsnSpec p, long parentId, String parentPath) {
        // фильтр для резолвера — провайдед/closed
        List<PsnAssignmentInfo> providedClosed = p.assignments.stream()
                .filter(a -> "provided".equals(a.status()) || "closed".equals(a.status()))
                .toList();

        RatePeriodResolver.Result rate = ratePeriodResolver.resolve(
                p.history, providedClosed, workingDays);

        PsnCostCalculator.CostResult cost = psnCostCalculator.calculate(
                p.positionType, p.fixPrice, /* specialFormat */ false,
                p.plannedRate, p.share, p.startDate, p.endDate,
                rate, workingDays);

        PsnPositionCountCalculator.PositionCounts counts = psnPositionCountCalculator.calculate(
                p.positionType, p.fixPrice, p.share,
                p.startDate, p.endDate, p.assignments, workingDays);

        var psnInput = new PsnRowBuilder.PsnRowInput(
                p.entityId, p.number, parentId, p.share, parentPath);
        costToSave.add(psnRowBuilder.build(psnInput, cost, counts, ctx, USER_ID, ctx.utilizationRate()));

        return AggregateContribution.forPsn(cost, counts, p.share);
    }

    // ============================================================
    // Spec-types и фабрики
    // ============================================================

    private record PsnSpec(
            long entityId, String number,
            String positionType, boolean fixPrice,
            BigDecimal share, BigDecimal plannedRate,
            LocalDate startDate, LocalDate endDate,
            List<PsnAssignmentInfo> assignments,
            List<JpaRateChangeHistory> history
    ) {}

    private record AggregateSpec(
            long entityId, String number,
            List<PsnSpec> directPsns,
            List<AggregateSpec> childAggregates
    ) {}

    private static AggregateSpec stream(long id, String number,
                                          List<PsnSpec> directs, List<AggregateSpec> children) {
        return new AggregateSpec(id, number, directs, children);
    }
    private static AggregateSpec cluster(long id, String number,
                                           List<PsnSpec> directs, List<AggregateSpec> children) {
        return new AggregateSpec(id, number, directs, children);
    }
    private static AggregateSpec team(long id, String number,
                                        List<PsnSpec> directs, List<AggregateSpec> children) {
        return new AggregateSpec(id, number, directs, children);
    }

    /**
     * external ПФС, обеспеченная весь Q1 одним assignment с одной rate-history.
     * Дают предсказуемые круглые суммы: cost = rate × 54 × 8 × 1.0.
     */
    private PsnSpec psnExternalFullyCovered(long id, String number, String rate) {
        long resourceId = id;
        var assignment = new PsnAssignmentInfo(
                resourceId, "provided",
                PERIOD_START, PERIOD_END, BigDecimal.ONE);
        var historyRecord = buildHistoryRecord(id, resourceId, new BigDecimal(rate),
                PERIOD_START, PERIOD_END);
        return new PsnSpec(
                id, number,
                "external", false,
                BigDecimal.ONE, new BigDecimal(rate),
                PERIOD_START, PERIOD_END,
                List.of(assignment),
                List.of(historyRecord));
    }

    /**
     * internal ПФС с одним provided-assignment. cost=null→0,
     * counts с external_*=0, остальное по полному покрытию.
     */
    private PsnSpec psnInternalAssigned(long id, String number) {
        long resourceId = id;
        var assignment = new PsnAssignmentInfo(
                resourceId, "provided",
                PERIOD_START, PERIOD_END, BigDecimal.ONE);
        return new PsnSpec(
                id, number,
                "internal", false,
                BigDecimal.ONE, null,         // plannedRate не нужен — cost=null
                PERIOD_START, PERIOD_END,
                List.of(assignment),
                List.of());                   // история ставок не нужна для internal
    }

    // ============================================================
    // Утилиты
    // ============================================================

    private JpaFuncStructCost findRow(long entityId) {
        return costToSave.stream()
                .filter(r -> entityId == r.getEntityId())
                .findFirst()
                .orElseThrow(() -> new AssertionError("Строка для entityId=" + entityId + " не найдена"));
    }

    private static void assertBd(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "ожидали %s, получили %s".formatted(expected, actual));
    }

    private static void assertBd(String expected, BigDecimal actual, String hint) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "%s: ожидали %s, получили %s".formatted(hint, expected, actual));
    }

    /** Сборка JpaRateChangeHistory через reflection — конструктор protected. */
    private static JpaRateChangeHistory buildHistoryRecord(
            long id, Long resourceId, BigDecimal rate,
            LocalDate startDate, LocalDate endDate
    ) {
        try {
            var ctor = JpaRateChangeHistory.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            JpaRateChangeHistory r = ctor.newInstance();
            setField(r, "id", id);
            setField(r, "resourceId", resourceId);
            setField(r, "rate", rate);
            setField(r, "startDate", startDate);
            setField(r, "endDate", endDate);
            setField(r, "excluded", Boolean.FALSE);
            return r;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
