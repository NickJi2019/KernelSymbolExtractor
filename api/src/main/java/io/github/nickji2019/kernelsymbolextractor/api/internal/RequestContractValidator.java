package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Pure request rules used before provider execution and public report construction. */
public final class RequestContractValidator {
    private RequestContractValidator() {}
    private static final StableCode LIMIT = new StableCode("object.limit");
    private static final StableCode INVALID = new StableCode("request.invalid");
    public record Limits(int facts, int probesPerFact, int totalProbes, int btfDepth,
            int expressionNodes, int expressionDepth, int evidenceDependencies) {
        public Limits {
            if (facts < 1 || probesPerFact < 1 || totalProbes < 1 || btfDepth < 1
                    || expressionNodes < 1 || expressionDepth < 1 || evidenceDependencies < 1)
                throw new IllegalArgumentException("limits");
        }
    }
    public static final Limits REPORT_LIMITS = new Limits(ReportContractLimits.FACTS,
            ReportContractLimits.PROBES_PER_FACT, ReportContractLimits.PROVIDER_OBSERVATIONS,
            ReportContractLimits.BTF_NESTING_DEPTH, ReportContractLimits.EXPRESSION_NODES,
            ReportContractLimits.EXPRESSION_DEPTH,
            ReportContractLimits.EVIDENCE_DEPENDENCIES);

    public static StableCode validate(ExtractionRequestSet request, Limits limits) {
        if (request == null || limits == null) return INVALID;
        if (request.facts().size() > limits.facts()) return LIMIT;
        Set<String> keys = new LinkedHashSet<>();
        for (FactRequirement fact : request.facts()) keys.add(fact.key());
        Map<String, Set<String>> dependencies = new HashMap<>();
        long total = 0;
        for (FactRequirement fact : request.facts()) {
            if (fact.probes().isEmpty() || fact.probes().size() > limits.probesPerFact()) return LIMIT;
            if (new HashSet<>(fact.probes()).size() != fact.probes().size())
                return new StableCode("request.duplicate_probe");
            total += fact.probes().size();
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
                    if (!(fact.valueType() instanceof FactValueType.SymbolNeighborType)) return INVALID;
                } else if (probe instanceof ProbeSpec.BtfStructLayout) {
                    if (!(fact.valueType() instanceof FactValueType.StructLayoutType)) return INVALID;
                } else if (probe instanceof ProbeSpec.InitializedObject) {
                    if (!(fact.valueType() instanceof FactValueType.InitializedObjectType)) return INVALID;
                } else if (probe instanceof ProbeSpec.DerivedExpression expression) {
                    if (references(expression.expression(), limits, refs) != null) return INVALID;
                }
            }
            if (!keys.containsAll(refs)) return new StableCode("dependency.missing");
            dependencies.put(fact.key(), refs);
        }
        Map<String, Integer> states = new HashMap<>(), longest = new HashMap<>();
        for (String key : keys) {
            StableCode issue = visit(key, 1, dependencies, states, longest, limits.expressionDepth());
            if (issue != null) return issue;
        }
        return null;
    }

    private static StableCode visit(String key, int depth, Map<String, Set<String>> dependencies,
            Map<String, Integer> states, Map<String, Integer> longest, int maxDepth) {
        if (depth > maxDepth) return LIMIT;
        int state = states.getOrDefault(key, 0);
        if (state == 1) return new StableCode("dependency.cycle");
        if (state == 2) return depth + longest.get(key) - 1 > maxDepth ? LIMIT : null;
        states.put(key, 1);
        int length = 1;
        for (String dependency : dependencies.getOrDefault(key, Set.of())) {
            StableCode issue = visit(dependency, depth + 1, dependencies, states, longest, maxDepth);
            if (issue != null) return issue;
            length = Math.max(length, 1 + longest.get(dependency));
        }
        longest.put(key, length);
        states.put(key, 2);
        return null;
    }

    private record Frame(CheckedExpression expression, int depth) {}
    private static StableCode references(CheckedExpression root, Limits limits, Set<String> result) {
        ArrayDeque<Frame> pending = new ArrayDeque<>();
        Set<CheckedExpression> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        pending.add(new Frame(root, 1));
        int nodes = 0;
        while (!pending.isEmpty()) {
            Frame frame = pending.removeLast();
            if (++nodes > limits.expressionNodes() || frame.depth() > limits.expressionDepth()) return LIMIT;
            CheckedExpression node = frame.expression();
            if (!seen.add(node)) continue;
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
}
