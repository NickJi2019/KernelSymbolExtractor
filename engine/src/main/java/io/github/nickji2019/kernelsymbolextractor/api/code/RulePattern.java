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
public sealed interface RulePattern
        permits RulePattern.Returns,
                RulePattern.CallArgument,
                RulePattern.ValueAt,
                RulePattern.Exists,
                RulePattern.All,
                RulePattern.Any,
                RulePattern.DifferentOffsets {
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
        STORE_VALUE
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
        if (pattern instanceof Returns returns)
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
    }

    /**
     * Rejects offset filters whose variables are not guaranteed by the enclosing mandatory
     * relations.
     */
    private static void filters(RulePattern pattern, Set<OffsetVariable> available) {
        if (pattern instanceof All all) {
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
        if (pattern instanceof All all) {
            for (RulePattern child : all.children()) inspect(child, depth + 1, count, variables);
        } else if (pattern instanceof Any any) {
            for (RulePattern child : any.children()) inspect(child, depth + 1, count, variables);
        } else if (pattern instanceof DifferentOffsets different) {
            variables.add(different.left());
            variables.add(different.right());
        } else variables.addAll(boundVariables(pattern));
        if (variables.size() > 16) invalid();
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
