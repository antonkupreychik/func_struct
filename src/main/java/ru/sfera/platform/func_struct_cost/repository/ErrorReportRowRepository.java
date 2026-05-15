package ru.sfera.platform.func_struct_cost.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.sfera.platform.func_struct_cost.model.entity.JpaErrorReportRow;

import java.util.List;
import java.util.UUID;

/**
 * Репозиторий строк отчёта об ошибках валидации (ТЗ Excel.Ошибки).
 *
 * <p>Записи кладёт {@code PluginFuncStructureCalcService.calculate()} при
 * проваленной валидации; читает контроллер экспорта при запросе
 * {@code ?type=errors}.
 */
public interface ErrorReportRowRepository extends JpaRepository<JpaErrorReportRow, Long> {

    /**
     * Возвращает все строки отчёта по конкретной калькуляции в порядке для
     * Excel-файла:
     * <pre>
     *   stream_number, cluster_number, team_number, psn_number, assignment_dates
     * </pre>
     * (ТЗ Excel.Ошибки, секция «Отсортировать позиции по возрастанию»).
     *
     * <p>NULLS LAST для каждой колонки — чтобы ПФС без обёртки кластера/команды
     * не путались с полностью заполненными строками.
     */
    @Query("""
            select r from JpaErrorReportRow r
            where r.calculationId = :calcId
            order by
                r.streamNumber  asc nulls last,
                r.clusterNumber asc nulls last,
                r.teamNumber    asc nulls last,
                r.psnNumber     asc nulls last,
                r.assignmentDates asc nulls last
            """)
    List<JpaErrorReportRow> findByCalculationIdSorted(@Param("calcId") UUID calculationId);

    /** Удаляет все строки калькуляции — для пере-расчётов / очистки. */
    void deleteByCalculationId(UUID calculationId);

    /** Сколько строк ошибок у калькуляции (быстрая проверка наличия). */
    long countByCalculationId(UUID calculationId);
}
