package ru.sfera.platform.func_struct_cost.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;
import ru.sfera.platform.domain.User;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostGroupedDto;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;

import java.util.List;
import java.util.Map;


@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface PluginFuncStructCostMapper {

    default FuncStructCostGroupedDto toGroupedDto(List<JpaFuncStructCost> costs,
                                                  Map<Long, ReadOnlyEntity> entityMap,
                                                  Map<String, String> periodNames,
                                                  User user) {
        if (costs == null || costs.isEmpty()) {
            return null;
        }

        JpaFuncStructCost sample = costs.getFirst();
        FuncStructCostGroupedDto dto = new FuncStructCostGroupedDto();

        dto.setStartDate(sample.getStartDate());
        dto.setEndDate(sample.getEndDate());
        dto.setSuperSprint(sample.getSuperSprint());
        dto.setCreatedById(user.getId());
        dto.setCreatedByUsername(user.getLogin());
        dto.setCreateDate(sample.getCreateDate());
        dto.setStatus(sample.getStatus().name());
        dto.setErrorMessage(sample.getErrorMessage());
        dto.setCalculationId(sample.getCalculationId());
        dto.setIncludeTechSprint(sample.getIncludeTechSprint());

        dto.setPeriod(resolvePeriodName(sample, periodNames));
        dto.setPeriodNumber(resolvePeriodNumber(sample));

        dto.setCostsByEntity(costs
                .stream()
                .map(fsc -> toFuncStructCostDto(fsc, entityMap))
                .toList());

        return dto;
    }

    @Named("toFuncStructCostDto")
    default FuncStructCostGroupedDto.FuncStructCostDto toFuncStructCostDto(JpaFuncStructCost cost,
                                                                           Map<Long, ReadOnlyEntity> entityMap) {
        FuncStructCostGroupedDto.FuncStructCostDto dto = new FuncStructCostGroupedDto.FuncStructCostDto();

        ReadOnlyEntity entity = entityMap.get(cost.getEntityId());
        if (entity != null) {
            dto.setNumber(entity.getNumber());
            dto.setName(entity.getName());
        }

        ReadOnlyEntity parent = entityMap.get(cost.getParentId());
        if (parent != null) {
            dto.setParent(parent.getNumber());
        }

        dto.setCost(cost.getCost());
        dto.setRate(cost.getRate());
        dto.setShare(cost.getShare());
        dto.setWorkDays(cost.getWorkDays());
        dto.setWorkHours(cost.getWorkHours());
        dto.setUtilizationRate(cost.getUtilizationRate());

        dto.setProvidedPositionCount(cost.getProvidedPositionCount());
        dto.setExternalProvidedPositionCount(cost.getExternalProvidedPositionCount());
        dto.setExternalProvidedPositionNoFixPriceCount(cost.getExternalProvidedPositionNoFixPriceCount());
        dto.setTotalPositionCount(cost.getTotalPositionCount());

        return dto;
    }

    private String resolvePeriodName(JpaFuncStructCost sample, Map<String, String> periodNames) {
        if (sample.getSuperSprint() != null) {
            return periodNames.getOrDefault(sample.getSuperSprint(), sample.getSuperSprint());
        }
        if (sample.getStartDate() != null) {
            return String.valueOf(sample.getStartDate().getYear());
        }
        return null;
    }

    private String resolvePeriodNumber(JpaFuncStructCost sample) {
        if (sample.getSuperSprint() != null) {
            return sample.getSuperSprint();
        }
        if (sample.getStartDate() != null) {
            return String.valueOf(sample.getStartDate().getYear());
        }
        return null;
    }
}