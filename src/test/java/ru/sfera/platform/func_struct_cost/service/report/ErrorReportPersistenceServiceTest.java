package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.sfera.platform.func_struct_cost.model.entity.JpaErrorReportRow;
import ru.sfera.platform.func_struct_cost.repository.ErrorReportRowRepository;
import ru.sfera.platform.func_struct_cost.validator.ValidationError;
import ru.sfera.platform.func_struct_cost.validator.ValidationFailure;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Тесты для {@link ErrorReportPersistenceService}.
 *
 * <p>Проверяют оркестрацию: вызов resolver-а → builder-а → repository
 * в правильном порядке, с правильными аргументами.
 *
 * <p>Тестируется сам saving-flow, не отдельные builder/resolver — для
 * них есть свои unit-тесты.
 */
@ExtendWith(MockitoExtension.class)
class ErrorReportPersistenceServiceTest {

    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");

    @Mock
    private ParentChainResolver parentChainResolver;

    @Mock
    private ErrorReportRowBuilder errorReportRowBuilder;

    @Mock
    private ErrorReportRowRepository errorReportRowRepository;

    @InjectMocks
    private ErrorReportPersistenceService service;

    @Test
    void emptyErrors_noResolveNoBuildNoSave() {
        // Edge case: failure без errors (теоретически возможно если кто-то
        // вызовет save с пустым списком).
        var rootEntity = mock(ReadOnlyEntity.class);
        var failure = new ValidationFailure("any", List.of(), List.of());

        service.save(rootEntity, failure, CALC_ID);

        verify(parentChainResolver, never()).resolve(any(), any());
        verify(errorReportRowBuilder, never()).build(any(), any());
        verify(errorReportRowRepository, never()).saveAll(any());
    }

    @Test
    void singlePsnError_resolvesOnce_buildsOnce_savesOnce() {
        ReadOnlyEntity root = mock(ReadOnlyEntity.class);
        ReadOnlyEntity psn = mockPsnWithId(1L);

        var error = new ValidationError.PsnError(psn);
        var failure = new ValidationFailure(
                "msg", List.of("PSN-1"), List.of(error));

        var context = new ErrorRowContext(null, null, null, psn);
        when(parentChainResolver.resolve(eq(root), any()))
                .thenReturn(Map.of(1L, context));
        when(errorReportRowBuilder.build(eq(error), eq(context)))
                .thenReturn(sampleRow());

        service.save(root, failure, CALC_ID);

        verify(parentChainResolver).resolve(eq(root), any());
        verify(errorReportRowBuilder).build(eq(error), eq(context));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<JpaErrorReportRow>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(errorReportRowRepository).saveAll(captor.capture());

        List<JpaErrorReportRow> saved = toList(captor.getValue());
        assertEquals(1, saved.size());
        assertEquals(CALC_ID, saved.get(0).getCalculationId());
    }

    @Test
    void multipleErrors_resolverCalledOnce_builderPerError_repoBatchSave() {
        // 3 ошибки на 2 разных ПФС — resolver вызывается один раз,
        // builder трижды, save — один батч из 3
        ReadOnlyEntity root = mock(ReadOnlyEntity.class);
        ReadOnlyEntity psn1 = mockPsnWithId(1L);
        ReadOnlyEntity psn2 = mockPsnWithId(2L);

        var err1 = new ValidationError.PsnError(psn1);
        var err2 = new ValidationError.AssignmentError(psn1, mockEntity(), mockRelation());
        var err3 = new ValidationError.PsnError(psn2);

        var failure = new ValidationFailure(
                "msg", List.of("PSN-1", "PSN-2"), List.of(err1, err2, err3));

        var ctx1 = new ErrorRowContext(null, null, null, psn1);
        var ctx2 = new ErrorRowContext(null, null, null, psn2);
        when(parentChainResolver.resolve(eq(root), any()))
                .thenReturn(Map.of(1L, ctx1, 2L, ctx2));
        when(errorReportRowBuilder.build(any(), any())).thenReturn(sampleRow());

        service.save(root, failure, CALC_ID);

        verify(parentChainResolver).resolve(eq(root), any());
        verify(errorReportRowBuilder).build(eq(err1), eq(ctx1));
        verify(errorReportRowBuilder).build(eq(err2), eq(ctx1));
        verify(errorReportRowBuilder).build(eq(err3), eq(ctx2));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<JpaErrorReportRow>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(errorReportRowRepository).saveAll(captor.capture());
        assertEquals(3, toList(captor.getValue()).size(),
                "три ошибки → три Entity в одном batch insert");
    }

    @Test
    void contextMissingForPsn_fallbackContextUsed_noNpe() {
        // Defensive case: resolver вернул map без записи для ПФС
        ReadOnlyEntity root = mock(ReadOnlyEntity.class);
        ReadOnlyEntity psn = mockPsnWithId(99L);

        var error = new ValidationError.PsnError(psn);
        var failure = new ValidationFailure("msg", List.of("PSN-99"), List.of(error));

        // Resolver возвращает map с другим id — для PSN-99 контекста нет
        when(parentChainResolver.resolve(eq(root), any())).thenReturn(Map.of());
        when(errorReportRowBuilder.build(eq(error), any(ErrorRowContext.class)))
                .thenReturn(sampleRow());

        // Должно отработать без NPE
        service.save(root, failure, CALC_ID);

        // builder вызван с fallback-контекстом (stream/cluster/team = null)
        ArgumentCaptor<ErrorRowContext> ctxCaptor = ArgumentCaptor.forClass(ErrorRowContext.class);
        verify(errorReportRowBuilder).build(eq(error), ctxCaptor.capture());

        ErrorRowContext used = ctxCaptor.getValue();
        assertTrue(used.stream() == null && used.cluster() == null && used.team() == null,
                "fallback контекст: только psn заполнен");
        assertEquals(psn, used.psn());
    }

    @Test
    void uniquePsnsExtracted_resolverGetsDeduplicatedSet() {
        // 3 ошибки на одной ПФС → resolver получает 1 ПФС, не 3
        ReadOnlyEntity root = mock(ReadOnlyEntity.class);
        ReadOnlyEntity psn = mockPsnWithId(1L);

        var err1 = new ValidationError.AssignmentError(psn, mockEntity(), mockRelation());
        var err2 = new ValidationError.AssignmentError(psn, mockEntity(), mockRelation());
        var err3 = new ValidationError.AssignmentError(psn, mockEntity(), mockRelation());

        var failure = new ValidationFailure(
                "msg", List.of("PSN-1"), List.of(err1, err2, err3));

        when(parentChainResolver.resolve(eq(root), any()))
                .thenReturn(Map.of(1L, new ErrorRowContext(null, null, null, psn)));
        when(errorReportRowBuilder.build(any(), any())).thenReturn(sampleRow());

        service.save(root, failure, CALC_ID);

        // Resolver получил коллекцию из 1 ПФС, не 3
        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<ReadOnlyEntity>> psnsCaptor =
                ArgumentCaptor.forClass(java.util.Collection.class);
        verify(parentChainResolver).resolve(eq(root), psnsCaptor.capture());
        assertEquals(1, psnsCaptor.getValue().size(),
                "уникальные ПФС: 3 ошибки → 1 ПФС");

        // Но в БД сохраняется 3 строки (по одной на ошибку)
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<JpaErrorReportRow>> savedCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(errorReportRowRepository).saveAll(savedCaptor.capture());
        assertEquals(3, toList(savedCaptor.getValue()).size(),
                "3 ошибки → 3 Entity (по строке на ошибку, ТЗ Excel.Ошибки)");
    }

    // ─── helpers ─────────────────────────────────────────────────────────

    private ReadOnlyEntity mockPsnWithId(long id) {
        ReadOnlyEntity e = mock(ReadOnlyEntity.class);
        lenient().when(e.getId()).thenReturn(id);
        return e;
    }

    private ReadOnlyEntity mockEntity() {
        return mock(ReadOnlyEntity.class);
    }

    private ReadOnlyRelation mockRelation() {
        return mock(ReadOnlyRelation.class);
    }

    private ErrorReportRow sampleRow() {
        return new ErrorReportRow(
                null, null, null, null, null, null,
                "PSN-1", "name", "Обеспечена", "Да", "Нет",
                null, null, null, null, null,
                null, null, null, null, null, null, null,
                "stub"
        );
    }

    private static <T> List<T> toList(Iterable<T> iterable) {
        List<T> list = new java.util.ArrayList<>();
        iterable.forEach(list::add);
        return list;
    }
}
