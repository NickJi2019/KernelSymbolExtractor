/*
 * Provides the scoped Kotlin DSL used to construct semantic code rules and expressions.
 */

@file:JvmName("CodeRuleDsl")

package io.github.nickji2019.kernelsymbolextractor.api.code.dsl

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.code.*

/** Receivers construct the same immutable Java model; they never execute a rule. */
@DslMarker annotation class CodeRuleDslMarker

/** Throws the common DSL validation exception for an invalid scope or expression. */
internal fun invalid(): Nothing =
    throw ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "codeDsl")

/**
 * Represents the scope identity attached to roots and addresses created inside one function
 * builder.
 */
internal class ScopeToken {
    var open = true

    /** Checks that the receiver still belongs to its active builder scope. */
    fun check() {
        if (!open) invalid()
    }

    /** Checks that two DSL values were created within the same builder scope. */
    fun check(other: ScopeToken) {
        check()
        other.check()
        if (this !== other) invalid()
    }
}

/** A temporary function-local root; it is not retained by the resulting rule. */
class ScopedRoot internal constructor(internal val token: ScopeToken, internal val root: CodeRoot) {
    /**
     * Adds an offset variable to a root and returns a scoped address.
     *
     * @param offset offset variable added to this root
     * @return address formed from this root and offset
     */
    operator fun plus(offset: OffsetVariable): ScopedAddress {
        token.check()
        return ScopedAddress(this, offset)
    }

    /**
     * Creates a guard requiring the root value to equal zero.
     *
     * @return guard matching a zero root value
     */
    fun isZero(): RootGuard {
        token.check()
        return RootGuard(this, RulePattern.Guard.ROOT_ZERO)
    }

    /**
     * Creates a guard requiring the root value to differ from zero.
     *
     * @return guard matching a nonzero root value
     */
    fun isNonZero(): RootGuard {
        token.check()
        return RootGuard(this, RulePattern.Guard.ROOT_NONZERO)
    }
}

/** Pairs a function-scoped root with an offset expression for address matching. */
class ScopedAddress
internal constructor(internal val root: ScopedRoot, internal val offset: OffsetVariable)

/** Pairs a scoped root with the guard that constrains its value. */
class RootGuard
internal constructor(internal val root: ScopedRoot, internal val guard: RulePattern.Guard)

/** A pattern, not a binding to a specific runtime read event. */
class ScopedExpr
internal constructor(
    internal val token: ScopeToken,
    internal val value: CodeExpression,
    internal val roots: Set<CodeRoot>
) {
    /** Combines two expressions with the requested operation after verifying their shared scope. */
    private fun binary(
        other: ScopedExpr,
        build: (CodeExpression, CodeExpression) -> CodeExpression
    ): ScopedExpr {
        token.check(other.token)
        val joined = roots + other.roots
        if (joined.size > 1) invalid()
        return ScopedExpr(token, build(value, other.value), joined)
    }

    /**
     * Subtracts another scoped expression from this expression.
     *
     * @param other expression to subtract from this expression
     * @return expression for the difference
     */
    operator fun minus(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::subtract)

    /** Adds another width-compatible value. */
    operator fun plus(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::add)

    /** Adds an unknown byte displacement to an explicit pointer value. */
    operator fun plus(offset: OffsetVariable): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.add(value, CodePatterns.offsetValue(offset)), roots)
    }

    /** Removes an unknown byte displacement, as in an enclosing-object conversion. */
    operator fun minus(offset: OffsetVariable): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.subtract(value, CodePatterns.offsetValue(offset)), roots)
    }

    /**
     * Combines this expression with another using bitwise OR.
     *
     * @param other expression to combine with bitwise OR
     * @return expression for the bitwise OR
     */
    infix fun or(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::bitOr)

    /** Intersects the bits of equal-width expressions. */
    infix fun and(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::bitAnd)

    /**
     * Shifts this expression left by the requested bit count.
     *
     * @param amount left shift distance in bits
     * @return expression for the shifted value
     */
    infix fun shl(amount: Int): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.shiftLeft(value, amount), roots)
    }
}

/** Function-local comparison, sharing the lifetime of its operands. */
class ScopedCondition internal constructor(internal val token: ScopeToken, internal val value: CodeCondition)

/** Collects mutually exclusive return cases for one function rule. */
@CodeRuleDslMarker
class ReturnCasesBuilder
internal constructor(
    private val functionToken: ScopeToken,
    private val function: FunctionRulesBuilder
) {
    private val lifetime = ScopeToken()
    internal val cases = mutableListOf<RulePattern.ReturnCase>()
    internal val roots = mutableSetOf<CodeRoot>()

    /**
     * Creates a 32-bit unsigned constant expression.
     *
     * @param bits 32-bit value bits
     * @return scoped expression for the 32-bit value
     */
    fun u32(bits: Long): ScopedExpr {
        lifetime.check()
        return function.u32(bits)
    }

    /**
     * Creates a 64-bit bit-pattern constant expression.
     *
     * @param bits 64-bit value bits
     * @return scoped expression for the 64-bit value
     */
    fun bits64(bits: Long): ScopedExpr {
        lifetime.check()
        return function.bits64(bits)
    }

    /**
     * Creates an expression that loads a 32-bit value from a scoped address.
     *
     * @param address address and offset to load from
     * @return scoped expression for the 32-bit load
     */
    fun load32(address: ScopedAddress): ScopedExpr {
        lifetime.check()
        return function.load32(address)
    }

    /**
     * Creates an expression that loads a 64-bit value from a scoped address.
     *
     * @param address address and offset to load from
     * @return scoped expression for the 64-bit load
     */
    fun load64(address: ScopedAddress): ScopedExpr {
        lifetime.check()
        return function.load64(address)
    }

    /**
     * Creates an expression that sign-extends a value to 64 bits.
     *
     * @param value expression to sign-extend
     * @return scoped expression for the sign-extended value
     */
    fun signExtend64(value: ScopedExpr): ScopedExpr {
        lifetime.check()
        return function.signExtend64(value)
    }

    /**
     * Creates an expression that zero-extends a value to 64 bits.
     *
     * @param value expression to zero-extend
     * @return scoped expression for the zero-extended value
     */
    fun zeroExtend64(value: ScopedExpr): ScopedExpr {
        lifetime.check()
        return function.zeroExtend64(value)
    }

    /**
     * Adds a guarded return value case after validating scope membership.
     *
     * @param guard root guard for this case
     * @param value expression returned for this case
     */
    fun case(guard: RootGuard, value: ScopedExpr) {
        lifetime.check()
        functionToken.check(guard.root.token)
        functionToken.check(value.token)
        roots += guard.root.root
        roots += value.roots
        if (roots.size > 1) invalid()
        cases += CodePatterns.caseOf(guard.guard, value.value)
    }

    /** Finishes the return-cases builder and validates its collected cases. */
    internal fun close() {
        lifetime.open = false
    }
}

/** Builds the patterns and expressions that make up one function code rule. */
@CodeRuleDslMarker
class FunctionRulesBuilder internal constructor(
    private val scope: CodeScope,
    private val token: ScopeToken = ScopeToken(),
    private val captureBody: Boolean = false,
) {
    private var captureCondition: CodeCondition? = null
    private var terminal: RulePattern? = null
    private val separatedAccesses = mutableListOf<io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemoryAccess>()
    private val separatedSpans = mutableListOf<io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemorySpan>()
    private val privateRegions = mutableListOf<io.github.nickji2019.kernelsymbolextractor.api.code.CodePrivateRegion>()
    private val entryGuards = mutableListOf<Pair<CodeRoot, RulePattern.Guard>>()

    /** Declares exact-width access patterns disjoint from this invocation's private intervals. */
    fun separateAccess(address: ScopedExpr, byteSize: Int) {
        token.check(address.token)
        if (captureBody) invalid()
        separatedAccesses += CodePatterns.memoryAccess(address.value, byteSize)
    }

    /** Declares a finite ordinary span disjoint from this function's private intervals. */
    fun separateMemory(root: ScopedRoot, byteOffset: Long, byteSize: Int) {
        token.check(root.token)
        if (captureBody) invalid()
        separatedSpans += CodePatterns.memorySpan(root.root, byteOffset, byteSize)
    }

    /** Declares invocation-owned memory as an explicit condition, never an inferred fact. */
    fun privateMemory(entryRegister: Int, byteOffset: Long, byteSize: Int) {
        token.check()
        if (captureBody) invalid()
        privateRegions += CodePatterns.privateRegion(entryRegister, byteOffset, byteSize)
    }

    /** Restricts this capture continuation to a condition on already observed values. */
    fun underCondition(condition: ScopedCondition) {
        token.check(condition.token)
        if (!captureBody || captureCondition != null) invalid()
        captureCondition = condition.value
    }

    /** Selects the first atomic event without consuming it or restarting the relation. */
    fun onFirstAtomic(event: RulePattern.AtomicEvent, block: FunctionRulesBuilder.() -> Unit) {
        val nested = FunctionRulesBuilder(scope, token)
        nested.block()
        register(CodePatterns.onFirstAtomic(event, nested.finish()))
    }

    /** Binds an actual event value and builds its continuation in the same function scope. */
    fun captureValue(name: String, kind: RulePattern.UseKind, expected: ScopedExpr,
        block: FunctionRulesBuilder.(ScopedExpr) -> Unit) {
        token.check(expected.token)
        val capture = CodePatterns.capture(name, expected.value.width())
        val nested = FunctionRulesBuilder(scope, token, true)
        nested.block(ScopedExpr(token, CodePatterns.capturedValue(capture), emptySet()))
        val condition = nested.captureCondition ?: invalid()
        register(CodePatterns.captureValue(scope, capture, kind, expected.value, condition, nested.finish()))
    }

    /** Captures the first atomic attempt's result; mismatched inputs end that prefix. */
    fun captureAtomicResult(name: String, kind: RulePattern.AtomicKind, address: ScopedExpr,
        vararg operands: ScopedExpr, block: FunctionRulesBuilder.(ScopedExpr) -> Unit) {
        token.check(address.token)
        operands.forEach { token.check(it.token) }
        val access = CodePatterns.atomicAccess(scope, kind, address.value, *operands.map { it.value }.toTypedArray())
        val width = if (kind == RulePattern.AtomicKind.EXCLUSIVE_STORE)
            io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U32 else access.operands()[0].width()
        val capture = CodePatterns.capture(name, width)
        val nested = FunctionRulesBuilder(scope, token, true)
        nested.block(ScopedExpr(token, CodePatterns.capturedValue(capture), emptySet()))
        register(CodePatterns.captureAtomicResult(capture, access, nested.captureCondition ?: invalid(), nested.finish()))
    }

    /** Restricts this function relation to an explicit entry-root condition. */
    fun underGuard(root: ScopedRoot, guard: RulePattern.Guard) {
        token.check(root.token)
        entryGuards += root.root to guard
    }

    /** Matches several arguments of one call event. */
    fun callArguments(callee: String, vararg inputs: Pair<Int, ScopedExpr>) {
        val arguments = inputs.map { (index, expression) ->
            token.check(expression.token)
            if (expression.roots.isNotEmpty()) invalid()
            CodePatterns.callInput(index, expression.value)
        }
        register(CodePatterns.callArguments(scope, callee, *arguments.toTypedArray()))
    }

    /** Explicit root value, usable with other roots in the same event. */
    fun rootValue(root: ScopedRoot): ScopedExpr {
        token.check(root.token)
        return ScopedExpr(token, CodePatterns.rootValue(root.root), emptySet())
    }

    /** Address as a value, rather than a load from that address. */
    fun addressOf(address: ScopedAddress): ScopedExpr {
        token.check(address.root.token)
        return ScopedExpr(token, CodePatterns.addressOf(address.root.root, address.offset), emptySet())
    }

    fun offsetValue(offset: OffsetVariable): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.offsetValue(offset), emptySet())
    }

    /** Explicit-root read using the natural root-plus-offset spelling. */
    fun read32(address: ScopedAddress): ScopedExpr = read32(addressOf(address))

    /** Explicit-root read using the natural root-plus-offset spelling. */
    fun read64(address: ScopedAddress): ScopedExpr = read64(addressOf(address))

    fun read32(address: ScopedExpr): ScopedExpr {
        token.check(address.token)
        return ScopedExpr(token, CodePatterns.read32(address.value), address.roots)
    }

    fun read64(address: ScopedExpr): ScopedExpr {
        token.check(address.token)
        return ScopedExpr(token, CodePatterns.read64(address.value), address.roots)
    }

    fun compare(operator: CodeCondition.Operator, left: ScopedExpr, right: ScopedExpr): ScopedCondition {
        token.check(left.token)
        token.check(right.token)
        // Explicit expressions avoid ambiguous implicit-root comparisons.
        if (left.roots.isNotEmpty() || right.roots.isNotEmpty()) invalid()
        return ScopedCondition(token, CodePatterns.compare(operator, left.value, right.value))
    }

    fun select(condition: ScopedCondition, whenTrue: ScopedExpr, whenFalse: ScopedExpr): ScopedExpr {
        token.check(condition.token)
        token.check(whenTrue.token)
        token.check(whenFalse.token)
        if (whenTrue.roots.isNotEmpty() || whenFalse.roots.isNotEmpty()) invalid()
        return ScopedExpr(token, CodePatterns.select(condition.value, whenTrue.value, whenFalse.value), emptySet())
    }

    /** Observes atomic inputs; does not assert successful modification or lock acquisition. */
    fun atomicAccess(kind: RulePattern.AtomicKind, address: ScopedExpr, vararg operands: ScopedExpr) {
        token.check(address.token)
        if (address.roots.isNotEmpty()) invalid()
        operands.forEach { token.check(it.token); if (it.roots.isNotEmpty()) invalid() }
        register(CodePatterns.atomicAccess(scope, kind, address.value, *operands.map { it.value }.toTypedArray()))
    }

    fun store(address: ScopedExpr, value: ScopedExpr) {
        token.check(address.token)
        token.check(value.token)
        if (address.roots.isNotEmpty() || value.roots.isNotEmpty()) invalid()
        register(CodePatterns.store(scope, address.value, value.value))
    }

    fun compareAt(condition: ScopedCondition) {
        token.check(condition.token)
        register(CodePatterns.compareAt(scope, condition.value))
    }

    /**
     * Returns the root representing the specified function argument.
     *
     * @param index zero-based argument index
     * @return root for the function argument
     */
    fun argument(index: Int): ScopedRoot {
        token.check()
        return ScopedRoot(token, CodePatterns.argument(index))
    }

    /**
     * Returns the root representing the specified system register value.
     *
     * @param register system register to read
     * @return root representing the system register
     */
    fun systemRegister(register: CodeRoot.SystemRegister): ScopedRoot {
        token.check()
        return ScopedRoot(token, CodePatterns.systemRegister(register))
    }

    /**
     * Creates a pattern requiring the function to read the specified system register.
     *
     * @param register system register to read
     * @return pattern for a system-register read event
     */
    fun systemRegisterRead(register: CodeRoot.SystemRegister): CodeEventPattern.SystemRegisterRead {
        token.check()
        return CodePatterns.systemRegisterRead(register)
    }

    /**
     * Adds a required event pattern to the function rule.
     *
     * @param event event pattern to require
     */
    fun exists(event: CodeEventPattern) {
        register(CodePatterns.exists(scope, event))
    }

    /**
     * Returns a root for the address of the named global symbol.
     *
     * @param symbol global symbol name
     * @return root for the global address
     */
    fun globalAddress(symbol: String): ScopedRoot {
        token.check()
        return ScopedRoot(token, CodePatterns.globalAddress(symbol))
    }

    /**
     * Creates a pointer-load root from a parent root and byte displacement.
     *
     * @param parent parent root for the pointer load
     * @param displacement byte displacement from the parent pointer
     * @return root for the loaded pointer
     */
    fun pointerLoad(parent: ScopedRoot, displacement: Long = 0): ScopedRoot {
        token.check(parent.token)
        return ScopedRoot(token, CodePatterns.pointerLoad(parent.root, displacement))
    }

    /**
     * Creates a 32-bit load expression from a scoped address.
     *
     * @param address address and offset to load from
     * @return scoped expression for the 32-bit load
     */
    fun load32(address: ScopedAddress): ScopedExpr {
        token.check(address.root.token)
        return ScopedExpr(token, CodePatterns.load32(address.offset), setOf(address.root.root))
    }

    /**
     * Creates a 64-bit load expression from a scoped address.
     *
     * @param address address and offset to load from
     * @return scoped expression for the 64-bit load
     */
    fun load64(address: ScopedAddress): ScopedExpr {
        token.check(address.root.token)
        return ScopedExpr(token, CodePatterns.load64(address.offset), setOf(address.root.root))
    }

    /**
     * Creates a 32-bit unsigned constant expression.
     *
     * @param bits 32-bit value bits
     * @return scoped expression for the 32-bit value
     */
    fun u32(bits: Long): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.u32(bits), emptySet())
    }

    /**
     * Creates a 64-bit bit-pattern constant expression.
     *
     * @param bits 64-bit value bits
     * @return scoped expression for the 64-bit value
     */
    fun bits64(bits: Long): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.bits64(bits), emptySet())
    }

    /**
     * Creates an expression that sign-extends a value to 64 bits.
     *
     * @param value expression to sign-extend
     * @return scoped expression for the sign-extended value
     */
    fun signExtend64(value: ScopedExpr): ScopedExpr {
        token.check(value.token)
        return ScopedExpr(token, CodePatterns.signExtend64(value.value), value.roots)
    }

    /**
     * Creates an expression that zero-extends a value to 64 bits.
     *
     * @param value expression to zero-extend
     * @return scoped expression for the zero-extended value
     */
    fun zeroExtend64(value: ScopedExpr): ScopedExpr {
        token.check(value.token)
        return ScopedExpr(token, CodePatterns.zeroExtend64(value.value), value.roots)
    }

    /**
     * Returns the root represented by a scoped root expression and rejects non-root expressions.
     */
    private fun root(value: ScopedExpr): CodeRoot {
        token.check(value.token)
        if (value.roots.isEmpty() && (CodeExpression.roots(value.value).isNotEmpty() ||
                CodeExpression.captures(value.value).isNotEmpty())) return CodePatterns.argument(0)
        if (value.roots.size != 1) invalid()
        return value.roots.single()
    }

    /** Registers a pattern in this function rule builder. */
    private fun register(pattern: RulePattern) {
        token.check()
        if (terminal != null) invalid()
        terminal = pattern
    }

    /**
     * Declares that every reachable return must satisfy the supplied expression.
     *
     * @param value expression required as the function return value
     */
    fun returnsAll(value: ScopedExpr) {
        register(CodePatterns.returnsAll(scope, root(value), value.value))
    }

    /**
     * Declares that every reachable return must produce the supplied value from the specified root.
     *
     * @param root root whose value is returned
     * @param value expression required as the function return value
     */
    fun returnsAll(root: ScopedRoot, value: ScopedExpr) {
        token.check(root.token)
        token.check(value.token)
        if (value.roots.any { it != root.root }) invalid()
        register(CodePatterns.returnsAll(scope, root.root, value.value))
    }

    /**
     * Declares return behavior as a set of guarded cases built by the supplied block.
     *
     * @param block block that defines return cases
     */
    fun returnsAll(block: ReturnCasesBuilder.() -> Unit) {
        token.check()
        val builder = ReturnCasesBuilder(token, this)
        try {
            builder.block()
            if (builder.roots.size != 1) invalid()
            register(RulePattern.Returns(scope, builder.roots.single(), builder.cases))
        } finally {
            builder.close()
        }
    }

    /**
     * Adds a pattern requiring the specified call argument to match the supplied expression.
     *
     * @param callee callee symbol name
     * @param index zero-based callee argument index
     * @param value expression passed as the argument value
     */
    fun callArgument(callee: String, index: Int, value: ScopedExpr) {
        register(CodePatterns.callArgument(scope, root(value), callee, index, value.value))
    }

    /**
     * Adds a pattern requiring a value to be used in the requested way.
     *
     * @param kind use kind to match
     * @param value expression used at the matching site
     */
    fun valueAt(kind: RulePattern.UseKind, value: ScopedExpr) {
        register(CodePatterns.valueAt(scope, root(value), kind, value.value))
    }

    /** Builds the conjunction of patterns registered by this function builder. */
    internal fun finish(): RulePattern {
        token.check()
        var result = terminal ?: invalid()
        for ((root, guard) in entryGuards.asReversed()) result = CodePatterns.guarded(root, guard, result)
        if (privateRegions.isNotEmpty()) result = CodePatterns.withPrivateMemory(privateRegions, result)
        if (separatedSpans.isNotEmpty()) result = CodePatterns.withMemorySeparation(separatedSpans, result)
        if (separatedAccesses.isNotEmpty()) result = CodePatterns.withAccessSeparation(separatedAccesses, result)
        return result
    }

    /** Closes the function builder and invalidates its scope token. */
    internal fun close() {
        token.open = false
    }
}

/** Collects offsets, function rules, and fact-producing rules into a code-rule set. */
@CodeRuleDslMarker
class CodeRulesBuilder internal constructor() {
    private val lifetime = ScopeToken()
    private val rules = mutableListOf<CodeRule>()

    /**
     * Declares a named offset variable for use in rule bindings.
     *
     * @param name offset variable name
     * @return offset variable with the specified name
     */
    fun offset(name: String): OffsetVariable {
        lifetime.check()
        return CodePatterns.offset(name)
    }

    /**
     * Creates a function rule scoped to the named symbol and its allowed callees.
     *
     * @param symbol function symbol name
     * @param callees allowed callee symbol names
     * @param block function rule construction block
     * @return function rule pattern
     */
    fun inFunction(
        symbol: String,
        callees: List<String> = emptyList(),
        block: FunctionRulesBuilder.() -> Unit
    ): RulePattern {
        lifetime.check()
        val function = FunctionRulesBuilder(CodeScope(symbol, callees))
        return try {
            function.block()
            function.finish()
        } finally {
            function.close()
        }
    }

    /**
     * Creates a pattern that requires every supplied relation to match.
     *
     * @param relations rule patterns to require together
     * @return pattern matching all supplied relations
     */
    fun allOf(vararg relations: RulePattern): RulePattern {
        lifetime.check()
        return CodePatterns.allOf(*relations)
    }

    /**
     * Creates a pattern that accepts a match from any supplied relation.
     *
     * @param relations rule patterns of which at least one must match
     * @return pattern matching any supplied relation
     */
    fun anyOf(vararg relations: RulePattern): RulePattern {
        lifetime.check()
        return CodePatterns.anyOf(*relations)
    }

    /**
     * Creates a pattern constraining two offset variables to different values.
     *
     * @param a first offset variable
     * @param b second offset variable
     * @return pattern requiring the offsets to differ
     */
    fun differentOffsets(a: OffsetVariable, b: OffsetVariable): RulePattern {
        lifetime.check()
        return CodePatterns.differentOffsets(a, b)
    }

    /**
     * Adds a member-offset rule whose offset is bound by a matching pattern.
     *
     * @param type structure type name
     * @param member member name
     * @param offset offset variable associated with the member
     * @param where code pattern that supplies the offset evidence
     */
    fun memberOffset(type: String, member: String, offset: OffsetVariable, where: RulePattern) {
        lifetime.check()
        rules += CodeRules.memberOffset(type, member, offset, where)
    }

    /**
     * Adds a boolean code-predicate rule whose truth is established by a matching pattern.
     *
     * @param key code predicate key
     * @param where code pattern that supplies the predicate evidence
     */
    fun codePredicate(key: String, where: RulePattern) {
        lifetime.check()
        rules += CodeRules.codePredicate(key, where)
    }

    /**
     * Adds a member-offset rule for a nested member path whose offset is bound by a matching
     * pattern.
     *
     * @param type structure type name
     * @param memberPath member path within the structure
     * @param offset offset variable associated with the member
     * @param where code pattern that supplies the offset evidence
     */
    fun memberOffset(
        type: String,
        memberPath: List<String>,
        offset: OffsetVariable,
        where: RulePattern
    ) {
        lifetime.check()
        rules += CodeRules.memberOffset(type, memberPath, offset, where)
    }

    /** Builds an immutable set from the rules registered with this builder. */
    internal fun finish(): CodeRuleSet {
        lifetime.check()
        return CodeRuleSet(rules)
    }

    /** Closes the rule-set builder and invalidates its builder scope. */
    internal fun close() {
        lifetime.open = false
    }
}

/**
 * Executes the caller's construction block synchronously once and freezes its rule snapshot.
 *
 * @param block Builds the rules in a scope that closes when this block returns.
 * @return An immutable snapshot of the declared rules.
 */
fun codeRules(block: CodeRulesBuilder.() -> Unit): CodeRuleSet {
    val builder = CodeRulesBuilder()
    // Invalidate escaped builder references even if the declaration block fails.
    return try {
        builder.block()
        builder.finish()
    } finally {
        builder.close()
    }
}
