package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.model.dto.CalcStatus;
import ru.sfera.platform.func_struct_cost.model.entity.JpaFuncStructCost;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты для {@link AggregateRowBuilder}.
 *
 * <p>Покрывают маппинг всех 24 атрибутов строки для агрегатов
 * TEM / CLS / STR, граничные случаи root vs не-root, пустой агрегат
 * (решение методолога #5: создаём строку с нулями).
 */
class AggregateRowBuilderTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);
    private static final BigDecimal UTILIZATION_RATE = new BigDecimal("0.92");
    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");
    private static final long CURRENT_USER_ID = 44546L;

    private AggregateRowBuilder builder;
    private CalculationContext ctx;

    @BeforeEach
    void setup() {
        builder = new AggregateRowBuilder();
        ctx = new CalculationContext(
                PERIOD_START,
                PERIOD_END,
                "CATALOG-3958",
                2026,
                Boolean.FALSE,
                CALC_ID,
                new ArrayList<>(),
                null,
                null,
                null
        );
    }

    @Test
    void teamRow_nonRootCase_allFieldsCorrect() {
        // Команда внутри кластера, parent_id = id кластера
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L,                          // entity_id (TEM)
                10L,                           // parent_id (CLS)
                "STR-1.CLS-1.TEM-1"           // готовый path
        );
        // Команда с одной Vasya-ПФС, с уже применённым util:
        //   cost = 31968 × 0.92 = 29410.56
        //   work_days = 48.6
        //   counts = 0.15/0.15/0.15/0.9
        var contribution = new AggregateContribution(
                new BigDecimal("29410.56"),
                new BigDecimal("48.6"),
                new BigDecimal("0.15"),
                new BigDecimal("0.15"),
                new BigDecimal("0.15"),
                new BigDecimal("0.9"));

        LocalDateTime before = LocalDateTime.now();

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        // Идентификация
        assertEquals(100L, row.getEntityId());
        assertEquals(10L, row.getParentId(), "parent_id для не-root заполнен");
        assertEquals("STR-1.CLS-1.TEM-1", row.getPath());

        // Контекст расчёта
        assertEquals(CALC_ID, row.getCalculationId());
        assertEquals("CATALOG-3958", row.getSuperSprint());
        assertEquals(2026, row.getYear());
        assertEquals(Boolean.FALSE, row.getIncludeTechSprint());
        assertEquals(PERIOD_START, row.getStartDate());
        assertEquals(PERIOD_END, row.getEndDate());

        // Аудит
        assertEquals(CURRENT_USER_ID, row.getCreatedById());
        assertNotNull(row.getCreateDate());
        assertTrue(!row.getCreateDate().isBefore(before),
                "createDate выставлен в момент сборки");
        assertEquals(CalcStatus.DONE, row.getStatus(),
                "решение методолога #3: status=DONE сразу");
        assertNull(row.getErrorMessage());

        // Деньги
        assertBd("29410.56", row.getCost(), "cost = contribution.cost (util уже применён)");
        assertNull(row.getRate(), "rate=null для агрегата (ТЗ 3.4.2 атр.14)");
        assertNull(row.getShare(),
                "share=null для агрегата (решение методолога #2 для TEM, ТЗ для CLS/STR)");
        assertBd("48.6", row.getWorkDays());
        assertBd("8", row.getWorkHours());
        assertEquals(UTILIZATION_RATE, row.getUtilizationRate());

        // Численности
        assertBd("0.15", row.getProvidedPositionCount());
        assertBd("0.15", row.getExternalProvidedPositionCount());
        assertBd("0.15", row.getExternalProvidedPositionNoFixPriceCount());
        assertBd("0.9", row.getTotalPositionCount());
    }

    @Test
    void rootCase_parentIdIsNull() {
        // Если entity = root (запрошенная сущность), ТЗ требует parent_id = null
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L,
                null,                          // root → null
                "STR-1"
        );
        var contribution = AggregateContribution.zero();

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertEquals(100L, row.getEntityId());
        assertNull(row.getParentId(), "root: parent_id=null (ТЗ 3.4.2/3 атр.8)");
        assertEquals("STR-1", row.getPath());
    }

    @Test
    void clusterRow_aggregatesFromPsnsAndTeams() {
        // Кластер с (Σ ПФС × util) + (Σ команды)
        // По решению методолога #4 — прямые ПФС на CLS встречаются, формула
        // универсальная. Builder сам формулу не считает — это задача оркестратора;
        // тут проверяем что переданные числа правильно легли в строку.
        var input = new AggregateRowBuilder.AggregateRowInput(
                10L,                           // CLS
                1L,                            // STR
                "STR-1.CLS-1"
        );
        var contribution = new AggregateContribution(
                new BigDecimal("70000.00"),    // cost (включает и util-applied direct PSNs и команды)
                new BigDecimal("120.0"),       // sum work_days
                new BigDecimal("1.5"),
                new BigDecimal("1.2"),
                new BigDecimal("1.0"),
                new BigDecimal("2.5"));

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertEquals("STR-1.CLS-1", row.getPath());
        assertEquals(1L, row.getParentId());
        assertBd("70000.00", row.getCost());
        assertBd("120.0", row.getWorkDays());
        assertBd("2.5", row.getTotalPositionCount());
        assertNull(row.getShare(), "share=null для CLS (ТЗ 3.4.3 атр.15)");
        assertNull(row.getRate());
    }

    @Test
    void emptyAggregate_writesRowWithZeros() {
        // Решение методолога #5: пустой агрегат → создаём строку с нулями
        // (чтобы фронт видел структуру), а не пропускаем
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L, 10L, "STR-1.CLS-1.TEM-empty"
        );
        var contribution = AggregateContribution.zero();

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        // Строка создаётся
        assertNotNull(row);
        assertEquals(100L, row.getEntityId());

        // Цифры — нули, но не null (этого хочет фронт)
        assertBd("0", row.getCost());
        assertBd("0", row.getWorkDays());
        assertBd("0", row.getProvidedPositionCount());
        assertBd("0", row.getExternalProvidedPositionCount());
        assertBd("0", row.getExternalProvidedPositionNoFixPriceCount());
        assertBd("0", row.getTotalPositionCount());

        // Постоянные поля — заполнены даже для пустого агрегата
        assertBd("8", row.getWorkHours());
        assertEquals(UTILIZATION_RATE, row.getUtilizationRate());
        assertEquals(CalcStatus.DONE, row.getStatus());
        assertNull(row.getRate());
        assertNull(row.getShare());
    }

    @Test
    void utilizationRate_takenFromArgument_notHardcoded() {
        // Проверка что utilization_rate действительно прокидывается,
        // а не зашит в Builder
        BigDecimal customRate = new BigDecimal("0.75");
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L, 10L, "STR-1.CLS-1.TEM-1");
        var contribution = AggregateContribution.zero();

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, customRate);

        assertEquals(customRate, row.getUtilizationRate());
    }

    @Test
    void rateAndShareAlwaysNull_regardlessOfContribution() {
        // Даже если в contribution случайно ненулевые значения — rate и share
        // для агрегатов всегда null
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L, 10L, "STR-1.CLS-1.TEM-1");
        var contribution = new AggregateContribution(
                new BigDecimal("999999"), new BigDecimal("100"),
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE);

        var row = builder.build(input, contribution, ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertNull(row.getRate(), "rate всегда null для агрегата");
        assertNull(row.getShare(), "share всегда null для агрегата");
    }

    @Test
    void errorMessageAlwaysNull_atBuildTime() {
        // Builder не знает об ошибках — это задача оркестратора через processException
        var input = new AggregateRowBuilder.AggregateRowInput(
                100L, 10L, "STR-1.CLS-1.TEM-1");
        var row = builder.build(input, AggregateContribution.zero(),
                ctx, CURRENT_USER_ID, UTILIZATION_RATE);

        assertNull(row.getErrorMessage());
    }

    @Test
    void input_requiredFieldsAreEnforced() {
        // Защита от случайного null entityId и path — fail-fast в record
        assertThrows(NullPointerException.class,
                () -> new AggregateRowBuilder.AggregateRowInput(null, 10L, "STR-1.CLS-1"),
                "entityId не может быть null");
        assertThrows(NullPointerException.class,
                () -> new AggregateRowBuilder.AggregateRowInput(100L, 10L, null),
                "path не может быть null");
    }

    @Test
    void input_parentEntityIdMayBeNull() {
        // root case — parentEntityId явно может быть null, это валидное использование
        var input = new AggregateRowBuilder.AggregateRowInput(100L, null, "STR-1");
        assertNull(input.parentEntityId());
    }

    private static void assertBd(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "ожидали %s, получили %s".formatted(expected, actual));
    }

    private static void assertBd(String expected, BigDecimal actual, String hint) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "%s: ожидали %s, получили %s".formatted(hint, expected, actual));
    }
}
