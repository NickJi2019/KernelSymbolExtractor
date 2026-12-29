package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.provider.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BtfNameBoundaryTest {
    // Forty string windows exceed the unchanged sixteen-window reader cache. References cycle
    // across them so retaining the old per-name reads cannot accidentally pass the read bound.
    private fun scatteredNames(endian: Endianness, unicodeTail: Boolean = false): ByteArray {
        val window = 16_384
        val strings = ByteArray(40 * window)
        for (page in 0 until 40) "entry\u0000".toByteArray().copyInto(strings, page * window + 32)
        if (unicodeTail) "¢".toByteArray(Charsets.UTF_8).copyInto(strings, strings.size - 3)
        val typeBytes = 16 + 256 * 24
        val out = ByteBuffer.allocate(24 + typeBytes + strings.size)
            .order(if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        out.putShort(0xeb9f.toShort()).put(1.toByte()).put(0.toByte()).putInt(24)
            .putInt(0).putInt(typeBytes).putInt(typeBytes).putInt(strings.size)
        out.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
        repeat(256) { ordinal ->
            val name = (ordinal * 13 % 40) * window + 32
            out.putInt(name).putInt((4 shl 24) or 1).putInt(4)
                .putInt(name).putInt(1).putInt(0)
        }
        return out.put(strings).array()
    }

    @Test
    fun completedAsciiScanAvoidsRefillingWindowsForTypeAndMemberNameBoundaries() {
        for (endian in Endianness.values()) for (partial in listOf(false, true)) {
            val reads = ArrayList<Int>()
            for (unicode in listOf(false, true)) {
                val bytes = scatteredNames(endian, unicode)
                var calls = 0
                val source = object : BoundedReader {
                    override val size = bytes.size.toLong()
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        calls++
                        return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                    }
                }
                val index = BtfIndex.parse(BtfByteReader.Source(source, endian), endian,
                    StandardLimits.btf, OperationCheckpoint(), streaming = true,
                    allowPartialPrefix = partial)
                reads += calls
                assertFalse(index.hasDamage)
                assertEquals(List(256) { 4L },
                    index.typeSizes("entry", 256, OperationCheckpoint()).map { it.value })
                assertEquals(List(256) { 0L },
                    index.memberOffsets("entry", listOf("entry"), 256, OperationCheckpoint()).map { it.value })
            }
            assertTrue(reads[0] <= 44, "ASCII should read the 41 input windows with only boundary revisits: $reads")
            assertTrue(reads[1] > reads[0] * 3, "non-ASCII retains the existing per-name boundary reads: $reads")
        }
    }

    @Test
    fun asciiProofPreservesOffsetBoundsAndFirstFaultDiagnostics() {
        for (endian in Endianness.values()) for (partial in listOf(false, true)) {
            val bytes = scatteredNames(endian)
            val view = ByteBuffer.wrap(bytes)
                .order(if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            view.putInt(40, 40 * 16_384) // First struct's name is one past the string table.
            view.putInt(76, -1) // Second struct's member name is an unsigned out-of-range offset.
            view.putInt(104, 999_999) // Third struct's member type is invalid; its name remains valid.
            val index = BtfIndex.parse(BtfByteReader.Memory(view, endian), endian,
                StandardLimits.btf, OperationCheckpoint(), streaming = true,
                allowPartialPrefix = partial)
            assertTrue(index.stringFaults.isEmpty())
            assertEquals(listOf(
                BtfIndex.RecordFault(2, 4, null, 40, 4, "btf.malformed"),
                BtfIndex.RecordFault(3, 4, "entry", 76, 4, "btf.malformed"),
                BtfIndex.RecordFault(4, 4, "entry", 104, 4, "btf.malformed")),
                index.recordFaults.values.toList())
        }
    }

    @Test
    fun incompleteSequentialStringReadStillPropagatesItsTypedFailure() {
        for (endian in Endianness.values()) for (partial in listOf(false, true)) {
            val bytes = scatteredNames(endian)
            val failure = InputFailed(StableCode("input.read_failed"))
            val source = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset == 20L * 16_384) throw failure
                    return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                }
            }
            assertSame(failure, assertThrows(InputFailed::class.java) {
                BtfIndex.parse(BtfByteReader.Source(source, endian), endian,
                    StandardLimits.btf, OperationCheckpoint(), streaming = true,
                    allowPartialPrefix = partial)
            })
        }
    }

    private data class Fixture(val bytes: ByteArray, val extended: String)

    private fun fixture(endianness: Endianness): Fixture {
        // The lookup hash of A followed by these 16 bytes equals the hash of A.
        // All suffix bytes are ASCII; the actual BTF name still ends at the first NUL.
        val base = BigInteger.valueOf(31)
        val prefixHash = BigInteger.valueOf(1125899906842597L).multiply(base).add(BigInteger.valueOf(65))
        var residual = prefixHash.multiply(BigInteger.ONE.subtract(base.pow(16))).mod(BigInteger.ONE.shiftLeft(64))
        val extended = ByteArray(17)
        extended[0] = 'A'.code.toByte()
        for (i in 16 downTo 2) {
            val parts = residual.divideAndRemainder(base)
            extended[i] = parts[1].toByte()
            residual = parts[0]
        }
        check(residual == BigInteger.ZERO)
        val strings = byteArrayOf(0) + extended + byteArrayOf(0) + "box\u0000enum\u0000雪\u0000".toByteArray()
        val box = extended.size + 2
        val enumName = box + 4
        val snow = enumName + 5
        val typeBytes = 108
        val out = ByteBuffer.allocate(24 + typeBytes + strings.size)
            .order(if (endianness == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        out.putShort(0xeb9f.toShort()).put(1).put(0).putInt(24)
            .putInt(0).putInt(typeBytes).putInt(typeBytes).putInt(strings.size)
        out.putInt(1).putInt(1 shl 24).putInt(4).putInt(32)
        out.putInt(box).putInt((4 shl 24) or 1).putInt(4)
            .putInt(1).putInt(1).putInt(0)
        out.putInt(enumName).putInt((6 shl 24) or 1).putInt(4)
            .putInt(1).putInt(7)
        out.putInt(0).putInt(1 shl 24).putInt(8).putInt(64)
        out.putInt(box + 1).putInt(1 shl 24).putInt(2).putInt(16)
        out.putInt(snow).putInt(1 shl 24).putInt(1).putInt(8)
        out.put(strings)
        assertEquals(out.capacity(), out.position())
        return Fixture(out.array(), extended.toString(Charsets.US_ASCII))
    }

    private fun index(fixture: Fixture, endian: Endianness): BtfIndex = BtfIndex.parse(
        BtfByteReader.Memory(ByteBuffer.wrap(fixture.bytes), endian), endian,
        StandardLimits.btf, OperationCheckpoint(), streaming = true)

    private fun queries(extended: String): List<FactQuery<*>> = listOf(
        FactQuery.typeSize("A"), FactQuery.typeSize(extended),
        FactQuery.memberOffset("box", "A"), FactQuery.memberOffset("box", extended),
        FactQuery.enumValue("enum", "A"), FactQuery.enumValue("enum", extended))

    @Test
    fun compactLookupsRespectNulWhileKeepingEmptySuffixAndUnicodeNames() {
        for (endian in listOf(Endianness.LITTLE, Endianness.BIG)) {
            val fixture = fixture(endian)
            val index = index(fixture, endian)
            val checkpoint = OperationCheckpoint()
            for ((name, size) in listOf("A" to 4L, "box" to 4L, "ox" to 2L, "" to 8L, "雪" to 1L))
                assertEquals(listOf(size), index.typeSizes(name, 8, checkpoint).map { it.value })
            for (name in listOf(fixture.extended, "A\u0000", "\u0000", "bo", "boxing"))
                assertTrue(index.typeSizes(name, 8, checkpoint).isEmpty())
            assertEquals(listOf(0L), index.memberOffsets("box", listOf("A"), 8, checkpoint).map { it.value })
            assertEquals(listOf(7L), index.enumValues("enum", "A", 8, checkpoint).map { it.value })
            for (name in listOf(fixture.extended, "A\u0000", "\u0000")) {
                assertTrue(index.memberOffsets("box", listOf(name), 8, checkpoint).isEmpty())
                assertTrue(index.enumValues("enum", name, 8, checkpoint).isEmpty())
            }
        }
    }

    @Test
    fun streamingHashPrefilterCannotMatchAcrossAStringTerminator() {
        for (endian in listOf(Endianness.LITTLE, Endianness.BIG)) {
            val fixture = fixture(endian)
            val hits = Array(6) { mutableListOf<Long>() }
            val finished = mutableListOf<Pair<Int, Boolean>>()
            index(fixture, endian).scanQueries(queries(fixture.extended), OperationCheckpoint(),
                { ordinal, found -> hits[ordinal].add(found.value) },
                { _, _, _ -> fail<Unit>("no layout query") },
                { ordinal, found, problem -> assertNull(problem); finished.add(ordinal to found) })
            assertEquals(listOf(listOf(4L), emptyList(), listOf(0L), emptyList(), listOf(7L), emptyList()), hits.toList())
            assertEquals((0..5).map { it to (it % 2 == 0) }, finished)
        }
    }

    @Test
    fun publicScanReportsMissingNamesWithoutRejectingTheWholeRequest() {
        for (endian in listOf(Endianness.LITTLE, Endianness.BIG)) {
            val fixture = fixture(endian)
            val request = AnalysisRequest(queries(fixture.extended))
            val target = if (endian == Endianness.LITTLE) BtfTarget.AARCH64_LE else BtfTarget.AARCH64_BE
            val prepared = KernelResources.prepare(KernelSource.rawBtf(ByteBuffer.wrap(fixture.bytes), target))
            assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
            (prepared as PreparationOutcome.Ready).resources().use { owner ->
                val records = mutableListOf<KernelRecord>()
                val outcome = KernelExtractors.scan(request,
                    ProviderCall(KernelExtractors.btf(), owner.resources().single()), KernelRecordSink(records::add))
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                assertEquals(listOf(0, 2, 4), records.filterIsInstance<KernelRecord.ScalarCandidate>()
                    .map { it.candidate().factOrdinal() })
                assertEquals(listOf(1, 3, 5), records.filterIsInstance<KernelRecord.FactEnd.Missing>()
                    .map { it.factOrdinal() })
                assertEquals(ProviderTerminalState.COMPLETED, records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            }
        }
    }
}
