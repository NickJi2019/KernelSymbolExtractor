package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.KernelScan
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiFunction
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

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

    @Test fun rawDeclaredMemoryTailKeepsFileBackedLastWordAndRejectsPastActualEnd() {
        val bytes = raw(intArrayOf(0xd5384100.toInt())).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(16, it.size.toLong() + 4)
        }
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val legacyRecords = mutableListOf<KernelRecord>()
        val legacy = scan(bytes, range, legacyRecords)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, legacy)
        assertTrue((legacy as ExtractionOutcome.Completed<CodeScanSummary>).report().rawCoverageComplete())
        assertEquals(0xd5384100.toInt(),
            legacyRecords.filterIsInstance<KernelRecord.CodeWord>().single().record().encodedWordLeBits())

        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java,
            KernelResources.prepare(KernelSource.arm64Image(TestFixtures.source(bytes))))
        val owner = ready.resources()
        try {
            val image = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
            val preparedRecords = mutableListOf<KernelRecord>()
            val prepared = KernelScan.scanPreparedCode(image, UInt64.fromBits(0), range,
                KernelRecordSink(preparedRecords::add), factory())
            assertInstanceOf(ExtractionOutcome.Completed::class.java, prepared)
            assertTrue((prepared as ExtractionOutcome.Completed<CodeScanSummary>)
                .report().rawCoverageComplete())
            assertEquals(0xd5384100.toInt(), preparedRecords.filterIsInstance<KernelRecord.CodeWord>()
                .single().record().encodedWordLeBits())

            val opened = AtomicInteger()
            val rejectingFactory = Aarch64Decoder.Factory {
                opened.incrementAndGet()
                error("past-actual window must reject before decoder open")
            }
            val pastActual = CodeRange(UInt64.fromBits(68), UInt64.fromBits(72))
            assertInstanceOf(ExtractionOutcome.Rejected::class.java,
                scan(bytes, pastActual, mutableListOf(), rejectingFactory))
            assertInstanceOf(ExtractionOutcome.Rejected::class.java,
                KernelScan.scanPreparedCode(image, UInt64.fromBits(0), pastActual,
                    KernelRecordSink { }, rejectingFactory))
            assertEquals(0, opened.get())
        } finally { owner.close() }
    }

    @Test fun preparedCodeCoversRawAndBootV3V4Images() {
        val imageBytes = TestFixtures.image(TestFixtures.btf()).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(64, 0xd5384100.toInt())
        }
        val variants = mutableListOf(
            Triple(KernelSource.arm64Image(TestFixtures.source(imageBytes)), SourceKind.ARM64_IMAGE, imageBytes))
        for (version in 3..4) {
            val boot = TestFixtures.boot(imageBytes).also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(20, if (version == 4) 1584 else 1580).putInt(40, version)
            }
            variants += Triple(KernelSource.androidBoot(TestFixtures.source(boot)),
                SourceKind.ANDROID_BOOT, imageBytes)
        }
        for ((source, kind, expectedBytes) in variants) {
            val ready = assertInstanceOf(PreparationOutcome.Ready::class.java,
                KernelResources.prepare(source))
            val owner = ready.resources()
            try {
                assertEquals(1, owner.resources().size, "kind=$kind attempts=${owner.attempts()}")
                val image = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
                val records = mutableListOf<KernelRecord>()
                val outcome = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
                    CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)),
                    KernelRecordSink(records::add), factory())
                val summary = (outcome as ExtractionOutcome.Completed<CodeScanSummary>).report()
                assertEquals(1L, summary.emittedWords())
                assertEquals(kind, records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
                val code = records.filterIsInstance<KernelRecord.CodeWord>().single().record()
                assertEquals(expectedBytes.copyOfRange(64, 68).let {
                    ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).int
                }, code.encodedWordLeBits())
                assertEquals(64L, code.textRelativePc().toBits())
                assertEquals(64L, code.imageOffset().toBits())
            } finally { owner.close() }
        }
    }

    @Test fun preparedCodeScansCompressedBootPayloads() {
        val imageBytes = TestFixtures.image(TestFixtures.btf()).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(64, 0xd5384100.toInt())
        }
        val gzip = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(imageBytes) }
        }.toByteArray()
        assertArrayEquals(imageBytes, GZIPInputStream(gzip.inputStream()).use { it.readBytes() })
        val literal = ByteArrayOutputStream().also { out ->
            val extra = imageBytes.size - 15
            out.write(0xf0)
            var remaining = extra
            while (remaining >= 255) { out.write(255); remaining -= 255 }
            out.write(remaining)
            out.write(imageBytes)
        }.toByteArray()
        val lz4 = ByteArrayOutputStream().also { out ->
            out.write(byteArrayOf(2, 0x21, 0x4c, 0x18))
            repeat(4) { out.write(literal.size ushr (it * 8) and 0xff) }
            out.write(literal)
            out.write(byteArrayOf(0, 0, 0, 0))
        }.toByteArray()
        fun boot(payload: ByteArray, version: Int) = ByteArray(4096 + payload.size + 7).also {
            "ANDROID!".toByteArray().copyInto(it)
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, payload.size).putInt(20, if (version == 4) 1584 else 1580)
                .putInt(40, version)
            payload.copyInto(it, 4096)
        }
        for ((payload, version) in listOf(gzip to 4, lz4 to 4)) {
            val sourceBytes = boot(payload, version)
            val ready = assertInstanceOf(PreparationOutcome.Ready::class.java,
                KernelResources.prepare(KernelSource.androidBoot(TestFixtures.source(sourceBytes))))
            val owner = ready.resources()
            try {
                val image = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
                val records = mutableListOf<KernelRecord>()
                val outcome = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
                    CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)),
                    KernelRecordSink(records::add), factory())
                val summary = (outcome as ExtractionOutcome.Completed<CodeScanSummary>).report()
                assertEquals(1L, summary.emittedWords())
                assertEquals(SourceKind.ANDROID_BOOT,
                    records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
                val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
                assertEquals(DetectedFormat.ANDROID_BOOT, end.format())
                assertEquals(sourceBytes.size.toLong(), end.sourceByteCount().toBits())
                assertTrue(end.conversionSteps().any {
                    it.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS ||
                        it.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS
                })
                assertEquals(0xd5384100.toInt(),
                    records.filterIsInstance<KernelRecord.CodeWord>().single().record().encodedWordLeBits())
            } finally { owner.close() }
        }
    }

    @Test fun preparedImageCodeMatchesRawAndDoesNotReopenRoot() {
        val bytes = raw(intArrayOf(0xd5384100.toInt(), 0xd503201f.toInt()))
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val source = TestFixtures.source(bytes, opens, closes)
        val prepared = assertInstanceOf(PreparationOutcome.Ready::class.java,
            KernelResources.prepare(KernelSource.arm64Image(source)))
        val owner = prepared.resources()
        try {
            val image = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
            val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(72))
            val legacy = mutableListOf<KernelRecord>()
            val direct = mutableListOf<KernelRecord>()
            val rawOutcome = scan(bytes, range, legacy)
            val before = opens.get()
            val preparedOutcome = KernelScan.scanPreparedCode(image, UInt64.fromBits(0), range,
                KernelRecordSink(direct::add), factory())
            assertEquals(rawOutcome, preparedOutcome)
            assertEquals(legacy, direct)
            assertEquals(before, opens.get(), "prepared scan must not reopen root source")
            assertEquals(1, opens.get(), "prepared Code scan must not reopen the root")
            assertEquals(0, closes.get())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    @Test fun preparedOwnerAndMappingRejectBeforeOpeningDecoder() {
        val bytes = raw(intArrayOf(0xd503201f.toInt()))
        val prepared = assertInstanceOf(PreparationOutcome.Ready::class.java,
            KernelResources.prepare(KernelSource.arm64Image(TestFixtures.source(bytes))))
        val owner = prepared.resources()
        val image = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
        val opened = AtomicInteger()
        val factory = Aarch64Decoder.Factory {
            opened.incrementAndGet()
            error("invalid prepared input must not open decoder")
        }
        try {
            val outOfRange = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
                CodeRange(UInt64.fromBits(0x1000), UInt64.fromBits(0x1004)),
                KernelRecordSink { }, factory)
            assertInstanceOf(ExtractionOutcome.Rejected::class.java, outOfRange)
            assertEquals(0, opened.get())
        } finally {
            owner.close()
        }
        val closed = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
            CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)), KernelRecordSink { }, factory)
        assertInstanceOf(ExtractionOutcome.Rejected::class.java, closed)
        assertEquals(0, opened.get())
    }

    @Test fun preparedCodeCancellationFinalCheckpointAndFatalCleanup() {
        val bytes = raw(intArrayOf(0xd503201f.toInt()))
        fun ownerAndImage(): Pair<PreparedResources, Arm64Image> {
            val ready = assertInstanceOf(PreparationOutcome.Ready::class.java,
                KernelResources.prepare(KernelSource.arm64Image(TestFixtures.source(bytes))))
            val owner = ready.resources()
            return owner to assertInstanceOf(Arm64Image::class.java, owner.resources().single())
        }
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        try {
            val (owner, image) = ownerAndImage()
            try {
                val interruptedSink = KernelScan.scanPreparedCode(image, UInt64.fromBits(0), range,
                    KernelRecordSink { throw InterruptedException("sink interrupted") }, factory())
                assertInstanceOf(ExtractionOutcome.Cancelled::class.java, interruptedSink)
                assertTrue(Thread.currentThread().isInterrupted)
            } finally {
                Thread.interrupted()
                owner.close()
            }

            val (finalOwner, finalImage) = ownerAndImage()
            try {
                val finalInterrupt = KernelScan.scanPreparedCode(finalImage, UInt64.fromBits(0), range,
                    KernelRecordSink { record ->
                        if (record is KernelRecord.ProviderEnd) Thread.currentThread().interrupt()
                    }, factory())
                assertInstanceOf(ExtractionOutcome.Cancelled::class.java, finalInterrupt)
                assertTrue(Thread.currentThread().isInterrupted)
            } finally {
                Thread.interrupted()
                finalOwner.close()
            }

            val (fatalOwner, fatalImage) = ownerAndImage()
            try {
                val fatalFactory = Aarch64Decoder.Factory { throw AssertionError("fatal factory failure") }
                assertThrows(AssertionError::class.java) {
                    KernelScan.scanPreparedCode(fatalImage, UInt64.fromBits(0), range,
                        KernelRecordSink { }, fatalFactory)
                }
            } finally {
                fatalOwner.close()
            }

            val (unavailableOwner, unavailableImage) = ownerAndImage()
            try {
                val unavailable = KernelScan.scanPreparedCode(unavailableImage, UInt64.fromBits(0), range,
                    KernelRecordSink { }, Aarch64Decoder.Factory {
                        Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE)
                    })
                val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, unavailable)
                assertEquals(FailureStage.NATIVE_INITIALIZATION, failed.stage())
                assertEquals("code.native_unavailable", failed.failure().detailCode().value())
            } finally { unavailableOwner.close() }

            val (cleanupOwner, cleanupImage) = ownerAndImage()
            try {
                val failingClose = Aarch64Decoder.Factory {
                    Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                        override fun decodeOne(encodedWordLe: Int, pcBits: Long) =
                            Aarch64Decoder.Step.Undecoded()
                        override fun close() = Aarch64Decoder.CloseResult.Failed(
                            Aarch64Decoder.Failure.CLEANUP_FAILED)
                    })
                }
                val cleanup = KernelScan.scanPreparedCode(cleanupImage, UInt64.fromBits(0), range,
                    KernelRecordSink { }, failingClose)
                assertEquals(FailureStage.CLEANUP,
                    assertInstanceOf(ExtractionOutcome.Failed::class.java, cleanup).stage())
            } finally { cleanupOwner.close() }
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun preparedMetadataEndianAndMappedTailUseTypedTerminals() {
        val bytes = raw(intArrayOf(0xd503201f.toInt()))
        fun makeImage(declared: Long, endian: Endianness): Pair<PreparedResources, Arm64Image> {
            val source = TestFixtures.source(bytes)
            val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
            val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
                BiFunction { offset, length -> ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(
                    offset.toInt(), offset.toInt() + length)).asReadOnlyBuffer()) }, emptyList())
            val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
                UInt64.fromBits(declared), endian, 0L)
            return owner to image
        }
        val opened = AtomicInteger()
        val unusedFactory = Aarch64Decoder.Factory {
            opened.incrementAndGet()
            error("metadata rejection must not open decoder")
        }
        for ((declared, endian, expected) in listOf(
            Triple(Long.MIN_VALUE, Endianness.LITTLE, SourceState.SOURCE_CORRUPT),
            Triple(32L, Endianness.LITTLE, SourceState.SOURCE_CORRUPT),
            Triple(0L, Endianness.BIG, SourceState.TARGET_MISMATCH))) {
            val (owner, image) = makeImage(declared, endian)
            try {
                val records = mutableListOf<KernelRecord>()
                val outcome = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
                    CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)),
                    KernelRecordSink(records::add), unusedFactory)
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                assertEquals(expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            } finally { owner.close() }
        }
        val (tailOwner, tailImage) = makeImage(bytes.size.toLong() + 4, Endianness.LITTLE)
        try {
            val outOfRange = KernelScan.scanPreparedCode(tailImage, UInt64.fromBits(0),
                CodeRange(UInt64.fromBits(68), UInt64.fromBits(72)), KernelRecordSink { }, unusedFactory)
            assertInstanceOf(ExtractionOutcome.Rejected::class.java, outOfRange)
            val overflow = KernelScan.scanPreparedCode(tailImage, UInt64.fromBits(-4),
                CodeRange(UInt64.fromBits(4), UInt64.fromBits(8)), KernelRecordSink { }, unusedFactory)
            assertInstanceOf(ExtractionOutcome.Rejected::class.java, overflow)
        } finally { tailOwner.close() }
        assertEquals(0, opened.get())
    }

    @Test fun preparedReadFailuresKeepTypedSourceAndResourceClassifications() {
        val bytes = raw(intArrayOf(0xd503201f.toInt()))
        val source = TestFixtures.source(bytes)
        val origin = ResourceOrigin(source, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(bytes.size.toLong()), emptyList(), emptyList())
        fun scan(fault: PreparedResourcesAccess.ReadFaultKind?, shortRead: Boolean = false):
            Triple<PreparedResources, ExtractionOutcome<CodeScanSummary>, MutableList<KernelRecord>> {
            val owner = PreparedResourcesAccess.create(emptyList(), bytes.size.toLong(),
                BiFunction { offset, length ->
                    if (fault != null) throw PreparedResourcesAccess.ReadFault(fault, null)
                    if (shortRead) ByteChunk.copyOf(ByteBuffer.allocate(0))
                    else ByteChunk.copyOf(ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(),
                        offset.toInt() + length)).asReadOnlyBuffer())
                }, emptyList())
            val image = PreparedResourcesAccess.addArm64Image(owner, origin, bytes.size.toLong(),
                UInt64.fromBits(0), Endianness.LITTLE, 0L)
            val records = mutableListOf<KernelRecord>()
            val result = KernelScan.scanPreparedCode(image, UInt64.fromBits(0),
                CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)), KernelRecordSink(records::add), factory())
            return Triple(owner, result, records)
        }
        for ((fault, state) in listOf(
            PreparedResourcesAccess.ReadFaultKind.READ to SourceState.READ_FAILED,
            PreparedResourcesAccess.ReadFaultKind.DENIED to SourceState.DENIED)) {
            val (owner, result, records) = scan(fault)
            try {
                assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
                assertEquals(state, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                assertTrue(records.none { it is KernelRecord.CodeWord })
            } finally { owner.close() }
        }
        for ((fault, shortRead) in listOf(
            PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT to false,
            null to true)) {
            val (owner, result, _) = scan(fault, shortRead)
            try {
                val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
                assertEquals(FailureStage.COORDINATION, failed.stage())
                assertEquals("input.source_contract", failed.failure().detailCode().value())
            } finally { owner.close() }
        }
        val (resourceOwner, resourceResult, _) = scan(PreparedResourcesAccess.ReadFaultKind.RESOURCE)
        try {
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, resourceResult)
            assertEquals(FailureStage.RESOURCE, failed.stage())
            assertEquals("resource.scratch_failed", failed.failure().detailCode().value())
        } finally { resourceOwner.close() }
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

    @Test fun rawCodeScanProjectsNewControlFlowWordAsRecognizedWithoutChangingCoverage() {
        val branch = 0x14000002
        val typedFactory = Aarch64Decoder.Factory {
            Aarch64Decoder.OpenResult.Ready(object : Aarch64Decoder {
                override fun decodeOne(encodedWordLe: Int, pcBits: Long): Aarch64Decoder.Step =
                    if (encodedWordLe == branch) Aarch64Decoder.Step.Decoded(
                        Aarch64Decoder.Instruction(pcBits, Aarch64Decoder.Mnemonic.B, listOf(
                            Aarch64Decoder.PcTarget(pcBits + 8))))
                    else Aarch64Decoder.Step.Decoded(Aarch64Decoder.Instruction(pcBits,
                        Aarch64Decoder.Mnemonic.OTHER, emptyList()))
                override fun close() = Aarch64Decoder.CloseResult.Closed()
            })
        }
        val records = mutableListOf<KernelRecord>()
        val range = CodeRange(UInt64.fromBits(64), UInt64.fromBits(68))
        val outcome = scan(raw(intArrayOf(branch)), range, records, typedFactory)
        val summary = (outcome as ExtractionOutcome.Completed<CodeScanSummary>).report()
        assertEquals(1L, summary.emittedWords())
        assertEquals(1L, summary.recognizedWords())
        assertEquals(0L, summary.otherWords())
        assertTrue(summary.rawCoverageComplete())
        val code = records.filterIsInstance<KernelRecord.CodeWord>().single().record()
        val instruction = assertInstanceOf(CodeWordRecord.Decode.Recognized::class.java,
            code.decode()).instruction()
        assertEquals(Aarch64Instruction.Mnemonic.B, instruction.mnemonic())
        assertEquals(UInt64.fromBits(72),
            assertInstanceOf(Aarch64Instruction.PcTarget::class.java,
                instruction.operands().single()).address())
    }
}
