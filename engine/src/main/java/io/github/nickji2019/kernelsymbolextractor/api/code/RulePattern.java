/*
 * Defines relations for matching returns, calls, uses, events, and offset bindings in code.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/**
 * Immutable relations. All joins bindings; Any unions them. Neither counts independent evidence.
 */
public sealed interface RulePattern permits RulePattern.Returns, RulePattern.CallArgument,
        RulePattern.ValueAt, RulePattern.Exists, RulePattern.All, RulePattern.Any,
        RulePattern.DifferentOffsets, RulePattern.Store, RulePattern.CompareAt, RulePattern.Guarded,
        RulePattern.CallArguments, RulePattern.AtomicAccess, RulePattern.CaptureValue,
        RulePattern.CaptureAtomicResult, RulePattern.OnFirstAtomic, RulePattern.WithPrivateMemory, RulePattern.WithMemorySeparation, RulePattern.WithAccessSeparation {
    /**
     * Declares matching exact-width accesses disjoint from the child's private intervals.
     * @param accesses access patterns declared disjoint from private regions
     * @param child relation evaluated under the declaration or after the event
     */
    record WithAccessSeparation(List<CodeMemoryAccess> accesses, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public WithAccessSeparation {
            accesses = ModelSupport.copyList(accesses, "accesses");
            ModelSupport.require(child, "child");
            if (accesses.isEmpty() || accesses.size() > 16
                    || new HashSet<>(accesses).size() != accesses.size()) invalid();
            RulePattern cursor = child;
            while (cursor instanceof Guarded || cursor instanceof OnFirstAtomic
                    || cursor instanceof WithMemorySeparation)
                cursor = cursor instanceof Guarded g ? g.child()
                        : cursor instanceof WithMemorySeparation m ? m.child()
                        : ((OnFirstAtomic) cursor).child();
            if (!(cursor instanceof WithPrivateMemory)) invalid();
            var memory = (WithPrivateMemory) cursor;
            for (CodeMemoryAccess access : accesses)
                for (CodeRoot root : CodeExpression.roots(access.address())) {
                    while (root instanceof CodeRoot.PointerLoad p) root = p.parent();
                    if (root instanceof CodeRoot.Argument argument)
                        for (CodePrivateRegion region : memory.regions())
                            if (argument.index() == region.entryRegister()) invalid();
                }
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }

    /**
     * Declares ordinary spans disjoint from every private interval in the child domain.
     * @param spans ordinary byte spans declared disjoint from private regions
     * @param child relation evaluated under the declaration or after the event
     */
    record WithMemorySeparation(List<CodeMemorySpan> spans, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public WithMemorySeparation {
            spans = ModelSupport.copyList(spans, "spans");
            ModelSupport.require(child, "child");
            if (spans.isEmpty() || spans.size() > 16 || new HashSet<>(spans).size() != spans.size()) invalid();
            RulePattern cursor = child;
            while (cursor instanceof Guarded || cursor instanceof OnFirstAtomic)
                cursor = cursor instanceof Guarded guard ? guard.child() : ((OnFirstAtomic) cursor).child();
            if (!(cursor instanceof WithPrivateMemory)) invalid();
            var memory = (WithPrivateMemory) cursor;
            for (CodeMemorySpan span : spans) for (CodePrivateRegion region : memory.regions())
                if (span.root() instanceof CodeRoot.Argument argument && argument.index() == region.entryRegister()
                        && span.byteOffset() < region.byteOffset() + region.byteSize()
                        && region.byteOffset() < span.byteOffset() + span.byteSize()) invalid();
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }

    /**
     * Restricts a single function relation to explicitly declared private-memory assumptions.
     * @param regions caller-declared private intervals
     * @param child relation evaluated under the declaration or after the event
     */
    record WithPrivateMemory(List<CodePrivateRegion> regions, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public WithPrivateMemory {
            regions = ModelSupport.copyList(regions, "regions");
            ModelSupport.require(child, "child");
            if (regions.isEmpty() || regions.size() > 4
                    || regions.stream().map(CodePrivateRegion::entryRegister).distinct().count() != regions.size())
                invalid();
            RulePattern cursor = child;
            while (true) {
                if (cursor instanceof WithAccessSeparation a) cursor = a.child();
                else if (cursor instanceof WithMemorySeparation m) cursor = m.child();
                else if (cursor instanceof Guarded g) cursor = g.child();
                else if (cursor instanceof OnFirstAtomic a) cursor = a.child();
                else if (cursor instanceof CaptureValue c) cursor = c.child();
                else if (cursor instanceof CaptureAtomicResult c) cursor = c.child();
                else break;
            }
            if (cursor instanceof WithPrivateMemory || cursor instanceof All || cursor instanceof Any
                    || cursor instanceof DifferentOffsets) invalid();
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }

    /** Observable atomic operations, including the exclusive read preceding a write attempt. */
    enum AtomicEvent {
        /** Exclusive memory read. */
        EXCLUSIVE_LOAD,
        /** Exclusive store attempt. */
        EXCLUSIVE_STORE,
        /** Atomic compare-and-exchange attempt. */
        COMPARE_EXCHANGE,
        /** Atomic bit-set attempt. */
        SET,
        /** Atomic bit-clear attempt. */
        CLEAR,
        /** Atomic addition attempt. */
        ADD
    }

    /**
     * Selects the first atomic event, then evaluates the child at that same event.
     * @param event first atomic event kind to select
     * @param child relation evaluated under the declaration or after the event
     */
    record OnFirstAtomic(AtomicEvent event, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public OnFirstAtomic {
            ModelSupport.require(event, "event");
            ModelSupport.require(child, "child");
            if (child instanceof All || child instanceof Any || child instanceof DifferentOffsets) invalid();
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }

    /**
     * Captures the actual result of the first atomic attempt, then continues in its condition domain.
     * @param capture capture identity used by subsequent references
     * @param access atomic input event to match
     * @param condition condition on already bound values; must not add reads
     * @param child relation evaluated under the declaration or after the event
     */
    record CaptureAtomicResult(CodeCapture capture, AtomicAccess access,
            CodeCondition condition, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public CaptureAtomicResult {
            ModelSupport.require(capture, "capture");
            ModelSupport.require(access, "access");
            ModelSupport.require(condition, "condition");
            ModelSupport.require(child, "child");
            var width = access.kind() == AtomicKind.EXCLUSIVE_STORE
                    ? io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U32
                    : access.operands().get(0).width();
            if (capture.width() != width) invalid();
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }
    /**
     * Captures the first matching value, restricts its domain, then continues in the same scope.
     * @param scope function and explicitly admitted callees
     * @param capture capture identity used by subsequent references
     * @param kind instruction result or use to match
     * @param expected explicit-root expression for the actual value
     * @param condition condition on already bound values; must not add reads
     * @param child relation evaluated under the declaration or after the event
     */
    record CaptureValue(CodeScope scope, CodeCapture capture, UseKind kind,
            CodeExpression expected, CodeCondition condition, RulePattern child) implements RulePattern {
        /** Validates and freezes this declaration; full lexical validation occurs in the rule. */
        public CaptureValue {
            ModelSupport.require(scope, "scope");
            ModelSupport.require(capture, "capture");
            ModelSupport.require(kind, "kind");
            CodeExpression.requireExplicit(expected);
            ModelSupport.require(condition, "condition");
            ModelSupport.require(child, "child");
            if (expected.width() != capture.width()) invalid();
            inspect(child, 1, new int[]{1}, new LinkedHashSet<>());
        }
    }

    /** Architecture-neutral atomic instruction input events; no success or ordering claim. */
    enum AtomicKind {
        /** Exclusive store attempt. */
        EXCLUSIVE_STORE,
        /** Atomic compare-and-exchange attempt. */
        COMPARE_EXCHANGE,
        /** Atomic bit-set attempt. */
        SET,
        /** Atomic bit-clear attempt. */
        CLEAR,
        /** Atomic addition attempt. */
        ADD
    }

    /**
     * Observes the first atomic write attempt on each prefix, before its effects.
     * A different kind or known operand mismatch ends that prefix without a match.
     * @param scope function scope
     * @param kind operation identity
     * @param address explicit 64-bit address
     * @param operands expected/update for compare-exchange, one value or mask otherwise
     */
    record AtomicAccess(CodeScope scope, AtomicKind kind, CodeExpression address,
            List<CodeExpression> operands) implements RulePattern {
        /** Validates operation arity, widths and explicit roots. */
        public AtomicAccess {
            ModelSupport.require(scope, "scope");
            ModelSupport.require(kind, "kind");
            CodeExpression.requireExplicit(address);
            operands = ModelSupport.copyList(operands, "operands");
            if (address.width() != io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U64
                    || operands.size() != (kind == AtomicKind.COMPARE_EXCHANGE ? 2 : 1))
                invalid();
            for (CodeExpression operand : operands) {
                CodeExpression.requireExplicit(operand);
                if (operand.width() != operands.get(0).width())
                    invalid();
            }
        }
    }

    /**
     * One argument of a call event.
     * @param index ABI argument index (0 through 7)
     * @param expression explicit-root value expression
     */
    record CallInput(int index, CodeExpression expression) {
        /** Validates the argument position and expression. */
        public CallInput {
            if (index < 0 || index > 7)
                invalid();
            CodeExpression.requireExplicit(expression);
        }
    }

    /**
     * Matches all declared arguments at the same first call event on a prefix.
     * @param scope function scope
     * @param callee callee symbol
     * @param inputs nonempty list of distinct argument positions
     */
    record CallArguments(CodeScope scope, String callee, List<CallInput> inputs)
            implements RulePattern {
        /** Freezes and validates the argument list. */
        public CallArguments {
            ModelSupport.require(scope, "scope");
            ModelSupport.requireSymbolText(callee, "callee");
            inputs = ModelSupport.copyList(inputs, "inputs");
            if (inputs.isEmpty() || inputs.size() > 8
                    || inputs.stream().map(CallInput::index).distinct().count() != inputs.size())
                invalid();
        }
    }

    /**
     * Restricts a relation to an explicit entry-root condition; no claim outside that domain.
     * @param root object root
     * @param guard entry condition
     * @param child relation in the selected domain
     */
    record Guarded(CodeRoot root, Guard guard, RulePattern child) implements RulePattern {
        /** Validates and freezes this node. */
        public Guarded {
            ModelSupport.require(root, "root");
            ModelSupport.require(guard, "guard");
            ModelSupport.require(child, "child");
            if (!(root instanceof CodeRoot.Argument || root instanceof CodeRoot.SystemRegister)
                    || guard == Guard.ALWAYS || child instanceof All || child instanceof Any
                    || child instanceof DifferentOffsets)
                invalid();
            inspect(child, 1, new int[] {1}, new LinkedHashSet<>());
        }
    }

    /**
     * First matching store on each explored prefix; both operands belong to one event.
     * @param scope function scope
     * @param address 64-bit address expression
     * @param value stored value
     */
    record Store(CodeScope scope, CodeExpression address, CodeExpression value)
            implements RulePattern {
        /** Validates and freezes this node. */
        public Store {
            ModelSupport.require(scope, "scope");
            CodeExpression.requireExplicit(address);
            CodeExpression.requireExplicit(value);
            if (address.width() != io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U64)
                invalid();
        }
    }

    /**
     * First matching comparison operation, not an assertion that its result is true.
     * @param scope function scope
     * @param condition comparison condition
     */
    record CompareAt(CodeScope scope, CodeCondition condition) implements RulePattern {
        /** Validates and freezes this node. */
        public CompareAt {
            ModelSupport.require(scope, "scope");
            ModelSupport.require(condition, "condition");
            CodeExpression.requireExplicit(condition.left());
            CodeExpression.requireExplicit(condition.right());
        }
    }

    /** Selects unconditional, zero-guarded, or nonzero-guarded return cases. */
    enum Guard {
        /** The return expression is required without a root-value guard. */
        ALWAYS,
        /** The return expression is required when the root value is zero. */
        ROOT_ZERO,
        /** The return expression is required when the root value is nonzero. */
        ROOT_NONZERO
    }

    /** Selects the internal value use observed by a code relation. */
    enum UseKind {
        /** Match a use of the value as the result of a subtraction. */
        SUBTRACT_RESULT,
        /** Match a use of the value as an operand in a bitwise OR result. */
        BIT_OR_RESULT,
        /** Match a use of the value as a stored value. */
        STORE_VALUE,
        /** Match the result of a memory read. */
        LOAD_RESULT,
        /** Match an exclusive read; does not assert a subsequent store succeeds. */
        EXCLUSIVE_LOAD_RESULT,
        /** Match the result of a bitwise AND. */
        BIT_AND_RESULT
    }

    /**
     * Associates a return guard with the expression expected at matching returns.
     *
     * @param guard case guard
     * @param expression value expression
     */
    record ReturnCase(Guard guard, CodeExpression expression) {
        /** Requires a guard and a valid expression. */
        public ReturnCase {
            ModelSupport.require(guard, "guard");
            CodeExpression.variables(expression);
        }
    }

    /**
     * All feasible normal returns must match; at least one feasible return must bind the output.
     *
     * @param scope code scope
     * @param root code root
     * @param cases return cases
     */
    record Returns(CodeScope scope, CodeRoot root, List<ReturnCase> cases) implements RulePattern {
        /** Defines the return-value relation over a scope and root. */
        public Returns {
            leaf(scope, root);
            cases = ModelSupport.copyList(cases, "cases");
            if (cases.isEmpty() || cases.size() > 2) invalid();
            Set<Guard> guards = EnumSet.noneOf(Guard.class);
            for (ReturnCase item : cases) {
                if (!guards.add(item.guard())
                        || item.expression().width() != cases.get(0).expression().width())
                    invalid();
            }
            if (guards.contains(Guard.ALWAYS) && cases.size() != 1) invalid();
        }
    }

    /**
     * Value at each feasible first call to the specified callee, before executing that call.
     *
     * @param scope code scope
     * @param root code root
     * @param callee callee function
     * @param argument argument position
     * @param expression value expression
     */
    record CallArgument(
            CodeScope scope, CodeRoot root, String callee, int argument, CodeExpression expression)
            implements RulePattern {
        /** Defines the argument-value relation for a selected call in a scope. */
        public CallArgument {
            leaf(scope, root);
            ModelSupport.requireSymbolText(callee, "callee");
            if (argument < 0 || argument > 7) invalid();
            CodeExpression.variables(expression);
        }
    }

    /**
     * First matching internal use along feasible prefixes; does not require a function return.
     *
     * @param scope code scope
     * @param root code root
     * @param kind kind of internal value use to match
     * @param expression value expression
     */
    record ValueAt(CodeScope scope, CodeRoot root, UseKind kind, CodeExpression expression)
            implements RulePattern {
        /** Defines a value relation at a selected internal use in a scope. */
        public ValueAt {
            leaf(scope, root);
            ModelSupport.require(kind, "useKind");
            CodeExpression.variables(expression);
        }
    }

    /**
     * At least one feasible instruction in the declared scope exhibits this event.
     *
     * @param scope code scope
     * @param event event to match
     */
    record Exists(CodeScope scope, CodeEventPattern event) implements RulePattern {
        /** Defines an existential event relation within a scope. */
        public Exists {
            ModelSupport.require(scope, "scope");
            ModelSupport.require(event, "event");
        }
    }

    /**
     * Combines child relations so all must hold and their bindings are joined.
     *
     * @param children child patterns
     */
    record All(List<RulePattern> children) implements RulePattern {
        /**
         * Requires a nonempty immutable list of child relations within supported complexity limits.
         */
        public All {
            children = RulePattern.children(children);
        }
    }

    /**
     * Combines child relations as alternatives whose successful bindings are unioned.
     *
     * @param children child patterns
     */
    record Any(List<RulePattern> children) implements RulePattern {
        /**
         * Requires a nonempty immutable list of child relations within supported complexity limits.
         */
        public Any {
            children = RulePattern.children(children);
        }
    }

    /**
     * Filter on bindings supplied by mandatory relations in the enclosing All context.
     *
     * @param left left operand
     * @param right right operand
     */
    record DifferentOffsets(OffsetVariable left, OffsetVariable right) implements RulePattern {
        /** Filters an enclosing relation to bindings where two offsets differ. */
        public DifferentOffsets {
            ModelSupport.require(left, "left");
            ModelSupport.require(right, "right");
        }
    }

    /**
     * Variables guaranteed by a successful binding, excluding constant return cases.
     *
     * @param pattern rule pattern
     * @return offset variables bound by the pattern
     */
    static Set<OffsetVariable> boundVariables(RulePattern pattern) {
        ModelSupport.require(pattern, "pattern");
        Set<OffsetVariable> result = new LinkedHashSet<>();
        if (pattern instanceof WithAccessSeparation separation) {
            result.addAll(boundVariables(separation.child()));
        } else if (pattern instanceof WithMemorySeparation separation) {
            result.addAll(boundVariables(separation.child()));
        } else if (pattern instanceof WithPrivateMemory memory) {
            result.addAll(boundVariables(memory.child()));
        } else if (pattern instanceof OnFirstAtomic select) {
            result.addAll(boundVariables(select.child()));
        } else if (pattern instanceof CaptureAtomicResult capture) {
            result.addAll(boundVariables(capture.access()));
            result.addAll(boundVariables(capture.child()));
        } else if (pattern instanceof CaptureValue capture) {
            result.addAll(CodeExpression.variables(capture.expected()));
            result.addAll(boundVariables(capture.child()));
        } else if (pattern instanceof AtomicAccess atomic) {
            result.addAll(CodeExpression.variables(atomic.address()));
            atomic.operands().forEach(e -> result.addAll(CodeExpression.variables(e)));
        } else if (pattern instanceof CallArguments call)
            call.inputs().forEach(
                    input -> result.addAll(CodeExpression.variables(input.expression())));
        else if (pattern instanceof Guarded guarded)
            result.addAll(boundVariables(guarded.child()));
        else if (pattern instanceof Store store) {
            result.addAll(CodeExpression.variables(store.address()));
            result.addAll(CodeExpression.variables(store.value()));
        } else if (pattern instanceof CompareAt compare) {
            result.addAll(CodeExpression.variables(compare.condition().left()));
            result.addAll(CodeExpression.variables(compare.condition().right()));
        } else if (pattern instanceof Returns returns)
            for (ReturnCase item : returns.cases())
                result.addAll(CodeExpression.variables(item.expression()));
        else if (pattern instanceof CallArgument call)
            result.addAll(CodeExpression.variables(call.expression()));
        else if (pattern instanceof ValueAt value)
            result.addAll(CodeExpression.variables(value.expression()));
        else if (pattern instanceof All all)
            for (RulePattern child : all.children()) result.addAll(boundVariables(child));
        else if (pattern instanceof Any any) {
            result.addAll(boundVariables(any.children().get(0)));
            for (RulePattern child : any.children()) result.retainAll(boundVariables(child));
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Validates a complete member rule after contextual binding information is available.
     *
     * @param pattern rule pattern
     * @param output output variable
     */
    static void validate(RulePattern pattern, OffsetVariable output) {
        validate(pattern);
        ModelSupport.require(output, "output");
        if (!boundVariables(pattern).contains(output)) invalid();
    }

    /**
     * Validates a predicate relation without requiring an offset projection.
     *
     * @param pattern rule pattern
     */
    static void validate(RulePattern pattern) {
        ModelSupport.require(pattern, "pattern");
        inspect(pattern, 0, new int[1], new LinkedHashSet<>());
        filters(pattern, Set.of());
        captureBindings(pattern, Map.of(), Set.of(), null);
    }

    /**
     * Rejects offset filters whose variables are not guaranteed by the enclosing mandatory
     * relations.
     */
    private static void filters(RulePattern pattern, Set<OffsetVariable> available) {
        if (pattern instanceof WithAccessSeparation separation)
            filters(separation.child(), available);
        else if (pattern instanceof WithMemorySeparation separation)
            filters(separation.child(), available);
        else if (pattern instanceof WithPrivateMemory memory)
            filters(memory.child(), available);
        else if (pattern instanceof OnFirstAtomic select)
            filters(select.child(), available);
        else if (pattern instanceof CaptureAtomicResult capture)
            filters(capture.child(), available);
        else if (pattern instanceof CaptureValue capture)
            filters(capture.child(), available);
        else if (pattern instanceof Guarded guarded)
            filters(guarded.child(), available);
        else if (pattern instanceof All all) {
            Set<OffsetVariable> joined = new LinkedHashSet<>(available);
            joined.addAll(boundVariables(all));
            for (RulePattern child : all.children()) filters(child, joined);
        } else if (pattern instanceof Any any) {
            for (RulePattern child : any.children()) filters(child, available);
        } else if (pattern instanceof DifferentOffsets different) {
            if (!available.contains(different.left()) || !available.contains(different.right()))
                invalid();
        }
    }

    /** Copies child relations and enforces the supported fan-out bound. */
    private static List<RulePattern> children(List<RulePattern> items) {
        List<RulePattern> copy = ModelSupport.copyList(items, "children");
        if (copy.isEmpty() || copy.size() > 31) invalid();
        int[] count = {1};
        Set<OffsetVariable> variables = new LinkedHashSet<>();
        for (RulePattern child : copy) inspect(child, 1, count, variables);
        return copy;
    }

    /** Checks pattern depth, node count, and number of referenced offset variables. */
    private static void inspect(
            RulePattern pattern, int depth, int[] count, Set<OffsetVariable> variables) {
        if (depth > 8 || ++count[0] > 32) invalid();
        if (pattern instanceof WithAccessSeparation separation) {
            inspect(separation.child(), depth + 1, count, variables);
        } else if (pattern instanceof WithMemorySeparation separation) {
            inspect(separation.child(), depth + 1, count, variables);
        } else if (pattern instanceof WithPrivateMemory memory) {
            inspect(memory.child(), depth + 1, count, variables);
        } else if (pattern instanceof OnFirstAtomic select) {
            inspect(select.child(), depth + 1, count, variables);
        } else if (pattern instanceof CaptureAtomicResult capture) {
            inspect(capture.access(), depth + 1, count, variables);
            variables.addAll(CodeExpression.variables(capture.condition().left()));
            variables.addAll(CodeExpression.variables(capture.condition().right()));
            inspect(capture.child(), depth + 1, count, variables);
        } else if (pattern instanceof CaptureValue capture) {
            variables.addAll(CodeExpression.variables(capture.expected()));
            variables.addAll(CodeExpression.variables(capture.condition().left()));
            variables.addAll(CodeExpression.variables(capture.condition().right()));
            inspect(capture.child(), depth + 1, count, variables);
        } else if (pattern instanceof Guarded guarded)
            inspect(guarded.child(), depth + 1, count, variables);
        else if (pattern instanceof All all) {
            for (RulePattern child : all.children()) inspect(child, depth + 1, count, variables);
        } else if (pattern instanceof Any any) {
            for (RulePattern child : any.children()) inspect(child, depth + 1, count, variables);
        } else if (pattern instanceof DifferentOffsets different) {
            variables.add(different.left());
            variables.add(different.right());
        } else
            variables.addAll(boundVariables(pattern));
        if (variables.size() > 16) invalid();
    }

    private static void captureBindings(RulePattern pattern, Map<String, CodeCapture> bound,
            Set<OffsetVariable> offsets, CodeScope requiredScope) {
        if (pattern instanceof WithAccessSeparation separation) {
            if (requiredScope != null) invalid();
            captureBindings(separation.child(), bound, offsets, requiredScope);
            return;
        }
        if (pattern instanceof WithMemorySeparation separation) {
            if (requiredScope != null) invalid();
            captureBindings(separation.child(), bound, offsets, requiredScope);
            return;
        }
        if (pattern instanceof WithPrivateMemory memory) {
            if (requiredScope != null) invalid();
            captureBindings(memory.child(), bound, offsets, requiredScope);
            return;
        }
        if (pattern instanceof OnFirstAtomic select) {
            RulePattern leaf = select.child();
            while (leaf instanceof Guarded || leaf instanceof OnFirstAtomic || leaf instanceof WithPrivateMemory
                    || leaf instanceof WithMemorySeparation || leaf instanceof WithAccessSeparation) {
                leaf = leaf instanceof Guarded guard ? guard.child()
                        : leaf instanceof WithPrivateMemory memory ? memory.child()
                        : leaf instanceof WithAccessSeparation access ? access.child()
                        : leaf instanceof WithMemorySeparation separation ? separation.child()
                        : ((OnFirstAtomic) leaf).child();
            }
            if (leaf instanceof All || leaf instanceof Any || leaf instanceof DifferentOffsets) invalid();
            captureBindings(select.child(), bound, offsets, requiredScope);
            return;
        }
        if (pattern instanceof Guarded guard) {
            captureBindings(guard.child(), bound, offsets, requiredScope);
            return;
        }
        if (pattern instanceof All || pattern instanceof Any || pattern instanceof DifferentOffsets) {
            if (requiredScope != null) invalid();
            if (pattern instanceof All all)
                all.children().forEach(child -> captureBindings(child, Map.of(), Set.of(), null));
            if (pattern instanceof Any any)
                any.children().forEach(child -> captureBindings(child, Map.of(), Set.of(), null));
            return;
        }
        CodeScope scope;
        List<CodeExpression> terms = new ArrayList<>();
        if (pattern instanceof CaptureAtomicResult capture) {
            scope = capture.access().scope();
            captureBindings(capture.access(), bound, offsets, requiredScope);
            Map<String, CodeCapture> nested = new LinkedHashMap<>(bound);
            if (nested.putIfAbsent(capture.capture().name(), capture.capture()) != null) invalid();
            Set<OffsetVariable> available = new LinkedHashSet<>(offsets);
            available.addAll(boundVariables(capture.access()));
            captureReferences(capture.condition().left(), nested, available, true);
            captureReferences(capture.condition().right(), nested, available, true);
            captureBindings(capture.child(), nested, available, scope);
            return;
        }
        if (pattern instanceof CaptureValue capture) {
            scope = capture.scope();
            if (requiredScope != null && !requiredScope.equals(scope)) invalid();
            captureReferences(capture.expected(), bound, offsets, false);
            Map<String, CodeCapture> nested = new LinkedHashMap<>(bound);
            if (nested.putIfAbsent(capture.capture().name(), capture.capture()) != null) invalid();
            Set<OffsetVariable> available = new LinkedHashSet<>(offsets);
            available.addAll(CodeExpression.variables(capture.expected()));
            captureReferences(capture.condition().left(), nested, available, true);
            captureReferences(capture.condition().right(), nested, available, true);
            captureBindings(capture.child(), nested, available, scope);
            return;
        } else if (pattern instanceof Returns returns) {
            scope = returns.scope();
            returns.cases().forEach(item -> terms.add(item.expression()));
        } else if (pattern instanceof ValueAt at) { scope = at.scope(); terms.add(at.expression()); }
        else if (pattern instanceof CallArgument call) { scope = call.scope(); terms.add(call.expression()); }
        else if (pattern instanceof CallArguments call) {
            scope = call.scope(); call.inputs().forEach(input -> terms.add(input.expression()));
        } else if (pattern instanceof Store store) {
            scope = store.scope(); terms.add(store.address()); terms.add(store.value());
        } else if (pattern instanceof CompareAt compare) {
            scope = compare.scope(); terms.add(compare.condition().left()); terms.add(compare.condition().right());
        } else if (pattern instanceof AtomicAccess atomic) {
            scope = atomic.scope(); terms.add(atomic.address()); terms.addAll(atomic.operands());
        } else scope = ((Exists) pattern).scope();
        if (requiredScope != null && !requiredScope.equals(scope)) invalid();
        terms.forEach(term -> captureReferences(term, bound, offsets, false));
    }

    private static void captureReferences(CodeExpression term, Map<String, CodeCapture> bound,
            Set<OffsetVariable> offsets, boolean condition) {
        if (term instanceof CodeExpression.CapturedValue captured
                && !captured.capture().equals(bound.get(captured.capture().name()))) invalid();
        if (condition && (term instanceof CodeExpression.Read || term instanceof CodeExpression.Load
                || term instanceof CodeExpression.RootValue root && root.root() instanceof CodeRoot.PointerLoad
                || term instanceof CodeExpression.OffsetValue offset && !offsets.contains(offset.offset()))) invalid();
        for (CodeExpression child : CodeExpression.children(term))
            captureReferences(child, bound, offsets, condition);
    }

    /** Requires the scope and root used by a leaf relation. */
    private static void leaf(CodeScope scope, CodeRoot root) {
        ModelSupport.require(scope, "scope");
        ModelSupport.require(root, "root");
    }

    /** Throws the standard invalid-pattern construction exception. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "rulePattern");
    }
}
