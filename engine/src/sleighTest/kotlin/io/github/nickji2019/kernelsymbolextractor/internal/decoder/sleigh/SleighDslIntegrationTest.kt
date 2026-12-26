/*
 * Exercises the hand-written Kotlin DSL against actual decoder reads and public extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh

import example.TaskRules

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
