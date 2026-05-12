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

/**
 * Тесты для {@link PsnPositionCountCalculator}.
 *
 * <p>Центральный кейс — пример Васи из ТЗ 3.4.1:
 * <pre>
 *   provided                        = 9/54 × 0.9 = 0.15
 *   external_provided               = 0.15
 *   external_provided_no_fix_price  = 0.15
 *   total                           = 54/54 × 0.9 = 0.90
 * </pre>
 */
class PsnPositionCountCalculatorTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);
    private static final BigDecimal SHARE = new BigDecimal("0.9");
    private static final long RESOURCE_ID = 1001L;

    private PsnPositionCountCalculator calc;
    private WorkingDaysCalculator workingDays;

    @BeforeEach
    void setup() {
        calc = new PsnPositionCountCalculator();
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

    @Test
    void vasyaScenario_externalNotFixPrice_returnsExpectedCounts() {
        // ПФС: external, не fixPrice, share=0.9, открыта с 1.01
        // Назначение Васи: provided, период обеспечения 15.02-1.03 = 9 рабочих дней
        var vasyaAssignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "external",
                false,                              // не fixPrice
                SHARE,
                LocalDate.of(2026, 1, 1),
                null,                               // открытая правая граница ПФС
                List.of(vasyaAssignment),
                workingDays
        );

        assertCount("0.15", result.provided(), "provided_position_count = 9/54 × 0.9");
        assertCount("0.15", result.externalProvided(), "external_provided = 9/54 × 0.9 (positionType=external)");
        assertCount("0.15", result.externalProvidedNoFixPrice(), "external_no_fix = 9/54 × 0.9 (external + !fixPrice)");
        assertCount("0.9", result.total(), "total = 54/54 × 0.9 (вся ПФС открыта весь период)");
    }

    @Test
    void internalPosition_externalCountsAreZero() {
        // Та же ситуация, но positionType=internal
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "internal", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(assignment), workingDays
        );

        assertCount("0.15", result.provided(), "provided считается для всех типов");
        assertCount("0", result.externalProvided(), "internal → 0");
        assertCount("0", result.externalProvidedNoFixPrice(), "internal → 0");
        assertCount("0.9", result.total());
    }

    @Test
    void externalFixPrice_noFixPriceCountIsZero() {
        // external + fixPrice=true → external_no_fix = 0, но external_provided остаётся
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "external", true /* fixPrice */, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(assignment), workingDays
        );

        assertCount("0.15", result.provided());
        assertCount("0.15", result.externalProvided(), "external_provided не зависит от fixPrice");
        assertCount("0", result.externalProvidedNoFixPrice(), "fixPrice=true → 0");
        assertCount("0.9", result.total());
    }

    @Test
    void closedAssignment_countsAsProvided() {
        // Статус closed тоже идёт в provided_position_count
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "closed",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(assignment), workingDays
        );

        assertCount("0.15", result.provided(), "closed считается как provided");
    }

    @Test
    void draftOrNeedAssignment_notCountedAsProvided_butCountedInTotal() {
        // draft и need в provided не идут, но в total идут (если не archive)
        var draftAssignment = new PsnAssignmentInfo(
                RESOURCE_ID, "draft",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(draftAssignment), workingDays
        );

        assertCount("0", result.provided(), "draft → не provided");
        assertCount("0", result.externalProvided());
        assertCount("0", result.externalProvidedNoFixPrice());
        assertCount("0.9", result.total(),
                "draft не archive → total считается по дням ПФС");
    }

    @Test
    void onlyArchiveAssignments_totalIsZero() {
        // Только archive-назначения → total = 0, остальные тоже 0
        var archived = new PsnAssignmentInfo(
                RESOURCE_ID, "archive",
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(archived), workingDays
        );

        assertCount("0", result.provided());
        assertCount("0", result.externalProvided());
        assertCount("0", result.externalProvidedNoFixPrice());
        assertCount("0", result.total(),
                "Все назначения archive → total = 0");
    }

    @Test
    void noAssignments_totalIsZero() {
        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(), workingDays
        );

        assertCount("0", result.provided());
        assertCount("0", result.externalProvided());
        assertCount("0", result.externalProvidedNoFixPrice());
        assertCount("0", result.total(), "Без назначений total = 0");
    }

    @Test
    void psnLifeIsShorterThanPeriod_totalReflectsPsnDays() {
        // ПФС живёт только в феврале (19 рабочих дней из 54 в Q1)
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                List.of(assignment), workingDays
        );

        // provided: 19/54 × 0.9 = 0.3166...
        assertCount("0.3167", result.provided());
        // total: 19/54 × 0.9 = 0.3166...
        assertCount("0.3167", result.total());
    }

    @Test
    void twoProvidedAssignmentsSummed() {
        // Два провайдед на одной ПФС: 16-17.02 (2 дня) + 18.02-20.02 (3 дня) = 5 дней
        // Из 54 рабочих дней в периоде → 5/54 × 0.9
        var a1 = new PsnAssignmentInfo(
                1001L, "provided",
                LocalDate.of(2026, 2, 16), LocalDate.of(2026, 2, 17),
                SHARE
        );
        var a2 = new PsnAssignmentInfo(
                1002L, "provided",
                LocalDate.of(2026, 2, 18), LocalDate.of(2026, 2, 20),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(a1, a2), workingDays
        );

        // 5/54 × 0.9 = 0.0833...
        assertCount("0.0833", result.provided());
    }

    @Test
    void assignmentExtendingBeyondPeriod_isClippedToPeriod() {
        // Назначение с 1.03 по 31.12 — обрезаем по концу периода 30.03
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 12, 31),
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(assignment), workingDays
        );

        // Март 2026: 20 рабочих дней из 54 в Q1
        // 20/54 × 0.9 = 0.3333...
        assertCount("0.3333", result.provided());
    }

    @Test
    void assignmentOpenEnd_clippedByPeriodEnd() {
        // Открытая граница назначения (endDate=null) → подставляем конец периода
        var assignment = new PsnAssignmentInfo(
                RESOURCE_ID, "provided",
                LocalDate.of(2026, 3, 1), null,
                SHARE
        );

        var result = calc.calculate(
                "external", false, SHARE,
                LocalDate.of(2026, 1, 1), null,
                List.of(assignment), workingDays
        );

        // 1.03-30.03 = 20 рабочих дней
        assertCount("0.3333", result.provided());
    }

    private static void assertCount(String expected, BigDecimal actual, String message) {
        // compareTo чтобы игнорировать разный scale в одинаковых числах
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "%s: ожидали %s, получили %s".formatted(message, expected, actual));
    }

    private static void assertCount(String expected, BigDecimal actual) {
        assertCount(expected, actual, "");
    }
}
