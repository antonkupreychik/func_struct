package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.func_struct_cost.validator.ValidationError;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

/**
 * Тесты для {@link ErrorReportRowBuilder}.
 *
 * <p>Покрывают оба варианта ошибок (PsnError и AssignmentError),
 * локализацию через все три источника
 * ({@code EntityStatus}, {@code EngagementFormatRegistry}, {@code ErrorReportFormatters}),
 * частичную цепочку родителей и обработку null-полей.
 *
 * <p>Статусы читаются через {@code CustomFieldsUtil.getStatusCode()},
 * который мокается через {@link MockedStatic} — паттерн из существующего
 * валидатор-теста.
 */
@ExtendWith(MockitoExtension.class)
class ErrorReportRowBuilderTest {

    @Mock
    private EngagementFormatRegistry engagementFormats;

    @Mock
    private RelationPropertiesConverter relationPropertiesConverter;

    @InjectMocks
    private ErrorReportRowBuilder builder;

    private final Map<ReadOnlyEntity, String> statusByEntity = new HashMap<>();
    private MockedStatic<CustomFieldsUtil> customFieldsUtilMock;

    private ReadOnlyEntity stream;
    private ReadOnlyEntity cluster;
    private ReadOnlyEntity team;
    private ReadOnlyEntity psn;

    @BeforeEach
    void setUp() {
        customFieldsUtilMock = mockStatic(CustomFieldsUtil.class);
        customFieldsUtilMock
                .when(() -> CustomFieldsUtil.getStatusCode(any()))
                .thenAnswer(inv -> statusByEntity.getOrDefault(inv.getArgument(0), ""));

        stream = mockEntity("STR-1", "Стрим Платежей", Map.of());
        cluster = mockEntity("CLS-2", "Кластер Карт", Map.of());
        team = mockEntity("TEM-3", "Команда Эмиссии", Map.of());
        psn = mockEntity("PSN-4", "Лидер стрима", Map.of(
                "isPlanned", Boolean.FALSE,
                "fixPrice", Boolean.TRUE,
                "plannedRate", new BigDecimal("150.00"),
                "startDate", "2026-01-01",
                "endDate", "2026-12-31",
                "positionType", "external",
                "engagementFormat", "FORMAT-A"
        ));
        statusByEntity.put(psn, "provided");
        lenient().when(engagementFormats.getName("FORMAT-A")).thenReturn("А");
    }

    @AfterEach
    void tearDown() {
        customFieldsUtilMock.close();
    }

    @Test
    void psnError_fillsAllPsnColumns_assignmentColumnsNull() {
        var error = new ValidationError.PsnError(psn);
        var ctx = new ErrorRowContext(stream, cluster, team, psn);

        var row = builder.build(error, ctx);

        // Объект ФС
        assertEquals("STR-1", row.streamNumber());
        assertEquals("Стрим Платежей", row.streamName());
        assertEquals("CLS-2", row.clusterNumber());
        assertEquals("Кластер Карт", row.clusterName());
        assertEquals("TEM-3", row.teamNumber());
        assertEquals("Команда Эмиссии", row.teamName());

        // Позиция ФС
        assertEquals("PSN-4", row.psnNumber());
        assertEquals("Лидер стрима", row.psnName());
        assertEquals("Обеспечена", row.psnStatus(), "EntityStatus локализация");
        assertEquals("Нет", row.isPlanned());
        assertEquals("Да", row.fixPrice());
        assertEquals(0, new BigDecimal("150.00").compareTo(row.plannedRate()));
        assertEquals(LocalDate.of(2026, 1, 1), row.psnStartDate());
        assertEquals(LocalDate.of(2026, 12, 31), row.psnEndDate());
        assertEquals("Внешний", row.positionType());
        assertEquals("А", row.engagementFormat());

        // Назначение - null для PsnError
        assertNull(row.employeeNumber());
        assertNull(row.employeeFullName());
        assertNull(row.employeeExternalNumber());
        assertNull(row.assignmentDates());
        assertNull(row.assignmentStatus());
        assertNull(row.assignmentResourceRate());
        assertNull(row.assignmentId());

        // Ошибка
        assertEquals("Не указана плановая ставка позиции", row.errorMessage());
    }

    @Test
    void assignmentError_fillsEmployeeAndAssignmentColumns() {
        ReadOnlyEntity employee = mockEntity("EMP-2", "Иванов И.И.", Map.of(
                "externalNumber", "4096339"
        ));
        statusByEntity.put(employee, "closed");

        // ReadOnlyRelation.getProperties() возвращает String (обычно сериализованный JSON);
        // resolver (RelationPropertiesConverter) парсит его. Содержимое строки в тесте
        // не важно — Mockito матчит мок по equals.
        String props = "stub-properties";
        ReadOnlyRelation assignment = mock(ReadOnlyRelation.class);
        lenient().when(assignment.getId()).thenReturn(1234L);
        lenient().when(assignment.getProperties()).thenReturn(props);

        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("startDate")))
                .thenReturn("2026-01-15");
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("endDate")))
                .thenReturn("2026-03-30");
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("resourceRate")))
                .thenReturn("100");

        var error = new ValidationError.AssignmentError(psn, employee, assignment);
        var ctx = new ErrorRowContext(stream, cluster, team, psn);

        var row = builder.build(error, ctx);

        assertEquals("EMP-2", row.employeeNumber());
        assertEquals("Иванов И.И.", row.employeeFullName());
        assertEquals("4096339", row.employeeExternalNumber());
        assertEquals("15.01.2026 - 30.03.2026", row.assignmentDates());
        assertEquals("Закрыто", row.assignmentStatus(), "статус назначения локализован");
        assertEquals(0, new BigDecimal("100").compareTo(row.assignmentResourceRate()));
        assertEquals(1234L, row.assignmentId());
        assertEquals("Не указана ставка в назначении", row.errorMessage());
    }

    @Test
    void assignmentError_openEnded_marker() {
        ReadOnlyEntity employee = mockEntity("EMP-5", "Петров П.П.", Map.of());
        statusByEntity.put(employee, "provided");

        String props = "stub-properties-open-ended";
        ReadOnlyRelation assignment = mock(ReadOnlyRelation.class);
        lenient().when(assignment.getProperties()).thenReturn(props);

        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("startDate")))
                .thenReturn("2026-01-15");
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("endDate")))
                .thenReturn(null);
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(props), eq("resourceRate")))
                .thenReturn(null);

        var error = new ValidationError.AssignmentError(psn, employee, assignment);
        var row = builder.build(error, new ErrorRowContext(stream, cluster, team, psn));

        assertEquals("15.01.2026 - по сей день", row.assignmentDates());
        assertNull(row.assignmentResourceRate(), "пустой resourceRate → null");
    }

    @Test
    void partialChain_clusterAndTeamAreNull_stillBuilds() {
        // ПФС напрямую на стриме (без обёртки CLS/TEM)
        var error = new ValidationError.PsnError(psn);
        var ctx = new ErrorRowContext(stream, null, null, psn);

        var row = builder.build(error, ctx);

        assertEquals("STR-1", row.streamNumber());
        assertNull(row.clusterNumber());
        assertNull(row.clusterName());
        assertNull(row.teamNumber());
        assertNull(row.teamName());
        assertEquals("PSN-4", row.psnNumber(), "сама ПФС не теряется");
    }

    @Test
    void unknownStatus_returnsEmptyString_notNull() {
        var weirdPsn = mockEntity("PSN-X", "Странная", Map.of("positionType", "external"));
        statusByEntity.put(weirdPsn, "what-is-this");

        var error = new ValidationError.PsnError(weirdPsn);
        var row = builder.build(error, new ErrorRowContext(stream, null, null, weirdPsn));

        assertEquals("", row.psnStatus());
    }

    // ─── helpers ─────────────────────────────────────────────────────────

    private ReadOnlyEntity mockEntity(String number, String name, Map<String, Object> fields) {
        ReadOnlyEntity e = mock(ReadOnlyEntity.class);
        lenient().when(e.getNumber()).thenReturn(number);
        lenient().when(e.getName()).thenReturn(name);
        fields.forEach((code, value) ->
                lenient().when(e.getCustomFieldsValueByCode(code)).thenReturn(value));
        return e;
    }
}
