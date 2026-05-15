package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Тесты для {@link AggregateContribution}.
 *
 * <p>Защищают арифметику ({@code plus}, {@code multiplyCostBy}),
 * контракт «нет null» и factory {@code forPsn(...)}.
 */
class AggregateContributionTest {

    @Test
    void zero_allFieldsAreZero() {
        var c = AggregateContribution.zero();

        assertBd("0", c.cost());
        assertBd("0", c.workDays());
        assertBd("0", c.providedPositionCount());
        assertBd("0", c.externalProvidedPositionCount());
        assertBd("0", c.externalProvidedPositionNoFixPriceCount());
        assertBd("0", c.totalPositionCount());
    }

    @Test
    void constructor_nullsReplacedByZero() {
        // Прямой конструктор с null → должен превратить всё в 0
        var c = new AggregateContribution(null, null, null, null, null, null);

        assertNotNull(c.cost());
        assertBd("0", c.cost());
        assertBd("0", c.workDays());
        assertBd("0", c.providedPositionCount());
        assertBd("0", c.externalProvidedPositionCount());
        assertBd("0", c.externalProvidedPositionNoFixPriceCount());
        assertBd("0", c.totalPositionCount());
    }

    @Test
    void plus_componentWiseSum() {
        var a = new AggregateContribution(
                new BigDecimal("100"), new BigDecimal("10"),
                new BigDecimal("0.1"), new BigDecimal("0.1"),
                new BigDecimal("0.1"), new BigDecimal("0.5"));
        var b = new AggregateContribution(
                new BigDecimal("200"), new BigDecimal("20"),
                new BigDecimal("0.2"), new BigDecimal("0.2"),
                new BigDecimal("0.2"), new BigDecimal("0.3"));

        var sum = a.plus(b);

        assertBd("300", sum.cost());
        assertBd("30", sum.workDays());
        assertBd("0.3", sum.providedPositionCount());
        assertBd("0.3", sum.externalProvidedPositionCount());
        assertBd("0.3", sum.externalProvidedPositionNoFixPriceCount());
        assertBd("0.8", sum.totalPositionCount());
    }

    @Test
    void plus_withZero_returnsOriginal() {
        var c = new AggregateContribution(
                new BigDecimal("31968"), new BigDecimal("48.6"),
                new BigDecimal("0.15"), new BigDecimal("0.15"),
                new BigDecimal("0.15"), new BigDecimal("0.9"));

        var sum = c.plus(AggregateContribution.zero());

        assertBd("31968", sum.cost());
        assertBd("48.6", sum.workDays());
        assertBd("0.9", sum.totalPositionCount());
    }

    @Test
    void multiplyCostBy_onlyTouchesCost_otherFieldsUntouched() {
        // utilization_rate применяется только к cost — work_days и counts
        // суммируются «как есть» (это единицы измерения, не деньги)
        var c = new AggregateContribution(
                new BigDecimal("31968.0"), new BigDecimal("48.6"),
                new BigDecimal("0.15"), new BigDecimal("0.15"),
                new BigDecimal("0.15"), new BigDecimal("0.9"));

        var scaled = c.multiplyCostBy(new BigDecimal("0.92"));

        // cost умножен
        assertBd("29410.56", scaled.cost());
        // остальные — без изменений
        assertBd("48.6", scaled.workDays());
        assertBd("0.15", scaled.providedPositionCount());
        assertBd("0.15", scaled.externalProvidedPositionCount());
        assertBd("0.15", scaled.externalProvidedPositionNoFixPriceCount());
        assertBd("0.9", scaled.totalPositionCount());
    }

    @Test
    void multiplyCostBy_one_isIdentity() {
        var c = new AggregateContribution(
                new BigDecimal("100"), new BigDecimal("10"),
                new BigDecimal("0.1"), new BigDecimal("0.1"),
                new BigDecimal("0.1"), new BigDecimal("0.5"));

        var same = c.multiplyCostBy(BigDecimal.ONE);

        assertBd("100", same.cost());
        assertBd("10", same.workDays());
    }

    @Test
    void forPsn_buildsContributionFromVasyaResults() {
        // Эталон Васи:
        // costResult: cost=31968.0, psnWorkDays=54
        // counts: 0.15/0.15/0.15/0.9
        // share: 0.9
        // → workDays = 54 × 0.9 = 48.6
        var costResult = new PsnCostCalculator.CostResult(new BigDecimal("31968.0"), 54);
        var counts = new PsnPositionCountCalculator.PositionCounts(
                new BigDecimal("0.1500"),
                new BigDecimal("0.1500"),
                new BigDecimal("0.1500"),
                new BigDecimal("0.9000"));

        var contribution = AggregateContribution.forPsn(
                costResult, counts, new BigDecimal("0.9"));

        assertBd("31968.0", contribution.cost());
        assertBd("48.6", contribution.workDays());
        assertBd("0.15", contribution.providedPositionCount());
        assertBd("0.15", contribution.externalProvidedPositionCount());
        assertBd("0.15", contribution.externalProvidedPositionNoFixPriceCount());
        assertBd("0.9", contribution.totalPositionCount());
    }

    @Test
    void forPsn_internalPsn_costIsZero_othersAsIs() {
        // internal → cost = null → в contribution становится 0
        // (для агрегации это эквивалентно)
        var costResult = new PsnCostCalculator.CostResult(null /* cost */, 54);
        var counts = new PsnPositionCountCalculator.PositionCounts(
                new BigDecimal("0.1500"),
                BigDecimal.ZERO, BigDecimal.ZERO,        // internal → external_* = 0
                new BigDecimal("0.9000"));

        var contribution = AggregateContribution.forPsn(
                costResult, counts, new BigDecimal("0.9"));

        assertBd("0", contribution.cost(),
                "internal cost=null → 0 в контрибьюшене");
        assertBd("48.6", contribution.workDays());
        assertBd("0.15", contribution.providedPositionCount());
        assertBd("0", contribution.externalProvidedPositionCount());
        assertBd("0.9", contribution.totalPositionCount());
    }

    @Test
    void forPsn_zeroPsnWorkDays_workDaysAlsoZero() {
        // ПФС вне периода: psnWorkDays=0 → workDays = 0 × share = 0
        var costResult = new PsnCostCalculator.CostResult(BigDecimal.ZERO, 0);
        var counts = PsnPositionCountCalculator.PositionCounts.zeros();

        var contribution = AggregateContribution.forPsn(
                costResult, counts, new BigDecimal("0.9"));

        assertBd("0", contribution.cost());
        assertBd("0", contribution.workDays());
        assertBd("0", contribution.totalPositionCount());
    }

    @Test
    void aggregation_twoPsnsAndUtilization_combinedCorrectly() {
        // Сценарий «небольшая команда»:
        // ПФС1 (Вася, external): cost=31968, workDays=48.6, total=0.9
        // ПФС2 (Петя, internal): cost=0,     workDays=48.6, total=0.9
        // Сумма прямых ПФС: cost=31968, workDays=97.2, total=1.8
        // После util=0.92: cost=31968×0.92=29410.56
        var vasya = new AggregateContribution(
                new BigDecimal("31968"), new BigDecimal("48.6"),
                new BigDecimal("0.15"), new BigDecimal("0.15"),
                new BigDecimal("0.15"), new BigDecimal("0.9"));
        var petya = new AggregateContribution(
                BigDecimal.ZERO, new BigDecimal("48.6"),
                new BigDecimal("0.15"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("0.9"));

        var teamRaw = vasya.plus(petya);
        var teamFinal = teamRaw.multiplyCostBy(new BigDecimal("0.92"));

        // cost = (31968 + 0) × 0.92 = 29410.56
        assertBd("29410.56", teamFinal.cost());
        // work_days = 48.6 + 48.6 = 97.2 (util не применяется)
        assertBd("97.2", teamFinal.workDays());
        // provided = 0.15 + 0.15 = 0.3
        assertBd("0.3", teamFinal.providedPositionCount());
        // external_provided = 0.15 + 0 = 0.15 (Петя internal не вносит)
        assertBd("0.15", teamFinal.externalProvidedPositionCount());
        // total = 0.9 + 0.9 = 1.8
        assertBd("1.8", teamFinal.totalPositionCount());
    }

    /** Sign-blind BigDecimal-сравнение, игнорирует разный scale. */
    private static void assertBd(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "ожидали %s, получили %s".formatted(expected, actual));
    }

    private static void assertBd(String expected, BigDecimal actual, String hint) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "%s: ожидали %s, получили %s".formatted(hint, expected, actual));
    }
}
