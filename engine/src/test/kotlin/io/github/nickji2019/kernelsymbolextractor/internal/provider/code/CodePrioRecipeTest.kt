package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessShape
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import java.util.Optional
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodePrioRecipeTest {
    @Test fun w32LoadSubtractAndUniqueReturnProduceUsablePublicWitness() {
        val load = node(64, 1_064, 0xb9408408.toInt(), Aarch64Instruction.Mnemonic.LDR,
            reg(8, Aarch64Instruction.Width.W32), memory(reg(0), 0x84))
        val subtract = node(68, 1_068, 0x51019100, Aarch64Instruction.Mnemonic.SUB,
            reg(0, Aarch64Instruction.Width.W32), reg(8, Aarch64Instruction.Width.W32),
            Aarch64Instruction.Immediate(100))
        val ret = node(72, 1_072, 0xd65f03c0.toInt(), Aarch64Instruction.Mnemonic.RET, reg(30))
        val access = CodeFixedObservation(load, 0x84, 4, MemoryDirection.READ, 64,
            listOf(64), CodeTaskBaseSourceKind.ENTRY_X0)
        val token = CodeValueUseToken(1_064, 64, 64, 0x84, listOf(64, 68),
            CodeTaskBaseSourceKind.ENTRY_X0, Aarch64Instruction.Width.W32, 100)
        val value = CodeValueUseResult(listOf(CodeValueUseSinkObservation(72,
            CodeValueUseSinkKind.RET_W0, CodeValueUseValue.Token(token))), emptyList(), true)
        val evidence = CodeRoleEvidence("task_prio", listOf(access),
            mapOf(64L to load, 68L to subtract, 72L to ret), true, emptyList(), value)

        val result = CodeMemberRelationRecipes.evaluate(
            CodeMemberRelationRecipes.forId(CodeMemberRelationId.PRIO)!!,
            listOf(evidence), origin(), UInt64.fromBits(1_000))

        assertEquals(CodeRelationStatus.MATCH, result.status())
        assertTrue(result.usable())
        val candidate = result.candidates().single()
        assertEquals(0x84L, candidate.byteOffset().toBits())
        assertEquals(CodeAccessShape.MEMBER_VALUE, candidate.accessShape())
        assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence())
        val observation = candidate.observations().single()
        assertEquals("ENTRY_X0@40", observation.taskBaseOrigin())
        assertEquals("task_prio.return_sub_immediate", observation.accessRole())
        assertEquals(listOf(Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.SUB,
            Aarch64Instruction.Mnemonic.RET), observation.instructionChain().map { it.mnemonic() })
        assertEquals(listOf(0xb9408408.toInt(), 0x51019100, 0xd65f03c0.toInt()),
            observation.encodedWordsLe())
    }

    @Test fun twoReachableReturnsRemainInsufficientEvenWithMatchingTokens() {
        val load = node(64, 1_064, 0xb9408408.toInt(), Aarch64Instruction.Mnemonic.LDR,
            reg(8, Aarch64Instruction.Width.W32), memory(reg(0), 0x84))
        val access = CodeFixedObservation(load, 0x84, 4, MemoryDirection.READ, 64,
            listOf(64), CodeTaskBaseSourceKind.ENTRY_X0)
        val token = CodeValueUseToken(1_064, 64, 64, 0x84, listOf(64, 68),
            CodeTaskBaseSourceKind.ENTRY_X0, Aarch64Instruction.Width.W32, 100)
        val value = CodeValueUseResult(listOf(72L, 76L).map { pc ->
            CodeValueUseSinkObservation(pc, CodeValueUseSinkKind.RET_W0,
                CodeValueUseValue.Token(token))
        }, emptyList(), true)
        val evidence = CodeRoleEvidence("task_prio", listOf(access), mapOf(64L to load),
            true, emptyList(), value)
        val result = CodeMemberRelationRecipes.evaluate(
            CodeMemberRelationRecipes.forId(CodeMemberRelationId.PRIO)!!,
            listOf(evidence), origin(), UInt64.fromBits(1_000))
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertFalse(result.usable())
    }

    private fun origin() = ResourceOrigin(TestFixtures.source(ByteArray(1)),
        SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
        emptyList(), emptyList())

    private fun node(pc: Long, imageOffset: Long, word: Int,
        mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand): CodeFixedNode = CodeFixedNode(
        CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(imageOffset), word,
            CodeWordRecord.Decode.Recognized(Aarch64Instruction(UInt64.fromBits(pc), mnemonic,
                operands.toList()))), emptyList())

    private fun reg(number: Int,
        width: Aarch64Instruction.Width = Aarch64Instruction.Width.X64) =
        Aarch64Instruction.Register(number, width, Aarch64Instruction.Role.GENERAL,
            Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none())

    private fun memory(base: Aarch64Instruction.Register, displacement: Long) =
        Aarch64Instruction.Memory(base, Optional.empty(), displacement,
            Aarch64Instruction.Addressing.OFFSET, false)
}
