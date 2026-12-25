package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentEffect
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentGrade
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentRegister
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSiteState
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentTerminal
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallFunctionWindow
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallSymbolBinding
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodeCallArgumentCoordinatorTest {
    @Test fun returnsPerSiteRawConstantAndKeepsAllPathStatusPartial() {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong() + 4); put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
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
            UInt64.fromBits(bytes.size.toLong() + 4), Endianness.LITTLE, 0L)
        val x1 = Aarch64Decoder.Register.plain(1, Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL)
        val w1 = Aarch64Decoder.Register.plain(1, Aarch64Decoder.Width.W32, Aarch64Decoder.Role.GENERAL)
        val decoder = Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
            override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                val instruction = when (pcBits) {
                    76L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.ADD, emptyList())
                    64L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MOVZ, listOf(
                        w1, Aarch64Decoder.MoveWideImmediate(0x1234, 0)))
                    68L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MOVK, listOf(
                        x1, Aarch64Decoder.MoveWideImmediate(0xabcd, 48)))
                    72L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.BL,
                        listOf(Aarch64Decoder.PcTarget(128L)))
                    80L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.RET, emptyList())
                    else -> return Aarch64Decoder.Step.Undecoded()
                }
                return Aarch64Decoder.Step.Decoded(instruction)
            }
            override fun close() = Aarch64Decoder.CloseResult.Closed()
        }) }
        val query = CodeCallArgumentQuery(UInt64.fromBits(0), listOf(
            CodeCallSymbolBinding("TEXT", "_text", UInt64.fromBits(0), SymbolAddressCoordinate.KERNEL_VIRTUAL,
                SymbolSource.CALLER_ASSERTION, true),
            CodeCallSymbolBinding("CALLER", "caller", UInt64.fromBits(64), SymbolAddressCoordinate.TEXT_RELATIVE,
                SymbolSource.CALLER_ASSERTION, true),
            CodeCallSymbolBinding("TARGET", "target", UInt64.fromBits(128), SymbolAddressCoordinate.TEXT_RELATIVE,
                SymbolSource.CALLER_ASSERTION, true)), listOf(CodeCallFunctionWindow("caller", UInt64.fromBits(64),
                UInt64.fromBits(84), SymbolAddressCoordinate.TEXT_RELATIVE)), "same prepared Image", "caller", "target",
            CodeCallArgumentRegister.X1)
        try {
            val outcome = KernelScan.analyzeCodeCallArgumentInternal(image, query, decoder)
            assertTrue(outcome is ExtractionOutcome.Completed<CodeCallArgumentReport>)
            val report = (outcome as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertEquals(CodeCallArgumentTerminal.PARTIAL, report.terminal())
            val site = report.sites().single()
            assertEquals(UInt64.fromBits(72), site.callPc())
            assertEquals(CodeCallArgumentSiteState.UNRESOLVED, site.state())
            assertFalse(site.candidates().isEmpty(), site.frontiers().toString())
            assertEquals(UInt64.fromBits(0xabcd000000001234UL.toLong()), site.candidates().single().rawValue())
            assertEquals(CodeCallArgumentGrade.SITE_LOCAL_CONSTANT, site.candidates().single().grade())
            assertEquals(listOf(64L, 68L), site.candidates().single().producerPcs().map { it.toBits() })
            assertEquals(listOf(CodeCallArgumentEffect.MOVZ, CodeCallArgumentEffect.MOVK),
                site.candidates().single().witness())
            assertEquals(listOf("all_paths_unproved"), site.frontiers().map { it.reasonCode() })

            val shiftedMove = Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    val instruction = when (pcBits) {
                        64L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MOVZ, listOf(
                            Aarch64Decoder.Register.plain(0, Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL),
                            Aarch64Decoder.MoveWideImmediate(0x1234, 0)))
                        68L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MOV, listOf(
                            x1, Aarch64Decoder.Register(0, Aarch64Decoder.Width.X64,
                                Aarch64Decoder.Role.GENERAL,
                                Aarch64Decoder.Shift(Aarch64Decoder.ShiftKind.LSL, 1),
                                Aarch64Decoder.Extend.none())))
                        72L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.BL,
                            listOf(Aarch64Decoder.PcTarget(128L)))
                        76L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.ADD, emptyList())
                        80L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.RET, emptyList())
                        else -> return Aarch64Decoder.Step.Undecoded()
                    }
                    return Aarch64Decoder.Step.Decoded(instruction)
                }
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            }) }
            val shiftedResult = KernelScan.analyzeCodeCallArgumentInternal(image, query, shiftedMove)
            val shiftedReport = (shiftedResult as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertTrue(shiftedReport.sites().single().candidates().isEmpty())
            assertTrue(shiftedReport.sites().single().frontiers().any {
                it.reasonCode() == "move_alias_unknown"
            })

            val x2 = Aarch64Decoder.Register.plain(2, Aarch64Decoder.Width.X64,
                Aarch64Decoder.Role.GENERAL)
            val x3 = Aarch64Decoder.Register.plain(3, Aarch64Decoder.Width.X64,
                Aarch64Decoder.Role.GENERAL)
            fun conservativeFactory(frontier: Aarch64Decoder.Instruction) =
                Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                        val instruction = when (pcBits) {
                            64L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MOVZ,
                                listOf(x1, Aarch64Decoder.MoveWideImmediate(0x1234, 0)))
                            68L -> frontier
                            72L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.BL,
                                listOf(Aarch64Decoder.PcTarget(128L)))
                            76L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.ADD,
                                emptyList())
                            80L -> Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.RET,
                                emptyList())
                            else -> return Aarch64Decoder.Step.Undecoded()
                        }
                        return Aarch64Decoder.Step.Decoded(instruction)
                    }
                    override fun close() = Aarch64Decoder.CloseResult.Closed()
                }) }
            val ldp = Aarch64Decoder.Instruction(68, Aarch64Decoder.Mnemonic.LDP, listOf(
                x2, x1, Aarch64Decoder.Memory(x3, null, 0,
                    Aarch64Decoder.Addressing.OFFSET, false)))
            val ldpReport = (KernelScan.analyzeCodeCallArgumentInternal(image, query,
                conservativeFactory(ldp)) as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertTrue(ldpReport.sites().single().candidates().isEmpty())
            assertEquals(listOf("unknown_instruction_effect", "all_paths_unproved"),
                ldpReport.sites().single().frontiers().map { it.reasonCode() })

            for (mnemonic in listOf(Aarch64Decoder.Mnemonic.BICS,
                Aarch64Decoder.Mnemonic.ORR, Aarch64Decoder.Mnemonic.STLXR)) {
                val frontier = Aarch64Decoder.Instruction(68, mnemonic, emptyList())
                val report = (KernelScan.analyzeCodeCallArgumentInternal(image, query,
                    conservativeFactory(frontier)) as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
                assertTrue(report.sites().single().candidates().isEmpty(), mnemonic.name)
                assertEquals(listOf("unknown_instruction_effect", "all_paths_unproved"),
                    report.sites().single().frontiers().map { it.reasonCode() }, mnemonic.name)
            }

            val brk = Aarch64Decoder.Instruction(68, Aarch64Decoder.Mnemonic.BRK,
                listOf(Aarch64Decoder.Immediate(1)))
            val brkReport = (KernelScan.analyzeCodeCallArgumentInternal(image, query,
                conservativeFactory(brk)) as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertTrue(brkReport.sites().single().candidates().isEmpty())
            assertEquals(listOf("control_flow_frontier", "all_paths_unproved"),
                brkReport.sites().single().frontiers().map { it.reasonCode() })

            val misalignedBindings = query.symbolBindings().map { binding ->
                if (binding.role() == "TARGET") CodeCallSymbolBinding(binding.role(), binding.symbolName(),
                    UInt64.fromBits(129), binding.addressCoordinate(), binding.source(), binding.sameImageAsserted())
                else binding
            }
            val misalignedQuery = CodeCallArgumentQuery(query.textImageOffset(), misalignedBindings,
                query.functionWindows(), query.sameImageAssertion(), query.callerSymbol(), query.targetSymbol(),
                query.argumentRegister())
            val misaligned = KernelScan.analyzeCodeCallArgumentInternal(image, misalignedQuery, decoder)
            assertTrue(misaligned is ExtractionOutcome.Rejected<*>)
            assertEquals("code_call_argument.symbol_conflict_or_alignment",
                (misaligned as ExtractionOutcome.Rejected<*>).failure().detailCode().value())

            val conflictingBindings = query.symbolBindings().map { binding ->
                if (binding.role() == "TARGET") CodeCallSymbolBinding(binding.role(), "caller",
                    binding.address(), binding.addressCoordinate(), binding.source(), binding.sameImageAsserted())
                else binding
            }
            val conflictingQuery = CodeCallArgumentQuery(query.textImageOffset(), conflictingBindings,
                query.functionWindows(), query.sameImageAssertion(), query.callerSymbol(), query.callerSymbol(),
                query.argumentRegister())
            val conflicting = KernelScan.analyzeCodeCallArgumentInternal(image, conflictingQuery, decoder)
            assertTrue(conflicting is ExtractionOutcome.Rejected<*>)
            assertEquals("code_call_argument.symbol_conflict_or_alignment",
                (conflicting as ExtractionOutcome.Rejected<*>).failure().detailCode().value())

            val boundaryOpens = AtomicInteger()
            val pastActualQuery = CodeCallArgumentQuery(query.textImageOffset(), query.symbolBindings(),
                listOf(CodeCallFunctionWindow("caller", UInt64.fromBits(252), UInt64.fromBits(260),
                    SymbolAddressCoordinate.TEXT_RELATIVE)), query.sameImageAssertion(),
                query.callerSymbol(), query.targetSymbol(), query.argumentRegister())
            val pastActual = KernelScan.analyzeCodeCallArgumentInternal(image, pastActualQuery,
                Aarch64Decoder.Factory {
                    boundaryOpens.incrementAndGet()
                    error("past-actual call window must reject before decoder open")
                })
            assertTrue(pastActual is ExtractionOutcome.Rejected<*>)
            assertEquals("code_call_argument.window_out_of_range",
                (pastActual as ExtractionOutcome.Rejected<*>).failure().detailCode().value())
            assertEquals(0, boundaryOpens.get())

            val closeCount = AtomicInteger()
            val oomFactory = Aarch64Decoder.Factory { Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    throw OutOfMemoryError("injected allocation failure")
                override fun close(): Aarch64Decoder.CloseResult {
                    closeCount.incrementAndGet()
                    return Aarch64Decoder.CloseResult.Closed()
                }
            }) }
            val oom = KernelScan.analyzeCodeCallArgumentInternal(image, query, oomFactory)
            assertTrue(oom is ExtractionOutcome.Failed<*>)
            assertEquals(FailureStage.RESOURCE, (oom as ExtractionOutcome.Failed<*>).stage())
            assertEquals(1, closeCount.get())

            val cleanupCount = AtomicInteger()
            val oomAndCleanupFactory = Aarch64Decoder.Factory {
                Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                    override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                        throw OutOfMemoryError("injected analysis allocation failure")
                    override fun close(): Aarch64Decoder.CloseResult {
                        cleanupCount.incrementAndGet()
                        throw OutOfMemoryError("injected decoder cleanup failure")
                    }
                })
            }
            val oomAndCleanup = KernelScan.analyzeCodeCallArgumentInternal(image, query, oomAndCleanupFactory)
            assertTrue(oomAndCleanup is ExtractionOutcome.Failed<*>)
            assertEquals(FailureStage.CLEANUP, (oomAndCleanup as ExtractionOutcome.Failed<*>).stage())
            assertEquals(1, cleanupCount.get())
        } finally { owner.close() }
    }

    @Test fun legacyCensusKeepsWordsAfterReturnAndIgnoresIndirectCallsAsSites() {
        val bytes = ByteArray(256).also { raw ->
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).apply {
                putLong(16, raw.size.toLong()); put(56, 'A'.code.toByte()); put(57, 'R'.code.toByte())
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
        val x9 = Aarch64Decoder.Register.plain(9, Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL)
        val x30 = Aarch64Decoder.Register.plain(30, Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL)
        val query = CodeCallArgumentQuery(UInt64.fromBits(0), listOf(
            CodeCallSymbolBinding("TEXT", "_text", UInt64.fromBits(0),
                SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true),
            CodeCallSymbolBinding("CALLER", "caller", UInt64.fromBits(64),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true),
            CodeCallSymbolBinding("TARGET", "target", UInt64.fromBits(80),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
            listOf(CodeCallFunctionWindow("caller", UInt64.fromBits(64), UInt64.fromBits(72),
                SymbolAddressCoordinate.TEXT_RELATIVE)), "same prepared Image", "caller", "target",
            CodeCallArgumentRegister.X0)
        fun factory(second: Aarch64Decoder.Instruction): Aarch64Decoder.Factory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    Aarch64Decoder.Step.Decoded(if (pcBits == 64L)
                        Aarch64Decoder.Instruction(64, Aarch64Decoder.Mnemonic.RET, listOf(x30)) else second)
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        try {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(64, 0xd65f03c0.toInt()).putInt(68, 0x94000003.toInt())
            val direct = KernelScan.analyzeCodeCallArgumentInternal(image, query, factory(
                Aarch64Decoder.Instruction(68, Aarch64Decoder.Mnemonic.BL,
                    listOf(Aarch64Decoder.PcTarget(80)))))
            val directReport = (direct as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertEquals(CodeCallArgumentTerminal.PARTIAL, directReport.terminal())
            assertTrue(directReport.diagnostics().isEmpty())
            val site = directReport.sites().single()
            assertEquals(68L, site.callPc().toBits())
            assertEquals(80L, site.targetPc().toBits())
            assertTrue(site.candidates().isEmpty())
            assertEquals(listOf("control_flow_frontier", "all_paths_unproved"),
                site.frontiers().map { it.reasonCode() })

            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(68, 0xd503201f.toInt())
            val other = KernelScan.analyzeCodeCallArgumentInternal(image, query, factory(
                Aarch64Decoder.Instruction(68, Aarch64Decoder.Mnemonic.OTHER, emptyList())))
            val otherReport = (other as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertEquals(CodeCallArgumentTerminal.PARTIAL, otherReport.terminal())
            assertTrue(otherReport.sites().isEmpty())
            assertEquals(listOf("site_census_incomplete"),
                otherReport.diagnostics().map { it.reasonCode() })

            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(68, 0xd63f0120.toInt())
            val indirect = KernelScan.analyzeCodeCallArgumentInternal(image, query, factory(
                Aarch64Decoder.Instruction(68, Aarch64Decoder.Mnemonic.BLR, listOf(x9))))
            val indirectReport = (indirect as ExtractionOutcome.Completed<CodeCallArgumentReport>).report()
            assertEquals(CodeCallArgumentTerminal.COMPLETE, indirectReport.terminal())
            assertTrue(indirectReport.sites().isEmpty())
            assertTrue(indirectReport.diagnostics().isEmpty())
        } finally { owner.close() }
    }
}
