package ru.sfera.platform.func_struct_cost.model.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum EntityStatus {
    DRAFT("draft", "Черновик"),
    AGREEMENT("agreement", "Согласование"),
    ENCLOSED("enclosed", "Закрыт"),
    CLOSED("closed", "Закрыто"),
    PROVIDED("provided", "Обеспечена"),
    NEED("need", "Потребность"),
    NOT_PROVIDED("not-provided", "Вакансия"),
    ACTIVE("active", "Действующий"),
    ARCHIVE("archive", "Архив"),
    IN_APPROVAL("in-approval", "Утверждено"),
    APPROVED("approved", "Утверждено"),
    FIRED("fired", "Уволен");

    private final String value;
    private final String localizedName;

    public static String getLocalizedNameByStatus(String status) {
        for (var entityStatus : EntityStatus.values()) {
            if (entityStatus.value.equals(status)) {
                return entityStatus.getLocalizedName();
            }
        }
        return "";
    }

    public static boolean isOneOfStatuses(String status, EntityStatus... entityStatuses) {
        for (var entityStatus : entityStatuses) {
            if (entityStatus.value.equals(status)) {
                return true;
            }
        }
        return false;
    }
}
