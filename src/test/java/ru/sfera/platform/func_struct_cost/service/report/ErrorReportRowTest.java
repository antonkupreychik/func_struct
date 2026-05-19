package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты для {@link ErrorReportRow}.
 *
 * <p>Record без логики, но {@code hasAssignment()} — публичный метод,
 * на который опираются сортировка и UI. Защищаем его контракт.
 */
class ErrorReportRowTest {

    @Test
    void hasAssignment_trueWhenAssignmentIdSet() {
        var row = sampleRow(1234L);
        assertTrue(row.hasAssignment());
    }

    @Test
    void hasAssignment_falseWhenAssignmentIdNull() {
        // Случай PsnError: ошибка на уровне ПФС, назначения вообще нет
        var row = sampleRow(null);
        assertFalse(row.hasAssignment());
    }

    /** Образец строки — только проверяем поле, остальное не важно. */
    private static ErrorReportRow sampleRow(Long assignmentId) {
        return new ErrorReportRow(
                "STR-1", "Стрим",
                null, null,
                null, null,
                "PSN-1", "Позиция",
                "Обеспечена", "Нет", "Нет",
                new BigDecimal("100"),
                LocalDate.of(2026, 1, 1), null,
                "Внешний", "А",
                "EMP-1", "Иванов И.И.", "12345",
                "01.01.2026 - по сей день", "Обеспечена",
                new BigDecimal("0"),
                assignmentId,
                "Не указана ставка в назначении"
        );
    }
}
