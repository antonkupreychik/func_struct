package ru.sfera.platform.func_struct_cost.service.report;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.readonly.entity.ReadOnlyEntity;
import ru.sfera.platform.readonly.entity.ReadOnlyEntityType;
import ru.sfera.platform.readonly.entity.ReadOnlyRelation;
import ru.sfera.platform.readonly.entity.ReadOnlyRelationType;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * Тесты для {@link ParentChainResolver}.
 *
 * <p>Покрывают типичные топологии:
 * <ul>
 *   <li>полная цепочка STR → CLS → TEM → ПФС;</li>
 *   <li>ПФС напрямую на стриме (CLS и TEM = null);</li>
 *   <li>root = команда (stream/cluster = null);</li>
 *   <li>несколько ПФС в разных ветках дерева;</li>
 *   <li>ПФС не найдена (defensive fallback).</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class ParentChainResolverTest {

    @Mock
    private PublicEntityService entityService;

    @InjectMocks
    private ParentChainResolver resolver;

    private long idSeq = 1;

    @BeforeEach
    void resetSequence() {
        idSeq = 1;
    }

    @Test
    void fullChain_streamClusterTeamPsn_allLevelsFound() {
        // STR-1 → CLS-1 → TEM-1 → PSN-1 (по children)
        ReadOnlyEntity stream = entity("stream", "STR-1");
        ReadOnlyEntity cluster = entity("cluster", "CLS-1");
        ReadOnlyEntity team = entity("team", "TEM-1");
        ReadOnlyEntity psn = entity("funcPosition", "PSN-1");

        wireChildren(stream, cluster);
        wireChildren(cluster, team);
        attachPsn(team, psn);

        var result = resolver.resolve(stream, List.of(psn));

        assertEquals(1, result.size());
        ErrorRowContext ctx = result.get(psn.getId());
        assertNotNull(ctx);
        assertSame(stream, ctx.stream());
        assertSame(cluster, ctx.cluster());
        assertSame(team, ctx.team());
        assertSame(psn, ctx.psn());
    }

    @Test
    void psnDirectlyOnStream_clusterAndTeamAreNull() {
        ReadOnlyEntity stream = entity("stream", "STR-1");
        ReadOnlyEntity psn = entity("funcPosition", "PSN-1");
        attachPsn(stream, psn);
        emptyChildren(stream);

        var result = resolver.resolve(stream, List.of(psn));

        ErrorRowContext ctx = result.get(psn.getId());
        assertNotNull(ctx);
        assertSame(stream, ctx.stream());
        assertNull(ctx.cluster());
        assertNull(ctx.team());
        assertSame(psn, ctx.psn());
    }

    @Test
    void rootIsTeam_streamAndClusterAreNull() {
        // Пользователь запросил расчёт по команде → дерево начинается с TEM
        ReadOnlyEntity team = entity("team", "TEM-7");
        ReadOnlyEntity psn = entity("funcPosition", "PSN-7");
        attachPsn(team, psn);
        emptyChildren(team);

        var result = resolver.resolve(team, List.of(psn));

        ErrorRowContext ctx = result.get(psn.getId());
        assertNull(ctx.stream());
        assertNull(ctx.cluster());
        assertSame(team, ctx.team());
        assertSame(psn, ctx.psn());
    }

    @Test
    void multiplePsnsInDifferentBranches_resolvedSeparately() {
        // STR-1
        //   ├── CLS-1 → TEM-1 → PSN-1
        //   └── CLS-2 → TEM-2 → PSN-2
        ReadOnlyEntity stream = entity("stream", "STR-1");
        ReadOnlyEntity cls1 = entity("cluster", "CLS-1");
        ReadOnlyEntity cls2 = entity("cluster", "CLS-2");
        ReadOnlyEntity tem1 = entity("team", "TEM-1");
        ReadOnlyEntity tem2 = entity("team", "TEM-2");
        ReadOnlyEntity psn1 = entity("funcPosition", "PSN-1");
        ReadOnlyEntity psn2 = entity("funcPosition", "PSN-2");

        wireChildren(stream, cls1, cls2);
        wireChildren(cls1, tem1);
        wireChildren(cls2, tem2);
        attachPsn(tem1, psn1);
        attachPsn(tem2, psn2);

        var result = resolver.resolve(stream, List.of(psn1, psn2));

        assertEquals(2, result.size());

        ErrorRowContext c1 = result.get(psn1.getId());
        assertSame(stream, c1.stream());
        assertSame(cls1, c1.cluster());
        assertSame(tem1, c1.team());

        ErrorRowContext c2 = result.get(psn2.getId());
        assertSame(stream, c2.stream());
        assertSame(cls2, c2.cluster());
        assertSame(tem2, c2.team());
    }

    @Test
    void psnNotInTree_fallbackContextWithNullParents() {
        // ПФС, которой нет в дереве — defensive case
        ReadOnlyEntity stream = entity("stream", "STR-1");
        emptyChildren(stream);
        ReadOnlyEntity orphan = entity("funcPosition", "PSN-ORPHAN");

        var result = resolver.resolve(stream, List.of(orphan));

        // Запись присутствует, но stream/cluster/team = null
        assertTrue(result.containsKey(orphan.getId()));
        ErrorRowContext ctx = result.get(orphan.getId());
        assertNull(ctx.stream(), "ПФС не найдена → stream=null");
        assertNull(ctx.cluster());
        assertNull(ctx.team());
        assertSame(orphan, ctx.psn());
    }

    @Test
    void emptyTargetPsns_returnsEmptyMap() {
        ReadOnlyEntity stream = entity("stream", "STR-1");
        emptyChildren(stream);

        var result = resolver.resolve(stream, List.of());

        assertTrue(result.isEmpty());
    }

    @Test
    void cycleProtection_doesNotInfiniteLoop() {
        // Защита visited на случай data corruption
        ReadOnlyEntity a = entity("stream", "STR-1");
        ReadOnlyEntity b = entity("cluster", "CLS-1");
        ReadOnlyEntity psn = entity("funcPosition", "PSN-X");

        // Цикл: a → b → a (b возвращается обратно к a через findByParent)
        wireChildren(a, b);
        wireChildren(b, a);
        attachPsn(b, psn);

        // Не должно зависнуть
        var result = resolver.resolve(a, List.of(psn));

        ErrorRowContext ctx = result.get(psn.getId());
        assertNotNull(ctx);
        assertSame(b, ctx.cluster());
    }

    // ─── Test helpers ────────────────────────────────────────────────

    private ReadOnlyEntity entity(String typeCode, String number) {
        ReadOnlyEntity e = mock(ReadOnlyEntity.class);
        ReadOnlyEntityType type = mock(ReadOnlyEntityType.class);
        lenient().when(type.getCode()).thenReturn(typeCode);
        lenient().when(e.getType()).thenReturn(type);
        lenient().when(e.getId()).thenReturn(idSeq++);
        lenient().when(e.getNumber()).thenReturn(number);
        // doReturn чтобы обойти проверку дженериков в Mockito когда
        // возвращаемый тип method'а строже (например Collection / Iterable),
        // а List.of() даёт более узкий тип.
        lenient().doReturn(List.of()).when(e).getDirectRelations();
        lenient().doReturn(List.of()).when(entityService).findByParent(e);
        return e;
    }

    private void emptyChildren(ReadOnlyEntity entity) {
        lenient().doReturn(List.of()).when(entityService).findByParent(entity);
    }

    private void wireChildren(ReadOnlyEntity parent, ReadOnlyEntity... children) {
        lenient().doReturn(List.of(children)).when(entityService).findByParent(parent);
    }

    /** Привязывает ПФС как direct-relation к entity (имитация teamRole). */
    private void attachPsn(ReadOnlyEntity parent, ReadOnlyEntity psn) {
        ReadOnlyRelation rel = mock(ReadOnlyRelation.class);
        ReadOnlyRelationType relType = mock(ReadOnlyRelationType.class);
        lenient().when(relType.getCode()).thenReturn("teamRole");
        lenient().when(rel.getRelationType()).thenReturn(relType);
        lenient().when(rel.getRelatedEntity()).thenReturn(psn);
        lenient().doReturn(List.of(rel)).when(parent).getDirectRelations();
    }
}
