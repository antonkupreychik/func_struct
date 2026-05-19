package ru.sfera.platform.func_struct_cost.service.report;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Строит {@link ErrorRowContext} (стрим/кластер/команда + ПФС) для
 * каждой целевой ПФС, обходя дерево от {@code root}.
 *
 * <p>Используется при срабатывании pre-валидации: после того как
 * {@code FuncStructCalcDataValidator} нашёл проблемные ПФС, нам нужно
 * для каждой из них восстановить цепочку родителей — она пригодится
 * в Excel-отчёте об ошибках (колонки A–F).
 *
 * <p>Алгоритм одного обхода: глубокий обход дерева {@code root} →
 * {@link PublicEntityService#findByParent(ReadOnlyEntity)} +
 * {@code entity.getDirectRelations()} (та же логика, что
 * {@code FuncStructCalcDataValidator.collectExternalPsnsRecursive}).
 * Поддерживаемый стек хранит «текущую цепочку» сущностей; при
 * обнаружении нужной ПФС из этой цепочки извлекаются stream/cluster/team
 * по {@code entity.getType().getCode()}.
 *
 * <p>Если ПФС не была встречена в дереве (теоретически невозможно —
 * валидатор находит её именно через этот же обход), для неё возвращается
 * контекст с пустой цепочкой родителей (только {@code psn}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParentChainResolver {

    private static final String TYPE_STREAM = "stream";
    private static final String TYPE_CLUSTER = "cluster";
    private static final String TYPE_TEAM = "team";
    private static final String TYPE_FUNC_POSITION = "funcPosition";

    private final PublicEntityService entityService;

    /**
     * Для каждой ПФС из {@code targetPsns} находит цепочку родителей,
     * обходя дерево от {@code root}.
     *
     * @return Map по {@code psn.getId()} → {@link ErrorRowContext}.
     *         Для ПФС, которые не нашлись при обходе, в map'е будет
     *         запись с null-родителями (defensive fallback).
     */
    public Map<Long, ErrorRowContext> resolve(ReadOnlyEntity root,
                                               Collection<ReadOnlyEntity> targetPsns) {
        Set<Long> targetIds = new HashSet<>();
        for (ReadOnlyEntity psn : targetPsns) {
            if (psn != null) {
                targetIds.add(psn.getId());
            }
        }

        Map<Long, ErrorRowContext> result = new HashMap<>(targetIds.size());
        Deque<ReadOnlyEntity> chain = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();

        walk(root, chain, targetIds, result, visited);

        // Defensive fallback для ПФС, которые не встретились (на случай
        // расхождения данных между валидацией и текущим обходом).
        for (ReadOnlyEntity psn : targetPsns) {
            if (psn != null && !result.containsKey(psn.getId())) {
                log.warn("ParentChainResolver: ПФС {} не нашлась в дереве root={}, "
                                + "контекст будет с пустыми родителями",
                        psn.getNumber(), root == null ? "<null>" : root.getNumber());
                result.put(psn.getId(), new ErrorRowContext(null, null, null, psn));
            }
        }

        return result;
    }

    private void walk(ReadOnlyEntity entity,
                      Deque<ReadOnlyEntity> chain,
                      Set<Long> targetIds,
                      Map<Long, ErrorRowContext> result,
                      Set<Long> visited) {
        if (entity == null || !visited.add(entity.getId())) {
            return;
        }
        chain.push(entity);
        try {
            // 1. Проверяем прямые подчинённые ПФС текущей сущности
            for (ReadOnlyRelation rel : entity.getDirectRelations()) {
                ReadOnlyEntity related = rel.getRelatedEntity();
                if (related == null) {
                    continue;
                }
                if (!TYPE_FUNC_POSITION.equals(related.getType().getCode())) {
                    continue;
                }
                if (targetIds.contains(related.getId())
                        && !result.containsKey(related.getId())) {
                    result.put(related.getId(), buildContext(chain, related));
                }
            }

            // 2. Рекурсивно обходим дочерние entity
            for (ReadOnlyEntity child : entityService.findByParent(entity)) {
                walk(child, chain, targetIds, result, visited);
            }
        } finally {
            chain.pop();
        }
    }

    /**
     * Достаёт stream/cluster/team из стека-цепочки.
     * Цепочка хранится top = текущий, bottom = root.
     */
    private ErrorRowContext buildContext(Deque<ReadOnlyEntity> chain, ReadOnlyEntity psn) {
        ReadOnlyEntity stream = null;
        ReadOnlyEntity cluster = null;
        ReadOnlyEntity team = null;
        for (ReadOnlyEntity e : chain) {
            String type = e.getType().getCode();
            if (TYPE_STREAM.equals(type)) {
                stream = e;
            } else if (TYPE_CLUSTER.equals(type)) {
                cluster = e;
            } else if (TYPE_TEAM.equals(type)) {
                team = e;
            }
            // funcPosition и другие типы игнорируем — нас интересуют только
            // три уровня родителей.
        }
        return new ErrorRowContext(stream, cluster, team, psn);
    }
}
