package ru.sfera.platform.func_struct_cost.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.func_struct_cost.exception.ValidationException;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.util.Map;

import static ru.sfera.platform.func_struct_cost.service.PluginFuncStructureCalcService.CALC_ENTITY_TYPES;

@Component
@RequiredArgsConstructor
public class FuncStructCalcValidator {

    private static final String SUPER_SPRINT_TYPE = "superSprint";
    private static final String YEAR_TYPE = "year";

    private final PublicEntityService entityService;
    private final CatalogService catalogService;

    public void validateCalculationRequest(String entityNumber, Integer year, String superSprintNumber) {
        validateEntity(entityNumber);
        validatePeriod(year, superSprintNumber);
    }

    public void validateEntityNumber(String entityNumber) {
        validateEntity(entityNumber);
    }

    private void validateEntity(String entityNumber) {
        if (entityNumber == null || entityNumber.isBlank()) {
            throw new ValidationException(
                    "Нет объекта для расчета",
                    "Не передан объект функциональной структуры, для которого производится расчет"
            );
        }
        var entity = entityService.getEntityOptional(entityNumber);
        if (entity.isEmpty() || !isEntityTypeCorrect(entity.get().getType().getCode())) {
            throw new ValidationException(
                    "Нет объекта для расчета",
                    "Объект функциональной структуры не найден среди стримов, кластеров и команд."
            );
        }
    }

    private void validatePeriod(Integer year, String superSprintNumber) {
        if (year == null && superSprintNumber == null) {
            throw new ValidationException(
                    "Не указан период расчета",
                    "Выберите суперспринт или год для проведения расчета"
            );
        }
        if (year != null && superSprintNumber != null) {
            throw new ValidationException(
                    "Не указан период расчета",
                    "Выберите суперспринт или год для проведения расчета"
            );
        }
        if (superSprintNumber != null) {
            validateSuperSprint(superSprintNumber);
        } else {
            validateYear(year);
        }
    }

    private void validateSuperSprint(String superSprintNumber) {
        var results = catalogService.getCatalogByType(
                SUPER_SPRINT_TYPE,
                "name = '%s'".formatted(superSprintNumber),
                Pageable.ofSize(1)
        );
        if (results.isEmpty()) {
            throw new ValidationException(
                    "Не найдем суперспринт",
                    "В справочнике superSprint не найден этот суперспринт"
            );
        }
    }

    private void validateYear(Integer year) {
        String yearAsName = String.valueOf(year);
        Map<String, Entity> yearCatalog = catalogService.getCatalogByType(YEAR_TYPE);
        boolean found = yearCatalog != null && yearCatalog.values().stream()
                .anyMatch(entity -> entity != null && yearAsName.equals(entity.getName()));
        if (!found) {
            throw new ValidationException(
                    "Не найден год",
                    "В справочнике year не найден этот год"
            );
        }
    }

    private boolean isEntityTypeCorrect(String entityTypeCode) {
        return CALC_ENTITY_TYPES.contains(entityTypeCode);
    }
}