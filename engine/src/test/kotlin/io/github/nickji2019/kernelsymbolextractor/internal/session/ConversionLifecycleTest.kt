/*
 * Covers conversion outcomes, source cleanup, interruption, and range validation for BTF material
 * preparation.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.TestSources

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks the lifecycle and typed outcomes of the conversion coordinator. */
internal class ConversionLifecycleTest {
    private val limits = TestFixtures.limits()

    /** Runs RAW_BTF conversion for an AArch64 little-endian target under the shared test limits. */
    private fun convert(source: ArtifactSource?) =
        ExtractionCoordinator.convert(TestSources.borrow(source), SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, limits)

    /** Checks typed material results for source-open failure and empty input. */
    @Test
    fun openFailureAndEmptySourceHaveTypedMaterials() {
        val unreadable =
            (convert(ArtifactSource { throw IOException("unavailable") })
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READ_FAILED, unreadable.state())
        assertNull(unreadable.sourceByteCount())
        assertEquals(DetectedFormat.UNKNOWN, unreadable.detectedFormat())
        val empty =
            (convert(TestFixtures.source(ByteArray(0))) as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.EMPTY, empty.state())
        assertEquals(UInt64.fromBits(0), empty.sourceByteCount())
    }

    /** Checks that null input and a pre-interrupted caller do not open a source. */
    @Test
    fun nullAndPreInterruptNeverOpenSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        assertTrue(convert(null) is BtfConversionOutcome.Rejected)
        try {
            Thread.currentThread().interrupt()
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST), convert(source))
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(0, opens.get())
        } finally {
            Thread.interrupted()
        }
    }

    /** Checks that a source close failure discards converted material. */
    @Test
    fun closeFailureDiscardsMaterial() {
        val source = ArtifactSource {
            val bytes = TestFixtures.btf()
            object : ArtifactSource.ReadLease {
                /** Returns the test source's declared size. */
                override fun size() = bytes.size.toLong()

                /** Reads the requested conversion input range. */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())

                /** Closes the test source, with the configured close failure behavior. */
                override fun close() {
                    throw IOException("close failed")
                }
            }
        }
        assertEquals(FailureStage.CLEANUP, (convert(source) as BtfConversionOutcome.Failed).stage())
    }

    /**
     * Checks that a read error retains the known source size and any completed format detection.
     */
    @Test
    fun readErrorRetainsKnownSizeAndCompletedFormat() {
        val bytes = TestFixtures.btf()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the known source length. */
                override fun size() = bytes.size.toLong()

                /** Reads a range or produces the configured read error. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (reads.incrementAndGet() > 2) throw IOException("read failed")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the source after conversion. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val material = (convert(source) as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READ_FAILED, material.state())
        assertEquals(DetectedFormat.RAW_BTF, material.detectedFormat())
        assertEquals(UInt64.fromBits(bytes.size.toLong()), material.sourceByteCount())
        assertNull(material.data())
        assertEquals(1, closes.get())
    }

    /** Checks that read interruption cancels conversion and closes the active lease. */
    @Test
    fun readInterruptionCancelsAndClosesLease() {
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the interrupted source size. */
                override fun size() = 64L

                /** Performs the configured read that triggers interruption. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    Thread.currentThread().interrupt()
                    throw IOException("interrupted")
                }

                /** Records closure of the interrupted source lease. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        try {
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST), convert(source))
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, closes.get())
        } finally {
            Thread.interrupted()
        }
    }

    /** Checks that boot-image read failure retains only the conversion step already completed. */
    @Test
    fun bootReadFailureKeepsOnlyCompletedConversionStep() {
        val bytes = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the boot source size. */
                override fun size() = bytes.size.toLong()

                /** Returns bytes or triggers the configured boot read failure. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (reads.incrementAndGet() == 3) throw IOException("image scan failed")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the boot source after the failed conversion. */
                override fun close() {}
            }
        }
        val material =
            (ExtractionCoordinator.convert(
                    TestSources.borrow(source), SourceKind.ANDROID_BOOT, BtfTarget.AARCH64_LE, limits)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READ_FAILED, material.state())
        assertEquals(DetectedFormat.ANDROID_BOOT, material.detectedFormat())
        assertEquals(
            listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE),
            material.conversionSteps().map { it.operation() })
    }

    /**
     * Checks that an invalid source read contract and a source-size limit produce distinct
     * failures.
     */
    @Test
    fun sourceContractFailureAndSizeLimitAreDistinct() {
        val bad = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the contract-violation source size. */
                override fun size() = -1L

                /** Performs a read that violates the source contract. */
                override fun readFully(offset: Long, length: Int): ByteBuffer = error("unreachable")

                /** Closes the contract-violation source. */
                override fun close() {}
            }
        }
        assertEquals(
            FailureStage.COORDINATION, (convert(bad) as BtfConversionOutcome.Failed).stage())
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val huge = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Reports the oversized source length. */
                override fun size() = limits.maxArtifactBytes().toBits() + 1

                /** Rejects or serves the requested read according to the size-limit fixture. */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    error("must not read")

                /** Closes the oversized source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val material = (convert(huge) as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.LIMIT_EXCEEDED, material.state())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
    }

    /**
     * Checks that a BTF range larger than the allowed maximum is rejected before reading the full
     * range.
     */
    @Test
    fun btfRangeOverMaxIsRejectedBeforeFullRead() {
        val length = Integer.MAX_VALUE.toLong() + 1
        val header =
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(0)
                .putInt(0)
                .putInt((length - 24).toInt())
                .array()
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the BTF source size. */
                override fun size() = length

                /** Records the requested BTF range read and returns its chunk when allowed. */
                override fun readFully(offset: Long, count: Int): ByteBuffer {
                    reads.incrementAndGet()
                    val bytes = ByteArray(count)
                    for (index in bytes.indices) {
                        val position = offset + index
                        if (position < header.size) bytes[index] = header[position.toInt()]
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the BTF range fixture. */
                override fun close() {}
            }
        }
        val material =
            (ExtractionCoordinator.convert(
                    TestSources.borrow(source), SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, StandardLimits.btf)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.LIMIT_EXCEEDED, material.state())
        assertNull(material.data())
        assertTrue(reads.get() <= 5)
    }
}
