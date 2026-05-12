package ru.sfera.platform.func_struct_cost.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Read-only entity для таблицы {@code teams.rate_change_history}.
 *
 * <p>Таблицу ведёт команда Развития; плагин её только читает,
 * поэтому помечена {@link Immutable}, конструктор и сеттеры закрыты.
 * Никогда не использовать через {@code save()}/{@code persist()}.
 *
 * <p>В контексте расчёта стоимости из этой таблицы интересуют:
 * <ul>
 *   <li>{@code func_position_id} — к какой ПФС привязана ставка;</li>
 *   <li>{@code resource_id} — какой исполнитель/назначение
 *       (нужен для сопоставления с external-связями на ПФС);</li>
 *   <li>{@code rate} — значение ставки;</li>
 *   <li>{@code start_date} / {@code end_date} — период действия
 *       ({@code end_date = null} означает «по сей день», открытая граница);</li>
 *   <li>{@code excluded} — флаг исключения записи из расчётов.</li>
 * </ul>
 *
 * <p>Поля {@code position_id} и {@code assignment_id} в текущем алгоритме
 * расчёта не используются и не мапятся, чтобы entity была минимальной.
 */
@Entity
@Immutable
@Table(name = "rate_change_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JpaRateChangeHistory implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "func_position_id")
    private Long funcPositionId;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "rate")
    private BigDecimal rate;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "create_date")
    private LocalDateTime createDate;

    @Column(name = "excluded")
    private Boolean excluded;
}