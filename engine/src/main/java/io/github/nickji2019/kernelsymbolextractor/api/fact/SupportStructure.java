/*
 * Implements cycle-safe equality and hashing for recursive support evidence graphs.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;

import java.util.*;

/** Iterative structural equality and hashing for support graphs, including dependency links. */
final class SupportStructure {
    /** Prevents construction of the static support-graph utility. */
    private SupportStructure() {}

    /** Compares support observations by their metadata and graph children. */
    static boolean equals(SupportObservation left, Object other) {
        return graphEquals(left, other);
    }

    /** Compares recursive support graphs without recursion on the Java call stack. */
    static boolean graphEquals(Object left, Object other) {
        return graphEquals(left, other, () -> {});
    }

    /** Compares support graphs while invoking a cancellation checkpoint during traversal. */
    static boolean graphEquals(Object left, Object other, Runnable checkpoint) {
        if (left == other) return true;
        ArrayDeque<Pair> pending = new ArrayDeque<>();
        IdentityHashMap<Object, IdentityHashMap<Object, Boolean>> seen = new IdentityHashMap<>();
        pending.push(new Pair(left, other));
        while (!pending.isEmpty()) {
            checkpoint.run();
            Pair pair = pending.pop();
            Object a = pair.left(), b = pair.right();
            if (a == b) continue;
            if (a == null || b == null) return false;
            if (a instanceof List<?> x) {
                if (!(b instanceof List<?> y) || x.size() != y.size()) return false;
                for (int index = x.size() - 1; index >= 0; index--)
                    pending.push(new Pair(x.get(index), y.get(index)));
                continue;
            }
            if (a instanceof Optional<?> x) {
                if (!(b instanceof Optional<?> y) || x.isPresent() != y.isPresent()) return false;
                if (x.isPresent()) pending.push(new Pair(x.get(), y.get()));
                continue;
            }
            if (a.getClass() != b.getClass()) return false;
            IdentityHashMap<Object, Boolean> rights =
                    seen.computeIfAbsent(a, ignored -> new IdentityHashMap<>());
            if (rights.put(b, Boolean.TRUE) != null) continue;
            Object[] leftComponents = components(a);
            if (leftComponents != null) {
                Object[] rightComponents = components(b);
                if (rightComponents == null || leftComponents.length != rightComponents.length)
                    return false;
                for (int index = leftComponents.length - 1; index >= 0; index--) {
                    Object leftValue = leftComponents[index];
                    Object rightValue = rightComponents[index];
                    pending.push(new Pair(leftValue, rightValue));
                }
            } else if (!a.equals(b)) return false;
        }
        return true;
    }

    /** Computes a support-observation hash that accounts for graph content. */
    static int hash(SupportObservation value) {
        return graphHash(value, () -> {});
    }

    /** Computes a graph hash while checking the supplied cancellation checkpoint. */
    static int graphHash(Object root, Runnable checkpoint) {
        if (root == null) return 0;
        IdentityHashMap<Object, Integer> hashes = new IdentityHashMap<>();
        IdentityHashMap<Object, Boolean> active = new IdentityHashMap<>();
        ArrayDeque<Frame> pending = new ArrayDeque<>();
        pending.push(new Frame(root, false));
        while (!pending.isEmpty()) {
            checkpoint.run();
            Frame frame = pending.pop();
            Object value = frame.value();
            if (value == null || hashes.containsKey(value)) continue;
            if (frame.expanded()) {
                active.remove(value);
                hashes.put(value, valueHash(value, hashes));
                continue;
            }
            if (active.put(value, Boolean.TRUE) != null) continue;
            pending.push(new Frame(value, true));
            for (Object child : children(value))
                if (child != null && !hashes.containsKey(child))
                    pending.push(new Frame(child, false));
        }
        return hashes.getOrDefault(root, 0);
    }

    /** Returns the child nodes exposed by a supported graph value. */
    private static List<?> children(Object value) {
        if (value instanceof Optional<?> x) return x.<List<?>>map(List::of).orElseGet(List::of);
        if (value instanceof List<?> x) return x;
        Object[] components = components(value);
        return components == null ? List.of() : Arrays.asList(components);
    }

    /** Computes a value hash using previously computed identity-based graph hashes. */
    private static int valueHash(Object value, IdentityHashMap<Object, Integer> hashes) {
        if (value instanceof Optional<?> x) return x.map(v -> childHash(v, hashes)).orElse(0);
        if (value instanceof List<?> x) {
            int hash = 1;
            for (Object item : x) hash = 31 * hash + childHash(item, hashes);
            return hash;
        }
        Object[] components = components(value);
        if (components != null) {
            int hash = 0;
            for (Object component : components) hash = 31 * hash + childHash(component, hashes);
            return hash;
        }
        return value.hashCode();
    }

    /** Components of model records in deep support graphs, in declared record order. */
    private static Object[] components(Object value) {
        if (value instanceof ProbeSpec.SymbolNeighbor x)
            return new Object[] {x.target(), x.space(), x.direction(), x.filter()};
        if (value instanceof ProbeSpec.BtfStructLayout x) return new Object[] {x.typeName()};
        if (value instanceof ProbeSpec.InitializedObject x)
            return new Object[] {x.symbolName(), x.typeName()};
        if (value instanceof ProbeSpec.MemberOffset x)
            return new Object[] {x.typeName(), x.memberPath()};
        if (value instanceof SymbolFilter x) return new Object[] {x.category(), x.rawLetters()};
        if (value instanceof SupportObservation x)
            return new Object[] {
                x.query(),
                x.value(),
                x.method(),
                x.location(),
                x.source(),
                x.supports(),
                x.dependencyLink()
            };
        if (value instanceof DependencyLink x) return new Object[] {x.query(), x.candidate()};
        if (value instanceof ValueCandidate<?> x)
            return new Object[] {x.value(), x.evidenceLevel(), x.policySatisfied(), x.evidence()};
        if (value instanceof FactResult<?> x)
            return new Object[] {
                x.state(),
                x.complete(),
                x.candidates(),
                x.attempts(),
                x.diagnostics(),
                x.supportingFacts(),
                x.recoveredCandidates()
            };
        if (value instanceof SupportingFact<?> x) return new Object[] {x.query(), x.result()};
        if (value instanceof FactQuery.MemberOffset x)
            return new Object[] {x.scope(), x.typeName(), x.memberPath(), x.verification()};
        if (value instanceof FactQuery.TypeSize x)
            return new Object[] {x.scope(), x.typeName(), x.verification()};
        if (value instanceof FactQuery.StructLayout x)
            return new Object[] {x.scope(), x.typeName(), x.verification()};
        if (value instanceof FactQuery.EnumValue x)
            return new Object[] {x.scope(), x.typeName(), x.memberName(), x.verification()};
        if (value instanceof FactQuery.SymbolLookup x)
            return new Object[] {
                x.scope(), x.symbolName(), x.addressSpace(), x.filter(), x.verification()
            };
        if (value instanceof FactQuery.SymbolNeighbor x)
            return new Object[] {
                x.scope(), x.target(), x.addressSpace(), x.direction(), x.filter(), x.verification()
            };
        if (value instanceof FactQuery.InitializedObject x)
            return new Object[] {x.scope(), x.symbolName(), x.typeName(), x.verification()};
        if (value instanceof FactValue.StructLayoutValue x) return new Object[] {x.layout()};
        if (value instanceof FactValue.InitializedObjectValue x)
            return new Object[] {x.symbolName(), x.typeName(), x.textRelativeOffset(), x.value()};
        if (value instanceof FactValue.SymbolNeighborValue x)
            return new Object[] {x.address(), x.addressSpace(), x.aliases()};
        if (value instanceof FactValue.SymbolNeighborValue.Alias x)
            return new Object[] {x.name(), x.category(), x.rawType(), x.size()};
        if (value instanceof EvidenceLocation.InitializedObject x)
            return new Object[] {
                x.symbolName(),
                x.typeName(),
                x.symbolTextOffset(),
                x.textImageOffset(),
                x.imageByteOffset(),
                x.effectiveImageByteCount(),
                x.objectByteSize()
            };
        if (value instanceof EvidenceLocation.ArtifactByteRange x)
            return new Object[] {x.offset(), x.length()};
        if (value instanceof EvidenceLocation.FunctionOffset x)
            return new Object[] {
                x.symbolName(),
                x.functionStart(),
                x.addressSpace(),
                x.instructionOffset(),
                x.byteLength()
            };
        if (value instanceof EvidenceLocation.LiveRecord x) return new Object[] {x.recordIndex()};
        if (value instanceof EvidenceLocation.Derived x) return new Object[] {x.key()};
        if (value instanceof LayoutType.IntegerType x)
            return new Object[] {x.widthBits(), x.signed()};
        if (value instanceof LayoutType.PointerType) return new Object[0];
        if (value instanceof LayoutType.ArrayType x)
            return new Object[] {x.elementType(), x.count()};
        if (value instanceof LayoutType.StructType x)
            return new Object[] {x.name(), x.byteSize(), x.members()};
        if (value instanceof LayoutType.UnsupportedType x) return new Object[] {x.reason()};
        if (value instanceof LayoutMember x)
            return new Object[] {x.name(), x.byteOffset(), x.bitWidth(), x.type()};
        if (value instanceof InitializedValue.IntegerValue x)
            return new Object[] {x.bits(), x.widthBits(), x.signed()};
        if (value instanceof InitializedValue.PointerValue x)
            return new Object[] {x.bits(), x.space()};
        if (value instanceof InitializedValue.ArrayValue x)
            return new Object[] {x.elementType(), x.elements()};
        if (value instanceof InitializedValue.StructValue x)
            return new Object[] {x.typeName(), x.byteSize(), x.members()};
        if (value instanceof MemberResult x) return new Object[] {x.layout(), x.read()};
        if (value instanceof MemberResult.Value x) return new Object[] {x.value()};
        if (value instanceof MemberResult.Unsupported x) return new Object[] {x.reason()};
        if (value instanceof MemberResult.Unavailable x) return new Object[] {x.reason()};
        if (value instanceof MemberResult.Invalid x) return new Object[] {x.reason()};
        return null;
    }

    /** Returns a child hash from the graph hash table or value hash. */
    private static int childHash(Object value, IdentityHashMap<Object, Integer> hashes) {
        return value == null ? 0 : hashes.getOrDefault(value, 0);
    }

    /** Stores a pair of graph nodes awaiting comparison. */
    private record Pair(Object left, Object right) {}

    /** Stores a graph node and whether its children have been expanded. */
    private record Frame(Object value, boolean expanded) {}
}
