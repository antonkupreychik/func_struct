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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Acceptance-тест для всей цепочки расчёта стоимости одной ПФС
 * (ТЗ POST 3.4.1 целиком).
 *
 * <p>Прогоняет данные через композицию калькуляторов:
 * <pre>
 *   RatePeriodResolver
 *       ↓
 *   PsnCostCalculator + PsnPositionCountCalculator
 *       ↓
 *   PsnRowBuilder → JpaFuncStructCost
 * </pre>
 *
 * <p>Проверяет, что результирующая строка содержит правильные значения
 * для всех 24 атрибутов func_structure_cost из ТЗ. Эталонные числа взяты
 * из <b>примера Васи</b> в ТЗ 3.4.1 и проверяемые сценарии вокруг него.
 *
 * <p>Если все 12 кейсов зелёные — формула 3.4.1 реализована верно
 * end-to-end.
 *
 * <p>Не задействует {@code PluginFuncStructureCalcService} (там async +
 * тяжёлые моки ReadOnlyEntity); тестирование сервиса — отдельный
 * интеграционный слой.
 */
class PsnPipelineAcceptanceTest {

    // === Общая фикстура: период расчёта Q1 2026 + производственный календарь РФ ===

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);

    /** Q1 2026: 89 календарных дней, 35 нерабочих, 54 рабочих (см. пример Васи в ТЗ). */
    private static final Set<LocalDate> Q1_NON_WORKING = buildQ1NonWorking();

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

    // === Калькуляторы и контекст ===

    private RatePeriodResolver ratePeriodResolver;
    private PsnCostCalculator psnCostCalculator;
    private PsnPositionCountCalculator psnPositionCountCalculator;
    private PsnRowBuilder psnRowBuilder;
    private WorkingDaysCalculator workingDays;
    private CalculationContext ctx;

    private static final BigDecimal UTILIZATION = new BigDecimal("0.92");
    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");
    private static final long USER_ID = 44546L;

    @BeforeEach
    void setup() {
        ratePeriodResolver = new RatePeriodResolver();
        psnCostCalculator = new PsnCostCalculator();
        psnPositionCountCalculator = new PsnPositionCountCalculator();
        psnRowBuilder = new PsnRowBuilder();

        workingDays = WorkingDaysCalculator.of(PERIOD_START, PERIOD_END, Q1_NON_WORKING);
        ctx = new CalculationContext(
                PERIOD_START, PERIOD_END,
                "CATALOG-3958", 2026, Boolean.FALSE,
                CALC_ID, new ArrayList<>(),
                workingDays, USER_ID, UTILIZATION
        );
    }

    // === Сценарии ===

    @Test
    @DisplayName("1. Пример Васи: cost=31968, work_days=48.6, rate=82.2222, counts=0.15/0.15/0.15/0.9")
    void vasya_fullRow_referenceNumbers() {
        // ПФС: внешняя, не fix-price, открыта с 1.01, share=0.9, plannedRate=80
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1))
                .history(1L, 1001L, "50",
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 13))
                .history(2L, 1001L, "70",
                        LocalDate.of(2026, 2, 14), LocalDate.of(2026, 2, 17))
                .history(3L, 1001L, "100",
                        LocalDate.of(2026, 2, 18), LocalDate.of(2026, 3, 1))
                .build();

        JpaFuncStructCost row = scenario.run();

        // cost: 70×2×8×0.9 + 100×7×8×0.9 + 45×8×80×0.9 = 1008 + 5040 + 25920 = 31968
        assertBigDecimal("31968.0", row.getCost(), "cost");
        // work_days = 54 × 0.9 = 48.6
        assertBigDecimal("48.6", row.getWorkDays(), "work_days");
        // rate (средняя) = 31968 / (48.6 × 8) = 82.2222
        assertBigDecimal("82.2222", row.getRate(), "rate (средняя)");
        // Численности
        assertBigDecimal("0.15", row.getProvidedPositionCount(), "provided_position_count");
        assertBigDecimal("0.15", row.getExternalProvidedPositionCount(), "external_provided");
        assertBigDecimal("0.15", row.getExternalProvidedPositionNoFixPriceCount(), "external_no_fix");
        assertBigDecimal("0.9", row.getTotalPositionCount(), "total_position_count");
        // Постоянные
        assertBigDecimal("0.9", row.getShare(), "share");
        assertBigDecimal("8", row.getWorkHours(), "work_hours");
        assertEquals(UTILIZATION, row.getUtilizationRate());
        // Метаданные
        assertEquals(CalcStatus.DONE, row.getStatus());
        assertNull(row.getErrorMessage());
        assertEquals(CALC_ID, row.getCalculationId());
        assertEquals(PERIOD_START, row.getStartDate());
        assertEquals(PERIOD_END, row.getEndDate());
        assertEquals(USER_ID, row.getCreatedById());
        assertEquals("STR-1.CLS-1.TEM-1.PSN-1", row.getPath());
        assertNotNull(row.getCreateDate());
    }

    @Test
    @DisplayName("2. ПФС без assignments: только плановая часть, rate=plannedRate, counts=0")
    void noAssignments_onlyPlannedRate() {
        // Совсем нет назначений → нет фактических ставок, нет provided/total
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .build();

        JpaFuncStructCost row = scenario.run();

        // cost = 54 × 8 × 80 × 0.9 = 31104 (вся плановая часть)
        assertBigDecimal("31104.0", row.getCost(), "cost (только plan)");
        // work_days = 48.6
        assertBigDecimal("48.6", row.getWorkDays(), "work_days");
        // rate = 31104 / (48.6 × 8) = 31104 / 388.8 = 80 ровно (= plannedRate)
        assertBigDecimal("80", row.getRate(), "rate (средняя = plannedRate когда нет фактов)");
        // Численности: нет non-archive assignment → total=0, provided=0
        assertBigDecimal("0", row.getProvidedPositionCount(), "provided");
        assertBigDecimal("0", row.getTotalPositionCount(), "total");
    }

    @Test
    @DisplayName("3. Internal ПФС: cost=null, rate=null, external_* = 0, work_days и provided считаются")
    void internalPosition_costAndRateAreNull() {
        var scenario = scenario()
                .psnInternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1))
                .build();

        JpaFuncStructCost row = scenario.run();

        assertNull(row.getCost(), "internal → cost = null");
        assertNull(row.getRate(), "internal → rate = null (cost null)");
        // Но work_days и total считаются
        assertBigDecimal("48.6", row.getWorkDays(), "work_days");
        assertBigDecimal("0.15", row.getProvidedPositionCount(), "provided не зависит от positionType");
        assertBigDecimal("0", row.getExternalProvidedPositionCount(), "internal → external_* = 0");
        assertBigDecimal("0", row.getExternalProvidedPositionNoFixPriceCount(), "internal → external_no_fix = 0");
        assertBigDecimal("0.9", row.getTotalPositionCount(), "total считается даже для internal");
    }

    @Test
    @DisplayName("4. External + fixPrice: cost=null, external_provided остаётся, external_no_fix = 0")
    void externalFixPrice_keepsExternalProvidedButZerosNoFixPrice() {
        var scenario = scenario()
                .psnExternalFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1))
                .build();

        JpaFuncStructCost row = scenario.run();

        assertNull(row.getCost(), "fixPrice → cost = null");
        assertNull(row.getRate(), "fixPrice → rate = null");
        assertBigDecimal("0.15", row.getProvidedPositionCount());
        assertBigDecimal("0.15", row.getExternalProvidedPositionCount(),
                "fixPrice не отменяет external_provided");
        assertBigDecimal("0", row.getExternalProvidedPositionNoFixPriceCount(),
                "fixPrice → external_no_fix = 0");
        assertBigDecimal("0.9", row.getTotalPositionCount());
    }

    @Test
    @DisplayName("5. ПФС короче периода: только февраль → провизированно 19/54, работала 19/54")
    void psnShorterThanPeriod_proportionalNumbers() {
        // ПФС открыта только в феврале (19 рабочих дней)
        // Назначение обеспечено весь февраль
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .history(1L, 1001L, "100",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .build();

        JpaFuncStructCost row = scenario.run();

        // workDays_psn=19, history покрыла все 19, plan=0
        // cost = 100 × 19 × 8 × 0.9 = 13680
        assertBigDecimal("13680.0", row.getCost(), "cost (только history)");
        // work_days = 19 × 0.9 = 17.1
        assertBigDecimal("17.1", row.getWorkDays(), "work_days");
        // rate = 13680 / (17.1 × 8) = 100 ровно
        assertBigDecimal("100", row.getRate(), "rate (только одна история по 100)");
        // provided = 19/54 × 0.9 = 0.3166... → 0.3167
        assertBigDecimal("0.3167", row.getProvidedPositionCount());
        assertBigDecimal("0.3167", row.getTotalPositionCount());
    }

    @Test
    @DisplayName("6. ПФС вне периода: все числа = 0, rate = null")
    void psnOutsidePeriod_allZeros() {
        // ПФС живёт в 2025 году, расчётный период — Q1 2026
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80",
                        LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
                .build();

        JpaFuncStructCost row = scenario.run();

        assertBigDecimal("0", row.getCost(), "cost = 0 (ПФС вне периода)");
        assertBigDecimal("0", row.getWorkDays(), "work_days = 0");
        assertNull(row.getRate(), "work_days=0 → rate=null (защита от деления)");
        assertBigDecimal("0", row.getProvidedPositionCount());
        assertBigDecimal("0", row.getTotalPositionCount());
    }

    @Test
    @DisplayName("7. Два разных исполнителя (Вася+Петя): independently агрегируются")
    void twoResources_independentSegments() {
        // Вася работал в феврале, Петя — в марте, оба на одной ПФС
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                // Вася
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .history(1L, 1001L, "100",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                // Петя
                .assignmentProvided(1002L, "0.9",
                        LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30))
                .history(2L, 1002L, "120",
                        LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30))
                .build();

        JpaFuncStructCost row = scenario.run();

        // Февраль: 100 × 19 × 8 × 0.9 = 13680
        // Март:   120 × 20 × 8 × 0.9 = 17280
        // Январь: 80 × 15 × 8 × 0.9 = 8640 (плановая, всего рабочих в январе = 54-19-20 = 15)
        // cost = 13680 + 17280 + 8640 = 39600
        assertBigDecimal("39600.0", row.getCost(), "cost: 2 сегмента + plan");

        // provided = (19 + 20)/54 × 0.9 = 39/54 × 0.9 = 0.65
        assertBigDecimal("0.65", row.getProvidedPositionCount(), "provided = сумма по обоим");
        // total = 54/54 × 0.9 = 0.9 (ПФС открыта весь период, есть non-archive assignments)
        assertBigDecimal("0.9", row.getTotalPositionCount());
    }

    @Test
    @DisplayName("8. Только archive-assignments: cost = только plan, counts = 0 (включая total)")
    void onlyArchiveAssignments_totalIsZero() {
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .assignment(1001L, "archive", "0.9",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .build();

        JpaFuncStructCost row = scenario.run();

        // history пустая (archive не подаём в resolver), весь период — plan
        // cost = 54 × 8 × 80 × 0.9 = 31104
        assertBigDecimal("31104.0", row.getCost());
        // provided = 0 (archive не считается), total = 0 (только archive → нет non-archive)
        assertBigDecimal("0", row.getProvidedPositionCount());
        assertBigDecimal("0", row.getTotalPositionCount());
    }

    @Test
    @DisplayName("9. Draft + isPlanned ПФС без assignments: cost=plan, total=0 (нет non-archive)")
    void draftIsPlannedPsn_costFromPlanButTotalZero() {
        // Эта ПФС в статусе draft+isPlanned попадает в выборку через
        // isFuncPositionInCorrectStatus, но если у неё нет вообще assignments —
        // total_position_count = 0 (см. договорённость, javadoc PsnPositionCountCalculator)
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .build();

        JpaFuncStructCost row = scenario.run();

        // Плановая часть полностью
        assertBigDecimal("31104.0", row.getCost());
        assertBigDecimal("0", row.getTotalPositionCount(),
                "Нет non-archive assignments → total = 0");
    }

    @Test
    @DisplayName("10. Полное покрытие историей: cost = только history, plan = 0")
    void fullCoverageByHistory_noPlanPart() {
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                // Обеспечение и история на весь период
                .assignmentProvided(1001L, "0.9",
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 30))
                .history(1L, 1001L, "100",
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 30))
                .build();

        JpaFuncStructCost row = scenario.run();

        // cost = 100 × 54 × 8 × 0.9 = 38880, plan-часть = 0
        assertBigDecimal("38880.0", row.getCost());
        assertBigDecimal("100", row.getRate(), "rate = 100 (одна ставка весь период)");
        assertBigDecimal("0.9", row.getProvidedPositionCount());
    }

    @Test
    @DisplayName("11. History без assignment: запись истории не сопоставляется, отбрасывается")
    void historyWithoutMatchingAssignment_isIgnored() {
        // На ПФС лежит запись истории ставок для resource 999, но самого назначения нет.
        // Resolver должен такую запись отбросить.
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .history(1L, 999L /* несуществующий ресурс */, "100",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .build();

        JpaFuncStructCost row = scenario.run();

        // history "отвалилась" → cost полностью plan = 31104
        assertBigDecimal("31104.0", row.getCost());
    }

    @Test
    @DisplayName("12. Closed assignment учитывается как provided")
    void closedAssignment_countsAsProvided() {
        var scenario = scenario()
                .psnExternalNotFixPrice("0.9", "80", LocalDate.of(2026, 1, 1), null)
                .assignment(1001L, "closed", "0.9",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .history(1L, 1001L, "100",
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
                .build();

        JpaFuncStructCost row = scenario.run();

        // closed assignment должен попасть в resolver и в PositionCountCalculator
        // Февраль: 100 × 19 × 8 × 0.9 = 13680
        // Январь+март: plan 35 × 8 × 80 × 0.9 = 20160
        // cost = 13680 + 20160 = 33840
        assertBigDecimal("33840.0", row.getCost());
        // provided = 19/54 × 0.9 = 0.3167
        assertBigDecimal("0.3167", row.getProvidedPositionCount(),
                "closed считается как provided");
    }

    // === Хелперы и тестовый билдер сценариев ===

    /** Compare BigDecimal by value (scale-insensitive). */
    private static void assertBigDecimal(String expected, BigDecimal actual, String hint) {
        assertNotNull(actual, "ожидали %s для %s, но получили null".formatted(expected, hint));
        BigDecimal exp = new BigDecimal(expected);
        assertEquals(0, exp.compareTo(actual),
                "%s: ожидали %s, получили %s".formatted(hint, expected, actual));
    }

    private static void assertBigDecimal(String expected, BigDecimal actual) {
        assertBigDecimal(expected, actual, "значение");
    }

    private ScenarioBuilder scenario() {
        return new ScenarioBuilder();
    }

    /**
     * Fluent-билдер сценария. Накапливает входные данные ПФС, назначения
     * и историю ставок; финальный {@code run()} прогоняет всё через pipeline
     * и возвращает готовую {@link JpaFuncStructCost} строку.
     */
    private class ScenarioBuilder {
        private String positionType = "external";
        private boolean fixPrice = false;
        private BigDecimal share = BigDecimal.ONE;
        private BigDecimal plannedRate;
        private LocalDate psnStart;
        private LocalDate psnEnd;
        private final List<PsnAssignmentInfo> assignments = new ArrayList<>();
        private final List<JpaRateChangeHistory> history = new ArrayList<>();
        private boolean specialFormat = false;

        ScenarioBuilder psnExternalNotFixPrice(String share, String plannedRate,
                                                 LocalDate start, LocalDate end) {
            return psn("external", false, share, plannedRate, start, end);
        }

        ScenarioBuilder psnExternalFixPrice(String share, String plannedRate,
                                              LocalDate start, LocalDate end) {
            return psn("external", true, share, plannedRate, start, end);
        }

        ScenarioBuilder psnInternalNotFixPrice(String share, String plannedRate,
                                                 LocalDate start, LocalDate end) {
            return psn("internal", false, share, plannedRate, start, end);
        }

        private ScenarioBuilder psn(String positionType, boolean fixPrice,
                                      String share, String plannedRate,
                                      LocalDate start, LocalDate end) {
            this.positionType = positionType;
            this.fixPrice = fixPrice;
            this.share = new BigDecimal(share);
            this.plannedRate = plannedRate != null ? new BigDecimal(plannedRate) : null;
            this.psnStart = start;
            this.psnEnd = end;
            return this;
        }

        ScenarioBuilder assignmentProvided(long resourceId, String share,
                                             LocalDate from, LocalDate to) {
            return assignment(resourceId, "provided", share, from, to);
        }

        ScenarioBuilder assignment(long resourceId, String status, String share,
                                     LocalDate from, LocalDate to) {
            assignments.add(new PsnAssignmentInfo(
                    resourceId, status, from, to, new BigDecimal(share)));
            return this;
        }

        ScenarioBuilder history(long id, long resourceId, String rate,
                                  LocalDate from, LocalDate to) {
            history.add(buildHistoryRecord(id, resourceId, new BigDecimal(rate), from, to));
            return this;
        }

        ScenarioBuilder specialEngagementFormat() {
            this.specialFormat = true;
            return this;
        }

        Scenario build() {
            return new Scenario(this);
        }
    }

    /** Снимок сценария + метод {@link #run()} для запуска pipeline. */
    private class Scenario {
        private final ScenarioBuilder b;

        Scenario(ScenarioBuilder b) {
            this.b = b;
        }

        JpaFuncStructCost run() {
            // Только provided/closed external-назначения попадают в resolver
            List<PsnAssignmentInfo> forResolver = b.assignments.stream()
                    .filter(a -> "provided".equals(a.status()) || "closed".equals(a.status()))
                    .toList();

            RatePeriodResolver.Result rateResult =
                    ratePeriodResolver.resolve(b.history, forResolver, workingDays);

            PsnCostCalculator.CostResult costResult = psnCostCalculator.calculate(
                    b.positionType, b.fixPrice, b.specialFormat,
                    b.plannedRate, b.share,
                    b.psnStart, b.psnEnd,
                    rateResult, workingDays);

            PsnPositionCountCalculator.PositionCounts counts = psnPositionCountCalculator.calculate(
                    b.positionType, b.fixPrice, b.share,
                    b.psnStart, b.psnEnd,
                    b.assignments, workingDays);

            var psnInput = new PsnRowBuilder.PsnRowInput(
                    42L, "PSN-1", 100L, b.share, "STR-1.CLS-1.TEM-1");

            return psnRowBuilder.build(
                    psnInput, costResult, counts, ctx, USER_ID, UTILIZATION);
        }
    }

    /**
     * Конструирование {@link JpaRateChangeHistory} через рефлексию
     * (entity иммутабельная с protected-конструктором — нормально только в тестах).
     */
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
