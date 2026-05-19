package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Тесты для {@link ErrorReportFormatters}. Покрывают три преобразования
 * для Excel-отчёта об ошибках валидации.
 */
class ErrorReportFormattersTest {

    // ─── localizePositionType ────────────────────────────────────────────

    @Test
    void localizePositionType_known() {
        // ТЗ Excel.Ошибки, колонка O
        assertEquals("Внутренний", ErrorReportFormatters.localizePositionType("internal"));
        assertEquals("Внешний", ErrorReportFormatters.localizePositionType("external"));
        assertEquals("КЦЭ", ErrorReportFormatters.localizePositionType("expertRel"));
    }

    @Test
    void localizePositionType_unknown_returnsEmpty() {
        // Неизвестный код → пустая ячейка
        assertEquals("", ErrorReportFormatters.localizePositionType("manager"));
        assertEquals("", ErrorReportFormatters.localizePositionType(""));
    }

    @Test
    void localizePositionType_null_returnsEmpty() {
        assertEquals("", ErrorReportFormatters.localizePositionType(null));
    }

    // ─── formatBoolean ───────────────────────────────────────────────────

    @Test
    void formatBoolean_true_returnsDa() {
        assertEquals("Да", ErrorReportFormatters.formatBoolean(true));
    }

    @Test
    void formatBoolean_false_returnsNet() {
        assertEquals("Нет", ErrorReportFormatters.formatBoolean(false));
    }

    @Test
    void formatBoolean_null_returnsEmpty() {
        // Решение методолога #B1.Q4
        assertEquals("", ErrorReportFormatters.formatBoolean(null));
    }

    // ─── formatAssignmentDates ──────────────────────────────────────────

    @Test
    void formatAssignmentDates_bothSet_dashSeparated() {
        // ТЗ Excel.Ошибки пример: "30.03.2023"
        assertEquals("01.01.2026 - 30.03.2026",
                ErrorReportFormatters.formatAssignmentDates(
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 3, 30)));
    }

    @Test
    void formatAssignmentDates_openEnded_marker() {
        // ТЗ: "Если дата окончания не задана, то вывести 'по сей день'"
        assertEquals("30.03.2023 - по сей день",
                ErrorReportFormatters.formatAssignmentDates(
                        LocalDate.of(2023, 3, 30),
                        null));
    }

    @Test
    void formatAssignmentDates_noStart_returnsEmpty() {
        // Защита от мусорных данных: без start вообще нечего выводить
        assertEquals("", ErrorReportFormatters.formatAssignmentDates(null, LocalDate.now()));
        assertEquals("", ErrorReportFormatters.formatAssignmentDates(null, null));
    }

    @Test
    void formatAssignmentDates_singleDigitDayMonth_paddedToTwo() {
        // 'dd.MM.yyyy' с zero-padding
        assertEquals("05.07.2026 - 09.09.2026",
                ErrorReportFormatters.formatAssignmentDates(
                        LocalDate.of(2026, 7, 5),
                        LocalDate.of(2026, 9, 9)));
    }
}
