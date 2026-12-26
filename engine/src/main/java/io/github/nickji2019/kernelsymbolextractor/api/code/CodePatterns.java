package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Arrays;
import java.util.List;

/** Java-first factories for the shared immutable rule AST. No factory reads an input. */
public final class CodePatterns {
    private CodePatterns() {}
    public static OffsetVariable offset(String name) { return new OffsetVariable(name); }
    public static CodeScope scope(String function, String... callees) {
        return new CodeScope(function, list(callees));
    }
    public static CodeRoot.Argument argument(int index) { return new CodeRoot.Argument(index); }
    public static CodeEventPattern.SystemRegisterRead systemRegisterRead(CodeRoot.SystemRegister register) {
        return new CodeEventPattern.SystemRegisterRead(register);
    }
    public static RulePattern.Exists exists(CodeScope scope, CodeEventPattern event) {
        return new RulePattern.Exists(scope, event);
    }
    public static CodeRoot.SystemRegister systemRegister(CodeRoot.SystemRegister register) {
        return ModelSupport.require(register, "register");
    }
    public static CodeRoot.GlobalAddress globalAddress(String symbol) { return new CodeRoot.GlobalAddress(symbol); }
    public static CodeRoot.PointerLoad pointerLoad(CodeRoot parent, long displacement) {
        return new CodeRoot.PointerLoad(parent, displacement);
    }
    public static CodeExpression.Load load32(OffsetVariable offset) { return new CodeExpression.Load(ScalarWidth.U32, offset); }
    public static CodeExpression.Load load64(OffsetVariable offset) { return new CodeExpression.Load(ScalarWidth.U64, offset); }
    public static CodeExpression.Constant u32(long bits) { return new CodeExpression.Constant(ScalarWidth.U32, bits); }
    public static CodeExpression.Constant bits64(long bits) { return new CodeExpression.Constant(ScalarWidth.U64, bits); }
    public static CodeExpression.Subtract subtract(CodeExpression a, CodeExpression b) { return new CodeExpression.Subtract(a,b); }
    public static CodeExpression.ZeroExtend zeroExtend64(CodeExpression a) { return new CodeExpression.ZeroExtend(a, ScalarWidth.U64); }
    public static CodeExpression.SignExtend signExtend64(CodeExpression a) { return new CodeExpression.SignExtend(a, ScalarWidth.U64); }
    public static CodeExpression.ShiftLeft shiftLeft(CodeExpression a, int amount) { return new CodeExpression.ShiftLeft(a,amount); }
    public static CodeExpression.BitOr bitOr(CodeExpression a, CodeExpression b) { return new CodeExpression.BitOr(a,b); }
    public static RulePattern.ReturnCase caseOf(RulePattern.Guard guard, CodeExpression value) {
        return new RulePattern.ReturnCase(guard, value);
    }
    public static RulePattern.Returns returnsAll(CodeScope scope, CodeRoot root, CodeExpression value) {
        return returnsAll(scope, root, caseOf(RulePattern.Guard.ALWAYS, value));
    }
    public static RulePattern.Returns returnsAll(CodeScope scope, CodeRoot root, RulePattern.ReturnCase... cases) {
        return new RulePattern.Returns(scope, root, list(cases));
    }
    public static RulePattern.CallArgument callArgument(CodeScope scope, CodeRoot root, String callee,
                                                       int argument, CodeExpression value) {
        return new RulePattern.CallArgument(scope, root, callee, argument, value);
    }
    public static RulePattern.ValueAt valueAt(CodeScope scope, CodeRoot root, RulePattern.UseKind kind, CodeExpression value) {
        return new RulePattern.ValueAt(scope, root, kind, value);
    }
    public static RulePattern.All allOf(RulePattern... children) { return new RulePattern.All(list(children)); }
    public static RulePattern.Any anyOf(RulePattern... children) { return new RulePattern.Any(list(children)); }
    public static RulePattern.DifferentOffsets differentOffsets(OffsetVariable a, OffsetVariable b) {
        return new RulePattern.DifferentOffsets(a,b);
    }
    private static <T> List<T> list(T[] values) {
        return ModelSupport.copyList(Arrays.asList(ModelSupport.require(values, "values")), "values");
    }
}
