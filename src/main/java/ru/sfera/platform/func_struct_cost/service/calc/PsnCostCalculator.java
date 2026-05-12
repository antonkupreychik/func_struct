package ru.sfera.platform.func_struct_cost.service.calc;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Калькулятор стоимости ПФС (ТЗ POST 3.4.1, атр. 12 — {@code cost}).
 *
 * <p>Итоговая формула:
 * <pre>
 * if positionType = internal               → cost = null
 * if funcPosition.fixPrice = true          → cost = null
 * if engagementFormat ∈ {В, Вк, Г}        → cost = null
 * else:
 *   psnWorkDays       = workingDays(funcPosition ∩ period)
 *   planWorkDaysRates = psnWorkDays − rateResult.totalWorkingDaysUnderRates
 *   cost = rateResult.historyCost()                                       (1)
 *        + planWorkDaysRates × 8 × plannedRate × funcPosition.share       (2)
 * </pre>
 * Часть (1) — стоимость по фактическим ставкам из {@code rate_change_history},
 * приходит готовой из {@link RatePeriodResolver}. Часть (2) — стоимость
 * «голых» дней (когда ПФС была открыта, но без обеспеченного назначения),
 * считается по плановой ставке.
 *
 * <p><b>Эталонный сценарий (пример Васи, ТЗ 3.4.1):</b>
 * <pre>
 *   plannedRate = 80, share = 0.9, psnWorkDays = 54
 *   rateResult: historyCost = 6048, totalWorkingDaysUnderRates = 9
 *   planWorkDaysRates = 54 - 9 = 45
 *   planCost = 45 × 8 × 80 × 0.9 = 25 920
 *   cost = 6048 + 25 920 = 31 968 ✓
 * </pre>
 *
 * <p>Калькулятор также возвращает {@code psnWorkDays} — он нужен дальше,
 * в {@link PsnRowBuilder}, для полей {@code work_days} (= psnWorkDays × share)
 * и средней {@code rate} (= cost / (work_days × 8)).
 */
@Slf4j
@Component
public final class PsnCostCalculator {

    private static final String INTERNAL = "internal";
    private static final int WORK_HOURS_PER_DAY = 8;

    /**
     * Результат расчёта стоимости ПФС.
     *
     * @param cost         итоговая стоимость, либо {@code null} в случаях когда
     *                     по ТЗ стоимость не считается (internal / fixPrice /
     *                     специальный формат вовлечения)
     * @param psnWorkDays  кол-во рабочих дней ПФС в расчётном периоде
     *                     (без умножения на share); используется на следующих
     *                     шагах для расчёта {@code work_days} и {@code rate}
     */
    public record CostResult(BigDecimal cost, int psnWorkDays) {
        public boolean isNullCost() {
            return cost == null;
        }
    }

    /**
     * Считает стоимость одной ПФС.
     *
     * @param positionType            {@code funcPosition.positionType}: {@code "internal"} или {@code "external"}
     * @param fixPrice                {@code funcPosition.fixPrice}
     * @param specialEngagementFormat {@code true}, если у первого назначения ПФС
     *                                {@code engagementFormat ∈ {В, Вк, Г}};
     *                                для пустого/несуществующего назначения — {@code false}
     * @param plannedRate             {@code funcPosition.plannedRate}; может быть {@code null}
     *                                (тогда плановая часть = 0)
     * @param share                   {@code funcPosition.share}
     * @param psnStartDate            {@code funcPosition.startDate}
     * @param psnEndDate              {@code funcPosition.endDate}; {@code null} — открытая граница
     * @param rateResult              результат {@link RatePeriodResolver} по этой ПФС
     * @param workingDays             калькулятор рабочих дней расчётного периода
     */
    public CostResult calculate(
            String positionType,
            boolean fixPrice,
            boolean specialEngagementFormat,
            BigDecimal plannedRate,
            BigDecimal share,
            LocalDate psnStartDate,
            LocalDate psnEndDate,
            RatePeriodResolver.Result rateResult,
            WorkingDaysCalculator workingDays
    ) {
        Objects.requireNonNull(share, "share");
        Objects.requireNonNull(rateResult, "rateResult");
        Objects.requireNonNull(workingDays, "workingDays");

        int psnWorkDays = computePsnWorkDays(psnStartDate, psnEndDate, workingDays);

        // ТЗ: cost = null для internal / fixPrice / спец. форматов В,Вк,Г
        if (INTERNAL.equals(positionType) || fixPrice || specialEngagementFormat) {
            log.debug("cost = null (positionType={}, fixPrice={}, specialFormat={})",
                    positionType, fixPrice, specialEngagementFormat);
            return new CostResult(null, psnWorkDays);
        }

        // (1) Стоимость по фактическим ставкам — уже посчитана резолвером
        BigDecimal historyCost = rateResult.historyCost();

        // (2) Стоимость по плановой ставке — за дни без обеспеченных назначений
        int planWorkDaysRates = Math.max(0, psnWorkDays - rateResult.totalWorkingDaysUnderRates());
        BigDecimal planCost = computePlanCost(planWorkDaysRates, plannedRate, share);

        BigDecimal cost = historyCost.add(planCost);
        log.debug("cost = historyCost({}) + planCost({}) = {} [psnWorkDays={}, planDays={}]",
                historyCost, planCost, cost, psnWorkDays, planWorkDaysRates);
        return new CostResult(cost, psnWorkDays);
    }

    private static int computePsnWorkDays(LocalDate psnStart, LocalDate psnEnd,
                                           WorkingDaysCalculator workingDays) {
        if (psnStart == null) {
            return 0;
        }
        LocalDate end = psnEnd != null ? psnEnd : workingDays.periodEnd();
        return workingDays.workingDaysBetween(psnStart, end);
    }

    private static BigDecimal computePlanCost(int planWorkDays,
                                                BigDecimal plannedRate,
                                                BigDecimal share) {
        if (planWorkDays == 0 || plannedRate == null
                || plannedRate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        return plannedRate
                .multiply(BigDecimal.valueOf(planWorkDays))
                .multiply(BigDecimal.valueOf(WORK_HOURS_PER_DAY))
                .multiply(share);
    }
}
