package ru.sfera.platform.func_struct_cost.service.calc;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Реестр форматов вовлечения, используемых в расчёте стоимости ПФС.
 *
 * <p>Хранит два набора кодов сущностей справочника {@code engagementFormat}:
 * <ul>
 *   <li><b>default</b> — стандартные форматы вовлечения (А, Б, А (исключение),
 *       Б (исключение), не применимо). При них стоимость считается по обычной
 *       формуле.</li>
 *   <li><b>special</b> — специальные форматы (В, Вк, Г). При них стоимость ПФС
 *       устанавливается в {@code 0} (специальный режим биллинга).</li>
 * </ul>
 *
 * <p>Поскольку справочник заполняется единожды и редко меняется, реестр
 * реализован как singleton-компонент с lazy-инициализацией: при первом
 * вызове {@link #initIfNeeded()} тянется содержимое из {@link CatalogService}
 * по русским именам форматов и кэшируется в коды (entity.number).
 *
 * <p>Если справочник изменится в процессе работы приложения — потребуется
 * рестарт или ручной сброс. На текущем этапе это допустимо.
 */
@Component
@RequiredArgsConstructor
public class EngagementFormatRegistry {

    /** Тип справочника в CatalogService. */
    public static final String ENGAGEMENT_FORMAT_TYPE = "engagementFormat";

    private static final Set<String> DEFAULT_FORMAT_NAMES = Set.of("А", "Б", "А (исключение)", "Б (исключение)", "не применимо");
    private static final Set<String> SPECIAL_FORMAT_NAMES = Set.of("В", "Вк", "Г");

    private final Set<String> defaultFormatCodes = new HashSet<>();
    private final Set<String> specialFormatCodes = new HashSet<>();

    private final CatalogService catalogService;

    /**
     * Идемпотентная инициализация. Должна вызываться перед первым обращением
     * к {@link #isDefault(String)} / {@link #isSpecial(String)} /
     * {@link #isRecognised(String)}. Повторные вызовы — no-op.
     */
    public void initIfNeeded() {
        loadIfEmpty(defaultFormatCodes, DEFAULT_FORMAT_NAMES);
        loadIfEmpty(specialFormatCodes, SPECIAL_FORMAT_NAMES);
    }

    /** {@code true} если код относится к default-форматам. */
    public boolean isDefault(String formatCode) {
        return defaultFormatCodes.contains(formatCode);
    }

    /** {@code true} если код относится к special-форматам (В/Вк/Г). */
    public boolean isSpecial(String formatCode) {
        return specialFormatCodes.contains(formatCode);
    }

    /** {@code true} если код встречается в default ИЛИ special. */
    public boolean isRecognised(String formatCode) {
        return isDefault(formatCode) || isSpecial(formatCode);
    }

    private void loadIfEmpty(Set<String> target, Set<String> formatNames) {
        if (!target.isEmpty()) {
            return;
        }
        String nameInQuery = formatNames.stream()
                .map("'%s'"::formatted)
                .collect(Collectors.joining(", ", "(", ")"));
        var page = catalogService.getCatalogByType(
                ENGAGEMENT_FORMAT_TYPE,
                "name in %s and archivalSign = false".formatted(nameInQuery),
                Pageable.unpaged()
        );
        target.addAll(
                page.stream()
                        .map(Entity::getNumber)
                        .filter(Objects::nonNull)
                        .toList()
        );
    }
}
