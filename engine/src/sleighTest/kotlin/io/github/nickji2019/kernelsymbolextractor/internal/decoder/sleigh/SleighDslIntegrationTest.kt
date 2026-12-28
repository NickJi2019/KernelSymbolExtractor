/*
 * Exercises the hand-written Kotlin DSL against actual decoder reads and public extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh

import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns as JavaPatterns
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet

import example.TaskRules
import example.AddressTaskRules
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCondition
import io.github.nickji2019.kernelsymbolextractor.api.code.RulePattern

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRoot.SystemRegister.SP_EL0
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules
import io.github.nickji2019.kernelsymbolextractor.api.code.dsl.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks DSL integration for predicate rules and existing public extraction fields. */
class SleighDslIntegrationTest {
    @Test
    fun accessSeparationUsesTheSameReadPatternInJavaAndKotlin() {
        val d = JavaPatterns.offset("prio")
        val java = CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "prio", d,
            JavaPatterns.withAccessSeparation(listOf(JavaPatterns.memoryAccess(
                JavaPatterns.read64(JavaPatterns.rootValue(JavaPatterns.argument(1))), 8)),
            JavaPatterns.withPrivateMemory(listOf(JavaPatterns.privateRegion(18, 0, 16)),
                JavaPatterns.returnsAll(JavaPatterns.scope("task_prio"), JavaPatterns.argument(0),
                    JavaPatterns.load32(d)))))))
        val kotlin = codeRules {
            memberOffset("task_struct", "prio", d, inFunction("task_prio") {
                privateMemory(18, 0, 16)
                separateAccess(read64(rootValue(argument(1))), 8)
                returnsAll(argument(0), load32(argument(0) + d))
            })
        }
        assertEquals(java, kotlin)
    }

    @Test
    fun memorySeparationUsesTheSameConditionalAstInJavaAndKotlin() {
        val d = JavaPatterns.offset("prio")
        val java = CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "prio", d,
            JavaPatterns.withMemorySeparation(listOf(JavaPatterns.memorySpan(JavaPatterns.argument(0), 0, 8)),
            JavaPatterns.withPrivateMemory(listOf(JavaPatterns.privateRegion(18, 0, 16)),
                JavaPatterns.returnsAll(JavaPatterns.scope("task_prio"), JavaPatterns.argument(0),
                    JavaPatterns.load32(d)))))))
        val kotlin = codeRules {
            memberOffset("task_struct", "prio", d, inFunction("task_prio") {
                privateMemory(18, 0, 16)
                separateMemory(argument(0), 0, 8)
                returnsAll(argument(0), load32(argument(0) + d))
            })
        }
        assertEquals(java, kotlin)
    }

    @Test
    fun privateMemoryUsesTheSameConditionalAstInJavaAndKotlin() {
        val d = JavaPatterns.offset("prio")
        val java = CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "prio", d,
            JavaPatterns.withPrivateMemory(listOf(JavaPatterns.privateRegion(18, 0, 16)),
                JavaPatterns.returnsAll(JavaPatterns.scope("task_prio"), JavaPatterns.argument(0),
                    JavaPatterns.load32(d))))))
        val kotlin = codeRules {
            memberOffset("task_struct", "prio", d, inFunction("task_prio") {
                privateMemory(18, 0, 16)
                returnsAll(argument(0), load32(argument(0) + d))
            })
        }
        assertEquals(java, kotlin)
    }

    @Test
    fun atomicResultCaptureHasIdenticalJavaAndKotlinAst() {
        val d = JavaPatterns.offset("lock")
        val c = JavaPatterns.capture("status", io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U32)
        val sc = JavaPatterns.scope("lock_attempt")
        val java = JavaPatterns.captureAtomicResult(c,
            JavaPatterns.atomicAccess(sc, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                JavaPatterns.addressOf(JavaPatterns.argument(0), d), JavaPatterns.bits64(1)),
            JavaPatterns.compare(CodeCondition.Operator.EQUAL, JavaPatterns.capturedValue(c), JavaPatterns.u32(0)),
            JavaPatterns.returnsAll(sc, JavaPatterns.argument(0), JavaPatterns.zeroExtend64(JavaPatterns.capturedValue(c))))
        val kotlin = codeRules {
            memberOffset("task_struct", "pi_lock", d, inFunction("lock_attempt") {
                captureAtomicResult("status", RulePattern.AtomicKind.EXCLUSIVE_STORE,
                    addressOf(argument(0) + d), bits64(1)) { status ->
                    underCondition(compare(CodeCondition.Operator.EQUAL, status, u32(0)))
                    returnsAll(argument(0), zeroExtend64(status))
                }
            })
        }
        assertEquals(CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "pi_lock", d, java))), kotlin)
    }

    @Test
    fun firstAtomicDispatchHasIdenticalJavaAndKotlinAst() {
        val d = JavaPatterns.offset("lock")
        val c = JavaPatterns.capture("status", io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U32)
        val sc = JavaPatterns.scope("lock_attempt")
        val java = JavaPatterns.captureAtomicResult(c,
            JavaPatterns.atomicAccess(sc, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                JavaPatterns.addressOf(JavaPatterns.argument(0), d), JavaPatterns.bits64(1)),
            JavaPatterns.compare(CodeCondition.Operator.EQUAL, JavaPatterns.capturedValue(c), JavaPatterns.u32(0)),
            JavaPatterns.returnsAll(sc, JavaPatterns.argument(0), JavaPatterns.zeroExtend64(JavaPatterns.capturedValue(c))))
        val kotlin = codeRules {
            memberOffset("task_struct", "pi_lock", d, inFunction("lock_attempt") {
                onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD) {
                captureAtomicResult("status", RulePattern.AtomicKind.EXCLUSIVE_STORE,
                    addressOf(argument(0) + d), bits64(1)) { status ->
                    underCondition(compare(CodeCondition.Operator.EQUAL, status, u32(0)))
                    returnsAll(argument(0), zeroExtend64(status))
                }
                }
            })
        }
        assertEquals(CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "pi_lock", d, JavaPatterns.onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD, java)))), kotlin)
    }

    @Test
    fun fetchAddHasIdenticalJavaAndKotlinAst() {
        val d = JavaPatterns.offset("lock")
        val c = JavaPatterns.capture("status", io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U32)
        val sc = JavaPatterns.scope("lock_attempt")
        val java = JavaPatterns.captureAtomicResult(c,
            JavaPatterns.atomicAccess(sc, RulePattern.AtomicKind.ADD,
                JavaPatterns.addressOf(JavaPatterns.argument(0), d), JavaPatterns.u32(1)),
            JavaPatterns.compare(CodeCondition.Operator.EQUAL, JavaPatterns.capturedValue(c), JavaPatterns.u32(0)),
            JavaPatterns.returnsAll(sc, JavaPatterns.argument(0), JavaPatterns.zeroExtend64(JavaPatterns.capturedValue(c))))
        val kotlin = codeRules {
            memberOffset("task_struct", "pi_lock", d, inFunction("lock_attempt") {
                onFirstAtomic(RulePattern.AtomicEvent.ADD) {
                captureAtomicResult("status", RulePattern.AtomicKind.ADD,
                    addressOf(argument(0) + d), u32(1)) { status ->
                    underCondition(compare(CodeCondition.Operator.EQUAL, status, u32(0)))
                    returnsAll(argument(0), zeroExtend64(status))
                }
                }
            })
        }
        assertEquals(CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "pi_lock", d, JavaPatterns.onFirstAtomic(RulePattern.AtomicEvent.ADD, java)))), kotlin)
    }

    @Test
    fun piBlockedScheduleHasIdenticalJavaAndKotlinAst() {
        val rules = codeRules {
            val blocked = offset("pi_blocked_on")
            val stateOffset = offset("task_state")
            val flagsOffset = offset("task_flags")
            memberOffset("task_struct", "pi_blocked_on", blocked, inFunction("schedule.cfi_jt") {
                val current = systemRegister(SP_EL0)
                captureValue("state", RulePattern.UseKind.LOAD_RESULT, read64(current + stateOffset)) { state ->
                    underCondition(compare(CodeCondition.Operator.NOT_EQUAL, state, bits64(0)))
                    captureValue("flags", RulePattern.UseKind.LOAD_RESULT, read32(current + flagsOffset)) { flags ->
                        underCondition(compare(CodeCondition.Operator.EQUAL, flags and u32(0x30), u32(0)))
                        compareAt(compare(CodeCondition.Operator.EQUAL, read64(current + blocked), bits64(0)))
                    }
                }
            })
        }
        assertEquals(AddressTaskRules.piBlockedSchedule(), rules)
    }

    @Test
    fun captureContinuationHasIdenticalJavaAndKotlinAst() {
        val d = JavaPatterns.offset("member")
        val c = JavaPatterns.capture("pointer", io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth.U64)
        val scope = JavaPatterns.scope("get_task_cred")
        val java = JavaPatterns.captureValue(scope, c, RulePattern.UseKind.LOAD_RESULT,
            JavaPatterns.read64(JavaPatterns.addressOf(JavaPatterns.argument(0), d)),
            JavaPatterns.compare(CodeCondition.Operator.NOT_EQUAL, JavaPatterns.capturedValue(c), JavaPatterns.bits64(0)),
            JavaPatterns.valueAt(scope, JavaPatterns.argument(0), RulePattern.UseKind.LOAD_RESULT,
                JavaPatterns.read32(JavaPatterns.capturedValue(c))))
        val kotlin = codeRules {
            memberOffset("task_struct", "real_cred", d, inFunction("get_task_cred") {
                captureValue("pointer", RulePattern.UseKind.LOAD_RESULT, read64(argument(0) + d)) { pointer ->
                    underCondition(compare(CodeCondition.Operator.NOT_EQUAL, pointer, bits64(0)))
                    valueAt(RulePattern.UseKind.LOAD_RESULT, read32(pointer))
                }
            })
        }
        assertEquals(CodeRuleSet(listOf(CodeRules.memberOffset("task_struct", "real_cred", d, java))), kotlin)
    }

    @Test
    fun taskGroupArrayHasIdenticalJavaAndKotlinAst() {
        val rules = codeRules {
            val group = offset("sched_task_group")
            val cfs = offset("group_cfs_rq")
            val cpu = offset("task_cpu")
            memberOffset("task_struct", "sched_task_group", group,
                inFunction("task_change_group_fair") {
                    underGuard(argument(1), RulePattern.Guard.ROOT_ZERO)
                    val taskGroup = read64(argument(0) + group)
                    val array = read64(taskGroup + cfs)
                    val index = zeroExtend64(read32(argument(0) + cpu)) shl 3
                    valueAt(RulePattern.UseKind.LOAD_RESULT, read64(array + index))
                })
        }
        assertEquals(AddressTaskRules.taskGroupArray(), rules)
    }

    @Test
    fun atomicJavaAndKotlinUseOneModel() {
        val d = JavaPatterns.offset("lock")
        val java = JavaPatterns.atomicAccess(
            JavaPatterns.scope("lock_attempt"),
            RulePattern.AtomicKind.COMPARE_EXCHANGE,
            JavaPatterns.addressOf(
                JavaPatterns.argument(0), d),
            JavaPatterns.u32(0),
            JavaPatterns.u32(1))
        val kotlin = codeRules {
            memberOffset("task_struct", "pi_lock", d, inFunction("lock_attempt") {
                atomicAccess(RulePattern.AtomicKind.COMPARE_EXCHANGE,
                    addressOf(argument(0) + d), u32(0), u32(1))
            })
        }
        assertEquals(CodeRuleSet(listOf(
            CodeRules.memberOffset("task_struct", "pi_lock", d, java))), kotlin)
    }

    @Test
    fun addressSamplesHaveIdenticalJavaAndKotlinAst() {
        val rules = codeRules {
            val comm = offset("comm")
            val normal = offset("normal_prio")
            val tasks = offset("tasks")
            memberOffset("task_struct", "comm", comm, inFunction("bpf_get_current_comm") {
                val current = systemRegister(SP_EL0)
                underGuard(current, RulePattern.Guard.ROOT_NONZERO)
                callArguments("strncpy",
                    0 to rootValue(argument(0)),
                    1 to addressOf(current + comm),
                    2 to (rootValue(argument(1)) and bits64(0xffffffffL)))
            })
            memberOffset("task_struct", "normal_prio", normal, inFunction("queue_me") {
                val priority = read32(systemRegister(SP_EL0) + normal)
                store(rootValue(argument(0)), select(
                    compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)), priority, u32(100)))
            })
            memberOffset("task_struct", "tasks", tasks, inFunction("show_state_filter") {
                val initial = globalAddress("init_task")
                compareAt(compare(CodeCondition.Operator.EQUAL,
                    read64(initial + tasks) - tasks, rootValue(initial)))
            })
        }
        assertEquals(AddressTaskRules.create(), rules)
    }

    /**
     * Checks the DSL predicate uses actual register reads and treats only closed absence as false.
     */
    @Test
    fun predicateDslUsesActualReadAndClosedAbsence() {
        val rules = codeRules {
            val relation = inFunction("remove_waiter") { exists(systemRegisterRead(SP_EL0)) }
            codePredicate("remove_waiter.reads_sp_el0", where = relation)
        }
        val query = FactQuery.codePredicate("remove_waiter.reads_sp_el0")
        for (present in listOf(false, true)) {
            val image = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            image.putLong(16, 512).putInt(56, 0x644d5241)
            image
                .putInt(256, if (present) 0xd5384108.toInt() else 0xd503201f.toInt())
                .putInt(260, 0xd65f03c0.toInt())
            val symbols = "ffff000000000000 T _text\nffff000000000100 T remove_waiter\n"
            val result =
                KernelExtractors.withCodeRules(rules)
                    .extract(
                        listOf(
                            KernelSource.arm64Image(source(image.array())),
                            KernelSource.systemMap(source(symbols.toByteArray(Charsets.US_ASCII)))),
                        query)
                    .result(query)
            assertTrue(result.usable(), result.toString())
            assertEquals(present, result.candidates().single().value().value())
        }
    }

    /** Creates a byte-backed source for DSL integration fixtures. */
    private fun source(bytes: ByteArray) = ArtifactSource {
        object : ArtifactSource.ReadLease {
            /** Returns the fixture source size. */
            override fun size() = bytes.size.toLong()

            /** Reads the requested fixture bytes. */
            override fun readFully(at: Long, length: Int) =
                ByteChunk.copyOf(
                    ByteBuffer.wrap(bytes, at.toInt(), length).slice().asReadOnlyBuffer())

            /** Closes the fixture source. */
            override fun close() {}
        }
    }

    /**
     * Checks hand-written DSL rules extract the existing three fields through the public entry
     * point.
     */
    @Test
    fun handWrittenDslExtractsExistingThreeFieldsThroughPublicEntry() {
        val rules = codeRules {
            val prio = offset("prio")
            val priority =
                inFunction("task_prio") {
                    val task = argument(0)
                    returnsAll(load32(task + prio) - u32(100))
                }
            memberOffset("task_struct", "prio", prio, priority)
            val pid = offset("pid")
            val tgid = offset("tgid")
            val packed =
                inFunction("bpf_get_current_pid_tgid") {
                    val task = systemRegister(SP_EL0)
                    val value =
                        signExtend64(load32(task + pid)) or
                            (zeroExtend64(load32(task + tgid)) shl 32)
                    returnsAll {
                        case(task.isZero(), bits64(-22))
                        case(task.isNonZero(), value)
                    }
                }
            val relation = allOf(packed, differentOffsets(pid, tgid))
            memberOffset("task_struct", "pid", pid, relation)
            memberOffset("task_struct", "tgid", tgid, relation)
        }
        assertEquals(TaskRules.create(), rules)
        val image = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN)
        image.putLong(16, 768).putInt(56, 0x644d5241)
        listOf(0xb9408400, 0x51019000, 0xd65f03c0).forEachIndexed { i, word ->
            image.putInt(256 + 4 * i, word.toInt())
        }
        listOf(
                0xd5384108,
                0xb40000a8,
                0xb9461d09,
                0xb9861908,
                0xaa098100,
                0xd65f03c0,
                0x928002a0,
                0xd65f03c0)
            .forEachIndexed { i, word -> image.putInt(512 + 4 * i, word.toInt()) }
        val symbols =
            "ffff000000000000 T _text\nffff000000000100 T task_prio\nffff000000000200 T bpf_get_current_pid_tgid\n"
        val queries =
            listOf("prio", "pid", "tgid").map {
                FactQuery.memberOffset("task_struct", it, ProviderKind.ARM64_DISASSEMBLY)
            }
        val report =
            KernelExtractors.withCodeRules(rules)
                .extract(
                    listOf(
                        KernelSource.arm64Image(source(image.array())),
                        KernelSource.systemMap(source(symbols.toByteArray(Charsets.US_ASCII)))),
                    *queries.toTypedArray())
        queries.zip(listOf(132L, 0x618L, 0x61cL)).forEach { (query, expected) ->
            val result = report.result(query)
            assertTrue(result.usable(), result.toString())
            assertEquals(expected, result.candidates().single().value().value().toBits())
        }
        assertEquals(0, FaultInjectingSleighFactory.liveOwners())
    }
}
