package ru.sfera.platform.func_struct_cost.service.calc;

import org.springframework.stereotype.Component;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Собирает строку {@link JpaFuncStructCost} для одной ПФС из результатов
 * калькуляторов и контекста расчёта.
 *
 * <p>Соответствие атрибутам ТЗ POST 3.4.1, шаг 2 «Добавить строки в func_structure_cost»:
 * <table>
 *   <caption>Маппинг атрибутов</caption>
 *   <tr><th>Атрибут ТЗ</th><th>Источник</th></tr>
 *   <tr><td>{@code id}</td><td>auto (БД)</td></tr>
 *   <tr><td>{@code super_sprint}</td><td>{@code ctx.superSprint}</td></tr>
 *   <tr><td>{@code year}</td><td>{@code ctx.year}</td></tr>
 *   <tr><td>{@code include_tech_sprint}</td><td>{@code ctx.includeTechSprint}</td></tr>
 *   <tr><td>{@code start_date}</td><td>{@code ctx.periodStartDate}</td></tr>
 *   <tr><td>{@code end_date}</td><td>{@code ctx.periodEndDate}</td></tr>
 *   <tr><td>{@code entity_id}</td><td>{@code psn.entityId}</td></tr>
 *   <tr><td>{@code parent_id}</td><td>{@code psn.parentEntityId} (TEM/CLS/STR — родитель ПФС)</td></tr>
 *   <tr><td>{@code created_by_id}</td><td>{@code currentUserId}</td></tr>
 *   <tr><td>{@code create_date}</td><td>{@link LocalDateTime#now()}</td></tr>
 *   <tr><td>{@code calculation_id}</td><td>{@code ctx.calculationId}</td></tr>
 *   <tr><td>{@code cost}</td><td>{@code costResult.cost} (может быть null)</td></tr>
 *   <tr><td>{@code status}</td><td>{@link CalcStatus#DONE}</td></tr>
 *   <tr><td>{@code rate}</td><td>средняя: {@code cost / (workDays × 8)}; null при cost=null</td></tr>
 *   <tr><td>{@code share}</td><td>{@code psn.share} ({@code funcPosition.share})</td></tr>
 *   <tr><td>{@code work_days}</td><td>{@code psnWorkDays × share}</td></tr>
 *   <tr><td>{@code work_hours}</td><td>константа 8</td></tr>
 *   <tr><td>{@code path}</td><td>{@code parentPath.psn.number}</td></tr>
 *   <tr><td>{@code utilization_rate}</td><td>{@code utilizationRate} (из конфига)</td></tr>
 *   <tr><td>{@code provided_position_count}</td><td>{@code counts.provided}</td></tr>
 *   <tr><td>{@code external_provided_position_count}</td><td>{@code counts.externalProvided}</td></tr>
 *   <tr><td>{@code external_provided_position_no_fix_price_count}</td><td>{@code counts.externalProvidedNoFixPrice}</td></tr>
 *   <tr><td>{@code total_position_count}</td><td>{@code counts.total}</td></tr>
 *   <tr><td>{@code error_message}</td><td>null</td></tr>
 * </table>
 *
 * <p>Класс без полей и Spring-зависимостей — чистый маппер,
 * легко тестируется в изоляции.
 */
@Component
public final class PsnRowBuilder {

    private static final int WORK_HOURS_PER_DAY = 8;

    /** scale для work_days и rate в выходной строке. */
    private static final int RESULT_SCALE = 4;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    /** Разделитель в {@code path} (см. DB-документ: {@code STR-1.CLS-1.TEM-1.PSN-18}). */
    private static final String PATH_SEPARATOR = ".";

    /**
     * Входные данные ПФС, не зависящие от калькуляторов.
     *
     * @param entityId       {@code entities.id} ПФС
     * @param number         {@code entities.number} ПФС (для построения {@code path})
     * @param parentEntityId {@code entities.id} прямого родителя (TEM/CLS/STR)
     * @param share          {@code funcPosition.share}
     * @param parentPath     путь от root-объекта до прямого родителя (без точки в конце),
     *                       например {@code "STR-1.CLS-1.TEM-1"}
     */
    public record PsnRowInput(
            Long entityId,
            String number,
            Long parentEntityId,
            BigDecimal share,
            String parentPath
    ) {
        public PsnRowInput {
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(number, "number");
            Objects.requireNonNull(share, "share");
            Objects.requireNonNull(parentPath, "parentPath");
        }
    }

    /**
     * Собирает строку расчёта.
     *
     * <p>Возвращённая сущность ещё не сохранена в БД — оркестратор сам решит,
     * когда вызывать {@code saveAll}.
     *
     * @param psn             входные данные ПФС
     * @param costResult      результат {@link PsnCostCalculator}
     * @param counts          результат {@link PsnPositionCountCalculator}
     * @param ctx             контекст расчёта (период, calculation_id и т.д.)
     * @param currentUserId   id текущего пользователя — для {@code created_by_id}
     * @param utilizationRate коэффициент утилизации из {@code CONFIG_FUNCSTRUCT_UTILIZATION_RATE}
     */
    public JpaFuncStructCost build(
            PsnRowInput psn,
            PsnCostCalculator.CostResult costResult,
            PsnPositionCountCalculator.PositionCounts counts,
            CalculationContext ctx,
            Long currentUserId,
            BigDecimal utilizationRate
    ) {
        Objects.requireNonNull(psn, "psn");
        Objects.requireNonNull(costResult, "costResult");
        Objects.requireNonNull(counts, "counts");
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(currentUserId, "currentUserId");
        Objects.requireNonNull(utilizationRate, "utilizationRate");

        BigDecimal workDays = computeWorkDays(costResult.psnWorkDays(), psn.share());
        BigDecimal averageRate = computeAverageRate(costResult.cost(), workDays);
        String path = psn.parentPath() + PATH_SEPARATOR + psn.number();

        return JpaFuncStructCost.builder()
                // Идентификация
                .entityId(psn.entityId())
                .parentId(psn.parentEntityId())
                .path(path)
                // Контекст расчёта
                .calculationId(ctx.calculationId())
                .superSprint(ctx.superSprint())
                .year(ctx.year())
                .includeTechSprint(ctx.includeTechSprint())
                .startDate(ctx.periodStartDate())
                .endDate(ctx.periodEndDate())
                // Аудит
                .createdById(currentUserId)
                .createDate(LocalDateTime.now())
                .status(CalcStatus.DONE)
                .errorMessage(null)
                // Стоимость
                .cost(costResult.cost())
                .rate(averageRate)
                .share(psn.share())
                .workDays(workDays)
                .workHours(BigDecimal.valueOf(WORK_HOURS_PER_DAY))
                .utilizationRate(utilizationRate)
                // Численности
                .providedPositionCount(counts.provided())
                .externalProvidedPositionCount(counts.externalProvided())
                .externalProvidedPositionNoFixPriceCount(counts.externalProvidedNoFixPrice())
                .totalPositionCount(counts.total())
                .build();
    }

    /**
     * {@code work_days = psnWorkDays × share} (ТЗ атр. 16: «Умножаем на долю вовлечения»).
     *
     * <p>Эталон Васи: 54 × 0.9 = 48.6.
     */
    private static BigDecimal computeWorkDays(int psnWorkDays, BigDecimal share) {
        return BigDecimal.valueOf(psnWorkDays)
                .multiply(share)
                .setScale(RESULT_SCALE, ROUNDING);
    }

    /**
     * {@code rate = cost / (work_days × 8)} (ТЗ атр. 14: средняя ставка).
     *
     * <p>Если {@code cost = null} (internal / fixPrice / спец. формат) или
     * {@code workDays = 0} (ПФС не пересекается с периодом) — возвращаем {@code null},
     * чтобы не делить на ноль и не подсовывать ноль вместо «не считается».
     */
    private static BigDecimal computeAverageRate(BigDecimal cost, BigDecimal workDays) {
        if (cost == null) {
            return null;
        }
        if (workDays == null || workDays.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal denominator = workDays.multiply(BigDecimal.valueOf(WORK_HOURS_PER_DAY));
        return cost.divide(denominator, RESULT_SCALE, ROUNDING);
    }
}
