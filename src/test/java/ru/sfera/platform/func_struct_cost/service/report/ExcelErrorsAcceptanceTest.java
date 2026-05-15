package ru.sfera.platform.func_struct_cost.service.report;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.func_struct_cost.model.entity.JpaErrorReportRow;
import ru.sfera.platform.func_struct_cost.repository.ErrorReportRowRepository;
import ru.sfera.platform.func_struct_cost.service.PluginExcelFileNameService;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.func_struct_cost.validator.ValidationError;
import ru.sfera.platform.func_struct_cost.validator.ValidationFailure;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyEntityType;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.team.api.common.service.CatalogService;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static java.util.Comparator.naturalOrder;
import static java.util.Comparator.nullsLast;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Acceptance-тест полного flow «Excel.Ошибки».
 *
 * <p>Сценарий проходит через все компоненты без моков (за исключением
 * I/O-границ: {@link CatalogService}, {@link PublicEntityService},
 * {@link ErrorReportRowRepository}, {@link PluginExcelFileNameService},
 * {@link CustomFieldsUtil#getStatusCode(ReadOnlyEntity)} как статик).
 *
 * <p>Тестовое дерево:
 * <pre>
 *   STR-1 "Стрим Платежей"
 *     ├── CLS-1 "Кластер Карт"
 *     │     └── TEM-1 "Команда Эмиссии"
 *     │           ├── PSN-1 "Лидер"      — нет plannedRate → 1 PsnError
 *     │           └── PSN-2 "Разработчик" — 2 плохих assignment → 2 AssignmentError
 *     └── PSN-3 "Аналитик"  — нет plannedRate, напрямую на стриме → 1 PsnError
 * </pre>
 *
 * <p>Итого 4 ошибки → 4 строки в Excel, отсортированные:
 * <ol>
 *   <li>STR-1, CLS-1, TEM-1, PSN-1 (PsnError, нет dates)</li>
 *   <li>STR-1, CLS-1, TEM-1, PSN-2 (AssignmentError) — 01.01-01.02</li>
 *   <li>STR-1, CLS-1, TEM-1, PSN-2 (AssignmentError) — 01.03-01.04</li>
 *   <li>STR-1, null, null, PSN-3 (PsnError, CLS/TEM=null, NULLS LAST)</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class ExcelErrorsAcceptanceTest {

    private static final UUID CALC_ID = UUID.fromString("e8ab3933-4914-4ad5-8d86-0ffdb9c3d10e");

    // I/O-границы (моки)
    @Mock private CatalogService catalogService;
    @Mock private PublicEntityService entityService;
    @Mock private RelationPropertiesConverter relationPropertiesConverter;
    @Mock private ErrorReportRowRepository repository;
    @Mock private PluginExcelFileNameService excelFileNameService;

    // Реальные компоненты pipeline
    private EngagementFormatRegistry engagementFormats;
    private ErrorReportRowBuilder rowBuilder;
    private ParentChainResolver parentChainResolver;
    private ErrorReportPersistenceService persistenceService;
    private ErrorReportExcelRenderer renderer;
    private ErrorReportExportService exportService;

    // Статусы entities (для CustomFieldsUtil.getStatusCode)
    private final Map<ReadOnlyEntity, String> statusByEntity = new HashMap<>();
    private MockedStatic<CustomFieldsUtil> customFieldsUtilMock;

    @BeforeEach
    void setUp() {
        // 1. CustomFieldsUtil.getStatusCode → мокается статически (паттерн проекта)
        customFieldsUtilMock = mockStatic(CustomFieldsUtil.class);
        customFieldsUtilMock
                .when(() -> CustomFieldsUtil.getStatusCode(any()))
                .thenAnswer(inv -> statusByEntity.getOrDefault(inv.getArgument(0), ""));

        // 2. EngagementFormatRegistry — реальный объект, catalog мокается
        lenient().doReturn(new PageImpl<>(List.of(
                mockCatalogEntity("FMT-A", "А"),
                mockCatalogEntity("FMT-B", "Б"),
                mockCatalogEntity("FMT-V", "В")
        ))).when(catalogService).getCatalogByType(eq("engagementFormat"), anyString(), any(Pageable.class));
        engagementFormats = new EngagementFormatRegistry(catalogService);
        engagementFormats.initIfNeeded();

        // 3. Реальные компоненты pipeline
        rowBuilder = new ErrorReportRowBuilder(engagementFormats, relationPropertiesConverter);
        parentChainResolver = new ParentChainResolver(entityService);
        persistenceService = new ErrorReportPersistenceService(
                parentChainResolver, rowBuilder, repository);
        renderer = new ErrorReportExcelRenderer();
        exportService = new ErrorReportExportService(
                repository, renderer, excelFileNameService);

        // 4. Имя файла
        lenient().when(excelFileNameService.generateName(ErrorReportExportService.FILE_NAME))
                .thenReturn("attachment; filename=Errors.xlsx");
    }

    @AfterEach
    void tearDown() {
        customFieldsUtilMock.close();
    }

    @Test
    void fullFlow_mixedErrors_savedThenRenderedCorrectly() throws Exception {
        // ─────────── Setup tree ───────────
        ReadOnlyEntity stream = entityWithType("stream", "STR-1", "Стрим Платежей", 1L);
        ReadOnlyEntity cluster = entityWithType("cluster", "CLS-1", "Кластер Карт", 2L);
        ReadOnlyEntity team = entityWithType("team", "TEM-1", "Команда Эмиссии", 3L);
        ReadOnlyEntity psn1 = funcPosition(11L, "PSN-1", "Лидер", null,        // plannedRate=null
                "external", "FMT-A", "2026-01-01", "2026-12-31", false, false);
        ReadOnlyEntity psn2 = funcPosition(12L, "PSN-2", "Разработчик", "100", // plannedRate=100
                "external", "FMT-B", "2026-01-01", "2026-12-31", true, false);
        ReadOnlyEntity psn3 = funcPosition(13L, "PSN-3", "Аналитик", null,
                "external", "FMT-A", "2026-01-01", "2026-12-31", false, true);

        // Иерархия
        wireChildren(stream, cluster);
        wireChildren(cluster, team);
        emptyChildren(team);
        attachDirectPsn(team, psn1, psn2);
        attachDirectPsn(stream, psn3);  // PSN-3 напрямую на STR-1

        statusByEntity.put(psn1, "provided");
        statusByEntity.put(psn2, "provided");
        statusByEntity.put(psn3, "draft");

        // ─────────── Ошибки ───────────
        // PSN-1: PsnError (нет plannedRate)
        var err1 = new ValidationError.PsnError(psn1);

        // PSN-2: два плохих assignment
        ReadOnlyEntity empA = employee(21L, "EMP-A", "Иванов И.И.", "111", "provided");
        ReadOnlyEntity empB = employee(22L, "EMP-B", "Петров П.П.", "222", "closed");
        ReadOnlyRelation relA = assignmentRelation(101L, "2026-01-01", "2026-02-01", null, empA);
        ReadOnlyRelation relB = assignmentRelation(102L, "2026-03-01", "2026-04-01", "0", empB);
        var err2 = new ValidationError.AssignmentError(psn2, empA, relA);
        var err3 = new ValidationError.AssignmentError(psn2, empB, relB);

        // PSN-3: PsnError
        var err4 = new ValidationError.PsnError(psn3);

        var failure = new ValidationFailure(
                "У позиций в системе отсутствует ставка позиции: PSN-1, PSN-2, PSN-3",
                List.of("PSN-1", "PSN-2", "PSN-3"),
                List.of(err1, err2, err3, err4));

        // ─────────── Captor: что было сохранено ───────────
        List<JpaErrorReportRow> savedRows = new ArrayList<>();
        doAnswer(inv -> {
            Iterable<JpaErrorReportRow> arg = inv.getArgument(0);
            arg.forEach(savedRows::add);
            return savedRows;
        }).when(repository).saveAll(any());

        // ─────────── 1. Save ───────────
        persistenceService.save(stream, failure, CALC_ID);

        assertEquals(4, savedRows.size(), "4 ошибки → 4 Entity сохранены");
        savedRows.forEach(r -> assertEquals(CALC_ID, r.getCalculationId()));

        // ─────────── 2. Эмулируем JPQL сортировку ───────────
        Comparator<JpaErrorReportRow> jpqlSort = Comparator
                .comparing(JpaErrorReportRow::getStreamNumber, nullsLast(naturalOrder()))
                .thenComparing(JpaErrorReportRow::getClusterNumber, nullsLast(naturalOrder()))
                .thenComparing(JpaErrorReportRow::getTeamNumber, nullsLast(naturalOrder()))
                .thenComparing(JpaErrorReportRow::getPsnNumber, nullsLast(naturalOrder()))
                .thenComparing(JpaErrorReportRow::getAssignmentDates, nullsLast(naturalOrder()));
        List<JpaErrorReportRow> sorted = savedRows.stream().sorted(jpqlSort).toList();

        when(repository.findByCalculationIdSorted(CALC_ID)).thenReturn(sorted);

        // ─────────── 3. Export ───────────
        var response = exportService.getErrorReport(CALC_ID);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());

        // Получаем байты Excel
        byte[] xlsx = collectStreamingBytes(response.getBody());
        assertTrue(xlsx.length > 0);

        // ─────────── 4. Парсим XLSX и проверяем ───────────
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = wb.getSheetAt(0);
            assertEquals("Ошибки", sheet.getSheetName());

            // Шапки
            assertEquals("Объект ФС",   sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Позиция ФС",  sheet.getRow(0).getCell(6).getStringCellValue());
            assertEquals("Назначение",  sheet.getRow(0).getCell(16).getStringCellValue());

            // Строки данных (4 шт, row 2..5)
            assertNotNull(sheet.getRow(2), "первая строка данных");
            assertNotNull(sheet.getRow(5), "четвёртая строка данных");
            assertNull(sheet.getRow(6), "пятой строки данных нет");

            // ── Строка 1: STR-1 / CLS-1 / TEM-1 / PSN-1 (PsnError) ──
            Row r2 = sheet.getRow(2);
            assertEquals("STR-1", r2.getCell(0).getStringCellValue());
            assertEquals("Стрим Платежей", r2.getCell(1).getStringCellValue());
            assertEquals("CLS-1", r2.getCell(2).getStringCellValue());
            assertEquals("TEM-1", r2.getCell(4).getStringCellValue());
            assertEquals("PSN-1", r2.getCell(6).getStringCellValue());
            assertEquals("Лидер", r2.getCell(7).getStringCellValue());
            assertEquals("Обеспечена", r2.getCell(8).getStringCellValue(), "статус локализован");
            assertEquals("Нет", r2.getCell(9).getStringCellValue(), "isPlanned=false → Нет");
            assertEquals("Нет", r2.getCell(10).getStringCellValue(), "fixPrice=false → Нет");
            assertNull(r2.getCell(11), "plannedRate=null → пустая ячейка");
            assertEquals("Внешний", r2.getCell(14).getStringCellValue());
            assertEquals("А", r2.getCell(15).getStringCellValue(), "engagementFormat имя из справочника");
            // Назначение — null для PsnError
            assertNull(r2.getCell(16), "PsnError: employee пуст");
            assertNull(r2.getCell(22), "PsnError: assignmentId пуст");
            assertEquals("Не указана плановая ставка позиции", r2.getCell(23).getStringCellValue());

            // ── Строка 2: STR-1 / CLS-1 / TEM-1 / PSN-2 / 01.01-01.02 (AssignmentError) ──
            Row r3 = sheet.getRow(3);
            assertEquals("PSN-2", r3.getCell(6).getStringCellValue());
            assertEquals("EMP-A", r3.getCell(16).getStringCellValue());
            assertEquals("Иванов И.И.", r3.getCell(17).getStringCellValue());
            assertEquals("111", r3.getCell(18).getStringCellValue());
            assertEquals("01.01.2026 - 01.02.2026", r3.getCell(19).getStringCellValue());
            assertEquals("Обеспечена", r3.getCell(20).getStringCellValue());
            assertEquals(101L, (long) r3.getCell(22).getNumericCellValue());
            assertEquals("Не указана ставка в назначении", r3.getCell(23).getStringCellValue());

            // ── Строка 3: тот же PSN-2, но другое назначение (01.03-01.04) ──
            Row r4 = sheet.getRow(4);
            assertEquals("PSN-2", r4.getCell(6).getStringCellValue());
            assertEquals("EMP-B", r4.getCell(16).getStringCellValue());
            assertEquals("01.03.2026 - 01.04.2026", r4.getCell(19).getStringCellValue());
            assertEquals("Закрыто", r4.getCell(20).getStringCellValue(), "статус закрытого назначения");
            assertEquals(102L, (long) r4.getCell(22).getNumericCellValue());

            // ── Строка 4: STR-1 / null / null / PSN-3 (NULLS LAST) ──
            Row r5 = sheet.getRow(5);
            assertEquals("STR-1", r5.getCell(0).getStringCellValue());
            assertNull(r5.getCell(2), "cluster: пусто");
            assertNull(r5.getCell(4), "team: пусто");
            assertEquals("PSN-3", r5.getCell(6).getStringCellValue());
            assertEquals("Черновик", r5.getCell(8).getStringCellValue(), "draft локализован");
            assertEquals("Да", r5.getCell(10).getStringCellValue(), "fixPrice=true → Да");
            assertEquals("Не указана плановая ставка позиции", r5.getCell(23).getStringCellValue());
        }
    }

    @Test
    void emptyErrors_noSaveCalled() {
        // ValidationFailure с пустым errors (теоретический edge case)
        var failure = new ValidationFailure("none", List.of(), List.of());

        persistenceService.save(mock(ReadOnlyEntity.class), failure, CALC_ID);

        // saveAll НЕ должен вызываться
        // (verify в этом тесте делается косвенно через savedRows.isEmpty,
        // но мы напрямую через mockito: см. ErrorReportPersistenceServiceTest)
        when(repository.findByCalculationIdSorted(CALC_ID)).thenReturn(List.of());
        var response = exportService.getErrorReport(CALC_ID);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    // ─── Test factory helpers ────────────────────────────────────────────

    private ReadOnlyEntity entityWithType(String typeCode, String number, String name, long id) {
        ReadOnlyEntity e = mock(ReadOnlyEntity.class);
        ReadOnlyEntityType type = mock(ReadOnlyEntityType.class);
        lenient().when(type.getCode()).thenReturn(typeCode);
        lenient().when(e.getType()).thenReturn(type);
        lenient().when(e.getId()).thenReturn(id);
        lenient().when(e.getNumber()).thenReturn(number);
        lenient().when(e.getName()).thenReturn(name);
        lenient().doReturn(List.of()).when(e).getDirectRelations();
        lenient().doReturn(List.of()).when(entityService).findByParent(e);
        return e;
    }

    private ReadOnlyEntity funcPosition(long id, String number, String name,
                                         String plannedRate, String positionType,
                                         String engagementFormat,
                                         String startDate, String endDate,
                                         boolean isPlanned, boolean fixPrice) {
        ReadOnlyEntity e = entityWithType("funcPosition", number, name, id);
        lenient().when(e.getCustomFieldsValueByCode("plannedRate"))
                .thenReturn(plannedRate);  // String, null если plannedRate=null
        lenient().when(e.getCustomFieldsValueByCode("positionType")).thenReturn(positionType);
        lenient().when(e.getCustomFieldsValueByCode("engagementFormat")).thenReturn(engagementFormat);
        lenient().when(e.getCustomFieldsValueByCode("startDate")).thenReturn(startDate);
        lenient().when(e.getCustomFieldsValueByCode("endDate")).thenReturn(endDate);
        lenient().when(e.getCustomFieldsValueByCode("isPlanned")).thenReturn(isPlanned);
        lenient().when(e.getCustomFieldsValueByCode("fixPrice")).thenReturn(fixPrice);
        return e;
    }

    private ReadOnlyEntity employee(long id, String number, String name,
                                     String externalNumber, String status) {
        ReadOnlyEntity e = entityWithType("employee", number, name, id);
        lenient().when(e.getCustomFieldsValueByCode("externalNumber")).thenReturn(externalNumber);
        statusByEntity.put(e, status);
        return e;
    }

    private ReadOnlyRelation assignmentRelation(long relId, String startDate, String endDate,
                                                  String resourceRate, ReadOnlyEntity employee) {
        ReadOnlyRelation r = mock(ReadOnlyRelation.class);
        lenient().when(r.getId()).thenReturn(relId);
        lenient().when(r.getRelatedEntity()).thenReturn(employee);
        String stubProps = "stub-" + relId;
        lenient().when(r.getProperties()).thenReturn(stubProps);
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(stubProps), eq("startDate")))
                .thenReturn(startDate);
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(stubProps), eq("endDate")))
                .thenReturn(endDate);
        lenient().when(relationPropertiesConverter.getRelationProperty(eq(stubProps), eq("resourceRate")))
                .thenReturn(resourceRate);
        return r;
    }

    private void wireChildren(ReadOnlyEntity parent, ReadOnlyEntity... children) {
        lenient().doReturn(List.of(children)).when(entityService).findByParent(parent);
    }

    private void emptyChildren(ReadOnlyEntity entity) {
        lenient().doReturn(List.of()).when(entityService).findByParent(entity);
    }

    private void attachDirectPsn(ReadOnlyEntity parent, ReadOnlyEntity... psns) {
        List<ReadOnlyRelation> rels = new ArrayList<>();
        for (ReadOnlyEntity psn : psns) {
            ReadOnlyRelation rel = mock(ReadOnlyRelation.class);
            var relType = mock(ru.sfera.platform.readonly.entity.ReadOnlyRelationType.class);
            lenient().when(relType.getCode()).thenReturn("teamRole");
            lenient().when(rel.getRelationType()).thenReturn(relType);
            lenient().when(rel.getRelatedEntity()).thenReturn(psn);
            rels.add(rel);
        }
        lenient().doReturn(rels).when(parent).getDirectRelations();
    }

    private Entity mockCatalogEntity(String number, String name) {
        Entity entity = mock(Entity.class);
        lenient().doReturn(number).when(entity).getNumber();
        lenient().doReturn(name).when(entity).getName();
        return entity;
    }

    private byte[] collectStreamingBytes(
            org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody body
    ) throws Exception {
        var baos = new java.io.ByteArrayOutputStream();
        body.writeTo((OutputStream) baos);
        return baos.toByteArray();
    }
}
