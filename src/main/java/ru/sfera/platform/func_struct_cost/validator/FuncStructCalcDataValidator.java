package ru.sfera.platform.func_struct_cost.validator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.func_struct_cost.model.enums.EntityStatus;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Pre-валидация данных перед расчётом стоимости (ТЗ 3.3).
 *
 * <p>Проверяет, что у внешних ПФС, попадающих в расчёт, есть достаточно данных
 * для вычисления стоимости:
 * <ul>
 *   <li>{@code plannedRate} заполнено у каждой подходящей ПФС;</li>
 *   <li>{@code resourceRate} заполнено и {@literal > 0} в каждом подходящем
 *       внешнем назначении.</li>
 * </ul>
 *
 * <p>Если ошибки есть — возвращает {@link ValidationFailure} с сообщением
 * {@literal "У позиций в системе отсутствует ставка позиции: <номера через ', '>"},
 * где номера ПФС из обеих проверок объединены в один отсортированный список
 * (вариант A из обсуждения).
 *
 * <p>Если ошибок нет — возвращает {@link Optional#empty()}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FuncStructCalcDataValidator {

    private static final String FUNC_POSITION_TYPE = "funcPosition";

    // Коды кастомных полей и свойств связей
    private static final String POSITION_TYPE_FIELD = "positionType";
    private static final String POSITION_TYPE_EXTERNAL = "external";
    private static final String IS_PLANNED_FIELD = "isPlanned";
    private static final String START_DATE_FIELD = "startDate";
    private static final String END_DATE_FIELD = "endDate";
    private static final String PLANNED_RATE_FIELD = "plannedRate";
    private static final String ENGAGEMENT_FORMAT_FIELD = "engagementFormat";
    private static final String RESOURCE_RATE_PROPERTY = "resourceRate";
    private static final String SHARE_PROPERTY = "share";

    // Типы связей-назначений на ПФС
    private static final List<String> ASSIGNMENT_RELATION_TYPES = List.of("internal", "external");
    private static final String EXTERNAL_RELATION_TYPE = "external";

    // Сообщение об ошибке (вариант A — единое сообщение, объединённый список ПФС)
    private static final String ERROR_HEADER = "У позиций в системе отсутствует ставка позиции";

    private final PublicEntityService entityService;
    private final RelationPropertiesConverter relationPropertiesConverter;
    private final EngagementFormatRegistry engagementFormats;

    /**
     * @param rootEntity объект ФС, по которому запускается расчёт (стрим/кластер/команда).
     * @param periodStart дата начала расчётного периода (включительно).
     * @param periodEnd дата окончания расчётного периода (включительно).
     * @return {@link ValidationFailure} с готовым сообщением об ошибке, если
     *         найдены ПФС/назначения с недостающими данными;
     *         {@link Optional#empty()} если всё в порядке.
     */
    public Optional<ValidationFailure> validate(ReadOnlyEntity rootEntity,
                                                LocalDate periodStart,
                                                LocalDate periodEnd) {
        List<ValidationError> errors = new ArrayList<>();

        List<ReadOnlyEntity> externalPsns = collectExternalPsns(rootEntity, periodStart, periodEnd);
        log.debug("Pre-валидация: найдено {} внешних ПФС для проверки", externalPsns.size());

        // 1. ПФС без plannedRate (ТЗ 3.3, п.1.2)
        for (ReadOnlyEntity psn : externalPsns) {
            if (psn.getCustomFieldsValueByCode(PLANNED_RATE_FIELD) == null) {
                errors.add(new ValidationError.PsnError(psn));
            }
        }

        // 2. Внешние назначения без resourceRate или с 0 (ТЗ 3.3, п.1.3).
        // ТЗ Excel.Ошибки: «Если в ПФС несколько ошибочных назначений, то по
        // каждой ошибке должна быть сформирована своя строка» — поэтому
        // добавляем по одной ошибке на КАЖДОЕ плохое назначение, а не
        // одну ошибку на ПФС.
        for (ReadOnlyEntity psn : externalPsns) {
            psn.getDirectRelations().stream()
                    .filter(rel -> EXTERNAL_RELATION_TYPE.equals(rel.getRelationType().getCode()))
                    .filter(rel -> isAssignmentStatusValid(rel.getRelatedEntity()))
                    .filter(rel -> isAssignmentInPeriod(rel, periodStart, periodEnd))
                    .filter(rel -> !isResourceRateValid(rel))
                    .forEach(rel -> errors.add(new ValidationError.AssignmentError(
                            psn, rel.getRelatedEntity(), rel)));
        }

        if (errors.isEmpty()) {
            return Optional.empty();
        }

        // Список уникальных номеров ПФС в стабильном порядке — для error_message
        // и обратной совместимости (старые потребители читают failedPositionNumbers).
        List<String> failedPsnNumbers = errors.stream()
                .map(e -> e.psn().getNumber())
                .collect(Collectors.toCollection(TreeSet::new))
                .stream().toList();

        String errorMessage = ERROR_HEADER + ": " + String.join(", ", failedPsnNumbers);
        log.info("Pre-валидация не пройдена: {} (всего {} строк ошибок)",
                errorMessage, errors.size());
        return Optional.of(new ValidationFailure(errorMessage, failedPsnNumbers, errors));
    }

    /**
     * Рекурсивно обходит дерево сущностей под {@code root} и собирает все ПФС,
     * подходящие под фильтры из ТЗ 3.3, п.1.1–1.2:
     * <ul>
     *     <li>{@code type = funcPosition};</li>
     *     <li>{@code positionType = external};</li>
     *     <li>статус: {@code provided/need/closed} ИЛИ {@code (draft AND isPlanned=true)};</li>
     *     <li>{@code engagementFormat NOT IN (В, Вк, Г)};</li>
     *     <li>период действия ПФС {@code (startDate..endDate)} пересекается
     *         с расчётным периодом.</li>
     * </ul>
     */
    private List<ReadOnlyEntity> collectExternalPsns(ReadOnlyEntity root,
                                                      LocalDate periodStart,
                                                      LocalDate periodEnd) {
        List<ReadOnlyEntity> result = new java.util.ArrayList<>();
        Set<Long> visited = new HashSet<>();
        collectExternalPsnsRecursive(root, periodStart, periodEnd, result, visited);
        return result;
    }

    private void collectExternalPsnsRecursive(ReadOnlyEntity entity,
                                               LocalDate periodStart,
                                               LocalDate periodEnd,
                                               List<ReadOnlyEntity> acc,
                                               Set<Long> visited) {
        if (entity == null || !visited.add(entity.getId())) {
            return;
        }

        // Прямые подчинённые ПФС через связи
        for (ReadOnlyRelation rel : entity.getDirectRelations()) {
            ReadOnlyEntity related = rel.getRelatedEntity();
            if (related == null) {
                continue;
            }
            if (FUNC_POSITION_TYPE.equals(related.getType().getCode())
                && matchesFilter(related, periodStart, periodEnd)) {
                acc.add(related);
            }
        }
        // Дочерние entity (стрим → кластер → команда → ПФС)
        for (ReadOnlyEntity child : entityService.findByParent(entity)) {
            collectExternalPsnsRecursive(child, periodStart, periodEnd, acc, visited);
        }
    }

    private boolean matchesFilter(ReadOnlyEntity psn, LocalDate periodStart, LocalDate periodEnd) {
        // 1. positionType = external
        Object positionType = psn.getCustomFieldsValueByCode(POSITION_TYPE_FIELD);
        if (!POSITION_TYPE_EXTERNAL.equals(String.valueOf(positionType))) {
            return false;
        }

        // 2. статус
        if (!isPsnStatusValid(psn)) {
            return false;
        }

        // 3. engagementFormat NOT IN (В, Вк, Г)
        // Берём формат с первого назначения — согласовано с calcEntityAndChildren.
        if (hasSpecialEngagementFormat(psn)) {
            return false;
        }

        // 4. Даты ПФС пересекаются с расчётным периодом
        return overlapsPeriod(
                (LocalDate) psn.getCustomFieldsValueByCode(START_DATE_FIELD),
                (LocalDate) psn.getCustomFieldsValueByCode(END_DATE_FIELD),
                periodStart, periodEnd
        );
    }

    /** {@code provided/need/closed} ИЛИ {@code (draft AND isPlanned=true)}. */
    private boolean isPsnStatusValid(ReadOnlyEntity psn) {
        String status = CustomFieldsUtil.getStatusCode(psn);
        if (EntityStatus.isOneOfStatuses(status,
                EntityStatus.PROVIDED, EntityStatus.NEED, EntityStatus.CLOSED)) {
            return true;
        }
        if (EntityStatus.DRAFT.getValue().equals(status)) {
            Object isPlanned = psn.getCustomFieldsValueByCode(IS_PLANNED_FIELD);
            return Boolean.TRUE.equals(isPlanned);
        }
        return false;
    }

    /** {@code draft/need/provided/closed}. Признак {@code isPlanned} здесь не учитывается. */
    private boolean isAssignmentStatusValid(ReadOnlyEntity assignment) {
        if (assignment == null) {
            return false;
        }
        String status = CustomFieldsUtil.getStatusCode(assignment);
        return EntityStatus.isOneOfStatuses(status,
                EntityStatus.DRAFT, EntityStatus.NEED,
                EntityStatus.PROVIDED, EntityStatus.CLOSED);
    }

    private boolean hasSpecialEngagementFormat(ReadOnlyEntity psn) {
        return psn.getDirectRelations().stream()
                .filter(rel -> ASSIGNMENT_RELATION_TYPES.contains(rel.getRelationType().getCode()))
                .findFirst()
                .map(rel -> relationPropertiesConverter.getRelationProperty(
                        rel.getProperties(), ENGAGEMENT_FORMAT_FIELD))
                .filter(format -> !format.isEmpty())
                .map(engagementFormats::isSpecial)
                .orElse(false);
    }

    private boolean isAssignmentInPeriod(ReadOnlyRelation relation,
                                          LocalDate periodStart,
                                          LocalDate periodEnd) {
        LocalDate aStart = parseRelationDate(relation, START_DATE_FIELD);
        LocalDate aEnd = parseRelationDate(relation, END_DATE_FIELD);
        return overlapsPeriod(aStart, aEnd, periodStart, periodEnd);
    }

    private boolean isResourceRateValid(ReadOnlyRelation relation) {
        String rate = relationPropertiesConverter.getRelationProperty(
                relation.getProperties(), RESOURCE_RATE_PROPERTY);
        if (rate == null || rate.isBlank()) {
            return false;
        }
        try {
            return new BigDecimal(rate).compareTo(BigDecimal.ZERO) > 0;
        } catch (NumberFormatException e) {
            log.warn("Невалидное значение resourceRate='{}', трактую как невалидное", rate);
            return false;
        }
    }

    private LocalDate parseRelationDate(ReadOnlyRelation relation, String property) {
        String str = relationPropertiesConverter.getRelationProperty(relation.getProperties(), property);
        if (str == null || str.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(str);
        } catch (DateTimeParseException e) {
            log.warn("Не удалось распарсить дату relation property '{}'={}", property, str);
            return null;
        }
    }

    /**
     * Пересечение интервала [aStart..aEnd] с [periodStart..periodEnd].
     * {@code null} в границах ПФС/назначения — открытая граница.
     */
    private boolean overlapsPeriod(LocalDate aStart, LocalDate aEnd,
                                    LocalDate periodStart, LocalDate periodEnd) {
        if (aStart != null && aStart.isAfter(periodEnd)) {
            return false;
        }
        if (aEnd != null && aEnd.isBefore(periodStart)) {
            return false;
        }
        return true;
    }
}
