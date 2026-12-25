package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessShape
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import java.util.stream.Stream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

class CodeRealCredRecipeTest {
    @Test fun entryTaskAcquireLoadReturnedFromX0ProducesUsableRealCred() {
        val execution = execute(realCredInstructions(0x120))

        assertEquals(CodeRelationTerminal.COMPLETE, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        val result = execution.report.relations().single()
        assertEquals(CodeRelationStatus.MATCH, result.status())
        assertTrue(result.usable())
        val candidate = result.candidates().single()
        assertEquals(0x120L, candidate.byteOffset().toBits())
        assertEquals(CodeAccessShape.MEMBER_VALUE, candidate.accessShape())
        val observation = candidate.observations().single()
        assertEquals(CodeAccessObservation.Direction.READ, observation.direction())
        assertEquals(8, observation.accessWidthBytes())
        assertEquals("ENTRY_X0@40", observation.taskBaseOrigin())
        assertEquals(CodeMemberRelationRecipes.REAL_CRED_ACCESS_ROLE, observation.accessRole())
        assertEquals(listOf(Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.LDAR,
            Aarch64Instruction.Mnemonic.MOV, Aarch64Instruction.Mnemonic.RET),
            observation.instructionChain().map { it.mnemonic() })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedFourStationCases")
    fun rawTypedStationContradictionsRemainNamedRelationInsufficiency(
        name: String,
        instructions: LinkedHashMap<Long, TestInstruction>,
        expectedDiagnosticCode: String,
    ) {
        val execution = execute(instructions)

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal(), name)
        assertEquals(1, execution.decoderCloses, name)
        val result = execution.report.relations().single()
        assertNamedInsufficiency(result, name)
        assertEquals(expectedDiagnosticCode, result.diagnostics().single().code().value(), name)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1, 4095])
    fun unshiftedAddImmediateBoundariesProduceTheRequestedOffset(displacement: Int) {
        val execution = execute(realCredInstructions(displacement))

        assertEquals(CodeRelationTerminal.COMPLETE, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        val result = execution.report.relations().single()
        assertEquals(CodeRelationStatus.MATCH, result.status())
        assertTrue(result.usable())
        assertEquals(displacement.toLong(), result.candidates().single().byteOffset().toBits())
    }

    @Test fun shiftedEncodingOutsideTheApprovedImmediateGrammarRemainsInsufficient() {
        val execution = execute(realCredInstructions(4096))

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        val result = execution.report.relations().single()
        assertNamedInsufficiency(result, "shifted ADD")
        assertEquals("code_member_relation.real_cred_analysis_incomplete",
            result.diagnostics().single().message())
    }

    @Test fun windowClippedBeforeReturnRemainsNamedRelationInsufficiency() {
        val execution = execute(realCredInstructions(0x120), windowEnd = 76)

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        assertNamedInsufficiency(execution.report.relations().single(), "clipped RET")
    }

    @Test fun defaultNodeBudgetExhaustionRemainsNamedRelationInsufficiency() {
        val execution = execute(budgetExhaustingInstructions())

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        assertNamedInsufficiency(execution.report.relations().single(), "node budget")
    }

    @Test fun extraReachableReturnRemainsNamedRelationInsufficiency() {
        val instructions = realCredInstructions(0x120)
        instructions.remove(76L)
        instructions[76L] = instruction(0xb5000041.toInt(), 76,
            Aarch64Decoder.Mnemonic.CBNZ, reg(1), Aarch64Decoder.PcTarget(84))
        instructions[80L] = ret(80)
        instructions[84L] = ret(84)

        val execution = execute(instructions)

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        assertNamedInsufficiency(execution.report.relations().single(), "extra reachable RET")
    }

    @Test fun overwrittenReturnValueRemainsNamedRelationInsufficiency() {
        val instructions = realCredInstructions(0x120)
        instructions.remove(76L)
        instructions[76L] = instruction(0xaa1203e0.toInt(), 76,
            Aarch64Decoder.Mnemonic.MOV, reg(0), reg(18))
        instructions[80L] = ret(80)

        val execution = execute(instructions)

        assertEquals(CodeRelationTerminal.PARTIAL, execution.report.terminal())
        assertEquals(1, execution.decoderCloses)
        assertNamedInsufficiency(execution.report.relations().single(), "overwritten return value")
    }

    @Test fun realCredUsesTheSharedNonzeroQueryAnchorInActualPreparedReads() {
        val execution = execute(realCredInstructions(0x120), anchor = 16)
        val result = execution.report.relations().single()
        assertTrue(result.usable())
        assertEquals(UInt64.fromBits(16), result.textImageOffsetEvidence().orElseThrow())
        val observation = result.candidates().single().observations().single()
        assertEquals(68, observation.textRelativePc().toBits())
        assertEquals(84, observation.imageOffset().toBits())
        assertEquals(1, execution.decoderCloses)
    }

    private fun assertNamedInsufficiency(result: CodeMemberRelationResult, context: String) {
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status(), context)
        assertFalse(result.usable(), context)
        assertTrue(result.candidates().isEmpty(), context)
        assertTrue(result.diagnostics().isNotEmpty(), context)
        assertTrue(result.diagnostics().all {
            it.code().value().isNotBlank() && it.message().isNotBlank()
        }, "$context must retain stable named diagnostics")
    }

    private fun execute(
        instructions: LinkedHashMap<Long, TestInstruction>,
        windowEnd: Long = instructions.keys.max() + 4,
        anchor: Long = 0,
    ): Execution {
        val byteCount = maxOf(128, instructions.keys.max().toInt() + anchor.toInt() + 4)
        val bytes = ByteArray(byteCount).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                instructions.forEach { (pc, item) -> putInt(pc.toInt() + anchor.toInt(), item.raw) }
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val query = CodeMemberRelationQuery(UInt64.fromBits(anchor),
            EnumSet.of(CodeMemberRelationId.REAL_CRED), emptyList(), listOf(CodeFunctionWindow(
                CodeMemberRelationId.REAL_CRED, "get_task_cred", UInt64.fromBits(64),
                UInt64.fromBits(windowEnd), SymbolAddressCoordinate.TEXT_RELATIVE)), null)
        val closes = AtomicInteger()
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    val expected = instructions.getValue(pcBits)
                    assertEquals(expected.raw, encodedWordLe)
                    return Aarch64Decoder.Step.Decoded(expected.typed)
                }
                override fun close(): Aarch64Decoder.CloseResult {
                    closes.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            })
        }
        return try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>,
                "REAL_CRED witness mismatch must remain a relation result, not a call-level failure: $outcome")
            Execution((outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report(),
                closes.get())
        } finally {
            owner.close()
        }
    }

    private data class Execution(val report: CodeMemberRelationReport, val decoderCloses: Int)

    data class TestInstruction(val raw: Int, val typed: Aarch64Decoder.Instruction)

    companion object {
        @JvmStatic fun malformedFourStationCases(): Stream<Arguments> = Stream.of(
            Arguments.of("ADD raw shift contradicts typed unshifted ADD", realCredInstructions(
                0x120, rawOverrides = mapOf(64L to 0x9144800a.toInt())),
                // Canonical ADD parity now rejects before the selected four-station check.
                "code_member_relation.incomplete"),
            Arguments.of("LDAR raw destination contradicts typed destination", realCredInstructions(
                0x120, rawOverrides = mapOf(68L to 0xc8dffd52.toInt())),
                "code_member_relation.incomplete"),
            Arguments.of("MOV raw source contradicts typed source", realCredInstructions(
                0x120, rawOverrides = mapOf(72L to 0xaa1203e0.toInt())),
                "code_member_relation.real_cred_selected_raw_typed_mismatch"),
            Arguments.of("RET raw register contradicts typed register", realCredInstructions(
                0x120, rawOverrides = mapOf(76L to 0xd65f03a0.toInt())),
                "code_member_relation.real_cred_selected_raw_typed_mismatch"),
        )

        private fun budgetExhaustingInstructions(): LinkedHashMap<Long, TestInstruction> {
            val instructions = linkedMapOf<Long, TestInstruction>()
            instructions.putAll(realCredInstructions(0x120).filterKeys { it <= 68 })
            var pc = 72L
            repeat(CodeFixedBudgets.NODE_LIMIT) {
                instructions[pc] = instruction(0xaa0103e1.toInt(), pc,
                    Aarch64Decoder.Mnemonic.MOV, reg(1), reg(1))
                pc += 4
            }
            instructions[pc] = instruction(0xaa1303e0.toInt(), pc,
                Aarch64Decoder.Mnemonic.MOV, reg(0), reg(19))
            instructions[pc + 4] = ret(pc + 4)
            return instructions
        }

        private fun realCredInstructions(
            displacement: Int,
            rawOverrides: Map<Long, Int> = emptyMap(),
        ): LinkedHashMap<Long, TestInstruction> = linkedMapOf(
            64L to instruction(rawOverrides[64L] ?: encodeAddImmediate(10, 0, displacement), 64,
                Aarch64Decoder.Mnemonic.ADD, reg(10), reg(0),
                Aarch64Decoder.Immediate(displacement.toLong())),
            68L to instruction(rawOverrides[68L] ?: 0xc8dffd53.toInt(), 68,
                Aarch64Decoder.Mnemonic.LDAR, reg(19), Aarch64Decoder.Memory(reg(10),
                    null, 0, Aarch64Decoder.Addressing.OFFSET, false)),
            72L to instruction(rawOverrides[72L] ?: 0xaa1303e0.toInt(), 72,
                Aarch64Decoder.Mnemonic.MOV, reg(0), reg(19)),
            76L to TestInstruction(rawOverrides[76L] ?: 0xd65f03c0.toInt(),
                Aarch64Decoder.Instruction(76, Aarch64Decoder.Mnemonic.RET, listOf(reg(30)))),
        )

        private fun instruction(
            raw: Int,
            pc: Long,
            mnemonic: Aarch64Decoder.Mnemonic,
            vararg operands: Aarch64Decoder.Operand,
        ) = TestInstruction(raw, Aarch64Decoder.Instruction(pc, mnemonic, operands.toList()))

        private fun ret(pc: Long) = instruction(0xd65f03c0.toInt(), pc,
            Aarch64Decoder.Mnemonic.RET, reg(30))

        private fun reg(number: Int) = Aarch64Decoder.Register.plain(number,
            Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL)

        private fun encodeAddImmediate(destination: Int, source: Int, displacement: Int): Int =
            0x91000000.toInt() or (displacement shl 10) or (source shl 5) or destination
    }
}
