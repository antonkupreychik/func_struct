package ru.sfera.platform.func_struct_cost.validator;

import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;

import java.util.Objects;

/**
 * Одна ошибка pre-валидации (ТЗ 3.3 + Excel.Ошибки).
 *
 * <p>Каждая ошибка превращается в одну строку Excel-файла с ошибками.
 * Гранулярность важна: ТЗ Excel.Ошибки явно требует «Если в ПФС несколько
 * ошибочных назначений, то по каждой ошибке должна быть сформирована своя
 * строка» — поэтому одна ошибка = одно назначение (либо сама ПФС, если
 * ошибка на её уровне).
 *
 * <p>Sealed: ровно два варианта ошибок, описанных в ТЗ 3.3:
 * <ul>
 *   <li>{@link PsnError} — у ПФС не заполнена {@code plannedRate};</li>
 *   <li>{@link AssignmentError} — у внешнего назначения не заполнена
 *       {@code resourceRate} (или равна 0).</li>
 * </ul>
 */
public sealed interface ValidationError
        permits ValidationError.PsnError, ValidationError.AssignmentError {

    /** ПФС, к которой относится ошибка. Не {@code null}. */
    ReadOnlyEntity psn();

    /** Краткий текст ошибки для последней колонки Excel-файла. */
    String message();

    /**
     * Ошибка уровня ПФС: не заполнена плановая ставка.
     *
     * <p>В Excel выводится одна строка с данными ПФС, без данных назначения
     * (колонки Q–W оставляем пустыми).
     */
    record PsnError(ReadOnlyEntity psn) implements ValidationError {
        public static final String MESSAGE = "Не указана плановая ставка позиции";

        public PsnError {
            Objects.requireNonNull(psn, "psn");
        }

        @Override
        public String message() {
            return MESSAGE;
        }
    }

    /**
     * Ошибка уровня назначения: не заполнена ставка ресурса.
     *
     * <p>В Excel выводится строка с данными ПФС и данными конкретного
     * назначения (колонки Q–W). Несколько плохих назначений в одной ПФС
     * порождают несколько отдельных {@code AssignmentError}.
     *
     * @param psn        ПФС, к которой относится назначение
     * @param employee   сотрудник из {@code relation.relatedEntity}
     * @param assignment сама связь {@code external}, из которой берутся
     *                   {@code resourceRate}, {@code startDate}, {@code status} и т.д.
     */
    record AssignmentError(
            ReadOnlyEntity psn,
            ReadOnlyEntity employee,
            ReadOnlyRelation assignment
    ) implements ValidationError {
        public static final String MESSAGE = "Не указана ставка в назначении";

        public AssignmentError {
            Objects.requireNonNull(psn, "psn");
            Objects.requireNonNull(employee, "employee");
            Objects.requireNonNull(assignment, "assignment");
        }

        @Override
        public String message() {
            return MESSAGE;
        }
    }
}
