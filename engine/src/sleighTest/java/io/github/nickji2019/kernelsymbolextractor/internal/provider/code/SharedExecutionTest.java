package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SharedExecutionTest {
    @Test void mapForksRetainOldSnapshotsAndIndependentWrites() {
        var initial = SharedState.map(Map.of("x", 1, "y", 2));
        var a = new SharedState.MapBuilder<>(initial);
        var b = new SharedState.MapBuilder<>(initial);
        assertSame(initial, SharedState.map(a));
        a.put("x", 3); b.remove("y");
        var frozen = SharedState.map(a);
        a.entrySet().removeIf(e -> e.getKey().equals("x"));
        assertEquals(Map.of("x", 1, "y", 2), initial);
        assertEquals(Map.of("x", 3, "y", 2), frozen);
        assertEquals(Map.of("x", 1), b);
        assertEquals(Map.of("y", 2), a);
        assertThrows(UnsupportedOperationException.class, () -> frozen.put("z", 4));
    }

    @Test void pathForksSharePrefixesWithoutChangingMembership() {
        var initial = SharedState.set(Set.of(4L, 8L));
        var a = new SharedState.SetBuilder<>(initial);
        var b = new SharedState.SetBuilder<>(initial);
        assertSame(initial, SharedState.set(a));
        a.add(12L); b.add(16L);
        assertEquals(Set.of(4L, 8L), initial);
        assertEquals(Set.of(4L, 8L, 12L), SharedState.set(a));
        assertEquals(Set.of(4L, 8L, 16L), SharedState.set(b));
    }

    @Test void mergedHistoriesRetainGuardsAndSeparateBranchMembership() {
        var history = GuardedHistory.choice("guard", Set.of(4L, 8L), Set.of(4L, 12L));
        var builder = new GuardedHistory.Builder<String>(history);
        builder.add(16L);
        GuardedHistory<String> frozen = GuardedHistory.freeze(builder);
        builder.add(20L);
        assertEquals(Set.of(4L, 8L, 12L, 16L), frozen);
        assertEquals(Set.of(4L, 8L), frozen.yes);
        assertEquals(Set.of(4L, 12L), frozen.no);
        assertEquals(Set.of(16L), frozen.suffix);
        assertFalse(frozen.yes.contains(12L));
        assertFalse(frozen.no.contains(8L));
        var nested = GuardedHistory.choice("later", frozen, Set.of(4L, 24L));
        assertSame(frozen, nested.yes);
        assertEquals("guard", nested.yes.guard);
        assertFalse(nested.no.contains(8L));
    }

    @Test void factoredGraphPreservesAndOrCorrelationAndOrder() {
        var sum = new AlternativeGraph<>(List.of("a"), List.of("b"), null, () -> {});
        var product = new AlternativeGraph<>(sum, List.of("c", "d"), String::concat, () -> {});
        var actual = new ArrayList<String>(); product.forEach(actual::add);
        assertEquals(List.of("ac", "ad", "bc", "bd"), actual);
        assertEquals(4, AlternativeGraph.size(product));
        assertFalse(new AlternativeGraph<>(List.<String>of(), product, String::concat, () -> {}).iterator().hasNext());
    }

    @Test void hugeProductDoesNotMaterializeUnrequestedAlternatives() {
        Iterable<Long> graph = List.of(0L);
        var products = new AtomicInteger();
        for (int i = 0; i < 40; i++)
            graph = new AlternativeGraph<>(graph, List.of(0L, 1L), (a, b) -> {
                products.incrementAndGet(); return a * 2 + b;
            }, () -> {});
        assertEquals(1L << 40, AlternativeGraph.size(graph));
        assertEquals(0, products.get());
        var iterator = graph.iterator();
        assertEquals(0L, iterator.next()); assertEquals(1L, iterator.next());
        assertTrue(products.get() < 100);
    }

    @Test void lazyEnumerationChecksCancellationBeforeProducingAnotherAlternative() {
        var checks = new AtomicInteger();
        var graph = new AlternativeGraph<>(List.of(1, 2), List.of(3, 4), Integer::sum,
                () -> { if (checks.incrementAndGet() > 1) throw new IllegalStateException("cancelled"); });
        var iterator = graph.iterator();
        assertEquals(4, iterator.next());
        assertThrows(IllegalStateException.class, iterator::next);
    }
}
