package ru.sfera.platform.func_struct_cost.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostReportService;
import ru.sfera.platform.func_struct_cost.service.report.ErrorReportExportService;

import java.util.UUID;


@RestController
@RequestMapping("/api/v1/export/func-structure/plugin")
@RequiredArgsConstructor
public class FuncStructureCostExportPluginController {

    /** Тип экспорта: стандартный отчёт о расчёте. */
    static final String TYPE_STANDARD = "standard";
    /** Тип экспорта: отчёт об ошибках валидации (ТЗ Excel.Ошибки). */
    static final String TYPE_ERRORS = "errors";

    private final PluginFuncStructureCostReportService funcStructureCostReportService;
    private final ErrorReportExportService errorReportExportService;

    /**
     * Экспорт XLSX по калькуляции.
     *
     * <p>Параметр {@code type} определяет, какой отчёт отдаётся:
     * <ul>
     *   <li>{@code standard} (по умолчанию) — стандартный отчёт о
     *       расчёте стоимости (24 атрибута по каждому объекту ФС);</li>
     *   <li>{@code errors} — отчёт об ошибках валидации (ТЗ Excel.Ошибки):
     *       детальный список ПФС/назначений, не прошедших проверку.
     *       Доступен только если расчёт упал на pre-валидации (статус ERROR).</li>
     * </ul>
     *
     * @param entityNumber  номер объекта расчёта (стрим/кластер/команда).
     *                      Для {@code type=errors} не используется, но передаётся
     *                      для обратной совместимости URL.
     * @param calculationId UUID калькуляции
     * @param type          {@code standard} (default) или {@code errors}
     */
    @GetMapping
    public ResponseEntity<StreamingResponseBody> getReport(
            @RequestParam(name = "entityNumber") String entityNumber,
            @RequestParam(name = "calculationId") String calculationId,
            @RequestParam(name = "type", required = false, defaultValue = TYPE_STANDARD) String type
    ) {
        UUID calcId = UUID.fromString(calculationId);
        return TYPE_ERRORS.equals(type)
                ? errorReportExportService.getErrorReport(calcId)
                : funcStructureCostReportService.getFuncStructureCostReport(entityNumber, calcId);
    }

}


