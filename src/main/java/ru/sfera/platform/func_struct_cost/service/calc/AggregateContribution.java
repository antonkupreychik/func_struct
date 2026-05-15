package ru.sfera.platform.func_struct_cost.service.calc;

import java.math.BigDecimal;

/**
 * Вклад одного узла дерева в агрегат родителя.
 *
 * <p>Используется в рекурсии расчёта (ТЗ POST 3.4.2-3.4.4):
 * каждая ПФС, команда, кластер при подсчёте отдаёт родителю шесть
 * чисел — суммы, которые должны попасть в строку родительского
 * агрегата.
 *
 * <p><b>Семантика {@code cost}:</b>
 * <ul>
 *   <li>Для ПФС — «сырой» cost <i>без</i> {@code utilization_rate};
 *       util применяется только на уровне ближайшего агрегата
 *       (команды, кластера, стрима) и только к прямым ПФС;</li>
 *   <li>Для команды/кластера — итоговый cost <i>с уже применённым</i>
 *       util ко всем нижестоящим ПФС;</li>
 *   <li>Для internal / fixPrice / спец.формата ПФС {@link PsnCostCalculator}
 *       возвращает {@code cost = null}; конструктор заменяет его на
 *       {@code ZERO} (для агрегации это эквивалентно).</li>
 * </ul>
 *
 * <p><b>Семантика {@code workDays} и численностей</b> — то, что
 * хранится в одноимённых атрибутах строки {@link
 * ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost}.
 * Они суммируются «как есть», utilization_rate их не трогает.
 *
 * <p>Инвариант: все поля {@code != null}. Это упрощает арифметику
 * {@link #plus(AggregateContribution)} и предохраняет от NPE в
 * рекурсии.
 */
public record AggregateContribution(
        BigDecimal cost,
        BigDecimal workDays,
        BigDecimal providedPositionCount,
        BigDecimal externalProvidedPositionCount,
        BigDecimal externalProvidedPositionNoFixPriceCount,
        BigDecimal totalPositionCount
) {

    public AggregateContribution {
        // null → 0: упрощает рекурсию (cost может прилететь null от PsnCostCalculator
        // для internal/fixPrice; для агрегации он эквивалентен 0).
        cost = nullToZero(cost);
        workDays = nullToZero(workDays);
        providedPositionCount = nullToZero(providedPositionCount);
        externalProvidedPositionCount = nullToZero(externalProvidedPositionCount);
        externalProvidedPositionNoFixPriceCount = nullToZero(externalProvidedPositionNoFixPriceCount);
        totalPositionCount = nullToZero(totalPositionCount);
    }

    /** Нейтральный элемент суммы — стартовое значение в цикле {@code plus}. */
    public static AggregateContribution zero() {
        return new AggregateContribution(
                BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /**
     * Собирает вклад одной ПФС из результатов калькуляторов.
     *
     * <p>{@code workDays} в строке БД хранится с умножением на {@code share}
     * (ТЗ 3.4.1 атр. 16) — так же передаём наверх, чтобы агрегат собирал
     * правильную сумму.
     *
     * @param costResult результат {@link PsnCostCalculator}
     * @param counts     результат {@link PsnPositionCountCalculator}
     * @param share      {@code funcPosition.share}
     */
    public static AggregateContribution forPsn(
            PsnCostCalculator.CostResult costResult,
            PsnPositionCountCalculator.PositionCounts counts,
            BigDecimal share
    ) {
        BigDecimal workDays = BigDecimal.valueOf(costResult.psnWorkDays()).multiply(share);
        return new AggregateContribution(
                costResult.cost(),                   // null → ZERO в конструкторе
                workDays,
                counts.provided(),
                counts.externalProvided(),
                counts.externalProvidedNoFixPrice(),
                counts.total()
        );
    }

    /** Покомпонентная сумма двух вкладов. */
    public AggregateContribution plus(AggregateContribution other) {
        return new AggregateContribution(
                cost.add(other.cost),
                workDays.add(other.workDays),
                providedPositionCount.add(other.providedPositionCount),
                externalProvidedPositionCount.add(other.externalProvidedPositionCount),
                externalProvidedPositionNoFixPriceCount.add(other.externalProvidedPositionNoFixPriceCount),
                totalPositionCount.add(other.totalPositionCount)
        );
    }

    /**
     * Умножает только {@code cost} на множитель (например, {@code utilization_rate}).
     * Остальные поля не трогаются — это сумма единиц измерения, не денег.
     */
    public AggregateContribution multiplyCostBy(BigDecimal factor) {
        return new AggregateContribution(
                cost.multiply(factor),
                workDays,
                providedPositionCount,
                externalProvidedPositionCount,
                externalProvidedPositionNoFixPriceCount,
                totalPositionCount
        );
    }

    private static BigDecimal nullToZero(BigDecimal x) {
        return x == null ? BigDecimal.ZERO : x;
    }
}
