package ru.sfera.platform.func_struct_cost.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.sfera.platform.func_struct_cost.model.entity.JpaRateChangeHistory;

import java.time.LocalDate;
import java.util.List;

/**
 * Репозиторий для чтения истории изменения ставок ({@code teams.rate_change_history}).
 *
 * <p>Используется в расчёте стоимости ПФС (ТЗ POST 3.4.1, шаг 1):
 * по ПФС выбираются записи истории, у которых:
 * <ul>
 *   <li>{@code func_position_id = идентификатору ПФС};</li>
 *   <li>период {@code [start_date..end_date]} пересекается с расчётным;</li>
 *   <li>{@code rate > 0};</li>
 *   <li>{@code excluded != true} (исключённые записи в расчёт не идут).</li>
 * </ul>
 *
 * <p>Сопоставление {@code resource_id} с конкретным внешним назначением
 * на ПФС делается в Java (в {@code RatePeriodResolver}).
 */
public interface RateChangeHistoryRepository extends JpaRepository<JpaRateChangeHistory, Long> {

    @Query("""
            SELECT h FROM JpaRateChangeHistory h
            WHERE h.funcPositionId = :funcPositionId
              AND h.rate IS NOT NULL
              AND h.rate > 0
              AND (h.excluded IS NULL OR h.excluded = false)
              AND h.startDate <= :periodEnd
              AND (h.endDate IS NULL OR h.endDate >= :periodStart)
            ORDER BY h.startDate ASC, h.id ASC
            """)
    List<JpaRateChangeHistory> findActiveByFuncPositionIdInPeriod(
            @Param("funcPositionId") Long funcPositionId,
            @Param("periodStart") LocalDate periodStart,
            @Param("periodEnd") LocalDate periodEnd
    );
}