package ru.sfera.platform.func_struct_cost.service.calc;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.sfera.platform.func_struct_cost.model.entity.JpaRateChangeHistory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Сопоставляет историю ставок ПФС с периодами обеспечения внешних назначений
 * и разрезает её на «активные сегменты» — куски времени, в которые
 * на ПФС одновременно была <i>зафиксированная фактическая ставка</i>
 * и <i>обеспеченный ресурс</i>.
 *
 * <p>Алгоритм соответствует ТЗ POST 3.4.1, шаги 2.1 — 2.5.
 *
 * <p>Логика для каждой записи истории ставок:
 * <ol>
 *   <li>По {@code resource_id} найти назначение на ПФС с тем же ресурсом.
 *       Если нет — запись отбрасывается.</li>
 *   <li>Вычислить пересечение трёх интервалов:
 *       <ul>
 *           <li>период расчёта;</li>
 *           <li>период действия ставки;</li>
 *           <li>период обеспечения назначения.</li>
 *       </ul>
 *       Открытые правые границы ({@code null}) подставляются концом расчётного
 *       периода.</li>
 *   <li>Если пересечение пустое или нет рабочих дней — отбрасываем.</li>
 *   <li>Иначе — сегмент со ставкой, числом рабочих дней и {@code share}
 *       соответствующего назначения.</li>
 * </ol>
 *
 * <p>Пример Васи из ТЗ:
 * <pre>
 *   period: 01.01.2026 — 30.03.2026
 *   ПФС: PSN-1, share=0.9
 *   external assignment R1: period 15.02 — 01.03, share=0.9
 *   history:
 *     [01.01..13.02] 50р R1  → пересечение с обеспечением пусто, отброшен
 *     [14.02..17.02] 70р R1  → 15-17.02, 2 рабочих дня, сегмент (70, 2, 0.9)
 *     [18.02..01.03] 100р R1 → 18.02-01.03, 7 рабочих дней, сегмент (100, 7, 0.9)
 *   totalDays = 9
 *   sum(rate*days*8*share) = 70*2*8*0.9 + 100*7*8*0.9 = 6048
 * </pre>
 */
@Slf4j
@Component
public final class RatePeriodResolver {

    public record AssignmentInfo(
            Long resourceId,
            LocalDate periodStart,
            LocalDate periodEnd,
            BigDecimal share
    ) {
        public AssignmentInfo {
            Objects.requireNonNull(resourceId, "resourceId");
            Objects.requireNonNull(periodStart, "periodStart");
            Objects.requireNonNull(share, "share");
        }
    }

    public record RateSegment(
            BigDecimal rate,
            int workingDays,
            BigDecimal share
    ) {}

    public record Result(
            List<RateSegment> activeSegments,
            int totalWorkingDaysUnderRates
    ) {
        public Result {
            activeSegments = List.copyOf(activeSegments);
        }

        public static Result empty() {
            return new Result(Collections.emptyList(), 0);
        }

        /**
         * Сумма стоимости по всем активным сегментам:
         * {@code Σ (rate_i * workingDays_i * 8 * share_i)}.
         */
        public BigDecimal historyCost() {
            return activeSegments.stream()
                    .map(s -> s.rate()
                            .multiply(BigDecimal.valueOf(s.workingDays()))
                            .multiply(BigDecimal.valueOf(8))
                            .multiply(s.share()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    public Result resolve(
            List<JpaRateChangeHistory> history,
            List<PsnAssignmentInfo> externalAssignments,
            WorkingDaysCalculator workingDays
    ) {
        Objects.requireNonNull(workingDays, "workingDays");
        if (history == null || history.isEmpty()) {
            return Result.empty();
        }
        if (externalAssignments == null || externalAssignments.isEmpty()) {
            return Result.empty();
        }

        Map<Long, PsnAssignmentInfo> byResource = buildAssignmentIndex(externalAssignments);
        if (byResource.isEmpty()) {
            return Result.empty();
        }

        List<RateSegment> segments = new ArrayList<>();
        int totalDays = 0;

        for (JpaRateChangeHistory record : history) {
            if (record.getResourceId() == null) {
                log.debug("Запись истории {} без resource_id — пропускаем", record.getId());
                continue;
            }
            PsnAssignmentInfo assignment = byResource.get(record.getResourceId());
            if (assignment == null) {
                log.debug("Запись истории {} с resource_id={} не имеет соответствующего external — пропускаем",
                        record.getId(), record.getResourceId());
                continue;
            }

            LocalDate intersectStart = maxOf(record.getStartDate(), assignment.periodStart());
            LocalDate intersectEnd = minOf(
                    nullSafeEnd(record.getEndDate(), workingDays.periodEnd()),
                    nullSafeEnd(assignment.periodEnd(), workingDays.periodEnd())
            );

            if (intersectStart.isAfter(intersectEnd)) {
                continue;
            }

            int days = workingDays.workingDaysBetween(intersectStart, intersectEnd);
            if (days == 0) {
                continue;
            }

            segments.add(new RateSegment(record.getRate(), days, assignment.share()));
            totalDays += days;
        }

        return new Result(segments, totalDays);
    }

    private static Map<Long, PsnAssignmentInfo> buildAssignmentIndex(List<PsnAssignmentInfo> assignments) {
        return assignments.stream()
                .collect(Collectors.toMap(
                        PsnAssignmentInfo::resourceId,
                        Function.identity(),
                        (existing, duplicate) -> {
                            log.warn("На ПФС два назначения с resource_id={}, беру первое", existing.resourceId());
                            return existing;
                        }
                ));
    }

    private static LocalDate maxOf(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDate minOf(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private static LocalDate nullSafeEnd(LocalDate value, LocalDate fallback) {
        return value != null ? value : fallback;
    }
}