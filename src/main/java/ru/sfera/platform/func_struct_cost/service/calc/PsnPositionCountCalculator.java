package ru.sfera.platform.func_struct_cost.service.calc;

import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Калькулятор четырёх полей численности ПФС (ТЗ POST 3.4.1, атр. 20—23):
 * <ul>
 *   <li>{@code provided_position_count} — численность обеспечено;</li>
 *   <li>{@code external_provided_position_count} — внешние обеспечено;</li>
 *   <li>{@code external_provided_position_no_fix_price_count} — внешние без фикс-прайс;</li>
 *   <li>{@code total_position_count} — численность всего.</li>
 * </ul>
 *
 * <p><b>Формулы:</b>
 * <pre>
 * provided = (Σ workDays(assignment ∩ period) / periodWorkDays) × share
 *   где assignment — в статусе provided/closed, периоды пересекаются с расчётным
 *
 * external_provided          = provided, если positionType=external; иначе 0
 * external_provided_no_fix   = provided, если positionType=external AND fixPrice=false; иначе 0
 *
 * total = (workDays(funcPosition ∩ period) / periodWorkDays) × share
 *   если у ПФС есть хотя бы одно non-archive назначение, пересекающее период;
 *   иначе 0
 * </pre>
 *
 * <p><b>Эталонный сценарий (пример Васи, ТЗ 3.4.1):</b>
 * <pre>
 *   period: 01.01-30.03.2026, periodWorkDays = 54
 *   ПФС: startDate=01.01, endDate=null, share=0.9,
 *        positionType=external, fixPrice=false
 *   assignment: provided, 15.02-01.03 (9 рабочих дней)
 *   →
 *   provided                          = 9/54 × 0.9 = 0.15
 *   external_provided                 = 0.15
 *   external_provided_no_fix_price    = 0.15
 *   total                             = 54/54 × 0.9 = 0.9
 * </pre>
 *
 * <p>Используется в {@code PluginFuncStructureCalcService} при сборке строки
 * {@link ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost}
 * для каждой ПФС.
 */
@Slf4j
@org.springframework.stereotype.Component
public final class PsnPositionCountCalculator {

    /**
     * Точности расчёта.
     *
     * <p>{@link #INTERMEDIATE_SCALE} — для промежуточных вычислений (деление,
     * до умножения на {@code share}). Высокая, чтобы каждое отдельное округление
     * не вносило ошибку, которая потом накопится при умножении.
     *
     * <p>{@link #RESULT_SCALE} — финальное округление перед возвратом.
     * В БД поля {@code *_position_count} имеют тип {@code numeric(19, 2)};
     * scale=4 для возврата даёт запас на случай, если кто-то наверху
     * (агрегация по командам/кластерам/стримам) сделает ещё одно умножение.
     *
     * <p><b>Важно:</b> округлять <i>только один раз</i>, в самом конце.
     * Если делать ratio→округление→умножение→округление — последняя цифра
     * «уходит». Пример: 20/54 × 0.9 истинно = 0.333…, но если ratio
     * сначала округлить до 4 знаков (0.3704), то 0.3704 × 0.9 = 0.33336 → 0.3334.
     */
    private static final int INTERMEDIATE_SCALE = 10;
    private static final int RESULT_SCALE = 4;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    /** Статусы назначений, попадающие в {@code provided_position_count} и его варианты. */
    private static final Set<String> PROVIDED_STATUSES = Set.of("provided", "closed");

    /** Статус, исключающий назначение из {@code total_position_count}. */
    private static final String ARCHIVE_STATUS = "archive";

    private static final String EXTERNAL = "external";

    /**
     * Результат расчёта 4 полей численности для одной ПФС.
     *
     * <p>Все поля {@link BigDecimal}; могут быть {@code 0}, но никогда не {@code null}.
     */
    public record PositionCounts(
            BigDecimal provided,
            BigDecimal externalProvided,
            BigDecimal externalProvidedNoFixPrice,
            BigDecimal total
    ) {
        public static PositionCounts zeros() {
            return new PositionCounts(
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    /**
     * Рассчитывает 4 поля численности для одной ПФС.
     *
     * @param positionType  значение {@code funcPosition.positionType}: {@code "internal"} или {@code "external"}
     * @param fixPrice      значение {@code funcPosition.fixPrice} ({@code false} = не фикс-прайс)
     * @param share         {@code funcPosition.share}
     * @param psnStartDate  {@code funcPosition.startDate}
     * @param psnEndDate    {@code funcPosition.endDate} ({@code null} — открытая граница)
     * @param assignments   все назначения на ПФС (internal/external), любых статусов;
     *                      фильтрация по статусу делается внутри
     * @param workingDays   калькулятор рабочих дней расчётного периода
     * @return структура с 4 полями; гарантировано без {@code null}
     */
    public PositionCounts calculate(
            String positionType,
            boolean fixPrice,
            BigDecimal share,
            LocalDate psnStartDate,
            LocalDate psnEndDate,
            List<PsnAssignmentInfo> assignments,
            WorkingDaysCalculator workingDays
    ) {
        Objects.requireNonNull(share, "share");
        Objects.requireNonNull(workingDays, "workingDays");
        if (assignments == null) {
            assignments = List.of();
        }

        int periodWorkDays = workingDays.totalWorkingDaysInPeriod();
        if (periodWorkDays == 0) {
            log.debug("В расчётном периоде 0 рабочих дней — все численности нулевые");
            return PositionCounts.zeros();
        }

        // provided_position_count: сумма рабочих дней по назначениям в provided/closed
        int providedWorkDays = sumProvidedAssignmentWorkDays(assignments, workingDays);
        BigDecimal provided = ratio(providedWorkDays, periodWorkDays).multiply(share);

        boolean isExternal = EXTERNAL.equals(positionType);
        BigDecimal externalProvided = isExternal ? provided : BigDecimal.ZERO;
        BigDecimal externalProvidedNoFixPrice =
                (isExternal && !fixPrice) ? provided : BigDecimal.ZERO;

        // total_position_count: считаем по дням ПФС, если есть хоть одно non-archive назначение
        BigDecimal total = calculateTotal(
                psnStartDate, psnEndDate, share, periodWorkDays, assignments, workingDays);

        return new PositionCounts(
                normalize(provided),
                normalize(externalProvided),
                normalize(externalProvidedNoFixPrice),
                normalize(total)
        );
    }

    /**
     * Σ рабочих_дней(каждое provided/closed-назначение ∩ период расчёта).
     */
    private static int sumProvidedAssignmentWorkDays(
            List<PsnAssignmentInfo> assignments,
            WorkingDaysCalculator workingDays
    ) {
        int sum = 0;
        for (PsnAssignmentInfo a : assignments) {
            if (!PROVIDED_STATUSES.contains(a.status())) {
                continue;
            }
            LocalDate end = a.periodEnd() != null ? a.periodEnd() : workingDays.periodEnd();
            int days = workingDays.workingDaysBetween(a.periodStart(), end);
            sum += days;
        }
        return sum;
    }

    /**
     * Расчёт {@code total_position_count}.
     *
     * <p>ТЗ: «Учитываются назначения (internal, external) в статусах, кроме archive,
     * если их даты (startDate-endDate) входят в расчётный период. Если позиция
     * не попадает под условия — 0. Иначе — формула по дням ПФС».
     */
    private static BigDecimal calculateTotal(
            LocalDate psnStartDate,
            LocalDate psnEndDate,
            BigDecimal share,
            int periodWorkDays,
            List<PsnAssignmentInfo> assignments,
            WorkingDaysCalculator workingDays
    ) {
        if (psnStartDate == null) {
            // ПФС без дат — ничего не считаем
            return BigDecimal.ZERO;
        }
        boolean hasActiveAssignment = assignments.stream()
                .filter(a -> !ARCHIVE_STATUS.equals(a.status()))
                .anyMatch(a -> assignmentOverlapsPeriod(a, workingDays));
        if (!hasActiveAssignment) {
            return BigDecimal.ZERO;
        }

        LocalDate end = psnEndDate != null ? psnEndDate : workingDays.periodEnd();
        int psnWorkDays = workingDays.workingDaysBetween(psnStartDate, end);
        return ratio(psnWorkDays, periodWorkDays).multiply(share);
    }

    /**
     * Проверка пересечения периода обеспечения назначения с расчётным периодом.
     * Учитывает открытую правую границу ({@code periodEnd=null}).
     */
    private static boolean assignmentOverlapsPeriod(
            PsnAssignmentInfo a,
            WorkingDaysCalculator workingDays
    ) {
        LocalDate aEnd = a.periodEnd() != null ? a.periodEnd() : workingDays.periodEnd();
        // Пересечение [a.start..aEnd] и [period.start..period.end]:
        // существует, если a.start <= period.end AND aEnd >= period.start
        return !a.periodStart().isAfter(workingDays.periodEnd())
                && !aEnd.isBefore(workingDays.periodStart());
    }

    private static BigDecimal ratio(int numerator, int denominator) {
        if (denominator == 0) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(numerator).divide(
                new BigDecimal(denominator), INTERMEDIATE_SCALE, ROUNDING);
    }

    /** Финальное округление перед записью в БД / отдачей наверх. */
    private static BigDecimal normalize(BigDecimal value) {
        return value.setScale(RESULT_SCALE, ROUNDING);
    }
}
