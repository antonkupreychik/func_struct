package ru.sfera.platform.func_struct_cost.repository.specification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ru.sfera.platform.func_struct_cost.utils.AbstractIntegrationTest;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;
import ru.sfera.platform.func_struct_cost.model.enums.PeriodType;
import ru.sfera.platform.func_struct_cost.repository.FuncStructCostRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FuncStructCostSpecificationTest extends AbstractIntegrationTest {

    @Autowired
    private FuncStructCostRepository repository;

    private static final Long PARENT_ID = 100L;
    private static final Long OTHER_PARENT_ID = 999L;

    @BeforeEach
    void cleanUp() {
        repository.deleteAll();
    }


    @Test
    void shouldFilterByParentId() {
        save(buildCost().parentId(PARENT_ID).build());
        save(buildCost().parentId(OTHER_PARENT_ID).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null, null, null, null, null);

        Page<JpaFuncStructCost> result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getParentId()).isEqualTo(PARENT_ID);
    }


    @Test
    void shouldFilterByCreateDate_whenStartAndEndProvided() {
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2026, 1, 15, 10, 0)).build());
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2026, 5, 20, 10, 0)).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID,
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 4, 30),
                null, null, null, null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
    }

    @Test
    void shouldFilterByCreateDate_whenOnlyStartProvided() {
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2025, 12, 31, 10, 0)).build());
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2026, 5, 20, 10, 0)).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, LocalDate.of(2026, 1, 1), null, null, null, null, null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
    }

    @Test
    void shouldFilterByCreateDate_whenOnlyEndProvided() {
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2026, 1, 15, 10, 0)).build());
        save(buildCost().parentId(PARENT_ID).createDate(LocalDateTime.of(2026, 5, 20, 10, 0)).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, LocalDate.of(2026, 4, 30), null, null, null, null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
    }


    @Test
    void shouldFilterByYearOnly_whenPeriodTypeIsYear() {
        save(buildCost().parentId(PARENT_ID).year(2026).superSprint(null).build());
        save(buildCost().parentId(PARENT_ID).year(2025).superSprint("SS-OLD").build());
        save(buildCost().parentId(PARENT_ID).year(null).superSprint("SS-1").build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null,
                List.of(PeriodType.YEAR),
                List.of(2026),
                List.of("SS-1"), // должен игнорироваться
                null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getYear()).isEqualTo(2026);
    }


    @Test
    void shouldFilterBySuperSprintOnly_whenPeriodTypeIsSuperSprint() {
        save(buildCost().parentId(PARENT_ID).year(null).superSprint("SS-1").build());
        save(buildCost().parentId(PARENT_ID).year(2026).superSprint(null).build());
        save(buildCost().parentId(PARENT_ID).year(null).superSprint("SS-OTHER").build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null,
                List.of(PeriodType.SUPER_SPRINT),
                List.of(2026),
                List.of("SS-1"),
                null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getSuperSprint()).isEqualTo("SS-1");
    }


    @Test
    void shouldFilterByYearAndSuperSprint_whenBothPeriodTypes() {
        save(buildCost().parentId(PARENT_ID).year(2026).superSprint("SS-1").build());
        save(buildCost().parentId(PARENT_ID).year(2026).superSprint("SS-OTHER").build());
        save(buildCost().parentId(PARENT_ID).year(2025).superSprint("SS-1").build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null,
                List.of(PeriodType.YEAR, PeriodType.SUPER_SPRINT),
                List.of(2026),
                List.of("SS-1"),
                null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
    }


    @Test
    void shouldNotFilterByPeriod_whenPeriodTypeIsNull() {
        save(buildCost().parentId(PARENT_ID).year(2026).superSprint(null).build());
        save(buildCost().parentId(PARENT_ID).year(null).superSprint("SS-1").build());
        save(buildCost().parentId(PARENT_ID).year(2025).superSprint("SS-OLD").build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null, null, null, null, null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(3);
    }


    @Test
    void shouldFilterByIncludeTechSprintTrue() {
        save(buildCost().parentId(PARENT_ID).includeTechSprint(true).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(false).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(null).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null, null, null, null, true);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getIncludeTechSprint()).isTrue();
    }

    @Test
    void shouldFilterByIncludeTechSprintFalse_andIncludeNull() {
        save(buildCost().parentId(PARENT_ID).includeTechSprint(true).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(false).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(null).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null, null, null, null, false);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(2);
    }

    @Test
    void shouldNotFilterByIncludeTechSprint_whenNull() {
        save(buildCost().parentId(PARENT_ID).includeTechSprint(true).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(false).build());
        save(buildCost().parentId(PARENT_ID).includeTechSprint(null).build());

        var spec = FuncStructCostSpecification.filter(
                PARENT_ID, null, null, null, null, null, null);

        var result = repository.findAll(spec, Pageable.unpaged());

        assertThat(result.getContent()).hasSize(3);
    }


    private void save(JpaFuncStructCost cost) {
        repository.save(cost);
    }

    private JpaFuncStructCost.JpaFuncStructCostBuilder buildCost() {
        return JpaFuncStructCost.builder()
                .entityId(1L)
                .createdById(1L)
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .createDate(LocalDateTime.now())
                .status(CalcStatus.DONE)
                .calculationId(UUID.randomUUID());
    }
}