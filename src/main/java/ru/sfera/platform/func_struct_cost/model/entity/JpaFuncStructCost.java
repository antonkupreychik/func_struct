package ru.sfera.platform.func_struct_cost.model.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;


@Entity
@Table(name = "func_structure_cost")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JpaFuncStructCost implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "super_sprint")
    private String superSprint;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "cost")
    private BigDecimal cost;

    @Column(name = "rate")
    private BigDecimal rate;

    @Column(name = "share")
    private BigDecimal share;

    @Column(name = "work_days", precision = 15, scale = 2)
    private BigDecimal workDays;

    @Column(name = "work_hours", precision = 15, scale = 2)
    private BigDecimal workHours;

    @Column(name = "utilization_rate")
    private BigDecimal utilizationRate;

    @Column(name = "path")
    private String path;

    @JsonIgnore
    @Column(name = "entity_id")
    @JoinColumn(name = "entity_id", nullable = false)
    private Long entityId;

    @JsonIgnore
    @Column(name = "parent_id")
    @JoinColumn(name = "parent_id")
    private Long parentId;

    @JsonIgnore
    @Column(name = "created_by_id")
    @JoinColumn(name = "created_by_id", nullable = false)
    private Long createdById;

    @Column(name = "create_date", nullable = false)
    private LocalDateTime createDate;

    @Column
    @Enumerated(EnumType.STRING)
    private CalcStatus status;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "calculation_id", nullable = false, columnDefinition = "uuid")
    private UUID calculationId;

    @Column(name = "year")
    private Integer year;

    @Column(name = "include_tech_sprint")
    private Boolean includeTechSprint;

    @Column(name = "provided_position_count", precision = 19, scale = 2)
    private BigDecimal providedPositionCount;

    @Column(name = "external_provided_position_count", precision = 19, scale = 2)
    private BigDecimal externalProvidedPositionCount;

    @Column(name = "external_provided_position_no_fix_price_count", precision = 19, scale = 2)
    private BigDecimal externalProvidedPositionNoFixPriceCount;

    @Column(name = "total_position_count", precision = 19, scale = 2)
    private BigDecimal totalPositionCount;
}
