package ru.sfera.platform.func_struct_cost.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.func_struct_cost.exception.ValidationException;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyEntityType;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FuncStructCalcValidatorTest {

    @Mock
    private PublicEntityService entityService;

    @Mock
    private CatalogService catalogService;

    @InjectMocks
    private FuncStructCalcValidator validator;

    @Test
    void shouldThrow_whenEntityNumberIsNull() {
        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest(null, 2025, null));

        assertEquals("Нет объекта для расчета", ex.getHeader());
        assertEquals("Не передан объект функциональной структуры, для которого производится расчет", ex.getMessage());
    }

    @Test
    void shouldThrow_whenEntityNumberIsBlank() {
        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("  ", 2025, null));

        assertEquals("Нет объекта для расчета", ex.getHeader());
    }

    @Test
    void shouldThrow_whenEntityNotFoundInStreamsClusterTeam() {
        var entity = mockReadOnlyEntity("funcPosition");
        doReturn(Optional.of(entity)).when(entityService).getEntityOptional(anyString());

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("ENTITY-1", 2025, null));

        assertEquals("Нет объекта для расчета", ex.getHeader());
        assertEquals("Объект функциональной структуры не найден среди стримов, кластеров и команд.", ex.getMessage());
    }

    @Test
    void shouldThrow_whenEntityDoesNotExist() {
        doReturn(Optional.empty()).when(entityService).getEntityOptional("ENTITY-999");

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("ENTITY-999", 2025, null));

        assertEquals("Нет объекта для расчета", ex.getHeader());
    }

    @Test
    void shouldThrow_whenBothYearAndSuperSprintAreNull() {
        mockValidEntity("ENTITY-1");

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("ENTITY-1", null, null));

        assertEquals("Не указан период расчета", ex.getHeader());
        assertEquals("Выберите суперспринт или год для проведения расчета", ex.getMessage());
    }

    @Test
    void shouldThrow_whenBothYearAndSuperSprintAreProvided() {
        mockValidEntity("ENTITY-1");

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest(
                        "ENTITY-1", 2025, "1-й квартал 2025 года - 01.01.25 - 31.03.25"));

        assertEquals("Не указан период расчета", ex.getHeader());
        assertEquals("Выберите суперспринт или год для проведения расчета", ex.getMessage());
    }

    @Test
    void shouldThrow_whenSuperSprintNotFoundInCatalog() {
        mockValidEntity("ENTITY-1");
        doReturn(new PageImpl<>(List.of()))
                .when(catalogService).getCatalogByType(
                        eq("superSprint"),
                        eq("name = '1-й квартал 2025 года - 01.01.25 - 31.03.25'"),
                        any(Pageable.class));

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest(
                        "ENTITY-1", null, "1-й квартал 2025 года - 01.01.25 - 31.03.25"));

        assertEquals("Не найдем суперспринт", ex.getHeader());
        assertEquals("В справочнике superSprint не найден этот суперспринт", ex.getMessage());
    }

    @Test
    void shouldPass_whenSuperSprintFoundInCatalog() {
        mockValidEntity("ENTITY-1");
        lenient().doReturn(new PageImpl<>(List.of(mockCatalogEntityWithName("1-й квартал 2025 года - 01.01.25 - 31.03.25"))))
                .when(catalogService).getCatalogByType(
                        eq("superSprint"),
                        eq("name = '1-й квартал 2025 года - 01.01.25 - 31.03.25'"),
                        any(Pageable.class));

        assertDoesNotThrow(() -> validator.validateCalculationRequest(
                "ENTITY-1", null, "1-й квартал 2025 года - 01.01.25 - 31.03.25"));
    }

    @Test
    void shouldThrow_whenYearNotFoundInCatalog() {
        mockValidEntity("ENTITY-1");
        doReturn(Map.of(
                "CATALOG-1", mockCatalogEntityWithName("2024"),
                "CATALOG-2", mockCatalogEntityWithName("2026")
        )).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("ENTITY-1", 2025, null));

        assertEquals("Не найден год", ex.getHeader());
        assertEquals("В справочнике year не найден этот год", ex.getMessage());
    }

    @Test
    void shouldThrow_whenYearCatalogIsEmpty() {
        mockValidEntity("ENTITY-1");
        doReturn(Map.of()).when(catalogService).getCatalogByType("year");

        var ex = assertThrows(ValidationException.class,
                () -> validator.validateCalculationRequest("ENTITY-1", 2025, null));

        assertEquals("Не найден год", ex.getHeader());
    }

    @Test
    void shouldPass_whenYearFoundInCatalog() {
        mockValidEntity("ENTITY-1");
        lenient().doReturn(Map.of(
                "CATALOG-1", mockCatalogEntityWithName("2024"),
                "CATALOG-2", mockCatalogEntityWithName("2025"),
                "CATALOG-3", mockCatalogEntityWithName("2026")
        )).when(catalogService).getCatalogByType("year");

        assertDoesNotThrow(() -> validator.validateCalculationRequest("ENTITY-1", 2025, null));
    }

    private void mockValidEntity(String number) {
        var entity = mockReadOnlyEntity("stream");
        doReturn(Optional.of(entity)).when(entityService).getEntityOptional(number);
    }

    private ReadOnlyEntity mockReadOnlyEntity(String typeCode) {
        var type = mock(ReadOnlyEntityType.class);
        doReturn(typeCode).when(type).getCode();
        var entity = mock(ReadOnlyEntity.class);
        doReturn(type).when(entity).getType();
        return entity;
    }

    private Entity mockCatalogEntityWithName(String name) {
        var entity = mock(Entity.class);
        lenient().doReturn(name).when(entity).getName();
        return entity;
    }
}