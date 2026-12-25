package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessShape
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeNumericProof
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationSymbolEvidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationVerification
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolEntry
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet
import java.util.Optional
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodeMemberRelationCoordinatorTest {
    @Test fun normalPrioRejectsRawTypedLdrDisplacementContradiction() {
        val report = normalPrioReport(baselineRawDisplacement = 0x7c)

        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeMemberRelationId.NORMAL_PRIO, relation.id())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(), relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertEquals(listOf("rt_mutex_setprio:unknown_effect",
            "rt_mutex_setprio:unknown_base", "rt_mutex_setprio:unknown_base"),
            relation.diagnostics().map { it.message() })
    }

    @Test fun normalPrioRejectsRawTypedPeerLdrDisplacementContradiction() {
        val report = normalPrioReport(peerRawDisplacement = 0x80)
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().any {
            it.message() == "rt_mutex_setprio:unknown_effect"
        }, relation.toString())
    }

    @Test fun normalPrioRejectsRawW32TypedW64StoreContradiction() {
        val report = normalPrioReport(storeValueWidth = Aarch64Decoder.Width.X64)

        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeMemberRelationId.NORMAL_PRIO, relation.id())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(), relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertEquals(listOf("rt_mutex_setprio:unknown_effect", "rt_mutex_setprio:join_conflict"),
            relation.diagnostics().map { it.message() })
    }

    @Test fun normalPrioAcceptsUnsignedLdrDisplacementBoundaries() {
        for ((baseline, peer) in listOf(0L to 4L, 4L to 0L, 0x3ffcL to 0L)) {
            val report = normalPrioReport(baselineRawDisplacement = baseline,
                baselineTypedDisplacement = baseline, peerRawDisplacement = peer,
                peerTypedDisplacement = peer, storeRawDisplacement = peer,
                storeTypedDisplacement = peer)
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            val relation = report.relations().single()
            assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
            assertTrue(relation.usable(), relation.toString())
            assertEquals(baseline, relation.candidates().single().byteOffset().toBits())
        }
    }

    @Test fun normalPrioRejectsUnencodableTypedLdrDisplacements() {
        for (typed in listOf(1L, 0x4000L)) {
            val report = normalPrioReport(baselineRawDisplacement = 0,
                baselineTypedDisplacement = typed)
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
            val relation = report.relations().single()
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
                relation.toString())
            assertTrue(relation.candidates().isEmpty(), relation.toString())
            assertTrue(!relation.usable(), relation.toString())
            assertTrue(relation.diagnostics().any {
                it.message() == "rt_mutex_setprio:unknown_effect"
            }, relation.toString())
        }
    }

    @Test fun normalPrioRejectsDerivedOrNonX0LoadBase() {
        val report = normalPrioReport(baselineBaseRegister = 1)
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().any {
            it.message() == "rt_mutex_setprio:unknown_base"
        }, relation.toString())
    }

    @Test fun normalPrioRejectsWrongCmpRegisterBeforePublicConstruction() {
        val report = normalPrioReport(comparedBaselineRegister = 7)
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().any {
            it.message() == "rt_mutex_setprio:unknown_effect"
        }, relation.toString())
    }

    @Test fun normalPrioRejectsMultiplePeerTriplesAsAmbiguous() {
        val report = normalPrioReport(extraPeerRead = true)
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().any {
            it.message() == "code_member_relation.normal_prio_ambiguous"
        }, relation.toString())
    }

    @Test fun normalPrioDoesNotMatchAReadUnrelatedToTheWrittenPeer() {
        val report = normalPrioReport(peerRawDisplacement = 0x88,
            peerTypedDisplacement = 0x88)
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.NO_MATCH, relation.status(), relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().isEmpty(), relation.toString())
    }

    @Test fun normalPrioUsesExactBaselineToEffectivePeerStoreWitness() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val w8 = reg(8, Aarch64Decoder.Width.W32)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(displacement: Long) = Aarch64Decoder.Memory(x0, null, displacement,
            Aarch64Decoder.Addressing.OFFSET, false)
        val instructions = linkedMapOf(
            64L to encoded(0xb9408008.toInt(), insn(64, Aarch64Decoder.Mnemonic.LDR, w8,
                memory(0x80))),
            68L to encoded(0xb9408409.toInt(), insn(68, Aarch64Decoder.Mnemonic.LDR, w9,
                memory(0x84))),
            72L to encoded(0x6b08013f, insn(72, Aarch64Decoder.Mnemonic.CMP, w9, w8)),
            76L to encoded(0x54000040, insn(76, Aarch64Decoder.Mnemonic.B_COND,
                Aarch64Decoder.PcTarget(84))),
            80L to encoded(0xb9008408.toInt(), insn(80, Aarch64Decoder.Mnemonic.STR, w8,
                memory(0x84))),
            84L to encoded(0xd65f03c0.toInt(), insn(84, Aarch64Decoder.Mnemonic.RET, x30)))
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val report = try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.NORMAL_PRIO), emptyList(), listOf(window(
                    CodeMemberRelationId.NORMAL_PRIO, "rt_mutex_setprio", 64, 88)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val expected = instructions.getValue(pcBits)
                        assertEquals(expected.word, encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(expected.instruction)
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) }) as ExtractionOutcome.Completed<CodeMemberRelationReport>
            outcome.report()
        } finally { owner.close() }
        assertEquals(1, closes.get())
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeMemberRelationId.NORMAL_PRIO, relation.id())
        assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
        assertTrue(relation.usable())
        val candidate = relation.candidates().single()
        assertEquals("normal_prio", candidate.memberLabel())
        assertEquals(0x80, candidate.byteOffset().toBits())
        assertEquals(listOf(0x80L, 0x84L, 0x84L),
            candidate.observations().map { it.effectiveDisplacement() })
        assertEquals(listOf(CodeAccessObservation.Direction.READ,
            CodeAccessObservation.Direction.READ, CodeAccessObservation.Direction.WRITE),
            candidate.observations().map { it.direction() })
        assertEquals(listOf(CodeMemberRelationRecipes.NORMAL_PRIO_BASELINE_ROLE,
            CodeMemberRelationRecipes.NORMAL_PRIO_PEER_READ_ROLE,
            CodeMemberRelationRecipes.NORMAL_PRIO_PEER_WRITE_ROLE),
            candidate.observations().map { it.accessRole() })
        assertEquals(listOf(Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDR,
            Aarch64Instruction.Mnemonic.CMP, Aarch64Instruction.Mnemonic.B_COND,
            Aarch64Instruction.Mnemonic.STR, Aarch64Instruction.Mnemonic.RET),
            candidate.observations().single { it.direction() ==
                CodeAccessObservation.Direction.WRITE }.instructionChain().map { it.mnemonic() })
    }

    private fun normalPrioReport(
        baselineRawDisplacement: Long = 0x80,
        baselineTypedDisplacement: Long = 0x80,
        peerRawDisplacement: Long = 0x84,
        peerTypedDisplacement: Long = 0x84,
        storeRawDisplacement: Long = 0x84,
        storeTypedDisplacement: Long = 0x84,
        storeValueWidth: Aarch64Decoder.Width = Aarch64Decoder.Width.W32,
        baselineBaseRegister: Int = 0,
        comparedBaselineRegister: Int = 8,
        extraPeerRead: Boolean = false
    ): CodeMemberRelationReport {
        require(baselineRawDisplacement in 0L..0x3ffcL && baselineRawDisplacement % 4L == 0L)
        require(peerRawDisplacement in 0L..0x3ffcL && peerRawDisplacement % 4L == 0L)
        require(storeRawDisplacement in 0L..0x3ffcL && storeRawDisplacement % 4L == 0L)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val baselineBase = reg(baselineBaseRegister, Aarch64Decoder.Width.X64)
        val w8 = reg(8, Aarch64Decoder.Width.W32)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val comparedBaseline = reg(comparedBaselineRegister, Aarch64Decoder.Width.W32)
        val storeValue = reg(8, storeValueWidth)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement,
            Aarch64Decoder.Addressing.OFFSET, false)
        fun ldrWord(displacement: Long, register: Int, base: Int = 0) =
            (0xb9400000L or (displacement / 4L shl 10) or (base.toLong() shl 5) or
                register.toLong()).toInt()
        fun strWord(displacement: Long, register: Int, base: Int = 0) =
            (0xb9000000L or (displacement / 4L shl 10) or (base.toLong() shl 5) or
                register.toLong()).toInt()
        val instructions = linkedMapOf<Long, EncodedInstruction>()
        instructions[64L] = encoded(ldrWord(baselineRawDisplacement, 8, baselineBaseRegister),
                insn(64, Aarch64Decoder.Mnemonic.LDR, w8,
                    memory(baselineBase, baselineTypedDisplacement)))
        instructions[68L] = encoded(ldrWord(peerRawDisplacement, 9),
                insn(68, Aarch64Decoder.Mnemonic.LDR, w9,
                    memory(x0, peerTypedDisplacement)))
        if (extraPeerRead) instructions[72L] = encoded(ldrWord(peerRawDisplacement, 10),
            insn(72, Aarch64Decoder.Mnemonic.LDR,
                reg(10, Aarch64Decoder.Width.W32), memory(x0, peerTypedDisplacement)))
        val comparePc = if (extraPeerRead) 76L else 72L
        val branchPc = comparePc + 4
        val storePc = branchPc + 4
        val returnPc = storePc + 4
        instructions[comparePc] = encoded(0x6b08013f,
            insn(comparePc, Aarch64Decoder.Mnemonic.CMP, w9, comparedBaseline))
        instructions[branchPc] = encoded(0x54000040,
            insn(branchPc, Aarch64Decoder.Mnemonic.B_COND,
                Aarch64Decoder.PcTarget(returnPc)))
        instructions[storePc] = encoded(strWord(storeRawDisplacement, 8),
            insn(storePc, Aarch64Decoder.Mnemonic.STR, storeValue,
                memory(x0, storeTypedDisplacement)))
        instructions[returnPc] = encoded(0xd65f03c0.toInt(),
            insn(returnPc, Aarch64Decoder.Mnemonic.RET, x30))
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        return try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.NORMAL_PRIO), emptyList(), listOf(window(
                    CodeMemberRelationId.NORMAL_PRIO, "rt_mutex_setprio", 64,
                    instructions.keys.max() + 4)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val expected = instructions.getValue(pcBits)
                        assertEquals(expected.word, encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(expected.instruction)
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) }) as ExtractionOutcome.Completed<CodeMemberRelationReport>
            outcome.report()
        } finally {
            owner.close()
            assertEquals(1, closes.get())
        }
    }

    private data class PiWaitersRun(val outcome: ExtractionOutcome<CodeMemberRelationReport>,
        val opens: Int, val closes: Int)

    @Test fun atomicFlagsCompleteFunctionWithNoMrsIsNoMatchThroughCoordinator() {
        val report = atomicEntryReport(AtomicEntryVariant.ZERO_MRS)
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.NO_MATCH, relation.status(), relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertEquals(false, relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().isEmpty(), relation.toString())
    }

    @Test fun atomicFlagsCfgAndSelectedRecordContradictionsStayInsufficientThroughCoordinator() {
        val expected = linkedMapOf(
            AtomicEntryVariant.EXTRA_ORR_INPUT to
                "code_member_relation.atomic_flags_scalar_join_conflict",
            AtomicEntryVariant.EXTRA_STXR_INPUT to
                "code_member_relation.atomic_flags_scalar_join_conflict",
            AtomicEntryVariant.PRE_TERMINAL_JOIN to
                "code_member_relation.atomic_flags_incomplete",
            AtomicEntryVariant.RETRY_BYPASSES_LDXR to
                "code_member_relation.atomic_flags_incomplete",
            AtomicEntryVariant.SELECTED_RAW_TYPED_MISMATCH to
                "code_member_relation.atomic_flags_incomplete",
        )
        for ((variant, diagnostic) in expected) {
            val report = atomicEntryReport(variant)
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), variant.name)
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(), variant.name)
            assertTrue(relation.candidates().isEmpty(), variant.name)
            assertEquals(false, relation.usable(), variant.name)
            assertEquals(listOf(diagnostic), relation.diagnostics().map { it.message() },
                variant.name)
        }
    }

    @Test fun atomicFlagsAbsenceClassificationKeepsMismatchAndUnknownProvenanceInsufficient() {
        assertEquals(CodeAtomicFlagsWitnessReason.NO_CURRENT_READ_COMPLETE,
            atomicWitness(currentReads = 0).reason)
        assertEquals(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN,
            atomicWitness(currentReads = 2).reason)
        assertEquals(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN,
            atomicWitness(currentReads = 0, mismatchedMrs = true).reason)
        assertEquals(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN,
            atomicWitness(currentReads = 0, mismatchedLdr = true).reason)
        assertEquals(CodeAtomicFlagsWitnessReason.INCOMPLETE,
            atomicWitness(currentReads = 0, unknownLdrBase = true).reason)
    }

    @Test fun atomicFlagsDisplacementCfgAndBudgetBoundariesFailClosed() {
        for (displacement in listOf(0L, 8L, 4088L)) {
            val witness = atomicWitness(displacement = displacement)
            assertEquals(CodeAtomicFlagsWitnessReason.WITNESSED, witness.reason,
                "displacement=$displacement")
            assertEquals(displacement, witness.displacement)
            assertEquals(9, witness.selectedRecords.size)
        }
        for (displacement in listOf(1L, 4095L, 4096L)) {
            assertTrue(atomicWitness(displacement = displacement).reason !=
                CodeAtomicFlagsWitnessReason.WITNESSED, "displacement=$displacement")
        }
        assertEquals(CodeAtomicFlagsWitnessReason.INCOMPLETE,
            atomicWitness(endBeforeRet = true).reason)
        assertEquals(CodeAtomicFlagsWitnessReason.INCOMPLETE,
            atomicWitness(stateChangeLimit = 0).reason)
    }

    @Test fun atomicFlagsCompleteFunctionWithoutSemanticWitnessIsNoMatch() {
        val displacement = 88L
        val words = linkedMapOf(
            64L to 0xd5384114.toInt(),
            68L to 0xaa0003f3.toInt(),
            72L to 0xf9402e69.toInt(),
            76L to 0x360000c9.toInt(),
            80L to 0x91016269.toInt(),
            84L to 0xc85f7d2a.toInt(),
            88L to 0xb240014a.toInt(),
            92L to 0xc80b7d2a.toInt(),
            96L to 0x35ffffab.toInt(),
            100L to 0xd65f03c0.toInt(),
        )
        val bytes = ByteArray(160).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
            }
        }
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val w11 = reg(11, Aarch64Decoder.Width.W32)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, offset: Long = 0) = Aarch64Decoder.Memory(
            base, null, offset, Aarch64Decoder.Addressing.OFFSET, false)
        val decoded = linkedMapOf(
            64L to mrs(64, x20),
            68L to insn(68, Aarch64Decoder.Mnemonic.MOV, x19, x0),
            // This complete function loads through the child task, not SP_EL0/current. The
            // remaining test-and-set loop is well-formed but cannot witness atomic_flags.
            72L to insn(72, Aarch64Decoder.Mnemonic.LDR, x9, memory(x19, displacement)),
            76L to insn(76, Aarch64Decoder.Mnemonic.TBZ, w9,
                Aarch64Decoder.Immediate(0), Aarch64Decoder.PcTarget(100)),
            80L to insn(80, Aarch64Decoder.Mnemonic.ADD, x9, x19,
                Aarch64Decoder.Immediate(displacement)),
            84L to insn(84, Aarch64Decoder.Mnemonic.LDXR, x10, memory(x9)),
            88L to insn(88, Aarch64Decoder.Mnemonic.ORR, x10, x10,
                Aarch64Decoder.Immediate(1)),
            92L to insn(92, Aarch64Decoder.Mnemonic.STXR, w11, x10, memory(x9)),
            96L to insn(96, Aarch64Decoder.Mnemonic.CBNZ, w11,
                Aarch64Decoder.PcTarget(84)),
            100L to insn(100, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.ATOMIC_FLAGS), emptyList(),
                listOf(window(CodeMemberRelationId.ATOMIC_FLAGS, "copy_seccomp", 64, 104)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        assertEquals(words.getValue(pcBits), encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            assertEquals(CodeRelationStatus.NO_MATCH, relation.status(), relation.toString())
            assertEquals(false, relation.usable(), relation.toString())
            assertTrue(relation.candidates().isEmpty(), relation.toString())
            assertTrue(relation.diagnostics().isEmpty(), relation.toString())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    @Test fun atomicFlagsCopySeccompTestAndSetWitnessProducesUsableCandidate() {
        val displacement = 88L
        val words = linkedMapOf(
            64L to 0xd5384114.toInt(),
            68L to 0xaa0003f3.toInt(),
            72L to 0xf9402e89.toInt(),
            76L to 0x360000c9.toInt(),
            80L to 0x91016269.toInt(),
            84L to 0xc85f7d2a.toInt(),
            88L to 0xb240014a.toInt(),
            92L to 0xc80b7d2a.toInt(),
            96L to 0x35ffffab.toInt(),
            100L to 0xd65f03c0.toInt(),
        )
        val bytes = ByteArray(160).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
            }
        }
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val w11 = reg(11, Aarch64Decoder.Width.W32)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, offset: Long = 0) = Aarch64Decoder.Memory(
            base, null, offset, Aarch64Decoder.Addressing.OFFSET, false)
        val decoded = linkedMapOf(
            64L to mrs(64, x20),
            68L to insn(68, Aarch64Decoder.Mnemonic.MOV, x19, x0),
            72L to insn(72, Aarch64Decoder.Mnemonic.LDR, x9, memory(x20, displacement)),
            76L to insn(76, Aarch64Decoder.Mnemonic.TBZ, w9,
                Aarch64Decoder.Immediate(0), Aarch64Decoder.PcTarget(100)),
            80L to insn(80, Aarch64Decoder.Mnemonic.ADD, x9, x19,
                Aarch64Decoder.Immediate(displacement)),
            84L to insn(84, Aarch64Decoder.Mnemonic.LDXR, x10, memory(x9)),
            88L to insn(88, Aarch64Decoder.Mnemonic.ORR, x10, x10,
                Aarch64Decoder.Immediate(1)),
            92L to insn(92, Aarch64Decoder.Mnemonic.STXR, w11, x10, memory(x9)),
            96L to insn(96, Aarch64Decoder.Mnemonic.CBNZ, w11,
                Aarch64Decoder.PcTarget(84)),
            100L to insn(100, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.ATOMIC_FLAGS), emptyList(),
                listOf(window(CodeMemberRelationId.ATOMIC_FLAGS, "copy_seccomp", 64, 104)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        assertEquals(words.getValue(pcBits), encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
            assertTrue(relation.usable(), relation.toString())
            val candidate = relation.candidates().single()
            assertEquals(displacement, candidate.byteOffset().toBits())
            val observation = candidate.observations().single()
            assertEquals(CodeAccessObservation.Direction.READ, observation.direction())
            assertEquals(8, observation.accessWidthBytes())
            assertEquals(CodeMemberRelationRecipes.ATOMIC_FLAGS_ACCESS_ROLE,
                observation.accessRole())
            assertEquals(9, observation.instructionChain().size)
            assertEquals(9, observation.encodedWordsLe().size)
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    @Test fun tasksRecipeUsesEntryX0LoadsAndExactCrossStores() {
        val words = intArrayOf(0xf9420008.toInt(), 0xf9420409.toInt(),
            0xf9000509.toInt(), 0xf9000128.toInt(), 0xd65f03c0.toInt())
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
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
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) =
            Aarch64Decoder.Memory(base, null, displacement,
                Aarch64Decoder.Addressing.OFFSET, false)
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.LDR, x8, memory(x0, 0x400)),
            68L to insn(68, Aarch64Decoder.Mnemonic.LDR, x9, memory(x0, 0x408)),
            72L to insn(72, Aarch64Decoder.Mnemonic.STR, x9, memory(x8, 8)),
            76L to insn(76, Aarch64Decoder.Mnemonic.STR, x8, memory(x9, 0)),
            80L to insn(80, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val closes = AtomicInteger()
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    assertEquals(words[((pcBits - 64) / 4).toInt()], encodedWordLe)
                    return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                }
                override fun close(): Aarch64Decoder.CloseResult {
                    closes.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.TASKS), emptyList(),
            listOf(window(CodeMemberRelationId.TASKS, "__unhash_process", 64, 84)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>,
                outcome.toString())
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
            assertTrue(relation.usable(), relation.toString())
            val candidate = relation.candidates().single()
            assertEquals(0x400L, candidate.byteOffset().toBits())
            assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape())
            assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence())
            assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
            assertTrue(candidate.numericProof().taskBaseProven())
            assertTrue(candidate.numericProof().displacementConsistent())
            assertTrue(candidate.numericProof().rangeComplete())
            assertTrue(candidate.numericProof().cfgComplete())
            assertEquals(listOf("tasks.next_read", "tasks.prev_read",
                "tasks.next_prev_write", "tasks.prev_next_write"),
                candidate.numericProof().corroboratingSites())
            val observation = candidate.observations().single()
            assertEquals("ENTRY_X0@40", observation.taskBaseOrigin())
            assertEquals(CodeAccessObservation.Direction.ADDRESS, observation.direction())
            assertEquals(0, observation.accessWidthBytes())
            assertEquals(words.take(4), observation.encodedWordsLe())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.STR,
                Aarch64Instruction.Mnemonic.STR),
                observation.instructionChain().map { it.mnemonic() })
            val chain = observation.instructionChain()
            assertEquals(listOf(0, 0), chain.take(2).map {
                (it.operands()[1] as Aarch64Instruction.Memory).base().number()
            })
            assertEquals(listOf(0xf9400000L, 0xf9400000L, 0xf9000000L, 0xf9000000L),
                observation.encodedWordsLe().map {
                    Integer.toUnsignedLong(it) and 0xffc00000L
                })
            assertEquals(listOf(8L, 0L), chain.takeLast(2).map {
                (it.operands()[1] as Aarch64Instruction.Memory).displacement()
            })
            assertEquals(1, closes.get())
        } finally { owner.close() }
    }

    @Test fun tasksRecipeRejectsWrongTokenAtFirstCrossStore() {
        val corpus = tasksCorpus(
            firstStoreWord = strX64(value = 8, base = 8, displacement = 8),
            firstStoreValue = 8,
            firstStoreBase = 8,
        )
        assertTasksIncomplete(runTasksCorpus(corpus),
            "code_member_relation.tasks_witness_incomplete")
    }

    @Test fun tasksRecipeRejectsWrongSecondCrossStore() {
        val corpus = tasksCorpus(
            secondStoreWord = strX64(value = 8, base = 9, displacement = 8),
            secondStoreDisplacement = 8,
        )
        assertTasksIncomplete(runTasksCorpus(corpus),
            "code_member_relation.tasks_witness_incomplete")
    }

    @Test fun tasksRecipeRejectsRawTypedStoreContradictionBeforePublicConstruction() {
        val corpus = tasksCorpus(secondStoreValue = 9)
        assertTasksIncomplete(runTasksCorpus(corpus),
            "code_member_relation.tasks_raw_typed_incomplete")
    }

    @Test fun tasksRecipeCompletesScanWithoutMatchingDeletionTopology() {
        val corpus = tasksCorpus(
            firstStoreWord = strX64(value = 9, base = 8, displacement = 0),
            firstStoreDisplacement = 0,
            secondStoreWord = strX64(value = 8, base = 9, displacement = 8),
            secondStoreDisplacement = 8,
        )
        val report = runTasksCorpus(corpus)
        assertTasksIncomplete(report, "code_member_relation.tasks_witness_incomplete")
        assertEquals(1, report.relations().size)
    }

    @Test fun tasksRecipeAcceptsScaledUnsignedLoadBoundaryDisplacements() {
        for (displacement in listOf(0L, 8L, 0x7ff0L)) {
            val report = runTasksCorpus(tasksCorpus(displacement = displacement))
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            val relation = report.relations().single()
            assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
            assertTrue(relation.usable(), relation.toString())
            assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
        }
    }

    @Test fun tasksRecipeRejectsUnscaledAndOverflowingPreviousDisplacements() {
        val unscaled = tasksCorpus(displacement = 1,
            firstLoadWord = ldrX64(value = 8, base = 0, displacement = 0),
            secondLoadWord = ldrX64(value = 9, base = 0, displacement = 8))
        assertTasksIncomplete(runTasksCorpus(unscaled),
            "code_member_relation.tasks_raw_typed_incomplete")

        val overflowingPrevious = tasksCorpus(displacement = 0x7ff8,
            secondLoadWord = ldrX64(value = 9, base = 0, displacement = 0))
        assertTasksIncomplete(runTasksCorpus(overflowingPrevious),
            "code_member_relation.tasks_raw_typed_incomplete")
    }

    @Test fun tasksRecipeDoesNotJoinCrossStoresFromMutuallyExclusiveCfgPaths() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        val corpus = linkedMapOf(
            64L to encoded(ldrX64(8, 0, 0x400),
                insn(64, Aarch64Decoder.Mnemonic.LDR, x8, memory(reg(0,
                    Aarch64Decoder.Width.X64), 0x400))),
            68L to encoded(ldrX64(9, 0, 0x408),
                insn(68, Aarch64Decoder.Mnemonic.LDR, x9, memory(reg(0,
                    Aarch64Decoder.Width.X64), 0x408))),
            72L to encoded(0xb400006a.toInt(), insn(72, Aarch64Decoder.Mnemonic.CBZ,
                x10, Aarch64Decoder.PcTarget(84))),
            76L to encoded(strX64(9, 8, 8),
                insn(76, Aarch64Decoder.Mnemonic.STR, x9, memory(x8, 8))),
            80L to encoded(0x14000002, insn(80, Aarch64Decoder.Mnemonic.B,
                Aarch64Decoder.PcTarget(88))),
            84L to encoded(strX64(8, 9, 0),
                insn(84, Aarch64Decoder.Mnemonic.STR, x8, memory(x9, 0))),
            88L to encoded(0xd65f03c0.toInt(),
                insn(88, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        assertTasksIncomplete(runTasksCorpus(corpus, 92),
            "code_member_relation.tasks_cross_store_path_incomplete")
    }

    @Test fun tasksRecipeRejectsCroppedWindowAndNodeBudgetFrontier() {
        val cropped = runTasksCorpus(tasksCorpus(), 80)
        assertTasksIncomplete(cropped, "__unhash_process:successor_out_of_window")
        assertTrue(cropped.relations().single().diagnostics().any {
            it.message().contains("out_of_range") || it.message().contains("frontier")
        }, cropped.toString())

        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val longCorpus = LinkedHashMap(tasksCorpus())
        longCorpus.remove(80L)
        var pc = 80L
        repeat(CodeFixedBudgets.NODE_LIMIT) {
            longCorpus[pc] = encoded(0xaa0a03ea.toInt(),
                insn(pc, Aarch64Decoder.Mnemonic.MOV, x10, x10))
            pc += 4
        }
        assertTasksIncomplete(runTasksCorpus(longCorpus, pc),
            "__unhash_process:node_budget")
    }

    @Test fun tasksRecipeRejectsReverseCrossStoreOrder() {
        val corpus = tasksCorpus(
            firstStoreWord = strX64(value = 8, base = 9, displacement = 0),
            firstStoreValue = 8,
            firstStoreBase = 9,
            firstStoreDisplacement = 0,
            secondStoreWord = strX64(value = 9, base = 8, displacement = 8),
            secondStoreValue = 9,
            secondStoreBase = 8,
            secondStoreDisplacement = 8,
        )
        assertTasksIncomplete(runTasksCorpus(corpus),
            "code_member_relation.tasks_witness_incomplete")
    }

    @Test fun tasksRecipeRejectsDerivedEntryX0Sources() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        val corpus = linkedMapOf(
            64L to encoded(0x91002000.toInt(), insn(64, Aarch64Decoder.Mnemonic.ADD,
                x0, x0, Aarch64Decoder.Immediate(8))),
            68L to encoded(ldrX64(8, 0, 0x3f8),
                insn(68, Aarch64Decoder.Mnemonic.LDR, x8, memory(x0, 0x3f8))),
            72L to encoded(ldrX64(9, 0, 0x400),
                insn(72, Aarch64Decoder.Mnemonic.LDR, x9, memory(x0, 0x400))),
            76L to encoded(strX64(9, 8, 8),
                insn(76, Aarch64Decoder.Mnemonic.STR, x9, memory(x8, 8))),
            80L to encoded(strX64(8, 9, 0),
                insn(80, Aarch64Decoder.Mnemonic.STR, x8, memory(x9, 0))),
            84L to encoded(0xd65f03c0.toInt(),
                insn(84, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        assertTasksIncomplete(runTasksCorpus(corpus, 88),
            "code_member_relation.tasks_cross_store_path_incomplete")
    }

    @Test fun tasksRecipeRejectsOverwrittenSourceToken() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        val corpus = linkedMapOf(
            64L to encoded(ldrX64(8, 0, 0x400),
                insn(64, Aarch64Decoder.Mnemonic.LDR, x8,
                    memory(reg(0, Aarch64Decoder.Width.X64), 0x400))),
            68L to encoded(ldrX64(9, 0, 0x408),
                insn(68, Aarch64Decoder.Mnemonic.LDR, x9,
                    memory(reg(0, Aarch64Decoder.Width.X64), 0x408))),
            72L to encoded(movX64(destination = 8, source = 10),
                insn(72, Aarch64Decoder.Mnemonic.MOV, x8, x10)),
            76L to encoded(strX64(9, 8, 8),
                insn(76, Aarch64Decoder.Mnemonic.STR, x9, memory(x8, 8))),
            80L to encoded(strX64(8, 9, 0),
                insn(80, Aarch64Decoder.Mnemonic.STR, x8, memory(x9, 0))),
            84L to encoded(0xd65f03c0.toInt(),
                insn(84, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        assertTasksIncomplete(runTasksCorpus(corpus, 88),
            "code_member_relation.tasks_witness_incomplete")
    }

    @Test fun tasksRecipeRejectsSourceLoadRawTypedContradiction() {
        val corpus = tasksCorpus(
            firstLoadWord = ldrX64(value = 10, base = 0, displacement = 0x400))
        assertTasksIncomplete(runTasksCorpus(corpus),
            "code_member_relation.tasks_raw_typed_incomplete")
    }

    @Test fun tasksRecipeRejectsMoveRawTypedContradiction() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        val corpus = linkedMapOf(
            64L to encoded(ldrX64(8, 0, 0x400),
                insn(64, Aarch64Decoder.Mnemonic.LDR, x8,
                    memory(reg(0, Aarch64Decoder.Width.X64), 0x400))),
            68L to encoded(ldrX64(9, 0, 0x408),
                insn(68, Aarch64Decoder.Mnemonic.LDR, x9,
                    memory(reg(0, Aarch64Decoder.Width.X64), 0x408))),
            72L to encoded(movX64(destination = 10, source = 9),
                insn(72, Aarch64Decoder.Mnemonic.MOV, x10, x8)),
            76L to encoded(strX64(9, 10, 8),
                insn(76, Aarch64Decoder.Mnemonic.STR, x9, memory(x10, 8))),
            80L to encoded(strX64(10, 9, 0),
                insn(80, Aarch64Decoder.Mnemonic.STR, x10, memory(x9, 0))),
            84L to encoded(0xd65f03c0.toInt(),
                insn(84, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        assertTasksIncomplete(runTasksCorpus(corpus, 88),
            "code_member_relation.tasks_raw_typed_incomplete")
    }

    @Test fun piWaitersUsesEntryX0AddressAtBoundRbEraseCall() {
        val run = runPiWaiters(rawAdd = (0x91000001L or (0x2a0L shl 10)).toInt(),
            typedImmediate = 0x2a0L)
        val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val relation = report.relations().single()
        val candidate = relation.candidates().single()
        val access = candidate.observations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.MATCH, relation.status())
        assertTrue(relation.usable(), relation.toString())
        assertEquals("pi_waiters", candidate.memberLabel())
        assertEquals(0x2a0L, candidate.byteOffset().toBits())
        assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape())
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
        assertEquals(CodeNumericProof.ProofScope.TARGET_CALL_PREFIX,
            candidate.numericProof().scope())
        assertEquals(listOf("rt_mutex_dequeue_pi.entry_x0",
            "rt_mutex_dequeue_pi.add_pi_waiters", "rt_mutex_dequeue_pi.call_rb_erase"),
            candidate.numericProof().corroboratingSites())
        assertEquals(CodeAccessObservation.Direction.ADDRESS, access.direction())
        assertEquals(0, access.accessWidthBytes())
        assertEquals("ENTRY_X0@40", access.taskBaseOrigin())
        assertEquals(listOf(Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.BL),
            access.instructionChain().map { it.mnemonic() })
        assertEquals(listOf("rt_mutex_dequeue_pi", "rb_erase"),
            candidate.symbolEvidence().map { it.symbolName() })
        assertTrue(candidate.symbolEvidence().all { it.source() == SymbolSource.CALLER_ASSERTION })
        assertEquals(1, run.opens)
        assertEquals(1, run.closes)
    }

    @Test fun piWaitersEntryPrefixP0ReachesPublicResultGate() {
        val bytes = ByteArray(256)
        val words = linkedMapOf(
            0x40L to 0xd503245f.toInt(),
            0x44L to 0x91000401.toInt(),
            0x48L to 0x9400000e.toInt(),
        )
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
        }
        val decoded = mapOf(
            0x40L to insn(0x40L, Aarch64Decoder.Mnemonic.BTI),
            0x44L to insn(0x44L, Aarch64Decoder.Mnemonic.ADD,
                reg(1, Aarch64Decoder.Width.X64), reg(0, Aarch64Decoder.Width.X64),
                Aarch64Decoder.Immediate(1)),
            0x48L to insn(0x48L, Aarch64Decoder.Mnemonic.BL,
                Aarch64Decoder.PcTarget(0x80L)),
        )
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PI_WAITERS), listOf(CodeSymbolBinding(
                CodeMemberRelationId.PI_WAITERS, "TARGET", "rb_erase", UInt64.fromBits(0x80),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
            listOf(window(CodeMemberRelationId.PI_WAITERS, "rt_mutex_dequeue_pi", 0x40, 0x4c)),
            "synthetic rt_mutex_dequeue_pi and rb_erase share this prepared Image")
        val outcome = try {
            KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    opens.incrementAndGet()
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int,
                            pcBits: Long): Aarch64Decoder.Step {
                            assertEquals(words.getValue(pcBits), encodedWordLe)
                            return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                        }
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
        } finally { owner.close() }
        val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val relation = report.relations().single()
        val candidate = relation.candidates().single()
        val access = candidate.observations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.MATCH, relation.status())
        assertTrue(relation.usable(), relation.toString())
        assertEquals(1L, candidate.byteOffset().toBits())
        assertEquals(0x40L, candidate.symbolEvidence().single {
            it.role() == CodeRelationSymbolEvidence.Role.CALLER
        }.textRelativePc().toBits())
        assertEquals(0x44L, access.textRelativePc().toBits())
        assertEquals("ENTRY_X0@40", access.taskBaseOrigin())
        assertEquals(0x44L, access.imageOffset().toBits())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
    }

    @Test fun piWaitersRejectsSelectedAddEncodingAndTypedMismatchesBeforeCandidateConstruction() {
        val displacement = 1L
        val validRaw = 0x91000401.toInt()
        val cases = listOf(
            "reserved_bit_23" to Triple(validRaw or (1 shl 23), 0, displacement),
            "shift_bit_22" to Triple(validRaw or (1 shl 22), 0, displacement),
            "raw_rd" to Triple((validRaw and 0xffffffe0.toInt()) or 2, 0, displacement),
            "raw_rn" to Triple((validRaw and 0xfffffc1f.toInt()) or (2 shl 5), 0, displacement),
            "raw_imm12" to Triple(0x91000801.toInt(), 0, displacement),
            "typed_rd" to Triple(validRaw, 2, displacement),
            "typed_rn" to Triple(validRaw, 0, displacement),
            "typed_imm12" to Triple(validRaw, 0, 2L),
        )
        cases.forEach { (name, fixture) ->
            val typedRn = if (name == "typed_rn") 2 else 0
            val run = runPiWaiters(fixture.first, fixture.second, typedRn, fixture.third)
            val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>)
                .report()
            assertPiWaitersInsufficient(report, "code_member_relation.incomplete")
            assertTrue(report.relations().single().diagnostics().single().message().isNotEmpty())
            assertEquals(1, run.opens, name)
            assertEquals(1, run.closes, name)
        }
    }

    @Test fun piWaitersRejectsWrongBindingAndTypedBlTargetWithoutUsableCandidate() {
        val wrongBinding = runPiWaiters(bindingTargetName = "rb_insert")
        val wrongBindingReport = (wrongBinding.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        assertPiWaitersInsufficient(wrongBindingReport, "code_member_relation.incomplete")
        assertTrue(wrongBindingReport.relations().single().diagnostics().single()
            .message().isNotEmpty())
        assertEquals(1, wrongBinding.opens)
        assertEquals(1, wrongBinding.closes)

        val typedTargetMismatch = runPiWaiters(typedTarget = 132L)
        val mismatchReport = (typedTargetMismatch.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        assertPiWaitersInsufficient(mismatchReport, "code_member_relation.incomplete")
        assertTrue(mismatchReport.relations().single().diagnostics().single()
            .message().isNotEmpty())
        assertEquals(1, typedTargetMismatch.opens)
        assertEquals(1, typedTargetMismatch.closes)
    }

    @Test fun piWaitersCoversUnshiftedImmediateBoundariesAndSelectedShiftRejection() {
        listOf(0L, 1L, 4095L).forEach { displacement ->
            val raw = (0x91000001L or (displacement shl 10)).toInt()
            val run = runPiWaiters(rawAdd = raw, typedImmediate = displacement)
            val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>)
                .report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), "$displacement: $report")
            assertEquals(CodeRelationStatus.MATCH, relation.status(), "$displacement: $relation")
            assertTrue(relation.usable(), "$displacement: $relation")
            assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
            assertEquals(1, run.opens, displacement.toString())
            assertEquals(1, run.closes, displacement.toString())
        }
        val maxPlusOne = runPiWaiters(rawAdd = 0x91000001.toInt(), typedImmediate = 4096L)
        assertPiWaitersInsufficient((maxPlusOne.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report(),
            "code_member_relation.incomplete")
        val selectedShift = runPiWaiters(rawAdd = 0x91400401.toInt(), typedImmediate = 1L)
        assertPiWaitersInsufficient((selectedShift.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report(),
            "code_member_relation.incomplete")
    }

    @Test fun piWaitersRejectsDuplicateCallOverwriteCropAndCensusBudget() {
        listOf(runPiWaiters(duplicateCall = true), runPiWaiters(overwriteX1 = true),
            runPiWaiters(cropBeforeCall = true),
            runPiWaiters(censusWords = CodeFixedBudgets.CENSUS_WORD_LIMIT + 1)).forEach { run ->
            assertPiWaitersInsufficient((run.outcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report(),
                "code_member_relation.incomplete")
            assertEquals(1, run.opens)
            assertEquals(1, run.closes)
        }
    }

    @Test fun piWaitersRejectsWrongCallerWindowNameWithoutCandidate() {
        val run = runPiWaiters(callerWindowName = "other_caller")
        val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>)
            .report()
        assertPiWaitersInsufficient(report, "code_member_relation.incomplete")
        assertTrue(report.relations().single().diagnostics().single().message().isNotEmpty())
        assertEquals(1, run.opens)
        assertEquals(1, run.closes)
    }

    private fun assertPiWaitersInsufficient(report: CodeMemberRelationReport, code: String) {
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertEquals(false, relation.usable(), relation.toString())
        assertEquals(code, relation.diagnostics().single().code().value())
    }

    private fun runPiWaiters(rawAdd: Int = 0x91000401.toInt(), typedRd: Int = 1,
        typedRn: Int = 0, typedImmediate: Long = 1L, typedTarget: Long = 128L,
        bindingTargetName: String = "rb_erase", duplicateCall: Boolean = false,
        overwriteX1: Boolean = false, cropBeforeCall: Boolean = false,
        censusWords: Int? = null,
        callerWindowName: String = "rt_mutex_dequeue_pi"): PiWaitersRun {
        val caller = 64L
        val call = if (overwriteX1) 72L else 68L
        val target = 128L
        val rawCall = (0x94000000L or (((target - call) / 4L) and 0x03ffffffL)).toInt()
        val duplicatePc = call + 4L
        val defaultEnd = if (duplicateCall) duplicatePc + 4L else call + 4L
        val windowEnd = when {
            censusWords != null -> caller + censusWords * 4L
            cropBeforeCall -> call
            else -> defaultEnd
        }
        val bytes = ByteArray(maxOf(256, windowEnd.toInt()))
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(caller.toInt(), rawAdd)
            if (overwriteX1) putInt(68, 0xaa0203e1.toInt())
            putInt(call.toInt(), rawCall)
            if (duplicateCall) putInt(duplicatePc.toInt(),
                (0x94000000L or (((target - duplicatePc) / 4L) and 0x03ffffffL)).toInt())
        }
        val decoded = linkedMapOf(
            caller to insn(caller, Aarch64Decoder.Mnemonic.ADD,
                reg(typedRd, Aarch64Decoder.Width.X64),
                reg(typedRn, Aarch64Decoder.Width.X64),
                Aarch64Decoder.Immediate(typedImmediate)))
        if (overwriteX1) decoded[68L] = insn(68L, Aarch64Decoder.Mnemonic.MOV,
            reg(1, Aarch64Decoder.Width.X64), reg(2, Aarch64Decoder.Width.X64))
        decoded[call] = insn(call, Aarch64Decoder.Mnemonic.BL,
            Aarch64Decoder.PcTarget(typedTarget))
        if (duplicateCall) decoded[duplicatePc] = insn(duplicatePc,
            Aarch64Decoder.Mnemonic.BL, Aarch64Decoder.PcTarget(target))
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PI_WAITERS), listOf(CodeSymbolBinding(
                CodeMemberRelationId.PI_WAITERS, "TARGET", bindingTargetName,
                UInt64.fromBits(target), SymbolAddressCoordinate.TEXT_RELATIVE,
                SymbolSource.CALLER_ASSERTION, true)), listOf(window(
                CodeMemberRelationId.PI_WAITERS, callerWindowName, caller, windowEnd)),
            "synthetic rt_mutex_dequeue_pi and rb_erase share this prepared Image")
        val outcome = try {
            KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    opens.incrementAndGet()
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int,
                            pcBits: Long): Aarch64Decoder.Step =
                            Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
        } finally { owner.close() }
        return PiWaitersRun(outcome, opens.get(), closes.get())
    }

    @Test fun commUsesEmbeddedBindingsOneRawCensusAndTargetPrefixWitness() {
        val bytes = embeddedRows(listOf("T_text", "Tbpf_get_current_comm", "Tafter_comm",
            "Tstrscpy_pad", "Tstrncpy", "T_end"),
            longArrayOf(0x1000, 0x1800, 0x1810, 0x1840, 0x1880, 0x2000))
        val words = linkedMapOf(2048L to 0xd5384108.toInt(), 2052L to 0x9120c108.toInt(),
            2056L to 0xaa0803e1.toInt(), 2060L to 0x9400000d.toInt())
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
        }
        val parsedNames = ArrayList<String>()
        val parserState = EmbeddedKallsymsParser.walk(EmbeddedImage(object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(ByteBuffer.wrap(
                bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
        }, bytes.size.toLong(), bytes.size.toLong(), Endianness.LITTLE,
            DetectedFormat.ARM64_IMAGE, emptyList()), SourceKind.ARM64_IMAGE,
            OperationCheckpoint()) { parsedNames += it.name }.state
        assertEquals(SourceState.READY, parserState, parsedNames.toString())
        assertTrue(parsedNames.containsAll(listOf("_text", "bpf_get_current_comm", "strscpy_pad",
            "strncpy")),
            parsedNames.toString())
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val decoded = linkedMapOf(
            2048L to mrs(2048, x8),
            2052L to insn(2052, Aarch64Decoder.Mnemonic.ADD, x8, x8,
                Aarch64Decoder.Immediate(0x830)),
            2056L to insn(2056, Aarch64Decoder.Mnemonic.MOV, x1, x8),
            2060L to insn(2060, Aarch64Decoder.Mnemonic.BL, Aarch64Decoder.PcTarget(2112)))
        val reads = AtomicInteger()
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length ->
                if (offset in 2048L..2063L && length == 4) reads.incrementAndGet()
                ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                    offset.toInt() + length)).asReadOnlyBuffer())
            }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val decodes = AtomicInteger()
        try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.COMM), emptyList(),
                listOf(window(CodeMemberRelationId.COMM, "bpf_get_current_comm", 2048, 2064)),
                "same prepared Image fixture")
            fun factory() = Aarch64Decoder.Factory {
                Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        decodes.incrementAndGet()
                        assertEquals(words.getValue(pcBits), encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                })
            }
            fun relation(request: CodeMemberRelationQuery): CodeMemberRelationResult {
                val completed = KernelScan.analyzeCodeMemberRelationsInternal(image, request,
                    factory()) as ExtractionOutcome.Completed<CodeMemberRelationReport>
                return completed.report().relations().single()
            }
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory())
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
            assertTrue(relation.usable())
            assertEquals(0x830, relation.candidates().single().byteOffset().toBits())
            assertEquals(CodeNumericProof.ProofScope.TARGET_CALL_PREFIX,
                relation.candidates().single().numericProof().scope())
            assertEquals(CodeAccessObservation.Direction.ADDRESS,
                relation.candidates().single().observations().single().direction())
            assertEquals(0, relation.candidates().single().observations().single().accessWidthBytes())
            assertEquals(setOf(CodeRelationSymbolEvidence.Role.CALLER,
                CodeRelationSymbolEvidence.Role.TARGET, CodeRelationSymbolEvidence.Role.TEXT_ANCHOR),
                relation.candidates().single().symbolEvidence().map { it.role() }.toSet())
            assertTrue(relation.candidates().single().symbolEvidence().all {
                it.source() == SymbolSource.EMBEDDED_KALLSYMS })
            assertEquals(CodeSemanticConfidence.HIGH,
                relation.candidates().single().semanticConfidence())
            val embeddedCandidate = relation.candidates().single()
            val assertedEvidence = embeddedCandidate.symbolEvidence().filter {
                it.role() != CodeRelationSymbolEvidence.Role.TEXT_ANCHOR
            }.map { item -> CodeRelationSymbolEvidence(item.role(), item.symbolName(),
                item.textRelativePc(), item.imageOffset(), SymbolSource.CALLER_ASSERTION) }
            val assertedCandidate = CodeMemberRelationCandidate(embeddedCandidate.memberLabel(),
                embeddedCandidate.byteOffset(), embeddedCandidate.accessShape(),
                embeddedCandidate.numericProof(), CodeSemanticConfidence.MEDIUM,
                embeddedCandidate.verification(), embeddedCandidate.observations(), assertedEvidence)
            assertTrue(CodeMemberRelationResult(CodeMemberRelationId.COMM,
                CodeRelationStatus.MATCH, listOf(assertedCandidate), emptyList(), true,
                relation.textImageOffsetEvidence()).usable())
            val access = embeddedCandidate.observations().single()
            val forgedAccess = CodeAccessObservation(access.resourceOrigin(), access.functionName(),
                access.siteRole(), access.textRelativePc(),
                UInt64.fromBits(access.imageOffset().toBits() + 4), access.encodedWordsLe(),
                access.instructionChain(), access.taskBaseOrigin(), access.effectiveDisplacement(),
                access.accessWidthBytes(), access.direction(), access.accessRole())
            val forgedCandidate = CodeMemberRelationCandidate(embeddedCandidate.memberLabel(),
                embeddedCandidate.byteOffset(), embeddedCandidate.accessShape(),
                embeddedCandidate.numericProof(), embeddedCandidate.semanticConfidence(),
                embeddedCandidate.verification(), listOf(forgedAccess),
                embeddedCandidate.symbolEvidence())
            assertThrows(ModelConstructionException::class.java) {
                CodeMemberRelationResult(CodeMemberRelationId.COMM, CodeRelationStatus.MATCH,
                    listOf(forgedCandidate), emptyList(), true,
                    relation.textImageOffsetEvidence())
            }
            assertEquals(4, decodes.get())
            assertEquals(4, reads.get())
            val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            decoded[2056] = insn(2056, Aarch64Decoder.Mnemonic.MOV, x1,
                reg(9, Aarch64Decoder.Width.X64))
            val brokenChain = relation(query)
            assertEquals("code_member_relation.comm_prefix_incomplete",
                brokenChain.diagnostics().single().code().value())
            assertTrue(!brokenChain.diagnostics().single().message().contains("typed_target"))
            decoded[2056] = insn(2056, Aarch64Decoder.Mnemonic.MOV, x1, x8)

            view.putInt(2052, 0x9160c108.toInt())
            words[2052] = 0x9160c108.toInt()
            val shiftedAdd = relation(query)
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, shiftedAdd.status())
            assertTrue(shiftedAdd.candidates().isEmpty())
            assertTrue(!shiftedAdd.usable())

            view.putInt(2052, 0x91a0c108.toInt())
            words[2052] = 0x91a0c108.toInt()
            val otherClassAdd = relation(query)
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, otherClassAdd.status())
            assertTrue(otherClassAdd.candidates().isEmpty())
            assertTrue(!otherClassAdd.usable())
            view.putInt(2052, 0x9120c108.toInt())
            words[2052] = 0x9120c108.toInt()

            view.putInt(2060, 0xd503201f.toInt())
            val missing = relation(query)
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, missing.status())
            assertEquals("code_member_relation.comm_target_call_missing",
                missing.diagnostics().single().message())
            assertTrue(!missing.usable())
            view.putInt(2060, words.getValue(2060))

            view.putInt(2048, 0x94000010.toInt())
            val ambiguous = relation(query)
            assertEquals("code_member_relation.comm_target_call_ambiguous",
                ambiguous.diagnostics().single().message())
            assertTrue(!ambiguous.usable())
            view.putInt(2048, words.getValue(2048))

            val falseEmbedded = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.COMM), listOf(CodeSymbolBinding(
                    CodeMemberRelationId.COMM, "TARGET", "strscpy_pad", UInt64.fromBits(2116),
                    SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.EMBEDDED_KALLSYMS, true)),
                query.functionWindows(), "same prepared Image fixture")
            assertEquals("code_member_relation.comm_false_embedded_source",
                relation(falseEmbedded).diagnostics().single().message())

            words[2052] = 0x9120c101.toInt()
            words[2056] = 0xd503245f.toInt()
            words[2060] = 0x9400001d.toInt()
            words.forEach { (pc, word) -> view.putInt(pc.toInt(), word) }
            decoded[2052] = insn(2052, Aarch64Decoder.Mnemonic.ADD, x1, x8,
                Aarch64Decoder.Immediate(0x830))
            decoded[2056] = insn(2056, Aarch64Decoder.Mnemonic.BTI)
            decoded[2060] = insn(2060, Aarch64Decoder.Mnemonic.BL,
                Aarch64Decoder.PcTarget(2176))
            val directStrncpy = relation(query)
            assertTrue(directStrncpy.usable(), directStrncpy.toString())
            val directCandidate = directStrncpy.candidates().single()
            assertEquals("bpf_get_current_comm.strncpy.x1_address",
                directCandidate.observations().single().accessRole())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.BL),
                directCandidate.observations().single().instructionChain().map { it.mnemonic() })
            assertTrue("bpf_get_current_comm.mov_x1" !in
                directCandidate.numericProof().corroboratingSites())
            assertTrue("bpf_get_current_comm.call_strncpy" in
                directCandidate.numericProof().corroboratingSites())
            val strictStrscpy = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.COMM), listOf(CodeSymbolBinding(
                    CodeMemberRelationId.COMM, "TARGET", "strscpy_pad", UInt64.fromBits(2112),
                    SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
                query.functionWindows(), "same prepared Image fixture")
            assertEquals("code_member_relation.comm_target_call_missing",
                relation(strictStrscpy).diagnostics().single().message())

            words[2060] = 0x9400000d.toInt()
            view.putInt(2060, words.getValue(2060))
            decoded[2060] = insn(2060, Aarch64Decoder.Mnemonic.BL,
                Aarch64Decoder.PcTarget(2112))
            val directStrscpy = relation(strictStrscpy)
            assertTrue(directStrscpy.usable(), directStrscpy.toString())
            assertEquals("bpf_get_current_comm.strscpy_pad.x1_address",
                directStrscpy.candidates().single().observations().single().accessRole())

            words[2052] = 0x9120c108.toInt()
            words[2056] = 0xaa0803e1.toInt()
            words[2060] = 0x9400001d.toInt()
            words.forEach { (pc, word) -> view.putInt(pc.toInt(), word) }
            decoded[2052] = insn(2052, Aarch64Decoder.Mnemonic.ADD, x8, x8,
                Aarch64Decoder.Immediate(0x830))
            decoded[2056] = insn(2056, Aarch64Decoder.Mnemonic.MOV, x1, x8)
            decoded[2060] = insn(2060, Aarch64Decoder.Mnemonic.BL,
                Aarch64Decoder.PcTarget(2176))
            val viaMoveStrncpy = relation(query)
            assertTrue(viaMoveStrncpy.usable(), viaMoveStrncpy.toString())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.MOV,
                Aarch64Instruction.Mnemonic.BL), viaMoveStrncpy.candidates().single()
                .observations().single().instructionChain().map { it.mnemonic() })
            assertEquals("bpf_get_current_comm.strncpy.x1_address",
                viaMoveStrncpy.candidates().single().observations().single().accessRole())

            assertEquals(23, decodes.get(), "binding rejection and strict miss must not decode")
            assertEquals(40, reads.get(),
                "ten completed censuses must each read the four-word window once")
        } finally { owner.close() }
    }

    @Test fun commNeverTreatsPresentInvalidEmbeddedOrExplicitCoordinatesAsAbsent() {
        val validTarget = CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strscpy_pad",
            UInt64.fromBits(2112), SymbolAddressCoordinate.TEXT_RELATIVE,
            SymbolSource.CALLER_ASSERTION, true)
        assertEquals("code_member_relation.comm_embedded_caller_coordinate_invalid",
            commCoordinateDiagnostic(longArrayOf(0x1000, 0x1dac, 0x1dbc, 0x1e00, 0x2000),
                listOf(validTarget), mapping = 1000, callerStart = null))
        assertEquals("code_member_relation.comm_embedded_target_coordinate_invalid",
            commCoordinateDiagnostic(longArrayOf(0x1000, 0x1800, 0x1810, 0x1dac, 0x2000),
                listOf(validTarget), mapping = 1000))
        val invalidExplicit = CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strscpy_pad",
            UInt64.fromBits(5000), SymbolAddressCoordinate.IMAGE_OFFSET,
            SymbolSource.CALLER_ASSERTION, true)
        assertEquals("code_member_relation.comm_target_binding_coordinate_invalid",
            commCoordinateDiagnostic(longArrayOf(0x1000, 0x1800, 0x1810, 0x1840, 0x2000),
                listOf(invalidExplicit)))
    }

    @Test fun explicitCommTargetIgnoresInvalidOtherNameButEmbeddedOnlyStillRejectsIt() {
        val names = listOf("T_text", "Tbpf_get_current_comm", "Tafter_comm",
            "Tstrscpy_pad", "Dstrscpy_pad", "Tstrncpy", "T_end")
        val addresses = longArrayOf(0x1000, 0x1800, 0x1810, 0, 0x1840, 0x1880, 0x2000)
        val explicit = CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strncpy",
            UInt64.fromBits(2176), SymbolAddressCoordinate.TEXT_RELATIVE,
            SymbolSource.CALLER_ASSERTION, true)
        val selected = commEmbeddedTargetFixture(names, addresses, listOf(explicit))
        assertTrue(selected.usable(), selected.toString())
        assertEquals("strncpy", selected.candidates().single().symbolEvidence()
            .first { it.role() == CodeRelationSymbolEvidence.Role.TARGET }.symbolName())

        val embeddedOnly = commEmbeddedTargetFixture(names, addresses, emptyList())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, embeddedOnly.status())
        assertEquals("code_member_relation.comm_strscpy_pad_ambiguous",
            embeddedOnly.diagnostics().single().message())
    }

    @Test fun pidAndTgidShareOnePackedAnalysisAndProjectOwnThenPeerReads() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val shiftedX9 = Aarch64Decoder.Register(9, Aarch64Decoder.Width.X64,
            Aarch64Decoder.Role.GENERAL, Aarch64Decoder.Shift(Aarch64Decoder.ShiftKind.LSL, 32),
            Aarch64Decoder.Extend.none())
        val instructions = linkedMapOf(
            64L to encoded(0xd5384108.toInt(), mrs(64, x8)),
            68L to encoded(0xb40000a8.toInt(), insn(68, Aarch64Decoder.Mnemonic.CBZ, x8,
                Aarch64Decoder.PcTarget(88))),
            72L to encoded(0xb9461d09.toInt(), insn(72, Aarch64Decoder.Mnemonic.LDR, w9,
                Aarch64Decoder.Memory(x8, null, 0x61c, Aarch64Decoder.Addressing.OFFSET, false))),
            76L to encoded(0xb9861908.toInt(), insn(76, Aarch64Decoder.Mnemonic.LDRSW, x8,
                Aarch64Decoder.Memory(x8, null, 0x618, Aarch64Decoder.Addressing.OFFSET, false))),
            80L to encoded(0xaa098100.toInt(), insn(80, Aarch64Decoder.Mnemonic.ORR,
                x0, x8, shiftedX9)),
            84L to encoded(0xd65f03c0.toInt(), insn(84, Aarch64Decoder.Mnemonic.RET, x30)),
            88L to encoded(0x928002a0.toInt(), insn(88, Aarch64Decoder.Mnemonic.MOVN, x0,
                Aarch64Decoder.MoveWideImmediate(21, 0))),
            92L to encoded(0xd65f03c0.toInt(), insn(92, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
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
        val decodes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PID, CodeMemberRelationId.TGID), emptyList(), listOf(
                window(CodeMemberRelationId.PID, "bpf_get_current_pid_tgid", 64, 96),
                window(CodeMemberRelationId.TGID, "bpf_get_current_pid_tgid", 64, 96)), null)
        fun factory(assertRaw: Boolean) = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    decodes.incrementAndGet()
                    val expected = instructions.getValue(pcBits)
                    if (assertRaw) assertEquals(expected.word, encodedWordLe)
                    return Aarch64Decoder.Step.Decoded(expected.instruction)
                }
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory(true))
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(8, decodes.get())
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            val pid = report.relations().single { it.id() == CodeMemberRelationId.PID }
            val tgid = report.relations().single { it.id() == CodeMemberRelationId.TGID }
            assertTrue(pid.usable()); assertTrue(tgid.usable())
            assertEquals(0x618, pid.candidates().single().byteOffset().toBits())
            assertEquals(0x61c, tgid.candidates().single().byteOffset().toBits())
            assertEquals(listOf("task_pid.packed_unshifted_signed",
                "task_tgid.packed_shifted_zero_extended"), pid.candidates().single()
                .observations().map { it.accessRole() })
            assertEquals(listOf("task_tgid.packed_shifted_zero_extended",
                "task_pid.packed_unshifted_signed"), tgid.candidates().single()
                .observations().map { it.accessRole() })
            assertEquals(pid.candidates().single().observations()[0].instructionChain(),
                tgid.candidates().single().observations()[0].instructionChain())
            val valid = pid.candidates().single()
            val first = valid.observations()[0]
            val forged = CodeAccessObservation(first.resourceOrigin(), first.functionName(),
                first.siteRole(), first.textRelativePc(), first.imageOffset(), first.encodedWordsLe(),
                first.instructionChain(), first.taskBaseOrigin(), first.effectiveDisplacement(),
                first.accessWidthBytes(), first.direction(),
                "task_tgid.packed_shifted_zero_extended")
            val forgedCandidate = CodeMemberRelationCandidate(valid.memberLabel(), valid.byteOffset(),
                valid.accessShape(), valid.numericProof(), valid.semanticConfidence(),
                valid.verification(), listOf(forged, valid.observations()[1]))
            assertThrows(ModelConstructionException::class.java) {
                CodeMemberRelationResult(CodeMemberRelationId.PID, CodeRelationStatus.MATCH,
                    listOf(forgedCandidate), emptyList(), true)
            }
            fun assertPublicStructureRejected(chain: List<Aarch64Instruction>, originText: String) {
                val observations = valid.observations().map { access -> CodeAccessObservation(
                    access.resourceOrigin(), access.functionName(), access.siteRole(),
                    access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(), chain,
                    originText, access.effectiveDisplacement(), access.accessWidthBytes(),
                    access.direction(), access.accessRole()) }
                val candidate = CodeMemberRelationCandidate(valid.memberLabel(), valid.byteOffset(),
                    valid.accessShape(), valid.numericProof(), valid.semanticConfidence(),
                    valid.verification(), observations)
                assertThrows(ModelConstructionException::class.java) {
                    CodeMemberRelationResult(CodeMemberRelationId.PID, CodeRelationStatus.MATCH,
                        listOf(candidate), emptyList(), true)
                }
            }
            val badRet = valid.observations()[0].instructionChain().toMutableList().apply {
                this[5] = Aarch64Instruction(this[5].pc(), Aarch64Instruction.Mnemonic.RET,
                    listOf(Aarch64Instruction.Register(29, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL, Aarch64Instruction.Shift.none(),
                        Aarch64Instruction.Extend.none())))
            }
            assertPublicStructureRejected(badRet, first.taskBaseOrigin())
            val badAddress = valid.observations()[0].instructionChain().toMutableList().apply {
                val old = this[2]
                this[2] = Aarch64Instruction(old.pc(), Aarch64Instruction.Mnemonic.LDR,
                    listOf(old.operands()[0], Aarch64Instruction.Memory(
                        Aarch64Instruction.Register(8, Aarch64Instruction.Width.X64,
                            Aarch64Instruction.Role.GENERAL, Aarch64Instruction.Shift.none(),
                            Aarch64Instruction.Extend.none()), java.util.Optional.empty(), 0x61c,
                        Aarch64Instruction.Addressing.PRE_INDEX, true)))
            }
            assertPublicStructureRejected(badAddress, first.taskBaseOrigin())
            assertPublicStructureRejected(first.instructionChain(), "SP_EL0@dead")
            for (pc in listOf(64L, 68L, 72L, 76L, 84L)) {
                val original = instructions.getValue(pc).word
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(pc.toInt(), original xor if (pc == 64L) 0x20 else 1 shl 10)
                val rejected = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                    factory(false)) as ExtractionOutcome.Completed<CodeMemberRelationReport>
                assertEquals(setOf(CodeRelationStatus.INSUFFICIENT_EVIDENCE),
                    rejected.report().relations().map { it.status() }.toSet(),
                    "raw/typed mismatch at $pc")
                assertTrue(rejected.report().relations().none { it.usable() })
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(pc.toInt(), original)
            }
            for (id in listOf(CodeMemberRelationId.PID, CodeMemberRelationId.TGID)) {
                val single = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(id), emptyList(),
                    listOf(window(id, "bpf_get_current_pid_tgid", 64, 96)), null)
                val singleReport = (KernelScan.analyzeCodeMemberRelationsInternal(image, single,
                    factory(true)) as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
                assertEquals(1, singleReport.relations().size)
                assertTrue(singleReport.relations().single().usable())
                assertEquals(2, singleReport.relations().single().candidates().single()
                    .observations().size)
            }
            val pidBinding = CodeSymbolBinding(CodeMemberRelationId.PID, "fixture",
                "bpf_get_current_pid_tgid", UInt64.fromBits(64),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)
            val bound = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.PID, CodeMemberRelationId.TGID), listOf(pidBinding),
                query.functionWindows(), null)
            val boundReport = (KernelScan.analyzeCodeMemberRelationsInternal(image, bound,
                factory(true)) as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals("code_member_relation.symbol_binding_pending", boundReport.relations()
                .single { it.id() == CodeMemberRelationId.PID }.diagnostics().single().code().value())
            assertTrue(boundReport.relations().single { it.id() == CodeMemberRelationId.TGID }.usable())
        } finally { owner.close() }
    }

    @Test fun pidAndTgidAcceptExactMondrianMarkersWithoutTrimmingTheElevenSiteChain() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val shiftedX9 = Aarch64Decoder.Register(9, Aarch64Decoder.Width.X64,
            Aarch64Decoder.Role.GENERAL, Aarch64Decoder.Shift(Aarch64Decoder.ShiftKind.LSL, 32),
            Aarch64Decoder.Extend.none())
        val instructions = linkedMapOf(
            64L to encoded(0xd503245f.toInt(), insn(64, Aarch64Decoder.Mnemonic.BTI)),
            68L to encoded(0xd5384108.toInt(), mrs(68, x8)),
            72L to encoded(0xb40000e8.toInt(), insn(72, Aarch64Decoder.Mnemonic.CBZ, x8,
                Aarch64Decoder.PcTarget(100))),
            76L to encoded(0xd503233f.toInt(), insn(76, Aarch64Decoder.Mnemonic.PACIASP)),
            80L to encoded(0xb945cd09.toInt(), insn(80, Aarch64Decoder.Mnemonic.LDR, w9,
                Aarch64Decoder.Memory(x8, null, 0x5cc, Aarch64Decoder.Addressing.OFFSET, false))),
            84L to encoded(0xb985c908.toInt(), insn(84, Aarch64Decoder.Mnemonic.LDRSW, x8,
                Aarch64Decoder.Memory(x8, null, 0x5c8, Aarch64Decoder.Addressing.OFFSET, false))),
            88L to encoded(0xd50323bf.toInt(), insn(88, Aarch64Decoder.Mnemonic.AUTIASP)),
            92L to encoded(0xaa098100.toInt(), insn(92, Aarch64Decoder.Mnemonic.ORR,
                x0, x8, shiftedX9)),
            96L to encoded(0xd65f03c0.toInt(), insn(96, Aarch64Decoder.Mnemonic.RET, x30)),
            100L to encoded(0x928002a0.toInt(), insn(100, Aarch64Decoder.Mnemonic.MOVN, x0,
                Aarch64Decoder.MoveWideImmediate(21, 0))),
            104L to encoded(0xd65f03c0.toInt(), insn(104, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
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
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PID, CodeMemberRelationId.TGID), emptyList(), listOf(
                window(CodeMemberRelationId.PID, "bpf_get_current_pid_tgid", 64, 108),
                window(CodeMemberRelationId.TGID, "bpf_get_current_pid_tgid", 64, 108)), null)
        fun factory(decoded: Map<Long, EncodedInstruction> = instructions) =
            Aarch64Decoder.Factory {
                Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                        Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits).instruction)
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                })
            }
        fun report(decoded: Map<Long, EncodedInstruction> = instructions) =
            (KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory(decoded)) as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        fun assertUnusable(result: CodeMemberRelationReport) {
            assertEquals(setOf(CodeRelationStatus.INSUFFICIENT_EVIDENCE),
                result.relations().map { it.status() }.toSet())
            assertTrue(result.relations().none { it.usable() })
        }
        try {
            val validReport = report()
            assertEquals(CodeRelationTerminal.COMPLETE, validReport.terminal(),
                validReport.relations().toString())
            val pid = validReport.relations().single { it.id() == CodeMemberRelationId.PID }
            val tgid = validReport.relations().single { it.id() == CodeMemberRelationId.TGID }
            assertTrue(pid.usable()); assertTrue(tgid.usable())
            assertEquals(0x5c8, pid.candidates().single().byteOffset().toBits())
            assertEquals(0x5cc, tgid.candidates().single().byteOffset().toBits())
            val validCandidate = pid.candidates().single()
            val chain = validCandidate.observations().single {
                it.accessRole() == CodeMemberRelationRecipes.PID_ACCESS_ROLE
            }.instructionChain()
            assertEquals(listOf(Aarch64Instruction.Mnemonic.BTI,
                Aarch64Instruction.Mnemonic.MRS, Aarch64Instruction.Mnemonic.CBZ,
                Aarch64Instruction.Mnemonic.PACIASP, Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.LDRSW, Aarch64Instruction.Mnemonic.AUTIASP,
                Aarch64Instruction.Mnemonic.ORR, Aarch64Instruction.Mnemonic.RET,
                Aarch64Instruction.Mnemonic.MOVN, Aarch64Instruction.Mnemonic.RET),
                chain.map { it.mnemonic() })
            assertEquals(chain, tgid.candidates().single().observations().first().instructionChain())

            for (pc in listOf(64L, 76L, 88L)) {
                val original = instructions.getValue(pc).word
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(pc.toInt(), original xor 1)
                assertUnusable(report())
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(pc.toInt(), original)
            }
            val wrongGuard = LinkedHashMap(instructions).apply {
                this[72L] = encoded(0xb40000e8.toInt(), insn(72,
                    Aarch64Decoder.Mnemonic.CBZ, x8, Aarch64Decoder.PcTarget(96)))
            }
            assertUnusable(report(wrongGuard))

            fun forgedResult(words: List<Int>, forgedChain: List<Aarch64Instruction>) {
                val observations = validCandidate.observations().map { access ->
                    CodeAccessObservation(access.resourceOrigin(), access.functionName(),
                        access.siteRole(), access.textRelativePc(), access.imageOffset(), words,
                        forgedChain, access.taskBaseOrigin(), access.effectiveDisplacement(),
                        access.accessWidthBytes(), access.direction(), access.accessRole())
                }
                val forged = CodeMemberRelationCandidate(validCandidate.memberLabel(),
                    validCandidate.byteOffset(), validCandidate.accessShape(),
                    validCandidate.numericProof(), validCandidate.semanticConfidence(),
                    validCandidate.verification(), observations)
                val failure = assertThrows(ModelConstructionException::class.java) {
                    CodeMemberRelationResult(CodeMemberRelationId.PID, CodeRelationStatus.MATCH,
                        listOf(forged), emptyList(), true,
                        pid.textImageOffsetEvidence())
                }
                assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason())
                assertEquals("usablePackedTaskIdRelationProof", failure.fieldName())
            }
            val words = validCandidate.observations().first().encodedWordsLe()
            forgedResult(words.toMutableList().apply { this[0] = this[0] xor 1 }, chain)
            forgedResult(words, chain.toMutableList().apply {
                this[3] = Aarch64Instruction(this[3].pc(),
                    Aarch64Instruction.Mnemonic.PACIASP, listOf(chain[7].operands()[0]))
            })
            forgedResult(words.subList(1, words.size), chain.subList(1, chain.size))
        } finally { owner.close() }
    }

    @Test fun conflictingPidAndTgidWindowsUseStableFamilyDiagnosticWithoutDecoding() {
        val bytes = ByteArray(256).also { raw -> ByteBuffer.wrap(raw)
            .order(ByteOrder.LITTLE_ENDIAN).putLong(16, raw.size.toLong()) }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val decodes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PID, CodeMemberRelationId.TGID), emptyList(), listOf(
                window(CodeMemberRelationId.PID, "bpf_get_current_pid_tgid", 64, 96),
                window(CodeMemberRelationId.TGID, "bpf_get_current_pid_tgid", 96, 128)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        decodes.incrementAndGet(); return Aarch64Decoder.Step.Undecoded()
                    }
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                }) })
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(0, decodes.get())
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(setOf("code_member_relation.paired_window_conflict"),
                report.relations().flatMap { it.diagnostics() }.map { it.code().value() }.toSet())
        } finally { owner.close() }
    }

    @Test fun automaticPrioWindowRequiresAFollowingFunctionBoundary() {
        val indexClass = Class.forName(
            "io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeMemberRelationCoordinator\$SymbolIndex")
        val constructor = indexClass.declaredConstructors.single { it.parameterCount == 3 }.apply {
            isAccessible = true
        }
        val location = EvidenceLocation.Derived("automatic-window-fixture")
        val text = SymbolEntry("_text", 0, 'T', location)
        val taskPrio = SymbolEntry("task_prio", 64, 'T', location)
        val method = CodeMemberRelationCoordinator::class.java.getDeclaredMethod(
            "defaultRoleWindows", CodeMemberRecipe::class.java, indexClass,
            java.lang.Long.TYPE, java.lang.Long.TYPE).apply { isAccessible = true }
        fun windows(functionAddresses: LongArray): List<*> {
            val index = constructor.newInstance(0L, listOf(text, taskPrio), functionAddresses)
            return method.invoke(CodeMemberRelationCoordinator,
                CodeMemberRelationRecipes.forId(CodeMemberRelationId.PRIO)!!,
                index, 256L, 0L) as List<*>
        }
        assertTrue(windows(longArrayOf(0, 64)).isEmpty())
        assertEquals(1, windows(longArrayOf(0, 64, 80)).size)
    }

    @Test fun prioRecipeUsesEntryX0W32LoadSubtractAndUniqueReturn() {
        val words = intArrayOf(0xb9408408.toInt(), 0x51019100, 0xd65f03c0.toInt(),
            0xd503201f.toInt())
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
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
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val w0 = reg(0, Aarch64Decoder.Width.W32)
        val w8 = reg(8, Aarch64Decoder.Width.W32)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mutableMapOf(
            words[0] to insn(64, Aarch64Decoder.Mnemonic.LDR, w8,
                Aarch64Decoder.Memory(x0, null, 0x84, Aarch64Decoder.Addressing.OFFSET, false)),
            words[1] to insn(68, Aarch64Decoder.Mnemonic.SUB, w0, w8,
                Aarch64Decoder.Immediate(100)),
            words[2] to insn(72, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PRIO), listOf(CodeSymbolBinding(
                CodeMemberRelationId.CRED, "unrelated", "commit_creds", UInt64.fromBits(0),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
            listOf(window(CodeMemberRelationId.PRIO, "task_prio", 64, 80)), null)
        try {
            fun analyze() = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            val outcome = analyze()
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            val candidate = relation.candidates().single()
            assertEquals(0x84L, candidate.byteOffset().toBits())
            assertEquals(listOf(words[0], words[1], words[2]),
                candidate.observations().single().encodedWordsLe())
            assertEquals("ENTRY_X0@40", candidate.observations().single().taskBaseOrigin())

            val shiftedSubtract = 0x51419100
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(68, shiftedSubtract)
            decoded[shiftedSubtract] = decoded.getValue(words[1])
            val shiftedOutcome = analyze()
            assertTrue(shiftedOutcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val shiftedReport = (shiftedOutcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationTerminal.PARTIAL, shiftedReport.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                shiftedReport.relations().single().status())
            assertTrue(shiftedReport.relations().single().candidates().isEmpty())
            assertTrue(!shiftedReport.relations().single().usable())
        } finally { owner.close() }
    }

    @Test fun seccompRecipeUsesPrctlModeLoadReturnedFromSpEl0TaskBase() {
        val words = intArrayOf(0xd5384108.toInt(), 0xb9486100.toInt(),
            0xd65f03c0.toInt())
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(80 + index * 4, word) }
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
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val w0 = reg(0, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            words[0] to mrs(64, x8),
            words[1] to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
                Aarch64Decoder.Memory(x8, null, 0x860, Aarch64Decoder.Addressing.OFFSET, false)),
            words[2] to insn(72, Aarch64Decoder.Mnemonic.RET, x30),
        )
        var closes = 0
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                override fun close(): Aarch64Decoder.CloseResult {
                    closes++
                    return Aarch64Decoder.CloseResult.Closed()
                }
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(16),
            EnumSet.of(CodeMemberRelationId.SECCOMP), emptyList(),
            listOf(window(CodeMemberRelationId.SECCOMP, "prctl_get_seccomp", 64, 76)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            val relation = report.relations().single()
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            assertEquals(UInt64.fromBits(16), report.textImageOffset())
            assertEquals(Optional.of(UInt64.fromBits(16)), relation.textImageOffsetEvidence())
            val candidate = relation.candidates().single()
            assertEquals("seccomp", candidate.memberLabel())
            assertEquals(0x860L, candidate.byteOffset().toBits())
            assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape())
            assertEquals(listOf("prctl_get_seccomp.mode_zero_offset_return"),
                candidate.numericProof().corroboratingSites())
            val observation = candidate.observations().single()
            assertEquals(UInt64.fromBits(84), observation.imageOffset())
            assertEquals(report.resourceOrigin(), observation.resourceOrigin())
            assertEquals("prctl_get_seccomp.mode_at_seccomp_base", observation.accessRole())
            assertEquals("SP_EL0@40", observation.taskBaseOrigin())
            assertEquals(words.toList(), observation.encodedWordsLe())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.RET),
                observation.instructionChain().map { it.mnemonic() })
        } finally { owner.close() }
        assertEquals(1, closes)
    }

    @Test fun seccompRejectsOverwrittenReturnWrongBaseDuplicateReturnAndIncompleteCfg() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w0 = reg(0, Aarch64Decoder.Width.W32)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val mrs = 0xd5384108.toInt() to mrs(64, x8)
        val load = 0xb9486100.toInt() to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
            Aarch64Decoder.Memory(x8, null, 0x860, Aarch64Decoder.Addressing.OFFSET, false))
        val ret = 0xd65f03c0.toInt() to insn(72, Aarch64Decoder.Mnemonic.RET, x30)

        fun assertInsufficient(fixture: SeccompFixture, expectedDiagnostic: String) {
            try {
                val completed = fixture.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>
                val report = completed.report()
                val relation = report.relations().single()
                assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
                assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
                assertTrue(relation.candidates().isEmpty())
                assertTrue(!relation.usable())
                assertTrue(relation.diagnostics().any { it.message() == expectedDiagnostic },
                    relation.diagnostics().toString())
            } finally {
                fixture.owner.close()
            }
            assertEquals(1, fixture.decoderCloses.get())
        }

        assertInsufficient(seccompFixture(listOf(mrs, load,
            0x2a0103e0 to insn(72, Aarch64Decoder.Mnemonic.MOV, w0, w1),
            0xd65f03c0.toInt() to insn(76, Aarch64Decoder.Mnemonic.RET, x30))),
            "code_member_relation.seccomp_value_flow_incomplete")
        assertInsufficient(seccompFixture(listOf(mrs,
            0xb9486120.toInt() to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
                Aarch64Decoder.Memory(x9, null, 0x860,
                    Aarch64Decoder.Addressing.OFFSET, false)), ret)),
            "code_member_relation.seccomp_value_flow_incomplete")
        assertInsufficient(seccompFixture(listOf(mrs, load,
            0x34000041 to insn(72, Aarch64Decoder.Mnemonic.CBZ, w1,
                Aarch64Decoder.PcTarget(80)),
            0xd65f03c0.toInt() to insn(76, Aarch64Decoder.Mnemonic.RET, x30),
            0xd65f03c0.toInt() to insn(80, Aarch64Decoder.Mnemonic.RET, x30))),
            "code_member_relation.seccomp_unique_return_required")
        assertInsufficient(seccompFixture(listOf(mrs, load), windowEnd = 72),
            "code_member_relation.seccomp_unique_return_required")
        assertInsufficient(seccompFixture(listOf(mrs, load,
            0xd503201f.toInt() to null,
            0xd65f03c0.toInt() to insn(76, Aarch64Decoder.Mnemonic.RET, x30))),
            "code_member_relation.seccomp_unique_return_required")
    }

    @Test fun seccompRawTypedLoadContradictionKeepsCurrentCallLevelReadFailure() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val w0 = reg(0, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val fixture = seccompFixture(listOf(
            0xd5384108.toInt() to mrs(64, x8),
            0xb9486100.toInt() to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
                Aarch64Decoder.Memory(x8, null, 0x864,
                    Aarch64Decoder.Addressing.OFFSET, false)),
            0xd65f03c0.toInt() to insn(72, Aarch64Decoder.Mnemonic.RET, x30)))
        try {
            assertTrue(fixture.outcome is ExtractionOutcome.Failed<*>, fixture.outcome.toString())
            val failed = fixture.outcome as ExtractionOutcome.Failed<*>
            assertEquals(FailureStage.RESOURCE, failed.stage())
            assertEquals("code_member_relation.read_failed", failed.failure().detailCode().value())
        } finally {
            fixture.owner.close()
        }
        assertEquals(1, fixture.decoderCloses.get())
    }

    @Test fun seccompW32UnsignedLoadDisplacementBoundariesAreExact() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val w0 = reg(0, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        for (displacement in listOf(0L, 4L, 0x3ffcL)) {
            val rawLoad = (0xb9400000L or ((displacement / 4) shl 10) or (8L shl 5)).toInt()
            val fixture = seccompFixture(listOf(
                0xd5384108.toInt() to mrs(64, x8),
                rawLoad to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
                    Aarch64Decoder.Memory(x8, null, displacement,
                        Aarch64Decoder.Addressing.OFFSET, false)),
                0xd65f03c0.toInt() to insn(72, Aarch64Decoder.Mnemonic.RET, x30)))
            try {
                val report = (fixture.outcome as
                    ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
                val relation = report.relations().single()
                assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
                assertEquals(CodeRelationStatus.MATCH, relation.status())
                assertTrue(relation.usable())
                assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
                assertTrue(relation.diagnostics().isEmpty())
            } finally {
                fixture.owner.close()
            }
            assertEquals(1, fixture.decoderCloses.get())
        }
        for (displacement in listOf(1L, 0x4000L)) {
            val fixture = seccompFixture(listOf(
                0xd5384108.toInt() to mrs(64, x8),
                0xb9400100.toInt() to insn(68, Aarch64Decoder.Mnemonic.LDR, w0,
                    Aarch64Decoder.Memory(x8, null, displacement,
                        Aarch64Decoder.Addressing.OFFSET, false)),
                0xd65f03c0.toInt() to insn(72, Aarch64Decoder.Mnemonic.RET, x30)))
            try {
                assertTrue(fixture.outcome is ExtractionOutcome.Failed<*>)
                val failed = fixture.outcome as ExtractionOutcome.Failed<*>
                assertEquals(FailureStage.RESOURCE, failed.stage())
                assertEquals("code_member_relation.read_failed",
                    failed.failure().detailCode().value())
            } finally {
                fixture.owner.close()
            }
            assertEquals(1, fixture.decoderCloses.get())
        }
    }


    @Test fun credRecipeRequiresSpEl0AndFullTypedOperationFlow() {
        val words = intArrayOf(
            0xd5384114.toInt(), 0xf943c288.toInt(), 0x911e0288.toInt(), 0xc89ffd15.toInt(),
            0xd65f03c0.toInt(), 0xd5384108.toInt(), 0xf943c114.toInt(), 0xd65f03c0.toInt(),
        )
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val mem780 = { base: Aarch64Decoder.Register -> Aarch64Decoder.Memory(base, null, 0x780,
            Aarch64Decoder.Addressing.OFFSET, false) }
        val decoded = mapOf(
            words[0] to mrs(64, x20),
            words[1] to insn(68, Aarch64Decoder.Mnemonic.LDR, x8, mem780(x20)),
            words[2] to insn(72, Aarch64Decoder.Mnemonic.ADD, x8, x20, Aarch64Decoder.Immediate(0x780)),
            words[3] to insn(76, Aarch64Decoder.Mnemonic.STLR, x21, mem(x8)),
            words[4] to insn(80, Aarch64Decoder.Mnemonic.RET, x30),
            words[5] to mrs(84, x8),
            words[6] to insn(88, Aarch64Decoder.Mnemonic.LDR, x20, mem780(x8)),
        )
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    (if (encodedWordLe == words[4])
                        insn(pcBits, Aarch64Decoder.Mnemonic.RET, x30)
                    else decoded[encodedWordLe])?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 84),
                window(CodeMemberRelationId.CRED, "prepare_creds", 84, 96)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            val candidate = relation.candidates().single()
            assertEquals(0x780L, candidate.byteOffset().toBits())
            assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence())
            assertTrue(candidate.numericProof().taskBaseProven())
            assertTrue(candidate.numericProof().displacementConsistent())
            assertTrue(candidate.numericProof().rangeComplete())
            assertTrue(candidate.numericProof().cfgComplete())
            assertEquals(setOf("commit_creds", "prepare_creds"), candidate.observations()
                .map { it.functionName() }.toSet())
            assertEquals(listOf(words[0], words[1]), candidate.observations()
                .single { it.functionName() == "commit_creds" &&
                    it.direction() == CodeAccessObservation.Direction.READ }.encodedWordsLe())
            assertEquals(listOf(words[0], words[2], words[3]), candidate.observations()
                .single { it.direction() == CodeAccessObservation.Direction.WRITE }.encodedWordsLe())
        } finally { owner.close() }
    }

    @Test fun coordinatorRetainsProvisionalCredCandidateAfterAuthoredMayReturnFrontier() {
        val corpus = comparisonCorpus(listOf(0x780L), listOf(0x780L))
        val callPc = corpus.commitEnd - 4
        val instructions = LinkedHashMap(corpus.instructions)
        instructions[callPc] = encoded(0x9400001e.toInt(), insn(callPc,
            Aarch64Decoder.Mnemonic.BL, Aarch64Decoder.PcTarget(200)))

        val report = runCredCorpus(instructions, corpus.commitEnd,
            corpus.prepareStart, corpus.prepareEnd)
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertEquals(false, relation.usable())
        val candidate = relation.candidates().single()
        assertEquals(0x780L, candidate.byteOffset().toBits())
        assertEquals(CodeSemanticConfidence.LOW, candidate.semanticConfidence())
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
        assertEquals(false, candidate.numericProof().taskBaseProven())
        assertEquals(true, candidate.numericProof().displacementConsistent())
        assertEquals(false, candidate.numericProof().rangeComplete())
        assertEquals(false, candidate.numericProof().cfgComplete())
        assertEquals(listOf(68L, 76L, 88L),
            candidate.observations().map { it.imageOffset().toBits() })
        assertEquals(listOf(
            listOf(0xd5384114.toInt(), 0xf943c288.toInt()),
            listOf(0xd5384114.toInt(), 0x911e0289.toInt(), 0xc89ffd35.toInt()),
            listOf(0xd5384114.toInt(), 0xf943c288.toInt()),
        ), candidate.observations().map { it.encodedWordsLe() })
        assertEquals(listOf(Aarch64Instruction.Mnemonic.LDR,
            Aarch64Instruction.Mnemonic.STLR, Aarch64Instruction.Mnemonic.LDR),
            candidate.observations().map { it.instructionChain().last().mnemonic() })
        assertTrue(relation.diagnostics().any { diagnostic ->
            diagnostic.message() == "commit_creds:may_return" &&
                diagnostic.textRelativePc().toBits() == callPc &&
                diagnostic.encodedWordLe() == 0x9400001e.toInt()
        })
    }

    @Test fun fullyOverlappingRolesCannotReuseOneLoadAsIndependentEvidence() {
        val corpus = overlappingCredCorpus(secondLoad = false)
        val report = runCredCorpus(corpus, 84, 64, 84)
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertEquals(false, relation.usable())
        assertTrue(relation.candidates().isEmpty())
        assertEquals("code_member_relation.physical_evidence_not_independent",
            relation.diagnostics().single().code().value())
    }

    @Test fun overlappingRolesCanUseThreeDistinctPhysicalSites() {
        val corpus = overlappingCredCorpus(secondLoad = true)
        val report = runCredCorpus(corpus, 88, 64, 88)
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
        assertEquals(CodeRelationStatus.MATCH, relation.status())
        assertTrue(relation.usable())
        val candidate = relation.candidates().single()
        assertEquals(0x780L, candidate.byteOffset().toBits())
        assertEquals(listOf(68L, 76L, 80L),
            candidate.observations().map { it.textRelativePc().toBits() })
        assertEquals(3, candidate.observations().map { it.imageOffset().toBits() }.toSet().size)
        assertEquals(listOf("commit_creds", "commit_creds", "prepare_creds"),
            candidate.observations().map { it.functionName() })
        assertTrue(candidate.observations().all { it.encodedWordsLe().isNotEmpty() })
        assertTrue(candidate.numericProof().taskBaseProven())
        assertTrue(candidate.numericProof().displacementConsistent())
        assertTrue(candidate.numericProof().rangeComplete())
        assertTrue(candidate.numericProof().cfgComplete())
        assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence())
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
    }

    @Test fun recipeRejectsConflictingIdentityForOnePhysicalKey() {
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun observation(pc: Long, imageOffset: Long, word: Int): Pair<CodeFixedObservation, Map<Long, CodeFixedNode>> {
            val record = CodeDecoderProjection.project(word, pc, imageOffset,
                Aarch64Decoder.Step.Decoded(insn(pc, Aarch64Decoder.Mnemonic.RET, x30)))
            val node = CodeFixedNode(record, emptyList())
            return CodeFixedObservation(node, 0x780, 8, MemoryDirection.READ, pc,
                emptyList()) to mapOf(pc to node)
        }
        val (first, firstNodes) = observation(64, 68, 0xd65f03c0.toInt())
        val (conflicting, conflictingNodes) = observation(68, 68, 0xd65f03c0.toInt())
        val origin = ResourceOrigin(TestFixtures.source(ByteArray(1)), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
            emptyList(), emptyList())
        val result = CodeMemberRelationRecipes.evaluate(
            CodeMemberRelationRecipes.forId(CodeMemberRelationId.CRED)!!,
            listOf(CodeRoleEvidence("commit_creds", listOf(first), firstNodes, true, emptyList()),
                CodeRoleEvidence("prepare_creds", listOf(conflicting), conflictingNodes,
                    true, emptyList())), origin, UInt64.fromBits(0))
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertEquals(false, result.usable())
        assertTrue(result.candidates().isEmpty())
        assertEquals("code_member_relation.physical_site_conflict",
            result.diagnostics().single().code().value())
    }

    @Test fun recipeRejectsProducerPcRawAndTypedConflictsForOnePhysicalKey() {
        val accessA = syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
            64, 64, 0x780, MemoryDirection.READ).second
        val accessB = syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
            80, 80, 0x780, MemoryDirection.READ).second
        val producer = syntheticRecord(68, 72, Aarch64Instruction.Mnemonic.MRS, 1)
        val conflicts = listOf(
            syntheticRecord(72, 72, Aarch64Instruction.Mnemonic.MRS, 1),
            syntheticRecord(68, 72, Aarch64Instruction.Mnemonic.MRS, 2),
            syntheticRecord(68, 72, Aarch64Instruction.Mnemonic.RET, 1),
        )
        for (conflicting in conflicts) {
            val result = evaluateSynthetic(listOf(
                CodeRoleEvidence("commit_creds", listOf(accessA), mapOf(
                    64L to accessA.node, 68L to CodeFixedNode(producer, emptyList())), true, emptyList()),
                CodeRoleEvidence("prepare_creds", listOf(accessB), mapOf(
                    80L to accessB.node, conflicting.textRelativePc().toBits() to
                        CodeFixedNode(conflicting, emptyList())), true, emptyList()),
            ))
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
            assertEquals("code_member_relation.physical_site_conflict",
                result.diagnostics().single().code().value())
        }
    }

    @Test fun duplicateOnlyOffsetDoesNotHideIndependentOffset() {
        val result = evaluateSynthetic(syntheticEvidence(listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                68, 68, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                72, 72, 0x788, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                76, 76, 0x788, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                80, 80, 0x788, MemoryDirection.READ),
        )))
        assertEquals(CodeRelationStatus.MATCH, result.status())
        assertEquals(listOf(0x788L), result.candidates().map { it.byteOffset().toBits() })
        assertEquals(3, result.candidates().single().observations().size)
    }

    @Test fun fourKeysPerCategoryUseBoundedDeterministicIndependentFrontier() {
        val observations = ArrayList<Pair<String, CodeFixedObservation>>()
        val shared = listOf(64L, 68L, 72L)
        (shared + 76L).forEach { key -> observations +=
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                key, key, 0x780, MemoryDirection.READ) }
        listOf(80L, 84L, 88L, 92L).forEach { key -> observations +=
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                key, key, 0x780, MemoryDirection.WRITE) }
        (shared + 96L).forEach { key -> observations +=
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                key, key, 0x780, MemoryDirection.READ) }
        val result = evaluateSynthetic(syntheticEvidence(observations))
        assertEquals(CodeRelationStatus.MATCH, result.status())
        val candidate = result.candidates().single()
        assertEquals(listOf(64L, 80L, 68L),
            candidate.observations().map { it.imageOffset().toBits() })
        assertEquals(listOf(Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.STLR,
            Aarch64Instruction.Mnemonic.LDR), candidate.observations().map {
            it.instructionChain().last().mnemonic()
        })
    }

    @Test fun incompleteCredKeepsOneLowCandidateFromExactlyThreePhysicalSites() {
        val observations = listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                76, 176, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                80, 180, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                84, 184, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                88, 188, 0x780, MemoryDirection.READ),
        )
        val result = evaluateSynthetic(incompleteSyntheticEvidence(observations,
            listOf(CodeFixedFrontier(CodeFixedFrontierReason.MAY_RETURN, 92, null))))
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertEquals(false, result.usable())
        assertEquals(listOf(0x780L), result.candidates().map { it.byteOffset().toBits() })
        val candidate = result.candidates().single()
        assertEquals(CodeSemanticConfidence.LOW, candidate.semanticConfidence())
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
        assertEquals(false, candidate.numericProof().taskBaseProven())
        assertEquals(true, candidate.numericProof().displacementConsistent())
        assertEquals(false, candidate.numericProof().rangeComplete())
        assertEquals(false, candidate.numericProof().cfgComplete())
        assertEquals(listOf("commit_creds.load", "commit_creds.release_publish",
            "prepare_creds.load"), candidate.numericProof().corroboratingSites())
        assertEquals(listOf(176L, 184L, 188L),
            candidate.observations().map { it.imageOffset().toBits() })
        assertEquals(3, candidate.observations().map { it.imageOffset().toBits() }.toSet().size)
        assertEquals(listOf("commit_creds:may_return"), result.diagnostics().map { it.message() })
    }

    @Test fun incompleteCredKeepsMultipleCandidatesInDisplacementOrder() {
        val observations = listOf(0x788L, 0x780L).flatMapIndexed { index, displacement ->
            val base = 64L + index * 16L
            listOf(
                syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                    base, base, displacement, MemoryDirection.READ),
                syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                    base + 4, base + 4, displacement, MemoryDirection.WRITE),
                syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                    base + 8, base + 8, displacement, MemoryDirection.READ),
            )
        }
        val result = evaluateSynthetic(incompleteSyntheticEvidence(observations,
            listOf(CodeFixedFrontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, 100, 1))))
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertEquals(false, result.usable())
        assertEquals(listOf(0x780L, 0x788L),
            result.candidates().map { it.byteOffset().toBits() })
        assertTrue(result.candidates().all { candidate ->
            candidate.semanticConfidence() == CodeSemanticConfidence.LOW &&
                !candidate.numericProof().taskBaseProven() &&
                candidate.numericProof().displacementConsistent() &&
                !candidate.numericProof().rangeComplete() && !candidate.numericProof().cfgComplete() &&
                candidate.observations().size == 3 &&
                candidate.observations().map { it.imageOffset().toBits() }.toSet().size == 3
        })
    }

    @Test fun incompleteCredEmptyCandidateReasonsStayInsufficientAndShowFrontier() {
        val frontier = listOf(CodeFixedFrontier(CodeFixedFrontierReason.MAY_RETURN, 100, null))
        val missing = incompleteSyntheticEvidence(listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                68, 68, 0x780, MemoryDirection.READ)), frontier)
        val noIntersection = incompleteSyntheticEvidence(listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                68, 68, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                72, 72, 0x788, MemoryDirection.READ)), frontier)
        val repeated = incompleteSyntheticEvidence(listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                68, 68, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ)), frontier)
        val cases = listOf(
            missing to "code_member_relation.required_site_missing",
            noIntersection to "code_member_relation.no_common_displacement",
            repeated to "code_member_relation.physical_evidence_not_independent",
        )
        for ((evidence, reason) in cases) {
            val result = evaluateSynthetic(evidence)
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
            assertEquals(false, result.usable())
            assertTrue(result.candidates().isEmpty())
            assertEquals(reason, result.diagnostics().first().message())
            assertEquals("commit_creds:may_return", result.diagnostics()[1].message())
        }
    }

    @Test fun incompletePhysicalConflictWinsOverCandidatesAndFrontiers() {
        val observations = listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                68, 68, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                72, 72, 0x780, MemoryDirection.READ),
        )
        val evidence = incompleteSyntheticEvidence(observations,
            listOf(CodeFixedFrontier(CodeFixedFrontierReason.MAY_RETURN, 76, null))).toMutableList()
        val conflicting = syntheticRecord(80, 64, Aarch64Instruction.Mnemonic.LDR, 2)
        evidence[1] = evidence[1].copy(nodes = evidence[1].nodes +
            (80L to CodeFixedNode(conflicting, emptyList())))
        val result = evaluateSynthetic(evidence)
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertEquals(false, result.usable())
        assertTrue(result.candidates().isEmpty())
        assertEquals(listOf("code_member_relation.physical_site_conflict"),
            result.diagnostics().map { it.code().value() })
    }

    @Test fun incompleteCandidateFrontiersAreDeterministicAndCappedAtSixteen() {
        val observations = listOf(
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.LDR,
                64, 64, 0x780, MemoryDirection.READ),
            syntheticObservation("commit_creds", Aarch64Instruction.Mnemonic.STLR,
                68, 68, 0x780, MemoryDirection.WRITE),
            syntheticObservation("prepare_creds", Aarch64Instruction.Mnemonic.LDR,
                72, 72, 0x780, MemoryDirection.READ),
        )
        val frontiers = (0 until 20).map { index ->
            CodeFixedFrontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, 100L + index * 4L, index)
        }
        val result = evaluateSynthetic(incompleteSyntheticEvidence(observations, frontiers))
        assertEquals(1, result.candidates().size)
        assertEquals(16, result.diagnostics().size)
        assertEquals((0 until 16).map { 100L + it * 4L },
            result.diagnostics().map { it.textRelativePc().toBits() })
        assertEquals((0 until 16).toList(), result.diagnostics().map { it.encodedWordLe() })
    }

    @Test fun incompleteRequiredSiteReasonPrecedesFrontierDisplay() {
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val record = CodeDecoderProjection.project(0xd65f03c0.toInt(), 64, 64,
            Aarch64Decoder.Step.Decoded(insn(64, Aarch64Decoder.Mnemonic.RET, x30)))
        val node = CodeFixedNode(record, emptyList())
        val observation = CodeFixedObservation(node, 0x780, 8, MemoryDirection.READ, 64,
            emptyList())
        val origin = ResourceOrigin(TestFixtures.source(ByteArray(1)), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
            emptyList(), emptyList())
        val result = CodeMemberRelationRecipes.evaluate(
            CodeMemberRelationRecipes.forId(CodeMemberRelationId.CRED)!!,
            listOf(CodeRoleEvidence("commit_creds", listOf(observation), mapOf(64L to node),
                false, listOf(CodeFixedFrontier(CodeFixedFrontierReason.OBSERVATION_BUDGET, 64, null))),
                CodeRoleEvidence("prepare_creds", listOf(observation), mapOf(64L to node),
                    true, emptyList())), origin, UInt64.fromBits(0))
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
        assertEquals(listOf("code_member_relation.required_site_missing",
            "commit_creds:observation_budget"), result.diagnostics().map { it.message() })
    }

    @Test fun kernelVirtualWindowUsesCheckedTextAddressMapping() {
        val mapping = 0x1000L
        val text = 0xffff800000000000UL.toLong()
        val virtual = CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
            UInt64.fromBits(text + 0x20), UInt64.fromBits(text + 0x40),
            SymbolAddressCoordinate.KERNEL_VIRTUAL)
        val resolved = CodeMemberRelationCoordinator.resolveWindow("commit_creds", virtual,
            0x2000, mapping, text)
        assertEquals(0x20L, resolved?.start)
        assertEquals(0x1020L, resolved?.imageOffset)
        val belowText = CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
            UInt64.fromBits(text - 4), UInt64.fromBits(text + 4), SymbolAddressCoordinate.KERNEL_VIRTUAL)
        assertEquals(null, CodeMemberRelationCoordinator.resolveWindow("commit_creds", belowText,
            0x2000, mapping, text))
        val beyondImage = CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
            UInt64.fromBits(text + 0x3000), UInt64.fromBits(text + 0x3010),
            SymbolAddressCoordinate.KERNEL_VIRTUAL)
        assertEquals(null, CodeMemberRelationCoordinator.resolveWindow("commit_creds", beyondImage,
            0x2000, mapping, text))
    }

    @Test fun boundedPreparedImageBorrowReportsOnlyProvisionalNumericObservations() {
        val words = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.take(4).forEachIndexed { index, word -> putInt(64 + index * 4, word) }
                words.drop(4).forEachIndexed { index, word -> putInt(80 + index * 4, word) }
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closeCount = AtomicInteger()
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            1 to Aarch64Decoder.Instruction(64, Aarch64Decoder.Mnemonic.MRS, listOf(x0,
                Aarch64Decoder.SystemRegister(Aarch64Decoder.SystemRegisterName.OTHER))),
            2 to insn(68, Aarch64Decoder.Mnemonic.ADD, x19, x0,
                Aarch64Decoder.Immediate(0x24)),
            3 to insn(72, Aarch64Decoder.Mnemonic.STR, w1, mem(x19)),
            4 to insn(76, Aarch64Decoder.Mnemonic.RET, x30),
            5 to Aarch64Decoder.Instruction(80, Aarch64Decoder.Mnemonic.MRS, listOf(x0,
                Aarch64Decoder.SystemRegister(Aarch64Decoder.SystemRegisterName.OTHER))),
            6 to insn(84, Aarch64Decoder.Mnemonic.ADD, x20, x0,
                Aarch64Decoder.Immediate(0x24)),
            7 to insn(88, Aarch64Decoder.Mnemonic.STR, w1, mem(x20)),
            8 to insn(92, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                override fun close(): Aarch64Decoder.CloseResult {
                    closeCount.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.CRED), emptyList(), listOf(
                window(CodeMemberRelationId.CRED, "commit_creds", 64, 80),
                window(CodeMemberRelationId.CRED, "prepare_creds", 80, 96)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertEquals(false, relation.usable())
            assertTrue(relation.candidates().isEmpty())
            val secondIdQuery = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.CRED), emptyList(), listOf(
                    window(CodeMemberRelationId.CRED, "commit_creds", 64, 80),
                    window(CodeMemberRelationId.CRED, "prepare_creds", 80, 96)), null)
            val secondId = KernelScan.analyzeCodeMemberRelationsInternal(image, secondIdQuery, factory)
            val secondIdReport = (secondId as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                secondIdReport.relations().single().status())
            assertEquals(false, secondIdReport.relations().single().usable())
        } finally { owner.close() }
        assertEquals(2, closeCount.get())
    }

    private fun preparedImage(): Pair<Arm64Image, PreparedResources> {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        return image to owner
    }

    private class DiagnosticDecoder(
        private val closeResult: Aarch64Decoder.CloseResult = Aarch64Decoder.CloseResult.Closed()
    ) : Aarch64Decoder {
        var closes = 0
        override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
            throw AssertionError("No instruction decode expected for a pre-analysis diagnostic")
        override fun close(): Aarch64Decoder.CloseResult {
            closes++
            return closeResult
        }
    }

    private fun diagnosticQuery(ids: Set<CodeMemberRelationId>, bindings: List<CodeSymbolBinding> = emptyList()) =
        CodeMemberRelationQuery(UInt64.fromBits(0), ids, bindings,
            ids.map { window(it, "fixture", 64, 68) }, null)

    @Test fun emptyRelationsCompleteWithoutOpeningDecoder() {
        val (image, owner) = preparedImage()
        owner.use {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, diagnosticQuery(emptySet()),
                Aarch64Decoder.Factory { throw AssertionError("Unexpected decoder open") })
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertTrue(report.relations().isEmpty())
        }
    }

    @Test fun implementedRelationsRetainMissingRolesAndBindingsAreRelationScoped() {
        val cred = CodeMemberRelationId.CRED
        val prio = CodeMemberRelationId.PRIO
        val credBinding = CodeSymbolBinding(cred, "fixture", "commit_creds",
            UInt64.fromBits(0), SymbolAddressCoordinate.IMAGE_OFFSET,
            SymbolSource.CALLER_ASSERTION, true)
        val prioBinding = CodeSymbolBinding(prio, "fixture", "task_prio",
            UInt64.fromBits(0), SymbolAddressCoordinate.IMAGE_OFFSET,
            SymbolSource.CALLER_ASSERTION, true)
        val (image, owner) = preparedImage()
        fun checkResult(query: CodeMemberRelationQuery,
            vararg expected: Pair<CodeMemberRelationId, Pair<String, String>>) {
            val decoder = DiagnosticDecoder()
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(decoder) })
            assertEquals(1, decoder.closes)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(expected.map { it.first }, report.relations().map { it.id() })
            report.relations().forEachIndexed { index, result ->
                assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, result.status())
                assertEquals(false, result.usable())
                assertTrue(result.candidates().isEmpty())
                val diagnostic = result.diagnostics().single()
                assertEquals(expected[index].second.first, diagnostic.code().value())
                assertEquals(expected[index].second.second, diagnostic.message())
                assertNull(diagnostic.sourceReference())
                assertNull(diagnostic.textRelativePc())
                assertNull(diagnostic.encodedWordLe())
            }
        }
        owner.use {
            checkResult(diagnosticQuery(setOf(cred)),
                cred to ("code_member_relation.incomplete" to
                    "code_member_relation.function_role_unresolved"))
            checkResult(diagnosticQuery(setOf(prio), listOf(credBinding)),
                prio to ("code_member_relation.incomplete" to
                    "code_member_relation.function_role_unresolved"))
            checkResult(diagnosticQuery(setOf(cred), listOf(credBinding)),
                cred to ("code_member_relation.symbol_binding_pending" to
                    "code_member_relation.symbol_binding_pending"))
            checkResult(diagnosticQuery(linkedSetOf(cred, prio), listOf(prioBinding)),
                cred to ("code_member_relation.incomplete" to
                    "code_member_relation.function_role_unresolved"),
                prio to ("code_member_relation.symbol_binding_pending" to
                    "code_member_relation.symbol_binding_pending"))
        }
    }

    @Test fun capabilityDiagnosticCannotMaskOpenFailureCancellationOrCleanupFailure() {
        val (image, owner) = preparedImage()
        val query = diagnosticQuery(setOf(CodeMemberRelationId.PID))
        owner.use {
            val failed = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED) })
            assertEquals(FailureStage.NATIVE_INTEGRITY, (failed as ExtractionOutcome.Failed<*>).stage())
            assertEquals("code_member_relation.decoder_open_failed", failed.failure().detailCode().value())

            val interrupted = DiagnosticDecoder()
            val cancelled = try {
                KernelScan.analyzeCodeMemberRelationsInternal(image, query, Aarch64Decoder.Factory {
                    Thread.currentThread().interrupt()
                    Aarch64Decoder.OpenResult.Ready(interrupted)
                })
            } finally {
                Thread.interrupted()
            }
            assertEquals(CancellationReason.CALLER_REQUEST, (cancelled as ExtractionOutcome.Cancelled<*>).reason())
            assertEquals(1, interrupted.closes)

            val interruptedBroken = DiagnosticDecoder(
                Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED))
            val cancelledAndCleanup = try {
                KernelScan.analyzeCodeMemberRelationsInternal(image, query, Aarch64Decoder.Factory {
                    Thread.currentThread().interrupt()
                    Aarch64Decoder.OpenResult.Ready(interruptedBroken)
                })
            } finally {
                Thread.interrupted()
            }
            assertEquals(FailureStage.CLEANUP,
                (cancelledAndCleanup as ExtractionOutcome.Failed<*>).stage())
            assertEquals("code_member_relation.decoder_cleanup",
                cancelledAndCleanup.failure().detailCode().value())
            assertEquals(1, interruptedBroken.closes)

            val broken = DiagnosticDecoder(Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED))
            val cleanup = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(broken) })
            assertEquals(FailureStage.CLEANUP, (cleanup as ExtractionOutcome.Failed<*>).stage())
            assertEquals(1, broken.closes)
        }
    }

    @Test fun bridgeHandoffAllocationFailureClosesRawDecoderAndCleanupStillWins() {
        fun raw(closeResult: Aarch64Decoder.CloseResult, closes: AtomicInteger) =
            object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                    Aarch64Decoder.Step.Undecoded()
                override fun close(): Aarch64Decoder.CloseResult {
                    closes.incrementAndGet()
                    return closeResult
                }
            }
        val closedCount = AtomicInteger()
        val closed = EngineBridge.handoffCodeMemberDecoder(
            raw(Aarch64Decoder.CloseResult.Closed(), closedCount)) {
            throw OutOfMemoryError("recoverable wrapper allocation fixture")
        }
        assertEquals(CodeMemberDecoder.OpenResult.HandoffFailed(false), closed)
        assertEquals(1, closedCount.get())

        val failedCount = AtomicInteger()
        val cleanup = EngineBridge.handoffCodeMemberDecoder(raw(
            Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED), failedCount)) {
            throw OutOfMemoryError("recoverable wrapper allocation fixture")
        }
        assertEquals(CodeMemberDecoder.OpenResult.HandoffFailed(true), cleanup)
        assertEquals(1, failedCount.get())

        val closeOomeCount = AtomicInteger()
        val closeOome = EngineBridge.handoffCodeMemberDecoder(object : Aarch64Decoder {
            override fun decodeOne(encodedWordLe: Int, pcBits: Long) = Aarch64Decoder.Step.Undecoded()
            override fun close(): Aarch64Decoder.CloseResult {
                closeOomeCount.incrementAndGet()
                throw OutOfMemoryError("raw close fixture")
            }
        }) { throw OutOfMemoryError("recoverable wrapper allocation fixture") }
        assertEquals(CodeMemberDecoder.OpenResult.HandoffFailed(true), closeOome)
        assertEquals(1, closeOomeCount.get())

        val (image, owner) = preparedImage()
        owner.use {
            PreparedResourcesAccess.borrow(listOf(image)).use { borrow ->
                val resource = CodeMemberRelationCoordinator.analyze(image,
                    diagnosticQuery(setOf(CodeMemberRelationId.PID)),
                    CodeMemberDecoder.Factory { CodeMemberDecoder.OpenResult.HandoffFailed(false) },
                    borrow)
                assertEquals(FailureStage.RESOURCE,
                    (resource as ExtractionOutcome.Failed<*>).stage())
                assertEquals("code_member_relation.decoder_handoff",
                    resource.failure().detailCode().value())
            }
            PreparedResourcesAccess.borrow(listOf(image)).use { borrow ->
                val cleanupFailure = CodeMemberRelationCoordinator.analyze(image,
                    diagnosticQuery(setOf(CodeMemberRelationId.PID)),
                    CodeMemberDecoder.Factory { CodeMemberDecoder.OpenResult.HandoffFailed(true) },
                    borrow)
                assertEquals(FailureStage.CLEANUP,
                    (cleanupFailure as ExtractionOutcome.Failed<*>).stage())
                assertEquals("code_member_relation.decoder_handoff_cleanup",
                    cleanupFailure.failure().detailCode().value())
            }
        }
    }

    @Test fun cancellationAfterLastDecodeClosesBeforeReturningAndCleanupFailureWins() {
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 68),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        fun run(closeResult: Aarch64Decoder.CloseResult): Pair<ExtractionOutcome<CodeMemberRelationReport>, Int> {
            val (image, owner) = preparedImage()
            val closes = AtomicInteger()
            return try {
                val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                    Aarch64Decoder.Factory {
                        Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                            override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                                if (pcBits == 72L) Thread.currentThread().interrupt()
                                return Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits,
                                    Aarch64Decoder.Mnemonic.RET,
                                    listOf(reg(30, Aarch64Decoder.Width.X64))))
                            }
                            override fun close(): Aarch64Decoder.CloseResult {
                                closes.incrementAndGet()
                                return closeResult
                            }
                        })
                    })
                outcome to closes.get()
            } finally {
                Thread.interrupted()
                owner.close()
            }
        }
        val (cancelled, cancelledCloses) = run(Aarch64Decoder.CloseResult.Closed())
        assertEquals(CancellationReason.CALLER_REQUEST,
            (cancelled as ExtractionOutcome.Cancelled<*>).reason())
        assertEquals(1, cancelledCloses)
        val (cleanup, cleanupCloses) = run(
            Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED))
        assertEquals(FailureStage.CLEANUP, (cleanup as ExtractionOutcome.Failed<*>).stage())
        assertEquals("code_member_relation.decoder_cleanup", cleanup.failure().detailCode().value())
        assertEquals(1, cleanupCloses)
    }

    @Test fun adapterPreservesOtherAndProjectionPcFailureWithExactCleanup() {
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 68),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        val (image, owner) = preparedImage()
        val closes = AtomicInteger()
        try {
            val mismatch = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                            Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits + 4,
                                Aarch64Decoder.Mnemonic.RET,
                                listOf(reg(30, Aarch64Decoder.Width.X64))))
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            assertTrue(mismatch is ExtractionOutcome.Failed<*>)
            val failure = mismatch as ExtractionOutcome.Failed<*>
            assertEquals(FailureStage.NATIVE_INTEGRITY, failure.stage())
            assertEquals("code_member_relation.decoder_decode_failed", failure.failure().detailCode().value())
            assertEquals(1, closes.get())
        } finally { owner.close() }

        val (otherImage, otherOwner) = preparedImage()
        val otherCloses = AtomicInteger()
        try {
            val other = KernelScan.analyzeCodeMemberRelationsInternal(otherImage, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                            Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits,
                                Aarch64Decoder.Mnemonic.OTHER, emptyList()))
                        override fun close(): Aarch64Decoder.CloseResult {
                            otherCloses.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            assertTrue(other is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (other as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                report.relations().single().status())
            val relation = report.relations().single()
            assertEquals(false, relation.usable())
            assertTrue(relation.candidates().isEmpty())
            assertTrue(relation.diagnostics().all { it.code().value() == "code_member_relation.incomplete" })
            assertEquals(listOf(
                "code_member_relation.required_site_missing",
                "commit_creds:reachable_other",
                "commit_creds:successor_out_of_window",
                "commit_creds:reachable_return_missing",
                "prepare_creds:reachable_other",
                "prepare_creds:successor_out_of_window",
                "prepare_creds:reachable_return_missing",
            ), relation.diagnostics().map { it.message() })
            assertEquals(1, otherCloses.get())
        } finally { otherOwner.close() }
    }

    @Test fun reachableUndecodedInstructionIsPartialEvidenceAndClosesDecoderOnce() {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 68),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        val closeCount = AtomicInteger()
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                            Aarch64Decoder.Step.Undecoded()
                        override fun close(): Aarch64Decoder.CloseResult {
                            closeCount.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertTrue(!relation.usable())
            assertTrue(relation.candidates().isEmpty())
            assertEquals(listOf(
                "code_member_relation.required_site_missing",
                "commit_creds:reachable_undecoded",
                "commit_creds:reachable_return_missing",
                "prepare_creds:reachable_undecoded",
                "prepare_creds:reachable_return_missing",
            ), relation.diagnostics().map { it.message() })
        } finally { owner.close() }
        assertEquals(1, closeCount.get())
    }

    @Test fun invalidDispatchPrecedesBorrowAndPreparedReadFailureClosesDecoderWithoutReport() {
        val opens = AtomicInteger()
        val invalid = KernelScan.analyzeCodeMemberRelationsInternal(null, null,
            Aarch64Decoder.Factory { opens.incrementAndGet(); error("must not open") })
        assertTrue(invalid is ExtractionOutcome.Rejected<*>)
        assertEquals(0, opens.get())

        val bytes = ByteArray(256)
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { _, _ -> throw PreparedResourcesAccess.ReadFault(
                PreparedResourcesAccess.ReadFaultKind.READ, null) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val invalidWindowFactoryCalls = AtomicInteger()
        val invalidWindowQuery = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.CRED), emptyList(), listOf(
                CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
                    UInt64.fromBits(240), UInt64.fromBits(264), SymbolAddressCoordinate.IMAGE_OFFSET),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        val invalidWindow = KernelScan.analyzeCodeMemberRelationsInternal(image, invalidWindowQuery,
            Aarch64Decoder.Factory {
                invalidWindowFactoryCalls.incrementAndGet()
                error("invalid window must reject before decoder open")
            })
        assertTrue(invalidWindow is ExtractionOutcome.Rejected<*>)
        assertEquals(RejectionStage.INPUT_ACQUISITION,
            (invalidWindow as ExtractionOutcome.Rejected<*>).stage())
        assertEquals("code_member_relation.window_out_of_range",
            invalidWindow.failure().detailCode().value())
        assertEquals(0, invalidWindowFactoryCalls.get())
        val decoderCloses = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 68),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                            Aarch64Decoder.Step.Undecoded()
                        override fun close(): Aarch64Decoder.CloseResult {
                            decoderCloses.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            assertTrue(outcome is ExtractionOutcome.Failed<*>)
            assertEquals(FailureStage.RESOURCE, (outcome as ExtractionOutcome.Failed<*>).stage())
            assertEquals("code_member_relation.read_failed", outcome.failure().detailCode().value())
            val cleanupFailure = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                            Aarch64Decoder.Step.Undecoded()
                        override fun close(): Aarch64Decoder.CloseResult =
                            Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED)
                    })
                })
            assertTrue(cleanupFailure is ExtractionOutcome.Failed<*>)
            assertEquals(FailureStage.CLEANUP,
                (cleanupFailure as ExtractionOutcome.Failed<*>).stage())
            assertEquals("code_member_relation.decoder_cleanup",
                cleanupFailure.failure().detailCode().value())
        } finally { owner.close() }
        assertEquals(1, decoderCloses.get())
    }

    @Test fun decoderStepFailureIsHardFailureAndNeverBecomesPartialReport() {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, 68),
                window(CodeMemberRelationId.CRED, "prepare_creds", 72, 76)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                            Aarch64Decoder.Step.Failed(Aarch64Decoder.Failure.ADDRESS_OVERFLOW)
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            assertTrue(outcome is ExtractionOutcome.Failed<*>)
            assertEquals(FailureStage.NATIVE_INTEGRITY,
                (outcome as ExtractionOutcome.Failed<*>).stage())

            val decoderAndCleanup = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                            Aarch64Decoder.Step.Failed(Aarch64Decoder.Failure.DECODE_FAILED)
                        override fun close(): Aarch64Decoder.CloseResult =
                            Aarch64Decoder.CloseResult.Failed(Aarch64Decoder.Failure.CLEANUP_FAILED)
                    })
                })
            assertEquals(FailureStage.CLEANUP,
                (decoderAndCleanup as ExtractionOutcome.Failed<*>).stage())
            assertEquals("code_member_relation.decoder_cleanup",
                decoderAndCleanup.failure().detailCode().value())
        } finally { owner.close() }
        assertEquals(1, closes.get())
    }

    @Test fun compatibleCredCorpusDistinguishesZeroAndMultipleCandidatesWithRealWords() {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x11 = reg(11, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)

        val zero = linkedMapOf(
            64L to encoded(0xd5384114.toInt(), mrs(64, x20)),
            68L to encoded(0xf943c288.toInt(), insn(68, Aarch64Decoder.Mnemonic.LDR, x8,
                memory(x20, 0x780))),
            72L to encoded(0x911e0289.toInt(), insn(72, Aarch64Decoder.Mnemonic.ADD, x9, x20,
                Aarch64Decoder.Immediate(0x780))),
            76L to encoded(0xc89ffd35.toInt(), insn(76, Aarch64Decoder.Mnemonic.STLR, x21, mem(x9))),
            80L to encoded(0xd65f03c0.toInt(), insn(80, Aarch64Decoder.Mnemonic.RET, x30)),
            84L to encoded(0xd5384114.toInt(), mrs(84, x20)),
            88L to encoded(0xf943c688.toInt(), insn(88, Aarch64Decoder.Mnemonic.LDR, x8,
                memory(x20, 0x788))),
            92L to encoded(0xd65f03c0.toInt(), insn(92, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        val zeroReport = runCredCorpus(zero, 84, 84, 96)
        val zeroRelation = zeroReport.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, zeroReport.terminal())
        assertEquals(CodeRelationStatus.NO_MATCH, zeroRelation.status())
        assertEquals(false, zeroRelation.usable())
        assertTrue(zeroRelation.candidates().isEmpty())
        assertTrue(zeroRelation.diagnostics().isEmpty())

        val multiple = linkedMapOf(
            64L to encoded(0xd5384114.toInt(), mrs(64, x20)),
            68L to encoded(0xf943c288.toInt(), insn(68, Aarch64Decoder.Mnemonic.LDR, x8,
                memory(x20, 0x780))),
            72L to encoded(0x911e0289.toInt(), insn(72, Aarch64Decoder.Mnemonic.ADD, x9, x20,
                Aarch64Decoder.Immediate(0x780))),
            76L to encoded(0xc89ffd35.toInt(), insn(76, Aarch64Decoder.Mnemonic.STLR, x21, mem(x9))),
            80L to encoded(0xf943c68a.toInt(), insn(80, Aarch64Decoder.Mnemonic.LDR, x10,
                memory(x20, 0x788))),
            84L to encoded(0x911e228b.toInt(), insn(84, Aarch64Decoder.Mnemonic.ADD, x11, x20,
                Aarch64Decoder.Immediate(0x788))),
            88L to encoded(0xc89ffd75.toInt(), insn(88, Aarch64Decoder.Mnemonic.STLR, x21, mem(x11))),
            92L to encoded(0xd65f03c0.toInt(), insn(92, Aarch64Decoder.Mnemonic.RET, x30)),
            96L to encoded(0xd5384114.toInt(), mrs(96, x20)),
            100L to encoded(0xf943c288.toInt(), insn(100, Aarch64Decoder.Mnemonic.LDR, x8,
                memory(x20, 0x780))),
            104L to encoded(0xf943c689.toInt(), insn(104, Aarch64Decoder.Mnemonic.LDR, x9,
                memory(x20, 0x788))),
            108L to encoded(0xd65f03c0.toInt(), insn(108, Aarch64Decoder.Mnemonic.RET, x30)),
        )
        val multipleReport = runCredCorpus(multiple, 96, 96, 112)
        val multipleRelation = multipleReport.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, multipleReport.terminal())
        assertEquals(CodeRelationStatus.AMBIGUOUS, multipleRelation.status())
        assertEquals(false, multipleRelation.usable())
        assertEquals(listOf(0x780L, 0x788L), multipleRelation.candidates().map { it.byteOffset().toBits() })
        assertTrue(multipleRelation.diagnostics().isEmpty())
        assertTrue(multipleRelation.candidates().all { candidate ->
            candidate.numericProof().taskBaseProven() && candidate.numericProof().displacementConsistent() &&
                candidate.numericProof().rangeComplete() && candidate.numericProof().cfgComplete() &&
                candidate.semanticConfidence() == CodeSemanticConfidence.HIGH &&
                candidate.verification() == CodeRelationVerification.CODE_INFERRED &&
                candidate.observations().map { it.functionName() }.toSet() ==
                    setOf("commit_creds", "prepare_creds")
        })
    }

    @Test fun fixedPointCredMatchesTheIndependentC0ReportForUniqueZeroAndMultipleCandidates() {
        val cases = listOf(
            comparisonCorpus(listOf(0x780L), listOf(0x780L)) to CodeRelationStatus.MATCH,
            comparisonCorpus(listOf(0x780L), listOf(0x788L)) to CodeRelationStatus.NO_MATCH,
            comparisonCorpus(listOf(0x780L, 0x788L), listOf(0x780L, 0x788L)) to
                CodeRelationStatus.AMBIGUOUS,
        )
        for ((corpus, expectedStatus) in cases) {
            val c0 = runCredCorpus(corpus.instructions, corpus.commitEnd,
                corpus.prepareStart, corpus.prepareEnd)
            val c0Relation = c0.relations().single()
            val ledger = CodeFixedBudgetLedger()
            val roles = linkedMapOf(
                "commit_creds" to fixedRole(corpus.instructions, 64, corpus.commitEnd, ledger,
                    c0.resourceOrigin()),
                "prepare_creds" to fixedRole(corpus.instructions, corpus.prepareStart,
                    corpus.prepareEnd, ledger, c0.resourceOrigin()),
            )
            assertEquals(expectedStatus, c0Relation.status())
            assertEquals(CodeRelationTerminal.COMPLETE, c0.terminal())
            assertTrue(roles.values.all { it.graph.complete && it.flow.complete })
            assertEquals(corpus.instructions.size, ledger.nodes,
                "both CRED role graphs must consume one relation-scoped ledger")
            assertEquals(emptyList<CodeRelationDiagnostic>(), c0Relation.diagnostics())
            assertEquals(emptyList<CodeFixedFrontier>(), roles.values.flatMap { it.flow.frontiers })

            val commitLoads = relevant(roles.getValue("commit_creds"),
                Aarch64Instruction.Mnemonic.LDR, MemoryDirection.READ)
            val commitStores = relevant(roles.getValue("commit_creds"),
                Aarch64Instruction.Mnemonic.STLR, MemoryDirection.WRITE)
            val prepareLoads = relevant(roles.getValue("prepare_creds"),
                Aarch64Instruction.Mnemonic.LDR, MemoryDirection.READ)
            val offsets = commitLoads.map { it.displacement }.toSet()
                .intersect(commitStores.map { it.displacement }.toSet())
                .intersect(prepareLoads.map { it.displacement }.toSet())
            assertEquals(c0Relation.candidates().map { it.byteOffset().toBits() }, offsets.sorted())
            assertEquals(expectedStatus == CodeRelationStatus.MATCH, c0Relation.usable())

            for (candidate in c0Relation.candidates()) {
                assertEquals("cred", candidate.memberLabel())
                assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape())
                assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence())
                assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification())
                assertTrue(candidate.numericProof().taskBaseProven())
                assertTrue(candidate.numericProof().displacementConsistent())
                assertTrue(candidate.numericProof().rangeComplete())
                assertTrue(candidate.numericProof().cfgComplete())
                assertEquals(listOf("commit_creds.load", "commit_creds.release_publish",
                    "prepare_creds.load"), candidate.numericProof().corroboratingSites())
                val expectedSites = (commitLoads.map { "commit_creds" to it } +
                    commitStores.map { "commit_creds" to it } +
                    prepareLoads.map { "prepare_creds" to it }).filter {
                    it.second.displacement == candidate.byteOffset().toBits()
                }
                assertEquals(expectedSites.map {
                    it.first to it.second.node.record.textRelativePc().toBits()
                }, candidate.observations().map {
                    it.functionName() to it.textRelativePc().toBits()
                })
                for (old in candidate.observations()) {
                    assertEquals(old.functionName(), old.siteRole())
                    val role = roles.getValue(old.functionName())
                    assertEquals(role.resourceOrigin, old.resourceOrigin())
                    val shadow = role.flow.observations.single { observation ->
                        observation.node.record.textRelativePc().toBits() == old.textRelativePc().toBits() &&
                            observation.displacement == old.effectiveDisplacement()
                    }
                    assertEquals(old.imageOffset().toBits(), shadow.node.record.imageOffset().toBits())
                    assertEquals(old.accessWidthBytes(), shadow.widthBytes)
                    assertEquals(old.direction(), when (shadow.direction) {
                        MemoryDirection.READ -> CodeAccessObservation.Direction.READ
                        MemoryDirection.WRITE -> CodeAccessObservation.Direction.WRITE
                        MemoryDirection.READ_WRITE -> CodeAccessObservation.Direction.READ_WRITE
                    })
                    assertEquals("SP_EL0@${shadow.taskBaseOriginPc.toString(16)}",
                        old.taskBaseOrigin())
                    val evidencePcs = (shadow.producerPcs +
                        shadow.node.record.textRelativePc().toBits()).distinct()
                        .sortedWith(java.lang.Long::compareUnsigned)
                    val evidence = evidencePcs.map { role.graph.nodes.getValue(it).record }
                    assertEquals(evidence.map { it.encodedWordLeBits() }, old.encodedWordsLe())
                    assertEquals(evidence.map {
                        (it.decode() as CodeWordRecord.Decode.Recognized).instruction()
                    }, old.instructionChain())
                    assertEquals((shadow.node.record.decode() as CodeWordRecord.Decode.Recognized)
                        .instruction().mnemonic().name, old.accessRole())
                }
            }
        }
    }

    private data class CredComparisonCorpus(val instructions: Map<Long, EncodedInstruction>,
        val commitEnd: Long, val prepareStart: Long, val prepareEnd: Long)

    private data class FixedRole(val graph: CodeFixedControlFlowGraph,
        val flow: CodeFixedDataflowResult, val resourceOrigin: ResourceOrigin)

    private fun comparisonCorpus(commitOffsets: List<Long>, prepareOffsets: List<Long>):
        CredComparisonCorpus {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x11 = reg(11, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        val result = linkedMapOf<Long, EncodedInstruction>()
        var pc = 64L
        result[pc] = encoded(0xd5384114.toInt(), mrs(pc, x20)); pc += 4
        for (offset in commitOffsets) {
            val load = if (offset == 0x780L) x8 else x10
            val address = if (offset == 0x780L) x9 else x11
            val loadWord = if (offset == 0x780L) 0xf943c288.toInt() else 0xf943c68a.toInt()
            val addWord = if (offset == 0x780L) 0x911e0289.toInt() else 0x911e228b.toInt()
            val storeWord = if (offset == 0x780L) 0xc89ffd35.toInt() else 0xc89ffd75.toInt()
            result[pc] = encoded(loadWord, insn(pc, Aarch64Decoder.Mnemonic.LDR, load,
                memory(x20, offset))); pc += 4
            result[pc] = encoded(addWord, insn(pc, Aarch64Decoder.Mnemonic.ADD, address, x20,
                Aarch64Decoder.Immediate(offset))); pc += 4
            result[pc] = encoded(storeWord, insn(pc, Aarch64Decoder.Mnemonic.STLR, x21,
                mem(address))); pc += 4
        }
        result[pc] = encoded(0xd65f03c0.toInt(), insn(pc, Aarch64Decoder.Mnemonic.RET, x30))
        val commitEnd = pc + 4
        pc = commitEnd
        val prepareStart = pc
        result[pc] = encoded(0xd5384114.toInt(), mrs(pc, x20)); pc += 4
        for (offset in prepareOffsets) {
            val load = if (offset == 0x780L) x8 else x9
            val word = if (offset == 0x780L) 0xf943c288.toInt() else 0xf943c689.toInt()
            result[pc] = encoded(word, insn(pc, Aarch64Decoder.Mnemonic.LDR, load,
                memory(x20, offset))); pc += 4
        }
        result[pc] = encoded(0xd65f03c0.toInt(), insn(pc, Aarch64Decoder.Mnemonic.RET, x30))
        return CredComparisonCorpus(result, commitEnd, prepareStart, pc + 4)
    }

    private fun fixedRole(instructions: Map<Long, EncodedInstruction>, start: Long, end: Long,
        ledger: CodeFixedBudgetLedger, resourceOrigin: ResourceOrigin): FixedRole {
        val graph = CodeControlFlow.buildFixedPoint(start, end, start, ledger) { pc, imageOffset ->
            val encoded = instructions.getValue(pc)
            CodeDecoderProjection.project(encoded.word, pc, imageOffset,
                Aarch64Decoder.Step.Decoded(encoded.instruction))
        }
        return FixedRole(graph, CodeTaskDataflow.analyzeFixedPoint(graph, start, ledger),
            resourceOrigin)
    }

    private fun relevant(role: FixedRole, mnemonic: Aarch64Instruction.Mnemonic,
        direction: MemoryDirection) = role.flow.observations.filter { observation ->
        observation.widthBytes == 8 && observation.direction == direction &&
            (observation.node.record.decode() as? CodeWordRecord.Decode.Recognized)
                ?.instruction()?.mnemonic() == mnemonic
    }

    private data class EncodedInstruction(val word: Int, val instruction: Aarch64Decoder.Instruction)

    private fun syntheticRecord(pc: Long, imageOffset: Long,
        mnemonic: Aarch64Instruction.Mnemonic, word: Int = pc.toInt()) = CodeWordRecord(
        UInt64.fromBits(pc), UInt64.fromBits(imageOffset), word,
        CodeWordRecord.Decode.Recognized(Aarch64Instruction(UInt64.fromBits(pc), mnemonic, emptyList())))

    private fun syntheticObservation(role: String, mnemonic: Aarch64Instruction.Mnemonic,
        pc: Long, imageOffset: Long, displacement: Long, direction: MemoryDirection):
        Pair<String, CodeFixedObservation> {
        val node = CodeFixedNode(syntheticRecord(pc, imageOffset, mnemonic), emptyList())
        return role to CodeFixedObservation(node, displacement, 8, direction, pc, emptyList())
    }

    private fun syntheticEvidence(observations: List<Pair<String, CodeFixedObservation>>) =
        observations.groupBy({ it.first }, { it.second }).map { (role, accesses) ->
            CodeRoleEvidence(role, accesses, accesses.associate { access ->
                access.node.record.textRelativePc().toBits() to access.node
            }, true, emptyList())
        }

    private fun incompleteSyntheticEvidence(
        observations: List<Pair<String, CodeFixedObservation>>,
        frontiers: List<CodeFixedFrontier>): List<CodeRoleEvidence> =
        syntheticEvidence(observations).mapIndexed { index, evidence ->
            evidence.copy(complete = false, frontiers = if (index == 0) frontiers else emptyList())
        }

    private fun evaluateSynthetic(evidence: List<CodeRoleEvidence>): CodeMemberRelationResult {
        val origin = ResourceOrigin(TestFixtures.source(ByteArray(1)), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
            emptyList(), emptyList())
        return CodeMemberRelationRecipes.evaluate(
            CodeMemberRelationRecipes.forId(CodeMemberRelationId.CRED)!!, evidence, origin,
            UInt64.fromBits(0))
    }

    private fun overlappingCredCorpus(secondLoad: Boolean): Map<Long, EncodedInstruction> {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, displacement: Long) = Aarch64Decoder.Memory(
            base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)
        return linkedMapOf<Long, EncodedInstruction>().apply {
            put(64, encoded(0xd5384114.toInt(), mrs(64, x20)))
            put(68, encoded(0xf943c288.toInt(), insn(68, Aarch64Decoder.Mnemonic.LDR, x8,
                memory(x20, 0x780))))
            put(72, encoded(0x911e0289.toInt(), insn(72, Aarch64Decoder.Mnemonic.ADD, x9, x20,
                Aarch64Decoder.Immediate(0x780))))
            put(76, encoded(0xc89ffd35.toInt(), insn(76, Aarch64Decoder.Mnemonic.STLR, x21, mem(x9))))
            if (secondLoad) put(80, encoded(0xf943c28a.toInt(),
                insn(80, Aarch64Decoder.Mnemonic.LDR, x10, memory(x20, 0x780))))
            put(if (secondLoad) 84 else 80, encoded(0xd65f03c0.toInt(),
                insn(if (secondLoad) 84 else 80, Aarch64Decoder.Mnemonic.RET, x30)))
        }
    }

    private fun encoded(word: Int, instruction: Aarch64Decoder.Instruction) =
        EncodedInstruction(word, instruction)

    private enum class AtomicEntryVariant {
        ZERO_MRS, EXTRA_ORR_INPUT, EXTRA_STXR_INPUT, PRE_TERMINAL_JOIN,
        RETRY_BYPASSES_LDXR, SELECTED_RAW_TYPED_MISMATCH,
    }

    private fun atomicEntryReport(variant: AtomicEntryVariant): CodeMemberRelationReport {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val w11 = reg(11, Aarch64Decoder.Width.W32)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, offset: Long = 0) = Aarch64Decoder.Memory(
            base, null, offset, Aarch64Decoder.Addressing.OFFSET, false)
        val words = linkedMapOf<Long, Int>()
        val decoded = linkedMapOf<Long, Aarch64Decoder.Instruction>()
        fun add(pc: Long, word: Int, instruction: Aarch64Decoder.Instruction) {
            words[pc] = word
            decoded[pc] = instruction
        }
        if (variant == AtomicEntryVariant.ZERO_MRS) {
            add(64, 0xd65f03c0.toInt(), insn(64, Aarch64Decoder.Mnemonic.RET, x30))
        } else {
            add(64, 0xd5384114.toInt(), mrs(64, x20))
            val moveWord = if (variant == AtomicEntryVariant.SELECTED_RAW_TYPED_MISMATCH)
                0xaa0103f3.toInt() else 0xaa0003f3.toInt()
            add(68, moveWord, insn(68, Aarch64Decoder.Mnemonic.MOV, x19, x0))
            add(72, 0xf9402e89.toInt(), insn(72, Aarch64Decoder.Mnemonic.LDR,
                x9, memory(x20, 88)))
            val terminalPc = if (variant == AtomicEntryVariant.PRE_TERMINAL_JOIN) 108L else 104L
            val tbzTarget = if (variant == AtomicEntryVariant.PRE_TERMINAL_JOIN) 104L else terminalPc
            val tbzWord = if (tbzTarget == 104L) 0x360000e9 else 0x36000109
            add(76, tbzWord, insn(76, Aarch64Decoder.Mnemonic.TBZ, w9,
                Aarch64Decoder.Immediate(0), Aarch64Decoder.PcTarget(tbzTarget)))
            add(80, 0x91016269.toInt(), insn(80, Aarch64Decoder.Mnemonic.ADD,
                x9, x19, Aarch64Decoder.Immediate(88)))
            add(84, 0xc85f7d2a.toInt(), insn(84, Aarch64Decoder.Mnemonic.LDXR,
                x10, memory(x9)))
            add(88, 0xb240014a.toInt(), insn(88, Aarch64Decoder.Mnemonic.ORR,
                x10, x10, Aarch64Decoder.Immediate(1)))
            add(92, 0xc80b7d2a.toInt(), insn(92, Aarch64Decoder.Mnemonic.STXR,
                w11, x10, memory(x9)))
            val retryTarget = if (variant == AtomicEntryVariant.RETRY_BYPASSES_LDXR) 88L else 84L
            val retryWord = if (retryTarget == 88L) 0x35ffffcb else 0x35ffffab
            add(96, retryWord, insn(96, Aarch64Decoder.Mnemonic.CBNZ, w11,
                Aarch64Decoder.PcTarget(retryTarget)))
            when (variant) {
                AtomicEntryVariant.EXTRA_ORR_INPUT, AtomicEntryVariant.EXTRA_STXR_INPUT -> {
                    val target = if (variant == AtomicEntryVariant.EXTRA_ORR_INPUT) 88L else 92L
                    val word = if (target == 88L) 0xb4ffff80.toInt() else 0xb4ffffa0.toInt()
                    add(100, word, insn(100, Aarch64Decoder.Mnemonic.CBZ, x0,
                        Aarch64Decoder.PcTarget(target)))
                    add(104, 0xd65f03c0.toInt(), insn(104,
                        Aarch64Decoder.Mnemonic.RET, x30))
                }
                AtomicEntryVariant.PRE_TERMINAL_JOIN -> {
                    add(100, 0x14000001, insn(100, Aarch64Decoder.Mnemonic.B,
                        Aarch64Decoder.PcTarget(104)))
                    add(104, 0xd5033bbf.toInt(), insn(104,
                        Aarch64Decoder.Mnemonic.DMB))
                    add(108, 0xd65f03c0.toInt(), insn(108,
                        Aarch64Decoder.Mnemonic.RET, x30))
                }
                else -> add(100, 0xd65f03c0.toInt(), insn(100,
                    Aarch64Decoder.Mnemonic.RET, x30))
            }
        }
        val end = words.keys.maxOrNull()!! + 4
        val bytes = ByteArray(192).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val report = try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.ATOMIC_FLAGS), emptyList(),
                listOf(window(CodeMemberRelationId.ATOMIC_FLAGS, "copy_seccomp", 64, end)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        assertEquals(words.getValue(pcBits), encodedWordLe, variant.name)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get(), variant.name)
        return report
    }

    private fun atomicWitness(displacement: Long = 88L, currentReads: Int = 1,
        mismatchedMrs: Boolean = false, mismatchedLdr: Boolean = false,
        unknownLdrBase: Boolean = false, endBeforeRet: Boolean = false,
        stateChangeLimit: Int = CodeFixedBudgets.STATE_CHANGE_LIMIT): CodeAtomicFlagsWitness {
        require(currentReads in 0..2)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w9 = reg(9, Aarch64Decoder.Width.W32)
        val x10 = reg(10, Aarch64Decoder.Width.X64)
        val w11 = reg(11, Aarch64Decoder.Width.W32)
        val x18 = reg(18, Aarch64Decoder.Width.X64)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun memory(base: Aarch64Decoder.Register, offset: Long = 0) = Aarch64Decoder.Memory(
            base, null, offset, Aarch64Decoder.Addressing.OFFSET, false)
        val instructions = linkedMapOf<Long, EncodedInstruction>()
        fun add(pc: Long, word: Int, instruction: Aarch64Decoder.Instruction) {
            instructions[pc] = EncodedInstruction(word, instruction)
        }
        add(64, 0xd5384114.toInt(), if (mismatchedMrs) mrs(64, x21) else mrs(64, x20))
        add(68, 0xaa0003f3.toInt(), insn(68, Aarch64Decoder.Mnemonic.MOV, x19, x0))
        var pc = 72L
        val rawDisplacement = displacement.takeIf { it in 0L..4088L && it % 8L == 0L } ?: 0L
        fun ldrWord(base: Int, offset: Long) = (0xf9400000L or
            (offset / 8L shl 10) or (base.toLong() shl 5) or 9L).toInt()
        val loadBase = when {
            unknownLdrBase -> x18
            currentReads == 0 -> x19
            else -> x20
        }
        val rawLoadBase = if (mismatchedLdr) x18 else loadBase
        add(pc, ldrWord(rawLoadBase.number(), rawDisplacement), insn(pc,
            Aarch64Decoder.Mnemonic.LDR, x9, memory(loadBase, displacement)))
        pc += 4
        if (currentReads == 2) {
            add(pc, ldrWord(x20.number(), rawDisplacement), insn(pc,
                Aarch64Decoder.Mnemonic.LDR, x9, memory(x20, displacement)))
            pc += 4
        }
        val testPc = pc
        val retPc = testPc + 24
        add(testPc, (0x36000000L or (6L shl 5) or 9L).toInt(), insn(testPc,
            Aarch64Decoder.Mnemonic.TBZ, w9, Aarch64Decoder.Immediate(0),
            Aarch64Decoder.PcTarget(retPc)))
        val addPc = testPc + 4
        val rawAddDisplacement = displacement.takeIf { it in 0L..0xfffL } ?: 0L
        add(addPc, (0x91000000L or (rawAddDisplacement shl 10) or
            (19L shl 5) or 9L).toInt(), insn(addPc, Aarch64Decoder.Mnemonic.ADD,
            x9, x19, Aarch64Decoder.Immediate(displacement)))
        val ldxrPc = addPc + 4
        add(ldxrPc, 0xc85f7d2a.toInt(), insn(ldxrPc, Aarch64Decoder.Mnemonic.LDXR,
            x10, memory(x9)))
        add(ldxrPc + 4, 0xb240014a.toInt(), insn(ldxrPc + 4,
            Aarch64Decoder.Mnemonic.ORR, x10, x10, Aarch64Decoder.Immediate(1)))
        add(ldxrPc + 8, 0xc80b7d2a.toInt(), insn(ldxrPc + 8,
            Aarch64Decoder.Mnemonic.STXR, w11, x10, memory(x9)))
        add(ldxrPc + 12, 0x35ffffab.toInt(), insn(ldxrPc + 12,
            Aarch64Decoder.Mnemonic.CBNZ, w11, Aarch64Decoder.PcTarget(ldxrPc)))
        add(retPc, 0xd65f03c0.toInt(), insn(retPc, Aarch64Decoder.Mnemonic.RET, x30))
        val end = if (endBeforeRet) retPc else retPc + 4
        val ledger = CodeFixedBudgetLedger(stateChangeLimit = stateChangeLimit)
        val graph = CodeControlFlow.buildFixedPoint(64, end, 64, ledger) { recordPc, imageOffset ->
            val encoded = instructions.getValue(recordPc)
            CodeDecoderProjection.project(encoded.word, recordPc, imageOffset,
                Aarch64Decoder.Step.Decoded(encoded.instruction))
        }
        return CodeTaskDataflow.analyzeAtomicFlags(graph, 64, ledger, {}).witness
    }

    private fun tasksCorpus(
        displacement: Long = 0x400,
        firstLoadWord: Int? = null,
        secondLoadWord: Int? = null,
        firstStoreWord: Int = strX64(value = 9, base = 8, displacement = 8),
        firstStoreValue: Int = 9,
        firstStoreBase: Int = 8,
        firstStoreDisplacement: Long = 8,
        secondStoreWord: Int = strX64(value = 8, base = 9, displacement = 0),
        secondStoreValue: Int = 8,
        secondStoreBase: Int = 9,
        secondStoreDisplacement: Long = 0,
    ): Map<Long, EncodedInstruction> {
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        fun x(number: Int) = reg(number, Aarch64Decoder.Width.X64)
        fun memory(base: Int, offset: Long) = Aarch64Decoder.Memory(x(base), null, offset,
            Aarch64Decoder.Addressing.OFFSET, false)
        return linkedMapOf(
            64L to encoded(firstLoadWord ?: ldrX64(value = 8, base = 0,
                displacement = displacement),
                insn(64, Aarch64Decoder.Mnemonic.LDR, x8, memory(0, displacement))),
            68L to encoded(secondLoadWord ?: ldrX64(value = 9, base = 0,
                displacement = Math.addExact(displacement, 8L)),
                insn(68, Aarch64Decoder.Mnemonic.LDR, x9, memory(0, displacement + 8))),
            72L to encoded(firstStoreWord, insn(72, Aarch64Decoder.Mnemonic.STR,
                x(firstStoreValue), memory(firstStoreBase, firstStoreDisplacement))),
            76L to encoded(secondStoreWord, insn(76, Aarch64Decoder.Mnemonic.STR,
                x(secondStoreValue), memory(secondStoreBase, secondStoreDisplacement))),
            80L to encoded(0xd65f03c0.toInt(),
                insn(80, Aarch64Decoder.Mnemonic.RET, x30)),
        )
    }

    private fun ldrX64(value: Int, base: Int, displacement: Long): Int {
        require(displacement >= 0 && displacement % 8L == 0L)
        val scaled = displacement / 8L
        require(scaled <= 0xfffL)
        return (0xf9400000L or (scaled shl 10) or (base.toLong() shl 5) or
            value.toLong()).toInt()
    }

    private fun strX64(value: Int, base: Int, displacement: Long): Int {
        require(displacement >= 0 && displacement % 8L == 0L)
        val scaled = displacement / 8L
        require(scaled <= 0xfffL)
        return (0xf9000000L or (scaled shl 10) or (base.toLong() shl 5) or
            value.toLong()).toInt()
    }

    private fun movX64(destination: Int, source: Int): Int =
        (0xaa0003e0L or (source.toLong() shl 16) or destination.toLong()).toInt()

    private fun runTasksCorpus(instructions: Map<Long, EncodedInstruction>,
        windowEnd: Long = 84): CodeMemberRelationReport {
        val byteCount = maxOf(256, Math.toIntExact(windowEnd + 64))
        val bytes = ByteArray(byteCount).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0),
            UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        return try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.TASKS), emptyList(),
                listOf(window(CodeMemberRelationId.TASKS, "__unhash_process", 64, windowEnd)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val expected = instructions.getValue(pcBits)
                        assertEquals(expected.word, encodedWordLe,
                            "raw word at unsigned pc ${pcBits.toULong()}")
                        return Aarch64Decoder.Step.Decoded(expected.instruction)
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>,
                outcome.toString())
            (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        } finally {
            owner.close()
            assertEquals(1, closes.get())
        }
    }

    private fun assertTasksIncomplete(report: CodeMemberRelationReport,
        diagnostic: String) {
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeMemberRelationId.TASKS, relation.id())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertTrue(relation.diagnostics().any { it.message() == diagnostic },
            relation.toString())
    }

    private fun runCredCorpus(instructions: Map<Long, EncodedInstruction>, commitEnd: Long,
        prepareStart: Long, prepareEnd: Long): CodeMemberRelationReport {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { (pc, item) -> putInt(pc.toInt(), item.word) }
            }
        }
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.CRED),
            emptyList(), listOf(window(CodeMemberRelationId.CRED, "commit_creds", 64, commitEnd),
                window(CodeMemberRelationId.CRED, "prepare_creds", prepareStart, prepareEnd)), null)
        val report: CodeMemberRelationReport
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                            val expected = instructions[pcBits] ?: return Aarch64Decoder.Step.Undecoded()
                            assertEquals(expected.word, encodedWordLe, "raw word at unsigned pc ${pcBits.toULong()}")
                            return Aarch64Decoder.Step.Decoded(expected.instruction)
                        }
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        } finally { owner.close() }
        assertEquals(1, closes.get())
        return report
    }

    private fun embeddedRows(names: List<String>, addresses: LongArray): ByteArray {
        require(names.size == addresses.size)
        val bytes = ByteArray(4096)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, bytes.size.toLong())
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, names.size)
        var cursor = 72
        for (name in names) {
            val encodedName = name.toByteArray(Charsets.US_ASCII)
            bytes[cursor++] = encodedName.size.toByte()
            encodedName.copyInto(bytes, cursor)
            cursor += encodedName.size
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0)
        val tokenAt = (markerAt + 4 + 7) and -8
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in offsets.indices) {
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in offsets.indices) buffer.putShort(indexAt + index * 2,
            offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        addresses.forEachIndexed { index, address -> buffer.putLong(addressAt + index * 8, address) }
        return bytes
    }

    private fun commCoordinateDiagnostic(addresses: LongArray,
        bindings: List<CodeSymbolBinding>, mapping: Long = 0,
        callerStart: Long? = 2048): String {
        val bytes = embeddedRows(listOf("T_text", "Tbpf_get_current_comm", "Tafter_comm",
            "Tstrscpy_pad", "T_end"), addresses)
        val words = intArrayOf(0xd5384108.toInt(), 0x9120c108.toInt(),
            0xaa0803e1.toInt(), 0x9400000d.toInt())
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            words.forEachIndexed { index, word -> putInt(2048 + index * 4, word) }
        }
        val parsedNames = ArrayList<String>()
        val parserState = EmbeddedKallsymsParser.walk(EmbeddedImage(object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(ByteBuffer.wrap(
                bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
        }, bytes.size.toLong(), bytes.size.toLong(), Endianness.LITTLE,
            DetectedFormat.ARM64_IMAGE, emptyList()), SourceKind.ARM64_IMAGE,
            OperationCheckpoint()) { parsedNames += it.name }.state
        assertEquals(SourceState.READY, parserState, parsedNames.toString())
        assertTrue(parsedNames.containsAll(listOf("_text", "bpf_get_current_comm", "strscpy_pad")),
            parsedNames.toString())
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        return try {
            val windows = if (callerStart == null) emptyList() else listOf(window(
                CodeMemberRelationId.COMM, "bpf_get_current_comm", callerStart, callerStart + 16))
            val query = CodeMemberRelationQuery(UInt64.fromBits(mapping),
                EnumSet.of(CodeMemberRelationId.COMM), bindings,
                windows,
                "same prepared Image fixture")
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                        Aarch64Decoder.Step.Undecoded()
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                }) }) as ExtractionOutcome.Completed<CodeMemberRelationReport>
            outcome.report().relations().single().diagnostics().single().message()
        } finally { owner.close() }
    }

    private fun commEmbeddedTargetFixture(names: List<String>, addresses: LongArray,
        bindings: List<CodeSymbolBinding>): CodeMemberRelationResult {
        val bytes = embeddedRows(names, addresses)
        val words = linkedMapOf(2048L to 0xd5384108.toInt(),
            2052L to 0x911e4101.toInt(), 2056L to 0xd503245f.toInt(),
            2060L to 0x9400001d.toInt())
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            words.forEach { (pc, word) -> putInt(pc.toInt(), word) }
        }
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            2048L to mrs(2048, x8),
            2052L to insn(2052, Aarch64Decoder.Mnemonic.ADD, x1, x8,
                Aarch64Decoder.Immediate(0x790)),
            2056L to insn(2056, Aarch64Decoder.Mnemonic.BTI),
            2060L to insn(2060, Aarch64Decoder.Mnemonic.BL,
                Aarch64Decoder.PcTarget(2176)))
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        return try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.COMM), bindings,
                listOf(window(CodeMemberRelationId.COMM, "bpf_get_current_comm", 2048, 2064)),
                "same prepared Image fixture")
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        assertEquals(words.getValue(pcBits), encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                }) }) as ExtractionOutcome.Completed<CodeMemberRelationReport>
            outcome.report().relations().single()
        } finally { owner.close() }
    }

    private data class SeccompFixture(
        val outcome: ExtractionOutcome<CodeMemberRelationReport>,
        val owner: PreparedResources,
        val decoderCloses: AtomicInteger,
    )

    private fun seccompFixture(records: List<Pair<Int, Aarch64Decoder.Instruction?>>,
        windowEnd: Long = 64L + records.size * 4L): SeccompFixture {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                records.forEachIndexed { index, record -> putInt(64 + index * 4, record.first) }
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
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.SECCOMP), emptyList(),
            listOf(window(CodeMemberRelationId.SECCOMP, "prctl_get_seccomp", 64, windowEnd)), null)
        val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
            Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    val record = records[((pcBits - 64) / 4).toInt()]
                    assertEquals(record.first, encodedWordLe)
                    return record.second?.let(Aarch64Decoder.Step::Decoded)
                        ?: Aarch64Decoder.Step.Undecoded()
                }
                override fun close(): Aarch64Decoder.CloseResult {
                    closes.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            }) })
        return SeccompFixture(outcome, owner, closes)
    }


    private fun window(name: String, start: Long, end: Long) = window(
        CodeMemberRelationId.CRED, name, start, end)

    private fun window(id: CodeMemberRelationId, name: String, start: Long, end: Long) = CodeFunctionWindow(
        id, name, UInt64.fromBits(start), UInt64.fromBits(end),
        SymbolAddressCoordinate.TEXT_RELATIVE)

    private fun reg(number: Int, width: Aarch64Decoder.Width) = Aarch64Decoder.Register.plain(
        number, width, Aarch64Decoder.Role.GENERAL)

    private fun mrs(pc: Long, destination: Aarch64Decoder.Register) =
        Aarch64Decoder.Instruction(pc, Aarch64Decoder.Mnemonic.MRS, listOf(destination,
            Aarch64Decoder.SystemRegister(Aarch64Decoder.SystemRegisterName.SP_EL0)))

    private fun mem(base: Aarch64Decoder.Register) = Aarch64Decoder.Memory(base, null, 0,
        Aarch64Decoder.Addressing.OFFSET, false)

    private fun insn(pc: Long, mnemonic: Aarch64Decoder.Mnemonic,
        vararg operands: Aarch64Decoder.Operand) = Aarch64Decoder.Instruction(pc, mnemonic, operands.toList())

    @Test fun taskBlocksOnRtMutexStoreProducesDynamicPiBlockedOnOffset() {
        val run = runPiBlockedOn(listOf(piStore(64, 0x780), ret(68)))
        val report = run.report
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
        assertTrue(relation.usable(), relation.toString())
        val candidate = relation.candidates().single()
        assertEquals(0x780L, candidate.byteOffset().toBits())
        val observation = candidate.observations().single()
        assertEquals(CodeAccessObservation.Direction.WRITE, observation.direction())
        assertEquals(8, observation.accessWidthBytes())
        assertEquals("ENTRY_X2@40", observation.taskBaseOrigin())
        assertEquals(CodeMemberRelationRecipes.PI_BLOCKED_ON_ACCESS_ROLE,
            observation.accessRole())
        assertEquals(listOf("task_blocks_on_rt_mutex.entry_x2_task",
            "task_blocks_on_rt_mutex.entry_x1_waiter",
            "task_blocks_on_rt_mutex.store_pi_blocked_on"),
            candidate.numericProof().corroboratingSites())
        assertEquals(1, run.decoderCloses)
    }

    @Test fun piBlockedOnRejectsX1OverwriteCallAndOneSidedJoinLineage() {
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x3 = reg(3, Aarch64Decoder.Width.X64)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val cases = listOf(
            listOf(PiInstruction(64, 0xaa0303e1.toInt(),
                insn(64, Aarch64Decoder.Mnemonic.MOV, x1, x3)),
                piStore(68, 8), ret(72)),
            listOf(PiInstruction(64, 0x94000010.toInt(),
                insn(64, Aarch64Decoder.Mnemonic.BL, Aarch64Decoder.PcTarget(128))),
                piStore(68, 8), ret(72)),
            listOf(PiInstruction(64, 0xb4000060.toInt(),
                    insn(64, Aarch64Decoder.Mnemonic.CBZ, x0,
                        Aarch64Decoder.PcTarget(76))),
                PiInstruction(68, 0xaa0303e1.toInt(),
                    insn(68, Aarch64Decoder.Mnemonic.MOV, x1, x3)),
                PiInstruction(72, 0x14000002,
                    insn(72, Aarch64Decoder.Mnemonic.B, Aarch64Decoder.PcTarget(80))),
                PiInstruction(76, 0xd503245f.toInt(),
                    insn(76, Aarch64Decoder.Mnemonic.BTI)),
                piStore(80, 8), ret(84)),
        )
        cases.forEach { instructions ->
            assertPiInsufficient(runPiBlockedOn(instructions),
                "code_member_relation.pi_blocked_on_waiter_lineage_incomplete")
        }
    }

    @Test fun piBlockedOnRejectsDerivedX2AndRawTypedContradiction() {
        val x2 = reg(2, Aarch64Decoder.Width.X64)
        val derived = runPiBlockedOn(listOf(
            PiInstruction(64, 0x91002042.toInt(),
                insn(64, Aarch64Decoder.Mnemonic.ADD, x2, x2,
                    Aarch64Decoder.Immediate(8))),
            piStore(68, 8), ret(72)))
        assertPiInsufficient(derived,
            "code_member_relation.pi_blocked_on_direct_x2_required")

        val contradictory = runPiBlockedOn(listOf(piStore(64, 8,
            typedDisplacement = 16), ret(68)))
        assertPiInsufficient(contradictory,
            "code_member_relation.pi_blocked_on_raw_typed_contradictory")
    }

    @Test fun piBlockedOnIgnoresNonTargetStoreButRejectsDuplicateWitness() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val nonTarget = PiInstruction(64, 0xf9000020.toInt(),
            insn(64, Aarch64Decoder.Mnemonic.STR, x0,
                Aarch64Decoder.Memory(x1, null, 0,
                    Aarch64Decoder.Addressing.OFFSET, false)))
        val accepted = runPiBlockedOn(listOf(nonTarget, piStore(68, 8), ret(72)))
        assertEquals(CodeRelationTerminal.COMPLETE, accepted.report.terminal())
        val matched = accepted.report.relations().single()
        assertEquals(CodeRelationStatus.MATCH, matched.status(), matched.toString())
        assertEquals(8L, matched.candidates().single().byteOffset().toBits())
        assertTrue(matched.usable())
        assertEquals(1, accepted.decoderCloses)

        val duplicate = runPiBlockedOn(listOf(piStore(64, 8), piStore(68, 8), ret(72)))
        assertPiInsufficient(duplicate,
            "code_member_relation.pi_blocked_on_store_not_unique")
    }

    @Test fun piBlockedOnReportsTwoIndependentCompleteDisplacementsAsAmbiguous() {
        val run = runPiBlockedOn(listOf(piStore(64, 8), piStore(68, 16), ret(72)))
        val report = run.report
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.AMBIGUOUS, relation.status(), relation.toString())
        assertEquals(listOf(8L, 16L), relation.candidates().map { it.byteOffset().toBits() })
        assertTrue(!relation.usable())
        assertTrue(relation.diagnostics().isEmpty())
        assertEquals(1, run.decoderCloses)
    }

    @Test fun piBlockedOnAcceptsOnlyUnsignedScaledStoreDisplacementBoundaries() {
        listOf(0L, 8L, 0x7ff8L).forEach { displacement ->
            val run = runPiBlockedOn(listOf(piStore(64, displacement), ret(68)))
            val relation = run.report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, run.report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status(), relation.toString())
            assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
            assertTrue(relation.usable())
            assertEquals(1, run.decoderCloses)
        }
        listOf(1L to 0L, 0x8000L to 0x7ff8L).forEach { (typed, raw) ->
            assertPiInsufficient(runPiBlockedOn(listOf(
                piStore(64, raw, typedDisplacement = typed), ret(68))),
                "code_member_relation.pi_blocked_on_raw_typed_contradictory")
        }
    }

    @Test fun piBlockedOnCroppedWindowCannotDeliverAUsableCandidateAndClosesDecoder() {
        val run = runPiBlockedOn(listOf(piStore(64, 8)))
        val relation = run.report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, run.report.terminal(), run.report.toString())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable())
        assertEquals("code_member_relation.pi_blocked_on_witness_incomplete",
            relation.diagnostics().first().message())
        assertTrue(relation.diagnostics().any {
            it.message() == "task_blocks_on_rt_mutex:successor_out_of_window"
        }, relation.diagnostics().toString())
        assertEquals(1, run.decoderCloses)
    }

    private data class PiInstruction(val pc: Long, val word: Int,
        val decoded: Aarch64Decoder.Instruction)

    private data class PiRun(val report: CodeMemberRelationReport, val decoderCloses: Int)

    private fun piStore(pc: Long, displacement: Long,
        typedDisplacement: Long = displacement): PiInstruction {
        require(displacement % 8L == 0L && displacement in 0L..0x7ff8L)
        val word = (0xf9000000L or ((displacement / 8L) shl 10) or (2L shl 5) or 1L).toInt()
        return PiInstruction(pc, word, insn(pc, Aarch64Decoder.Mnemonic.STR,
            reg(1, Aarch64Decoder.Width.X64), Aarch64Decoder.Memory(
                reg(2, Aarch64Decoder.Width.X64), null, typedDisplacement,
                Aarch64Decoder.Addressing.OFFSET, false)))
    }

    private fun ret(pc: Long) = PiInstruction(pc, 0xd65f03c0.toInt(),
        insn(pc, Aarch64Decoder.Mnemonic.RET, reg(30, Aarch64Decoder.Width.X64)))

    private fun runPiBlockedOn(instructions: List<PiInstruction>, anchor: Long = 0): PiRun {
        require(instructions.isNotEmpty())
        require(instructions.map { it.pc } == instructions.map { it.pc }.sorted())
        val bytes = ByteArray(maxOf(512, instructions.last().pc.toInt() + 8)).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                instructions.forEach { putInt(it.pc.toInt() + anchor.toInt(), it.word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val byPc = instructions.associateBy { it.pc }
        val closes = AtomicInteger()
        return try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(anchor),
                EnumSet.of(CodeMemberRelationId.PI_BLOCKED_ON), emptyList(),
                listOf(window(CodeMemberRelationId.PI_BLOCKED_ON,
                    "task_blocks_on_rt_mutex", instructions.first().pc,
                    instructions.last().pc + 4)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val item = byPc.getValue(pcBits)
                        assertEquals(item.word, encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(item.decoded)
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            assertTrue(outcome is ExtractionOutcome.Completed<CodeMemberRelationReport>,
                outcome.toString())
            PiRun((outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report(),
                closes.get())
        } finally { owner.close() }
    }

    private fun assertPiInsufficient(run: PiRun, diagnosticMessage: String) {
        val relation = run.report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, run.report.terminal(), run.report.toString())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            relation.toString())
        assertTrue(relation.candidates().isEmpty(), relation.toString())
        assertTrue(!relation.usable(), relation.toString())
        assertEquals(diagnosticMessage, relation.diagnostics().single().message())
        assertEquals(1, run.decoderCloses)
    }


    @Test fun piBlockedOnReadsAtTheSharedNonzeroQueryAnchor() {
        val run = runPiBlockedOn(listOf(piStore(64, 8), ret(68)), anchor = 16)
        val result = run.report.relations().single()
        assertTrue(result.usable(), result.toString())
        assertEquals(UInt64.fromBits(16), result.textImageOffsetEvidence().orElseThrow())
        val observation = result.candidates().single().observations().single()
        assertEquals(64, observation.textRelativePc().toBits())
        assertEquals(80, observation.imageOffset().toBits())
        assertEquals(1, run.decoderCloses)
    }

    @Test fun piLockRecipeUsesEntryX0DynamicAddAndW32CasaAcquire() {
        val displacement = 0x2a0L
        val words = intArrayOf(0x910a8008.toInt(), 0x88e17d02.toInt(), 0xd65f03c0.toInt())
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val w2 = reg(2, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            words[0] to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(displacement)),
            words[1] to insn(68, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
            words[2] to insn(72, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val decodes = AtomicInteger()
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    decodes.incrementAndGet()
                    return decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                }
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PI_LOCK), emptyList(), listOf(window(
                CodeMemberRelationId.PI_LOCK, "rt_mutex_adjust_prio_chain", 64, 76)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            val candidate = relation.candidates().single()
            assertEquals(displacement, candidate.byteOffset().toBits())
            assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape())
            assertEquals(CodeSemanticConfidence.MEDIUM, candidate.semanticConfidence())
            assertEquals(listOf("rt_mutex_adjust_prio_chain.entry_x0",
                "rt_mutex_adjust_prio_chain.add_pi_lock",
                "rt_mutex_adjust_prio_chain.casa_acquire"),
                candidate.numericProof().corroboratingSites())
            val access = candidate.observations().single()
            assertEquals(CodeAccessObservation.Direction.READ_WRITE, access.direction())
            assertEquals(4, access.accessWidthBytes())
            assertEquals(68L, access.textRelativePc().toBits())
            assertEquals("ENTRY_X0@40", access.taskBaseOrigin())
            assertEquals(listOf(words[0], words[1]), access.encodedWordsLe())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.ADD,
                Aarch64Instruction.Mnemonic.CASA),
                access.instructionChain().map { it.mnemonic() })
            assertEquals(3, decodes.get())
        } finally { owner.close() }
    }

    @Test fun piLockRejectsEarlierReachableShiftedAddBeforeValidAtomicSite() {
        val words = intArrayOf(0x91400409.toInt(), 0x910a8008.toInt(),
            0x88e17d02.toInt(), 0xd65f03c0.toInt())
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val w2 = reg(2, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            words[0] to insn(64, Aarch64Decoder.Mnemonic.ADD, x9, x0,
                Aarch64Decoder.Immediate(4096)),
            words[1] to insn(68, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(0x2a0)),
            words[2] to insn(72, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
            words[3] to insn(76, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val closes = AtomicInteger()
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                        ?: Aarch64Decoder.Step.Undecoded()
                override fun close(): Aarch64Decoder.CloseResult {
                    closes.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            })
        }
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PI_LOCK), emptyList(), listOf(window(
                CodeMemberRelationId.PI_LOCK, "rt_mutex_adjust_prio_chain", 64, 80)), null)
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query, factory)
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertEquals(emptyList<CodeMemberRelationCandidate>(), relation.candidates())
            assertTrue(!relation.usable())
            val diagnostic = relation.diagnostics().single()
            assertEquals("code_member_relation.pi_lock_add_sub_immediate_unsupported",
                diagnostic.code().value())
            assertEquals("code_member_relation.pi_lock_add_sub_immediate_unsupported",
                diagnostic.message())
        } finally { owner.close() }
        assertEquals(1, closes.get())
    }

    @Test fun piLockAcceptsUnshiftedImmediateBoundariesZeroOneAndMax() {
        for (displacement in listOf(0L, 1L, 4095L)) {
            val add = 0x91000008L.or(displacement shl 10).toInt()
            val words = intArrayOf(add, 0x88e17d02.toInt(), 0xd65f03c0.toInt())
            val x0 = reg(0, Aarch64Decoder.Width.X64)
            val x8 = reg(8, Aarch64Decoder.Width.X64)
            val decoded = mapOf(
                64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                    Aarch64Decoder.Immediate(displacement)),
                68L to insn(68, Aarch64Decoder.Mnemonic.CASA,
                    reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
                72L to insn(72, Aarch64Decoder.Mnemonic.RET,
                    reg(30, Aarch64Decoder.Width.X64)),
            )
            val report = piLockReport(words, decoded)
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), "D=$displacement")
            assertEquals(CodeRelationStatus.MATCH, relation.status(), "D=$displacement")
            assertTrue(relation.usable(), "D=$displacement")
            assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
        }
    }

    @Test fun piLockRejectsMaxPlusOneBecauseItHasNoUnshiftedImm12Encoding() {
        val words = intArrayOf(0x91000008.toInt(), 0x88e17d02.toInt(), 0xd65f03c0.toInt())
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(4096)),
            68L to insn(68, Aarch64Decoder.Mnemonic.CASA,
                reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
            72L to insn(72, Aarch64Decoder.Mnemonic.RET,
                reg(30, Aarch64Decoder.Width.X64)),
        )
        assertPiLockInsufficient(piLockReport(words, decoded),
            "code_member_relation.pi_lock_atomic_site_missing")
    }

    @Test fun piLockRejectsSelectedShiftedAndReservedAddImmediateEncodings() {
        for (rawAdd in listOf(0x91400408.toInt(), 0x91800408.toInt())) {
            val words = intArrayOf(rawAdd, 0x88e17d02.toInt(), 0xd65f03c0.toInt())
            val x0 = reg(0, Aarch64Decoder.Width.X64)
            val x8 = reg(8, Aarch64Decoder.Width.X64)
            val decoded = mapOf(
                64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                    Aarch64Decoder.Immediate(4096)),
                68L to insn(68, Aarch64Decoder.Mnemonic.CASA,
                    reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
                72L to insn(72, Aarch64Decoder.Mnemonic.RET,
                    reg(30, Aarch64Decoder.Width.X64)),
            )
            assertPiLockInsufficient(piLockReport(words, decoded),
                "code_member_relation.pi_lock_add_sub_immediate_unsupported")
        }
    }

    @Test fun piLockRejectsEarlierReachableShiftedAndReservedSubImmediateEncodings() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x9 = reg(9, Aarch64Decoder.Width.X64)
        val cases = listOf(
            0xd1400409.toInt() to 4096L,
            0xd1800409.toInt() to 1L,
        )
        for ((rawSub, typedImmediate) in cases) {
            val words = intArrayOf(rawSub, 0x910a8008.toInt(), 0x88e17d02.toInt(),
                0xd65f03c0.toInt())
            val decoded = mapOf(
                64L to insn(64, Aarch64Decoder.Mnemonic.SUB, x9, x0,
                    Aarch64Decoder.Immediate(typedImmediate)),
                68L to insn(68, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                    Aarch64Decoder.Immediate(0x2a0)),
                72L to insn(72, Aarch64Decoder.Mnemonic.CASA,
                    reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
                76L to insn(76, Aarch64Decoder.Mnemonic.RET,
                    reg(30, Aarch64Decoder.Width.X64)),
            )
            assertPiLockInsufficient(piLockReport(words, decoded),
                "code_member_relation.pi_lock_add_sub_immediate_unsupported")
        }
    }

    @Test fun piLockRejectsCasaRawTypedWidthRegisterAndBaseMismatches() {
        val rawWords = intArrayOf(0x91000408.toInt(), 0x88e17d02.toInt(),
            0xd65f03c0.toInt())
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val add = insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
            Aarch64Decoder.Immediate(1))
        val ret = insn(72, Aarch64Decoder.Mnemonic.RET,
            reg(30, Aarch64Decoder.Width.X64))
        val invalidCasa = listOf(
            insn(68, Aarch64Decoder.Mnemonic.CASA, reg(1, Aarch64Decoder.Width.X64),
                reg(2, Aarch64Decoder.Width.X64), mem(x8)),
            insn(68, Aarch64Decoder.Mnemonic.CASA, reg(3, Aarch64Decoder.Width.W32),
                reg(2, Aarch64Decoder.Width.W32), mem(x8)),
            insn(68, Aarch64Decoder.Mnemonic.CASA, reg(1, Aarch64Decoder.Width.W32),
                reg(2, Aarch64Decoder.Width.W32), mem(reg(9, Aarch64Decoder.Width.X64))),
        )
        for (casa in invalidCasa) assertPiLockInsufficient(piLockReport(rawWords,
            mapOf(64L to add, 68L to casa, 72L to ret)),
            "code_member_relation.pi_lock_atomic_site_missing")
    }

    @Test fun piLockRejectsRawCasaRegisterMismatchFromKernelScanEntry() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val words = intArrayOf(0x91000408.toInt(), 0x88e37d02.toInt(),
            0xd65f03c0.toInt())
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(1)),
            68L to insn(68, Aarch64Decoder.Mnemonic.CASA,
                reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
            72L to insn(72, Aarch64Decoder.Mnemonic.RET,
                reg(30, Aarch64Decoder.Width.X64)),
        )
        assertPiLockInsufficient(piLockReport(words, decoded),
            "code_member_relation.pi_lock_atomic_site_missing")
    }

    @Test fun piLockRejectsMissingDuplicateAndConflictingAtomicSites() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val w2 = reg(2, Aarch64Decoder.Width.W32)
        val ret = { pc: Long -> insn(pc, Aarch64Decoder.Mnemonic.RET,
            reg(30, Aarch64Decoder.Width.X64)) }

        assertPiLockInsufficient(piLockReport(
            intArrayOf(0x91000408.toInt(), 0xd65f03c0.toInt()),
            mapOf(64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(1)), 68L to ret(68))),
            "code_member_relation.pi_lock_atomic_site_missing")

        assertPiLockInsufficient(piLockReport(
            intArrayOf(0x91000408.toInt(), 0x88e17d02.toInt(),
                0x88e17d02.toInt(), 0xd65f03c0.toInt()),
            mapOf(64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(1)),
                68L to insn(68, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
                72L to insn(72, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
                76L to ret(76))),
            "code_member_relation.pi_lock_atomic_site_ambiguous")

        assertPiLockInsufficient(piLockReport(
            intArrayOf(0x91000408.toInt(), 0x88e17d02.toInt(), 0x91000808.toInt(),
                0x88e17d02.toInt(), 0xd65f03c0.toInt()),
            mapOf(64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(1)),
                68L to insn(68, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
                72L to insn(72, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                    Aarch64Decoder.Immediate(2)),
                76L to insn(76, Aarch64Decoder.Mnemonic.CASA, w1, w2, mem(x8)),
                80L to ret(80))),
            "code_member_relation.pi_lock_displacement_ambiguous")
    }

    @Test fun piLockRejectsAddressNotDerivedFromEntryX0() {
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val words = intArrayOf(0x91000428.toInt(), 0x88e17d02.toInt(),
            0xd65f03c0.toInt())
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.ADD, x8, x1,
                Aarch64Decoder.Immediate(1)),
            68L to insn(68, Aarch64Decoder.Mnemonic.CASA,
                reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
            72L to insn(72, Aarch64Decoder.Mnemonic.RET,
                reg(30, Aarch64Decoder.Width.X64)),
        )
        assertPiLockInsufficient(piLockReport(words, decoded),
            "code_member_relation.pi_lock_atomic_site_missing")
    }

    @Test fun piLockRejectsConflictingCfgJoinBeforeCasa() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val words = intArrayOf(0xb4000061.toInt(), 0x91000408.toInt(), 0x14000002,
            0x91000808.toInt(), 0x88e17d02.toInt(), 0xd65f03c0.toInt())
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.CBZ, x1,
                Aarch64Decoder.PcTarget(76)),
            68L to insn(68, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(1)),
            72L to insn(72, Aarch64Decoder.Mnemonic.B, Aarch64Decoder.PcTarget(80)),
            76L to insn(76, Aarch64Decoder.Mnemonic.ADD, x8, x0,
                Aarch64Decoder.Immediate(2)),
            80L to insn(80, Aarch64Decoder.Mnemonic.CASA,
                reg(1, Aarch64Decoder.Width.W32), reg(2, Aarch64Decoder.Width.W32), mem(x8)),
            84L to insn(84, Aarch64Decoder.Mnemonic.RET,
                reg(30, Aarch64Decoder.Width.X64)),
        )
        val report = piLockReport(words, decoded)
        assertPiLockInsufficient(report, "code_member_relation.pi_lock_atomic_site_missing")
        assertTrue(report.relations().single().diagnostics().any {
            it.message().contains("join_conflict")
        }, report.toString())
    }

    @Test fun piLockReportsNodeBudgetWithoutPublishingCandidate() {
        val count = 4_097
        val words = IntArray(count) { 0xd503245f.toInt() }
        val decoded = (0 until count).associate { index ->
            val pc = 64L + index * 4L
            pc to insn(pc, Aarch64Decoder.Mnemonic.BTI)
        }
        val report = piLockReport(words, decoded)
        assertPiLockInsufficient(report, "code_member_relation.pi_lock_atomic_site_missing")
        assertTrue(report.relations().single().diagnostics().any {
            it.message().contains("node_budget")
        }, report.toString())
    }

    private fun piLockReport(words: IntArray,
        decoded: Map<Long, Aarch64Decoder.Instruction>): CodeMemberRelationReport {
        val codeEnd = 64 + words.size * 4
        val bytes = ByteArray(maxOf(256, codeEnd)).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4)
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                words.forEachIndexed { index, word -> putInt(64 + index * 4, word) }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(
                bytes.copyOfRange(offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) },
            emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val closes = AtomicInteger()
        val query = CodeMemberRelationQuery(UInt64.fromBits(0),
            EnumSet.of(CodeMemberRelationId.PI_LOCK), emptyList(), listOf(window(
                CodeMemberRelationId.PI_LOCK, "rt_mutex_adjust_prio_chain", 64,
                codeEnd.toLong())), null)
        val report: CodeMemberRelationReport
        try {
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int,
                            pcBits: Long): Aarch64Decoder.Step {
                            assertEquals(words[((pcBits - 64) / 4).toInt()], encodedWordLe)
                            return decoded[pcBits]?.let { Aarch64Decoder.Step.Decoded(it) }
                                ?: Aarch64Decoder.Step.Undecoded()
                        }
                        override fun close(): Aarch64Decoder.CloseResult {
                            closes.incrementAndGet()
                            return Aarch64Decoder.CloseResult.Closed()
                        }
                    })
                })
            report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        } finally { owner.close() }
        assertEquals(1, closes.get())
        return report
    }

    private fun assertPiLockInsufficient(report: CodeMemberRelationReport,
        primaryMessage: String) {
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal(), report.toString())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status(),
            report.toString())
        assertEquals(emptyList<CodeMemberRelationCandidate>(), relation.candidates())
        assertTrue(!relation.usable())
        assertEquals(primaryMessage, relation.diagnostics().first().message(), report.toString())
    }


    @Test fun schedTaskGroupUsesExactEntryX0StoreThroughCoordinator() {
        val displacement = 0x120L
        val storeWord = 0xf9009001.toInt()
        val retWord = 0xd65f03c0.toInt()
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                putInt(64, storeWord)
                putInt(68, retWord)
            }
        }
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val decoded = mapOf(
            64L to insn(64, Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                x0, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)),
            68L to insn(68, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val words = mapOf(64L to storeWord, 68L to retWord)
        val reads = AtomicInteger()
        val decodes = AtomicInteger()
        val closes = AtomicInteger()
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length ->
                if (offset in 64L..71L && length == 4) reads.incrementAndGet()
                ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                    offset.toInt() + length)).asReadOnlyBuffer())
            }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.SCHED_TASK_GROUP), emptyList(), listOf(window(
                    CodeMemberRelationId.SCHED_TASK_GROUP, "sched_change_group", 64, 72)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        decodes.incrementAndGet()
                        assertEquals(words.getValue(pcBits), encodedWordLe)
                        return Aarch64Decoder.Step.Decoded(decoded.getValue(pcBits))
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            val report = (outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            val candidate = relation.candidates().single()
            assertEquals(displacement, candidate.byteOffset().toBits())
            assertEquals(CodeAccessShape.MEMBER_VALUE, candidate.accessShape())
            assertEquals(CodeSemanticConfidence.MEDIUM, candidate.semanticConfidence())
            val observation = candidate.observations().single()
            assertEquals(CodeAccessObservation.Direction.WRITE, observation.direction())
            assertEquals(8, observation.accessWidthBytes())
            assertEquals("ENTRY_X0@40", observation.taskBaseOrigin())
            assertEquals(displacement, observation.effectiveDisplacement())
            assertEquals(listOf(storeWord), observation.encodedWordsLe())
            assertEquals(listOf(Aarch64Instruction.Mnemonic.STR),
                observation.instructionChain().map { it.mnemonic() })
            assertEquals(listOf("sched_change_group.pointer_store"),
                candidate.numericProof().corroboratingSites())
            assertEquals(2, reads.get())
            assertEquals(2, decodes.get())
            assertEquals(1, closes.get())
        } finally {
            owner.close()
        }
    }

    @Test fun p0SchedTaskGroupRejectsDerivedEntryX0StoreWithNamedDiagnostic() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val run = runSchedTaskGroup(listOf(
            0x91002000.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.ADD, x0, x0, Aarch64Decoder.Immediate(8))),
            0xf9009001.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                    x0, null, 0x120, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(72,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertTrue(!relation.usable())
        assertTrue(relation.candidates().isEmpty())
        assertEquals("code_member_relation.sched_task_group_entry_x0_unadjusted_required",
            relation.diagnostics().first().message())
        assertEquals(3, run.reads)
        assertEquals(3, run.decodes)
        assertEquals(1, run.closes)
    }

    @Test fun p0SchedTaskGroupCountsSecondSpEl0WriteBeforeChoosingWinner() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x2 = reg(2, Aarch64Decoder.Width.X64)
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val run = runSchedTaskGroup(listOf(
            0xf9009001.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                    x0, null, 0x120, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd5384108.toInt() to Aarch64Decoder.Step.Decoded(mrs(68, x8)),
            0xf9008102.toInt() to Aarch64Decoder.Step.Decoded(insn(72,
                Aarch64Decoder.Mnemonic.STR, x2, Aarch64Decoder.Memory(
                    x8, null, 0x100, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(76,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val report = (run.outcome as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val relation = report.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertTrue(!relation.usable())
        assertTrue(relation.candidates().isEmpty())
        assertEquals("code_member_relation.sched_task_group_unique_task_write_required",
            relation.diagnostics().first().message())
        assertEquals(4, run.reads)
        assertEquals(4, run.decodes)
        assertEquals(1, run.closes)
    }

    @Test fun p0SchedTaskGroupRejectsRawTypedStoreContradictionsAndAcceptsRt31OnlyAsXzr() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val contradictory = runSchedTaskGroup(listOf(
            0xf9009001.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                    x0, null, 0x128, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val contradictoryReport = (contradictory.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val rejected = contradictoryReport.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, contradictoryReport.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, rejected.status())
        assertTrue(rejected.candidates().isEmpty())
        assertTrue(rejected.diagnostics().any { it.message().contains("unknown_effect") })
        assertEquals(1, contradictory.closes)

        val xzr = Aarch64Decoder.Register.plain(31, Aarch64Decoder.Width.X64,
            Aarch64Decoder.Role.ZERO)
        val accepted = runSchedTaskGroup(listOf(
            0xf900041f.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.STR, xzr, Aarch64Decoder.Memory(
                    x0, null, 8, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val acceptedReport = (accepted.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val matched = acceptedReport.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, acceptedReport.terminal())
        assertEquals(CodeRelationStatus.MATCH, matched.status())
        assertTrue(matched.usable())
        assertEquals(8, matched.candidates().single().byteOffset().toBits())
        assertEquals(Aarch64Instruction.Role.ZERO, matched.candidates().single()
            .observations().single().instructionChain().single().operands()
            .filterIsInstance<Aarch64Instruction.Register>().single().role())
        assertEquals(1, accepted.closes)

        val wrongRt = runSchedTaskGroup(listOf(
            0xf900041f.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                    x0, null, 8, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val wrongRtReport = (wrongRt.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        assertEquals(CodeRelationTerminal.PARTIAL, wrongRtReport.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            wrongRtReport.relations().single().status())
        assertTrue(wrongRtReport.relations().single().candidates().isEmpty())
        assertEquals(1, wrongRt.closes)
    }

    @Test fun p0SchedTaskGroupDecoderFailureIsHardFailureAndClosesExactlyOnce() {
        val run = runSchedTaskGroup(listOf(
            0xf9009001.toInt() to Aarch64Decoder.Step.Failed(
                Aarch64Decoder.Failure.DECODE_FAILED),
        ))
        assertTrue(run.outcome is ExtractionOutcome.Failed<*>)
        val failed = run.outcome as ExtractionOutcome.Failed<*>
        assertEquals(FailureStage.NATIVE_INTEGRITY, failed.stage())
        assertEquals("code_member_relation.decoder_decode_failed",
            failed.failure().detailCode().value())
        assertEquals(1, run.reads)
        assertEquals(1, run.decodes)
        assertEquals(1, run.closes)
    }

    @Test fun schedTaskGroupScaledDisplacementBoundariesAndZeroCensusAreExact() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        for (displacement in listOf(0L, 8L, 0x7ff8L)) {
            val storeWord = (0xf9000001L or (displacement / 8L shl 10)).toInt()
            val run = runSchedTaskGroup(listOf(
                storeWord to Aarch64Decoder.Step.Decoded(insn(64,
                    Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                        x0, null, displacement, Aarch64Decoder.Addressing.OFFSET, false))),
                0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                    Aarch64Decoder.Mnemonic.RET, x30)),
            ))
            val report = (run.outcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.COMPLETE, report.terminal())
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertTrue(relation.usable())
            val candidate = relation.candidates().single()
            assertEquals(displacement, candidate.byteOffset().toBits())
            assertEquals(displacement,
                candidate.observations().single().effectiveDisplacement())
            assertEquals(listOf(storeWord),
                candidate.observations().single().encodedWordsLe())
            assertEquals(2, run.reads)
            assertEquals(2, run.decodes)
            assertEquals(1, run.closes)
        }

        for (invalidDisplacement in listOf(1L, 0x8000L)) {
            val run = runSchedTaskGroup(listOf(
                0xf9000001.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                    Aarch64Decoder.Mnemonic.STR, x1, Aarch64Decoder.Memory(
                        x0, null, invalidDisplacement, Aarch64Decoder.Addressing.OFFSET, false))),
                0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                    Aarch64Decoder.Mnemonic.RET, x30)),
            ))
            val report = (run.outcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertTrue(!relation.usable())
            assertTrue(relation.candidates().isEmpty())
            assertTrue(relation.diagnostics().any { it.message().contains("unknown_effect") })
            assertEquals(1, run.closes)
        }

        val zero = runSchedTaskGroup(listOf(
            0xd65f03c0.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.RET, x30)),
        ))
        val zeroReport = (zero.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val zeroRelation = zeroReport.relations().single()
        assertEquals(CodeRelationTerminal.COMPLETE, zeroReport.terminal())
        assertEquals(CodeRelationStatus.NO_MATCH, zeroRelation.status())
        assertTrue(!zeroRelation.usable())
        assertTrue(zeroRelation.candidates().isEmpty())
        assertTrue(zeroRelation.diagnostics().isEmpty())
        assertEquals(1, zero.reads)
        assertEquals(1, zero.decodes)
        assertEquals(1, zero.closes)
    }

    @Test fun schedTaskGroupReachabilityFrontiersRemainNamedAndUnusable() {
        val other = runSchedTaskGroup(listOf(
            0 to Aarch64Decoder.Step.Decoded(insn(64, Aarch64Decoder.Mnemonic.OTHER)),
        ))
        val undecoded = runSchedTaskGroup(listOf(
            0 to Aarch64Decoder.Step.Undecoded(),
        ))
        val cropped = runSchedTaskGroup(listOf(
            0x14000001 to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.B, Aarch64Decoder.PcTarget(68))),
        ))
        for ((run, diagnostic) in listOf(
            other to "sched_change_group:reachable_other",
            undecoded to "sched_change_group:reachable_undecoded",
            cropped to "sched_change_group:successor_out_of_window",
        )) {
            val report = (run.outcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertTrue(!relation.usable())
            assertTrue(relation.candidates().isEmpty())
            assertTrue(relation.diagnostics().any { it.message() == diagnostic },
                relation.diagnostics().toString())
            assertEquals(1, run.reads)
            assertEquals(1, run.decodes)
            assertEquals(1, run.closes)
        }
    }

    @Test fun schedTaskGroupExactCensusAcceptsGeneralBaseEdgesButRejectsSp() {
        val x2 = reg(2, Aarch64Decoder.Width.X64)
        val x29 = reg(29, Aarch64Decoder.Width.X64)
        for ((baseNumber, mrsWord, storeWord) in listOf(
            Triple(1, 0xd5384101.toInt(), 0xf9000422.toInt()),
            Triple(30, 0xd538411e.toInt(), 0xf90007c2.toInt()),
        )) {
            val base = reg(baseNumber, Aarch64Decoder.Width.X64)
            val run = runSchedTaskGroup(listOf(
                mrsWord to Aarch64Decoder.Step.Decoded(mrs(64, base)),
                storeWord to Aarch64Decoder.Step.Decoded(insn(68,
                    Aarch64Decoder.Mnemonic.STR, x2, Aarch64Decoder.Memory(
                        base, null, 8, Aarch64Decoder.Addressing.OFFSET, false))),
                0xd65f03a0.toInt() to Aarch64Decoder.Step.Decoded(insn(72,
                    Aarch64Decoder.Mnemonic.RET, x29)),
            ))
            val report = (run.outcome as
                ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val relation = report.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, report.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
            assertTrue(relation.candidates().isEmpty())
            assertEquals("code_member_relation.sched_task_group_entry_x0_required",
                relation.diagnostics().first().message())
            assertEquals(1, run.closes)
        }

        val sp = Aarch64Decoder.Register.plain(31, Aarch64Decoder.Width.X64,
            Aarch64Decoder.Role.STACK_POINTER)
        val rejected = runSchedTaskGroup(listOf(
            0xf90007e2.toInt() to Aarch64Decoder.Step.Decoded(insn(64,
                Aarch64Decoder.Mnemonic.STR, x2, Aarch64Decoder.Memory(
                    sp, null, 8, Aarch64Decoder.Addressing.OFFSET, false))),
            0xd65f03a0.toInt() to Aarch64Decoder.Step.Decoded(insn(68,
                Aarch64Decoder.Mnemonic.RET, x29)),
        ))
        val rejectedReport = (rejected.outcome as
            ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
        val rejectedRelation = rejectedReport.relations().single()
        assertEquals(CodeRelationTerminal.PARTIAL, rejectedReport.terminal())
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, rejectedRelation.status())
        assertTrue(rejectedRelation.candidates().isEmpty())
        assertTrue(rejectedRelation.diagnostics().any { it.message().contains("unknown_effect") })
        assertEquals(1, rejected.closes)
    }

    private data class SchedTaskGroupRun(val outcome: ExtractionOutcome<CodeMemberRelationReport>,
        val reads: Int, val decodes: Int, val closes: Int)

    private fun runSchedTaskGroup(
        wordsAndSteps: List<Pair<Int, Aarch64Decoder.Step>>): SchedTaskGroupRun {
        val start = 64L
        val end = start + wordsAndSteps.size * 4L
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                wordsAndSteps.forEachIndexed { index, pair ->
                    putInt(start.toInt() + index * 4, pair.first)
                }
            }
        }
        val origin = ResourceOrigin(TestFixtures.source(bytes), SourceKind.ARM64_IMAGE,
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()),
            emptyList(), emptyList())
        val reads = AtomicInteger()
        val decodes = AtomicInteger()
        val closes = AtomicInteger()
        val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
            BiFunction { offset, length ->
                if (offset >= start && offset < end && length == 4) reads.incrementAndGet()
                ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                    offset.toInt() + length)).asReadOnlyBuffer())
            }, emptyList())
        val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
        return try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.SCHED_TASK_GROUP), emptyList(),
                listOf(window(CodeMemberRelationId.SCHED_TASK_GROUP, "sched_change_group",
                    start, end)), null)
            val outcome = KernelScan.analyzeCodeMemberRelationsInternal(image, query,
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val index = ((pcBits - start) / 4).toInt()
                        val expected = wordsAndSteps[index]
                        decodes.incrementAndGet()
                        assertEquals(expected.first, encodedWordLe)
                        return expected.second
                    }
                    override fun close(): Aarch64Decoder.CloseResult {
                        closes.incrementAndGet()
                        return Aarch64Decoder.CloseResult.Closed()
                    }
                }) })
            SchedTaskGroupRun(outcome, reads.get(), decodes.get(), closes.get())
        } finally {
            owner.close()
        }
    }


}
