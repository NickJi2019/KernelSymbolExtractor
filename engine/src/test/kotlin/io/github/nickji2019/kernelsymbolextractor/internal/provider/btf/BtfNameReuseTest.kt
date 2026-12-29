/* Verifies shared root-name lookup without sharing query or recovery conclusions. */
package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalReadFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class BtfNameReuseTest {
    private val checkpoint = OperationCheckpoint()

    private fun parse(bytes: ByteArray, metrics: BtfScanMetrics = BtfScanMetrics()) =
        BtfIndex.parse(BtfByteReader.Memory(ByteBuffer.wrap(bytes), Endianness.LITTLE, metrics),
            Endianness.LITTLE, StandardLimits.btf, checkpoint, streaming = true,
            metrics = metrics, allowPartialPrefix = true)

    @Test
    fun fifteenRepeatedQueriesUseOneRootPassIncludingMissingNames() {
        for (name in listOf("foo", "missing")) {
            val oldMetrics = BtfScanMetrics()
            val freshMetrics = BtfScanMetrics()
            val old = parse(TestFixtures.btf(), oldMetrics)
            val fresh = parse(TestFixtures.btf(), freshMetrics)
            val expected = List(15) { old.memberOffsets(name, listOf("bar"), Int.MAX_VALUE, checkpoint) }
            fresh.prepareRepeatedNames(List(15) { name }.asSequence(), checkpoint)
            val actual = List(15) { fresh.memberOffsets(name, listOf("bar"), Int.MAX_VALUE, checkpoint) }
            assertEquals(expected, actual)
            assertEquals(15L, oldMetrics.nameLookupPasses)
            assertEquals(1L, freshMetrics.nameLookupPasses)
            assertEquals(15L, freshMetrics.nameLookupReuses)
            assertEquals(if (name == "foo") 1L else 0L, freshMetrics.maxRetainedNameIds)
            println("name-reuse name=$name passes=15->1 reuses=15 retained=${freshMetrics.maxRetainedNameIds}")
        }
    }

    @Test
    fun providerPreparesRepeatedNamesButSingleUseDoesNotBuildAnIndex() {
        val bytes = TestFixtures.btf()
        val material = BtfMaterial(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
            BtfTarget.AARCH64_LE, SourceState.READY, StableCode("btf.ready"),
            UInt64.fromBits(bytes.size.toLong()), emptyList(), TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val probes = List(15) { RequestedProbe("field.$it", ProbeSpec.BtfMemberOffset("foo", listOf("bar"))) }
        val metrics = BtfScanMetrics()
        val report = BtfEvidenceProvider.collect(listOf(material), probes, StandardLimits.btf,
            checkpoint, TestFixtures.producer, metrics)
        assertEquals(ProviderTerminalState.COMPLETED, report.terminal())
        assertEquals(probes.map { it.key }, report.sources().single().observations().map { it.factKey() })
        assertEquals(15, report.sources().single().observations().size)
        assertEquals(1L, metrics.nameLookupPasses)
        assertEquals(15L, metrics.nameLookupReuses)
        val singleMetrics = BtfScanMetrics()
        val index = parse(bytes, singleMetrics)
        index.prepareRepeatedNames(sequenceOf("foo", "int"), checkpoint)
        assertEquals(0L, singleMetrics.nameLookupPasses)
        index.memberOffsets("foo", listOf("bar"), Int.MAX_VALUE, checkpoint)
        assertEquals(1L, singleMetrics.nameLookupPasses)
        assertEquals(0L, singleMetrics.nameLookupReuses)
        assertEquals(0L, singleMetrics.maxRetainedNameIds)
    }

    @Test
    fun mixedKindsAndDuplicateRootsKeepAllMatchesAndTheirOrder() {
        val bytes = table(listOf(
            intArrayOf(1, 1 shl 24, 4, 32),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 0),
            intArrayOf(5, (6 shl 24) or 1, 4, 12, 7),
            intArrayOf(5, (4 shl 24) or 1, 16, 10, 1, 32)))
        val old = parse(bytes)
        val metrics = BtfScanMetrics()
        val fresh = parse(bytes, metrics)
        fresh.prepareRepeatedNames(sequenceOf("root", "root", "root"), checkpoint)
        assertEquals(listOf(0L, 4L), fresh.memberOffsets("root", listOf("a"), 10, checkpoint).map { it.value })
        assertEquals(old.typeSizes("root", 10, checkpoint), fresh.typeSizes("root", 10, checkpoint))
        assertEquals(listOf(8L, 4L, 16L), fresh.typeSizes("root", 10, checkpoint).map { it.value })
        assertEquals(old.enumValues("root", "value", 10, checkpoint), fresh.enumValues("root", "value", 10, checkpoint))
        assertEquals("btf.ambiguous", assertThrows(BtfProblem::class.java) { fresh.structLayout("root", checkpoint) }.code)
        assertEquals(1L, metrics.nameLookupPasses)
        assertEquals(3L, metrics.maxRetainedNameIds)
    }

    @Test
    fun faultySameNameRecordRemainsVisibleToRecoveryUniqueness() {
        val bytes = table(listOf(
            intArrayOf(1, 1 shl 24, 4, 32),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 0),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 999, 0)))
        val old = parse(bytes)
        val fresh = parse(bytes)
        assertTrue(fresh.hasDamage)
        fresh.prepareRepeatedNames(sequenceOf("root", "root"), checkpoint)
        assertEquals(old.damageObservation(), fresh.damageObservation())
        assertEquals(old.structLayout("root", checkpoint), fresh.structLayout("root", checkpoint))
        for (index in listOf(old, fresh)) {
            assertNotNull(index.structLayout("root", checkpoint))
            assertEquals("btf.ambiguous", assertThrows(BtfProblem::class.java) {
                index.validateRecoveryTypeName("root", checkpoint)
            }.code)
            assertTrue(index.hasRelevantFault(ProbeSpec.BtfStructLayout("root")))
        }
    }

    @Test
    fun damagedNameOffsetsAndValidStringSuffixKeepBoundedMatching() {
        // A malformed UTF-8 string begins at 18; its valid suffix "root" begins at 19.
        val strings = "\u0000int\u0000root\u0000a\u0000value\u0000".toByteArray() + byteArrayOf(0xff.toByte()) + "root\u0000".toByteArray()
        for (badOffset in listOf(999, strings.size - 2)) {
            val bytes = table(listOf(
                intArrayOf(1, 1 shl 24, 4, 32),
                intArrayOf(19, (4 shl 24) or 1, 8, 10, 1, 0),
                intArrayOf(badOffset, (6 shl 24) or 1, 4, 12, 7)), strings)
            val old = parse(bytes)
            val fresh = parse(bytes)
            assertTrue(fresh.hasDamage)
            fresh.prepareRepeatedNames(sequenceOf("root", "root", "missing", "missing"), checkpoint)
            assertEquals(old.damageObservation(), fresh.damageObservation())
            assertEquals(old.structLayout("root", checkpoint), fresh.structLayout("root", checkpoint))
            assertNotNull(fresh.structLayout("root", checkpoint))
            assertEquals(old.typeSizes("missing", 10, checkpoint, true), fresh.typeSizes("missing", 10, checkpoint, true))
            fresh.validateRecoveryTypeName("root", checkpoint)
        }
    }

    @Test
    fun normalScanRetainsAllLayoutCandidatesAndUsesOneNamePass() {
        val bytes = TestFixtures.btf(duplicate = true)
        val metrics = BtfScanMetrics()
        val index = parse(bytes, metrics)
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val queries = listOf(FactQuery.memberOffset("foo", "bar", policy), FactQuery.structLayout("foo", policy))
        val scalars = ArrayList<Long>()
        val layouts = ArrayList<Int>()
        val finishes = ArrayList<Pair<Int, Boolean>>()
        index.scanQueries(queries, checkpoint,
            emit = { ordinal, found -> assertEquals(0, ordinal); scalars.add(found.value) },
            emitLayout = { ordinal, found, emit ->
                assertEquals(1, ordinal)
                layouts.add(found.typeId)
                val steps = ArrayList<BtfIndex.LayoutStep>()
                emit(steps::add)
                assertTrue(steps.first() is BtfIndex.LayoutStep.Begin)
                assertEquals(BtfIndex.LayoutStep.End, steps.last())
            },
            finish = { ordinal, found, problem -> assertNull(problem); finishes.add(ordinal to found) })
        assertEquals(listOf(4L, 8L), scalars)
        assertEquals(listOf(2, 4), layouts)
        assertEquals(listOf(0 to true, 1 to true), finishes)
        assertEquals(1L, metrics.nameLookupPasses)
    }

    @Test
    fun interruptedPreparationDoesNotPublishPartialHitsAndCanBeRetried() {
        val index = parse(TestFixtures.btf())
        try {
            Thread.currentThread().interrupt()
            assertThrows(OperationStop::class.java) {
                index.prepareRepeatedNames(sequenceOf("foo", "foo"), checkpoint)
            }
        } finally {
            Thread.interrupted()
        }
        assertEquals(listOf(4L), index.memberOffsets("foo", listOf("bar"), 10, checkpoint).map { it.value })
        index.prepareRepeatedNames(sequenceOf("foo", "foo"), checkpoint)
        assertEquals(listOf(4L), index.memberOffsets("foo", listOf("bar"), 10, checkpoint).map { it.value })
    }

    @Test
    fun readFailureAfterAHitDoesNotPublishAnIncompleteNameIndex() {
        val records = listOf(
            intArrayOf(1, 1 shl 24, 4, 32),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 0)) +
            List(32768) { intArrayOf(1, 1 shl 24, 4, 32) } +
            listOf(intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 32))
        val bytes = table(records)
        var armed = false
        var reads = 0
        val failure = OptionalReadFailed()
        val source = object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                if (armed && ++reads == 3) throw failure
                return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
            }
        }
        val metrics = BtfScanMetrics()
        val index = BtfIndex.parse(BtfByteReader.Source(source, Endianness.LITTLE, metrics),
            Endianness.LITTLE, StandardLimits.btf, checkpoint, streaming = true,
            metrics = metrics, allowPartialPrefix = true)
        armed = true
        assertSame(failure, assertThrows(OptionalReadFailed::class.java) {
            index.prepareRepeatedNames(sequenceOf("root", "root"), checkpoint)
        })
        armed = false
        assertEquals(listOf(0L, 4L), index.memberOffsets("root", listOf("a"), 10, checkpoint).map { it.value })
        assertEquals(0L, metrics.nameLookupReuses)
        index.prepareRepeatedNames(sequenceOf("root", "root"), checkpoint)
        assertEquals(listOf(0L, 4L), index.memberOffsets("root", listOf("a"), 10, checkpoint).map { it.value })
        assertEquals(1L, metrics.nameLookupReuses)
    }

    @Test
    fun damagedImageScanSharesRootLocationButStillChecksLayoutRecovery() {
        val bytes = table(listOf(
            intArrayOf(1, 1 shl 24, 4, 32),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 0),
            intArrayOf(0, 31 shl 24, 0)))
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("root", "a", policy),
            FactQuery.typeSize("root", policy), FactQuery.structLayout("root", policy)))
        val metrics = BtfScanMetrics()
        val records = ArrayList<KernelRecord>()
        val outcome = BtfScanCoordinator.scanSource(request,
            TestSources.borrow(TestFixtures.source(TestFixtures.image(bytes))),
            SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE, KernelRecordSink { records.add(it) }, metrics)
        assertTrue(outcome is ExtractionOutcome.Completed<*>, outcome.toString())
        assertEquals(3, records.filterIsInstance<KernelRecord.RecoveryCandidate>().size)
        assertTrue(records.filterIsInstance<KernelRecord.SourceEnd>().any { it.state() == SourceState.PARTIAL })
        assertEquals(1L, metrics.nameLookupPasses)
        assertEquals(4L, metrics.nameLookupReuses)
        println("damaged-image passes=1 reuses=4 recoveryCandidates=3")
    }

    private fun table(records: List<IntArray>, strings: ByteArray = "\u0000int\u0000root\u0000a\u0000value\u0000".toByteArray()): ByteArray {
        val typeBytes = records.sumOf { it.size * 4 }
        val buffer = ByteBuffer.allocate(24 + typeBytes + strings.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0xeb9f.toShort()).put(1).put(0).putInt(24).putInt(0)
            .putInt(typeBytes).putInt(typeBytes).putInt(strings.size)
        records.forEach { record -> record.forEach(buffer::putInt) }
        buffer.put(strings)
        return buffer.array()
    }
}
