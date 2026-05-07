package ru.sfera.platform.func_struct_cost.service.calc;

import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Параметры одного запуска расчёта стоимости.
 *
 * <p>Используется для прокидывания общего контекста между методами
 * {@code aggregateEntityRecursive}, {@code calculateDirectPsnsCost},
 * {@code funcPositionPrice} и т.д. Заменяет 7 отдельных параметров
 * рекурсии (period, superSprint, year, includeTechSprint, calculationId,
 * costToSave), которые без структуры быстро становятся нечитаемыми.
 *
 * <p>{@code costToSave} — мутабельный аккумулятор; в текущей фазе
 * реализации сохранение в БД пакетное (один {@code saveAll} в конце
 * {@code calculate()}).
 */
public record CalculationContext(
        LocalDate periodStartDate,
        LocalDate periodEndDate,
        String superSprint,
        Integer year,
        Boolean includeTechSprint,
        UUID calculationId,
        List<JpaFuncStructCost> costToSave
) {}
