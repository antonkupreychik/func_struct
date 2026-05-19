package ru.sfera.platform.func_struct_cost.service.report;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.sfera.platform.func_struct_cost.model.enums.EntityStatus;
import ru.sfera.platform.func_struct_cost.service.calc.EngagementFormatRegistry;
import ru.sfera.platform.func_struct_cost.validator.ValidationError;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.team.api.common.utils.CustomFieldsUtil;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Собирает строку {@link ErrorReportRow} из одной {@link ValidationError}
 * и контекста {@link ErrorRowContext}.
 *
 * <p>Чистый stateless-маппер (по аналогии с {@code PsnRowBuilder}). Знает,
 * как извлечь нужные поля из {@link ReadOnlyEntity} ПФС, employee и
 * {@link ReadOnlyRelation} назначения, и как локализовать каждое значение
 * через {@link ErrorReportFormatters}, {@link EntityStatus},
 * {@link EngagementFormatRegistry}.
 *
 * <p>Маппинг на колонки A–X документа ТЗ Excel.Ошибки:
 * <table>
 *   <caption>Колонки → источник</caption>
 *   <tr><th>Колонка</th><th>Источник</th></tr>
 *   <tr><td>A, B</td><td>{@code context.stream().number / name}</td></tr>
 *   <tr><td>C, D</td><td>{@code context.cluster().number / name}</td></tr>
 *   <tr><td>E, F</td><td>{@code context.team().number / name}</td></tr>
 *   <tr><td>G, H</td><td>{@code context.psn().number / name}</td></tr>
 *   <tr><td>I</td><td>{@code EntityStatus.getLocalizedNameByStatus(psn.status)}</td></tr>
 *   <tr><td>J</td><td>{@code formatBoolean(psn.isPlanned)}</td></tr>
 *   <tr><td>K</td><td>{@code formatBoolean(psn.fixPrice)}</td></tr>
 *   <tr><td>L</td><td>{@code psn.plannedRate}</td></tr>
 *   <tr><td>M, N</td><td>{@code psn.startDate / endDate}</td></tr>
 *   <tr><td>O</td><td>{@code localizePositionType(psn.positionType)}</td></tr>
 *   <tr><td>P</td><td>{@code engagementFormats.getName(psn.engagementFormat)}</td></tr>
 *   <tr><td>Q, R, S</td><td>employee.number / name / externalNumber</td></tr>
 *   <tr><td>T</td><td>{@code formatAssignmentDates(assignment.start, end)}</td></tr>
 *   <tr><td>U</td><td>{@code EntityStatus.getLocalizedNameByStatus(assignment.status)}</td></tr>
 *   <tr><td>V</td><td>{@code assignment.resourceRate}</td></tr>
 *   <tr><td>W</td><td>{@code assignment.id}</td></tr>
 *   <tr><td>X</td><td>{@code error.message()}</td></tr>
 * </table>
 *
 * <p>Для {@link ValidationError.PsnError} колонки Q–W остаются {@code null}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ErrorReportRowBuilder {

    // ── Коды кастомных полей ПФС ─────────────────────────────────────────
    private static final String IS_PLANNED_FIELD = "isPlanned";
    private static final String FIX_PRICE_FIELD = "fixPrice";
    private static final String PLANNED_RATE_FIELD = "plannedRate";
    private static final String START_DATE_FIELD = "startDate";
    private static final String END_DATE_FIELD = "endDate";
    private static final String POSITION_TYPE_FIELD = "positionType";
    private static final String ENGAGEMENT_FORMAT_FIELD = "engagementFormat";

    // ── Кастомные поля сотрудника ────────────────────────────────────────
    private static final String EMPLOYEE_EXTERNAL_NUMBER_FIELD = "externalNumber";

    // ── Properties relation-а назначения ─────────────────────────────────
    private static final String ASSIGNMENT_START_DATE = "startDate";
    private static final String ASSIGNMENT_END_DATE = "endDate";
    private static final String ASSIGNMENT_RESOURCE_RATE = "resourceRate";

    private final EngagementFormatRegistry engagementFormats;
    private final RelationPropertiesConverter relationPropertiesConverter;

    /**
     * Собирает строку отчёта для одной ошибки.
     *
     * @param error   {@link ValidationError.PsnError} или
     *                {@link ValidationError.AssignmentError}
     * @param context цепочка родителей + сама ПФС
     */
    public ErrorReportRow build(ValidationError error, ErrorRowContext context) {
        ReadOnlyEntity psn = context.psn();

        // ── Объект ФС (A–F) ─────────────────────────────────────────────
        String streamNumber = numberOrNull(context.stream());
        String streamName = nameOrNull(context.stream());
        String clusterNumber = numberOrNull(context.cluster());
        String clusterName = nameOrNull(context.cluster());
        String teamNumber = numberOrNull(context.team());
        String teamName = nameOrNull(context.team());

        // ── Позиция ФС (G–P) ───────────────────────────────────────────
        String psnNumber = psn.getNumber();
        String psnName = psn.getName();
        String psnStatus = EntityStatus.getLocalizedNameByStatus(
                CustomFieldsUtil.getStatusCode(psn));
        String isPlanned = ErrorReportFormatters.formatBoolean(
                readBoolean(psn, IS_PLANNED_FIELD));
        String fixPrice = ErrorReportFormatters.formatBoolean(
                readBoolean(psn, FIX_PRICE_FIELD));
        BigDecimal plannedRate = readBigDecimal(psn, PLANNED_RATE_FIELD);
        LocalDate psnStartDate = readLocalDate(psn, START_DATE_FIELD);
        LocalDate psnEndDate = readLocalDate(psn, END_DATE_FIELD);
        String positionType = ErrorReportFormatters.localizePositionType(
                readString(psn, POSITION_TYPE_FIELD));
        String engagementFormat = engagementFormats.getName(
                readString(psn, ENGAGEMENT_FORMAT_FIELD));

        // ── Назначение (Q–W) — только для AssignmentError ─────────────
        String employeeNumber = null;
        String employeeFullName = null;
        String employeeExternalNumber = null;
        String assignmentDates = null;
        String assignmentStatus = null;
        BigDecimal assignmentResourceRate = null;
        Long assignmentId = null;

        if (error instanceof ValidationError.AssignmentError ae) {
            ReadOnlyEntity employee = ae.employee();
            ReadOnlyRelation assignment = ae.assignment();

            employeeNumber = employee.getNumber();
            employeeFullName = employee.getName();
            employeeExternalNumber = readString(employee, EMPLOYEE_EXTERNAL_NUMBER_FIELD);

            LocalDate aStart = parseRelationDate(assignment, ASSIGNMENT_START_DATE);
            LocalDate aEnd = parseRelationDate(assignment, ASSIGNMENT_END_DATE);
            assignmentDates = ErrorReportFormatters.formatAssignmentDates(aStart, aEnd);

            String statusCode = CustomFieldsUtil.getStatusCode(employee);
            assignmentStatus = EntityStatus.getLocalizedNameByStatus(statusCode);

            assignmentResourceRate = parseRelationBigDecimal(assignment, ASSIGNMENT_RESOURCE_RATE);
            assignmentId = assignment.getId();
        }

        return new ErrorReportRow(
                streamNumber, streamName,
                clusterNumber, clusterName,
                teamNumber, teamName,
                psnNumber, psnName, psnStatus,
                isPlanned, fixPrice, plannedRate,
                psnStartDate, psnEndDate,
                positionType, engagementFormat,
                employeeNumber, employeeFullName, employeeExternalNumber,
                assignmentDates, assignmentStatus,
                assignmentResourceRate, assignmentId,
                error.message()
        );
    }

    // ── Чтение из ReadOnlyEntity ────────────────────────────────────────

    private static String numberOrNull(ReadOnlyEntity e) {
        return e == null ? null : e.getNumber();
    }

    private static String nameOrNull(ReadOnlyEntity e) {
        return e == null ? null : e.getName();
    }

    private static String readString(ReadOnlyEntity entity, String code) {
        Object v = entity.getCustomFieldsValueByCode(code);
        return v == null ? null : v.toString();
    }

    private static Boolean readBoolean(ReadOnlyEntity entity, String code) {
        Object v = entity.getCustomFieldsValueByCode(code);
        if (v == null) {
            return null;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(v.toString());
    }

    private static BigDecimal readBigDecimal(ReadOnlyEntity entity, String code) {
        Object v = entity.getCustomFieldsValueByCode(code);
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal bd) {
            return bd;
        }
        if (v instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        try {
            return new BigDecimal(v.toString());
        } catch (NumberFormatException e) {
            log.debug("readBigDecimal: невалидное число в поле {}: '{}'", code, v);
            return null;
        }
    }

    private static LocalDate readLocalDate(ReadOnlyEntity entity, String code) {
        Object v = entity.getCustomFieldsValueByCode(code);
        if (v == null) {
            return null;
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        try {
            return LocalDate.parse(v.toString());
        } catch (DateTimeParseException e) {
            log.debug("readLocalDate: невалидная дата в поле {}: '{}'", code, v);
            return null;
        }
    }

    // ── Чтение из ReadOnlyRelation properties ──────────────────────────

    private LocalDate parseRelationDate(ReadOnlyRelation relation, String property) {
        String str = relationPropertiesConverter.getRelationProperty(
                relation.getProperties(), property);
        if (str == null || str.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(str);
        } catch (DateTimeParseException e) {
            log.debug("parseRelationDate: невалидная дата '{}' в '{}'", str, property);
            return null;
        }
    }

    private BigDecimal parseRelationBigDecimal(ReadOnlyRelation relation, String property) {
        String str = relationPropertiesConverter.getRelationProperty(
                relation.getProperties(), property);
        if (str == null || str.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(str);
        } catch (NumberFormatException e) {
            log.debug("parseRelationBigDecimal: невалидное число '{}' в '{}'", str, property);
            return null;
        }
    }
}
