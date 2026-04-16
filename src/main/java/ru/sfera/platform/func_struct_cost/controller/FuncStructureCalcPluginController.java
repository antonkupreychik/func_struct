package ru.sfera.platform.func_struct_cost.controller;

import lombok.RequiredArgsConstructor;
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
import ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCalcService;

import java.util.List;
import java.util.UUID;


@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/calc/func-structure/plugin")
public class FuncStructureCalcPluginController {

    private final PluginFuncStructureCalcService funcStructureCalcService;

    @PostMapping(params = {"!start", "!end"})
    public ResponseEntity<JpaFuncStructCost> getCalculations(
            @RequestParam("entityNumber") String entityNumber,
            @RequestParam(name = "year", required = false) Integer year,
            @RequestParam(name = "superSprintNumber", required = false) String superSprintNumber
    ) {
        if (year != null && superSprintNumber != null || year == null && superSprintNumber == null) {
            throw new IllegalArgumentException("Должен быть передан либо год либо суперспринт");
        }
        JpaFuncStructCost cost = funcStructureCalcService.blankCost(entityNumber, year, superSprintNumber);
        funcStructureCalcService.calculate(cost.getId());
        return ResponseEntity.ok(cost);
    }

    @GetMapping(value = "/hierarchy", params = {"!start", "!end"})
    public ResponseEntity<List<FuncStructCostGroupedDto>> getHierarchy(
            @RequestParam(name = "entityNumber") String entityNumber,
            @RequestParam(name = "year", required = false) Integer year,
            @RequestParam(name = "superSprintNumber", required = false) String superSprintNumber
    ) {
        var cost = funcStructureCalcService.getHierarchyCostDto(entityNumber, year, superSprintNumber);
        return ResponseEntity.ok(cost);
    }

    @GetMapping("/hierarchy/{calculationId}")
    public ResponseEntity<FuncStructCostGroupedDto> getHierarchy(
            @PathVariable UUID calculationId,
            @RequestParam(name = "entityNumber", required = false) String entityNumber
    ) {
        var cost = funcStructureCalcService.getHierarchyCostDto(entityNumber, calculationId);
        return ResponseEntity.ok(cost);
    }

    @DeleteMapping("/hierarchy/{calculationId}")
    public ResponseEntity<FuncStructCostGroupedDto> removeHierarchy(
            @PathVariable UUID calculationId
    ) {
        var cost = funcStructureCalcService.removeHierarchy(calculationId);
        return ResponseEntity.ok(cost);
    }


}
