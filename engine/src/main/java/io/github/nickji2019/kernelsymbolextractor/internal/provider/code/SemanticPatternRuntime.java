/*
 * Evaluates code-rule patterns over lifted instruction semantics and produces witnesses with
 * explicit coverage status.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.*;
import java.util.*;
import java.math.BigInteger;

/** One path/value interpreter for every rule. Target names never select an algorithm. */
final class SemanticPatternRuntime {
    /**
     * Classifies symbolic values tracked by the interpreter, including constants, roots, addresses,
     * and unknown values.
     */
    private enum Form {
        UNKNOWN,
        ROOT,
        STACK,
        CONTINUATION,
        CONSTANT,
        ADDRESS,
        LOAD,
        SUBTRACT,
        ZEXT,
        SEXT,
        SHIFT,
        OR,
        CONDITION,
        COMPARE,
        BORROW,
        SELECT,
        PAIR,
        AND,
        ADD,
        RIGHT_SHIFT,
        TRUNCATE,
        XOR,
        BOOLEAN_AND,
        BOOLEAN_OR,
        BOOLEAN_NOT,
        EXCLUSIVE_MONITOR,
        SCALE,
        PROJECTED,
        UNSIGNED_QUOTIENT
    }

    /**
     * Represents an interpreted value with its width, operands, identity, originating site, and
     * expression depth.
     */
    private static final class Value {
        final Form form;
        final int width, depth;
        final long bits, identity, site;
        final Value a, b;
        private final int hash;
        Value(Form form, int width, long bits, Value a, Value b, long identity, long site, int depth) {
            this.form = form; this.width = width; this.bits = bits; this.a = a; this.b = b;
            this.identity = identity; this.site = site; this.depth = depth;
            int h = 31 * form.ordinal() + width;
            h = 31 * h + Long.hashCode(bits); h = 31 * h + Objects.hashCode(a);
            h = 31 * h + Objects.hashCode(b); h = 31 * h + Long.hashCode(identity);
            h = 31 * h + Long.hashCode(site); hash = 31 * h + depth;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Value v) || hash != v.hash) return false;
            return form == v.form && width == v.width && bits == v.bits && identity == v.identity
                    && site == v.site && depth == v.depth && Objects.equals(a, v.a) && Objects.equals(b, v.b);
        }
    }

    private static final Value UNKNOWN = new Value(Form.UNKNOWN, 0, 0, null, null, 0, 0, 0);

    /** Reuses a raw evidence-bearing key only for the same pure computation. */
    private static Value existingConditionKey(Map<Value, Boolean> conditions, Value candidate) {
        if (conditions.containsKey(candidate)) return candidate;
        var compared = new IdentityHashMap<Value, IdentityHashMap<Value, Boolean>>();
        for (var entry : orderedConditions(conditions))
            if (sameConditionValue(entry.getKey(), candidate, compared)) return entry.getKey();
        return candidate;
    }

    private static boolean sameConditionValue(Value left, Value right,
            IdentityHashMap<Value, IdentityHashMap<Value, Boolean>> compared) {
        if (left == UNKNOWN || right == UNKNOWN) return false;
        if (left == right) return true;
        if (left == null || right == null || left.form != right.form || left.width != right.width
                || left.bits != right.bits || left.identity != right.identity) return false;
        boolean pure = switch (left.form) {
            case ADDRESS, SUBTRACT, ZEXT, SEXT, SHIFT, OR, CONDITION, COMPARE, BORROW,
                    SELECT, PAIR, AND, ADD, RIGHT_SHIFT, TRUNCATE, XOR,
                    BOOLEAN_AND, BOOLEAN_OR, BOOLEAN_NOT, SCALE -> true;
            default -> false;
        };
        // Reads, roots, continuations and exclusive/opaque tokens keep exact provenance.
        if (!pure) return left.equals(right);
        var matches = compared.computeIfAbsent(left, ignored -> new IdentityHashMap<>());
        Boolean old = matches.get(right);
        if (old != null) return old;
        boolean same = sameConditionValue(left.a, right.a, compared)
                && sameConditionValue(left.b, right.b, compared);
        matches.put(right, same);
        return same;
    }

    /** Stores a width-qualified value for a tracked stack slot. */
    private record Slot(int width, Value value) {}

    /** A displacement is meaningful only within the same symbolic memory object. */
    private record MemoryAddress(Value base, long offset) implements Comparable<MemoryAddress> {
        @Override public int compareTo(MemoryAddress other) {
            int order = compareValues(base, other.base);
            return order != 0 ? order : Long.compare(offset, other.offset);
        }
    }

    /**
     * Tracks an interpreted function frame, including its return site, stack pointer, and saved
     * values.
     */
    private record Frame(
            long function, long returnPc, Value continuation, Value sp, List<Value> saved,
            List<StackRange> borrowed) {}

    /** Live caller storage borrowed only for an explicitly interpreted call. */
    private record StackRange(Value low, Value high) {}

    /** Captures the path-sensitive machine state used while exploring code. */
    private record CaptureState(int phase, Map<CodeCapture, Value> captures,
            Map<OffsetVariable, UInt64> offsets, Map<OffsetVariable, Set<UInt64>> sites) {
        static final CaptureState EMPTY = new CaptureState(0, Map.of(), Map.of(), Map.of());
        CaptureState {
            captures = Map.copyOf(captures); offsets = Map.copyOf(offsets);
            Map<OffsetVariable, Set<UInt64>> frozen = new HashMap<>();
            sites.forEach((key, value) -> frozen.put(key, Set.copyOf(value)));
            sites = Map.copyOf(frozen);
        }
    }
    private record CaptureKey(int phase, Map<CodeCapture, Value> captures, Map<OffsetVariable, UInt64> offsets) {}

    private record State(long pc, List<Value> registers, Map<Value, Boolean> conditions,
            Map<MemoryAddress, Slot> stack, List<Frame> frames, Set<Long> path, Value exclusive, boolean localEvent, CaptureState progress, MergeRegion region, ExecutionDependencies.Node<VisitRegistration> dependency) {}

    /** One finite forward diamond; only its two original complementary arms may merge. */
    private static final class MergeRegion {
        final long join;
        final Value guard;
        final Map<Value, Boolean> prefix;
        State arrival;
        int pending;
        boolean cancelled;
        MergeRegion(long join, Value guard, Map<Value, Boolean> prefix) {
            this.join = join; this.guard = guard; this.prefix = SharedState.map(prefix);
        }
    }

    /**
     * Keys a previously visited exploration state by its program counter and tracked machine
     * context.
     */
    private record Visit(long pc, List<Value> registers, Map<Value, Boolean> conditions,
            Map<MemoryAddress, Slot> stack, List<Frame> frames, Value exclusive, boolean localEvent, CaptureKey progress) {}

    /** All visited variants at one PC, projected using the recorded conservative liveness mask. */
    private record VisitBucket(long live, Map<Visit, Map<Visit, Integer>> variants,
            Set<VisitRegistration> registrations) {}

    /** Identity-owned registration; equal projected invariants can have different owners. */
    private static final class VisitRegistration {
        final long pc;
        Visit key, invariant;
        VisitRegistration(long pc, Visit key, Visit invariant) {
            this.pc = pc; this.key = key; this.invariant = invariant;
        }
    }

    /** Includes read identities and origin PC; it never represents a memory lookup. */
    private record Calculation(InstructionSemantics.Kind kind, int width, long pc, List<Value> inputs) {}

    /** Carries a return value together with the conditions and path that produced it. */
    private record
            ReturnValue(Value value, Map<Value, Boolean> conditions, Set<Long> path, long site, CaptureState progress) {}

    /** Accumulates pattern bindings and conditions for one candidate match. */
    private static final class Tuple {
        final Map<CodeCapture, Value> captures = new LinkedHashMap<>();
        final Map<OffsetVariable, UInt64> values = new LinkedHashMap<>();
        final Map<OffsetVariable, Set<UInt64>> sites = new LinkedHashMap<>();
        final Map<CodeExpression.Read, Value> reads = new HashMap<>();
        final Set<UInt64> physical = new LinkedHashSet<>();
        final List<RulePattern.DifferentOffsets> filters = new ArrayList<>();

        /** Creates an empty tuple of pattern bindings. */
        Tuple() {}

        /** Copies a tuple so a branch can extend bindings independently. */
        Tuple(Tuple other) {
            captures.putAll(other.captures);
            values.putAll(other.values);
            reads.putAll(other.reads);
            other.sites.forEach((k, v) -> sites.put(k, new LinkedHashSet<>(v)));
            physical.addAll(other.physical);
            filters.addAll(other.filters);
        }

        /** Builds the semantic proof witness for a tuple and optional predicate result. */
        CodeSemanticProof.Witness witness(Optional<Boolean> predicate) {
            Map<OffsetVariable, List<UInt64>> support = new LinkedHashMap<>();
            sites.forEach((k, v) -> support.put(k, v.stream().sorted().toList()));
            // These are evidence sets, not an execution trace. State snapshots may use
            // unordered immutable sets; never expose their per-JVM iteration order.
            return new CodeSemanticProof.Witness(
                    values, physical.stream().sorted().toList(), support, predicate);
        }
    }

    /** Stores the tuples found for a pattern and whether its relation was fully explored. */
    private record Relation(List<Tuple> tuples, boolean closed) {}

    /** Returns the instructions examined, semantic proof, and evaluation failure status. */
    record Result(List<CodeWordRecord> instructions, CodeSemanticProof proof, boolean failed) {}

    private final Arm64Image image;
    private final Aarch64Decoder.Factory factory;
    private final SemanticCodeSession session;
    private final Map<String, Long> symbols;
    private final Set<String> missing;
    private final boolean globalAligned;
    private final long end;
    private final Map<Long, CodeWordRecord> words = new TreeMap<>();
    private final Map<Calculation, Value> calculations = new HashMap<>();
    /** Exact proofs owned by this rule runtime; never shared across calls or read identities. */
    private Map<SolverKey, SolvedComponent> solvedComponents;
    private record SolverKey(Map<Value, Boolean> conditions, boolean witness) {}
    private record SolvedComponent(boolean result, int partitions) {}
    private final Set<UInt64> returnSites = new LinkedHashSet<>();
    private final List<CodeSemanticProof.Obligation> obligations = new ArrayList<>();
    private String reason = "none";
    private boolean failed;
    private boolean predicate;
    private long identity;
    private long matchingSite;
    private long supportRevision;
    private boolean inference;

    /**
     * Initializes rule evaluation with an image, decoder factory, session, resolved symbols,
     * missing-symbol set, and text alignment status.
     */
    SemanticPatternRuntime(
            Arm64Image image,
            Aarch64Decoder.Factory factory,
            SemanticCodeSession session,
            Map<String, Long> symbols,
            Set<String> missing,
            boolean globalAligned) {
        this.image = image;
        this.factory = factory;
        this.session = session;
        this.symbols = symbols;
        this.missing = missing;
        this.globalAligned = globalAligned;
        long declared = image.declaredImageSize().toBits();
        this.end = declared == 0 ? image.size() : Math.min(image.size(), declared);
    }

    /** Creates a resumable evaluation owned by the calling thread and shared session. */
    Evaluation start(CodeRule rule) {
        predicate = rule instanceof CodePredicateRule;
        return new Evaluation(rule, null);
    }

    Evaluation start(CodeRule rule, java.util.function.Predicate<Result> sufficient) {
        predicate = rule instanceof CodePredicateRule;
        inference = true;
        return new Evaluation(rule, sufficient);
    }

    final class Evaluation {
        private final CodeRule rule;
        private Work work;
        private Result result;
        private final java.util.function.Predicate<Result> sufficient;
        private long checkedRevision;

        private Evaluation(CodeRule rule, java.util.function.Predicate<Result> sufficient) {
            this.rule = rule;
            this.sufficient = sufficient;
        }

        /** Advances one bounded work item; null means that more work remains. */
        Result advance() {
            if (result != null) return result;
            session.checkpoint();
            Relation relation;
            try {
                if (work == null) work = plan(rule.pattern(), List.of());
                if (work.result == null) work.advance();
                if (work.result == null && sufficient != null && supportRevision != checkedRevision) {
                    checkedRevision = supportRevision;
                    Relation partial = work.snapshot();
                    if (!partial.tuples.isEmpty() && sufficient.test(finish(rule, partial))) {
                        work.close();
                        obligations.add(new CodeSemanticProof.Obligation(firstScope(rule.pattern()),
                                "SearchCompletion", CodeSemanticProof.Status.SATISFIED, false,
                                new StableCode("code.evidence_sufficient")));
                        unknown("code.evidence_sufficient");
                        work.result = new Relation(partial.tuples, false);
                    }
                }
                if (work.result == null) return null;
                relation = work.result;
            } catch (SemanticCodeSession.Stop stop) {
                stopped(stop);
                relation = new Relation(List.of(), false);
            }
            result = finish(rule, relation);
            work = null;
            return result;
        }
    }

    /** Projects the completed relation without exposing the internal work queue. */
    private Result finish(CodeRule rule, Relation result) {
        if (failed) result = new Relation(List.of(), false);
        List<CodeSemanticProof.Witness> witnesses = new ArrayList<>();
        for (Tuple tuple : result.tuples) {
            if (rule instanceof MemberOffsetRule member
                    && !tuple.values.containsKey(member.output())) continue;
            if (tuple.filters.stream()
                    .anyMatch(
                            filter ->
                                    !tuple.values.containsKey(filter.left())
                                            || !tuple.values.containsKey(filter.right())
                                            || tuple.values
                                                    .get(filter.left())
                                                    .equals(tuple.values.get(filter.right()))))
                continue;
            var witness = tuple.witness(predicate ? Optional.of(true) : Optional.empty());
            if (!witnesses.contains(witness)) witnesses.add(witness);
        }
        boolean closed = result.closed && !failed;
        if (predicate && closed && (words.isEmpty() || obligations.isEmpty())) {
            unknown("code.domain_unproven");
            closed = false;
        }
        var status =
                !witnesses.isEmpty()
                        ? CodeSemanticProof.Status.SATISFIED
                        : closed
                                ? CodeSemanticProof.Status.REFUTED
                                : CodeSemanticProof.Status.UNKNOWN;
        if (predicate && status == CodeSemanticProof.Status.REFUTED)
            witnesses.add(
                    new CodeSemanticProof.Witness(
                            Map.of(),
                            words.keySet().stream()
                                    .map(UInt64::fromBits)
                                    .collect(java.util.stream.Collectors.toList()),
                            Map.of(),
                            Optional.of(false)));
        Set<UInt64> values = new LinkedHashSet<>();
        if (rule instanceof MemberOffsetRule member)
            witnesses.forEach(w -> values.add(w.offsetBindings().get(member.output())));
        List<CodeSemanticProof.Obligation> reported = new ArrayList<>(obligations);
        if (inference && !witnesses.isEmpty() && status == CodeSemanticProof.Status.SATISFIED)
            reported.add(new CodeSemanticProof.Obligation(firstScope(rule.pattern()), "LocalSupport",
                    CodeSemanticProof.Status.SATISFIED, true, new StableCode("code.local_relation_matched")));
        var proof =
                new CodeSemanticProof(
                        status,
                        new StableCode(
                                reason.equals("none")
                                                && status != CodeSemanticProof.Status.SATISFIED
                                        ? "code.no_match"
                                        : reason),
                        values.size() == 1
                                ? Optional.of(values.iterator().next())
                                : Optional.empty(),
                        List.copyOf(returnSites),
                        closed,
                        witnesses,
                        reported);
        return new Result(List.copyOf(words.values()), proof, failed);
    }

    /** Records an unknown semantic obligation with the supplied stable reason. */
    private void unknown(String code) {
        if (reason.equals("none")) reason = code;
    }

    /** Records why evaluation stopped and whether the stop represents failure. */
    private void stopped(SemanticCodeSession.Stop stop) {
        if (stop.failed && !failed) reason = stop.reason;
        else unknown(stop.reason);
        failed |= stop.failed;
    }

    /** Keeps a terminal resource/failure stop visible even after an earlier semantic unknown. */
    private void stopped(CodeScope scope, SemanticCodeSession.Stop stop) {
        stopped(stop);
        obligations.add(new CodeSemanticProof.Obligation(scope, "EvaluationStop",
                CodeSemanticProof.Status.UNKNOWN, false, new StableCode(stop.reason)));
    }

    private abstract class Work {
        Relation result;
        abstract void advance();
        Relation snapshot() { return result == null ? new Relation(List.of(), false) : result; }
        void close() {}
    }

    private static CodeScope firstScope(RulePattern pattern) {
        if (pattern instanceof RulePattern.All all) return all.children().stream()
                .filter(p -> !(p instanceof RulePattern.DifferentOffsets)).map(SemanticPatternRuntime::firstScope).findFirst().orElseThrow();
        if (pattern instanceof RulePattern.Any any) return firstScope(any.children().get(0));
        return scope(pattern);
    }

    /** Builds only the current branch; guards belong to the branch, never mutable global state. */
    private Work plan(RulePattern pattern, List<RulePattern.Guarded> guards) {
        if (pattern instanceof RulePattern.Guarded guarded) {
            List<RulePattern.Guarded> nested = new ArrayList<>(guards);
            nested.add(guarded);
            return plan(guarded.child(), List.copyOf(nested));
        }
        if (pattern instanceof RulePattern.DifferentOffsets filter) {
            return new Work() {
                @Override void advance() {
                    Tuple tuple = new Tuple();
                    tuple.filters.add(filter);
                    result = new Relation(List.of(tuple), true);
                }
            };
        }
        if (pattern instanceof RulePattern.All all)
            return inference ? new StreamingComposite(all.children(), guards, true) : new Composite(all.children(), guards, true);
        if (pattern instanceof RulePattern.Any any)
            return inference ? new StreamingComposite(any.children(), guards, false) : new Composite(any.children(), guards, false);
        return new Work() {
            private Leaf leaf;
            @Override Relation snapshot() {
                return result != null ? result : leaf == null ? super.snapshot() : leaf.snapshot();
            }
            @Override void close() { if (leaf != null) leaf.clearPending(); }
            @Override void advance() {
                CodeScope scope = scope(pattern);
                try {
                    if (leaf == null) leaf = new Leaf(pattern, guards);
                    if (leaf.result == null) leaf.advance();
                    if (leaf.result == null) return;
                    result = leaf.result;
                } catch (SemanticCodeSession.Stop stop) {
                    stopped(scope, stop);
                    result = new Relation(List.of(), false);
                }
                var status = result.tuples.isEmpty()
                        ? (result.closed ? CodeSemanticProof.Status.REFUTED
                                         : CodeSemanticProof.Status.UNKNOWN)
                        : CodeSemanticProof.Status.SATISFIED;
                obligations.add(new CodeSemanticProof.Obligation(scope,
                        pattern.getClass().getSimpleName(), status, result.closed,
                        new StableCode(status == CodeSemanticProof.Status.UNKNOWN ? reason
                                : status == CodeSemanticProof.Status.REFUTED ? "code.no_match"
                                                                           : "none")));
                leaf = null;
                if (failed) throw new SemanticCodeSession.Stop(reason, true);
            }
        };
    }

    /** Local supports flow through All/Any without waiting for each child's coverage search. */
    private final class StreamingComposite extends Work {
        private final List<Work> children;
        private final boolean all;
        private int next;
        StreamingComposite(List<RulePattern> patterns, List<RulePattern.Guarded> guards, boolean all) {
            this.all = all;
            children = patterns.stream().map(pattern -> plan(pattern, guards))
                    .collect(java.util.stream.Collectors.toList());
        }
        @Override void advance() {
            for (int i = 0; i < children.size(); i++) {
                Work child = children.get(next);
                next = (next + 1) % children.size();
                if (child.result != null) continue;
                child.advance();
                if (child.result != null) supportRevision++;
                break;
            }
            if (children.stream().allMatch(child -> child.result != null)) result = snapshot();
        }
        @Override Relation snapshot() {
            if (result != null) return result;
            List<Tuple> joined = all ? List.of(new Tuple()) : new ArrayList<>();
            boolean covered = true;
            for (Work child : children) {
                Relation partial = child.snapshot();
                covered &= partial.closed;
                if (!all) { joined.addAll(partial.tuples); continue; }
                List<Tuple> next = new ArrayList<>();
                for (Tuple left : joined) for (Tuple right : partial.tuples) {
                    session.checkpoint();
                    Tuple match = join(left, right);
                    if (match != null) next.add(match);
                    if (SemanticCodeSession.DEBUG_LIMITS && next.size() > 128)
                        throw new SemanticCodeSession.Stop("code.binding_budget", false);
                }
                joined = next;
            }
            return new Relation(joined, covered);
        }
        @Override void close() { children.forEach(Work::close); }
    }

    /** Evaluates children in order and yields between individual Cartesian-product pairs. */
    private final class Composite extends Work {
        private final List<RulePattern> children;
        private final List<RulePattern.Guarded> guards;
        private final boolean all;
        private int childIndex, leftIndex, rightIndex;
        private Work child;
        private List<Tuple> tuples;
        private List<Tuple> joined;
        private boolean closed = true;

        Composite(List<RulePattern> children, List<RulePattern.Guarded> guards, boolean all) {
            this.children = children;
            this.guards = guards;
            this.all = all;
            tuples = all ? List.of(new Tuple()) : new ArrayList<>();
        }

        @Override void advance() {
            if (childIndex == children.size()) {
                result = new Relation(tuples, closed);
                return;
            }
            if (child == null) child = plan(children.get(childIndex), guards);
            if (child.result == null) {
                child.advance();
                return;
            }
            if (!all) {
                closed &= child.result.closed;
                for (Tuple tuple : child.result.tuples) {
                    if (SemanticCodeSession.DEBUG_LIMITS && tuples.size() == 128) {
                        unknown("code.binding_budget");
                        closed = false;
                        break;
                    }
                    tuples.add(tuple);
                }
                nextChild();
                return;
            }
            if (joined == null) {
                closed &= child.result.closed;
                joined = new ArrayList<>();
            }
            if (leftIndex < tuples.size() && !child.result.tuples.isEmpty()) {
                session.stateChange();
                Tuple tuple = join(tuples.get(leftIndex), child.result.tuples.get(rightIndex));
                if (tuple != null) {
                    if (SemanticCodeSession.DEBUG_LIMITS && joined.size() == 128)
                        throw new SemanticCodeSession.Stop("code.binding_budget", false);
                    joined.add(tuple);
                }
                if (++rightIndex == child.result.tuples.size()) {
                    rightIndex = 0;
                    leftIndex++;
                }
                return;
            }
            tuples = joined;
            joined = null;
            leftIndex = rightIndex = 0;
            nextChild();
        }

        @Override Relation snapshot() {
            if (result != null) return result;
            if (all && childIndex != children.size() - 1) return super.snapshot();
            List<Tuple> current = child == null ? List.of() : child.snapshot().tuples;
            List<Tuple> found = new ArrayList<>();
            if (all) {
                for (Tuple left : tuples) for (Tuple right : current) {
                    Tuple match = join(left, right);
                    if (match != null) found.add(match);
                }
            } else { found.addAll(tuples); found.addAll(current); }
            return new Relation(found, false);
        }
        @Override void close() { if (child != null) child.close(); }

        private void nextChild() {
            child = null;
            childIndex++;
        }
    }

    /**
     * Combines two compatible tuples, returning their joined bindings or rejecting a contradiction.
     */
    private static Tuple join(Tuple a, Tuple b) {
        Tuple result = new Tuple(a);
        for (var item : b.values.entrySet()) {
            UInt64 previous = result.values.putIfAbsent(item.getKey(), item.getValue());
            if (previous != null && !previous.equals(item.getValue())) return null;
            result.sites
                    .computeIfAbsent(item.getKey(), k -> new LinkedHashSet<>())
                    .addAll(b.sites.get(item.getKey()));
        }
        result.physical.addAll(b.physical);
        result.filters.addAll(b.filters);
        for (var filter : result.filters)
            if (result.values.containsKey(filter.left())
                    && result.values.containsKey(filter.right())
                    && result.values.get(filter.left()).equals(result.values.get(filter.right())))
                return null;
        return result;
    }

    /** Extracts the code scope from a rule-pattern node. */
    private static CodeScope scope(RulePattern p) {
        if (p instanceof RulePattern.WithAccessSeparation separation) return scope(separation.child());
        if (p instanceof RulePattern.WithMemorySeparation separation) return scope(separation.child());
        if (p instanceof RulePattern.WithPrivateMemory memory) return scope(memory.child());
        if (p instanceof RulePattern.OnFirstAtomic select) return scope(select.child());
        if (p instanceof RulePattern.Guarded guard) return scope(guard.child());
        if (p instanceof RulePattern.CaptureAtomicResult capture) return capture.access().scope();
        if (p instanceof RulePattern.CaptureValue capture) return capture.scope();
        if (p instanceof RulePattern.AtomicAccess a)
            return a.scope();
        if (p instanceof RulePattern.CallArguments c)
            return c.scope();
        if (p instanceof RulePattern.Store s)
            return s.scope();
        if (p instanceof RulePattern.CompareAt c)
            return c.scope();
        if (p instanceof RulePattern.Exists e) return e.scope();
        return p instanceof RulePattern.Returns r
                ? r.scope()
                : p instanceof RulePattern.CallArgument c
                        ? c.scope()
                        : ((RulePattern.ValueAt) p).scope();
    }

    /** Extracts the symbolic root from a rule-pattern node when the node has one. */
    private static CodeRoot root(RulePattern p) {
        if (p instanceof RulePattern.AtomicAccess || p instanceof RulePattern.CallArguments
                || p instanceof RulePattern.Exists || p instanceof RulePattern.Store
                || p instanceof RulePattern.CompareAt)
            return null;
        return p instanceof RulePattern.Returns r
                ? r.root()
                : p instanceof RulePattern.CallArgument c
                        ? c.root()
                        : ((RulePattern.ValueAt) p).root();
    }

    /** Collects value expressions belonging to a single event or return relation. */
    private static List<CodeExpression> expressions(RulePattern pattern) {
        if (pattern instanceof RulePattern.OnFirstAtomic) return List.of();
        if (pattern instanceof RulePattern.AtomicAccess atomic) {
            var expressions = new ArrayList<CodeExpression>();
            expressions.add(atomic.address());
            expressions.addAll(atomic.operands());
            return expressions;
        }
        if (pattern instanceof RulePattern.Returns returns)
            return returns.cases()
                    .stream()
                    .map(RulePattern.ReturnCase::expression)
                    .collect(java.util.stream.Collectors.toList());
        if (pattern instanceof RulePattern.CallArgument call)
            return List.of(call.expression());
        if (pattern instanceof RulePattern.CallArguments call)
            return call.inputs()
                    .stream()
                    .map(RulePattern.CallInput::expression)
                    .collect(java.util.stream.Collectors.toList());
        if (pattern instanceof RulePattern.ValueAt at)
            return List.of(at.expression());
        if (pattern instanceof RulePattern.Store store)
            return List.of(store.address(), store.value());
        if (pattern instanceof RulePattern.CompareAt compare)
            return List.of(compare.condition().left(), compare.condition().right());
        return List.of();
    }

    private static int readDepth(CodeExpression expression) {
        if (expression instanceof CodeExpression.Read read) return 1 + readDepth(read.address());
        if (expression instanceof CodeExpression.Load) return 1;
        if (expression instanceof CodeExpression.Add add) return Math.max(readDepth(add.left()), readDepth(add.right()));
        return 0;
    }

    /** Creates an interpreted value, checking depth only in explicit debug mode. */
    private Value value(Form form, int width, long bits, Value a, Value b, long id, long site) {
        int depth = 1 + Math.max(a == null ? 0 : a.depth, b == null ? 0 : b.depth);
        if (SemanticCodeSession.DEBUG_LIMITS && depth > 32) throw new SemanticCodeSession.Stop("code.expression_depth", false);
        session.expression();
        return new Value(form, width, bits, a, b, id, site, depth);
    }

    /** Masks a bit pattern to the requested number of bytes. */
    private static long mask(long bits, int bytes) {
        return bytes == 8 ? bits : bits & ((1L << (8 * bytes)) - 1);
    }

    /** Creates a width-limited constant value. */
    private static Value constant(int width, long bits) {
        return new Value(Form.CONSTANT, width, mask(bits, width), null, null, 0, 0, 1);
    }

    /** Narrows a value to the requested bit width. */
    private static Value trim(Value value, int width) {
        if (value == UNKNOWN || value.width < width) return UNKNOWN;
        if (value.width == width) return value;
        if (value.form == Form.ZEXT || value.form == Form.SEXT) {
            if (width <= value.a.width) return trim(value.a, width);
            return new Value(value.form, width, 0, value.a, null, 0, value.site, value.a.depth + 1);
        }
        if (value.form == Form.CONSTANT) return constant(width, value.bits);
        if (SemanticCodeSession.DEBUG_LIMITS && value.depth >= 32)
            throw new SemanticCodeSession.Stop("code.expression_depth", false);
        return new Value(Form.TRUNCATE, width, 0, value, null, 0, value.site, value.depth + 1);
    }

    /** Resolves a semantic operand from the current register and temporary-value environment. */
    private static Value read(
            InstructionSemantics.Node node, List<Value> registers, Map<Long, Value> temps) {
        return switch (node.space()) {
            case CONSTANT -> constant(node.size(), node.id());
            case REGISTER ->
                    node.byteOffset() == 0
                            ? trim(registers.get((int) node.id()), node.size())
                            : UNKNOWN;
            case TEMPORARY -> trim(temps.getOrDefault(node.id(), UNKNOWN), node.size());
            case MACHINE_ADDRESS -> UNKNOWN;
        };
    }

    /** Writes a semantic value to the register or temporary destination described by a node. */
    private static void write(
            InstructionSemantics.Node node,
            Value value,
            List<Value> registers,
            Map<Long, Value> temps) {
        if (node.space() == InstructionSemantics.Space.REGISTER)
            registers.set((int) node.id(), node.byteOffset() == 0 ? value : UNKNOWN);
        else temps.put(node.id(), value);
    }

    /** Atomic W/byte/halfword results zero the remaining architectural X register bits. */
    private void writeAtomicResult(InstructionSemantics.Node output, Value value,
            List<Value> registers, Map<Long, Value> temps, long pc) {
        if (output.space() == InstructionSemantics.Space.REGISTER && value.width < 8) {
            value = value.form == Form.CONSTANT ? constant(8, value.bits)
                                                : value(Form.ZEXT, 8, 0, value, null, 0, pc);
            registers.set((int) output.id(), value);
        } else
            write(output, value, registers, temps);
    }

    /** Returns the constant displacement component of a tracked address. */
    private static long displacement(Value address) {
        return address.form == Form.ADDRESS ? address.bits : 0;
    }

    /** Returns the base component of a tracked address. */
    private static Value base(Value address) {
        return address.form == Form.ADDRESS ? address.a : address;
    }

    /** Adds a displacement to an address while retaining its symbolic base when possible. */
    private Value address(Value a, long amount) {
        try {
            if (a.form == Form.CONSTANT) return constant(8, Math.addExact(a.bits, amount));
            long offset = Math.addExact(displacement(a), amount);
            return offset == 0 ? base(a) : value(Form.ADDRESS, 8, offset, base(a), null, 0, 0);
        } catch (ArithmeticException overflow) {
            return UNKNOWN;
        }
    }

    /**
     * Interprets one lifted operation using the current registers, temporaries, stack slots, and
     * program counter.
     */
    private Value calculate(
            InstructionSemantics.Operation op,
            List<Value> registers,
            Map<Long, Value> temps,
            Map<MemoryAddress, Slot> stack,
            long pc) {
        boolean pure = switch (op.kind()) {
            case ADD, SUBTRACT, MULTIPLY, UNSIGNED_DIVIDE_OR_ZERO, ZERO_EXTEND, SIGN_EXTEND,
                    BOOLEAN_NOT, BOOLEAN_AND, BOOLEAN_OR, BIT_XOR,
                    SHIFT_RIGHT, SHIFT_LEFT, BIT_OR, BIT_AND,
                    SIGNED_LESS, UNSIGNED_LESS, UNSIGNED_LESS_EQUAL, SIGNED_BORROW,
                    SELECT, EQUAL, NOT_EQUAL -> true;
            default -> false;
        };
        if (!pure) return calculateUncached(op, registers, temps, stack, pc);
        session.checkpoint();
        Calculation key = new Calculation(op.kind(), op.output().size(), pc,
                op.inputs().stream().map(input -> read(input, registers, temps)).toList());
        Value cached = calculations.get(key);
        if (cached != null) return cached;
        Value result = calculateUncached(op, registers, temps, stack, pc);
        if (result != UNKNOWN && result.form != Form.CONSTANT
                && calculations.size() < SemanticCodeSession.EXPRESSION_LIMIT)
            calculations.put(key, result);
        return result;
    }

    /** Memory operations always arrive here with the current stack and fresh-load identity. */
    private Value calculateUncached(
            InstructionSemantics.Operation op,
            List<Value> registers,
            Map<Long, Value> temps,
            Map<MemoryAddress, Slot> stack,
            long pc) {
        Value a = read(op.inputs().get(0), registers, temps);
        Value b = op.inputs().size() > 1 ? read(op.inputs().get(1), registers, temps) : UNKNOWN;
        int width = op.output().size();
        return switch (op.kind()) {
            case OPAQUE_SYSTEM_READ -> UNKNOWN;
            case COPY -> a;
            case LOAD, LOAD_EXCLUSIVE -> {
                if (a == UNKNOWN) yield UNKNOWN;
                Slot slot = stack.get(new MemoryAddress(base(a), displacement(a)));
                if (slot != null && slot.width == width) yield slot.value;
                if (base(a).form == Form.STACK) yield UNKNOWN;
                yield value(Form.LOAD, width, 0, a, null, ++identity, pc);
            }
            case ADD -> {
                if (a.form == Form.CONSTANT && b.form != Form.CONSTANT) {
                    Value swap = a;
                    a = b;
                    b = swap;
                }
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(width, a.bits + b.bits);
                if (a == UNKNOWN || b == UNKNOWN)
                    yield UNKNOWN;
                yield width == 8 && b.form == Form.CONSTANT
                        ? address(a, b.bits)
                        : value(Form.ADD, width, 0, a, b, 0, pc);
            }
            case SUBTRACT -> {
                if (a != UNKNOWN && a.equals(b))
                    yield constant(width, 0);
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(width, a.bits - b.bits);
                if (width == 8
                        && b.form == Form.CONSTANT
                        && (a.form == Form.STACK
                                || a.form == Form.ROOT
                                || a.form == Form.ADDRESS)) {
                    try {
                        yield address(a, Math.negateExact(b.bits));
                    } catch (ArithmeticException e) {
                        // Keep the bit-vector subtraction when its signed displacement cannot fit.
                        yield value(Form.SUBTRACT, width, 0, a, b, 0, pc);
                    }
                }
                yield a == UNKNOWN || b == UNKNOWN
                        ? UNKNOWN
                        : value(Form.SUBTRACT, width, 0, a, b, 0, pc);
            }
            case UNSIGNED_DIVIDE_OR_ZERO -> {
                if (b.form == Form.CONSTANT && b.bits == 0
                        || a.form == Form.CONSTANT && a.bits == 0) yield constant(width, 0);
                if (a == UNKNOWN || b == UNKNOWN) yield UNKNOWN;
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(width, Long.divideUnsigned(a.bits, b.bits));
                if (b.form == Form.CONSTANT && b.bits == 1) yield a;
                yield value(Form.UNSIGNED_QUOTIENT, width, 0, a, b, 0, pc);
            }
            case MULTIPLY -> {
                if (a.form == Form.CONSTANT && b.form != Form.CONSTANT) {
                    Value swap = a;
                    a = b;
                    b = swap;
                }
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(width, a.bits * b.bits);
                if (b.form != Form.CONSTANT)
                    yield UNKNOWN;
                if (b.bits == 0)
                    yield constant(width, 0);
                if (a == UNKNOWN)
                    yield UNKNOWN;
                if (b.bits == 1)
                    yield a;
                if (b.equals(constant(width, -1)))
                    yield value(Form.SUBTRACT, width, 0, constant(width, 0), a, 0, pc);
                if (Long.bitCount(b.bits) == 1)
                    yield value(Form.SHIFT, width, Long.numberOfTrailingZeros(b.bits), a, null, 0, pc);
                Value source = scalar(a);
                if (source != null && modulus(source.width).subtract(BigInteger.ONE)
                        .multiply(unsigned(b)).compareTo(modulus(width)) < 0)
                    yield value(Form.SCALE, width, 0, a, b, 0, pc);
                yield UNKNOWN;
            }
            case ZERO_EXTEND, SIGN_EXTEND -> {
                if (a == UNKNOWN) yield UNKNOWN;
                if (a.form == Form.CONSTANT) {
                    long bits = a.bits;
                    if (op.kind() == InstructionSemantics.Kind.SIGN_EXTEND)
                        bits = (bits << (64 - a.width * 8)) >> (64 - a.width * 8);
                    yield constant(width, bits);
                }
                yield value(
                        op.kind() == InstructionSemantics.Kind.ZERO_EXTEND ? Form.ZEXT : Form.SEXT,
                        width,
                        0,
                        a,
                        null,
                        0,
                        pc);
            }
            case BOOLEAN_NOT -> negateBoolean(a, pc);
            case BOOLEAN_AND, BOOLEAN_OR -> {
                boolean and = op.kind() == InstructionSemantics.Kind.BOOLEAN_AND;
                if (a.form == Form.CONSTANT) {
                    if ((a.bits != 0) != and)
                        yield constant(1, and ? 0 : 1);
                    yield b;
                }
                if (b.form == Form.CONSTANT) {
                    if ((b.bits != 0) != and)
                        yield constant(1, and ? 0 : 1);
                    yield a;
                }
                if (a == UNKNOWN || b == UNKNOWN)
                    yield UNKNOWN;
                if (a.equals(b))
                    yield a;
                yield value(and ? Form.BOOLEAN_AND : Form.BOOLEAN_OR, 1, 0, a, b, 0, pc);
            }
            case NEGATE -> a.form == Form.CONSTANT ? constant(width, -a.bits) : UNKNOWN;
            case BIT_XOR -> {
                if (a == UNKNOWN || b == UNKNOWN)
                    yield UNKNOWN;
                if (a.equals(b))
                    yield constant(width, 0);
                if (a.form == Form.CONSTANT && a.bits == 0)
                    yield b;
                if (b.form == Form.CONSTANT && b.bits == 0)
                    yield a;
                yield a.form == Form.CONSTANT&& b.form == Form.CONSTANT
                        ? constant(width, a.bits ^ b.bits)
                        : value(Form.XOR, width, 0, a, b, 0, pc);
            }
            case BIT_NOT -> a.form == Form.CONSTANT ? constant(width, ~a.bits) : UNKNOWN;
            case SHIFT_RIGHT -> {
                if (a == UNKNOWN || b.form != Form.CONSTANT)
                    yield UNKNOWN;
                if (b.bits == 0)
                    yield a;
                if (Long.compareUnsigned(b.bits, width * 8L) >= 0)
                    yield constant(width, 0);
                yield a.form == Form.CONSTANT
                        ? constant(width, a.bits >>> (int) b.bits)
                        : value(Form.RIGHT_SHIFT, width, b.bits, a, null, 0, pc);
            }
            case SHIFT_LEFT -> {
                if (a == UNKNOWN || b.form != Form.CONSTANT) yield UNKNOWN;
                if (b.bits == 0) yield a;
                if (Long.compareUnsigned(b.bits, width * 8L) >= 0) yield constant(width, 0);
                yield a.form == Form.CONSTANT
                        ? constant(width, a.bits << (int) b.bits)
                        : value(Form.SHIFT, width, b.bits, a, null, 0, pc);
            }
            case BIT_OR -> {
                if (a.form == Form.CONSTANT && a.bits == 0) yield b;
                if (b.form == Form.CONSTANT && b.bits == 0) yield a;
                yield a == UNKNOWN || b == UNKNOWN ? UNKNOWN
                        : a.form == Form.CONSTANT && b.form == Form.CONSTANT
                        ? constant(width, a.bits | b.bits) : value(Form.OR, width, 0, a, b, 0, pc);
            }
            case BIT_AND -> {
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(width, a.bits & b.bits);
                if (a.form == Form.ZEXT && b.form == Form.CONSTANT && b.bits == 0xffffffffL
                        && a.a.width == 4)
                    yield a;
                yield a == UNKNOWN || b == UNKNOWN ? UNKNOWN
                                                   : value(Form.AND, width, 0, a, b, 0, pc);
            }
            case SIGNED_LESS, UNSIGNED_LESS, UNSIGNED_LESS_EQUAL -> {
                if (a != UNKNOWN && a.equals(b))
                    yield constant(
                            1, op.kind() == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL ? 1 : 0);
                if (a == UNKNOWN || b == UNKNOWN)
                    yield UNKNOWN;
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT) {
                    boolean less = op.kind() == InstructionSemantics.Kind.SIGNED_LESS
                            ? signed(a) < signed(b)
                            : Long.compareUnsigned(a.bits, b.bits) < 0;
                    yield constant(1,
                            less
                                            || op.kind()
                                                            == InstructionSemantics.Kind
                                                                    .UNSIGNED_LESS_EQUAL
                                                    && a.bits == b.bits
                                    ? 1
                                    : 0);
                }
                yield value(Form.COMPARE, 1, op.kind().ordinal(), a, b, 0, pc);
            }
            case SIGNED_BORROW ->
                a == UNKNOWN || b == UNKNOWN ? UNKNOWN
                        : a.equals(b)        ? constant(1, 0)
                                             : value(Form.BORROW, 1, 0, a, b, 0, pc);
            case SELECT -> {
                Value other = read(op.inputs().get(2), registers, temps);
                if (a.form == Form.CONSTANT)
                    yield a.bits != 0 ? b : other;
                yield a == UNKNOWN || b == UNKNOWN || other == UNKNOWN
                        ? UNKNOWN
                        : value(Form.SELECT, width, 0, a,
                                  value(Form.PAIR, width, 0, b, other, 0, pc), 0, pc);
            }
            case SUBPIECE ->
                    b.form != Form.CONSTANT
                            ? UNKNOWN
                            : b.bits == 0
                                    ? trim(a, width)
                                    : a.form == Form.CONSTANT
                                            ? constant(width, a.bits >>> (8 * (int) b.bits))
                                            : UNKNOWN;
            case EQUAL, NOT_EQUAL -> {
                boolean eq = op.kind() == InstructionSemantics.Kind.EQUAL;
                if (a != UNKNOWN && a.equals(b))
                    yield constant(1, eq ? 1 : 0);
                Value less = signedDifferenceCondition(a, b, pc);
                if (less == null) less = signedDifferenceCondition(b, a, pc);
                if (less != null) yield eq ? negateBoolean(less, pc) : less;
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(1, (a.bits == b.bits) == eq ? 1 : 0);
                if (a.form == Form.CONSTANT) {
                    Value swap = a;
                    a = b;
                    b = swap;
                }
                if (a.width == 1 && b.form == Form.CONSTANT && (b.bits == 0 || b.bits == 1)
                        && (a.form == Form.CONDITION || a.form == Form.COMPARE
                                || a.form == Form.BOOLEAN_AND || a.form == Form.BOOLEAN_OR
                                || a.form == Form.BOOLEAN_NOT))
                    yield(b.bits == 1) == eq ? a : negateBoolean(a, pc);
                yield a != UNKNOWN&& b.form == Form.CONSTANT&& b.bits == 0
                        ? value(Form.CONDITION, 1, eq ? 0 : 1, a, null, 0, pc)
                        : a == UNKNOWN || b == UNKNOWN
                        ? UNKNOWN
                        : value(Form.COMPARE, 1, op.kind().ordinal(), a, b, 0, pc);
            }
            case OPAQUE_BOOLEAN -> UNKNOWN;
            default -> UNKNOWN;
        };
    }

    /** Negates a known boolean representation without inventing a value for unknown flags. */
    private Value negateBoolean(Value a, long pc) {
        if (a == UNKNOWN)
            return UNKNOWN;
        if (a.form == Form.CONSTANT)
            return constant(1, a.bits == 0 ? 1 : 0);
        if (a.form == Form.CONDITION)
            return value(Form.CONDITION, 1, a.bits == 0 ? 1 : 0, a.a, null, 0, pc);
        if (a.form == Form.BOOLEAN_NOT)
            return a.a;
        // A compound flag expression is not a free zero/nonzero atom.
        return value(Form.BOOLEAN_NOT, 1, 0, a, null, 0, pc);
    }

    private static long signed(Value value) {
        return (value.bits << (64 - value.width * 8)) >> (64 - value.width * 8);
    }

    private Value signedDifferenceCondition(Value negative, Value overflow, long pc) {
        if (negative.form == Form.COMPARE
                && negative.bits == InstructionSemantics.Kind.SIGNED_LESS.ordinal()
                && negative.b.form == Form.CONSTANT && negative.b.bits == 0
                && overflow.form == Form.BORROW
                && representsDifference(negative.a, overflow.a, overflow.b))
            return value(Form.COMPARE, 1, InstructionSemantics.Kind.SIGNED_LESS.ordinal(),
                    overflow.a, overflow.b, 0, pc);
        return null;
    }

    /** Address folding must not hide the subtraction linking N and V flags. */
    private static boolean representsDifference(Value difference, Value left, Value right) {
        if (difference.form == Form.SUBTRACT)
            return difference.a.equals(left) && difference.b.equals(right);
        if (right.form != Form.CONSTANT || !base(difference).equals(base(left))) return false;
        try {
            return displacement(difference) == Math.subtractExact(displacement(left), right.bits);
        } catch (ArithmeticException overflow) {
            return false;
        }
    }

    /** Half-open unsigned bit-pattern interval; BigInteger also represents the 2^64 endpoint. */
    private record Span(BigInteger low, BigInteger high) {}

    /** Admissible values of one contiguous bit slice of the original captured scalar. */
    private record Domain(Value scalar, List<Span> spans, int lowBit, int bits) {
        boolean fullWidth() {
            return lowBit == 0 && bits == scalarBits(scalar);
        }

        boolean sameSlice(Domain other) {
            return scalar.equals(other.scalar) && lowBit == other.lowBit && bits == other.bits;
        }

        Domain withSpans(List<Span> allowed) {
            return new Domain(scalar, allowed, lowBit, bits);
        }

        Domain inverted() {
            return withSpans(complement(spans, BigInteger.ONE.shiftLeft(bits)));
        }
    }

    /** An expression equal to a scalar slice shifted into its result bit positions. */
    private record BitProjection(Value scalar, int lowBit, int bits, int resultLowBit) {}

    private static BitProjection bitProjection(Value value) {
        if (value.form == Form.ROOT || value.form == Form.LOAD)
            return new BitProjection(value, 0, value.width * 8, 0);
        if (value.form == Form.ZEXT) return bitProjection(value.a);
        if (value.form == Form.TRUNCATE || value.form == Form.RIGHT_SHIFT) {
            BitProjection input = bitProjection(value.a);
            if (input == null) return null;
            if (value.form == Form.TRUNCATE) {
                int kept = Math.max(0, Math.min(input.bits, value.width * 8 - input.resultLowBit));
                return kept == 0 ? new BitProjection(input.scalar, 0, 0, 0)
                        : new BitProjection(input.scalar, input.lowBit, kept, input.resultLowBit);
            }
            int shift = (int) value.bits;
            if (shift <= input.resultLowBit)
                return new BitProjection(input.scalar, input.lowBit, input.bits,
                        input.resultLowBit - shift);
            int removed = Math.min(input.bits, shift - input.resultLowBit);
            return new BitProjection(input.scalar, input.lowBit + removed, input.bits - removed, 0);
        }
        if (value.form == Form.SHIFT) {
            BitProjection input = bitProjection(value.a);
            if (input == null) return null;
            int low = input.resultLowBit + (int) value.bits;
            int kept = Math.max(0, Math.min(input.bits, value.width * 8 - low));
            return kept == 0 ? new BitProjection(input.scalar, 0, 0, 0)
                    : new BitProjection(input.scalar, input.lowBit, kept, low);
        }
        if (value.form == Form.AND) {
            Value operand = value.a.form == Form.CONSTANT ? value.b : value.a;
            Value mask = value.a.form == Form.CONSTANT ? value.a : value.b;
            return mask.form == Form.CONSTANT ? maskedProjection(operand, unsigned(mask)) : null;
        }
        return null;
    }

    /** Projects nested masks over OR only when discarded bits or identical projections prove it. */
    private static BitProjection maskedProjection(Value value, BigInteger mask) {
        if (value.form == Form.AND) {
            Value operand = value.a.form == Form.CONSTANT ? value.b : value.a;
            Value innerMask = value.a.form == Form.CONSTANT ? value.a : value.b;
            if (innerMask.form == Form.CONSTANT)
                return maskedProjection(operand, mask.and(unsigned(innerMask)));
        }
        if (value.form == Form.OR) {
            BitProjection left = maskedProjection(value.a, mask);
            BitProjection right = maskedProjection(value.b, mask);
            if (left == null || right == null) return null;
            if (left.bits == 0) return right;
            if (right.bits == 0 || left.equals(right)) return left;
            return null;
        }
        BitProjection input = bitProjection(value);
        if (input == null) return null;
        BigInteger occupied = BigInteger.ONE.shiftLeft(input.bits).subtract(BigInteger.ONE)
                .shiftLeft(input.resultLowBit);
        BigInteger selected = mask.and(occupied);
        if (selected.signum() == 0) return new BitProjection(input.scalar, 0, 0, 0);
        int low = selected.getLowestSetBit();
        BigInteger shifted = selected.shiftRight(low);
        if (shifted.add(BigInteger.ONE).bitCount() != 1) return null;
        return new BitProjection(input.scalar, input.lowBit + low - input.resultLowBit,
                shifted.bitLength(), low);
    }

    private static BigInteger modulus(int width) {
        return BigInteger.ONE.shiftLeft(width * 8);
    }

    private static BigInteger unsigned(Value value) {
        return BigInteger.valueOf(value.bits).mod(modulus(value.width));
    }

    private static List<Span> spans(BigInteger low, BigInteger high) {
        return low.compareTo(high) < 0 ? List.of(new Span(low, high)) : List.of();
    }

    private static List<Span> union(List<Span> a, List<Span> b) {
        List<Span> all = new ArrayList<>(a);
        all.addAll(b);
        all.sort(Comparator.comparing(Span::low));
        List<Span> merged = new ArrayList<>();
        for (Span span : all) {
            if (!merged.isEmpty() && merged.get(merged.size() - 1).high.compareTo(span.low) >= 0) {
                Span last = merged.remove(merged.size() - 1);
                merged.add(new Span(last.low, last.high.max(span.high)));
            } else merged.add(span);
        }
        if (SemanticCodeSession.DEBUG_LIMITS && merged.size() > 64) throw new SemanticCodeSession.Stop("code.condition_budget", false);
        return List.copyOf(merged);
    }

    private static List<Span> intersect(List<Span> a, List<Span> b) {
        List<Span> result = List.of();
        for (Span left : a) for (Span right : b)
            result = union(result, spans(left.low.max(right.low), left.high.min(right.high)));
        return result;
    }

    private static List<Span> complement(List<Span> input, BigInteger limit) {
        List<Span> result = new ArrayList<>();
        BigInteger next = BigInteger.ZERO;
        for (Span span : input) {
            result.addAll(spans(next, span.low));
            next = span.high;
        }
        result.addAll(spans(next, limit));
        return List.copyOf(result);
    }

    /** Upper bound on significant unsigned bits; signed extension keeps its full target width. */
    private static int unsignedBits(Value value) {
        return switch (value.form) {
            case CONSTANT -> unsigned(value).bitLength();
            case ZEXT, TRUNCATE -> Math.min(value.width * 8, unsignedBits(value.a));
            case RIGHT_SHIFT -> Math.max(0, unsignedBits(value.a) - (int) value.bits);
            default -> value.width * 8;
        };
    }

    /** Pulls a value set back through exact modular constant arithmetic and zero extension. */
    private static Domain preimage(Value value, List<Span> allowed) {
        BitProjection projection = bitProjection(value);
        if (projection != null) {
            BigInteger unit = BigInteger.ONE.shiftLeft(projection.resultLowBit);
            BigInteger rounding = unit.subtract(BigInteger.ONE);
            BigInteger limit = BigInteger.ONE.shiftLeft(projection.bits);
            List<Span> projected = List.of();
            for (Span span : allowed)
                projected = union(projected, spans(span.low.add(rounding).divide(unit).min(limit),
                        span.high.add(rounding).divide(unit).min(limit)));
            return new Domain(projection.scalar, projected, projection.lowBit, projection.bits);
        }
        if (value.form == Form.ZEXT)
            return preimage(value.a, intersect(allowed, spans(BigInteger.ZERO, modulus(value.a.width))));
        if (value.form == Form.SEXT) return signExtensionPreimage(value, allowed, value.width * 8);
        if (value.form == Form.SHIFT) return shiftPreimage(value, allowed, value.width * 8);
        if (value.form == Form.SCALE) {
            BigInteger factor = unsigned(value.b), rounding = factor.subtract(BigInteger.ONE);
            List<Span> before = List.of();
            for (Span span : allowed)
                before = union(before, spans(span.low.add(rounding).divide(factor),
                        span.high.add(rounding).divide(factor)));
            return preimage(value.a, before);
        }
        if (value.form == Form.XOR) {
            Value mask = value.a.form == Form.CONSTANT ? value.a : value.b;
            Value operand = value.a.form == Form.CONSTANT ? value.b : value.a;
            if (mask.form != Form.CONSTANT || operand.width != value.width) return null;
            List<Span> before = List.of();
            for (Span span : allowed) {
                BigInteger low = span.low;
                while (low.compareTo(span.high) < 0) {
                    int aligned = low.signum() == 0 ? value.width * 8 : low.getLowestSetBit();
                    int power = Math.min(aligned, span.high.subtract(low).bitLength() - 1);
                    BigInteger size = BigInteger.ONE.shiftLeft(power);
                    BigInteger mapped = low.xor(unsigned(mask)).andNot(size.subtract(BigInteger.ONE));
                    before = union(before, spans(mapped, mapped.add(size)));
                    low = low.add(size);
                }
            }
            return preimage(operand, before);
        }
        if (value.form == Form.RIGHT_SHIFT) {
            BigInteger limit = modulus(value.width);
            List<Span> before = new ArrayList<>();
            for (Span span : allowed)
                before.addAll(spans(span.low.shiftLeft((int) value.bits),
                        span.high.shiftLeft((int) value.bits).min(limit)));
            return preimage(value.a, List.copyOf(before));
        }
        if (value.form == Form.AND) {
            Value operand = value.a.form == Form.CONSTANT ? value.b : value.a;
            Value mask = value.a.form == Form.CONSTANT ? value.a : value.b;
            if (mask.form != Form.CONSTANT || operand.width != value.width) return null;
            BigInteger bits = unsigned(mask), limit = modulus(value.width);
            BigInteger possible = BigInteger.ONE.shiftLeft(unsignedBits(operand)).subtract(BigInteger.ONE);
            if (bits.and(possible).equals(possible)) return preimage(operand, allowed);
            // A contiguous high mask rounds down to a power-of-two boundary.
            BigInteger quantum = limit.subtract(BigInteger.ONE).xor(bits).add(BigInteger.ONE);
            if (quantum.bitCount() != 1) return null;
            List<Span> before = new ArrayList<>();
            BigInteger rounding = quantum.subtract(BigInteger.ONE);
            for (Span span : allowed) {
                BigInteger low = span.low.add(rounding).divide(quantum).multiply(quantum);
                BigInteger high = span.high.add(rounding).divide(quantum).multiply(quantum);
                before.addAll(spans(low, high.min(limit)));
            }
            return preimage(operand, List.copyOf(before));
        }
        return constantArithmeticPreimage(value, allowed, value.width * 8);
    }

    /** Pulls a low-bit residue set back without enumerating its higher-bit repetitions. */
    private static Domain lowPreimage(Value value, List<Span> allowed, int bits) {
        if (bits == value.width * 8) return preimage(value, allowed);
        if (value.form == Form.SEXT) return signExtensionPreimage(value, allowed, bits);
        if (value.form == Form.SHIFT) return shiftPreimage(value, allowed, bits);
        BitProjection projection = bitProjection(value);
        if (projection != null) {
            int kept = Math.max(0, Math.min(projection.bits, bits - projection.resultLowBit));
            BigInteger unit = BigInteger.ONE.shiftLeft(projection.resultLowBit);
            BigInteger rounding = unit.subtract(BigInteger.ONE), limit = BigInteger.ONE.shiftLeft(kept);
            List<Span> projected = List.of();
            for (Span span : allowed)
                projected = union(projected, spans(span.low.add(rounding).divide(unit).min(limit),
                        span.high.add(rounding).divide(unit).min(limit)));
            return new Domain(projection.scalar, projected, projection.lowBit, kept);
        }
        if (value.form == Form.ZEXT) {
            int inputBits = Math.min(bits, value.a.width * 8);
            return lowPreimage(value.a, intersect(allowed,
                    spans(BigInteger.ZERO, BigInteger.ONE.shiftLeft(inputBits))), inputBits);
        }
        return constantArithmeticPreimage(value, allowed, bits);
    }

    private static Domain signExtensionPreimage(Value value, List<Span> allowed, int bits) {
        int sourceBits = value.a.width * 8;
        if (sourceBits <= 0 || value.a.width > value.width) return null;
        if (bits <= sourceBits) return lowPreimage(value.a, allowed, bits);
        BigInteger sign = BigInteger.ONE.shiftLeft(sourceBits - 1);
        BigInteger limit = BigInteger.ONE.shiftLeft(bits), bias = limit.subtract(sign.shiftLeft(1));
        List<Span> before = intersect(allowed, spans(BigInteger.ZERO, sign));
        for (Span span : intersect(allowed, spans(sign.add(bias), limit)))
            before = union(before, spans(span.low.subtract(bias), span.high.subtract(bias)));
        return lowPreimage(value.a, before, sourceBits);
    }

    /** A left shift drops high bits; invert the remaining residue, not an unbounded product. */
    private static Domain shiftPreimage(Value value, List<Span> allowed, int bits) {
        if (value.a.width != value.width || value.bits < 0 || value.bits >= value.width * 8) return null;
        if (value.bits >= bits) {
            boolean zeroAllowed = allowed.stream().anyMatch(s -> s.low.signum() == 0 && s.high.signum() > 0);
            return preimage(value.a, zeroAllowed ? spans(BigInteger.ZERO, modulus(value.a.width)) : List.of());
        }
        int kept = bits - (int) value.bits;
        BigInteger unit = BigInteger.ONE.shiftLeft((int) value.bits), rounding = unit.subtract(BigInteger.ONE);
        BigInteger limit = BigInteger.ONE.shiftLeft(kept);
        List<Span> before = List.of();
        for (Span span : allowed)
            before = union(before, spans(span.low.add(rounding).divide(unit).min(limit),
                    span.high.add(rounding).divide(unit).min(limit)));
        return lowPreimage(value.a, before, kept);
    }

    private static Domain constantArithmeticPreimage(Value value, List<Span> allowed, int bits) {
        Value operand = null;
        BigInteger shift = BigInteger.ZERO;
        boolean reflected = false;
        if (value.form == Form.SUBTRACT && value.a.form == Form.CONSTANT) {
            operand = value.b;
            shift = unsigned(value.a);
            reflected = true;
        } else if (value.form == Form.ADDRESS) {
            operand = value.a;
            shift = BigInteger.valueOf(value.bits);
        } else if ((value.form == Form.SUBTRACT || value.form == Form.ADD)
                && value.b.form == Form.CONSTANT) {
            operand = value.a;
            shift = unsigned(value.b);
            if (value.form == Form.SUBTRACT) shift = shift.negate();
        }
        if (operand == null || operand.width != value.width) return null;
        BigInteger limit = BigInteger.ONE.shiftLeft(bits);
        List<Span> translated = List.of();
        for (Span span : allowed) {
            // c-x reverses a discrete half-open interval: [l,h) maps to
            // [c-h+1,c-l+1), with both endpoints interpreted modulo the width.
            BigInteger low = (reflected ? shift.subtract(span.high).add(BigInteger.ONE)
                                       : span.low.subtract(shift)).mod(limit);
            BigInteger high = low.add(span.high.subtract(span.low));
            translated = union(translated, spans(low, high.min(limit)));
            if (high.compareTo(limit) > 0)
                translated = union(translated, spans(BigInteger.ZERO, high.subtract(limit)));
        }
        return lowPreimage(operand, translated, bits);
    }

    /** Converts a known boolean expression (or scalar nonzero test) into a single-scalar domain. */
    private static Domain conditionDomain(Value value) {
        if (value.form == Form.CONDITION) {
            Domain domain = preimage(value.a, spans(BigInteger.ZERO, BigInteger.ONE));
            return domain == null || value.bits == 0 ? domain
                    : domain.inverted();
        }
        if (value.form == Form.BOOLEAN_NOT) {
            Domain domain = conditionDomain(value.a);
            return domain == null ? null
                    : domain.inverted();
        }
        if (value.form == Form.BOOLEAN_AND || value.form == Form.BOOLEAN_OR) {
            Domain a = conditionDomain(value.a), b = conditionDomain(value.b);
            if (a == null || b == null || !a.sameSlice(b)) return null;
            return a.withSpans(value.form == Form.BOOLEAN_AND
                    ? intersect(a.spans, b.spans) : union(a.spans, b.spans));
        }
        if (value.form != Form.COMPARE)
            return preimage(value, spans(BigInteger.ONE, modulus(value.width)));
        return comparisonDomain(value.a, value.b, value.bits);
    }

    private static Domain comparisonDomain(Value a, Value b, long kind) {
        List<Span> allowed = comparisonRange(a, b, kind);
        return allowed == null ? null : preimage(a.form == Form.CONSTANT ? b : a, allowed);
    }

    private static List<Span> comparisonRange(Value a, Value b, long kind) {
        boolean reverse = a.form == Form.CONSTANT;
        Value constant = reverse ? a : b, variable = reverse ? b : a;
        if (constant.form != Form.CONSTANT || variable.width != constant.width) return null;
        BigInteger bound = unsigned(constant), limit = modulus(variable.width);
        List<Span> equal = spans(bound, bound.add(BigInteger.ONE));
        List<Span> allowed;
        if (kind == InstructionSemantics.Kind.EQUAL.ordinal()) allowed = equal;
        else if (kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal())
            allowed = complement(equal, limit);
        else {
            boolean signed = kind == InstructionSemantics.Kind.SIGNED_LESS.ordinal();
            boolean inclusive = kind == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL.ordinal();
            if (!signed && !inclusive && kind != InstructionSemantics.Kind.UNSIGNED_LESS.ordinal())
                return null;
            if (signed) {
                BigInteger sign = limit.shiftRight(1);
                allowed = bound.compareTo(sign) >= 0 ? spans(sign, bound)
                        : union(spans(sign, limit), spans(BigInteger.ZERO, bound));
            } else allowed = spans(BigInteger.ZERO, bound);
            if (inclusive != reverse) allowed = union(allowed, equal);
            if (reverse) allowed = complement(allowed, limit);
        }
        return allowed;
    }

    /** Memory observations are scalar atoms; their addresses do not constrain their read values. */
    private static void conditionAtoms(Value value, Set<Value> atoms) {
        if (value == null) return;
        if (value.form == Form.ROOT || value.form == Form.LOAD) atoms.add(value);
        else {
            conditionAtoms(value.a, atoms);
            conditionAtoms(value.b, atoms);
        }
    }

    /** leftScale*A-rightScale*B <= bound; strict subtracts one. Signed orders have unit scales. */
    private record Order(Value left, Value right, boolean strict, int signedWidth, BigInteger bound,
            BigInteger leftScale, BigInteger rightScale) {
        Order(Value left, Value right, boolean strict, int signedWidth, BigInteger bound) {
            this(left, right, strict, signedWidth, bound, BigInteger.ONE, BigInteger.ONE);
        }
        boolean scaled() { return !leftScale.equals(BigInteger.ONE) || !rightScale.equals(BigInteger.ONE); }
    }

    private record Clause(List<Domain> domains, List<Order> orders) {}

    private static final Clause TRUE_CLAUSE = new Clause(List.of(), List.of());

    private static Value scalar(Value value) {
        while (value.form == Form.ZEXT) value = value.a;
        return value.form == Form.ROOT || value.form == Form.LOAD ? value : null;
    }

    /** A solver-only key; the original read identity and source bit positions remain explicit. */
    private static Value orderedScalar(Value value) {
        Value scalar = scalar(value);
        if (scalar != null) return scalar;
        BitProjection projection = bitProjection(value);
        if (projection == null || projection.resultLowBit != 0 || projection.bits == 0) return null;
        if (projection.lowBit == 0 && projection.bits == projection.scalar.width * 8)
            return projection.scalar;
        return new Value(Form.PROJECTED, projection.scalar.width, projection.lowBit,
                projection.scalar, constant(8, projection.bits), 0, 0, 1);
    }

    private static int scalarBits(Value value) {
        return value.form == Form.PROJECTED ? (int) value.b.bits : value.width * 8;
    }

    private record Scaled(Value scalar, BigInteger factor) {}

    /** Only unsigned products whose full source domain fits the result width are linear here. */
    private static Scaled scaled(Value value) {
        while (value.form == Form.ZEXT) value = value.a;
        Value plain = scalar(value);
        if (plain != null) return new Scaled(plain, BigInteger.ONE);
        if (value.form != Form.SCALE && value.form != Form.SHIFT) return null;
        Value source = scalar(value.a);
        if (source == null) return null;
        BigInteger factor = value.form == Form.SCALE ? unsigned(value.b)
                : BigInteger.ONE.shiftLeft((int) value.bits);
        return modulus(source.width).subtract(BigInteger.ONE).multiply(factor)
                .compareTo(modulus(value.width)) < 0 ? new Scaled(source, factor) : null;
    }

    private static Iterable<Clause> scaledOrder(Scaled left, Scaled right, boolean strict) {
        return List.of(new Clause(List.of(), List.of(new Order(left.scalar, right.scalar,
                strict, 0, BigInteger.ZERO, left.factor, right.factor))));
    }

    private static Iterable<Clause> scaledComparison(Value a, Value b, long kind, boolean truth) {
        if (kind == InstructionSemantics.Kind.SIGNED_LESS.ordinal()) return null;
        Scaled left = scaled(a), right = scaled(b);
        if (left == null || right == null || left.factor.equals(BigInteger.ONE)
                && right.factor.equals(BigInteger.ONE)) return null;
        if (kind == InstructionSemantics.Kind.EQUAL.ordinal()
                || kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) {
            boolean equal = truth == (kind == InstructionSemantics.Kind.EQUAL.ordinal());
            return combine(scaledOrder(left, right, !equal), scaledOrder(right, left, !equal), equal);
        }
        boolean inclusive = kind == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL.ordinal();
        if (!inclusive && kind != InstructionSemantics.Kind.UNSIGNED_LESS.ordinal()) return null;
        return truth ? scaledOrder(left, right, !inclusive) : scaledOrder(right, left, inclusive);
    }

    /** Exact disjunction; a null result is unsupported, never an empty solution set. */
    private static Iterable<Clause> combine(Iterable<Clause> a, Iterable<Clause> b, boolean conjunction) {
        if (a == null || b == null) return null;
        long left = AlternativeGraph.size(a), right = AlternativeGraph.size(b);
        if (SemanticCodeSession.DEBUG_LIMITS && (conjunction ? left * right : left + right) > 64)
            throw new SemanticCodeSession.Stop("code.condition_budget", false);
        if (conjunction && (left == 0 || right == 0)) return List.of();
        if (left == 0) return b;
        if (right == 0) return a;
        return new AlternativeGraph<>(a, b, conjunction ? (first, second) -> {
            if (SemanticCodeSession.DEBUG_LIMITS
                    && first.domains.size() + second.domains.size() + first.orders.size() + second.orders.size() > 128)
                throw new SemanticCodeSession.Stop("code.condition_budget", false);
            List<Domain> domains = new ArrayList<>(first.domains); domains.addAll(second.domains);
            List<Order> orders = new ArrayList<>(first.orders); orders.addAll(second.orders);
            return new Clause(List.copyOf(domains), List.copyOf(orders));
        } : null, () -> new io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint().check());
    }

    private static Iterable<Clause> ordered(Value left, Value right, boolean strict, int signedWidth) {
        return List.of(new Clause(List.of(), List.of(new Order(left, right, strict, signedWidth, BigInteger.ZERO))));
    }

    /** The sign of a modular difference is not the signed or unsigned order of its operands. */
    private static Iterable<Clause> differenceSignClauses(Value value, boolean truth) {
        if (value.bits != InstructionSemantics.Kind.SIGNED_LESS.ordinal()
                || value.b.form != Form.CONSTANT || value.b.bits != 0
                || value.a.form != Form.SUBTRACT || value.a.width != value.b.width)
            return null;
        Value difference = value.a;
        if (difference.a.width != difference.width || difference.b.width != difference.width) return null;
        Value left = scalar(difference.a), right = scalar(difference.b);
        if (left == null || right == null) return null;
        BigInteger limit = modulus(difference.width), sign = limit.shiftRight(1);
        BigInteger low = truth ? sign : BigInteger.ZERO;
        BigInteger high = truth ? limit : sign;
        List<Clause> result = new ArrayList<>();
        for (BigInteger shift : List.of(limit.negate(), BigInteger.ZERO)) {
            result.add(new Clause(List.of(), List.of(
                    new Order(left, right, false, 0, high.add(shift).subtract(BigInteger.ONE)),
                    new Order(right, left, false, 0, low.add(shift).negate()))));
        }
        return List.copyOf(result);
    }

    private record Translation(Value source, long offset) {}

    /** Solver-only finite-word translation; never strips a width-changing operation. */
    private static Translation translation(Value value) {
        Value source = null;
        long offset = 0;
        if (value.form == Form.ADDRESS) {
            source = value.a;
            offset = value.bits;
        } else if ((value.form == Form.ADD || value.form == Form.SUBTRACT)
                && value.b.form == Form.CONSTANT && value.b.width == value.width) {
            source = value.a;
            offset = value.form == Form.SUBTRACT ? -value.b.bits : value.b.bits;
        }
        return source == null || source == UNKNOWN || source.width != value.width ? null
                : new Translation(source, constant(value.width, offset).bits);
    }

    private static Iterable<Clause> comparisonClauses(Value a, Value b, long kind, boolean truth) {
        if (a.width != b.width) return null;
        if (kind == InstructionSemantics.Kind.EQUAL.ordinal()
                || kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) {
            boolean equal = truth == (kind == InstructionSemantics.Kind.EQUAL.ordinal());
            if (sameConditionValue(a, b, new IdentityHashMap<>()))
                return equal ? List.of(TRUE_CLAUSE) : List.of();
            for (Value[] pair : List.of(new Value[]{a, b}, new Value[]{b, a})) {
                Value x = pair[0], y = pair[1];
                if (x.form == Form.XOR && x.a.width == x.width && x.b.width == x.width
                        && x.b.form == Form.CONSTANT
                        && sameConditionValue(x.a, y, new IdentityHashMap<>()))
                    return (x.b.bits == 0) == equal ? List.of(TRUE_CLAUSE) : List.of();
            }
            Translation left = translation(a), right = translation(b);
            if (left != null && right != null && left.offset == right.offset)
                return comparisonClauses(left.source, right.source, kind, truth);
        }
        if (a.form == Form.CONSTANT && b.form == Form.CONSTANT) {
            boolean result;
            if (kind == InstructionSemantics.Kind.EQUAL.ordinal()) result = a.bits == b.bits;
            else if (kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) result = a.bits != b.bits;
            else if (kind == InstructionSemantics.Kind.SIGNED_LESS.ordinal()) result = signed(a) < signed(b);
            else if (kind == InstructionSemantics.Kind.UNSIGNED_LESS.ordinal())
                result = Long.compareUnsigned(a.bits, b.bits) < 0;
            else if (kind == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL.ordinal())
                result = Long.compareUnsigned(a.bits, b.bits) <= 0;
            else return null;
            return result == truth ? List.of(TRUE_CLAUSE) : List.of();
        }
        Domain domain = comparisonDomain(a, b, kind);
        if (domain != null)
            return List.of(new Clause(List.of(truth ? domain : domain.inverted()), List.of()));
        List<Span> range = comparisonRange(a, b, kind);
        if (range != null) {
            Value variable = a.form == Form.CONSTANT ? b : a;
            Iterable<Clause> rotation = rotationClauses(variable,
                    truth ? range : complement(range, modulus(variable.width)));
            if (rotation != null) return rotation;
        }
        if (a.form == Form.SELECT)
            return combine(
                    combine(conditionClauses(a.a, true), comparisonClauses(a.b.a, b, kind, truth), true),
                    combine(conditionClauses(a.a, false), comparisonClauses(a.b.b, b, kind, truth), true), false);
        if (b.form == Form.SELECT)
            return combine(
                    combine(conditionClauses(b.a, true), comparisonClauses(a, b.b.a, kind, truth), true),
                    combine(conditionClauses(b.a, false), comparisonClauses(a, b.b.b, kind, truth), true), false);
        if (kind == InstructionSemantics.Kind.EQUAL.ordinal()
                || kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) {
            boolean equal = truth == (kind == InstructionSemantics.Kind.EQUAL.ordinal());
            Iterable<Clause> masked = alignedMaskEquality(a, b, equal);
            if (masked == null) masked = alignedMaskEquality(b, a, equal);
            if (masked != null) return masked;
        }
        Value leftBoolean = booleanValue(a), rightBoolean = booleanValue(b);
        if (leftBoolean != null && rightBoolean != null)
            return booleanComparisonClauses(leftBoolean, rightBoolean, kind, truth);
        Iterable<Clause> scaled = scaledComparison(a, b, kind, truth);
        if (scaled != null) return scaled;
        Value left = orderedScalar(a), right = orderedScalar(b);
        if (left == null || right == null) return null;
        if (kind == InstructionSemantics.Kind.EQUAL.ordinal()
                || kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) {
            boolean equal = truth == (kind == InstructionSemantics.Kind.EQUAL.ordinal());
            return combine(ordered(left, right, !equal, 0), ordered(right, left, !equal, 0), equal);
        }
        boolean inclusive = kind == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL.ordinal();
        boolean signed = kind == InstructionSemantics.Kind.SIGNED_LESS.ordinal();
        if (!inclusive && !signed && kind != InstructionSemantics.Kind.UNSIGNED_LESS.ordinal()) return null;
        int width = signed ? a.width : 0;
        return truth ? ordered(left, right, !inclusive, width) : ordered(right, left, inclusive, width);
    }

    /** x rounded down to q equals y exactly when y is aligned and 0 <= x-y < q. */
    private static Iterable<Clause> alignedMaskEquality(Value masked, Value other, boolean equal) {
        while (masked.form == Form.ZEXT) masked = masked.a;
        if (masked.form != Form.AND) return null;
        Value mask = masked.a.form == Form.CONSTANT ? masked.a : masked.b;
        Value operand = masked.a.form == Form.CONSTANT ? masked.b : masked.a;
        if (mask.form != Form.CONSTANT || mask.width != masked.width || operand.width != masked.width)
            return null;
        BigInteger limit = modulus(masked.width);
        BigInteger quantum = limit.subtract(BigInteger.ONE).xor(unsigned(mask)).add(BigInteger.ONE);
        if (quantum.bitCount() != 1) return null;
        if (quantum.equals(limit))
            return comparisonClauses(constant(other.width, 0), other,
                    InstructionSemantics.Kind.EQUAL.ordinal(), equal);
        if (quantum.equals(BigInteger.ONE) && operand.width == other.width)
            return comparisonClauses(operand, other, InstructionSemantics.Kind.EQUAL.ordinal(), equal);
        Value left = scalar(operand), right = scalar(other);
        if (left == null || right == null) return null;
        int lowBits = Math.min(quantum.getLowestSetBit(), right.width * 8);
        Domain aligned = new Domain(right, spans(BigInteger.ZERO, BigInteger.ONE), 0, lowBits);
        if (equal)
            return List.of(new Clause(List.of(aligned), List.of(
                    new Order(right, left, false, 0, BigInteger.ZERO),
                    new Order(left, right, false, 0, quantum.subtract(BigInteger.ONE)))));
        return combine(combine(List.of(new Clause(List.of(aligned.inverted()), List.of())),
                ordered(left, right, true, 0), false),
                List.of(new Clause(List.of(), List.of(new Order(right, left, false, 0, quantum.negate())))), false);
    }

    /** A boolean representation is stronger than a byte-sized scalar or a nonzero mask. */
    private static Value booleanValue(Value value) {
        while (value.form == Form.ZEXT) value = value.a;
        return switch (value.form) {
            case CONDITION, COMPARE, BOOLEAN_AND, BOOLEAN_OR, BOOLEAN_NOT -> value;
            case CONSTANT -> value.bits == 0 || value.bits == 1 ? value : null;
            default -> null;
        };
    }

    /** Estimates the DNF size before choosing direct blocks or their De Morgan complement. */
    private static int rotationCost(List<Span> spans, int width, int shift, boolean negate) {
        int count = negate ? 1 : 0;
        BigInteger all = BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE);
        for (Span span : spans) {
            BigInteger low = span.low;
            while (low.compareTo(span.high) < 0) {
                int aligned = low.signum() == 0 ? width : low.getLowestSetBit();
                int power = Math.min(aligned, span.high.subtract(low).bitLength() - 1);
                BigInteger size = BigInteger.ONE.shiftLeft(power);
                if (negate) {
                    BigInteger mask = rotateLeft(all.xor(size.subtract(BigInteger.ONE)), shift, width);
                    int runs = 0;
                    while (mask.signum() != 0) {
                        int start = mask.getLowestSetBit();
                        int bits = mask.shiftRight(start).not().getLowestSetBit();
                        mask = mask.andNot(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE).shiftLeft(start));
                        runs++;
                    }
                    count *= runs;
                } else count++;
                if (count > 64) return 65;
                low = low.add(size);
            }
        }
        return count;
    }

    private static BigInteger rotateLeft(BigInteger value, int shift, int width) {
        return value.shiftLeft(shift).or(value.shiftRight(width - shift))
                .and(BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE));
    }

    /** Pulls fixed prefixes through a proven rotation, retaining all fixed slices of the source. */
    private static Iterable<Clause> rotationClauses(Value value, List<Span> allowed) {
        while (value.form == Form.ZEXT) {
            value = value.a;
            allowed = intersect(allowed, spans(BigInteger.ZERO, modulus(value.width)));
        }
        if (value.form != Form.OR) return null;
        Value right = value.a.form == Form.RIGHT_SHIFT ? value.a : value.b;
        Value left = value.a.form == Form.RIGHT_SHIFT ? value.b : value.a;
        int width = value.width * 8;
        if (right.form != Form.RIGHT_SHIFT || left.form != Form.SHIFT
                || right.width != value.width || left.width != value.width
                || right.a.width != value.width || left.a.width != value.width
                || right.bits <= 0 || right.bits >= width || left.bits != width - right.bits
                || !right.a.equals(left.a)) return null;
        List<Span> excluded = complement(allowed, modulus(value.width));
        int directCost = rotationCost(allowed, width, (int) right.bits, false);
        int inverseCost = rotationCost(excluded, width, (int) right.bits, true);
        boolean negate = inverseCost < directCost;
        List<Span> chosen = negate ? excluded : allowed;
        if (SemanticCodeSession.DEBUG_LIMITS && (negate ? inverseCost : directCost) > 64)
            throw new SemanticCodeSession.Stop("code.condition_budget", false);
        Iterable<Clause> result = negate ? List.of(TRUE_CLAUSE) : List.of();
        BigInteger all = modulus(value.width).subtract(BigInteger.ONE);
        for (Span span : chosen) {
            BigInteger low = span.low;
            while (low.compareTo(span.high) < 0) {
                int aligned = low.signum() == 0 ? width : low.getLowestSetBit();
                int power = Math.min(aligned, span.high.subtract(low).bitLength() - 1);
                BigInteger size = BigInteger.ONE.shiftLeft(power);
                BigInteger mask = rotateLeft(all.xor(size.subtract(BigInteger.ONE)), (int) right.bits, width);
                BigInteger fixed = rotateLeft(low, (int) right.bits, width);
                Iterable<Clause> block = negate ? List.of() : List.of(TRUE_CLAUSE);
                while (mask.signum() != 0) {
                    int start = mask.getLowestSetBit();
                    int bits = mask.shiftRight(start).not().getLowestSetBit();
                    BigInteger ones = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE);
                    BigInteger expected = fixed.shiftRight(start).and(ones);
                    Domain domain = lowPreimage(right.a, spans(expected.shiftLeft(start),
                            expected.add(BigInteger.ONE).shiftLeft(start)), start + bits);
                    if (domain == null) return null;
                    block = combine(block, List.of(new Clause(
                            List.of(negate ? domain.inverted() : domain), List.of())), !negate);
                    mask = mask.andNot(ones.shiftLeft(start));
                }
                result = combine(result, block, negate);
                low = low.add(size);
            }
        }
        return result;
    }

    private static Iterable<Clause> booleanComparisonClauses(Value left, Value right, long kind, boolean truth) {
        Iterable<Clause> result = List.of();
        for (int a = 0; a <= 1; a++) for (int b = 0; b <= 1; b++) {
            boolean comparison;
            if (kind == InstructionSemantics.Kind.EQUAL.ordinal()) comparison = a == b;
            else if (kind == InstructionSemantics.Kind.NOT_EQUAL.ordinal()) comparison = a != b;
            else if (kind == InstructionSemantics.Kind.SIGNED_LESS.ordinal()
                    || kind == InstructionSemantics.Kind.UNSIGNED_LESS.ordinal()) comparison = a < b;
            else if (kind == InstructionSemantics.Kind.UNSIGNED_LESS_EQUAL.ordinal()) comparison = a <= b;
            else return null;
            if (comparison == truth)
                result = combine(result, combine(conditionClauses(left, a != 0),
                        conditionClauses(right, b != 0), true), false);
        }
        return result;
    }

    /** Returns the bit producing a same-width zero/all-ones mask, never an arbitrary negation. */
    private static Value booleanMaskBit(Value value) {
        if (value.form != Form.SUBTRACT || value.a.form != Form.CONSTANT
                || value.a.bits != 0 || value.b.width != value.width)
            return null;
        Value bit = value.b;
        if (bit.form == Form.AND) {
            Value mask = bit.a.form == Form.CONSTANT ? bit.a : bit.b;
            if (mask.form == Form.CONSTANT && (mask.bits == 0 || mask.bits == 1))
                return bit;
        }
        BitProjection projection = bitProjection(bit);
        return projection != null && projection.resultLowBit == 0 && projection.bits <= 1
                ? bit : null;
    }

    /** Abstract bit facts used only for zero/nonzero proof; raw Values remain untouched. */
    private record KnownBits(long zero, long one) {}

    private static long widthMask(int width) {
        return width == 8 ? -1L : (1L << (width * 8)) - 1;
    }

    private static KnownBits knownBits(Value value, IdentityHashMap<Value, KnownBits> cache) {
        KnownBits old = cache.get(value);
        if (old != null) return old;
        long zero = 0, one = 0;
        if (value.width <= 0 || value.width > 8) return new KnownBits(0, 0);
        long mask = widthMask(value.width);
        if (value.form == Form.CONSTANT) {
            zero = ~value.bits;
            one = value.bits;
        } else if (value.form != Form.ZEXT && booleanValue(value) != null) {
            zero = ~1L;
        } else if (value.form == Form.SHIFT && value.a.width == value.width
                && value.bits >= 0 && value.bits < value.width * 8) {
            KnownBits input = knownBits(value.a, cache);
            zero = (input.zero << value.bits) | ((1L << value.bits) - 1);
            one = input.one << value.bits;
        } else if ((value.form == Form.ADD || value.form == Form.SUBTRACT)
                && value.a.width == value.width && value.b.width == value.width) {
            KnownBits a = knownBits(value.a, cache), b = knownBits(value.b, cache);
            // Addition/subtraction of multiples of 2^k preserves their low k zero bits.
            int low = Math.min(Long.numberOfTrailingZeros(~a.zero), Long.numberOfTrailingZeros(~b.zero));
            zero = low == 64 ? -1L : (1L << low) - 1;
        } else if ((value.form == Form.TRUNCATE && value.a.width >= value.width)
                || (value.form == Form.ZEXT && value.a.width > 0 && value.a.width <= value.width)) {
            KnownBits input = knownBits(value.a, cache);
            zero = input.zero;
            one = input.one;
            if (value.form == Form.ZEXT) zero |= ~widthMask(value.a.width);
        } else if ((value.form == Form.AND || value.form == Form.OR || value.form == Form.XOR)
                && value.a.width == value.width && value.b.width == value.width) {
            KnownBits a = knownBits(value.a, cache), b = knownBits(value.b, cache);
            zero = value.form == Form.AND ? a.zero | b.zero
                    : value.form == Form.OR ? a.zero & b.zero : (a.zero & b.zero) | (a.one & b.one);
            one = value.form == Form.AND ? a.one & b.one
                    : value.form == Form.OR ? a.one | b.one : (a.zero & b.one) | (a.one & b.zero);
        }
        KnownBits result = new KnownBits(zero & mask, one & mask);
        cache.put(value, result);
        return result;
    }

    private static Iterable<Clause> conditionClauses(Value value, boolean truth) {
        if (value.form == Form.CONSTANT)
            return (value.bits != 0) == truth ? List.of(TRUE_CLAUSE) : List.of();
        KnownBits known = knownBits(value, new IdentityHashMap<>());
        if (known.one != 0 || value.width > 0 && value.width <= 8 && known.zero == widthMask(value.width))
            return (known.one != 0) == truth ? List.of(TRUE_CLAUSE) : List.of();
        if (value.form == Form.ZEXT) {
            Value bool = booleanValue(value);
            if (bool != null) return conditionClauses(bool, truth);
        }
        Domain domain = conditionDomain(value);
        if (domain != null) {
            if (!truth) domain = domain.inverted();
            return List.of(new Clause(List.of(domain), List.of()));
        }
        if (value.form == Form.CONDITION)
            return conditionClauses(value.a, truth == (value.bits == 1));
        if (value.form == Form.BOOLEAN_NOT) return conditionClauses(value.a, !truth);
        if (value.form == Form.BOOLEAN_AND || value.form == Form.BOOLEAN_OR)
            return combine(conditionClauses(value.a, truth), conditionClauses(value.b, truth),
                    truth == (value.form == Form.BOOLEAN_AND));
        if (value.form == Form.OR || value.form == Form.ZEXT) {
            Iterable<Clause> rotation = rotationClauses(value, truth
                    ? spans(BigInteger.ONE, modulus(value.width)) : spans(BigInteger.ZERO, BigInteger.ONE));
            if (rotation != null) return rotation;
        }
        if (value.form == Form.AND) {
            Value bit = booleanMaskBit(value.a), other = value.b;
            if (bit == null) { bit = booleanMaskBit(value.b); other = value.a; }
            if (bit != null && bit.width == value.width && other.width == value.width)
                return combine(conditionClauses(bit, truth), conditionClauses(other, truth), truth);
            Value mask = value.a.form == Form.CONSTANT ? value.a : value.b;
            Value operand = value.a.form == Form.CONSTANT ? value.b : value.a;
            if (mask.form == Form.CONSTANT && mask.bits == 1 && mask.width == value.width
                    && operand.width == value.width && booleanValue(operand) != null)
                return conditionClauses(booleanValue(operand), truth);
            if (mask.form == Form.CONSTANT && operand.width == value.width)
                return maskedZeroClauses(operand, unsigned(mask), truth);
        }
        if (value.form == Form.SELECT)
            return combine(
                    combine(conditionClauses(value.a, true), conditionClauses(value.b.a, truth), true),
                    combine(conditionClauses(value.a, false), conditionClauses(value.b.b, truth), true), false);
        if (value.form == Form.SUBTRACT || value.form == Form.XOR)
            return comparisonClauses(value.a, value.b, InstructionSemantics.Kind.NOT_EQUAL.ordinal(), truth);
        if (value.form == Form.COMPARE) {
            Iterable<Clause> difference = differenceSignClauses(value, truth);
            if (difference != null) return difference;
            return comparisonClauses(value.a, value.b, value.bits, truth);
        }
        return null;
    }

    /** Zero requires every selected slice to be zero; nonzero requires at least one nonzero slice. */
    private static Iterable<Clause> maskedZeroClauses(Value operand, BigInteger mask, boolean truth) {
        Iterable<Clause> result = truth ? List.of() : List.of(TRUE_CLAUSE);
        while (mask.signum() != 0) {
            int low = mask.getLowestSetBit();
            int bits = mask.shiftRight(low).not().getLowestSetBit();
            BigInteger run = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE).shiftLeft(low);
            BitProjection projection = maskedProjection(operand, run);
            if (projection == null) return null;
            List<Span> allowed = spans(BigInteger.ONE, BigInteger.ONE.shiftLeft(projection.bits));
            Domain domain = new Domain(projection.scalar, allowed, projection.lowBit, projection.bits);
            if (!truth) domain = domain.inverted();
            result = combine(result, List.of(new Clause(List.of(domain), List.of())), !truth);
            mask = mask.andNot(run);
        }
        return result;
    }

    /** null means an unsupported correlation; false requires every represented alternative to fail. */
    private Boolean feasible(Map<Value, Boolean> conditions) {
        return solveConditions(conditions, true);
    }

    private Boolean solveConditions(Map<Value, Boolean> conditions) {
        return solveConditions(conditions, false);
    }

    private Boolean solveConditions(Map<Value, Boolean> conditions, boolean allowWitness) {
        List<Map<Value, Boolean>> components = new ArrayList<>();
        List<Set<Value>> dependencies = new ArrayList<>();
        Set<Value> allAtoms = new HashSet<>();
        for (var entry : orderedConditions(conditions)) {
            session.checkpoint();
            Set<Value> atoms = new HashSet<>();
            conditionAtoms(entry.getKey(), atoms);
            allAtoms.addAll(atoms);
            // Do not turn decomposition into a way around the existing scalar bound.
            if (SemanticCodeSession.DEBUG_LIMITS && allAtoms.size() > 32) return solveConditionComponent(conditions, new int[]{0});
            Map<Value, Boolean> component = new LinkedHashMap<>();
            component.put(entry.getKey(), entry.getValue());
            for (int i = components.size() - 1; i >= 0; i--)
                if (!Collections.disjoint(atoms, dependencies.get(i))) {
                    component.putAll(components.remove(i));
                    atoms.addAll(dependencies.remove(i));
                }
            components.add(component);
            dependencies.add(atoms);
        }
        int[] partitions = {0};
        List<Map<Value, Boolean>> unresolved = new ArrayList<>();
        for (Map<Value, Boolean> component : components) {
            Boolean result = solveConditionComponent(component, partitions);
            if (Boolean.FALSE.equals(result)) return false;
            if (result == null) unresolved.add(component);
        }
        if (!allowWitness) return unresolved.isEmpty() ? true : null;
        for (Map<Value, Boolean> component : unresolved)
            if (!Boolean.TRUE.equals(substitutionWitness(component))) return null;
        return true;
    }

    private Boolean solveConditionComponent(Map<Value, Boolean> conditions, int[] partitions) {
        session.checkpoint();
        SolverKey key = new SolverKey(SharedState.map(conditions), false);
        SolvedComponent cached = solvedComponents == null ? null : solvedComponents.get(key);
        if (cached != null) {
            // Preserve the shared per-query partition bound, even when proof work is reused.
            partitions[0] += cached.partitions;
            if (SemanticCodeSession.DEBUG_LIMITS && partitions[0] > 128) throw new SemanticCodeSession.Stop("code.condition_budget", false);
            return cached.result;
        }
        int before = partitions[0];
        Boolean result = computeConditionComponent(conditions, partitions);
        rememberSolution(key, result, partitions[0] - before);
        return result;
    }

    private void rememberSolution(SolverKey key, Boolean result, int partitions) {
        if (result == null) return;
        if (solvedComponents == null) solvedComponents = new HashMap<>();
        // Retention only: a full table does not introduce a new solving limit.
        if (solvedComponents.size() < SemanticCodeSession.STATE_LIMIT)
            solvedComponents.put(key, new SolvedComponent(result, partitions));
    }

    private Boolean computeConditionComponent(Map<Value, Boolean> conditions, int[] partitions) {
        Iterable<Clause> alternatives = List.of(TRUE_CLAUSE);
        boolean unsupported = false;
        for (var entry : orderedConditions(conditions)) {
            Iterable<Clause> clauses = conditionClauses(entry.getKey(), entry.getValue());
            if (clauses == null) unsupported = true;
            else alternatives = combine(alternatives, clauses, true);
        }
        boolean uncertain = false;
        for (Clause clause : alternatives) {
            Boolean result = solveClause(clause, partitions);
            if (Boolean.TRUE.equals(result)) return unsupported ? null : true;
            uncertain |= result == null;
        }
        return uncertain ? null : false;
    }

    /** A restricted existential witness, not an UNSAT procedure. All conditions are retained. */
    private Boolean substitutionWitness(Map<Value, Boolean> conditions) {
        session.checkpoint();
        SolverKey key = new SolverKey(SharedState.map(conditions), true);
        SolvedComponent cached = solvedComponents == null ? null : solvedComponents.get(key);
        if (cached != null) return cached.result;
        Set<Value> atoms = new HashSet<>();
        for (Value condition : conditions.keySet()) conditionAtoms(condition, atoms);
        Boolean result = SemanticCodeSession.DEBUG_LIMITS && atoms.size() > 32 ? null : substitutionWitness(conditions, atoms.size());
        rememberSolution(key, result, 0);
        return result;
    }

    private Boolean substitutionWitness(Map<Value, Boolean> conditions, int remaining) {
        if (remaining == 0) return null;
        for (var entry : orderedConditions(conditions)) {
            session.checkpoint();
            if (conditionClauses(entry.getKey(), entry.getValue()) != null) continue;
            Value relation = entry.getKey();
            boolean truth = entry.getValue();
            while (relation.form == Form.CONDITION || relation.form == Form.BOOLEAN_NOT) {
                truth = relation.form == Form.BOOLEAN_NOT ? !truth : truth == (relation.bits == 1);
                relation = relation.a;
            }
            boolean equal;
            if (relation.form == Form.SUBTRACT || relation.form == Form.XOR) equal = !truth;
            else if (relation.form == Form.COMPARE
                    && (relation.bits == InstructionSemantics.Kind.EQUAL.ordinal()
                        || relation.bits == InstructionSemantics.Kind.NOT_EQUAL.ordinal()))
                equal = truth == (relation.bits == InstructionSemantics.Kind.EQUAL.ordinal());
            else continue;
            for (Value[] pair : List.of(new Value[]{relation.a, relation.b}, new Value[]{relation.b, relation.a})) {
                Value atom = pair[0], replacement = pair[1];
                if (atom.width != replacement.width || atom.width < 1 || atom.width > 8) continue;
                long mask = widthMask(atom.width);
                if (atom.form == Form.AND) {
                    Value constant = atom.a.form == Form.CONSTANT ? atom.a : atom.b;
                    Value source = atom.a.form == Form.CONSTANT ? atom.b : atom.a;
                    if (constant.form != Form.CONSTANT || source.width != atom.width
                            || constant.width != atom.width) continue;
                    mask = constant.bits & mask;
                    atom = source;
                }
                if ((atom.form != Form.LOAD && atom.form != Form.ROOT) || mask == 0) continue;
                Set<Value> dependencies = new HashSet<>();
                conditionAtoms(replacement, dependencies);
                if (dependencies.contains(atom)) continue;
                if (!equal) replacement = new Value(Form.XOR, atom.width, 0, replacement,
                        constant(atom.width, Long.lowestOneBit(mask)), 0, 0, replacement.depth + 1);
                Map<Value, Boolean> restricted = new LinkedHashMap<>();
                IdentityHashMap<Value, Value> cache = new IdentityHashMap<>();
                boolean conflict = false;
                for (var condition : orderedConditions(conditions)) {
                    Value rewritten = substituteCondition(condition.getKey(), atom, replacement, cache);
                    Boolean prior = restricted.put(rewritten, condition.getValue());
                    if (prior != null && !prior.equals(condition.getValue())) { conflict = true; break; }
                }
                if (!conflict) {
                    Boolean result = solveConditions(restricted);
                    if (Boolean.TRUE.equals(result)) return true;
                    // The eliminated scalar cannot recur: replacement's occurs check passed,
                    // and every original condition was substituted. Do not retry a refuted choice.
                    if (result == null && Boolean.TRUE.equals(substitutionWitness(restricted, remaining - 1)))
                        return true;
                }
            }
        }
        return null;
    }

    /** Scalar reads retain their entire identity; their address trees are not scalar operands. */
    private Value substituteCondition(Value value, Value atom, Value replacement, IdentityHashMap<Value, Value> cache) {
        if (value == null) return null;
        if (value.equals(atom)) return replacement;
        if (value.form == Form.LOAD || value.form == Form.ROOT || value.a == null && value.b == null) return value;
        Value prior = cache.get(value);
        if (prior != null) return prior;
        session.checkpoint();
        session.expression();
        Value a = substituteCondition(value.a, atom, replacement, cache);
        Value b = substituteCondition(value.b, atom, replacement, cache);
        Value result = a == value.a && b == value.b ? value : new Value(value.form, value.width,
                value.bits, a, b, value.identity, value.site,
                1 + Math.max(a == null ? 0 : a.depth, b == null ? 0 : b.depth));
        if (a != null && b != null && a.width == result.width && b.width == result.width) {
            if ((result.form == Form.SUBTRACT || result.form == Form.XOR)
                    && sameConditionValue(a, b, new IdentityHashMap<>())) result = constant(result.width, 0);
            else if (result.form == Form.AND) {
                Value mask = a.form == Form.CONSTANT ? a : b;
                Value operand = a.form == Form.CONSTANT ? b : a;
                if (mask.form == Form.CONSTANT && (~mask.bits & widthMask(result.width)
                        & ~knownBits(operand, new IdentityHashMap<>()).zero) == 0) result = operand;
            }
        }
        KnownBits known = knownBits(result, new IdentityHashMap<>());
        if (result.width > 0 && result.width <= 8 && (known.zero | known.one) == widthMask(result.width))
            result = constant(result.width, known.one);
        cache.put(value, result);
        return result;
    }

    /** Eliminates only unobserved source bits; mixed full-value/projection relations stay unknown. */
    private static Clause isolateProjections(Clause clause) {
        Map<Value, Value> projections = new HashMap<>();
        Set<Value> fullValues = new HashSet<>();
        for (Order order : clause.orders) for (Value value : List.of(order.left, order.right)) {
            if (value.form != Form.PROJECTED) fullValues.add(value);
            else {
                Value prior = projections.putIfAbsent(value.a, value);
                if (prior != null && !prior.equals(value)) return null;
            }
        }
        if (projections.isEmpty()) return clause;
        if (projections.keySet().stream().anyMatch(fullValues::contains)) return null;
        List<Domain> rewritten = new ArrayList<>();
        for (Domain domain : clause.domains) {
            Value projection = projections.get(domain.scalar);
            if (projection == null) { rewritten.add(domain); continue; }
            if (domain.spans.equals(spans(BigInteger.ZERO, BigInteger.ONE.shiftLeft(domain.bits))))
                continue;
            int start = (int) projection.bits, bits = scalarBits(projection);
            if (domain.lowBit < start || domain.lowBit + domain.bits > start + bits) return null;
            rewritten.add(new Domain(projection, domain.spans, domain.lowBit - start, domain.bits));
        }
        return new Clause(List.copyOf(rewritten), clause.orders);
    }

    private Boolean solveClause(Clause clause, int[] partitions) {
        clause = isolateProjections(clause);
        if (clause == null) return null;
        Map<Value, List<Span>> domains = new LinkedHashMap<>();
        Map<Value, List<Domain>> slices = new HashMap<>();
        for (Domain domain : clause.domains) {
            if (domain.spans.isEmpty()) return false;
            List<Span> old = domains.computeIfAbsent(domain.scalar,
                    v -> spans(BigInteger.ZERO, BigInteger.ONE.shiftLeft(scalarBits(v))));
            if (domain.fullWidth()) {
                List<Span> allowed = intersect(old, domain.spans);
                if (allowed.isEmpty()) return false;
                domains.put(domain.scalar, allowed);
            } else {
                List<Domain> constraints = slices.computeIfAbsent(domain.scalar, v -> new ArrayList<>());
                int same = -1;
                for (int i = 0; i < constraints.size(); i++)
                    if (domain.sameSlice(constraints.get(i))) { same = i; break; }
                if (same < 0) constraints.add(domain);
                else {
                    Domain merged = domain.withSpans(intersect(domain.spans, constraints.get(same).spans));
                    if (merged.spans.isEmpty()) return false;
                    constraints.set(same, merged);
                }
            }
        }
        for (Order order : clause.orders) {
            domains.computeIfAbsent(order.left, v -> spans(BigInteger.ZERO, BigInteger.ONE.shiftLeft(scalarBits(v))));
            domains.computeIfAbsent(order.right, v -> spans(BigInteger.ZERO, BigInteger.ONE.shiftLeft(scalarBits(v))));
        }
        if (SemanticCodeSession.DEBUG_LIMITS && domains.size() > 32) throw new SemanticCodeSession.Stop("code.condition_budget", false);
        if (clause.orders.isEmpty()) {
            int[] moves = {0};
            for (var variable : domains.entrySet()) {
                boolean found = false;
                for (Span span : variable.getValue())
                    if (nextAllowed(span.low, span.high,
                            slices.getOrDefault(variable.getKey(), List.of()), moves) != null) {
                        found = true;
                        break;
                    }
                if (!found) return false;
            }
            return true;
        }
        // Splitting at each relevant sign bit makes every signed bias constant in a partition.
        for (Order order : clause.orders) if (order.signedWidth != 0) {
            BigInteger sign = modulus(order.signedWidth).shiftRight(1);
            for (Value value : List.of(order.left, order.right)) {
                List<Span> split = new ArrayList<>();
                for (Span span : domains.get(value)) {
                    split.addAll(spans(span.low, span.high.min(sign)));
                    split.addAll(spans(span.low.max(sign), span.high));
                }
                domains.put(value, List.copyOf(split));
            }
        }
        List<Value> variables = List.copyOf(domains.keySet());
        return searchPartitions(clause.orders, variables, domains, slices, new Span[variables.size()], 0, partitions);
    }

    private boolean searchPartitions(List<Order> orders, List<Value> variables,
            Map<Value, List<Span>> domains, Map<Value, List<Domain>> slices,
            Span[] chosen, int index, int[] partitions) {
        session.checkpoint();
        if (index == variables.size()) {
            if (++partitions[0] > 128 && SemanticCodeSession.DEBUG_LIMITS) throw new SemanticCodeSession.Stop("code.condition_budget", false);
            session.expression();
            return consistentOrders(orders, variables, chosen, slices);
        }
        for (Span span : domains.get(variables.get(index))) {
            chosen[index] = span;
            if (searchPartitions(orders, variables, domains, slices, chosen, index + 1, partitions)) return true;
        }
        return false;
    }

    /** Difference constraints over integers: a negative diagonal refutes the partition. */
    private boolean consistentOrders(List<Order> orders, List<Value> variables, Span[] chosen,
            Map<Value, List<Domain>> slices) {
        // Positive linear combinations can refute opposite scaled bounds without walking the domain.
        // This is only a contradiction check; a successful check does not prove feasibility.
        for (int i = 0; i < orders.size(); i++) {
            Order a = orders.get(i);
            if (a.signedWidth != 0) continue;
            session.checkpoint();
            for (int j = i + 1; j < orders.size(); j++) {
                Order b = orders.get(j);
                if (b.signedWidth != 0 || !(a.scaled() || b.scaled())
                        || !a.left.equals(b.right) || !a.right.equals(b.left)
                        || !a.leftScale.multiply(b.leftScale).equals(a.rightScale.multiply(b.rightScale)))
                    continue;
                BigInteger aBound = a.strict ? a.bound.subtract(BigInteger.ONE) : a.bound;
                BigInteger bBound = b.strict ? b.bound.subtract(BigInteger.ONE) : b.bound;
                if (aBound.multiply(b.leftScale).add(bBound.multiply(a.rightScale)).signum() < 0)
                    return false;
            }
        }
        int n = variables.size() + 1;
        BigInteger[][] bounds = new BigInteger[n][n];
        for (int i = 0; i < n; i++) bounds[i][i] = BigInteger.ZERO;
        for (int i = 1; i < n; i++) {
            bounds[i][0] = chosen[i - 1].high.subtract(BigInteger.ONE);
            bounds[0][i] = chosen[i - 1].low.negate();
        }
        for (Order order : orders) {
            if (order.scaled()) continue;
            int left = variables.indexOf(order.left) + 1, right = variables.indexOf(order.right) + 1;
            BigInteger bound = order.strict ? order.bound.subtract(BigInteger.ONE) : order.bound;
            if (order.signedWidth != 0) {
                BigInteger limit = modulus(order.signedWidth), sign = limit.shiftRight(1);
                if (chosen[left - 1].low.compareTo(sign) >= 0) bound = bound.add(limit);
                if (chosen[right - 1].low.compareTo(sign) >= 0) bound = bound.subtract(limit);
            }
            if (bounds[left][right] == null || bound.compareTo(bounds[left][right]) < 0)
                bounds[left][right] = bound;
        }
        for (int k = 0; k < n; k++) for (int i = 0; i < n; i++) {
            if (bounds[i][k] == null) continue;
            for (int j = 0; j < n; j++) if (bounds[k][j] != null) {
                BigInteger candidate = bounds[i][k].add(bounds[k][j]);
                if (bounds[i][j] == null || candidate.compareTo(bounds[i][j]) < 0) bounds[i][j] = candidate;
            }
        }
        for (int i = 0; i < n; i++) if (bounds[i][i].signum() < 0) return false;
        if (slices.isEmpty() && orders.stream().noneMatch(Order::scaled)) return true;
        // Equality proved in this partition shares numerical constraints, not read identities.
        List<List<Domain>> equalSlices = new ArrayList<>(n);
        equalSlices.add(List.of());
        for (int i = 1; i < n; i++) {
            List<Domain> shared = new ArrayList<>();
            for (int j = 1; j < n; j++)
                if (BigInteger.ZERO.equals(bounds[i][j]) && BigInteger.ZERO.equals(bounds[j][i]))
                    shared.addAll(slices.getOrDefault(variables.get(j - 1), List.of()));
            equalSlices.add(List.copyOf(shared));
        }
        // A feasible fixed point is an actual assignment, not just interval consistency.
        BigInteger[] values = new BigInteger[n], upper = new BigInteger[n];
        int[] moves = {0};
        for (int i = 1; i < n; i++) {
            upper[i] = bounds[i][0].add(BigInteger.ONE);
            values[i] = nextAllowed(bounds[0][i].negate(), upper[i],
                    equalSlices.get(i), moves);
            if (values[i] == null) return false;
        }
        boolean changed;
        do {
            changed = false;
            for (int i = 1; i < n; i++) for (int j = 1; j < n; j++) {
                if (bounds[i][j] == null) continue;
                BigInteger minimum = values[i].subtract(bounds[i][j]);
                if (minimum.compareTo(values[j]) <= 0) continue;
                domainMove(moves);
                values[j] = nextAllowed(minimum, upper[j],
                        equalSlices.get(j), moves);
                if (values[j] == null) return false;
                changed = true;
            }
            for (Order order : orders) if (order.scaled()) {
                int left = variables.indexOf(order.left) + 1, right = variables.indexOf(order.right) + 1;
                BigInteger bound = order.strict ? order.bound.subtract(BigInteger.ONE) : order.bound;
                BigInteger required = values[left].multiply(order.leftScale).subtract(bound);
                BigInteger minimum = required.signum() <= 0 ? BigInteger.ZERO
                        : required.add(order.rightScale).subtract(BigInteger.ONE).divide(order.rightScale);
                if (minimum.compareTo(values[right]) <= 0) continue;
                domainMove(moves);
                values[right] = nextAllowed(minimum, upper[right], equalSlices.get(right), moves);
                if (values[right] == null) return false;
                changed = true;
            }
        } while (changed);
        return true;
    }

    /** Charges finite propagation; exhaustion never turns an unsearched domain into unsatisfiable. */
    private void domainMove(int[] moves) {
        session.checkpoint();
        if (++moves[0] > 128 && SemanticCodeSession.DEBUG_LIMITS) throw new SemanticCodeSession.Stop("code.condition_budget", false);
        session.expression();
    }

    /** Least value at or above the bound satisfying every periodic slice, or null above the cap. */
    private BigInteger nextAllowed(BigInteger minimum, BigInteger upper,
            List<Domain> slices, int[] moves) {
        if (!slices.isEmpty()) {
            int periodBits = 0;
            for (Domain slice : slices) periodBits = Math.max(periodBits, slice.lowBit + slice.bits);
            // Every residue occurs once in [minimum, minimum+period), even across a block boundary.
            upper = upper.min(minimum.add(BigInteger.ONE.shiftLeft(periodBits)));
        }
        BigInteger value = minimum;
        while (value.compareTo(upper) < 0) {
            BigInteger previous = value;
            for (Domain slice : slices) {
                BigInteger next = nextInSlice(value, slice);
                if (next.compareTo(value) > 0) {
                    domainMove(moves);
                    value = next;
                    if (value.compareTo(upper) >= 0) return null;
                }
            }
            if (value.equals(previous)) return value;
        }
        return null;
    }

    /** Jumps across a periodic hole without expanding all higher-bit repetitions. */
    private static BigInteger nextInSlice(BigInteger value, Domain slice) {
        int periodBits = slice.lowBit + slice.bits;
        BigInteger block = value.shiftRight(periodBits).shiftLeft(periodBits);
        BigInteger residue = value.shiftRight(slice.lowBit)
                .and(BigInteger.ONE.shiftLeft(slice.bits).subtract(BigInteger.ONE));
        for (Span allowed : slice.spans) {
            if (residue.compareTo(allowed.low) < 0)
                return block.add(allowed.low.shiftLeft(slice.lowBit));
            if (residue.compareTo(allowed.high) < 0) return value;
        }
        return block.add(BigInteger.ONE.shiftLeft(periodBits))
                .add(slice.spans.get(0).low.shiftLeft(slice.lowBit));
    }

    /** Checks whether an interpreted address matches a declared symbolic root. */
    private boolean matchesRoot(CodeRoot root, Value actual, long entry) {
        if (root instanceof CodeRoot.Argument arg)
            return actual.form == Form.ROOT
                    && actual.bits == arg.index()
                    && actual.identity == entry;
        if (root instanceof CodeRoot.SystemRegister)
            return actual.form == Form.ROOT && actual.bits == 37 && actual.identity == entry;
        if (root instanceof CodeRoot.GlobalAddress global)
            return globalAligned
                    && actual.form == Form.CONSTANT
                    && Objects.equals(symbols.get(global.symbol()), actual.bits);
        if (!(root instanceof CodeRoot.PointerLoad pointer))
            return false;
        return actual.form == Form.LOAD
                && actual.width == 8
                && Objects.equals(
                        rootOffset(pointer.parent(), actual.a, entry), pointer.byteDisplacement());
    }

    /** Finds the relative offset of an address from the requested symbolic root and entry point. */
    private Long rootOffset(CodeRoot root, Value address, long entry) {
        if (root instanceof CodeRoot.GlobalAddress global
                && globalAligned
                && address.form == Form.CONSTANT) {
            Long origin = symbols.get(global.symbol());
            if (origin == null) return null;
            try {
                return Math.subtractExact(address.bits, origin);
            } catch (ArithmeticException e) {
                return null;
            }
        }
        return matchesRoot(root, base(address), entry) ? displacement(address) : null;
    }

    /**
     * Matches an interpreted value against a code expression and updates tuple bindings or unknown
     * status.
     */
    private boolean match(
            CodeExpression pattern,
            Value actual,
            CodeRoot root,
            long entry,
            Tuple tuple,
            Value[] object,
            boolean[] unknown) {
        if (actual == UNKNOWN) {
            unknown[0] = true;
            return false;
        }
        if (actual.width != pattern.width().byteCount()) return false;
        if (pattern instanceof CodeExpression.CapturedValue captured)
            return actual.equals(tuple.captures.get(captured.capture()));
        if (pattern instanceof CodeExpression.RootValue r)
            return matchesRoot(r.root(), actual, entry);
        if (pattern instanceof CodeExpression.OffsetValue o)
            return actual.form == Form.CONSTANT
                    && bind(o.offset(), actual.bits, actual.site, tuple);
        if (pattern instanceof CodeExpression.Add add) {
            if (add.left() instanceof CodeExpression.RootValue r) {
                Long offset = rootOffset(r.root(), actual, entry);
                return offset != null
                        && match(add.right(), constant(8, offset), root, entry, tuple, object,
                                unknown);
            }
            if (actual.form == Form.ADD)
                return match(add.left(), actual.a, root, entry, tuple, object, unknown)
                        && match(add.right(), actual.b, root, entry, tuple, object, unknown);
            return actual.width == 8 && actual.form != Form.CONSTANT
                    && match(add.left(), base(actual), root, entry, tuple, object, unknown)
                    && match(add.right(), constant(8, displacement(actual)), root, entry, tuple,
                            object, unknown);
        }
        if (pattern instanceof CodeExpression.Read read) {
            if (actual.form != Form.LOAD)
                return false;
            Value prior = tuple.reads.putIfAbsent(read, actual);
            if (prior != null && !prior.equals(actual))
                return false;
            long priorSite = matchingSite;
            matchingSite = actual.site;
            try { return match(read.address(), actual.a, root, entry, tuple, object, unknown); }
            finally { matchingSite = priorSite; }
        }
        if (pattern instanceof CodeExpression.Select select)
            return actual.form == Form.SELECT
                    && matchCondition(select.condition(), actual.a, root, entry, tuple, unknown)
                    && match(select.whenTrue(), actual.b.a, root, entry, tuple, object, unknown)
                    && match(select.whenFalse(), actual.b.b, root, entry, tuple, object, unknown);
        if (pattern instanceof CodeExpression.Load load) {
            if (actual.form != Form.LOAD) return false;
            Value objectValue =
                    root instanceof CodeRoot.GlobalAddress global
                                    && symbols.containsKey(global.symbol())
                            ? constant(8, symbols.get(global.symbol()))
                            : base(actual.a);
            Long offset = rootOffset(root, actual.a, entry);
            if (offset == null || offset < 0) return false;
            if (object[0] != null && !object[0].equals(objectValue)) return false;
            object[0] = objectValue;
            UInt64 value = UInt64.fromBits(offset),
                    old = tuple.values.putIfAbsent(load.offset(), value);
            if (old != null && !old.equals(value)) return false;
            tuple.sites
                    .computeIfAbsent(load.offset(), k -> new LinkedHashSet<>())
                    .add(UInt64.fromBits(actual.site));
            return true;
        }
        if (pattern instanceof CodeExpression.Constant c)
            return actual.form == Form.CONSTANT && actual.bits == c.bits();
        if (pattern instanceof CodeExpression.Subtract s)
            return actual.form == Form.SUBTRACT
                    && match(s.left(), actual.a, root, entry, tuple, object, unknown)
                    && match(s.right(), actual.b, root, entry, tuple, object, unknown);
        if (pattern instanceof CodeExpression.BitAnd and)
            return actual.form == Form.AND
                    && match(and.left(), actual.a, root, entry, tuple, object, unknown)
                    && match(and.right(), actual.b, root, entry, tuple, object, unknown);
        if (pattern instanceof CodeExpression.BitOr or)
            return actual.form == Form.OR
                    && match(or.left(), actual.a, root, entry, tuple, object, unknown)
                    && match(or.right(), actual.b, root, entry, tuple, object, unknown);
        if (pattern instanceof CodeExpression.ZeroExtend e)
            return actual.form == Form.ZEXT
                    && match(e.input(), actual.a, root, entry, tuple, object, unknown);
        if (pattern instanceof CodeExpression.SignExtend e)
            return actual.form == Form.SEXT
                    && match(e.input(), actual.a, root, entry, tuple, object, unknown);
        var shift = (CodeExpression.ShiftLeft) pattern;
        return actual.form == Form.SHIFT
                && actual.bits == shift.amount()
                && match(shift.input(), actual.a, root, entry, tuple, object, unknown);
    }

    private boolean bind(OffsetVariable variable, long offset, long site, Tuple tuple) {
        if (offset < 0)
            return false;
        UInt64 value = UInt64.fromBits(offset);
        UInt64 prior = tuple.values.putIfAbsent(variable, value);
        if (prior != null && !prior.equals(value))
            return false;
        tuple.sites.computeIfAbsent(variable, k -> new LinkedHashSet<>())
                .add(UInt64.fromBits(matchingSite));
        return true;
    }

    private static InstructionSemantics.Kind comparisonKind(CodeCondition.Operator operator) {
        return switch (operator) {
            case EQUAL -> InstructionSemantics.Kind.EQUAL;
            case NOT_EQUAL -> InstructionSemantics.Kind.NOT_EQUAL;
            case SIGNED_LESS -> InstructionSemantics.Kind.SIGNED_LESS;
            case UNSIGNED_LESS -> InstructionSemantics.Kind.UNSIGNED_LESS;
        };
    }

    private boolean matchCondition(CodeCondition expected, Value actual, CodeRoot root, long entry,
            Tuple tuple, boolean[] uncertain) {
        if (actual == UNKNOWN) {
            uncertain[0] = true;
            return false;
        }
        if (actual.form == Form.CONDITION)
            actual = value(Form.COMPARE, 1,
                    (actual.bits == 1 ? InstructionSemantics.Kind.NOT_EQUAL
                                      : InstructionSemantics.Kind.EQUAL)
                            .ordinal(),
                    actual.a, constant(actual.a.width, 0), 0, actual.site);
        if (actual.form == Form.COMPARE
                && (actual.bits == InstructionSemantics.Kind.EQUAL.ordinal()
                        || actual.bits == InstructionSemantics.Kind.NOT_EQUAL.ordinal())
                && actual.a.form == Form.SUBTRACT && actual.b.form == Form.CONSTANT
                && actual.b.bits == 0)
            actual = value(Form.COMPARE, 1, actual.bits, actual.a.a, actual.a.b, 0, actual.site);
        if (actual.form != Form.COMPARE
                || actual.bits != comparisonKind(expected.operator()).ordinal())
            return false;
        boolean[] leftUnknown = {false}, rightUnknown = {false};
        boolean left =
                match(expected.left(), actual.a, root, entry, tuple, new Value[1], leftUnknown);
        boolean right =
                match(expected.right(), actual.b, root, entry, tuple, new Value[1], rightUnknown);
        uncertain[0] = !(!left && !leftUnknown[0] || !right && !rightUnknown[0])
                && (leftUnknown[0] || rightUnknown[0]);
        return left && right;
    }

    private static Tuple captureTuple(CaptureState progress) {
        Tuple tuple = new Tuple();
        tuple.captures.putAll(progress.captures);
        tuple.values.putAll(progress.offsets);
        progress.sites.forEach((key, sites) -> tuple.sites.put(key, new LinkedHashSet<>(sites)));
        return tuple;
    }

    /** Evaluates a condition over existing values only; no new memory observation is created. */
    private Value captureCondition(CodeCondition condition, Tuple tuple, List<Value> initial) {
        return compute(comparisonKind(condition.operator()), 1,
                captureExpression(condition.left(), tuple, initial),
                captureExpression(condition.right(), tuple, initial));
    }

    private Value captureExpression(CodeExpression expression, Tuple tuple, List<Value> initial) {
        if (expression instanceof CodeExpression.CapturedValue captured)
            return tuple.captures.getOrDefault(captured.capture(), UNKNOWN);
        if (expression instanceof CodeExpression.Constant constant)
            return constant(constant.width().byteCount(), constant.bits());
        if (expression instanceof CodeExpression.OffsetValue offset) {
            UInt64 bound = tuple.values.get(offset.offset());
            return bound == null ? UNKNOWN : constant(8, bound.toBits());
        }
        if (expression instanceof CodeExpression.RootValue root) {
            if (root.root() instanceof CodeRoot.Argument argument) return initial.get(argument.index());
            if (root.root() instanceof CodeRoot.SystemRegister) return initial.get(37);
            if (root.root() instanceof CodeRoot.GlobalAddress global) {
                Long address = symbols.get(global.symbol());
                return address == null ? UNKNOWN : constant(8, address);
            }
            return UNKNOWN;
        }
        int width = expression.width().byteCount();
        if (expression instanceof CodeExpression.Select select)
            return compute(InstructionSemantics.Kind.SELECT, width,
                    captureCondition(select.condition(), tuple, initial),
                    captureExpression(select.whenTrue(), tuple, initial),
                    captureExpression(select.whenFalse(), tuple, initial));
        if (expression instanceof CodeExpression.ZeroExtend extend)
            return compute(InstructionSemantics.Kind.ZERO_EXTEND, width, captureExpression(extend.input(), tuple, initial));
        if (expression instanceof CodeExpression.SignExtend extend)
            return compute(InstructionSemantics.Kind.SIGN_EXTEND, width, captureExpression(extend.input(), tuple, initial));
        if (expression instanceof CodeExpression.ShiftLeft shift)
            return compute(InstructionSemantics.Kind.SHIFT_LEFT, width,
                    captureExpression(shift.input(), tuple, initial), constant(width, shift.amount()));
        CodeExpression left, right;
        InstructionSemantics.Kind kind;
        if (expression instanceof CodeExpression.Add add) { left = add.left(); right = add.right(); kind = InstructionSemantics.Kind.ADD; }
        else if (expression instanceof CodeExpression.Subtract sub) { left = sub.left(); right = sub.right(); kind = InstructionSemantics.Kind.SUBTRACT; }
        else if (expression instanceof CodeExpression.BitAnd and) { left = and.left(); right = and.right(); kind = InstructionSemantics.Kind.BIT_AND; }
        else if (expression instanceof CodeExpression.BitOr or) { left = or.left(); right = or.right(); kind = InstructionSemantics.Kind.BIT_OR; }
        else return UNKNOWN;
        return compute(kind, width, captureExpression(left, tuple, initial), captureExpression(right, tuple, initial));
    }

    private Value compute(InstructionSemantics.Kind kind, int width, Value... operands) {
        if (Arrays.stream(operands).anyMatch(value -> value == UNKNOWN)) return UNKNOWN;
        Map<Long, Value> temps = new HashMap<>();
        List<InstructionSemantics.Node> inputs = new ArrayList<>();
        for (int i = 0; i < operands.length; i++) {
            temps.put((long) i, operands[i]);
            inputs.add(new InstructionSemantics.Node(InstructionSemantics.Space.TEMPORARY, i, 0, operands[i].width));
        }
        var output = new InstructionSemantics.Node(InstructionSemantics.Space.TEMPORARY, operands.length, 0, width);
        return calculate(new InstructionSemantics.Operation(kind, output, inputs), List.of(), temps, Map.of(), matchingSite);
    }

    private record CaptureStage(CodeCapture capture, CodeCondition condition, RulePattern matcher) {}

    /** Depth-first scheduling only: retain siblings and run the last enqueued state first. */
    private static final class StateQueue {
        private final ArrayDeque<State> queue = new ArrayDeque<>();
        private java.util.function.ToLongFunction<State> priority;

        void add(State state) {
            ExecutionDependencies.retain(state.dependency);
            if (state.region != null) state.region.pending++;
            queue.addLast(state);
        }

        State removeNext() {
            State state;
            if (priority == null) state = queue.removeLast();
            else {
                state = null;
                long best = Long.MAX_VALUE;
                for (State candidate : queue) {
                    long rank = priority.applyAsLong(candidate);
                    if (rank <= best) { state = candidate; best = rank; }
                }
                queue.removeLastOccurrence(state);
            }
            if (state.region != null) state.region.pending--;
            return state;
        }
        boolean isEmpty() { return queue.isEmpty(); }
        void clear(ExecutionDependencies<VisitRegistration> dependencies) {
            while (!queue.isEmpty()) dependencies.release(removeNext().dependency);
        }
    }

    /** A resumable leaf owns its path queue and never repeats a processed prefix. */
    private final class Leaf extends Work {
        private RulePattern pattern;
        private final RulePattern terminalPattern;
        private final List<CaptureStage> stages = new ArrayList<>();
        private final Set<Integer> acceptedStages = new HashSet<>(), excludedStages = new HashSet<>();
        private final Set<Integer> requiredStages = new HashSet<>(), activeSelectors = new HashSet<>();
        private CaptureState activeProgress = CaptureState.EMPTY;
        private MergeRegion activeRegion;
        private final Set<MergeRegion> regions = new LinkedHashSet<>();
        private final Map<Long, Long> forwardRegions = new HashMap<>();
        private long mergedRegions, selectedRegions, pairedRegions, registerConflicts, contextConflicts;
        private final CodeScope scope;
        private final CodeRoot root;
        private long entry;
        private List<Value> initial;
        private final ExecutionDependencies<VisitRegistration> dependencies = new ExecutionDependencies<>(this::settleVisit);
        private ExecutionDependencies.Node<VisitRegistration> activeDependency;
        private final StateQueue pending = new StateQueue();
        private final Map<Long, VisitBucket> visited = new HashMap<>();
        private final Set<Long> invariants = new HashSet<>();
        private final SemanticLiveness liveness = new SemanticLiveness(session::checkpoint);
        private final Map<Long, List<InstructionSemantics.Operation>> observedOperations = new HashMap<>();
        private Set<Value> queryValues;
        private final List<ReturnValue> returns = new ArrayList<>();
        private final List<Tuple> hits = new ArrayList<>();
        private boolean closed = true;
        private final Set<String> coverageReasons = new LinkedHashSet<>();
        private final Map<Value, CodePrivateRegion> privateRegions = new LinkedHashMap<>();
        private boolean privateAccessRecorded, separationApplied;
        private final List<CodeMemorySpan> separatedSpans = new ArrayList<>();
        private final List<CodeMemoryAccess> separatedAccesses = new ArrayList<>();
        private boolean accessSeparationApplied;
        private LocalTargetSearch localTargets;
        private final Map<Long, LocalTargetSearch> returnTargets = new HashMap<>();

        private boolean privateAddress(Value value) {
            Value root = base(value);
            return root.form == Form.ROOT && privateRegions.containsKey(root);
        }

        private boolean containsPrivateAddress(Value value) {
            if (privateRegions.isEmpty() || value == null) return false;
            Set<Value> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            ArrayDeque<Value> work = new ArrayDeque<>();
            work.add(value);
            while (!work.isEmpty()) {
                session.checkpoint();
                Value item = work.removeLast();
                // A load's address is not a dependency of the loaded pointer's provenance.
                if (item == UNKNOWN || item.form == Form.LOAD || !seen.add(item)) continue;
                if (privateAddress(item)) return true;
                if (item.a != null) work.add(item.a);
                if (item.b != null) work.add(item.b);
            }
            return false;
        }

        private boolean inPrivateRegion(Value address, int width) {
            CodePrivateRegion region = privateRegions.get(base(address));
            long offset = displacement(address);
            return region != null && width > 0 && width <= region.byteSize()
                    && offset >= region.byteOffset()
                    && offset <= region.byteOffset() + region.byteSize() - width;
        }

        private boolean matchesAccessSeparation(Value address, int width) {
            if (containsPrivateAddress(address)) return false;
            for (CodeMemoryAccess access : separatedAccesses) {
                if (access.byteSize() != width) continue;
                boolean[] uncertain = {false};
                if (match(access.address(), address, null, entry, new Tuple(), new Value[1], uncertain)
                        && !uncertain[0]) return true;
            }
            return false;
        }

        private boolean separatedAccess(Value address, int width) {
            if (matchesAccessSeparation(address, width)) return true;
            for (CodeMemorySpan span : separatedSpans) {
                Long offset = rootOffset(span.root(), address, entry);
                if (offset != null && width > 0 && width <= span.byteSize()
                        && offset >= span.byteOffset()
                        && offset <= span.byteOffset() + span.byteSize() - width) return true;
            }
            return false;
        }

        private void separationApplied(Value address, int width) {
            if (matchesAccessSeparation(address, width)) {
                if (!accessSeparationApplied) {
                    accessSeparationApplied = true;
                    obligations.add(new CodeSemanticProof.Obligation(scope, "AccessSeparation",
                            CodeSemanticProof.Status.SATISFIED, true,
                            new StableCode("code.declared_access_separation_applied")));
                }
                return;
            }
            if (!separationApplied) {
                separationApplied = true;
                obligations.add(new CodeSemanticProof.Obligation(scope, "MemorySeparation",
                        CodeSemanticProof.Status.SATISFIED, true,
                        new StableCode("code.declared_separation_applied")));
            }
        }

        private void invalidatePrivate(Map<MemoryAddress, Slot> memory) {
            memory.keySet().removeIf(address -> privateRegions.containsKey(address.base));
        }

        private void privateAccess() {
            if (!privateAccessRecorded) {
                privateAccessRecorded = true;
                obligations.add(new CodeSemanticProof.Obligation(scope, "PrivateMemoryAccess",
                        CodeSemanticProof.Status.SATISFIED, true,
                        new StableCode("code.declared_region_access_checked")));
            }
        }


        /** A witness can coexist with several distinct unresolved execution obligations. */
        private void unknown(String code) {
            SemanticPatternRuntime.this.unknown(code);
            if (coverageReasons.add(code)) obligations.add(new CodeSemanticProof.Obligation(
                    scope, "ExecutionCoverage", CodeSemanticProof.Status.UNKNOWN,
                    false, new StableCode(code)));
        }

        Leaf(RulePattern pattern, List<RulePattern.Guarded> guards) {
            scope = scope(pattern);
            guards = new ArrayList<>(guards);
            List<CodePrivateRegion> declaredRegions = new ArrayList<>();
            RulePattern cursor = pattern;
            while (cursor instanceof RulePattern.CaptureValue || cursor instanceof RulePattern.CaptureAtomicResult
                    || cursor instanceof RulePattern.Guarded || cursor instanceof RulePattern.OnFirstAtomic
                    || cursor instanceof RulePattern.WithPrivateMemory || cursor instanceof RulePattern.WithMemorySeparation
                    || cursor instanceof RulePattern.WithAccessSeparation) {
                if (cursor instanceof RulePattern.WithAccessSeparation separation) {
                    separatedAccesses.addAll(separation.accesses());
                    cursor = separation.child();
                } else if (cursor instanceof RulePattern.WithMemorySeparation separation) {
                    separatedSpans.addAll(separation.spans());
                    cursor = separation.child();
                } else if (cursor instanceof RulePattern.WithPrivateMemory memory) {
                    declaredRegions.addAll(memory.regions());
                    cursor = memory.child();
                } else if (cursor instanceof RulePattern.OnFirstAtomic select) {
                    stages.add(new CaptureStage(null, null, select));
                    cursor = select.child();
                } else if (cursor instanceof RulePattern.CaptureValue capture) {
                    stages.add(new CaptureStage(capture.capture(), capture.condition(),
                            new RulePattern.ValueAt(capture.scope(), CodePatterns.argument(0), capture.kind(), capture.expected())));
                    cursor = capture.child();
                } else if (cursor instanceof RulePattern.CaptureAtomicResult capture) {
                    stages.add(new CaptureStage(capture.capture(), capture.condition(), capture.access()));
                    cursor = capture.child();
                } else {
                    var guard = (RulePattern.Guarded) cursor;
                    guards.add(guard); cursor = guard.child();
                }
            }
            activateStages(0);
            terminalPattern = cursor;
            this.pattern = terminalPattern;
            root = root(terminalPattern);
            Long start = symbols.get(scope.function());
            if (start == null) {
                if (!predicate
                        && !(pattern instanceof RulePattern.Exists)
                        && missing.contains(scope.function())) {
                    result = new Relation(List.of(), true);
                    return;
                }
                unknown("code.symbol_dependency_unavailable");
                result = new Relation(List.of(), false);
                return;
            }
            if (start < 0 || (start & 3) != 0 || start >= end) {
                unknown("code.mapping_unproven");
                result = new Relation(List.of(), false);
                return;
            }
            Set<CodeRoot> roots = new LinkedHashSet<>();
            separatedSpans.forEach(span -> roots.add(span.root()));
            separatedAccesses.forEach(access -> roots.addAll(CodeExpression.roots(access.address())));
            if (root != null)
                roots.add(root);
            expressions(terminalPattern).forEach(expression -> roots.addAll(CodeExpression.roots(expression)));
            for (var capture : stages) {
                expressions(capture.matcher()).forEach(expression -> roots.addAll(CodeExpression.roots(expression)));
                if (capture.condition() != null) {
                    roots.addAll(CodeExpression.roots(capture.condition().left()));
                    roots.addAll(CodeExpression.roots(capture.condition().right()));
                }
            }
            for (CodeRoot declared : roots) {
                while (declared instanceof CodeRoot.PointerLoad pointer) declared = pointer.parent();
                if (declared instanceof CodeRoot.GlobalAddress global) {
                    if (!globalAligned || !symbols.containsKey(global.symbol())) {
                        unknown(!globalAligned ? "code.global_mapping_unproven"
                                               : "code.symbol_dependency_unavailable");
                        result = new Relation(List.of(), false);
                        return;
                    }
                }
            }
            entry = ++identity;
            initial = new ArrayList<>(Collections.nCopies(InstructionSemantics.REGISTER_COUNT, UNKNOWN));
            for (int i = 0; i < 30; i++) initial.set(i, value(Form.ROOT, 8, i, null, null, entry, 0));
            for (CodePrivateRegion region : declaredRegions)
                privateRegions.put(initial.get(region.entryRegister()), region);
            Value continuation = value(Form.CONTINUATION, 8, 0, null, null, ++identity, 0);
            initial.set(30, continuation);
            initial.set(31, value(Form.STACK, 8, 0, null, null, entry, 0));
            initial.set(37, value(Form.ROOT, 8, 37, null, null, entry, 0));
            initial.set(43, value(Form.ROOT, 8, 43, null, null, entry, 0));
            for (int register : new int[]{InstructionSemantics.TPIDR_EL1, InstructionSemantics.TPIDR_EL2})
                initial.set(register, value(Form.ROOT, 8, register, null, null, entry, 0));
            Frame outer =
                    new Frame(
                            start,
                            0,
                            continuation,
                            initial.get(31),
                            List.copyOf(initial.subList(19, 30)), List.of());
            Map<Value, Boolean> assumptions = new HashMap<>();
            for (var guard : guards) {
                Value key = initial.get(guard.root() instanceof CodeRoot.Argument a ? a.index() : 37);
                if (containsPrivateAddress(key)) {
                    unknown("code.private_memory_condition_unproven");
                    result = new Relation(List.of(), false);
                    return;
                }
                boolean nonzero = guard.guard() == RulePattern.Guard.ROOT_NONZERO;
                Boolean old = assumptions.putIfAbsent(key, nonzero);
                if (old != null && old != nonzero) {
                    unknown("code.inconsistent_domain");
                    result = new Relation(List.of(), false);
                    return;
                }
            }
            queryValues = new HashSet<>(assumptions.keySet());
            for (CodeRoot declared : roots) {
                while (declared instanceof CodeRoot.PointerLoad pointer) declared = pointer.parent();
                if (declared instanceof CodeRoot.Argument argument)
                    queryValues.add(initial.get(argument.index()));
                else if (declared instanceof CodeRoot.SystemRegister)
                    queryValues.add(initial.get(37));
            }
            if (inference && stages.isEmpty() && terminalPattern instanceof RulePattern.ValueAt at
                    && at.kind() == RulePattern.UseKind.LOAD_RESULT) {
                localTargets = new LocalTargetSearch(start, end, at.expression().width().byteCount(),
                        readDepth(at.expression()), pc -> {
                            var site = session.site(image, factory, pc, pc, end);
                            if (site.result() instanceof Aarch64Decoder.LiftResult.Failed failure)
                                throw new SemanticCodeSession.Stop("code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT), true);
                            return site.result() instanceof Aarch64Decoder.LiftResult.Lifted lifted
                                    ? lifted.semantics().operations() : null;
                        }, session::checkpoint);
                for (String callee : scope.callees()) {
                    Long pc = symbols.get(callee);
                    if (pc != null) returnTargets.put(pc, new LocalTargetSearch(pc, end, 0, 0,
                            address -> {
                                var site = session.site(image, factory, address, address, end);
                                return site.result() instanceof Aarch64Decoder.LiftResult.Lifted lifted
                                        ? lifted.semantics().operations() : null;
                            }, session::checkpoint));
                }
                pending.priority = state -> {
                    if (state.frames.size() == 1) return localTargets.priority(state.pc);
                    Frame frame = state.frames.get(state.frames.size() - 1);
                    var targets = returnTargets.get(frame.function);
                    long distance = targets == null ? 0 : targets.priority(state.pc);
                    return localTargets.priority(state.frames.get(1).returnPc) + distance;
                };
            }
            pending.add(new State(start, List.copyOf(initial), Map.copyOf(assumptions), Map.of(),
                    List.of(outer), Set.of(), UNKNOWN, false, CaptureState.EMPTY, null, null));
        }

        @Override void advance() {
            try {
                if (!pending.isEmpty()) {
                    State state = pending.removeNext(); // transfers its ticket to this instruction
                    activeRegion = state.region;
                    activeDependency = state.dependency;
                    try {
                        process(state);
                        releaseFinishedRegion(state.region);
                        releaseFinishedRegion(activeRegion);
                    } finally {
                        if (activeDependency != state.dependency) dependencies.release(activeDependency);
                        dependencies.release(state.dependency);
                        activeDependency = null;
                    }
                }
            } catch (SemanticCodeSession.Stop stop) {
                stopped(scope, stop);
                closed = false;
                clearPending();
            }
            if (localTargets != null && localTargets.exhausted() && !pending.isEmpty()) {
                unknown("code.search_not_exhausted");
                closed = false;
                clearPending();
            }
            if (pending.isEmpty() && !regions.isEmpty()) {
                for (MergeRegion region : regions) {
                    if (region.arrival != null) {
                        pending.add(withRegion(region.arrival, null));
                        dependencies.release(region.arrival.dependency);
                        region.arrival = null;
                    }
                }
                regions.clear();
            }
            if (pending.isEmpty()) result = finishRelation();
        }

        private void clearPending() {
            pending.clear(dependencies);
            for (MergeRegion region : regions) {
                if (region.arrival != null) dependencies.release(region.arrival.dependency);
                region.arrival = null;
            }
            regions.clear();
        }

        private record ProofValue(Value value, long dependencies) {}
        private record ProofStep(long pc, List<ProofValue> registers, Set<Long> path) {}

        /** A failed optimization proof never changes execution, coverage or global liveness. */
        private long terminalSuffixLive(State state, long live) {
            if (state.frames.size() != 1 || !stages.isEmpty()
                    || pattern instanceof RulePattern.CallArgument
                    || pattern instanceof RulePattern.CallArguments) return live;
            Frame frame = state.frames.get(0);
            var registers = new ArrayList<ProofValue>();
            for (int i = 0; i < state.registers.size(); i++)
                registers.add(new ProofValue(state.registers.get(i), 1L << i));
            var work = new ArrayDeque<ProofStep>();
            work.add(new ProofStep(state.pc, registers, Set.of()));
            long required = (1L << 31) | (1L << 37) | (1L << 43)
                    | (1L << InstructionSemantics.TPIDR_EL1) | (1L << InstructionSemantics.TPIDR_EL2);
            int steps = 0;
            while (!work.isEmpty()) {
                session.checkpoint();
                ProofStep step = work.removeFirst();
                // Bounded proof effort, not a new execution limit or a coverage failure.
                if (++steps > 64 || step.path.contains(step.pc)) return live;
                var operations = observedOperations.get(step.pc);
                if (operations == null) return live;
                var path = new HashSet<>(step.path);
                path.add(step.pc);
                var regs = new ArrayList<>(step.registers);
                Value entrySp = regs.get(31).value;
                regs.set(36, new ProofValue(constant(8, step.pc), 0));
                var temps = new HashMap<Long, ProofValue>();
                List<Long> successors = List.of(step.pc + 4);
                for (var op : operations) {
                    boolean supported = switch (op.kind()) {
                        case COPY, ADD, SUBTRACT, LOAD, ZERO_EXTEND, UNSIGNED_LESS_EQUAL,
                                SIGNED_BORROW, SIGNED_LESS, EQUAL, NOT_EQUAL, BOOLEAN_NOT,
                                OPAQUE_BOOLEAN, CALL, BRANCH, CONDITIONAL_BRANCH, RETURN -> true;
                        default -> false;
                    };
                    if (!supported) return live;
                    var inputs = new ArrayList<ProofValue>();
                    long dependencies = 0;
                    for (var node : op.inputs()) {
                        ProofValue input = proofRead(node, regs, temps);
                        inputs.add(input);
                        dependencies |= input.dependencies;
                    }
                    // Includes rule-visible reads/operations and all branch/failure inputs.
                    required |= dependencies;
                    if (op.kind() == InstructionSemantics.Kind.CALL) {
                        var target = op.inputs().get(0);
                        if (target.space() != InstructionSemantics.Space.MACHINE_ADDRESS
                                || scope.callees().stream().anyMatch(
                                        name -> Objects.equals(symbols.get(name), target.id()))) return live;
                        for (int i = 0; i < 8; i++) required |= regs.get(i).dependencies;
                        successors = List.of();
                        break;
                    }
                    if (op.kind() == InstructionSemantics.Kind.RETURN) {
                        required |= regs.get(0).dependencies;
                        for (int i = 19; i <= 31; i++) required |= regs.get(i).dependencies;
                        if (!inputs.get(0).value.equals(frame.continuation)
                                || !regs.get(31).value.equals(frame.sp)) return live;
                        for (int i = 19; i < 30; i++)
                            if (!regs.get(i).value.equals(frame.saved.get(i - 19))) return live;
                        successors = List.of();
                        break;
                    }
                    if (op.kind() == InstructionSemantics.Kind.BRANCH
                            || op.kind() == InstructionSemantics.Kind.CONDITIONAL_BRANCH) {
                        var target = op.inputs().get(0);
                        if (target.space() != InstructionSemantics.Space.MACHINE_ADDRESS) return live;
                        successors = op.kind() == InstructionSemantics.Kind.BRANCH
                                ? List.of(target.id()) : List.of(step.pc + 4, target.id());
                        break;
                    }
                    var output = op.output();
                    if (output == null || output.byteOffset() != 0) return live;
                    Value a = inputs.isEmpty() ? UNKNOWN : inputs.get(0).value;
                    Value b = inputs.size() < 2 ? UNKNOWN : inputs.get(1).value;
                    Value result = UNKNOWN;
                    if (op.kind() == InstructionSemantics.Kind.COPY) result = a;
                    else if (op.kind() == InstructionSemantics.Kind.ZERO_EXTEND && a.form == Form.CONSTANT)
                        result = constant(output.size(), a.bits);
                    else if (op.kind() == InstructionSemantics.Kind.ADD
                            || op.kind() == InstructionSemantics.Kind.SUBTRACT)
                        result = proofSum(a, b, output.size(), op.kind() == InstructionSemantics.Kind.SUBTRACT);
                    else if (op.kind() == InstructionSemantics.Kind.LOAD) {
                        Value accessSp = displacement(entrySp) < displacement(regs.get(31).value)
                                ? entrySp : regs.get(31).value;
                        boolean owned = base(a).form == Form.STACK
                                ? inFrame(a, output.size(), accessSp, frame)
                                : inPrivateRegion(a, output.size()) && !separatedAccess(a, output.size());
                        Slot slot = owned ? state.stack.get(new MemoryAddress(base(a), displacement(a))) : null;
                        if (slot != null && slot.width == output.size()) result = slot.value;
                    }
                    ProofValue computed = new ProofValue(result, dependencies);
                    if (output.space() == InstructionSemantics.Space.REGISTER)
                        regs.set((int) output.id(), computed);
                    else if (output.space() == InstructionSemantics.Space.TEMPORARY)
                        temps.put(output.id(), computed);
                    else return live;
                }
                for (long next : successors)
                    work.add(new ProofStep(next, regs, path));
            }
            return live & required;
        }

        private ProofValue proofRead(InstructionSemantics.Node node, List<ProofValue> registers,
                Map<Long, ProofValue> temps) {
            if (node.space() == InstructionSemantics.Space.CONSTANT)
                return new ProofValue(constant(node.size(), node.id()), 0);
            ProofValue source = switch (node.space()) {
                case REGISTER -> registers.get((int) node.id());
                case TEMPORARY -> temps.getOrDefault(node.id(), new ProofValue(UNKNOWN, 0));
                default -> new ProofValue(UNKNOWN, 0);
            };
            Value value = source.value;
            if (node.byteOffset() != 0 || value.width < node.size()) value = UNKNOWN;
            else if (value.width != node.size())
                value = value.form == Form.CONSTANT ? constant(node.size(), value.bits) : UNKNOWN;
            return new ProofValue(value, source.dependencies);
        }

        /** Address-only partial evaluation; does not allocate fresh values or charge execution work. */
        private Value proofSum(Value a, Value b, int width, boolean subtract) {
            if (!subtract && a.form == Form.CONSTANT && b.form != Form.CONSTANT) {
                Value swap = a; a = b; b = swap;
            }
            if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                return constant(width, subtract ? a.bits - b.bits : a.bits + b.bits);
            if (width != 8 || a == UNKNOWN || b.form != Form.CONSTANT) return UNKNOWN;
            try {
                long offset = Math.addExact(displacement(a), subtract ? Math.negateExact(b.bits) : b.bits);
                return offset == 0 ? base(a) : new Value(Form.ADDRESS, 8, offset, base(a), null,
                        0, 0, base(a).depth + 1);
            } catch (ArithmeticException overflow) { return UNKNOWN; }
        }

        /**
         * Enqueued paths are already feasible. Independent, unreachable old components can be
         * forgotten existentially; supported new branch conditions are still checked below.
         */
        private Map<Value, Boolean> retireConditions(Map<Value, Boolean> conditions,
                List<Value> registers, Map<Long, Value> temporaries, Map<MemoryAddress, Slot> memory,
                List<Frame> frames, Value monitor, Value branch) {
            Set<Value> live = liveValues(registers, memory, frames, activeProgress, monitor, queryValues);
            // Any later rule may refer to its entry arguments, not only the current matcher.
            initial.forEach(value -> collectLive(value, live));
            temporaries.values().forEach(value -> collectLive(value, live));
            collectLive(branch, live);
            Set<Value> retained = relevantConditions(conditions, live);
            if (retained.size() == conditions.size()) return conditions;
            Map<Value, Boolean> result = new HashMap<>();
            conditions.forEach((condition, truth) -> {
                if (retained.contains(condition)) result.put(condition, truth);
            });
            return result;
        }

        private void releaseFinishedRegion(MergeRegion region) {
            if (region != null && region.pending == 0 && regions.remove(region)) {
                if (region.arrival != null) {
                    pending.add(withRegion(region.arrival, null));
                    dependencies.release(region.arrival.dependency);
                }
                region.arrival = null;
            }
        }

        private State withRegion(State state, MergeRegion region) {
            return new State(state.pc, state.registers, state.conditions, state.stack,
                    state.frames, state.path, state.exclusive, state.localEvent, state.progress, region, state.dependency);
        }

        /** Find a common successor of two finite forward, single-successor arms. */
        private long forwardRegion(long branch, long target) {
            if (target <= branch + 4 || target >= end || (target & 3) != 0) return -1;
            Long cached = forwardRegions.get(branch);
            if (cached != null) return cached;
            long left = branch + 4, right = target;
            while (left != right) {
                session.checkpoint();
                long pc = Math.min(left, right);
                var result = session.site(image, factory, pc, pc, end).result();
                if (!(result instanceof Aarch64Decoder.LiftResult.Lifted lifted)) {
                    forwardRegions.put(branch, -1L); return -1;
                }
                long next = pc + 4;
                for (var operation : lifted.semantics().operations()) {
                    switch (operation.kind()) {
                        case CONDITIONAL_BRANCH, CALL, INDIRECT_CALL, RETURN, TRAP, WAIT_FOR_EVENT,
                                LOAD_EXCLUSIVE, STORE_EXCLUSIVE, ATOMIC_COMPARE_EXCHANGE,
                                ATOMIC_SET, ATOMIC_CLEAR, ATOMIC_ADD -> {
                            forwardRegions.put(branch, -1L); return -1;
                        }
                        case BRANCH -> next = operation.inputs().get(0).id();
                        default -> {}
                    }
                }
                if (next <= pc || next >= end || (next & 3) != 0) {
                    forwardRegions.put(branch, -1L); return -1;
                }
                if (left < right) left = next; else right = next;
            }
            forwardRegions.put(branch, left);
            return left;
        }

        private boolean arrive(State state) {
            MergeRegion region = state.region;
            if (region.arrival == null) {
                ExecutionDependencies.retain(state.dependency);
                region.arrival = state;
                return true;
            }
            State first = region.arrival;
            region.arrival = null;
            regions.remove(region);
            try {
                pairedRegions++;
                State a = entryKey(first, liveness.at(state.pc)), b = entryKey(state, liveness.at(state.pc));
                if (!a.registers.equals(b.registers)) registerConflicts++;
                Boolean x = first.conditions.get(region.guard), y = state.conditions.get(region.guard);
                boolean complementary = x != null && y != null && x != y
                        && first.conditions.equals(SharedState.map(region.prefix).plus(region.guard, x))
                        && state.conditions.equals(SharedState.map(region.prefix).plus(region.guard, y));
                if (complementary && a.registers.equals(b.registers) && a.stack.equals(b.stack)
                        && a.frames.equals(b.frames) && a.exclusive.equals(b.exclusive)
                        && a.localEvent == b.localEvent && a.progress.equals(b.progress)) {
                    var history = GuardedHistory.choice(region.guard,
                            x ? first.path : state.path, x ? state.path : first.path);
                    var joined = dependencies.create(null, first.dependency, state.dependency);
                    try {
                        pending.add(new State(state.pc, a.registers, region.prefix, a.stack,
                                a.frames, history, a.exclusive, a.localEvent, a.progress, null, joined));
                    } finally { dependencies.release(joined); }
                    mergedRegions++;
                } else {
                    if (a.registers.equals(b.registers)) contextConflicts++;
                    pending.add(withRegion(first, null));
                    pending.add(withRegion(state, null));
                }
                return true;
            } finally { dependencies.release(first.dependency); }
        }

        private record HistoryWork(GuardedHistory<Value> history, Set<Long> suffix,
                Map<Value, Boolean> conditions) {}

        /** Only loop re-entry expands historical alternatives; forward execution stays shared. */
        private boolean restoreHistory(State state) {
            GuardedHistory<Value> history = GuardedHistory.freeze(state.path);
            if (history.guard == null || !history.contains(state.pc)) return false;
            if (state.region != null) {
                // History restoration can create more than two arms. Leave this candidate
                // region rather than confuse their arrivals with the original sibling pair.
                state.region.cancelled = true;
                if (regions.remove(state.region) && state.region.arrival != null) {
                    pending.add(withRegion(state.region.arrival, null));
                    dependencies.release(state.region.arrival.dependency);
                }
                state.region.arrival = null;
                state = withRegion(state, null);
            }
            var work = new ArrayDeque<HistoryWork>();
            work.add(new HistoryWork(history, Set.of(), state.conditions));
            while (!work.isEmpty()) {
                session.checkpoint();
                HistoryWork item = work.removeLast();
                var suffix = SharedState.set(item.suffix).plusAll(item.history.suffix);
                if (item.history.guard == null) {
                    pending.add(new State(state.pc, state.registers, item.conditions, state.stack,
                            state.frames, suffix, state.exclusive, state.localEvent, state.progress, state.region, state.dependency));
                    continue;
                }
                for (boolean truth : new boolean[] {false, true}) {
                    Boolean old = item.conditions.get(item.history.guard);
                    if (old != null && old != truth) continue;
                    var conditions = SharedState.map(item.conditions).plus(item.history.guard, truth);
                    Boolean possible = feasible(conditions);
                    if (possible == null) { unknown("code.path_unproven"); closed = false; }
                    else if (possible) work.add(new HistoryWork(truth ? item.history.yes : item.history.no,
                            suffix, conditions));
                }
            }
            return true;
        }

        private void process(State state) {
            if (localTargets != null && state.frames.size() == 1 && !localTargets.hasTarget(state.pc)) {
                unknown("code.search_not_exhausted");
                closed = false;
                return;
            }
            if (state.region != null && state.region.cancelled) state = withRegion(state, null);
            if (state.region != null && state.pc == state.region.join && arrive(state)) return;
            if (restoreHistory(state)) return;
            activeRegion = state.region;
            activeProgress = state.progress;
            pattern = activeProgress.phase < stages.size()
                    ? stages.get(activeProgress.phase).matcher()
                    : terminalPattern;
            if (state.pc < 0 || state.pc >= end || (state.pc & 3) != 0) {
                unknown("code.coverage_open");
                closed = false;
                return;
            }
            SemanticCodeSession.Site site;
            try {
                site = session.site(image, factory, state.pc, state.pc, end);
            } catch (SemanticCodeSession.Stop stop) {
                stopped(scope, stop);
                closed = false;
                clearPending();
                return;
            }
            words.put(state.pc, site.word());
            matchingSite = state.pc;
            if (site.result() instanceof Aarch64Decoder.LiftResult.Failed failure)
                throw new SemanticCodeSession.Stop(
                        "code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT),
                        true);
            if (site.result() instanceof Aarch64Decoder.LiftResult.Unknown unknown) {
                unknown("code." + unknown.reason().name().toLowerCase(Locale.ROOT));
                closed = false;
                return;
            }
            List<InstructionSemantics.Operation> operations =
                    ((Aarch64Decoder.LiftResult.Lifted) site.result()).semantics().operations();
            observedOperations.putIfAbsent(state.pc, operations);
            long live = liveness.observe(state.pc, operations);
            VisitBucket bucket = visitsAt(state.pc, live);
            Map<Visit, Map<Visit, Integer>> visits = bucket.variants;
            State keyState = entryKey(state, terminalSuffixLive(state,
                    rootReturnLive(state, operations, live)));
            VisitKeys keys = visitKeys(keyState, queryValues);
            Visit invariant = keys.invariant;
            Visit projectionKey = keys.pruning;
            Map<Visit, Integer> variants = visits.computeIfAbsent(projectionKey, ignored -> new HashMap<>());
            boolean repeated = variants.containsKey(invariant);
            boolean cycle = state.path.contains(state.pc);
            if (repeated || cycle && !variants.isEmpty()) {
                if (!repeated || !predicate && pattern instanceof RulePattern.Returns && cycle) {
                    unknown("code.loop_unproven");
                    closed = false;
                } else if (cycle && invariants.add(state.pc)) {
                    obligations.add(new CodeSemanticProof.Obligation(scope, "StateInvariant",
                            CodeSemanticProof.Status.SATISFIED, true,
                            new StableCode("code.state_invariant")));
                }
                return;
            }
            VisitRegistration registration = new VisitRegistration(state.pc, projectionKey, invariant);
            bucket.registrations.add(registration);
            variants.merge(invariant, 1, Integer::sum);
            activeDependency = dependencies.create(registration, activeDependency);
            session.stateChange();
            Map<Value, Boolean> conditions = new SharedState.MapBuilder<>(state.conditions);
            boolean capturedThisInstruction = false;
            List<Value> regs = new ArrayList<>(state.registers);
            regs.set(36, constant(8, state.pc));
            Map<Long, Value> temps = new HashMap<>();
            Map<MemoryAddress, Slot> stack = new SharedState.MapBuilder<>(state.stack);
            Set<Long> path = new GuardedHistory.Builder<Value>(state.path);
            path.add(state.pc);
            if (pattern instanceof RulePattern.Exists exists
                    && eventMatches(exists.event(), operations)) {
                Tuple tuple = captureTuple(activeProgress);
                path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                hits.add(tuple); supportRevision++;
            }
            Value monitor = state.exclusive;
            boolean localEvent = state.localEvent;
            boolean ended = false;
            for (var op : operations) {
                if (ended)
                    throw new SemanticCodeSession.Stop("code.control_tail", true);
                // Cache prefetch does not define a program-visible value or memory write.
                // This interpreter projects register/value relations, not cache/timing state.
                if (op.kind() == InstructionSemantics.Kind.PREFETCH)
                    continue;
                // A scheduling hint neither signals/consumes an event nor proves progress.
                if (op.kind() == InstructionSemantics.Kind.YIELD_HINT)
                    continue;
                if (op.kind() == InstructionSemantics.Kind.EVENT_SIGNAL_LOCAL) {
                    localEvent = true;
                    continue;
                }
                if (op.kind() == InstructionSemantics.Kind.WAIT_FOR_EVENT) {
                    if (!localEvent) {
                        unknown("code.wait_resume_unproven");
                        closed = false;
                        ended = true;
                    }
                    localEvent = false;
                    continue;
                }
                // Keep the barrier in the lifted trace; scalar relations do not prove ordering.
                if (op.kind() == InstructionSemantics.Kind.MEMORY_BARRIER)
                    continue;
                // Only the adapter's admitted opaque scalar system state is affected.
                // Its reads remain UNKNOWN; no write value is forwarded and no interrupt
                // masking, waiting progress, or system-access privilege is proved here.
                if (op.kind() == InstructionSemantics.Kind.OPAQUE_SYSTEM_WRITE)
                    continue;
                RulePattern.AtomicEvent event = switch (op.kind()) {
                    case LOAD_EXCLUSIVE -> RulePattern.AtomicEvent.EXCLUSIVE_LOAD;
                    case STORE_EXCLUSIVE -> RulePattern.AtomicEvent.EXCLUSIVE_STORE;
                    case ATOMIC_COMPARE_EXCHANGE -> RulePattern.AtomicEvent.COMPARE_EXCHANGE;
                    case ATOMIC_SET -> RulePattern.AtomicEvent.SET;
                    case ATOMIC_CLEAR -> RulePattern.AtomicEvent.CLEAR;
                    case ATOMIC_ADD -> RulePattern.AtomicEvent.ADD;
                    default -> null;
                };
                if (!capturedThisInstruction && event != null) {
                    while (pattern instanceof RulePattern.OnFirstAtomic select) {
                        int phase = activeProgress.phase;
                        if (select.event() != event) {
                            excludedStages.add(phase);
                            ended = true;
                            break;
                        }
                        acceptedStages.add(phase);
                        activeProgress = new CaptureState(phase + 1, activeProgress.captures,
                                activeProgress.offsets, activeProgress.sites);
                        activateStages(phase + 1);
                        pattern = activeProgress.phase < stages.size()
                                ? stages.get(activeProgress.phase).matcher() : terminalPattern;
                    }
                    // A rejected event excludes the entire continuation, including
                    // trailing effects of this instruction (for example LDAXR acquire).
                    if (ended) break;
                }
                RulePattern.AtomicKind atomicKind = switch (op.kind()) {
                    case STORE_EXCLUSIVE -> RulePattern.AtomicKind.EXCLUSIVE_STORE;
                    case ATOMIC_COMPARE_EXCHANGE -> RulePattern.AtomicKind.COMPARE_EXCHANGE;
                    case ATOMIC_SET -> RulePattern.AtomicKind.SET;
                    case ATOMIC_CLEAR -> RulePattern.AtomicKind.CLEAR;
                    case ATOMIC_ADD -> RulePattern.AtomicKind.ADD;
                    default -> null;
                };
                if (atomicKind != null) {
                    boolean captureResult = activeProgress.phase < stages.size()
                            && pattern instanceof RulePattern.AtomicAccess;
                    boolean matched = false;
                    boolean[] uncertain = {false};
                    Tuple atomicTuple = captureTuple(activeProgress);
                    if (pattern instanceof RulePattern.AtomicAccess atomic
                            && atomic.kind() == atomicKind) {
                        matched = match(atomic.address(), read(op.inputs().get(0), regs, temps),
                                null, entry, atomicTuple, new Value[1], uncertain);
                        for (int n = 0; matched && n < atomic.operands().size(); n++) {
                            Value operand = read(op.inputs().get(n + 1), regs, temps);
                            matched = op.inputs().get(n + 1).size()
                                            == atomic.operands().get(n).width().byteCount()
                                    && match(atomic.operands().get(n), operand, null, entry,
                                            atomicTuple, new Value[1], uncertain);
                        }
                        if (matched && !captureResult) {
                            path.forEach(pc -> atomicTuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(atomicTuple); supportRevision++;
                        }
                    }
                    if (uncertain[0]) {
                        unknown("code.atomic_input_unproven"); closed = false;
                    }
                    boolean evaluateResult = !(pattern instanceof RulePattern.AtomicAccess)
                            || captureResult && matched;
                    if (evaluateResult) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        int width = op.inputs().get(1).size();
                        int updateIndex = op.kind() == InstructionSemantics.Kind.ATOMIC_COMPARE_EXCHANGE ? 2 : 1;
                        Value update = read(op.inputs().get(updateIndex), regs, temps);
                        boolean stackEscapes = containsStackAddress(update);
                        boolean escapes = containsPrivateAddress(update);
                        boolean separated = !escapes && separatedAccess(address, width);
                        if (!escapes) {
                            if (separated) separationApplied(address, width);
                            else invalidatePrivate(stack);
                        }
                        if (stackEscapes) {
                            unknown("code.stack_escape_unproven"); closed = false;
                        } else if (escapes) {
                            unknown("code.private_memory_escape_unproven"); closed = false;
                        } else if (privateAddress(address) && !separated) {
                            unknown("code.private_memory_atomic_unproven"); closed = false;
                        } else if (address == UNKNOWN || base(address).form == Form.STACK) {
                            unknown("code.atomic_address_unproven"); closed = false;
                        } else if (op.kind() == InstructionSemantics.Kind.STORE_EXCLUSIVE) {
                            if (monitor.form != Form.EXCLUSIVE_MONITOR || monitor.width != width
                                    || !monitor.a.equals(address)) {
                                unknown("code.exclusive_monitor_unproven"); closed = false;
                            } else {
                                CaptureState before = activeProgress;
                                for (int status : new int[] {0, 1}) {
                                    activeProgress = before;
                                    Value actual = constant(4, status);
                                    Map<Value, Boolean> nextConditions = captureResult
                                            ? admitCapture(new Tuple(atomicTuple), actual, conditions) : conditions;
                                    if (nextConditions == null) continue;
                                    var successor = new ArrayList<>(regs);
                                    writeAtomicResult(op.output(), actual, successor, temps, state.pc);
                                    enqueue(pending, state.pc + 4, successor, nextConditions,
                                            stack, state.frames, path, UNKNOWN, localEvent);
                                }
                                activeProgress = before;
                            }
                        } else {
                            Value prior = value(Form.LOAD, width, 0, address, null, ++identity, state.pc);
                            Map<Value, Boolean> nextConditions = captureResult
                                    ? admitCapture(atomicTuple, prior, conditions) : conditions;
                            if (nextConditions != null) {
                                writeAtomicResult(op.output(), prior, regs, temps, state.pc);
                                // Later reads remain fresh, even after a selected result.
                                enqueue(pending, state.pc + 4, regs, nextConditions, stack,
                                        state.frames, path, UNKNOWN, localEvent);
                            }
                        }
                    }
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.TRAP) {
                    unknown("code.trap_resume_unproven");
                    closed = false;
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.BRANCH) {
                    enqueue(pending, op.inputs().get(0).id(), regs, conditions, stack,
                            state.frames, path, monitor, localEvent);
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.CONDITIONAL_BRANCH) {
                    Value condition = read(op.inputs().get(1), regs, temps);
                    // Separation and address-validity assumptions are not yet part of the
                    // numeric solver. Do not produce a witness from an incompatible address test.
                    if (containsPrivateAddress(condition)) {
                        unknown("code.private_memory_condition_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    if (condition.form == Form.CONSTANT)
                        enqueue(pending,
                                condition.bits != 0 ? op.inputs().get(0).id() : state.pc + 4,
                                regs, conditions, stack, state.frames, path, monitor, localEvent);
                    else if (condition.form == Form.CONDITION || conditionClauses(condition, true) != null) {
                        Value key = existingConditionKey(conditions,
                                condition.form == Form.CONDITION ? condition.a : condition);
                        if (SemanticCodeSession.DEBUG_LIMITS && conditions.size() >= 32 && !conditions.containsKey(key))
                            conditions = retireConditions(conditions, regs, temps, stack,
                                    state.frames, monitor, key);
                        if (SemanticCodeSession.DEBUG_LIMITS && conditions.size() >= 32 && !conditions.containsKey(key))
                            throw new SemanticCodeSession.Stop("code.condition_budget", false);
                        long join = localTargets == null && activeRegion == null && stages.isEmpty() && !conditions.containsKey(key)
                                ? forwardRegion(state.pc, op.inputs().get(0).id()) : -1;
                        if (join >= 0) {
                            activeRegion = new MergeRegion(join, key, conditions);
                            regions.add(activeRegion);
                            selectedRegions++;
                        }
                        for (boolean take : new boolean[] {false, true}) {
                            boolean nonzero = condition.form == Form.CONDITION
                                    ? take == (condition.bits == 1) : take;
                            Boolean previous = conditions.get(key);
                            if (previous != null && previous != nonzero) continue;
                            Map<Value, Boolean> constraints = new SharedState.MapBuilder<>(conditions);
                            constraints.put(key, nonzero);
                            Boolean possible = feasible(constraints);
                            if (possible == null) {
                                unknown("code.path_unproven");
                                closed = false;
                            } else if (possible)
                                enqueue(pending, take ? op.inputs().get(0).id() : state.pc + 4,
                                        regs, constraints, stack, state.frames, path, monitor, localEvent);
                        }
                    } else if (!joinForwardScalarArm(state, op.inputs().get(0).id(), regs,
                            conditions, stack, path, monitor, localEvent)) {
                        unknown("code.path_unproven");
                        closed = false;
                    }
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.CALL
                        || op.kind() == InstructionSemantics.Kind.INDIRECT_CALL) {
                    Value destination = op.kind() == InstructionSemantics.Kind.CALL
                            ? constant(8, op.inputs().get(0).id()) : read(op.inputs().get(0), regs, temps);
                    if (op.kind() == InstructionSemantics.Kind.INDIRECT_CALL
                            && (destination.form != Form.CONSTANT || destination.bits < 0
                            || destination.bits >= end || (destination.bits & 3) != 0)) {
                        unknown("code.call_target_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    long target = destination.bits;
                    if (pattern instanceof RulePattern.CallArguments call
                            && Objects.equals(symbols.get(call.callee()), target)) {
                        Tuple tuple = captureTuple(activeProgress);
                        boolean matched = true, uncertain = false, mismatch = false;
                        for (var input : call.inputs()) {
                            boolean[] unknown = {false};
                            boolean hit = match(input.expression(),
                                    trim(regs.get(input.index()),
                                            input.expression().width().byteCount()),
                                    null, entry, tuple, new Value[1], unknown);
                            matched &= hit;
                            uncertain |= unknown[0];
                            mismatch |= !hit && !unknown[0];
                        }
                        if (matched) {
                            path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(tuple); supportRevision++;
                        } else if (uncertain && !mismatch) {
                            unknown("code.call_value_unproven");
                            closed = false;
                        }
                        ended = true;
                        continue;
                    }
                    if (pattern instanceof RulePattern.CallArgument call
                            && Objects.equals(symbols.get(call.callee()), target)) {
                        boolean[] uncertain = {false};
                        Tuple tuple = captureTuple(activeProgress);
                        if (match(call.expression(),
                                    trim(regs.get(call.argument()),
                                            call.expression().width().byteCount()),
                                    root, entry, tuple, new Value[1], uncertain)) {
                            path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(tuple); supportRevision++;
                        } else if (uncertain[0]) {
                            unknown("code.call_value_unproven");
                            closed = false;
                        }
                        ended = true;
                        continue;
                    }
                    boolean admitted = scope.callees().stream().anyMatch(
                            name -> Objects.equals(symbols.get(name), target));
                    if (regs.subList(0, 8).stream().anyMatch(this::containsPrivateAddress)) {
                        unknown("code.private_memory_escape_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    boolean stackArgument = regs.subList(0, 8).stream()
                            .anyMatch(v -> base(v).form == Form.STACK);
                    if (regs.subList(0, 8).stream().anyMatch(v -> containsStackAddress(v)
                            && (!admitted || base(v).form != Form.STACK))) {
                        unknown("code.stack_escape_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    if (!admitted || SemanticCodeSession.DEBUG_LIMITS && state.frames.size() > 2
                            || state.frames.stream().anyMatch(
                                    frame -> frame.function == target)) {
                        unknown("code.call_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    var link = value(Form.CONTINUATION, 8, 0, null, null, ++identity, state.pc);
                    List<Frame> frames = new ArrayList<>(state.frames);
                    frames.add(new Frame(target, state.pc + 4, link, regs.get(31),
                            List.copyOf(regs.subList(19, 30)),
                            stackArgument ? borrowStack(regs.get(31), state.frames.get(state.frames.size() - 1)) : List.of()));
                    regs.set(30, link);
                    enqueue(pending, target, regs, conditions, stack, frames, path,
                            monitor, localEvent);
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.RETURN) {
                    Value target = read(op.inputs().get(0), regs, temps);
                    Frame frame = state.frames.get(state.frames.size() - 1);
                    if (state.frames.size() == 1 && containsPrivateAddress(regs.get(0))) {
                        unknown("code.private_memory_escape_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    if (target.equals(frame.continuation) && regs.get(31).equals(frame.sp)
                            && regs.subList(19, 30).equals(frame.saved)) {
                        if (state.frames.size() == 1 && activeProgress.phase == stages.size()) {
                            returnSites.add(UInt64.fromBits(state.pc));
                            returns.add(new ReturnValue(
                                    regs.get(0), SharedState.map(conditions), GuardedHistory.<Value>freeze(path), state.pc, activeProgress));
                        } else if (state.frames.size() > 1) {
                            // This callee was interpreted, not summarized by the ABI. RET does
                            // not clobber its actual registers or flags. Keep modifications as
                            // well as unchanged values; LR is still this callee's continuation,
                            // not the enclosing caller's saved return address.
                            stack.entrySet().removeIf(
                                    item -> item.getKey().base.equals(base(frame.sp))
                                            && item.getKey().offset < displacement(frame.sp));
                            enqueue(pending, frame.returnPc, regs, conditions, stack,
                                    state.frames.subList(0, state.frames.size() - 1), path,
                                    monitor, localEvent);
                        }
                    } else if (target.form == Form.CONSTANT && target.bits >= 0
                            && target.bits < end && (target.bits & 3) == 0)
                        enqueue(pending, target.bits, regs, conditions, stack,
                                state.frames, path, monitor, localEvent);
                    else {
                        unknown("code.return_continuation_unproven");
                        closed = false;
                    }
                    ended = true;
                } else {
                    Frame active = state.frames.get(state.frames.size() - 1);
                    // SLEIGH may emit a post-index writeback before the instruction's memory
                    // effects.
                    Value accessSp =
                            displacement(state.registers.get(31)) < displacement(regs.get(31))
                            ? state.registers.get(31)
                            : regs.get(31);
                    if (op.kind() == InstructionSemantics.Kind.LOAD
                            || op.kind() == InstructionSemantics.Kind.LOAD_EXCLUSIVE
                            || op.kind() == InstructionSemantics.Kind.STORE) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        int accessWidth = op.kind() == InstructionSemantics.Kind.STORE
                                ? op.inputs().get(1).size() : op.output().size();
                        if (privateAddress(address) && !separatedAccess(address, accessWidth)) {
                            if (!inPrivateRegion(address, accessWidth)
                                    || op.kind() == InstructionSemantics.Kind.LOAD_EXCLUSIVE) {
                                unknown(op.kind() == InstructionSemantics.Kind.LOAD_EXCLUSIVE
                                        ? "code.private_memory_atomic_unproven"
                                        : "code.private_memory_bounds_unproven");
                                closed = false;
                                ended = true;
                                break;
                            }
                            privateAccess();
                        }
                    }
                    if (op.kind() == InstructionSemantics.Kind.LOAD
                            || op.kind() == InstructionSemantics.Kind.LOAD_EXCLUSIVE) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        if (base(address).form == Form.STACK
                                && !inFrame(address, op.output().size(), accessSp, active)) {
                            unknown("code.stack_frame_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                    }
                    Value output = op.kind() == InstructionSemantics.Kind.STORE
                            ? read(op.inputs().get(1), regs, temps)
                            : calculate(op, regs, temps, stack, state.pc);
                    if (pattern instanceof RulePattern.Store store
                                    && op.kind() == InstructionSemantics.Kind.STORE
                            || pattern instanceof RulePattern.CompareAt compare
                                    && op.kind()
                                            == comparisonKind(compare.condition().operator())) {
                        Tuple tuple = captureTuple(activeProgress);
                        boolean[] uncertain = {false};
                        boolean matched;
                        if (pattern instanceof RulePattern.Store store)
                            matched = op.inputs().get(1).size() == store.value().width().byteCount()
                                    && match(store.address(),
                                            read(op.inputs().get(0), regs, temps), null, entry,
                                            tuple, new Value[1], uncertain)
                                    && match(store.value(),
                                            trim(output, store.value().width().byteCount()),
                                            null, entry, tuple, new Value[1], uncertain);
                        else
                            matched = matchCondition(
                                    ((RulePattern.CompareAt) pattern).condition(),
                                    value(Form.COMPARE, 1, op.kind().ordinal(),
                                            read(op.inputs().get(0), regs, temps),
                                            read(op.inputs().get(1), regs, temps), 0, state.pc),
                                    null, entry, tuple, uncertain);
                        if (matched) {
                            path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(tuple); supportRevision++;
                            ended = true;
                            break;
                        }
                        // An unrelated unknown event cannot prove absence of another matching
                        // event.
                        if (uncertain[0]) {
                            unknown("code.event_value_unproven");
                            closed = false;
                        }
                    }
                    if (!capturedThisInstruction && pattern instanceof RulePattern.ValueAt at
                            && useMatches(at.kind(), op.kind())
                            && (at.kind() != RulePattern.UseKind.LOAD_RESULT
                                            && at.kind()
                                                    != RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT
                                    || op.output().size() == at.expression().width().byteCount())) {
                        if (localTargets != null && state.frames.size() == 1) localTargets.observed(state.pc);
                        Tuple tuple = captureTuple(activeProgress);
                        boolean[] uncertain = {false};
                        if (match(at.expression(),
                                    trim(output, at.expression().width().byteCount()), root,
                                    entry, tuple, new Value[1], uncertain)) {
                            if (activeProgress.phase < stages.size()) {
                                Map<Value, Boolean> restricted = admitCapture(tuple, output, conditions);
                                if (restricted == null) { ended = true; break; }
                                conditions = restricted;
                                capturedThisInstruction = true;
                            } else {
                                path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                                hits.add(tuple); supportRevision++;
                                ended = true;
                                break;
                            }
                        }
                        if (uncertain[0]) {
                            unknown("code.local_value_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                    }
                    if (op.kind() == InstructionSemantics.Kind.LOAD_EXCLUSIVE) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        monitor = address == UNKNOWN
                                ? UNKNOWN
                                : value(Form.EXCLUSIVE_MONITOR, op.output().size(), 0, address,
                                          null, 0, state.pc);
                    }
                    if (op.kind() == InstructionSemantics.Kind.STORE) {
                        monitor = UNKNOWN;
                        Value address = read(op.inputs().get(0), regs, temps);
                        long offset = displacement(address);
                        int width = op.inputs().get(1).size();
                        boolean separated = separatedAccess(address, width);
                        boolean owned = privateAddress(address) && !separated;
                        if (!owned && base(address).form != Form.STACK) {
                            if (containsPrivateAddress(output)) {
                                unknown("code.private_memory_escape_unproven");
                                closed = false;
                                ended = true;
                                break;
                            }
                            if (separated) separationApplied(address, width);
                            else invalidatePrivate(stack);
                        }
                        if (!owned && base(address).form != Form.STACK && address != UNKNOWN
                                && !containsStackAddress(output)) {
                            // Registers retain captured values. Every later non-stack read gets
                            // a fresh identity; no pre-store memory contents are forwarded or
                            // reused.
                            continue;
                        }
                        if (!(owned ? inPrivateRegion(address, width)
                                : inFrame(address, width, accessSp, active))) {
                            unknown("code.memory_write_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                        stack.entrySet().removeIf(item
                                -> item.getKey().base.equals(base(address))
                                        && item.getKey().offset < offset + width
                                        && offset < item.getKey().offset + item.getValue().width);
                        if (SemanticCodeSession.DEBUG_LIMITS && stack.size() >= 128)
                            throw new SemanticCodeSession.Stop("code.stack_budget", false);
                        stack.put(new MemoryAddress(base(address), offset), new Slot(width, output));
                    } else {
                        write(op.output(), output, regs, temps);
                        if (op.output().space() == InstructionSemantics.Space.REGISTER
                                && op.output().id() == 31) {
                            Value sp = regs.get(31);
                            long allocation = displacement(active.sp) - displacement(sp);
                            if (!base(sp).equals(base(active.sp)) || allocation < 0
                                    || allocation > 16384) {
                                unknown("code.stack_frame_unproven");
                                closed = false;
                                ended = true;
                                break;
                            }
                        }
                    }
                }
            }
            if (!ended) {
                stack.entrySet().removeIf(item -> item.getKey().base.equals(base(regs.get(31)))
                        && item.getKey().offset < displacement(regs.get(31)));
                enqueue(pending, state.pc + 4, regs, conditions, stack, state.frames,
                        path, monitor, localEvent);
            }
            if (SemanticCodeSession.DEBUG_LIMITS && hits.size() > 128)
                throw new SemanticCodeSession.Stop("code.binding_budget", false);
        }

        /** Reprojects only live registrations, preserving equal keys' ownership multiplicity. */
        private VisitBucket visitsAt(long pc, long live) {
            VisitBucket previous = visited.get(pc);
            if (previous != null && previous.live == live) return previous;
            Map<Visit, Map<Visit, Integer>> rebuilt = new HashMap<>();
            Set<VisitRegistration> registrations = previous == null
                    ? Collections.newSetFromMap(new IdentityHashMap<>()) : previous.registrations;
            if (previous != null) {
                if ((live & ~previous.live) != 0)
                    throw new SemanticCodeSession.Stop("code.liveness_contract", true);
                for (VisitRegistration registration : registrations) {
                    session.checkpoint();
                    Visit old = registration.invariant;
                    CaptureState progress = new CaptureState(old.progress.phase, old.progress.captures,
                            old.progress.offsets, Map.of());
                    State projected = entryKey(new State(old.pc, old.registers, old.conditions,
                            old.stack, old.frames, Set.of(), old.exclusive, old.localEvent, progress, null, null), live);
                    VisitKeys keys = visitKeys(projected, queryValues);
                    registration.key = keys.pruning;
                    registration.invariant = keys.invariant;
                    rebuilt.computeIfAbsent(registration.key, ignored -> new HashMap<>())
                            .merge(registration.invariant, 1, Integer::sum);
                }
            }
            VisitBucket result = new VisitBucket(live, rebuilt, registrations);
            visited.put(pc, result);
            return result;
        }

        /** The leaf already owns resulting witnesses/obligations; only execution history retires. */
        private void settleVisit(VisitRegistration registration) {
            VisitBucket bucket = visited.get(registration.pc);
            Map<Visit, Integer> variants = bucket.variants.get(registration.key);
            int remaining = variants.get(registration.invariant) - 1;
            if (remaining == 0) variants.remove(registration.invariant);
            else variants.put(registration.invariant, remaining);
            if (variants.isEmpty()) bucket.variants.remove(registration.key);
            bucket.registrations.remove(registration);
            registration.key = null; registration.invariant = null;
            if (bucket.registrations.isEmpty()) visited.remove(registration.pc);
        }

        /** Returns the admitted conditions, or null for an excluded/unknown capture domain. */
        private Map<Value, Boolean> admitCapture(Tuple tuple, Value actual, Map<Value, Boolean> conditions) {
            var capture = stages.get(activeProgress.phase);
            tuple.captures.put(capture.capture(), trim(actual, capture.capture().width().byteCount()));
            Value selected = captureCondition(capture.condition(), tuple, initial);
            if (containsPrivateAddress(selected)) {
                unknown("code.private_memory_condition_unproven");
                closed = false;
                return null;
            }
            selected = existingConditionKey(conditions, selected);
            if (SemanticCodeSession.DEBUG_LIMITS && conditions.size() >= 32 && !conditions.containsKey(selected))
                throw new SemanticCodeSession.Stop("code.condition_budget", false);
            Map<Value, Boolean> restricted = new SharedState.MapBuilder<>(conditions);
            Boolean previous = restricted.put(selected, true);
            if (Boolean.FALSE.equals(previous)) {
                excludedStages.add(activeProgress.phase); return null;
            }
            Boolean possible = selected == UNKNOWN ? null : feasible(restricted);
            if (possible == null) {
                unknown("code.capture_condition_unproven"); closed = false; return null;
            }
            if (!possible) { excludedStages.add(activeProgress.phase); return null; }
            Map<Value, Boolean> outside = new SharedState.MapBuilder<>(conditions);
            if (!Boolean.TRUE.equals(outside.put(selected, false)) && Boolean.TRUE.equals(feasible(outside)))
                excludedStages.add(activeProgress.phase);
            acceptedStages.add(activeProgress.phase);
            activeProgress = new CaptureState(activeProgress.phase + 1, tuple.captures, tuple.values, tuple.sites);
            return restricted;
        }

        /** Joins a bounded, event-free scalar arm with the edge that skips it.
         * Unequal values become UNKNOWN, never a selectable fresh symbolic value. */
        private boolean joinForwardScalarArm(State state, long target, List<Value> before,
                Map<Value, Boolean> conditions, Map<MemoryAddress, Slot> stack, Set<Long> path,
                Value monitor, boolean localEvent) {
            long begin = state.pc + 4;
            if (target < begin || target >= end || (target & 3) != 0
                    || target - begin > 32 * 4L) return false;
            List<Value> after = new ArrayList<>(before);
            Set<Long> joinedPath = new GuardedHistory.Builder<Value>(path);
            Set<Long> armSites = new HashSet<>();
            for (long pc = begin; pc != target;) {
                if (pc < 0 || pc >= end || (pc & 3) != 0
                        || armSites.size() >= 32 || !armSites.add(pc)) return false;
                session.stateChange();
                var site = session.site(image, factory, pc, pc, end);
                words.put(pc, site.word());
                if (site.result() instanceof Aarch64Decoder.LiftResult.Failed failure)
                    throw new SemanticCodeSession.Stop(
                            "code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT), true);
                if (!(site.result() instanceof Aarch64Decoder.LiftResult.Lifted lifted)) return false;
                var operations = lifted.semantics().operations();
                if (pattern instanceof RulePattern.Exists exists
                        && eventMatches(exists.event(), operations)) return false;
                if (operations.size() == 1
                        && operations.get(0).kind() == InstructionSemantics.Kind.BRANCH) {
                    var branch = operations.get(0);
                    if (branch.inputs().size() != 1
                            || branch.inputs().get(0).space() != InstructionSemantics.Space.MACHINE_ADDRESS)
                        return false;
                    joinedPath.add(pc);
                    pc = branch.inputs().get(0).id();
                    continue;
                }
                for (var operation : operations) {
                    if (operation.kind() != InstructionSemantics.Kind.COPY
                            && operation.kind() != InstructionSemantics.Kind.ZERO_EXTEND
                            && operation.kind() != InstructionSemantics.Kind.SUBPIECE
                            && operation.kind() != InstructionSemantics.Kind.OPAQUE_SYSTEM_READ
                            && operation.kind() != InstructionSemantics.Kind.OPAQUE_SYSTEM_WRITE)
                        return false;
                    var output = operation.output();
                    if (output != null && output.space() == InstructionSemantics.Space.REGISTER
                            && output.id() >= 31) return false;
                }
                after.set(36, constant(8, pc));
                Map<Long, Value> temporaries = new HashMap<>();
                for (var operation : operations) {
                    session.checkpoint();
                    if (operation.kind() != InstructionSemantics.Kind.OPAQUE_SYSTEM_WRITE)
                        write(operation.output(), calculate(operation, after, temporaries, stack, pc),
                                after, temporaries);
                }
                joinedPath.add(pc);
                pc += 4;
            }
            for (int register = 0; register < after.size(); register++)
                if (!after.get(register).equals(before.get(register))) after.set(register, UNKNOWN);
            enqueue(pending, target, after, conditions, stack, state.frames,
                    joinedPath, monitor, localEvent);
            return true;
        }

        private void enqueue(StateQueue queue, long pc, List<Value> regs,
                Map<Value, Boolean> conditions, Map<MemoryAddress, Slot> stack, List<Frame> frames,
                Set<Long> path, Value monitor, boolean localEvent) {
            queue.add(new State(pc, List.copyOf(regs), SharedState.map(conditions), SharedState.map(stack),
                    List.copyOf(frames), GuardedHistory.<Value>freeze(path), monitor, localEvent, activeProgress, activeRegion, activeDependency));
        }

        private void activateStages(int start) {
            for (int index = start; index < stages.size(); index++) {
                if (stages.get(index).matcher() instanceof RulePattern.OnFirstAtomic) {
                    activeSelectors.add(index);
                    break;
                }
                requiredStages.add(index);
            }
        }

        @Override Relation snapshot() {
            return result != null ? result : terminalPattern instanceof RulePattern.Returns
                    ? super.snapshot() : new Relation(List.copyOf(hits), false);
        }
        @Override void close() { clearPending(); }

        private Relation finishRelation() {
            pattern = terminalPattern;
            for (int index = 0; index < stages.size(); index++) {
                if (stages.get(index).matcher() instanceof RulePattern.OnFirstAtomic) {
                    if (activeSelectors.contains(index)) {
                        boolean selected = acceptedStages.contains(index);
                        obligations.add(new CodeSemanticProof.Obligation(scope, "AtomicDispatch",
                                !closed ? CodeSemanticProof.Status.UNKNOWN
                                        : selected ? CodeSemanticProof.Status.SATISFIED : CodeSemanticProof.Status.REFUTED,
                                closed, new StableCode(closed ? "none" : "code.atomic_dispatch_unproven")));
                        if (excludedStages.contains(index)) obligations.add(new CodeSemanticProof.Obligation(
                                scope, "AtomicDispatchExcluded", CodeSemanticProof.Status.REFUTED,
                                true, new StableCode("code.outside_atomic_event_domain")));
                    }
                    continue;
                }
                if (!requiredStages.contains(index)) continue;
                boolean accepted = acceptedStages.contains(index);
                if (!accepted) { unknown("code.condition_domain_unproven"); closed = false; }
                obligations.add(new CodeSemanticProof.Obligation(scope, "ConditionDomain",
                        accepted ? CodeSemanticProof.Status.SATISFIED : CodeSemanticProof.Status.UNKNOWN,
                        accepted, new StableCode(accepted ? "none" : "code.condition_domain_unproven")));
                if (excludedStages.contains(index)) obligations.add(new CodeSemanticProof.Obligation(
                        scope, "ConditionDomainExcluded", CodeSemanticProof.Status.REFUTED,
                        true, new StableCode("code.outside_condition_domain")));
            }
            if (!(pattern instanceof RulePattern.Returns allReturns)) return new Relation(hits, closed);
            if (!closed) return new Relation(List.of(), false);
            Tuple binding = new Tuple();
            boolean matches = !returns.isEmpty();
            Value guardRoot =
                    root instanceof CodeRoot.Argument a
                            ? initial.get(a.index())
                            : root instanceof CodeRoot.SystemRegister ? initial.get(37) : UNKNOWN;
            for (ReturnValue returned : returns) {
                matchingSite = returned.site;
                RulePattern.ReturnCase selected = null;
                for (var item : allReturns.cases()) {
                    Boolean nonzero = returned.conditions.get(guardRoot);
                    if (item.guard() == RulePattern.Guard.ALWAYS
                            || nonzero != null
                                    && (item.guard() == RulePattern.Guard.ROOT_NONZERO) == nonzero)
                        selected = item;
                }
                if (selected == null) {
                    unknown("code.return_guard_unproven");
                    closed = false;
                    continue;
                }
                Tuple tuple = captureTuple(returned.progress);
                boolean[] uncertain = {false};
                if (!match(
                        selected.expression(),
                        trim(returned.value, selected.expression().width().byteCount()),
                        root,
                        entry,
                        tuple,
                        new Value[1],
                        uncertain)) {
                    matches = false;
                    if (uncertain[0]) {
                        unknown("code.return_value_unproven");
                        closed = false;
                    }
                    continue;
                }
                returned.path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                Tuple joined = join(binding, tuple);
                if (joined == null) matches = false;
                else binding = joined;
            }
            return new Relation(
                    closed && matches && (predicate || !binding.values.isEmpty())
                            ? List.of(binding)
                            : List.of(),
                    closed);
        }
    }

    /** Checks whether the decoded operations contain the event described by the pattern. */
    private static boolean eventMatches(
            CodeEventPattern event, List<InstructionSemantics.Operation> operations) {
        return event instanceof CodeEventPattern.SystemRegisterRead read
                && read.register() == CodeRoot.SystemRegister.SP_EL0
                && operations.stream()
                        .flatMap(op -> op.inputs().stream())
                        .anyMatch(
                                node ->
                                        node.space() == InstructionSemantics.Space.REGISTER
                                                && node.id() == 37
                                                && node.byteOffset() == 0
                                                && node.size() == 8);
    }

    /**
     * Checks whether an address range lies within the active function frame's tracked stack area.
     */
    private static boolean inFrame(Value address, int width, Value sp, Frame frame) {
        return inStackRange(address, width, sp, frame.sp)
                || frame.borrowed.stream().anyMatch(range ->
                        inStackRange(address, width, range.low, range.high));
    }

    private static boolean inStackRange(Value address, int width, Value lowValue, Value highValue) {
        long low = displacement(lowValue), high = displacement(highValue), at = displacement(address);
        return width > 0 && base(address).form == Form.STACK
                && base(address).equals(base(lowValue))
                && base(lowValue).equals(base(highValue))
                && high >= low && high - low >= 0 && high - low <= 16384
                && width <= high - low && at >= low && at <= high - width;
    }

    private static List<StackRange> borrowStack(Value sp, Frame frame) {
        List<StackRange> ranges = new ArrayList<>(frame.borrowed);
        if (inStackRange(sp, 1, sp, frame.sp)) {
            StackRange current = new StackRange(sp, frame.sp);
            if (!ranges.contains(current)) ranges.add(current);
        }
        return List.copyOf(ranges);
    }

    private static boolean containsStackAddress(Value value) {
        Set<Value> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Value> work = new ArrayDeque<>();
        work.add(value);
        while (!work.isEmpty()) {
            Value item = work.removeLast();
            if (item == UNKNOWN || item.form == Form.LOAD || !seen.add(item)) continue;
            if (item.form == Form.STACK) return true;
            if (item.a != null) work.add(item.a);
            if (item.b != null) work.add(item.b);
        }
        return false;
    }

    /** Checks whether an operation kind satisfies a requested use kind. */
    private static boolean useMatches(RulePattern.UseKind use, InstructionSemantics.Kind kind) {
        return use == RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT
                && kind == InstructionSemantics.Kind.LOAD_EXCLUSIVE
                || use == RulePattern.UseKind.LOAD_RESULT && kind == InstructionSemantics.Kind.LOAD
                || use == RulePattern.UseKind.BIT_AND_RESULT
                && kind == InstructionSemantics.Kind.BIT_AND
                || use == RulePattern.UseKind.SUBTRACT_RESULT
                && kind == InstructionSemantics.Kind.SUBTRACT
                || use == RulePattern.UseKind.BIT_OR_RESULT
                && kind == InstructionSemantics.Kind.BIT_OR
                || use == RulePattern.UseKind.STORE_VALUE
                && kind == InstructionSemantics.Kind.STORE;
    }

    /** Narrows only this proven root exit's key, never the shared per-PC liveness contract. */
    private static long rootReturnLive(State state, List<InstructionSemantics.Operation> operations,
            long live) {
        if (state.frames.size() != 1 || operations.isEmpty() || operations.size() > 2) return live;
        var terminal = operations.get(operations.size() - 1);
        if (terminal.kind() != InstructionSemantics.Kind.RETURN) return live;
        var input = terminal.inputs().get(0);
        if (operations.size() == 2) {
            var copy = operations.get(0);
            if (copy.kind() != InstructionSemantics.Kind.COPY || copy.output() == null
                    || copy.output().space() != InstructionSemantics.Space.REGISTER
                    || copy.output().id() != 36 || copy.output().size() != 8
                    || copy.output().byteOffset() != 0 || !input.equals(copy.output())) return live;
            input = copy.inputs().get(0);
        }
        if (input.space() != InstructionSemantics.Space.REGISTER
                || input.size() != 8 || input.byteOffset() != 0) return live;
        Frame frame = state.frames.get(0);
        if (!state.registers.get((int) input.id()).equals(frame.continuation)
                || !state.registers.get(31).equals(frame.sp)
                || !state.registers.subList(19, 30).equals(frame.saved)) return live;
        long retained = 1L | (1L << input.id()) | (((1L << 32) - 1) & ~((1L << 19) - 1))
                | (1L << 37) | (1L << 43) | (1L << InstructionSemantics.TPIDR_EL1)
                | (1L << InstructionSemantics.TPIDR_EL2);
        return live & retained;
    }

    /** Projects registers proved unused before a complete overwrite on every known successor. */
    private static State entryKey(State state, long live) {
        List<Value> registers = new ArrayList<>(state.registers);
        for (int r = 0; r < registers.size(); r++)
            if ((live & (1L << r)) == 0) registers.set(r, UNKNOWN);
        // The interpreter writes the instruction PC before evaluating any lifted operation.
        registers.set(36, UNKNOWN);
        return new State(state.pc, List.copyOf(registers), state.conditions, state.stack,
                state.frames, state.path, state.exclusive, state.localEvent, state.progress, state.region, state.dependency);
    }

    /**
     * Canonicalizes fresh-read names while preserving aliases. Only the pruning key may
     * discard directly dead conditions; invariants retain their full dependency closure.
     */
    private record VisitKeys(Visit invariant, Visit pruning) {}

    private VisitKeys visitKeys(State state, Set<Value> queryValues) {
        Set<Value> live = liveValues(state.registers, state.stack, state.frames,
                state.progress, state.exclusive, queryValues);
        var names = new HashMap<Long, Long>();
        var cache = new HashMap<Value, Value>();
        Map<CodeCapture, Value> captured = new LinkedHashMap<>();
        state.progress.captures.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().name()))
                .forEach(e -> captured.put(e.getKey(), renameReads(e.getValue(), names, cache)));
        List<Value> registers = new ArrayList<>();
        for (Value register : state.registers) registers.add(renameReads(register, names, cache));
        Map<MemoryAddress, Slot> stack = new TreeMap<>();
        new TreeMap<>(state.stack)
                .forEach((offset, slot)
                                 -> stack.put(new MemoryAddress(renameReads(offset.base, names, cache), offset.offset),
                                         new Slot(slot.width,
                                                 renameReads(slot.value, names, cache))));
        List<Frame> frames = new ArrayList<>();
        for (Frame frame : state.frames) {
            List<Value> saved = new ArrayList<>();
            frame.saved.forEach(v -> saved.add(renameReads(v, names, cache)));
            frames.add(new Frame(frame.function, frame.returnPc,
                    renameReads(frame.continuation, names, cache),
                    renameReads(frame.sp, names, cache), List.copyOf(saved),
                    frame.borrowed.stream().map(range -> new StackRange(
                            renameReads(range.low, names, cache),
                            renameReads(range.high, names, cache))).toList()));
        }
        Value monitor = renameReads(state.exclusive, names, cache);
        var ordered = orderedConditions(state.conditions);
        Set<Value> relevant = relevantConditions(state.conditions, live);
        Map<Value, Boolean> invariantConditions = normalizedConditions(ordered, relevant, live, false, names, cache);
        Map<Value, Boolean> pruningConditions = normalizedConditions(ordered, relevant, live, true, names, cache);
        List<Value> frozenRegisters = List.copyOf(registers);
        Map<MemoryAddress, Slot> frozenStack = SharedState.map(stack);
        List<Frame> frozenFrames = List.copyOf(frames);
        CaptureKey progress = new CaptureKey(state.progress.phase, Map.copyOf(captured), state.progress.offsets);
        return new VisitKeys(
                new Visit(state.pc, frozenRegisters, invariantConditions, frozenStack, frozenFrames,
                        monitor, state.localEvent, progress),
                new Visit(state.pc, frozenRegisters, pruningConditions, frozenStack, frozenFrames,
                        monitor, state.localEvent, progress));
    }

    /** Filtering can allocate different condition-only read names; never share those mutations. */
    private Map<Value, Boolean> normalizedConditions(List<Map.Entry<Value, Boolean>> ordered,
            Set<Value> relevant, Set<Value> live, boolean pruning,
            Map<Long, Long> commonNames, Map<Value, Value> commonCache) {
        var names = new HashMap<>(commonNames);
        var cache = new HashMap<>(commonCache);
        Map<Value, Boolean> conditions = new HashMap<>();
        for (var item : ordered) {
            Value condition = item.getKey();
            if (pruning ? hasLiveAtom(condition, live) : relevant.contains(condition))
                conditions.put(renameReads(condition, names, cache), item.getValue());
        }
        return SharedState.map(conditions);
    }

    private static Set<Value> liveValues(List<Value> registers, Map<MemoryAddress, Slot> stack,
            List<Frame> frames, CaptureState progress, Value exclusive, Set<Value> queryValues) {
        Set<Value> live = new HashSet<>();
        queryValues.forEach(value -> collectLive(value, live));
        registers.forEach(v -> collectLive(v, live));
        progress.captures.values().forEach(v -> collectLive(v, live));
        stack.forEach((address, slot) -> {
            collectLive(address.base, live);
            collectLive(slot.value, live);
        });
        for (Frame frame : frames) {
            collectLive(frame.sp, live);
            collectLive(frame.continuation, live);
            frame.saved.forEach(v -> collectLive(v, live));
            frame.borrowed.forEach(range -> {
                collectLive(range.low, live);
                collectLive(range.high, live);
            });
        }
        collectLive(exclusive, live);
        return live;
    }

    private record ConditionFacts(Set<Value> atoms, Boolean supportsTrue, Boolean supportsFalse) {}
    private final Map<Value, java.lang.ref.WeakReference<ConditionFacts>> conditionFacts = new WeakHashMap<>();
    private long conditionFactHits, conditionFactBuilds;

    /** Only immutable shape metadata is memoized; the state-dependent relevance closure is not. */
    private ConditionFacts conditionFacts(Value condition, boolean truth) {
        var reference = conditionFacts.get(condition);
        ConditionFacts facts = reference == null ? null : reference.get();
        if (facts != null && (truth ? facts.supportsTrue : facts.supportsFalse) != null) {
            conditionFactHits++;
            return facts;
        }
        Set<Value> atoms;
        if (facts == null) {
            var collected = new HashSet<Value>();
            conditionAtoms(condition, collected);
            atoms = Set.copyOf(collected);
        } else atoms = facts.atoms;
        // Do not memoize failures or evaluate an unrequested polarity.
        Boolean supported = conditionClauses(condition, truth) != null;
        Boolean supportsTrue = facts == null ? null : facts.supportsTrue;
        Boolean supportsFalse = facts == null ? null : facts.supportsFalse;
        if (truth) supportsTrue = supported; else supportsFalse = supported;
        facts = new ConditionFacts(atoms, supportsTrue, supportsFalse);
        conditionFacts.put(condition, new java.lang.ref.WeakReference<>(facts));
        conditionFactBuilds++;
        return facts;
    }

    /** Retains transitive constraints on live atoms; unsupported constraints are never forgotten. */
    private Set<Value> relevantConditions(Map<Value, Boolean> conditions, Set<Value> live) {
        Set<Value> required = new HashSet<>(live);
        Set<Value> retained = new HashSet<>();
        Map<Value, Set<Value>> atoms = new HashMap<>();
        conditions.forEach((condition, truth) -> {
            ConditionFacts facts = conditionFacts(condition, truth);
            Set<Value> dependencies = facts.atoms;
            atoms.put(condition, dependencies);
            if (!(truth ? facts.supportsTrue : facts.supportsFalse)) {
                retained.add(condition);
                required.addAll(dependencies);
            }
        });
        boolean changed;
        do {
            changed = false;
            for (var entry : atoms.entrySet())
                if (!retained.contains(entry.getKey())
                        && entry.getValue().stream().anyMatch(required::contains)) {
                    retained.add(entry.getKey());
                    required.addAll(entry.getValue());
                    changed = true;
                }
        } while (changed);
        return retained;
    }

    /** Hash iteration must not choose canonical read names or bounded solver traversal order. */
    private static List<Map.Entry<Value, Boolean>> orderedConditions(Map<Value, Boolean> conditions) {
        List<Map.Entry<Value, Boolean>> entries = new ArrayList<>(conditions.entrySet());
        entries.sort((left, right) -> compareValues(left.getKey(), right.getKey()));
        return entries;
    }

    /** Total structural order, independent of enum identity hashes and collection iteration. */
    private static int compareValues(Value left, Value right) {
        if (left == right) return 0;
        if (left == null) return -1;
        if (right == null) return 1;
        int order = Integer.compare(left.form.ordinal(), right.form.ordinal());
        if (order == 0) order = Integer.compare(left.width, right.width);
        if (order == 0) order = Long.compareUnsigned(left.bits, right.bits);
        if (order == 0) order = Long.compareUnsigned(left.identity, right.identity);
        if (order == 0) order = Long.compareUnsigned(left.site, right.site);
        if (order == 0) order = Integer.compare(left.depth, right.depth);
        if (order == 0) order = compareValues(left.a, right.a);
        if (order == 0) order = compareValues(left.b, right.b);
        return order;
    }

    private static void collectLive(Value value, Set<Value> live) {
        if (value == null || !live.add(value))
            return;
        collectLive(value.a, live);
        collectLive(value.b, live);
    }

    private static boolean hasLiveAtom(Value value, Set<Value> live) {
        if (value == null || value.form == Form.CONSTANT || value == UNKNOWN)
            return false;
        // A read's address is not a substitute for the captured memory value.
        if (value.form == Form.LOAD || value.form == Form.ROOT || value.form == Form.STACK
                || value.form == Form.CONTINUATION)
            return live.contains(value);
        return hasLiveAtom(value.a, live) || hasLiveAtom(value.b, live);
    }

    private final Map<Value, java.lang.ref.WeakReference<Value>> canonicalValues = new WeakHashMap<>();

    private Value renameReads(Value value, Map<Long, Long> names, Map<Value, Value> cache) {
        if (value == null)
            return null;
        Value known = cache.get(value);
        if (known != null)
            return known;
        Value a = renameReads(value.a, names, cache), b = renameReads(value.b, names, cache);
        long id = value.form == Form.LOAD
                ? names.computeIfAbsent(value.identity, ignored -> (long) names.size() + 1)
                : value.identity;
        Value renamed =
                new Value(value.form, value.width, value.bits, a, b, id, value.site, value.depth);
        var reference = canonicalValues.get(renamed);
        Value existing = reference == null ? null : reference.get();
        if (existing != null) renamed = existing;
        else canonicalValues.put(renamed, new java.lang.ref.WeakReference<>(renamed));
        cache.put(value, renamed);
        return renamed;
    }

}
