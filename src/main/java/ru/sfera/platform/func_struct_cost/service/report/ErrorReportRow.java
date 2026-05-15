package ru.sfera.platform.func_struct_cost.service.report;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Одна строка Excel-отчёта об ошибках валидации (ТЗ Excel.Ошибки).
 *
 * <p>Содержит 24 поля, соответствующих 24 колонкам A–X документа:
 * <ul>
 *   <li>A–F — данные родительской цепочки ПФС: стрим/кластер/команда
 *       (номера и имена). Цепочка может быть неполной: например, ПФС
 *       может висеть напрямую на стриме без кластера/команды — тогда
 *       соответствующие поля {@code null};</li>
 *   <li>G–P — данные самой ПФС: номер, имя, статус, даты, тип, формат;</li>
 *   <li>Q–W — данные назначения (только для {@link
 *       ru.sfera.platform.func_struct_cost.validator.ValidationError.AssignmentError}); 
 *       для {@code PsnError} эти поля {@code null};</li>
 *   <li>X — текст ошибки.</li>
 * </ul>
 *
 * <p>Все поля nullable: пустые ячейки в Excel — допустимый результат.
 *
 * <p>Локализованные значения уже подготовлены (статусы, тип позиции, формат,
 * булевы поля); рендереру Excel остаётся только проставить значения в
 * ячейки. См. {@link ErrorReportFormatters}.
 *
 * <p>Типы: даты как {@link LocalDate}, числа как {@link BigDecimal} —
 * POI применит соответствующий cell-style при выводе.
 */
public record ErrorReportRow(
        // ── Объект ФС (A–F) ──────────────────────────────────────────────
        String streamNumber,
        String streamName,
        String clusterNumber,
        String clusterName,
        String teamNumber,
        String teamName,

        // ── Позиция ФС (G–P) ────────────────────────────────────────────
        String psnNumber,
        String psnName,
        /** Локализованное имя статуса (через {@code EntityStatus}). */
        String psnStatus,
        /** «Да»/«Нет»/«» — см. {@link ErrorReportFormatters#formatBoolean(Boolean)}. */
        String isPlanned,
        /** «Да»/«Нет»/«» — то же. */
        String fixPrice,
        BigDecimal plannedRate,
        LocalDate psnStartDate,
        LocalDate psnEndDate,
        /** «Внутренний»/«Внешний»/«КЦЭ»/«» — см. {@link
         *  ErrorReportFormatters#localizePositionType(String)}. */
        String positionType,
        /** Имя формата вовлечения из справочника. */
        String engagementFormat,

        // ── Назначение (Q–W; null для PsnError) ─────────────────────────
        String employeeNumber,
        String employeeFullName,
        /** Табельный номер сотрудника ({@code employee.externalNumber}). */
        String employeeExternalNumber,
        /** Готовая строка «start - end» или «start - по сей день». */
        String assignmentDates,
        /** Локализованное имя статуса назначения. */
        String assignmentStatus,
        BigDecimal assignmentResourceRate,
        Long assignmentId,

        // ── Ошибка (X) ──────────────────────────────────────────────────
        String errorMessage
) {
    /**
     * Признак того, что строка относится к ошибке уровня назначения
     * (есть {@code assignmentId}) — пригодится для сортировки и UI.
     */
    public boolean hasAssignment() {
        return assignmentId != null;
    }
}
