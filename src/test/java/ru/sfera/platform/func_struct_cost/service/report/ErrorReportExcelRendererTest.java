package ru.sfera.platform.func_struct_cost.service.report;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты для {@link ErrorReportExcelRenderer}.
 *
 * <p>Каждый тест:
 * <ol>
 *   <li>генерит XLSX в {@link ByteArrayOutputStream};</li>
 *   <li>читает байты обратно через {@link XSSFWorkbook};</li>
 *   <li>проверяет содержимое ячеек.</li>
 * </ol>
 */
class ErrorReportExcelRendererTest {

    private final ErrorReportExcelRenderer renderer = new ErrorReportExcelRenderer();

    @Test
    void headers_groupAndDetail_correctlyWrittenAndMerged() throws Exception {
        byte[] xlsx = renderToBytes(List.of());

        try (Workbook wb = openWorkbook(xlsx)) {
            Sheet sheet = wb.getSheetAt(0);
            assertEquals("Ошибки", sheet.getSheetName());

            // Группа: row 0
            assertEquals("Объект ФС", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Позиция ФС", sheet.getRow(0).getCell(6).getStringCellValue());
            assertEquals("Назначение", sheet.getRow(0).getCell(16).getStringCellValue());

            // Merged regions: 3 секции
            List<CellRangeAddress> merged = sheet.getMergedRegions();
            assertEquals(3, merged.size(), "три merged-секции: Объект/Позиция/Назначение");
            assertTrue(merged.contains(new CellRangeAddress(0, 0, 0, 5)),
                    "Объект ФС: A1:F1");
            assertTrue(merged.contains(new CellRangeAddress(0, 0, 6, 15)),
                    "Позиция ФС: G1:P1");
            assertTrue(merged.contains(new CellRangeAddress(0, 0, 16, 22)),
                    "Назначение: Q1:W1");

            // Детальные: row 1, 24 ячейки
            Row detail = sheet.getRow(1);
            assertEquals("Номер стрима", detail.getCell(0).getStringCellValue());
            assertEquals("Ошибка", detail.getCell(23).getStringCellValue());
            assertEquals(24, detail.getLastCellNum(), "24 детальных заголовка");
        }
    }

    @Test
    void assignmentError_allFieldsWritten() throws Exception {
        var row = new ErrorReportRow(
                "STR-1", "Стрим Платежей",
                "CLS-2", "Кластер Карт",
                "TEM-3", "Команда Эмиссии",
                "PSN-4", "Лидер стрима", "Обеспечена",
                "Нет", "Да",
                new BigDecimal("150.0000"),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                "Внешний", "А",
                "EMP-2", "Иванов И.И.", "4096339",
                "15.01.2026 - 30.03.2026", "Закрыто",
                new BigDecimal("100.0000"),
                1234L,
                "Не указана ставка в назначении"
        );

        try (Workbook wb = openWorkbook(renderToBytes(List.of(row)))) {
            Row r = wb.getSheetAt(0).getRow(2);
            // A–F
            assertEquals("STR-1",            r.getCell(0).getStringCellValue());
            assertEquals("Стрим Платежей",   r.getCell(1).getStringCellValue());
            assertEquals("CLS-2",            r.getCell(2).getStringCellValue());
            assertEquals("Кластер Карт",     r.getCell(3).getStringCellValue());
            assertEquals("TEM-3",            r.getCell(4).getStringCellValue());
            assertEquals("Команда Эмиссии",  r.getCell(5).getStringCellValue());
            // G–P
            assertEquals("PSN-4",            r.getCell(6).getStringCellValue());
            assertEquals("Лидер стрима",     r.getCell(7).getStringCellValue());
            assertEquals("Обеспечена",       r.getCell(8).getStringCellValue());
            assertEquals("Нет",              r.getCell(9).getStringCellValue());
            assertEquals("Да",               r.getCell(10).getStringCellValue());
            assertEquals(150.0,              r.getCell(11).getNumericCellValue(), 0.0001);
            assertEquals(LocalDate.of(2026, 1, 1),  r.getCell(12).getLocalDateTimeCellValue().toLocalDate());
            assertEquals(LocalDate.of(2026, 12, 31), r.getCell(13).getLocalDateTimeCellValue().toLocalDate());
            assertEquals("Внешний",          r.getCell(14).getStringCellValue());
            assertEquals("А",                r.getCell(15).getStringCellValue());
            // Q–W
            assertEquals("EMP-2",            r.getCell(16).getStringCellValue());
            assertEquals("Иванов И.И.",      r.getCell(17).getStringCellValue());
            assertEquals("4096339",          r.getCell(18).getStringCellValue());
            assertEquals("15.01.2026 - 30.03.2026", r.getCell(19).getStringCellValue());
            assertEquals("Закрыто",          r.getCell(20).getStringCellValue());
            assertEquals(100.0,              r.getCell(21).getNumericCellValue(), 0.0001);
            assertEquals(1234L,              (long) r.getCell(22).getNumericCellValue());
            // X
            assertEquals("Не указана ставка в назначении", r.getCell(23).getStringCellValue());
        }
    }

    @Test
    void psnError_nullAssignmentColumns_areEmptyCells() throws Exception {
        // PsnError: колонки Q–W null. В Excel — нет ячейки (cell == null).
        var row = new ErrorReportRow(
                "STR-1", "Стрим",
                null, null, null, null,
                "PSN-1", "Позиция", "Потребность",
                "Да", "Нет",
                null,  // нет plannedRate
                LocalDate.of(2026, 1, 1), null,
                "Внешний", "А",
                null, null, null, null, null, null, null,
                "Не указана плановая ставка позиции"
        );

        try (Workbook wb = openWorkbook(renderToBytes(List.of(row)))) {
            Row r = wb.getSheetAt(0).getRow(2);

            // Cluster/Team пусты
            assertNull(r.getCell(2), "номер кластера: пустая ячейка");
            assertNull(r.getCell(4), "номер команды: пустая ячейка");

            // Числа без значения
            assertNull(r.getCell(11), "plannedRate: null → пустая ячейка");
            assertNull(r.getCell(13), "psnEndDate: null → пустая ячейка");

            // Все Q–W (16..22) пусты
            for (int c = 16; c <= 22; c++) {
                assertNull(r.getCell(c), "колонка " + c + " (Q–W) пуста для PsnError");
            }

            // Errortext всё равно есть
            assertEquals("Не указана плановая ставка позиции",
                    r.getCell(23).getStringCellValue());
        }
    }

    @Test
    void multipleRows_writtenInOrderGiven() throws Exception {
        // Рендерер не сортирует — сортировка делается репозиторием.
        // Проверим что порядок входа = порядок в файле.
        var row1 = sampleRow("PSN-A");
        var row2 = sampleRow("PSN-B");
        var row3 = sampleRow("PSN-C");

        try (Workbook wb = openWorkbook(renderToBytes(List.of(row1, row2, row3)))) {
            Sheet s = wb.getSheetAt(0);
            assertEquals("PSN-A", s.getRow(2).getCell(6).getStringCellValue());
            assertEquals("PSN-B", s.getRow(3).getCell(6).getStringCellValue());
            assertEquals("PSN-C", s.getRow(4).getCell(6).getStringCellValue());
        }
    }

    @Test
    void emptyList_onlyHeaders_noDataRows() throws Exception {
        try (Workbook wb = openWorkbook(renderToBytes(List.of()))) {
            Sheet s = wb.getSheetAt(0);
            assertNotNull(s.getRow(0), "групповая шапка");
            assertNotNull(s.getRow(1), "детальная шапка");
            assertNull(s.getRow(2), "нет строк данных");
        }
    }

    @Test
    void numberCells_haveNumericType_notString() throws Exception {
        // Важно: ставки должны быть NUMERIC, а не STRING — иначе формулы
        // и сортировка в Excel сломаются.
        var row = sampleRow("PSN-1");

        try (Workbook wb = openWorkbook(renderToBytes(List.of(row)))) {
            Row r = wb.getSheetAt(0).getRow(2);
            assertEquals(CellType.NUMERIC, r.getCell(11).getCellType(),
                    "plannedRate — число");
            assertEquals(CellType.NUMERIC, r.getCell(21).getCellType(),
                    "resourceRate — число");
            assertEquals(CellType.NUMERIC, r.getCell(22).getCellType(),
                    "assignmentId — число");
        }
    }

    // ─── helpers ─────────────────────────────────────────────────────────

    private byte[] renderToBytes(List<ErrorReportRow> rows) throws Exception {
        try (var baos = new ByteArrayOutputStream()) {
            renderer.render(rows, baos);
            return baos.toByteArray();
        }
    }

    private Workbook openWorkbook(byte[] bytes) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    private ErrorReportRow sampleRow(String psnNumber) {
        return new ErrorReportRow(
                "STR-1", "Стрим",
                "CLS-1", "Кластер",
                "TEM-1", "Команда",
                psnNumber, "Лидер", "Обеспечена",
                "Да", "Нет",
                new BigDecimal("100.0000"),
                LocalDate.of(2026, 1, 1), null,
                "Внешний", "А",
                "EMP-1", "Иванов И.И.", "12345",
                "01.01.2026 - по сей день", "Обеспечена",
                new BigDecimal("80.0000"),
                42L,
                "Не указана ставка в назначении"
        );
    }
}
