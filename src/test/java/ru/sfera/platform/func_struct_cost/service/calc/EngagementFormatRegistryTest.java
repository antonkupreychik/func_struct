package ru.sfera.platform.func_struct_cost.service.calc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Тесты для {@link EngagementFormatRegistry}.
 *
 * <p>Покрывают:
 * <ul>
 *   <li>новый метод {@link EngagementFormatRegistry#getName(String)} для
 *       Excel-отчёта об ошибках (колонка P);</li>
 *   <li>регрессионные проверки {@code isDefault} / {@code isSpecial}, чтобы
 *       объединённая загрузка не сломала классификацию;</li>
 *   <li>идемпотентность {@code initIfNeeded}: один вызов в БД при
 *       повторных обращениях.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class EngagementFormatRegistryTest {

    @Mock
    private CatalogService catalogService;

    @InjectMocks
    private EngagementFormatRegistry registry;

    @BeforeEach
    void primeCatalogWithDefaultAndSpecialFormats() {
        // Имитируем справочник, содержащий все три категории форматов:
        //   default: А, Б, А (исключение)
        //   special: В, Вк, Г
        //   unknown for our classification: «нестандарт» (но имя берём)
        doReturn(new PageImpl<>(List.of(
                mockCatalogEntity("FORMAT-A",  "А"),
                mockCatalogEntity("FORMAT-B",  "Б"),
                mockCatalogEntity("FORMAT-AE", "А (исключение)"),
                mockCatalogEntity("FORMAT-V",  "В"),
                mockCatalogEntity("FORMAT-VK", "Вк"),
                mockCatalogEntity("FORMAT-G",  "Г"),
                mockCatalogEntity("FORMAT-X",  "нестандарт")
        ))).when(catalogService).getCatalogByType(
                eq("engagementFormat"), anyString(), any(Pageable.class));
    }

    @Test
    void getName_returnsNameForKnownCode() {
        registry.initIfNeeded();

        assertEquals("А", registry.getName("FORMAT-A"));
        assertEquals("Б", registry.getName("FORMAT-B"));
        assertEquals("В", registry.getName("FORMAT-V"));
        assertEquals("Вк", registry.getName("FORMAT-VK"));
    }

    @Test
    void getName_unrecognisedCode_returnsName_ifFormatWasLoaded() {
        // Регрессия: «нестандарт» НЕ относится ни к default, ни к special,
        // но он есть в справочнике и должен иметь имя в getName.
        registry.initIfNeeded();

        assertEquals("нестандарт", registry.getName("FORMAT-X"));
    }

    @Test
    void getName_unknownCode_returnsEmpty() {
        registry.initIfNeeded();

        assertEquals("", registry.getName("FORMAT-DOES-NOT-EXIST"));
    }

    @Test
    void getName_null_returnsEmpty() {
        registry.initIfNeeded();

        assertEquals("", registry.getName(null));
    }

    @Test
    void isDefaultAndIsSpecial_regression_classificationStillCorrect() {
        // Защита: после объединения двух запросов в один логика
        // default/special должна остаться такой же.
        registry.initIfNeeded();

        // default
        assertTrue(registry.isDefault("FORMAT-A"));
        assertTrue(registry.isDefault("FORMAT-B"));
        assertTrue(registry.isDefault("FORMAT-AE"));
        assertFalse(registry.isSpecial("FORMAT-A"));

        // special
        assertTrue(registry.isSpecial("FORMAT-V"));
        assertTrue(registry.isSpecial("FORMAT-VK"));
        assertTrue(registry.isSpecial("FORMAT-G"));
        assertFalse(registry.isDefault("FORMAT-V"));

        // unclassified
        assertFalse(registry.isDefault("FORMAT-X"));
        assertFalse(registry.isSpecial("FORMAT-X"));

        // isRecognised — true только для default ∪ special
        assertTrue(registry.isRecognised("FORMAT-A"));
        assertTrue(registry.isRecognised("FORMAT-V"));
        assertFalse(registry.isRecognised("FORMAT-X"));
    }

    @Test
    void initIfNeeded_isIdempotent_callsCatalogOnce() {
        registry.initIfNeeded();
        registry.initIfNeeded();
        registry.initIfNeeded();

        verify(catalogService, times(1)).getCatalogByType(
                anyString(), anyString(), any(Pageable.class));
    }

    private Entity mockCatalogEntity(String number, String name) {
        var entity = mock(Entity.class);
        lenient().doReturn(number).when(entity).getNumber();
        lenient().doReturn(name).when(entity).getName();
        return entity;
    }
}
