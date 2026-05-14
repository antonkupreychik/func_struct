package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.service.FuncStructureCostCalendarService;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit-тесты для {@link WorkingDaysCalculator}.
 *
 * <p>Опорный сценарий — пример Васи из ТЗ POST 3.4.1:
 * период 01.01.2026 — 30.03.2026, всего 89 календарных дней,
 * 35 выходных, <b>54 рабочих дня</b>.
 */
class WorkingDaysCalculatorTest {

    /**
     * Производственный календарь РФ 2026 (выходные + праздничные дни)
     * для периода 01.01.2026 - 30.03.2026.
     *
     * <p>Январские праздники: 1-8.
     * <p>Февральские: 23.
     * <p>Мартовские: 8 (попадает на воскресенье, перенос на 9-е).
     *
     * <p>Сборка: все субботы + все воскресенья в периоде, плюс праздники,
     * минус рабочие субботы (если бы были).
     */
    private static Set<LocalDate> RU_2026_Q1_NON_WORKING = buildRu2026Q1NonWorking();

    private static Set<LocalDate> buildRu2026Q1NonWorking() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 3, 30);
        // Все субботы и воскресенья
        Set<LocalDate> weekend = from.datesUntil(to.plusDays(1))
                .filter(d -> d.getDayOfWeek().getValue() >= 6)
                .collect(Collectors.toSet());
        // Доп. праздники (не пересекающиеся с выходными):
        // 1.01 (Чт), 2.01 (Пт), 5.01 (Пн), 6.01 (Вт), 7.01 (Ср), 8.01 (Чт), 9.01 (Пт)
        // 23.02 (Пн)
        // 8 марта 2026 — Вс (уже выходной), 9 марта — Пн (перенос)
        Stream.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 5),
                LocalDate.of(2026, 1, 6),
                LocalDate.of(2026, 1, 7),
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 1, 9),
                LocalDate.of(2026, 2, 23),
                LocalDate.of(2026, 3, 9)
        ).forEach(weekend::add);
        return Set.copyOf(weekend);
    }

    @Test
    void vasyaScenario_totalWorkingDaysInPeriod_returns54() {
        // ТЗ пример Васи: период 1.01-30.03.2026, 54 рабочих дня
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 30),
                RU_2026_Q1_NON_WORKING
        );

        assertEquals(54, calc.totalWorkingDaysInPeriod(),
                "Должно совпасть с примером Васи: 54 рабочих дня в периоде");
    }

    @Test
    void vasyaScenario_rate70_period_15to17_february_2026_returns2() {
        // ТЗ пример: ставка 70р действует 15.02 (Вс) — 17.02 (Вт)
        // Из них рабочих: 16.02 (Пн), 17.02 (Вт) — итого 2
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 30),
                RU_2026_Q1_NON_WORKING
        );

        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 2, 15),
                LocalDate.of(2026, 2, 17)
        );

        assertEquals(2, days, "С 15.02.2026 (Вс) по 17.02.2026 — 2 рабочих дня (16 и 17 февраля)");
    }

    @Test
    void vasyaScenario_rate100_period_18february_to_1march_2026_returns7() {
        // ТЗ пример: ставка 100р действует 18.02 — 1.03.2026
        // 18, 19, 20, 24, 25, 26, 27 февраля — рабочие = 7
        // (21, 22 — выходные; 23 — праздник; 28 февраля — Сб; 1 марта — Вс)
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 30),
                RU_2026_Q1_NON_WORKING
        );

        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 2, 18),
                LocalDate.of(2026, 3, 1)
        );

        assertEquals(7, days, "С 18.02.2026 по 1.03.2026 — 7 рабочих дней");
    }

    @Test
    void rangeExtendingBeforePeriodStart_isClipped() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 2, 28),
                Set.of() // все дни рабочие в этом мини-сценарии
        );

        // Запрос с 1.01 — должен обрезаться до 1.02
        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 2, 28)
        );

        assertEquals(28, days);
    }

    @Test
    void rangeExtendingAfterPeriodEnd_isClipped() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 2, 28),
                Set.of()
        );

        // Запрос до 31.12 — должен обрезаться до 28.02
        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 12, 31)
        );

        assertEquals(28, days);
    }

    @Test
    void rangeFullyBeforePeriod_returns0() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 30),
                Set.of()
        );

        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31)
        );

        assertEquals(0, days, "Период полностью вне расчётного — 0 рабочих дней");
    }

    @Test
    void rangeFullyAfterPeriod_returns0() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 30),
                Set.of()
        );

        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31)
        );

        assertEquals(0, days);
    }

    @Test
    void singleWorkingDay_returns1() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                Set.of() // считаем что 15 января — рабочий
        );

        int days = calc.workingDaysBetween(
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 1, 15)
        );

        assertEquals(1, days);
    }

    @Test
    void singleNonWorkingDay_returns0() {
        LocalDate nonWorking = LocalDate.of(2026, 1, 15);
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                Set.of(nonWorking)
        );

        int days = calc.workingDaysBetween(nonWorking, nonWorking);

        assertEquals(0, days);
    }

    @Test
    void nullDates_return0() {
        WorkingDaysCalculator calc = WorkingDaysCalculator.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                Set.of()
        );

        assertEquals(0, calc.workingDaysBetween(null, LocalDate.of(2026, 6, 1)));
        assertEquals(0, calc.workingDaysBetween(LocalDate.of(2026, 6, 1), null));
        assertEquals(0, calc.workingDaysBetween(null, null));
    }

    @Test
    void forPeriod_throwsOnInvertedDates() {
        // Mock календаря — не должен быть вызван, потому что проверка дат идёт ДО REST.
        FuncStructureCostCalendarService calendarService =
                org.mockito.Mockito.mock(FuncStructureCostCalendarService.class);

        assertThrows(IllegalArgumentException.class, () ->
                WorkingDaysCalculator.forPeriod(
                        calendarService,
                        LocalDate.of(2026, 12, 31),
                        LocalDate.of(2026, 1, 1)
                )
        );

        org.mockito.Mockito.verifyNoInteractions(calendarService);
    }
}
