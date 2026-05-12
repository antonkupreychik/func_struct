package ru.sfera.platform.func_struct_cost.service.calc;

import ru.sfera.platform.func_struct_cost.service.FuncStructureCostCalendarService;
import ru.sfera.platform.team.api.finances.model.dto.Day;
import ru.sfera.platform.team.api.finances.model.dto.Month;

import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Калькулятор рабочих дней в рамках одного расчёта стоимости.
 *
 * <p>Один раз ходит в производственный календарь за non-working-днями
 * на ВЕСЬ расчётный период, далее все вопросы «сколько рабочих дней
 * в подпериоде [a..b]» решаются локально через {@link Set} non-working-дат.
 *
 * <p>Раньше на каждую ПФС шёл отдельный REST-вызов; для расчёта стрима
 * это могло быть сотни вызовов. Теперь — один на весь расчёт.
 *
 * <p>Объект иммутабельный, потокобезопасный (после построения),
 * создаётся фабрикой {@link #forPeriod(FuncStructureCostCalendarService, LocalDate, LocalDate)}.
 */
public final class WorkingDaysCalculator {

    private final LocalDate periodStart;
    private final LocalDate periodEnd;
    private final Set<LocalDate> nonWorkingDates;

    private WorkingDaysCalculator(LocalDate periodStart,
                                   LocalDate periodEnd,
                                   Set<LocalDate> nonWorkingDates) {
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.nonWorkingDates = nonWorkingDates;
    }

    /**
     * Фабрика для прод-кода. Делает один REST-запрос в календарь
     * и кэширует non-working дни на весь период.
     */
    public static WorkingDaysCalculator forPeriod(FuncStructureCostCalendarService calendarService,
                                                   LocalDate periodStart,
                                                   LocalDate periodEnd) {
        Objects.requireNonNull(calendarService, "calendarService");
        Objects.requireNonNull(periodStart, "periodStart");
        Objects.requireNonNull(periodEnd, "periodEnd");
        if (periodStart.isAfter(periodEnd)) {
            throw new IllegalArgumentException(
                    "periodStart=%s после periodEnd=%s".formatted(periodStart, periodEnd));
        }
        List<Month> months = calendarService.getNonWorkingDays(periodStart, periodEnd);
        Set<LocalDate> nonWorking = extractNonWorking(months);
        return new WorkingDaysCalculator(periodStart, periodEnd, nonWorking);
    }

    /**
     * Фабрика для тестов: позволяет напрямую задать set non-working-дат.
     */
    public static WorkingDaysCalculator of(LocalDate periodStart,
                                            LocalDate periodEnd,
                                            Set<LocalDate> nonWorkingDates) {
        return new WorkingDaysCalculator(
                Objects.requireNonNull(periodStart),
                Objects.requireNonNull(periodEnd),
                Set.copyOf(Objects.requireNonNull(nonWorkingDates))
        );
    }

    /**
     * Количество рабочих дней в полуоткрытом [from..to] (обе границы включительно).
     *
     * <p>Если [from..to] выходит за границы расчётного периода — обрезается.
     * Если from > to после обрезки — возвращается 0 (пустое пересечение).
     */
    public int workingDaysBetween(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            return 0;
        }
        LocalDate start = from.isBefore(periodStart) ? periodStart : from;
        LocalDate end = to.isAfter(periodEnd) ? periodEnd : to;
        if (start.isAfter(end)) {
            return 0;
        }
        return (int) start.datesUntil(end.plusDays(1))
                .filter(date -> !nonWorkingDates.contains(date))
                .count();
    }

    /**
     * Количество рабочих дней во всём расчётном периоде [periodStart..periodEnd].
     * Используется в формулах численности как делитель ({@code periodWorkDays}).
     */
    public int totalWorkingDaysInPeriod() {
        return workingDaysBetween(periodStart, periodEnd);
    }

    public LocalDate periodStart() {
        return periodStart;
    }

    public LocalDate periodEnd() {
        return periodEnd;
    }

    public Set<LocalDate> nonWorkingDates() {
        return Collections.unmodifiableSet(nonWorkingDates);
    }

    private static Set<LocalDate> extractNonWorking(List<Month> months) {
        Set<LocalDate> result = new HashSet<>();
        if (months == null) {
            return result;
        }
        for (Month month : months) {
            if (month == null || month.getDays() == null) {
                continue;
            }
            for (Day day : month.getDays()) {
                if (day != null && day.getDate() != null && Boolean.FALSE.equals(day.getIsWorking())) {
                    result.add(day.getDate());
                }
            }
        }
        return result;
    }
}