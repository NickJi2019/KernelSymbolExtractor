package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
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
import java.util.Optional
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodePiTopTaskRecipeTest {
    @Test fun directEntryX0PeerLoadAndEntryX1DonorStoreProduceUsableWitness() {
        val run = runCase(chain(0x120, donorCopies = 1))
        val report = run.report
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal(), report.toString())
        val relation = report.relations().single()
        assertEquals(CodeRelationStatus.MATCH, relation.status())
        assertTrue(relation.usable())
        val candidate = relation.candidates().single()
        assertEquals(0x120L, candidate.byteOffset().toBits())
        assertEquals(listOf(CodeMemberRelationRecipes.PI_TOP_READ_ROLE,
            CodeMemberRelationRecipes.PI_TOP_COPY_ROLE,
            CodeMemberRelationRecipes.PI_TOP_WRITE_ROLE),
            candidate.numericProof().corroboratingSites())
        assertEquals(listOf(CodeAccessObservation.Direction.READ,
            CodeAccessObservation.Direction.WRITE),
            candidate.observations().map { it.direction() })
        assertEquals(listOf(64L, 72L),
            candidate.observations().map { it.textRelativePc().toBits() })
        assertTrue(candidate.observations().all {
            it.taskBaseOrigin() == "ENTRY_X0@40" &&
                it.encodedWordsLe() == run.steps.map { step -> step.word }
        })
        assertEquals(1, run.decoderCloses)
    }

    @Test fun zeroMoveDirectEntryX1StoreIsUsable() {
        val run = runCase(chain(0x120, donorCopies = 0))
        assertEquals(CodeRelationTerminal.COMPLETE, run.report.terminal())
        val relation = run.report.relations().single()
        assertEquals(CodeRelationStatus.MATCH, relation.status())
        assertTrue(relation.usable())
        assertEquals(0x120L, relation.candidates().single().byteOffset().toBits())
        assertEquals(listOf(CodeMemberRelationRecipes.PI_TOP_READ_ROLE,
            CodeMemberRelationRecipes.PI_TOP_WRITE_ROLE),
            relation.candidates().single().numericProof().corroboratingSites())
        assertEquals(1, run.decoderCloses)
    }

    @Test fun completeChainWithoutDonorOrWithUnequalDisplacementsIsNoMatch() {
        val noDonor = runCase(chain(0x120, donorCopies = 0, storeRegister = 9))
        assertNoMatch(noDonor)
        val unequal = runCase(chain(0x120, donorCopies = 0, storeDisplacement = 0x128))
        assertNoMatch(unequal)
    }

    @Test fun malformedRawAndTypedWitnessesRemainRelationInsufficient() {
        val extraSite = chain(0x120, donorCopies = 0).toMutableList().also {
            it.add(0, Step(60, 0xd503245f.toInt(),
                insn(60, Aarch64Decoder.Mnemonic.BTI)))
        }
        assertInsufficient(runCase(extraSite))
        assertInsufficient(runCase(chain(0x120, donorCopies = 0, loadRegister = 31,
            loadRole = Aarch64Decoder.Role.ZERO)))
        val fakeMove = chain(0x120, donorCopies = 1).toMutableList().also {
            it[1] = it[1].copy(word = movWord(2, 9))
        }
        assertInsufficient(runCase(fakeMove))
        val fakeRet = chain(0x120, donorCopies = 0).toMutableList().also {
            it[it.lastIndex] = it.last().copy(word = 0xd65f0000.toInt())
        }
        assertInsufficient(runCase(fakeRet))
    }

    @Test fun unsignedScaledDisplacementBoundariesAcceptOnlyExactEncodings() {
        for (displacement in listOf(0L, 8L, 0x7ff8L)) {
            val run = runCase(chain(displacement, donorCopies = 0))
            assertEquals(CodeRelationTerminal.COMPLETE, run.report.terminal())
            val relation = run.report.relations().single()
            assertEquals(CodeRelationStatus.MATCH, relation.status())
            assertEquals(displacement, relation.candidates().single().byteOffset().toBits())
            assertEquals(1, run.decoderCloses)
        }
        assertInsufficient(runCase(chain(1, donorCopies = 0)))
        assertInsufficient(runCase(chain(0x8000, donorCopies = 0)))
    }

    @Test fun croppedWindowAndValueFrontiersNeverBecomeNoMatch() {
        val croppedSteps = chain(0x120, donorCopies = 0, storeRegister = 9)
        assertInsufficient(runCase(croppedSteps,
            windowEndExclusive = croppedSteps.last().pc))

        val linear = fixedGraph()
        val stateLimited = CodeValueUseShadow.analyzePiTopStores(linear, 64, setOf(68),
            CodeFixedBudgetLedger(stateChangeLimit = 0))
        assertFalse(stateLimited.complete)
        assertTrue(stateLimited.frontiers.any {
            it.reason == CodeValueUseFrontierReason.STATE_BUDGET
        })
        val observationLimited = CodeValueUseShadow.analyzePiTopStores(linear, 64, setOf(68),
            CodeFixedBudgetLedger(observationLimit = 0))
        assertFalse(observationLimited.complete)
        assertEquals(CodeValueUseValue.Unknown(
            setOf(CodeValueUseUnknownReason.OBSERVATION_BUDGET)),
            observationLimited.observations.single().value)

        val unreachable = linear.copy(nodes = linear.nodes.toMutableMap().also { nodes ->
            nodes[64L] = nodes.getValue(64L).copy(successors = listOf(
                CodeFixedEdge(72, CodeFixedEdgeKind.PROVEN)))
        })
        val unreachableResult = CodeValueUseShadow.analyzePiTopStores(
            unreachable, 64, setOf(68))
        assertFalse(unreachableResult.complete)
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.NOT_REACHABLE)),
            unreachableResult.observations.single().value)

        val invalid = CodeValueUseShadow.analyzePiTopStores(linear, 64, setOf(64))
        assertFalse(invalid.complete)
        assertTrue(invalid.frontiers.any {
            it.reason == CodeValueUseFrontierReason.INVALID_SINK
        })
        val joined = CodeValueUseShadow.analyzePiTopStores(joinGraph(), 64, setOf(76))
        assertFalse(joined.complete)
        assertTrue(joined.frontiers.any {
            it.reason == CodeValueUseFrontierReason.JOIN_CONFLICT
        })
    }

    @Test fun publicUsableConstructionRejectsForgedRawChain() {
        val run = runCase(chain(0x120, donorCopies = 1))
        val candidate = run.report.relations().single().candidates().single()
        val read = candidate.observations()[0]
        val forgedRead = CodeAccessObservation(read.resourceOrigin(), read.functionName(),
            read.siteRole(), read.textRelativePc(), read.imageOffset(),
            read.encodedWordsLe().toMutableList().also { it[0] = it[0] xor 0x400 },
            read.instructionChain(), read.taskBaseOrigin(), read.effectiveDisplacement(),
            read.accessWidthBytes(), read.direction(), read.accessRole())
        val forged = CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
            candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
            candidate.verification(), listOf(forgedRead, candidate.observations()[1]),
            candidate.symbolEvidence())
        assertThrows(ModelConstructionException::class.java) {
            CodeMemberRelationResult(CodeMemberRelationId.PI_TOP_TASK, CodeRelationStatus.MATCH,
                listOf(forged), emptyList(), true, Optional.of(UInt64.fromBits(0)))
        }
        assertEquals(1, run.decoderCloses)
    }

    private data class Step(val pc: Long, val word: Int, val decoded: Aarch64Decoder.Instruction)
    private data class Run(val report: CodeMemberRelationReport, val steps: List<Step>,
        val decoderCloses: Int)

    private fun chain(displacement: Long, donorCopies: Int, storeDisplacement: Long = displacement,
        loadRegister: Int = 8, loadRole: Aarch64Decoder.Role = Aarch64Decoder.Role.GENERAL,
        storeRegister: Int = if (donorCopies == 0) 1 else 9): List<Step> {
        val steps = mutableListOf(Step(64, memoryWord(true, displacement, loadRegister),
            insn(64, Aarch64Decoder.Mnemonic.LDR,
                Aarch64Decoder.Register.plain(loadRegister, Aarch64Decoder.Width.X64, loadRole),
                mem(reg(0), displacement))))
        if (donorCopies == 1) steps += Step(68, movWord(1, 9),
            insn(68, Aarch64Decoder.Mnemonic.MOV, reg(9), reg(1)))
        val storePc = 64L + 4L * steps.size
        steps += Step(storePc, memoryWord(false, storeDisplacement, storeRegister),
            insn(storePc, Aarch64Decoder.Mnemonic.STR, reg(storeRegister),
                mem(reg(0), storeDisplacement)))
        val retPc = storePc + 4
        steps += Step(retPc, 0xd65f03c0.toInt(),
            insn(retPc, Aarch64Decoder.Mnemonic.RET, reg(30)))
        return steps
    }

    private fun memoryWord(read: Boolean, displacement: Long, value: Int, base: Int = 0): Int =
        ((if (read) 0xf9400000L else 0xf9000000L) or
            ((displacement / 8) shl 10) or (base.toLong() shl 5) or value.toLong()).toInt()

    private fun movWord(source: Int, destination: Int): Int =
        (0xaa0003e0L or (source.toLong() shl 16) or destination.toLong()).toInt()

    private fun runCase(steps: List<Step>,
        windowEndExclusive: Long = steps.last().pc + 4): Run {
        val words = steps.associate { it.pc to it.word }
        val decoded = steps.associate { it.pc to it.decoded }
        val bytes = ByteArray(256).also { raw ->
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
        try {
            val query = CodeMemberRelationQuery(UInt64.fromBits(0),
                EnumSet.of(CodeMemberRelationId.PI_TOP_TASK), emptyList(), listOf(
                    CodeFunctionWindow(CodeMemberRelationId.PI_TOP_TASK, "rt_mutex_setprio",
                        UInt64.fromBits(steps.first().pc), UInt64.fromBits(windowEndExclusive),
                        SymbolAddressCoordinate.TEXT_RELATIVE)), null)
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
            return Run(report, steps, closes.get())
        } finally { owner.close() }
    }

    private fun assertNoMatch(run: Run) {
        assertEquals(CodeRelationTerminal.COMPLETE, run.report.terminal())
        val relation = run.report.relations().single()
        assertEquals(CodeRelationStatus.NO_MATCH, relation.status())
        assertFalse(relation.usable())
        assertTrue(relation.candidates().isEmpty())
        assertTrue(relation.diagnostics().isEmpty())
        assertEquals(1, run.decoderCloses)
    }

    private fun assertInsufficient(run: Run) {
        assertEquals(CodeRelationTerminal.PARTIAL, run.report.terminal())
        val relation = run.report.relations().single()
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status())
        assertFalse(relation.usable())
        assertTrue(relation.candidates().isEmpty())
        assertTrue(relation.diagnostics().any {
            it.code().value() == "code_member_relation.pi_top_task_witness_mismatch"
        }, relation.diagnostics().toString())
        assertEquals(1, run.decoderCloses)
    }

    private fun fixedGraph(): CodeFixedControlFlowGraph {
        val load = fixedRecord(64, memoryWord(true, 0x120, 8), apiInsn(64,
            Aarch64Instruction.Mnemonic.LDR, apiReg(8), apiMem(apiReg(0), 0x120)))
        val store = fixedRecord(68, memoryWord(false, 0x120, 9), apiInsn(68,
            Aarch64Instruction.Mnemonic.STR, apiReg(9), apiMem(apiReg(0), 0x120)))
        val ret = fixedRecord(72, 0xd65f03c0.toInt(), apiInsn(72,
            Aarch64Instruction.Mnemonic.RET, apiReg(30)))
        return CodeFixedControlFlowGraph(linkedMapOf(
            64L to CodeFixedNode(load, listOf(CodeFixedEdge(68, CodeFixedEdgeKind.PROVEN))),
            68L to CodeFixedNode(store, listOf(CodeFixedEdge(72, CodeFixedEdgeKind.PROVEN))),
            72L to CodeFixedNode(ret, emptyList())), emptyList(), true)
    }

    private fun joinGraph(): CodeFixedControlFlowGraph {
        val base = fixedGraph().nodes
        val first = fixedRecord(68, movWord(1, 9), apiInsn(68,
            Aarch64Instruction.Mnemonic.MOV, apiReg(9), apiReg(1)))
        val second = fixedRecord(72, movWord(1, 10), apiInsn(72,
            Aarch64Instruction.Mnemonic.MOV, apiReg(10), apiReg(1)))
        val store = base.getValue(68L).record.let { fixedRecord(76,
            it.encodedWordLeBits(), apiInsn(76, Aarch64Instruction.Mnemonic.STR,
                apiReg(9), apiMem(apiReg(0), 0x120))) }
        val ret = fixedRecord(80, 0xd65f03c0.toInt(), apiInsn(80,
            Aarch64Instruction.Mnemonic.RET, apiReg(30)))
        return CodeFixedControlFlowGraph(linkedMapOf(
            64L to base.getValue(64L).copy(successors = listOf(
                CodeFixedEdge(68, CodeFixedEdgeKind.PROVEN),
                CodeFixedEdge(72, CodeFixedEdgeKind.PROVEN))),
            68L to CodeFixedNode(first, listOf(CodeFixedEdge(76, CodeFixedEdgeKind.PROVEN))),
            72L to CodeFixedNode(second, listOf(CodeFixedEdge(76, CodeFixedEdgeKind.PROVEN))),
            76L to CodeFixedNode(store, listOf(CodeFixedEdge(80, CodeFixedEdgeKind.PROVEN))),
            80L to CodeFixedNode(ret, emptyList())), emptyList(), true)
    }

    private fun fixedRecord(pc: Long, word: Int, instruction: Aarch64Instruction) =
        CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(pc), word,
            CodeWordRecord.Decode.Recognized(instruction))

    private fun apiInsn(pc: Long, mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand) = Aarch64Instruction(
        UInt64.fromBits(pc), mnemonic, operands.toList())

    private fun apiReg(number: Int) = Aarch64Instruction.Register(number,
        Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
        Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none())

    private fun apiMem(base: Aarch64Instruction.Register, displacement: Long) =
        Aarch64Instruction.Memory(base, Optional.empty(), displacement,
            Aarch64Instruction.Addressing.OFFSET, false)

    private fun reg(number: Int) = Aarch64Decoder.Register.plain(number,
        Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL)

    private fun mem(base: Aarch64Decoder.Register, displacement: Long) =
        Aarch64Decoder.Memory(base, null, displacement, Aarch64Decoder.Addressing.OFFSET, false)

    private fun insn(pc: Long, mnemonic: Aarch64Decoder.Mnemonic,
        vararg operands: Aarch64Decoder.Operand) =
        Aarch64Decoder.Instruction(pc, mnemonic, operands.toList())
}
