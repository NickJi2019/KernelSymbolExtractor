/*
 * Defines a typed expression language for values derived from code offsets and constants.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/** Bounded immutable bit-vector patterns. Each Load uses its enclosing relation's object root. */
public sealed interface CodeExpression
        permits CodeExpression.Load,
                CodeExpression.Constant,
                CodeExpression.Subtract,
                CodeExpression.ZeroExtend,
                CodeExpression.SignExtend,
                CodeExpression.ShiftLeft,
                CodeExpression.BitOr {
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
