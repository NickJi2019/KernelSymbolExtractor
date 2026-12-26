/*
 * Validates extraction requests against structural and complexity limits.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CheckedExpression;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;

import java.util.*;

/** Pure request rules used before provider execution and public report construction. */
public final class RequestContractValidator {
    public static final Limits REPORT_LIMITS =
            new Limits(
                    Integer.MAX_VALUE,
                    Integer.MAX_VALUE,
                    Long.MAX_VALUE,
                    Integer.MAX_VALUE,
                    Integer.MAX_VALUE,
                    Integer.MAX_VALUE,
                    Integer.MAX_VALUE);
    private static final StableCode LIMIT = new StableCode("object.limit");
    private static final StableCode INVALID = new StableCode("request.invalid");

    /** Validates an extraction request while invoking a checkpoint during bounded traversal. */
    private RequestContractValidator() {}

    /** Returns the stable validation failure code, or null when the request is valid. */
    public static StableCode validate(ExtractionRequestSet request, Limits limits) {
        return validate(request, limits, () -> {});
    }

    /**
     * Validates request shape, dependency ordering and expression references with cancellation
     * checkpoints.
     */
    static StableCode validate(ExtractionRequestSet request, Limits limits, Runnable checkpoint) {
        if (request == null || limits == null || checkpoint == null) return INVALID;
        if (request.facts().size() > limits.facts()) return LIMIT;
        Set<String> keys = new LinkedHashSet<>();
        for (FactRequirement fact : request.facts()) {
            checkpoint.run();
            keys.add(fact.key());
        }
        Map<String, Set<String>> dependencies = new HashMap<>();
        long total = 0;
        for (FactRequirement fact : request.facts()) {
            checkpoint.run();
            if (fact.probes().isEmpty() || fact.probes().size() > limits.probesPerFact())
                return LIMIT;
            Set<ProbeSpec> uniqueProbes = new HashSet<>();
            for (ProbeSpec probe : fact.probes()) {
                checkpoint.run();
                if (!uniqueProbes.add(probe)) return new StableCode("request.duplicate_probe");
            }
            try {
                total = Math.addExact(total, fact.probes().size());
            } catch (ArithmeticException overflow) {
                return LIMIT;
            }
            if (total > limits.totalProbes()) return LIMIT;
            if (fact.verification() instanceof VerificationPolicy.AllowIndependentRecipes policy
                    && policy.minimum() > limits.probesPerFact()) return LIMIT;
            Set<String> refs = new LinkedHashSet<>();
            for (ProbeSpec probe : fact.probes()) {
                if (probe instanceof ProbeSpec.MemberOffset member) {
                    if (!(fact.valueType() instanceof FactValueType.OffsetType type)
                            || type.offsetBase() != OffsetBase.STRUCT_MEMBER
                            || member.memberPath().size() > limits.btfDepth()) return INVALID;
                } else if (probe instanceof ProbeSpec.BtfMemberOffset member) {
                    if (!(fact.valueType() instanceof FactValueType.OffsetType type)
                            || type.offsetBase() != OffsetBase.STRUCT_MEMBER
                            || member.memberPath().isEmpty()
                            || member.memberPath().size() > limits.btfDepth()) return INVALID;
                } else if (probe instanceof ProbeSpec.BtfTypeSize) {
                    if (!(fact.valueType() instanceof FactValueType.OffsetType type)
                            || type.offsetBase() != OffsetBase.TYPE_SIZE) return INVALID;
                } else if (probe instanceof ProbeSpec.BtfEnumValue) {
                    if (!(fact.valueType() instanceof FactValueType.SignedType)) return INVALID;
                } else if (probe instanceof ProbeSpec.SymbolAddress symbol) {
                    if (!(fact.valueType() instanceof FactValueType.AddressType type)
                            || type.addressSpace() != symbol.requestedSpace()) return INVALID;
                } else if (probe instanceof ProbeSpec.SymbolNeighbor) {
                    if (!(fact.valueType() instanceof FactValueType.SymbolNeighborType))
                        return INVALID;
                } else if (probe instanceof ProbeSpec.BtfStructLayout) {
                    if (!(fact.valueType() instanceof FactValueType.StructLayoutType))
                        return INVALID;
                } else if (probe instanceof ProbeSpec.InitializedObject) {
                    if (!(fact.valueType() instanceof FactValueType.InitializedObjectType))
                        return INVALID;
                } else if (probe instanceof ProbeSpec.DerivedExpression expression) {
                    if (references(expression.expression(), limits, refs, checkpoint) != null)
                        return INVALID;
                }
            }
            for (String reference : refs) {
                checkpoint.run();
                if (!keys.contains(reference)) return new StableCode("dependency.missing");
            }
            dependencies.put(fact.key(), refs);
        }
        return dependencyOrder(keys, dependencies, limits.expressionDepth(), checkpoint);
    }

    /** Checks dependency graph ordering and depth constraints for the requested fact keys. */
    private static StableCode dependencyOrder(
            Set<String> keys, Map<String, Set<String>> graph, int maxDepth, Runnable checkpoint) {
        Map<String, Integer> states = new HashMap<>();
        Map<String, Long> longest = new HashMap<>();
        ArrayDeque<DependencyFrame> pending = new ArrayDeque<>();
        for (String root : keys) {
            checkpoint.run();
            if (states.getOrDefault(root, 0) == 2) continue;
            states.put(root, 1);
            pending.push(new DependencyFrame(root, 1, graph));
            while (!pending.isEmpty()) {
                checkpoint.run();
                DependencyFrame frame = pending.peek();
                if (frame.dependencies.hasNext()) {
                    String dependency = frame.dependencies.next();
                    int state = states.getOrDefault(dependency, 0);
                    if (state == 1) return new StableCode("dependency.cycle");
                    if (state == 2) {
                        long pathDepth;
                        try {
                            pathDepth = Math.addExact(frame.depth, longest.get(dependency));
                        } catch (ArithmeticException overflow) {
                            return LIMIT;
                        }
                        if (pathDepth > maxDepth) return LIMIT;
                        long dependencyDepth;
                        try {
                            dependencyDepth = Math.addExact(1L, longest.get(dependency));
                        } catch (ArithmeticException overflow) {
                            return LIMIT;
                        }
                        frame.longest = Math.max(frame.longest, dependencyDepth);
                    } else {
                        if (frame.depth >= maxDepth) return LIMIT;
                        states.put(dependency, 1);
                        pending.push(new DependencyFrame(dependency, frame.depth + 1, graph));
                    }
                } else {
                    longest.put(frame.key, frame.longest);
                    states.put(frame.key, 2);
                    pending.pop();
                    if (!pending.isEmpty()) {
                        DependencyFrame parent = pending.peek();
                        long dependencyDepth;
                        try {
                            dependencyDepth = Math.addExact(1L, frame.longest);
                        } catch (ArithmeticException overflow) {
                            return LIMIT;
                        }
                        parent.longest = Math.max(parent.longest, dependencyDepth);
                    }
                }
            }
        }
        return null;
    }

    /**
     * Collects and validates fact references in a checked expression under node and depth limits.
     */
    private static StableCode references(
            CheckedExpression root, Limits limits, Set<String> result, Runnable checkpoint) {
        ArrayDeque<Frame> pending = new ArrayDeque<>();
        Set<CheckedExpression> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        pending.add(new Frame(root, 1));
        long nodes = 0;
        while (!pending.isEmpty()) {
            checkpoint.run();
            Frame frame = pending.removeLast();
            CheckedExpression node = frame.expression();
            if (!seen.add(node)) continue;
            try {
                nodes = Math.addExact(nodes, 1);
            } catch (ArithmeticException overflow) {
                return LIMIT;
            }
            if (nodes > limits.expressionNodes() || frame.depth() > limits.expressionDepth())
                return LIMIT;
            if (node instanceof CheckedExpression.Reference ref) {
                result.add(ref.key());
                if (result.size() > limits.evidenceDependencies()) return LIMIT;
            } else if (node instanceof CheckedExpression.ShiftLeft shift)
                pending.add(new Frame(shift.value(), frame.depth() + 1));
            else if (node instanceof CheckedExpression.ShiftRight shift)
                pending.add(new Frame(shift.value(), frame.depth() + 1));
            else if (node instanceof CheckedExpression.Add add) {
                pending.add(new Frame(add.right(), frame.depth() + 1));
                pending.add(new Frame(add.left(), frame.depth() + 1));
            } else if (node instanceof CheckedExpression.Subtract sub) {
                pending.add(new Frame(sub.right(), frame.depth() + 1));
                pending.add(new Frame(sub.left(), frame.depth() + 1));
            } else if (node instanceof CheckedExpression.Multiply mul) {
                pending.add(new Frame(mul.right(), frame.depth() + 1));
                pending.add(new Frame(mul.left(), frame.depth() + 1));
            } else if (node instanceof CheckedExpression.BitAnd and) {
                pending.add(new Frame(and.right(), frame.depth() + 1));
                pending.add(new Frame(and.left(), frame.depth() + 1));
            }
        }
        return null;
    }

    /** Sets the maximum sizes and nesting depths accepted by request validation. */
    public record Limits(
            int facts,
            int probesPerFact,
            long totalProbes,
            int btfDepth,
            int expressionNodes,
            int expressionDepth,
            int evidenceDependencies) {
        /** Rejects nonpositive or otherwise unsupported request validation limits. */
        public Limits {
            if (facts < 1
                    || probesPerFact < 1
                    || totalProbes < 1
                    || btfDepth < 1
                    || expressionNodes < 1
                    || expressionDepth < 1
                    || evidenceDependencies < 1) throw new IllegalArgumentException("limits");
        }
    }

    /** Stores one pending fact and traversal depth while walking dependency edges. */
    private static final class DependencyFrame {
        final String key;
        final long depth;
        final java.util.Iterator<String> dependencies;
        long longest = 1;

        /** Initializes a dependency traversal frame with its key, depth and graph. */
        DependencyFrame(String key, long depth, Map<String, Set<String>> graph) {
            this.key = key;
            this.depth = depth;
            this.dependencies = graph.getOrDefault(key, Set.of()).iterator();
        }
    }

    /** Stores an expression node and its depth for iterative validation. */
    private record Frame(CheckedExpression expression, long depth) {}
}
