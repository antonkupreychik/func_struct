package ru.sfera.platform.func_struct_cost.service.calc;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import ru.sfera.platform.domain.entity.Entity;
import ru.sfera.platform.team.api.common.service.CatalogService;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
 * <p>Дополнительно хранит мэппинг {@code code → name} для всех загруженных
 * форматов — используется в Excel-отчёте «Ошибки» (колонка P) для вывода
 * читаемого имени формата.
 *
 * <p>Поскольку справочник заполняется единожды и редко меняется, реестр
 * реализован как singleton-компонент с lazy-инициализацией: при первом
 * вызове {@link #initIfNeeded()} тянется содержимое из {@link CatalogService}
 * и кэшируется.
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
    /** Полный мэппинг {@code code → name} всех неархивных форматов. */
    private final Map<String, String> nameByCode = new HashMap<>();

    private final CatalogService catalogService;

    /**
     * Идемпотентная инициализация. Должна вызываться перед первым обращением
     * к {@link #isDefault(String)} / {@link #isSpecial(String)} /
     * {@link #isRecognised(String)} / {@link #getName(String)}.
     * Повторные вызовы — no-op.
     */
    public void initIfNeeded() {
        if (!nameByCode.isEmpty()) {
            return;
        }
        var page = catalogService.getCatalogByType(
                ENGAGEMENT_FORMAT_TYPE,
                "archivalSign = false",
                Pageable.unpaged()
        );
        for (Entity entity : page) {
            String code = entity.getNumber();
            String name = entity.getName();
            if (code == null) {
                continue;
            }
            if (name != null) {
                nameByCode.put(code, name);
                if (DEFAULT_FORMAT_NAMES.contains(name)) {
                    defaultFormatCodes.add(code);
                } else if (SPECIAL_FORMAT_NAMES.contains(name)) {
                    specialFormatCodes.add(code);
                }
            }
        }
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

    /**
     * Читаемое имя формата вовлечения для отображения (Excel-отчёт «Ошибки»,
     * колонка P).
     *
     * @return имя формата если код известен, либо пустую строку (для {@code null}
     *         или неизвестных кодов).
     */
    public String getName(String formatCode) {
        if (formatCode == null) {
            return "";
        }
        return Objects.requireNonNullElse(nameByCode.get(formatCode), "");
    }
}
