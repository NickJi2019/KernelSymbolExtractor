package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AccessDeniedException
import java.util.Collections
import java.util.IdentityHashMap
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BtfDiscoveryBufferTest {
    private val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar")))

    @Test
    fun scanAndConversionReuseOneArrayIncludingShortFinalBlock() {
        for (scan in listOf(true, false)) {
            val source = TrackingSource(image())
            if (scan) {
                val records = ArrayList<KernelRecord>()
                assertInstanceOf(ExtractionOutcome.Completed::class.java,
                    TestSources.scanImage(request, source, BtfTarget.AARCH64_LE, records::add))
                assertEquals(SourceState.BTF_ABSENT, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            } else {
                val result = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(source, BtfTarget.AARCH64_LE))
                assertEquals(SourceState.BTF_ABSENT, result.material().state())
            }
            assertEquals(listOf(0L to 65539, 65536L to 65539, 131072L to 65539, 196608L to 7), source.fills)
            assertEquals(1, source.arrays.size)
            assertEquals(1, source.closes)
        }
    }

    @Test
    fun signaturesOnBothSidesOfScanBoundaryKeepCompleteValuesAndSnapshotBytes() {
        val btf = TestFixtures.btf()
        for (offset in 65533..65537) {
            val bytes = image().also { btf.copyInto(it, offset) }
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                TestSources.scanImage(request, TrackingSource(bytes), BtfTarget.AARCH64_LE, records::add))
            assertEquals(listOf(4L), records.filterIsInstance<KernelRecord.ScalarCandidate>()
                .map { (it.value() as FactValue.OffsetValue).value().toBits() })
            assertEquals(1, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
            val converted = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                TestSources.convertImage(TrackingSource(bytes), BtfTarget.AARCH64_LE)).material()
            assertEquals(SourceState.READY, converted.state())
            val actual = ByteArray(converted.data().remaining())
            converted.data().get(actual)
            assertArrayEquals(btf, actual)
        }
    }

    @Test
    fun bigEndianMagicAcrossWindowIsDetectedEvenForLittleEndianTarget() {
        val bytes = image()
        TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN).copyInto(bytes, 65535)
        val records = ArrayList<KernelRecord>()
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            TestSources.scanImage(request, TrackingSource(bytes), BtfTarget.AARCH64_LE, records::add))
        val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.PARTIAL, end.state())
        assertEquals("btf.target_mismatch", end.reason().value())
        assertEquals(1, end.damageObservations().size)
        assertTrue(records.none { it is KernelRecord.ScalarCandidate })
        val converted = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            TestSources.convertImage(TrackingSource(bytes), BtfTarget.AARCH64_LE))
        assertEquals(SourceState.TARGET_MISMATCH, converted.material().state())
    }

    @Test
    fun partialFillFailureDoesNotScanStaleBytesOrChangeFailureClassification() {
        for (fault in listOf("io", "denied", "short", "interrupt")) {
            val source = TrackingSource(image(), fault)
            val records = ArrayList<KernelRecord>()
            try {
                val result = TestSources.scanImage(request, source, BtfTarget.AARCH64_LE, records::add)
                when (fault) {
                    "short" -> {
                        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
                        assertEquals("input.source_contract", failed.failure().detailCode().value())
                    }
                    "interrupt" -> assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
                    else -> {
                        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
                        val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
                        assertEquals(if (fault == "denied") SourceState.DENIED else SourceState.READ_FAILED, end.state())
                        assertEquals(if (fault == "denied") "input.denied" else "input.read_failed", end.reason().value())
                    }
                }
                assertTrue(records.none { it is KernelRecord.ScalarCandidate })
                assertEquals(1, source.closes)
                assertEquals(2, source.fills.size)
            } finally {
                Thread.interrupted()
            }
        }
    }

    private fun image() = ByteArray(3 * 65536 + 7).also {
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(it, 56)
        ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, it.size.toLong())
    }

    private class TrackingSource(val bytes: ByteArray, val fault: String? = null) : ArtifactSource {
        val fills = ArrayList<Pair<Long, Int>>()
        val arrays = Collections.newSetFromMap(IdentityHashMap<ByteArray, Boolean>())
        var closes = 0
        override fun openRead() = object : ArtifactSource.ReadLease {
            override fun size() = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteBuffer =
                ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
            override fun readInto(offset: Long, destination: ByteBuffer) {
                fills += offset to destination.remaining()
                arrays += destination.array()
                if (offset == 65536L && fault != null) {
                    destination.put(0)
                    when (fault) {
                        "io" -> throw IOException("injected")
                        "denied" -> throw AccessDeniedException("injected")
                        "short" -> return
                        "interrupt" -> { Thread.currentThread().interrupt(); throw IOException("injected") }
                    }
                }
                destination.put(bytes, offset.toInt(), destination.remaining())
            }
            override fun close() { closes++ }
        }
    }
}
