package ru.sfera.platform.func_struct_cost.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostReportService;

import java.util.UUID;


@RestController
@RequestMapping("/api/v1/export/func-structure/plugin")
@RequiredArgsConstructor
public class FuncStructureCostExportPluginController {

    private final PluginFuncStructureCostReportService funcStructureCostReportService;

    @GetMapping
    public ResponseEntity<StreamingResponseBody> getReport(
            @RequestParam(name = "entityNumber") String entityNumber,
            @RequestParam(name = "calculationId") String calculationId
    ) {
        return funcStructureCostReportService.getFuncStructureCostReport(entityNumber, UUID.fromString(calculationId));
    }

}


