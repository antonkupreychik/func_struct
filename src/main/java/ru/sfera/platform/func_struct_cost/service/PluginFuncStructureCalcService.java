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
import ru.sfera.platform.func_struct_cost.model.entity.JpaRateChangeHistory;
import ru.sfera.platform.func_struct_cost.repository.FuncStructCostRepository;
import ru.sfera.platform.func_struct_cost.repository.RateChangeHistoryRepository;
import ru.sfera.platform.func_struct_cost.service.calc.AggregateContribution;
import ru.sfera.platform.func_struct_cost.service.calc.AggregateRowBuilder;
import ru.sfera.platform.func_struct_cost.service.calc.CalculationContext;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.func_struct_cost.service.calc.PsnAssignmentInfo;
import ru.sfera.platform.func_struct_cost.service.calc.PsnCostCalculator;
import ru.sfera.platform.func_struct_cost.service.calc.PsnPositionCountCalculator;
import ru.sfera.platform.func_struct_cost.service.calc.PsnRowBuilder;
import ru.sfera.platform.func_struct_cost.service.calc.RatePeriodResolver;
import ru.sfera.platform.func_struct_cost.service.calc.WorkingDaysCalculator;
import ru.sfera.platform.func_struct_cost.service.comparator.PathComparator;
import ru.sfera.platform.func_struct_cost.service.comparator.TeamPathComparator;
import ru.sfera.platform.func_struct_cost.service.report.ErrorReportPersistenceService;
import ru.sfera.platform.func_struct_cost.validator.FuncStructCalcDataValidator;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.repositories.entity.EntityRepository;
import ru.sfera.platform.team.api.common.service.CatalogService;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;
import ru.sfera.platform.team.api.security.utils.AuthenticationExtractor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final CatalogService catalogService;
    private final DomainContextAware domainContextAware;
    private final FuncStructCalcDataValidator dataValidator;
    private final EngagementFormatRegistry engagementFormats;

    // === Новый pipeline расчёта стоимости ПФС (ТЗ POST 3.4.1) === //
    private final RateChangeHistoryRepository rateChangeHistoryRepository;
    private final RatePeriodResolver ratePeriodResolver;
    private final PsnCostCalculator psnCostCalculator;
    private final PsnPositionCountCalculator psnPositionCountCalculator;
    private final PsnRowBuilder psnRowBuilder;
    private final AggregateRowBuilder aggregateRowBuilder;

    // === Excel-отчёт об ошибках валидации (ТЗ Excel.Ошибки) === //
    private final ErrorReportPersistenceService errorReportPersistenceService;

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
                // ТЗ Excel.Ошибки: сохраняем детальные строки для последующей
                // выгрузки в Excel. Делается ПОСЛЕ processException — статус
                // ERROR в func_structure_cost уже зафиксирован, так что
                // даже если сохранение деталей упадёт, основной flow ошибки
                // не сломается. Inner try/catch не пускает исключение в
                // outer catch блока calculate() — он бы повторно вызвал
                // processException и был бы шум в логах.
                try {
                    errorReportPersistenceService.save(
                            rootEntity, failure.get(), cost.getCalculationId());
                } catch (Exception ex) {
                    log.warn("Не удалось сохранить детали ошибок для excel-отчёта (calcId={})",
                            cost.getCalculationId(), ex);
                }
                return;
            }

            // Один REST-вызов в производственный календарь на весь расчёт.
            // Все подпериоды считаются локально из non-working set.
            WorkingDaysCalculator workingDays = WorkingDaysCalculator.forPeriod(
                    calendarService, cost.getStartDate(), cost.getEndDate());

            // Текущий пользователь и коэффициент утилизации — также один раз на расчёт.
            Long currentUserId = userService.getUser(
                    AuthenticationExtractor.getPrincipal()).getId();
            BigDecimal utilizationRate = financeFuncStructProperties.getUtilizationRate();

            // Контекст одного запуска расчёта.
            CalculationContext ctx = new CalculationContext(
                    cost.getStartDate(),
                    cost.getEndDate(),
                    cost.getSuperSprint(),
                    cost.getYear(),
                    cost.getIncludeTechSprint(),
                    cost.getCalculationId(),
                    costToSave,
                    workingDays,
                    currentUserId,
                    utilizationRate
            );

            // Расчёт по поддереву root-сущности. Сама строка root уже создана
            // blankCost'ом — здесь обновляем её всеми 24 атрибутами из
            // финального AggregateContribution (ТЗ 3.4.2/3/4).
            AggregateContribution rootContribution =
                    aggregateRootEntity(rootEntity, cost.getPath(), ctx);

            // cost / work_days / 4 численности — из агрегата
            cost.setCost(rootContribution.cost());
            cost.setWorkDays(rootContribution.workDays());
            cost.setProvidedPositionCount(rootContribution.providedPositionCount());
            cost.setExternalProvidedPositionCount(rootContribution.externalProvidedPositionCount());
            cost.setExternalProvidedPositionNoFixPriceCount(
                    rootContribution.externalProvidedPositionNoFixPriceCount());
            cost.setTotalPositionCount(rootContribution.totalPositionCount());
            // Поля, одинаковые для всех агрегатов (ТЗ 3.4.2/3 + решения методолога)
            cost.setRate(null);                                     // ТЗ атр.14
            cost.setShare(null);                                    // ТЗ + решение #2
            cost.setWorkHours(BigDecimal.valueOf(8));               // ТЗ атр.17
            cost.setUtilizationRate(utilizationRate);               // ТЗ атр.19
            cost.setErrorMessage(null);
            cost.setStatus(DONE);                                   // решение #3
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
    /**
     * Считает агрегат root-сущности (запрошенной пользователем).
     *
     * <p>Сама строка root в БД уже создана {@code blankCost()}; здесь её
     * не пересохраняем — {@link #calculate(long)} обновит её всеми
     * 24 атрибутами из возвращённого {@link AggregateContribution}.
     *
     * <p>Формула (ТЗ 3.4.2 / 3.4.3 / 3.4.4 атр.12):
     * {@code cost = Σ(прямые ПФС) × utilization_rate + Σ(дочерние агрегаты)}.
     * Util применяется только к прямым ПФС: для дочерних агрегатов
     * util уже включён внутри их собственного расчёта.
     *
     * @return полный вклад root для обновления его строки
     */
    private AggregateContribution aggregateRootEntity(ReadOnlyEntity rootEntity, String path, CalculationContext ctx) {
        AggregateContribution directPsns = calculateDirectPsnsCost(rootEntity, path, ctx);
        AggregateContribution children = aggregateChildEntities(rootEntity, path, ctx);
        // util только на прямые ПФС, дочерние агрегаты уже c util внутри
        return directPsns.multiplyCostBy(ctx.utilizationRate()).plus(children);
    }

    /**
     * Рекурсивно считает агрегат не-root entity. Создаёт и сохраняет строку
     * для этой entity в {@code ctx.costToSave()} через {@link AggregateRowBuilder}
     * со всеми 24 атрибутами ТЗ 3.4.2/3.4.3.
     *
     * @return вклад entity (с уже применённым util к прямым ПФС) — для
     *         агрегации родителем
     */
    private AggregateContribution aggregateEntityRecursive(ReadOnlyEntity entity, ReadOnlyEntity parent,
                                                String path, CalculationContext ctx) {
        AggregateContribution directPsns = calculateDirectPsnsCost(entity, path, ctx);
        AggregateContribution children = aggregateChildEntities(entity, path, ctx);
        AggregateContribution own = directPsns.multiplyCostBy(ctx.utilizationRate()).plus(children);

        // Строка агрегата TEM/CLS — все 24 атрибута через AggregateRowBuilder.
        // По решению методолога #5: пустой агрегат тоже пишется, с нулями.
        var rowInput = new AggregateRowBuilder.AggregateRowInput(
                entity.getId(),
                parent.getId(),
                path);
        ctx.costToSave().add(
                aggregateRowBuilder.build(
                        rowInput, own, ctx, ctx.currentUserId(), ctx.utilizationRate())
        );

        return own;
    }

    /**
     * Рекурсивно обходит дочерние entity (через {@code findByParent}).
     *
     * <p>ТЗ 3.4.2: «Выбираем подчинённые... в статусе не Архив (archive)» —
     * фильтруем архивных детей здесь, до того как заходим в них.
     * Их собственные ПФС в расчёт уже не попадают.
     *
     * @return сумма вкладов всех не-архивных детей
     */
    private AggregateContribution aggregateChildEntities(ReadOnlyEntity entity, String path, CalculationContext ctx) {
        return entityService.findByParent(entity).stream()
                .filter(child -> !isInArchive(child))
                .map(child -> {
                    String newPath = "%s.%s".formatted(path, child.getNumber());
                    return aggregateEntityRecursive(child, entity, newPath, ctx);
                })
                .reduce(AggregateContribution.zero(), AggregateContribution::plus);
    }

    /**
     * Считает агрегированный вклад ПФС, привязанных напрямую к {@code entity}
     * (через teamRole/teamLeaderRole-связи). Для каждой ПФС вызывает
     * {@link #calculatePsnRow}, который собирает строку в {@code ctx.costToSave()}.
     *
     * <p>ТЗ 3.4.1: «Не принадлежат объектам ФС в статусе Архив». Здесь это
     * означает — если непосредственный родитель ПФС ({@code entity})
     * находится в архиве, его прямые ПФС в расчёт не идут.
     *
     * @return сумма по всем прямым ПФС (cost, work_days, 4 численности).
     *         {@code cost} <i>без</i> {@code utilization_rate} — родитель
     *         применит util сам на шаге D.
     */
    private AggregateContribution calculateDirectPsnsCost(ReadOnlyEntity entity, String path, CalculationContext ctx) {
        if (isInArchive(entity)) {
            log.debug("Родитель {} в архиве — прямые ПФС не учитываются", entity.getNumber());
            return AggregateContribution.zero();
        }
        AggregateContribution sum = AggregateContribution.zero();
        for (ReadOnlyRelation rel : entity.getDirectRelations()) {
            if (!isRoleCorrect(rel.getRelationType().getCode())) {
                continue;
            }
            ReadOnlyEntity psn = rel.getRelatedEntity();
            if (!isFuncPositionInCorrectStatus(psn)) {
                continue;
            }
            sum = sum.plus(calculatePsnRow(psn, entity, path, ctx));
        }
        return sum;
    }

    /**
     * Полный pipeline расчёта одной ПФС (ТЗ POST 3.4.1):
     * <ol>
     *   <li>Собираем все назначения ПФС ({@link PsnAssignmentInfo});</li>
     *   <li>Определяем формат вовлечения (для флага {@code specialEngagementFormat});</li>
     *   <li>Подтягиваем историю ставок из {@code rate_change_history};</li>
     *   <li>{@link RatePeriodResolver} режет историю на активные сегменты;</li>
     *   <li>{@link PsnCostCalculator} считает {@code cost} и {@code psnWorkDays};</li>
     *   <li>{@link PsnPositionCountCalculator} считает 4 поля численности;</li>
     *   <li>{@link PsnRowBuilder} собирает строку {@link JpaFuncStructCost}
     *       и кладёт её в {@code ctx.costToSave()}.</li>
     * </ol>
     *
     * @return вклад ПФС в агрегат родителя ({@code cost} <i>без</i>
     *         utilization_rate — родитель применит util сам;
     *         {@code workDays} и 4 поля численности — те, что записаны в строку)
     */
    private AggregateContribution calculatePsnRow(ReadOnlyEntity psn, ReadOnlyEntity parent,
                                        String parentPath, CalculationContext ctx) {
        // 1. Атрибуты самой ПФС
        String positionType = readString(psn, "positionType");
        boolean fixPrice = readBoolean(psn, "fixPrice");
        BigDecimal share = readBigDecimal(psn, "share", BigDecimal.ONE);
        BigDecimal plannedRate = readBigDecimal(psn, "plannedRate", null);
        LocalDate psnStartDate = (LocalDate) psn.getCustomFieldsValueByCode("startDate");
        LocalDate psnEndDate = (LocalDate) psn.getCustomFieldsValueByCode("endDate");

        // 2. Все назначения ПФС (для PositionCountCalculator)
        List<PsnAssignmentInfo> allAssignments = collectAssignments(psn);

        // 3. Формат вовлечения первого назначения — для флага specialEngagementFormat.
        // ТЗ говорит «engagementFormat not in (В, Вк, Г)» как условие выборки.
        // В коде это превращается в флаг: если special — cost становится null.
        String engagementFormat = resolveFirstAssignmentEngagementFormat(psn);
        boolean specialFormat = !engagementFormat.isEmpty()
                && engagementFormats.isSpecial(engagementFormat);

        // 4. История ставок (только external + provided/closed нужны резолверу,
        // фильтр делаем здесь, до вызова).
        List<JpaRateChangeHistory> history = "external".equals(positionType)
                ? rateChangeHistoryRepository.findActiveByFuncPositionIdInPeriod(
                        psn.getId(), ctx.periodStartDate(), ctx.periodEndDate())
                : List.of();

        List<PsnAssignmentInfo> externalProvidedClosed = allAssignments.stream()
                .filter(a -> "provided".equals(a.status()) || "closed".equals(a.status()))
                .toList();

        // 5. Pipeline
        RatePeriodResolver.Result rateResult = ratePeriodResolver.resolve(
                history, externalProvidedClosed, ctx.workingDays());

        PsnCostCalculator.CostResult costResult = psnCostCalculator.calculate(
                positionType, fixPrice, specialFormat,
                plannedRate, share, psnStartDate, psnEndDate,
                rateResult, ctx.workingDays());

        PsnPositionCountCalculator.PositionCounts counts = psnPositionCountCalculator.calculate(
                positionType, fixPrice, share,
                psnStartDate, psnEndDate,
                allAssignments, ctx.workingDays());

        // 6. Сборка и сохранение строки
        var psnInput = new PsnRowBuilder.PsnRowInput(
                psn.getId(), psn.getNumber(), parent.getId(), share, parentPath);
        JpaFuncStructCost row = psnRowBuilder.build(
                psnInput, costResult, counts, ctx,
                ctx.currentUserId(), ctx.utilizationRate());
        ctx.costToSave().add(row);

        log.debug("ПФС {}: cost={}, work_days={}, counts={}",
                psn.getNumber(), costResult.cost(),
                BigDecimal.valueOf(costResult.psnWorkDays()).multiply(share), counts);

        // 7. Возвращаем вклад в агрегат родителя (6 чисел вместо одного cost).
        // Шаг C: aggregateRootEntity/aggregateEntityRecursive пока берут только
        // .cost() — поведение совместимо с 3.4.1. Шаг D добавит util и
        // заполнение всех 24 атрибутов строки агрегата.
        return AggregateContribution.forPsn(costResult, counts, share);
    }

    /**
     * Собирает информацию обо всех назначениях (internal/external) ПФС
     * в форму, удобную для калькуляторов.
     *
     * <p>Назначения с невалидным {@code startDate} или {@code share}
     * пропускаются (с warn в лог) — без них формула не имеет смысла.
     */
    private List<PsnAssignmentInfo> collectAssignments(ReadOnlyEntity psn) {
        List<PsnAssignmentInfo> result = new ArrayList<>();
        for (ReadOnlyRelation rel : psn.getDirectRelations()) {
            if (!RESOURCES_ASSIGNMENT_RELATION_TYPES.contains(rel.getRelationType().getCode())) {
                continue;
            }
            ReadOnlyEntity assignmentEntity = rel.getRelatedEntity();
            if (assignmentEntity == null) {
                continue;
            }
            String status = CustomFieldsUtil.getStatusCode(assignmentEntity);
            if (status == null) {
                continue;
            }

            LocalDate startDate = parseRelationDate(rel, "startDate");
            if (startDate == null) {
                log.warn("ПФС {}: назначение {} без startDate, пропускаю",
                        psn.getNumber(), assignmentEntity.getNumber());
                continue;
            }
            LocalDate endDate = parseRelationDate(rel, "endDate");

            BigDecimal share = parseRelationBigDecimal(rel, "share");
            if (share == null) {
                log.warn("ПФС {}: назначение {} без share, использую 1",
                        psn.getNumber(), assignmentEntity.getNumber());
                share = BigDecimal.ONE;
            }

            result.add(new PsnAssignmentInfo(
                    assignmentEntity.getId(), status, startDate, endDate, share));
        }
        return result;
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

    /**
     * Статусы ПФС, попадающие в расчёт стоимости (ТЗ 3.4.1 шаг 1):
     * {@code provided / need / closed / (draft AND isPlanned=true)}.
     *
     * <p>Синхронизировано с {@code FuncStructCalcDataValidator.isPsnStatusValid}.
     */
    private boolean isFuncPositionInCorrectStatus(ReadOnlyEntity entity) {
        if (!"funcPosition".equals(entity.getType().getCode())) {
            return false;
        }
        String statusCode = CustomFieldsUtil.getStatusCode(entity);
        if ("provided".equals(statusCode)
                || "need".equals(statusCode)
                || "closed".equals(statusCode)) {
            return true;
        }
        if ("draft".equals(statusCode)) {
            Object isPlanned = entity.getCustomFieldsValueByCode("isPlanned");
            return Boolean.TRUE.equals(isPlanned);
        }
        return false;
    }

    private static boolean isInArchive(ReadOnlyEntity entity) {
        return "archive".equals(CustomFieldsUtil.getStatusCode(entity));
    }

    // ===== Хелперы чтения данных из ReadOnlyEntity / ReadOnlyRelation ===== //

    private static String readString(ReadOnlyEntity e, String code) {
        Object v = e.getCustomFieldsValueByCode(code);
        return v == null ? null : v.toString();
    }

    private static boolean readBoolean(ReadOnlyEntity e, String code) {
        Object v = e.getCustomFieldsValueByCode(code);
        return v instanceof Boolean b && b;
    }

    private static BigDecimal readBigDecimal(ReadOnlyEntity e, String code, BigDecimal defaultValue) {
        Object v = e.getCustomFieldsValueByCode(code);
        if (v == null) {
            return defaultValue;
        }
        try {
            return new BigDecimal(v.toString());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private LocalDate parseRelationDate(ReadOnlyRelation rel, String property) {
        String raw = relationPropertiesConverter.getRelationProperty(rel.getProperties(), property);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ex) {
            log.warn("Не удалось распарсить дату {} = '{}' в связи", property, raw);
            return null;
        }
    }

    private BigDecimal parseRelationBigDecimal(ReadOnlyRelation rel, String property) {
        String raw = relationPropertiesConverter.getRelationProperty(rel.getProperties(), property);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            log.warn("Невалидное BigDecimal значение {} = '{}' в связи", property, raw);
            return null;
        }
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