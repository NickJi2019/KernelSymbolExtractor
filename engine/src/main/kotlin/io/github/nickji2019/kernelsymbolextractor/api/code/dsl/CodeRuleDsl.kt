@file:JvmName("CodeRuleDsl")

package io.github.nickji2019.kernelsymbolextractor.api.code.dsl

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.code.*

/** Receivers construct the same immutable Java model; they never execute a rule. */
@DslMarker
annotation class CodeRuleDslMarker

internal fun invalid(): Nothing = throw ModelConstructionException(
    ModelConstructionException.Reason.INVALID_VALUE, "codeDsl"
)

internal class ScopeToken {
    var open = true
    fun check() { if (!open) invalid() }
    fun check(other: ScopeToken) { check(); other.check(); if (this !== other) invalid() }
}

/** A temporary function-local root; it is not retained by the resulting rule. */
class ScopedRoot internal constructor(internal val token: ScopeToken, internal val root: CodeRoot) {
    operator fun plus(offset: OffsetVariable): ScopedAddress {
        token.check()
        return ScopedAddress(this, offset)
    }
    fun isZero(): RootGuard { token.check(); return RootGuard(this, RulePattern.Guard.ROOT_ZERO) }
    fun isNonZero(): RootGuard { token.check(); return RootGuard(this, RulePattern.Guard.ROOT_NONZERO) }
}

class ScopedAddress internal constructor(internal val root: ScopedRoot, internal val offset: OffsetVariable)
class RootGuard internal constructor(internal val root: ScopedRoot, internal val guard: RulePattern.Guard)

/** A pattern, not a binding to a specific runtime read event. */
class ScopedExpr internal constructor(
    internal val token: ScopeToken,
    internal val value: CodeExpression,
    internal val roots: Set<CodeRoot>
) {
    private fun binary(other: ScopedExpr, build: (CodeExpression, CodeExpression) -> CodeExpression): ScopedExpr {
        token.check(other.token)
        val joined = roots + other.roots
        if (joined.size > 1) invalid()
        return ScopedExpr(token, build(value, other.value), joined)
    }
    operator fun minus(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::subtract)
    infix fun or(other: ScopedExpr): ScopedExpr = binary(other, CodePatterns::bitOr)
    infix fun shl(amount: Int): ScopedExpr {
        token.check()
        return ScopedExpr(token, CodePatterns.shiftLeft(value, amount), roots)
    }
}

@CodeRuleDslMarker
class ReturnCasesBuilder internal constructor(
    private val functionToken: ScopeToken,
    private val function: FunctionRulesBuilder
) {
    private val lifetime = ScopeToken()
    internal val cases = mutableListOf<RulePattern.ReturnCase>()
    internal val roots = mutableSetOf<CodeRoot>()
    fun u32(bits: Long): ScopedExpr { lifetime.check(); return function.u32(bits) }
    fun bits64(bits: Long): ScopedExpr { lifetime.check(); return function.bits64(bits) }
    fun load32(address: ScopedAddress): ScopedExpr { lifetime.check(); return function.load32(address) }
    fun load64(address: ScopedAddress): ScopedExpr { lifetime.check(); return function.load64(address) }
    fun signExtend64(value: ScopedExpr): ScopedExpr { lifetime.check(); return function.signExtend64(value) }
    fun zeroExtend64(value: ScopedExpr): ScopedExpr { lifetime.check(); return function.zeroExtend64(value) }
    fun case(guard: RootGuard, value: ScopedExpr) {
        lifetime.check()
        functionToken.check(guard.root.token)
        functionToken.check(value.token)
        roots += guard.root.root
        roots += value.roots
        if (roots.size > 1) invalid()
        cases += CodePatterns.caseOf(guard.guard, value.value)
    }
    internal fun close() { lifetime.open = false }
}

@CodeRuleDslMarker
class FunctionRulesBuilder internal constructor(private val scope: CodeScope) {
    private val token = ScopeToken()
    private var terminal: RulePattern? = null
    fun argument(index: Int): ScopedRoot { token.check(); return ScopedRoot(token, CodePatterns.argument(index)) }
    fun systemRegister(register: CodeRoot.SystemRegister): ScopedRoot {
        token.check(); return ScopedRoot(token, CodePatterns.systemRegister(register))
    }
    fun systemRegisterRead(register: CodeRoot.SystemRegister): CodeEventPattern.SystemRegisterRead {
        token.check(); return CodePatterns.systemRegisterRead(register)
    }
    fun exists(event: CodeEventPattern) { register(CodePatterns.exists(scope, event)) }
    fun globalAddress(symbol: String): ScopedRoot { token.check(); return ScopedRoot(token, CodePatterns.globalAddress(symbol)) }
    fun pointerLoad(parent: ScopedRoot, displacement: Long = 0): ScopedRoot {
        token.check(parent.token)
        return ScopedRoot(token, CodePatterns.pointerLoad(parent.root, displacement))
    }
    fun load32(address: ScopedAddress): ScopedExpr {
        token.check(address.root.token)
        return ScopedExpr(token, CodePatterns.load32(address.offset), setOf(address.root.root))
    }
    fun load64(address: ScopedAddress): ScopedExpr {
        token.check(address.root.token)
        return ScopedExpr(token, CodePatterns.load64(address.offset), setOf(address.root.root))
    }
    fun u32(bits: Long): ScopedExpr { token.check(); return ScopedExpr(token, CodePatterns.u32(bits), emptySet()) }
    fun bits64(bits: Long): ScopedExpr { token.check(); return ScopedExpr(token, CodePatterns.bits64(bits), emptySet()) }
    fun signExtend64(value: ScopedExpr): ScopedExpr {
        token.check(value.token); return ScopedExpr(token, CodePatterns.signExtend64(value.value), value.roots)
    }
    fun zeroExtend64(value: ScopedExpr): ScopedExpr {
        token.check(value.token); return ScopedExpr(token, CodePatterns.zeroExtend64(value.value), value.roots)
    }
    private fun root(value: ScopedExpr): CodeRoot {
        token.check(value.token)
        if (value.roots.size != 1) invalid()
        return value.roots.single()
    }
    private fun register(pattern: RulePattern) {
        token.check()
        if (terminal != null) invalid()
        terminal = pattern
    }
    fun returnsAll(value: ScopedExpr) { register(CodePatterns.returnsAll(scope, root(value), value.value)) }
    fun returnsAll(root: ScopedRoot, value: ScopedExpr) {
        token.check(root.token); token.check(value.token)
        if (value.roots.any { it != root.root }) invalid()
        register(CodePatterns.returnsAll(scope, root.root, value.value))
    }
    fun returnsAll(block: ReturnCasesBuilder.() -> Unit) {
        token.check()
        val builder = ReturnCasesBuilder(token, this)
        try {
            builder.block()
            if (builder.roots.size != 1) invalid()
            register(RulePattern.Returns(scope, builder.roots.single(), builder.cases))
        } finally { builder.close() }
    }
    fun callArgument(callee: String, index: Int, value: ScopedExpr) {
        register(CodePatterns.callArgument(scope, root(value), callee, index, value.value))
    }
    fun valueAt(kind: RulePattern.UseKind, value: ScopedExpr) {
        register(CodePatterns.valueAt(scope, root(value), kind, value.value))
    }
    internal fun finish(): RulePattern { token.check(); return terminal ?: invalid() }
    internal fun close() { token.open = false }
}

@CodeRuleDslMarker
class CodeRulesBuilder internal constructor() {
    private val lifetime = ScopeToken()
    private val rules = mutableListOf<CodeRule>()
    fun offset(name: String): OffsetVariable { lifetime.check(); return CodePatterns.offset(name) }
    fun inFunction(symbol: String, callees: List<String> = emptyList(), block: FunctionRulesBuilder.() -> Unit): RulePattern {
        lifetime.check()
        val function = FunctionRulesBuilder(CodeScope(symbol, callees))
        return try { function.block(); function.finish() } finally { function.close() }
    }
    fun allOf(vararg relations: RulePattern): RulePattern {
        lifetime.check(); return CodePatterns.allOf(*relations)
    }
    fun anyOf(vararg relations: RulePattern): RulePattern {
        lifetime.check(); return CodePatterns.anyOf(*relations)
    }
    fun differentOffsets(a: OffsetVariable, b: OffsetVariable): RulePattern {
        lifetime.check(); return CodePatterns.differentOffsets(a,b)
    }
    fun memberOffset(type: String, member: String, offset: OffsetVariable, where: RulePattern) {
        lifetime.check(); rules += CodeRules.memberOffset(type, member, offset, where)
    }
    fun codePredicate(key: String, where: RulePattern) {
        lifetime.check(); rules += CodeRules.codePredicate(key, where)
    }
    fun memberOffset(type: String, memberPath: List<String>, offset: OffsetVariable, where: RulePattern) {
        lifetime.check(); rules += CodeRules.memberOffset(type, memberPath, offset, where)
    }
    internal fun finish(): CodeRuleSet { lifetime.check(); return CodeRuleSet(rules) }
    internal fun close() { lifetime.open = false }
}

/** Executes the caller's construction block synchronously once and freezes its rule snapshot. */
fun codeRules(block: CodeRulesBuilder.() -> Unit): CodeRuleSet {
    val builder = CodeRulesBuilder()
    return try { builder.block(); builder.finish() } finally { builder.close() }
}
