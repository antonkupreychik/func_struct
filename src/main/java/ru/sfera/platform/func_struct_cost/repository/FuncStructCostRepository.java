package ru.sfera.platform.func_struct_cost.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FuncStructCostRepository extends JpaRepository<JpaFuncStructCost, Long>, JpaSpecificationExecutor<JpaFuncStructCost> {

    List<JpaFuncStructCost> findByEntityId(Long entityId);

    List<JpaFuncStructCost> findByEntityIdAndStartDateAndEndDate(Long entityId, LocalDate periodStartDate, LocalDate periodEndDate);

    List<JpaFuncStructCost> findAllByCalculationId(UUID calculationId);

    List<JpaFuncStructCost> findAllByCalculationIdIn(List<UUID> calculationId);

    @Query(value = """
            select f.id,
                   f.super_sprint,    
                   f.start_date,    
                   f.end_date,    
                   f.cost,    
                   f.rate,    
                   f.share,    
                   f.work_days,    
                   f.work_hours,    
                   f.utilization_rate,    
                   f.path,    
                   f.entity_id,       
                   f.parent_id,    
                   f.created_by_id,    
                   f.create_date,    
                   f.status,    
                   f.error_message,    
                   f.calculation_id   
                        from {h-schema}func_structure_cost f 
            join {h-schema}entities e on f.entity_id=e.id
            where e.number = :entity_number and f.calculation_id = :calculation_id""",
            nativeQuery = true)
    Optional<JpaFuncStructCost> findByEntityNumberAndCalculationId(@Param("entity_number") String entityNumber,
                                                                   @Param("calculation_id") UUID calculationId);

}