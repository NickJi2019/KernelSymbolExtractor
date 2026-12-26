package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/** Bounded immutable bit-vector patterns. Each Load uses its enclosing relation's object root. */
public sealed interface CodeExpression permits CodeExpression.Load, CodeExpression.Constant, CodeExpression.Subtract,
        CodeExpression.ZeroExtend, CodeExpression.SignExtend, CodeExpression.ShiftLeft, CodeExpression.BitOr {
    ScalarWidth width();
    record Load(ScalarWidth width, OffsetVariable offset) implements CodeExpression {
        public Load { checkWidth(width); ModelSupport.require(offset, "offset"); }
    }
    record Constant(ScalarWidth width, long bits) implements CodeExpression {
        public Constant {
            checkWidth(width);
            if (width == ScalarWidth.U32 && (bits & ~0xffffffffL) != 0) invalid();
        }
    }
    record Subtract(CodeExpression left, CodeExpression right) implements CodeExpression {
        public Subtract { binary(left, right); }
        @Override public ScalarWidth width() { return left.width(); }
    }
    record BitOr(CodeExpression left, CodeExpression right) implements CodeExpression {
        public BitOr { binary(left, right); }
        @Override public ScalarWidth width() { return left.width(); }
    }
    record ZeroExtend(CodeExpression input, ScalarWidth width) implements CodeExpression {
        public ZeroExtend { extension(input, width); }
    }
    record SignExtend(CodeExpression input, ScalarWidth width) implements CodeExpression {
        public SignExtend { extension(input, width); }
    }
    record ShiftLeft(CodeExpression input, int amount) implements CodeExpression {
        public ShiftLeft {
            ModelSupport.require(input, "input");
            if (amount < 0 || amount >= input.width().byteCount() * 8) invalid();
            inspect(input, 1, new int[]{1, 0}, new LinkedHashSet<>());
        }
        @Override public ScalarWidth width() { return input.width(); }
    }
    static Set<OffsetVariable> variables(CodeExpression expression) {
        ModelSupport.require(expression, "expression");
        Set<OffsetVariable> result = new LinkedHashSet<>();
        inspect(expression, 0, new int[2], result);
        return Collections.unmodifiableSet(result);
    }
    private static void binary(CodeExpression left, CodeExpression right) {
        ModelSupport.require(left, "left"); ModelSupport.require(right, "right");
        if (left.width() != right.width()) invalid();
        int[] counts = {1, 0}; Set<OffsetVariable> vars = new LinkedHashSet<>();
        inspect(left, 1, counts, vars); inspect(right, 1, counts, vars);
    }
    private static void extension(CodeExpression input, ScalarWidth width) {
        ModelSupport.require(input, "input"); checkWidth(width);
        if (input.width().byteCount() >= width.byteCount()) invalid();
        inspect(input, 1, new int[]{1, 0}, new LinkedHashSet<>());
    }
    private static void inspect(CodeExpression e, int depth, int[] counts, Set<OffsetVariable> vars) {
        if (depth > 16 || ++counts[0] > 32) invalid();
        if (e instanceof Load load) { if (++counts[1] > 8) invalid(); vars.add(load.offset()); }
        if (e instanceof Subtract sub) { inspect(sub.left(), depth+1, counts, vars); inspect(sub.right(), depth+1, counts, vars); }
        if (e instanceof BitOr or) { inspect(or.left(), depth+1, counts, vars); inspect(or.right(), depth+1, counts, vars); }
        if (e instanceof ZeroExtend ext) inspect(ext.input(), depth+1, counts, vars);
        if (e instanceof SignExtend ext) inspect(ext.input(), depth+1, counts, vars);
        if (e instanceof ShiftLeft shift) inspect(shift.input(), depth+1, counts, vars);
    }
    private static void checkWidth(ScalarWidth width) {
        ModelSupport.require(width, "width");
        if (width != ScalarWidth.U32 && width != ScalarWidth.U64) invalid();
    }
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "codeExpression");
    }
}
