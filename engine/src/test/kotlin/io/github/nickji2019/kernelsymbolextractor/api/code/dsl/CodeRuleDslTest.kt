/*
 * Tests Kotlin code-rule DSL equivalence and builder lifecycle constraints.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code.dsl

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.code.*
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRoot.SystemRegister.SP_EL0
import io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern.UseKind.SUBTRACT_RESULT
import io.github.nickji2019.kernelsymbolextractor.testing.CodeRuleFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks that Kotlin DSL rules produce the expected AST and enforce builder closure rules. */
class CodeRuleDslTest {
    @Test
    fun explicitEventValidationRejectsAmbiguousRootsAndDuplicateArguments() {
        val scope = CodePatterns.scope("f")
        val d = CodePatterns.offset("member")
        assertThrows(ModelConstructionException::class.java) {
            CodePatterns.store(scope, CodePatterns.rootValue(CodePatterns.argument(0)), CodePatterns.load32(d))
        }
        assertThrows(ModelConstructionException::class.java) {
            CodePatterns.callArguments(scope, "callee", CodePatterns.callInput(1, CodePatterns.u32(1)),
                CodePatterns.callInput(1, CodePatterns.u32(2)))
        }
        val leaf = CodePatterns.returnsAll(scope, CodePatterns.argument(0), CodePatterns.u32(0))
        assertThrows(ModelConstructionException::class.java) {
            CodePatterns.guarded(CodePatterns.argument(0), RulePattern.Guard.ROOT_NONZERO,
                CodePatterns.allOf(leaf, leaf))
        }
    }

    @Test
    fun explicitMultiRootStoreMatchesJavaAndRejectsEscapedConditions() {
        lateinit var condition: ScopedCondition
        val actual = codeRules {
            val d = offset("member")
            val relation = inFunction("f") {
                val v = read32(addressOf(systemRegister(SP_EL0) + d))
                condition = compare(CodeCondition.Operator.SIGNED_LESS, v, u32(100))
                store(rootValue(argument(0)), select(condition, v, u32(100)))
            }
            memberOffset("object", "member", d, relation)
        }
        val d = CodePatterns.offset("member")
        val v = CodePatterns.read32(CodePatterns.addressOf(SP_EL0, d))
        val expected = CodeRules.memberOffset("object", "member", d,
            CodePatterns.store(CodePatterns.scope("f"), CodePatterns.rootValue(CodePatterns.argument(0)),
                CodePatterns.select(CodePatterns.compare(CodeCondition.Operator.SIGNED_LESS, v, CodePatterns.u32(100)), v, CodePatterns.u32(100))))
        assertEquals(CodeRuleSet(listOf(expected)), actual)
        assertThrows(ModelConstructionException::class.java) {
            codeRules { inFunction("g") { compareAt(condition) } }
        }
    }

    /** Verifies the predicate DSL freezes the same event and constant AST as the Java API. */
    @Test
    fun predicateDslFreezesSameEventAndConstantAstAsJava() {
        val rules = codeRules {
            val read = inFunction("remove_waiter") { exists(systemRegisterRead(SP_EL0)) }
            codePredicate("remove_waiter.reads_sp_el0", where = read)
            val constant = inFunction("f") { returnsAll(argument(0), u32(0)) }
            codePredicate("constant", where = constant)
        }
        assertEquals(
            CodeRuleSet(
                listOf(
                    CodeRules.codePredicate(
                        "remove_waiter.reads_sp_el0",
                        CodePatterns.exists(
                            CodePatterns.scope("remove_waiter"),
                            CodePatterns.systemRegisterRead(SP_EL0))),
                    CodeRules.codePredicate(
                        "constant",
                        CodePatterns.returnsAll(
                            CodePatterns.scope("f"),
                            CodePatterns.argument(0),
                            CodePatterns.u32(0))))),
            rules)
        assertThrows(ModelConstructionException::class.java) {
            codeRules {
                inFunction("f") {
                    exists(systemRegisterRead(SP_EL0))
                    exists(systemRegisterRead(SP_EL0))
                }
            }
        }
        lateinit var escaped: FunctionRulesBuilder
        codeRules {
            inFunction("f") {
                escaped = this
                exists(systemRegisterRead(SP_EL0))
            }
        }
        assertThrows(ModelConstructionException::class.java) {
            escaped.exists(CodePatterns.systemRegisterRead(SP_EL0))
        }
    }

    /** Verifies PRIO PID and TGID matching builds the same AST as Java. */
    @Test
    fun prioPidTgidMatchJavaAst() {
        val rules = codeRules {
            val prio = offset("prio")
            val prioRelation =
                inFunction("task_prio") {
                    val task = argument(0)
                    returnsAll(load32(task + prio) - u32(100))
                }
            memberOffset("task_struct", "prio", offset = prio, where = prioRelation)
            val pid = offset("pid")
            val tgid = offset("tgid")
            val packedReturns =
                inFunction("bpf_get_current_pid_tgid") {
                    val task = systemRegister(SP_EL0)
                    val packed =
                        signExtend64(load32(task + pid)) or
                            (zeroExtend64(load32(task + tgid)) shl 32)
                    returnsAll {
                        case(task.isZero(), bits64(-22))
                        case(task.isNonZero(), packed)
                    }
                }
            val packed = allOf(packedReturns, differentOffsets(pid, tgid))
            memberOffset("task_struct", "pid", pid, packed)
            memberOffset("task_struct", "tgid", tgid, packed)
        }
        assertEquals(CodeRuleFixtures.existingRules(), rules)
    }

    /** Verifies multiple caller rules preserve the Java relation semantics. */
    @Test
    fun multipleCallersMatchJavaRelations() {
        val rules = codeRules {
            val prio = offset("prio")
            val helper =
                inFunction("task_prio") {
                    val task = argument(0)
                    returnsAll(load32(task + prio) - u32(100))
                }
            val caller =
                inFunction("caller", callees = listOf("task_prio")) {
                    val task = argument(0)
                    callArgument("sink", 0, load32(task + prio) - u32(100))
                }
            val inline =
                inFunction("inline") {
                    val task = argument(1)
                    valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))
                }
            memberOffset("task_struct", "prio", prio, helper)
            memberOffset("task_struct", "prio", prio, caller)
            memberOffset("task_struct", "prio", prio, inline)
        }
        val prio = CodePatterns.offset("prio")
        val value = CodePatterns.subtract(CodePatterns.load32(prio), CodePatterns.u32(100))
        val expected =
            CodeRuleSet(
                listOf(
                    CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        prio,
                        CodePatterns.returnsAll(
                            CodePatterns.scope("task_prio"), CodePatterns.argument(0), value)),
                    CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        prio,
                        CodePatterns.callArgument(
                            CodePatterns.scope("caller", "task_prio"),
                            CodePatterns.argument(0),
                            "sink",
                            0,
                            value)),
                    CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        prio,
                        CodePatterns.valueAt(
                            CodePatterns.scope("inline"),
                            CodePatterns.argument(1),
                            SUBTRACT_RESULT,
                            value))))
        assertEquals(expected, rules)
    }

    /** Verifies a rule has exactly one terminal operation. */
    @Test
    fun terminalMustOccurExactlyOnce() {
        assertThrows(ModelConstructionException::class.java) {
            codeRules { inFunction("f") { argument(0) } }
        }
        assertThrows(ModelConstructionException::class.java) {
            codeRules {
                val x = offset("x")
                inFunction("f") {
                    val t = argument(0)
                    returnsAll(load32(t + x))
                    returnsAll(load32(t + x))
                }
            }
        }
    }

    /** Verifies captures across different functions are rejected even when symbols match. */
    @Test
    fun crossFunctionCapturesAreRejectedEvenWithSameSymbol() {
        lateinit var captured: ScopedRoot
        assertThrows(ModelConstructionException::class.java) {
            codeRules {
                val x = offset("x")
                inFunction("f") {
                    captured = argument(0)
                    returnsAll(load32(captured + x))
                }
                inFunction("f") { returnsAll(load32(captured + x)) }
            }
        }
    }

    /** Verifies one leaf cannot combine values rooted at different objects. */
    @Test
    fun leafCannotCombineDifferentObjectRoots() {
        assertThrows(ModelConstructionException::class.java) {
            codeRules {
                val x = offset("x")
                inFunction("f") { returnsAll(load32(argument(0) + x) - load32(argument(1) + x)) }
            }
        }
    }

    /** Verifies a guard must be rooted at the same value as its guarded expression. */
    @Test
    fun guardMustBelongToTheValueRoot() {
        assertThrows(ModelConstructionException::class.java) {
            codeRules {
                val x = offset("x")
                inFunction("f") {
                    val a = argument(0)
                    val b = argument(1)
                    returnsAll { case(a.isNonZero(), load32(b + x)) }
                }
            }
        }
    }

    /** Verifies escaped builders close after successful and exceptional block completion. */
    @Test
    fun escapedBuildersCloseOnSuccessAndOnException() {
        lateinit var escaped: CodeRulesBuilder
        var executions = 0
        val snapshot = codeRules {
            escaped = this
            executions++
        }
        assertEquals(1, executions)
        assertTrue(snapshot.rules().isEmpty())
        assertThrows(ModelConstructionException::class.java) { escaped.offset("later") }
        val failure = IllegalStateException("caller failure")
        val actual =
            assertThrows(IllegalStateException::class.java) {
                codeRules {
                    escaped = this
                    throw failure
                }
            }
        assertSame(failure, actual)
        assertThrows(ModelConstructionException::class.java) { escaped.offset("later") }
    }

    /** Verifies escaped function and case builders close independently. */
    @Test
    fun escapedFunctionAndCasesCloseIndependently() {
        lateinit var function: FunctionRulesBuilder
        lateinit var cases: ReturnCasesBuilder
        lateinit var root: ScopedRoot
        lateinit var value: ScopedExpr
        codeRules {
            val x = offset("x")
            inFunction("f") {
                function = this
                root = argument(0)
                value = load32(root + x)
                returnsAll {
                    cases = this
                    case(root.isNonZero(), value)
                }
                assertThrows(ModelConstructionException::class.java) { cases.u32(0) }
            }
        }
        assertThrows(ModelConstructionException::class.java) { function.argument(0) }
        assertThrows(ModelConstructionException::class.java) { root.isZero() }
        assertThrows(ModelConstructionException::class.java) { value shl 1 }
        assertThrows(ModelConstructionException::class.java) { cases.case(root.isNonZero(), value) }
    }

    /**
     * Verifies inFunction does not register a final rule and rule names remain local to each rule.
     */
    @Test
    fun inFunctionDoesNotRegisterFinalRuleAndNamesAreRuleLocal() {
        val set = codeRules {
            val x = offset("x")
            inFunction("f") { returnsAll(load32(argument(0) + x)) }
        }
        assertTrue(set.rules().isEmpty())
        assertEquals(CodePatterns.offset("x"), CodePatterns.offset("x"))
    }
}
