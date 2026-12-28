package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import static org.junit.jupiter.api.Assertions.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class SemanticLivenessTest {
    private static Node register(int id, int width) {
        return new Node(Space.REGISTER, id, 0, width);
    }

    private static Node target(long pc) {
        return new Node(Space.MACHINE_ADDRESS, pc, 0, 8);
    }

    private static List<Operation> assign(int register) {
        return List.of(new Operation(Kind.COPY, register(register, 8),
                List.of(new Node(Space.CONSTANT, 1, 0, 8))));
    }

    @Test
    void bothSuccessorsMustOverwriteBeforeTheOldValueIsDead() {
        var analysis = new SemanticLiveness(() -> {});
        var fork = List.of(new Operation(Kind.CONDITIONAL_BRANCH, null,
                List.of(target(16), register(32, 1))));
        assertNotEquals(0, analysis.observe(0, fork) & (1L << 8));
        analysis.observe(4, assign(8));
        assertNotEquals(0, analysis.observe(0, fork) & (1L << 8));
        analysis.observe(16, assign(8));
        assertEquals(0, analysis.observe(0, fork) & (1L << 8));
        assertNotEquals(0, analysis.observe(0, fork) & (1L << 32));
    }

    @Test
    void aReadOnEitherSuccessorRetainsTheValue() {
        var analysis = new SemanticLiveness(() -> {});
        var fork = List.of(new Operation(Kind.CONDITIONAL_BRANCH, null,
                List.of(target(16), register(32, 1))));
        analysis.observe(0, fork);
        analysis.observe(4, assign(8));
        analysis.observe(16, List.of(new Operation(Kind.COPY, register(9, 8),
                List.of(register(8, 8)))));
        assertNotEquals(0, analysis.observe(0, fork) & (1L << 8));
    }

    @Test
    void cyclesReachAConservativeFixedPointWithoutAssumingAnExit() {
        var analysis = new SemanticLiveness(() -> {});
        var start = List.of(new Operation(Kind.BRANCH, null, List.of(target(4))));
        analysis.observe(0, start);
        analysis.observe(4, assign(8));
        analysis.observe(8, List.of(new Operation(Kind.BRANCH, null, List.of(target(0)))));
        assertEquals(0, analysis.observe(0, start) & (1L << 8));
        // Nothing reads x9 in this fully observed cycle; no exit assumption is needed.
        assertEquals(0, analysis.observe(0, start) & (1L << 9));
    }

    @Test
    void aRetryCycleDoesNotRetainFlagsOverwrittenOnItsExit() {
        var analysis = new SemanticLiveness(() -> {});
        var start = List.of(new Operation(Kind.BRANCH, null, List.of(target(4))));
        analysis.observe(0, start);
        var condition = new Node(Space.TEMPORARY, 0, 0, 1);
        analysis.observe(4, List.of(
                new Operation(Kind.NOT_EQUAL, condition,
                        List.of(register(9, 8), new Node(Space.CONSTANT, 0, 0, 8))),
                new Operation(Kind.CONDITIONAL_BRANCH, null, List.of(target(0), condition))));
        assertNotEquals(0, analysis.observe(0, start) & (1L << 32)); // Unknown exit.
        analysis.observe(8, List.of(new Operation(Kind.COPY, register(32, 1),
                List.of(new Node(Space.CONSTANT, 1, 0, 1)))));
        analysis.observe(12, List.of(new Operation(Kind.RETURN, null, List.of(register(30, 8)))));
        assertEquals(0, analysis.observe(0, start) & (1L << 32));
        assertNotEquals(0, analysis.observe(0, start) & (1L << 9)); // Loop guard read.
        assertNotEquals(0, analysis.observe(0, start) & (1L << 31)); // Fixed root.
    }

    @Test
    void callAndReturnKeepImplicitAbiValues() {
        for (Kind kind : List.of(Kind.CALL, Kind.INDIRECT_CALL, Kind.RETURN)) {
            var analysis = new SemanticLiveness(() -> {});
            var operation = new Operation(kind, null,
                    List.of(kind == Kind.CALL ? target(16) : register(30, 8)));
            analysis.observe(4, assign(0));
            assertEquals(SemanticLiveness.ALL, analysis.observe(0, List.of(operation)));
        }
    }

    @Test
    void discoveringSuccessorsOnlyShrinksAlreadyObservedLiveness() {
        var program = java.util.Map.of(
                0L, List.of(new Operation(Kind.CONDITIONAL_BRANCH, null, List.of(target(16), register(32, 1)))),
                4L, assign(8),
                8L, List.of(new Operation(Kind.BRANCH, null, List.of(target(24)))),
                16L, assign(8),
                20L, List.of(new Operation(Kind.BRANCH, null, List.of(target(24)))),
                24L, assign(9),
                28L, List.of(new Operation(Kind.BRANCH, null, List.of(target(0)))));
        for (var order : List.of(List.of(0L, 4L, 8L, 16L, 20L, 24L, 28L),
                List.of(28L, 24L, 20L, 16L, 8L, 4L, 0L))) {
            var analysis = new SemanticLiveness(() -> {});
            var observed = new java.util.LinkedHashMap<Long, Long>();
            for (long pc : order) {
                observed.put(pc, analysis.observe(pc, program.get(pc)));
                for (var entry : observed.entrySet()) {
                    long now = analysis.observe(entry.getKey(), program.get(entry.getKey()));
                    assertEquals(0, now & ~entry.getValue(), "pc=" + entry.getKey());
                    entry.setValue(now);
                }
            }
            assertEquals(0, observed.get(0L) & ((1L << 8) | (1L << 9)));
            assertNotEquals(0, observed.get(0L) & (1L << 32));
        }
    }

    @Test
    void exclusiveStatusOverwritesTheWholeXRegisterButPreservesInputs() {
        var analysis = new SemanticLiveness(() -> {});
        var store = new Operation(Kind.STORE_EXCLUSIVE, register(9, 4),
                List.of(register(8, 8), register(10, 4)));
        long live = analysis.observe(0, List.of(store));
        assertEquals(0, live & (1L << 9));
        assertNotEquals(0, live & (1L << 8));
        assertNotEquals(0, live & (1L << 10));
    }
}
