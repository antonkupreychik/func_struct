package ru.sfera.platform.func_struct_cost.service.calc;

import org.springframework.stereotype.Component;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Собирает строку {@link JpaFuncStructCost} для агрегата (команды,
 * кластера, стрима) из {@link AggregateContribution} и контекста
 * расчёта.
 *
 * <p>Соответствие атрибутам ТЗ POST 3.4.2 / 3.4.3:
 * <table>
 *   <caption>Маппинг атрибутов</caption>
 *   <tr><th>Атрибут ТЗ</th><th>Источник</th></tr>
 *   <tr><td>{@code id}</td><td>auto (БД)</td></tr>
 *   <tr><td>{@code super_sprint}</td><td>{@code ctx.superSprint}</td></tr>
 *   <tr><td>{@code year}</td><td>{@code ctx.year}</td></tr>
 *   <tr><td>{@code include_tech_sprint}</td><td>{@code ctx.includeTechSprint}</td></tr>
 *   <tr><td>{@code start_date}</td><td>{@code ctx.periodStartDate}</td></tr>
 *   <tr><td>{@code end_date}</td><td>{@code ctx.periodEndDate}</td></tr>
 *   <tr><td>{@code entity_id}</td><td>{@code input.entityId}</td></tr>
 *   <tr><td>{@code parent_id}</td><td>{@code input.parentEntityId} (null если entity = root)</td></tr>
 *   <tr><td>{@code created_by_id}</td><td>{@code currentUserId}</td></tr>
 *   <tr><td>{@code create_date}</td><td>{@link LocalDateTime#now()}</td></tr>
 *   <tr><td>{@code calculation_id}</td><td>{@code ctx.calculationId}</td></tr>
 *   <tr><td>{@code cost}</td><td>{@code contribution.cost} (util уже применён оркестратором)</td></tr>
 *   <tr><td>{@code status}</td><td>{@link CalcStatus#DONE} (решение методолога #3)</td></tr>
 *   <tr><td>{@code rate}</td><td>null — ТЗ 3.4.2/3.4.3, атр. 14</td></tr>
 *   <tr><td>{@code share}</td><td>null — ТЗ 3.4.3 атр. 15; для TEM ТЗ опечатался,
 *       по решению методолога #2 — тоже null</td></tr>
 *   <tr><td>{@code work_days}</td><td>{@code contribution.workDays}</td></tr>
 *   <tr><td>{@code work_hours}</td><td>константа 8</td></tr>
 *   <tr><td>{@code path}</td><td>{@code input.path} (готовый, строится оркестратором)</td></tr>
 *   <tr><td>{@code utilization_rate}</td><td>{@code utilizationRate} (из конфига)</td></tr>
 *   <tr><td>{@code provided_position_count}</td><td>{@code contribution.providedPositionCount}</td></tr>
 *   <tr><td>{@code external_provided_position_count}</td><td>{@code contribution.externalProvidedPositionCount}</td></tr>
 *   <tr><td>{@code external_provided_position_no_fix_price_count}</td><td>{@code contribution.externalProvidedPositionNoFixPriceCount}</td></tr>
 *   <tr><td>{@code total_position_count}</td><td>{@code contribution.totalPositionCount}</td></tr>
 *   <tr><td>{@code error_message}</td><td>null</td></tr>
 * </table>
 *
 * <p>Класс без полей и без логики накопления состояния — чистый маппер,
 * легко тестируется в изоляции. Решение «куда умножать на util»
 * принимает оркестратор: он передаёт уже умноженный {@code contribution.cost}.
 *
 * <p><b>Архитектурное замечание про путь:</b> path передаётся готовым
 * от оркестратора, потому что:
 * <ul>
 *   <li>root-уровню (стрим/кластер/команда из запроса) path должен совпадать
 *       со значением, которое было записано {@code blankCost'ом};</li>
 *   <li>для не-root уровней path накапливается через рекурсию обхода дерева.</li>
 * </ul>
 * Builder не должен знать, какой это случай.
 */
@Component
public final class AggregateRowBuilder {

    private static final int WORK_HOURS_PER_DAY = 8;

    /**
     * Входные данные узла (TEM / CLS / STR), не зависящие от агрегации.
     *
     * @param entityId       {@code entities.id} узла
     * @param parentEntityId {@code entities.id} прямого родителя узла, либо
     *                       {@code null}, если узел является root-сущностью
     *                       запроса (см. ТЗ 3.4.2 атр. 8 «не заполняем»)
     * @param path           готовый путь от root до узла включительно
     *                       (например, {@code "STR-1.CLS-2.TEM-3"})
     */
    public record AggregateRowInput(
            Long entityId,
            Long parentEntityId,
            String path
    ) {
        public AggregateRowInput {
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(path, "path");
            // parentEntityId может быть null — это валидный случай для root
        }
    }

    /**
     * Собирает строку расчёта для узла-агрегата.
     *
     * <p>Возвращённая сущность ещё не сохранена в БД — оркестратор сам решит,
     * когда вызывать {@code saveAll}.
     *
     * @param input           входные данные узла
     * @param contribution    результат агрегации (cost уже с применённым util,
     *                        если требовалось по формуле)
     * @param ctx             контекст расчёта (период, calculation_id и т.д.)
     * @param currentUserId   id текущего пользователя — для {@code created_by_id}
     * @param utilizationRate коэффициент утилизации (для атрибута {@code utilization_rate})
     */
    public JpaFuncStructCost build(
            AggregateRowInput input,
            AggregateContribution contribution,
            CalculationContext ctx,
            Long currentUserId,
            BigDecimal utilizationRate
    ) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(contribution, "contribution");
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(currentUserId, "currentUserId");
        Objects.requireNonNull(utilizationRate, "utilizationRate");

        return JpaFuncStructCost.builder()
                // Идентификация
                .entityId(input.entityId())
                .parentId(input.parentEntityId())          // может быть null для root
                .path(input.path())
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
                // Стоимость и финансовые показатели
                .cost(contribution.cost())
                .rate(null)                                 // ТЗ 3.4.2/3.4.3 атр.14
                .share(null)                                // ТЗ 3.4.3 + решение #2 для TEM
                .workDays(contribution.workDays())
                .workHours(BigDecimal.valueOf(WORK_HOURS_PER_DAY))
                .utilizationRate(utilizationRate)
                // Численности (уже сложены оркестратором)
                .providedPositionCount(contribution.providedPositionCount())
                .externalProvidedPositionCount(contribution.externalProvidedPositionCount())
                .externalProvidedPositionNoFixPriceCount(contribution.externalProvidedPositionNoFixPriceCount())
                .totalPositionCount(contribution.totalPositionCount())
                .build();
    }
}
