package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты для {@link PsnRowBuilder}.
 *
 * <p>Главный кейс — сборка полной строки Васи:
 * <pre>
 *   cost           = 31968
 *   work_days      = 54 × 0.9 = 48.6
 *   rate (среднее) = 31968 / (48.6 × 8) ≈ 82.2222
 *   share          = 0.9
 *   work_hours     = 8
 *   provided/ext/ext_no_fix = 0.15
 *   total                   = 0.9
 *   path           = "STR-1.CLS-1.TEM-1.PSN-1"
 * </pre>
 */
class PsnRowBuilderTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);
    private static final BigDecimal SHARE = new BigDecimal("0.9");
    private static final BigDecimal UTILIZATION_RATE = new BigDecimal("0.92");
    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");
    private static final long CURRENT_USER_ID = 44546L;

    private PsnRowBuilder builder;
    private CalculationContext ctx;

    @BeforeEach
    void setup() {
        builder = new PsnRowBuilder();
        // Builder использует только period*/superSprint/year/includeTechSprint/calculationId.
        // Поля workingDays/currentUserId/utilizationRate, добавленные в шаге 7,
        // в Builder не читаются — передаём null, чтобы не тянуть лишних зависимостей в тест.
        ctx = new CalculationContext(
                PERIOD_START,
                PERIOD_END,
                "CATALOG-3958",          // superSprint
                2026,                    // year (Integer — пока, см. p15 в открытых вопросах)
                Boolean.FALSE,           // includeTechSprint
                CALC_ID,
                new ArrayList<>(),       // costToSave (не используется в Builder)
                null,                    // workingDays (не нужен Builder'у)
                null,                    // currentUserId (приходит отдельным параметром в build())
                null                     // utilizationRate (тоже отдельным параметром)
        );
    }

    @Test
    void vasyaScenario_fullRow_allFieldsCorrect() {
        // Дано
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L,                                  // entityId ПФС
                "PSN-1",                              // number
                100L,                                 // parentEntityId (команда)
                SHARE,                                // funcPosition.share
                "STR-1.CLS-1.TEM-1"                  // parentPath
        );

        // Результат расчёта стоимости — Вася: cost=31968, psnWorkDays=54
        var costResult = new PsnCostCalculator.CostResult(
                new BigDecimal("31968.0"), 54
        );

        // Результат расчёта численности — Вася: 0.15 / 0.15 / 0.15 / 0.9
        var counts = new PsnPositionCountCalculator.PositionCounts(
                new BigDecimal("0.1500"),
                new BigDecimal("0.1500"),
                new BigDecimal("0.1500"),
                new BigDecimal("0.9000")
        );

        LocalDateTime beforeBuild = LocalDateTime.now();

        // Когда
        JpaFuncStructCost row = builder.build(
                psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE
        );

        // Тогда — проверяем ВСЕ атрибуты по ТЗ

        // Идентификация
        assertEquals(42L, row.getEntityId());
        assertEquals(100L, row.getParentId());
        assertEquals("STR-1.CLS-1.TEM-1.PSN-1", row.getPath(),
                "path = parentPath + . + psn.number");

        // Контекст расчёта
        assertEquals(CALC_ID, row.getCalculationId());
        assertEquals("CATALOG-3958", row.getSuperSprint());
        assertEquals(2026, row.getYear());
        assertEquals(Boolean.FALSE, row.getIncludeTechSprint());
        assertEquals(PERIOD_START, row.getStartDate());
        assertEquals(PERIOD_END, row.getEndDate());

        // Аудит
        assertEquals(CURRENT_USER_ID, row.getCreatedById());
        assertNotNull(row.getCreateDate());
        assertTrue(!row.getCreateDate().isBefore(beforeBuild),
                "createDate должен быть установлен в момент сборки");
        assertEquals(CalcStatus.DONE, row.getStatus());
        assertNull(row.getErrorMessage());

        // Стоимость
        assertEquals(0, new BigDecimal("31968.0").compareTo(row.getCost()),
                "cost = 31 968 (эталон Васи)");
        assertEquals(0, new BigDecimal("48.6000").compareTo(row.getWorkDays()),
                "work_days = 54 × 0.9 = 48.6");
        assertEquals(0, new BigDecimal("8").compareTo(row.getWorkHours()),
                "work_hours = 8 (константа)");
        assertEquals(SHARE, row.getShare(), "share = funcPosition.share");
        assertEquals(UTILIZATION_RATE, row.getUtilizationRate());

        // Средняя ставка: 31968 / (48.6 × 8) = 31968 / 388.8 = 82.2222...
        assertEquals(0, new BigDecimal("82.2222").compareTo(row.getRate()),
                "rate (средняя) = cost / (work_days × 8) ≈ 82.2222");

        // Численности
        assertEquals(0, new BigDecimal("0.1500").compareTo(row.getProvidedPositionCount()));
        assertEquals(0, new BigDecimal("0.1500").compareTo(row.getExternalProvidedPositionCount()));
        assertEquals(0, new BigDecimal("0.1500").compareTo(row.getExternalProvidedPositionNoFixPriceCount()));
        assertEquals(0, new BigDecimal("0.9000").compareTo(row.getTotalPositionCount()));
    }

    @Test
    void internalPosition_costAndRateAreNull_butOtherFieldsFilled() {
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-1", 100L, SHARE, "STR-1.CLS-1.TEM-1"
        );
        var costResult = new PsnCostCalculator.CostResult(null /* cost */, 54);
        var counts = new PsnPositionCountCalculator.PositionCounts(
                new BigDecimal("0.1500"),
                BigDecimal.ZERO,           // internal → external counts = 0
                BigDecimal.ZERO,
                new BigDecimal("0.9000")
        );

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertNull(row.getCost(), "internal → cost = null");
        assertNull(row.getRate(), "internal → rate = null (cost null)");

        // Остальные поля должны быть заполнены
        assertEquals(0, new BigDecimal("48.6000").compareTo(row.getWorkDays()));
        assertEquals(SHARE, row.getShare());
        assertEquals(UTILIZATION_RATE, row.getUtilizationRate());
        assertEquals(0, new BigDecimal("0.1500").compareTo(row.getProvidedPositionCount()));
        assertEquals(0, new BigDecimal("0.9000").compareTo(row.getTotalPositionCount()));
        assertEquals(CalcStatus.DONE, row.getStatus());
    }

    @Test
    void zeroWorkDays_rateIsNull() {
        // ПФС не пересекается с периодом — psnWorkDays=0
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-1", 100L, SHARE, "STR-1.CLS-1.TEM-1"
        );
        var costResult = new PsnCostCalculator.CostResult(BigDecimal.ZERO, 0);
        var counts = PsnPositionCountCalculator.PositionCounts.zeros();

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertEquals(0, BigDecimal.ZERO.compareTo(row.getCost()));
        assertNull(row.getRate(), "work_days = 0 → rate = null (не делим на 0)");
        assertEquals(0, BigDecimal.ZERO.compareTo(row.getWorkDays()));
    }

    @Test
    void pathConstruction_concatenatesWithDot() {
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-99", 100L, SHARE,
                "STR-642"  // путь сразу до стрима (ПФС висит прямо на стриме)
        );
        var costResult = new PsnCostCalculator.CostResult(
                new BigDecimal("1000"), 1
        );
        var counts = PsnPositionCountCalculator.PositionCounts.zeros();

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertEquals("STR-642.PSN-99", row.getPath());
    }

    @Test
    void rateForFixPriceLikeRow_isNullWhenCostIsNull() {
        // fixPrice / спец. формат → cost = null, и rate тоже null
        // (психологически: для fix-price не имеет смысла «средняя ставка»)
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-1", 100L, SHARE, "STR-1"
        );
        var costResult = new PsnCostCalculator.CostResult(null, 54);
        var counts = new PsnPositionCountCalculator.PositionCounts(
                new BigDecimal("0.1500"),
                new BigDecimal("0.1500"),
                BigDecimal.ZERO,            // fixPrice → external_no_fix = 0
                new BigDecimal("0.9000")
        );

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertNull(row.getCost());
        assertNull(row.getRate());
        // Но work_days считается по обычной формуле даже для fix-price (договорённость #7)
        assertEquals(0, new BigDecimal("48.6000").compareTo(row.getWorkDays()));
        assertEquals(0, BigDecimal.ZERO.compareTo(row.getExternalProvidedPositionNoFixPriceCount()));
    }

    @Test
    void utilizationRateIsTakenFromArgument_notHardcoded() {
        // Проверка что utilization_rate действительно прокидывается из параметра
        BigDecimal customUtilization = new BigDecimal("0.85");

        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-1", 100L, SHARE, "STR-1"
        );
        var costResult = new PsnCostCalculator.CostResult(BigDecimal.ZERO, 0);
        var counts = PsnPositionCountCalculator.PositionCounts.zeros();

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, customUtilization);

        assertEquals(customUtilization, row.getUtilizationRate());
    }

    @Test
    void statusAlwaysDone_errorMessageAlwaysNull() {
        // Ошибки обрабатываются ВЫШЕ (на уровне оркестратора через processException),
        // а сам Builder работает только в успешном сценарии и всегда ставит DONE.
        var psnInput = new PsnRowBuilder.PsnRowInput(
                42L, "PSN-1", 100L, SHARE, "STR-1"
        );
        var costResult = new PsnCostCalculator.CostResult(BigDecimal.ZERO, 0);
        var counts = PsnPositionCountCalculator.PositionCounts.zeros();

        var row = builder.build(psnInput, costResult, counts, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertEquals(CalcStatus.DONE, row.getStatus());
        assertNull(row.getErrorMessage());
    }
}
