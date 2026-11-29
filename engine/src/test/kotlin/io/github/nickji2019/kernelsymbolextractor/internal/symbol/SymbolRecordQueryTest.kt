package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.Optional
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.IOException
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.util.concurrent.atomic.AtomicInteger

internal class SymbolRecordQueryTest {
    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    private fun <T> measured(label: String, action: () -> T): T {
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        val result = action()
        println("e3a-scan-peak label=$label heapPoolPeakUsedBytes=" +
            pools.sumOf { it.peakUsage.used })
        return result
    }

    @Test fun exactFilterAndNeighborPreserveDistinctProbeIdentity() {
        val rows = "1000 T _text\n1200 T foo\n1200 D bar\n1300 D target\n".toByteArray()
        val input = SymbolInput.SystemMap(TestFixtures.source(rows))
        val function = FactQuery.SymbolLookup("function", "foo", AddressSpace.STATIC_VIRTUAL,
            SymbolFilter(Optional.of(SymbolCategory.FUNCTION), Optional.empty()), policy)
        val data = FactQuery.SymbolLookup("data", "foo", AddressSpace.STATIC_VIRTUAL,
            SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()), policy)
        val neighbor = FactQuery.SymbolNeighbor("neighbor", UInt64.fromBits(0x1300),
            AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.BEFORE,
            SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(function, data, neighbor))
        val completed = assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelExtractors.symbols().extract(request, input))
        val report = completed.report() as ProviderFactReport
        assertEquals(FactState.VALUE, report.result(function).state())
        assertEquals(FactState.NO_CANDIDATE, report.result(data).state())
        val value = report.result(neighbor).candidates().single().value()
        assertEquals(0x1200L, value.address().toBits())
        assertEquals(listOf("bar", "foo"), value.aliases().map { it.name() })
    }

    @Test fun textScanEmitsMatchesAndFinalReadyState() {
        val rows = "1000 T _text\n1200 T ZeroCopy_Receive\n1300 D zerocopy_stats\n".toByteArray()
        val input = SymbolInput.SystemMap(TestFixtures.source(rows))
        val selection = SymbolSelection.AllFragments(listOf("zero", "COPY"), SymbolFilter.any())
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(input, selection) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(listOf("ZeroCopy_Receive", "zerocopy_stats"),
            records.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record().name() })
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    @Test fun textScanAcceptsMoreThanOldSourceAndRecordLimits() {
        val first = "1000 T target\n".toByteArray()
        val row = ("1000 T filler" + "x".repeat(57) + "\n").toByteArray()
        val repeats = 1_000_001L
        val size = first.size + repeats * row.size
        assertTrue(size > 64L * 1024 * 1024)
        val closes = AtomicInteger()
        val largestRead = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    largestRead.updateAndGet { maxOf(it, length) }
                    val bytes = ByteArray(length)
                    for (i in bytes.indices) {
                        val at = offset + i
                        bytes[i] = if (at < first.size) first[at.toInt()]
                            else row[((at - first.size) % row.size).toInt()]
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        var matches = 0
        var terminal: KernelRecord.SourceEnd? = null
        val result = measured("text_over_old_limits") { KernelExtractors.scanSymbols(
            SymbolInput.SystemMap(source),
            SymbolSelection.ExactName("target", SymbolFilter.any())) { event ->
            if (event is KernelRecord.SymbolMatch) matches++
            if (event is KernelRecord.SourceEnd) terminal = event
        } }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result,
            if (result is ExtractionOutcome.Failed)
                "${result.stage()} ${result.failure().detailCode().value()}"
            else result.toString())
        assertEquals(1, matches)
        assertEquals(SourceState.READY, terminal!!.state())
        assertEquals(1, closes.get())
        assertTrue(largestRead.get() <= 65_536)
    }

    @Test fun textScanAcceptsLongValidLineAndConstantTextAnchorState() {
        val longName = "x".repeat(4097)
        val rows = "1000 T _text\n1000 T _text\n1200 T $longName\n1300 T target\n"
        val matches = ArrayList<KernelRecord.SymbolMatch>()
        val result = KernelExtractors.scanSymbols(
            SymbolInput.SystemMap(TestFixtures.source(rows.toByteArray())),
            SymbolSelection.Neighbor(UInt64.fromBits(0x250), AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE, SymbolFilter.any())) { event ->
            if (event is KernelRecord.SymbolMatch) matches += event
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(listOf(longName), matches.map { it.record().name() })
    }

    @Test fun elfScanAcceptsLargeSymtabStringTableAndName() {
        val name = "symbol_" + "x".repeat(4097)
        val symbolCount = 1_000_002L
        val symbolOffset = 320L
        val stringOffset = symbolOffset + symbolCount * 24L
        val stringSize = 64L * 1024 * 1024 + name.length + 2L
        val header = ByteArray(320)
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        header[0] = 0x7f
        "ELF".toByteArray().copyInto(header, 1)
        header[4] = 2
        header[5] = 1
        header[6] = 1
        h.putShort(16, 2).putShort(18, 183).putInt(20, 1)
            .putLong(40, 64).putShort(52, 64).putShort(58, 64).putShort(60, 4)
        h.putInt(128 + 4, 2).putLong(128 + 24, symbolOffset)
            .putLong(128 + 32, symbolCount * 24L).putInt(128 + 40, 2)
            .putLong(128 + 56, 24)
        h.putInt(192 + 4, 3).putLong(192 + 24, stringOffset)
            .putLong(192 + 32, stringSize)
        h.putInt(256 + 4, 1).putLong(256 + 8, 2)
        val symbol = ByteArray(24)
        ByteBuffer.wrap(symbol).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0, 1).put(4, 2).putShort(6, 3).putLong(8, 0x1234)
        val string = ("\u0000" + name + "\u0000").toByteArray()
        val segments = listOf(0L to header, symbolOffset + 24L to symbol,
            stringOffset to string)
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = stringOffset + stringSize
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val bytes = ByteArray(length)
                    for ((start, segment) in segments) {
                        val from = maxOf(start, offset)
                        val until = minOf(start + segment.size, offset + length)
                        if (from < until) System.arraycopy(segment, (from - start).toInt(),
                            bytes, (from - offset).toInt(), (until - from).toInt())
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        var found: SymbolRecord? = null
        var end: KernelRecord.SourceEnd? = null
        val result = measured("elf_over_old_limits") { KernelExtractors.scanSymbols(
            SymbolInput.Vmlinux(source),
            SymbolSelection.ExactName(name, SymbolFilter.any())) { event ->
            if (event is KernelRecord.SymbolMatch) found = event.record()
            if (event is KernelRecord.SourceEnd) end = event
        } }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result,
            if (result is ExtractionOutcome.Failed) result.failure().detailCode().value()
            else result.toString())
        assertEquals(name, found?.name())
        assertEquals(0x1234L, found?.address()?.toBits())
        assertEquals(SourceState.READY, end?.state())
    }

    @Test fun elfScanAcceptsExtendedSectionCountBeyondOldLimit() {
        val sections = 65_537
        val symbolOffset = 64 + sections * 64
        val stringOffset = symbolOffset + 48
        val bytes = ByteArray(stringOffset + 8)
        val h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        h.putShort(16, 2).putShort(18, 183).putInt(20, 1)
            .putLong(40, 64).putShort(52, 64).putShort(58, 64)
        h.putLong(64 + 32, sections.toLong())
        h.putInt(128 + 4, 2).putLong(128 + 24, symbolOffset.toLong())
            .putLong(128 + 32, 48).putInt(128 + 40, 2).putLong(128 + 56, 24)
        h.putInt(192 + 4, 3).putLong(192 + 24, stringOffset.toLong())
            .putLong(192 + 32, 8)
        h.putInt(256 + 4, 1).putLong(256 + 8, 2)
        h.putInt(symbolOffset + 24, 1).put(symbolOffset + 28, 2)
            .putShort(symbolOffset + 30, 3).putLong(symbolOffset + 32, 0x1234)
        "\u0000target\u0000".toByteArray().copyInto(bytes, stringOffset)
        var found: SymbolRecord? = null
        val result = KernelExtractors.scanSymbols(
            SymbolInput.Vmlinux(TestFixtures.source(bytes)),
            SymbolSelection.ExactName("target", SymbolFilter.any())) { event ->
            if (event is KernelRecord.SymbolMatch) found = event.record()
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(0x1234L, found?.address()?.toBits())
    }

    @Test fun lateReadAndRecoverableAllocationKeepDistinctTerminals() {
        val prefix = "1000 T target\n".toByteArray()
        val row = "1000 T filler\n".toByteArray()
        val firstBlock = ByteArray(65_536) { at ->
            if (at < prefix.size) prefix[at]
            else row[(at - prefix.size) % row.size]
        }
        fun scan(allocation: Boolean, badClose: Boolean): Pair<ExtractionOutcome<AnalysisSummary>,
            List<KernelRecord>> {
            val events = ArrayList<KernelRecord>()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = 65_537L
                    override fun readFully(offset: Long, length: Int): ByteChunk {
                        if (offset > 0) {
                            if (allocation) throw OutOfMemoryError("synthetic allocation")
                            throw IOException("synthetic late read")
                        }
                        return ByteChunk.copyOf(ByteBuffer.wrap(firstBlock).asReadOnlyBuffer())
                    }
                    override fun close() {
                        if (badClose) throw IOException("synthetic close")
                    }
                }
            }
            return KernelExtractors.scanSymbols(SymbolInput.SystemMap(source),
                SymbolSelection.ExactName("target", SymbolFilter.any())) { events += it } to events
        }
        val (readFailure, readEvents) = scan(false, false)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, readFailure)
        assertEquals(1, readEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(SourceState.READ_FAILED,
            readEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val (allocation, allocationEvents) = scan(true, false)
        assertEquals(FailureStage.RESOURCE,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, allocation).stage())
        assertEquals(1, allocationEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertTrue(allocationEvents.none { it is KernelRecord.SourceEnd })
        val (cleanup, _) = scan(true, true)
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, cleanup).stage())
    }

    @Test fun cleanupOverridesSinkFailureAndInterruption() {
        val bytes = "1000 T target\n".toByteArray()
        fun source(): ArtifactSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk =
                    ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length)
                        .asReadOnlyBuffer())
                override fun close(): Unit = throw IOException("synthetic close")
            }
        }
        val selected = SymbolSelection.ExactName("target", SymbolFilter.any())
        val sinkFailure = KernelExtractors.scanSymbols(SymbolInput.SystemMap(source()),
            selected) { event ->
            if (event is KernelRecord.SymbolMatch) throw IllegalStateException("synthetic sink")
        }
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, sinkFailure).stage())
        val interruption = try {
            KernelExtractors.scanSymbols(SymbolInput.SystemMap(source()), selected) { event ->
                if (event is KernelRecord.SymbolMatch) Thread.currentThread().interrupt()
            }
        } finally { Thread.interrupted() }
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, interruption).stage())
    }

    @Test fun relativeNeighborHandlesMillionRepeatedOrConflictingTextAnchors() {
        val row = "00001000 T _text\n".toByteArray()
        val finalRow = "00001200 D target\n".toByteArray()
        val repetitions = 1_000_001L
        val digits = "0123456789abcdef"
        fun source(distinct: Boolean): ArtifactSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = repetitions * row.size + finalRow.size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val result = ByteArray(length)
                    for (i in result.indices) {
                        val at = offset + i
                        if (at >= repetitions * row.size) {
                            result[i] = finalRow[(at - repetitions * row.size).toInt()]
                        } else {
                            val column = (at % row.size).toInt()
                            result[i] = if (distinct && column < 8) {
                                val address = 0x1000 + at / row.size
                                digits[((address ushr ((7 - column) * 4)) and 15).toInt()].code.toByte()
                            } else row[column]
                        }
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        for (distinct in listOf(false, true)) {
            val matches = ArrayList<SymbolRecord>()
            var end: KernelRecord.SourceEnd? = null
            val outcome = KernelExtractors.scanSymbols(
                SymbolInput.SystemMap(source(distinct)),
                SymbolSelection.Neighbor(UInt64.fromBits(0x300), AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.BEFORE,
                    SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()))) { event ->
                if (event is KernelRecord.SymbolMatch) matches += event.record()
                if (event is KernelRecord.SourceEnd) end = event
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(if (distinct) SourceState.SYMBOL_ABSENT else SourceState.READY,
                end!!.state())
            assertEquals(if (distinct) emptyList<String>() else listOf("target"),
                matches.map { it.name() })
        }
    }

    @Test fun textRelativeNeighborUsesUniqueTextAnchorAndReturnsRawRecord() {
        val rows = "1000 T _text\n1200 T before\n1300 T exact\n1400 T after\n".toByteArray()
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.SystemMap(TestFixtures.source(rows)),
            SymbolSelection.Neighbor(UInt64.fromBits(0x300), AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE, SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals("before", match.name())
        assertEquals(0x1200L, match.address().toBits())
        assertEquals(AddressSpace.STATIC_VIRTUAL, match.addressSpace())
    }

    @Test fun neighborUsesUnsignedStrictOrderAndCategoryBeforeSelection() {
        val rows = "1 T low\n7fffffffffffffff T middle\nfffffffffffffffe D near\n".toByteArray()
        val input = SymbolInput.SystemMap(TestFixtures.source(rows))
        val records = ArrayList<KernelRecord.SymbolMatch>()
        val outcome = KernelExtractors.scanSymbols(input,
            SymbolSelection.Neighbor(UInt64.fromBits(-1L), AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter(Optional.of(SymbolCategory.FUNCTION), Optional.empty()))) { record ->
            if (record is KernelRecord.SymbolMatch) records += record
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(listOf("middle"), records.map { it.record().name() })
    }

    @Test fun unorderedAliasesAndMultipleTargetsKeepIndependentNeighborResults() {
        val rows = ("300 D data\n200 T beta\n100 T _text\n" +
            "200 T alpha\n0 T redacted\n").toByteArray()
        val before = FactQuery.SymbolNeighbor("before", UInt64.fromBits(0x250),
            AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.BEFORE,
            SymbolFilter.any(), policy)
        val after = FactQuery.SymbolNeighbor("after", UInt64.fromBits(0x250),
            AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.AFTER,
            SymbolFilter.any(), policy)
        val filtered = FactQuery.SymbolNeighbor("filtered", UInt64.fromBits(0x200),
            AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.BEFORE,
            SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()), policy)
        val report = assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelExtractors.symbols().extract(AnalysisRequest(listOf(before, after, filtered)),
                SymbolInput.SystemMap(TestFixtures.source(rows)))).report() as ProviderFactReport
        val previous = report.result(before).candidates().single().value()
        assertEquals(0x200L, previous.address().toBits())
        assertEquals(listOf("alpha", "beta"), previous.aliases().map { it.name() })
        assertEquals(0x300L, report.result(after).candidates().single().value().address().toBits())
        assertEquals(FactState.NO_CANDIDATE, report.result(filtered).state())
    }

    @Test fun missingTextAnchorDoesNotProduceRelativeNeighbor() {
        val rows = "1200 T before\n1300 T after\n".toByteArray()
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.SystemMap(TestFixtures.source(rows)),
            SymbolSelection.Neighbor(UInt64.fromBits(0x300), AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE, SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertTrue(records.none { it is KernelRecord.SymbolMatch })
        assertEquals(SourceState.SYMBOL_ABSENT,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    @Test fun malformedLaterRecordInvalidatesEarlierMatch() {
        val input = SymbolInput.SystemMap(TestFixtures.source(
            "1000 T _text\n1200 T target\nnot a symbol\n".toByteArray()))
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(input,
            SymbolSelection.ExactName("target", SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(1, records.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(SourceState.SOURCE_CORRUPT,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
    }

    @Test fun sinkFailureHasNoSummaryAndClosesSource() {
        val closes = AtomicInteger()
        val input = SymbolInput.SystemMap(TestFixtures.source(
            "1000 T _text\n1200 T target\n".toByteArray(), closes = closes))
        val outcome = KernelExtractors.scanSymbols(input,
            SymbolSelection.ExactName("target", SymbolFilter.any())) { record ->
            if (record is KernelRecord.SymbolMatch) throw IllegalStateException("sink")
        }
        assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
        assertEquals(1, closes.get())
    }
}
