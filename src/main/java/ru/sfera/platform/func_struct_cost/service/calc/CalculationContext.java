package ru.sfera.platform.func_struct_cost.service.calc;

import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Параметры одного запуска расчёта стоимости.
 *
 * <p>Передаётся через все методы pipeline'а расчёта (обход дерева,
 * калькуляция стоимости ПФС, сборка строк). Содержит:
 * <ul>
 *   <li><b>Параметры запроса</b> ({@code period*}, {@code superSprint}, {@code year},
 *       {@code includeTechSprint}, {@code calculationId}) — попадают в каждую строку
 *       {@link JpaFuncStructCost} в БД;</li>
 *   <li><b>Аккумулятор</b> {@link #costToSave} — мутабельный список, в который
 *       калькуляторы складывают построенные строки; в конце {@code calculate()}
 *       сохраняется одним {@code saveAll};</li>
 *   <li><b>Сервисный контекст</b> ({@link #workingDays}, {@link #currentUserId},
 *       {@link #utilizationRate}) — данные, которые нужны на каждый ПФС, но
 *       вычислены один раз на расчёт. Раньше каждый ПФС тянул календарь и
 *       пользователя отдельно — теперь шеринг.</li>
 * </ul>
 *
 * <p>{@link #workingDays} — иммутабельный, потокобезопасный.
 * {@link #costToSave} — мутабельный, расчёт сейчас однопоточный.
 */
public record CalculationContext(
        LocalDate periodStartDate,
        LocalDate periodEndDate,
        String superSprint,
        Integer year,
        Boolean includeTechSprint,
        UUID calculationId,
        List<JpaFuncStructCost> costToSave,
        WorkingDaysCalculator workingDays,
        Long currentUserId,
        BigDecimal utilizationRate
) {}
