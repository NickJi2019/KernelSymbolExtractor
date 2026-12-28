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
    /**
     * Describes an explicit address pattern with an exact access width.
     * @param address explicit 64-bit address pattern
     * @param byteSize finite length or exact access width in bytes
     * @return immutable model node
     */
    public static CodeMemoryAccess memoryAccess(CodeExpression address, int byteSize) {
        return new CodeMemoryAccess(address, byteSize);
    }

    /**
     * Declares access families disjoint from the private intervals in one invocation.
     * @param accesses access patterns declared disjoint from private regions
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.WithAccessSeparation withAccessSeparation(
            List<CodeMemoryAccess> accesses, RulePattern child) {
        return new RulePattern.WithAccessSeparation(accesses, child);
    }

    /**
     * Describes a finite span without private ownership or initial contents.
     * @param root entry root or mapped global address
     * @param byteOffset signed byte displacement
     * @param byteSize finite length or exact access width in bytes
     * @return immutable model node
     */
    public static CodeMemorySpan memorySpan(CodeRoot root, long byteOffset, int byteSize) {
        return new CodeMemorySpan(root, byteOffset, byteSize);
    }

    /**
     * Selects spans disjoint from the private regions in the child domain.
     * @param spans ordinary byte spans declared disjoint from private regions
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.WithMemorySeparation withMemorySeparation(
            java.util.List<CodeMemorySpan> spans, RulePattern child) {
        return new RulePattern.WithMemorySeparation(spans, child);
    }

    /**
     * Selects a conditional domain with finite invocation-owned regions.
     * @param regions caller-declared private intervals
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.WithPrivateMemory withPrivateMemory(
            java.util.List<CodePrivateRegion> regions, RulePattern child) {
        return new RulePattern.WithPrivateMemory(regions, child);
    }

    /**
     * Declares a finite region relative to an AArch64 entry register.
     * @param entryRegister AArch64 general register index at function entry, 0 through 29
     * @param byteOffset signed byte displacement
     * @param byteSize finite length or exact access width in bytes
     * @return immutable model node
     */
    public static CodePrivateRegion privateRegion(int entryRegister, long byteOffset, int byteSize) {
        return new CodePrivateRegion(entryRegister, byteOffset, byteSize);
    }

    /**
     * Declares a lexical actual-value binding.
     * @param name lexical capture name
     * @param width captured scalar width
     * @return immutable model node
     */
    public static CodeCapture capture(String name, ScalarWidth width) { return new CodeCapture(name, width); }

    /**
     * Uses a value previously captured in this rule path.
     * @param capture capture identity used by subsequent references
     * @return immutable model node
     */
    public static CodeExpression.CapturedValue capturedValue(CodeCapture capture) {
        return new CodeExpression.CapturedValue(capture);
    }

    /**
     * Selects the first atomic event and continues at the same event.
     * @param event first atomic event kind to select
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.OnFirstAtomic onFirstAtomic(RulePattern.AtomicEvent event, RulePattern child) {
        return new RulePattern.OnFirstAtomic(event, child);
    }

    /**
     * Continues after an actual matching event in an explicitly selected condition domain.
     * @param scope function and explicitly admitted callees
     * @param capture capture identity used by subsequent references
     * @param kind instruction result or use to match
     * @param expected explicit-root expression for the actual value
     * @param condition condition on already bound values; must not add reads
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.CaptureValue captureValue(CodeScope scope, CodeCapture capture,
            RulePattern.UseKind kind, CodeExpression expected, CodeCondition condition, RulePattern child) {
        return new RulePattern.CaptureValue(scope, capture, kind, expected, condition, child);
    }

    /**
     * Captures a modeled atomic result after matching its input event.
     * @param capture capture identity used by subsequent references
     * @param access atomic input event to match
     * @param condition condition on already bound values; must not add reads
     * @param child relation evaluated under the declaration or after the event
     * @return immutable model node
     */
    public static RulePattern.CaptureAtomicResult captureAtomicResult(CodeCapture capture,
            RulePattern.AtomicAccess access, CodeCondition condition, RulePattern child) {
        return new RulePattern.CaptureAtomicResult(capture, access, condition, child);
    }

    /**
     * Builds an atomic input event without asserting successful modification or ordering.
     * @param scope function scope
     * @param kind atomic operation
     * @param address explicit address
     * @param operands operation inputs
     * @return immutable atomic event
     */
    public static RulePattern.AtomicAccess atomicAccess(CodeScope scope,
            RulePattern.AtomicKind kind, CodeExpression address, CodeExpression... operands) {
        return new RulePattern.AtomicAccess(scope, kind, address, java.util.List.of(operands));
    }

    /**
     * One explicit call argument.
     * @param index ABI argument index
     * @param expression argument expression
     * @return call argument constraint
     */
    public static RulePattern.CallInput callInput(int index, CodeExpression expression) {
        return new RulePattern.CallInput(index, expression);
    }
    /**
     * All arguments refer to the same call event.
     * @param scope function scope
     * @param callee callee symbol
     * @param inputs argument constraints
     * @return call relation
     */
    public static RulePattern callArguments(
            CodeScope scope, String callee, RulePattern.CallInput... inputs) {
        return new RulePattern.CallArguments(scope, callee, List.of(inputs));
    }
    /**
     * Relation restricted to the specified entry-root condition.
     * @param root object root
     * @param guard entry condition
     * @param pattern relation in the selected domain
     * @return immutable model node
     */
    public static RulePattern guarded(CodeRoot root, RulePattern.Guard guard, RulePattern pattern) {
        return new RulePattern.Guarded(root, guard, pattern);
    }
    /**
     * Bitwise intersection of equal-width operands.
     * @param left left operand
     * @param right right operand
     * @return bitwise AND expression
     */
    public static CodeExpression bitAnd(CodeExpression left, CodeExpression right) {
        return new CodeExpression.BitAnd(left, right);
    }
    /**
     * Explicit root value.
     * @param root object root
     * @return immutable model node
     */
    public static CodeExpression rootValue(CodeRoot root) {
        return new CodeExpression.RootValue(root);
    }
    /**
     * Offset variable used as an address component.
     * @param offset unknown byte displacement
     * @return immutable model node
     */
    public static CodeExpression offsetValue(OffsetVariable offset) {
        return new CodeExpression.OffsetValue(offset);
    }
    /**
     * Sum of equal-width values.
     * @param left left operand
     * @param right right operand
     * @return immutable model node
     */
    public static CodeExpression add(CodeExpression left, CodeExpression right) {
        return new CodeExpression.Add(left, right);
    }
    /**
     * Explicit address of a member.
     * @param root object root
     * @param offset unknown byte displacement
     * @return immutable model node
     */
    public static CodeExpression addressOf(CodeRoot root, OffsetVariable offset) {
        return add(rootValue(root), offsetValue(offset));
    }
    /**
     * Read a 32-bit value from an explicit address.
     * @param address 64-bit address expression
     * @return immutable model node
     */
    public static CodeExpression read32(CodeExpression address) {
        return new CodeExpression.Read(ScalarWidth.U32, address);
    }
    /**
     * Read a 64-bit value from an explicit address.
     * @param address 64-bit address expression
     * @return immutable model node
     */
    public static CodeExpression read64(CodeExpression address) {
        return new CodeExpression.Read(ScalarWidth.U64, address);
    }
    /**
     * Comparison with explicit signedness.
     * @param operator operator
     * @param left left operand
     * @param right right operand
     * @return immutable model node
     */
    public static CodeCondition compare(
            CodeCondition.Operator operator, CodeExpression left, CodeExpression right) {
        return new CodeCondition(operator, left, right);
    }
    /**
     * Conditional value.
     * @param condition comparison condition
     * @param whenTrue value selected when true
     * @param whenFalse value selected when false
     * @return immutable model node
     */
    public static CodeExpression select(
            CodeCondition condition, CodeExpression whenTrue, CodeExpression whenFalse) {
        return new CodeExpression.Select(condition, whenTrue, whenFalse);
    }
    /**
     * Address and value at the same store event.
     * @param scope function scope
     * @param address 64-bit address expression
     * @param value stored value
     * @return immutable model node
     */
    public static RulePattern store(CodeScope scope, CodeExpression address, CodeExpression value) {
        return new RulePattern.Store(scope, address, value);
    }
    /**
     * Comparison event, regardless of the comparison result.
     * @param scope function scope
     * @param condition comparison condition
     * @return immutable model node
     */
    public static RulePattern compareAt(CodeScope scope, CodeCondition condition) {
        return new RulePattern.CompareAt(scope, condition);
    }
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
