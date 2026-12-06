package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class CodeScanCoordinatorTest {
    private fun raw(words: IntArray): ByteArray = ByteArray(64 + words.size * 4).also { image ->
        "ARMd".toByteArray().copyInto(image, 56)
        val buffer = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        words.forEachIndexed { index, word -> buffer.putInt(64 + index * 4, word) }
    }

    private fun factory(closes: AtomicInteger = AtomicInteger()) = Aarch64Decoder.Factory {
        Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
            override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                when (encodedWordLe) {
                    0xd5384100.toInt() -> Aarch64Decoder.Step.Decoded(
                        Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.MRS, listOf(
                            Aarch64Decoder.Register.plain(0, Aarch64Decoder.Width.X64,
                                Aarch64Decoder.Role.GENERAL),
                            Aarch64Decoder.SystemRegister(Aarch64Decoder.SystemRegisterName.SP_EL0))))
                    -1 -> Aarch64Decoder.Step.Undecoded()
                    else -> Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits,
                        Aarch64Decoder.Mnemonic.OTHER, emptyList()))
                }
            override fun close(): Aarch64Decoder.CloseResult {
                closes.incrementAndGet()
                return Aarch64Decoder.CloseResult.Closed()
            }
        })
    }

    private fun scan(bytes: ByteArray, range: CodeRange,
        records: MutableList<KernelRecord>, factory: Aarch64Decoder.Factory = factory(),
        boot: Boolean = false): ExtractionOutcome<CodeScanSummary> {
        val source = TestFixtures.source(bytes)
        val input = if (boot) CodeInput.AndroidBoot(source, UInt64.fromBits(0))
            else CodeInput.Arm64Image(source, UInt64.fromBits(0))
        return KernelScan.scanCodeInternal(input, range, KernelRecordSink(records::add), factory)
    }

    private fun sparseBoot(kernelSize: Long, sourceSize: Long,
        version: Int = 4, reads: MutableList<Pair<Long, Int>> = mutableListOf()): ArtifactSource =
        ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = sourceSize
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    reads += offset to length
                    require(offset >= 0 && length >= 0 && offset + length <= sourceSize)
                    val bytes = ByteArray(length)
                    fun put(at: Long, data: ByteArray) {
                        val from = maxOf(offset, at)
                        val until = minOf(offset + length, at + data.size)
                        if (from < until) data.copyInto(bytes, (from - offset).toInt(),
                            (from - at).toInt(), (until - at).toInt())
                    }
                    val bootHeader = ByteArray(64).also {
                        "ANDROID!".toByteArray().copyInto(it)
                        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                            .putInt(8, kernelSize.toInt()).putInt(20, 1580).putInt(40, version)
                    }
                    val imageHeader = ByteArray(64).also {
                        "ARMd".toByteArray().copyInto(it, 56)
                    }
                    val word = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(0xd503201f.toInt()).array()
                    put(0, bootHeader)
                    put(4096, imageHeader)
                    put(4096 + kernelSize - kernelSize % 4 - 4, word)
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }

    private fun bootScanFactory(decoded: MutableList<Pair<Int, Long>> = mutableListOf()) =
        Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step {
                    decoded += encodedWordLe to pcBits
                    return Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits,
                        Aarch64Decoder.Mnemonic.OTHER, emptyList()))
                }
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }

    @Test fun bootUnsignedKernelSizeReadsSmallRangesFromSparseSources() {
        for ((kernelSize, version) in listOf(0x7fff_ffffL to 3, 0x8000_0000L to 4,
            0xffff_ffffL to 4)) {
            val reads = mutableListOf<Pair<Long, Int>>()
            val decoded = mutableListOf<Pair<Int, Long>>()
            val source = sparseBoot(kernelSize, 4096L + kernelSize, version, reads)
            val start = kernelSize - kernelSize % 4 - 4
            val range = CodeRange(UInt64.fromBits(start), UInt64.fromBits(start + 4))
            val records = mutableListOf<KernelRecord>()
            val outcome = KernelScan.scanCodeInternal(CodeInput.AndroidBoot(source,
                UInt64.fromBits(0)), range, KernelRecordSink(records::add),
                bootScanFactory(decoded))
            val summary = (outcome as ExtractionOutcome.Completed).report()
            assertTrue(summary.rawCoverageComplete(), "kernel_size=$kernelSize")
            assertEquals(1, summary.emittedWords())
            assertEquals(listOf(0xd503201f.toInt() to start), decoded)
            assertTrue(reads.any { it == (4096L + start to 4) }, "reads=$reads")
            assertFalse(reads.any { it.first >= 4096L + kernelSize - 3 })
            val sourceEnd = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, sourceEnd.state())
            assertEquals(UInt64.fromBits(kernelSize), sourceEnd.conversionSteps().single().inputLength())
            assertEquals(listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE),
                sourceEnd.conversionSteps().map { it.operation() })
            assertTrue(records.first() is KernelRecord.ProviderBegin)
            assertTrue(records[1] is KernelRecord.SourceBegin)
            assertTrue(records[2] is KernelRecord.CodeWord)
            assertEquals(ProviderTerminalState.COMPLETED,
                (records.last() as KernelRecord.ProviderEnd).terminal())
        }
    }

    @Test fun zeroAndOutOfSourceUnsignedKernelSizesRemainCorrupt() {
        for ((kernelSize, sourceSize) in listOf(0L to 8192L,
            0x8000_0000L to 8192L, 0xffff_ffffL to 4096L + 0xffff_fffeL)) {
            val records = mutableListOf<KernelRecord>()
            val result = KernelScan.scanCodeInternal(CodeInput.AndroidBoot(
                sparseBoot(kernelSize, sourceSize), UInt64.fromBits(0)),
                CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)),
                KernelRecordSink(records::add), bootScanFactory())
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            val sourceEnd = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.SOURCE_CORRUPT, sourceEnd.state())
            assertEquals(ProviderTerminalState.FAILED,
                (records.last() as KernelRecord.ProviderEnd).terminal())
            assertFalse(records.any { it is KernelRecord.CodeWord })
        }
    }

    @Test fun singleWordAndBootSourceHaveExactCoverage() {
        val bytes = raw(intArrayOf(0xd5384100.toInt()))
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        for ((input, boot) in listOf(bytes to false, TestFixtures.boot(bytes) to true)) {
            val records = mutableListOf<KernelRecord>()
            val summary = (scan(input, range, records, boot = boot)
                as ExtractionOutcome.Completed).report()
            assertTrue(summary.rawCoverageComplete())
            assertEquals(1, summary.emittedWords())
            assertEquals(1, summary.recognizedWords())
            assertEquals(5, summary.analysis().emittedRecordCount())
            val word = (records[2] as KernelRecord.CodeWord).record()
            assertEquals(64L, word.textRelativePc().toBits())
            assertEquals(64L, word.imageOffset().toBits())
            assertEquals(0xd5384100.toInt(), word.encodedWordLeBits())
            val instruction = (word.decode() as CodeWordRecord.Decode.Recognized).instruction()
            assertEquals(Aarch64Instruction.Mnemonic.MRS, instruction.mnemonic())
            assertEquals(Aarch64Instruction.SystemRegisterName.SP_EL0,
                (instruction.operands()[1] as Aarch64Instruction.SystemRegister).name())
            assertEquals(if (boot) SourceKind.ANDROID_BOOT else SourceKind.ARM64_IMAGE,
                (records[1] as KernelRecord.SourceBegin).kind())
        }
    }

    @Test fun rangeBeyondLegacyWindowStreamsAcrossChunks() {
        val words = IntArray(4097) { 0xd503201f.toInt() }
        val bytes = raw(words)
        val readSizes = mutableListOf<Int>()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    readSizes += length
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                        offset.toInt() + length)).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(bytes.size.toLong()))
        var observed = 0
        var lastPc = -1L
        val outcome = KernelScan.scanCodeInternal(
            CodeInput.Arm64Image(source, UInt64.fromBits(0)), range,
            KernelRecordSink { record -> if (record is KernelRecord.CodeWord) {
                observed++; lastPc = record.record().textRelativePc().toBits()
            } }, factory())
        val summary = (outcome as ExtractionOutcome.Completed).report()
        assertTrue(summary.rawCoverageComplete())
        assertEquals(4097, observed)
        assertEquals(bytes.size.toLong() - 4, lastPc)
        assertEquals(4097, summary.otherWords())
        assertTrue(readSizes.max() <= 16_384, "maxRead=${readSizes.max()}")
    }

    @Test fun undecodedWordRetainsRawCoverageButNotSemanticDecode() {
        val records = mutableListOf<KernelRecord>()
        val summary = (scan(raw(intArrayOf(-1)), CodeRange(UInt64.fromBits(64),
            UInt64.fromBits(68)), records) as ExtractionOutcome.Completed).report()
        assertTrue(summary.rawCoverageComplete())
        assertEquals(1, summary.undecodedWords())
        assertInstanceOf(CodeWordRecord.Decode.Undecoded::class.java,
            (records[2] as KernelRecord.CodeWord).record().decode())
    }

    @Test fun lateReadFailureInvalidatesPreviouslyEmittedWords() {
        val bytes = raw(IntArray(4097) { 0xd503201f.toInt() })
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (offset >= 64 + 16_384) throw IOException("late read")
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                        offset.toInt() + length)).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        val records = mutableListOf<KernelRecord>()
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(bytes.size.toLong()))
        val result = KernelScan.scanCodeInternal(CodeInput.Arm64Image(source,
            UInt64.fromBits(0)), range, KernelRecordSink(records::add), factory())
        val summary = (result as ExtractionOutcome.Completed).report()
        assertFalse(summary.rawCoverageComplete())
        assertEquals(4096, summary.emittedWords())
        assertEquals(SourceState.READ_FAILED, (records[records.size - 2] as KernelRecord.SourceEnd).state())
        assertEquals(ProviderTerminalState.NOT_APPLICABLE,
            (records.last() as KernelRecord.ProviderEnd).terminal())
    }

    @Test fun nativeUnavailableAndBadMappingEmitNothing() {
        val bytes = raw(intArrayOf(0xd5384100.toInt()))
        val records = mutableListOf<KernelRecord>()
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val unavailable = KernelScan.scanCodeInternal(CodeInput.Arm64Image(
            TestFixtures.source(bytes), UInt64.fromBits(0)), range,
            KernelRecordSink(records::add), Aarch64Decoder.Factory {
                Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE)
            })
        assertEquals(FailureStage.NATIVE_INITIALIZATION,
            (unavailable as ExtractionOutcome.Failed).stage())
        assertEquals("code.native_unavailable", unavailable.failure().detailCode().value())
        assertTrue(records.isEmpty())
        val invalid = KernelScan.scanCodeInternal(CodeInput.Arm64Image(
            TestFixtures.source(bytes), UInt64.fromBits(-64)), range,
            KernelRecordSink(records::add), factory())
        assertEquals(RejectionStage.INPUT_ACQUISITION,
            (invalid as ExtractionOutcome.Rejected).stage())
        assertTrue(records.isEmpty())
    }

    @Test fun decoderCleanupWinsWhenLeaseCleanupAlsoFails() {
        val bytes = raw(intArrayOf(0xd5384100.toInt()))
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                    ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                        .asReadOnlyBuffer())
                override fun close(): Unit = throw IOException("lease cleanup")
            }
        }
        val badClose = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                    Aarch64Decoder.Step.Undecoded()
                override fun close() = Aarch64Decoder.CloseResult.Failed(
                    Aarch64Decoder.Failure.CLEANUP_FAILED)
            })
        }
        val result = KernelScan.scanCodeInternal(CodeInput.Arm64Image(source,
            UInt64.fromBits(0)), CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)),
            KernelRecordSink {}, badClose)
        assertEquals(FailureStage.CLEANUP, (result as ExtractionOutcome.Failed).stage())
        assertEquals("code.decoder_cleanup_failed", result.failure().detailCode().value())
    }

    @Test fun nullAndOutOfImageRequestsEmitNoRecords() {
        val records = mutableListOf<KernelRecord>()
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val input = CodeInput.Arm64Image(TestFixtures.source(raw(intArrayOf(0))), UInt64.fromBits(0))
        assertEquals(RejectionStage.REQUEST_VALIDATION,
            (KernelScan.scanCodeInternal(null, range, KernelRecordSink(records::add), factory())
                as ExtractionOutcome.Rejected).stage())
        assertEquals(RejectionStage.REQUEST_VALIDATION,
            (KernelScan.scanCodeInternal(input, null, KernelRecordSink(records::add), factory())
                as ExtractionOutcome.Rejected).stage())
        assertEquals(RejectionStage.REQUEST_VALIDATION,
            (KernelScan.scanCodeInternal(input, range, null, factory())
                as ExtractionOutcome.Rejected).stage())
        assertEquals(RejectionStage.INPUT_ACQUISITION,
            (KernelScan.scanCodeInternal(input, CodeRange(UInt64.fromBits(64), UInt64.fromBits(72)),
                KernelRecordSink(records::add), factory()) as ExtractionOutcome.Rejected).stage())
        assertTrue(records.isEmpty())
    }

    @Test fun sinkFailureAndCallerInterruptNeverReturnCoverage() {
        val bytes = raw(intArrayOf(0xd5384100.toInt()))
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val input = CodeInput.Arm64Image(TestFixtures.source(bytes), UInt64.fromBits(0))
        val failed = KernelScan.scanCodeInternal(input, range, KernelRecordSink {
            if (it is KernelRecord.CodeWord) throw IOException("sink")
        }, factory())
        assertEquals(FailureStage.COORDINATION, (failed as ExtractionOutcome.Failed).stage())
        assertEquals("scan.sink_failed", failed.failure().detailCode().value())
        Thread.currentThread().interrupt()
        try {
            val cancelled = KernelScan.scanCodeInternal(input, range, KernelRecordSink {}, factory())
            assertInstanceOf(ExtractionOutcome.Cancelled::class.java, cancelled)
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun nativeStepFailureAndLeaseCleanupHaveTypedOuterFailures() {
        val bytes = raw(intArrayOf(0xd5384100.toInt()))
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val source = TestFixtures.source(bytes)
        val failedStep = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                    Aarch64Decoder.Step.Failed(Aarch64Decoder.Failure.DECODE_FAILED)
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val result = KernelScan.scanCodeInternal(CodeInput.Arm64Image(source, UInt64.fromBits(0)),
            range, KernelRecordSink {}, failedStep)
        assertEquals(FailureStage.NATIVE_INTEGRITY, (result as ExtractionOutcome.Failed).stage())
        assertEquals("code.decode_failed", result.failure().detailCode().value())

        val badClose = ArtifactSource { object : ArtifactSource.ReadLease {
            override fun size() = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                    .asReadOnlyBuffer())
            override fun close(): Unit = throw IOException("lease cleanup")
        } }
        val cleanup = KernelScan.scanCodeInternal(CodeInput.Arm64Image(badClose,
            UInt64.fromBits(0)), range, KernelRecordSink {}, factory())
        assertEquals(FailureStage.CLEANUP, (cleanup as ExtractionOutcome.Failed).stage())
        assertEquals("resource.cleanup_failed", cleanup.failure().detailCode().value())
    }

    @Test fun decoderPcMismatchIsNativeContractFailure() {
        val wrongPc = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                    Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits + 4,
                        Aarch64Decoder.Mnemonic.MRS, listOf(
                            Aarch64Decoder.Register.plain(0, Aarch64Decoder.Width.X64,
                                Aarch64Decoder.Role.GENERAL),
                            Aarch64Decoder.SystemRegister(Aarch64Decoder.SystemRegisterName.SP_EL0))))
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val result = KernelScan.scanCodeInternal(CodeInput.Arm64Image(
            TestFixtures.source(raw(intArrayOf(0xd5384100.toInt()))), UInt64.fromBits(0)),
            CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)), KernelRecordSink {}, wrongPc)
        assertEquals(FailureStage.NATIVE_INTEGRITY, (result as ExtractionOutcome.Failed).stage())
        assertEquals("code.decoder_contract", result.failure().detailCode().value())
    }
}
