package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class CodeMemberRelationCoordinatorTest {
    @Test fun dataflowReplaysFinalJoinedStatesAndStoresPreserveTaskBaseRegisters() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x19 = reg(19, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val w1 = reg(1, Aarch64Decoder.Width.W32)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val mem = { base: Aarch64Decoder.Register -> Aarch64Decoder.Memory(base, null, 0,
            Aarch64Decoder.Addressing.OFFSET, false) }
        val nodes = mapOf(
            60L to node(60, mrs(60, x0), listOf(64)),
            64L to node(64, insn(64, Aarch64Decoder.Mnemonic.CBZ, w1,
                Aarch64Decoder.PcTarget(72)), listOf(68, 72)),
            68L to node(68, insn(68, Aarch64Decoder.Mnemonic.ADD, x19, x0,
                Aarch64Decoder.Immediate(0x24)), listOf(76)),
            72L to node(72, insn(72, Aarch64Decoder.Mnemonic.ADD, x19, x0,
                Aarch64Decoder.Immediate(0x28)), listOf(76)),
            76L to node(76, insn(76, Aarch64Decoder.Mnemonic.LDR, w1, mem(x19)), listOf(80)),
            80L to node(80, insn(80, Aarch64Decoder.Mnemonic.RET, x30), emptyList()),
        )
        val divergent = CodeTaskDataflow.analyze(CodeControlFlowGraph(nodes, true), 60)
        assertTrue(divergent.complete)
        assertTrue(divergent.accesses.isEmpty())

        val afterStoreNodes = mapOf(
            92L to node(92, mrs(92, x0), listOf(96)),
            96L to node(96, insn(96, Aarch64Decoder.Mnemonic.ADD, x19, x0,
                Aarch64Decoder.Immediate(0x24)), listOf(100)),
            100L to node(100, insn(100, Aarch64Decoder.Mnemonic.STR, x19, mem(x1)), listOf(104)),
            104L to node(104, insn(104, Aarch64Decoder.Mnemonic.LDR, w1, mem(x19)), listOf(108)),
            108L to node(108, insn(108, Aarch64Decoder.Mnemonic.RET, x30), emptyList()),
        )
        val afterStore = CodeTaskDataflow.analyze(CodeControlFlowGraph(afterStoreNodes, true), 92)
        assertEquals(listOf(0x24L), afterStore.accesses.map { it.displacement })
        assertEquals(Aarch64Instruction.Mnemonic.MRS,
            recognized(afterStore.accesses.single().taskBaseOrigin).mnemonic())
    }

    @Test fun credRecipeRequiresSpEl0AndFullTypedOperationFlow() {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong())
                put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
                put(58, 'M'.code.toByte()); put(59, 'd'.code.toByte())
                (1..8).forEachIndexed { index, word -> putInt(64 + index * 4, word) }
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
        val x8 = reg(8, Aarch64Decoder.Width.X64)
        val x20 = reg(20, Aarch64Decoder.Width.X64)
        val x21 = reg(21, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val mem780 = { base: Aarch64Decoder.Register -> Aarch64Decoder.Memory(base, null, 0x780,
            Aarch64Decoder.Addressing.OFFSET, false) }
        val decoded = mapOf(
            1 to mrs(64, x20),
            2 to insn(68, Aarch64Decoder.Mnemonic.LDR, x8, mem780(x20)),
            3 to insn(72, Aarch64Decoder.Mnemonic.ADD, x8, x20, Aarch64Decoder.Immediate(0x780)),
            4 to insn(76, Aarch64Decoder.Mnemonic.STLR, x21, mem(x8)),
            5 to insn(80, Aarch64Decoder.Mnemonic.RET, x30),
            6 to mrs(84, x8),
            7 to insn(88, Aarch64Decoder.Mnemonic.LDR, x20, mem780(x8)),
            8 to insn(92, Aarch64Decoder.Mnemonic.RET, x30),
        )
        val factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    decoded[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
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

            val noOrigin = mapOf(
                1 to insn(64, Aarch64Decoder.Mnemonic.LDR, x8, mem780(x20)),
                2 to insn(68, Aarch64Decoder.Mnemonic.STLR, x21, mem780(x20)),
                3 to insn(72, Aarch64Decoder.Mnemonic.MOV, x20, x8),
                4 to insn(76, Aarch64Decoder.Mnemonic.ADD, x20, x20,
                    Aarch64Decoder.Immediate(0x10)),
                5 to insn(80, Aarch64Decoder.Mnemonic.RET, x30),
                6 to insn(84, Aarch64Decoder.Mnemonic.LDR, x8, mem780(x20)),
                7 to insn(88, Aarch64Decoder.Mnemonic.ADD, x20, x20,
                    Aarch64Decoder.Immediate(0x10)),
                8 to insn(92, Aarch64Decoder.Mnemonic.RET, x30),
            )
            val negativeFactory = Aarch64Decoder.Factory {
                Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                        noOrigin[encodedWordLe]?.let { Aarch64Decoder.Step.Decoded(it) }
                            ?: Aarch64Decoder.Step.Undecoded()
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                })
            }
            val negative = KernelScan.analyzeCodeMemberRelationsInternal(image, query, negativeFactory)
            val negativeReport = (negative as ExtractionOutcome.Completed<CodeMemberRelationReport>).report()
            val negativeRelation = negativeReport.relations().single()
            assertEquals(CodeRelationTerminal.PARTIAL, negativeReport.terminal())
            assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, negativeRelation.status())
            assertTrue(!negativeRelation.usable())
            assertTrue(negativeRelation.candidates().isEmpty())
            assertTrue(negativeRelation.diagnostics().any { it.message() ==
                "code_member_relation.required_site_missing" })
        } finally { owner.close() }
    }

    @Test fun taskProvenanceRejectsIndexedWritebackAndNarrowMov() {
        val x0 = reg(0, Aarch64Decoder.Width.X64)
        val x1 = reg(1, Aarch64Decoder.Width.X64)
        val x2 = reg(2, Aarch64Decoder.Width.X64)
        val w3 = reg(3, Aarch64Decoder.Width.W32)
        val x3 = reg(3, Aarch64Decoder.Width.X64)
        val x30 = reg(30, Aarch64Decoder.Width.X64)
        val indexed = Aarch64Decoder.Memory(x1, x2, 8, Aarch64Decoder.Addressing.OFFSET, false)
        val writeback = Aarch64Decoder.Memory(x1, null, 8, Aarch64Decoder.Addressing.PRE_INDEX, true)
        val nodes = mapOf(
            100L to node(100, mrs(100, x0), listOf(104)),
            104L to node(104, insn(104, Aarch64Decoder.Mnemonic.MOV, x1, x0), listOf(108)),
            108L to node(108, insn(108, Aarch64Decoder.Mnemonic.MOV, w3,
                reg(0, Aarch64Decoder.Width.W32)), listOf(112)),
            112L to node(112, insn(112, Aarch64Decoder.Mnemonic.LDR, w3, mem(x3)), listOf(116)),
            116L to node(116, insn(116, Aarch64Decoder.Mnemonic.LDR, w3, indexed), listOf(120)),
            120L to node(120, insn(120, Aarch64Decoder.Mnemonic.LDR, w3, writeback), listOf(124)),
            124L to node(124, insn(124, Aarch64Decoder.Mnemonic.RET, x30), emptyList()),
        )
        val result = CodeTaskDataflow.analyze(CodeControlFlowGraph(nodes, true), 100)
        assertTrue(!result.complete)
        assertTrue(result.accesses.isEmpty())
        assertTrue(result.issues.count { it.reason == "task_based_memory_not_constant_displacement" } == 2)
        assertTrue(x3.width() == Aarch64Decoder.Width.X64)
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
        val graph = CodeControlFlow.build(64, 80, 64,
            readWord = { pc -> bytes[pc.toInt()].toInt() and 0xff },
            decode = { word, pc, imageOffset -> decoded[word]?.let {
                codeStep(it, word, pc, imageOffset) } ?: CodeMemberDecoder.Step.Undecoded })
        assertTrue(graph.complete)
        val flow = CodeTaskDataflow.analyze(graph, 64)
        assertTrue(flow.accesses.isEmpty())
        val secondGraph = CodeControlFlow.build(80, 96, 80,
            readWord = { pc -> bytes[pc.toInt()].toInt() and 0xff },
            decode = { word, pc, imageOffset -> decoded[word]?.let {
                codeStep(it, word, pc, imageOffset) } ?: CodeMemberDecoder.Step.Undecoded })
        assertTrue(secondGraph.complete)
        assertTrue(CodeTaskDataflow.analyze(secondGraph, 80).accesses.isEmpty())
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

    @Test fun adapterPreservesOtherAndProjectionPcFailureWithExactCleanup() {
        fun preparedImage(): Pair<Arm64Image, PreparedResources> {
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
            assertTrue(report.relations().single().diagnostics().any {
                it.message() == "commit_creds:reachable_other" })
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
            assertTrue(relation.diagnostics().any {
                it.message() == "commit_creds:reachable_undecoded" })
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
            UInt64.fromBits(bytes.size.toLong()), Endianness.LITTLE, 0L)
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
        } finally { owner.close() }
        assertEquals(1, closes.get())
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

    private fun codeStep(instruction: Aarch64Decoder.Instruction, word: Int, pc: Long,
        imageOffset: Long): CodeMemberDecoder.Step = try {
        when (val decoded = CodeDecoderProjection.project(word, pc, imageOffset,
            Aarch64Decoder.Step.Decoded(instruction)).decode()) {
            is CodeWordRecord.Decode.Recognized -> CodeMemberDecoder.Step.Decoded(decoded.instruction())
            is CodeWordRecord.Decode.Other -> CodeMemberDecoder.Step.Other
            is CodeWordRecord.Decode.Undecoded -> CodeMemberDecoder.Step.Undecoded
        }
    } catch (_: IllegalArgumentException) {
        CodeMemberDecoder.Step.Failed(CodeMemberDecoder.Failure.DECODE_FAILED)
    }

    private fun node(pc: Long, instruction: Aarch64Decoder.Instruction, successors: List<Long>) =
        CodeInstructionNode(pc, pc, pc.toInt(), when (val projected = CodeDecoderProjection.project(
            0, pc, pc, Aarch64Decoder.Step.Decoded(instruction)).decode()) {
            is CodeWordRecord.Decode.Recognized -> CodeInstruction.Recognized(projected.instruction())
            is CodeWordRecord.Decode.Other -> CodeInstruction.Other
            is CodeWordRecord.Decode.Undecoded -> error("decoded test fixture became undecoded")
        }, successors)

    private fun recognized(node: CodeInstructionNode) =
        (node.instruction as CodeInstruction.Recognized).value
}
