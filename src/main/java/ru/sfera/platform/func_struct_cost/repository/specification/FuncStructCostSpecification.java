package ru.sfera.platform.func_struct_cost.repository.specification;

import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.domain.Specification;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.model.enums.PeriodType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Slf4j
public class FuncStructCostSpecification {

    public static Specification<JpaFuncStructCost> filter(
            Long parentEntityId,
            LocalDate start,
            LocalDate end,
            List<PeriodType> periodType,
            List<Integer> years,
            List<String> superSprintNumbers,
            Boolean includeTechSprint
    ) {
        return (root, query, cb) -> {

            log.info("""
                    Building FuncStructCostSpecification:
                    parentId={}
                    start={}
                    end={}
                    periodType={}
                    years={}
                    superSprintNumbers={}
                    includeTechSprint={}
                    """,
                    parentEntityId, start, end, periodType, years, superSprintNumbers, includeTechSprint
            );

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("parentId"), parentEntityId));

            if (start != null && end != null) {
                log.info("Apply createDate BETWEEN [{} - {}]", start, end);
                predicates.add(cb.greaterThanOrEqualTo(root.get("createDate"), start.atStartOfDay()));
                predicates.add(cb.lessThanOrEqualTo(root.get("createDate"), end.atTime(23, 59, 59)));
            } else if (start != null) {
                log.info("Apply createDate >= {}", start);
                predicates.add(cb.greaterThanOrEqualTo(root.get("createDate"), start.atStartOfDay()));
            } else if (end != null) {
                log.info("Apply createDate <= {}", end);
                predicates.add(cb.lessThanOrEqualTo(root.get("createDate"), end.atTime(23, 59, 59)));
            }

            if (periodType != null && !periodType.isEmpty()) {
                boolean hasYear = periodType.contains(PeriodType.YEAR);
                boolean hasSuperSprint = periodType.contains(PeriodType.SUPER_SPRINT);

                log.info("Apply period filter: hasYear={}, hasSuperSprint={}", hasYear, hasSuperSprint);

                if (hasYear && hasSuperSprint) {
                    List<Predicate> orPredicates = new ArrayList<>();
                    if (years != null && !years.isEmpty()) {
                        log.info("Apply year IN {} (OR branch)", years);
                        orPredicates.add(root.get("year").in(years));
                    }
                    if (superSprintNumbers != null && !superSprintNumbers.isEmpty()) {
                        log.info("Apply superSprint IN {} (OR branch)", superSprintNumbers);
                        orPredicates.add(root.get("superSprint").in(superSprintNumbers));
                    }
                    if (!orPredicates.isEmpty()) {
                        predicates.add(cb.or(orPredicates.toArray(new Predicate[0])));
                    }
                } else if (hasYear) {
                    if (years != null && !years.isEmpty()) {
                        log.info("Apply year IN {}", years);
                        predicates.add(root.get("year").in(years));
                    }
                } else if (hasSuperSprint) {
                    if (superSprintNumbers != null && !superSprintNumbers.isEmpty()) {
                        log.info("Apply superSprint IN {}", superSprintNumbers);
                        predicates.add(root.get("superSprint").in(superSprintNumbers));
                    }
                }
            }

            if (includeTechSprint != null) {
                if (includeTechSprint) {
                    log.info("Apply includeTechSprint = true");
                    predicates.add(cb.equal(root.get("includeTechSprint"), true));
                } else {
                    log.info("Apply includeTechSprint = false OR NULL");
                    predicates.add(cb.or(
                            cb.equal(root.get("includeTechSprint"), false),
                            cb.isNull(root.get("includeTechSprint"))
                    ));
                }
            }

            log.info("Total predicates applied: {}", predicates.size());
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}