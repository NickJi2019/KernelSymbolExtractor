package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics;
import java.util.*;
import java.util.function.LongFunction;
import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics.*;

/** Static leads only. Calls have a possible continuation, never an assumed semantic summary. */
final class LocalTargetSearch {
    private final Map<Long, List<Operation>> code = new LinkedHashMap<>();
    private final Map<Long, Set<Long>> predecessors = new HashMap<>();
    private final Map<Long, Integer> distance = new HashMap<>();
    private final Map<Long, Integer> preferredDistance = new HashMap<>();
    private final Runnable checkpoint;
    private final long end;
    private final int width, readDepth;
    private final LongFunction<List<Operation>> decode;
    private final Set<Long> leads = new LinkedHashSet<>(), linkReturns = new LinkedHashSet<>();
    private final Map<Long, Integer> linkReturnDistance = new HashMap<>();
    private final Set<Long> remaining = new LinkedHashSet<>(), preferredRemaining = new LinkedHashSet<>();
    private final Map<Long, Integer> remainingDistance = new HashMap<>();

    LocalTargetSearch(long entry, long end, int width, int readDepth,
                      LongFunction<List<Operation>> decode, Runnable checkpoint) {
        this.checkpoint = checkpoint;
        this.end = end;
        this.width = width;
        this.readDepth = readDepth;
        this.decode = decode;
        include(entry);
    }

    /** A resolved dynamic edge can enter code outside the original static graph. */
    void include(long entry) {
        if (code.containsKey(entry)) return;
        ArrayDeque<Long> pending = new ArrayDeque<>();
        Set<Long> seen = new LinkedHashSet<>();
        pending.add(entry);
        while (!pending.isEmpty()) {
            checkpoint.run();
            long pc = pending.removeFirst();
            if (pc < 0 || pc > end - 16 || (pc & 3) != 0 || code.containsKey(pc) || !seen.add(pc)) continue;
            List<Operation> operations = decode.apply(pc);
            if (operations == null) continue;
            code.put(pc, operations);
            List<Long> successors = List.of(pc + 4);
            for (Operation op : operations) {
                if (op.kind() == Kind.BRANCH) successors = List.of(op.inputs().get(0).id());
                else if (op.kind() == Kind.CONDITIONAL_BRANCH)
                    successors = List.of(pc + 4, op.inputs().get(0).id());
                else if (op.kind() == Kind.RETURN || op.kind() == Kind.TRAP) successors = List.of();
            }
            for (long next : successors) {
                predecessors.computeIfAbsent(next, ignored -> new LinkedHashSet<>()).add(pc);
                pending.add(next);
            }
        }
        Set<Long> targets = new LinkedHashSet<>(), preferred = new LinkedHashSet<>();
        for (long pc : seen) {
            List<Operation> operations = code.get(pc);
            if (operations == null) continue;
            for (int i = 0; i < operations.size(); i++) {
                Operation op = operations.get(i);
                if (width == 0) {
                    if (op.kind() == Kind.RETURN) { targets.add(pc); preferred.add(pc); }
                    continue;
                }
                // A register dispatch and a write to LR are leads, never load witnesses.
                if (op.kind() == Kind.RETURN) {
                    if (returnsViaLink(operations, i)) linkReturns.add(pc);
                    else targets.add(pc);
                }
                if (writesLink(op)) targets.add(pc);
                // An explicitly interpreted call may contain the local event. It is a lead,
                // never evidence or a promise that the call returns.
                if (op.kind() == Kind.CALL || op.kind() == Kind.INDIRECT_CALL) targets.add(pc);
                if (op.kind() != Kind.LOAD || op.output().size() != width) continue;
                targets.add(pc);
                if (1 + depth(pc, i, op.inputs().get(0), new HashSet<>()) >= readDepth)
                    preferred.add(pc);
            }
        }
        leads.addAll(targets);
        distance.clear();
        distances(leads, distance);
        linkReturnDistance.clear();
        remainingDistance.clear();
        preferredDistance.clear();
        remaining.addAll(targets); preferredRemaining.addAll(preferred);
        distances(remaining, remainingDistance);
        distances(preferredRemaining, preferredDistance);
    }

    private static boolean writesLink(Operation op) {
        Node out = op.output();
        return out != null && out.space() == Space.REGISTER && out.id() == 30;
    }

    /** SLEIGH may copy the return register into the PC before emitting RETURN. */
    private static boolean returnsViaLink(List<Operation> operations, int index) {
        Node source = operations.get(index).inputs().get(0);
        for (int i = index - 1; i >= 0; i--) {
            Operation op = operations.get(i);
            if (!source.equals(op.output())) continue;
            if (op.kind() != Kind.COPY) return false;
            source = op.inputs().get(0);
        }
        return source.space() == Space.REGISTER && source.id() == 30;
    }

    private record Definition(long pc, int before, Space space, long id) {}

    /** Follow local reaching definitions until a join, call or cycle; unknown shape stays a lead. */
    private int depth(long pc, int before, Node node, Set<Definition> active) {
        checkpoint.run();
        if (node.space() != Space.REGISTER && node.space() != Space.TEMPORARY) return 0;
        Definition key = new Definition(pc, before, node.space(), node.id());
        if (!active.add(key)) return 0;
        try {
            List<Operation> operations = code.getOrDefault(pc, List.of());
            for (int i = before - 1; i >= 0; i--) {
                Operation op = operations.get(i);
                if (op.kind() == Kind.CALL || op.kind() == Kind.INDIRECT_CALL) return 0;
                Node output = op.output();
                if (output == null || output.space() != node.space() || output.id() != node.id()) continue;
                int parent = 0;
                for (Node input : op.inputs()) parent = Math.max(parent, depth(pc, i, input, active));
                return parent + (op.kind() == Kind.LOAD ? 1 : 0);
            }
            Set<Long> incoming = predecessors.getOrDefault(pc, Set.of());
            if (node.space() != Space.REGISTER || incoming.size() != 1) return 0;
            long prior = incoming.iterator().next();
            return depth(prior, code.getOrDefault(prior, List.of()).size(), node, active);
        } finally { active.remove(key); }
    }

    private void distances(Set<Long> targets, Map<Long, Integer> result) {
        ArrayDeque<Long> pending = new ArrayDeque<>(targets);
        targets.forEach(pc -> result.put(pc, 0));
        while (!pending.isEmpty()) {
            checkpoint.run();
            long pc = pending.removeFirst();
            for (long prior : predecessors.getOrDefault(pc, Set.of()))
                if (result.putIfAbsent(prior, result.get(pc) + 1) == null) pending.add(prior);
        }
    }

    long priority(long pc) {
        Integer preferred = preferredDistance.get(pc);
        if (preferred != null) return preferred;
        return (1L << 32) + remainingDistance.getOrDefault(pc, Integer.MAX_VALUE);
    }

    void observed(long pc) {
        if (!remaining.remove(pc)) return;
        preferredRemaining.remove(pc);
        preferredDistance.clear(); remainingDistance.clear();
        distances(preferredRemaining, preferredDistance);
        distances(remaining, remainingDistance);
    }

    boolean hasTarget(long pc, boolean constantLink) {
        if (distance.containsKey(pc)) return true;
        if (!constantLink || linkReturns.isEmpty()) return false;
        if (linkReturnDistance.isEmpty()) distances(linkReturns, linkReturnDistance);
        return linkReturnDistance.containsKey(pc);
    }
}
