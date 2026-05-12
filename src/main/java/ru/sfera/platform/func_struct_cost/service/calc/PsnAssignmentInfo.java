package ru.sfera.platform.func_struct_cost.service.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Информация о назначении на ПФС, нужная для расчётов стоимости и численности.
 *
 * <p>Используется в:
 * <ul>
 *   <li>{@link RatePeriodResolver} — для сопоставления записей
 *       {@code rate_change_history} с обеспеченными назначениями
 *       (по {@link #resourceId});</li>
 *   <li>{@link PsnPositionCountCalculator} — для расчёта 4 полей
 *       численности с учётом {@link #status} и периода обеспечения.</li>
 * </ul>
 *
 * <p>Заполняется в {@code PluginFuncStructureCalcService} из
 * {@code ReadOnlyRelation} ПФС-назначение (internal/external):
 * <ul>
 *   <li>{@link #resourceId} — id связанной сущности назначения;</li>
 *   <li>{@link #status} — код статуса назначения
 *       (provided/closed/draft/need/archive/…);</li>
 *   <li>{@link #periodStart}, {@link #periodEnd} —
 *       {@code assignment.properties.startDate/endDate}, период обеспечения
 *       ({@code endDate=null} — открытая граница);</li>
 *   <li>{@link #share} — {@code assignment.properties.share}, доля вовлечения
 *       по этому назначению.</li>
 * </ul>
 *
 * @param resourceId   идентификатор ресурса (исполнителя)
 * @param status       код статуса назначения
 * @param periodStart  начало периода обеспечения (не {@code null})
 * @param periodEnd    конец периода обеспечения; {@code null} — открытая граница
 * @param share        доля вовлечения назначения
 */
public record PsnAssignmentInfo(
        Long resourceId,
        String status,
        LocalDate periodStart,
        LocalDate periodEnd,
        BigDecimal share
) {
    public PsnAssignmentInfo {
        Objects.requireNonNull(resourceId, "resourceId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(periodStart, "periodStart");
        Objects.requireNonNull(share, "share");
    }
}
