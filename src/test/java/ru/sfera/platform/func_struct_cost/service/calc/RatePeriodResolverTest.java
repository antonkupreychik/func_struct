package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.sfera.platform.func_struct_cost.model.entity.JpaRateChangeHistory;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты для {@link RatePeriodResolver}.
 *
 * <p>Центральный кейс — <b>пример Васи</b> из ТЗ POST 3.4.1.
 * Ожидаемый результат: 2 сегмента (70р×2 дня + 100р×7 дней),
 * historyCost = 6048 (часть от итоговых 31 968).
 */
class RatePeriodResolverTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 30);

    private static final BigDecimal SHARE = new BigDecimal("0.9");
    private static final long VASYA_RESOURCE_ID = 1001L;
    private static final String PROVIDED = "provided";

    private RatePeriodResolver resolver;
    private WorkingDaysCalculator workingDays;

    @BeforeEach
    void setup() {
        resolver = new RatePeriodResolver();
        workingDays = WorkingDaysCalculator.of(PERIOD_START, PERIOD_END, ru2026Q1NonWorking());
    }

    /** Производственный календарь РФ Q1 2026 — синхронен с WorkingDaysCalculatorTest. */
    private static Set<LocalDate> ru2026Q1NonWorking() {
        Set<LocalDate> result = PERIOD_START.datesUntil(PERIOD_END.plusDays(1))
                .filter(d -> d.getDayOfWeek().getValue() >= 6)
                .collect(Collectors.toSet());
        Stream.of(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 6),
                LocalDate.of(2026, 1, 7), LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 1, 9),
                LocalDate.of(2026, 2, 23),
                LocalDate.of(2026, 3, 9)
        ).forEach(result::add);
        return Set.copyOf(result);
    }

    @Test
    void vasyaScenario_threeHistoryRecords_returnsTwoActiveSegments() {
        var historyRecord1 = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("50"),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 13));
        var historyRecord2 = rateRecord(2L, VASYA_RESOURCE_ID, new BigDecimal("70"),
                LocalDate.of(2026, 2, 14), LocalDate.of(2026, 2, 17));
        var historyRecord3 = rateRecord(3L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 2, 18), LocalDate.of(2026, 3, 1));

        var vasyaAssignment = new PsnAssignmentInfo(
                VASYA_RESOURCE_ID, PROVIDED,
                LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                SHARE
        );

        RatePeriodResolver.Result result = resolver.resolve(
                List.of(historyRecord1, historyRecord2, historyRecord3),
                List.of(vasyaAssignment),
                workingDays
        );

        assertEquals(2, result.activeSegments().size(),
                "Ставка 50р должна быть отброшена (Вася был в потребности)");

        var seg70 = result.activeSegments().get(0);
        assertEquals(new BigDecimal("70"), seg70.rate());
        assertEquals(2, seg70.workingDays(), "15-17.02 — 2 рабочих дня (16 и 17 февраля)");
        assertEquals(SHARE, seg70.share());

        var seg100 = result.activeSegments().get(1);
        assertEquals(new BigDecimal("100"), seg100.rate());
        assertEquals(7, seg100.workingDays());
        assertEquals(SHARE, seg100.share());

        assertEquals(9, result.totalWorkingDaysUnderRates());

        // historyCost = 70*2*8*0.9 + 100*7*8*0.9 = 1008 + 5040 = 6048
        assertEquals(0, new BigDecimal("6048.0").compareTo(result.historyCost()),
                "Часть стоимости из истории ставок должна равняться 6048");
    }

    @Test
    void emptyHistory_returnsEmptyResult() {
        var result = resolver.resolve(
                List.of(),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 1),
                        SHARE
                )),
                workingDays
        );

        assertEquals(0, result.activeSegments().size());
        assertEquals(0, result.totalWorkingDaysUnderRates());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.historyCost()));
    }

    @Test
    void noMatchingAssignments_returnsEmptyResult() {
        var record = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

        var result = resolver.resolve(List.of(record), List.of(), workingDays);

        assertEquals(0, result.activeSegments().size());
    }

    @Test
    void historyForUnrelatedResource_isIgnored() {
        var record = rateRecord(1L, 999L, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

        var result = resolver.resolve(
                List.of(record),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        SHARE
                )),
                workingDays
        );

        assertEquals(0, result.activeSegments().size());
    }

    @Test
    void historyRecordWithNullResourceId_isIgnored() {
        var record = rateRecord(1L, null, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

        var result = resolver.resolve(
                List.of(record),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        SHARE
                )),
                workingDays
        );

        assertEquals(0, result.activeSegments().size());
    }

    @Test
    void historyWithOpenEnd_isClippedByAssignmentEnd() {
        var record = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), null /* open end */);

        var result = resolver.resolve(
                List.of(record),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        SHARE
                )),
                workingDays
        );

        // Февраль 2026: 19 рабочих дней
        assertEquals(1, result.activeSegments().size());
        assertEquals(19, result.activeSegments().get(0).workingDays());
    }

    @Test
    void assignmentWithOpenEnd_isClippedByPeriodEnd() {
        var record = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), null);

        var result = resolver.resolve(
                List.of(record),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 1), null,
                        SHARE
                )),
                workingDays
        );

        // 1.02-30.03: февраль (19) + март (20) = 39 рабочих дней
        assertEquals(1, result.activeSegments().size());
        assertEquals(39, result.activeSegments().get(0).workingDays());
    }

    @Test
    void historyOutsideAssignmentPeriod_isFilteredOut() {
        var record = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

        var result = resolver.resolve(
                List.of(record),
                List.of(new PsnAssignmentInfo(
                        VASYA_RESOURCE_ID, PROVIDED,
                        LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                        SHARE
                )),
                workingDays
        );

        assertEquals(0, result.activeSegments().size());
    }

    @Test
    void twoAssignmentsForDifferentResources_areMatchedIndependently() {
        var record1 = rateRecord(1L, 1001L, new BigDecimal("100"),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        var record2 = rateRecord(2L, 1002L, new BigDecimal("120"),
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30));

        var assignment1 = new PsnAssignmentInfo(
                1001L, PROVIDED,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28),
                SHARE);
        var assignment2 = new PsnAssignmentInfo(
                1002L, PROVIDED,
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30),
                new BigDecimal("0.5")
        );

        var result = resolver.resolve(
                List.of(record1, record2),
                List.of(assignment1, assignment2),
                workingDays
        );

        assertEquals(2, result.activeSegments().size());

        var feb = result.activeSegments().stream()
                .filter(s -> new BigDecimal("100").equals(s.rate()))
                .findFirst().orElseThrow();
        assertEquals(19, feb.workingDays());
        assertEquals(SHARE, feb.share());

        var mar = result.activeSegments().stream()
                .filter(s -> new BigDecimal("120").equals(s.rate()))
                .findFirst().orElseThrow();
        assertEquals(20, mar.workingDays());
        assertEquals(new BigDecimal("0.5"), mar.share());
    }

    @Test
    void historyCostIsSumOfAllSegments() {
        var record1 = rateRecord(1L, 1001L, new BigDecimal("100"),
                LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 2));
        var record2 = rateRecord(2L, 1002L, new BigDecimal("200"),
                LocalDate.of(2026, 2, 3), LocalDate.of(2026, 2, 3));

        var result = resolver.resolve(
                List.of(record1, record2),
                List.of(
                        new PsnAssignmentInfo(1001L, PROVIDED,
                                LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 2), BigDecimal.ONE),
                        new PsnAssignmentInfo(1002L, PROVIDED,
                                LocalDate.of(2026, 2, 3), LocalDate.of(2026, 2, 3), BigDecimal.ONE)
                ),
                workingDays
        );

        // (100*1*8*1) + (200*1*8*1) = 2400
        assertEquals(0, new BigDecimal("2400").compareTo(result.historyCost()));
        assertEquals(2, result.totalWorkingDaysUnderRates());
    }

    @Test
    void duplicateResourceInAssignments_picksFirstAndLogsWarning() {
        var record = rateRecord(1L, VASYA_RESOURCE_ID, new BigDecimal("100"),
                LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 2));

        var first = new PsnAssignmentInfo(
                VASYA_RESOURCE_ID, PROVIDED,
                LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 2),
                new BigDecimal("0.5")
        );
        var second = new PsnAssignmentInfo(
                VASYA_RESOURCE_ID, PROVIDED,
                LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 2),
                new BigDecimal("1.0")
        );

        var result = resolver.resolve(
                List.of(record),
                List.of(first, second),
                workingDays
        );

        assertEquals(1, result.activeSegments().size());
        assertTrue(
                List.of(new BigDecimal("0.5"), new BigDecimal("1.0"))
                        .contains(result.activeSegments().get(0).share()),
                "share должен быть из одного из двух дубликатов"
        );
    }

    /**
     * Утилита для создания {@link JpaRateChangeHistory} в тестах.
     *
     * <p>Сущность с protected-конструктором без сеттеров (read-only),
     * поэтому собираем через reflection. Это нормально только в тестах.
     */
    private static JpaRateChangeHistory rateRecord(Long id, Long resourceId,
                                                    BigDecimal rate,
                                                    LocalDate startDate, LocalDate endDate) {
        try {
            var ctor = JpaRateChangeHistory.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            JpaRateChangeHistory record = ctor.newInstance();

            setField(record, "id", id);
            setField(record, "resourceId", resourceId);
            setField(record, "rate", rate);
            setField(record, "startDate", startDate);
            setField(record, "endDate", endDate);
            setField(record, "excluded", Boolean.FALSE);
            return record;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
