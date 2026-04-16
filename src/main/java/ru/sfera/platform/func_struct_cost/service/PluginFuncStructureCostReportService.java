package ru.sfera.platform.func_struct_cost.service;

import lombok.SneakyThrows;
import org.apache.commons.codec.binary.Base64;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostGroupedDto;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostReport;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.repository.FuncStructCostRepository;
import ru.sfera.platform.func_struct_cost.service.comparator.TeamPathComparator;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import static java.util.Objects.requireNonNull;
import static ru.sfera.platform.func_struct_cost.model.dto.CalcStatus.NOT_STARTED;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CALC_DATE;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CALC_PERIOD;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.COST;
import static ru.sfera.platform.func_struct_cost.service.PluginExcelFileNameService.FAIL_FILE_NAME;
import static ru.sfera.platform.func_struct_cost.service.PluginExcelFileNameService.START_FILE_NAME;
import static ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostFieldsService.ATTRS_NAME;
import static ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostFieldsService.ATTRS_NUMBER;
import static ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostFieldsService.FUNC_STRUCT_ATTRIBUTE;
import static ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCostFieldsService.FUNC_STRUCT_NAME;

@Service
public class PluginFuncStructureCostReportService {

    private final DateTimeFormatter formatter = DateTimeFormatter.ofPattern(DATE_FORMAT_PATTERN);

    public static final String DATE_FORMAT_PATTERN_FILE_NAME = "ddMMyyyy";
    public static final String DATE_FORMAT_PATTERN_IN_FILE = "dd.MM.yyyy HH:mm";
    public static final String DATE_FORMAT_PATTERN= "dd.MM.yyyy";


    private final PluginFuncStructureCalcService funcStructureCalcService;
    private FuncStructCostGroupedDto hierarchyCostDto = new FuncStructCostGroupedDto();
    private final FuncStructCostRepository funcStructCostRepository;
    private final PluginFuncStructureCostFieldsService funcStructureCostFieldsService;
    private final PluginExcelFileNameService excelFileNameService;

    public PluginFuncStructureCostReportService(
            PluginFuncStructureCalcService funcStructureCalcService,
            FuncStructCostRepository funcStructCostRepository,
            PluginFuncStructureCostFieldsService funcStructureCostFieldsService, PluginExcelFileNameService excelFileNameService
    ) {
        this.funcStructureCalcService = funcStructureCalcService;
        this.funcStructCostRepository = funcStructCostRepository;
        this.funcStructureCostFieldsService = funcStructureCostFieldsService;
        this.excelFileNameService = excelFileNameService;
    }

    @Transactional
    public ResponseEntity<StreamingResponseBody> getFuncStructureCostReport(
            String entityNumber,
            UUID calculationId
    ) {
        var report = createFuncStructCostReport(entityNumber, calculationId);
        return report.report() != null && !report.report().isBlank()
                ? ResponseEntity.ok()
                .contentType(MediaType.valueOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, excelFileNameService.getResultFileName(report))
                .body(out -> out.write(Base64.decodeBase64(report.report())))
                : ResponseEntity.notFound().build();
    }

    private FuncStructCostReport createFuncStructCostReport(
            String entityNumber,
            UUID calculationId
    ) {
        var outputStream = new ByteArrayOutputStream();
        var exportFileName = createFuncStructCostReport(
                outputStream,
                entityNumber,
                calculationId
        );
        return new FuncStructCostReport(new String(Base64.encodeBase64(outputStream.toByteArray())), exportFileName);
    }


    private String createFuncStructCostReport(
            OutputStream outputStream,
            String entityNumber,
            UUID calculationId
    ) {
        var data = getValidFuncStructCostExportData(entityNumber, calculationId);
        if (data.isEmpty()) {
            return FAIL_FILE_NAME;
        }
        var attributes = getAttributesToExport(data);
        export(
                outputStream,
                data,
                funcStructureCostFieldsService.fields(attributes),
                funcStructureCostFieldsService.titles(attributes)
        );
        return getFuncStructCostFileName(entityNumber, calculationId);
    }

    private List<Map<String, String>> getValidFuncStructCostExportData(
        String entityNumber,
        UUID calculationId
    ) {
        hierarchyCostDto = funcStructureCalcService.getHierarchyCostDto(entityNumber, calculationId);
        var periodColumnTitle = this.getPeriodColumnValue(hierarchyCostDto);
        return funcStructureCalcService.getHierarchyCost(entityNumber, calculationId).stream()
            .filter(fsc -> !NOT_STARTED.equals(fsc.getStatus()))
            .map(fsc ->
                collectFuncStructCostData(
                    requireNonNull(extractPath(fsc.getPath(), entityNumber)),
                    hierarchyCostDto,
                    fsc,
                    periodColumnTitle
                )
            )
            .toList();
    }

    private String getPeriodColumnValue(FuncStructCostGroupedDto hierarchyCostDto) {
        if (!CollectionUtils.isEmpty(hierarchyCostDto.getCostsByEntity())) {
            return TeamPathComparator.PRIORITY.contains(hierarchyCostDto.getCostsByEntity().getFirst().getNumber().split("-")[0])
                ? hierarchyCostDto.getStartDate().format(formatter) + "-" + hierarchyCostDto.getEndDate().format(formatter)
                : Objects.nonNull(hierarchyCostDto.getSuperSprint())
                    ? hierarchyCostDto.getSuperSprint()
                    : String.valueOf(hierarchyCostDto.getStartDate().getYear());
        }
        return "";
    }

    private Map<String, String> collectFuncStructCostData(
        String[] arrayPath,
        FuncStructCostGroupedDto structCostGroupedDto,
        JpaFuncStructCost jpaFuncStructCost,
        String period
    ) {
        Map<String, String> collectMap = new HashMap<>();
        Arrays.stream(arrayPath).forEach(numberFsc ->
                addFuncStructCostToCollectMap(collectMap, numberFsc, structCostGroupedDto));
        putIfNotNull(
            collectMap,
            COST.getAttribute(),
            String.valueOf(jpaFuncStructCost.getCost())
        );
        putIfNotNull(
            collectMap,
            CALC_PERIOD.getAttribute(),
            period
        );
        putIfNotNull(
            collectMap,
            CALC_DATE.getAttribute(),
            getDateFormatWithPattern(jpaFuncStructCost.getCreateDate(), DATE_FORMAT_PATTERN_IN_FILE)
        );
        return collectMap;
    }

    private void addFuncStructCostToCollectMap(
        Map<String, String> collectMap,
        String numberFsc,
        FuncStructCostGroupedDto structCostGroupedDto
    ) {
        putIfNotNull(
            collectMap,
            getFuncStructCostAttribute(numberFsc, ATTRS_NAME),
            getFuncStructCostValue(structCostGroupedDto, numberFsc)
        );
        putIfNotNull(collectMap, getFuncStructCostAttribute(numberFsc, ATTRS_NUMBER), numberFsc);
    }

    private String getFuncStructCostValue(FuncStructCostGroupedDto entityDto, String fscNumber) {
        return entityDto.getCostsByEntity().stream()
            .filter(cbe -> cbe.getNumber().equalsIgnoreCase(fscNumber))
            .map(FuncStructCostGroupedDto.FuncStructCostDto::getName)
            .findFirst()
            .orElseThrow();
    }

    private String getFuncStructCostAttribute(String number, String key) {
        return FUNC_STRUCT_ATTRIBUTE.entrySet().stream()
            .filter(entry -> number.contains(entry.getKey()))
            .findFirst()
            .map(entry -> entry.getValue().get(key).get())
            .orElseThrow(() -> new IllegalArgumentException(
                "The entity number '" + number + "' does not match any of the supported attributes formats"));
    }

    private void putIfNotNull(Map<String, String> map, String key, Object value) {
        if (key != null && value != null) {
            map.put(key, value instanceof String ? (String) value : String.valueOf(value));
        }
    }

    public String getFuncStructCostFileName(String entityNumber, UUID calculationId) {
        var fsc = funcStructCostRepository.findByEntityNumberAndCalculationId(entityNumber, calculationId).orElseThrow();
        var parts = List.of(
            START_FILE_NAME,
            getFuncStructCostAttribute(entityNumber, FUNC_STRUCT_NAME),
            entityNumber,
            getFuncStructCostValue(hierarchyCostDto, entityNumber),
            getDateFormatWithPattern(fsc.getStartDate(), DATE_FORMAT_PATTERN_FILE_NAME),
            getDateFormatWithPattern(fsc.getEndDate(), DATE_FORMAT_PATTERN_FILE_NAME),
            getDateFormatWithPattern(LocalDate.now(), DATE_FORMAT_PATTERN_FILE_NAME)
        );
        return parts.stream()
            .map(s -> s.trim().replace(" ", "_"))
            .filter(s -> !s.isEmpty())
            .collect(Collectors.joining("_"));
    }

    private String getDateFormatWithPattern(Object localDate, String pattern) {
        if (localDate instanceof LocalDate ld) {
            return ld.format(DateTimeFormatter.ofPattern(pattern));
        }
        if (localDate instanceof LocalDateTime ldt) {
            return ldt.format(DateTimeFormatter.ofPattern(pattern));
        }
        return LocalDate.now().format(DateTimeFormatter.ofPattern(pattern));
    }

    private String[] extractPath(String fullPatch, String targetPatch) {
        return fullPatch.substring(fullPatch.indexOf(targetPatch)).split("\\.");
    }

    private List<String> getAttributesToExport(List<Map<String, String>> data) {
        return
                data.stream()
                        .flatMap(entry -> entry.entrySet().stream())
                        .map(Map.Entry::getKey)
                        .distinct()
                        .toList();
    }

    @SneakyThrows
    public void export(
            OutputStream outputStream,
            List<Map<String, String>> data,
            List<String> fields,
            List<String> titles
    ) {
        var workbook = new XSSFWorkbook();
        var sheet = workbook.createSheet("Лист 1");
        var cellStyle = workbook.createCellStyle();

        createTitle(titles, sheet, workbook);

        data.forEach(map -> {
            var row = sheet.createRow(sheet.getLastRowNum() + 1);
            for (int i = 0; i < fields.size(); i++) {
                var cell = row.createCell(i);
                cell.setCellStyle(cellStyle);
                cell.setCellValue(map.get(fields.get(i)));
            }
        });

        workbook.write(outputStream);
        workbook.close();
    }

    private static void createTitle(List<String> titles, XSSFSheet sheet, XSSFWorkbook workbook) {
        var header = sheet.createRow(0);
        var style = workbook.createCellStyle();
        var font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        for (int i = 0; i < titles.size(); i++) {
            Cell cell = header.createCell(i);
            cell.setCellStyle(style);
            cell.setCellValue(titles.get(i));
        }
    }

}
