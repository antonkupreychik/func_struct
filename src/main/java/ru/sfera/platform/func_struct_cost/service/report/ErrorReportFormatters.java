package ru.sfera.platform.func_struct_cost.service.report;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Утилиты форматирования для Excel-отчёта «Ошибки» (ТЗ Excel.Ошибки).
 *
 * <p>Здесь собраны три преобразования display-данных, которые встречаются
 * в нескольких колонках отчёта:
 * <ul>
 *   <li>{@link #localizePositionType(String)} — колонка O ({@code positionType});</li>
 *   <li>{@link #formatBoolean(Boolean)} — колонки J, K ({@code isPlanned}, {@code fixPrice});</li>
 *   <li>{@link #formatAssignmentDates(LocalDate, LocalDate)} — колонка T
 *       (даты назначения с правилом «по сей день» при пустом end).</li>
 * </ul>
 *
 * <p>Локализация статусов берётся напрямую из
 * {@link ru.sfera.platform.func_struct_cost.model.enums.EntityStatus#getLocalizedNameByStatus(String)},
 * локализация форматов вовлечения — из
 * {@link ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry#getName(String)}.
 *
 * <p>Stateless utility — без полей и без Spring-зависимостей.
 */
public final class ErrorReportFormatters {

    /** Формат даты для колонок отчёта. */
    public static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Маркер открытого назначения в колонке T. */
    public static final String OPEN_ENDED_MARKER = "по сей день";

    /**
     * Hardcoded мэппинг типов позиций — ТЗ Excel.Ошибки, колонка O:
     * <pre>
     *   internal  → Внутренний
     *   external  → Внешний
     *   expertRel → КЦЭ
     * </pre>
     * Решение методолога #B2: {@code expertRel} — только display, в данных
     * не встречается, но мэппинг закладываем.
     */
    private static final Map<String, String> POSITION_TYPE_NAMES = Map.of(
            "internal", "Внутренний",
            "external", "Внешний",
            "expertRel", "КЦЭ"
    );

    private ErrorReportFormatters() {
        // utility class
    }

    /**
     * Локализует код типа позиции. Неизвестные коды и {@code null} → пустая
     * строка (Excel покажет пустую ячейку).
     */
    public static String localizePositionType(String code) {
        if (code == null) {
            return "";
        }
        return POSITION_TYPE_NAMES.getOrDefault(code, "");
    }

    /**
     * Форматирует булево поле для отчёта:
     * <ul>
     *   <li>{@code true}  → «Да»;</li>
     *   <li>{@code false} → «Нет»;</li>
     *   <li>{@code null}  → пустая строка (решение методолога #B1.Q4).</li>
     * </ul>
     */
    public static String formatBoolean(Boolean value) {
        if (value == null) {
            return "";
        }
        return value ? "Да" : "Нет";
    }

    /**
     * Форматирует даты назначения для колонки T:
     * <ul>
     *   <li>обе даты заданы → {@code "01.01.2026 - 30.03.2026"};</li>
     *   <li>{@code end == null} → {@code "01.01.2026 - по сей день"};</li>
     *   <li>{@code start == null} → пустая строка (некорректные данные).</li>
     * </ul>
     */
    public static String formatAssignmentDates(LocalDate start, LocalDate end) {
        if (start == null) {
            return "";
        }
        String startFmt = start.format(DATE_FORMAT);
        if (end == null) {
            return startFmt + " - " + OPEN_ENDED_MARKER;
        }
        return startFmt + " - " + end.format(DATE_FORMAT);
    }
}
