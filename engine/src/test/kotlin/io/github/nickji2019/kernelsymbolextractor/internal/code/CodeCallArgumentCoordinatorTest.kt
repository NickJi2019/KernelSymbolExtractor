package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.function.BiFunction
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodeCallArgumentCoordinatorTest {
    @Test fun returnsPerSiteRawConstantAndKeepsAllPathStatusPartial() {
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
            assertTrue(site.frontiers().any { it.reasonCode() == "all_paths_unproved" })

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
}
