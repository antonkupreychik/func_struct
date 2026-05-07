package ru.sfera.platform.func_struct_cost.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.repositories.entity.EntityRepository;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Юнит-тесты для {@link PluginFuncStructureCalcService#getPeriodDates(Integer, String, boolean)}.
 *
 * <p>Покрывают все ветки логики из ТЗ POST 3.2:
 * <ul>
 *     <li>SuperSprint + includeTechSprint=true с обоими тех. датами → min/max</li>
 *     <li>SuperSprint + includeTechSprint=true с одной тех. датой пустой → fallback на sprint dates</li>
 *     <li>SuperSprint + includeTechSprint=false → sprint dates</li>
 *     <li>Year + includeTechSprint=true → first..lastEnd</li>
 *     <li>Year + includeTechSprint=false → firstEnd+1..lastStart-1</li>
 *     <li>Year + пустые тех. даты → IllegalArgumentException</li>
 *     <li>Year не найден в справочнике → IllegalArgumentException</li>
 *     <li>Не передан ни year, ни superSprint → IllegalArgumentException</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class PluginFuncStructureCalcServicePeriodDatesTest {

    @Mock
    private EntityRepository entityRepository;

    @Mock
    private CatalogService catalogService;

    @InjectMocks
    private PluginFuncStructureCalcService service;

    // ============================================================
    //  SuperSprint scenarios
    // ============================================================

    @Test
    void superSprint_includeTechTrue_bothTechDatesFilled_picksMinMax() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 8),    // sprintStart
                LocalDate.of(2026, 3, 31),   // sprintEnd
                "2026-01-01",                // techStart (раньше sprintStart)
                "2026-04-07"                 // techEnd (позже sprintEnd)
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        var dates = service.getPeriodDates(null, "CATALOG-1", true);

        assertEquals(LocalDate.of(2026, 1, 1), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 4, 7), dates.periodEndDate());
    }

    @Test
    void superSprint_includeTechTrue_sprintDatesAlreadyWiderThanTech_keepsSprintDates() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 4, 30),
                "2026-01-08",   // tech inside sprint
                "2026-04-07"
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        var dates = service.getPeriodDates(null, "CATALOG-1", true);

        assertEquals(LocalDate.of(2026, 1, 1), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 4, 30), dates.periodEndDate());
    }

    @Test
    void superSprint_includeTechTrue_techStartMissing_fallbackToSprintDates() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 3, 31),
                null,                 // techStart отсутствует
                "2026-04-07"
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        var dates = service.getPeriodDates(null, "CATALOG-1", true);

        assertEquals(LocalDate.of(2026, 1, 8), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 3, 31), dates.periodEndDate());
    }

    @Test
    void superSprint_includeTechTrue_techEndIsBlank_fallbackToSprintDates() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 3, 31),
                "2026-01-01",
                "   "                 // пустая строка
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        var dates = service.getPeriodDates(null, "CATALOG-1", true);

        assertEquals(LocalDate.of(2026, 1, 8), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 3, 31), dates.periodEndDate());
    }

    @Test
    void superSprint_includeTechFalse_returnsSprintDates() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 3, 31),
                "2026-01-01",         // тех. даты заполнены, но не должны учитываться
                "2026-04-07"
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        var dates = service.getPeriodDates(null, "CATALOG-1", false);

        assertEquals(LocalDate.of(2026, 1, 8), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 3, 31), dates.periodEndDate());
    }

    @Test
    void superSprint_notFound_throws() {
        doReturn(Optional.empty()).when(entityRepository).findByNumber("CATALOG-MISSING");

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(null, "CATALOG-MISSING", true));

        assertTrue(ex.getMessage().contains("CATALOG-MISSING"));
    }

    // ============================================================
    //  Year scenarios
    // ============================================================

    @Test
    void year_includeTechTrue_returnsFirstStartToLastEnd() {
        Entity yearEntity = mockYear(
                LocalDate.of(2025, 12, 26),   // firstStart
                LocalDate.of(2025, 12, 31),   // firstEnd
                LocalDate.of(2026, 12, 25),   // lastStart
                LocalDate.of(2026, 12, 31)    // lastEnd
        );
        doReturn(Map.of("CATALOG-Y", yearEntity)).when(catalogService).getCatalogByType("year");

        var dates = service.getPeriodDates(2026, null, true);

        assertEquals(LocalDate.of(2025, 12, 26), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 12, 31), dates.periodEndDate());
    }

    @Test
    void year_includeTechFalse_returnsFirstEndPlus1ToLastStartMinus1() {
        Entity yearEntity = mockYear(
                LocalDate.of(2025, 12, 26),
                LocalDate.of(2025, 12, 31),
                LocalDate.of(2026, 12, 25),
                LocalDate.of(2026, 12, 31)
        );
        doReturn(Map.of("CATALOG-Y", yearEntity)).when(catalogService).getCatalogByType("year");

        var dates = service.getPeriodDates(2026, null, false);

        assertEquals(LocalDate.of(2026, 1, 1), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 12, 24), dates.periodEndDate());
    }

    @Test
    void year_notFoundInCatalog_throws() {
        Entity otherYear = mockYear(
                LocalDate.of(2024, 12, 26),
                LocalDate.of(2024, 12, 31),
                LocalDate.of(2025, 12, 25),
                LocalDate.of(2025, 12, 31)
        );
        doReturn("2025").when(otherYear).getName();
        doReturn(Map.of("CATALOG-OTHER", otherYear)).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(2026, null, true));

        assertTrue(ex.getMessage().contains("2026"));
    }

    @Test
    void year_emptyCatalog_throws() {
        doReturn(Map.of()).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(2026, null, true));

        assertTrue(ex.getMessage().contains("2026"));
    }

    @Test
    void year_includeTechTrue_firstStartMissing_throws() {
        Entity yearEntity = mockYear(
                null,                          // firstStart пуст
                LocalDate.of(2025, 12, 31),
                LocalDate.of(2026, 12, 25),
                LocalDate.of(2026, 12, 31)
        );
        doReturn(Map.of("CATALOG-Y", yearEntity)).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(2026, null, true));

        assertTrue(ex.getMessage().contains("firstTechSprintStartDate"));
    }

    @Test
    void year_includeTechFalse_firstEndMissing_throws() {
        Entity yearEntity = mockYear(
                LocalDate.of(2025, 12, 26),
                null,                          // firstEnd пуст
                LocalDate.of(2026, 12, 25),
                LocalDate.of(2026, 12, 31)
        );
        doReturn(Map.of("CATALOG-Y", yearEntity)).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(2026, null, false));

        assertTrue(ex.getMessage().contains("firstTechSprintEndDate"));
    }

    // ============================================================
    //  Edge cases
    // ============================================================

    @Test
    void neitherYearNorSuperSprint_throws() {
        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.getPeriodDates(null, null, false));

        assertTrue(ex.getMessage().contains("year или superSprintNumber"));
    }

    @Test
    void deprecatedOverload_delegatesWithIncludeTechFalse() {
        Entity sprint = mockSuperSprint(
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 3, 31),
                "2026-01-01",
                "2026-04-07"
        );
        doReturn(Optional.of(sprint)).when(entityRepository).findByNumber("CATALOG-1");

        @SuppressWarnings("deprecation")
        var dates = service.getPeriodDates(null, "CATALOG-1");

        // Должно вернуть sprint dates (без расширения тех. спринтами)
        assertEquals(LocalDate.of(2026, 1, 8), dates.periodStartDate());
        assertEquals(LocalDate.of(2026, 3, 31), dates.periodEndDate());
    }

    // ============================================================
    //  Helpers
    // ============================================================

    private Entity mockSuperSprint(LocalDate sprintStart, LocalDate sprintEnd,
                                   String techSprintStart, String techSprintEnd) {
        Entity sprint = mock(Entity.class);
        lenient().doReturn(sprintStart).when(sprint).getCustomFieldsValueByCode("superSprintStartDate");
        lenient().doReturn(sprintEnd).when(sprint).getCustomFieldsValueByCode("superSprintEndDate");
        lenient().doReturn(techSprintStart).when(sprint).getCustomFieldsValueByCode("techSprintStartDate");
        lenient().doReturn(techSprintEnd).when(sprint).getCustomFieldsValueByCode("techSprintEndDate");
        lenient().doReturn("CATALOG-1").when(sprint).getNumber();
        return sprint;
    }

    private Entity mockYear(LocalDate firstStart, LocalDate firstEnd,
                            LocalDate lastStart, LocalDate lastEnd) {
        Entity year = mock(Entity.class);
        lenient().doReturn("2026").when(year).getName();
        lenient().doReturn(firstStart).when(year).getCustomFieldsValueByCode("firstTechSprintStartDate");
        lenient().doReturn(firstEnd).when(year).getCustomFieldsValueByCode("firstTechSprintEndDate");
        lenient().doReturn(lastStart).when(year).getCustomFieldsValueByCode("lastTechSprintStartDate");
        lenient().doReturn(lastEnd).when(year).getCustomFieldsValueByCode("lastTechSprintEndDate");
        return year;
    }
}
