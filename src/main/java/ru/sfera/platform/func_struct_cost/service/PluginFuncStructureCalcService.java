package ru.sfera.platform.func_struct_cost.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import ru.sfera.platform.core.api.domains.DomainContextAware;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.domain.User;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.func_struct_cost.config.PluginFinanceFuncStructProperties;
import ru.sfera.platform.func_struct_cost.exception.ValidationException;
import ru.sfera.platform.func_struct_cost.mapper.PluginFuncStructCostMapper;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostGroupedDto;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructurePeriodDates;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.repository.FuncStructCostRepository;
import ru.sfera.platform.func_struct_cost.service.calc.CalculationContext;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.func_struct_cost.service.comparator.PathComparator;
import ru.sfera.platform.func_struct_cost.service.comparator.TeamPathComparator;
import ru.sfera.platform.func_struct_cost.validator.FuncStructCalcDataValidator;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.repositories.entity.EntityRepository;
import ru.sfera.platform.team.api.common.repository.RateHistoryRepository;
import ru.sfera.platform.team.api.common.service.CatalogService;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;
import ru.sfera.platform.team.api.finances.model.dto.Day;
import ru.sfera.platform.team.api.finances.model.dto.Month;
import ru.sfera.platform.team.api.security.utils.AuthenticationExtractor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toSet;
import static ru.sfera.platform.func_struct_cost.model.dto.CalcStatus.DONE;
import static ru.sfera.platform.func_struct_cost.model.dto.CalcStatus.ERROR;
import static ru.sfera.platform.func_struct_cost.model.dto.CalcStatus.IN_PROGRESS;
import static ru.sfera.platform.func_struct_cost.model.dto.CalcStatus.NOT_STARTED;
import static ru.sfera.platform.team.api.finances.util.FuncStructConstants.FUNC_POSITION_RELATION_TYPES;
import static ru.sfera.platform.team.api.finances.util.FuncStructConstants.RESOURCES_ASSIGNMENT_RELATION_TYPES;
import static ru.sfera.platform.team.api.finances.util.FuncStructConstants.SUPER_SPRINT_END_DATE;
import static ru.sfera.platform.team.api.finances.util.FuncStructConstants.SUPER_SPRINT_START_DATE;

@Service
@Slf4j
@RequiredArgsConstructor
public class PluginFuncStructureCalcService {

    public static final List<String> CALC_ENTITY_TYPES = List.of("stream", "cluster", "team");
    private static final int STATIC_DAYS = 1;
    private static final int WORK_HOURS = 8;

    // Коды кастомных полей для расчёта периода с учётом технических спринтов.
    // На сущности superSprint поля имеют тип STRING (хранятся как ISO yyyy-MM-dd),
    // на сущности year — тип DATE.
    private static final String YEAR_TYPE = "year";
    private static final String TECH_SPRINT_START_DATE = "techSprintStartDate";
    private static final String TECH_SPRINT_END_DATE = "techSprintEndDate";
    private static final String FIRST_TECH_SPRINT_START_DATE = "firstTechSprintStartDate";
    private static final String FIRST_TECH_SPRINT_END_DATE = "firstTechSprintEndDate";
    private static final String LAST_TECH_SPRINT_START_DATE = "lastTechSprintStartDate";
    private static final String LAST_TECH_SPRINT_END_DATE = "lastTechSprintEndDate";

    private final EntityRepository entityRepository;
    private final FuncStructCostRepository funcStructCostRepository;
    protected final RelationPropertiesConverter relationPropertiesConverter;
    private final FuncStructureCostCalendarService calendarService;
    private final CustomUserService userService;
    private final PublicEntityService entityService;
    private final PluginFuncStructCostMapper funcStructCostMapper;
    private final PluginFinanceFuncStructProperties financeFuncStructProperties;
    private final RateHistoryRepository rateHistoryRepository;
    private final CatalogService catalogService;
    private final DomainContextAware domainContextAware;
    private final FuncStructCalcDataValidator dataValidator;
    private final EngagementFormatRegistry engagementFormats;
    private final PathComparator pathComparator = new TeamPathComparator();

    protected boolean isEntityTypeCorrect(String entityTypeCode) {
        return CALC_ENTITY_TYPES.contains(entityTypeCode);
    }

    protected boolean isRoleCorrect(String roleCode) {
        return FUNC_POSITION_RELATION_TYPES.contains(roleCode);
    }


    @Transactional
    public JpaFuncStructCost blankCost(String entityNumber, Integer year, String superSprintNumber, boolean includeTechSprint) {
        var dates = getPeriodDates(year, superSprintNumber, includeTechSprint);
        return this.blankCost(entityNumber, dates.periodStartDate(), dates.periodEndDate(),
                superSprintNumber, year, includeTechSprint);
    }

    @Transactional
    public JpaFuncStructCost blankCost(String entityNumber, LocalDate start, LocalDate end,
                                       String superSprintNumber, Integer year, Boolean includeTechSprint) {
        ReadOnlyEntity entity = entityService.getEntity(entityNumber);
        if (!this.isEntityTypeCorrect(entity.getType().getCode())) {
            throw new IllegalArgumentException("Расчёт стоимости доступен только для Стрима, Кластера и Команды");
        }
        return funcStructCostRepository.save(JpaFuncStructCost.builder()
                .entityId(entity.getId())
                .path(entity.getNumber())
                .createDate(LocalDateTime.now())
                .startDate(start)
                .endDate(end)
                .superSprint(superSprintNumber)
                .year(year)
                .includeTechSprint(includeTechSprint)
                .createdById(userService.getUser(AuthenticationExtractor.getPrincipal()).getId())
                .status(IN_PROGRESS)
                .calculationId(UUID.randomUUID())
                .build());
    }

    @Transactional
    @Async("delegatingSecurityAsyncTaskExecutor")
    public void calculate(long funcStructCostId) {
        JpaFuncStructCost cost = funcStructCostRepository.findById(funcStructCostId).orElseThrow();
        engagementFormats.initIfNeeded();
        List<JpaFuncStructCost> costToSave = new ArrayList<>();
        try (var ignored = domainContextAware.onDefault()) {
            ReadOnlyEntity rootEntity = entityService.getEntityOptional(cost.getEntityId()).orElseThrow();

            // Pre-валидация ТЗ 3.3: проверка наличия plannedRate у внешних ПФС
            // и resourceRate у внешних назначений. При обнаружении проблем
            // помечаем расчёт ERROR и не запускаем основной расчёт.
            var failure = dataValidator.validate(rootEntity, cost.getStartDate(), cost.getEndDate());
            if (failure.isPresent()) {
                cost.setErrorMessage(failure.get().errorMessage());
                this.processException(
                        new ValidationException("Pre-валидация не пройдена", failure.get().errorMessage()),
                        cost);
                return;
            }

            // Контекст одного запуска расчёта — заменяет 7 отдельных параметров рекурсии.
            CalculationContext ctx = new CalculationContext(
                    cost.getStartDate(),
                    cost.getEndDate(),
                    cost.getSuperSprint(),
                    cost.getYear(),
                    cost.getIncludeTechSprint(),
                    cost.getCalculationId(),
                    costToSave
            );

            // Расчёт по поддереву root-сущности. Сама строка root уже сохранена
            // blankCost'ом, ниже её обновляем с финальной суммой и статусом.
            BigDecimal sum = aggregateRootEntity(rootEntity, cost.getPath(), ctx);

            cost.setCost(sum);
            cost.setStatus(DONE);
            costToSave.addFirst(cost);
            funcStructCostRepository.saveAll(costToSave);
        } catch (RestClientException e) {
            cost.setErrorMessage("Ошибка получения производственного календаря");
            this.processException(e, cost);
        } catch (Exception e) {
            this.processException(e, cost);
        }
    }

    private void processException(Exception e, JpaFuncStructCost cost) {
        log.error("Error in calculating funcCost {}", cost.getId());
        log.error("Exception: ", e);

        UUID calculationId = cost.getCalculationId();
        String errorMessage = cost.getErrorMessage();

        // ТЗ 3.5: при ошибке проставить status=ERROR на всех строках с этим calculation_id
        // и записать туда же error_message.
        List<JpaFuncStructCost> related = calculationId != null
                ? funcStructCostRepository.findAllByCalculationId(calculationId)
                : List.of();

        if (related == null || related.isEmpty()) {
            cost.setStatus(ERROR);
            funcStructCostRepository.save(cost);
            return;
        }

        related.forEach(row -> {
            row.setStatus(ERROR);
            if (errorMessage != null) {
                row.setErrorMessage(errorMessage);
            }
        });
        funcStructCostRepository.saveAll(related);
    }

    /**
     * Расчёт стоимости root-сущности (стрим/кластер/команда, для которой был
     * запущен расчёт). Считает сумму стоимости прямых ПФС и подчинённых entity.
     *
     * <p>Сама строка root в БД уже создана {@code blankCost()}; здесь её строку
     * не сохраняем, она будет обновлена в {@code calculate()} с финальной
     * суммой и статусом DONE.
     *
     * @return сумма стоимости root-сущности (для записи в {@code cost.cost})
     */
    private BigDecimal aggregateRootEntity(ReadOnlyEntity rootEntity, String path, CalculationContext ctx) {
        BigDecimal directPsnsCost = calculateDirectPsnsCost(rootEntity, path, ctx);
        BigDecimal childrenCost = aggregateChildEntities(rootEntity, path, ctx);
        // 4.2: для root уровня (стрим/кластер/команда) к directPsnsCost
        // нужно будет применить utilization_rate. Сейчас (4.1) — поведение
        // совместимо со старым кодом: utilization уже учтён внутри ПФС.
        return directPsnsCost.add(childrenCost);
    }

    /**
     * Рекурсивно считает стоимость не-root entity. Сохраняет строку для
     * этой entity в {@code ctx.costToSave()}.
     *
     * @return сумма стоимости entity (для агрегации родителем)
     */
    private BigDecimal aggregateEntityRecursive(ReadOnlyEntity entity, ReadOnlyEntity parent,
                                                String path, CalculationContext ctx) {
        BigDecimal directPsnsCost = calculateDirectPsnsCost(entity, path, ctx);
        BigDecimal childrenCost = aggregateChildEntities(entity, path, ctx);
        // 4.2 модифицирует эту строку: умножение directPsnsCost на utilization_rate
        BigDecimal totalCost = directPsnsCost.add(childrenCost);

        ctx.costToSave().add(JpaFuncStructCost.builder()
                .entityId(entity.getId())
                .parentId(parent.getId())
                .cost(totalCost)
                .createDate(LocalDateTime.now())
                .createdById(userService.getUser(AuthenticationExtractor.getPrincipal()).getId())
                .startDate(ctx.periodStartDate())
                .endDate(ctx.periodEndDate())
                .superSprint(ctx.superSprint())
                .year(ctx.year())
                .includeTechSprint(ctx.includeTechSprint())
                .status(DONE)
                .path(path)
                .calculationId(ctx.calculationId())
                .build()
        );
        return totalCost;
    }

    /**
     * Рекурсивно обходит дочерние entity (через {@code findByParent}).
     *
     * @return сумма стоимости дочерних entity
     */
    private BigDecimal aggregateChildEntities(ReadOnlyEntity entity, String path, CalculationContext ctx) {
        return entityService.findByParent(entity).stream()
                .map(child -> {
                    String newPath = "%s.%s".formatted(path, child.getNumber());
                    return aggregateEntityRecursive(child, entity, newPath, ctx);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Считает суммарную стоимость ПФС, привязанных напрямую к {@code entity}
     * через teamRole/teamLeaderRole-связи. Внутри для каждой ПФС вызывает
     * {@code funcPositionPrice}, который сохраняет строку в {@code ctx.costToSave()}.
     *
     * @return сумма стоимости прямых ПФС
     */
    private BigDecimal calculateDirectPsnsCost(ReadOnlyEntity entity, String path, CalculationContext ctx) {
        BigDecimal sum = BigDecimal.ZERO;
        for (ReadOnlyRelation rel : entity.getDirectRelations()) {
            if (!isRoleCorrect(rel.getRelationType().getCode())) {
                continue;
            }
            ReadOnlyEntity psn = rel.getRelatedEntity();
            if (!isFuncPositionInCorrectStatus(psn)) {
                continue;
            }
            sum = sum.add(calculateSinglePsnCost(psn, entity, path, ctx));
        }
        return sum;
    }

    /**
     * Резолвит формат вовлечения у ПФС и считает её стоимость через
     * {@code funcPositionPrice}.
     *
     * <p>Логика выбора формата (сохраняет поведение старого кода):
     * <ul>
     *     <li>Если первое назначение отсутствует ИЛИ engagementFormat пустой —
     *         считаем через {@code funcPositionPrice} с пустым форматом.</li>
     *     <li>Если формат непустой и валидный
     *         (default OR special) — считаем с этим форматом.</li>
     *     <li>Если формат непустой, но не входит ни в default, ни в special —
     *         ПФС полностью пропускается (стоимость 0).</li>
     * </ul>
     *
     * @return стоимость одной ПФС (или 0 если формат вовлечения отбракован)
     */
    private BigDecimal calculateSinglePsnCost(ReadOnlyEntity psn, ReadOnlyEntity parent,
                                              String path, CalculationContext ctx) {
        String engagementFormat = resolveFirstAssignmentEngagementFormat(psn);

        if (engagementFormat.isEmpty()) {
            return funcPositionPrice(psn, parent, "", path, ctx);
        }

        boolean isFormatRecognised = engagementFormats.isRecognised(engagementFormat);
        if (!isFormatRecognised) {
            return BigDecimal.ZERO;
        }
        return funcPositionPrice(psn, parent, engagementFormat, path, ctx);
    }

    /**
     * @return engagementFormat первого назначения у ПФС, либо пустую строку
     * если назначения нет или поле не заполнено
     */
    private String resolveFirstAssignmentEngagementFormat(ReadOnlyEntity psn) {
        return psn.getDirectRelations().stream()
                .filter(rel -> RESOURCES_ASSIGNMENT_RELATION_TYPES.contains(rel.getRelationType().getCode()))
                .findFirst()
                .map(rel -> relationPropertiesConverter.getRelationProperty(
                        rel.getProperties(), EngagementFormatRegistry.ENGAGEMENT_FORMAT_TYPE))
                .orElse("");
    }

    private boolean isFuncPositionInCorrectStatus(ReadOnlyEntity entity) {
        boolean isPlanned = entity.getCustomFieldsValueByCode("isPlanned") != null &&
                (boolean) entity.getCustomFieldsValueByCode("isPlanned");
        var statusCode = CustomFieldsUtil.getStatusCode(entity);
        return "funcPosition".equals(entity.getType().getCode())
                && !financeFuncStructProperties.getNotCollectedFuncPositionStatuses().contains(statusCode)
                && (!statusCode.equals("draft") || isPlanned);
    }

    private static boolean isFuncPositionInFixPrice(ReadOnlyEntity entity) {
        var isFixPrice = entity.getSingleCustomFieldsValueByCode("fixPrice") != null &&
                (boolean) entity.getCustomFieldsValueByCode("fixPrice");
        return "funcPosition".equals(entity.getType().getCode()) && isFixPrice;
    }

    private BigDecimal funcPositionPrice(
            ReadOnlyEntity funcPosition,
            ReadOnlyEntity parent,
            String engagementFormat,
            String path,
            CalculationContext ctx
    ) {
        // Распаковываем контекст в локальные переменные — формула расчёта
        // ниже исторически написана на отдельных параметрах. В Фазе 4.3
        // формула будет переписана и эти промежуточные переменные исчезнут.
        LocalDate periodStartDate = ctx.periodStartDate();
        LocalDate periodEndDate = ctx.periodEndDate();
        String superSprint = ctx.superSprint();
        Integer year = ctx.year();
        Boolean includeTechSprint = ctx.includeTechSprint();
        UUID calculationId = ctx.calculationId();
        List<JpaFuncStructCost> costToSave = ctx.costToSave();

        log.debug("Расчёт стоимости позиции {}", funcPosition.getNumber());
        log.debug("Период расчёта из запроса: {} - {}", periodStartDate, periodEndDate);
        LocalDate startDate = periodStartDate;
        LocalDate endDate = periodEndDate;

        var assignmentRelations = funcPosition.getDirectRelations().stream()
                .filter(relation -> List.of("internal", "external").contains(relation.getRelationType().getCode()))
                .findFirst()
                .orElse(null);
        BigDecimal share = new BigDecimal(1);
        if (assignmentRelations != null) {
            log.debug("Назначение на позицию: {}", assignmentRelations.getRelatedEntity().getNumber());
            String shareFromRelation = relationPropertiesConverter
                    .getRelationProperty(assignmentRelations.getProperties(), "share");
            if (!shareFromRelation.isEmpty()) {
                share = new BigDecimal(shareFromRelation);
                log.debug("share из назначения: {}", shareFromRelation);
            }
            LocalDate relationStartDate = LocalDate.parse(relationPropertiesConverter
                    .getRelationProperty(assignmentRelations.getProperties(), "startDate"));
            if (relationStartDate.isAfter(startDate)) {
                startDate = relationStartDate;
                log.debug("startDate из назначения: {}", startDate);
            }
            if (funcPosition.getCustomFieldsValueByCode("startDate") != null) {
                LocalDate positionStartDate = (LocalDate) funcPosition.getCustomFieldsValueByCode("startDate");
                if (positionStartDate.isAfter(startDate)) {
                    startDate = positionStartDate;
                    log.debug("startDate из позиции: {}", startDate);
                }
            }
            var endDateProperty = relationPropertiesConverter.getRelationProperty(assignmentRelations.getProperties(), "endDate");
            LocalDate relationEndDate = !endDateProperty.isEmpty() ? LocalDate.parse(endDateProperty) : null;
            if (relationEndDate != null && relationEndDate.isBefore(endDate)) {
                endDate = relationEndDate;
                log.debug("endDate из назначения: {}", endDate);
            }
            if (funcPosition.getCustomFieldsValueByCode("endDate") != null) {
                LocalDate positionEndDate = (LocalDate) funcPosition.getCustomFieldsValueByCode("endDate");
                if (positionEndDate.isBefore(endDate)) {
                    endDate = positionEndDate;
                    log.debug("endDate из позиции: {}", endDate);
                }
            }
        } else {
            log.debug("Назначение на позицию отсутствует");
            if (funcPosition.getCustomFieldsValueByCode("startDate") != null) {
                LocalDate positionStartDate = (LocalDate) funcPosition.getCustomFieldsValueByCode("startDate");
                if (positionStartDate.isAfter(startDate)) {
                    startDate = positionStartDate;
                    log.debug("startDate из позиции: {}", startDate);
                }
            }
            if (funcPosition.getCustomFieldsValueByCode("endDate") != null) {
                LocalDate positionEndDate = (LocalDate) funcPosition.getCustomFieldsValueByCode("endDate");
                if (positionEndDate.isBefore(endDate)) {
                    endDate = positionEndDate;
                    log.debug("endDate из позиции: {}", endDate);
                }
            }
        }
        if (startDate.isAfter(periodEndDate) || endDate.isBefore(periodStartDate)) {
            log.debug("Дата назначения/позиции не входит в запрошенный период, стоимость позиции равна нулю");
            costToSave.add(JpaFuncStructCost.builder()
                    .entityId(funcPosition.getId())
                    .parentId(parent.getId())
                    .rate(BigDecimal.ZERO)
                    .share(share)
                    .workDays(BigDecimal.ZERO)
                    .workHours(BigDecimal.valueOf(WORK_HOURS))
                    .utilizationRate(financeFuncStructProperties.getUtilizationRate())
                    .cost(BigDecimal.ZERO)
                    .createDate(LocalDateTime.now())
                    .createdById(userService.getUser(AuthenticationExtractor.getPrincipal()).getId())
                    .startDate(periodStartDate)
                    .endDate(periodEndDate)
                    .superSprint(superSprint)
                    .year(year)
                    .includeTechSprint(includeTechSprint)
                    .status(DONE)
                    .path("%s.%s".formatted(path, funcPosition.getNumber()))
                    .calculationId(calculationId)
                    .build()
            );
            return BigDecimal.ZERO;
        }
        var rate = calculateResourceRate(assignmentRelations, startDate, endDate);
        log.debug("rate = {}", rate);
        int workDays = rate != null ? STATIC_DAYS : calendarService.getWorkDays(startDate, endDate);
        log.debug("workDays = {}", workDays);

        if (rate == null) {
            Object plannedRate = funcPosition.getCustomFieldsValueByCode("plannedRate");
            if (plannedRate != null) {
                rate = new BigDecimal(plannedRate.toString());
                log.debug("rate = plannedRate = {}", rate);
            }
        }
        if (rate == null) {
            rate = BigDecimal.ZERO;
        }

        var isFuncPositionInFixPrice = isFuncPositionInFixPrice(funcPosition);
        BigDecimal positionCost = engagementFormats.isSpecial(engagementFormat) || isFuncPositionInFixPrice
                ? BigDecimal.ZERO
                : rate.multiply(share)
                .multiply(new BigDecimal(workDays))
                .multiply(BigDecimal.valueOf(WORK_HOURS))
                .multiply(financeFuncStructProperties.getUtilizationRate());
        if (positionCost.equals(BigDecimal.ZERO)) {
            log.debug("Стоимость позиции равна нулю, engagementFormat = {}, isFuncPositionInFixPrice = {}",
                    engagementFormat, isFuncPositionInFixPrice);
        } else {
            log.debug("Стоимость позиции = {} * {} * {} * {} * {} = {}",
                    rate, share, workDays, WORK_HOURS, financeFuncStructProperties.getUtilizationRate(), positionCost);
        }

        costToSave.add(JpaFuncStructCost.builder()
                .entityId(funcPosition.getId())
                .parentId(parent.getId())
                .rate(rate)
                .share(share)
                .workDays(BigDecimal.valueOf(workDays))
                .workHours(BigDecimal.valueOf(WORK_HOURS))
                .utilizationRate(financeFuncStructProperties.getUtilizationRate())
                .cost(positionCost)
                .createDate(LocalDateTime.now())
                .createdById(userService.getUser(AuthenticationExtractor.getPrincipal()).getId())
                .startDate(periodStartDate)
                .endDate(periodEndDate)
                .superSprint(superSprint)
                .year(year)
                .includeTechSprint(includeTechSprint)
                .status(DONE)
                .path("%s.%s".formatted(path, funcPosition.getNumber()))
                .calculationId(calculationId)
                .build()
        );
        return positionCost;
    }


    private BigDecimal calculateResourceRate(ReadOnlyRelation psnToRelation, LocalDate startDate, LocalDate endDate) {
        if (psnToRelation == null) {
            log.debug("Назначение не найдено");
            return null;
        }
        var rateHistories = rateHistoryRepository.findRateHistoryByDatesAndAssignmentId(psnToRelation.getId(), startDate, endDate);
        if (rateHistories.isEmpty()) {
            log.debug("Пустая история ставок, rate = null");
            return null;
        }
        var nonWorkingMap = initNonWorkingDaysMap(startDate, endDate);
        if (nonWorkingMap.isEmpty()) {
            log.debug("nonWorkingMap.isEmpty(),  rate = null");
            return null;
        }
        return rateHistories
                .stream()
                .map(rateHistory -> {
                    var rateStart = rateHistory.getStartDate().isBefore(startDate) ? startDate : rateHistory.getStartDate();
                    var rateEnd = rateHistory.getEndDate() == null || rateHistory.getEndDate().isAfter(endDate) ? endDate : rateHistory.getEndDate();
                    long workingDaysCount = rateStart.datesUntil(rateEnd.plusDays(1))
                            .filter(date -> !isNonWorkingDay(date, nonWorkingMap))
                            .count();
                    return Optional.ofNullable(rateHistory.getRate()).orElse(BigDecimal.ZERO).multiply(BigDecimal.valueOf(workingDaysCount));
                })
                .reduce(BigDecimal::add)
                .orElse(null);
    }


    private boolean isNonWorkingDay(LocalDate date, Map<Integer, Set<Integer>> nonWorkingMap) {
        var days = nonWorkingMap.get(date.getMonthValue());
        return days != null && days.contains(date.getDayOfMonth());
    }

    private Map<Integer, Set<Integer>> initNonWorkingDaysMap(LocalDate startDate, LocalDate endDate) {
        return calendarService.getNonWorkingDays(startDate, endDate)
                .stream()
                .collect(
                        Collectors.toMap(
                                Month::getMonth,
                                month -> month.getDays().stream()
                                        .filter(day -> !day.getIsWorking())
                                        .map(Day::getDate)
                                        .map(LocalDate::getDayOfMonth)
                                        .collect(toSet()),
                                (existing, replacement) -> existing,
                                HashMap::new
                        )
                );
    }

    @Transactional
    public List<List<JpaFuncStructCost>> getHierarchyCost(String entityNumber, Integer year, String superSprintNumber) {
        ReadOnlyEntity entity = entityRepository.findByNumber(entityNumber).orElseThrow();
        List<JpaFuncStructCost> cost;
        if (year == null && superSprintNumber == null) {
            cost = funcStructCostRepository.findByEntityId(entity.getId());
            if (cost == null) {
                return List.of(getEmptyCalculation(entity.getId(), null, null));
            }
        } else {
            var dates = getPeriodDates(year, superSprintNumber);
            cost = funcStructCostRepository.findByEntityIdAndStartDateAndEndDate(
                    entity.getId(),
                    dates.periodStartDate(),
                    dates.periodEndDate()
            );
            if (cost == null) {
                return List.of(getEmptyCalculation(entity.getId(), dates.periodStartDate(), dates.periodEndDate()));
            }
        }
        return this.getHierarchyCostInternal(entityNumber, cost);
    }


    public List<JpaFuncStructCost> getHierarchyCost(String entityNumber, UUID calculationId) {
        List<JpaFuncStructCost> allByCalculationId = funcStructCostRepository.findAllByCalculationId(calculationId);
        if (allByCalculationId == null) {
            return List.of(JpaFuncStructCost.builder()
                    .status(NOT_STARTED)
                    .calculationId(calculationId)
                    .build());
        }
        ReadOnlyEntity entity = entityService.getEntity(entityNumber);
        allByCalculationId.sort(Comparator.comparing(JpaFuncStructCost::getPath, this.getComparator()));
        if (entityNumber != null && !allByCalculationId.getFirst().getEntityId().equals(entity.getId())) {
            return extractChild(entityNumber, allByCalculationId);
        }
        return allByCalculationId;
    }

    private List<JpaFuncStructCost> extractChild(String entityNumber, List<JpaFuncStructCost> allByCalculationId) {
        return allByCalculationId.stream()
                .filter(funcStructCost -> funcStructCost.getPath().contains(entityNumber))
                .collect(Collectors.toList());
    }

    @Transactional
    public FuncStructCostGroupedDto removeHierarchy(UUID calculationId) {
        List<JpaFuncStructCost> allByCalculationId = funcStructCostRepository.findAllByCalculationId(calculationId);
        funcStructCostRepository.deleteAll(allByCalculationId);
        List<JpaFuncStructCost> emptyCalculation = getEmptyCalculation(
                allByCalculationId.getFirst().getEntityId(),
                allByCalculationId.getFirst().getStartDate(),
                allByCalculationId.getFirst().getEndDate()
        );
        return getFuncStructCostGroupedDto(emptyCalculation);
    }

    @Transactional(readOnly = true)
    public FuncStructCostGroupedDto getHierarchyCostDto(String entityNumber, UUID calculationId) {
        var hierarchyCost = getHierarchyCost(entityNumber, calculationId);
        return getFuncStructCostGroupedDto(hierarchyCost);
    }


    @Transactional(readOnly = true)
    public List<FuncStructCostGroupedDto> getHierarchyCostDto(String entityNumber, Integer year, String superSprintNumber) {
        var hierarchyCost = getHierarchyCost(entityNumber, year, superSprintNumber);
        return getHierarchyCostInternal(hierarchyCost);
    }


    private List<List<JpaFuncStructCost>> getHierarchyCostInternal(String entityNumber, List<JpaFuncStructCost> cost) {
        List<UUID> calculationIds = cost.stream().map(JpaFuncStructCost::getCalculationId).toList();
        var allByCalculationId = funcStructCostRepository.findAllByCalculationIdIn(calculationIds)
                .stream()
                .collect(Collectors.groupingBy(JpaFuncStructCost::getCalculationId))
                .values();
        allByCalculationId.forEach((value) ->
                value.sort(Comparator.comparing(JpaFuncStructCost::getPath, this.getComparator())));
        return allByCalculationId.stream().map(costs -> extractChild(entityNumber, costs)).toList();
    }


    private List<FuncStructCostGroupedDto> getHierarchyCostInternal(List<List<JpaFuncStructCost>> hierarchyCost) {
        Set<Long> entityIds = hierarchyCost.stream().flatMap(Collection::stream)
                .flatMap(fsc -> Stream.of(fsc.getEntityId(), fsc.getParentId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ReadOnlyEntity> entityMap = entityRepository.findByIdIn(entityIds)
                .stream()
                .collect(Collectors.toMap(ReadOnlyEntity::getId, Function.identity()));
        User user = userService.getUser(AuthenticationExtractor.getPrincipal());
        return hierarchyCost
                .stream()
                .map(costs -> funcStructCostMapper.toGroupedDto(costs, entityMap, Map.of(), user))
                .collect(Collectors.toList());
    }


    /**
     * Рассчитывает период расчёта стоимости в соответствии с ТЗ POST 3.2.
     *
     * <p>Сценарий A — суперспринт:
     * <ul>
     *   <li>Если {@code includeTechSprint=true} И на суперспринте заполнены оба поля
     *       {@code techSprintStartDate} и {@code techSprintEndDate} — берём
     *       {@code start = min(superSprintStartDate, techSprintStartDate)},
     *       {@code end = max(superSprintEndDate, techSprintEndDate)}.</li>
     *   <li>Иначе — {@code start = superSprintStartDate}, {@code end = superSprintEndDate}.</li>
     * </ul>
     *
     * <p>Сценарий B — год:
     * <ul>
     *   <li>Если {@code includeTechSprint=true} — {@code start = firstTechSprintStartDate},
     *       {@code end = lastTechSprintEndDate}.</li>
     *   <li>Иначе — {@code start = firstTechSprintEndDate + 1 день},
     *       {@code end = lastTechSprintStartDate - 1 день}.</li>
     * </ul>
     *
     * <p>Поля {@code techSprintStartDate}/{@code techSprintEndDate} на суперспринте имеют
     * тип STRING и парсятся как ISO {@code yyyy-MM-dd}; пустые/невалидные строки
     * трактуются как «не заполнено».
     *
     * @throws IllegalArgumentException если оба параметра пусты, год не найден
     *                                  в справочнике, или у года не заполнены требуемые
     *                                  даты технических спринтов.
     */
    public FuncStructurePeriodDates getPeriodDates(
            Integer year,
            String superSprintNumber,
            boolean includeTechSprint
    ) {
        if (superSprintNumber != null) {
            return resolvePeriodForSuperSprint(superSprintNumber, includeTechSprint);
        }
        if (year != null) {
            return resolvePeriodForYear(year, includeTechSprint);
        }
        throw new IllegalArgumentException(
                "Не указан период расчёта: должен быть передан year или superSprintNumber");
    }

    /**
     * @deprecated сохранено для совместимости со старым внутренним методом
     * {@link #getHierarchyCost(String, Integer, String)}; новые вызовы должны использовать
     * перегрузку с явным {@code includeTechSprint}. Делегирует с {@code includeTechSprint=false}.
     */
    @Deprecated
    public FuncStructurePeriodDates getPeriodDates(Integer year, String superSprintNumber) {
        return getPeriodDates(year, superSprintNumber, false);
    }

    private FuncStructurePeriodDates resolvePeriodForSuperSprint(String superSprintNumber, boolean includeTechSprint) {
        Entity superSprint = entityRepository.findByNumber(superSprintNumber).orElseThrow(
                () -> new IllegalArgumentException("Суперспринт не найден: " + superSprintNumber));

        LocalDate sprintStart = (LocalDate) superSprint.getCustomFieldsValueByCode(SUPER_SPRINT_START_DATE);
        LocalDate sprintEnd = (LocalDate) superSprint.getCustomFieldsValueByCode(SUPER_SPRINT_END_DATE);

        if (!includeTechSprint) {
            return new FuncStructurePeriodDates(sprintStart, sprintEnd);
        }

        LocalDate techStart = parseStringDate(superSprint, TECH_SPRINT_START_DATE);
        LocalDate techEnd = parseStringDate(superSprint, TECH_SPRINT_END_DATE);

        // ТЗ 3.2: применяем тех. спринт только когда заполнены ОБА поля
        if (techStart == null || techEnd == null) {
            return new FuncStructurePeriodDates(sprintStart, sprintEnd);
        }
        return new FuncStructurePeriodDates(
                minOf(sprintStart, techStart),
                maxOf(sprintEnd, techEnd)
        );
    }

    private FuncStructurePeriodDates resolvePeriodForYear(Integer year, boolean includeTechSprint) {
        Entity yearEntity = findYearEntity(year);

        LocalDate firstStart = (LocalDate) yearEntity.getCustomFieldsValueByCode(FIRST_TECH_SPRINT_START_DATE);
        LocalDate firstEnd = (LocalDate) yearEntity.getCustomFieldsValueByCode(FIRST_TECH_SPRINT_END_DATE);
        LocalDate lastStart = (LocalDate) yearEntity.getCustomFieldsValueByCode(LAST_TECH_SPRINT_START_DATE);
        LocalDate lastEnd = (LocalDate) yearEntity.getCustomFieldsValueByCode(LAST_TECH_SPRINT_END_DATE);

        if (includeTechSprint) {
            if (firstStart == null || lastEnd == null) {
                throw new IllegalArgumentException(
                        "В справочнике year для %d не заполнены даты технических спринтов "
                        + "(firstTechSprintStartDate / lastTechSprintEndDate)".formatted(year));
            }
            return new FuncStructurePeriodDates(firstStart, lastEnd);
        }

        if (firstEnd == null || lastStart == null) {
            throw new IllegalArgumentException(
                    "В справочнике year для %d не заполнены даты технических спринтов "
                            + "(firstTechSprintEndDate / lastTechSprintStartDate)".formatted(year));
        }
        return new FuncStructurePeriodDates(firstEnd.plusDays(1), lastStart.minusDays(1));
    }

    private Entity findYearEntity(Integer year) {
        String yearAsName = String.valueOf(year);
        Map<String, Entity> yearCatalog = catalogService.getCatalogByType(YEAR_TYPE);
        if (yearCatalog == null) {
            throw new IllegalArgumentException("Год не найден в справочнике: " + year);
        }
        return yearCatalog.values().stream()
                .filter(Objects::nonNull)
                .filter(entity -> yearAsName.equals(entity.getName()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Год не найден в справочнике: " + year));
    }

    /**
     * Парсит дату из STRING-кастомного поля. Возвращает {@code null} при отсутствии,
     * пустой строке или невалидном формате (логируется warn).
     */
    private LocalDate parseStringDate(Entity entity, String fieldCode) {
        Object value = entity.getCustomFieldsValueByCode(fieldCode);
        if (value == null) {
            return null;
        }
        String str = value.toString().trim();
        if (str.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(str);
        } catch (DateTimeParseException e) {
            log.warn("Не удалось распарсить дату '{}'={} у сущности {}, ожидается ISO yyyy-MM-dd",
                    fieldCode, str, entity.getNumber());
            return null;
        }
    }

    private LocalDate minOf(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private LocalDate maxOf(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private FuncStructCostGroupedDto getFuncStructCostGroupedDto(List<JpaFuncStructCost> hierarchyCost) {
        Set<Long> entityIds = hierarchyCost
                .stream()
                .flatMap(fsc -> Stream.of(fsc.getEntityId(), fsc.getParentId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ReadOnlyEntity> entityMap = entityRepository.findByIdIn(entityIds)
                .stream()
                .collect(Collectors.toMap(ReadOnlyEntity::getId, Function.identity()));
        Map<String, String> periodNames = hierarchyCost.stream()
                .map(JpaFuncStructCost::getSuperSprint)
                .filter(Objects::nonNull)
                .distinct()
                .flatMap(sprintNumber -> entityRepository.findByNumber(sprintNumber).stream()
                        .map(entity -> Map.entry(sprintNumber, entity.getName())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
        User user = userService.getUser(AuthenticationExtractor.getPrincipal());
        return funcStructCostMapper.toGroupedDto(hierarchyCost, entityMap, periodNames, user);
    }

    private List<JpaFuncStructCost> getEmptyCalculation(Long entityId, LocalDate startDate, LocalDate endDate) {
        return List.of(JpaFuncStructCost.builder()
                .entityId(entityId)
                .createdById(userService.getUser(AuthenticationExtractor.getPrincipal()).getId())
                .startDate(startDate)
                .endDate(endDate)
                .status(NOT_STARTED)
                .build());
    }


    protected PathComparator getComparator() {
        return pathComparator;
    }
}