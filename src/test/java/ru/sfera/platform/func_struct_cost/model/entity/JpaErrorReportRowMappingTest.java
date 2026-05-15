package ru.sfera.platform.func_struct_cost.model.entity;

import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Тесты Row ↔ Entity маппинга. Гарантируют, что данные между доменным
 * record'ом и JPA-сущностью не теряются и не подменяются.
 */
class JpaErrorReportRowMappingTest {

    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");

    @Test
    void fromRow_thenToRow_yieldsEqualRow() {
        var original = new ErrorReportRow(
                "STR-1", "Стрим",
                "CLS-1", "Кластер",
                "TEM-1", "Команда",
                "PSN-1", "Лидер", "Обеспечена",
                "Да", "Нет",
                new BigDecimal("150.0000"),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                "Внешний", "А",
                "EMP-1", "Иванов И.И.", "4096339",
                "15.01.2026 - по сей день", "Закрыто",
                new BigDecimal("100.0000"),
                42L,
                "Не указана ставка в назначении"
        );

        JpaErrorReportRow entity = JpaErrorReportRow.fromRow(original, CALC_ID);
        ErrorReportRow roundTrip = entity.toRow();

        assertEquals(original, roundTrip, "Row → Entity → Row должно вернуть тот же Row");
        assertEquals(CALC_ID, entity.getCalculationId());
        assertNotNull(entity.getCreateDate(), "createDate выставляется при fromRow");
    }

    @Test
    void fromRow_psnError_nullAssignmentFields() {
        // Кейс PsnError: колонки Q-W null
        var psnOnly = new ErrorReportRow(
                "STR-1", "Стрим",
                null, null, null, null,
                "PSN-1", "Лидер", "Потребность",
                "Да", "Нет",
                null,  // нет plannedRate — собственно из-за этого ошибка
                LocalDate.of(2026, 1, 1), null,
                "Внешний", "А",
                null, null, null, null, null, null, null,
                "Не указана плановая ставка позиции"
        );

        JpaErrorReportRow entity = JpaErrorReportRow.fromRow(psnOnly, CALC_ID);
        ErrorReportRow back = entity.toRow();

        assertEquals(psnOnly, back);
        assertNull(entity.getEmployeeNumber());
        assertNull(entity.getAssignmentId());
        assertNull(entity.getPlannedRate());
    }

    @Test
    void fromRow_setsCreateDate_inPastOrPresent() {
        var row = sampleSmallRow();

        var beforeCall = java.time.LocalDateTime.now().minusSeconds(1);
        JpaErrorReportRow entity = JpaErrorReportRow.fromRow(row, CALC_ID);
        var afterCall = java.time.LocalDateTime.now().plusSeconds(1);

        assertNotNull(entity.getCreateDate());
        // Sanity: время осмысленное
        assert !entity.getCreateDate().isBefore(beforeCall);
        assert !entity.getCreateDate().isAfter(afterCall);
    }

    private ErrorReportRow sampleSmallRow() {
        return new ErrorReportRow(
                "STR-1", "Стрим",
                null, null, null, null,
                "PSN-1", "Позиция", "Обеспечена",
                "Нет", "Нет",
                null, null, null, "Внешний", "А",
                null, null, null, null, null, null, null,
                "Ошибка"
        );
    }
}
