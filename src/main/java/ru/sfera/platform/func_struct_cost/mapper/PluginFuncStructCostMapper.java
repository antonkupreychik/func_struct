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

        dto.setCostsByEntity(costs
                .stream()
                .map(fsc -> toFuncStructCostDto(fsc,
                        entityMap))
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
        ReadOnlyEntity parent = entityMap.get(cost.getEntityId());
        if (parent != null) {
            dto.setParent(parent.getNumber());
        }
        if (cost.getCost() != null) {
            dto.setCost(cost.getCost().doubleValue());
        }
        if (cost.getRate() != null) {
            dto.setRate(cost.getRate().doubleValue());
        }
        if (cost.getShare() != null) {
            dto.setShare(cost.getShare().doubleValue());
        }
        if (cost.getWorkDays() != null) {
            dto.setWorkDays(cost.getWorkDays());
        }
        if (cost.getWorkHours() != null) {
            dto.setWorkHours(cost.getWorkHours());
        }
        if (cost.getUtilizationRate() != null) {
            dto.setUtilizationRate(cost.getUtilizationRate().doubleValue());
        }
        return dto;
    }
}

