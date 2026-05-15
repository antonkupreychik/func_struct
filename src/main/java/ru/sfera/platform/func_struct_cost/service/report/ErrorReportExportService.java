package ru.sfera.platform.func_struct_cost.service.report;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import ru.sfera.platform.func_struct_cost.repository.ErrorReportRowRepository;
import ru.sfera.platform.func_struct_cost.service.PluginExcelFileNameService;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;

/**
 * Сервис экспорта Excel-файла «Ошибки» по конкретной калькуляции
 * (ТЗ Excel.Ошибки).
 *
 * <p>Используется веткой контроллера при {@code ?type=errors}:
 * <ol>
 *   <li>достаёт сохранённые строки из {@link ErrorReportRowRepository}
 *       в сортированном порядке (стрим → кластер → команда → ПФС →
 *       дата назначения);</li>
 *   <li>если строк нет — возвращает {@code 404 Not Found};</li>
 *   <li>иначе конвертирует Entity → {@link ErrorReportRow} и рендерит
 *       XLSX через {@link ErrorReportExcelRenderer};</li>
 *   <li>оборачивает результат в {@link ResponseEntity} с правильными
 *       Content-Type и Content-Disposition (имя файла через
 *       {@link PluginExcelFileNameService} — с транслитерацией кириллицы).</li>
 * </ol>
 *
 * <p>Сами строки записываются в БД при срабатывании pre-валидации
 * (ТЗ 3.3) — см. шаг интеграции в {@code PluginFuncStructureCalcService}.
 *
 * <p>Полностью отделён от
 * {@code PluginFuncStructureCostReportService} (стандартный отчёт по
 * успешному расчёту) — у двух отчётов разные источники данных и разные
 * структуры файла.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ErrorReportExportService {

    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    /** Базовое имя файла — пользователь увидит «Ошибки_расчёта.xlsx». */
    static final String FILE_NAME = "Ошибки расчёта";

    private final ErrorReportRowRepository errorReportRowRepository;
    private final ErrorReportExcelRenderer renderer;
    private final PluginExcelFileNameService excelFileNameService;

    @Transactional(readOnly = true)
    public ResponseEntity<StreamingResponseBody> getErrorReport(UUID calculationId) {
        var entities = errorReportRowRepository.findByCalculationIdSorted(calculationId);
        if (entities.isEmpty()) {
            log.info("Запрошен error-отчёт по calculationId={}, но строк ошибок нет",
                    calculationId);
            return ResponseEntity.notFound().build();
        }

        List<ErrorReportRow> rows = entities.stream()
                .map(e -> e.toRow())
                .toList();

        byte[] xlsx = renderToBytes(rows);

        return ResponseEntity.ok()
                .contentType(MediaType.valueOf(XLSX_MIME))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        excelFileNameService.generateName(FILE_NAME))
                .body((StreamingResponseBody) out -> out.write(xlsx));
    }

    @SneakyThrows
    private byte[] renderToBytes(List<ErrorReportRow> rows) {
        try (var baos = new ByteArrayOutputStream()) {
            renderer.render(rows, baos);
            return baos.toByteArray();
        }
    }
}
