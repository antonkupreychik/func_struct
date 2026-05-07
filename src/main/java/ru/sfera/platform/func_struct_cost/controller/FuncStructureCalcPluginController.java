package ru.sfera.platform.func_struct_cost.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostGroupedDto;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.model.enums.PeriodType;
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCalcHierarchyCostService;
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCalcService;
import ru.sfera.platform.func_struct_cost.validator.FuncStructCalcValidator;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Расчёт стоимости функциональной структуры", description = "API для запуска расчётов и получения иерархии стоимости")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/calc/func-structure/plugin")
public class FuncStructureCalcPluginController {

    private final PluginFuncStructureCalcService funcStructureCalcService;
    private final PluginFuncStructureCalcHierarchyCostService funcStructureCalcHierarchyCostService;
    private final FuncStructCalcValidator validator;

    @Operation(
            summary = "Запустить расчёт стоимости",
            description = """
                    Создаёт запись расчёта и запускает его асинхронно.
                    Необходимо передать либо `year`, либо `superSprintNumber` — но не оба одновременно.
                    Параметры `start` и `end` не должны присутствовать в запросе.
                    """
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Расчёт успешно создан и запущен",
                    content = @Content(schema = @Schema(implementation = JpaFuncStructCost.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Ошибка валидации: не передан entityNumber, не найдена сущность, не указан период или период не найден в справочнике",
                    content = @Content(schema = @Schema(example = """
                            {
                              "header": "Не указан период расчета",
                              "message": "Выберите суперспринт или год для проведения расчета"
                            }
                            """))
            )
    })
    @PostMapping(params = {"!start", "!end"})
    public ResponseEntity<JpaFuncStructCost> getCalculations(
            @Parameter(description = "Номер сущности (стрим, кластер или команда)", required = true, example = "STREAM-1")
            @RequestParam("entityNumber") String entityNumber,
            @Parameter(description = "Год расчёта. Передаётся либо год, либо суперспринт", example = "2025")
            @RequestParam(name = "year", required = false) Integer year,
            @Parameter(description = "Название суперспринта. Передаётся либо год, либо суперспринт", example = "1-й квартал 2025 года - 01.01.25 - 31.03.25")
            @RequestParam(name = "superSprintNumber", required = false) String superSprintNumber,
            @Parameter(description = "Включать ли технический спринт в расчёт", example = "false")
            @RequestParam(name = "includeTechSprint", required = false) boolean includeTechSprint
    ) {
        validator.validateCalculationRequest(entityNumber, year, superSprintNumber);
        JpaFuncStructCost cost = funcStructureCalcService.blankCost(entityNumber, year, superSprintNumber, includeTechSprint);
        funcStructureCalcService.calculate(cost.getId());
        return ResponseEntity.ok(cost);
    }

    @Operation(
            summary = "Получить иерархию расчётов по периоду",
            description = """
                    Возвращает список сгруппированных расчётов стоимости для указанной сущности.
                    Фильтрация по периоду определяется параметром periodType.
                    Если periodType не передан — фильтрация по периоду не применяется.
                    """
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Список расчётов успешно получен",
                    content = @Content(schema = @Schema(implementation = FuncStructCostGroupedDto.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Ошибка валидации: не передан entityNumber или сущность не найдена",
                    content = @Content(schema = @Schema(example = """
                            {
                              "header": "Нет объекта для расчета",
                              "message": "Объект функциональной структуры не найден среди стримов, кластеров и команд."
                            }
                            """))
            )
    })
    @GetMapping("/hierarchy")
    public ResponseEntity<Page<FuncStructCostGroupedDto>> getHierarchy(
            @Parameter(description = "Номер сущности (стрим, кластер или команда)", required = true, example = "STR-123")
            @RequestParam(name = "entityNumber") String entityNumber,
            @Parameter(description = "Дата начала фильтрации по createDate", example = "01-01-2026")
            @RequestParam(name = "start", required = false) LocalDate start,
            @Parameter(description = "Дата окончания фильтрации по createDate", example = "30-04-2026")
            @RequestParam(name = "end", required = false) LocalDate end,
            @Parameter(description = """
                    Тип периода для фильтрации. Возможные значения: YEAR, SUPER_SPRINT.
                    Если переданы оба — фильтруем по year ИЛИ superSprintNumber.
                    Если только YEAR — игнорируем superSprintNumber.
                    Если только SUPER_SPRINT — игнорируем year.
                    Если не передан — фильтрация по периоду не применяется.
                    """, example = "YEAR,SUPER_SPRINT")
            @RequestParam(name = "periodType", required = false) List<PeriodType> periodType,
            @Parameter(description = "Список годов для фильтрации. Применяется согласно periodType", example = "2026")
            @RequestParam(name = "year", required = false) List<Integer> year,
            @Parameter(description = "Список суперспринтов для фильтрации. Применяется согласно periodType", example = "CATALOG-123")
            @RequestParam(name = "superSprintNumber", required = false) List<String> superSprintNumber,
            @Parameter(description = """
                    Фильтр по признаку включения технического спринта.
                    true — только записи с includeTechSprint = true (для 1СС, 4СС и годовых).
                    false — только записи с includeTechSprint = false или не задан (для 1СС, 4СС и годовых).
                    Не передан — возвращаем все записи.
                    """, example = "true")
            @RequestParam(name = "includeTechSprint", required = false) Boolean includeTechSprint,
            @Parameter(description = "Номер страницы (начиная с 0)", example = "0")
            @RequestParam(name = "page", defaultValue = "0") int page,
            @Parameter(description = "Размер страницы (начиная с 1)", example = "10")
            @RequestParam(name = "size", defaultValue = "10") int size,
            @Parameter(description = "Сортировка в формате field,asc|desc", example = "startDate,asc")
            @RequestParam(name = "sort", required = false) String sort
    ) {
        validator.validateEntityNumber(entityNumber);
        Pageable pageable = buildPageable(page, size, sort);
        var result = funcStructureCalcHierarchyCostService.getHierarchyCostDto(
                entityNumber, start, end, periodType, year, superSprintNumber, includeTechSprint, pageable
        );
        return ResponseEntity.ok(result);
    }


    @Operation(
            summary = "Получить иерархию расчёта по ID",
            description = "Возвращает сгруппированный расчёт стоимости по идентификатору расчёта. Опционально можно указать номер сущности для фильтрации дочерних элементов."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Расчёт успешно получен",
                    content = @Content(schema = @Schema(implementation = FuncStructCostGroupedDto.class))
            ),
            @ApiResponse(responseCode = "404", description = "Расчёт с указанным ID не найден")
    })
    @GetMapping("/hierarchy/{calculationId}")
    public ResponseEntity<FuncStructCostGroupedDto> getHierarchy(
            @Parameter(description = "UUID расчёта", required = true, example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
            @PathVariable UUID calculationId,

            @Parameter(description = "Номер сущности для фильтрации дочерних элементов иерархии", example = "STREAM-1")
            @RequestParam(name = "entityNumber", required = false) String entityNumber
    ) {
        var cost = funcStructureCalcService.getHierarchyCostDto(entityNumber, calculationId);
        return ResponseEntity.ok(cost);
    }

    @Operation(
            summary = "Удалить расчёт по ID",
            description = "Удаляет все записи расчёта по указанному идентификатору и возвращает пустую структуру иерархии."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Расчёт успешно удалён, возвращена пустая иерархия",
                    content = @Content(schema = @Schema(implementation = FuncStructCostGroupedDto.class))
            ),
            @ApiResponse(responseCode = "404", description = "Расчёт с указанным ID не найден")
    })
    @DeleteMapping("/hierarchy/{calculationId}")
    public ResponseEntity<FuncStructCostGroupedDto> removeHierarchy(
            @Parameter(description = "UUID расчёта", required = true, example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
            @PathVariable UUID calculationId
    ) {
        var cost = funcStructureCalcService.removeHierarchy(calculationId);
        return ResponseEntity.ok(cost);
    }

    private Pageable buildPageable(int page, int size, String sort) {
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc")
                    ? Sort.Direction.DESC
                    : Sort.Direction.ASC;
            return PageRequest.of(page, size, Sort.by(direction, field));
        }
        return PageRequest.of(page, size);
    }
}