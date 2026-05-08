package ru.sfera.platform.func_struct_cost.model.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class FuncStructCostGroupedDto {

    private LocalDate startDate;
    private LocalDate endDate;
    private String superSprint;
    private Long createdById;
    private String createdByUsername;
    private LocalDateTime createDate;
    private String status;
    private UUID calculationId;
    private String errorMessage;
    private String period;
    private String periodNumber;
    private Boolean includeTechSprint;

    private List<FuncStructCostDto> costsByEntity;

    @Data
    public static class FuncStructCostDto {
        String number;
        String parent;
        String name;
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal rate;
        BigDecimal share;
        BigDecimal workDays;
        BigDecimal workHours;
        BigDecimal utilizationRate;
        BigDecimal providedPositionCount;
        BigDecimal externalProvidedPositionCount;
        BigDecimal externalProvidedPositionNoFixPriceCount;
        BigDecimal totalPositionCount;
    }
}