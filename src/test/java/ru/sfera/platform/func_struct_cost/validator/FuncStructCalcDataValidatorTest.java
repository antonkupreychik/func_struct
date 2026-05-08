package ru.sfera.platform.func_struct_cost.validator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.MockedStatic;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyEntityType;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.readonly.entity.ReadOnlyRelationType;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Тесты pre-валидации (ТЗ 3.3) для {@link FuncStructCalcDataValidator}.
 *
 * <p>Покрывают: фильтрацию ПФС (positionType, статус, engagementFormat,
 * пересечение дат), проверки {@code plannedRate} и {@code resourceRate},
 * рекурсивный обход иерархии стрим → кластер → команда → ПФС, формат
 * сообщения об ошибке (вариант A — единое сообщение, объединённый
 * отсортированный список номеров ПФС).
 *
 * <p>Статус сущностей считывается через {@code CustomFieldsUtil.getStatusCode()},
 * которая мокается через {@link MockedStatic}.
 */
@ExtendWith(MockitoExtension.class)
class FuncStructCalcDataValidatorTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 1);
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 12, 31);

    @Mock
    private PublicEntityService entityService;

    @Mock
    private RelationPropertiesConverter relationPropertiesConverter;

    @Mock
    private EngagementFormatRegistry engagementFormats;

    @InjectMocks
    private FuncStructCalcDataValidator validator;

    private final AtomicLong idSequence = new AtomicLong(1);
    private final Map<ReadOnlyEntity, String> statusByEntity = new HashMap<>();
    private MockedStatic<CustomFieldsUtil> customFieldsUtilMock;

    @BeforeEach
    void setUpStatic() {
        customFieldsUtilMock = mockStatic(CustomFieldsUtil.class);
        customFieldsUtilMock
                .when(() -> CustomFieldsUtil.getStatusCode(any()))
                .thenAnswer(invocation -> {
                    ReadOnlyEntity entity = invocation.getArgument(0);
                    return statusByEntity.getOrDefault(entity, "");
                });
    }

    @AfterEach
    void tearDownStatic() {
        customFieldsUtilMock.close();
    }

    // ============================================================
    //  Happy paths
    // ============================================================

    @Test
    void emptyTree_noErrors() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        attachRelations(stream);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    @Test
    void allExternalPsnsHaveRates_noErrors() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-1",
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 11, 30),
                "provided", false, new BigDecimal("100"));
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 10, 31),
                "provided", "150");
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    // ============================================================
    //  plannedRate missing
    // ============================================================

    @Test
    void externalPsnMissingPlannedRate_addedToError() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-MISS",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "provided", false, null);
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        assertEquals("У позиций в системе отсутствует ставка позиции: PSN-MISS",
                result.get().errorMessage());
        assertEquals(List.of("PSN-MISS"), result.get().failedPositionNumbers());
    }

    @Test
    void multipleFailedPsnsAreSortedAndDeduplicated() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psnB = mockExternalPsn("PSN-2",
                PERIOD_START, PERIOD_END, "provided", false, null);
        ReadOnlyEntity psnA = mockExternalPsn("PSN-1",
                PERIOD_START, PERIOD_END, "provided", false, null);
        attachAssignments(psnA);
        attachAssignments(psnB);
        attachChildPsns(stream, psnB, psnA);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        // TreeSet → отсортированы и без дублей
        assertEquals("У позиций в системе отсутствует ставка позиции: PSN-1, PSN-2",
                result.get().errorMessage());
    }

    // ============================================================
    //  resourceRate missing / zero
    // ============================================================

    @Test
    void externalAssignmentMissingResourceRate_addedToError() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-3",
                PERIOD_START, PERIOD_END, "provided", false, new BigDecimal("100"));
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "provided", null);
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        assertEquals("У позиций в системе отсутствует ставка позиции: PSN-3",
                result.get().errorMessage());
    }

    @Test
    void externalAssignmentResourceRateZero_addedToError() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-4",
                PERIOD_START, PERIOD_END, "provided", false, new BigDecimal("100"));
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "provided", "0");
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
    }

    // ============================================================
    //  Filter exclusions (ТЗ 3.3 п.1.1-1.2)
    // ============================================================

    @Test
    void internalPsn_excluded() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = new PsnBuilder("PSN-INT")
                .withPositionType("internal")
                .withDates(PERIOD_START, PERIOD_END)
                .withStatus("provided", false)
                .withPlannedRate(null)
                .build();
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    @Test
    void draftPsnWithoutIsPlanned_excluded() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-DRAFT",
                PERIOD_START, PERIOD_END, "draft", false, null);
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        // draft без isPlanned=true — не попадает в выборку
        assertTrue(result.isEmpty());
    }

    @Test
    void draftPsnWithIsPlannedTrue_included() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-DRAFT-PLAN",
                PERIOD_START, PERIOD_END, "draft", true, null);
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        assertEquals(List.of("PSN-DRAFT-PLAN"), result.get().failedPositionNumbers());
    }

    @Test
    void archivedPsn_excluded() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-ARC",
                PERIOD_START, PERIOD_END, "archive", false, null);
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    @Test
    void psnDatesOutsidePeriod_excluded() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-OLD",
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31),
                "provided", false, null);
        attachAssignments(psn);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    @Test
    void psnWithSpecialEngagementFormat_excluded() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-VK",
                PERIOD_START, PERIOD_END, "provided", false, null);
        ReadOnlyRelation extRel = mockExternalAssignmentWithEngagement(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "provided", "150", "Вк");
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);
        // Реестр форматов вовлечения распознаёт "Вк" как special
        when(engagementFormats.isSpecial("Вк")).thenReturn(true);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        // engagementFormat=Вк → ПФС исключён из проверки
        assertTrue(result.isEmpty());
    }

    @Test
    void assignmentInArchive_skippedNotFailed() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-OK",
                PERIOD_START, PERIOD_END, "provided", false, new BigDecimal("100"));
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "archive", null);
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    @Test
    void assignmentDatesOutsidePeriod_skippedNotFailed() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-NOASSIGN",
                PERIOD_START, PERIOD_END, "provided", false, new BigDecimal("100"));
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30),
                "provided", null);
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isEmpty());
    }

    // ============================================================
    //  Combined errors — same PSN failing both checks → дедуп
    // ============================================================

    @Test
    void psnFailsBothChecks_appearsOnceInList() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity psn = mockExternalPsn("PSN-DUAL",
                PERIOD_START, PERIOD_END, "provided", false, null);
        ReadOnlyRelation extRel = mockExternalAssignment(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                "provided", null);
        attachAssignments(psn, extRel);
        attachChildPsns(stream, psn);
        emptyChildren(stream);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        assertEquals("У позиций в системе отсутствует ставка позиции: PSN-DUAL",
                result.get().errorMessage());
        assertEquals(1, result.get().failedPositionNumbers().size());
    }

    // ============================================================
    //  Recursion through hierarchy
    // ============================================================

    @Test
    void psnDeepInHierarchy_isFound() {
        ReadOnlyEntity stream = mockEntity("STR-1", "stream");
        ReadOnlyEntity cluster = mockEntity("CLS-1", "cluster");
        ReadOnlyEntity team = mockEntity("TEM-1", "team");
        ReadOnlyEntity psn = mockExternalPsn("PSN-DEEP",
                PERIOD_START, PERIOD_END, "provided", false, null);

        attachAssignments(psn);
        attachChildPsns(team, psn);
        attachRelations(cluster);
        attachRelations(stream);
        // stream → cluster → team
        lenient().doReturn(List.of(cluster)).when(entityService).findByParent(stream);
        lenient().doReturn(List.of(team)).when(entityService).findByParent(cluster);
        lenient().doReturn(List.of()).when(entityService).findByParent(team);

        var result = validator.validate(stream, PERIOD_START, PERIOD_END);

        assertTrue(result.isPresent());
        assertEquals(List.of("PSN-DEEP"), result.get().failedPositionNumbers());
    }

    // ============================================================
    //  Mock builders
    // ============================================================

    private ReadOnlyEntity mockEntity(String number, String typeCode) {
        ReadOnlyEntity entity = mock(ReadOnlyEntity.class);
        ReadOnlyEntityType type = mock(ReadOnlyEntityType.class);
        lenient().doReturn(typeCode).when(type).getCode();
        lenient().doReturn(type).when(entity).getType();
        lenient().doReturn(number).when(entity).getNumber();
        lenient().doReturn(idSequence.getAndIncrement()).when(entity).getId();
        return entity;
    }

    private ReadOnlyEntity mockExternalPsn(String number, LocalDate start, LocalDate end,
                                           String status, boolean isPlanned,
                                           Object plannedRate) {
        return new PsnBuilder(number)
                .withPositionType("external")
                .withDates(start, end)
                .withStatus(status, isPlanned)
                .withPlannedRate(plannedRate)
                .build();
    }

    private ReadOnlyRelation mockExternalAssignment(LocalDate start, LocalDate end,
                                                     String status, String resourceRate) {
        return mockExternalAssignmentWithEngagement(start, end, status, resourceRate, null);
    }

    private ReadOnlyRelation mockExternalAssignmentWithEngagement(LocalDate start, LocalDate end,
                                                                    String status, String resourceRate,
                                                                    String engagementFormat) {
        ReadOnlyRelation rel = mock(ReadOnlyRelation.class);
        ReadOnlyRelationType relType = mock(ReadOnlyRelationType.class);
        lenient().doReturn("external").when(relType).getCode();
        lenient().doReturn(relType).when(rel).getRelationType();

        String propertiesJson = "rel-props-" + idSequence.getAndIncrement();
        lenient().doReturn(propertiesJson).when(rel).getProperties();

        lenient().doReturn(start == null ? "" : start.toString())
                .when(relationPropertiesConverter).getRelationProperty(eq(propertiesJson), eq("startDate"));
        lenient().doReturn(end == null ? "" : end.toString())
                .when(relationPropertiesConverter).getRelationProperty(eq(propertiesJson), eq("endDate"));
        lenient().doReturn(resourceRate == null ? "" : resourceRate)
                .when(relationPropertiesConverter).getRelationProperty(eq(propertiesJson), eq("resourceRate"));
        lenient().doReturn(engagementFormat == null ? "" : engagementFormat)
                .when(relationPropertiesConverter).getRelationProperty(eq(propertiesJson), eq("engagementFormat"));

        ReadOnlyEntity assignmentEntity = mockEntity("ASN-" + idSequence.get(), "assignment");
        statusByEntity.put(assignmentEntity, status);
        lenient().doReturn(assignmentEntity).when(rel).getRelatedEntity();
        return rel;
    }

    private void attachAssignments(ReadOnlyEntity psn, ReadOnlyRelation... relations) {
        // Не assignment-связь — имитирует teamLeaderRole/teamRole-связи у ПФС.
        // Не должна повлиять на engagementFormat фильтр.
        List<ReadOnlyRelation> all = new ArrayList<>();
        all.add(mockNonAssignmentRelation());
        for (ReadOnlyRelation r : relations) {
            all.add(r);
        }
        lenient().doReturn(all).when(psn).getDirectRelations();
    }

    private ReadOnlyRelation mockNonAssignmentRelation() {
        ReadOnlyRelation rel = mock(ReadOnlyRelation.class);
        ReadOnlyRelationType relType = mock(ReadOnlyRelationType.class);
        lenient().doReturn("teamLeaderRole").when(relType).getCode();
        lenient().doReturn(relType).when(rel).getRelationType();
        return rel;
    }

    private void attachChildPsns(ReadOnlyEntity parent, ReadOnlyEntity... psns) {
        List<ReadOnlyRelation> rels = new ArrayList<>();
        for (ReadOnlyEntity psn : psns) {
            ReadOnlyRelation rel = mock(ReadOnlyRelation.class);
            ReadOnlyRelationType relType = mock(ReadOnlyRelationType.class);
            lenient().doReturn("teamRole").when(relType).getCode();
            lenient().doReturn(relType).when(rel).getRelationType();
            lenient().doReturn(psn).when(rel).getRelatedEntity();
            rels.add(rel);
        }
        lenient().doReturn(rels).when(parent).getDirectRelations();
    }

    private void attachRelations(ReadOnlyEntity entity, ReadOnlyRelation... relations) {
        lenient().doReturn(List.of(relations)).when(entity).getDirectRelations();
    }

    private void emptyChildren(ReadOnlyEntity entity) {
        lenient().doReturn(List.of()).when(entityService).findByParent(entity);
    }

    /**
     * Помощник для пошаговой настройки моков ПФС.
     */
    private final class PsnBuilder {
        private final ReadOnlyEntity psn;

        private PsnBuilder(String number) {
            psn = mockEntity(number, "funcPosition");
        }

        PsnBuilder withPositionType(String value) {
            lenient().doReturn(value).when(psn).getCustomFieldsValueByCode("positionType");
            return this;
        }

        PsnBuilder withDates(LocalDate start, LocalDate end) {
            lenient().doReturn(start).when(psn).getCustomFieldsValueByCode("startDate");
            lenient().doReturn(end).when(psn).getCustomFieldsValueByCode("endDate");
            return this;
        }

        PsnBuilder withStatus(String status, boolean isPlanned) {
            statusByEntity.put(psn, status);
            lenient().doReturn(isPlanned).when(psn).getCustomFieldsValueByCode("isPlanned");
            return this;
        }

        PsnBuilder withPlannedRate(Object plannedRate) {
            lenient().doReturn(plannedRate).when(psn).getCustomFieldsValueByCode("plannedRate");
            return this;
        }

        ReadOnlyEntity build() {
            return psn;
        }
    }
}
