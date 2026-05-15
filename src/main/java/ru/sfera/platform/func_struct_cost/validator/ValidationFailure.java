package ru.sfera.platform.func_struct_cost.validator;

import java.util.List;

/**
 * Результат проваленной pre-валидации (ТЗ 3.3).
 *
 * <p>Содержит:
 * <ul>
 *   <li>{@code errorMessage} — готовое текстовое сообщение для записи в
 *       {@code func_structure_cost.error_message};</li>
 *   <li>{@code failedPositionNumbers} — список номеров ПФС (для краткого лога
 *       и обратной совместимости);</li>
 *   <li>{@code errors} — структурированные детали ошибок для генерации
 *       Excel-файла «Ошибки» (одна {@link ValidationError} → одна строка
 *       в файле).</li>
 * </ul>
 *
 * <p>Был вложенным record'ом в {@code FuncStructCalcDataValidator}; вынесен
 * вместе с появлением {@link ValidationError}.
 */
public record ValidationFailure(
        String errorMessage,
        List<String> failedPositionNumbers,
        List<ValidationError> errors
) {
    public ValidationFailure {
        failedPositionNumbers = List.copyOf(failedPositionNumbers);
        errors = List.copyOf(errors);
    }
}
