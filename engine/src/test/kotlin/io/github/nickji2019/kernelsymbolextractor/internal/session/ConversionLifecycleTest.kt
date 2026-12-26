package io.github.nickji2019.kernelsymbolextractor.internal.session

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfData
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

internal class ConversionLifecycleTest {
    private val limits = TestFixtures.limits()
    private fun convert(source: ArtifactSource?) =
        ExtractionCoordinator.convert(source, SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, limits)

    @Test
    fun openFailureAndEmptySourceHaveTypedMaterials() {
        val unreadable = (convert(ArtifactSource { throw IOException("unavailable") })
                as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READ_FAILED, unreadable.state())
        assertNull(unreadable.sourceByteCount())
        assertEquals(DetectedFormat.UNKNOWN, unreadable.detectedFormat())
        val empty = (convert(TestFixtures.source(ByteArray(0)))
                as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.EMPTY, empty.state())
        assertEquals(UInt64.fromBits(0), empty.sourceByteCount())
    }

    @Test
    fun nullAndPreInterruptNeverOpenSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        assertTrue(convert(null) is BtfConversionOutcome.Rejected)
        try {
            Thread.currentThread().interrupt()
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                convert(source)
            )
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(0, opens.get())
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun closeFailureDiscardsMaterial() {
        val source = ArtifactSource {
            val bytes = TestFixtures.btf()
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int) = ByteChunk.copyOf(
                    ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                        .asReadOnlyBuffer()
                )

                override fun close() {
                    throw IOException("close failed")
                }
            }
        }
        assertEquals(
            FailureStage.CLEANUP,
            (convert(source) as BtfConversionOutcome.Failed).stage()
        )
    }

    @Test
    fun readErrorRetainsKnownSizeAndCompletedFormat() {
        val bytes = TestFixtures.btf()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (reads.incrementAndGet() > 2) throw IOException("read failed")
                    return ByteChunk.copyOf(
                        ByteBuffer.wrap(
                            bytes.copyOfRange(offset.toInt(), offset.toInt() + length)
                        ).asReadOnlyBuffer()
                    )
                }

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

    @Test
    fun readInterruptionCancelsAndClosesLease() {
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = 64L
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    Thread.currentThread().interrupt()
                    throw IOException("interrupted")
                }

                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        try {
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                convert(source)
            )
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, closes.get())
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun bootReadFailureKeepsOnlyCompletedConversionStep() {
        val bytes = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (reads.incrementAndGet() == 3) throw IOException("image scan failed")
                    return ByteChunk.copyOf(
                        ByteBuffer.wrap(
                            bytes.copyOfRange(offset.toInt(), offset.toInt() + length)
                        ).asReadOnlyBuffer()
                    )
                }

                override fun close() {}
            }
        }
        val material = (ExtractionCoordinator.convert(
            source, SourceKind.ANDROID_BOOT,
            BtfTarget.AARCH64_LE, limits
        ) as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READ_FAILED, material.state())
        assertEquals(DetectedFormat.ANDROID_BOOT, material.detectedFormat())
        assertEquals(
            listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE),
            material.conversionSteps().map { it.operation() })
    }

    @Test
    fun sourceContractFailureAndSizeLimitAreDistinct() {
        val bad = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = -1L
                override fun readFully(offset: Long, length: Int): ByteChunk = error("unreachable")
                override fun close() {}
            }
        }
        assertEquals(FailureStage.COORDINATION, (convert(bad) as BtfConversionOutcome.Failed).stage())
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val huge = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                override fun size() = limits.maxArtifactBytes().toBits() + 1
                override fun readFully(offset: Long, length: Int): ByteChunk = error("must not read")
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

    @Test
    fun btfRangeOverMaxIsRejectedBeforeFullRead() {
        val length = BtfData.MAX_BYTES.toLong() + 1
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0xeb9f.toShort()).put(1).put(0)
            .putInt(24).putInt(0).putInt(0).putInt(0).putInt((length - 24).toInt())
            .array()
        val reads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = length
                override fun readFully(offset: Long, count: Int): ByteChunk {
                    reads.incrementAndGet()
                    val bytes = ByteArray(count)
                    for (index in bytes.indices) {
                        val position = offset + index
                        if (position < header.size) bytes[index] = header[position.toInt()]
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                override fun close() {}
            }
        }
        val material = (ExtractionCoordinator.convert(
            source, SourceKind.RAW_BTF,
            BtfTarget.AARCH64_LE, StandardLimits.btf
        ) as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.LIMIT_EXCEEDED, material.state())
        assertNull(material.data())
        assertTrue(reads.get() <= 5)
    }
}
