/*
 * Exercises symbol scanning, query matching, resource ownership, and analyzer consistency across
 * synthetic limits and available kernel artifacts.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.LegacySymbolOracle
import io.github.nickji2019.kernelsymbolextractor.PreparedAnalyzerTestSupport
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.symbol.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import java.io.IOException
import java.io.RandomAccessFile
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/** Checks the symbol record query and streaming behavior exposed by the legacy symbol oracle. */
internal class SymbolRecordQueryTest {
    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    /**
     * Wraps each supported symbol input in the corresponding kernel input while retaining its
     * source and address metadata.
     */
    private fun SymbolInput.asKernelInput(): KernelInput =
        when (this) {
            is SymbolInput.SystemMap -> TestSources.inputSystemMap(source())
            is SymbolInput.KallsymsText -> TestSources.inputKallsymsText(source(), declaredSpace())
            is SymbolInput.ProcKallsyms -> TestSources.inputProcKallsyms(source())
            is SymbolInput.AndroidBoot ->
                TestSources.inputAndroidBoot(source(), BtfTarget.AARCH64_LE, UInt64.fromBits(0))

            is SymbolInput.Arm64Image -> TestSources.inputArm64Image(source(), BtfTarget.AARCH64_LE)
            is SymbolInput.Vmlinux -> TestSources.inputVmlinux(source(), BtfTarget.AARCH64_LE)
        }

    /**
     * Runs an action after resetting heap-pool peak counters and prints the peak usage under the
     * supplied label.
     */
    private fun <T> measured(label: String, action: () -> T): T {
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        val result = action()
        println(
            "e3a-scan-peak label=$label heapPoolPeakUsedBytes=" + pools.sumOf { it.peakUsage.used })
        return result
    }

    /**
     * Opens a random-access file lease for reading the specified artifact and closes the file with
     * the lease.
     */
    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        val size = file.length()
        object : ArtifactSource.ReadLease {
            /** Returns the opened file's captured length. */
            override fun size() = size

            /** Reads the requested byte range from the file and returns it as a read-only chunk. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val bytes = ByteArray(length)
                file.seek(offset)
                file.readFully(bytes)
                return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            /** Closes the random-access file backing this lease. */
            override fun close() {
                file.close()
            }
        }
    }

    /**
     * Returns the hexadecimal address from the first input line ending in the requested symbol
     * name.
     */
    private fun rawTextAddress(path: Path, name: String): Long =
        Files.newBufferedReader(path).useLines { rows ->
            rows.first { it.endsWith(" $name") }.substringBefore(' ').toULong(16).toLong()
        }

    /** Computes the lowercase hexadecimal SHA-256 digest of the file contents. */
    private fun sha256(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Checks that exact symbol filters and neighbor queries retain separate probe identities and
     * return the expected aliases.
     */
    @Test
    fun exactFilterAndNeighborPreserveDistinctProbeIdentity() {
        val rows = "1000 T _text\n1200 T foo\n1200 D bar\n1300 D target\n".toByteArray()
        val input = TestSources.symbolSystemMap(TestFixtures.source(rows))
        val function =
            FactQuery.symbol(
                "foo",
                AddressSpace.STATIC_VIRTUAL,
                SymbolFilter(Optional.of(SymbolCategory.FUNCTION), Optional.empty()),
                policy)
        val data =
            FactQuery.symbol(
                "foo",
                AddressSpace.STATIC_VIRTUAL,
                SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()),
                policy)
        val neighbor =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x1300),
                AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any(),
                policy)
        val request = AnalysisRequest(listOf(function, data, neighbor))
        val completed =
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                LegacySymbolOracle.symbols().extract(request, input))
        val report = completed.report() as ProviderFactReport
        assertEquals(FactState.VALUE, report.result(function).state())
        assertEquals(FactState.NO_CANDIDATE, report.result(data).state())
        val value = report.result(neighbor).candidates().single().value()
        assertEquals(0x1200L, value.address().toBits())
        assertEquals(listOf("bar", "foo"), value.aliases().map { it.name() })
    }

    /**
     * Checks that a text scan emits the matching symbol records and ends with a ready source state.
     */
    @Test
    fun textScanEmitsMatchesAndFinalReadyState() {
        val rows = "1000 T _text\n1200 T ZeroCopy_Receive\n1300 D zerocopy_stats\n".toByteArray()
        val input = TestSources.symbolSystemMap(TestFixtures.source(rows))
        val selection = SymbolSelection.AllFragments(listOf("zero", "COPY"), SymbolFilter.any())
        val records = ArrayList<KernelRecord>()
        val outcome = LegacySymbolOracle.scanSymbols(input, selection) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            listOf("ZeroCopy_Receive", "zerocopy_stats"),
            records.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record().name() })
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    /**
     * Checks successful streaming of a text source exceeding earlier source and record limits with
     * bounded reads and one close.
     */
    @Test
    fun textScanAcceptsMoreThanOldSourceAndRecordLimits() {
        val first = "1000 T target\n".toByteArray()
        val row = ("1000 T filler" + "x".repeat(57) + "\n").toByteArray()
        val repeats = 1_000_001L
        val size = first.size + repeats * row.size
        assertTrue(size > 64L * 1024 * 1024)
        val closes = AtomicInteger()
        val largestRead = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the synthetic text source's declared size. */
                override fun size() = size

                /**
                 * Generates the requested slice of a repeated synthetic text source and tracks the
                 * largest read.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    largestRead.updateAndGet { maxOf(it, length) }
                    val bytes = ByteArray(length)
                    for (i in bytes.indices) {
                        val at = offset + i
                        bytes[i] =
                            if (at < first.size) first[at.toInt()]
                            else row[((at - first.size) % row.size).toInt()]
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Records closure of the synthetic text source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        var matches = 0
        var terminal: KernelRecord.SourceEnd? = null
        val result =
            measured("text_over_old_limits") {
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolSystemMap(source),
                    SymbolSelection.ExactName("target", SymbolFilter.any())) { event ->
                        if (event is KernelRecord.SymbolMatch) matches++
                        if (event is KernelRecord.SourceEnd) terminal = event
                    }
            }
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            result,
            if (result is ExtractionOutcome.Failed)
                "${result.stage()} ${result.failure().detailCode().value()}"
            else result.toString())
        assertEquals(1, matches)
        assertEquals(SourceState.READY, terminal!!.state())
        assertEquals(1, closes.get())
        assertTrue(largestRead.get() <= 65_536)
    }

    /**
     * Checks that a long valid symbol name is found for a text-relative neighbor query despite
     * repeated text anchors.
     */
    @Test
    fun textScanAcceptsLongValidLineAndConstantTextAnchorState() {
        val longName = "x".repeat(4097)
        val rows = "1000 T _text\n1000 T _text\n1200 T $longName\n1300 T target\n"
        val matches = ArrayList<KernelRecord.SymbolMatch>()
        val result =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolSystemMap(TestFixtures.source(rows.toByteArray())),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x250),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.BEFORE,
                    SymbolFilter.any())) { event ->
                    if (event is KernelRecord.SymbolMatch) matches += event
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(listOf(longName), matches.map { it.record().name() })
    }

    /** Checks that ELF scanning supports large symbol tables, string tables, and symbol names. */
    @Test
    fun elfScanAcceptsLargeSymtabStringTableAndName() {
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
        h.putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 4)
        h.putInt(128 + 4, 2)
            .putLong(128 + 24, symbolOffset)
            .putLong(128 + 32, symbolCount * 24L)
            .putInt(128 + 40, 2)
            .putLong(128 + 56, 24)
        h.putInt(192 + 4, 3).putLong(192 + 24, stringOffset).putLong(192 + 32, stringSize)
        h.putInt(256 + 4, 1).putLong(256 + 8, 2)
        val symbol = ByteArray(24)
        ByteBuffer.wrap(symbol)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0, 1)
            .put(4, 2)
            .putShort(6, 3)
            .putLong(8, 0x1234)
        val string = ("\u0000" + name + "\u0000").toByteArray()
        val segments = listOf(0L to header, symbolOffset + 24L to symbol, stringOffset to string)
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the synthetic ELF image size used by the scan. */
                override fun size() = stringOffset + stringSize

                /** Returns the requested bytes from the generated large ELF image. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val bytes = ByteArray(length)
                    for ((start, segment) in segments) {
                        val from = maxOf(start, offset)
                        val until = minOf(start + segment.size, offset + length)
                        if (from < until)
                            System.arraycopy(
                                segment,
                                (from - start).toInt(),
                                bytes,
                                (from - offset).toInt(),
                                (until - from).toInt())
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the synthetic ELF lease. */
                override fun close() {}
            }
        }
        var found: SymbolRecord? = null
        var end: KernelRecord.SourceEnd? = null
        val result =
            measured("elf_over_old_limits") {
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolVmlinux(source),
                    SymbolSelection.ExactName(name, SymbolFilter.any())) { event ->
                        if (event is KernelRecord.SymbolMatch) found = event.record()
                        if (event is KernelRecord.SourceEnd) end = event
                    }
            }
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            result,
            if (result is ExtractionOutcome.Failed) result.failure().detailCode().value()
            else result.toString())
        assertEquals(name, found?.name())
        assertEquals(0x1234L, found?.address()?.toBits())
        assertEquals(SourceState.READY, end?.state())
    }

    /** Checks ELF section-count handling beyond the former fixed section limit. */
    @Test
    fun elfScanAcceptsExtendedSectionCountBeyondOldLimit() {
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
        h.putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
        h.putLong(64 + 32, sections.toLong())
        h.putInt(128 + 4, 2)
            .putLong(128 + 24, symbolOffset.toLong())
            .putLong(128 + 32, 48)
            .putInt(128 + 40, 2)
            .putLong(128 + 56, 24)
        h.putInt(192 + 4, 3).putLong(192 + 24, stringOffset.toLong()).putLong(192 + 32, 8)
        h.putInt(256 + 4, 1).putLong(256 + 8, 2)
        h.putInt(symbolOffset + 24, 1)
            .put(symbolOffset + 28, 2)
            .putShort(symbolOffset + 30, 3)
            .putLong(symbolOffset + 32, 0x1234)
        "\u0000target\u0000".toByteArray().copyInto(bytes, stringOffset)
        var found: SymbolRecord? = null
        val result =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolVmlinux(TestFixtures.source(bytes)),
                SymbolSelection.ExactName("target", SymbolFilter.any())) { event ->
                    if (event is KernelRecord.SymbolMatch) found = event.record()
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(0x1234L, found?.address()?.toBits())
    }

    /**
     * Checks that late read failures and recoverable allocation failures produce their distinct
     * terminal outcomes.
     */
    @Test
    fun lateReadAndRecoverableAllocationKeepDistinctTerminals() {
        val prefix = "1000 T target\n".toByteArray()
        val row = "1000 T filler\n".toByteArray()
        val firstBlock =
            ByteArray(65_536) { at ->
                if (at < prefix.size) prefix[at] else row[(at - prefix.size) % row.size]
            }

        /**
         * Runs a symbol scan with independently selected allocation and close faults and returns
         * both outcome and emitted records.
         */
        fun scan(
            allocation: Boolean,
            badClose: Boolean
        ): Pair<ExtractionOutcome<AnalysisSummary>, List<KernelRecord>> {
            val events = ArrayList<KernelRecord>()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Reports the generated source length for the fault scenario. */
                    override fun size() = 65_537L

                    /**
                     * Returns bytes for the requested range while applying the configured read or
                     * allocation fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (offset > 0) {
                            if (allocation) throw OutOfMemoryError("synthetic allocation")
                            throw IOException("synthetic late read")
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(firstBlock).asReadOnlyBuffer())
                    }

                    /** Applies the configured close behavior to the test source. */
                    override fun close() {
                        if (badClose) throw IOException("synthetic close")
                    }
                }
            }
            return LegacySymbolOracle.scanSymbols(
                TestSources.symbolSystemMap(source),
                SymbolSelection.ExactName("target", SymbolFilter.any())) {
                    events += it
                } to events
        }
        val (readFailure, readEvents) = scan(false, false)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, readFailure)
        assertEquals(1, readEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(
            SourceState.READ_FAILED,
            readEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val (allocation, allocationEvents) = scan(true, false)
        assertEquals(
            FailureStage.RESOURCE,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, allocation).stage())
        assertEquals(1, allocationEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertTrue(allocationEvents.none { it is KernelRecord.SourceEnd })
        val (cleanup, _) = scan(true, true)
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, cleanup).stage())
    }

    /**
     * Checks that cleanup failure takes precedence over sink failure and interruption in the
     * resulting terminal state.
     */
    @Test
    fun cleanupOverridesSinkFailureAndInterruption() {
        val bytes = "1000 T target\n".toByteArray()
        /** Creates a fresh source for the cleanup precedence scenario. */
        fun source(): ArtifactSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the byte-array source size. */
                override fun size() = bytes.size.toLong()

                /** Returns a read-only chunk over the requested source range. */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).asReadOnlyBuffer())

                /** Closes the in-memory source lease. */
                override fun close(): Unit = throw IOException("synthetic close")
            }
        }

        val selected = SymbolSelection.ExactName("target", SymbolFilter.any())
        val sinkFailure =
            LegacySymbolOracle.scanSymbols(TestSources.symbolSystemMap(source()), selected) { event ->
                if (event is KernelRecord.SymbolMatch) throw IllegalStateException("synthetic sink")
            }
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, sinkFailure).stage())
        val interruption =
            try {
                LegacySymbolOracle.scanSymbols(TestSources.symbolSystemMap(source()), selected) { event ->
                    if (event is KernelRecord.SymbolMatch) Thread.currentThread().interrupt()
                }
            } finally {
                Thread.interrupted()
            }
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, interruption).stage())
    }

    /**
     * Checks bounded state handling for a million repeated or conflicting text anchors during
     * relative-neighbor scanning.
     */
    @Test
    fun relativeNeighborHandlesMillionRepeatedOrConflictingTextAnchors() {
        val row = "00001000 T _text\n".toByteArray()
        val finalRow = "00001200 D target\n".toByteArray()
        val repetitions = 1_000_001L
        val digits = "0123456789abcdef"
        /** Creates a repeated-anchor source, optionally making the anchors distinct. */
        fun source(distinct: Boolean): ArtifactSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the generated source size. */
                override fun size() = repetitions * row.size + finalRow.size

                /** Provides the requested range of generated text-anchor records. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val result = ByteArray(length)
                    for (i in result.indices) {
                        val at = offset + i
                        if (at >= repetitions * row.size) {
                            result[i] = finalRow[(at - repetitions * row.size).toInt()]
                        } else {
                            val column = (at % row.size).toInt()
                            result[i] =
                                if (distinct && column < 8) {
                                    val address = 0x1000 + at / row.size
                                    digits[((address ushr ((7 - column) * 4)) and 15).toInt()]
                                        .code
                                        .toByte()
                                } else row[column]
                        }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }

                /** Closes the anchor test source. */
                override fun close() {}
            }
        }
        for (distinct in listOf(false, true)) {
            val matches = ArrayList<SymbolRecord>()
            var end: KernelRecord.SourceEnd? = null
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolSystemMap(source(distinct)),
                    SymbolSelection.Neighbor(
                        UInt64.fromBits(0x300),
                        AddressSpace.TEXT_RELATIVE,
                        SymbolNeighborDirection.BEFORE,
                        SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()))) { event
                        ->
                        if (event is KernelRecord.SymbolMatch) matches += event.record()
                        if (event is KernelRecord.SourceEnd) end = event
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                if (distinct) SourceState.SYMBOL_ABSENT else SourceState.READY, end!!.state())
            assertEquals(
                if (distinct) emptyList<String>() else listOf("target"), matches.map { it.name() })
        }
    }

    /**
     * Checks that a unique text anchor resolves a text-relative neighbor and preserves its raw
     * record.
     */
    @Test
    fun textRelativeNeighborUsesUniqueTextAnchorAndReturnsRawRecord() {
        val rows = "1000 T _text\n1200 T before\n1300 T exact\n1400 T after\n".toByteArray()
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolSystemMap(TestFixtures.source(rows)),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x300),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.BEFORE,
                    SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals("before", match.name())
        assertEquals(0x1200L, match.address().toBits())
        assertEquals(AddressSpace.STATIC_VIRTUAL, match.addressSpace())
    }

    /** Checks strict unsigned neighbor ordering and category filtering before record selection. */
    @Test
    fun neighborUsesUnsignedStrictOrderAndCategoryBeforeSelection() {
        val rows = "1 T low\n7fffffffffffffff T middle\nfffffffffffffffe D near\n".toByteArray()
        val input = TestSources.symbolSystemMap(TestFixtures.source(rows))
        val records = ArrayList<KernelRecord.SymbolMatch>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                input,
                SymbolSelection.Neighbor(
                    UInt64.fromBits(-1L),
                    AddressSpace.STATIC_VIRTUAL,
                    SymbolNeighborDirection.BEFORE,
                    SymbolFilter(Optional.of(SymbolCategory.FUNCTION), Optional.empty()))) { record
                    ->
                    if (record is KernelRecord.SymbolMatch) records += record
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(listOf("middle"), records.map { it.record().name() })
    }

    /** Checks independent neighbor results for unordered alias groups and multiple targets. */
    @Test
    fun unorderedAliasesAndMultipleTargetsKeepIndependentNeighborResults() {
        val rows =
            ("300 D data\n200 T beta\n100 T _text\n" + "200 T alpha\n0 T redacted\n").toByteArray()
        val before =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x250),
                AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any(),
                policy)
        val after =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x250),
                AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.AFTER,
                SymbolFilter.any(),
                policy)
        val filtered =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x200),
                AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter(Optional.of(SymbolCategory.DATA), Optional.empty()),
                policy)
        val report =
            assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    LegacySymbolOracle.symbols()
                        .extract(
                            AnalysisRequest(listOf(before, after, filtered)),
                            TestSources.symbolSystemMap(TestFixtures.source(rows))))
                .report() as ProviderFactReport
        val previous = report.result(before).candidates().single().value()
        assertEquals(0x200L, previous.address().toBits())
        assertEquals(listOf("alpha", "beta"), previous.aliases().map { it.name() })
        assertEquals(0x300L, report.result(after).candidates().single().value().address().toBits())
        assertEquals(FactState.NO_CANDIDATE, report.result(filtered).state())
    }

    /** Checks that a missing text anchor leaves a relative-neighbor query without a candidate. */
    @Test
    fun missingTextAnchorDoesNotProduceRelativeNeighbor() {
        val rows = "1200 T before\n1300 T after\n".toByteArray()
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolSystemMap(TestFixtures.source(rows)),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x300),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.BEFORE,
                    SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertTrue(records.none { it is KernelRecord.SymbolMatch })
        assertEquals(
            SourceState.SYMBOL_ABSENT,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    /** Checks that malformed trailing input invalidates an earlier apparent match. */
    @Test
    fun malformedLaterRecordInvalidatesEarlierMatch() {
        val input =
            TestSources.symbolSystemMap(
                TestFixtures.source("1000 T _text\n1200 T target\nnot a symbol\n".toByteArray()))
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                input, SymbolSelection.ExactName("target", SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(1, records.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
    }

    /** Checks that sink failure yields no summary and still closes the source. */
    @Test
    fun sinkFailureHasNoSummaryAndClosesSource() {
        val closes = AtomicInteger()
        val input =
            TestSources.symbolSystemMap(
                TestFixtures.source("1000 T _text\n1200 T target\n".toByteArray(), closes = closes))
        val outcome =
            LegacySymbolOracle.scanSymbols(
                input, SymbolSelection.ExactName("target", SymbolFilter.any())) { record ->
                    if (record is KernelRecord.SymbolMatch) throw IllegalStateException("sink")
                }
        assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
        assertEquals(1, closes.get())
    }

    /** Runs the same request and input through the direct provider and combined analyzer paths. */
    private fun directAndAnalyzer(
        request: AnalysisRequest,
        input: SymbolInput
    ): Pair<ProviderFactReport, CombinedFactReport> {
        val directOutcome = LegacySymbolOracle.symbols().extract(request, input)
        val direct =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome).report()
                as ProviderFactReport
        val analyzerOutcome =
            PreparedAnalyzerTestSupport.analyze(request, listOf(input.asKernelInput()), emptyList())
        val analyzed =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, analyzerOutcome).report()
                as CombinedFactReport
        return direct to analyzed
    }

    /**
     * Compare fact meaning across independently assembled reports, then verify each graph's own
     * edges.
     */
    private fun <T : FactValue> assertSemanticParity(
        query: FactQuery<T>,
        direct: FactReport,
        analyzed: FactReport,
        message: String = ""
    ) {
        val left = direct.result(query)
        val right = analyzed.result(query)
        assertEquals(left.state(), right.state(), message)
        assertEquals(left.complete(), right.complete(), message)
        assertEquals(
            left.candidates().map { Triple(it.value(), it.evidenceLevel(), it.policySatisfied()) },
            right.candidates().map { Triple(it.value(), it.evidenceLevel(), it.policySatisfied()) },
            message)
        assertEquals(
            left.attempts().map { it.state() to it.reason() },
            right.attempts().map { it.state() to it.reason() },
            message)
        assertEquals(left.diagnostics(), right.diagnostics(), message)

        /** Checks that a fact result and its report agree on the selected evidence graph. */
        fun verifyGraph(report: FactReport, result: FactResult<*>) {
            val sources = report.sources()
            val providerAttempts = report.attempts()
            result.attempts().forEach { attempt ->
                if (attempt is FactAttempt.FromSource)
                    assertTrue(sources.any { it === attempt.source() }, message)
                if (attempt is FactAttempt.FromProvider)
                    assertTrue(providerAttempts.any { it === attempt.provider() }, message)
            }
            result
                .candidates()
                .flatMap { it.evidence() }
                .forEach { evidence ->
                    assertTrue(sources.any { it === evidence.source() }, message)
                    evidence.supports().forEach { support ->
                        assertTrue(
                            support.source().isEmpty ||
                                sources.any { it === support.source().get() } ||
                                result.supportingFacts().any { fact ->
                                    fact
                                        .result()
                                        .candidates()
                                        .flatMap { it.evidence() }
                                        .any { nested ->
                                            nested.source() === support.source().get()
                                        }
                                },
                            message)
                    }
                }
        }
        verifyGraph(direct, left)
        verifyGraph(analyzed, right)
    }

    /** Builds a minimal ELF symbol fixture from name and address pairs. */
    private fun elfSymbols(entries: List<Pair<String, Long>>): ByteArray {
        val symbolOffset = 64 + 4 * 64
        val stringBytes =
            buildString {
                    append('\u0000')
                    entries.forEach { append(it.first).append('\u0000') }
                }
                .toByteArray()
        val stringOffset = symbolOffset + (entries.size + 1) * 24
        val bytes = ByteArray(stringOffset + stringBytes.size)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        header
            .putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 4)
        val symtab = 64 + 64
        header
            .putInt(symtab + 4, 2)
            .putLong(symtab + 24, symbolOffset.toLong())
            .putLong(symtab + 32, ((entries.size + 1) * 24).toLong())
            .putInt(symtab + 40, 2)
            .putLong(symtab + 56, 24)
        val strings = 64 + 2 * 64
        header
            .putInt(strings + 4, 3)
            .putLong(strings + 24, stringOffset.toLong())
            .putLong(strings + 32, stringBytes.size.toLong())
        val alloc = 64 + 3 * 64
        header.putInt(alloc + 4, 1).putLong(alloc + 8, 2)
        var nameOffset = 1
        entries.forEachIndexed { index, (name, address) ->
            val at = symbolOffset + (index + 1) * 24
            header
                .putInt(at, nameOffset)
                .put(at + 4, 2)
                .putShort(at + 6, 3)
                .putLong(at + 8, address)
            nameOffset += name.toByteArray().size + 1
        }
        stringBytes.copyInto(bytes, stringOffset)
        return bytes
    }

    /** Builds an ELF fixture containing an extended symbol-index section. */
    private fun elfWithExtendedSymbolIndex(): ByteArray {
        val sectionOffset = 64
        val symbolOffset = sectionOffset + 5 * 64
        val stringOffset = symbolOffset + 2 * 24
        val indexOffset = stringOffset + 8
        val bytes = ByteArray(indexOffset + 8)
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        data
            .putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, sectionOffset.toLong())
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 5)
        val symtab = sectionOffset + 64
        data
            .putInt(symtab + 4, 2)
            .putLong(symtab + 24, symbolOffset.toLong())
            .putLong(symtab + 32, 48)
            .putInt(symtab + 40, 2)
            .putLong(symtab + 56, 24)
        val strtab = sectionOffset + 128
        data
            .putInt(strtab + 4, 3)
            .putLong(strtab + 24, stringOffset.toLong())
            .putLong(strtab + 32, 8)
        val targetSection = sectionOffset + 3 * 64
        data.putInt(targetSection + 4, 8).putLong(targetSection + 8, 2)
        val extendedIndex = sectionOffset + 4 * 64
        data
            .putInt(extendedIndex + 4, 18)
            .putLong(extendedIndex + 24, indexOffset.toLong())
            .putLong(extendedIndex + 32, 8)
            .putInt(extendedIndex + 40, 1)
            .putLong(extendedIndex + 56, 4)
        val symbol = symbolOffset + 24
        data
            .putInt(symbol, 1)
            .put(symbol + 4, 2)
            .putShort(symbol + 6, 0xffff.toShort())
            .putLong(symbol + 8, 0x1234)
        "\u0000target\u0000".toByteArray().copyInto(bytes, stringOffset)
        data.putInt(indexOffset, 0).putInt(indexOffset + 4, 3)
        return bytes
    }

    /**
     * Checks prepared ELF immutability without exposing extended symbol-index bytes as supported
     * data.
     */
    @Test
    fun preparedElfFreezesButDoesNotExposeExtendedIndexSectionBytes() {
        val prepared =
            KernelResources.prepare(
                TestSources.elfVmlinux(TestFixtures.source(elfWithExtendedSymbolIndex())))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
        ready.resources().use { owner ->
            val table = assertInstanceOf(ElfSymbolTable::class.java, owner.resources().single())
            val borrow = PreparedResourcesAccess.borrow(listOf(table))
            try {
                assertThrows(IllegalArgumentException::class.java) {
                    borrow.readElfCompanion(table, 4, 0, 4)
                }
            } finally {
                borrow.close()
            }
        }
    }

    /**
     * Checks that text-relative exact lookup retains anchor evidence in direct and analyzer
     * reports.
     */
    @Test
    fun textRelativeExactLookupKeepsAnchorSupportForDirectAndAnalyzer() {
        val query =
            FactQuery.symbol("target", AddressSpace.TEXT_RELATIVE, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))
        val cases =
            listOf<Pair<String, SymbolInput>>(
                "text" to
                    TestSources.symbolSystemMap(
                        TestFixtures.source("1000 T _text\n1200 T target\n".toByteArray())),
                "elf" to
                    TestSources.symbolVmlinux(
                        TestFixtures.source(
                            elfSymbols(listOf("_text" to 0x1000L, "target" to 0x1200L)))),
            )
        for ((label, input) in cases) {
            val (direct, analyzed) = directAndAnalyzer(request, input)
            val result = direct.result(query)
            assertTrue(result.usable(), label)
            val candidate = result.candidates().single()
            val address = candidate.value() as FactValue.AddressValue
            assertEquals(0x200L, address.value().toBits(), label)
            val anchorSupport = candidate.evidence().single().supports().single()
            assertEquals(
                FactValue.AddressValue(UInt64.fromBits(0x1000), AddressSpace.STATIC_VIRTUAL),
                anchorSupport.value(),
                label)
            assertEquals(EvidenceFamily.SYMBOL_TABLE, anchorSupport.family(), label)
            assertSemanticParity(query, direct, analyzed, label)
        }
    }

    /**
     * Checks that missing or conflicting text anchors make exact text-relative lookup unavailable.
     */
    @Test
    fun textRelativeExactLookupMissingOrConflictingAnchorIsUnavailable() {
        val query =
            FactQuery.symbol("target", AddressSpace.TEXT_RELATIVE, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))
        val textInputs =
            listOf<SymbolInput>(
                TestSources.symbolSystemMap(TestFixtures.source("1200 T target\n".toByteArray())),
                TestSources.symbolSystemMap(
                    TestFixtures.source(
                        "1000 T _text\n1100 T _text\n1200 T target\n".toByteArray())),
            )
        val elfInputs =
            listOf<SymbolInput>(
                TestSources.symbolVmlinux(TestFixtures.source(elfSymbols(listOf("target" to 0x1200L)))),
                TestSources.symbolVmlinux(
                    TestFixtures.source(
                        elfSymbols(
                            listOf("_text" to 0x1000L, "_text" to 0x1100L, "target" to 0x1200L)))),
            )
        for (input in textInputs + elfInputs) {
            val (direct, analyzed) = directAndAnalyzer(request, input)
            assertEquals(FactState.NO_CANDIDATE, direct.result(query).state())
            assertTrue(direct.result(query).candidates().isEmpty())
            val provider = direct.attempts().single()
            assertEquals(ProviderTerminalState.COMPLETED, provider.terminal())
            val source = direct.sources().single()
            assertEquals(SourceState.READY, source.state())
            assertEquals(
                "symbol.text_anchor_unavailable",
                direct.result(query).attempts().single().reason().value())
            assertSemanticParity(query, direct, analyzed)
            assertEquals(FactState.NO_CANDIDATE, analyzed.result(query).state())
            assertEquals(direct.sources().single().state(), analyzed.sources().single().state())
        }
    }

    /**
     * Checks that the public direct and analyzer paths report extended symbol indices as
     * unsupported.
     */
    @Test
    fun publicDirectAndAnalyzerKeepExtendedSymbolIndexUnsupported() {
        val bytes = elfWithExtendedSymbolIndex()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val sectionOffset = header.getLong(40).toInt()
        val symtab =
            ByteBuffer.wrap(bytes, sectionOffset + 64, 64).slice().order(ByteOrder.LITTLE_ENDIAN)
        val symbolOffset = symtab.getLong(24).toInt()
        val target = ByteBuffer.wrap(bytes, symbolOffset + 24, 24).slice()
        assertEquals(0xffff, target.getShort(6).toInt() and 0xffff)
        val indexSection =
            ByteBuffer.wrap(bytes, sectionOffset + 4 * 64, 64)
                .slice()
                .order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(18, indexSection.getInt(4))
        assertEquals(1, indexSection.getInt(40))
        assertEquals(2 * 4L, indexSection.getLong(32))
        assertEquals(4L, indexSection.getLong(56))

        val query =
            FactQuery.symbol("target", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
        val (direct, analyzed) =
            directAndAnalyzer(
                AnalysisRequest(listOf(query)), TestSources.symbolVmlinux(TestFixtures.source(bytes)))
        val provider = direct.attempts().single()
        val source = direct.sources().single()
        assertEquals(SourceState.FORMAT_UNSUPPORTED, source.state())
        assertEquals("symbol.elf_extended_index_unsupported", source.reason().value())
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, provider.terminal())
        assertTrue(direct.result(query).candidates().isEmpty())
        assertSemanticParity(query, direct, analyzed)
        assertEquals(SourceState.FORMAT_UNSUPPORTED, analyzed.sources().single().state())
    }

    /** Checks direct extraction and analysis beyond earlier text byte, record, and line limits. */
    @Test
    fun publicTextExtractAndAnalyzerPassOldByteRecordAndLineLimits() {
        val filler = "1000 T filler_" + "f".repeat(64) + "\n"
        for (recordCount in listOf(1_000_000L, 1_000_001L)) {
            val nameLength = if (recordCount == 1_000_000L) 4_089 else 4_090
            val longName = "t".repeat(nameLength)
            val target = "2000 T $longName\n".toByteArray()
            val repetitions = recordCount - 1
            val fillerBytes = repetitions * filler.toByteArray().size
            val totalSize = fillerBytes + target.size
            assertTrue(totalSize > 64L * 1024 * 1024)
            val opens = AtomicInteger()
            val closes = AtomicInteger()
            val source = ArtifactSource {
                opens.incrementAndGet()
                object : ArtifactSource.ReadLease {
                    /** Reports the generated source length. */
                    override fun size() = totalSize

                    /** Returns the requested text range from the generated source. */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val bytes = ByteArray(length)
                        for (index in bytes.indices) {
                            val at = offset + index
                            bytes[index] =
                                if (at < fillerBytes) {
                                    filler[(at % filler.length).toInt()].code.toByte()
                                } else target[(at - fillerBytes).toInt()]
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                    }

                    /** Closes the generated source lease. */
                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val query =
                FactQuery.symbol(longName, AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
            val request = AnalysisRequest(listOf(query))
            val (direct, analyzed) = directAndAnalyzer(request, TestSources.symbolSystemMap(source))
            val result = direct.result(query)
            assertTrue(result.usable(), "records=$recordCount")
            assertEquals(
                FactValue.AddressValue(UInt64.fromBits(0x2000), AddressSpace.STATIC_VIRTUAL),
                result.candidates().single().value(),
                "records=$recordCount")
            assertEquals(
                EvidenceLocation.ArtifactByteRange(
                    UInt64.fromBits(fillerBytes), UInt64.fromBits(target.size.toLong())),
                result.candidates().single().evidence().single().location(),
                "records=$recordCount")
            assertSemanticParity(query, direct, analyzed, "records=$recordCount")
            assertEquals(
                UInt64.fromBits(totalSize),
                direct.sources().single().sourceByteCount(),
                "records=$recordCount")
            assertEquals(2, opens.get(), "records=$recordCount")
            assertEquals(2, closes.get(), "records=$recordCount")
        }
    }

    /**
     * Checks that direct extraction and analysis accept a text source beyond the former source-byte
     * limit.
     */
    @Test
    fun publicTextExtractAndAnalyzerPassOldSourceByteLimit() {
        val oldSourceLimit = 512L * 1024 * 1024
        val rowSize = 4096
        val repetitions = oldSourceLimit / rowSize
        val filler = ("1000 T " + "f".repeat(rowSize - 8) + "\n").toByteArray()
        val targetName = "target_" + "t".repeat(rowSize - 8 - 7)
        val target = ("2000 T $targetName\n").toByteArray()
        assertEquals(rowSize, filler.size)
        assertEquals(rowSize, target.size)
        for (extraByte in 0L..1L) {
            val totalSize = oldSourceLimit + extraByte
            val targetOffset = (repetitions - 1) * rowSize
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Reports the oversized source length. */
                    override fun size() = totalSize

                    /** Reads the requested bytes from the oversized source. */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val bytes = ByteArray(length)
                        for (index in bytes.indices) {
                            val at = offset + index
                            bytes[index] =
                                if (at < oldSourceLimit) {
                                    val row =
                                        if (at / rowSize == repetitions - 1) target else filler
                                    row[(at % rowSize).toInt()]
                                } else '\n'.code.toByte()
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                    }

                    /** Closes the oversized source lease. */
                    override fun close() {}
                }
            }
            val query =
                FactQuery.symbol(
                    targetName, AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
            val request = AnalysisRequest(listOf(query))
            val (direct, analyzed) = directAndAnalyzer(request, TestSources.symbolSystemMap(source))
            assertTrue(direct.result(query).usable(), "sourceBytes=$totalSize")
            assertEquals(
                FactValue.AddressValue(UInt64.fromBits(0x2000), AddressSpace.STATIC_VIRTUAL),
                direct.result(query).candidates().single().value(),
                "sourceBytes=$totalSize")
            assertEquals(
                EvidenceLocation.ArtifactByteRange(
                    UInt64.fromBits(targetOffset), UInt64.fromBits(target.size.toLong())),
                direct.result(query).candidates().single().evidence().single().location(),
                "sourceBytes=$totalSize")
            assertSemanticParity(query, direct, analyzed, "sourceBytes=$totalSize")
            assertEquals(
                UInt64.fromBits(totalSize),
                direct.sources().single().sourceByteCount(),
                "sourceBytes=$totalSize")
        }
    }

    /** Checks text extraction at the former byte boundary and one byte beyond it. */
    @Test
    fun publicTextExtractAndAnalyzerPassOldTextByteBoundaryAndPlusOne() {
        val oldTextLimit = 64L * 1024 * 1024
        val rowSize = 128
        val repetitions = oldTextLimit / rowSize
        val filler = ("1000 T " + "f".repeat(rowSize - 8) + "\n").toByteArray()
        val targetName = "target_" + "t".repeat(rowSize - 8 - 7)
        val target = ("2000 T $targetName\n").toByteArray()
        assertEquals(rowSize, filler.size)
        assertEquals(rowSize, target.size)
        for (extraByte in 0L..1L) {
            val totalSize = oldTextLimit + extraByte
            val targetOffset = (repetitions - 1) * rowSize
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Reports the generated text size. */
                    override fun size() = totalSize

                    /** Returns the requested generated text range. */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val bytes = ByteArray(length)
                        for (index in bytes.indices) {
                            val at = offset + index
                            bytes[index] =
                                if (at < oldTextLimit) {
                                    val row =
                                        if (at / rowSize == repetitions - 1) target else filler
                                    row[(at % rowSize).toInt()]
                                } else '\n'.code.toByte()
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                    }

                    /** Closes the text-boundary source. */
                    override fun close() {}
                }
            }
            val query =
                FactQuery.symbol(
                    targetName, AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
            val request = AnalysisRequest(listOf(query))
            val (direct, analyzed) = directAndAnalyzer(request, TestSources.symbolSystemMap(source))
            assertTrue(direct.result(query).usable(), "sourceBytes=$totalSize")
            assertEquals(
                FactValue.AddressValue(UInt64.fromBits(0x2000), AddressSpace.STATIC_VIRTUAL),
                direct.result(query).candidates().single().value(),
                "sourceBytes=$totalSize")
            assertEquals(
                EvidenceLocation.ArtifactByteRange(
                    UInt64.fromBits(targetOffset), UInt64.fromBits(target.size.toLong())),
                direct.result(query).candidates().single().evidence().single().location(),
                "sourceBytes=$totalSize")
            assertSemanticParity(query, direct, analyzed, "sourceBytes=$totalSize")
            assertEquals(
                UInt64.fromBits(totalSize),
                direct.sources().single().sourceByteCount(),
                "sourceBytes=$totalSize")
        }
    }

    /**
     * Checks direct ELF extraction and analysis beyond former count, string-table, and source
     * limits.
     */
    @Test
    fun publicElfExtractAndAnalyzerPassOldCountStringAndSourceLimits() {
        /**
         * Describes the ELF geometry used to exercise section, symbol, name, and string-table
         * boundaries.
         */
        data class Geometry(
            val sectionCount: Int,
            val symbolCount: Long,
            val nameLength: Int,
            val stringSize: Long
        )

        val oldStringLimit = 64L * 1024 * 1024
        val sourceSize = 512L * 1024 * 1024 + 1L
        val cases =
            listOf(
                Geometry(65_536, 1_000_000, 4_096, oldStringLimit),
                Geometry(65_537, 1_000_000, 4_097, oldStringLimit + 1),
                Geometry(65_536, 1_000_001, 4_097, oldStringLimit + 1),
            )
        for (geometry in cases) {
            val sections = geometry.sectionCount
            val symbolCount = geometry.symbolCount
            val longName = "e".repeat(geometry.nameLength)
            val sectionOffset = 64L
            val symbolOffset = sectionOffset + sections * 64L
            val stringOffset = symbolOffset + symbolCount * 24L
            val stringBytes = longName.toByteArray() + byteArrayOf(0)
            val sectionHeaders = ByteArray(sections * 64)
            val sh = ByteBuffer.wrap(sectionHeaders).order(ByteOrder.LITTLE_ENDIAN)
            sh.putLong(32, sections.toLong())
            sh.putInt(64 + 4, 2)
                .putLong(64 + 24, symbolOffset)
                .putLong(64 + 32, symbolCount * 24L)
                .putInt(64 + 40, 2)
                .putLong(64 + 56, 24)
            sh.putInt(128 + 4, 3)
                .putLong(128 + 24, stringOffset)
                .putLong(128 + 32, geometry.stringSize)
            sh.putInt(192 + 4, 8).putLong(192 + 8, 2)
            val headerBytes = ByteArray(64)
            val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            headerBytes[0] = 0x7f
            "ELF".toByteArray().copyInto(headerBytes, 1)
            headerBytes[4] = 2
            headerBytes[5] = 1
            headerBytes[6] = 1
            header
                .putShort(16, 2)
                .putShort(18, 183)
                .putInt(20, 1)
                .putLong(40, sectionOffset)
                .putShort(52, 64)
                .putShort(58, 64)
                .putShort(60, 0)
            val targetSymbol = ByteArray(24)
            ByteBuffer.wrap(targetSymbol)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0, 1)
                .put(4, 2)
                .putShort(6, 3)
                .putLong(8, 0x1234)
            val segments =
                listOf(
                    0L to headerBytes,
                    sectionOffset to sectionHeaders,
                    symbolOffset + 24L to targetSymbol,
                    stringOffset + 1L to stringBytes)

            /** Constructs bytes for the requested range from the configured ELF geometry. */
            fun rawBytes(offset: Long, length: Int): ByteArray {
                val bytes = ByteArray(length)
                for ((start, segment) in segments) {
                    val from = maxOf(start, offset)
                    val until = minOf(start + segment.size, offset + length)
                    if (from < until)
                        System.arraycopy(
                            segment,
                            (from - start).toInt(),
                            bytes,
                            (from - offset).toInt(),
                            (until - from).toInt())
                }
                return bytes
            }

            val rawHeader = ByteBuffer.wrap(rawBytes(0, 64)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x7f, rawHeader.get(0).toInt() and 0xff)
            assertEquals('E'.code, rawHeader.get(1).toInt())
            assertEquals(2, rawHeader.get(4).toInt())
            assertEquals(1, rawHeader.get(5).toInt())
            assertEquals(183, rawHeader.getShort(18).toInt() and 0xffff)
            assertEquals(sectionOffset, rawHeader.getLong(40))
            assertEquals(64, rawHeader.getShort(58).toInt() and 0xffff)
            assertEquals(0, rawHeader.getShort(60).toInt() and 0xffff)
            val rawSectionZero =
                ByteBuffer.wrap(rawBytes(sectionOffset, 64)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(sections.toLong(), rawSectionZero.getLong(32))
            val rawSymtab =
                ByteBuffer.wrap(rawBytes(sectionOffset + 64, 64)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(2, rawSymtab.getInt(4))
            assertEquals(symbolOffset, rawSymtab.getLong(24))
            assertEquals(symbolCount * 24L, rawSymtab.getLong(32))
            assertEquals(2, rawSymtab.getInt(40))
            assertEquals(24L, rawSymtab.getLong(56))
            val rawStringSection =
                ByteBuffer.wrap(rawBytes(sectionOffset + 128, 64)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(3, rawStringSection.getInt(4))
            assertEquals(stringOffset, rawStringSection.getLong(24))
            assertEquals(geometry.stringSize, rawStringSection.getLong(32))
            val rawTargetSection =
                ByteBuffer.wrap(rawBytes(sectionOffset + 3 * 64, 64)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(8, rawTargetSection.getInt(4))
            assertEquals(2L, rawTargetSection.getLong(8))
            val rawSymbolOffset = rawSymtab.getLong(24) + 24L
            val rawSymbol =
                ByteBuffer.wrap(rawBytes(rawSymbolOffset, 24)).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1, rawSymbol.getInt(0))
            assertEquals(2, rawSymbol.get(4).toInt() and 0xff)
            assertEquals(3, rawSymbol.getShort(6).toInt() and 0xffff)
            assertEquals(0x1234L, rawSymbol.getLong(8))
            val rawName = rawBytes(rawStringSection.getLong(24), longName.length + 2)
            assertEquals(0, rawName[0].toInt())
            assertArrayEquals(longName.toByteArray(), rawName.copyOfRange(1, 1 + longName.length))
            assertEquals(0, rawName.last().toInt())
            assertTrue(stringOffset + geometry.stringSize <= sourceSize)

            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Reports the generated ELF size. */
                    override fun size() = sourceSize

                    /** Returns the requested generated ELF bytes as a read-only chunk. */
                    override fun readFully(offset: Long, length: Int): ByteBuffer =
                        ModelSupport.copyBytes(
                            ByteBuffer.wrap(rawBytes(offset, length)).asReadOnlyBuffer())

                    /** Closes the generated ELF source. */
                    override fun close() {}
                }
            }
            val query =
                FactQuery.symbol(longName, AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
            val request = AnalysisRequest(listOf(query))
            val (direct, analyzed) = directAndAnalyzer(request, TestSources.symbolVmlinux(source))
            val result = direct.result(query)
            assertTrue(result.usable(), geometry.toString())
            assertEquals(
                FactValue.AddressValue(
                    UInt64.fromBits(rawSymbol.getLong(8)), AddressSpace.STATIC_VIRTUAL),
                result.candidates().single().value(),
                geometry.toString())
            assertEquals(
                EvidenceLocation.ArtifactByteRange(
                    UInt64.fromBits(rawSymbolOffset), UInt64.fromBits(24)),
                result.candidates().single().evidence().single().location(),
                geometry.toString())
            assertSemanticParity(query, direct, analyzed, geometry.toString())
            val sourceReport = direct.sources().single()
            assertEquals(DetectedFormat.ELF, sourceReport.detectedFormat())
            assertEquals(UInt64.fromBits(sourceSize), sourceReport.sourceByteCount())
        }
    }

    /**
     * Checks that caller faults retain the terminal ownership and failure classification of direct
     * and prepared APIs.
     */
    @Test
    fun publicDirectAndPreparedCallerFaultsKeepTheirTerminalOwners() {
        val query =
            FactQuery.symbol("target", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))
        val faults =
            listOf("open", "read", "contract", "oom", "cleanup", "oom_cleanup", "interrupt")
        for (inputKind in listOf("text", "elf")) {
            val content =
                if (inputKind == "text") "1000 T target\n".toByteArray()
                else elfSymbols(listOf("target" to 0x1000L))
            val inputFactory: (ArtifactSource) -> SymbolInput =
                if (inputKind == "text") ({ TestSources.symbolSystemMap(it) })
                else ({ TestSources.symbolVmlinux(it) })
            for (fault in faults) {
                val label = "$inputKind/$fault"
                val opens = AtomicInteger()
                val closes = AtomicInteger()
                val source = ArtifactSource {
                    opens.incrementAndGet()
                    if (fault == "open") throw IOException("synthetic open failure")
                    object : ArtifactSource.ReadLease {
                        /** Returns the prepared or direct fixture's declared size. */
                        override fun size() = content.size.toLong()

                        /**
                         * Reads the requested fixture range, allowing the configured caller fault
                         * to be observed.
                         */
                        override fun readFully(offset: Long, length: Int): ByteBuffer {
                            when (fault) {
                                "read" -> throw IOException("synthetic read failure")
                                "oom",
                                "oom_cleanup" -> throw OutOfMemoryError("synthetic read OOM")
                            }
                            if (fault == "interrupt") Thread.currentThread().interrupt()
                            val bytes =
                                if (fault == "contract") content.copyOf(length - 1)
                                else content.copyOfRange(offset.toInt(), offset.toInt() + length)
                            return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                        }

                        /**
                         * Closes the caller-fault fixture and records its terminal ownership
                         * behavior.
                         */
                        override fun close() {
                            closes.incrementAndGet()
                            if (fault == "cleanup" || fault == "oom_cleanup")
                                throw IOException("synthetic close failure")
                        }
                    }
                }
                val input = inputFactory(source)
                val direct = LegacySymbolOracle.symbols().extract(request, input)
                if (fault == "open" || fault == "read") {
                    val directReport =
                        assertInstanceOf(ExtractionOutcome.Completed::class.java, direct).report()
                            as ProviderFactReport
                    assertEquals(
                        SourceState.READ_FAILED, directReport.sources().single().state(), label)
                    assertTrue(directReport.result(query).candidates().isEmpty(), label)
                } else if (fault != "interrupt") {
                    val directFailure =
                        assertInstanceOf(ExtractionOutcome.Failed::class.java, direct)
                    assertEquals(
                        if (fault == "cleanup" || fault == "oom_cleanup") FailureStage.CLEANUP
                        else if (fault == "oom") FailureStage.RESOURCE
                        else FailureStage.COORDINATION,
                        directFailure.stage(),
                        label)
                }
                val directInterruptPreserved =
                    fault == "interrupt" && Thread.currentThread().isInterrupted
                if (fault == "interrupt") Thread.interrupted()
                val prepared = PreparedAnalyzerTestSupport.prepare(input.asKernelInput())
                val callerInterruptPreserved = Thread.currentThread().isInterrupted
                if (fault == "interrupt") Thread.interrupted()
                assertEquals(2, opens.get(), label)
                assertEquals(
                    if (fault == "open") 0 else if (fault == "cleanup") 1 else 2,
                    closes.get(),
                    label)
                if (fault == "interrupt") {
                    assertInstanceOf(ExtractionOutcome.Cancelled::class.java, direct)
                    assertTrue(directInterruptPreserved, "$label direct interrupt flag")
                    assertInstanceOf(PreparationOutcome.Cancelled::class.java, prepared)
                    assertTrue(callerInterruptPreserved, "$label preparation interrupt restored")
                } else if (fault == "cleanup") {
                    val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
                    assertThrows(IOException::class.java) { ready.resources().close() }
                    assertEquals(2, closes.get(), label)
                } else {
                    val failed = assertInstanceOf(PreparationOutcome.Failed::class.java, prepared)
                    val expected =
                        when (fault) {
                            "open" -> "resource.open_failed"
                            "read" -> "resource.read_failed"
                            "contract" -> "input.source_contract"
                            "oom" -> "resource.allocation_failed"
                            else -> "resource.cleanup_failed"
                        }
                    assertEquals(expected, failed.failure().detailCode().value(), label)
                    assertEquals(
                        if (fault == "contract") FailureStage.COORDINATION
                        else if (fault == "oom_cleanup") FailureStage.CLEANUP
                        else FailureStage.RESOURCE,
                        failed.stage(),
                        label)
                }
            }
        }
    }

    /**
     * Checks that candidates found before a late read failure are discarded by direct extraction
     * and analysis.
     */
    @Test
    fun publicDirectAndAnalyzerDiscardCandidatesFoundBeforeLateReadFailure() {
        val query =
            FactQuery.symbol("target", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))

        val textPrefix = "1000 T target\n".toByteArray()
        assertEquals("1000 T target\n", textPrefix.toString(Charsets.UTF_8))
        val textSize = 65_537L
        val textOpens = AtomicInteger()
        val textCloses = AtomicInteger()
        val textSource = ArtifactSource {
            textOpens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Reports the late-failure source size. */
                override fun size() = textSize

                /** Returns the requested range or triggers the configured late read error. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset > 0) throw IOException("late text read")
                    val bytes = ByteArray(length) { '\n'.code.toByte() }
                    textPrefix.copyInto(bytes)
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the late-failure source. */
                override fun close() {
                    textCloses.incrementAndGet()
                }
            }
        }

        val sectionOffset = 64L
        val symbolOffset = 328L
        val symbolCount = 2_731L
        val stringOffset = 320L
        val elfBytes = ByteArray((symbolOffset + symbolCount * 24L).toInt())
        val eh = ByteBuffer.wrap(elfBytes).order(ByteOrder.LITTLE_ENDIAN)
        elfBytes[0] = 0x7f
        "ELF".toByteArray().copyInto(elfBytes, 1)
        elfBytes[4] = 2
        elfBytes[5] = 1
        elfBytes[6] = 1
        eh.putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, sectionOffset)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 4)
        val symtab = 128
        eh.putInt(symtab + 4, 2)
            .putLong(symtab + 24, symbolOffset)
            .putLong(symtab + 32, symbolCount * 24L)
            .putInt(symtab + 40, 2)
            .putLong(symtab + 56, 24)
        val strtab = 192
        eh.putInt(strtab + 4, 3).putLong(strtab + 24, stringOffset).putLong(strtab + 32, 8)
        eh.putInt(256 + 4, 8).putLong(256 + 8, 2)
        "\u0000target\u0000".toByteArray().copyInto(elfBytes, stringOffset.toInt())
        eh.putInt((symbolOffset + 24).toInt(), 1)
            .put((symbolOffset + 28).toInt(), 2)
            .putShort((symbolOffset + 30).toInt(), 3)
            .putLong((symbolOffset + 32).toInt(), 0x1000)
        assertEquals(
            0x1000L,
            ByteBuffer.wrap(elfBytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .getLong((symbolOffset + 32).toInt()))
        val lateElfReadAt = symbolOffset + 2_730L * 24L
        val elfOpens = AtomicInteger()
        val elfCloses = AtomicInteger()
        val elfSource = ArtifactSource {
            elfOpens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Reports the companion source size used by the analyzer case. */
                override fun size() = elfBytes.size.toLong()

                /** Returns the requested range from the companion source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset >= lateElfReadAt) throw IOException("late ELF symbol block")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                elfBytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the companion source. */
                override fun close() {
                    elfCloses.incrementAndGet()
                }
            }
        }

        /** Groups a label, direct and prepared inputs, and counters for source opens and closes. */
        data class InputCase(
            val label: String,
            val input: SymbolInput,
            val kernelInput: KernelInput,
            val opens: AtomicInteger,
            val closes: AtomicInteger
        )

        val inputs =
            listOf(
                InputCase(
                    "text",
                    TestSources.symbolSystemMap(textSource),
                    TestSources.inputSystemMap(textSource),
                    textOpens,
                    textCloses),
                InputCase(
                    "elf",
                    TestSources.symbolVmlinux(elfSource),
                    TestSources.inputVmlinux(elfSource, BtfTarget.AARCH64_LE),
                    elfOpens,
                    elfCloses))
        for ((name, input, kernelInput, opens, closes) in inputs) {
            val direct =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        LegacySymbolOracle.symbols().extract(request, input))
                    .report() as ProviderFactReport
            assertEquals(FactState.NO_CANDIDATE, direct.result(query).state(), name)
            assertTrue(direct.result(query).candidates().isEmpty(), name)
            val provider = direct.attempts().single()
            assertEquals(ProviderTerminalState.NOT_APPLICABLE, provider.terminal(), name)
            assertEquals(SourceState.READ_FAILED, direct.sources().single().state(), name)
            assertEquals("input.read_failed", direct.sources().single().reason().value(), name)
            val analyzed =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        PreparedAnalyzerTestSupport.analyze(
                            request, listOf(kernelInput), emptyList()))
                    .report() as CombinedFactReport
            if (name == "text") {
                assertEquals(FactState.NO_CANDIDATE, analyzed.result(query).state(), name)
                assertEquals(SourceState.READ_FAILED, analyzed.sources().single().state(), name)
            } else {
                // Prepared ELF symbol tables are bounded selected views; they do not read the late
                // tail.
                assertEquals(FactState.VALUE, analyzed.result(query).state(), name)
                assertEquals(
                    UInt64.fromBits(0x1000),
                    (analyzed.result(query).candidates().single().value() as FactValue.AddressValue)
                        .value(),
                    name)
            }
            assertEquals(2, opens.get(), name)
            assertEquals(2, closes.get(), name)
        }
    }

    /** Checks fact-count boundary behavior through both direct and analyzer APIs. */
    @Test
    fun publicDirectAndAnalyzerPassOldFactCountAndPlusOne() {
        for (factCount in listOf(1_024, 1_025)) {
            val queries =
                (0 until factCount).map { index ->
                    FactQuery.symbol(
                        "symbol_$index", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
                }
            val rawRows =
                queries
                    .mapIndexed { index, query ->
                        "%08x T %s\n".format(0x1000L + index * 8L, query.symbolName())
                    }
                    .joinToString("")
                    .toByteArray()
            val request = AnalysisRequest(queries)
            val (direct, analyzed) =
                directAndAnalyzer(request, TestSources.symbolSystemMap(TestFixtures.source(rawRows)))
            assertEquals(factCount, queries.sumOf { direct.result(it).candidates().size })
            for (query in queries) {
                assertTrue(direct.result(query).usable(), query.symbolName())
                assertSemanticParity(query, direct, analyzed, query.symbolName())
            }
            assertEquals(1, analyzed.attempts().size)
        }
    }

    /** Checks candidate-count boundary behavior through both direct and analyzer APIs. */
    @Test
    fun publicDirectAndAnalyzerPassOldCandidateCount() {
        val query =
            FactQuery.symbol("duplicate", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))
        for (candidateCount in listOf(256, 257)) {
            val expected = (0 until candidateCount).map { 0x1000L + it * 8L }
            val rawRows =
                expected
                    .joinToString("") { address -> "%08x T duplicate\n".format(address) }
                    .toByteArray()
            val (direct, analyzed) =
                directAndAnalyzer(request, TestSources.symbolSystemMap(TestFixtures.source(rawRows)))
            val candidates = direct.result(query).candidates()
            assertEquals(
                expected,
                candidates.map { (it.value() as FactValue.AddressValue).value().toBits() })
            assertSemanticParity(query, direct, analyzed)
        }
    }

    /**
     * Checks that direct and analyzer scans retain only the state needed for a unique text anchor.
     */
    @Test
    fun publicDirectAndAnalyzerKeepOnlyUniqueTextAnchorState() {
        val rowTemplate = "00001000 T _text\n".toByteArray()
        val rowSize = rowTemplate.size
        val anchors = 1_000_001L
        val anchorBytes = anchors * rowSize
        val target = "00100000 T target\n".toByteArray()
        val totalSize = anchorBytes + target.size
        val digits = "0123456789abcdef"
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Reports the generated source size for the anchor-state test. */
                override fun size() = totalSize

                /** Returns requested bytes from the anchor-state source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val bytes = ByteArray(length)
                    for (index in bytes.indices) {
                        val at = offset + index
                        if (at >= anchorBytes) {
                            bytes[index] = target[(at - anchorBytes).toInt()]
                        } else {
                            val row = at / rowSize
                            val column = (at % rowSize).toInt()
                            if (column < 8) {
                                val shift = (7 - column) * 4
                                val digit = ((0x1000L + row) ushr shift and 0xf).toInt()
                                bytes[index] = digits[digit].code.toByte()
                            } else {
                                bytes[index] = rowTemplate[column]
                            }
                        }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the anchor-state source. */
                override fun close() {}
            }
        }
        assertEquals(17, rowSize)
        assertTrue(anchors > 1_000_000)
        assertTrue(0x1000L + anchors - 1 > 0x1000L)
        val query =
            FactQuery.symbol("target", AddressSpace.TEXT_RELATIVE, SymbolFilter.any(), policy)
        val (direct, analyzed) =
            directAndAnalyzer(AnalysisRequest(listOf(query)), TestSources.symbolSystemMap(source))
        val result = direct.result(query)
        assertEquals(FactState.NO_CANDIDATE, result.state())
        assertTrue(result.candidates().isEmpty())
        val provider = direct.attempts().single()
        assertEquals(ProviderTerminalState.COMPLETED, provider.terminal())
        val sourceReport = direct.sources().single()
        assertEquals(SourceState.READY, sourceReport.state())
        assertEquals(UInt64.fromBits(totalSize), sourceReport.sourceByteCount())
        assertEquals("symbol.text_anchor_unavailable", result.attempts().single().reason().value())
        assertSemanticParity(query, direct, analyzed)
    }

    /** Checks observation-count boundary behavior through direct extraction and analysis. */
    @Test
    fun publicDirectAndAnalyzerPassOldObservationCountAndPlusOne() {
        val query =
            FactQuery.symbol("duplicate", AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(), policy)
        val request = AnalysisRequest(listOf(query))
        for (observationCount in listOf(65_536, 65_537)) {
            val rowSize = "%08x T duplicate\n".format(0x1000L).toByteArray().size
            val rawRows = ByteArray(observationCount * rowSize)
            var cursor = 0
            for (index in 0 until observationCount) {
                val row = "%08x T duplicate\n".format(0x1000L + index * 8L).toByteArray()
                System.arraycopy(row, 0, rawRows, cursor, row.size)
                cursor += row.size
            }
            val (direct, analyzed) =
                directAndAnalyzer(request, TestSources.symbolSystemMap(TestFixtures.source(rawRows)))
            assertEquals(observationCount, direct.result(query).candidates().size)
            assertSemanticParity(query, direct, analyzed)
        }
    }

    /**
     * Verifies a real symbol input against its direct and analyzer results and optional raw-address
     * expectations.
     */
    private fun verifyRealSymbolInput(
        label: String,
        pathText: String?,
        space: AddressSpace,
        input: (ArtifactSource) -> SymbolInput,
        rawExpected: Map<String, Long>? = null
    ) {
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        val names = listOf("_text", "init_task", "init_cred")
        val expected = rawExpected ?: names.associateWith { rawTextAddress(path, it) }
        val queries =
            names.map { name -> FactQuery.symbol(name, space, SymbolFilter.any(), policy) }
        val request = AnalysisRequest(queries)
        val (direct, analyzed) = directAndAnalyzer(request, input(fileSource(path)))
        val sourceReport = direct.sources().single()
        val redacted = space == AddressSpace.RUNTIME_VIRTUAL && expected.values.all { it == 0L }
        assertEquals(
            if (redacted) SourceState.REDACTED else SourceState.READY, sourceReport.state(), label)
        if (redacted) {
            assertEquals("symbol.redacted", sourceReport.reason().value(), label)
            val analyzedSource = analyzed.sources().single()
            assertEquals(SourceState.REDACTED, analyzedSource.state(), label)
            assertEquals("symbol.redacted", analyzedSource.reason().value(), label)
        }
        for (query in queries) {
            val result = direct.result(query)
            if (redacted) {
                val message = "$label ${query.symbolName()}"
                assertEquals(FactState.UNSUPPORTED, result.state(), message)
                assertFalse(result.complete(), message)
                assertTrue(result.candidates().isEmpty(), message)
                assertTrue(result.attempts().isEmpty(), message)

                val analyzedResult = analyzed.result(query)
                assertEquals(FactState.NO_CANDIDATE, analyzedResult.state(), message)
                assertFalse(analyzedResult.complete(), message)
                assertTrue(analyzedResult.candidates().isEmpty(), message)
                val noInput =
                    assertInstanceOf(
                        FactAttempt.NoInput::class.java, analyzedResult.attempts().single())
                assertEquals("analysis.no_input", noInput.reason().value(), message)
            } else {
                assertSemanticParity(query, direct, analyzed, "$label ${query.symbolName()}")
                assertTrue(result.usable(), "$label ${query.symbolName()}")
                val address = result.candidates().single().value() as FactValue.AddressValue
                assertEquals(
                    expected.getValue(query.symbolName()),
                    address.value().toBits(),
                    "$label ${query.symbolName()}")
            }
        }
        println(
            "e4d1-golden label=$label path=${path.toAbsolutePath()} sha256=${sha256(path)} " +
                "version=${direct.producer().version()} request=${queries.map { it.symbolName() }} " +
                "state=${sourceReport.state()}")
    }

    /** Compares real GKI System.map results across direct extraction, analysis, and raw lines. */
    @Test
    fun realGkiSystemMapMatchesDirectAnalyzerAndRawLines() =
        verifyRealSymbolInput(
            "aosp_gki_system_map",
            System.getenv("KSE_TEST_GKI_SYSTEM_MAP"),
            AddressSpace.STATIC_VIRTUAL,
            { TestSources.symbolSystemMap(it) })

    /** Compares real GKI ELF results across direct extraction, analysis, and the nm oracle. */
    @Test
    fun realGkiElfMatchesDirectAnalyzerAndNmOracle() =
        verifyRealSymbolInput(
            "aosp_gki_elf",
            System.getenv("KSE_TEST_ELF_VMLINUX"),
            AddressSpace.STATIC_VIRTUAL,
            { TestSources.symbolVmlinux(it) },
            mapOf(
                "_text" to 0xffffffc080000000uL.toLong(),
                "init_task" to 0xffffffc08202cac0uL.toLong(),
                "init_cred" to 0xffffffc08203ed30uL.toLong()))

    /**
     * Compares the saved issue 301 kallsyms artifact across direct extraction, analysis, and raw
     * lines when configured.
     */
    @Test
    fun realIssue301SavedKallsymsMatchesDirectAnalyzerAndRawLines() =
        verifyRealSymbolInput(
            "issue301_saved_kallsyms",
            System.getenv("KSE_TEST_510_KALLSYMS"),
            AddressSpace.RUNTIME_VIRTUAL,
            { TestSources.symbolKallsymsText(it, AddressSpace.RUNTIME_VIRTUAL) })

    /** Compares the Pixel 5 proc kallsyms input with direct extraction, analysis, and raw lines. */
    @Test
    fun realPixel5ProcMatchesDirectAnalyzerAndRawLines() =
        verifyRealSymbolInput(
            "pixel5_proc",
            System.getenv("KSE_TEST_PROC_KALLSYMS"),
            AddressSpace.RUNTIME_VIRTUAL,
            { TestSources.symbolProcKallsyms(it) })

    /**
     * Compares the Mondrian proc kallsyms input with direct extraction, analysis, and raw lines.
     */
    @Test
    fun realMondrianProcMatchesDirectAnalyzerAndRawLines() =
        verifyRealSymbolInput(
            "mondrian_proc",
            System.getenv("KSE_TEST_MONDRIAN_KALLSYMS"),
            AddressSpace.RUNTIME_VIRTUAL,
            { TestSources.symbolProcKallsyms(it) })
}
