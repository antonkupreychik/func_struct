package ru.sfera.platform.func_struct_cost.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Строка отчёта об ошибках валидации (ТЗ Excel.Ошибки).
 *
 * <p>Хранит детали одной ошибки, обнаруженной {@code FuncStructCalcDataValidator}.
 * Записывается при срабатывании pre-валидации в {@code calculate()};
 * читается контроллером экспорта при запросе {@code ?type=errors}.
 *
 * <p>Каждая запись соответствует одной строке итогового Excel-файла —
 * 24 атрибута + технические поля {@code id} и {@code calculation_id}.
 *
 * <p><b>DDL для DBA</b> (не выполняется автоматически — Flyway в проекте
 * только в test-scope):
 * <pre>
 * CREATE TABLE func_structure_cost_error_row (
 *     id                              BIGSERIAL PRIMARY KEY,
 *     calculation_id                  UUID         NOT NULL,
 *
 *     stream_number                   VARCHAR(64),
 *     stream_name                     VARCHAR(512),
 *     cluster_number                  VARCHAR(64),
 *     cluster_name                    VARCHAR(512),
 *     team_number                     VARCHAR(64),
 *     team_name                       VARCHAR(512),
 *
 *     psn_number                      VARCHAR(64),
 *     psn_name                        VARCHAR(512),
 *     psn_status                      VARCHAR(64),
 *     is_planned                      VARCHAR(16),
 *     fix_price                       VARCHAR(16),
 *     planned_rate                    NUMERIC(15,4),
 *     psn_start_date                  DATE,
 *     psn_end_date                    DATE,
 *     position_type                   VARCHAR(32),
 *     engagement_format               VARCHAR(64),
 *
 *     employee_number                 VARCHAR(64),
 *     employee_full_name              VARCHAR(512),
 *     employee_external_number        VARCHAR(64),
 *     assignment_dates                VARCHAR(64),
 *     assignment_status               VARCHAR(64),
 *     assignment_resource_rate        NUMERIC(15,4),
 *     assignment_id                   BIGINT,
 *
 *     error_message                   VARCHAR(512),
 *     create_date                     TIMESTAMP NOT NULL
 * );
 * CREATE INDEX idx_error_row_calc ON func_structure_cost_error_row(calculation_id);
 * </pre>
 *
 * <p>Сортировка для рендера происходит на уровне репозитория
 * (ORDER BY stream_number, cluster_number, team_number, psn_number,
 *  assignment_dates) — см. {@code ErrorReportRowRepository}.
 */
@Entity
@Table(
        name = "func_structure_cost_error_row",
        indexes = @Index(name = "idx_error_row_calc", columnList = "calculation_id")
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JpaErrorReportRow implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "calculation_id", nullable = false, columnDefinition = "uuid")
    private UUID calculationId;

    // ── Объект ФС (A–F) ─────────────────────────────────────────────────

    @Column(name = "stream_number")
    private String streamNumber;

    @Column(name = "stream_name")
    private String streamName;

    @Column(name = "cluster_number")
    private String clusterNumber;

    @Column(name = "cluster_name")
    private String clusterName;

    @Column(name = "team_number")
    private String teamNumber;

    @Column(name = "team_name")
    private String teamName;

    // ── Позиция ФС (G–P) ───────────────────────────────────────────────

    @Column(name = "psn_number")
    private String psnNumber;

    @Column(name = "psn_name")
    private String psnName;

    @Column(name = "psn_status")
    private String psnStatus;

    @Column(name = "is_planned")
    private String isPlanned;

    @Column(name = "fix_price")
    private String fixPrice;

    @Column(name = "planned_rate", precision = 15, scale = 4)
    private BigDecimal plannedRate;

    @Column(name = "psn_start_date")
    private LocalDate psnStartDate;

    @Column(name = "psn_end_date")
    private LocalDate psnEndDate;

    @Column(name = "position_type")
    private String positionType;

    @Column(name = "engagement_format")
    private String engagementFormat;

    // ── Назначение (Q–W) ───────────────────────────────────────────────

    @Column(name = "employee_number")
    private String employeeNumber;

    @Column(name = "employee_full_name")
    private String employeeFullName;

    @Column(name = "employee_external_number")
    private String employeeExternalNumber;

    @Column(name = "assignment_dates")
    private String assignmentDates;

    @Column(name = "assignment_status")
    private String assignmentStatus;

    @Column(name = "assignment_resource_rate", precision = 15, scale = 4)
    private BigDecimal assignmentResourceRate;

    @Column(name = "assignment_id")
    private Long assignmentId;

    // ── Ошибка + метаданные ─────────────────────────────────────────────

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "create_date", nullable = false)
    private LocalDateTime createDate;

    // ── Маппинг Row ↔ Entity ────────────────────────────────────────────

    /**
     * Создаёт Entity из доменного {@link
     * ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow}
     * для сохранения в БД.
     *
     * @param row           доменная строка (24 поля)
     * @param calculationId привязка к расчёту
     */
    public static JpaErrorReportRow fromRow(
            ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow row,
            UUID calculationId
    ) {
        return JpaErrorReportRow.builder()
                .calculationId(calculationId)
                .streamNumber(row.streamNumber())
                .streamName(row.streamName())
                .clusterNumber(row.clusterNumber())
                .clusterName(row.clusterName())
                .teamNumber(row.teamNumber())
                .teamName(row.teamName())
                .psnNumber(row.psnNumber())
                .psnName(row.psnName())
                .psnStatus(row.psnStatus())
                .isPlanned(row.isPlanned())
                .fixPrice(row.fixPrice())
                .plannedRate(row.plannedRate())
                .psnStartDate(row.psnStartDate())
                .psnEndDate(row.psnEndDate())
                .positionType(row.positionType())
                .engagementFormat(row.engagementFormat())
                .employeeNumber(row.employeeNumber())
                .employeeFullName(row.employeeFullName())
                .employeeExternalNumber(row.employeeExternalNumber())
                .assignmentDates(row.assignmentDates())
                .assignmentStatus(row.assignmentStatus())
                .assignmentResourceRate(row.assignmentResourceRate())
                .assignmentId(row.assignmentId())
                .errorMessage(row.errorMessage())
                .createDate(LocalDateTime.now())
                .build();
    }

    /**
     * Конвертирует Entity обратно в доменную {@link
     * ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow}
     * для рендера в Excel.
     */
    public ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow toRow() {
        return new ru.sfera.platform.func_struct_cost.service.report.ErrorReportRow(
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
                errorMessage
        );
    }
}
