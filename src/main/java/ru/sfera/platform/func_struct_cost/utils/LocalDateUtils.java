package ru.sfera.platform.func_struct_cost.utils;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import ru.sfera.platform.domain.entity.Entity;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

@Slf4j
@UtilityClass
public class LocalDateUtils {

    /**
     * Парсит дату из STRING-кастомного поля. Возвращает {@code null} при отсутствии,
     * пустой строке или невалидном формате (логируется warn).
     */
    public static LocalDate parseStringDate(Entity entity, String fieldCode) {
        Object value = entity.getCustomFieldsValueByCode(fieldCode);
        if (value == null) {
            return null;
        }
        String str = value.toString().trim();
        if (str.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(str);
        } catch (DateTimeParseException e) {
            log.warn("Не удалось распарсить дату '{}'={} у сущности {}, ожидается ISO yyyy-MM-dd",
                    fieldCode, str, entity.getNumber());
            return null;
        }
    }

    public static LocalDate minOf(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    public static LocalDate maxOf(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }
}
