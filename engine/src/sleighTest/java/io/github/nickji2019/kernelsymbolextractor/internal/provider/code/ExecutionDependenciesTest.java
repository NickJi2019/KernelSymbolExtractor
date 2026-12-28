package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ExecutionDependenciesTest {
    @Test void finishingOneBranchKeepsItsSiblingAndSharedPredecessorAlive() {
        var settled = new ArrayList<String>();
        var graph = new ExecutionDependencies<String>(settled::add);
        var root = graph.create("root");
        var left = graph.create("left", root);
        var right = graph.create("right", root);
        graph.release(root);
        graph.release(left);
        assertEquals(List.of("left"), settled);
        assertEquals(2, graph.live());
        graph.release(right);
        assertEquals(List.of("left", "right", "root"), settled);
        assertEquals(0, graph.live());
    }
    @Test void regionTransferAndJoinRetainBothHistoriesUntilTheirLastConsumer() {
        var settled = new HashSet<String>();
        var graph = new ExecutionDependencies<String>(settled::add);
        var a = graph.create("a"); var b = graph.create("b");
        ExecutionDependencies.retain(a); // region holds arrival while its instruction retires
        graph.release(a);
        var join = graph.create(null, a, b, a);
        graph.release(a); graph.release(b);
        assertTrue(settled.isEmpty());
        ExecutionDependencies.retain(join); // a restored history needs another successor
        graph.release(join);
        assertEquals(3, graph.live());
        graph.release(join);
        assertEquals(Set.of("a", "b"), settled);
        assertEquals(0, graph.live());
    }
    @Test void longCompletedPrefixUnwindsWithoutUsingTheJavaCallStack() {
        var graph = new ExecutionDependencies<Integer>(ignored -> {});
        var current = graph.create(0);
        for (int i = 1; i <= 20000; i++) {
            var next = graph.create(i, current);
            graph.release(current); current = next;
        }
        assertEquals(20001, graph.live());
        graph.release(current);
        assertEquals(0, graph.live());
    }
    @Test void terminalPayloadIsDeliveredBeforeAncestorsSettle() {
        var events = new ArrayList<String>();
        var graph = new ExecutionDependencies<String>(v -> events.add("settled:" + v));
        var node = graph.create("proof");
        events.add("result:unknown");
        graph.release(node);
        assertEquals(List.of("result:unknown", "settled:proof"), events);
        assertThrows(IllegalStateException.class, () -> ExecutionDependencies.retain(node));
    }
}
