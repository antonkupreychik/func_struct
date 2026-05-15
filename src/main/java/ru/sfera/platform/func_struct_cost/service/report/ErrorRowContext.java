package ru.sfera.platform.func_struct_cost.service.report;

import ru.sfera.platform.readonly.entity.ReadOnlyEntity;

import java.util.Objects;

/**
 * Контекст для построения {@link ErrorReportRow}: ПФС плюс цепочка её
 * родителей в иерархии стрим → кластер → команда.
 *
 * <p>Цепочка может быть неполной — ПФС может висеть напрямую на стриме
 * без обёртки команды/кластера. В таких случаях соответствующие поля
 * {@code null}, и в Excel-отчёте они отрисуются пустыми ячейками.
 *
 * <p>Сбор цепочки — задача оркестратора (см. шаг интеграции в
 * {@code PluginFuncStructureCalcService}). Builder не сам обходит дерево.
 */
public record ErrorRowContext(
        ReadOnlyEntity stream,
        ReadOnlyEntity cluster,
        ReadOnlyEntity team,
        ReadOnlyEntity psn
) {
    public ErrorRowContext {
        Objects.requireNonNull(psn, "psn");
        // stream/cluster/team могут быть null
    }
}
