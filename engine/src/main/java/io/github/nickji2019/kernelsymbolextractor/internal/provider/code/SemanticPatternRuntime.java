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

/** One bounded path/value interpreter for every rule. Target names never select an algorithm. */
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
        CONDITION
    }

    /**
     * Represents an interpreted value with its width, operands, identity, originating site, and
     * expression depth.
     */
    private record Value(
            Form form,
            int width,
            long bits,
            Value a,
            Value b,
            long identity,
            long site,
            int depth) {}

    private static final Value UNKNOWN = new Value(Form.UNKNOWN, 0, 0, null, null, 0, 0, 0);

    /** Stores a width-qualified value for a tracked stack slot. */
    private record Slot(int width, Value value) {}

    /**
     * Tracks an interpreted function frame, including its return site, stack pointer, and saved
     * values.
     */
    private record Frame(
            long function, long returnPc, Value continuation, Value sp, List<Value> saved) {}

    /** Captures the path-sensitive machine state used while exploring code. */
    private record State(
            long pc,
            List<Value> registers,
            Map<Value, Boolean> conditions,
            Map<Long, Slot> stack,
            List<Frame> frames,
            Set<Long> path) {}

    /**
     * Keys a previously visited exploration state by its program counter and tracked machine
     * context.
     */
    private record Visit(
            long pc,
            List<Value> registers,
            Map<Value, Boolean> conditions,
            Map<Long, Slot> stack,
            List<Frame> frames) {}

    /** Carries a return value together with the conditions and path that produced it. */
    private record ReturnValue(Value value, Map<Value, Boolean> conditions, Set<Long> path) {}

    /** Accumulates pattern bindings and conditions for one candidate match. */
    private static final class Tuple {
        final Map<OffsetVariable, UInt64> values = new LinkedHashMap<>();
        final Map<OffsetVariable, Set<UInt64>> sites = new LinkedHashMap<>();
        final Set<UInt64> physical = new LinkedHashSet<>();
        final List<RulePattern.DifferentOffsets> filters = new ArrayList<>();

        /** Creates an empty tuple of pattern bindings. */
        Tuple() {}

        /** Copies a tuple so a branch can extend bindings independently. */
        Tuple(Tuple other) {
            values.putAll(other.values);
            other.sites.forEach((k, v) -> sites.put(k, new LinkedHashSet<>(v)));
            physical.addAll(other.physical);
            filters.addAll(other.filters);
        }

        /** Builds the semantic proof witness for a tuple and optional predicate result. */
        CodeSemanticProof.Witness witness(Optional<Boolean> predicate) {
            Map<OffsetVariable, List<UInt64>> support = new LinkedHashMap<>();
            sites.forEach((k, v) -> support.put(k, List.copyOf(v)));
            return new CodeSemanticProof.Witness(values, List.copyOf(physical), support, predicate);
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
    private final Set<UInt64> returnSites = new LinkedHashSet<>();
    private final List<CodeSemanticProof.Obligation> obligations = new ArrayList<>();
    private String reason = "none";
    private boolean failed;
    private boolean predicate;
    private long identity;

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

    /** Evaluates a code rule and returns its proof, visited instructions, and failure status. */
    Result evaluate(CodeRule rule) {
        predicate = rule instanceof CodePredicateRule;
        Relation result;
        try {
            result = relation(rule.pattern());
        } catch (SemanticCodeSession.Stop stop) {
            stopped(stop);
            result = new Relation(List.of(), false);
        }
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
                        obligations);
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

    /** Evaluates a rule-pattern tree into a relation of candidate tuples and coverage state. */
    private Relation relation(RulePattern pattern) {
        if (pattern instanceof RulePattern.DifferentOffsets filter) {
            Tuple tuple = new Tuple();
            tuple.filters.add(filter);
            return new Relation(List.of(tuple), true);
        }
        if (pattern instanceof RulePattern.All all) {
            List<Tuple> joined = List.of(new Tuple());
            boolean closed = true;
            for (var child : all.children()) {
                Relation result = relation(child);
                closed &= result.closed;
                List<Tuple> next = new ArrayList<>();
                for (Tuple left : joined)
                    for (Tuple right : result.tuples) {
                        session.stateChange();
                        Tuple tuple = join(left, right);
                        if (tuple != null) {
                            if (next.size() == 128)
                                throw new SemanticCodeSession.Stop("code.binding_budget", false);
                            next.add(tuple);
                        }
                    }
                joined = next;
            }
            return new Relation(joined, closed);
        }
        if (pattern instanceof RulePattern.Any any) {
            List<Tuple> union = new ArrayList<>();
            boolean closed = true;
            for (var child : any.children()) {
                Relation result = relation(child);
                closed &= result.closed;
                for (var tuple : result.tuples) {
                    if (union.size() == 128) {
                        unknown("code.binding_budget");
                        closed = false;
                        break;
                    }
                    union.add(tuple);
                }
            }
            return new Relation(union, closed);
        }
        CodeScope scope = scope(pattern);
        Relation result;
        try {
            result = leaf(pattern);
        } catch (SemanticCodeSession.Stop stop) {
            stopped(stop);
            result = new Relation(List.of(), false);
        }
        var status =
                result.tuples.isEmpty()
                        ? (result.closed
                                ? CodeSemanticProof.Status.REFUTED
                                : CodeSemanticProof.Status.UNKNOWN)
                        : CodeSemanticProof.Status.SATISFIED;
        obligations.add(
                new CodeSemanticProof.Obligation(
                        scope,
                        pattern.getClass().getSimpleName(),
                        status,
                        result.closed,
                        new StableCode(
                                status == CodeSemanticProof.Status.UNKNOWN
                                        ? reason
                                        : status == CodeSemanticProof.Status.REFUTED
                                                ? "code.no_match"
                                                : "none")));
        if (failed) throw new SemanticCodeSession.Stop(reason, true);
        return result;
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
        if (p instanceof RulePattern.Exists e) return e.scope();
        return p instanceof RulePattern.Returns r
                ? r.scope()
                : p instanceof RulePattern.CallArgument c
                        ? c.scope()
                        : ((RulePattern.ValueAt) p).scope();
    }

    /** Extracts the symbolic root from a rule-pattern node when the node has one. */
    private static CodeRoot root(RulePattern p) {
        if (p instanceof RulePattern.Exists) return null;
        return p instanceof RulePattern.Returns r
                ? r.root()
                : p instanceof RulePattern.CallArgument c
                        ? c.root()
                        : ((RulePattern.ValueAt) p).root();
    }

    /** Extracts the value expression from a rule-pattern node when the node has one. */
    private static CodeExpression expression(RulePattern p) {
        return p instanceof RulePattern.CallArgument c
                ? c.expression()
                : ((RulePattern.ValueAt) p).expression();
    }

    /** Creates an interpreted value and enforces the runtime's expression-depth bound. */
    private Value value(Form form, int width, long bits, Value a, Value b, long id, long site) {
        int depth = 1 + Math.max(a == null ? 0 : a.depth, b == null ? 0 : b.depth);
        if (depth > 32) throw new SemanticCodeSession.Stop("code.expression_depth", false);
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
        if (value.form == Form.ZEXT || value.form == Form.SEXT) return trim(value.a, width);
        if (value.form == Form.CONSTANT) return constant(width, value.bits);
        return UNKNOWN;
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
            Map<Long, Slot> stack,
            long pc) {
        Value a = read(op.inputs().get(0), registers, temps);
        Value b = op.inputs().size() > 1 ? read(op.inputs().get(1), registers, temps) : UNKNOWN;
        int width = op.output().size();
        return switch (op.kind()) {
            case COPY -> a;
            case LOAD -> {
                if (a == UNKNOWN) yield UNKNOWN;
                if (base(a).form == Form.STACK) {
                    Slot slot = stack.get(displacement(a));
                    yield slot != null && slot.width == width ? slot.value : UNKNOWN;
                }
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
                yield width == 8 && a != UNKNOWN && b.form == Form.CONSTANT
                        ? address(a, b.bits)
                        : UNKNOWN;
            }
            case SUBTRACT -> {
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
                        yield UNKNOWN;
                    }
                }
                yield a == UNKNOWN || b == UNKNOWN
                        ? UNKNOWN
                        : value(Form.SUBTRACT, width, 0, a, b, 0, pc);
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
            case SHIFT_LEFT -> {
                if (a == UNKNOWN || b.form != Form.CONSTANT) yield UNKNOWN;
                if (Long.compareUnsigned(b.bits, width * 8L) >= 0) yield constant(width, 0);
                yield a.form == Form.CONSTANT
                        ? constant(width, a.bits << (int) b.bits)
                        : value(Form.SHIFT, width, b.bits, a, null, 0, pc);
            }
            case BIT_OR ->
                    a == UNKNOWN || b == UNKNOWN
                            ? UNKNOWN
                            : a.form == Form.CONSTANT && b.form == Form.CONSTANT
                                    ? constant(width, a.bits | b.bits)
                                    : value(Form.OR, width, 0, a, b, 0, pc);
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
                if (a.form == Form.CONSTANT && b.form == Form.CONSTANT)
                    yield constant(1, (a.bits == b.bits) == eq ? 1 : 0);
                if (a.form == Form.CONSTANT) {
                    Value swap = a;
                    a = b;
                    b = swap;
                }
                yield a.form == Form.ROOT && b.form == Form.CONSTANT && b.bits == 0
                        ? value(Form.CONDITION, 1, eq ? 0 : 1, a, null, 0, pc)
                        : UNKNOWN;
            }
            case OPAQUE_BOOLEAN -> UNKNOWN;
            default -> UNKNOWN;
        };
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
        CodeRoot.PointerLoad pointer = (CodeRoot.PointerLoad) root;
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

    /** Evaluates a leaf rule pattern across the reachable execution states. */
    private Relation leaf(RulePattern pattern) {
        CodeScope scope = scope(pattern);
        CodeRoot root = root(pattern);
        Long start = symbols.get(scope.function());
        if (start == null) {
            if (!predicate
                    && !(pattern instanceof RulePattern.Exists)
                    && missing.contains(scope.function())) return new Relation(List.of(), true);
            unknown("code.symbol_dependency_unavailable");
            return new Relation(List.of(), false);
        }
        if (start < 0 || (start & 3) != 0 || start >= end) {
            unknown("code.mapping_unproven");
            return new Relation(List.of(), false);
        }
        if (hasGlobal(root) && !globalAligned) {
            unknown("code.global_mapping_unproven");
            return new Relation(List.of(), false);
        }
        long entry = ++identity;
        List<Value> initial = new ArrayList<>(Collections.nCopies(43, UNKNOWN));
        for (int i = 0; i < 30; i++) initial.set(i, value(Form.ROOT, 8, i, null, null, entry, 0));
        Value continuation = value(Form.CONTINUATION, 8, 0, null, null, ++identity, 0);
        initial.set(30, continuation);
        initial.set(31, value(Form.STACK, 8, 0, null, null, entry, 0));
        initial.set(37, value(Form.ROOT, 8, 37, null, null, entry, 0));
        Frame outer =
                new Frame(
                        start,
                        0,
                        continuation,
                        initial.get(31),
                        List.copyOf(initial.subList(19, 30)));
        ArrayDeque<State> pending = new ArrayDeque<>();
        Set<Visit> visited = new HashSet<>();
        pending.add(
                new State(
                        start, List.copyOf(initial), Map.of(), Map.of(), List.of(outer), Set.of()));
        List<ReturnValue> returns = new ArrayList<>();
        List<Tuple> hits = new ArrayList<>();
        boolean closed = true;
        while (!pending.isEmpty()) {
            State state = pending.removeFirst();
            if (!visited.add(
                    new Visit(
                            state.pc,
                            state.registers,
                            state.conditions,
                            state.stack,
                            state.frames))) {
                if (!predicate
                        && !(pattern instanceof RulePattern.Exists)
                        && state.path.contains(state.pc)) {
                    unknown("code.loop_unproven");
                    closed = false;
                }
                continue;
            }
            session.stateChange();
            if (state.pc < 0 || state.pc >= end || (state.pc & 3) != 0) {
                unknown("code.coverage_open");
                closed = false;
                continue;
            }
            SemanticCodeSession.Site site;
            try {
                site = session.site(image, factory, state.pc, state.pc, end);
            } catch (SemanticCodeSession.Stop stop) {
                stopped(stop);
                closed = false;
                break;
            }
            words.put(state.pc, site.word());
            if (site.result() instanceof Aarch64Decoder.LiftResult.Failed failure)
                throw new SemanticCodeSession.Stop(
                        "code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT), true);
            if (site.result() instanceof Aarch64Decoder.LiftResult.Unknown unknown) {
                unknown("code." + unknown.reason().name().toLowerCase(Locale.ROOT));
                closed = false;
                continue;
            }
            List<Value> regs = new ArrayList<>(state.registers);
            regs.set(36, constant(8, state.pc));
            Map<Long, Value> temps = new HashMap<>();
            Map<Long, Slot> stack = new HashMap<>(state.stack);
            Set<Long> path = new LinkedHashSet<>(state.path);
            path.add(state.pc);
            var operations =
                    ((Aarch64Decoder.LiftResult.Lifted) site.result()).semantics().operations();
            if (pattern instanceof RulePattern.Exists exists
                    && eventMatches(exists.event(), operations)) {
                Tuple tuple = new Tuple();
                path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                hits.add(tuple);
            }
            boolean ended = false;
            for (var op : operations) {
                if (ended) throw new SemanticCodeSession.Stop("code.control_tail", true);
                if (op.kind() == InstructionSemantics.Kind.BRANCH) {
                    enqueue(
                            pending,
                            op.inputs().get(0).id(),
                            regs,
                            state.conditions,
                            stack,
                            state.frames,
                            path);
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.CONDITIONAL_BRANCH) {
                    Value condition = read(op.inputs().get(1), regs, temps);
                    if (condition.form == Form.CONSTANT)
                        enqueue(
                                pending,
                                condition.bits != 0 ? op.inputs().get(0).id() : state.pc + 4,
                                regs,
                                state.conditions,
                                stack,
                                state.frames,
                                path);
                    else if (condition.form == Form.CONDITION) {
                        if (state.conditions.size() >= 32
                                && !state.conditions.containsKey(condition.a))
                            throw new SemanticCodeSession.Stop("code.condition_budget", false);
                        for (boolean take : new boolean[] {false, true}) {
                            boolean nonzero = take == (condition.bits == 1);
                            Boolean previous = state.conditions.get(condition.a);
                            if (previous != null && previous != nonzero) continue;
                            Map<Value, Boolean> constraints = new HashMap<>(state.conditions);
                            constraints.put(condition.a, nonzero);
                            enqueue(
                                    pending,
                                    take ? op.inputs().get(0).id() : state.pc + 4,
                                    regs,
                                    constraints,
                                    stack,
                                    state.frames,
                                    path);
                        }
                    } else {
                        unknown("code.path_unproven");
                        closed = false;
                    }
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.CALL) {
                    long target = op.inputs().get(0).id();
                    if (regs.subList(0, 8).stream().anyMatch(v -> base(v).form == Form.STACK)) {
                        unknown("code.stack_escape_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    if (pattern instanceof RulePattern.CallArgument call
                            && Objects.equals(symbols.get(call.callee()), target)) {
                        boolean[] uncertain = {false};
                        Tuple tuple = new Tuple();
                        if (match(
                                call.expression(),
                                trim(
                                        regs.get(call.argument()),
                                        call.expression().width().byteCount()),
                                root,
                                entry,
                                tuple,
                                new Value[1],
                                uncertain)) {
                            path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(tuple);
                        } else if (uncertain[0]) {
                            unknown("code.call_value_unproven");
                            closed = false;
                        }
                        ended = true;
                        continue;
                    }
                    boolean admitted =
                            scope.callees().stream()
                                    .anyMatch(name -> Objects.equals(symbols.get(name), target));
                    if (!admitted
                            || state.frames.size() > 2
                            || state.frames.stream().anyMatch(frame -> frame.function == target)) {
                        unknown("code.call_unproven");
                        closed = false;
                        ended = true;
                        continue;
                    }
                    var link = value(Form.CONTINUATION, 8, 0, null, null, ++identity, state.pc);
                    List<Frame> frames = new ArrayList<>(state.frames);
                    frames.add(
                            new Frame(
                                    target,
                                    state.pc + 4,
                                    link,
                                    regs.get(31),
                                    List.copyOf(regs.subList(19, 30))));
                    regs.set(30, link);
                    enqueue(pending, target, regs, state.conditions, stack, frames, path);
                    ended = true;
                } else if (op.kind() == InstructionSemantics.Kind.RETURN) {
                    Value target = read(op.inputs().get(0), regs, temps);
                    Frame frame = state.frames.get(state.frames.size() - 1);
                    if (target.equals(frame.continuation)
                            && regs.get(31).equals(frame.sp)
                            && regs.subList(19, 30).equals(frame.saved)) {
                        if (state.frames.size() == 1) {
                            returnSites.add(UInt64.fromBits(state.pc));
                            returns.add(
                                    new ReturnValue(
                                            regs.get(0), state.conditions, Set.copyOf(path)));
                        } else {
                            Value returned = regs.get(0);
                            for (int i = 0; i < 19; i++) regs.set(i, UNKNOWN);
                            regs.set(0, returned);
                            regs.set(30, UNKNOWN);
                            for (int i = 32; i <= 42; i++)
                                if (i != 36 && i != 37) regs.set(i, UNKNOWN);
                            stack.entrySet()
                                    .removeIf(item -> item.getKey() < displacement(frame.sp));
                            enqueue(
                                    pending,
                                    frame.returnPc,
                                    regs,
                                    state.conditions,
                                    stack,
                                    state.frames.subList(0, state.frames.size() - 1),
                                    path);
                        }
                    } else if (target.form == Form.CONSTANT
                            && target.bits >= 0
                            && target.bits < end
                            && (target.bits & 3) == 0)
                        enqueue(
                                pending,
                                target.bits,
                                regs,
                                state.conditions,
                                stack,
                                state.frames,
                                path);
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
                    if (op.kind() == InstructionSemantics.Kind.LOAD) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        if (base(address).form == Form.STACK
                                && !inFrame(address, op.output().size(), accessSp, active)) {
                            unknown("code.stack_frame_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                    }
                    Value output =
                            op.kind() == InstructionSemantics.Kind.STORE
                                    ? read(op.inputs().get(1), regs, temps)
                                    : calculate(op, regs, temps, stack, state.pc);
                    if (pattern instanceof RulePattern.ValueAt at
                            && useMatches(at.kind(), op.kind())) {
                        Tuple tuple = new Tuple();
                        boolean[] uncertain = {false};
                        if (match(
                                at.expression(),
                                trim(output, at.expression().width().byteCount()),
                                root,
                                entry,
                                tuple,
                                new Value[1],
                                uncertain)) {
                            path.forEach(pc -> tuple.physical.add(UInt64.fromBits(pc)));
                            hits.add(tuple);
                            ended = true;
                            break;
                        }
                        if (uncertain[0]) {
                            unknown("code.local_value_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                    }
                    if (op.kind() == InstructionSemantics.Kind.STORE) {
                        Value address = read(op.inputs().get(0), regs, temps);
                        long offset = displacement(address);
                        int width = op.inputs().get(1).size();
                        if (!inFrame(address, width, accessSp, active)) {
                            unknown("code.memory_write_unproven");
                            closed = false;
                            ended = true;
                            break;
                        }
                        stack.entrySet()
                                .removeIf(
                                        item ->
                                                item.getKey() < offset + width
                                                        && offset
                                                                < item.getKey()
                                                                        + item.getValue().width);
                        if (stack.size() >= 128)
                            throw new SemanticCodeSession.Stop("code.stack_budget", false);
                        stack.put(offset, new Slot(width, output));
                    } else {
                        write(op.output(), output, regs, temps);
                        if (op.output().space() == InstructionSemantics.Space.REGISTER
                                && op.output().id() == 31) {
                            Value sp = regs.get(31);
                            long allocation = displacement(active.sp) - displacement(sp);
                            if (!base(sp).equals(base(active.sp))
                                    || allocation < 0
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
                stack.entrySet().removeIf(item -> item.getKey() < displacement(regs.get(31)));
                enqueue(pending, state.pc + 4, regs, state.conditions, stack, state.frames, path);
            }
            if (hits.size() > 128) throw new SemanticCodeSession.Stop("code.binding_budget", false);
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
            Tuple tuple = new Tuple();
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

    /** Returns whether a root represents a global address. */
    private static boolean hasGlobal(CodeRoot root) {
        return root instanceof CodeRoot.GlobalAddress
                || root instanceof CodeRoot.PointerLoad p && hasGlobal(p.parent());
    }

    /**
     * Checks whether an address range lies within the active function frame's tracked stack area.
     */
    private static boolean inFrame(Value address, int width, Value sp, Frame frame) {
        long low = displacement(sp), high = displacement(frame.sp), at = displacement(address);
        return base(address).form == Form.STACK
                && base(address).equals(base(sp))
                && base(sp).equals(base(frame.sp))
                && high >= low
                && high - low <= 16384
                && at >= low
                && at <= high - width;
    }

    /** Checks whether an operation kind satisfies a requested use kind. */
    private static boolean useMatches(RulePattern.UseKind use, InstructionSemantics.Kind kind) {
        return use == RulePattern.UseKind.SUBTRACT_RESULT
                        && kind == InstructionSemantics.Kind.SUBTRACT
                || use == RulePattern.UseKind.BIT_OR_RESULT
                        && kind == InstructionSemantics.Kind.BIT_OR
                || use == RulePattern.UseKind.STORE_VALUE
                        && kind == InstructionSemantics.Kind.STORE;
    }

    /**
     * Adds a successor state to the pending exploration queue unless it is already represented by
     * the path constraints.
     */
    private static void enqueue(
            ArrayDeque<State> pending,
            long pc,
            List<Value> regs,
            Map<Value, Boolean> conditions,
            Map<Long, Slot> stack,
            List<Frame> frames,
            Set<Long> path) {
        pending.add(
                new State(
                        pc,
                        List.copyOf(regs),
                        Map.copyOf(conditions),
                        Map.copyOf(stack),
                        List.copyOf(frames),
                        Set.copyOf(path)));
    }
}
