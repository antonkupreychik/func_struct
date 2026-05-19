package ru.sfera.platform.func_struct_cost.validator;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Тесты для {@link ValidationError} и его permitted-вариантов.
 *
 * <p>Защищают:
 * <ul>
 *   <li>контракт «нет null» в обоих record;</li>
 *   <li>стабильность текста ошибки (используется в Excel-файле);</li>
 *   <li>exhaustive switch — на случай добавления нового варианта.</li>
 * </ul>
 */
class ValidationErrorTest {

    @Test
    void psnError_basicContract() {
        ReadOnlyEntity psn = mock(ReadOnlyEntity.class);
        var err = new ValidationError.PsnError(psn);

        assertSame(psn, err.psn());
        assertEquals("Не указана плановая ставка позиции", err.message());
        assertEquals(ValidationError.PsnError.MESSAGE, err.message(),
                "message() должен возвращать константу MESSAGE");
    }

    @Test
    void psnError_nullPsnThrows() {
        assertThrows(NullPointerException.class,
                () -> new ValidationError.PsnError(null));
    }

    @Test
    void assignmentError_basicContract() {
        ReadOnlyEntity psn = mock(ReadOnlyEntity.class);
        ReadOnlyEntity employee = mock(ReadOnlyEntity.class);
        ReadOnlyRelation assignment = mock(ReadOnlyRelation.class);

        var err = new ValidationError.AssignmentError(psn, employee, assignment);

        assertSame(psn, err.psn());
        assertSame(employee, err.employee());
        assertSame(assignment, err.assignment());
        assertEquals("Не указана ставка в назначении", err.message());
        assertEquals(ValidationError.AssignmentError.MESSAGE, err.message());
    }

    @Test
    void assignmentError_anyNullThrows() {
        ReadOnlyEntity psn = mock(ReadOnlyEntity.class);
        ReadOnlyEntity employee = mock(ReadOnlyEntity.class);
        ReadOnlyRelation assignment = mock(ReadOnlyRelation.class);

        assertThrows(NullPointerException.class,
                () -> new ValidationError.AssignmentError(null, employee, assignment));
        assertThrows(NullPointerException.class,
                () -> new ValidationError.AssignmentError(psn, null, assignment));
        assertThrows(NullPointerException.class,
                () -> new ValidationError.AssignmentError(psn, employee, null));
    }

    @Test
    void sealed_exhaustiveSwitchCompiles() {
        // Этот тест компиляционный: если кто-то добавит новый permits-вариант
        // в ValidationError, компилятор потребует обработать его здесь.
        ValidationError err = new ValidationError.PsnError(mock(ReadOnlyEntity.class));
        String label = switch (err) {
            case ValidationError.PsnError p -> "psn";
            case ValidationError.AssignmentError a -> "assignment";
        };
        assertEquals("psn", label);
    }

    @Test
    void psnError_messageHasNoLeadingTrailingWhitespace() {
        // Защита от опечатки — message попадёт в ячейку Excel, лишние пробелы заметят
        String m = ValidationError.PsnError.MESSAGE;
        assertEquals(m.strip(), m);
        assertNotNull(m);
    }

    @Test
    void assignmentError_messageHasNoLeadingTrailingWhitespace() {
        String m = ValidationError.AssignmentError.MESSAGE;
        assertEquals(m.strip(), m);
        assertNotNull(m);
    }
}
