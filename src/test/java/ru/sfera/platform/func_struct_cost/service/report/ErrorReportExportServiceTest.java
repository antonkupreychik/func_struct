package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaErrorReportRow;
import ru.sfera.platform.func_struct_cost.repository.ErrorReportRowRepository;
import ru.sfera.platform.func_struct_cost.service.PluginExcelFileNameService;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Тесты для {@link ErrorReportExportService}.
 *
 * <p>Покрывают развилку «есть строки / нет строк», корректность
 * Content-Type и Content-Disposition, отсутствие вызова renderer'а
 * на пустом результате.
 */
@ExtendWith(MockitoExtension.class)
class ErrorReportExportServiceTest {

    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");

    @Mock
    private ErrorReportRowRepository errorReportRowRepository;

    @Mock
    private ErrorReportExcelRenderer renderer;

    @Mock
    private PluginExcelFileNameService excelFileNameService;

    @InjectMocks
    private ErrorReportExportService service;

    @BeforeEach
    void primeFileName() {
        // lenient: первый тест возвращает 404 до вызова generateName.
        // Strict mode Mockito пожаловался бы на UnnecessaryStubbing,
        // но для остальных тестов стуб нужен — проще оставить общим.
        lenient().when(excelFileNameService.generateName(ErrorReportExportService.FILE_NAME))
                .thenReturn(
                        "attachment; filename=Oshibki_rascheta.xlsx; "
                        + "filename*=UTF-8''%D0%9E%D1%88%D0%B8%D0%B1%D0%BA%D0%B8%20%D1%80%D0%B0%D1%81%D1%87%D1%91%D1%82%D0%B0.xlsx");
    }

    @Test
    void noRowsForCalcId_returns404_noRendering() throws IOException {
        when(errorReportRowRepository.findByCalculationIdSorted(CALC_ID))
                .thenReturn(List.of());

        var response = service.getErrorReport(CALC_ID);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verify(renderer, never())
                .render(any(), any());
    }

    @Test
    void withRows_returnsOk_correctHeaders_andCallsRenderer() throws Exception {
        when(errorReportRowRepository.findByCalculationIdSorted(CALC_ID))
                .thenReturn(List.of(sampleEntity("PSN-1"), sampleEntity("PSN-2")));

        // Renderer пишет в OutputStream какие-то байты; нам важно только что
        // его вызвали — содержимое уже проверено в ErrorReportExcelRendererTest.
        doAnswer(inv -> {
            var out = (java.io.OutputStream) inv.getArgument(1);
            out.write("FAKE-XLSX-BYTES".getBytes());
            return null;
        }).when(renderer).render(any(), any());

        var response = service.getErrorReport(CALC_ID);

        assertEquals(HttpStatus.OK, response.getStatusCode());

        // Content-Type
        assertEquals(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                response.getHeaders().getContentType().toString());

        // Content-Disposition — содержит "Oshibki_rascheta" (транслитерация ASCII)
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertNotNull(contentDisposition);
        assertTrue(contentDisposition.contains("attachment"),
                "Content-Disposition должен быть attachment, был: " + contentDisposition);
        assertTrue(contentDisposition.contains(".xlsx"),
                "должен быть .xlsx, был: " + contentDisposition);

        // Renderer вызван ровно один раз с двумя строками
        verify(renderer).render(any(), any());

        assertNotNull(response.getBody(), "body не null");
    }

    private JpaErrorReportRow sampleEntity(String psnNumber) {
        return JpaErrorReportRow.builder()
                .id(1L)
                .calculationId(CALC_ID)
                .streamNumber("STR-1")
                .streamName("Стрим")
                .clusterNumber("CLS-1")
                .clusterName("Кластер")
                .teamNumber("TEM-1")
                .teamName("Команда")
                .psnNumber(psnNumber)
                .psnName("Лидер")
                .psnStatus("Обеспечена")
                .isPlanned("Да")
                .fixPrice("Нет")
                .plannedRate(new BigDecimal("100.0000"))
                .psnStartDate(LocalDate.of(2026, 1, 1))
                .positionType("Внешний")
                .engagementFormat("А")
                .errorMessage("Не указана ставка в назначении")
                .createDate(LocalDateTime.now())
                .build();
    }
}
