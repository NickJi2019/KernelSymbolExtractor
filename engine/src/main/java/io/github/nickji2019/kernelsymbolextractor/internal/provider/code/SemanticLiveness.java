package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics;
import java.util.*;

/** Conservative register liveness over instructions already observed by one leaf evaluation. */
final class SemanticLiveness {
    static final long ALL = (1L << InstructionSemantics.REGISTER_COUNT) - 1;
    private static final long ROOTS = (1L << 31) | (1L << 37) | (1L << 43)
            | (1L << InstructionSemantics.TPIDR_EL1) | (1L << InstructionSemantics.TPIDR_EL2);
    private record Flow(long uses, long defines, List<Long> successors) {}
    private final Map<Long, Flow> flows = new HashMap<>();
    private final Map<Long, Long> live = new HashMap<>();
    private final Map<Long, Set<Long>> predecessors = new HashMap<>();
    private final Runnable checkpoint;

    SemanticLiveness(Runnable checkpoint) {
        this.checkpoint = checkpoint;
    }

    long at(long pc) { return live.getOrDefault(pc, ALL); }

    long observe(long pc, List<InstructionSemantics.Operation> operations) {
        if (!flows.containsKey(pc)) {
            Flow flow = describe(pc, operations);
            flows.put(pc, flow);
            for (long successor : flow.successors)
                predecessors.computeIfAbsent(successor, ignored -> new HashSet<>()).add(pc);
            ArrayDeque<Long> pending = new ArrayDeque<>();
            Set<Long> queued = new HashSet<>();
            // Start at local uses, not ALL: an observed use-free cycle must not
            // keep a register alive merely by circulating its previous upper bound.
            // Unknown successors still contribute ALL during propagation.
            for (var entry : flows.entrySet()) {
                live.put(entry.getKey(), ROOTS | entry.getValue().uses);
                pending.add(entry.getKey());
                queued.add(entry.getKey());
            }
            while (!pending.isEmpty()) {
                checkpoint.run();
                long at = pending.removeFirst();
                queued.remove(at);
                Flow current = flows.get(at);
                long after = 0;
                for (long successor : current.successors)
                    after |= live.getOrDefault(successor, ALL);
                long before = ROOTS | current.uses | (after & ~current.defines);
                if (before == live.get(at)) continue;
                live.put(at, before);
                for (long predecessor : predecessors.getOrDefault(at, Set.of()))
                    if (queued.add(predecessor)) pending.add(predecessor);
            }
        }
        return live.get(pc);
    }

    private static Flow describe(long pc, List<InstructionSemantics.Operation> operations) {
        long uses = 0, defines = 0;
        List<Long> successors = List.of(pc + 4);
        for (var operation : operations) {
            // Calls/returns have implicit ABI reads; traps and waits have unresolved continuations.
            switch (operation.kind()) {
                case CALL, INDIRECT_CALL, RETURN, TRAP, WAIT_FOR_EVENT -> {
                    return new Flow(ALL, 0, List.of());
                }
                default -> {}
            }
            for (var input : operation.inputs())
                if (input.space() == InstructionSemantics.Space.REGISTER)
                    uses |= (1L << input.id()) & ~defines;
            var output = operation.output();
            if (output != null && output.space() == InstructionSemantics.Space.REGISTER
                    && output.byteOffset() == 0) {
                boolean atomic = switch (operation.kind()) {
                    case STORE_EXCLUSIVE, ATOMIC_COMPARE_EXCHANGE, ATOMIC_SET, ATOMIC_CLEAR, ATOMIC_ADD -> true;
                    default -> false;
                };
                boolean flag = output.id() >= 32 && output.id() <= 35
                        || output.id() >= 38 && output.id() <= 42;
                if (output.size() == 8 || flag && output.size() == 1 || atomic)
                    defines |= 1L << output.id();
            }
            if (operation.kind() == InstructionSemantics.Kind.BRANCH)
                successors = List.of(operation.inputs().get(0).id());
            else if (operation.kind() == InstructionSemantics.Kind.CONDITIONAL_BRANCH)
                successors = List.of(operation.inputs().get(0).id(), pc + 4);
        }
        return new Flow(uses, defines, successors);
    }
}
