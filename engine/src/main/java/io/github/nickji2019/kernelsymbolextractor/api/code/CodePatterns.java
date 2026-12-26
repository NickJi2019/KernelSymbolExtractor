/*
 * Provides named factory methods for constructing code roots, expressions, scopes, and rules.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Arrays;
import java.util.List;

/** Java-first factories for the shared immutable rule AST. No factory reads an input. */
public final class CodePatterns {
    /** Prevents construction of this static factory class. */
    private CodePatterns() {}

    /**
     * Creates a named code-offset variable.
     *
     * @param name identifier
     * @return named variable for an offset binding
     */
    public static OffsetVariable offset(String name) {
        return new OffsetVariable(name);
    }

    /**
     * Creates a scope rooted at a function with the supplied callee closure.
     *
     * @param function function name
     * @param callees callee names
     * @return scope containing the named function and allowed callees
     */
    public static CodeScope scope(String function, String... callees) {
        return new CodeScope(function, list(callees));
    }

    /**
     * Creates a root referring to a function argument.
     *
     * @param index zero-based index
     * @return root representing the specified argument
     */
    public static CodeRoot.Argument argument(int index) {
        return new CodeRoot.Argument(index);
    }

    /**
     * Creates a pattern that observes a read of the given system register.
     *
     * @param register system register
     * @return system-register read event pattern
     */
    public static CodeEventPattern.SystemRegisterRead systemRegisterRead(
            CodeRoot.SystemRegister register) {
        return new CodeEventPattern.SystemRegisterRead(register);
    }

    /**
     * Creates an existential event relation within a code scope.
     *
     * @param scope code scope
     * @param event event to match
     * @return pattern requiring at least one matching event
     */
    public static RulePattern.Exists exists(CodeScope scope, CodeEventPattern event) {
        return new RulePattern.Exists(scope, event);
    }

    /**
     * Returns the root identifying a system register value.
     *
     * @param register system register
     * @return system-register code root
     */
    public static CodeRoot.SystemRegister systemRegister(CodeRoot.SystemRegister register) {
        return ModelSupport.require(register, "register");
    }

    /**
     * Creates a root referring to a named global address.
     *
     * @param symbol symbol name
     * @return global-symbol code root
     */
    public static CodeRoot.GlobalAddress globalAddress(String symbol) {
        return new CodeRoot.GlobalAddress(symbol);
    }

    /**
     * Creates a root that loads a pointer from a parent root at a byte displacement.
     *
     * @param parent root value from which the pointer is loaded
     * @param displacement byte displacement
     * @return pointer-load code root
     */
    public static CodeRoot.PointerLoad pointerLoad(CodeRoot parent, long displacement) {
        return new CodeRoot.PointerLoad(parent, displacement);
    }

    /**
     * Creates a 32-bit load from the specified offset variable.
     *
     * @param offset offset variable identifying the load address
     * @return 32-bit load expression
     */
    public static CodeExpression.Load load32(OffsetVariable offset) {
        return new CodeExpression.Load(ScalarWidth.U32, offset);
    }

    /**
     * Creates a 64-bit load from the specified offset variable.
     *
     * @param offset offset variable identifying the load address
     * @return 64-bit load expression
     */
    public static CodeExpression.Load load64(OffsetVariable offset) {
        return new CodeExpression.Load(ScalarWidth.U64, offset);
    }

    /**
     * Creates a 32-bit constant from its bit pattern.
     *
     * @param bits bit pattern
     * @return 32-bit constant expression
     */
    public static CodeExpression.Constant u32(long bits) {
        return new CodeExpression.Constant(ScalarWidth.U32, bits);
    }

    /**
     * Creates a 64-bit constant from its bit pattern.
     *
     * @param bits bit pattern
     * @return 64-bit constant expression
     */
    public static CodeExpression.Constant bits64(long bits) {
        return new CodeExpression.Constant(ScalarWidth.U64, bits);
    }

    /**
     * Creates a subtraction expression over two operands.
     *
     * @param a first operand
     * @param b second operand
     * @return subtraction expression
     */
    public static CodeExpression.Subtract subtract(CodeExpression a, CodeExpression b) {
        return new CodeExpression.Subtract(a, b);
    }

    /**
     * Creates a zero-extension expression with a 64-bit result.
     *
     * @param a first operand
     * @return zero-extended 64-bit expression
     */
    public static CodeExpression.ZeroExtend zeroExtend64(CodeExpression a) {
        return new CodeExpression.ZeroExtend(a, ScalarWidth.U64);
    }

    /**
     * Creates a sign-extension expression with a 64-bit result.
     *
     * @param a first operand
     * @return sign-extended 64-bit expression
     */
    public static CodeExpression.SignExtend signExtend64(CodeExpression a) {
        return new CodeExpression.SignExtend(a, ScalarWidth.U64);
    }

    /**
     * Creates a left-shift expression by the supplied amount.
     *
     * @param a first operand
     * @param amount shift amount
     * @return left-shift expression
     */
    public static CodeExpression.ShiftLeft shiftLeft(CodeExpression a, int amount) {
        return new CodeExpression.ShiftLeft(a, amount);
    }

    /**
     * Creates a bitwise-OR expression over two operands.
     *
     * @param a first operand
     * @param b second operand
     * @return bitwise OR expression
     */
    public static CodeExpression.BitOr bitOr(CodeExpression a, CodeExpression b) {
        return new CodeExpression.BitOr(a, b);
    }

    /**
     * Creates one guarded return-value case.
     *
     * @param guard case guard
     * @param value expression value
     * @return guarded return case
     */
    public static RulePattern.ReturnCase caseOf(RulePattern.Guard guard, CodeExpression value) {
        return new RulePattern.ReturnCase(guard, value);
    }

    /**
     * Requires all feasible returns in the scope to match the same expression.
     *
     * @param scope code scope
     * @param root code root
     * @param value expression value
     * @return pattern constraining all normal returns
     */
    public static RulePattern.Returns returnsAll(
            CodeScope scope, CodeRoot root, CodeExpression value) {
        return returnsAll(scope, root, caseOf(RulePattern.Guard.ALWAYS, value));
    }

    /**
     * Creates a return relation with explicit guarded cases for feasible return values.
     *
     * @param scope code scope
     * @param root code root
     * @param cases return cases
     * @return pattern constraining returns under the supplied guards
     */
    public static RulePattern.Returns returnsAll(
            CodeScope scope, CodeRoot root, RulePattern.ReturnCase... cases) {
        return new RulePattern.Returns(scope, root, list(cases));
    }

    /**
     * Creates a relation constraining an argument at the first feasible call to a callee.
     *
     * @param scope code scope
     * @param root code root
     * @param callee callee function
     * @param argument argument position
     * @param value expression value
     * @return pattern matching the selected call argument
     */
    public static RulePattern.CallArgument callArgument(
            CodeScope scope, CodeRoot root, String callee, int argument, CodeExpression value) {
        return new RulePattern.CallArgument(scope, root, callee, argument, value);
    }

    /**
     * Creates a relation constraining a value at the first matching internal use.
     *
     * @param scope code scope
     * @param root code root
     * @param kind kind of internal value use to match
     * @param value expression value
     * @return pattern matching the expression at the specified use
     */
    public static RulePattern.ValueAt valueAt(
            CodeScope scope, CodeRoot root, RulePattern.UseKind kind, CodeExpression value) {
        return new RulePattern.ValueAt(scope, root, kind, value);
    }

    /**
     * Creates a conjunction of mandatory rule relations.
     *
     * @param children child patterns
     * @return pattern requiring every child pattern
     */
    public static RulePattern.All allOf(RulePattern... children) {
        return new RulePattern.All(list(children));
    }

    /**
     * Creates a disjunction of alternative rule relations.
     *
     * @param children child patterns
     * @return pattern requiring at least one child pattern
     */
    public static RulePattern.Any anyOf(RulePattern... children) {
        return new RulePattern.Any(list(children));
    }

    /**
     * Creates a filter requiring two bound offset variables to differ.
     *
     * @param a first operand
     * @param b second operand
     * @return pattern requiring distinct offset variables
     */
    public static RulePattern.DifferentOffsets differentOffsets(
            OffsetVariable a, OffsetVariable b) {
        return new RulePattern.DifferentOffsets(a, b);
    }

    /** Copies the supplied array into an immutable list and rejects a null array. */
    private static <T> List<T> list(T[] values) {
        return ModelSupport.copyList(
                Arrays.asList(ModelSupport.require(values, "values")), "values");
    }
}
