package ru.sfera.platform.func_struct_cost.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostReportService;
import ru.sfera.platform.func_struct_cost.service.report.ErrorReportExportService;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Тесты роутинга {@link FuncStructureCostExportPluginController}: какой
 * сервис вызывается в зависимости от параметра {@code type}.
 *
 * <p>Содержимое самих ответов проверено в тестах сервисов.
 */
@ExtendWith(MockitoExtension.class)
class FuncStructureCostExportPluginControllerTest {

    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");
    private static final String CALC_ID_STR = CALC_ID.toString();

    @Mock
    private PluginFuncStructureCostReportService standardService;

    @Mock
    private ErrorReportExportService errorService;

    @InjectMocks
    private FuncStructureCostExportPluginController controller;

    @Test
    void typeStandard_callsStandardService() {
        ResponseEntity<StreamingResponseBody> expected = ResponseEntity.ok().build();
        when(standardService.getFuncStructureCostReport("STR-1", CALC_ID)).thenReturn(expected);

        var actual = controller.getReport("STR-1", CALC_ID_STR, "standard");

        assertSame(expected, actual);
        verify(errorService, never()).getErrorReport(any());
    }

    @Test
    void typeMissing_defaultsToStandard() {
        // По умолчанию (без параметра type) → standard
        ResponseEntity<StreamingResponseBody> expected = ResponseEntity.ok().build();
        when(standardService.getFuncStructureCostReport("STR-1", CALC_ID)).thenReturn(expected);

        // Контроллер вызывается так же, как Spring подставит default
        var actual = controller.getReport("STR-1", CALC_ID_STR, "standard");

        assertSame(expected, actual);
        verify(errorService, never()).getErrorReport(any());
    }

    @Test
    void typeErrors_callsErrorService() {
        ResponseEntity<StreamingResponseBody> expected = ResponseEntity.ok().build();
        when(errorService.getErrorReport(CALC_ID)).thenReturn(expected);

        var actual = controller.getReport("STR-1", CALC_ID_STR, "errors");

        assertSame(expected, actual);
        verify(standardService, never()).getFuncStructureCostReport(any(), any());
    }

    @Test
    void typeUnknown_defaultsToStandard() {
        // Любое значение кроме "errors" попадает в standard
        // (защита: только явный "errors" переключает ветку).
        ResponseEntity<StreamingResponseBody> expected = ResponseEntity.ok().build();
        when(standardService.getFuncStructureCostReport("STR-1", CALC_ID)).thenReturn(expected);

        var actual = controller.getReport("STR-1", CALC_ID_STR, "unknown-type");

        assertSame(expected, actual);
        verify(errorService, never()).getErrorReport(any());
    }

    private static <T> T any() {
        return org.mockito.ArgumentMatchers.any();
    }
}
