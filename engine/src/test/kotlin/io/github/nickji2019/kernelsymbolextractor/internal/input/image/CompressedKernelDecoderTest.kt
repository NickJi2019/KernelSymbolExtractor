/*
 * Tests compressed kernel decoding routes, limits, terminal failures, and lease cleanup.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.image

import io.github.nickji2019.kernelsymbolextractor.TestSources

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks compressed kernel decoder behavior across supported formats and failure paths. */
internal class CompressedKernelDecoderTest {
    /** Converts bytes through the selected decoder source kind. */
    private fun convert(
        bytes: ByteArray,
        kind: SourceKind = SourceKind.ARM64_IMAGE,
        limits: io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits =
            TestFixtures.limits()
    ): BtfMaterial =
        assertInstanceOf(
                BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(
                    TestSources.borrow(TestFixtures.source(bytes)), kind, BtfTarget.AARCH64_LE, limits))
            .material()

    /** Compresses bytes into a gzip fixture. */
    private fun gzip(bytes: ByteArray): ByteArray =
        ByteArrayOutputStream()
            .also { output -> GZIPOutputStream(output).use { it.write(bytes) } }
            .toByteArray()

    /** Builds a legacy LZ4 stream from blocks with optional end marker. */
    private fun legacy(vararg blocks: ByteArray, endMarker: Boolean = false): ByteArray =
        ByteArrayOutputStream()
            .also { output ->
                output.write(byteArrayOf(2, 0x21, 0x4c, 0x18))
                for (block in blocks) {
                    u32(output, block.size)
                    output.write(block)
                }
                if (endMarker) u32(output, 0)
            }
            .toByteArray()

    /** Encodes a literal LZ4 block around the supplied bytes. */
    private fun literalBlock(bytes: ByteArray): ByteArray =
        ByteArrayOutputStream()
            .also { output ->
                val first = minOf(bytes.size, 15)
                output.write(first shl 4)
                var remaining = bytes.size - 15
                while (remaining >= 255) {
                    output.write(255)
                    remaining -= 255
                }
                if (bytes.size >= 15) output.write(remaining)
                output.write(bytes)
            }
            .toByteArray()

    /** Writes a 32-bit little-endian value to the output buffer. */
    private fun u32(output: ByteArrayOutputStream, value: Int) {
        repeat(4) { output.write(value ushr (it * 8) and 0xff) }
    }

    /** Decodes the supplied compressed bytes with the chosen format and output limit. */
    private fun decode(bytes: ByteArray, format: DetectedFormat, maximum: Int): DecodedKernelImage =
        SourceReader.use(TestSources.borrow(TestFixtures.source(bytes)), OperationCheckpoint()) { source ->
            CompressedKernelDecoder.decode(
                source, 0, source.size, format, OperationCheckpoint(), maximum)
        }

    /** Verifies gzip and legacy boot routes retain stage coordinates, including padding. */
    @Test
    fun gzipAndLegacyBootRoutesKeepStageCoordinatesIncludingPadding() {
        val image = TestFixtures.image(TestFixtures.btf())
        val rawBoot = convert(TestFixtures.boot(image), SourceKind.ANDROID_BOOT)
        assertEquals(SourceState.READY, rawBoot.state())
        assertEquals(DetectedFormat.ARM64_IMAGE, rawBoot.conversionSteps()[0].outputFormat())
        assertEquals(
            UInt64.fromBits(image.size.toLong()), rawBoot.conversionSteps()[0].inputLength())
        assertEquals(
            UInt64.fromBits(image.size.toLong()), rawBoot.conversionSteps()[0].outputByteCount())
        for ((format, operation, compressed) in
            listOf(
                Triple(
                    DetectedFormat.GZIP, ArtifactConversionOperation.GZIP_DECOMPRESS, gzip(image)),
                Triple(
                    DetectedFormat.LZ4_LEGACY,
                    ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                    legacy(literalBlock(image), endMarker = true)))) {
            val padded = compressed + ByteArray(7)
            val standalone = convert(padded)
            assertEquals(SourceState.READY, standalone.state())
            assertEquals(format, standalone.detectedFormat())
            assertEquals(
                listOf(operation, ArtifactConversionOperation.IMAGE_BTF_SLICE),
                standalone.conversionSteps().map { it.operation() })
            assertEquals(
                UInt64.fromBits(compressed.size.toLong()),
                standalone.conversionSteps()[0].inputLength())
            assertEquals(
                UInt64.fromBits(image.size.toLong()),
                standalone.conversionSteps()[0].outputByteCount())
            assertEquals(UInt64.fromBits(128), standalone.conversionSteps()[1].inputOffset())
            for (version in 3..4) {
                val boot =
                    TestFixtures.boot(padded).also {
                        ByteBuffer.wrap(it)
                            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            .putInt(40, version)
                    }
                val material = convert(boot, SourceKind.ANDROID_BOOT)
                assertEquals(SourceState.READY, material.state())
                assertEquals(DetectedFormat.ANDROID_BOOT, material.detectedFormat())
                assertEquals(
                    listOf(
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        operation,
                        ArtifactConversionOperation.IMAGE_BTF_SLICE),
                    material.conversionSteps().map { it.operation() })
                val slice = material.conversionSteps()[0]
                assertEquals(UInt64.fromBits(4096), slice.inputOffset())
                assertEquals(UInt64.fromBits(padded.size.toLong()), slice.inputLength())
                assertEquals(format, slice.outputFormat())
                assertEquals(UInt64.fromBits(padded.size.toLong()), slice.outputByteCount())
                assertEquals(
                    UInt64.fromBits(compressed.size.toLong()),
                    material.conversionSteps()[1].inputLength())
                assertEquals(
                    standalone.data()!!.asReadOnlyBuffer(), material.data()!!.asReadOnlyBuffer())
            }
        }
    }

    /** Verifies gzip optional headers and trailers are validated. */
    @Test
    fun gzipOptionalHeaderAndTrailerAreChecked() {
        val image = TestFixtures.image(TestFixtures.btf())
        val standard = gzip(image)
        val header =
            ByteArrayOutputStream()
                .also { output ->
                    output.write(standard, 0, 10)
                    val bytes = output.toByteArray()
                    bytes[3] = 0x1e
                    output.reset()
                    output.write(bytes)
                    output.write(byteArrayOf(2, 0, 0x55, 0x66))
                    output.write(byteArrayOf(0x61, 0))
                    output.write(byteArrayOf(0x62, 0))
                }
                .toByteArray()
        val crc = CRC32().also { it.update(header) }.value.toInt()
        val extended =
            header +
                byteArrayOf(crc.toByte(), (crc ushr 8).toByte()) +
                standard.copyOfRange(10, standard.size)
        assertEquals(SourceState.READY, convert(extended).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(
                    extended.copyOf().also {
                        it[header.size] = (it[header.size].toInt() xor 1).toByte()
                    })
                .state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(
                    standard.copyOf().also {
                        it[it.lastIndex - 7] = (it[it.lastIndex - 7].toInt() xor 1).toByte()
                    })
                .state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(
                    standard.copyOf().also {
                        it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte()
                    })
                .state())
    }

    /**
     * Verifies gzip rejects malformed headers, truncation, concatenated members, and trailing
     * bytes.
     */
    @Test
    fun gzipRejectsBadHeadersTruncationConcatenationAndTail() {
        val valid = gzip(TestFixtures.image(TestFixtures.btf()))
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(valid.copyOf().also { it[2] = 7 }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(valid.copyOf().also { it[3] = 0x20 }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid.copyOf(4)).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid.copyOf(2)).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(byteArrayOf(0x1f)).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid.copyOf(valid.size - 1)).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(valid.copyOf().also { it[10] = 0xff.toByte() }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(valid + valid).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(valid + byteArrayOf(0x1f, 0x8b.toByte())).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid + byteArrayOf(0x1f)).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid + byteArrayOf(0x55)).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(valid, SourceKind.RAW_BTF).state())
        val roomy =
            TestFixtures.limits(maxArtifactBytes = 2_000_000, maxTotalArtifactBytes = 3_000_000)
        assertEquals(
            SourceState.READY, convert(valid + ByteArray(1_048_576), limits = roomy).state())
        assertEquals(
            SourceState.READY, convert(valid + ByteArray(1_048_577), limits = roomy).state())
        val largeName =
            valid.copyOfRange(0, 10).also { it[3] = 8 } +
                ByteArray(1_048_576) { 1 } +
                byteArrayOf(0) +
                valid.copyOfRange(10, valid.size)
        assertEquals(SourceState.READY, convert(largeName, limits = roomy).state())
    }

    /** Verifies legacy LZ4 rejects invalid endings, references, and block lengths. */
    @Test
    fun legacyLz4RejectsBadEndingsReferencesAndBlockLengths() {
        val image = TestFixtures.image(TestFixtures.btf())
        val valid = legacy(literalBlock(image))
        assertEquals(SourceState.READY, convert(valid).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(byteArrayOf(4, 0x22, 0x4d, 0x18)).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(valid + byteArrayOf(1)).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(valid + byteArrayOf(4, 0, 0, 0, 0, 0, 0, 0)).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(valid + legacy(literalBlock(image))).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(valid + byteArrayOf(4, 0x22, 0x4d, 0x18)).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(byteArrayOf(2, 0x21, 0x4c, 0x18, 9, 0, 0, 0, 0)).state())
        assertEquals(
            SourceState.LIMIT_EXCEEDED,
            convert(
                    byteArrayOf(
                        2, 0x21, 0x4c, 0x18, 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x7f))
                .state())
        val invalidOffset = legacy(byteArrayOf(0x10, 7, 2, 0))
        assertEquals(SourceState.SOURCE_CORRUPT, convert(invalidOffset).state())
        val zeroOffset = legacy(byteArrayOf(0x10, 7, 0, 0))
        assertArrayEquals(
            byteArrayOf(7, 0, 0, 0, 0),
            decode(zeroOffset, DetectedFormat.LZ4_LEGACY, 5).bytes.copyOf(5))
        assertEquals(
            SourceState.LIMIT_EXCEEDED,
            assertThrows(CompressedKernelProblem::class.java) {
                    decode(zeroOffset, DetectedFormat.LZ4_LEGACY, 4)
                }
                .state)
        val roomy =
            TestFixtures.limits(maxArtifactBytes = 2_000_000, maxTotalArtifactBytes = 3_000_000)
        assertEquals(
            SourceState.READY,
            convert(
                    legacy(literalBlock(image), endMarker = true) + ByteArray(1_048_576),
                    limits = roomy)
                .state())
        assertEquals(
            SourceState.READY,
            convert(
                    legacy(literalBlock(image), endMarker = true) + ByteArray(1_048_577),
                    limits = roomy)
                .state())
    }

    /** Verifies decoded-image state remains distinct from BTF state. */
    @Test
    fun decodedImageAndBtfStatesRemainDistinct() {
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(gzip(byteArrayOf(1, 2, 3))).state())
        val badImage =
            TestFixtures.image(null).also {
                it[0] = 1
                it[16] = 1
            }
        assertEquals(SourceState.SOURCE_CORRUPT, convert(gzip(badImage)).state())
        val wrongTarget = TestFixtures.image(null).also { it[24] = 1 }
        val mismatch = convert(gzip(wrongTarget))
        assertEquals(SourceState.TARGET_MISMATCH, mismatch.state())
        assertEquals(
            listOf(ArtifactConversionOperation.GZIP_DECOMPRESS),
            mismatch.conversionSteps().map { it.operation() })
        val absent = convert(gzip(TestFixtures.image(null)))
        assertEquals(SourceState.BTF_ABSENT, absent.state())
        assertEquals(
            listOf(ArtifactConversionOperation.GZIP_DECOMPRESS),
            absent.conversionSteps().map { it.operation() })
        val brokenBtf = TestFixtures.btf().also { it[4] = 1 }
        assertEquals(SourceState.BTF_CORRUPT, convert(gzip(TestFixtures.image(brokenBtf))).state())
        val table = TestFixtures.btf()
        val duplicate =
            ByteArray(128 + table.size * 2 + 8).also {
                "ARMd".toByteArray().copyInto(it, 56)
                table.copyInto(it, 128)
                table.copyInto(it, 128 + table.size + 8)
            }
        assertEquals(SourceState.BTF_AMBIGUOUS, convert(gzip(duplicate)).state())
        assertEquals(SourceState.EMPTY, convert(ByteArray(0)).state())
    }

    /** Verifies the decoder output limit is enforced through the production branch. */
    @Test
    fun decoderOutputLimitUsesProductionBranch() {
        val image = TestFixtures.image(TestFixtures.btf())
        val encoded = gzip(image)
        assertEquals(image.size, decode(encoded, DetectedFormat.GZIP, image.size).size)
        assertEquals(
            SourceState.LIMIT_EXCEEDED,
            assertThrows(CompressedKernelProblem::class.java) {
                    decode(encoded, DetectedFormat.GZIP, image.size - 1)
                }
                .state)
        assertEquals(0, decode(gzip(byteArrayOf()), DetectedFormat.GZIP, 0).size)
        assertEquals(
            SourceState.LIMIT_EXCEEDED,
            assertThrows(CompressedKernelProblem::class.java) {
                    decode(gzip(byteArrayOf(1)), DetectedFormat.GZIP, 0)
                }
                .state)
    }

    /**
     * Verifies streaming decode rejects an output block that crosses the limit before writing
     * scratch data.
     */
    @Test
    fun streamingDecoderRejectsCrossingOutputBlockBeforeScratchWrite() {
        val image = TestFixtures.image(TestFixtures.btf())
        for ((format, encoded) in
            listOf(
                DetectedFormat.GZIP to gzip(image),
                DetectedFormat.LZ4_LEGACY to legacy(literalBlock(image)))) {
            for (limit in listOf(image.size.toLong(), image.size.toLong() - 1)) {
                var written = 0L
                SourceReader.use(TestSources.borrow(TestFixtures.source(encoded)), OperationCheckpoint()) { source ->
                    val decode = {
                        CompressedKernelDecoder.decodeTo(
                            source,
                            0,
                            source.size,
                            format,
                            OperationCheckpoint(),
                            limit,
                            ImageOutput { _, _, count -> written += count },
                            streaming = true)
                    }
                    if (limit == image.size.toLong()) {
                        assertEquals(image.size.toLong(), decode().size)
                        assertEquals(limit, written)
                    } else {
                        assertEquals(
                            SourceState.LIMIT_EXCEEDED,
                            assertThrows(CompressedKernelProblem::class.java) { decode() }.state)
                        assertEquals(0L, written)
                    }
                }
            }
        }
    }

    /** Verifies compressed input read and close failures remain terminal. */
    @Test
    fun compressedInputReadAndCloseFailuresRemainTerminal() {
        val encoded = gzip(TestFixtures.image(TestFixtures.btf()))
        var reads = 0
        val failedRead = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the compressed source size. */
                override fun size() = encoded.size.toLong()

                /** Reads a range from the compressed source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (++reads > 1) throw IOException("sample read failure")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                encoded.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the compressed source. */
                override fun close() = Unit
            }
        }
        val read =
            ExtractionCoordinator.convert(
                TestSources.borrow(failedRead), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE, TestFixtures.limits())
        assertEquals(
            SourceState.READ_FAILED, (read as BtfConversionOutcome.Completed).material().state())
        val failedClose = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the source size for read-failure cases. */
                override fun size() = encoded.size.toLong()

                /** Reads from the source and applies the configured failure. */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                encoded.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())

                /** Closes the source. */
                override fun close() {
                    throw IOException("sample close failure")
                }
            }
        }
        assertTrue(
            ExtractionCoordinator.convert(
                TestSources.borrow(failedClose), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE, TestFixtures.limits())
                is BtfConversionOutcome.Failed)
    }

    /**
     * Verifies compressed boot read failure retains its slice and interruption closes the lease.
     */
    @Test
    fun compressedBootReadFailureKeepsSliceAndInterruptionClosesLease() {
        val encoded = gzip(TestFixtures.image(TestFixtures.btf()))
        val boot = TestFixtures.boot(encoded)
        var reads = 0
        var closes = 0
        val failedBoot = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the boot source size. */
                override fun size() = boot.size.toLong()

                /** Reads the requested boot source range. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (++reads == 3) throw IOException("compressed payload read failure")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(boot.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the boot source. */
                override fun close() {
                    closes++
                }
            }
        }
        val failed =
            ExtractionCoordinator.convert(
                TestSources.borrow(failedBoot), SourceKind.ANDROID_BOOT, BtfTarget.AARCH64_LE, TestFixtures.limits())
                as BtfConversionOutcome.Completed
        assertEquals(SourceState.READ_FAILED, failed.material().state())
        assertEquals(
            listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE),
            failed.material().conversionSteps().map { it.operation() })
        assertEquals(1, closes)

        var opens = 0
        val preInterrupted = ArtifactSource {
            opens++
            error("must not open")
        }
        try {
            Thread.currentThread().interrupt()
            assertTrue(
                ExtractionCoordinator.convert(
                    TestSources.borrow(preInterrupted),
                    SourceKind.ARM64_IMAGE,
                    BtfTarget.AARCH64_LE,
                    TestFixtures.limits()) is BtfConversionOutcome.Cancelled)
            assertEquals(0, opens)
        } finally {
            Thread.interrupted()
        }

        var interruptReads = 0
        var interruptCloses = 0
        val duringRead = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the source size for a cleanup-failure case. */
                override fun size() = encoded.size.toLong()

                /** Reads from the cleanup-failure source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (++interruptReads == 2) Thread.currentThread().interrupt()
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                encoded.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the cleanup-failure source. */
                override fun close() {
                    interruptCloses++
                }
            }
        }
        try {
            assertTrue(
                ExtractionCoordinator.convert(
                    TestSources.borrow(duringRead), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE, TestFixtures.limits())
                    is BtfConversionOutcome.Cancelled)
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, interruptCloses)
        } finally {
            Thread.interrupted()
        }
    }
}
