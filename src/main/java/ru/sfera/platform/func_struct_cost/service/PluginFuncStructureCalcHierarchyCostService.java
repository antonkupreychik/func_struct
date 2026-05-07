package ru.sfera.platform.func_struct_cost.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.sfera.platform.core.api.domains.DomainContextAware;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.domain.User;
import ru.sfera.platform.func_struct_cost.mapper.PluginFuncStructCostMapper;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostGroupedDto;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.model.enums.PeriodType;
import ru.sfera.platform.func_struct_cost.repository.FuncStructCostRepository;
import ru.sfera.platform.func_struct_cost.repository.specification.FuncStructCostSpecification;
import ru.sfera.platform.func_struct_cost.service.comparator.PathComparator;
import ru.sfera.platform.func_struct_cost.service.comparator.TeamPathComparator;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.repositories.entity.EntityRepository;
import ru.sfera.platform.team.api.common.repository.RateHistoryRepository;
import ru.sfera.platform.team.api.common.service.CatalogService;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;
import ru.sfera.platform.team.api.security.utils.AuthenticationExtractor;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
public class PluginFuncStructureCalcHierarchyCostService {

    private final EntityRepository entityRepository;
    private final FuncStructCostRepository funcStructCostRepository;
    protected final RelationPropertiesConverter relationPropertiesConverter;
    private final CustomUserService userService;
    private final PublicEntityService entityService;
    private final PluginFuncStructCostMapper funcStructCostMapper;
    private final RateHistoryRepository rateHistoryRepository;
    private final CatalogService catalogService;
    private final DomainContextAware domainContextAware;
    private final PathComparator pathComparator = new TeamPathComparator();


    @Transactional(readOnly = true)
    public Page<FuncStructCostGroupedDto> getHierarchyCostDto(
            String entityNumber,
            LocalDate start,
            LocalDate end,
            List<PeriodType> periodType,
            List<Integer> years,
            List<String> superSprintNumbers,
            Boolean includeTechSprint,
            Pageable pageable
    ) {
        ReadOnlyEntity entity = entityRepository.findByNumber(entityNumber).orElseThrow();

        Specification<JpaFuncStructCost> spec = FuncStructCostSpecification.filter(
                entity.getId(), start, end, periodType, years, superSprintNumbers, includeTechSprint
        );

        Page<JpaFuncStructCost> rootCosts = funcStructCostRepository.findAll(spec, pageable);

        if (rootCosts.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> calculationIds = rootCosts.stream()
                .map(JpaFuncStructCost::getCalculationId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<UUID, List<JpaFuncStructCost>> byCalculationId = funcStructCostRepository
                .findAllByCalculationIdIn(calculationIds)
                .stream()
                .collect(Collectors.groupingBy(JpaFuncStructCost::getCalculationId));

        Set<Long> entityIds = byCalculationId.values().stream()
                .flatMap(Collection::stream)
                .flatMap(fsc -> Stream.of(fsc.getEntityId(), fsc.getParentId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ReadOnlyEntity> entityMap = entityRepository.findByIdIn(entityIds)
                .stream()
                .collect(Collectors.toMap(ReadOnlyEntity::getId, Function.identity()));

        User user = userService.getUser(AuthenticationExtractor.getPrincipal());

        List<FuncStructCostGroupedDto> dtos = rootCosts.stream()
                .map(root -> {
                    List<JpaFuncStructCost> hierarchy = byCalculationId
                            .getOrDefault(root.getCalculationId(), List.of(root));
                    hierarchy.sort(Comparator.comparing(JpaFuncStructCost::getPath, getComparator()));
                    Map<String, String> periodNames = resolvePeriodNames(hierarchy);
                    return funcStructCostMapper.toGroupedDto(
                            extractChild(entityNumber, hierarchy), entityMap, periodNames, user);
                })
                .toList();

        return new PageImpl<>(dtos, pageable, rootCosts.getTotalElements());
    }

    private List<JpaFuncStructCost> extractChild(String entityNumber, List<JpaFuncStructCost> allByCalculationId) {
        return allByCalculationId.stream()
                .filter(funcStructCost -> funcStructCost.getPath().contains(entityNumber))
                .collect(Collectors.toList());
    }

    private Map<String, String> resolvePeriodNames(List<JpaFuncStructCost> costs) {
        return costs.stream()
                .map(JpaFuncStructCost::getSuperSprint)
                .filter(Objects::nonNull)
                .distinct()
                .flatMap(sprintNumber -> entityRepository.findByNumber(sprintNumber).stream()
                        .map(entity -> Map.entry(sprintNumber, entity.getName())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
    }

    protected PathComparator getComparator() {
        return pathComparator;
    }
}
