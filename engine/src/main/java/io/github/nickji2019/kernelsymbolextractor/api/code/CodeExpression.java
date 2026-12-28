/*
 * Defines a typed expression language for values derived from code offsets and constants.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/** Bounded immutable bit-vector patterns. Each Load uses its enclosing relation's object root. */
public sealed interface CodeExpression permits CodeExpression.Load, CodeExpression.Constant,
        CodeExpression.Subtract, CodeExpression.ZeroExtend, CodeExpression.SignExtend,
        CodeExpression.ShiftLeft, CodeExpression.BitOr, CodeExpression.RootValue,
        CodeExpression.OffsetValue, CodeExpression.Add, CodeExpression.Read, CodeExpression.Select,
        CodeExpression.BitAnd, CodeExpression.CapturedValue {
    /**
     * References a prior actual-value capture; lexical binding is checked by the complete rule.
     * @param capture previously declared capture identity
     */
    record CapturedValue(CodeCapture capture) implements CodeExpression {
        /** Requires a capture identity; scope is validated by the containing rule. */
        public CapturedValue { ModelSupport.require(capture, "capture"); }
        public ScalarWidth width() { return capture.width(); }
    }

    /**
     * Bitwise intersection of two equal-width values.
     * @param left left operand
     * @param right right operand
     */
    record BitAnd(CodeExpression left, CodeExpression right) implements CodeExpression {
        /** Validates operand widths and complexity. */
        public BitAnd {
            binary(left, right);
        }
        public ScalarWidth width() {
            return left.width();
        }
    }

    /**
     * Explicit object/address root; independent of a legacy relation's implicit root.
     * @param root object root
     */
    record RootValue(CodeRoot root) implements CodeExpression {
        /** Validates and freezes this node. */
        public RootValue {
            ModelSupport.require(root, "root");
        }
        public ScalarWidth width() {
            return ScalarWidth.U64;
        }
    }

    /**
     * Nonnegative byte offset bound from an observed constant or address displacement.
     * @param offset unknown byte displacement
     */
    record OffsetValue(OffsetVariable offset) implements CodeExpression {
        /** Validates and freezes this node. */
        public OffsetValue {
            ModelSupport.require(offset, "offset");
        }
        public ScalarWidth width() {
            return ScalarWidth.U64;
        }
    }

    /**
     * Width-preserving modular addition.
     * @param left left operand
     * @param right right operand
     */
    record Add(CodeExpression left, CodeExpression right) implements CodeExpression {
        /** Validates and freezes this node. */
        public Add {
            binary(left, right);
        }
        public ScalarWidth width() {
            return left.width();
        }
    }

    /**
     * Memory read at an explicit address, allowing nested unknown object chains.
     * @param width loaded scalar width
     * @param address 64-bit address expression
     */
    record Read(ScalarWidth width, CodeExpression address) implements CodeExpression {
        /** Validates and freezes this node. */
        public Read {
            checkWidth(width);
            ModelSupport.require(address, "address");
            if (address.width() != ScalarWidth.U64)
                invalid();
            variables(address);
        }
    }

    /**
     * Conditional value; both arms have the same width.
     * @param condition comparison condition
     * @param whenTrue value selected when true
     * @param whenFalse value selected when false
     */
    record Select(CodeCondition condition, CodeExpression whenTrue, CodeExpression whenFalse)
            implements CodeExpression {
        /** Validates and freezes this node. */
        public Select {
            ModelSupport.require(condition, "condition");
            binary(whenTrue, whenFalse);
            int[] count = {1, 0};
            Set<OffsetVariable> vars = new LinkedHashSet<>();
            for (CodeExpression child :
                    List.of(condition.left(), condition.right(), whenTrue, whenFalse))
                inspect(child, 1, count, vars);
        }
        public ScalarWidth width() {
            return whenTrue.width();
        }
    }

    /**
     * Returns the scalar width of the value produced by an expression.
     *
     * @return scalar width of the expression
     */
    ScalarWidth width();

    /**
     * Loads a scalar of the given width from a variable offset.
     *
     * @param width scalar width
     * @param offset byte offset
     */
    record Load(ScalarWidth width, OffsetVariable offset) implements CodeExpression {
        /** Requires a supported width and a non-null offset variable. */
        public Load {
            checkWidth(width);
            ModelSupport.require(offset, "offset");
        }
    }

    /**
     * Produces a constant scalar value with the given width and bit pattern.
     *
     * @param width scalar width
     * @param bits bit pattern
     */
    record Constant(ScalarWidth width, long bits) implements CodeExpression {
        /** Requires a supported width and a bit pattern representable at that width. */
        public Constant {
            checkWidth(width);
            if (width == ScalarWidth.U32 && (bits & ~0xffffffffL) != 0) invalid();
        }
    }

    /**
     * Subtracts the right expression from the left at their common width.
     *
     * @param left left operand
     * @param right right operand
     */
    record Subtract(CodeExpression left, CodeExpression right) implements CodeExpression {
        /** Requires both operands to have the same supported width. */
        public Subtract {
            binary(left, right);
        }

        /**
         * Returns the width shared by the subtraction operands.
         *
         * @return scalar width of the expression
         */
        @Override
        public ScalarWidth width() {
            return left.width();
        }
    }

    /**
     * Combines two equal-width values with bitwise OR.
     *
     * @param left left operand
     * @param right right operand
     */
    record BitOr(CodeExpression left, CodeExpression right) implements CodeExpression {
        /** Requires both operands to have the same supported width. */
        public BitOr {
            binary(left, right);
        }

        /**
         * Returns the width shared by the bitwise OR operands.
         *
         * @return scalar width of the expression
         */
        @Override
        public ScalarWidth width() {
            return left.width();
        }
    }

    /**
     * Zero-extends the input value to a wider scalar width.
     *
     * @param input input expression
     * @param width scalar width
     */
    record ZeroExtend(CodeExpression input, ScalarWidth width) implements CodeExpression {
        /** Requires the target width to be wider than the input width. */
        public ZeroExtend {
            extension(input, width);
        }
    }

    /**
     * Sign-extends the input value to a wider scalar width.
     *
     * @param input input expression
     * @param width scalar width
     */
    record SignExtend(CodeExpression input, ScalarWidth width) implements CodeExpression {
        /** Requires the target width to be wider than the input width. */
        public SignExtend {
            extension(input, width);
        }
    }

    /**
     * Shifts the input value left by a fixed number of bits.
     *
     * @param input input expression
     * @param amount shift amount
     */
    record ShiftLeft(CodeExpression input, int amount) implements CodeExpression {
        /** Requires a valid input expression and a shift amount within its width. */
        public ShiftLeft {
            ModelSupport.require(input, "input");
            if (amount < 0 || amount >= input.width().byteCount() * 8) invalid();
            inspect(input, 1, new int[] {1, 0}, new LinkedHashSet<>());
        }

        /**
         * Returns the width of the shifted value.
         *
         * @return scalar width of the expression
         */
        @Override
        public ScalarWidth width() {
            return input.width();
        }
    }

    /**
     * Returns the offset variables referenced by an expression.
     *
     * @param expression value expression
     * @return offset variables referenced by the expression
     */
    static Set<OffsetVariable> variables(CodeExpression expression) {
        ModelSupport.require(expression, "expression");
        Set<OffsetVariable> result = new LinkedHashSet<>();
        inspect(expression, 0, new int[2], result);
        return Collections.unmodifiableSet(result);
    }

    /**
     * Rejects legacy implicit-root loads where an event has no enclosing root.
     * @param expression expression required to carry explicit roots
     */
    static void requireExplicit(CodeExpression expression) {
        variables(expression);
        if (expression instanceof Load)
            invalid();
        for (CodeExpression child : children(expression)) requireExplicit(child);
    }

    /**
     * Explicit roots referenced anywhere in an expression, for symbol dependency collection.
     * @param expression value expression
     * @return immutable set of referenced roots
     */
    static Set<CodeRoot> roots(CodeExpression expression) {
        variables(expression);
        Set<CodeRoot> result = new LinkedHashSet<>();
        collectRoots(expression, result);
        return Collections.unmodifiableSet(result);
    }

    /**
     * Capture references appearing in an expression; binding validity belongs to its complete rule.
     * @param expression expression to inspect
     * @return immutable set of referenced captures
     */
    static Set<CodeCapture> captures(CodeExpression expression) {
        variables(expression);
        Set<CodeCapture> result = new LinkedHashSet<>();
        if (expression instanceof CapturedValue value) result.add(value.capture());
        for (CodeExpression child : children(expression)) result.addAll(captures(child));
        return Collections.unmodifiableSet(result);
    }

    private static void collectRoots(CodeExpression e, Set<CodeRoot> roots) {
        if (e instanceof RootValue r)
            roots.add(r.root());
        for (CodeExpression child : children(e)) collectRoots(child, roots);
    }

    /**
     * Lists direct expression children, including a selection's condition operands.
     * @param e expression to inspect
     * @return immutable child list in operand order, empty for a leaf
     */
    static List<CodeExpression> children(CodeExpression e) {
        if (e instanceof Add a)
            return List.of(a.left(), a.right());
        if (e instanceof Subtract a)
            return List.of(a.left(), a.right());
        if (e instanceof BitAnd a)
            return List.of(a.left(), a.right());
        if (e instanceof BitOr a)
            return List.of(a.left(), a.right());
        if (e instanceof Read r)
            return List.of(r.address());
        if (e instanceof ZeroExtend a)
            return List.of(a.input());
        if (e instanceof SignExtend a)
            return List.of(a.input());
        if (e instanceof ShiftLeft a)
            return List.of(a.input());
        if (e instanceof Select a)
            return List.of(
                    a.condition().left(), a.condition().right(), a.whenTrue(), a.whenFalse());
        return List.of();
    }

    /** Checks that both binary-expression operands are non-null and have equal widths. */
    private static void binary(CodeExpression left, CodeExpression right) {
        ModelSupport.require(left, "left");
        ModelSupport.require(right, "right");
        if (left.width() != right.width()) invalid();
        int[] counts = {1, 0};
        Set<OffsetVariable> vars = new LinkedHashSet<>();
        inspect(left, 1, counts, vars);
        inspect(right, 1, counts, vars);
    }

    /** Checks that extension input and target widths form a valid widening conversion. */
    private static void extension(CodeExpression input, ScalarWidth width) {
        ModelSupport.require(input, "input");
        checkWidth(width);
        if (input.width().byteCount() >= width.byteCount()) invalid();
        inspect(input, 1, new int[] {1, 0}, new LinkedHashSet<>());
    }

    /**
     * Walks the expression tree while enforcing complexity limits and collecting referenced
     * variables.
     */
    private static void inspect(
            CodeExpression e, int depth, int[] counts, Set<OffsetVariable> vars) {
        if (depth > 16 || ++counts[0] > 32) invalid();
        if (e instanceof Load load) {
            if (++counts[1] > 8) invalid();
            vars.add(load.offset());
        }
        if (e instanceof OffsetValue offset)
            vars.add(offset.offset());
        if (e instanceof Add add) {
            inspect(add.left(), depth + 1, counts, vars);
            inspect(add.right(), depth + 1, counts, vars);
        }
        if (e instanceof Read read) {
            if (++counts[1] > 8)
                invalid();
            inspect(read.address(), depth + 1, counts, vars);
        }
        if (e instanceof Select select) {
            for (CodeExpression child : List.of(select.condition().left(),
                         select.condition().right(), select.whenTrue(), select.whenFalse()))
                inspect(child, depth + 1, counts, vars);
        }
        if (e instanceof BitAnd and) {
            inspect(and.left(), depth + 1, counts, vars);
            inspect(and.right(), depth + 1, counts, vars);
        }
        if (e instanceof Subtract sub) {
            inspect(sub.left(), depth + 1, counts, vars);
            inspect(sub.right(), depth + 1, counts, vars);
        }
        if (e instanceof BitOr or) {
            inspect(or.left(), depth + 1, counts, vars);
            inspect(or.right(), depth + 1, counts, vars);
        }
        if (e instanceof ZeroExtend ext) inspect(ext.input(), depth + 1, counts, vars);
        if (e instanceof SignExtend ext) inspect(ext.input(), depth + 1, counts, vars);
        if (e instanceof ShiftLeft shift) inspect(shift.input(), depth + 1, counts, vars);
    }

    /** Rejects a missing or unsupported scalar width. */
    private static void checkWidth(ScalarWidth width) {
        ModelSupport.require(width, "width");
        if (width != ScalarWidth.U32 && width != ScalarWidth.U64) invalid();
    }

    /** Throws the standard invalid-expression construction exception. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "codeExpression");
    }
}
