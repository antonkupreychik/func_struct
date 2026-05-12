package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Тесты для {@link PsnCostCalculator}.
 *
 * <p>Центральный кейс — пример Васи из ТЗ 3.4.1:
 * <pre>
 *   cost = historyCost(6048) + planCost(45 × 8 × 80 × 0.9 = 25 920) = 31 968
 * </pre>
 */
class PsnCostCalculatorTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);
    private static final BigDecimal SHARE = new BigDecimal("0.9");
    private static final BigDecimal PLANNED_RATE = new BigDecimal("80");

    private PsnCostCalculator calc;
    private WorkingDaysCalculator workingDays;

    @BeforeEach
    void setup() {
        calc = new PsnCostCalculator();
        workingDays = WorkingDaysCalculator.of(PERIOD_START, PERIOD_END, ru2026Q1NonWorking());
    }

    private static Set<LocalDate> ru2026Q1NonWorking() {
        Set<LocalDate> result = PERIOD_START.datesUntil(PERIOD_END.plusDays(1))
                .filter(d -> d.getDayOfWeek().getValue() >= 6)
                .collect(Collectors.toSet());
        Stream.of(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 6),
                LocalDate.of(2026, 1, 7), LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 1, 9),
                LocalDate.of(2026, 2, 23),
                LocalDate.of(2026, 3, 9)
        ).forEach(result::add);
        return Set.copyOf(result);
    }

    /** Имитация результата RatePeriodResolver для Васи: 2 сегмента, historyCost=6048, 9 дней под ставками. */
    private RatePeriodResolver.Result vasyaRateResult() {
        // Сегмент 70р × 2 дня × 0.9 share = 1008
        // Сегмент 100р × 7 дней × 0.9 share = 5040
        // Итого historyCost = 6048
        var seg70 = new RatePeriodResolver.RateSegment(new BigDecimal("70"), 2, SHARE);
        var seg100 = new RatePeriodResolver.RateSegment(new BigDecimal("100"), 7, SHARE);
        return new RatePeriodResolver.Result(List.of(seg70, seg100), 9);
    }

    @Test
    void vasyaScenario_externalNotFixPrice_costIs31968() {
        var result = calc.calculate(
                "external",
                false,                       // not fixPrice
                false,                       // not В/Вк/Г
                PLANNED_RATE,
                SHARE,
                LocalDate.of(2026, 1, 1),    // ПФС открыта 1.01
                null,                        // открытая правая граница
                vasyaRateResult(),
                workingDays
        );

        assertNotNull(result.cost(), "Для external/не fixPrice/не спец.формата cost не null");
        assertEquals(0, new BigDecimal("31968.0").compareTo(result.cost()),
                "Эталон Васи: cost = 31968");
        assertEquals(54, result.psnWorkDays(), "Рабочих дней ПФС в Q1 = 54");
    }

    @Test
    void internalPosition_costIsNull() {
        var result = calc.calculate(
                "internal", false, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 1, 1), null,
                vasyaRateResult(), workingDays
        );

        assertNull(result.cost(), "internal → cost = null");
        assertEquals(54, result.psnWorkDays(),
                "psnWorkDays считается всё равно — нужен для work_days");
    }

    @Test
    void fixPrice_costIsNull() {
        var result = calc.calculate(
                "external", true /* fixPrice */, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 1, 1), null,
                vasyaRateResult(), workingDays
        );

        assertNull(result.cost(), "fixPrice=true → cost = null");
        assertEquals(54, result.psnWorkDays());
    }

    @Test
    void specialEngagementFormat_costIsNull() {
        var result = calc.calculate(
                "external", false, true /* В/Вк/Г */,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 1, 1), null,
                vasyaRateResult(), workingDays
        );

        assertNull(result.cost(), "Спец. формат вовлечения → cost = null");
        assertEquals(54, result.psnWorkDays());
    }

    @Test
    void emptyRateHistory_onlyPlannedRatePart() {
        // Нет фактических ставок → cost = plan only
        // planWorkDays = 54 - 0 = 54
        // planCost = 54 × 8 × 80 × 0.9 = 31104
        var result = calc.calculate(
                "external", false, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 1, 1), null,
                RatePeriodResolver.Result.empty(),
                workingDays
        );

        assertEquals(0, new BigDecimal("31104.0").compareTo(result.cost()),
                "Без истории ставок: 54 × 8 × 80 × 0.9 = 31104");
    }

    @Test
    void fullPeriodCoveredByHistory_planPartIsZero() {
        // История покрывает все 54 рабочих дня ПФС
        // → planWorkDays = 0, planCost = 0
        // → cost = historyCost
        var seg = new RatePeriodResolver.RateSegment(new BigDecimal("100"), 54, SHARE);
        var fullCoverage = new RatePeriodResolver.Result(List.of(seg), 54);

        // historyCost = 100 × 54 × 8 × 0.9 = 38 880
        var result = calc.calculate(
                "external", false, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 1, 1), null,
                fullCoverage, workingDays
        );

        assertEquals(0, new BigDecimal("38880.0").compareTo(result.cost()));
    }

    @Test
    void nullPlannedRate_planPartIsZero() {
        // plannedRate = null → плановая часть не считается, остаётся только historyCost
        var result = calc.calculate(
                "external", false, false,
                null /* plannedRate */, SHARE,
                LocalDate.of(2026, 1, 1), null,
                vasyaRateResult(), workingDays
        );

        // Только historyCost = 6048, plan = 0
        assertEquals(0, new BigDecimal("6048.0").compareTo(result.cost()),
                "plannedRate=null → cost = historyCost");
    }

    @Test
    void zeroPlannedRate_planPartIsZero() {
        var result = calc.calculate(
                "external", false, false,
                BigDecimal.ZERO, SHARE,
                LocalDate.of(2026, 1, 1), null,
                vasyaRateResult(), workingDays
        );

        assertEquals(0, new BigDecimal("6048.0").compareTo(result.cost()));
    }

    @Test
    void psnShorterThanPeriod_planDaysReducedAccordingly() {
        // ПФС живёт только февраль (19 рабочих дней)
        // История ставок 9 дней (как у Васи)
        // planWorkDays = 19 - 9 = 10
        // planCost = 10 × 8 × 80 × 0.9 = 5760
        // cost = 6048 + 5760 = 11808
        var result = calc.calculate(
                "external", false, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                vasyaRateResult(), workingDays
        );

        assertEquals(19, result.psnWorkDays());
        assertEquals(0, new BigDecimal("11808.0").compareTo(result.cost()));
    }

    @Test
    void rateResultMoreDaysThanPsn_planPartClampedToZero() {
        // Защита от мусорных данных: если резолвер вернул больше дней чем есть в ПФС
        // → planWorkDays clamp до 0, cost = historyCost
        var seg = new RatePeriodResolver.RateSegment(new BigDecimal("100"), 100, SHARE);
        var weirdResult = new RatePeriodResolver.Result(List.of(seg), 100);

        var result = calc.calculate(
                "external", false, false,
                PLANNED_RATE, SHARE,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),  // 19 рабочих дней
                weirdResult, workingDays
        );

        // historyCost = 100 × 100 × 8 × 0.9 = 72000 (это просто что говорит сегмент)
        // planCost = 0 (clamp)
        assertEquals(0, new BigDecimal("72000.0").compareTo(result.cost()));
    }

    @Test
    void nullPsnStartDate_psnWorkDaysIsZero() {
        var result = calc.calculate(
                "external", false, false,
                PLANNED_RATE, SHARE,
                null, null,
                RatePeriodResolver.Result.empty(), workingDays
        );

        assertEquals(0, result.psnWorkDays());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.cost()));
    }
}
