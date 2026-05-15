package ru.sfera.platform.func_struct_cost.service.report;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.sfera.platform.func_struct_cost.model.entity.JpaErrorReportRow;
import ru.sfera.platform.func_struct_cost.repository.ErrorReportRowRepository;
import ru.sfera.platform.func_struct_cost.validator.ValidationError;
import ru.sfera.platform.func_struct_cost.validator.ValidationFailure;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сохраняет детальные строки об ошибках валидации в БД для последующей
 * выгрузки в Excel-файл (ТЗ Excel.Ошибки).
 *
 * <p>Вызывается из {@code PluginFuncStructureCalcService.calculate()}
 * сразу после {@code processException}, когда статус расчёта уже
 * проставлен в ERROR. Если сохранение упадёт — основной flow не
 * пострадает (вызывающий обернёт в try/catch).
 *
 * <p>Алгоритм:
 * <ol>
 *   <li>Из {@code failure.errors()} извлекаются уникальные ПФС.</li>
 *   <li>{@link ParentChainResolver} один раз обходит дерево root и
 *       строит {@link ErrorRowContext} для каждой ПФС.</li>
 *   <li>{@link ErrorReportRowBuilder} собирает 24-полевой
 *       {@link ErrorReportRow} из каждой {@link ValidationError}.</li>
 *   <li>{@link JpaErrorReportRow#fromRow(ErrorReportRow, UUID)}
 *       создаёт Entity, привязанный к {@code calculationId}.</li>
 *   <li>{@link ErrorReportRowRepository#saveAll(Iterable)} — один
 *       batch insert.</li>
 * </ol>
 *
 * <p><b>Транзакционность:</b> {@code REQUIRES_NEW} — сохранение деталей
 * ошибок выполняется в собственной транзакции, независимо от транзакции
 * вызывающего {@code calculate()}. Это значит:
 * <ul>
 *   <li>откат сохранения деталей не откатит обновление статусов
 *       {@code func_structure_cost} (которое уже выполнил
 *       {@code processException});</li>
 *   <li>наоборот, исключение здесь будет пойматo вызывающим и не
 *       повлияет на уже зафиксированные ERROR-статусы.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ErrorReportPersistenceService {

    private final ParentChainResolver parentChainResolver;
    private final ErrorReportRowBuilder errorReportRowBuilder;
    private final ErrorReportRowRepository errorReportRowRepository;

    /**
     * Сохраняет детальные строки об ошибках валидации.
     *
     * @param rootEntity   корневая сущность расчёта (стрим/кластер/команда),
     *                     используется для построения родительских цепочек
     * @param failure      результат валидации с детальными
     *                     {@link ValidationError}'ами
     * @param calculationId привязка к расчёту в {@code func_structure_cost}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void save(ReadOnlyEntity rootEntity,
                     ValidationFailure failure,
                     UUID calculationId) {
        List<ValidationError> errors = failure.errors();
        if (errors.isEmpty()) {
            return;
        }

        // 1. Уникальные ПФС из всех ошибок. LinkedHashSet — стабильный
        //    порядок (порядок не критичен для финального вывода — он
        //    сортируется репозиторием — но даёт детерминированные логи).
        Set<ReadOnlyEntity> uniquePsns = errors.stream()
                .map(ValidationError::psn)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // 2. Цепочки родителей — за один обход дерева
        Map<Long, ErrorRowContext> contexts = parentChainResolver.resolve(
                rootEntity, uniquePsns);

        // 3. Маппинг errors → Entity (с защитой если контекст потерялся)
        List<JpaErrorReportRow> entitiesToSave = errors.stream()
                .map(error -> {
                    ErrorRowContext ctx = contexts.get(error.psn().getId());
                    if (ctx == null) {
                        // defensive: ParentChainResolver уже добавляет
                        // fallback для незнакомых ПФС, но на всякий случай
                        ctx = new ErrorRowContext(null, null, null, error.psn());
                    }
                    ErrorReportRow row = errorReportRowBuilder.build(error, ctx);
                    return JpaErrorReportRow.fromRow(row, calculationId);
                })
                .toList();

        // 4. Batch save
        errorReportRowRepository.saveAll(entitiesToSave);
        log.info("Сохранено {} строк ошибок валидации для calculationId={}",
                entitiesToSave.size(), calculationId);
    }
}
