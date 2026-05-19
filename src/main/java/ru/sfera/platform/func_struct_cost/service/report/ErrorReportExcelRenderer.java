package ru.sfera.platform.func_struct_cost.service.report;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Рендерит список {@link ErrorReportRow} в XLSX-файл (ТЗ Excel.Ошибки).
 *
 * <p>Структура листа:
 * <ul>
 *   <li>строка 0 — групповые заголовки секций (merged-cells):
 *       «Объект ФС» (A–F), «Позиция ФС» (G–P), «Назначение» (Q–W);</li>
 *   <li>строка 1 — детальные заголовки 24 колонок;</li>
 *   <li>строки 2+ — данные.</li>
 * </ul>
 *
 * <p>Стили:
 * <ul>
 *   <li>заголовки — жирные, центрированные, с нижней границей;</li>
 *   <li>даты — формат {@code dd.mm.yyyy};</li>
 *   <li>числа (ставки) — формат {@code #,##0.0000} (4 знака после запятой,
 *       как в существующих отчётах проекта).</li>
 * </ul>
 *
 * <p>Сортировка входного списка не выполняется — её делает репозиторий
 * (см. {@code ErrorReportRowRepository.findByCalculationIdSorted}).
 * Это разделение ответственности: рендер просто пишет то, что дали.
 *
 * <p>Null-поля {@link ErrorReportRow} приводят к пустым ячейкам Excel
 * (cell просто не создаётся) — для {@code PsnError} колонки Q–W будут
 * пустыми, что и требует ТЗ.
 *
 * <p>Stateless: один экземпляр-singleton, безопасен для конкуррентного
 * использования (новый {@link XSSFWorkbook} в каждом вызове render).
 */
@Slf4j
@Component
public class ErrorReportExcelRenderer {

    private static final String SHEET_NAME = "Ошибки";

    private static final String DATE_FORMAT = "dd.mm.yyyy";
    private static final String NUMBER_FORMAT = "#,##0.0000";

    /** Детальные заголовки 24 колонок, индекс 0..23. */
    private static final String[] DETAIL_HEADERS = {
            // Объект ФС (A–F)
            "Номер стрима", "Название стрима",
            "Номер кластера", "Название кластера",
            "Номер команды", "Название команды",
            // Позиция ФС (G–P)
            "Номер позиции", "Название позиции", "Статус позиции",
            "Признак плановой численности", "Признак фикс-прайса",
            "Плановая ставка", "Дата начала позиции", "Дата окончания позиции",
            "Тип участника", "Формат вовлечения",
            // Назначение (Q–W)
            "Номер сотрудника", "ФИО", "Табельный номер",
            "Даты назначения", "Статус назначения", "Ставка назначения",
            "Идентификатор назначения",
            // Ошибка (X)
            "Ошибка"
    };

    /** Границы секций: [first, last] включительно, в индексах колонок 0-based. */
    private static final int[][] SECTION_RANGES = {
            { 0,  5},   // Объект ФС: A–F
            { 6, 15},   // Позиция ФС: G–P
            {16, 22}    // Назначение: Q–W
    };
    private static final String[] SECTION_TITLES = {
            "Объект ФС", "Позиция ФС", "Назначение"
    };

    /** Количество колонок в отчёте. */
    public static final int COLUMN_COUNT = 24;
    /** Индекс строки с групповыми заголовками. */
    private static final int GROUP_HEADER_ROW = 0;
    /** Индекс строки с детальными заголовками. */
    private static final int DETAIL_HEADER_ROW = 1;
    /** Индекс первой строки данных. */
    private static final int FIRST_DATA_ROW = 2;

    /**
     * Записывает XLSX в {@code out}. Поток не закрывается — это
     * ответственность вызывающего.
     */
    public void render(List<ErrorReportRow> rows, OutputStream out) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFSheet sheet = workbook.createSheet(SHEET_NAME);

            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle dateStyle = createDateStyle(workbook);
            CellStyle numberStyle = createNumberStyle(workbook);

            writeHeaders(sheet, headerStyle);

            int rowIdx = FIRST_DATA_ROW;
            for (ErrorReportRow row : rows) {
                writeDataRow(sheet, rowIdx++, row, dateStyle, numberStyle);
            }

            workbook.write(out);
            log.debug("Rendered Excel error report: {} rows", rows.size());
        }
    }

    // ─── Заголовки ──────────────────────────────────────────────────────

    private void writeHeaders(XSSFSheet sheet, CellStyle headerStyle) {
        // Row 0: групповые заголовки секций с merged-cells
        Row groupRow = sheet.createRow(GROUP_HEADER_ROW);
        for (int i = 0; i < SECTION_RANGES.length; i++) {
            int firstCol = SECTION_RANGES[i][0];
            int lastCol = SECTION_RANGES[i][1];
            Cell cell = groupRow.createCell(firstCol);
            cell.setCellValue(SECTION_TITLES[i]);
            cell.setCellStyle(headerStyle);
            if (lastCol > firstCol) {
                sheet.addMergedRegion(new CellRangeAddress(
                        GROUP_HEADER_ROW, GROUP_HEADER_ROW, firstCol, lastCol));
            }
        }
        // Колонка X (ошибка) в групповой строке остаётся пустой — это
        // не секция, а одиночная колонка.

        // Row 1: 24 детальных заголовка
        Row detailRow = sheet.createRow(DETAIL_HEADER_ROW);
        for (int i = 0; i < DETAIL_HEADERS.length; i++) {
            Cell cell = detailRow.createCell(i);
            cell.setCellValue(DETAIL_HEADERS[i]);
            cell.setCellStyle(headerStyle);
        }
    }

    // ─── Запись одной строки ───────────────────────────────────────────

    private void writeDataRow(XSSFSheet sheet, int rowIdx, ErrorReportRow row,
                              CellStyle dateStyle, CellStyle numberStyle) {
        Row r = sheet.createRow(rowIdx);
        int c = 0;

        // Объект ФС
        setString(r, c++, row.streamNumber());
        setString(r, c++, row.streamName());
        setString(r, c++, row.clusterNumber());
        setString(r, c++, row.clusterName());
        setString(r, c++, row.teamNumber());
        setString(r, c++, row.teamName());

        // Позиция ФС
        setString(r, c++, row.psnNumber());
        setString(r, c++, row.psnName());
        setString(r, c++, row.psnStatus());
        setString(r, c++, row.isPlanned());
        setString(r, c++, row.fixPrice());
        setNumber(r, c++, row.plannedRate(), numberStyle);
        setDate(r, c++, row.psnStartDate(), dateStyle);
        setDate(r, c++, row.psnEndDate(), dateStyle);
        setString(r, c++, row.positionType());
        setString(r, c++, row.engagementFormat());

        // Назначение
        setString(r, c++, row.employeeNumber());
        setString(r, c++, row.employeeFullName());
        setString(r, c++, row.employeeExternalNumber());
        setString(r, c++, row.assignmentDates());
        setString(r, c++, row.assignmentStatus());
        setNumber(r, c++, row.assignmentResourceRate(), numberStyle);
        setLong(r, c++, row.assignmentId());

        // Ошибка
        setString(r, c, row.errorMessage());
    }

    // ─── Записывалки ячеек ─────────────────────────────────────────────

    /**
     * null-поле → cell не создаётся → пустая ячейка в Excel. Это нужно
     * для {@code PsnError}, у которого Q–W=null.
     */
    private static void setString(Row r, int col, String value) {
        if (value == null) {
            return;
        }
        r.createCell(col).setCellValue(value);
    }

    private static void setNumber(Row r, int col, BigDecimal value, CellStyle style) {
        if (value == null) {
            return;
        }
        Cell cell = r.createCell(col);
        cell.setCellValue(value.doubleValue());
        cell.setCellStyle(style);
    }

    private static void setDate(Row r, int col, LocalDate value, CellStyle style) {
        if (value == null) {
            return;
        }
        Cell cell = r.createCell(col);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private static void setLong(Row r, int col, Long value) {
        if (value == null) {
            return;
        }
        r.createCell(col).setCellValue(value);
    }

    // ─── Стили ──────────────────────────────────────────────────────────

    private CellStyle createHeaderStyle(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        XSSFFont font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setBorderBottom(BorderStyle.THIN);
        return style;
    }

    private CellStyle createDateStyle(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat(DATE_FORMAT));
        return style;
    }

    private CellStyle createNumberStyle(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat(NUMBER_FORMAT));
        return style;
    }
}
