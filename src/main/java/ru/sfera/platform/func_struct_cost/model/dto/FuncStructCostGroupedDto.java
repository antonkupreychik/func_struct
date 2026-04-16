package ru.sfera.platform.func_struct_cost.model.dto;

import lombok.Data;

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

    private List<FuncStructCostDto> costsByEntity;

    @Data
    public static class FuncStructCostDto {
        String number;
        String parent;
        String name;

        Double cost = 0.0;
        Double rate;
        Double share;

        int workDays;
        int workHours;

        Double utilizationRate;
    }
}
