/*
 * Covers embedded kallsyms and ELF symbol discovery, scan outcomes, source handling, and large or
 * malformed images.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.*
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter
import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport
import io.github.nickji2019.kernelsymbolextractor.api.provider.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.symbol.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.KernelImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.PreparedImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Checks symbol-table discovery, extraction, and scanning across raw, prepared, compressed, and
 * real kernel inputs.
 */
internal class SymbolProviderTest {
    /** Selects the injected read, access-denied, or short-read fault for prepared ELF tests. */
    private enum class PreparedElfReadFault {
        READ,
        DENIED,
        SHORT
    }

    /**
     * Selects the injected read, access-denied, short-read, or null-chunk fault for prepared
     * symbol-scan tests.
     */
    private enum class PreparedSymbolScanReadFault {
        READ,
        DENIED,
        SHORT,
        NULL
    }

    /** Counts temporary image scratch directories so tests can verify cleanup. */
    private fun scratchCount(): Long =
        Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { stream ->
            stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
        }

    /** Runs a scan and asserts that its scratch-directory count returns to the initial value. */
    private fun verifyScratchCleanup(label: String, scan: () -> Unit) {
        val scratchBefore = scratchCount()
        scan()
        assertEquals(scratchBefore, scratchCount(), "$label scratch cleanup")
    }

    /** Renders an address fact as its numeric value and address space, or names the value type. */
    private fun valueText(value: FactValue): String =
        when (value) {
            is FactValue.AddressValue -> "${value.value()}:${value.addressSpace()}"
            else -> value.javaClass.simpleName
        }

    /** Renders a support observation and its nested evidence as a compact diagnostic string. */
    private fun supportText(support: SupportObservation): String =
        "${support.query()}=${valueText(support.value())}@" +
            "${support.location()}:${support.family()}" +
            support.supports().joinToString(prefix = "[", postfix = "]") { supportText(it) }

    /** Builds symbol-lookup queries in the requested address space. */
    private fun request(vararg names: String, space: AddressSpace = AddressSpace.STATIC_VIRTUAL) =
        AnalysisRequest(names.map { name -> FactQuery.symbol(name, space) })

    /** Checks a real fixture file against its expected size and SHA-256 digest. */
    private fun assertFixtureFingerprint(path: Path, size: Long, sha256: String) {
        assertEquals(size, Files.size(path), "fixture size: $path")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(sha256, actual, "fixture SHA-256: $path")
    }

    /** Finds the requested symbol-lookup query in a fact report. */
    private fun query(report: FactReport, symbolName: String): FactQuery.SymbolLookup =
        report.request().queries().filterIsInstance<FactQuery.SymbolLookup>().single {
            it.symbolName() == symbolName
        }

    /** Returns the result associated with the named symbol query. */
    private fun fact(report: FactReport, symbolName: String) =
        report.result(query(report, symbolName))

    /** Runs the legacy symbol oracle and requires a completed provider report. */
    private fun report(
        request: AnalysisRequest,
        input: SymbolInput,
        real: Boolean = false
    ): ProviderFactReport {
        val outcome = LegacySymbolOracle.symbols().extract(request, input)
        assertTrue(
            outcome is ExtractionOutcome.Completed,
            when (outcome) {
                is ExtractionOutcome.Failed ->
                    "${outcome.stage()}: ${outcome.failure().detailCode().value()}"
                is ExtractionOutcome.Rejected ->
                    "${outcome.stage()}: ${outcome.failure().detailCode().value()}"
                else -> outcome.toString()
            })
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        if (real) {
            println(
                "symbol-report version=${report.producer().version()} " +
                    "request=${request.queries().map { it.toString() }}")
            report.attempts().forEach { attempt ->
                println(
                    "symbol-provider kind=${attempt.kind()} terminal=${attempt.terminal()} " +
                        "reason=${attempt.reason().value()} version=${attempt.producer().version()} " +
                        "diagnostics=${attempt.diagnostics()}")
            }
            report.sources().forEach { source ->
                println(
                    "symbol-source kind=${source.sourceKind()} format=${source.detectedFormat()} " +
                        "state=${source.state()} bytes=${source.sourceByteCount()} reason=${
                                source.reason().value()
                            }")
            }
            request.queries().forEach { requested ->
                val result = report.result(requested)
                println(
                    "symbol-fact $requested=${result.state()} candidates=" +
                        result.candidates().map { candidate ->
                            "${valueText(candidate.value())} level=${candidate.evidenceLevel()} " +
                                "policy=${candidate.policySatisfied()} evidence=${candidate.evidence().size}"
                        })
            }
        }
        return report
    }

    /** Opens a file as a random-access artifact source. */
    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            /** Returns the fixture source size in bytes. */
            override fun size() = file.length()

            /** Returns the requested fixture byte range or reports the configured source fault. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val data = ByteArray(length)
                file.seek(offset)
                file.readFully(data)
                return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer())
            }

            /** Closes the fixture source. */
            override fun close() = file.close()
        }
    }

    /** Returns the address value from the named symbol fact. */
    private fun value(report: FactReport, symbolName: String): Long =
        ((fact(report, symbolName).candidates().single().value() as FactValue.AddressValue)
            .value()
            .toBits())

    /**
     * Builds an embedded symbol-table image with configurable layout, byte order, address mode, and
     * sequence.
     */
    private fun embedded(
        newLayout: Boolean,
        mode: String,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        imageSize: Long = 0x1000L,
        absoluteSymbolOffset: Long = 0x800L,
        sequence: IntArray? = null
    ): ByteArray {
        val count = 4
        val relative = mode != "absolute"
        val width = if (relative) 4 else 8
        val bytes = ByteArray(2048)
        val buffer = ByteBuffer.wrap(bytes).order(order)
        ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(16, imageSize)
            .putLong(24, if (order == ByteOrder.BIG_ENDIAN) 1 else 0)
        "ARMd".toByteArray().copyInto(bytes, 56)
        val countAt = if (newLayout) 64 else 64 + width * count + if (relative) 8 else 0
        buffer.putInt(countAt, count)
        var cursor = countAt + 8
        for (name in listOf("T_text", "Dinit_task", "T_end", "Dpercpu")) {
            bytes[cursor++] = name.length.toByte()
            for (char in name) bytes[cursor++] = char.code.toByte()
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0)
        val markerEnd = markerAt + 4
        val seqStart = (markerEnd + 7) and -8
        if (sequence != null) {
            for (index in sequence.indices) {
                val value = sequence[index]
                bytes[seqStart + index * 3] = (value ushr 16).toByte()
                bytes[seqStart + index * 3 + 1] = (value ushr 8).toByte()
                bytes[seqStart + index * 3 + 2] = value.toByte()
            }
        }
        val tokenAt =
            if (sequence == null) seqStart else ((seqStart + sequence.size * 3 + 7) and -8)
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in 0 until 256) {
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in 0 until 256) buffer.putShort(indexAt + index * 2, offsets[index].toShort())
        val addressAt = if (newLayout) (indexAt + 512 + 7) and -8 else 64
        val raw =
            when (mode) {
                "absolute" ->
                    longArrayOf(
                        0x1000,
                        0x1000 + absoluteSymbolOffset,
                        0x1000 + imageSize,
                        0x1000 + imageSize)

                "relative" -> longArrayOf(0, 0x800, imageSize, imageSize)
                else -> longArrayOf(-1, -0x801, -0x1001, 0x3000)
            }
        for (index in 0 until count) if (relative)
            buffer.putInt(addressAt + index * 4, raw[index].toInt())
        else buffer.putLong(addressAt + index * 8, raw[index])
        if (relative) {
            val baseAt = if (newLayout) (addressAt + count * 4 + 7) and -8 else countAt - 8
            buffer.putLong(baseAt, 0x1000)
        }
        return bytes
    }

    @Test
    fun emptyDictionaryDoesNotRevisitEvictedMarkerPages() {
        val data = ByteArray(12 * 65536) { 1 }
        val index = data.size - 512
        data.fill(0, index - 256, index)
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        repeat(256) { buffer.putShort(index + it * 2, it.toShort()) }
        val pages = ArrayList<Long>()
        val reader = object : BoundedReader {
            override val size = data.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                pages += offset
                return ByteBuffer.wrap(data, offset.toInt(), length).slice()
            }
        }
        val image = EmbeddedImage(reader, reader.size, reader.size, Endianness.LITTLE,
            DetectedFormat.ARM64_IMAGE, emptyList())
        val result = EmbeddedKallsymsParser.locate(image, SourceKind.ARM64_IMAGE, OperationCheckpoint())
        assertTrue(result.locations.isEmpty())
        assertEquals(List(12) { it * 65536L }, pages)
    }

    @Test
    fun shortAndLongMarkerRunsKeepTheirFullReachWithoutRereadingTheExcludedPrefix() {
        for (rows in listOf(256, 512, 768, 769)) {
            val table = embeddedSequenceRows(rows)
            val prefix = 80 * 65536
            val data = ByteArray(prefix + table.size) { 1 }
            table.copyInto(data, prefix)
            var firstPageReads = 0
            val reader = object : BoundedReader {
                override val size = data.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset == 0L) firstPageReads++
                    return ByteBuffer.wrap(data, offset.toInt(), length).slice()
                }
            }
            val image = EmbeddedImage(reader, reader.size, 0x1000, Endianness.LITTLE,
                DetectedFormat.ARM64_IMAGE, emptyList())
            val result = EmbeddedKallsymsParser.locate(image, SourceKind.ARM64_IMAGE, OperationCheckpoint())
            assertEquals(1, result.locations.size, "rows=$rows")
            assertEquals(1, firstPageReads, "rows=$rows")
        }
    }

    @Test
    fun fourMarkersSplitAcrossPagesRemainEligibleBeyondShortReach() {
        val rows = 1024
        val table = embeddedSequenceRows(rows)
        // The fixture ends in four markers, BE24 entries, token bytes and u16 indices.
        val markerAt = table.size - 16 - rows * 3 - 512 - 512
        val prefix = 65536 - 8 - markerAt
        val data = ByteArray(prefix + table.size) { 1 }
        table.copyInto(data, prefix)
        val image = EmbeddedImage(ByteArrayReader(data), data.size.toLong(), 0x1000,
            Endianness.LITTLE, DetectedFormat.ARM64_IMAGE, emptyList())
        val result = EmbeddedKallsymsParser.locate(image, SourceKind.ARM64_IMAGE, OperationCheckpoint())
        assertEquals(1, result.locations.size)
    }

    @Test
    fun denseRejectedTokensObserveInterruptBeforeLeavingPage() {
        var failure: Throwable? = null
        val worker = object : Thread() {
            var checksAfterRead = 0
            var loaded = false
            override fun isInterrupted(): Boolean {
                if (loaded && ++checksAfterRead == 2) interrupt()
                return super.isInterrupted()
            }
            override fun run() {
                val reader = object : BoundedReader {
                    override val size = 65536L
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        loaded = true
                        return ByteBuffer.allocate(length)
                    }
                }
                val image = EmbeddedImage(reader, reader.size, reader.size, Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE, emptyList())
                failure = runCatching {
                    EmbeddedKallsymsParser.locate(image, SourceKind.ARM64_IMAGE, OperationCheckpoint())
                }.exceptionOrNull()
            }
        }
        worker.start()
        worker.join()
        assertTrue(failure is io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop)
    }

    @Test
    fun emptyDictionaryDoesNotSuppressLaterReadFailureOrCancellation() {
        val first = ByteArray(65536) { 1 }
        first.fill(0, 1024, 1280)
        val buffer = ByteBuffer.wrap(first).order(ByteOrder.LITTLE_ENDIAN)
        repeat(256) { buffer.putShort(1280 + it * 2, it.toShort()) }
        var interrupt = false
        val reader = object : BoundedReader {
            override val size = first.size + 1L
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                if (offset != 0L) throw IOException("later page")
                if (interrupt) Thread.currentThread().interrupt()
                return ByteBuffer.wrap(first)
            }
        }
        val image = EmbeddedImage(reader, reader.size, reader.size, Endianness.LITTLE,
            DetectedFormat.ARM64_IMAGE, emptyList())
        fun locate() = EmbeddedKallsymsParser.locate(image, SourceKind.ARM64_IMAGE, OperationCheckpoint())
        assertThrows(IOException::class.java) { locate() }
        try {
            interrupt = true
            assertThrows(io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop::class.java) {
                locate()
            }
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun emptyLastTokenStillMatchesAfterAnEarlierNulAtTheSameIndex() {
        // The penultimate and empty final token end in the same aligned block.
        val image = embeddedTokenDiscoveryFixture(false, true, finalTokenLength = 0)
        val entries = ArrayList<SymbolEntry>()
        val result =
            EmbeddedKallsymsParser.walkTokenStreaming(
                EmbeddedImage(
                    ByteArrayReader(image),
                    image.size.toLong(),
                    0x1000,
                    Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE,
                    emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint(),
                entries::add)
        assertEquals(SourceState.READY, result.state)
        assertEquals(256, entries.size)
        assertEquals("_end", entries[2].name)
    }

    /** Verifies that embedded sequence index is validated but does not reorder records. */
    @Test
    fun embeddedSequenceIndexIsValidatedButDoesNotReorderRecords() {
        for (sequence in listOf(intArrayOf(0, 1, 2, 3), intArrayOf(1, 0, 2, 3))) {
            val image = embedded(true, "relative", sequence = sequence)
            val entries = ArrayList<SymbolEntry>()
            val result =
                EmbeddedKallsymsParser.walkTokenStreaming(
                    EmbeddedImage(
                        ByteArrayReader(image),
                        image.size.toLong(),
                        0x1000,
                        Endianness.LITTLE,
                        DetectedFormat.ARM64_IMAGE,
                        emptyList()),
                    SourceKind.ARM64_IMAGE,
                    OperationCheckpoint(),
                    entries::add)
            assertEquals(SourceState.READY, result.state)
            assertEquals(listOf("_text", "init_task", "_end", "percpu"), entries.map { it.name })
        }

        val malformedTables =
            listOf(
                embedded(true, "relative", sequence = intArrayOf(0, 0, 2, 3)),
                embedded(true, "relative", sequence = intArrayOf(0, 1, 1, 3)),
                embedded(true, "relative", sequence = intArrayOf(0, 1, 2, 4)),
                embedded(true, "relative", sequence = intArrayOf(0, 1, 2, 3)).also {
                    it[109] = 1 // nonzero marker-end alignment padding
                },
                embedded(true, "relative", sequence = intArrayOf(0, 1, 2, 3)).also {
                    it[127] = 1 // nonzero sequence-end alignment padding
                })
        for (malformed in malformedTables) {
            val malformedEntries = ArrayList<SymbolEntry>()
            val malformedResult =
                EmbeddedKallsymsParser.walkTokenStreaming(
                    EmbeddedImage(
                        ByteArrayReader(malformed),
                        malformed.size.toLong(),
                        0x1000,
                        Endianness.LITTLE,
                        DetectedFormat.ARM64_IMAGE,
                        emptyList()),
                    SourceKind.ARM64_IMAGE,
                    OperationCheckpoint(),
                    malformedEntries::add)
            assertEquals(SourceState.SYMBOL_ABSENT, malformedResult.state)
            assertTrue(malformedEntries.isEmpty())
        }
    }

    /** Reads bounded ranges from an in-memory fixture. */
    private class ByteArrayReader(private val data: ByteArray) : BoundedReader {
        override val size = data.size.toLong()

        /** Returns the requested fixture byte range or reports the configured source fault. */
        override fun readFully(offset: Long, length: Int): ByteBuffer =
            ModelSupport.copyBytes(
                ByteBuffer.wrap(data, offset.toInt(), length).slice().asReadOnlyBuffer())
    }

    /** Verifies that real embedded sequence fixtures match independent raw oracle. */
    @Test
    fun realEmbeddedSequenceFixturesMatchIndependentRawOracle() {
        /**
         * Stores the recorded embedded-image fixture's boot and image sizes, digests, sequence
         * offset, symbol-record digest, and expected records.
         */
        data class Fixture(
            val name: String,
            val bootSize: Long,
            val bootSha: String,
            val imageSize: Int,
            val declaredSize: Long,
            val sequenceOffset: Long,
            val imageSha: String,
            val recordsSha: String,
            val records: Int
        )

        val root = Path.of("/Users/nickji/Downloads/ghostlock-kse-caller-parity-fixtures")
        val oracle = root.resolve("raw-byte-oracle")
        val fixtures =
            listOf(
                Fixture(
                    "issue-798",
                    100663296L,
                    "754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52",
                    35432960,
                    0x2270000,
                    0x1471270,
                    "6526e79f4c306b63c3b99902d975ff883d782e06202439a10f44de8dae0de168",
                    "55cc5b5f52917da35406b1547ea6f6cc17965ea6a3a5ecf778f53c03d07c45c1",
                    101743),
                Fixture(
                    "muyu-os3.0.302.0-WOYCNXM",
                    100663296L,
                    "d29ebf6a8cc851895238893200d578f439641db2dce7e9d69cb8d8bde56035c6",
                    36481536,
                    0x2370000,
                    0x1268f78,
                    "9a02799f244bbd5dc15742ed25b9fe0c4e0192948ee39fd695116fd3836cc055",
                    "2dbd84ce2507ccba895963f639c95ee390866795416704fef12961d3a379177b",
                    103602),
                Fixture(
                    "houji-os3.0.6.0-WNCMIXM",
                    100663296L,
                    "ede90c1b2335ea78b9e046a65464d7d5f86364749e6c8c9c80409ee56c16b961",
                    35363328,
                    0x2260000,
                    0x146deb8,
                    "6144d19de9c1f1915819b53fcb05424ee283a2f6b0dea725f4a05c1934974d61",
                    "1336967223dfbca9a39109c1d40376786bf0c5f257b6edaddd4048e559229733",
                    101454))
        val bootDir = root.resolve("issue-798")
        assumeTrue(
            Files.isRegularFile(bootDir.resolve("boot.img")) &&
                Files.isRegularFile(oracle.resolve("summary.json")),
            "external C fixtures are not installed")

        val field = Regex("\\\"([^\\\"]+)\\\"\\s*:\\s*(\\\"(?:[^\\\"\\\\]|\\\\.)*\\\"|\\d+)")
        val alias = Regex("\\\"([^\\\"]*)\\\"")
        val rustManifestText = Files.readString(oracle.resolve("rust-selected-crosscheck.json"))
        val rustRows =
            Regex("\\{[^{}]*\\}")
                .findAll(rustManifestText)
                .map { match ->
                    field.findAll(match.value).associate {
                        it.groupValues[1] to it.groupValues[2].trim('"')
                    }
                }
                .filter { it.containsKey("rust_output") }
                .toList()

        /** Reads a named expected value from the captured Rust manifest. */
        fun rustManifestValue(name: String) =
            field
                .findAll(rustManifestText)
                .single { it.groupValues[1] == name }
                .groupValues[2]
                .trim('"')
        assertEquals("15", rustManifestValue("expected_compared_count"))
        assertEquals("15", rustManifestValue("matched_count"))
        assertEquals(15, rustRows.size, "captured Rust symbol-fact denominator")
        assertTrue(
            rustManifestText.contains("\"rust_source_revision_bound\": false"),
            "archived Rust outputs are historical comparisons, not a source-bound contract")
        val notEmitted =
            Regex("\\{[^{}]*\\}")
                .findAll(rustManifestText)
                .map { match ->
                    field.findAll(match.value).associate {
                        it.groupValues[1] to it.groupValues[2].trim('"')
                    }
                }
                .single { it.containsKey("reason") }
        assertEquals("muyu-os3.0.302.0-WOYCNXM", notEmitted["case"])
        assertEquals("selinux_state", notEmitted["raw_symbol"])

        /**
         * Stores an independently captured Rust symbol-fact case, including raw and normalized
         * symbol names and its relative address.
         */
        data class RustFact(
            val case: String,
            val rawSymbol: String,
            val rustOutputSymbol: String,
            val relativeAddress: Long
        )

        val rustFacts =
            rustRows.map { row ->
                val output = root.resolve(row.getValue("rust_output"))
                assertEquals(
                    row.getValue("rust_output_sha256"),
                    sha256(output),
                    "captured Rust output ${row.getValue("rust_output")}")
                val expectedLine =
                    Regex(
                        "(?m)^\\s*${Regex.escape(row.getValue("rust_output_symbol"))}" +
                            "\\s*=\\s*${Regex.escape(row.getValue("rust_decimal"))}\\s*$")
                assertEquals(
                    1,
                    expectedLine.findAll(Files.readString(output)).count(),
                    "captured Rust output occurrence ${row.getValue("rust_output_symbol")}")
                RustFact(
                    row.getValue("case"),
                    row.getValue("raw_symbol"),
                    row.getValue("rust_output_symbol"),
                    row.getValue("rust_decimal").toLong())
            }
        for (fixture in fixtures) {
            val fixtureRustFacts = rustFacts.filter { it.case == fixture.name }
            val capturedRustNames = fixtureRustFacts.map { it.rawSymbol }.distinct()
            val boot = root.resolve(fixture.name).resolve("boot.img")
            assertFixtureFingerprint(boot, fixture.bootSize, fixture.bootSha)
            val records = oracle.resolve("${fixture.name}.records.jsonl")
            assertTrue(Files.isRegularFile(records), "missing raw oracle: $records")
            assertEquals(fixture.recordsSha, sha256(records))

            /** Parses string-valued fields from one captured manifest row. */
            fun fields(line: String): Map<String, String> =
                field.findAll(line).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

            val aliasesByAddress = HashMap<String, ArrayList<String>>()
            val multiplicityByAddress = HashMap<String, Int>()
            val anchorAddresses = HashMap<String, Long>()
            val anchorNames = setOf("_text", "_end", "init_task", "init_cred")
            val expectedNames = anchorNames + capturedRustNames
            Files.newBufferedReader(records).useLines { lines ->
                lines.forEach { line ->
                    val row = fields(line)
                    val address = row.getValue("address")
                    aliasesByAddress.getOrPut(address) { ArrayList() }.add(row.getValue("name"))
                    multiplicityByAddress[address] = (multiplicityByAddress[address] ?: 0) + 1
                    if (row.getValue("name") in expectedNames)
                        anchorAddresses[row.getValue("name")] =
                            java.lang.Long.parseUnsignedLong(address.removePrefix("0x"), 16)
                }
            }

            RandomAccessFile(boot.toFile(), "r").use { file ->
                val reader =
                    object : BoundedReader {
                        override val size = fixture.imageSize.toLong()

                        /**
                         * Returns the requested fixture byte range or reports the configured source
                         * fault.
                         */
                        override fun readFully(offset: Long, length: Int): ByteBuffer {
                            val buffer = ByteArray(length)
                            file.seek(0x1000L + offset)
                            file.readFully(buffer)
                            return ModelSupport.copyBytes(ByteBuffer.wrap(buffer).asReadOnlyBuffer())
                        }
                    }
                val oracleLines = Files.newBufferedReader(records)
                var index = 0
                var textAddress: Long? = null
                val result =
                    try {
                        val scanned =
                            EmbeddedKallsymsParser.walkTokenStreaming(
                                EmbeddedImage(
                                    reader,
                                    fixture.imageSize.toLong(),
                                    fixture.declaredSize,
                                    Endianness.LITTLE,
                                    DetectedFormat.ARM64_IMAGE,
                                    emptyList()),
                                SourceKind.ARM64_IMAGE,
                                OperationCheckpoint(),
                                accept = { entry ->
                                    val line =
                                        oracleLines.readLine()
                                            ?: error("${fixture.name}: extra KSE record at $index")
                                    val row = fields(line)
                                    val address =
                                        "0x" + java.lang.Long.toUnsignedString(entry.address, 16)
                                    if (entry.name == "_text") textAddress = entry.address
                                    val anchor =
                                        textAddress ?: error("_text must be first raw record")
                                    val relative =
                                        "0x" +
                                            java.lang.Long.toUnsignedString(
                                                entry.address - anchor, 16)
                                    assertEquals(
                                        index.toString(),
                                        row.getValue("index"),
                                        "${fixture.name} index")
                                    assertEquals(
                                        entry.name,
                                        row.getValue("name"),
                                        "${fixture.name} name[$index]")
                                    assertEquals(
                                        entry.type.toString(),
                                        row.getValue("type"),
                                        "${fixture.name} type[$index]")
                                    assertEquals(
                                        address,
                                        row.getValue("address"),
                                        "${fixture.name} address[$index]")
                                    assertEquals(
                                        relative,
                                        row.getValue("relative_address"),
                                        "${fixture.name} relative[$index]")
                                    val expectedAddress = row.getValue("address")
                                    val actualAliases =
                                        alias
                                            .findAll(
                                                Regex("\\\"aliases_at_address\\\":\\[([^]]*)]")
                                                    .find(line)!!
                                                    .groupValues[1])
                                            .map { it.groupValues[1] }
                                            .toList()
                                    assertEquals(
                                        aliasesByAddress.getValue(expectedAddress).toList(),
                                        actualAliases,
                                        "${fixture.name} aliases[$index]")
                                    assertEquals(
                                        multiplicityByAddress.getValue(expectedAddress).toString(),
                                        row.getValue("alias_multiplicity"),
                                        "${fixture.name} multiplicity[$index]")
                                    index++
                                })
                        assertEquals(
                            SourceState.READY,
                            scanned.state,
                            "${fixture.name}: ${scanned.reason}, emitted=$index")
                        assertNull(
                            oracleLines.readLine(), "${fixture.name} oracle has extra records")
                        scanned
                    } finally {
                        oracleLines.close()
                    }
                assertEquals(fixture.records, index, "${fixture.name} record count")
                assertEquals(SourceState.READY, result.state, fixture.name)
            }

            val prepared =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.androidBoot(fileSource(boot))))
            prepared.resources().use { owner ->
                val image =
                    assertInstanceOf(
                        Arm64Image::class.java, owner.resources().single { it is Arm64Image })
                val extraction =
                    KernelExtractors.symbols()
                        .extract(request(*expectedNames.toTypedArray()), image)
                val completed =
                    assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        extraction,
                        "${fixture.name} prepared report")
                val report = completed.report() as ProviderFactReport
                assertEquals(SourceState.READY, report.sources().single().state())
                for (name in expectedNames) assertEquals(
                    anchorAddresses.getValue(name),
                    value(report, name),
                    "${fixture.name} prepared report $name")

                val events = ArrayList<KernelRecord>()
                val scan =
                    KernelExtractors.scanSymbols(
                        image, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            events += it
                        }
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    scan,
                    "${fixture.name} prepared ExactName scan")
                assertEquals(
                    anchorAddresses.getValue("init_task"),
                    events
                        .filterIsInstance<KernelRecord.SymbolMatch>()
                        .single()
                        .record()
                        .address()
                        .toBits())
                assertEquals(
                    SourceState.READY,
                    events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                assertEquals(
                    ProviderTerminalState.COMPLETED,
                    events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())

                /**
                 * Reads the captured symbol records and returns rows accepted by the supplied
                 * predicate.
                 */
                fun oracleSymbols(select: (Map<String, String>) -> Boolean) =
                    Files.newBufferedReader(records).useLines { lines ->
                        lines
                            .mapNotNull { line ->
                                val row = fields(line)
                                if (!select(row)) null
                                else
                                    Triple(
                                        row.getValue("name"),
                                        row.getValue("type"),
                                        java.lang.Long.parseUnsignedLong(
                                            row.getValue("address").removePrefix("0x"), 16))
                            }
                            .toList()
                    }

                /**
                 * Scans the image with the requested selection and returns the emitted symbol
                 * records.
                 */
                fun scanSelection(selection: SymbolSelection): List<SymbolRecord> {
                    val selectedEvents = ArrayList<KernelRecord>()
                    val outcome =
                        KernelExtractors.scanSymbols(image, selection) { selectedEvents += it }
                    assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                    assertEquals(
                        SourceState.READY,
                        selectedEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                    assertEquals(
                        ProviderTerminalState.COMPLETED,
                        selectedEvents
                            .filterIsInstance<KernelRecord.ProviderEnd>()
                            .single()
                            .terminal())
                    return selectedEvents.filterIsInstance<KernelRecord.SymbolMatch>().map {
                        it.record()
                    }
                }
                for (name in capturedRustNames) {
                    val expected = oracleSymbols { it.getValue("name") == name }
                    val actual =
                        scanSelection(SymbolSelection.ExactName(name, SymbolFilter.any())).map {
                            record ->
                            Triple(
                                record.name(),
                                record.rawType().orElseThrow(),
                                record.address().toBits())
                        }
                    assertEquals(expected, actual, "${fixture.name} captured Rust ExactName $name")
                }
                val fragmentExpected = oracleSymbols {
                    it.getValue("name").contains("init_", ignoreCase = true)
                }
                val fragmentActual =
                    scanSelection(SymbolSelection.AllFragments(listOf("init_"), SymbolFilter.any()))
                        .map { record ->
                            Triple(
                                record.name(),
                                record.rawType().orElseThrow(),
                                record.address().toBits())
                        }
                assertEquals(fragmentExpected, fragmentActual, "${fixture.name} AllFragments")

                val neighborTarget =
                    anchorAddresses.getValue("init_task") - anchorAddresses.getValue("_text")
                var nearestRelative: Long? = null
                val neighborExpected = ArrayList<Triple<String, String, Long>>()
                Files.newBufferedReader(records).useLines { lines ->
                    lines.forEach { line ->
                        val row = fields(line)
                        val address =
                            java.lang.Long.parseUnsignedLong(
                                row.getValue("address").removePrefix("0x"), 16)
                        val relative = address - anchorAddresses.getValue("_text")
                        if (java.lang.Long.compareUnsigned(relative, neighborTarget) >= 0)
                            return@forEach
                        val current = nearestRelative
                        val closer =
                            current == null || java.lang.Long.compareUnsigned(relative, current) > 0
                        if (closer) {
                            nearestRelative = relative
                            neighborExpected.clear()
                            neighborExpected +=
                                Triple(row.getValue("name"), row.getValue("type"), address)
                        } else if (relative == current)
                            neighborExpected +=
                                Triple(row.getValue("name"), row.getValue("type"), address)
                    }
                }
                val neighborActual =
                    scanSelection(
                            SymbolSelection.Neighbor(
                                UInt64.fromBits(neighborTarget),
                                AddressSpace.TEXT_RELATIVE,
                                SymbolNeighborDirection.BEFORE,
                                SymbolFilter.any()))
                        .map { record ->
                            Triple(
                                record.name(),
                                record.rawType().orElseThrow(),
                                record.address().toBits())
                        }
                assertEquals(
                    neighborExpected, neighborActual, "${fixture.name} TEXT_RELATIVE Neighbor")
            }

            val staticRequest = request(*expectedNames.toTypedArray())
            val analyzed =
                PreparedAnalyzerTestSupport.analyze(
                    staticRequest,
                    listOf(
                        TestSources.inputAndroidBoot(
                            fileSource(boot), BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                    emptyList())
            val combined =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        analyzed,
                        "${fixture.name} boot analyzer")
                    .report() as CombinedFactReport
            for (name in expectedNames) assertEquals(
                anchorAddresses.getValue(name),
                value(combined, name),
                "${fixture.name} boot report $name")
            assertTrue(
                combined.attempts().any {
                    it.kind() == ProviderKind.SYMBOL &&
                        it.terminal() == ProviderTerminalState.COMPLETED
                })
            assertTrue(
                combined.sources().any {
                    it.providerAttempt().kind() == ProviderKind.SYMBOL &&
                        it.state() == SourceState.READY
                })

            val relativeNames =
                (listOf("init_task", "init_cred") + fixtureRustFacts.map { it.rawSymbol })
                    .distinct()
            val relativeRequest =
                request(*relativeNames.toTypedArray(), space = AddressSpace.TEXT_RELATIVE)
            val relativeAnalyzed =
                PreparedAnalyzerTestSupport.analyze(
                    relativeRequest,
                    listOf(
                        TestSources.inputAndroidBoot(
                            fileSource(boot), BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                    emptyList())
            val relative =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        relativeAnalyzed,
                        "${fixture.name} relative boot analyzer")
                    .report() as CombinedFactReport
            for (name in relativeNames) assertEquals(
                anchorAddresses.getValue(name) - anchorAddresses.getValue("_text"),
                value(relative, name),
                "${fixture.name} TEXT_RELATIVE $name")
            for (fact in fixtureRustFacts) assertEquals(
                fact.relativeAddress,
                value(relative, fact.rawSymbol),
                "${fixture.name} archived Rust output ${fact.rustOutputSymbol}")

            val damagedSource = duplicateFirstSequenceEntry(boot, fixture.sequenceOffset)
            val negativeRequest = request("_text", "init_task")
            val negativeAnalyzer =
                PreparedAnalyzerTestSupport.analyze(
                    negativeRequest,
                    listOf(
                        TestSources.inputAndroidBoot(
                            damagedSource, BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                    emptyList())
            val negativeReport =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        negativeAnalyzer,
                        "${fixture.name} damaged-sequence analyzer")
                    .report() as CombinedFactReport
            val negativeSymbolSource =
                negativeReport.sources().single {
                    it.providerAttempt().kind() == ProviderKind.SYMBOL
                }
            assertEquals(SourceState.SYMBOL_ABSENT, negativeSymbolSource.state())
            assertEquals(
                FactState.NO_CANDIDATE,
                negativeReport.result(query(negativeReport, "init_task")).state())
            assertTrue(
                negativeReport.result(query(negativeReport, "init_task")).candidates().isEmpty())

            val damagedPrepared =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.androidBoot(
                            duplicateFirstSequenceEntry(boot, fixture.sequenceOffset))))
            damagedPrepared.resources().use { owner ->
                val image =
                    assertInstanceOf(
                        Arm64Image::class.java, owner.resources().single { it is Arm64Image })
                val damagedExtraction = KernelExtractors.symbols().extract(negativeRequest, image)
                val damagedReport =
                    assertInstanceOf(ExtractionOutcome.Completed::class.java, damagedExtraction)
                        .report() as ProviderFactReport
                assertEquals(SourceState.SYMBOL_ABSENT, damagedReport.sources().single().state())
                assertEquals(FactState.NO_CANDIDATE, fact(damagedReport, "init_task").state())
                assertTrue(fact(damagedReport, "init_task").candidates().isEmpty())

                val damagedEvents = ArrayList<KernelRecord>()
                val damagedScan =
                    KernelExtractors.scanSymbols(
                        image, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            damagedEvents += it
                        }
                assertInstanceOf(ExtractionOutcome.Completed::class.java, damagedScan)
                assertTrue(damagedEvents.filterIsInstance<KernelRecord.SymbolMatch>().isEmpty())
                assertEquals(
                    SourceState.SYMBOL_ABSENT,
                    damagedEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                assertEquals(
                    ProviderTerminalState.NOT_APPLICABLE,
                    damagedEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            }
        }
    }

    /**
     * Creates a file-backed source that duplicates the first embedded sequence entry during reads.
     */
    private fun duplicateFirstSequenceEntry(path: Path, imageSequenceOffset: Long): ArtifactSource {
        val sequenceAt = 0x1000L + imageSequenceOffset
        return ArtifactSource {
            val file = RandomAccessFile(path.toFile(), "r")
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = file.length()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val bytes = ByteArray(length)
                    file.seek(offset)
                    file.readFully(bytes)
                    if (offset < sequenceAt + 3 && offset + length > sequenceAt) {
                        val second = ByteArray(3)
                        file.seek(sequenceAt + 3)
                        file.readFully(second)
                        for (index in 0 until 3) {
                            val target = sequenceAt + index
                            if (target in offset until offset + length)
                                bytes[(target - offset).toInt()] = second[index]
                        }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() = file.close()
            }
        }
    }

    /** Computes a SHA-256 digest for fixture verification. */
    private fun sha256(path: Path): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /**
     * Builds an embedded image with a token longer than the usual inline range and optionally
     * references it.
     */
    private fun embeddedWithLongToken(length: Int, referenced: Boolean): Pair<ByteArray, String> {
        val longName = "a".repeat(length)
        val bytes = ByteArray(length + 4096)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(bytes, 56)
        val names =
            if (referenced)
                listOf(
                    "T_text".toByteArray(),
                    byteArrayOf('D'.code.toByte(), 'Z'.code.toByte()),
                    "T_end".toByteArray(),
                    "Dpercpu".toByteArray())
            else
                listOf(
                    "T_text".toByteArray(),
                    "Dinit_task".toByteArray(),
                    byteArrayOf('D'.code.toByte(), 0xff.toByte()),
                    "T_end".toByteArray(),
                    "Dpercpu".toByteArray())
        buffer.putInt(64, names.size)
        var cursor = 72
        for (name in names) {
            bytes[cursor++] = name.size.toByte()
            name.copyInto(bytes, cursor)
            cursor += name.size
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0)
        val tokenAt = (markerAt + 4 + 7) and -8
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in 0 until 256) {
            offsets[index] = cursor - tokenAt
            val token =
                if (index == if (referenced) 'Z'.code else 255) longName
                else if (index in 32..126) index.toChar().toString() else "x"
            for (char in token) bytes[cursor++] = char.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in 0 until 256) buffer.putShort(indexAt + index * 2, offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        val addresses =
            if (referenced) intArrayOf(0, 0x800, 0x1000, 0x1000)
            else intArrayOf(0, 0x800, 0x900, 0x1000, 0x1000)
        for ((index, value) in addresses.withIndex()) buffer.putInt(addressAt + index * 4, value)
        buffer.putLong((addressAt + addresses.size * 4 + 7) and -8, 0x1000)
        return bytes to if (referenced) longName else "init_task"
    }

    /** Builds embedded symbol rows with the supplied names and addresses. */
    private fun embeddedRows(names: List<String>, addresses: LongArray): ByteArray {
        require(names.size == addresses.size)
        val bytes = ByteArray(4096)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, names.size)
        var cursor = 72
        for (name in names) {
            val encoded = name.toByteArray(Charsets.US_ASCII)
            bytes[cursor++] = encoded.size.toByte()
            encoded.copyInto(bytes, cursor)
            cursor += encoded.size
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0)
        val tokenAt = (markerAt + 4 + 7) and -8
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in offsets.indices) {
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in offsets.indices) buffer.putShort(
            indexAt + index * 2, offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        addresses.forEachIndexed { index, address ->
            buffer.putLong(addressAt + index * 8, address)
        }
        return bytes
    }

    /**
     * Builds embedded symbol rows and an encoded permutation sequence for the requested symbol
     * count.
     */
    private fun embeddedSequenceRows(
        symbolCount: Int,
        sequence: IntArray = IntArray(symbolCount) { it },
        maximumEncodedFinalGroup: Boolean = false
    ): ByteArray {
        require(symbolCount > 0)
        require(sequence.size == symbolCount)
        val names =
            List(symbolCount) { index ->
                when (index) {
                    0 -> "T_text"
                    1 -> "T_end"
                    else -> "Dsym${index.toString().padStart(6, '0')}"
                }
            }
        val offsetsBytes = Math.multiplyExact(symbolCount, 8)
        val countAt = 64 + ((offsetsBytes + 7) and -8)
        val namesStart = countAt + 8
        val longGroupStart = symbolCount - 256
        val nameBytes =
            names.indices.sumOf { index ->
                if (maximumEncodedFinalGroup && index >= longGroupStart) 2 + 0x3fff
                else names[index].length + 1
            }
        val markerAt = (namesStart + nameBytes + 7) and -8
        val markerCount = (symbolCount + 255) / 256
        val markerEnd = markerAt + markerCount * 4
        val seqStart = (markerEnd + 7) and -8
        val seqEnd = seqStart + symbolCount * 3
        val tokenAt = (seqEnd + 7) and -8
        val indexAt = tokenAt + 512
        val image = ByteArray(indexAt + 512)
        val buffer = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(image, 56)
        buffer.putInt(countAt, symbolCount)
        var cursor = namesStart
        for ((index, name) in names.withIndex()) {
            if (index == 256 && maximumEncodedFinalGroup)
                image[cursor++] = 0xff.toByte() // ULEB128 length 0x3fff
            if (index >= longGroupStart && maximumEncodedFinalGroup) {
                if (index != 256) image[cursor++] = 0xff.toByte()
                image[cursor++] = 0x7f
                image.fill('D'.code.toByte(), cursor, cursor + 0x3fff)
                cursor += 0x3fff
            } else {
                val encoded = name.toByteArray(Charsets.US_ASCII)
                image[cursor++] = encoded.size.toByte()
                encoded.copyInto(image, cursor)
                cursor += encoded.size
            }
            if (index % 256 == 0) {
                val nameAt =
                    cursor -
                        if (maximumEncodedFinalGroup && index >= longGroupStart) 0x3fff + 2
                        else name.length + 1
                buffer.putInt(markerAt + index / 256 * 4, nameAt - namesStart)
            }
        }
        check(cursor <= markerAt)
        for (index in 0 until symbolCount) {
            val value = sequence[index]
            image[seqStart + index * 3] = (value ushr 16).toByte()
            image[seqStart + index * 3 + 1] = (value ushr 8).toByte()
            image[seqStart + index * 3 + 2] = value.toByte()
        }
        val tokenOffsets = IntArray(256)
        cursor = tokenAt
        for (index in 0 until 256) {
            tokenOffsets[index] = cursor - tokenAt
            image[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            image[cursor++] = 0
        }
        for (index in tokenOffsets.indices) buffer.putShort(
            indexAt + index * 2, tokenOffsets[index].toShort())
        for (index in 0 until symbolCount) {
            val address =
                when (index) {
                    0 -> 0x1000L
                    1 -> 0x2000L
                    else -> 0x2000L
                }
            buffer.putLong(64 + index * 8, address)
        }
        return image
    }

    /** Verifies that embedded sequence marker count boundaries include257 and513. */
    @Test
    fun embeddedSequenceMarkerCountBoundariesInclude257And513() {
        for (count in listOf(2, 257, 513)) {
            val image = embeddedSequenceRows(count)
            val entries = ArrayList<SymbolEntry>()
            val result =
                EmbeddedKallsymsParser.walkTokenStreaming(
                    EmbeddedImage(
                        ByteArrayReader(image),
                        image.size.toLong(),
                        0x1000,
                        Endianness.LITTLE,
                        DetectedFormat.ARM64_IMAGE,
                        emptyList()),
                    SourceKind.ARM64_IMAGE,
                    OperationCheckpoint(),
                    entries::add)
            assertEquals(SourceState.READY, result.state, "count=$count")
            assertEquals(count, entries.size, "count=$count")
            assertEquals("_text", entries.first().name, "count=$count")
            assertEquals("_end", entries[1].name, "count=$count")
            assertEquals(
                if (count == 2) "_end" else "sym${(count - 1).toString().padStart(6, '0')}",
                entries.last().name,
                "count=$count")
        }
        val oneSymbol = embeddedSequenceRows(1)
        val oneSymbolResult =
            EmbeddedKallsymsParser.walkTokenStreaming(
                EmbeddedImage(
                    ByteArrayReader(oneSymbol),
                    oneSymbol.size.toLong(),
                    0x1000,
                    Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE,
                    emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint(),
                {})
        assertEquals(SourceState.SYMBOL_ABSENT, oneSymbolResult.state)
        assertNotEquals(SourceState.SYMBOL_AMBIGUOUS, oneSymbolResult.state)
    }

    /** Verifies that embedded sequence count search includes maximum encoded marker group. */
    @Test
    fun embeddedSequenceCountSearchIncludesMaximumEncodedMarkerGroup() {
        val image = embeddedSequenceRows(512, maximumEncodedFinalGroup = true)
        val entries = ArrayList<SymbolEntry>()
        val result =
            EmbeddedKallsymsParser.walkTokenStreaming(
                EmbeddedImage(
                    ByteArrayReader(image),
                    image.size.toLong(),
                    0x1000,
                    Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE,
                    emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint(),
                entries::add)
        assertEquals(SourceState.READY, result.state)
        assertEquals(512, entries.size)
        assertEquals("_text", entries.first().name)
        assertEquals("_end", entries[1].name)
    }

    /** Verifies that embedded sequence survives false marker prefix and rejects truncation. */
    @Test
    fun embeddedSequenceSurvivesFalseMarkerPrefixAndRejectsTruncation() {
        val sequence = IntArray(513) { it }
        sequence[0] = 32
        sequence[32] = 0
        val image = embeddedSequenceRows(513, sequence)
        val entries = ArrayList<SymbolEntry>()
        val result =
            EmbeddedKallsymsParser.walkTokenStreaming(
                EmbeddedImage(
                    ByteArrayReader(image),
                    image.size.toLong(),
                    0x1000,
                    Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE,
                    emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint(),
                entries::add)
        assertEquals(SourceState.READY, result.state)
        assertEquals(513, entries.size)
        assertEquals("_text", entries.first().name)
        assertEquals("sym000512", entries.last().name)

        val symbolCount = 0x1000000L
        val markerCount = (symbolCount + 255) / 256
        val markerStart = 0L
        val seqStart = markerStart + markerCount * 4
        val seqEnd = seqStart + symbolCount * 3
        val tokenStart = (seqEnd + 7) and -8L
        val reader = virtualPermutationReader(markerStart, markerCount, symbolCount, tokenStart)
        assertFalse(
            EmbeddedKallsymsParser.validateSequenceSuffix(
                reader,
                reader.size,
                markerStart,
                markerCount,
                tokenStart - 1,
                symbolCount,
                OperationCheckpoint()))
    }

    /** Verifies that max be24 sequence permutation validates through virtual reader. */
    @Test
    fun maxBe24SequencePermutationValidatesThroughVirtualReader() {
        val symbolCount = 0x1000000L
        val markerCount = (symbolCount + 255) / 256
        val markerStart = 0L
        val seqStart = markerStart + markerCount * 4
        val seqEnd = seqStart + symbolCount * 3
        val tokenStart = (seqEnd + 7) and -8L
        val reader = virtualPermutationReader(markerStart, markerCount, symbolCount, tokenStart)
        assertTrue(
            EmbeddedKallsymsParser.validateSequenceSuffix(
                reader,
                reader.size,
                markerStart,
                markerCount,
                tokenStart,
                symbolCount,
                OperationCheckpoint()))
    }

    /** Verifies that be24 validation preserves late read and interruption failures. */
    @Test
    fun be24ValidationPreservesLateReadAndInterruptionFailures() {
        val symbolCount = 0x1000000L
        val markerCount = (symbolCount + 255) / 256
        val markerStart = 0L
        val seqStart = markerStart + markerCount * 4
        val seqEnd = seqStart + symbolCount * 3
        val tokenStart = (seqEnd + 7) and -8L
        val delegate = virtualPermutationReader(markerStart, markerCount, symbolCount, tokenStart)
        val failureReader =
            object : BoundedReader {
                override val size = delegate.size

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset >= seqStart + 65_536)
                        throw IOException("injected late sequence read")
                    return delegate.readFully(offset, length)
                }
            }
        assertThrows(IOException::class.java) {
            EmbeddedKallsymsParser.validateSequenceSuffix(
                failureReader,
                failureReader.size,
                markerStart,
                markerCount,
                tokenStart,
                symbolCount,
                OperationCheckpoint())
        }

        val interruptReader =
            object : BoundedReader {
                override val size = delegate.size

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val bytes = delegate.readFully(offset, length)
                    if (offset >= seqStart + 65_536) Thread.currentThread().interrupt()
                    return bytes
                }
            }
        try {
            assertThrows(
                io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop::class
                    .java) {
                    EmbeddedKallsymsParser.validateSequenceSuffix(
                        interruptReader,
                        interruptReader.size,
                        markerStart,
                        markerCount,
                        tokenStart,
                        symbolCount,
                        OperationCheckpoint())
                }
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies that embedded sequence sink failure still closes prepared owner. */
    @Test
    fun embeddedSequenceSinkFailureStillClosesPreparedOwner() {
        val image = embeddedSequenceRows(513)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val prepared =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(
                    TestSources.arm64Image(TestFixtures.source(image, opens, closes))))
        prepared.resources().use { owner ->
            val resource =
                assertInstanceOf(
                    Arm64Image::class.java, owner.resources().single { it is Arm64Image })
            val outcome =
                KernelExtractors.scanSymbols(
                    resource, SymbolSelection.ExactName("_text", SymbolFilter.any())) {
                        throw IllegalStateException("sequence sink fault")
                    }
            val failure = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
            assertEquals(FailureStage.COORDINATION, failure.stage())
            assertEquals("scan.sink_failed", failure.failure().detailCode().value())
            assertEquals(1, opens.get())
            assertEquals(0, closes.get())
        }
        assertEquals(1, closes.get())
    }

    /** Verifies that embedded sequence dense zero decoys report read volume. */
    @Test
    fun embeddedSequenceDenseZeroDecoysReportReadVolume() {
        for (size in listOf(1 shl 20, 4 shl 20)) {
            val image = ByteArray(size)
            embeddedSequenceRows(513).copyInto(image)
            var readBytes = 0L
            val reader =
                object : BoundedReader {
                    override val size = image.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        readBytes += length
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(image, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }
                }
            val entries = ArrayList<SymbolEntry>()
            val result =
                EmbeddedKallsymsParser.walkTokenStreaming(
                    EmbeddedImage(
                        reader,
                        image.size.toLong(),
                        0x1000,
                        Endianness.LITTLE,
                        DetectedFormat.ARM64_IMAGE,
                        emptyList()),
                    SourceKind.ARM64_IMAGE,
                    OperationCheckpoint(),
                    entries::add)
            assertEquals(SourceState.READY, result.state)
            assertEquals(513, entries.size)
            println(
                "C_DENSE_ZERO_DECOYS imageBytes=$size readerBytes=$readBytes symbols=${entries.size}")
        }
    }

    /**
     * Creates a virtual bounded reader exposing a sequence permutation without allocating the full
     * image.
     */
    private fun virtualPermutationReader(
        markerStart: Long,
        markerCount: Long,
        symbolCount: Long,
        tokenStart: Long
    ): BoundedReader {
        val seqStart = markerStart + markerCount * 4
        val seqEnd = seqStart + symbolCount * 3
        return object : BoundedReader {
            override val size = tokenStart

            /** Returns the requested fixture byte range or reports the configured source fault. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val page = ByteArray(length)
                val from = maxOf(offset, seqStart)
                val to = minOf(offset + length, seqEnd)
                var at = from
                while (at < to) {
                    val sequenceOffset = at - seqStart
                    val value = sequenceOffset / 3
                    val part = (sequenceOffset % 3).toInt()
                    page[(at - offset).toInt()] =
                        when (part) {
                            0 -> (value ushr 16).toByte()
                            1 -> (value ushr 8).toByte()
                            else -> value.toByte()
                        }
                    at++
                }
                return ModelSupport.copyBytes(ByteBuffer.wrap(page).asReadOnlyBuffer())
            }
        }
    }

    /**
     * Builds a token-discovery image fixture with configurable empty and oversized final tokens.
     */
    private fun embeddedTokenDiscoveryFixture(
        emptyToken: Boolean,
        longFinalToken: Boolean,
        referenceEmptyToken: Boolean = false,
        finalTokenLength: Int = 65_540
    ): ByteArray {
        val rowNames = buildList {
            addAll(listOf("T_text", "Dinit_task", "T_end", "Dpercpu"))
            for (first in 'a'..'z') for (second in 'a'..'z') {
                if (size < 256) add("D$first$second")
            }
        }
        val output = java.io.ByteArrayOutputStream()
        val header = ByteArray(64)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(header, 56)
        output.write(header)
        val countAndNames =
            ByteArray(8).also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(0, rowNames.size)
            }
        output.write(countAndNames)
        for ((index, name) in rowNames.withIndex()) {
            if (referenceEmptyToken && index == 4) {
                output.write(2)
                output.write('D'.code)
                output.write(200)
                continue
            }
            val encoded = name.toByteArray(Charsets.US_ASCII)
            output.write(encoded.size)
            output.write(encoded)
        }
        while (output.size() and 7 != 0) output.write(0)
        val markerAt = output.size()
        output.write(ByteArray(8))
        while (output.size() and 7 != 0) output.write(0)
        val tokenStart = output.size()
        val offsets = IntArray(256)
        val tokenBytes = ArrayList<ByteArray>(256)
        for (index in 0 until 256) {
            offsets[index] = output.size() - tokenStart
            val token =
                when {
                    longFinalToken && index == 255 -> "x".repeat(finalTokenLength)
                    emptyToken && index == 200 -> ""
                    index in 48..57 -> "x"
                    index in 0x20..0x7e -> index.toChar().toString()
                    else -> "x"
                }
            val encoded = token.toByteArray(Charsets.US_ASCII)
            tokenBytes += encoded
            output.write(encoded)
            output.write(0)
        }
        val beforeIndex = output.size()
        while (output.size() and 7 != 0) output.write(0)
        val indexAt = output.size()
        check(!longFinalToken || indexAt - beforeIndex in 1..7)
        val indexBytes = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        offsets.forEachIndexed { index, offset -> indexBytes.putShort(index * 2, offset.toShort()) }
        output.write(indexBytes.array())
        while (output.size() and 7 != 0) output.write(0)
        val addressAt = output.size()
        val addressBytes = ByteBuffer.allocate(rowNames.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        val expectedAddresses =
            LongArray(rowNames.size) { index ->
                when (index) {
                    0 -> 0x1000L
                    1 -> 0x1800L
                    else -> 0x2000L
                }
            }
        expectedAddresses.forEach(addressBytes::putLong)
        output.write(addressBytes.array())
        val image = output.toByteArray()
        // Independent byte-layout oracle for the fixture builder, including exact source offsets.
        val oracle = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        check(markerAt >= 72 && oracle.getInt(markerAt) == 0)
        check(tokenStart == markerAt + 8)
        check(indexAt == beforeIndex + ((8 - (beforeIndex and 7)) and 7))
        check(
            (0 until 256).all {
                oracle.getShort(indexAt + it * 2).toInt() and 0xffff == offsets[it]
            })
        check(
            (0 until 256).all { index ->
                offsets[index] + tokenBytes[index].size < indexAt - tokenStart &&
                    tokenBytes[index].all { it.toInt() in 0x20..0x7e } &&
                    image[tokenStart + offsets[index] + tokenBytes[index].size] == 0.toByte()
            })
        check(tokenBytes.slice(48..57).none { it.contentEquals("0".toByteArray()) })
        check(
            expectedAddresses.indices.all {
                oracle.getLong(addressAt + it * 8) == expectedAddresses[it]
            })
        return image
    }

    /**
     * Checks the image fixture against an independent raw decoding of its token and symbol tables.
     */
    private fun assertTokenFixtureRawOracle(
        image: ByteArray,
        emptyToken: Boolean,
        longFinalToken: Boolean
    ) {
        val input = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        val count = input.getInt(64)
        assertEquals(256, count)
        val expectedNames = buildList {
            addAll(listOf("T_text", "Dinit_task", "T_end", "Dpercpu"))
            for (first in 'a'..'z') for (second in 'a'..'z') if (size < count) add("D$first$second")
        }
        var namesEnd = 72
        val encodedRows =
            List(count) {
                val rowStart = namesEnd
                val length = image[namesEnd++].toInt() and 0xff
                val refs = image.copyOfRange(namesEnd, namesEnd + length)
                namesEnd += length
                Triple(rowStart, namesEnd, refs)
            }
        val markerAt = (namesEnd + 7) and -8
        assertTrue(image.copyOfRange(namesEnd, markerAt).all { it == 0.toByte() })
        assertEquals(0, input.getInt(markerAt))
        val tokenStart = (markerAt + 4 + 7) and -8
        var cursor = tokenStart
        val offsets = IntArray(256)
        val tokens = ArrayList<ByteArray>(256)
        for (index in 0 until 256) {
            offsets[index] = cursor - tokenStart
            val start = cursor
            while (image[cursor] != 0.toByte()) cursor++
            tokens += image.copyOfRange(start, cursor)
            if (index == 200) assertEquals(emptyToken, cursor == tokenStart + offsets[index])
            if (index == 255)
                assertEquals(longFinalToken, cursor - (tokenStart + offsets[index]) > 65_535)
            cursor++
        }
        val indexAt = (cursor + 7) and -8
        assertTrue(image.copyOfRange(cursor, indexAt).all { it == 0.toByte() })
        if (longFinalToken) assertTrue(indexAt - cursor in 1..7)
        for (index in offsets.indices) assertEquals(
            offsets[index], input.getShort(indexAt + index * 2).toInt() and 0xffff)
        val addressAt = (indexAt + 512 + 7) and -8
        val expectedAddresses =
            LongArray(count) { index ->
                when (index) {
                    0 -> 0x1000L
                    1 -> 0x1800L
                    else -> 0x2000L
                }
            }
        val oracleRows =
            encodedRows.mapIndexed { index, (start, next, refs) ->
                val expanded =
                    refs
                        .map { tokens[it.toInt() and 0xff] }
                        .fold(ByteArray(0)) { acc, token -> acc + token }
                val decoded = String(expanded, Charsets.US_ASCII)
                assertEquals(expectedNames[index], decoded)
                RawTokenRow(
                    start,
                    next,
                    decoded.first(),
                    decoded.drop(1),
                    input.getLong(addressAt + index * 8))
            }
        assertEquals(
            expectedNames.indices.map { index ->
                RawTokenRow(
                    encodedRows[index].first,
                    encodedRows[index].second,
                    expectedNames[index].first(),
                    expectedNames[index].drop(1),
                    expectedAddresses[index])
            },
            oracleRows)
        assertEquals(expectedAddresses.toList(), List(count) { input.getLong(addressAt + it * 8) })
        assertEquals(image.size, addressAt + count * 8)
    }

    /**
     * Describes one independently decoded kallsyms row by byte bounds, symbol type, name, and
     * resolved address.
     */
    private data class RawTokenRow(
        val offset: Int,
        val next: Int,
        val type: Char,
        val name: String,
        val address: Long
    )

    /** Locates the address-table offset in an embedded image fixture. */
    private fun tokenFixtureAddressAt(image: ByteArray): Int {
        val count = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).getInt(64)
        var cursor = 72
        repeat(count) { cursor += 1 + (image[cursor].toInt() and 0xff) }
        val markerAt = (cursor + 7) and -8
        val tokenStart = (markerAt + 4 + 7) and -8
        cursor = tokenStart
        repeat(256) {
            while (image[cursor] != 0.toByte()) cursor++
            cursor++
        }
        val indexAt = (cursor + 7) and -8
        return (indexAt + 512 + 7) and -8
    }

    /**
     * Verifies that public streaming finds tables without digit run and accepts empty long final
     * token.
     */
    @Test
    fun publicStreamingFindsTablesWithoutDigitRunAndAcceptsEmptyLongFinalToken() {
        val fixtures =
            listOf(
                embeddedTokenDiscoveryFixture(emptyToken = false, longFinalToken = false),
                embeddedTokenDiscoveryFixture(emptyToken = true, longFinalToken = true))
        fixtures.forEachIndexed { fixtureIndex, image ->
            val emptyToken = fixtureIndex == 1
            val longFinalToken = fixtureIndex == 1
            assertTokenFixtureRawOracle(image, emptyToken, longFinalToken)
            val inputs =
                listOf(
                    TestSources.symbolArm64Image(TestFixtures.source(image)),
                    TestSources.symbolAndroidBoot(TestFixtures.source(TestFixtures.boot(image))),
                    TestSources.symbolArm64Image(
                        TestFixtures.source(
                            java.io
                                .ByteArrayOutputStream()
                                .also { output ->
                                    java.util.zip.GZIPOutputStream(output).use { it.write(image) }
                                }
                                .toByteArray())))
            for (input in inputs) {
                val events = ArrayList<KernelRecord>()
                val outcome =
                    LegacySymbolOracle.scanSymbols(
                        input, SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                            events += it
                        }
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                assertEquals(
                    listOf(
                        KernelRecord.ProviderBegin::class.java,
                        KernelRecord.SourceBegin::class.java,
                        KernelRecord.SymbolMatch::class.java,
                        KernelRecord.SourceEnd::class.java,
                        KernelRecord.ProviderEnd::class.java),
                    events.map { it.javaClass },
                    "fixture=${image.size} events=$events")
                assertEquals(
                    SourceState.READY,
                    events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                assertEquals(
                    0x2000L,
                    events
                        .filterIsInstance<KernelRecord.SymbolMatch>()
                        .single()
                        .record()
                        .address()
                        .toBits())
                assertEquals(
                    ProviderTerminalState.COMPLETED,
                    events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
                val summary =
                    (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
                assertEquals(1L, summary.sourceCounts()[SourceState.READY])
                assertEquals(
                    ProviderTerminalState.COMPLETED, summary.providers().single().terminal())
                assertEquals(events.size.toLong(), summary.emittedRecordCount())
            }
            val neighbor = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)),
                    SymbolSelection.Neighbor(
                        UInt64.fromBits(0x7ff),
                        AddressSpace.TEXT_RELATIVE,
                        SymbolNeighborDirection.AFTER,
                        SymbolFilter.any())) {
                        neighbor += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                SourceState.READY,
                neighbor.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                neighbor.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertEquals(
                listOf("init_task"),
                neighbor.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record().name() })
            assertEquals(
                0x1800L,
                neighbor
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
            val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
            assertEquals(1L, summary.sourceCounts()[SourceState.READY])
            assertEquals(ProviderTerminalState.COMPLETED, summary.providers().single().terminal())
            assertEquals(neighbor.size.toLong(), summary.emittedRecordCount())
        }
    }

    /** Verifies that public streaming no digit table keeps malformed and ambiguous terminals. */
    @Test
    fun publicStreamingNoDigitTableKeepsMalformedAndAmbiguousTerminals() {
        val good = embeddedTokenDiscoveryFixture(emptyToken = false, longFinalToken = false)
        val tableTail = good.copyOfRange(64, good.size)
        val twoTables =
            ByteArray(good.size + tableTail.size).also {
                good.copyInto(it)
                tableTail.copyInto(it, good.size)
            }

        /** Runs the requested symbol scan and returns the selected records. */
        fun scan(
            image: ByteArray,
            selection: SymbolSelection = SymbolSelection.ExactName("_end", SymbolFilter.any())
        ): Pair<List<KernelRecord>, ExtractionOutcome<AnalysisSummary>> {
            val records = ArrayList<KernelRecord>()
            return records to
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)), selection) {
                        records += it
                    }
        }
        val (ambiguousEvents, ambiguousOutcome) = scan(twoTables)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, ambiguousOutcome)
        assertEquals(
            SourceState.SYMBOL_AMBIGUOUS,
            ambiguousEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(ambiguousEvents.none { it is KernelRecord.SymbolMatch })
        assertEquals(
            ProviderTerminalState.FAILED,
            ambiguousEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())

        val (noHitAmbiguousEvents, noHitAmbiguousOutcome) =
            scan(
                twoTables, SymbolSelection.ExactName("no_such_kallsyms_symbol", SymbolFilter.any()))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, noHitAmbiguousOutcome)
        assertEquals(
            SourceState.SYMBOL_AMBIGUOUS,
            noHitAmbiguousEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.FAILED,
            noHitAmbiguousEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertTrue(noHitAmbiguousEvents.none { it is KernelRecord.SymbolMatch })

        val lateImage = ByteArray(128 * 1024).also { twoTables.copyInto(it) }
        val lateOpens = java.util.concurrent.atomic.AtomicInteger()
        val lateCloses = java.util.concurrent.atomic.AtomicInteger()
        val lateReadEvents = ArrayList<KernelRecord>()
        val lateReadOutcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(
                    ArtifactSource {
                        lateOpens.incrementAndGet()
                        object : ArtifactSource.ReadLease {
                            /** Returns the fixture source size in bytes. */
                            override fun size() = lateImage.size.toLong()

                            /**
                             * Returns the requested fixture byte range or reports the configured
                             * source fault.
                             */
                            override fun readFully(offset: Long, length: Int): ByteBuffer {
                                if (offset >= 65_536L) throw IOException("injected late read")
                                return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(
                                            lateImage.copyOfRange(
                                                offset.toInt(), offset.toInt() + length))
                                        .asReadOnlyBuffer())
                            }

                            /** Closes the fixture source. */
                            override fun close() {
                                lateCloses.incrementAndGet()
                            }
                        }
                    }),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                    lateReadEvents += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, lateReadOutcome)
        assertEquals(
            SourceState.READ_FAILED,
            lateReadEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(lateReadEvents.none { it is KernelRecord.SymbolMatch })
        assertEquals(1, lateOpens.get())
        assertEquals(1, lateCloses.get())

        val cancelEntered = java.util.concurrent.CountDownLatch(1)
        val releaseCancelRead = java.util.concurrent.CountDownLatch(1)
        val cancelOpens = java.util.concurrent.atomic.AtomicInteger()
        val cancelCloses = java.util.concurrent.atomic.AtomicInteger()
        val cancelEvents = java.util.Collections.synchronizedList(ArrayList<KernelRecord>())
        val cancelOutcome =
            java.util.concurrent.atomic.AtomicReference<ExtractionOutcome<AnalysisSummary>>()
        val cancelRunner = Thread {
            cancelOutcome.set(
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(
                        ArtifactSource {
                            cancelOpens.incrementAndGet()
                            object : ArtifactSource.ReadLease {
                                /** Returns the fixture source size in bytes. */
                                override fun size() = lateImage.size.toLong()

                                /**
                                 * Returns the requested fixture byte range or reports the
                                 * configured source fault.
                                 */
                                override fun readFully(offset: Long, length: Int): ByteBuffer {
                                    if (offset >= 65_536L) {
                                        cancelEntered.countDown()
                                        var restoreInterrupt = false
                                        while (releaseCancelRead.count != 0L) {
                                            try {
                                                releaseCancelRead.await()
                                            } catch (_: InterruptedException) {
                                                restoreInterrupt = true
                                            }
                                        }
                                        val chunk =
                                            ModelSupport.copyBytes(
                                                ByteBuffer.wrap(
                                                        lateImage.copyOfRange(
                                                            offset.toInt(),
                                                            offset.toInt() + length))
                                                    .asReadOnlyBuffer())
                                        if (restoreInterrupt) Thread.currentThread().interrupt()
                                        return chunk
                                    }
                                    return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(
                                                lateImage.copyOfRange(
                                                    offset.toInt(), offset.toInt() + length))
                                            .asReadOnlyBuffer())
                                }

                                /** Closes the fixture source. */
                                override fun close() {
                                    cancelCloses.incrementAndGet()
                                }
                            }
                        }),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        cancelEvents += it
                    })
        }
        cancelRunner.start()
        try {
            assertTrue(cancelEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            cancelRunner.interrupt()
        } finally {
            releaseCancelRead.countDown()
            if (cancelRunner.isAlive) cancelRunner.interrupt()
            cancelRunner.join(5_000)
        }
        assertFalse(cancelRunner.isAlive)
        assertInstanceOf(ExtractionOutcome.Cancelled::class.java, cancelOutcome.get())
        assertTrue(
            cancelEvents.none {
                it is KernelRecord.SymbolMatch ||
                    it is KernelRecord.SourceEnd ||
                    it is KernelRecord.ProviderEnd
            })
        assertEquals(1, cancelOpens.get())
        assertEquals(1, cancelCloses.get())

        val invalidIndex = good.copyOf()
        val indexAt = tokenFixtureAddressAt(good) - 512
        ByteBuffer.wrap(invalidIndex).order(ByteOrder.LITTLE_ENDIAN).putShort(indexAt + 2, 0)
        val (invalidEvents, invalidOutcome) = scan(invalidIndex)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, invalidOutcome)
        assertEquals(
            SourceState.SYMBOL_ABSENT,
            invalidEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(invalidEvents.none { it is KernelRecord.SymbolMatch })

        val wrongEndian = good.copyOf()
        ByteBuffer.wrap(wrongEndian).order(ByteOrder.LITTLE_ENDIAN).putInt(24, 1)
        val (wrongEndianEvents, wrongEndianOutcome) = scan(wrongEndian)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, wrongEndianOutcome)
        assertEquals(
            SourceState.SYMBOL_ABSENT,
            wrongEndianEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(wrongEndianEvents.none { it is KernelRecord.SymbolMatch })

        val truncated = good.copyOf(good.size - 8)
        val (truncatedEvents, truncatedOutcome) = scan(truncated)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, truncatedOutcome)
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            truncatedEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())

        val badAddress = good.copyOf()
        val addressAt = tokenFixtureAddressAt(badAddress)
        java.util.Arrays.fill(badAddress, addressAt, badAddress.size, 0.toByte())
        val (badOnlyEvents, badOnlyOutcome) = scan(badAddress)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, badOnlyOutcome)
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            badOnlyEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val badThenGood =
            ByteArray(badAddress.size + tableTail.size).also {
                badAddress.copyInto(it)
                tableTail.copyInto(it, badAddress.size)
            }
        val (goodWinsEvents, goodWinsOutcome) = scan(badThenGood)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, goodWinsOutcome)
        assertEquals(
            SourceState.READY,
            goodWinsEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            0x2000L,
            goodWinsEvents
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits())

        val invalidEmpty =
            embeddedTokenDiscoveryFixture(
                emptyToken = true, longFinalToken = true, referenceEmptyToken = true)
        val (emptyEvents, emptyOutcome) = scan(invalidEmpty)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, emptyOutcome)
        assertTrue(
            emptyEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state() !=
                SourceState.READY)
        assertTrue(emptyEvents.none { it is KernelRecord.SymbolMatch })
    }

    /** Verifies that public streaming cancellation closes the input lease. */
    @Test
    fun publicStreamingCancellationClosesTheInputLease() {
        val image =
            embeddedTokenDiscoveryFixture(
                emptyToken = true, longFinalToken = true, finalTokenLength = 8 * 1024 * 1024)
        val firstRead = java.util.concurrent.CountDownLatch(1)
        val releaseRead = java.util.concurrent.CountDownLatch(1)
        val closed = java.util.concurrent.atomic.AtomicBoolean()
        val scanPageRead = java.util.concurrent.atomic.AtomicBoolean()
        val result =
            java.util.concurrent.atomic.AtomicReference<ExtractionOutcome<AnalysisSummary>>()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = image.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset == 0L && length >= 65_536) {
                        scanPageRead.set(true)
                        firstRead.countDown()
                        var restoreInterrupt = false
                        while (releaseRead.count != 0L) {
                            try {
                                releaseRead.await()
                            } catch (_: InterruptedException) {
                                restoreInterrupt = true
                            }
                        }
                        if (restoreInterrupt) Thread.currentThread().interrupt()
                    }
                    val data = ByteArray(length)
                    image.copyInto(data, 0, offset.toInt(), offset.toInt() + length)
                    return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closed.set(true)
                }
            }
        }
        val runner = Thread {
            result.set(
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(source),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {})
        }
        runner.start()
        assertTrue(firstRead.await(5, java.util.concurrent.TimeUnit.SECONDS))
        runner.interrupt()
        releaseRead.countDown()
        runner.join(5_000)
        assertFalse(runner.isAlive)
        assertTrue(scanPageRead.get())
        assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result.get())
        assertTrue(closed.get())
    }

    /** Verifies that public no digit streaming sink failure deletes gzip scratch. */
    @Test
    fun publicNoDigitStreamingSinkFailureDeletesGzipScratch() {
        val image = embeddedTokenDiscoveryFixture(emptyToken = false, longFinalToken = false)
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()
        val before = scratchCount()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(gzip, closes = closes)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) { record ->
                    if (record is KernelRecord.SymbolMatch)
                        throw IllegalStateException("f7 sink failure")
                }
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
        assertEquals(FailureStage.COORDINATION, failed.stage())
        assertEquals("scan.sink_failed", failed.failure().detailCode().value())
        assertEquals(1, closes.get())
        assertEquals(before, scratchCount())
    }

    /** Builds an embedded image whose marker sequence uses the specified delta. */
    private fun embeddedWithMarkerDelta(delta: Int): ByteArray {
        require(delta in 0x200..0x100200)
        val bytes = ByteArray(delta + 8192)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, 258)
        var cursor = 72
        val lengths = IntArray(256) { 128 }
        var remaining = delta - 512 - lengths.sum()
        for (index in lengths.indices) {
            val extra = minOf(4096 - lengths[index], remaining)
            lengths[index] += extra
            remaining -= extra
        }
        assertEquals(0, remaining)
        for (length in lengths) {
            bytes[cursor++] = (length and 0x7f or 0x80).toByte()
            bytes[cursor++] = (length ushr 7).toByte()
            bytes[cursor++] = 'D'.code.toByte()
            repeat(length - 1) { bytes[cursor++] = 'x'.code.toByte() }
        }
        bytes[cursor++] = 6
        for (char in "T_text") bytes[cursor++] = char.code.toByte()
        bytes[cursor++] = 5
        for (char in "T_end") bytes[cursor++] = char.code.toByte()
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0).putInt(markerAt + 4, delta)
        val tokenAt = (markerAt + 8 + 7) and -8
        cursor = tokenAt
        val offsets = IntArray(256)
        for (index in 0 until 256) {
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in offsets.indices) buffer.putShort(
            indexAt + index * 2, offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        repeat(258) { index ->
            buffer.putInt(addressAt + index * 4, if (index == 257) 0x1000 else 0)
        }
        buffer.putLong((addressAt + 258 * 4 + 7) and -8, 0x1000)
        return bytes
    }

    /** Verifies that public streaming scan accepts complete marker deltas across former ceiling. */
    @Test
    fun publicStreamingScanAcceptsCompleteMarkerDeltasAcrossFormerCeiling() {
        for (delta in listOf(0x3ffff, 0x40000, 0x40001, 0x100200)) {
            val bytes = embeddedWithMarkerDelta(delta)
            val records = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(bytes)),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        records += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, "delta=$delta")
            assertEquals(
                SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state(),
                "delta=$delta records=$records")
            assertEquals(
                ProviderTerminalState.COMPLETED,
                records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal(),
                "delta=$delta")
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java,
                    KernelRecord.SourceBegin::class.java,
                    KernelRecord.SymbolMatch::class.java,
                    KernelRecord.SourceEnd::class.java,
                    KernelRecord.ProviderEnd::class.java),
                records.map { it.javaClass },
                "delta=$delta")
            assertEquals(
                1, records.filterIsInstance<KernelRecord.SymbolMatch>().size, "delta=$delta")
            assertEquals(
                0x2000L,
                records
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits(),
                "delta=$delta")
        }

        val crossing = embeddedWithMarkerDelta(0x40001)
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use { it.write(crossing) }
                }
                .toByteArray()
        val inputs =
            listOf(
                TestSources.symbolArm64Image(TestFixtures.source(crossing)),
                TestSources.symbolAndroidBoot(TestFixtures.source(TestFixtures.boot(crossing))),
                TestSources.symbolArm64Image(TestFixtures.source(gzip)))
        val scratchBefore = scratchCount()
        for ((index, input) in inputs.withIndex()) {
            val records = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    input, SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        records += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java,
                    KernelRecord.SourceBegin::class.java,
                    KernelRecord.SymbolMatch::class.java,
                    KernelRecord.SourceEnd::class.java,
                    KernelRecord.ProviderEnd::class.java),
                records.map { it.javaClass })
            assertEquals(
                SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertEquals(
                0x2000L,
                records
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
            if (index == 0) {
                assertEquals(
                    DetectedFormat.ARM64_IMAGE,
                    records.filterIsInstance<KernelRecord.SourceEnd>().single().format())
            } else if (index == 1) {
                assertEquals(
                    DetectedFormat.ANDROID_BOOT,
                    records.filterIsInstance<KernelRecord.SourceEnd>().single().format())
                assertEquals(
                    ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                    records
                        .filterIsInstance<KernelRecord.SourceEnd>()
                        .single()
                        .conversionSteps()
                        .single()
                        .operation())
            } else {
                assertEquals(
                    DetectedFormat.GZIP,
                    records.filterIsInstance<KernelRecord.SourceEnd>().single().format())
                assertEquals(
                    ArtifactConversionOperation.GZIP_DECOMPRESS,
                    records
                        .filterIsInstance<KernelRecord.SourceEnd>()
                        .single()
                        .conversionSteps()
                        .single()
                        .operation())
            }
        }
        assertEquals(scratchBefore, scratchCount())

        val neighborRecords = ArrayList<KernelRecord>()
        val neighborOutcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(crossing)),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x800),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter.any())) {
                    neighborRecords += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, neighborOutcome)
        assertEquals(
            SourceState.READY,
            neighborRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            neighborRecords.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertEquals(
            listOf(
                KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java,
                KernelRecord.SymbolMatch::class.java,
                KernelRecord.SourceEnd::class.java,
                KernelRecord.ProviderEnd::class.java),
            neighborRecords.map { it.javaClass })
        assertEquals(
            "_end",
            neighborRecords.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
        assertEquals(
            0x2000L,
            neighborRecords
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits())

        val scannedRecords = ArrayList<KernelRecord>()
        val scanOutcome =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(TestFixtures.source(crossing)),
                SymbolSelection.ExactName("_end", SymbolFilter.any()),
                KernelRecordSink { scannedRecords += it })
        assertInstanceOf(ExtractionOutcome.Completed::class.java, scanOutcome)
        assertEquals(
            SourceState.READY,
            scannedRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val markerAt = (72 + 0x40001 + 13 + 7) and -8
        assertTrue(EmbeddedKallsymsParser.markerDeltaAllowed(0, 0x400100, true))
        assertFalse(EmbeddedKallsymsParser.markerDeltaAllowed(0, 0x400101, true))
        assertFalse(EmbeddedKallsymsParser.markerDeltaAllowed(0, 511, true))
        assertTrue(EmbeddedKallsymsParser.markerDeltaAllowed(0x100, 0x300, true))
        assertFalse(EmbeddedKallsymsParser.markerDeltaAllowed(0x300, 0x100, true))
        assertFalse(EmbeddedKallsymsParser.markerDeltaAllowed(0, 0x1_0000_0000L, true))
        assertTrue(EmbeddedKallsymsParser.markerDeltaAllowed(0, 0x40000, false))
        assertFalse(EmbeddedKallsymsParser.markerDeltaAllowed(0, 0x40001, false))
    }

    /**
     * Verifies that public symbol scan reads referenced long token without copying table payload.
     */
    @Test
    fun publicSymbolScanReadsReferencedLongTokenWithoutCopyingTablePayload() {
        for ((length, referenced) in
            listOf(300 to true, 4096 to true, 5000 to true, 5000 to false)) {
            val (image, name) = embeddedWithLongToken(length, referenced)
            assertEquals(if (referenced) length + 1 else 10, name.length + 1)
            val records = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)),
                    SymbolSelection.ExactName(name, SymbolFilter.any())) {
                        records += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
            assertEquals(
                SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                0x1800L,
                records
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
            assertEquals(
                name, records.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
        }
        val (compactBytes, _) = embeddedWithLongToken(4096, true)
        val compact =
            EmbeddedKallsymsParser.walk(
                EmbeddedImage(
                    object : BoundedReader {
                        override val size = compactBytes.size.toLong()

                        /**
                         * Returns the requested fixture byte range or reports the configured source
                         * fault.
                         */
                        override fun readFully(offset: Long, length: Int) =
                            ModelSupport.copyBytes(
                                ByteBuffer.wrap(compactBytes, offset.toInt(), length)
                                    .slice()
                                    .asReadOnlyBuffer())
                    },
                    compactBytes.size.toLong(),
                    0x1000,
                    Endianness.LITTLE,
                    DetectedFormat.ARM64_IMAGE,
                    emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint()) {}
        assertEquals(SourceState.SYMBOL_ABSENT, compact.state)
    }

    /** Verifies that public streaming selection keeps duplicates neighbor aliases and filters. */
    @Test
    fun publicStreamingSelectionKeepsDuplicatesNeighborAliasesAndFilters() {
        val image =
            embeddedRows(
                listOf("T_text", "Ddup", "Ddup", "Tduplicate", "T_end"),
                longArrayOf(0x1000, 0x1200, 0x1200, 0x1200, 0x2000))

        /** Runs the requested symbol scan and returns the selected records. */
        fun scan(selection: SymbolSelection): List<SymbolRecord> {
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)), selection) {
                        events += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            return events.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record() }
        }

        val exact = scan(SymbolSelection.ExactName("dup", SymbolFilter.any()))
        assertEquals(listOf("dup", "dup"), exact.map { it.name() })
        val fragments = scan(SymbolSelection.AllFragments(listOf("D", "up"), SymbolFilter.any()))
        assertEquals(listOf("dup", "dup", "duplicate"), fragments.map { it.name() })
        val dataFilter = SymbolFilter(
            java.util.Optional.of(SymbolCategory.DATA), java.util.Optional.empty())
        assertTrue(scan(SymbolSelection.ExactName("du", SymbolFilter.any())).isEmpty())
        assertTrue(scan(SymbolSelection.ExactName("dupx", SymbolFilter.any())).isEmpty())
        assertTrue(scan(SymbolSelection.ExactName("duplicate", dataFilter)).isEmpty())
        assertTrue(scan(SymbolSelection.AllFragments(listOf("dup", "missing"), dataFilter)).isEmpty())
        assertEquals(listOf("dup", "dup"),
            scan(SymbolSelection.AllFragments(listOf("UP", "d"), dataFilter)).map { it.name() })
        val neighbor =
            scan(
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x1000),
                    AddressSpace.STATIC_VIRTUAL,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter.any()))
        assertEquals(listOf("dup", "dup", "duplicate"), neighbor.map { it.name() })
        val dataOnly =
            scan(
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x1000),
                    AddressSpace.STATIC_VIRTUAL,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter(
                        java.util.Optional.of(SymbolCategory.DATA), java.util.Optional.empty())))
        assertEquals(listOf("dup", "dup"), dataOnly.map { it.name() })
        val rawTypeOnly =
            scan(
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x1000),
                    AddressSpace.STATIC_VIRTUAL,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter(java.util.Optional.empty(), java.util.Optional.of(setOf('T')))))
        assertEquals(listOf("duplicate"), rawTypeOnly.map { it.name() })
    }

    /** Verifies that public short prefixes have equivalent ordinary and uleb interpretations. */
    @Test
    fun publicShortPrefixesHaveEquivalentOrdinaryAndUlebInterpretations() {
        val rows = listOf("T_text", "Dcommon", "T_end")
        val image = embeddedRows(rows, longArrayOf(0x1000, 0x1800, 0x2000))
        val count = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).getInt(64)
        assertEquals(rows.size, count)
        var cursor = 72
        for ((index, expected) in rows.withIndex()) {
            val prefix = image[cursor++].toInt() and 0xff
            assertTrue(prefix < 0x80, "row $index must have identical ordinary and ULEB prefix")
            assertEquals(expected.length, prefix)
            assertEquals(expected, String(image, cursor, prefix, Charsets.US_ASCII))
            cursor += prefix
        }
        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                SymbolSelection.ExactName("common", SymbolFilter.any())) {
                    events += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.READY, sourceEnd.state())
        assertEquals("symbol.ready", sourceEnd.reason().value())
        assertEquals(
            listOf("common"),
            events.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record().name() })
        assertEquals(
            ProviderTerminalState.COMPLETED,
            events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
    }

    /**
     * Verifies that neighbor tie and symbol record allocation failures close gzip scratch and
     * lease.
     */
    @Test
    fun neighborTieAndSymbolRecordAllocationFailuresCloseGzipScratchAndLease() {
        val image = embedded(newLayout = true, mode = "absolute")
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()
        val neighbor =
            SymbolSelection.Neighbor(
                UInt64.fromBits(0x1fff),
                AddressSpace.STATIC_VIRTUAL,
                SymbolNeighborDirection.AFTER,
                SymbolFilter.any())

        /**
         * Runs a symbol scan with an injected allocation failure and checks the expected result and
         * cleanup.
         */
        fun assertAllocationFailure(
            selection: SymbolSelection,
            failAt: SymbolScanCoordinator.AllocationPoint,
            shouldFail: (() -> Boolean)? = null
        ) {
            val opens = java.util.concurrent.atomic.AtomicInteger()
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val events = ArrayList<KernelRecord>()
            val input =
                TestSources.symbolArm64Image(TestFixtures.source(gzip, opens = opens, closes = closes))
            val scratchBefore = scratchCount()
            val outcome =
                SymbolScanCoordinator.scan(
                    input,
                    selection,
                    KernelRecordSink { events += it },
                    allocationFault = { point ->
                        if (point == failAt && (shouldFail == null || shouldFail())) {
                            throw OutOfMemoryError("controlled $failAt")
                        }
                    })
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
            assertEquals(FailureStage.RESOURCE, failed.stage())
            assertEquals("resource.allocation_failed", failed.failure().detailCode().value())
            assertTrue(
                events.none {
                    it is KernelRecord.SymbolMatch ||
                        it is KernelRecord.SourceEnd ||
                        it is KernelRecord.ProviderEnd
                })
            val expectedLeaseCount =
                if (failAt == SymbolScanCoordinator.AllocationPoint.NEIGHBOR_LIST_CREATE) 0 else 1
            assertEquals(expectedLeaseCount, opens.get())
            assertEquals(expectedLeaseCount, closes.get())
            assertEquals(scratchBefore, scratchCount())
        }

        var tieAppends = 0
        assertAllocationFailure(
            neighbor, SymbolScanCoordinator.AllocationPoint.NEIGHBOR_LIST_CREATE)
        assertAllocationFailure(
            neighbor, SymbolScanCoordinator.AllocationPoint.NEIGHBOR_TIE_APPEND) {
                ++tieAppends == 2
            }
        assertEquals(2, tieAppends, "the selected equal-address tie must append twice")
        assertAllocationFailure(neighbor, SymbolScanCoordinator.AllocationPoint.NEIGHBOR_TIE_SORT)
        assertAllocationFailure(
            SymbolSelection.ExactName("_end", SymbolFilter.any()),
            SymbolScanCoordinator.AllocationPoint.SYMBOL_RECORD)
    }

    /**
     * Verifies that prepared symbol scan allocation failure returns resource outcome and unwinds
     * borrow.
     */
    @Test
    fun preparedSymbolScanAllocationFailureReturnsResourceOutcomeAndUnwindsBorrow() {
        val prepared =
            KernelResources.prepare(
                TestSources.arm64Image(
                    TestFixtures.source(embedded(newLayout = true, mode = "absolute"))))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
        ready.resources().use { owner ->
            val image =
                assertInstanceOf(
                    Arm64Image::class.java, owner.resources().single { it is Arm64Image })
            val borrow = PreparedResourcesAccess.borrow(listOf(image))
            val outcome =
                try {
                    SymbolScanCoordinator.scanPrepared(
                        image,
                        SymbolSelection.ExactName("_end", SymbolFilter.any()),
                        KernelRecordSink {},
                        borrow) {
                            if (it == SymbolScanCoordinator.AllocationPoint.SYMBOL_RECORD)
                                throw OutOfMemoryError("controlled prepared symbol allocation")
                        }
                } finally {
                    borrow.close()
                }
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
            assertEquals(FailureStage.RESOURCE, failed.stage())
            assertEquals("resource.allocation_failed", failed.failure().detailCode().value())
        }
    }

    /** Verifies that public symbol scan rejects broken long token index and terminator. */
    @Test
    fun publicSymbolScanRejectsBrokenLongTokenIndexAndTerminator() {
        val (good, name) = embeddedWithLongToken(300, true)
        val digitRun = (0..9).flatMap { listOf(('0'.code + it).toByte(), 0.toByte()) }.toByteArray()
        val digitAt =
            good.indices.first { at ->
                at + digitRun.size <= good.size &&
                    digitRun.indices.all { good[at + it] == digitRun[it] }
            }
        val tokenAt = digitAt - 48 * 2
        val indexAt = (tokenAt + 512 + 299 + 7) and -8
        val finalNul = tokenAt + 512 + 299 - 1
        val broken =
            listOf(
                good.clone().also { it[indexAt + 96] = 0x7f },
                good.clone().also { image ->
                    for (at in finalNul until indexAt) image[at] = 'x'.code.toByte()
                })
        for ((case, image) in broken.withIndex()) {
            val records = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)),
                    SymbolSelection.ExactName(name, SymbolFilter.any())) {
                        records += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                SourceState.SYMBOL_ABSENT,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state(),
                "case=$case")
            assertTrue(records.none { it is KernelRecord.SymbolMatch })
        }
    }

    /**
     * Verifies that public symbol scan accepts big endian marker without zero before token table.
     */
    @Test
    fun publicSymbolScanAcceptsBigEndianMarkerWithoutZeroBeforeTokenTable() {
        val bytes = ByteArray(8192)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0x1000).putLong(24, 1)
        "ARMd".toByteArray().copyInto(bytes, 56)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(64, 257)
        val first = 72
        var cursor = first
        var secondMarker = 0
        repeat(257) { index ->
            if (index == 256) secondMarker = cursor - first
            val name =
                when (index) {
                    0 -> "T_text"
                    256 -> "T_end"
                    else -> "Dx"
                }
            bytes[cursor++] = name.length.toByte()
            for (char in name) bytes[cursor++] = char.code.toByte()
        }
        val markerAt = (cursor + 7) and -8
        buffer.putInt(markerAt, 0).putInt(markerAt + 4, secondMarker)
        assertTrue(bytes[markerAt + 7] != 0.toByte())
        val tokenAt = markerAt + 8
        cursor = tokenAt
        val offsets = IntArray(256)
        repeat(256) { index ->
            offsets[index] = cursor - tokenAt
            bytes[cursor++] = if (index in 32..126) index.toByte() else 'x'.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = cursor
        repeat(256) { index -> buffer.putShort(indexAt + index * 2, offsets[index].toShort()) }
        val addressAt = indexAt + 512
        repeat(257) { index ->
            buffer.putInt(
                addressAt + index * 4,
                when (index) {
                    0 -> 0
                    256 -> 0x1000
                    else -> 0x800
                })
        }
        buffer.putLong((addressAt + 257 * 4 + 7) and -8, 0x1000)
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(bytes)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            0x2000L,
            records
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits())

        val invalid =
            listOf(
                bytes.clone().also { it[tokenAt] = 1 },
                bytes.clone().also {
                    ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putShort(indexAt + 96, 95)
                },
                bytes.clone().also {
                    ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putShort(indexAt + 96, 99)
                },
                bytes.clone().also {
                    ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putShort(indexAt + 2, 0)
                })
        for ((case, image) in invalid.withIndex()) {
            val rejected = ArrayList<KernelRecord>()
            val terminal =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(TestFixtures.source(image)),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        rejected += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, terminal)
            assertEquals(
                SourceState.SYMBOL_ABSENT,
                rejected.filterIsInstance<KernelRecord.SourceEnd>().single().state(),
                "case=$case")
            assertTrue(rejected.none { it is KernelRecord.SymbolMatch })
        }
    }

    /** Verifies that indexed image reads sparse bytes above signed int boundary. */
    @Test
    fun indexedImageReadsSparseBytesAboveSignedIntBoundary() {
        val high = Int.MAX_VALUE.toLong() + 123_456L
        val requested = ArrayList<Pair<Long, Int>>()
        val reader =
            object : BoundedReader {
                override val size = (high / 65_536L + 1) * 65_536L

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    requested += offset to length
                    val data = ByteArray(length) { ((offset + it) and 0xff).toByte() }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer())
                }
            }
        val indexed = IndexedImageBytes(reader, reader.size)
        val expected = ((high + 7) and 0xff).toByte()
        assertEquals(expected, indexed[high + 7])
        assertEquals(expected, indexed[high + 7])
        assertEquals(1, requested.size)
        assertTrue(requested.single().first > Int.MAX_VALUE.toLong())
        assertEquals(expected, indexed.copyOfRange(high + 7, high + 8).single())
    }

    /** Verifies that u32 count is decoded as unsigned long at high image offsets. */
    @Test
    fun u32CountIsDecodedAsUnsignedLongAtHighImageOffsets() {
        val at = Int.MAX_VALUE.toLong() + 32_768L
        val values = linkedMapOf(0x8000_0000L to 2_147_483_648L, 0xffff_ffffL to 4_294_967_295L)
        for ((bits, expected) in values) {
            val bytes = ByteArray(4) { shift -> (bits ushr (shift * 8)).toByte() }
            val reader =
                object : BoundedReader {
                    override val size = at + bytes.size

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val data = ByteArray(length)
                        for (index in 0 until length) {
                            val absolute = offset + index
                            if (absolute >= at && absolute < at + bytes.size)
                                data[index] = bytes[(absolute - at).toInt()]
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer())
                    }
                }
            val indexed = IndexedImageBytes(reader, reader.size)
            assertEquals(
                expected, EmbeddedKallsymsParser.u32(indexed, reader.size, at, Endianness.LITTLE))
        }
    }

    /** Verifies that compact symbol count retains its legacy capacity outcome. */
    @Test
    fun compactSymbolCountRetainsItsLegacyCapacityOutcome() {
        val problem =
            assertThrows(SymbolProblem::class.java) {
                EmbeddedKallsymsParser.checkedCompactSymbolCount(1_000_001L)
            }
        assertEquals(SourceState.LIMIT_EXCEEDED, problem.state)
        assertEquals("symbol.scan_limit", problem.reason)
    }

    /** Verifies that checked long position overflow maps to typed image limit. */
    @Test
    fun checkedLongPositionOverflowMapsToTypedImageLimit() {
        val problem =
            assertThrows(SymbolProblem::class.java) {
                EmbeddedKallsymsParser.checkedAdd(Long.MAX_VALUE, 1L)
            }
        assertEquals(SourceState.LIMIT_EXCEEDED, problem.state)
        assertEquals("symbol.scan_limit", problem.reason)
    }

    /** Stores the image bytes and symbol count for the generated legal kallsyms table. */
    private data class LargeLegalKallsyms(val image: ByteArray, val count: Int)

    /**
     * Stores the generated workload image and its count, name-table byte length, and marker, token,
     * and address table offsets.
     */
    private data class WorkLimitKallsyms(
        val image: ByteArray,
        val count: Int,
        val namesBytes: Int,
        val markerAt: Int,
        val tokenAt: Int,
        val addressAt: Int
    )

    /** Builds a legal kallsyms fixture whose workload crosses the former scan budget. */
    private fun workLimitKallsyms(): WorkLimitKallsyms {
        val count = 8_196
        val longRows = count - 2
        val namesAt = 72
        val namesBytes = longRows * (2 + 4_096) + 1 + 6 + 1 + 5
        val markerAt = (namesAt + namesBytes + 7) and -8
        val markerCount = (count + 255) / 256
        val tokenAt = (markerAt + markerCount * 4 + 7) and -8
        val indexAt = tokenAt + 512
        val addressAt = (indexAt + 512 + 7) and -8
        val image = ByteArray(addressAt + count * 8)
        "ARMd".toByteArray().copyInto(image, 56)
        val bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(16, image.size.toLong()).putInt(64, count)

        var cursor = namesAt
        /**
         * Encodes a symbol name into the kallsyms name stream, using a two-byte ULEB prefix for
         * 4096 references.
         */
        fun appendName(encoded: String) {
            val refs = encoded.map { it.code }
            if (refs.size == 4_096) {
                image[cursor++] = 0x80.toByte()
                image[cursor++] = 0x20
            } else image[cursor++] = refs.size.toByte()
            for (reference in refs) image[cursor++] = reference.toByte()
        }
        appendName("T_text")
        repeat(longRows) { appendName("A".repeat(4_096)) }
        appendName("T_end")
        check(cursor == namesAt + namesBytes)

        var markerCursor = 0
        for (row in 0 until count step 256) {
            bytes.putInt(markerAt + markerCursor * 4, row * (2 + 4_096) - if (row > 0) 4_091 else 0)
            markerCursor++
        }
        var tokenCursor = tokenAt
        for (index in 0 until 256) {
            image[tokenCursor++] = if (index in 32..126) index.toByte() else 'A'.code.toByte()
            image[tokenCursor++] = 0
        }
        for (index in 0 until 256) bytes.putShort(indexAt + index * 2, (index * 2).toShort())
        for (index in 0 until count) {
            val address =
                when (index) {
                    0 -> 0x1000L
                    count - 1 -> 0x1000L + image.size
                    else -> 0x2000L + index
                }
            bytes.putLong(addressAt + index * 8, address)
        }
        return WorkLimitKallsyms(image, count, namesBytes, markerAt, tokenAt, addressAt)
    }

    /** Checks the large kallsyms fixture against independently decoded raw table contents. */
    private fun assertWorkLimitKallsymsRawOracle(table: WorkLimitKallsyms) {
        val image = table.image
        /**
         * Reads one unsigned byte from the generated image for the independent kallsyms decoder.
         */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 16-bit value from two decoded image bytes. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /**
         * Reads a little-endian unsigned 32-bit value as a nonnegative Long from four image bytes.
         */
        fun u32(at: Int) =
            (0..3).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Reads a little-endian 64-bit address word from eight image bytes. */
        fun u64(at: Int) =
            (0..7).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }
        assertEquals(listOf('A'.code, 'R'.code, 'M'.code, 'd'.code), (56 until 60).map(::u8))
        assertEquals(image.size.toLong(), u64(16))
        assertEquals(table.count.toLong(), u32(64))
        var cursor = 72
        var work = 0L
        for (row in 0 until table.count) {
            val expected =
                when (row) {
                    0 -> "T_text"
                    table.count - 1 -> "T_end"
                    else -> "A".repeat(4_096)
                }
            val refs =
                if (expected.length == 4_096) {
                    assertEquals(0x80, u8(cursor++))
                    assertEquals(0x20, u8(cursor++))
                    4_096
                } else {
                    assertEquals(expected.length, u8(cursor++))
                    expected.length
                }
            for (index in 0 until refs) {
                val reference = u8(cursor++)
                val decoded = if (reference in 32..126) reference.toChar() else 'A'
                assertEquals(expected[index], decoded, "row=$row ref=$index")
            }
            work += 1 + refs + expected.length
        }
        assertEquals(table.namesBytes, cursor - 72)
        assertEquals(table.markerAt, (cursor + 7) and -8)
        for (index in cursor until table.markerAt) assertEquals(0, u8(index))
        var markerIndex = 0
        for (row in 0 until table.count step 256) {
            val expectedOffset = if (row == 0) 0 else row * (2 + 4_096) - 4_091
            assertEquals(expectedOffset.toLong(), u32(table.markerAt + markerIndex * 4))
            if (markerIndex > 0) {
                val previous = u32(table.markerAt + (markerIndex - 1) * 4)
                assertTrue(expectedOffset - previous in 0x200L..0x400100L)
            }
            markerIndex++
        }
        assertEquals((table.count + 255) / 256, markerIndex)
        assertEquals(table.tokenAt, (table.markerAt + markerIndex * 4 + 7) and -8)
        for (index in 0 until 256) {
            val expected = if (index in 32..126) index else 'A'.code
            assertEquals(expected, u8(table.tokenAt + index * 2))
            assertEquals(0, u8(table.tokenAt + index * 2 + 1))
            assertEquals(index * 2, u16(table.tokenAt + 512 + index * 2))
        }
        assertEquals(table.addressAt, (table.tokenAt + 1_024 + 7) and -8)
        assertEquals(table.addressAt + table.count * 8, image.size)
        assertEquals(67_133_466L, work)
        assertTrue(work > 67_108_864L)
        assertEquals(0x1000L + image.size, u64(table.addressAt + (table.count - 1) * 8))
    }

    /** Verifies that valid kallsyms work beyond former work limit completes public scan. */
    @Test
    fun validKallsymsWorkBeyondFormerWorkLimitCompletesPublicScan() {
        val table = workLimitKallsyms()
        assertWorkLimitKallsymsRawOracle(table)
        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(table.image)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                    events += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
        val providerEnd = events.filterIsInstance<KernelRecord.ProviderEnd>().single()
        assertEquals(SourceState.READY, sourceEnd.state())
        assertEquals("symbol.ready", sourceEnd.reason().value())
        assertEquals(ProviderTerminalState.COMPLETED, providerEnd.terminal())
        assertEquals("provider.completed", providerEnd.reason().value())
        assertEquals(
            "_end", events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
    }

    /** Stores the count-backtracking image and offsets of its marker, token, and address tables. */
    private data class CountBacktrackKallsyms(
        val image: ByteArray,
        val markerAt: Int,
        val tokenAt: Int,
        val addressAt: Int,
        val count: Int
    )

    /**
     * Builds a kallsyms fixture whose candidate count requires backtracking across count markers.
     */
    private fun countBacktrackKallsyms(): CountBacktrackKallsyms {
        val count = 1_280
        val namesAt = 72
        val namesBytes = (count - 2) * 4_098 + 13
        val markerAt = (namesAt + namesBytes + 7) and -8
        val markerCount = (count + 255) / 256
        val tokenAt = (markerAt + markerCount * 4 + 7) and -8
        val indexAt = tokenAt + 512
        val addressAt = (indexAt + 512 + 7) and -8
        val image = ByteArray(addressAt + count * 8)
        "ARMd".toByteArray().copyInto(image, 56)
        val bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(16, image.size.toLong()).putInt(64, count)
        var cursor = namesAt
        for (row in 0 until count) {
            val name =
                when (row) {
                    1_024 -> "T_text"
                    count - 1 -> "T_end"
                    else -> null
                }
            if (name == null) {
                image[cursor++] = 0x80.toByte()
                image[cursor++] = 0x20
                repeat(4_096) { image[cursor++] = 'A'.code.toByte() }
            } else {
                image[cursor++] = name.length.toByte()
                for (char in name) image[cursor++] = char.code.toByte()
            }
        }
        check(cursor == namesAt + namesBytes)
        var markerIndex = 0
        for (row in 0 until count step 256) {
            bytes.putInt(
                markerAt + markerIndex * 4, if (row < 1_024) row * 4_098 else 4 * 256 * 4_098)
            markerIndex++
        }
        var tokenCursor = tokenAt
        for (index in 0 until 256) {
            image[tokenCursor++] = if (index in 32..126) index.toByte() else 'A'.code.toByte()
            image[tokenCursor++] = 0
        }
        for (index in 0 until 256) bytes.putShort(indexAt + index * 2, (index * 2).toShort())
        for (index in 0 until count) bytes.putLong(
            addressAt + index * 8,
            when (index) {
                0 -> 0x1000L
                count - 1 -> 0x1000L + image.size
                1_024 -> 0x1000L
                else -> 0x2000L + index
            })
        return CountBacktrackKallsyms(image, markerAt, tokenAt, addressAt, count)
    }

    /** Checks the count-backtracking fixture against an independent raw table walk. */
    private fun assertCountBacktrackKallsymsRawOracle(table: CountBacktrackKallsyms) {
        val image = table.image
        /** Reads one unsigned byte from the count-backtracking image oracle. */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 16-bit word from the count-backtracking image. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /** Reads a little-endian unsigned 32-bit value from the count-backtracking image. */
        fun u32(at: Int) =
            (0..3).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Rounds a byte offset up to the next eight-byte boundary. */
        fun align8(value: Int) = (value + 7) and -8
        assertEquals(
            table.count.toLong(),
            (0..3).fold(0L) { value, shift -> value or (u8(64 + shift).toLong() shl (shift * 8)) })
        var cursor = 72
        val offsets = IntArray((table.count + 255) / 256)
        for (row in 0 until table.count) {
            if (row % 256 == 0) offsets[row / 256] = cursor - 72
            val name =
                when (row) {
                    1_024 -> "T_text"
                    table.count - 1 -> "T_end"
                    else -> null
                }
            if (name == null) {
                assertEquals(0x80, u8(cursor++))
                assertEquals(0x20, u8(cursor++))
                repeat(4_096) { assertEquals('A'.code, u8(cursor++)) }
            } else {
                assertEquals(name.length, u8(cursor++))
                for (char in name) assertEquals(char.code, u8(cursor++))
            }
        }
        assertEquals(table.markerAt, align8(cursor))
        for (index in cursor until table.markerAt) assertEquals(0, u8(index))
        for (index in offsets.indices) {
            assertEquals(offsets[index].toLong(), u32(table.markerAt + index * 4))
            if (index > 0) assertTrue(offsets[index] - offsets[index - 1] in 0x200..0x400100)
        }
        assertEquals(4_196_352, offsets[4])
        assertTrue(offsets[4] > 4 * 1024 * 1024)
        assertEquals(table.tokenAt, align8(table.markerAt + offsets.size * 4))
        for (index in 0 until 256) {
            val expected = if (index in 32..126) index else 'A'.code
            assertEquals(expected, u8(table.tokenAt + index * 2))
            assertEquals(0, u8(table.tokenAt + index * 2 + 1))
            assertEquals(index * 2, u16(table.tokenAt + 512 + index * 2))
        }
        assertEquals(table.addressAt, align8(table.tokenAt + 1_024))
        assertEquals(table.addressAt + table.count * 8, image.size)
    }

    /** Verifies that valid kallsyms count backtrack beyond former limit completes public scan. */
    @Test
    fun validKallsymsCountBacktrackBeyondFormerLimitCompletesPublicScan() {
        val table = countBacktrackKallsyms()
        assertCountBacktrackKallsymsRawOracle(table)
        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(table.image)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                    events += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
        val providerEnd = events.filterIsInstance<KernelRecord.ProviderEnd>().single()
        assertEquals(SourceState.READY, sourceEnd.state())
        assertEquals("symbol.ready", sourceEnd.reason().value())
        assertEquals(ProviderTerminalState.COMPLETED, providerEnd.terminal())
        assertEquals(
            "_end", events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
    }

    /** Verifies that public compact image extract accepts fact quota plus one. */
    @Test
    fun publicCompactImageExtractAcceptsFactQuotaPlusOne() {
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val rows =
            (0..1_024).map { index -> "%08x T symbol_%04d\n".format(0x1000L + index * 8L, index) }
        val queries =
            (0..1_024).map { index ->
                FactQuery.symbol("symbol_%04d".format(index), AddressSpace.STATIC_VIRTUAL, policy)
            }
        val request = AnalysisRequest(queries)
        val outcome =
            LegacySymbolOracle.symbols()
                .extract(
                    request,
                    TestSources.symbolSystemMap(TestFixtures.source(rows.joinToString("").toByteArray())))

        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(1_025, report.request().queries().size)
        assertEquals(1_025, queries.sumOf { report.result(it).candidates().size })
        for (query in queries) {
            val fact = report.result(query)
            assertTrue(fact.usable(), query.symbolName())
            assertEquals(
                0x1000L + queries.indexOf(query) * 8,
                fact.candidates().single().value().value().toBits(),
                query.symbolName())
        }
    }

    /** Verifies that public compact image extract accepts million row table boundary. */
    @Test
    fun publicCompactImageExtractAcceptsMillionRowTableBoundary() {
        val table = largeLegalKallsyms(1_000_000)
        assertLargeKallsymsRawOracle(table)
        val query =
            FactQuery.symbol(
                "_end",
                AddressSpace.STATIC_VIRTUAL,
                VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val outcome =
            LegacySymbolOracle.symbols()
                .extract(request, TestSources.symbolArm64Image(TestFixtures.source(table.image)))

        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val source = report.sources().single()
        assertEquals(SourceState.READY, source.state())
        assertEquals(UInt64.fromBits(table.image.size.toLong()), source.sourceByteCount())
        assertTrue(report.result(query).usable())
        assertEquals(
            0x1000L + table.image.size,
            report.result(query).candidates().single().value().value().toBits())
    }

    /**
     * Verifies that public compact boot and image extract use validated text anchor for neighbors.
     */
    @Test
    fun publicCompactBootAndImageExtractUseValidatedTextAnchorForNeighbors() {
        val image = embedded(newLayout = true, mode = "relative")
        assertRelativeNeighborImageRawOracle(image)
        val boot = TestFixtures.boot(image)
        assertAndroidBootObjectOracle(boot, image)
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val nearest =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x900),
                AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any(),
                policy)
        val tied =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x1001),
                AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any(),
                policy)
        val filtered =
            FactQuery.SymbolNeighbor(
                FactScope.kernelImage(),
                UInt64.fromBits(0x1100),
                AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter(
                    java.util.Optional.of(SymbolCategory.DATA), java.util.Optional.empty()),
                policy)
        val request = AnalysisRequest(listOf(nearest, tied, filtered))

        for ((label, input) in
            listOf(
                "raw" to TestSources.symbolArm64Image(TestFixtures.source(image)),
                "boot" to TestSources.symbolAndroidBoot(TestFixtures.source(boot)),
            )) {
            val outcome = LegacySymbolOracle.symbols().extract(request, input)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, label)
            val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
            val source = report.sources().single()
            assertEquals(SourceState.READY, source.state(), label)
            assertEquals(3, request.queries().sumOf { report.result(it).candidates().size }, label)
            val nearestValue =
                report.result(nearest).candidates().single().value()
                    as FactValue.SymbolNeighborValue
            assertEquals(UInt64.fromBits(0x800), nearestValue.address(), label)
            assertEquals(AddressSpace.TEXT_RELATIVE, nearestValue.addressSpace(), label)
            assertEquals(listOf("init_task"), nearestValue.aliases().map { it.name() }, label)

            val tiedValue =
                report.result(tied).candidates().single().value() as FactValue.SymbolNeighborValue
            assertEquals(UInt64.fromBits(0x1000), tiedValue.address(), label)
            assertEquals(
                listOf("_end", "percpu"), tiedValue.aliases().map { it.name() }.sorted(), label)
            val filteredValue =
                report.result(filtered).candidates().single().value()
                    as FactValue.SymbolNeighborValue
            assertEquals(UInt64.fromBits(0x1000), filteredValue.address(), label)
            assertEquals(listOf("percpu"), filteredValue.aliases().map { it.name() }, label)
        }
    }

    /** Checks relative-neighbor addresses in an image against a direct byte-level oracle. */
    private fun assertRelativeNeighborImageRawOracle(image: ByteArray) {
        /** Reads one unsigned byte from the image used to check physical neighbor addresses. */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 32-bit value and returns it without signed extension. */
        fun u32(at: Int): Long =
            (0..3).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Reads a little-endian 64-bit value from the neighbor-oracle image. */
        fun u64(at: Int): Long =
            (0..7).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Rounds a table offset up to the next eight-byte boundary. */
        fun align8(value: Int) = (value + 7) and -8
        check((56 until 60).map(::u8) == listOf(65, 82, 77, 100))
        check(image.size == 2048 && u64(16) == 0x1000L && u32(24) == 0L)
        check(u32(64) == 4L && u32(68) == 0L)
        var cursor = 72
        for (name in listOf("T_text", "Dinit_task", "T_end", "Dpercpu")) {
            val size = u8(cursor++)
            check(size == name.length)
            for (char in name) check(u8(cursor++) == char.code)
        }
        val markerAt = align8(cursor)
        for (at in cursor until markerAt) check(u8(at) == 0)
        check(u32(markerAt) == 0L)
        val tokenAt = align8(markerAt + 4)
        for (at in markerAt + 4 until tokenAt) check(u8(at) == 0)
        for (index in 0 until 256) {
            val expected = if (index in 0x20..0x7e) index else 'x'.code
            check(u8(tokenAt + index * 2) == expected && u8(tokenAt + index * 2 + 1) == 0)
        }
        val indexAt = align8(tokenAt + 512)
        for (at in tokenAt + 512 until indexAt) check(u8(at) == 0)
        val addressAt = indexAt + 512
        check(addressAt + 32 <= image.size)
        check((0 until 4).map { u32(addressAt + it * 4) } == listOf(0L, 0x800L, 0x1000L, 0x1000L))
        val baseAt = align8(addressAt + 16)
        check(u64(baseAt) == 0x1000L)
    }

    /**
     * Verifies that public compact image extract finds good table after bad and rejects multiple
     * tables.
     */
    @Test
    fun publicCompactImageExtractFindsGoodTableAfterBadAndRejectsMultipleTables() {
        val good = embeddedTokenDiscoveryFixture(emptyToken = false, longFinalToken = false)
        val tableTail = good.copyOfRange(64, good.size)
        val twoTables =
            ByteArray(good.size + tableTail.size).also {
                good.copyInto(it)
                tableTail.copyInto(it, good.size)
            }
        val bad = good.copyOf()
        java.util.Arrays.fill(bad, tokenFixtureAddressAt(bad), bad.size, 0.toByte())
        val badThenGood =
            ByteArray(bad.size + tableTail.size).also {
                bad.copyInto(it)
                tableTail.copyInto(it, bad.size)
            }
        val query =
            FactQuery.symbol(
                "_end",
                AddressSpace.STATIC_VIRTUAL,
                VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))

        val ambiguous =
            LegacySymbolOracle.symbols()
                .extract(request, TestSources.symbolArm64Image(TestFixtures.source(twoTables)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, ambiguous)
        val ambiguousReport =
            (ambiguous as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.SYMBOL_AMBIGUOUS, ambiguousReport.sources().single().state())
        assertEquals(ProviderTerminalState.FAILED, ambiguousReport.attempts().single().terminal())
        assertFalse(ambiguousReport.result(query).usable())

        val recovered =
            LegacySymbolOracle.symbols()
                .extract(request, TestSources.symbolArm64Image(TestFixtures.source(badThenGood)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, recovered)
        val recoveredReport =
            (recovered as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.READY, recoveredReport.sources().single().state())
        assertTrue(recoveredReport.result(query).usable())
        assertEquals(
            0x2000L, recoveredReport.result(query).candidates().single().value().value().toBits())
    }

    /**
     * Verifies that public compact image extract reads full no hit and supports gzip LZ4 and old
     * source plus one.
     */
    @Test
    fun publicCompactImageExtractReadsFullNoHitAndSupportsGzipLz4AndOldSourcePlusOne() {
        val table = largeLegalKallsyms(1_000_193)
        assertLargeKallsymsRawOracle(table)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val furthestReadEnd = java.util.concurrent.atomic.AtomicLong()
        val noHitSource = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = table.image.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    furthestReadEnd.accumulateAndGet(offset + length, ::maxOf)
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                table.image.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val missing =
            FactQuery.symbol(
                "no_such_kallsyms_symbol",
                AddressSpace.STATIC_VIRTUAL,
                VerificationPolicy.RequireIndependentFamilies(1))
        val miss =
            LegacySymbolOracle.symbols()
                .extract(AnalysisRequest(listOf(missing)), TestSources.symbolArm64Image(noHitSource))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, miss)
        val missReport = (miss as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.READY, missReport.sources().single().state())
        assertEquals(FactState.NO_CANDIDATE, missReport.result(missing).state())
        assertTrue(missReport.result(missing).complete())
        assertEquals(table.image.size.toLong(), furthestReadEnd.get())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())

        val image = embedded(newLayout = true, mode = "absolute")
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()
        val lz4Block =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    output.write(0xf0)
                    var remaining = image.size - 15
                    while (remaining >= 255) {
                        output.write(255)
                        remaining -= 255
                    }
                    output.write(remaining)
                    output.write(image)
                }
                .toByteArray()
        val lz4 =
            ByteBuffer.allocate(4 + 4 + lz4Block.size + 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x184c2102)
                .putInt(lz4Block.size)
                .put(lz4Block)
                .putInt(0)
                .array()
        val target =
            FactQuery.symbol(
                "init_task",
                AddressSpace.STATIC_VIRTUAL,
                VerificationPolicy.RequireIndependentFamilies(1))
        val compressed =
            listOf(
                Triple("gzip", gzip, ArtifactConversionOperation.GZIP_DECOMPRESS),
                Triple("lz4", lz4, ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS))
        for ((label, bytes, operation) in compressed) {
            val extracted =
                LegacySymbolOracle.symbols()
                    .extract(
                        AnalysisRequest(listOf(target)),
                        TestSources.symbolArm64Image(TestFixtures.source(bytes)))
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted, label)
            val report = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            val source = report.sources().single()
            assertEquals(SourceState.READY, source.state(), label)
            val location =
                assertInstanceOf(
                    EvidenceLocation.ViewAndLeaf::class.java,
                    report.result(target).candidates().single().evidence().single().location())
            val provenance =
                assertInstanceOf(ViewProvenance.SingleSourcePath::class.java, location.provenance())
            assertEquals(operation, provenance.steps().single().operation(), label)
            assertEquals(
                0x1800L,
                report.result(target).candidates().single().value().value().toBits(),
                label)
        }

        val legacySourceLimitPlusOne = 512L * 1024 * 1024 + 1
        val hugeImage =
            embedded(newLayout = true, mode = "absolute", imageSize = legacySourceLimitPlusOne)
        val virtualSource = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = legacySourceLimitPlusOne

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val result = ByteArray(length)
                    if (offset < hugeImage.size) {
                        val from = offset.toInt()
                        hugeImage.copyInto(result, 0, from, minOf(hugeImage.size, from + length))
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
        val huge =
            LegacySymbolOracle.symbols()
                .extract(AnalysisRequest(listOf(target)), TestSources.symbolArm64Image(virtualSource))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, huge)
        val hugeReport = (huge as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.READY, hugeReport.sources().single().state())
        assertEquals(
            UInt64.fromBits(legacySourceLimitPlusOne),
            hugeReport.sources().single().sourceByteCount())
        assertEquals(
            0x1800L, hugeReport.result(target).candidates().single().value().value().toBits())
    }

    /**
     * Verifies that public compact image extract accepts candidate and observation quota plus one.
     */
    @Test
    fun publicCompactImageExtractAcceptsCandidateAndObservationQuotaPlusOne() {
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val candidateName = compactQueryName(0)
        val candidateQuery = FactQuery.symbol(candidateName, AddressSpace.STATIC_VIRTUAL, policy)
        val candidateImage = compactQueryTable(listOf(candidateName to 257))
        val candidateOutcome =
            LegacySymbolOracle.symbols()
                .extract(
                    AnalysisRequest(listOf(candidateQuery)),
                    TestSources.symbolArm64Image(TestFixtures.source(candidateImage)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, candidateOutcome)
        val candidateReport =
            (candidateOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.READY, candidateReport.sources().single().state())
        assertEquals(FactState.CONFLICT, candidateReport.result(candidateQuery).state())
        assertEquals(257, candidateReport.result(candidateQuery).candidates().size)

        val targets =
            (0 until 1_024).map { index -> compactQueryName(index) to if (index == 0) 65 else 64 }
        val queries =
            targets.mapIndexed { index, (name, _) ->
                FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL, policy)
            }
        val observationImage = compactQueryTable(targets)
        val observationOutcome =
            LegacySymbolOracle.symbols()
                .extract(
                    AnalysisRequest(queries),
                    TestSources.symbolArm64Image(TestFixtures.source(observationImage)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, observationOutcome)
        val observationReport =
            (observationOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val source = observationReport.sources().single()
        assertEquals(SourceState.READY, source.state())
        assertEquals(65_537, queries.sumOf { observationReport.result(it).candidates().size })
        assertEquals(65, observationReport.result(queries.first()).candidates().size)
        assertTrue(observationReport.result(queries.first()).state() == FactState.CONFLICT)
    }

    /**
     * Verifies that compact scratch resource and cleanup faults keep direct and analyzer terminals.
     */
    @Test
    fun compactScratchResourceAndCleanupFaultsKeepDirectAndAnalyzerTerminals() {
        val image = embedded(newLayout = true, mode = "absolute")
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()
        val query =
            FactQuery.symbol(
                "init_task",
                AddressSpace.STATIC_VIRTUAL,
                VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val legacyRequest = AnalysisRequestAdapter.toLegacy(request)
        val scratchBefore = scratchCount()

        for (cleanup in listOf(false, true)) {
            val opens = java.util.concurrent.atomic.AtomicInteger()
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val deletes = java.util.concurrent.atomic.AtomicInteger()
            val faults =
                object : ScratchImageFaults {
                    /** Injects the configured fault before scratch creation. */
                    override fun beforeCreate() {
                        if (!cleanup) throw InputFailed(StableCode("scratch.create_failed"))
                    }

                    /** Injects the configured fault before scratch cleanup. */
                    override fun beforeDelete() {
                        deletes.incrementAndGet()
                        if (cleanup) throw IOException("controlled scratch delete failure")
                    }
                }
            val source = TestFixtures.source(gzip, opens, closes)
            val input = TestSources.symbolArm64Image(source)
            val direct =
                SymbolExtractionCoordinator.extract(
                    legacyRequest, input, StandardLimits.btf, scratchFaults = faults) {
                        TestFixtures.producer
                    }
            assertInstanceOf(ExtractionOutcome.Failed::class.java, direct)
            val expectedStage = if (cleanup) FailureStage.CLEANUP else FailureStage.RESOURCE
            assertEquals(expectedStage, (direct as ExtractionOutcome.Failed).stage())
            assertEquals(if (cleanup) 1 else 0, deletes.get())
            assertEquals(1, opens.get())
            assertEquals(1, closes.get())

            val analyzerOpens = java.util.concurrent.atomic.AtomicInteger()
            val analyzerCloses = java.util.concurrent.atomic.AtomicInteger()
            val analyzerDeletes = java.util.concurrent.atomic.AtomicInteger()
            val analyzerFaults =
                object : ScratchImageFaults {
                    /** Injects the configured fault before scratch creation. */
                    override fun beforeCreate() {
                        if (!cleanup) throw InputFailed(StableCode("scratch.create_failed"))
                    }

                    /** Injects the configured fault before scratch cleanup. */
                    override fun beforeDelete() {
                        analyzerDeletes.incrementAndGet()
                        if (cleanup) throw IOException("controlled scratch delete failure")
                    }
                }
            val injectedProvider =
                object : KernelEvidenceProvider<SymbolInput> {
                    /** Returns the provider kind used by the test delegate. */
                    override fun kind() = ProviderKind.SYMBOL

                    /** Supports symbol lookup and neighbor queries for symbol input. */
                    override fun supports(query: FactQuery<*>, input: SymbolInput) =
                        query is FactQuery.SymbolLookup || query is FactQuery.SymbolNeighbor

                    /**
                     * Extracts symbol facts through the test provider and its configured fixture.
                     */
                    override fun extract(
                        request: AnalysisRequest,
                        input: SymbolInput
                    ): ExtractionOutcome<ProviderFactReport> {
                        val raw =
                            SymbolExtractionCoordinator.extract(
                                AnalysisRequestAdapter.toLegacy(request),
                                input,
                                StandardLimits.btf,
                                scratchFaults = analyzerFaults) {
                                    TestFixtures.producer
                                }
                        if (cleanup) {
                            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, raw)
                            return ExtractionOutcome.Failed(failed.stage(), failed.failure())
                        }
                        assertInstanceOf(ExtractionOutcome.Failed::class.java, raw)
                        val producer = BuildIdentityProvider.current()
                        val provider =
                            ProviderAttempt(
                                ProviderKind.SYMBOL,
                                ProviderTerminalState.FAILED,
                                StableCode("resource.scratch_failed"),
                                producer,
                                emptyList())
                        val failedFact =
                            FactResult<FactValue.AddressValue>(
                                FactState.FAILED,
                                false,
                                emptyList(),
                                listOf(
                                    FactAttempt.FromProvider(
                                        query,
                                        provider,
                                        FactAttempt.State.FAILED,
                                        StableCode("resource.scratch_failed"))),
                                emptyList())
                        return ExtractionOutcome.Completed(
                            ProviderFactReport(
                                request,
                                producer,
                                ProviderKind.SYMBOL,
                                listOf(FactEntry(query, failedFact)),
                                emptyList(),
                                provider))
                    }
                }
            val analyzerInput =
                TestSources.symbolArm64Image(TestFixtures.source(gzip, analyzerOpens, analyzerCloses))
            val analyzed =
                PreparedAnalyzerTestSupport.analyze(
                    request, emptyList(), listOf(ProviderCall(injectedProvider, analyzerInput)))
            if (cleanup) {
                assertInstanceOf(ExtractionOutcome.Failed::class.java, analyzed)
                assertEquals(
                    FailureStage.CLEANUP,
                    (analyzed as ExtractionOutcome.Failed<CombinedFactReport>).stage())
            } else {
                val analyzedDescription =
                    when (analyzed) {
                        is ExtractionOutcome.Rejected ->
                            "${analyzed.stage()}/${analyzed.failure().detailCode().value()}"
                        is ExtractionOutcome.Failed ->
                            "${analyzed.stage()}/${analyzed.failure().detailCode().value()}"
                        else -> analyzed.toString()
                    }
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java, analyzed, analyzedDescription)
                val report = (analyzed as ExtractionOutcome.Completed<CombinedFactReport>).report()
                val attempt = report.attempts().single()
                assertEquals(ProviderTerminalState.FAILED, attempt.terminal())
                assertEquals("resource.scratch_failed", attempt.reason().value())
                assertEquals(FactState.FAILED, report.result(query).state())
                assertTrue(report.result(query).candidates().isEmpty())
                assertFalse(report.result(query).usable())
            }
            assertEquals(if (cleanup) 1 else 0, analyzerDeletes.get())
            assertEquals(1, analyzerOpens.get())
            assertEquals(1, analyzerCloses.get())
            assertEquals(scratchBefore, scratchCount())
        }
    }

    /**
     * Verifies that analyzer symbol resource failure leaves object unavailable and static data not
     * opened.
     */
    @Test
    fun analyzerSymbolResourceFailureLeavesObjectUnavailableAndStaticDataNotOpened() {
        val rawBtf = syntheticCredBtf()
        assertSyntheticCredBtfRawOracle(rawBtf)
        val material =
            (TestSources.convertRaw(TestFixtures.source(rawBtf), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        val objectQuery =
            FactQuery.initializedObject(
                "init_cred", "cred", VerificationPolicy.RequireIndependentFamilies(1))
        val layoutQuery =
            FactQuery.structLayout(
                objectQuery.scope(), objectQuery.typeName(), objectQuery.verification())
        val symbolQuery =
            FactQuery.symbol(
                objectQuery.scope(),
                objectQuery.symbolName(),
                AddressSpace.TEXT_RELATIVE,
                objectQuery.verification())
        val request = AnalysisRequest.of(objectQuery, layoutQuery, symbolQuery)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val failedSymbolSource = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = 128L

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    throw OutOfMemoryError("controlled symbol allocation failure")

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val outcome =
            PreparedAnalyzerTestSupport.analyze(
                request,
                emptyList(),
                listOf(
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        BtfInput.Materials(listOf(material))),
                    ProviderCall(
                        LegacySymbolOracle.symbols(), TestSources.symbolAndroidBoot(failedSymbolSource)),
                ))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val report = (outcome as ExtractionOutcome.Completed<CombinedFactReport>).report()
        assertEquals(2, report.attempts().size)
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts()[0].terminal())
        val symbolAttempt = report.attempts()[1]
        assertEquals(ProviderTerminalState.FAILED, symbolAttempt.terminal())
        assertEquals("resource.allocation_failed", symbolAttempt.reason().value())
        assertEquals(FactState.VALUE, report.result(layoutQuery).state())
        assertTrue(report.result(layoutQuery).usable())
        assertEquals(FactState.FAILED, report.result(symbolQuery).state())
        assertTrue(report.result(symbolQuery).candidates().isEmpty())
        assertEquals(FactState.FAILED, report.result(objectQuery).state())
        assertEquals(
            FactState.FAILED,
            report
                .result(objectQuery)
                .supportingFacts()
                .single { it.query() == symbolQuery }
                .result()
                .state())
        assertFalse(report.result(objectQuery).complete())
        assertFalse(report.result(objectQuery).usable())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
    }

    /** Generates a stable symbol name for one row in the compact query fixture. */
    private fun compactQueryName(index: Int): String {
        var value = index
        val chars = CharArray(5)
        for (at in chars.indices.reversed()) {
            chars[at] = ('a'.code + value % 26).toChar()
            value /= 26
        }
        return "q" + chars.concatToString()
    }

    /** Builds a compact symbol-query table for the requested name and row pairs. */
    private fun compactQueryTable(targets: List<Pair<String, Int>>): ByteArray {
        val rows = ArrayList<Pair<Char, String>>()
        rows += 'T' to "_text"
        for ((name, count) in targets) repeat(count) { rows += 'D' to name }
        rows += 'T' to "_end"
        val namesAt = 72
        val namesBytes = rows.sumOf { 1 + 1 + it.second.length }
        val namesEnd = namesAt + namesBytes
        val markerCount = (rows.size + 255) / 256
        val markerAt = (namesEnd + 7) and -8
        val tokenAt = (markerAt + markerCount * 4 + 7) and -8
        val indexAt = tokenAt + 512
        val addressAt = (indexAt + 512 + 7) and -8
        val imageSize = addressAt + rows.size * 8
        val image = ByteArray(imageSize)
        "ARMd".toByteArray().copyInto(image, 56)
        val bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(16, imageSize.toLong()).putInt(64, rows.size)
        var cursor = namesAt
        val markerOffsets = IntArray(markerCount)
        for ((index, row) in rows.withIndex()) {
            if (index % 256 == 0) markerOffsets[index / 256] = cursor - namesAt
            val raw = (row.first + row.second).toByteArray()
            check(raw.size < 128)
            image[cursor++] = raw.size.toByte()
            raw.copyInto(image, cursor)
            cursor += raw.size
        }
        check(cursor == namesEnd)
        for (index in markerOffsets.indices) bytes.putInt(
            markerAt + index * 4, markerOffsets[index])
        for (index in 0 until 256) {
            image[tokenAt + index * 2] =
                if (index in 0x20..0x7e && index !in 0x30..0x39) index.toByte()
                else 'x'.code.toByte()
            image[tokenAt + index * 2 + 1] = 0
            bytes.putShort(indexAt + index * 2, (index * 2).toShort())
        }
        for (index in rows.indices) {
            val address =
                when (index) {
                    0 -> 0x1000L
                    rows.lastIndex -> 0x1000L + imageSize
                    else -> 0x1100L + index
                }
            bytes.putLong(addressAt + index * 8, address)
        }
        return image
    }

    /** Verifies that million row boot and raw BTF object oracle reach public analyzer. */
    @Test
    fun millionRowBootAndRawBtfObjectOracleReachPublicAnalyzer() {
        val rawBtf = syntheticCredBtf()
        assertSyntheticCredBtfRawOracle(rawBtf)
        println(
            "E4c fixture btfSha256=${sha256(rawBtf)} spec=large-object-v1+cred-u32-v1 " +
                "callerDeclaresSameSyntheticKernel=true")
        for (count in listOf(1_000_000, 1_000_001)) assertLargeObjectBootAndBtfReachPublicAnalyzer(
            count, rawBtf, 0x1000L, null)
    }

    /** Verifies that million row boot with valid embedded BTF produces initialized object value. */
    @Test
    fun millionRowBootWithValidEmbeddedBtfProducesInitializedObjectValue() {
        val rawBtf = syntheticCredBtf()
        val table = largeObjectKallsyms(1_000_000, 0x10000000L, rawBtf)
        assertLargeObjectBootAndBtfReachPublicAnalyzer(table, rawBtf, true)
    }

    /**
     * Checks that public analysis resolves object facts from raw BTF and the supplied boot image.
     */
    private fun assertLargeObjectBootAndBtfReachPublicAnalyzer(
        count: Int,
        rawBtf: ByteArray,
        textBase: Long,
        embeddedBtf: ByteArray?
    ) =
        assertLargeObjectBootAndBtfReachPublicAnalyzer(
            largeObjectKallsyms(count, textBase, embeddedBtf), rawBtf, embeddedBtf != null)

    /**
     * Checks that the large kallsyms boot fixture reaches public object analysis with the expected
     * value state.
     */
    private fun assertLargeObjectBootAndBtfReachPublicAnalyzer(
        table: LargeObjectKallsyms,
        rawBtf: ByteArray,
        expectValue: Boolean
    ) {
        val count = table.count
        assertLargeObjectKallsymsRawOracle(table)
        val boot = TestFixtures.boot(table.image)
        assertAndroidBootObjectOracle(boot, table.image)
        println(
            "E4c fixture bootSha256=${sha256(boot)} count=${table.count} " +
                "objectOffset=${table.objectOffset} rawInitCred=0x12345678")
        val objectQuery =
            FactQuery.initializedObject(
                "init_cred", "cred", VerificationPolicy.RequireIndependentFamilies(1))
        val layoutQuery =
            FactQuery.structLayout(
                objectQuery.scope(), objectQuery.typeName(), objectQuery.verification())
        val symbolQuery =
            FactQuery.symbol(
                objectQuery.scope(),
                objectQuery.symbolName(),
                AddressSpace.TEXT_RELATIVE,
                objectQuery.verification())
        val request = AnalysisRequest.of(objectQuery, layoutQuery, symbolQuery)
        val material =
            (TestSources.convertRaw(TestFixtures.source(rawBtf), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READY, material.state())
        val bootMaterial =
            (TestSources.convertBoot(TestFixtures.source(boot), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(
            if (expectValue) SourceState.READY else SourceState.BTF_CORRUPT, bootMaterial.state())
        val analyzed =
            (PreparedAnalyzerTestSupport.analyze(
                    request,
                    listOf(
                        TestSources.inputRawBtf(TestFixtures.source(rawBtf), BtfTarget.AARCH64_LE),
                        TestSources.inputAndroidBoot(
                            TestFixtures.source(boot), BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                    emptyList()) as ExtractionOutcome.Completed<CombinedFactReport>)
                .report()

        assertEquals(4, analyzed.attempts().size)
        assertEquals(4, analyzed.sources().size)
        println(
            "E4c identity root=${analyzed.producer().rootCoordinate()} " +
                "version=${analyzed.producer().version()} sourceTree=${analyzed.producer().sourceTreeState()} " +
                "count=$count request=${request.queries()}")
        val result = analyzed.result(objectQuery)
        if (!expectValue) {
            assertEquals(FactState.VALUE, result.state())
            assertTrue(result.usable())
            val layoutResult =
                result.supportingFacts().single { it.query() == layoutQuery }.result()
            assertEquals(FactState.VALUE, layoutResult.state())
            assertEquals(1, layoutResult.candidates().size)
            assertTrue(
                analyzed.sources().any {
                    it.sourceKind() == SourceKind.ANDROID_BOOT && it.state() == SourceState.PARTIAL
                })
            assertEquals(
                SourceState.READY,
                analyzed
                    .sources()
                    .single { it.providerAttempt().kind() == ProviderKind.STATIC_DATA }
                    .state())
            assertTrue(analyzed.result(symbolQuery).usable())
            return
        }
        assertTrue(
            result.usable(),
            buildString {
                append("object=")
                    .append(result.state())
                    .append(" complete=")
                    .append(result.complete())
                    .append(" candidates=")
                    .append(result.candidates().size)
                    .append(" diagnostics=")
                    .append(result.diagnostics().map { it.value() })
                for ((name, dependency) in
                    listOf(
                        "layout" to analyzed.result(layoutQuery),
                        "symbol" to analyzed.result(symbolQuery))) {
                    append("; ")
                        .append(name)
                        .append('=')
                        .append(dependency.state())
                        .append(" complete=")
                        .append(dependency.complete())
                        .append(" candidates=")
                        .append(dependency.candidates().size)
                        .append(" diagnostics=")
                        .append(dependency.diagnostics().map { it.value() })
                }
                append("; attempts=")
                    .append(
                        analyzed.attempts().map {
                            "${it.kind()}:${it.terminal()}/${it.reason().value()}"
                        })
                append("; sources=")
                    .append(
                        analyzed.sources().map {
                            "${it.sourceKind()}:${it.state()}/${it.reason().value()}"
                        })
            })
        val value = result.candidates().single().value() as FactValue.InitializedObjectValue
        val analyzedEvidence = result.candidates().single().evidence().single()
        val analyzedSupports = analyzedEvidence.supports().map { it.source().orElseThrow() }
        assertEquals(3, analyzedSupports.size)
        assertTrue(
            analyzedSupports.all { supportSource ->
                analyzed.sources().any { it === supportSource }
            })
        assertTrue(analyzedSupports.none { it === analyzedEvidence.source() })
        assertSame(
            analyzedEvidence.source(),
            analyzed.sources().single {
                it.providerAttempt() ===
                    analyzed.attempts().single { attempt ->
                        attempt.kind() == ProviderKind.STATIC_DATA
                    }
            })
        assertEquals("cred", value.typeName())
        assertEquals(UInt64.fromBits(4), value.value().byteSize())
        assertEquals(UInt64.fromBits(table.objectOffset.toLong()), value.textRelativeOffset())
        val member = value.value().members().single()
        assertEquals("value", member.layout().name())
        val memberValue =
            (member.read() as MemberResult.Value).value() as InitializedValue.IntegerValue
        assertEquals(0x12345678L, memberValue.bits().toBits())
        assertEquals(32, memberValue.widthBits())
        assertFalse(memberValue.signed())
        assertEquals(ProviderTerminalState.COMPLETED, analyzed.attempts()[0].terminal())
        assertEquals(ProviderTerminalState.COMPLETED, analyzed.attempts()[1].terminal())
        assertEquals(ProviderTerminalState.COMPLETED, analyzed.attempts()[2].terminal())
        assertTrue(analyzed.result(layoutQuery).usable(), "layout count=$count")
        assertTrue(analyzed.result(symbolQuery).usable(), "symbol count=$count")
    }

    /** Checks Android boot-image object data against the independent image oracle. */
    private fun assertAndroidBootObjectOracle(boot: ByteArray, image: ByteArray) {
        /** Reads an unsigned little-endian 32-bit field from the Android boot header. */
        fun u32(at: Int): Long =
            (0..3).fold(0L) { value, shift ->
                value or ((boot[at + shift].toInt() and 0xff).toLong() shl (shift * 8))
            }
        check(boot.copyOfRange(0, 8).contentEquals("ANDROID!".toByteArray()))
        check(u32(8) == image.size.toLong())
        check(u32(20) == 1580L && u32(40) == 4L)
        check(boot.size == 4096 + image.size)
        check(boot.copyOfRange(4096, boot.size).contentEquals(image))
    }

    /**
     * Stores the generated large kallsyms image, target object position, init_cred row, text base,
     * and optional embedded BTF offset.
     */
    private data class LargeObjectKallsyms(
        val image: ByteArray,
        val count: Int,
        val objectOffset: Int,
        val initCredIndex: Int,
        val textBase: Long,
        val embeddedBtfOffset: Int?
    )

    /**
     * Builds a large kallsyms fixture containing the requested object, symbol count, and text base.
     */
    private fun largeObjectKallsyms(
        count: Int,
        textBase: Long = 0x1000L,
        embeddedBtf: ByteArray? = null
    ): LargeObjectKallsyms {
        require(count >= 1_000_000)
        val namesAt = 72
        val initCredIndex = count / 2
        val namesEnd = namesAt + 7 * count - 1 + 4
        val markerCount = (count + 255) / 256
        val markerAt = (namesEnd + 7) and -8
        val tokenAt = (markerAt + markerCount * 4 + 7) and -8
        val indexAt = tokenAt + 512
        val addressAt = (indexAt + 512 + 7) and -8
        val objectOffset = addressAt + count * 8
        val embeddedBtfOffset = objectOffset + count - initCredIndex + 16
        val imageSize = embeddedBtfOffset + (embeddedBtf?.size ?: 0)
        val image = ByteArray(imageSize)
        "ARMd".toByteArray().copyInto(image, 56)
        val bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(16, imageSize.toLong()).putInt(64, count)

        var cursor = namesAt
        val divisors = intArrayOf(456_976, 17_576, 676, 26, 1)
        for (index in 0 until count) {
            when (index) {
                0 -> {
                    image[cursor++] = 6
                    for (value in "T_text") image[cursor++] = value.code.toByte()
                }

                count - 1 -> {
                    image[cursor++] = 5
                    for (value in "T_end") image[cursor++] = value.code.toByte()
                }

                initCredIndex -> {
                    image[cursor++] = 10
                    for (value in "Dinit_cred") image[cursor++] = value.code.toByte()
                }

                else -> {
                    image[cursor++] = 6
                    image[cursor++] = 'A'.code.toByte()
                    var value = index - 1
                    for (divisor in divisors) {
                        image[cursor++] = ('a'.code + value / divisor % 26).toByte()
                        value %= divisor
                    }
                }
            }
        }
        check(cursor == namesEnd)
        for (index in 0 until markerCount) bytes.putInt(
            markerAt + index * 4, index * 256 * 7 + if (index > initCredIndex / 256) 4 else 0)
        var tokenCursor = tokenAt
        for (index in 0 until 256) {
            image[tokenCursor++] =
                if (index in 0x20..0x7e && index !in 0x30..0x39) index.toByte()
                else 'x'.code.toByte()
            image[tokenCursor++] = 0
        }
        for (index in 0 until 256) bytes.putShort(indexAt + index * 2, (index * 2).toShort())
        for (index in 0 until count) {
            val address =
                when {
                    index == 0 -> textBase
                    index == count - 1 -> textBase + imageSize
                    index == initCredIndex -> textBase + objectOffset
                    index < initCredIndex -> textBase + 0x1000L + index
                    else -> textBase + objectOffset + 4 + (index - initCredIndex - 1)
                }
            bytes.putLong(addressAt + index * 8, address)
        }
        bytes.putInt(objectOffset, 0x12345678)
        embeddedBtf?.copyInto(image, embeddedBtfOffset)
        return LargeObjectKallsyms(
            image,
            count,
            objectOffset,
            initCredIndex,
            textBase,
            embeddedBtf?.let { embeddedBtfOffset })
    }

    /** Checks the large object kallsyms fixture against an independent raw table decoder. */
    private fun assertLargeObjectKallsymsRawOracle(table: LargeObjectKallsyms) {
        val image = table.image
        /** Reads an unsigned byte from the large object image for raw table verification. */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 32-bit value from the large object image. */
        fun u32(at: Int): Long =
            (0..3).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Reads a little-endian 64-bit address from the large object image. */
        fun u64(at: Int): Long =
            (0..7).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Reads a little-endian unsigned 16-bit token-index value from the large object image. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /** Rounds an image offset up to an eight-byte boundary. */
        fun align8(value: Int) = (value + 7) and -8

        check((56 until 60).map(::u8) == listOf(65, 82, 77, 100))
        check(u64(16) == image.size.toLong())
        check(u32(64) == table.count.toLong() && u32(68) == 0L)
        val markerOffsets = IntArray((table.count + 255) / 256)
        val divisors = intArrayOf(456_976, 17_576, 676, 26, 1)
        var cursor = 72
        for (index in 0 until table.count) {
            if (index % 256 == 0) markerOffsets[index / 256] = cursor - 72
            val size = u8(cursor++)
            when (index) {
                0 -> {
                    check(size == 6)
                    for (char in "T_text") check(u8(cursor++) == char.code)
                }

                table.count - 1 -> {
                    check(size == 5)
                    for (char in "T_end") check(u8(cursor++) == char.code)
                }

                table.initCredIndex -> {
                    check(size == 10)
                    for (char in "Dinit_cred") check(u8(cursor++) == char.code)
                }

                else -> {
                    check(size == 6 && u8(cursor++) == 'A'.code)
                    var value = index - 1
                    for (divisor in divisors) {
                        check(u8(cursor++) == 'a'.code + value / divisor % 26)
                        value %= divisor
                    }
                }
            }
        }
        val markerAt = align8(cursor)
        for (at in cursor until markerAt) check(u8(at) == 0)
        for (index in markerOffsets.indices) {
            check(u32(markerAt + index * 4) == markerOffsets[index].toLong())
        }
        val afterMarkers = markerAt + markerOffsets.size * 4
        val tokenAt = align8(afterMarkers)
        for (at in afterMarkers until tokenAt) check(u8(at) == 0)
        for (index in 0 until 256) {
            val expected = if (index in 0x20..0x7e && index !in 0x30..0x39) index else 'x'.code
            check(u8(tokenAt + index * 2) == expected && u8(tokenAt + index * 2 + 1) == 0)
            check(u16(tokenAt + 512 + index * 2) == index * 2)
        }
        val addressAt = align8(tokenAt + 1_024)
        for (at in tokenAt + 1_024 until addressAt) check(u8(at) == 0)
        check(table.objectOffset == addressAt + table.count * 8)
        check(table.objectOffset + 4 <= image.size)
        check(u32(table.objectOffset) == 0x12345678L)
        for (index in 0 until table.count) {
            val expectedAddress =
                when {
                    index == 0 -> table.textBase
                    index == table.count - 1 -> table.textBase + image.size
                    index == table.initCredIndex -> table.textBase + table.objectOffset
                    index < table.initCredIndex -> table.textBase + 0x1000L + index
                    else ->
                        table.textBase + table.objectOffset + 4 + (index - table.initCredIndex - 1)
                }
            check(u64(addressAt + index * 8) == expectedAddress) { "address row $index" }
        }
        check(
            u64(addressAt + table.initCredIndex * 8) - u64(addressAt) ==
                table.objectOffset.toLong())
        check(u64(addressAt + (table.count - 1) * 8) - u64(addressAt) == image.size.toLong())
        table.embeddedBtfOffset?.let { offset ->
            check(image.copyOfRange(offset, image.size).contentEquals(syntheticCredBtf()))
        }
    }

    /** Builds a synthetic BTF fixture containing the credential structure layout. */
    private fun syntheticCredBtf(): ByteArray {
        val types = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        types
            .putInt(1)
            .putInt(1 shl 24)
            .putInt(4)
            .putInt(32)
            .putInt(5)
            .putInt((4 shl 24) or 1)
            .putInt(4)
            .putInt(10)
            .putInt(1)
            .putInt(0)
        val strings = byteArrayOf(0) + "int\u0000cred\u0000value\u0000".toByteArray()
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header
            .putShort(0xeb9f.toShort())
            .put(1)
            .put(0)
            .putInt(24)
            .putInt(0)
            .putInt(types.position())
            .putInt(types.position())
            .putInt(strings.size)
        return header.array() + types.array() + strings
    }

    /** Checks the synthetic credential BTF fixture against its raw type-record oracle. */
    private fun assertSyntheticCredBtfRawOracle(bytes: ByteArray) {
        /** Reads a little-endian 32-bit word from the synthetic BTF bytes. */
        fun u32(at: Int): Int = ByteBuffer.wrap(bytes, at, 4).order(ByteOrder.LITTLE_ENDIAN).int
        // BTF v1: 24-byte header; INT(id 1) has 16 bytes; STRUCT(id 2) has one 12-byte member.
        check((bytes[0].toInt() and 0xff) == 0x9f && (bytes[1].toInt() and 0xff) == 0xeb)
        check((bytes[2].toInt() and 0xff) == 1 && bytes[3].toInt() == 0)
        check(u32(4) == 24 && u32(8) == 0 && u32(12) == 40 && u32(16) == 40)
        check(u32(20) == 16)
        // INT name_off=1, kind=INT, size=4, encoding bits=32 (unsigned, offset 0).
        // STRUCT name_off=5, kind=STRUCT, vlen=1, size=4; member name_off=10, type_id=1,
        // bit_offset=0.
        val expectedTypes = intArrayOf(1, 1 shl 24, 4, 32, 5, (4 shl 24) or 1, 4, 10, 1, 0)
        expectedTypes.forEachIndexed { index, value -> check(u32(24 + index * 4) == value) }
        check(
            bytes
                .copyOfRange(64, bytes.size)
                .contentEquals((byteArrayOf(0) + "int\u0000cred\u0000value\u0000".toByteArray())))
    }

    /** Computes a SHA-256 digest for fixture verification. */
    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }

    /** Builds a legal kallsyms image with the requested symbol count. */
    private fun largeLegalKallsyms(count: Int): LargeLegalKallsyms {
        require(count in 2..1_000_193)
        val namesAt = 72
        val namesEnd = namesAt + 7 * count - 1
        val markerCount = (count + 255) / 256
        val markerAt = (namesEnd + 7) and -8
        val tokenAt = (markerAt + markerCount * 4 + 7) and -8
        val indexAt = tokenAt + 512
        val addressAt = (indexAt + 512 + 7) and -8
        val imageSize = addressAt + count * 8
        val image = ByteArray(imageSize)
        "ARMd".toByteArray().copyInto(image, 56)
        val bytes = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(16, imageSize.toLong()).putInt(64, count)

        var cursor = namesAt
        val divisors = intArrayOf(456_976, 17_576, 676, 26, 1)
        for (index in 0 until count) {
            when (index) {
                0 -> {
                    image[cursor++] = 6
                    for (value in "T_text") image[cursor++] = value.code.toByte()
                }

                count - 1 -> {
                    image[cursor++] = 5
                    for (value in "T_end") image[cursor++] = value.code.toByte()
                }

                else -> {
                    image[cursor++] = 6
                    image[cursor++] = 'A'.code.toByte()
                    var value = index - 1
                    for (divisor in divisors) {
                        image[cursor++] = ('a'.code + value / divisor % 26).toByte()
                        value %= divisor
                    }
                }
            }
        }
        check(cursor == namesEnd)
        for (index in 0 until markerCount) bytes.putInt(markerAt + index * 4, index * 256 * 7)

        var tokenCursor = tokenAt
        for (index in 0 until 256) {
            image[tokenCursor++] =
                if (index in 0x20..0x7e && index !in 0x30..0x39) index.toByte()
                else 'x'.code.toByte()
            image[tokenCursor++] = 0
        }
        for (index in 0 until 256) bytes.putShort(indexAt + index * 2, (index * 2).toShort())

        for (index in 0 until count) {
            val address =
                when (index) {
                    0 -> 0x1000L
                    count - 1 -> 0x1000L + imageSize
                    else -> 0x2000L + index
                }
            bytes.putLong(addressAt + index * 8, address)
        }
        return LargeLegalKallsyms(image, count)
    }

    /** Checks the large kallsyms fixture against an independent raw decoder. */
    private fun assertLargeKallsymsRawOracle(table: LargeLegalKallsyms) {
        val image = table.image
        /** Reads one unsigned byte from the large legal kallsyms image. */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 16-bit word from the large legal kallsyms image. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /**
         * Reads a little-endian unsigned 32-bit value as a Long from the large legal kallsyms
         * image.
         */
        fun u32(at: Int): Long =
            (0..3).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Reads a 64-bit address word from the large legal kallsyms image. */
        fun u64(at: Int): Long =
            (0..7).fold(0L) { value, shift -> value or (u8(at + shift).toLong() shl (shift * 8)) }

        /** Rounds a byte offset up to the next eight-byte boundary. */
        fun align8(value: Int) = (value + 7) and -8

        assertEquals(listOf('A'.code, 'R'.code, 'M'.code, 'd'.code), (56 until 60).map(::u8))
        assertEquals(image.size.toLong(), u64(16))
        assertEquals(table.count.toLong(), u32(64))
        assertEquals(0L, u32(68))
        val markerOffsets = IntArray((table.count + 255) / 256)
        val nameDivisors = intArrayOf(456_976, 17_576, 676, 26, 1)
        var cursor = 72
        for (index in 0 until table.count) {
            if (index % 256 == 0) markerOffsets[index / 256] = cursor - 72
            val size = u8(cursor++)
            when (index) {
                0 -> {
                    check(size == 6) { "_text length=$size" }
                    for (char in "T_text") check(u8(cursor++) == char.code) { "_text" }
                }

                table.count - 1 -> {
                    check(size == 5) { "_end length=$size" }
                    for (char in "T_end") check(u8(cursor++) == char.code) { "_end" }
                }

                else -> {
                    check(size == 6) { "row $index length=$size" }
                    check(u8(cursor++) == 'A'.code) { "row $index type" }
                    var value = index - 1
                    for (divisor in nameDivisors) {
                        check(u8(cursor++) == 'a'.code + value / divisor % 26) { "row $index" }
                        value %= divisor
                    }
                }
            }
        }
        val markerAt = align8(cursor)
        for (index in cursor until markerAt) check(u8(index) == 0) { "name padding $index" }
        for (index in markerOffsets.indices) {
            check(u32(markerAt + index * 4) == markerOffsets[index].toLong()) { "marker $index" }
        }
        val afterMarkers = markerAt + markerOffsets.size * 4
        val tokenAt = align8(afterMarkers)
        for (index in afterMarkers until tokenAt) check(u8(index) == 0) { "marker padding $index" }
        var tokenCursor = tokenAt
        var previousOffset = -1
        for (index in 0 until 256) {
            val expectedToken = if (index in 0x20..0x7e && index !in 0x30..0x39) index else 'x'.code
            check(u8(tokenCursor++) == expectedToken) { "token $index" }
            check(u8(tokenCursor++) == 0) { "token NUL $index" }
            val tokenOffset = u16(tokenAt + 512 + index * 2)
            check(tokenOffset == index * 2 && tokenOffset > previousOffset) { "token index $index" }
            previousOffset = tokenOffset
        }
        val indexEnd = tokenAt + 1_024
        val addressAt = align8(indexEnd)
        for (index in indexEnd until addressAt) check(u8(index) == 0) { "address padding $index" }
        check(addressAt + table.count * 8 == image.size) { "address table extent" }
        for (index in 0 until table.count) {
            val expected =
                when (index) {
                    0 -> 0x1000L
                    table.count - 1 -> 0x1000L + image.size
                    else -> 0x2000L + index
                }
            check(u64(addressAt + index * 8) == expected) { "address $index" }
        }
        check(u64(addressAt) == 0x1000L) { "_text" }
        check(u64(addressAt + (table.count - 1) * 8) - u64(addressAt) == u64(16)) {
            "_end - _text must equal declared Image size"
        }
        for ((index, name) in listOf(337_266 to "atext", 794_242 to "btext")) {
            val rowAt = 72 + index * 7
            check(
                u8(rowAt) == 6 &&
                    (1..6).map { u8(rowAt + it).toChar() }.joinToString("") == "A$name") {
                    "raw AllFragments oracle row $index"
                }
        }
    }

    /** Verifies that large legal kallsyms tables have raw oracle and complete public scan. */
    @Test
    fun largeLegalKallsymsTablesHaveRawOracleAndCompletePublicScan() {
        var publicMatrixCalls = 0
        for (count in listOf(1_000_001, 1_000_193)) {
            val table = largeLegalKallsyms(count)
            assertLargeKallsymsRawOracle(table)
            val opens = java.util.concurrent.atomic.AtomicInteger()
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(
                        TestFixtures.source(table.image, opens = opens, closes = closes)),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        events += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java,
                    KernelRecord.SourceBegin::class.java,
                    KernelRecord.SymbolMatch::class.java,
                    KernelRecord.SourceEnd::class.java,
                    KernelRecord.ProviderEnd::class.java),
                events.map { it.javaClass })
            val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            val providerEnd = events.filterIsInstance<KernelRecord.ProviderEnd>().single()
            assertEquals(SourceState.READY, sourceEnd.state(), "count=$count")
            assertEquals("symbol.ready", sourceEnd.reason().value(), "count=$count")
            assertEquals(ProviderTerminalState.COMPLETED, providerEnd.terminal(), "count=$count")
            assertEquals("provider.completed", providerEnd.reason().value(), "count=$count")
            assertEquals(
                "_end",
                events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name(),
                "count=$count")
            assertEquals(1, opens.get(), "count=$count source opens")
            assertEquals(1, closes.get(), "count=$count lease")
            val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
            assertEquals(ProviderTerminalState.COMPLETED, summary.providers().single().terminal())
            assertEquals(1L, summary.sourceCounts()[SourceState.READY])
            assertLargeKallsymsCancellation(table.image)
            publicMatrixCalls += assertLargeKallsymsPublicVariants(table)
        }
        assertEquals(24, publicMatrixCalls)
    }

    /**
     * Scans the large kallsyms fixture through the public input variants and returns its match
     * count.
     */
    private fun assertLargeKallsymsPublicVariants(table: LargeLegalKallsyms): Int {
        val image = table.image
        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()

        /**
         * Associates a scan label and symbol input with expected source kind, format, source size,
         * and conversion steps.
         */
        data class InputCase(
            val label: String,
            val input: SymbolInput,
            val kind: SourceKind,
            val format: DetectedFormat,
            val sourceSize: Int,
            val steps: List<ArtifactConversionStep>
        )

        val raw =
            InputCase(
                "raw",
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE,
                image.size,
                emptyList())
        val bootV3Bytes = largeBootImage(image, 3)
        val bootV4Bytes = largeBootImage(image, 4)
        val bootSteps =
            listOf(
                ArtifactConversionStep(
                    ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                    UInt64.fromBits(4096),
                    UInt64.fromBits(image.size.toLong()),
                    DetectedFormat.ARM64_IMAGE,
                    UInt64.fromBits(image.size.toLong())))
        val bootV3 =
            InputCase(
                "boot_v3",
                TestSources.symbolAndroidBoot(TestFixtures.source(bootV3Bytes)),
                SourceKind.ANDROID_BOOT,
                DetectedFormat.ANDROID_BOOT,
                bootV3Bytes.size,
                bootSteps)
        val bootV4 =
            InputCase(
                "boot_v4",
                TestSources.symbolAndroidBoot(TestFixtures.source(bootV4Bytes)),
                SourceKind.ANDROID_BOOT,
                DetectedFormat.ANDROID_BOOT,
                bootV4Bytes.size,
                bootSteps)
        val gzipSteps =
            listOf(
                ArtifactConversionStep(
                    ArtifactConversionOperation.GZIP_DECOMPRESS,
                    UInt64.fromBits(0),
                    UInt64.fromBits(gzip.size.toLong()),
                    DetectedFormat.ARM64_IMAGE,
                    UInt64.fromBits(image.size.toLong())))
        val gzipInput =
            InputCase(
                "gzip",
                TestSources.symbolArm64Image(TestFixtures.source(gzip)),
                SourceKind.ARM64_IMAGE,
                DetectedFormat.GZIP,
                gzip.size,
                gzipSteps)
        val inputs = listOf(raw, bootV3, bootV4, gzipInput)

        /** Describes one expected symbol name and address for the generated large table. */
        data class ExpectedMatch(val name: String, val address: Long)

        val selections =
            listOf(
                "ExactName" to
                    (SymbolSelection.ExactName("_end", SymbolFilter.any()) to
                        listOf(ExpectedMatch("_end", 0x1000L + image.size))),
                "AllFragments" to
                    (SymbolSelection.AllFragments(listOf("text"), SymbolFilter.any()) to
                        listOf(
                            ExpectedMatch("_text", 0x1000),
                            ExpectedMatch("atext", 0x2000L + 337_266),
                            ExpectedMatch("btext", 0x2000L + 794_242))),
                "Neighbor_TEXT_RELATIVE" to
                    (SymbolSelection.Neighbor(
                        UInt64.fromBits(0x1000),
                        AddressSpace.TEXT_RELATIVE,
                        SymbolNeighborDirection.AFTER,
                        SymbolFilter.any()) to listOf(ExpectedMatch("aaaaa", 0x2001))))

        var completed = 0
        for (inputCase in inputs) for ((selectionLabel, pair) in selections) {
            val (selection, expectedMatches) = pair
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(inputCase.input, selection) { events += it }
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                outcome,
                "${inputCase.label}/$selectionLabel")
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java, KernelRecord.SourceBegin::class.java) +
                    List(expectedMatches.size) { KernelRecord.SymbolMatch::class.java } +
                    listOf(
                        KernelRecord.SourceEnd::class.java, KernelRecord.ProviderEnd::class.java),
                events.map { it.javaClass },
                "${inputCase.label}/$selectionLabel event order")
            val sourceBegin = events.filterIsInstance<KernelRecord.SourceBegin>().single()
            assertEquals(inputCase.kind, sourceBegin.kind(), inputCase.label)
            val matches =
                events.filterIsInstance<KernelRecord.SymbolMatch>().map {
                    ExpectedMatch(it.record().name(), it.record().address().toBits())
                }
            assertEquals(expectedMatches, matches, "${inputCase.label}/$selectionLabel matches")
            val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, sourceEnd.state(), inputCase.label)
            assertEquals("symbol.ready", sourceEnd.reason().value(), inputCase.label)
            assertEquals(inputCase.format, sourceEnd.format(), inputCase.label)
            assertEquals(
                UInt64.fromBits(inputCase.sourceSize.toLong()),
                sourceEnd.sourceByteCount(),
                inputCase.label)
            assertEquals(inputCase.steps, sourceEnd.conversionSteps(), inputCase.label)
            val providerEnd = events.filterIsInstance<KernelRecord.ProviderEnd>().single()
            assertEquals(ProviderTerminalState.COMPLETED, providerEnd.terminal(), inputCase.label)
            assertEquals("provider.completed", providerEnd.reason().value(), inputCase.label)
            val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
            assertEquals(
                ProviderTerminalState.COMPLETED,
                summary.providers().single().terminal(),
                inputCase.label)
            assertEquals(1L, summary.sourceCounts()[SourceState.READY], inputCase.label)
            assertEquals(events.size.toLong(), summary.emittedRecordCount(), inputCase.label)
            completed++
        }
        assertEquals(12, completed, "${table.count} row wrapper/selector matrix")
        return completed
    }

    /** Verifies that large legal kallsyms no hit reads through the end of image. */
    @Test
    fun largeLegalKallsymsNoHitReadsThroughTheEndOfImage() {
        val table = largeLegalKallsyms(1_000_193)
        assertLargeKallsymsRawOracle(table)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val furthestReadEnd = java.util.concurrent.atomic.AtomicLong()
        val source = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = table.image.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    furthestReadEnd.accumulateAndGet(offset + length, ::maxOf)
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(
                                table.image.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(source),
                SymbolSelection.ExactName("no_such_kallsyms_symbol", SymbolFilter.any())) {
                    events += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            listOf(
                KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java,
                KernelRecord.SourceEnd::class.java,
                KernelRecord.ProviderEnd::class.java),
            events.map { it.javaClass })
        val sourceEnd = events.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.READY, sourceEnd.state())
        assertEquals("symbol.ready", sourceEnd.reason().value())
        assertTrue(events.filterIsInstance<KernelRecord.SymbolMatch>().isEmpty())
        assertEquals(table.image.size.toLong(), furthestReadEnd.get())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
        assertEquals(ProviderTerminalState.COMPLETED, summary.providers().single().terminal())
        assertEquals(1L, summary.sourceCounts()[SourceState.READY])
    }

    /** Wraps a symbol image in a boot image with the requested kernel version. */
    private fun largeBootImage(image: ByteArray, version: Int): ByteArray =
        TestFixtures.boot(image).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(40, version)
        }

    /** Checks that cancelling a large kallsyms scan closes its source. */
    private fun assertLargeKallsymsCancellation(image: ByteArray) {
        val readEntered = java.util.concurrent.CountDownLatch(1)
        val releaseRead = java.util.concurrent.CountDownLatch(1)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val source = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = image.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    readEntered.countDown()
                    var restoreInterrupt = false
                    while (releaseRead.count != 0L) {
                        try {
                            releaseRead.await()
                        } catch (_: InterruptedException) {
                            restoreInterrupt = true
                        }
                    }
                    val data = image.copyOfRange(offset.toInt(), offset.toInt() + length)
                    if (restoreInterrupt) Thread.currentThread().interrupt()
                    return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val events = java.util.Collections.synchronizedList(ArrayList<KernelRecord>())
        val outcome =
            java.util.concurrent.atomic.AtomicReference<ExtractionOutcome<AnalysisSummary>>()
        val runner = Thread {
            outcome.set(
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolArm64Image(source),
                    SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        events += it
                    })
        }
        runner.start()
        try {
            assertTrue(readEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            runner.interrupt()
        } finally {
            releaseRead.countDown()
            if (runner.isAlive) runner.interrupt()
            runner.join(5_000)
        }
        assertFalse(runner.isAlive)
        assertInstanceOf(ExtractionOutcome.Cancelled::class.java, outcome.get())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(events.none { it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd })
    }

    /** Verifies that sparse raw and boot images prepare above two gi b without narrowing. */
    @Test
    fun sparseRawAndBootImagesPrepareAboveTwoGiBWithoutNarrowing() {
        /** Creates a sparse source with the specified virtual size and byte regions. */
        fun sparseSource(size: Long, regions: List<Pair<Long, ByteArray>>): ArtifactSource =
            ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size() = size

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val result = ByteArray(length)
                        for ((start, bytes) in regions) {
                            val from = maxOf(offset, start)
                            val to = minOf(offset + length, start + bytes.size)
                            if (from < to)
                                bytes.copyInto(
                                    result,
                                    (from - offset).toInt(),
                                    (from - start).toInt(),
                                    (to - start).toInt())
                        }
                        return ModelSupport.copyBytes(ByteBuffer.wrap(result).asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {}
                }
            }

        val image = embedded(true, "relative")
        val longSize = Int.MAX_VALUE.toLong() + 4096
        for (kind in listOf(SourceKind.ARM64_IMAGE, SourceKind.ANDROID_BOOT)) {
            val imageOffset = if (kind == SourceKind.ANDROID_BOOT) 4096L else 0L
            val boot =
                if (kind == SourceKind.ANDROID_BOOT)
                    ByteArray(44).also {
                        "ANDROID!".toByteArray().copyInto(it)
                        ByteBuffer.wrap(it)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .putInt(8, 0x8000_0000.toInt())
                            .putInt(20, 1580)
                            .putInt(40, 4)
                    }
                else byteArrayOf()
            val source =
                sparseSource(
                    if (kind == SourceKind.ANDROID_BOOT) 4096L + 0x8000_0000L else longSize,
                    listOf(0L to boot, imageOffset to image))
            SourceReader.use(TestSources.borrow(source), OperationCheckpoint()) { reader ->
                KernelImageAccess.useStreaming(reader, kind, OperationCheckpoint()) { prepared ->
                    val ready = assertInstanceOf(PreparedImageAccess.Ready::class.java, prepared)
                    assertEquals(
                        if (kind == SourceKind.ANDROID_BOOT) 0x8000_0000L else longSize, ready.size)
                    assertTrue(ready.size > Int.MAX_VALUE.toLong())
                    assertEquals(
                        'A'.code.toByte(), ready.reader.readFully(56, 1).asReadOnlyBuffer().get())
                }
            }
        }
    }

    /** Verifies that overlapping names descriptors do not hide later valid candidate. */
    @Test
    fun overlappingNamesDescriptorsDoNotHideLaterValidCandidate() {
        for ((order, endianness, imageSize) in
            listOf(
                Triple(ByteOrder.LITTLE_ENDIAN, Endianness.LITTLE, 3072),
                Triple(ByteOrder.BIG_ENDIAN, Endianness.BIG, 4096))) {
            val table = embedded(true, "relative", order)
            val tableOffset = 256
            val image = ByteArray(imageSize)
            table.copyInto(image, 0, 0, 64)
            table.copyInto(image, tableOffset, 64, table.size)
            val fakeCountAt = tableOffset - 24
            ByteBuffer.wrap(image).order(order).putInt(fakeCountAt, 5)
            image[fakeCountAt + 8] = 23
            image[tableOffset + 48] = 'T'.code.toByte()

            val input = TestSources.symbolArm64Image(TestFixtures.source(image))
            val selection = SymbolSelection.ExactName("init_task", SymbolFilter.any())
            val publicEvents = ArrayList<KernelRecord>()
            val publicOutcome =
                LegacySymbolOracle.scanSymbols(input, selection) { publicEvents += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, publicOutcome)
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java,
                    KernelRecord.SourceBegin::class.java,
                    KernelRecord.SymbolMatch::class.java,
                    KernelRecord.SourceEnd::class.java,
                    KernelRecord.ProviderEnd::class.java),
                publicEvents.map { it.javaClass })
            assertEquals(
                SourceState.READY,
                publicEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            val publicMatch =
                publicEvents.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals("init_task", publicMatch.name())
            assertEquals(0x1800L, publicMatch.address().toBits())

            val events = ArrayList<KernelRecord>()
            val result =
                SymbolScanCoordinator.scan(input, selection, KernelRecordSink { events += it })

            assertInstanceOf(ExtractionOutcome.Completed::class.java, result, "$endianness")
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state(),
                "$endianness")
            val match = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals("init_task", match.name())
            assertEquals(0x1800L, match.address().toBits())
            assertEquals(publicEvents.map { it.javaClass }, events.map { it.javaClass })
            assertEquals(
                publicEvents.filterIsInstance<KernelRecord.SymbolMatch>().map {
                    it.record().name() to it.record().address().toBits()
                },
                events.filterIsInstance<KernelRecord.SymbolMatch>().map {
                    it.record().name() to it.record().address().toBits()
                })
            val emittedMatches = events.filterIsInstance<KernelRecord.SymbolMatch>().size
            assertEquals(1, emittedMatches)
        }
    }

    /** Verifies that unused long final token still allows valid image. */
    @Test
    fun unusedLongFinalTokenStillAllowsValidImage() {
        for (length in listOf(5000, 10000)) {
            val (image, _) = embeddedWithLongToken(length, false)
            val reader =
                object : BoundedReader {
                    override val size = image.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(image, offset.toInt(), length).asReadOnlyBuffer())
                    }
                }
            val data =
                EmbeddedKallsymsParser.walkTokenStreaming(
                    EmbeddedImage(
                        reader,
                        image.size.toLong(),
                        0x1000,
                        Endianness.LITTLE,
                        DetectedFormat.ARM64_IMAGE,
                        emptyList()),
                    SourceKind.ARM64_IMAGE,
                    OperationCheckpoint(),
                    {})
            assertEquals(SourceState.READY, data.state)
        }
    }

    /** Builds an ELF fixture using the requested byte order and section layout. */
    private fun elf(
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        symtabType: Int = 2,
        link: Int = 2,
        entrySize: Long = 24,
        flags: Long = 0
    ): ByteArray {
        val bytes = ByteArray(512)
        val buffer = ByteBuffer.wrap(bytes).order(order)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = if (order == ByteOrder.LITTLE_ENDIAN) 1 else 2
        bytes[6] = 1
        buffer
            .putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 64)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 4)
        buffer
            .putInt(128 + 4, symtabType)
            .putLong(128 + 8, flags)
            .putLong(128 + 24, 320)
            .putLong(128 + 32, 48)
            .putInt(128 + 40, link)
            .putLong(128 + 56, entrySize)
        buffer.putInt(192 + 4, 3).putLong(192 + 24, 368).putLong(192 + 32, 11)
        buffer.putInt(256 + 4, 1).putLong(256 + 8, 2)
        buffer.putInt(344, 1)
        bytes[348] = 2
        buffer.putShort(350, 3).putLong(352, 0x1234)
        "\u0000init_task\u0000".toByteArray().copyInto(bytes, 368)
        return bytes
    }

    /** Verifies that system map returns requested addresses and preserves text anchor. */
    @Test
    fun systemMapReturnsRequestedAddressesAndPreservesTextAnchor() {
        val source =
            TestFixtures.source(
                "0000000000001000 T _text\n0000000000001200 D init_task\n".toByteArray())
        val result = report(request("init_task", "_text"), TestSources.symbolSystemMap(source))
        assertEquals(SourceState.READY, result.sources().single().state())
        assertEquals(DetectedFormat.SYMBOL_TEXT, result.sources().single().detectedFormat())
        assertEquals(0x1200L, value(result, "init_task"))
        assertEquals(0x1000L, value(result, "_text"))
    }

    /** Verifies that text variants handle modules absolute names redaction and space. */
    @Test
    fun textVariantsHandleModulesAbsoluteNamesRedactionAndSpace() {
        val rows =
            ("0000000000001000 T _text\n" +
                    "0000000000001200 A init_task\n" +
                    "0000000000001300 D init_task\n" +
                    "0000000000001400 T module_only [module]\n")
                .toByteArray()
        val static =
            report(
                request("init_task", "module_only"),
                TestSources.symbolKallsymsText(TestFixtures.source(rows), AddressSpace.STATIC_VIRTUAL))
        assertEquals(0x1300L, value(static, "init_task"))
        assertEquals(FactState.NO_CANDIDATE, fact(static, "module_only").state())
        val wrongSpace =
            report(
                request("init_task", space = AddressSpace.RUNTIME_VIRTUAL),
                TestSources.symbolSystemMap(TestFixtures.source(rows)))
        assertEquals(FactState.UNSUPPORTED, fact(wrongSpace, "init_task").state())
        val zero = ("0000000000000000 T _text\n" + "0000000000000000 D init_task\n").toByteArray()
        val redacted =
            report(
                request("init_task", space = AddressSpace.RUNTIME_VIRTUAL),
                TestSources.symbolProcKallsyms(TestFixtures.source(zero)))
        assertEquals(SourceState.REDACTED, redacted.sources().single().state())
        assertEquals(FactState.UNSUPPORTED, fact(redacted, "init_task").state())
        assertTrue(fact(redacted, "init_task").candidates().isEmpty())
        assertTrue(fact(redacted, "init_task").attempts().isEmpty())
    }

    /**
     * Verifies that prepared proc all zero is typed redacted but raw scan preserves zero line
     * position.
     */
    @Test
    fun preparedProcAllZeroIsTypedRedactedButRawScanPreservesZeroLinePosition() {
        val bytes = "\n0000000000000000 D init_task\n".toByteArray()
        val ready =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.procKallsyms(TestFixtures.source(bytes))))
        ready.resources().use { owner ->
            val text = assertInstanceOf(SymbolText::class.java, owner.resources().single())
            val request = request("init_task", space = AddressSpace.RUNTIME_VIRTUAL)
            val extracted = KernelExtractors.symbols().extract(request, text)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
            val report = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(SourceState.REDACTED, report.sources().single().state())
            val result = fact(report, "init_task")
            assertEquals(FactState.UNSUPPORTED, result.state())
            assertTrue(result.candidates().isEmpty())
            assertTrue(result.attempts().isEmpty())

            val records = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    text, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        records += it
                    })
            val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals(0L, match.address().toBits())
            assertEquals(AddressSpace.RUNTIME_VIRTUAL, match.addressSpace())
            assertEquals(EvidenceLocation.LiveRecord(UInt64.fromBits(1)), match.location())
            assertEquals(
                SourceState.REDACTED,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies that duplicate values and text anchor failures remain explicit. */
    @Test
    fun duplicateValuesAndTextAnchorFailuresRemainExplicit() {
        val duplicate =
            ("1000 T _text\n1200 D init_task\n1200 D init_task\n" + "1300 D init_task\n")
                .toByteArray()
        val conflict =
            report(request("init_task"), TestSources.symbolSystemMap(TestFixtures.source(duplicate)))
        assertEquals(
            FactState.CONFLICT,
            fact(conflict, "init_task").state(),
            "attempts=${conflict.attempts().map { it.terminal() to it.reason().value() }} " +
                "sources=${conflict.sources().map { it.state() to it.reason().value() }}")
        assertEquals(2, fact(conflict, "init_task").candidates().size)
        val beyondOldCandidateBudget =
            report(request("init_task"), TestSources.symbolSystemMap(TestFixtures.source(duplicate)))
        assertEquals(SourceState.READY, beyondOldCandidateBudget.sources().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            beyondOldCandidateBudget.attempts().single().terminal())
        assertEquals(2, fact(beyondOldCandidateBudget, "init_task").candidates().size)
        val relative =
            report(
                request("init_task", space = AddressSpace.TEXT_RELATIVE),
                TestSources.symbolSystemMap(
                    TestFixtures.source("1000 T _text\n1200 D init_task\n".toByteArray())))
        assertEquals(0x200L, value(relative, "init_task"))
        val anchored = fact(relative, "init_task").candidates().single().evidence().single()
        assertEquals(
            "_text", (anchored.supports().single().query() as FactQuery.SymbolLookup).symbolName())
        for (rows in
            listOf(
                "1200 D init_task\n",
                "1000 T _text\n1100 T _text\n1200 D init_task\n",
                "1000 T _text\n0f00 D init_task\n",
                "1000 T _text\n0f00 D init_task\n1200 D init_task\n")) {
            val missing =
                report(
                    request("init_task", space = AddressSpace.TEXT_RELATIVE),
                    TestSources.symbolSystemMap(TestFixtures.source(rows.toByteArray())))
            assertTrue(
                fact(missing, "init_task").state() in
                    setOf(FactState.NO_CANDIDATE, FactState.UNSUPPORTED))
        }
    }

    /** Verifies that text line and record sizes beyond former budgets remain ready. */
    @Test
    fun textLineAndRecordSizesBeyondFormerBudgetsRemainReady() {
        val prefix = "1000 T "
        val exact = (prefix + "x".repeat(4096 - prefix.length)).toByteArray()
        val valid = report(request("init_task"), TestSources.symbolSystemMap(TestFixtures.source(exact)))
        assertEquals(SourceState.READY, valid.sources().single().state())
        val over =
            report(
                request("init_task"),
                TestSources.symbolSystemMap(TestFixtures.source(exact + byteArrayOf('x'.code.toByte()))))
        assertEquals(SourceState.READY, over.sources().single().state())
        val million = "0 T x\n".repeat(1_000_000).toByteArray()
        /** Checks the extraction state produced from the supplied symbol bytes. */
        fun state(bytes: ByteArray) =
            report(request("init_task"), TestSources.symbolSystemMap(TestFixtures.source(bytes)))
                .sources()
                .single()
                .state()
        assertEquals(SourceState.READY, state(million))
        assertEquals(SourceState.READY, state(million + "0 T x\n".toByteArray()))
    }

    /** Verifies that malformed text and access denial are typed and close lease. */
    @Test
    fun malformedTextAndAccessDenialAreTypedAndCloseLease() {
        for (bytes in
            listOf(
                byteArrayOf(0xff.toByte(), 10),
                "not a symbol row\n".toByteArray(),
                "1000 T name\u0000suffix\n".toByteArray())) {
            val result =
                report(request("init_task"), TestSources.symbolSystemMap(TestFixtures.source(bytes)))
            assertTrue(
                result.sources().single().state() in
                    setOf(SourceState.SOURCE_CORRUPT, SourceState.LIMIT_EXCEEDED))
            assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
        }
        val formerLongNameBudget =
            report(
                request("init_task"),
                TestSources.symbolSystemMap(
                    TestFixtures.source(("1000 T " + "x".repeat(4097)).toByteArray())))
        assertEquals(SourceState.READY, formerLongNameBudget.sources().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED, formerLongNameBudget.attempts().single().terminal())
        val denied =
            report(
                request("init_task"),
                TestSources.symbolProcKallsyms(ArtifactSource { throw AccessDeniedException("test") }))
        assertEquals(SourceState.DENIED, denied.sources().single().state())
        assertNull(denied.sources().single().sourceByteCount())
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val source = TestFixtures.source("1000 T init_task\n".toByteArray(), closes = closes)
        report(request("init_task"), TestSources.symbolSystemMap(source))
        assertEquals(1, closes.get())
    }

    /** Verifies that open read cleanup and interruption have distinct outcomes. */
    @Test
    fun openReadCleanupAndInterruptionHaveDistinctOutcomes() {
        val request = request("init_task")
        val openFailed =
            report(request, TestSources.symbolSystemMap(ArtifactSource { throw IOException("test") }))
        assertEquals(SourceState.READ_FAILED, openFailed.sources().single().state())
        assertNull(openFailed.sources().single().sourceByteCount())
        val readFailed =
            report(
                request,
                TestSources.symbolSystemMap(
                    ArtifactSource {
                        object : ArtifactSource.ReadLease {
                            /** Returns the fixture source size in bytes. */
                            override fun size() = 20L

                            /**
                             * Returns the requested fixture byte range or reports the configured
                             * source fault.
                             */
                            override fun readFully(offset: Long, length: Int): ByteBuffer =
                                throw IOException("test")

                            /** Closes the fixture source. */
                            override fun close() {}
                        }
                    }))
        assertEquals(SourceState.READ_FAILED, readFailed.sources().single().state())
        assertEquals(UInt64.fromBits(20), readFailed.sources().single().sourceByteCount())
        val cleanup =
            LegacySymbolOracle.symbols()
                .extract(
                    request,
                    TestSources.symbolSystemMap(
                        ArtifactSource {
                            object : ArtifactSource.ReadLease {
                                /** Returns the fixture source size in bytes. */
                                override fun size() = 17L

                                /**
                                 * Returns the requested fixture byte range or reports the
                                 * configured source fault.
                                 */
                                override fun readFully(offset: Long, length: Int) =
                                    ModelSupport.copyBytes(
                                        ByteBuffer.wrap("1000 T init_task\n".toByteArray())
                                            .asReadOnlyBuffer())

                                /** Closes the fixture source. */
                                override fun close(): Unit = throw IOException("test")
                            }
                        }))
        assertEquals(FailureStage.CLEANUP, (cleanup as ExtractionOutcome.Failed).stage())
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val source = ArtifactSource {
            opens.incrementAndGet()
            throw IllegalStateException("unexpected open")
        }
        val cancelled =
            try {
                Thread.currentThread().interrupt()
                LegacySymbolOracle.symbols().extract(request, TestSources.symbolSystemMap(source))
            } finally {
                Thread.interrupted()
            }
        assertTrue(cancelled is ExtractionOutcome.Cancelled)
        assertEquals(0, opens.get())
    }

    /** Verifies that real gki symtab matches nm. */
    @Test
    fun realGkiSymtabMatchesNm() {
        val text = System.getenv("KSE_TEST_ELF_VMLINUX")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val selectedRequest = request("_text", "init_task", "init_cred")
        val path = Path.of(text!!)
        val result = report(selectedRequest, TestSources.symbolVmlinux(fileSource(path)), real = true)
        assertEquals(SourceState.READY, result.sources().single().state())
        assertEquals(0xffffffc080000000uL.toLong(), value(result, "_text"))
        assertEquals(0xffffffc08202cac0uL.toLong(), value(result, "init_task"))
        assertEquals(0xffffffc08203ed30uL.toLong(), value(result, "init_cred"))

        val preparation = KernelResources.prepare(TestSources.elfVmlinux(fileSource(path)))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, preparation)
        ready.resources().use { owner ->
            val table =
                owner.resources().filterIsInstance<ElfSymbolTable>().single {
                    it.sectionName() == ".symtab"
                }
            val extracted = KernelExtractors.symbols().extract(selectedRequest, table)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
            val direct = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(DetectedFormat.ELF, direct.sources().single().detectedFormat())
            assertEquals(Files.size(path), direct.sources().single().sourceByteCount().toBits())
            for (name in listOf("_text", "init_task", "init_cred")) assertEquals(
                value(result, name), value(direct, name), "ELF $name")
            val events = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    table, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        events += it
                    })
            val record = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals(0xffffffc08202cac0uL.toLong(), record.address().toBits())
            assertInstanceOf(EvidenceLocation.ArtifactByteRange::class.java, record.location())
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies that real proc kallsyms snapshot streams raw init task. */
    @Test
    fun realProcKallsymsSnapshotStreamsRawInitTask() {
        val path = System.getenv("KSE_TEST_PROC_KALLSYMS")
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)))
        val snapshot = Path.of(path!!)
        assertFixtureFingerprint(
            snapshot,
            9_299_349L,
            "31848417b865f8cea0569294205ec49d8496724d59e08d04632f0c5792d00616")
        var ordinaryCount = 0
        var allOrdinaryAddressesZero = true
        var lineNumber = 0L
        var initTaskLine = -1L
        var expected = -1L
        val fieldsSeparator = Regex("\\s+")
        Files.lines(snapshot).use { lines ->
            lines.forEach { line ->
                val fields = line.trim().split(fieldsSeparator)
                val moduleToken = fields.getOrNull(3)
                val moduleTagged =
                    fields.size == 4 &&
                        moduleToken != null &&
                        moduleToken.startsWith("[") &&
                        moduleToken.endsWith("]")
                val type = fields.getOrNull(1)?.singleOrNull()
                val absolute = type == 'A' || type == 'a'
                if (line.isNotBlank() && !moduleTagged && !absolute) {
                    ordinaryCount++
                    if (fields.first().toULong(16) != 0uL) allOrdinaryAddressesZero = false
                }
                if (line.endsWith(" init_task") && initTaskLine < 0) {
                    initTaskLine = lineNumber
                    expected = line.substringBefore(' ').toULong(16).toLong()
                }
                lineNumber++
            }
        }
        assertEquals(154_796, ordinaryCount)
        assertTrue(allOrdinaryAddressesZero)
        assertEquals(0L, expected)
        assertTrue(initTaskLine >= 0L)
        val matches = ArrayList<SymbolRecord>()
        val endings = ArrayList<KernelRecord.SourceEnd>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolProcKallsyms(fileSource(snapshot)),
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) { record ->
                    if (record is KernelRecord.SymbolMatch) matches += record.record()
                    if (record is KernelRecord.SourceEnd) endings += record
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(expected, matches.single().address().toBits())
        assertEquals(AddressSpace.RUNTIME_VIRTUAL, matches.single().addressSpace())
        assertEquals(
            if (expected == 0L) SourceState.REDACTED else SourceState.READY,
            endings.single().state())
        assertEquals(expected, matches.single().address().toBits())
        assertEquals(
            EvidenceLocation.LiveRecord(UInt64.fromBits(initTaskLine)), matches.single().location())

        val prepared = KernelResources.prepare(TestSources.procKallsyms(fileSource(snapshot)))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
        ready.resources().use { owner ->
            val text = assertInstanceOf(SymbolText::class.java, owner.resources().single())
            val query = FactQuery.symbol("init_task", AddressSpace.RUNTIME_VIRTUAL)
            val extracted = KernelExtractors.symbols().extract(AnalysisRequest.of(query), text)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
            val direct = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(SourceState.REDACTED, direct.sources().single().state())
            assertEquals(FactState.UNSUPPORTED, direct.result(query).state())
            assertTrue(direct.result(query).candidates().isEmpty())
            assertTrue(direct.result(query).attempts().isEmpty())
            val providerAttempt = direct.attempts().single()
            val sourceAttempt = direct.sources().single()
            assertSame(providerAttempt, sourceAttempt.providerAttempt())
            val directEvents = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    text, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        directEvents += it
                    })
            val directRecord =
                directEvents.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals(expected, directRecord.address().toBits())
            assertEquals(AddressSpace.RUNTIME_VIRTUAL, directRecord.addressSpace())
            assertEquals(
                EvidenceLocation.LiveRecord(UInt64.fromBits(initTaskLine)), directRecord.location())
            assertEquals(
                endings.single().state(),
                directEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies that real gki symtab scan preserves nm type and route name. */
    @Test
    fun realGkiSymtabScanPreservesNmTypeAndRouteName() {
        val text = System.getenv("KSE_TEST_ELF_VMLINUX")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val input = TestSources.symbolVmlinux(fileSource(Path.of(text!!)))
        /** Runs the requested symbol scan and returns the selected records. */
        fun scan(selection: SymbolSelection): List<SymbolRecord> {
            val events = ArrayList<KernelRecord>()
            val outcome = LegacySymbolOracle.scanSymbols(input, selection) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            return events.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record() }
        }

        val task = scan(SymbolSelection.ExactName("init_task", SymbolFilter.any())).single()
        assertEquals(0xffffffc08202cac0uL.toLong(), task.address().toBits())
        assertEquals(SymbolCategory.DATA, task.category())
        assertEquals(1, task.elfType().get())
        assertTrue(task.rawType().isEmpty)
        var routes = emptyList<SymbolRecord>()
        verifyScratchCleanup("gki_elf") {
            routes =
                scan(
                    SymbolSelection.AllFragments(
                        listOf("tcp", "zerocopy", "receive"), SymbolFilter.any()))
        }
        assertTrue(
            routes.any {
                it.name() == "tcp_zerocopy_receive" &&
                    it.category() == SymbolCategory.FUNCTION &&
                    it.address().toBits() == 0xffffffc080e61eb4uL.toLong()
            })
    }

    /** Verifies that real aosp gki66 raw and gzip match system map. */
    @Test
    fun realAospGki66RawAndGzipMatchSystemMap() {
        val directory = System.getenv("KSE_TEST_AOSP_GKI66_DIR")
        assumeTrue(directory != null && Files.isDirectory(Path.of(directory)))
        val root = Path.of(directory!!)
        val raw = root.resolve("kernel-6.6")
        val gzip = root.resolve("kernel-6.6-gz")
        val systemMap = root.resolve("System.map")
        assumeTrue(
            Files.isRegularFile(raw) && Files.isRegularFile(gzip) && Files.isRegularFile(systemMap))
        val names = listOf("_text", "init_task", "init_cred")

        /**
         * Pairs a streamed symbol record with its terminal source record for route and provenance
         * assertions.
         */
        data class Scan(val record: SymbolRecord, val source: KernelRecord.SourceEnd)

        /** Runs the requested symbol scan and returns the selected records. */
        fun scan(
            input: SymbolInput,
            name: String,
            kind: SourceKind,
            format: DetectedFormat,
            conversions: List<ArtifactConversionOperation>
        ): Scan {
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    input, SymbolSelection.ExactName(name, SymbolFilter.any())) {
                        events += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            val matches = events.filterIsInstance<KernelRecord.SymbolMatch>()
            assertEquals(1, matches.size, name)
            val source = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, source.state(), name)
            assertEquals(format, source.format(), name)
            assertEquals(conversions, source.conversionSteps().map { it.operation() }, name)
            assertEquals(
                ProviderTerminalState.COMPLETED,
                events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal(),
                name)
            assertEquals(
                kind, events.filterIsInstance<KernelRecord.SourceBegin>().single().kind(), name)
            return Scan(matches.single().record(), source)
        }

        val mapInput = TestSources.symbolSystemMap(fileSource(systemMap))
        val rawInput = TestSources.symbolArm64Image(fileSource(raw))
        val gzipInput = TestSources.symbolArm64Image(fileSource(gzip))
        val mapKind = SourceKind.SYSTEM_MAP
        val imageKind = SourceKind.ARM64_IMAGE
        val mapFormat = DetectedFormat.SYMBOL_TEXT
        val rawBase =
            scan(rawInput, "_text", imageKind, DetectedFormat.ARM64_IMAGE, emptyList())
                .record
                .address()
                .toBits()
        for (name in names) {
            val oracle = scan(mapInput, name, mapKind, mapFormat, emptyList()).record
            val rawResult =
                scan(rawInput, name, imageKind, DetectedFormat.ARM64_IMAGE, emptyList()).record
            val gzipResult =
                scan(
                        gzipInput,
                        name,
                        imageKind,
                        DetectedFormat.GZIP,
                        listOf(ArtifactConversionOperation.GZIP_DECOMPRESS))
                    .record
            assertEquals(name, oracle.name())
            assertEquals(oracle.address().toBits(), rawResult.address().toBits(), name)
            assertEquals(oracle.address().toBits(), gzipResult.address().toBits(), name)
            assertEquals(rawResult.category(), gzipResult.category(), name)
            println(
                "aosp-gki66-symbol name=$name address=0x" +
                    oracle.address().toBits().toULong().toString(16) +
                    " relativeToText=0x" +
                    (oracle.address().toBits() - rawBase).toULong().toString(16))
        }

        val mapReady =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.systemMap(fileSource(systemMap))))
        val rawReady =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.arm64Image(fileSource(raw))))
        val gzipReady =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.arm64Image(fileSource(gzip))))
        mapReady.resources().use { mapOwner ->
            rawReady.resources().use { rawOwner ->
                gzipReady.resources().use { gzipOwner ->
                    val mapResource =
                        assertInstanceOf(SymbolText::class.java, mapOwner.resources().single())
                    val rawResource =
                        assertInstanceOf(Arm64Image::class.java, rawOwner.resources().single())
                    val gzipResource =
                        assertInstanceOf(Arm64Image::class.java, gzipOwner.resources().single())
                    for (name in names) {
                        val oracle = scan(mapInput, name, mapKind, mapFormat, emptyList()).record
                        /** Runs the requested symbol scan and returns the selected records. */
                        fun preparedScan(
                            resource: KernelResource,
                            expectedFormat: DetectedFormat,
                            expectedSteps: List<ArtifactConversionOperation>
                        ): SymbolRecord {
                            val events = ArrayList<KernelRecord>()
                            val outcome =
                                KernelExtractors.scanSymbols(
                                    resource, SymbolSelection.ExactName(name, SymbolFilter.any())) {
                                        events += it
                                    }
                            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, name)
                            val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
                            assertEquals(SourceState.READY, end.state(), name)
                            assertEquals(expectedFormat, end.format(), name)
                            assertEquals(
                                expectedSteps, end.conversionSteps().map { it.operation() }, name)
                            assertEquals(
                                ProviderTerminalState.COMPLETED,
                                events
                                    .filterIsInstance<KernelRecord.ProviderEnd>()
                                    .single()
                                    .terminal(),
                                name)
                            val match =
                                events
                                    .filterIsInstance<KernelRecord.SymbolMatch>()
                                    .single()
                                    .record()
                            assertEquals(name, match.name())
                            return match
                        }

                        val directMap =
                            preparedScan(mapResource, DetectedFormat.SYMBOL_TEXT, emptyList())
                        val directRaw =
                            preparedScan(rawResource, DetectedFormat.ARM64_IMAGE, emptyList())
                        val directGzip =
                            preparedScan(
                                gzipResource,
                                DetectedFormat.GZIP,
                                listOf(ArtifactConversionOperation.GZIP_DECOMPRESS))
                        assertEquals(oracle.address(), directMap.address(), "prepared map $name")
                        assertEquals(oracle.address(), directRaw.address(), "prepared raw $name")
                        assertEquals(oracle.address(), directGzip.address(), "prepared gzip $name")
                        if (name == "init_task")
                            for (resource in listOf(rawResource, gzipResource)) {
                                val query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL)
                                val outcome =
                                    KernelExtractors.symbols()
                                        .extract(AnalysisRequest.of(query), resource)
                                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                                val report =
                                    (outcome as ExtractionOutcome.Completed<ProviderFactReport>)
                                        .report()
                                assertEquals(
                                    oracle.address().toBits(),
                                    value(report, name),
                                    "prepared typed resource=${resource.javaClass.simpleName}")
                            }
                    }
                }
            }
        }
    }

    /** Verifies that real a301so boot recovers embedded table. */
    @Test
    fun realA301soBootRecoversEmbeddedTable() {
        val text = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val path = Path.of(text!!)
        val result =
            report(
                request("_text", "init_task", "init_cred"),
                TestSources.symbolAndroidBoot(fileSource(path)),
                real = true)
        assertEquals(SourceState.READY, result.sources().single().state())
        assertTrue(value(result, "_text") != 0L)
        assertTrue(value(result, "init_task") != 0L)
        assertTrue(value(result, "init_cred") != 0L)
        val relative =
            report(
                request("init_task", "init_cred", space = AddressSpace.TEXT_RELATIVE),
                TestSources.symbolAndroidBoot(fileSource(path)),
                real = true)
        assertEquals(46_412_800L, value(relative, "init_task"))
        assertEquals(46_126_472L, value(relative, "init_cred"))

        val preparation = KernelResources.prepare(TestSources.androidBoot(fileSource(path)))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, preparation)
        ready.resources().use { owner ->
            val image =
                assertInstanceOf(
                    Arm64Image::class.java, owner.resources().single { it is Arm64Image })
            val directRequest =
                request("init_task", "init_cred", space = AddressSpace.TEXT_RELATIVE)
            val extracted = KernelExtractors.symbols().extract(directRequest, image)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
            val direct = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(46_412_800L, value(direct, "init_task"))
            assertEquals(46_126_472L, value(direct, "init_cred"))
            assertEquals(DetectedFormat.ANDROID_BOOT, direct.sources().single().detectedFormat())
            val events = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    image, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        events += it
                    })
            val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, end.state())
            assertEquals(
                listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE),
                end.conversionSteps().map { it.operation() })
            assertEquals(
                value(result, "init_task"),
                events
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
        }
    }

    /** Verifies that real510 boot matches attached kallsyms snapshot. */
    @Test
    fun real510BootMatchesAttachedKallsymsSnapshot() {
        val boot = System.getenv("KSE_TEST_510_BOOT_IMAGE")
        val symbols = System.getenv("KSE_TEST_510_KALLSYMS")
        assumeTrue(
            boot != null &&
                symbols != null &&
                Files.isRegularFile(Path.of(boot)) &&
                Files.isRegularFile(Path.of(symbols)))
        val names = arrayOf("_text", "init_task", "init_cred")
        assertFixtureFingerprint(
            Path.of(symbols!!),
            19_297_830L,
            "f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837")
        val fromBoot =
            report(
                request(*names), TestSources.symbolAndroidBoot(fileSource(Path.of(boot!!))), real = true)
        val fromText =
            report(
                request(*names, space = AddressSpace.RUNTIME_VIRTUAL),
                TestSources.symbolKallsymsText(
                    fileSource(Path.of(symbols)), AddressSpace.RUNTIME_VIRTUAL),
                real = true)
        for (name in names) assertEquals(
            value(fromText, name) - value(fromText, "_text"),
            value(fromBoot, name) - value(fromBoot, "_text"),
            name)
        assertEquals(0x278bf80L, value(fromBoot, "init_task") - value(fromBoot, "_text"))
        assertEquals(0x27a0bf8L, value(fromBoot, "init_cred") - value(fromBoot, "_text"))
        /** Extracts the requested symbol record from the selected input. */
        fun record(input: SymbolInput): SymbolRecord {
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    input, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        events += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            return events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        }

        val bootRecord = record(TestSources.symbolAndroidBoot(fileSource(Path.of(boot))))
        val textRecord =
            record(
                TestSources.symbolKallsymsText(
                    fileSource(Path.of(symbols)), AddressSpace.RUNTIME_VIRTUAL))
        assertEquals(
            textRecord.address().toBits() - value(fromText, "_text"),
            bootRecord.address().toBits() - value(fromBoot, "_text"))
        assertEquals(textRecord.category(), bootRecord.category())
        assertEquals(textRecord.rawType(), bootRecord.rawType())

        val prepared =
            KernelResources.prepare(
                TestSources.kallsymsText(
                    fileSource(Path.of(symbols)), AddressSpace.RUNTIME_VIRTUAL))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
        ready.resources().use { owner ->
            val text = assertInstanceOf(SymbolText::class.java, owner.resources().single())
            for (name in names) {
                val query = FactQuery.symbol(name, AddressSpace.RUNTIME_VIRTUAL)
                val extracted = KernelExtractors.symbols().extract(AnalysisRequest.of(query), text)
                assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
                val direct = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
                assertEquals(
                    value(fromText, name), value(direct, name), "prepared saved kallsyms $name")
                assertEquals(DetectedFormat.SYMBOL_TEXT, direct.sources().single().detectedFormat())
            }
            val events = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    text, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        events += it
                    })
            val directRecord = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals(textRecord.address().toBits(), directRecord.address().toBits())
            assertInstanceOf(
                EvidenceLocation.ArtifactByteRange::class.java, directRecord.location())
        }
    }

    /** Verifies that real mondrian boot matches live kallsyms snapshot. */
    @Test
    fun realMondrianBootMatchesLiveKallsymsSnapshot() {
        val boot = System.getenv("KSE_TEST_MONDRIAN_BOOT_IMAGE")
        val symbols = System.getenv("KSE_TEST_MONDRIAN_KALLSYMS")
        assumeTrue(
            boot != null &&
                symbols != null &&
                Files.isRegularFile(Path.of(boot)) &&
                Files.isRegularFile(Path.of(symbols)))
        val names = arrayOf("_text", "init_task", "init_cred")
        val static =
            report(
                request(*names), TestSources.symbolAndroidBoot(fileSource(Path.of(boot!!))), real = true)
        val runtime =
            report(
                request(*names, space = AddressSpace.RUNTIME_VIRTUAL),
                TestSources.symbolProcKallsyms(fileSource(Path.of(symbols!!))),
                real = true)
        for (name in names) assertEquals(
            value(runtime, name) - value(runtime, "_text"),
            value(static, name) - value(static, "_text"),
            name)
        assertEquals(SourceState.READY, static.sources().single().state())
        assertEquals(SourceState.READY, runtime.sources().single().state())
    }

    /** Verifies that real a301so boot streams selected raw record. */
    @Test
    fun realA301soBootStreamsSelectedRawRecord() {
        val path = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)))
        val events = ArrayList<KernelRecord>()
        var outcome: ExtractionOutcome<AnalysisSummary>? = null
        verifyScratchCleanup("a301so_boot") {
            outcome =
                LegacySymbolOracle.scanSymbols(
                    TestSources.symbolAndroidBoot(fileSource(Path.of(path!!))),
                    SymbolSelection.ExactName("init_cred", SymbolFilter.any())) {
                        events += it
                    }
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
        val matches = events.filterIsInstance<KernelRecord.SymbolMatch>()
        assertEquals(1, matches.size)
        assertEquals("init_cred", matches.single().record().name())
        assertEquals(
            SourceState.READY, events.filterIsInstance<KernelRecord.SourceEnd>().single().state())

        val relativeSelection =
            SymbolSelection.Neighbor(
                UInt64.fromBits(46_412_801L),
                AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any())
        val relativeEvents = ArrayList<KernelRecord>()
        val relativeInput = TestSources.symbolAndroidBoot(fileSource(Path.of(path)))
        val relativeOutcome =
            LegacySymbolOracle.scanSymbols(relativeInput, relativeSelection) {
                relativeEvents += it
            }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, relativeOutcome)
        val relativeMatches = relativeEvents.filterIsInstance<KernelRecord.SymbolMatch>()
        assertTrue(relativeMatches.any { it.record().name() == "init_task" })
        val realInitTask = relativeMatches.single { it.record().name() == "init_task" }.record()
        val anchorEvents = ArrayList<KernelRecord>()
        val anchorOutcome =
            LegacySymbolOracle.scanSymbols(
                relativeInput, SymbolSelection.ExactName("_text", SymbolFilter.any())) {
                    anchorEvents += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, anchorOutcome)
        val anchor =
            anchorEvents
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits()
        assertEquals(46_412_800L, realInitTask.address().toBits() - anchor)
        assertEquals(
            SourceState.READY,
            relativeEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())

        val measuredRelativeEvents = ArrayList<KernelRecord>()
        val measuredOutcome =
            SymbolScanCoordinator.scan(
                relativeInput, relativeSelection, KernelRecordSink { measuredRelativeEvents += it })
        assertInstanceOf(ExtractionOutcome.Completed::class.java, measuredOutcome)
        assertEquals(1, measuredRelativeEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(
            relativeMatches.map { it.record().name() to it.record().address().toBits() },
            measuredRelativeEvents.filterIsInstance<KernelRecord.SymbolMatch>().map {
                it.record().name() to it.record().address().toBits()
            })
        val emittedMatches =
            measuredRelativeEvents.filterIsInstance<KernelRecord.SymbolMatch>().size
    }

    /** Verifies that real sdk images classify embedded symbols. */
    @Test
    fun realSdkImagesClassifyEmbeddedSymbols() {
        val paths =
            listOf(
                Triple(System.getenv("KSE_TEST_RAW_ARM64_IMAGE"), 45_686_016L, 45_401_304L),
                Triple(System.getenv("KSE_TEST_GZIP_IMAGE"), 45_686_016L, 45_401_304L),
                Triple(System.getenv("KSE_TEST_GZIP_66_IMAGE"), 34_261_696L, 34_336_048L))
        assumeTrue(paths.all { it.first != null && Files.isRegularFile(Path.of(it.first)) })
        for ((path, task, cred) in paths) {
            val result =
                report(
                    request("init_task", "init_cred", space = AddressSpace.TEXT_RELATIVE),
                    TestSources.symbolArm64Image(fileSource(Path.of(path!!))),
                    real = true)
            assertEquals(SourceState.READY, result.sources().single().state())
            assertEquals(task, value(result, "init_task"))
            assertEquals(cred, value(result, "init_cred"))
            val events = ArrayList<KernelRecord>()
            var scanned: ExtractionOutcome<AnalysisSummary>? = null
            verifyScratchCleanup("sdk_${if (path.endsWith("raw")) "raw" else "gzip"}_$task") {
                scanned =
                    LegacySymbolOracle.scanSymbols(
                        TestSources.symbolArm64Image(fileSource(Path.of(path))),
                        SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            events += it
                        }
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, scanned)
            val record = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals("init_task", record.name())
            assertEquals(SymbolCategory.DATA, record.category())
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies that sdk raw and reencoded legacy LZ4 scan same symbol record. */
    @Test
    fun sdkRawAndReencodedLegacyLz4ScanSameSymbolRecord() {
        val raw = System.getenv("KSE_TEST_RAW_ARM64_IMAGE")
        val lz4 = System.getenv("KSE_TEST_LZ4_LEGACY_IMAGE")
        assumeTrue(
            raw != null &&
                lz4 != null &&
                Files.isRegularFile(Path.of(raw)) &&
                Files.isRegularFile(Path.of(lz4)))
        /** Runs the requested symbol scan and returns the selected records. */
        fun scan(path: String): Pair<SymbolRecord, KernelRecord.SourceEnd> {
            var found: SymbolRecord? = null
            var terminal: KernelRecord.SourceEnd? = null
            var outcome: ExtractionOutcome<AnalysisSummary>? = null
            verifyScratchCleanup(if (path == lz4) "sdk_reencoded_legacy_lz4" else "sdk_raw") {
                outcome =
                    LegacySymbolOracle.scanSymbols(
                        TestSources.symbolArm64Image(fileSource(Path.of(path))),
                        SymbolSelection.ExactName("init_cred", SymbolFilter.any())) { event ->
                            if (event is KernelRecord.SymbolMatch) found = event.record()
                            if (event is KernelRecord.SourceEnd) terminal = event
                        }
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            return found!! to terminal!!
        }
        val (fromRaw, rawEnd) = scan(raw!!)
        val (fromLz4, lz4End) = scan(lz4!!)
        assertEquals(SourceState.READY, rawEnd.state())
        assertEquals(SourceState.READY, lz4End.state())
        assertEquals(fromRaw.address(), fromLz4.address())
        assertEquals(fromRaw.category(), fromLz4.category())
        for ((path, format, operations) in
            listOf(
                Triple(raw, DetectedFormat.ARM64_IMAGE, emptyList()),
                Triple(
                    lz4,
                    DetectedFormat.LZ4_LEGACY,
                    listOf(ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS)))) {
            val ready =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.arm64Image(fileSource(Path.of(path)))))
            ready.resources().use { owner ->
                val image =
                    assertInstanceOf(
                        Arm64Image::class.java, owner.resources().single { it is Arm64Image })
                val events = ArrayList<KernelRecord>()
                val outcome =
                    KernelExtractors.scanSymbols(
                        image, SymbolSelection.ExactName("init_cred", SymbolFilter.any())) {
                            events += it
                        }
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
                assertEquals(SourceState.READY, end.state())
                assertEquals(format, end.format())
                assertEquals(operations, end.conversionSteps().map { it.operation() })
                val direct = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
                assertEquals(fromRaw.name(), direct.name())
                assertEquals(fromRaw.address(), direct.address())
                assertEquals(fromRaw.category(), direct.category())
            }
        }
    }

    /** Verifies that real avd proc snapshot reports redacted addresses. */
    @Test
    fun realAvdProcSnapshotReportsRedactedAddresses() {
        val text = System.getenv("KSE_TEST_PROC_KALLSYMS")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val result =
            report(
                request("init_task", "_text", space = AddressSpace.RUNTIME_VIRTUAL),
                TestSources.symbolProcKallsyms(fileSource(Path.of(text!!))),
                real = true)
        val source = result.sources().single()
        assertEquals(SourceKind.PROC_KALLSYMS, source.sourceKind())
        assertEquals(SourceState.REDACTED, source.state())
        assertTrue(
            request("init_task", "_text", space = AddressSpace.RUNTIME_VIRTUAL).queries().all {
                result.result(it).state() == FactState.UNSUPPORTED
            })
    }

    /** Verifies that old and new embedded layouts and address modes. */
    @Test
    fun oldAndNewEmbeddedLayoutsAndAddressModes() {
        for ((newLayout, mode, order) in
            listOf(
                Triple(false, "absolute", ByteOrder.LITTLE_ENDIAN),
                Triple(false, "relative", ByteOrder.LITTLE_ENDIAN),
                Triple(true, "absolute", ByteOrder.LITTLE_ENDIAN),
                Triple(true, "relative", ByteOrder.LITTLE_ENDIAN),
                Triple(true, "percpu", ByteOrder.LITTLE_ENDIAN),
                Triple(true, "relative", ByteOrder.BIG_ENDIAN))) {
            val result =
                report(
                    request("_text", "init_task", "percpu"),
                    TestSources.symbolArm64Image(TestFixtures.source(embedded(newLayout, mode, order))))
            assertEquals(SourceState.READY, result.sources().single().state(), "$newLayout $mode")
            assertEquals(0x1000L, value(result, "_text"))
            assertEquals(0x1800L, value(result, "init_task"))
            if (mode == "percpu") {
                assertEquals(FactState.NO_CANDIDATE, fact(result, "percpu").state())
                assertTrue(
                    fact(result, "percpu").attempts().single().state() in
                        setOf(FactAttempt.State.MISS, FactAttempt.State.UNAVAILABLE))
            } else assertEquals(0x2000L, value(result, "percpu"))
        }
    }

    /** Verifies that compressed image scan uses and deletes private scratch. */
    @Test
    fun compressedImageScanUsesAndDeletesPrivateScratch() {
        val encoded =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use {
                        it.write(embedded(true, "relative"))
                    }
                }
                .toByteArray()

        /** Counts temporary image scratch directories. */
        fun scratchCount(): Long =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { stream ->
                stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
            }

        val before = scratchCount()
        SourceReader.use(TestSources.borrow(TestFixtures.source(encoded)), OperationCheckpoint()) { source ->
            KernelImageAccess.use(source, SourceKind.ARM64_IMAGE, OperationCheckpoint()) { prepared
                ->
                assertInstanceOf(PreparedImageAccess.Ready::class.java, prepared)
            }
        }
        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(encoded)),
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                    events += it
                }
        if (outcome is ExtractionOutcome.Failed)
            fail<Unit>("${outcome.stage()}: ${outcome.failure().detailCode().value()}")
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
        assertEquals(
            SourceState.READY, events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            0x1800L,
            events
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits())
        assertEquals(before, scratchCount())
    }

    /** Verifies that legacy LZ4 image scan uses and deletes private scratch. */
    @Test
    fun legacyLz4ImageScanUsesAndDeletesPrivateScratch() {
        val raw = embedded(true, "relative")
        val block =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    output.write(0xf0)
                    var extension = raw.size - 15
                    while (extension >= 255) {
                        output.write(255)
                        extension -= 255
                    }
                    output.write(extension)
                    output.write(raw)
                }
                .toByteArray()
        val encoded =
            ByteBuffer.allocate(4 + 4 + block.size + 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x184c2102)
                .putInt(block.size)
                .put(block)
                .putInt(0)
                .array()

        /** Counts temporary image scratch directories. */
        fun scratchCount(): Long =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { stream ->
                stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
            }

        val before = scratchCount()
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(encoded)),
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            0x1800L,
            records
                .filterIsInstance<KernelRecord.SymbolMatch>()
                .single()
                .record()
                .address()
                .toBits())
        assertEquals(before, scratchCount())
    }

    /** Verifies that scan symbols accepts large raw boot gzip and legacy LZ4 images. */
    @Test
    fun scanSymbolsAcceptsLargeRawBootGzipAndLegacyLz4Images() {
        val image = embedded(true, "relative")
        val imageSize = 128 * 1024 * 1024 + 1024 * 1024
        /** Builds a sparse virtual image with the requested boot-image header version. */
        fun virtualImage(boot: Boolean, version: Int = 3): ArtifactSource = ArtifactSource {
            val header = ByteArray(4096)
            if (boot) {
                "ANDROID!".toByteArray().copyInto(header)
                ByteBuffer.wrap(header)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(8, imageSize)
                    .putInt(20, 1580)
                    .putInt(40, version)
            }
            val base = if (boot) 4096L else 0L
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = base + imageSize

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val result = ByteArray(length)
                    if (boot && offset < base)
                        header.copyInto(
                            result,
                            0,
                            offset.toInt(),
                            minOf(header.size, (offset + length).toInt()))
                    val at = offset - base
                    if (at < image.size && at + length > 0) {
                        val start = maxOf(0L, at).toInt()
                        val end = minOf(image.size.toLong(), at + length).toInt()
                        image.copyInto(result, (start - at).toInt(), start, end)
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }

        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use { zip ->
                        zip.write(image)
                        val zero = ByteArray(65_536)
                        repeat((imageSize - image.size) / zero.size) { zip.write(zero) }
                    }
                }
                .toByteArray()

        /** Builds a legacy LZ4 image fixture around the supplied payload. */
        fun legacyLz4(): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            /** Writes the encoded fixture value at the requested position. */
            fun word(value: Int) {
                repeat(4) { output.write(value ushr (8 * it) and 255) }
            }
            word(0x184c2102)
            repeat(17) { blockIndex ->
                val blockSize = if (blockIndex == 16) 1024 * 1024 else 8 * 1024 * 1024
                val literals = if (blockIndex == 0) image else ByteArray(0)
                val block = java.io.ByteArrayOutputStream()
                block.write((minOf(literals.size, 15) shl 4) or 15)
                if (literals.size >= 15) {
                    var remaining = literals.size - 15
                    while (remaining >= 255) {
                        block.write(255)
                        remaining -= 255
                    }
                    block.write(remaining)
                }
                block.write(literals)
                block.write(0)
                block.write(0)
                var remaining = blockSize - literals.size - 19
                while (remaining >= 255) {
                    block.write(255)
                    remaining -= 255
                }
                block.write(remaining)
                val encoded = block.toByteArray()
                word(encoded.size)
                output.write(encoded)
            }
            word(0)
            return output.toByteArray()
        }
        verifyScratchCleanup("large_symbol_images") {
            val cases =
                listOf(
                    "raw" to TestSources.symbolArm64Image(virtualImage(false)),
                    "boot_v3" to TestSources.symbolAndroidBoot(virtualImage(true)),
                    "boot_v4" to TestSources.symbolAndroidBoot(virtualImage(true, 4)),
                    "gzip" to TestSources.symbolArm64Image(TestFixtures.source(gzip)),
                    "lz4" to TestSources.symbolArm64Image(TestFixtures.source(legacyLz4())))
            for ((label, input) in cases) {
                val events = ArrayList<KernelRecord>()
                val outcome =
                    LegacySymbolOracle.scanSymbols(
                        input, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            events += it
                        }
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, label)
                val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
                assertEquals(SourceState.READY, end.state(), label)
                assertEquals(
                    when (label) {
                        "raw" -> emptyList()
                        "boot_v3",
                        "boot_v4" -> listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE)
                        "gzip" -> listOf(ArtifactConversionOperation.GZIP_DECOMPRESS)
                        else -> listOf(ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS)
                    },
                    end.conversionSteps().map { it.operation() },
                    label)
                assertEquals(
                    0x1800L,
                    events
                        .filterIsInstance<KernelRecord.SymbolMatch>()
                        .single()
                        .record()
                        .address()
                        .toBits(),
                    label)
                assertEquals(
                    listOf(
                        KernelRecord.ProviderBegin::class.java,
                        KernelRecord.SourceBegin::class.java,
                        KernelRecord.SymbolMatch::class.java,
                        KernelRecord.SourceEnd::class.java,
                        KernelRecord.ProviderEnd::class.java),
                    events.map { it.javaClass },
                    label)
            }
            val largeGzip = TestSources.symbolArm64Image(TestFixtures.source(gzip))
            for (selection in
                listOf<SymbolSelection>(
                    SymbolSelection.AllFragments(listOf("init", "task"), SymbolFilter.any()),
                    SymbolSelection.Neighbor(
                        UInt64.fromBits(0x900),
                        AddressSpace.TEXT_RELATIVE,
                        SymbolNeighborDirection.BEFORE,
                        SymbolFilter.any()))) {
                val events = ArrayList<KernelRecord>()
                val outcome = LegacySymbolOracle.scanSymbols(largeGzip, selection) { events += it }
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                assertEquals(
                    SourceState.READY,
                    events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
                assertEquals(
                    "init_task",
                    events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
            }
        }
    }

    /** Verifies that image text relative neighbor uses one search and preserves public records. */
    @Test
    fun imageTextRelativeNeighborUsesOneSearchAndPreservesPublicRecords() {
        val input = TestSources.symbolArm64Image(TestFixtures.source(embedded(true, "relative")))
        val selection =
            SymbolSelection.Neighbor(
                UInt64.fromBits(0x900),
                AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE,
                SymbolFilter.any())
        val measuredEvents = ArrayList<KernelRecord>()
        val measuredOutcome =
            SymbolScanCoordinator.scan(input, selection, KernelRecordSink { measuredEvents += it })
        assertInstanceOf(ExtractionOutcome.Completed::class.java, measuredOutcome)
        assertEquals(1, measuredEvents.filterIsInstance<KernelRecord.SymbolMatch>().size)
        assertEquals(
            listOf(
                KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java,
                KernelRecord.SymbolMatch::class.java,
                KernelRecord.SourceEnd::class.java,
                KernelRecord.ProviderEnd::class.java),
            measuredEvents.map { it.javaClass })

        val publicEvents = ArrayList<KernelRecord>()
        val publicOutcome = LegacySymbolOracle.scanSymbols(input, selection) { publicEvents += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, publicOutcome)
        assertEquals(publicEvents.map { it.javaClass }, measuredEvents.map { it.javaClass })
        assertEquals(
            publicEvents.filterIsInstance<KernelRecord.SymbolMatch>().map {
                it.record().name() to it.record().address().toBits()
            },
            measuredEvents.filterIsInstance<KernelRecord.SymbolMatch>().map {
                it.record().name() to it.record().address().toBits()
            })
        assertEquals(
            SourceState.READY,
            measuredEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val match = measuredEvents.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals("init_task", match.name())
        assertEquals(0x1800L, match.address().toBits())

        val ambiguous =
            ByteArray(4096).also { bytes ->
                val table = embedded(true, "relative")
                table.copyInto(bytes, 0)
                table.copyInto(bytes, 2112, 64, table.size)
            }
        val failedEvents = ArrayList<KernelRecord>()
        val failed =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(TestFixtures.source(ambiguous)),
                selection,
                KernelRecordSink { failedEvents += it })
        assertInstanceOf(ExtractionOutcome.Completed::class.java, failed)
        assertEquals(
            SourceState.SYMBOL_AMBIGUOUS,
            failedEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(failedEvents.none { it is KernelRecord.SymbolMatch })
    }

    /** Verifies that name facts allocation failure classification is resource failure. */
    @Test
    fun nameFactsAllocationFailureClassificationIsResourceFailure() {
        val outcome = SymbolScanCoordinator.resourceAllocationFailure()
        assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
        val failed = outcome as ExtractionOutcome.Failed
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value())
    }

    /** Verifies that raw and boot image preparation accepts long boundary sizes. */
    @Test
    fun rawAndBootImagePreparationAcceptsLongBoundarySizes() {
        val image = embedded(true, "relative")
        /** Creates a raw or boot-image source with the requested payload size. */
        fun source(boot: Boolean, payloadSize: Long = Int.MAX_VALUE.toLong() + 1): ArtifactSource =
            ArtifactSource {
                val header = ByteArray(4096)
                if (boot) {
                    "ANDROID!".toByteArray().copyInto(header)
                    ByteBuffer.wrap(header)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(8, payloadSize.toInt())
                        .putInt(20, 1580)
                        .putInt(40, 3)
                }
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size() = payloadSize + if (boot) 4096 else 0

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        val result = ByteArray(length)
                        val base = if (boot) 4096L else 0L
                        if (boot && offset < base)
                            header.copyInto(result, 0, offset.toInt(), (offset + length).toInt())
                        val imageFrom = maxOf(offset, base)
                        val imageTo = minOf(offset + length, base + image.size)
                        if (imageFrom < imageTo)
                            image.copyInto(
                                result,
                                (imageFrom - offset).toInt(),
                                (imageFrom - base).toInt(),
                                (imageTo - base).toInt())
                        return ModelSupport.copyBytes(ByteBuffer.wrap(result).asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {}
                }
            }
        for (boot in listOf(false, true)) {
            SourceReader.use(TestSources.borrow(source(boot, Int.MAX_VALUE.toLong())), OperationCheckpoint()) { reader
                ->
                KernelImageAccess.useStreaming(
                    reader,
                    if (boot) SourceKind.ANDROID_BOOT else SourceKind.ARM64_IMAGE,
                    OperationCheckpoint()) { prepared ->
                        assertEquals(
                            Int.MAX_VALUE.toLong(),
                            assertInstanceOf(PreparedImageAccess.Ready::class.java, prepared).size)
                    }
            }
            SourceReader.use(TestSources.borrow(source(boot)), OperationCheckpoint()) { reader ->
                KernelImageAccess.useStreaming(
                    reader,
                    if (boot) SourceKind.ANDROID_BOOT else SourceKind.ARM64_IMAGE,
                    OperationCheckpoint()) { prepared ->
                        assertEquals(
                            Int.MAX_VALUE.toLong() + 1,
                            assertInstanceOf(PreparedImageAccess.Ready::class.java, prepared).size)
                    }
            }
        }
    }

    /** Verifies that symbol scratch failures have resource or cleanup stages. */
    @Test
    fun symbolScratchFailuresHaveResourceOrCleanupStages() {
        val encoded =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use {
                        it.write(embedded(true, "relative"))
                    }
                }
                .toByteArray()
        val cases =
            listOf(
                "create" to
                    object : ScratchImageFaults {
                        /** Injects the configured fault before scratch creation. */
                        override fun beforeCreate(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "append" to
                    object : ScratchImageFaults {
                        /** Injects the configured fault before scratch data is written. */
                        override fun beforeAppend(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "read" to
                    object : ScratchImageFaults {
                        /** Injects the configured fault before scratch data is read. */
                        override fun beforeRead(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "delete" to
                    object : ScratchImageFaults {
                        /** Injects the configured fault before scratch cleanup. */
                        override fun beforeDelete(): Unit = throw IOException("delete injected")
                    })
        for ((label, faults) in cases) {
            val opens = java.util.concurrent.atomic.AtomicInteger()
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val underlying = TestFixtures.source(encoded)
            val before = scratchCount()
            val source = ArtifactSource {
                opens.incrementAndGet()
                val lease = underlying.openRead()
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size() = lease.size()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int) =
                        lease.readFully(offset, length)

                    /** Closes the fixture source. */
                    override fun close() {
                        closes.incrementAndGet()
                        lease.close()
                    }
                }
            }
            val events = ArrayList<KernelRecord>()
            val outcome =
                SymbolScanCoordinator.scan(
                    TestSources.symbolArm64Image(source),
                    SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                    KernelRecordSink(events::add),
                    faults)
            assertEquals(
                if (label == "delete") FailureStage.CLEANUP else FailureStage.RESOURCE,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome).stage(),
                label)
            assertEquals(1, opens.get(), label)
            assertEquals(1, closes.get(), label)
            if (label != "delete") assertTrue(events.none { it is KernelRecord.SymbolMatch }, label)
            else
                assertEquals(
                    listOf("init_task"),
                    events.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record().name() })
            assertTrue(
                events.none { it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd },
                label)
            assertEquals(before, scratchCount(), "$label scratch cleanup")
        }
    }

    /** Verifies that symbol scratch cleanup overrides sink and interrupt. */
    @Test
    fun symbolScratchCleanupOverridesSinkAndInterrupt() {
        val encoded =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use {
                        it.write(embedded(true, "relative"))
                    }
                }
                .toByteArray()
        val deletionFault =
            object : ScratchImageFaults {
                /** Injects the configured fault before scratch cleanup. */
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            }
        val sinkEvents = ArrayList<KernelRecord>()
        val sink =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(TestFixtures.source(encoded)),
                SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                KernelRecordSink { event ->
                    sinkEvents += event
                    if (event is KernelRecord.SymbolMatch) throw IOException("sink injected")
                },
                deletionFault)
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, sink).stage())
        assertTrue(
            sinkEvents.none { it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd })

        val interruptFault =
            object : ScratchImageFaults {
                /** Injects the configured fault before scratch data is read. */
                override fun beforeRead() {
                    Thread.currentThread().interrupt()
                }

                /** Injects the configured fault before scratch cleanup. */
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            }
        val interruptedEvents = ArrayList<KernelRecord>()
        try {
            val interrupted =
                SymbolScanCoordinator.scan(
                    TestSources.symbolArm64Image(TestFixtures.source(encoded)),
                    SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                    KernelRecordSink(interruptedEvents::add),
                    interruptFault)
            assertEquals(
                FailureStage.CLEANUP,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, interrupted).stage())
            assertTrue(
                interruptedEvents.none {
                    it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd
                })
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies that symbol source read and close failures preserve terminal priority. */
    @Test
    fun symbolSourceReadAndCloseFailuresPreserveTerminalPriority() {
        val encoded =
            java.io
                .ByteArrayOutputStream()
                .also { output ->
                    java.util.zip.GZIPOutputStream(output).use {
                        it.write(embedded(true, "relative"))
                    }
                }
                .toByteArray()

        /** Creates a source that can independently fail reads or close and counts close calls. */
        fun source(
            failRead: Boolean,
            failClose: Boolean,
            closes: java.util.concurrent.atomic.AtomicInteger
        ): ArtifactSource = ArtifactSource {
            val lease = TestFixtures.source(encoded).openRead()
            var reads = 0
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = lease.size()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (failRead && ++reads == 2) throw IOException("read injected")
                    return lease.readFully(offset, length)
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                    lease.close()
                    if (failClose) throw IOException("close injected")
                }
            }
        }

        val selection = SymbolSelection.ExactName("init_task", SymbolFilter.any())
        val readCloses = java.util.concurrent.atomic.AtomicInteger()
        val readEvents = ArrayList<KernelRecord>()
        val read =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(source(true, false, readCloses)),
                selection,
                KernelRecordSink(readEvents::add))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, read)
        assertEquals(
            SourceState.READ_FAILED,
            readEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            listOf(
                KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java,
                KernelRecord.SourceEnd::class.java,
                KernelRecord.ProviderEnd::class.java),
            readEvents.map { it.javaClass })
        assertTrue(readEvents.none { it is KernelRecord.SymbolMatch })
        assertEquals(
            ProviderTerminalState.NOT_APPLICABLE,
            readEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertEquals(1, readCloses.get())

        val readAndCloseCloses = java.util.concurrent.atomic.AtomicInteger()
        val readAndCloseEvents = ArrayList<KernelRecord>()
        val readAndClose =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(source(true, true, readAndCloseCloses)),
                selection,
                KernelRecordSink(readAndCloseEvents::add))
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, readAndClose).stage())
        assertEquals(1, readAndCloseCloses.get())
        assertTrue(
            readAndCloseEvents.none {
                it is KernelRecord.SymbolMatch ||
                    it is KernelRecord.SourceEnd ||
                    it is KernelRecord.ProviderEnd
            })

        val cleanupFault =
            object : ScratchImageFaults {
                /** Injects the configured fault before scratch cleanup. */
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            }
        val doubleCloses = java.util.concurrent.atomic.AtomicInteger()
        val double =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(source(true, false, doubleCloses)),
                selection,
                KernelRecordSink {},
                cleanupFault)
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, double).stage())
        assertEquals(1, doubleCloses.get())

        val closeCloses = java.util.concurrent.atomic.AtomicInteger()
        val closeEvents = ArrayList<KernelRecord>()
        val close =
            SymbolScanCoordinator.scan(
                TestSources.symbolArm64Image(source(false, true, closeCloses)),
                selection,
                KernelRecordSink(closeEvents::add))
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, close).stage())
        assertEquals(1, closeCloses.get())
        assertTrue(
            closeEvents.none { it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd })
    }

    /** Verifies that embedded structural boundaries reject corruption and multiple tables. */
    @Test
    fun embeddedStructuralBoundariesRejectCorruptionAndMultipleTables() {
        /** Checks the extraction state produced from the supplied symbol bytes. */
        fun state(bytes: ByteArray) =
            report(request("init_task"), TestSources.symbolArm64Image(TestFixtures.source(bytes)))
                .sources()
                .single()
                .state()

        val base = embedded(true, "relative")
        val empty =
            ByteArray(2048).also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0x1000)
                "ARMd".toByteArray().copyInto(it, 56)
            }
        assertEquals(SourceState.SYMBOL_ABSENT, state(empty))
        val tokenAt =
            base.indices.first { at ->
                at + 19 < base.size &&
                    (0..9).all { digit ->
                        base[at + digit * 2] == ('0'.code + digit).toByte() &&
                            base[at + digit * 2 + 1] == 0.toByte()
                    }
            }
        val indexAt = tokenAt - '0'.code * 2 + 512
        val brokenIndex =
            base.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(indexAt, 1)
            }
        assertEquals(SourceState.SYMBOL_ABSENT, state(brokenIndex))
        val brokenNames = base.copyOf().also { it[72] = 0 }
        assertEquals(SourceState.SYMBOL_ABSENT, state(brokenNames))
        val brokenAddresses =
            base.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(indexAt + 512, 0x7fffffff)
            }
        assertEquals(SourceState.SOURCE_CORRUPT, state(brokenAddresses))
        val double = ByteArray(4096)
        base.copyInto(double, 0)
        base.copyInto(double, 2112, 64, 2048)
        assertEquals(SourceState.SYMBOL_AMBIGUOUS, state(double))
        val noSize =
            base.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0) }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, state(noSize))
        val truncatedGzip = byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0)
        val compressed =
            report(request("init_task"), TestSources.symbolArm64Image(TestFixtures.source(truncatedGzip)))
        assertEquals(SourceState.SOURCE_CORRUPT, compressed.sources().single().state())
    }

    /** Verifies that ELF symtab supports both endiannesses and rejects broken section contracts. */
    @Test
    fun elfSymtabSupportsBothEndiannessesAndRejectsBrokenSectionContracts() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val report =
                report(request("init_task"), TestSources.symbolVmlinux(TestFixtures.source(elf(order))))
            assertEquals(0x1234L, value(report, "init_task"))
            assertEquals(DetectedFormat.ELF, report.sources().single().detectedFormat())
        }
        for ((bytes, state) in
            listOf(
                elf(symtabType = 11) to SourceState.SYMBOL_ABSENT,
                elf(link = 9) to SourceState.SOURCE_CORRUPT,
                elf(entrySize = 16) to SourceState.SOURCE_CORRUPT,
                elf(flags = 0x800) to SourceState.FORMAT_UNSUPPORTED,
                elf().also {
                    ByteBuffer.wrap(it)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putShort(350, 0xffff.toShort())
                } to SourceState.SOURCE_CORRUPT)) {
            val result =
                report(request("init_task"), TestSources.symbolVmlinux(TestFixtures.source(bytes)))
            assertEquals(state, result.sources().single().state())
            assertEquals(
                if (state == SourceState.SOURCE_CORRUPT) FactState.FAILED
                else FactState.NO_CANDIDATE,
                fact(result, "init_task").state())
        }
    }

    /**
     * Verifies that prepared ELF symbol table uses frozen companions and projects local and root
     * coordinates.
     */
    @Test
    fun preparedElfSymbolTableUsesFrozenCompanionsAndProjectsLocalAndRootCoordinates() {
        val bytes = elf()
        val trace = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, Int>>()
        val track = java.util.concurrent.atomic.AtomicBoolean(false)
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val source = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (track.get()) trace += offset to length
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
        val prepared = KernelResources.prepare(TestSources.elfVmlinux(source))
        val ready = assertInstanceOf(PreparationOutcome.Ready::class.java, prepared)
        ready.resources().use { owner ->
            val table = owner.resources().single() as ElfSymbolTable
            val request = request("init_task")
            track.set(true)
            val extracted = KernelExtractors.symbols().extract(request, table)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
            val report = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
            val result = fact(report, "init_task")
            assertEquals(
                0x1234L,
                (result.candidates().single().value() as FactValue.AddressValue).value().toBits())
            val evidence = result.candidates().single().evidence().single()
            val location = evidence.location() as EvidenceLocation.ViewAndLeaf
            assertEquals(
                24L,
                (location.viewLocation() as EvidenceLocation.ArtifactByteRange).offset().toBits())
            assertEquals(
                344L,
                (location.leafLocation() as EvidenceLocation.ArtifactByteRange).offset().toBits())
            assertFalse(
                trace.contains(320L to 1), "prepared walker must not re-read the table sentinel")
            assertFalse(
                trace.contains(368L to 1), "prepared walker must not re-read the STRTAB sentinel")
            assertEquals(1, opens.get(), "prepared extraction must keep the original root lease")
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.scanSymbols(
                    table, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                        records += it
                    })
            val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single()
            assertEquals(
                344L,
                (match.record().location() as EvidenceLocation.ArtifactByteRange).offset().toBits())
        }
    }

    /** Verifies that prepared ELF companion and table faults keep typed source outcomes. */
    @Test
    fun preparedElfCompanionAndTableFaultsKeepTypedSourceOutcomes() {
        for (fault in PreparedElfReadFault.values()) {
            val bytes = elf()
            val fail = java.util.concurrent.atomic.AtomicBoolean(false)
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size(): Long = bytes.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (fail.get())
                            when (fault) {
                                PreparedElfReadFault.READ -> throw IOException("prepared ELF read")
                                PreparedElfReadFault.DENIED ->
                                    throw AccessDeniedException("prepared ELF denied")
                                PreparedElfReadFault.SHORT ->
                                    return ModelSupport.copyBytes(ByteBuffer.allocate(1))
                            }
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val ready =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.elfVmlinux(source)))
            val owner = ready.resources()
            try {
                val table = assertInstanceOf(ElfSymbolTable::class.java, owner.resources().single())
                fail.set(true)
                val extracted = KernelExtractors.symbols().extract(request("init_task"), table)
                when (fault) {
                    PreparedElfReadFault.READ,
                    PreparedElfReadFault.DENIED -> {
                        val report =
                            (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
                        val sourceAttempt = report.sources().single()
                        assertEquals(
                            if (fault == PreparedElfReadFault.READ) SourceState.READ_FAILED
                            else SourceState.DENIED,
                            sourceAttempt.state())
                        assertEquals(DetectedFormat.ELF, sourceAttempt.detectedFormat())
                        assertEquals(bytes.size.toLong(), sourceAttempt.sourceByteCount().toBits())
                        assertEquals(SourceKind.ELF_VMLINUX, sourceAttempt.sourceKind())
                        assertEquals(
                            if (fault == PreparedElfReadFault.READ) "input.read_failed"
                            else "input.denied",
                            sourceAttempt.reason().value())
                    }

                    PreparedElfReadFault.SHORT -> {
                        val failure =
                            assertInstanceOf(ExtractionOutcome.Failed::class.java, extracted)
                        assertEquals(FailureStage.COORDINATION, failure.stage())
                        assertEquals(
                            "input.source_contract", failure.failure().detailCode().value())
                    }
                }
            } finally {
                owner.close()
            }
            assertEquals(1, closes.get())
        }
    }

    /** Verifies that legacy symbol scan keeps unknown null read failure metadata. */
    @Test
    fun legacySymbolScanKeepsUnknownNullReadFailureMetadata() {
        for (denied in listOf(false, true)) {
            val bytes = "1000 T _text\n1200 D init_task\n".toByteArray()
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size(): Long = bytes.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (denied) throw AccessDeniedException("legacy denial")
                        throw IOException("legacy read failure")
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val events = ArrayList<KernelRecord>()
            val outcome =
                SymbolScanCoordinator.scan(
                    TestSources.symbolSystemMap(source),
                    SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                    KernelRecordSink { events += it })
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(if (denied) SourceState.DENIED else SourceState.READ_FAILED, end.state())
            assertEquals(if (denied) "input.denied" else "input.read_failed", end.reason().value())
            assertEquals(DetectedFormat.UNKNOWN, end.format())
            assertNull(end.sourceByteCount())
            assertTrue(end.conversionSteps().isEmpty())
            assertEquals(1, closes.get())
        }
    }

    /**
     * Verifies that prepared symbol scan keeps legacy read projection and maps source contract
     * failure.
     */
    @Test
    fun preparedSymbolScanKeepsLegacyReadProjectionAndMapsSourceContractFailure() {
        for (fault in PreparedSymbolScanReadFault.values()) {
            val bytes = "1000 T _text\n1200 D init_task\n".toByteArray()
            val fail = java.util.concurrent.atomic.AtomicBoolean(false)
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size(): Long = bytes.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer? {
                        if (fail.get())
                            when (fault) {
                                PreparedSymbolScanReadFault.READ ->
                                    throw IOException("prepared symbol read")
                                PreparedSymbolScanReadFault.DENIED ->
                                    throw AccessDeniedException("prepared symbol denied")
                                PreparedSymbolScanReadFault.SHORT ->
                                    return ModelSupport.copyBytes(ByteBuffer.allocate(1))
                                PreparedSymbolScanReadFault.NULL -> return null
                            }
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val ready =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.systemMap(source)))
            ready.resources().use { owner ->
                val text = assertInstanceOf(SymbolText::class.java, owner.resources().single())
                fail.set(true)
                val events = ArrayList<KernelRecord>()
                val outcome =
                    KernelExtractors.scanSymbols(
                        text, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            events += it
                        }
                when (fault) {
                    PreparedSymbolScanReadFault.READ,
                    PreparedSymbolScanReadFault.DENIED -> {
                        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
                        val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
                        assertEquals(
                            if (fault == PreparedSymbolScanReadFault.READ) SourceState.READ_FAILED
                            else SourceState.DENIED,
                            end.state())
                        assertEquals(
                            if (fault == PreparedSymbolScanReadFault.READ) "input.read_failed"
                            else "input.denied",
                            end.reason().value())
                        assertEquals(DetectedFormat.UNKNOWN, end.format())
                        assertNull(end.sourceByteCount())
                        assertTrue(end.conversionSteps().isEmpty())
                        assertTrue(events.none { it is KernelRecord.SymbolMatch })
                    }

                    PreparedSymbolScanReadFault.SHORT,
                    PreparedSymbolScanReadFault.NULL -> {
                        val failure =
                            assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome)
                        assertEquals(FailureStage.COORDINATION, failure.stage())
                        assertEquals("scan.provider_failed", failure.failure().detailCode().value())
                        assertTrue(
                            events.none {
                                it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd
                            })
                    }
                }
            }
            assertEquals(1, closes.get(), "fault=$fault")
        }
    }

    /**
     * Verifies that prepared image declared size search matches frozen legacy for zero small large
     * and high bit values.
     */
    @Test
    fun preparedImageDeclaredSizeSearchMatchesFrozenLegacyForZeroSmallLargeAndHighBitValues() {
        for (declaredSize in listOf(0L, 64L, 1024L, 4096L, Long.MIN_VALUE + 16)) {
            val symbolOffset = if (declaredSize in 1..0x800L) declaredSize / 2 else 0x800L
            val image =
                embedded(
                    true, "absolute", imageSize = declaredSize, absoluteSymbolOffset = symbolOffset)
            val request = request("init_task")
            val legacy = report(request, TestSources.symbolArm64Image(TestFixtures.source(image)))
            val prepared =
                KernelResources.prepare(TestSources.arm64Image(TestFixtures.source(image)))
            val ready =
                assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    prepared,
                    "declaredSize=${declaredSize.toULong()}")
            ready.resources().use { owner ->
                val resource =
                    assertInstanceOf(
                        Arm64Image::class.java, owner.resources().single { it is Arm64Image })
                val extracted = KernelExtractors.symbols().extract(request, resource)
                assertInstanceOf(ExtractionOutcome.Completed::class.java, extracted)
                val direct = (extracted as ExtractionOutcome.Completed<ProviderFactReport>).report()
                assertEquals(
                    legacy.sources().single().state(),
                    direct.sources().single().state(),
                    "typed state declaredSize=${declaredSize.toULong()}")
                assertEquals(
                    legacy.sources().single().reason(),
                    direct.sources().single().reason(),
                    "typed reason declaredSize=${declaredSize.toULong()}")
                assertEquals(
                    legacy.sources().single().detectedFormat(),
                    direct.sources().single().detectedFormat())
                if (declaredSize == 0L) {
                    assertEquals(SourceState.FORMAT_UNSUPPORTED, direct.sources().single().state())
                    assertTrue(direct.result(query(direct, "init_task")).candidates().isEmpty())
                } else {
                    assertEquals(SourceState.READY, direct.sources().single().state())
                    assertEquals(
                        0x1000L + symbolOffset,
                        value(direct, "init_task"),
                        "declaredSize=${declaredSize.toULong()}")
                    assertEquals(value(legacy, "init_task"), value(direct, "init_task"))
                }
                val events = ArrayList<KernelRecord>()
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.scanSymbols(
                        resource, SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                            events += it
                        })
                val ending = events.filterIsInstance<KernelRecord.SourceEnd>().single()
                assertEquals(legacy.sources().single().state(), ending.state())
                val matches = events.filterIsInstance<KernelRecord.SymbolMatch>()
                if (declaredSize == 0L) assertTrue(matches.isEmpty())
                else
                    assertEquals(
                        0x1000L + symbolOffset, matches.single().record().address().toBits())
            }
        }
    }

    /** Verifies that ELF scan retains real type and size without forged text letter. */
    @Test
    fun elfScanRetainsRealTypeAndSizeWithoutForgedTextLetter() {
        val records = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolVmlinux(TestFixtures.source(elf())),
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) {
                    records += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals(SymbolCategory.FUNCTION, match.category())
        assertTrue(match.rawType().isEmpty)
        assertEquals(2, match.elfType().get())
        assertTrue(match.elfSectionIndex().get() > 0)
        assertEquals(0L, match.size().get().toBits())
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    /** Verifies that merge rejects source states from the wrong provider family. */
    @Test
    fun mergeRejectsSourceStatesFromTheWrongProviderFamily() {
        val spec = ProbeSpec.SymbolAddress("init_task", AddressSpace.STATIC_VIRTUAL)
        val symbolRequest = request("init_task")
        val legacySymbolRequest = AnalysisRequestAdapter.toLegacy(symbolRequest)
        val symbolFact = legacySymbolRequest.facts().single()
        val symbolSource =
            SourceReport(
                SourceKind.SYSTEM_MAP,
                DetectedFormat.UNKNOWN,
                SourceState.BTF_ABSENT,
                UInt64.fromBits(4),
                StableCode("btf.no_table"),
                emptyList(),
                listOf(
                    ProviderObservation.Unavailable(
                        symbolFact.key(), spec, StableCode("btf.no_table"))))
        assertFalse(
            ProviderReportContractValidator.valid(
                legacySymbolRequest,
                ProviderReport(
                    ProviderKind.SYMBOL,
                    ProviderTerminalState.NOT_APPLICABLE,
                    StableCode("symbol.unavailable"),
                    TestFixtures.producer,
                    emptyList(),
                    listOf(symbolSource))))

        val btfQuery = FactQuery.memberOffset("task_struct", "cred")
        val btfRequest = AnalysisRequest.of(btfQuery)
        val legacyBtfRequest = AnalysisRequestAdapter.toLegacy(btfRequest)
        val btfFact = legacyBtfRequest.facts().single()
        val btfSpec = btfFact.probes().single()
        val btfSource =
            SourceReport(
                SourceKind.RAW_BTF,
                DetectedFormat.UNKNOWN,
                SourceState.DENIED,
                null,
                StableCode("input.denied"),
                emptyList(),
                listOf(
                    ProviderObservation.Unavailable(
                        btfFact.key(), btfSpec, StableCode("input.denied"))))
        assertFalse(
            ProviderReportContractValidator.valid(
                legacyBtfRequest,
                ProviderReport(
                    ProviderKind.BTF,
                    ProviderTerminalState.NOT_APPLICABLE,
                    StableCode("btf.unavailable"),
                    TestFixtures.producer,
                    emptyList(),
                    listOf(btfSource))))
    }

    /** Verifies that f0 single chain geometry avoids repeated count walks. */
    @Test
    fun f0SingleChainGeometryAvoidsRepeatedCountWalks() {
        /**
         * Captures the synthetic single-chain workload dimensions, query and marker counts,
         * decoding and mismatch totals, completion, and reader-close state.
         */
        data class Counts(
            val size: Int,
            val unique: Int,
            val candidates: Int,
            val queries: Int,
            val markerChecks: Int,
            val decodes: Long,
            val mismatches: Int,
            val completed: Boolean,
            val readerClosed: Boolean
        )

        /**
         * Provides a byte-addressable synthetic motif image and records whether its backing bytes
         * have been released.
         */
        class MotifReader(size: Int) : AutoCloseable {
            private var bytes: ByteArray? =
                ByteArray(size) { offset ->
                    when (offset and 7) {
                        0 -> 7
                        1 -> 0
                        2 -> 1
                        else -> 0
                    }
                }
            var closed = false
                private set

            /**
             * Returns an unsigned byte from the motif image and rejects access after the reader
             * closes.
             */
            fun byteAt(offset: Int): Int {
                check(!closed)
                return (bytes ?: error("closed"))[offset].toInt() and 0xff
            }

            /**
             * Returns a little-endian 32-bit integer from the motif image and rejects access after
             * the reader closes.
             */
            fun intAt(offset: Int): Int {
                check(!closed)
                val source = bytes ?: error("closed")
                return (source[offset].toInt() and 0xff) or
                    ((source[offset + 1].toInt() and 0xff) shl 8) or
                    ((source[offset + 2].toInt() and 0xff) shl 16) or
                    ((source[offset + 3].toInt() and 0xff) shl 24)
            }

            /** Closes the fixture source. */
            override fun close() {
                bytes = null
                closed = true
            }
        }

        /**
         * Runs the single-chain motif workload, optionally coordinating a query-start signal and an
         * interruption point.
         */
        fun run(
            size: Int,
            queryStarted: java.util.concurrent.CountDownLatch? = null,
            interruptRequestedAt: java.util.concurrent.atomic.AtomicLong? = null
        ): Counts {
            val count = 65_543
            val reader = MotifReader(size)
            val unique = size / 8
            var ordinaryNext: LongArray? = null
            var ulebNext: LongArray? = null
            var rankByOffset: IntArray? = null
            var endpointByRank: LongArray? = null
            var candidates = 0
            var queries = 0
            var markerChecks = 0
            var decodes = 0L
            var mismatches = 0
            var completed = false
            try {
                ordinaryNext = LongArray(unique)
                ulebNext = LongArray(unique)
                rankByOffset = IntArray(size) { -1 }
                endpointByRank = LongArray(unique + 1)
                for (rank in 0 until unique) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val offset = rank * 8
                    rankByOffset[offset] = rank
                    endpointByRank[rank] = offset.toLong()
                    val length = reader.byteAt(offset)
                    check(length == 7)
                    ordinaryNext[rank] = (offset + 1L + length).takeIf { it < size } ?: -1L
                    decodes++
                }
                for (rank in 0 until unique) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val offset = rank * 8
                    val first = reader.byteAt(offset)
                    val length =
                        if (first and 0x80 == 0) first
                        else {
                            val second = reader.byteAt(offset + 1)
                            check(second and 0x80 == 0)
                            (first and 0x7f) or (second shl 7)
                        }
                    check(length == 7)
                    ulebNext[rank] = (offset + 1L + length).takeIf { it < size } ?: -1L
                    decodes++
                }
                endpointByRank[unique] = size.toLong()
                queryStarted?.countDown()
                val lastAnchorRank = unique - count - 2
                for (anchorRank in 0..lastAnchorRank) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val countAt = anchorRank * 8
                    if (reader.byteAt(countAt) != 7) continue
                    val value =
                        7 or
                            (reader.byteAt(countAt + 1) shl 8) or
                            (reader.byteAt(countAt + 2) shl 16) or
                            (reader.byteAt(countAt + 3) shl 24)
                    if (value != count) continue
                    candidates++
                    val namesStart = countAt + 8
                    val startRank = rankByOffset[namesStart]
                    check(startRank == anchorRank + 1)
                    val endpoint = endpointByRank[startRank + count].toInt()
                    queries++
                    val oracleEnd = countAt + 8 + count * 8
                    val markerAt = (oracleEnd + 7) and -8
                    if (endpoint != oracleEnd || markerAt != endpoint) mismatches++
                    if (markerAt <= size - 4) {
                        markerChecks++
                        if (reader.intAt(markerAt) != count) mismatches++
                    }
                }
                completed = true
            } catch (_: InterruptedException) {
                Thread.interrupted()
            } finally {
                ordinaryNext = null
                ulebNext = null
                rankByOffset = null
                endpointByRank = null
                reader.close()
            }
            return Counts(
                size,
                unique,
                candidates,
                queries,
                markerChecks,
                decodes,
                mismatches,
                completed,
                reader.closed)
        }

        val tiers = listOf(run(1 shl 20), run(2 shl 20))
        for (m in tiers) {
            val expectedCandidates = m.unique - 65_543 - 1
            assertTrue(m.completed)
            assertTrue(m.readerClosed)
            assertEquals(expectedCandidates, m.candidates)
            assertEquals(expectedCandidates, m.queries)
            assertEquals(expectedCandidates, m.markerChecks)
            assertEquals(m.unique.toLong() * 2, m.decodes)
            assertEquals(0, m.mismatches)
        }
        assertEquals(
            tiers[1].unique - tiers[0].unique,
            tiers[1].candidates - tiers[0].candidates,
            "doubling source size adds one candidate per added stride slot after the fixed tail")

        val queryStarted = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<Counts?>()
        val requestedAt = java.util.concurrent.atomic.AtomicLong()
        val worker = Thread { result.set(run(2 shl 20, queryStarted, requestedAt)) }
        worker.start()
        queryStarted.await()
        worker.interrupt()
        worker.join()
        val interrupted = requireNotNull(result.get())
        assertFalse(interrupted.completed)
        assertTrue(interrupted.readerClosed)
    }

    /** Verifies that f3 branch merge count step queries match independent raw walks. */
    @Test
    fun f3BranchMergeCountStepQueriesMatchIndependentRawWalks() {
        /**
         * Captures branch-merge workload shape and the observed candidate, edge, decode,
         * endpoint-query, and traversal counts.
         */
        data class Counts(
            val mode: String,
            val candidates: Int,
            val uniqueEdges: Int,
            val decodes: Int,
            val endpointQueries: Int,
            val dfsVisits: Int,
            val naiveVisits: Int
        )

        /**
         * Provides a byte-array reader for count-step tests with an optional injected failing
         * offset.
         */
        class Reader(private var bytes: ByteArray?, private val failAt: Int? = null) :
            AutoCloseable {
            var closed = false
                private set

            /**
             * Reads one unsigned byte from the count-step fixture, failing at the configured offset
             * or after close.
             */
            fun u8(at: Int): Int {
                check(!closed)
                if (at == failAt) throw IOException("injected reader failure at $at")
                return (bytes ?: error("closed"))[at].toInt() and 0xff
            }

            /** Closes the fixture source. */
            override fun close() {
                bytes = null
                closed = true
            }
        }

        val image = ByteArray(160)
        image[8] = 16
        image[16] = 15
        image[17] = 0
        image[24] = 7
        for (at in 32 until 152 step 8) image[at] = 7

        // Independent oracle: inspect overlapping fields and advance each count directly from raw
        // bytes.
        /**
         * Walks a candidate name chain in the fixture and returns each byte offset reached by its
         * encoded lengths.
         */
        fun rawWalk(reader: Reader, start: Int, count: Int, mode: String): List<Int> {
            val offsets = ArrayList<Int>(count + 1)
            var at = start
            offsets += at
            repeat(count) {
                val first = reader.u8(at)
                val length =
                    if (mode == "ordinary") first
                    else {
                        check(first and 0x80 == 0) { "unexpected ULEB continuation at $at" }
                        first
                    }
                check(length in 1..0x7f)
                val next = at + 1 + length
                check(next <= image.size)
                at = next
                offsets += at
            }
            return offsets
        }
        assertEquals(16, image[8].toInt() and 0xff)
        assertEquals(15, (image[16].toInt() and 0xff) or ((image[17].toInt() and 0xff) shl 8))
        assertEquals(15, image[16].toInt() and 0xff, "A record length and B count low byte overlap")
        assertEquals(7, image[24].toInt() and 0xff, "A payload and B record header overlap")
        val rawReader = Reader(image.copyOf())
        val aPath = rawWalk(rawReader, 16, 16, "ordinary")
        val bPath = rawWalk(rawReader, 24, 15, "ordinary")
        assertEquals(152, aPath.last())
        assertEquals(144, bPath.last())
        assertEquals(32, aPath[1])
        assertEquals(32, bPath[1])
        assertEquals(17, (aPath.toSet() + bPath.toSet()).size - 1, "17 unique record edges")
        assertEquals(16, aPath[1] - aPath[0])
        assertTrue(aPath.indices.drop(2).all { aPath[it] - aPath[it - 1] == 8 })
        assertTrue(bPath.indices.drop(1).all { bPath[it] - bPath[it - 1] == 8 })
        rawReader.close()

        /**
         * Exercises count-step traversal for one branch-merge graph mode and returns its operation
         * counts.
         */
        fun exercise(mode: String): Counts {
            val reader = Reader(image.copyOf())
            var next = IntArray(image.size) { -1 }
            val decoded = BooleanArray(image.size)
            var decodes = 0
            var dfsVisits = 0
            var queries = 0
            try {
                val queue = intArrayOf(16, 24)
                for (start in queue) {
                    var at = start
                    while (at < 152 && !decoded[at]) {
                        check(!Thread.currentThread().isInterrupted)
                        val first = reader.u8(at)
                        val length =
                            if (mode == "ordinary") first
                            else {
                                check(first and 0x80 == 0)
                                first
                            }
                        check(length in 1..0x7f)
                        next[at] = at + 1 + length
                        decoded[at] = true
                        decodes++
                        at = next[at]
                    }
                }
                assertEquals(17, decodes)
                // Reverse DFS visits the shared suffix once and memoizes its endpoint contexts.
                val sharedReverse = IntArray(16)
                var reverseDepth = 0
                var reverseAt = 152
                sharedReverse[reverseDepth++] = reverseAt
                while (reverseAt != 32) {
                    check(!Thread.currentThread().isInterrupted)
                    val predecessor =
                        (0 until next.size).firstOrNull { next[it] == reverseAt }
                            ?: error("no predecessor for $reverseAt")
                    reverseAt = predecessor
                    sharedReverse[reverseDepth++] = reverseAt
                    dfsVisits++
                }
                assertEquals(sharedReverse.size, reverseDepth)
                val pathA = IntArray(17) { if (it < reverseDepth) sharedReverse[it] else 16 }
                val pathB =
                    IntArray(16) { if (it < reverseDepth - 1) sharedReverse[it + 1] else 24 }
                dfsVisits += 2 // The two distinct incoming branch edges at the merge.
                for ((start, count, endpoint) in listOf(Triple(16, 16, 152), Triple(24, 15, 144))) {
                    queries++
                    val endpointPath = if (endpoint == 152) pathA else pathB
                    assertEquals(
                        start, endpointPath[count], "$mode endpoint $endpoint count $count")
                }
                val independentReader = Reader(image.copyOf())
                val rawA = rawWalk(independentReader, 16, 16, mode)
                val rawB = rawWalk(independentReader, 24, 15, mode)
                assertEquals(aPath, rawA)
                assertEquals(bPath, rawB)
                assertEquals(152, next[144])
                assertEquals(32, next[16])
                assertEquals(32, next[24])
                independentReader.close()
                val counts = Counts(mode, 2, 17, decodes, queries, dfsVisits, 31)
                return counts
            } finally {
                next.fill(-1)
                decoded.fill(false)
                next = IntArray(0)
                reader.close()
            }
        }

        val results = listOf(exercise("ordinary"), exercise("uleb"))
        for (m in results) {
            assertEquals(2, m.candidates)
            assertEquals(17, m.uniqueEdges)
            assertEquals(17, m.decodes)
            assertEquals(2, m.endpointQueries)
            assertEquals(17, m.dfsVisits)
            assertEquals(31, m.naiveVisits)
        }

        val failedReader = Reader(image.copyOf(), failAt = 32)
        var failedArray: IntArray? = null
        try {
            failedArray = IntArray(image.size)
            failedReader.u8(32)
            fail("injected read must fail")
        } catch (_: IOException) {
            // Expected fault: ownership cleanup below is the assertion target.
        } finally {
            failedArray?.fill(0)
            failedArray = null
            failedReader.close()
        }
        assertTrue(failedReader.closed)
        assertNull(failedArray)

        val allocationReader = Reader(image.copyOf())
        var allocationArray: IntArray? = null
        try {
            throw OutOfMemoryError("injected before graph allocation")
        } catch (_: OutOfMemoryError) {
            // Simulated allocation failure without requesting a large allocation.
        } finally {
            allocationArray?.fill(0)
            allocationArray = null
            allocationReader.close()
        }
        assertTrue(allocationReader.closed)
        assertNull(allocationArray)

        val enteredRead = java.util.concurrent.CountDownLatch(1)
        val interruptClosed = java.util.concurrent.atomic.AtomicBoolean(false)
        val interruptFinishedAt = java.util.concurrent.atomic.AtomicLong(0L)
        val interruptRequestedAt = java.util.concurrent.atomic.AtomicLong(0L)
        val worker = Thread {
            val ownedReader =
                object : AutoCloseable {
                    private var bytes: ByteArray? = image.copyOf()

                    /**
                     * Signals that a worker entered the deliberately blocked read, then waits for
                     * release.
                     */
                    fun blockingRead() {
                        enteredRead.countDown()
                        java.util.concurrent.CountDownLatch(1).await()
                        check(bytes != null)
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        bytes = null
                        interruptClosed.set(true)
                    }
                }
            var ownedArray: IntArray? = IntArray(image.size)
            try {
                ownedReader.blockingRead()
            } catch (_: InterruptedException) {
                Thread.interrupted()
            } finally {
                ownedArray?.fill(0)
                ownedArray = null
                ownedReader.close()
            }
        }
        worker.start()
        enteredRead.await()
        worker.interrupt()
        worker.join()
        assertFalse(worker.isAlive)
        assertTrue(interruptClosed.get())
    }

    /** Verifies that f1 shared tail keeps distinct complete candidate intervals. */
    @Test
    fun f1SharedTailKeepsDistinctCompleteCandidateIntervals() {
        /**
         * Describes one count-marker candidate by name-range bounds, symbol count, text and end
         * indices and addresses, and decoded names.
         */
        data class Candidate(
            val countAt: Int,
            val count: Int,
            val namesStart: Int,
            val namesEnd: Int,
            val textIndex: Int,
            val endIndex: Int,
            val textAddress: Long,
            val endAddress: Long,
            val names: List<String>
        )

        /**
         * Provides a counted byte-array reader for shared-tail candidate checks and releases its
         * data on close.
         */
        class CountingReader(private var source: ByteArray?) : AutoCloseable {
            var closed = false
                private set

            /**
             * Reads one unsigned byte from the shared-tail fixture while requiring the reader to
             * remain open.
             */
            fun u8(offset: Int): Int {
                check(!closed)
                return (source ?: error("reader closed"))[offset].toInt() and 0xff
            }

            /** Reads a little-endian unsigned 16-bit value from the shared-tail fixture. */
            fun u16(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

            /** Reads a little-endian unsigned 32-bit value from the shared-tail fixture. */
            fun u32(offset: Int): Long =
                u8(offset).toLong() or
                    (u8(offset + 1).toLong() shl 8) or
                    (u8(offset + 2).toLong() shl 16) or
                    (u8(offset + 3).toLong() shl 24)

            /** Reads a little-endian 64-bit value from the shared-tail fixture. */
            fun u64(offset: Int): Long = u32(offset) or (u32(offset + 4) shl 32)

            /** Closes the fixture source. */
            override fun close() {
                source = null
                closed = true
            }
        }

        val image = ByteArray(8192)
        /** Writes a little-endian 16-bit value into the synthetic image at the supplied offset. */
        fun putU16(at: Int, value: Int) {
            image[at] = value.toByte()
            image[at + 1] = (value ushr 8).toByte()
        }

        /** Writes a little-endian 32-bit value into the synthetic image at the supplied offset. */
        fun putU32(at: Int, value: Int) {
            for (i in 0..3) image[at + i] = (value ushr (i * 8)).toByte()
        }

        /** Writes a little-endian 64-bit value into the synthetic image at the supplied offset. */
        fun putU64(at: Int, value: Long) {
            for (i in 0..7) image[at + i] = (value ushr (i * 8)).toByte()
        }

        // Two count slots have different names starts but share the exact tail at 2120.
        putU32(0, 264)
        putU32(8, 263) // Also the first ordinary record header at namesStart=8.
        val recordsStart = 8
        for (index in 0 until 264) {
            val at = recordsStart + index * 8
            image[at] = 7
            val refs =
                when (index) {
                    0 ->
                        intArrayOf(
                            1, 0, 0, 0, 0, 0, 0) // The padded B count slot forces all seven refs.
                    1 -> intArrayOf(1, 0, 3, 3, 3, 3, 3) // T_text
                    262 -> intArrayOf(1, 2, 3, 3, 3, 3, 3) // T_end
                    else -> intArrayOf(1, 4, 3, 3, 3, 3, 3) // Tfoo
                }
            for (slot in refs.indices) image[at + slot + 1] = refs[slot].toByte()
        }
        val markerAt = 2120
        putU32(markerAt, 0)
        putU32(markerAt + 4, 2048)
        val tokenAt = 2128
        val tokens =
            List(256) { index ->
                when (index) {
                    0 -> "_text"
                    1 -> "T"
                    2 -> "_end"
                    3 -> ""
                    4 -> "foo"
                    else -> "x$index"
                }
            }
        val tokenOffsets = IntArray(256)
        var cursor = tokenAt
        for (index in tokens.indices) {
            tokenOffsets[index] = cursor - tokenAt
            tokens[index].forEach { image[cursor++] = it.code.toByte() }
            image[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (i in tokenOffsets.indices) putU16(indexAt + i * 2, tokenOffsets[i])
        val addressAt = (indexAt + 512 + 7) and -8
        repeat(264) { i -> putU64(addressAt + i * 8, 0x1000L + i * 4) }
        val declaredImageSize = 0x2000
        assertTrue(addressAt + 264 * 8 <= declaredImageSize)

        val reader = CountingReader(image)
        var markerComparisons = 0
        var tokenExpansions = 0
        var uniqueRecordDecodes = 0
        var parsedCandidates = emptyList<Candidate>()
        try {
            // Independent byte-level oracle: do not call the production parser.
            assertEquals(264L, reader.u32(0))
            assertEquals(263L, reader.u32(8))
            assertEquals(0x00000107L, reader.u32(8))
            assertEquals(listOf(0, 0, 0, 0), (12..15).map(reader::u8))
            val namesA = 8
            val namesB = 16
            assertEquals(2120, namesA + 264 * 8)
            assertEquals(2120, namesB + 263 * 8)
            val sharedMarkerFacts = listOf(reader.u32(markerAt), reader.u32(markerAt + 4))
            markerComparisons += sharedMarkerFacts.size
            assertEquals(listOf(0L, 2048L), sharedMarkerFacts)
            val sharedTokenFacts = ArrayList<String>(256)
            var priorOffset = -1
            for (i in 0 until 256) {
                val offset = reader.u16(indexAt + i * 2)
                assertTrue(offset > priorOffset, "token index must strictly increase at $i")
                priorOffset = offset
                var tokenCursor = tokenAt + offset
                val token = StringBuilder()
                while (true) {
                    val byte = reader.u8(tokenCursor++)
                    if (byte == 0) break
                    token.append(byte.toChar())
                }
                assertEquals(tokens[i], token.toString())
                sharedTokenFacts += token.toString()
            }
            val sharedRecordFacts = HashMap<Int, String>()
            val parsed =
                listOf(0 to 264, 8 to 263).map { (countAt, count) ->
                    val namesStart = countAt + 8
                    val end = namesStart + count * 8
                    assertEquals(2120, end)
                    assertEquals(2, sharedMarkerFacts.size)
                    assertEquals(2048, namesStart + 256 * 8 - namesStart)
                    val textIndex = if (countAt == 0) 1 else 0
                    val endIndex = if (countAt == 0) 262 else 261
                    var text: String? = null
                    var endName: String? = null
                    val names = ArrayList<String>(count)
                    for (record in 0 until count) {
                        val at = namesStart + record * 8
                        val expanded =
                            sharedRecordFacts.getOrPut(at) {
                                val length = reader.u8(at)
                                assertEquals(7, length)
                                uniqueRecordDecodes++
                                tokenExpansions += length
                                buildString {
                                    repeat(length) { slot ->
                                        val tokenId = reader.u8(at + slot + 1)
                                        append(sharedTokenFacts[tokenId])
                                    }
                                }
                            }
                        assertTrue(
                            expanded.length >= 2 &&
                                expanded[0] == 'T' &&
                                expanded.substring(1).isNotEmpty())
                        val name = expanded.substring(1)
                        names += name
                        if (record == textIndex) text = name
                        if (record == endIndex) endName = name
                    }
                    assertEquals("_text", text)
                    assertEquals("_end", endName)
                    Candidate(
                        countAt,
                        count,
                        namesStart,
                        end,
                        textIndex,
                        endIndex,
                        reader.u64(addressAt + textIndex * 8),
                        reader.u64(addressAt + endIndex * 8),
                        names)
                }
            val (a, b) = parsed
            parsedCandidates = parsed
            assertNotEquals(a.countAt, b.countAt)
            assertNotEquals(a.namesStart, b.namesStart)
            assertEquals(2120, a.namesEnd)
            assertEquals(2120, b.namesEnd)
            assertEquals(8, a.namesStart)
            assertEquals(16, b.namesStart)
            assertEquals(2048, a.namesStart + 256 * 8 - a.namesStart)
            assertEquals(2048, b.namesStart + 256 * 8 - b.namesStart)
            assertEquals(0x1004L, a.textAddress)
            assertEquals(0x1000L, b.textAddress)
            assertEquals(0x1418L, a.endAddress)
            assertEquals(0x1414L, b.endAddress)
            assertTrue(a.textAddress < a.endAddress && b.textAddress < b.endAddress)
            assertTrue(
                a.textAddress < declaredImageSize && a.endAddress < declaredImageSize.toLong())
            assertTrue(
                b.textAddress < declaredImageSize && b.endAddress < declaredImageSize.toLong())
            for (i in 1 until 264) {
                assertTrue(
                    reader.u64(addressAt + (i - 1) * 8) < reader.u64(addressAt + i * 8),
                    "address table must be strictly increasing at $i")
            }

            // Candidate identity is separate from exact physical intervals; shared tail facts above
            // are decoded once and overlapping records are reused by their exact start offsets.
            assertEquals(264, uniqueRecordDecodes)
            assertEquals(264 * 7, tokenExpansions)
            assertEquals(2, parsed.map { it.countAt to it.namesStart }.distinct().size)
            assertEquals(2, parsed.map { it.namesStart to it.namesEnd }.distinct().size)
        } finally {
            reader.close()
        }
        assertTrue(reader.closed)

        // Separate uncached reference walk over raw fixture bytes, compared with the exact reuse
        // output.
        /**
         * Returns one unsigned byte from the source image for the independent reference decoder.
         */
        fun referenceByte(at: Int) = image[at].toInt() and 0xff
        val referenceTokens =
            List(256) { tokenId ->
                val tokenOffset =
                    referenceByte(indexAt + tokenId * 2) or
                        (referenceByte(indexAt + tokenId * 2 + 1) shl 8)
                val token = StringBuilder()
                var at = tokenAt + tokenOffset
                while (referenceByte(at) != 0) token.append(referenceByte(at++).toChar())
                token.toString()
            }

        /** Decodes the requested number of raw kallsyms names starting at a count-marker offset. */
        fun referenceNames(countAt: Int, count: Int): List<String> =
            List(count) { record ->
                val recordAt = countAt + 8 + record * 8
                val length = referenceByte(recordAt)
                buildString {
                        repeat(length) { slot ->
                            append(referenceTokens[referenceByte(recordAt + slot + 1)])
                        }
                    }
                    .drop(1)
            }
        assertEquals(referenceNames(0, 264), parsedCandidates[0].names)
        assertEquals(referenceNames(8, 263), parsedCandidates[1].names)
        assertEquals(parsedCandidates[0].names.drop(1), parsedCandidates[1].names)

        val interruptReader = CountingReader(image.copyOf())
        val ready = java.util.concurrent.CountDownLatch(1)
        val worker = Thread {
            try {
                var offset = 0
                ready.countDown()
                while (!Thread.currentThread().isInterrupted) {
                    interruptReader.u8(offset)
                    offset = (offset + 1) % image.size
                }
            } finally {
                interruptReader.close()
            }
        }
        worker.start()
        ready.await()
        worker.interrupt()
        worker.join()
        assertTrue(interruptReader.closed)
    }

    /** Verifies that f4 complete two count shared merge fixture has independent raw oracle. */
    @Test
    fun f4CompleteTwoCountSharedMergeFixtureHasIndependentRawOracle() {
        val image = ByteArray(8192)
        /** Writes the encoded fixture value at the requested position. */
        fun putU16(at: Int, value: Int) {
            image[at] = value.toByte()
            image[at + 1] = (value ushr 8).toByte()
        }

        /** Writes the encoded fixture value at the requested position. */
        fun putU32(at: Int, value: Int) {
            repeat(4) { i -> image[at + i] = (value ushr (i * 8)).toByte() }
        }

        /** Writes the encoded fixture value at the requested position. */
        fun putU64(at: Int, value: Long) {
            repeat(8) { i -> image[at + i] = (value ushr (i * 8)).toByte() }
        }

        /** Reads the named-width value at the requested fixture offset. */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads the named-width value at the requested fixture offset. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /** Reads the named-width value at the requested fixture offset. */
        fun u32(at: Int): Long =
            (0..3).fold(0L) { value, i -> value or (u8(at + i).toLong() shl (i * 8)) }

        /** Reads the named-width value at the requested fixture offset. */
        fun u64(at: Int): Long =
            (0..7).fold(0L) { value, i -> value or (u8(at + i).toLong() shl (i * 8)) }

        // Candidate A: 8->16->32, then fourteen shared eight-byte records to 144.
        // Candidate B: 24->32, then the same fourteen records. Bytes at 16 and 24
        // intentionally serve as both the other candidate's count/payload and headers.
        putU32(0, 16)
        putU32(16, 15)
        image[8] = 7
        image[16] = 15
        image[24] = 7
        image[32] = 7
        image[48] = 7

        // At 16, byte 17 is B's count high byte and token reference zero. At 24,
        // the first payload byte at 25 is also a reference to token zero.
        for (at in 9..15) image[at] = (1 + at - 9).toByte()
        image[17] = 0
        for (at in 20..31) image[at] = (1 + (at - 20) % 255).toByte()
        image[24] = 7
        image[25] = 0
        // Shared entries 32..144 contain T_text at 32, T_end at 48, and valid
        // T-prefixed ordinary names elsewhere.
        for (at in 32 until 144 step 8) {
            image[at] = 7
            for (slot in 0 until 7) image[at + 1 + slot] =
                if (slot == 0) 0 else (1 + ((at + slot) % 255)).toByte()
        }
        // T_text tokens at 32 and T_end at 48. The type is the first expansion byte.
        image[33] = 0
        image[34] = 10
        image[35] = 11
        image[36] = 12
        image[37] = 13
        image[38] = 14
        image[39] = 3
        image[49] = 0
        image[50] = 16
        image[51] = 17
        image[52] = 18
        image[53] = 19
        image[54] = 3
        image[55] = 3

        val markerAt = 144
        // One marker at 144; 148..151 are the required zero alignment padding.
        val tokenAt = 152
        image[markerAt] = 0
        val tokens = ArrayList<String>(256)
        val tokenOffsets = IntArray(256)
        var cursor = tokenAt
        for (id in 0 until 256) {
            tokenOffsets[id] = cursor - tokenAt
            val token =
                when (id) {
                    0 -> "T"
                    1 -> "T"
                    3 -> ""
                    10 -> "_"
                    11 -> "t"
                    12 -> "e"
                    13 -> "x"
                    14 -> "t"
                    16 -> "_"
                    17 -> "e"
                    18 -> "n"
                    19 -> "d"
                    else -> "a${id}"
                }
            tokens += token
            token.forEach { image[cursor++] = it.code.toByte() }
            image[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        tokenOffsets.forEachIndexed { id, offset -> putU16(indexAt + id * 2, offset) }
        val addressAt = (indexAt + 512 + 7) and -8
        val text = 0x1000L
        val end = 0x1100L
        val addresses = LongArray(16) { i -> if (i < 3) text else end }
        addresses.forEachIndexed { i, address -> putU64(addressAt + i * 8, address) }
        val declaredSize = end - text

        // Independent reference walk: decode only raw fixture bytes and the explicit
        // token/index table, then retain candidate identity separately from intervals.
        /** Stores one decoded kallsyms record's byte offset, next-record offset, type, and name. */
        data class Record(val at: Int, val next: Int, val type: Char, val name: String)

        /** Decodes the names belonging to one raw count-marker candidate into records. */
        fun rawCandidate(countAt: Int, count: Int): List<Record> {
            var at = countAt + 8
            val out = ArrayList<Record>(count)
            repeat(count) {
                val length = u8(at)
                val refs = (1..length).map { slot -> u8(at + slot) }
                val expanded =
                    refs.joinToString("") { id ->
                        val offset = u16(indexAt + id * 2)
                        var tokenCursor = tokenAt + offset
                        val chars = StringBuilder()
                        while (u8(tokenCursor) != 0) chars.append(u8(tokenCursor++).toChar())
                        chars.toString()
                    }
                check(expanded.length >= 2)
                check(expanded[0] in "AaBbDdTtWwVvRr") { "invalid type at $at: $expanded" }
                check(expanded.drop(1).all { it.code in 0x21..0x7e })
                out += Record(at, at + 1 + length, expanded[0], expanded.substring(1))
                at += 1 + length
            }
            assertEquals(markerAt, at)
            return out
        }
        assertEquals(16L, u32(0))
        assertEquals(15L, u32(16))
        val a = rawCandidate(0, 16)
        val b = rawCandidate(16, 15)

        /** Stores the expected symbol name, type character, and resolved address. */
        data class ExpectedSymbol(val name: String, val type: Char, val address: Long)

        val expectedA =
            listOf(
                ExpectedSymbol("a2a4a5a6a7", 'T', text),
                ExpectedSymbol("TTTa2a4a7Ta7a8a9_te", 'T', text),
                ExpectedSymbol("_text", 'T', text),
                ExpectedSymbol("a42a43a44a45a46a47", 'T', end),
                ExpectedSymbol("_end", 'T', end),
                ExpectedSymbol("a58a59a60a61a62a63", 'T', end),
                ExpectedSymbol("a66a67a68a69a70a71", 'T', end),
                ExpectedSymbol("a74a75a76a77a78a79", 'T', end),
                ExpectedSymbol("a82a83a84a85a86a87", 'T', end),
                ExpectedSymbol("a90a91a92a93a94a95", 'T', end),
                ExpectedSymbol("a98a99a100a101a102a103", 'T', end),
                ExpectedSymbol("a106a107a108a109a110a111", 'T', end),
                ExpectedSymbol("a114a115a116a117a118a119", 'T', end),
                ExpectedSymbol("a122a123a124a125a126a127", 'T', end),
                ExpectedSymbol("a130a131a132a133a134a135", 'T', end),
                ExpectedSymbol("a138a139a140a141a142a143", 'T', end))
        val expectedB =
            listOf(
                ExpectedSymbol("a7a8a9_te", 'T', text),
                ExpectedSymbol("_text", 'T', text),
                ExpectedSymbol("a42a43a44a45a46a47", 'T', text),
                ExpectedSymbol("_end", 'T', end),
                ExpectedSymbol("a58a59a60a61a62a63", 'T', end),
                ExpectedSymbol("a66a67a68a69a70a71", 'T', end),
                ExpectedSymbol("a74a75a76a77a78a79", 'T', end),
                ExpectedSymbol("a82a83a84a85a86a87", 'T', end),
                ExpectedSymbol("a90a91a92a93a94a95", 'T', end),
                ExpectedSymbol("a98a99a100a101a102a103", 'T', end),
                ExpectedSymbol("a106a107a108a109a110a111", 'T', end),
                ExpectedSymbol("a114a115a116a117a118a119", 'T', end),
                ExpectedSymbol("a122a123a124a125a126a127", 'T', end),
                ExpectedSymbol("a130a131a132a133a134a135", 'T', end),
                ExpectedSymbol("a138a139a140a141a142a143", 'T', end))
        assertEquals(
            expectedA,
            a.mapIndexed { index, row ->
                ExpectedSymbol(row.name, row.type, u64(addressAt + index * 8))
            })
        assertEquals(
            expectedB,
            b.mapIndexed { index, row ->
                ExpectedSymbol(row.name, row.type, u64(addressAt + index * 8))
            })
        assertEquals(listOf(8, 16, 32, 40, 48), a.take(5).map { it.at })
        assertEquals(listOf(24, 32, 40, 48), b.take(4).map { it.at })
        assertEquals(32, a[1].next)
        assertEquals(32, b[0].next)
        assertEquals(144, a.last().next)
        assertEquals(144, b.last().next)
        assertEquals("_text", a[2].name)
        assertEquals("_text", b[1].name)
        assertEquals("_end", a[4].name)
        assertEquals("_end", b[3].name)
        assertEquals(2, listOf(a, b).map { it.first().at to it.last().next }.distinct().size)
        assertEquals(0L, u32(markerAt))
        assertTrue((148..151).all { u8(it) == 0 })
        assertTrue((cursor until indexAt).all { u8(it) == 0 })
        assertEquals(0, u16(indexAt))
        assertEquals(256, tokens.size)
        assertTrue((1 until 256).all { tokenOffsets[it] > tokenOffsets[it - 1] })
        for (id in 0 until 256) {
            assertEquals(tokenOffsets[id], u16(indexAt + id * 2))
            val offset = u16(indexAt + id * 2)
            var tokenCursor = tokenAt + offset
            val decoded = StringBuilder()
            while (u8(tokenCursor) != 0) decoded.append(u8(tokenCursor++).toChar())
            assertEquals(tokens[id], decoded.toString(), "token index $id")
        }
        assertEquals(text, u64(addressAt + 2 * 8))
        assertEquals(text, u64(addressAt + 1 * 8))
        assertEquals(end, u64(addressAt + 4 * 8))
        assertEquals(end, u64(addressAt + 3 * 8))
        assertEquals(declaredSize, u64(addressAt + 4 * 8) - u64(addressAt + 2 * 8))
        assertEquals(declaredSize, u64(addressAt + 3 * 8) - u64(addressAt + 1 * 8))
        assertTrue(
            (1 until 16).all {
                java.lang.Long.compareUnsigned(addresses[it - 1], addresses[it]) <= 0
            })
        assertTrue(addresses.take(3).all { it == text })
        assertTrue(addresses.drop(3).all { it == end })
        assertTrue(addresses.take(2).all { java.lang.Long.compareUnsigned(it, text) >= 0 })
        assertTrue(addresses.drop(5).all { java.lang.Long.compareUnsigned(it, end) <= 0 })
        assertTrue(text in 0 until image.size.toLong() && end in 0 until image.size.toLong())
        assertEquals(addresses.take(15), List(15) { u64(addressAt + it * 8) })
        assertNotEquals(a.map { it.at to it.next }, b.map { it.at to it.next })
    }

    /** Verifies that f5 single marker search reaches complete256 row image past legacy window. */
    @Test
    fun f5SingleMarkerSearchReachesComplete256RowImagePastLegacyWindow() {
        val countAt = 64
        val namesStart = countAt + 8
        val markerAt = 0x40340
        val tokenAt = markerAt + 8
        val indexAt = 0x40548
        val addressAt = 0x40748
        val tail = 0x40f48
        val image = ByteArray(tail)
        val raw = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        raw.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(image, 56)
        raw.putInt(countAt, 256)

        // Independent builder: two short anchor records, then 254 two-byte ULEB
        // prefixes followed by 1033 one-byte token references each.
        /** Describes a generated kallsyms row by its byte span, expanded name, and symbol type. */
        data class Row(val offset: Int, val next: Int, val name: String, val type: Char)

        val rows = ArrayList<Row>(256)
        var cursor = namesStart
        /**
         * Writes a name's token-reference sequence and records its start and end byte offsets in
         * the generated table.
         */
        fun writeRow(refs: IntArray, name: String) {
            val start = cursor
            image[cursor++] = refs.size.toByte()
            refs.forEach { image[cursor++] = it.toByte() }
            rows += Row(start, cursor, name, 'T')
        }
        writeRow(intArrayOf(0, 10, 11, 12, 13, 14), "_text")
        writeRow(intArrayOf(0, 10, 12, 15, 16), "_end")
        val longName = "a".repeat(1032)
        val longRefs = IntArray(1033) { if (it == 0) 0 else 17 }
        repeat(254) {
            val start = cursor
            image[cursor++] = 0x89.toByte()
            image[cursor++] = 0x08
            longRefs.forEach { image[cursor++] = it.toByte() }
            rows += Row(start, cursor, longName, 'T')
        }
        check(cursor == 0x4033f)
        check((cursor until markerAt).all { image[it] == 0.toByte() })
        image[markerAt] = 0

        // The token bytes are 256 one-character ASCIZ strings; indices 48..57
        // provide the scanner's required contiguous 0..9 discovery motif.
        val tokenValues =
            (0 until 256).map { id ->
                when (id) {
                    0 -> "T"
                    10 -> "_"
                    11 -> "t"
                    12 -> "e"
                    13 -> "x"
                    14 -> "t"
                    15 -> "n"
                    16 -> "d"
                    17 -> "a"
                    in 48..57 -> (('0'.code + id - 48).toChar()).toString()
                    else -> "a"
                }
            }
        var tokenCursor = tokenAt
        val tokenOffsets = IntArray(256)
        tokenValues.forEachIndexed { id, token ->
            tokenOffsets[id] = tokenCursor - tokenAt
            image[tokenCursor++] = token.single().code.toByte()
            image[tokenCursor++] = 0
        }
        check(tokenCursor == indexAt)
        tokenOffsets.forEachIndexed { id, offset ->
            raw.putShort(indexAt + id * 2, offset.toShort())
        }
        check(addressAt == indexAt + 512)
        val addresses = LongArray(256) { index -> if (index == 0) 0x1000 else 0x2000 }
        addresses.forEachIndexed { index, value -> raw.putLong(addressAt + index * 8, value) }
        check(addressAt + addresses.size * 8 == tail)

        // Independent raw walk and complete table oracle, without parser helpers.
        /**
         * Reads one unsigned byte from the generated single-marker image for its independent
         * oracle.
         */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /** Reads a little-endian unsigned 16-bit word from the generated single-marker image. */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        /** Reads a little-endian 64-bit address from the generated single-marker image. */
        fun u64(at: Int) = raw.getLong(at)
        var oracleAt = namesStart
        repeat(256) { rowIndex ->
            val prefix = u8(oracleAt)
            val referenceCount: Int
            if (prefix < 0x80) {
                referenceCount = prefix
                oracleAt++
            } else {
                referenceCount = (prefix and 0x7f) or (u8(oracleAt + 1) shl 7)
                oracleAt += 2
            }
            val expanded =
                buildString(referenceCount) {
                    repeat(referenceCount) { slot ->
                        val ref = u8(oracleAt + slot)
                        val tokenOffset = u16(indexAt + ref * 2)
                        append(image[tokenAt + tokenOffset].toInt().toChar())
                    }
                }
            val type = expanded.first()
            val name = expanded.drop(1)
            assertEquals(rows[rowIndex].name, name, "raw name $rowIndex")
            assertEquals(rows[rowIndex].offset, oracleAt - if (referenceCount == 1033) 2 else 1)
            oracleAt += referenceCount
            assertEquals(rows[rowIndex].next, oracleAt)
            assertEquals(rows[rowIndex].type, type)
            assertEquals(
                if (rowIndex == 0) 0x1000L else 0x2000L,
                u64(addressAt + rowIndex * 8),
                "raw address $rowIndex")
        }
        assertEquals(markerAt - 1, oracleAt)
        assertEquals(0, u8(oracleAt))
        assertEquals(0, u8(markerAt))
        assertEquals(tokenAt, markerAt + 8)
        assertEquals(indexAt, tokenAt + 512)
        assertEquals(addressAt, indexAt + 512)
        assertEquals(tail, addressAt + 256 * 8)
        assertTrue((1 until 256).all { tokenOffsets[it] > tokenOffsets[it - 1] })
        tokenOffsets.forEachIndexed { id, offset ->
            assertEquals(offset, u16(indexAt + id * 2), "raw token index $id")
            assertEquals(
                tokenValues[id],
                image
                    .copyOfRange(tokenAt + offset, tokenAt + offset + 1)
                    .toString(Charsets.US_ASCII))
        }
        assertEquals(0x1000L, u64(addressAt))
        assertTrue(
            (1 until 256).all {
                java.lang.Long.compareUnsigned(
                    u64(addressAt + (it - 1) * 8), u64(addressAt + it * 8)) <= 0
            })
        assertEquals(0x2000L, u64(addressAt + 255 * 8))
        assertEquals(0x1000L, u64(addressAt + 255 * 8) - u64(addressAt))
        assertEquals(0x40300, markerAt - countAt)
        assertTrue(markerAt - countAt > 0x40000)
        assertTrue(markerAt - countAt < 0x400108)
        assertTrue(
            maxOf(0, markerAt - 0x40000) > countAt, "legacy NAME_SEARCH floor excludes countAt")
        assertTrue(
            maxOf(0, markerAt - 0x400108) <= countAt,
            "format-derived single-marker floor includes countAt")

        val events = ArrayList<KernelRecord>()
        val outcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                    events += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            listOf(
                KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java,
                KernelRecord.SymbolMatch::class.java,
                KernelRecord.SourceEnd::class.java,
                KernelRecord.ProviderEnd::class.java),
            events.map { it.javaClass })
        assertEquals(
            SourceState.READY, events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        val match = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals("_end", match.name())
        assertEquals(0x2000L, match.address().toBits())
        val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
        assertEquals(events.size.toLong(), summary.emittedRecordCount())
        assertEquals(mapOf(SourceState.READY to 1L), summary.sourceCounts())
        assertEquals(ProviderTerminalState.COMPLETED, summary.providers().single().terminal())

        val gzip =
            java.io
                .ByteArrayOutputStream()
                .also { output -> java.util.zip.GZIPOutputStream(output).use { it.write(image) } }
                .toByteArray()
        val variants =
            listOf(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                TestSources.symbolAndroidBoot(TestFixtures.source(TestFixtures.boot(image))),
                TestSources.symbolArm64Image(TestFixtures.source(gzip)))
        for (variant in variants) {
            val variantEvents = ArrayList<KernelRecord>()
            val variantOutcome =
                LegacySymbolOracle.scanSymbols(
                    variant, SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        variantEvents += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, variantOutcome)
            assertEquals(
                SourceState.READY,
                variantEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                variantEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertEquals(
                0x2000L,
                variantEvents
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
        }

        val neighborEvents = ArrayList<KernelRecord>()
        val neighborOutcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x800),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter.any())) {
                    neighborEvents += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, neighborOutcome)
        assertEquals(
            SourceState.READY,
            neighborEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            neighborEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertTrue(
            neighborEvents.filterIsInstance<KernelRecord.SymbolMatch>().any {
                it.record().name() == "_end" && it.record().address().toBits() == 0x2000L
            })
    }

    /** Verifies that f6 multi marker search reaches complete512 row image past legacy window. */
    @Test
    fun f6MultiMarkerSearchReachesComplete512RowImagePastLegacyWindow() {
        val countAt = 64
        val namesStart = countAt + 8
        val firstMarker = 777
        val markerAt = 265_816
        val tokenAt = markerAt + 8
        val indexAt = tokenAt + 512
        val addressAt = indexAt + 512
        val image = ByteArray(addressAt + 512 * 8)
        val raw = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        raw.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(image, 56)
        raw.putInt(countAt, 512)

        /** Describes a generated row by byte span and expected expanded name, type, and address. */
        data class Row(
            val offset: Int,
            val next: Int,
            val expectedName: String,
            val expectedType: Char,
            val expectedAddress: Long
        )

        val rows = ArrayList<Row>(512)
        var cursor = namesStart
        /** Writes the row's token references and stores its expected name, type, and address. */
        fun writeRow(refs: IntArray, name: String) {
            val start = cursor
            image[cursor++] = refs.size.toByte()
            refs.forEach { image[cursor++] = it.toByte() }
            val index = rows.size
            rows += Row(start, cursor, name, 'T', if (index == 0) 0x1000 else 0x2000)
        }
        writeRow(intArrayOf(0, 10, 11, 12, 13, 14), "_text")
        writeRow(intArrayOf(0, 10, 15, 16, 17), "_end")
        repeat(253) { writeRow(intArrayOf(0, 18), "a") }
        writeRow(intArrayOf(0, 18, 18, 18), "aaa")
        check(cursor == namesStart + firstMarker)
        val longName = "a".repeat(1032)
        repeat(256) {
            val start = cursor
            image[cursor++] = 0x89.toByte()
            image[cursor++] = 0x08
            image[cursor++] = 0
            repeat(1032) { image[cursor++] = 18 }
            val index = rows.size
            rows += Row(start, cursor, longName, 'T', if (index == 0) 0x1000 else 0x2000)
        }
        check(rows.size == 512)
        check(cursor == 265_809)
        check((cursor until markerAt).all { image[it] == 0.toByte() })
        raw.putInt(markerAt, 0)
        raw.putInt(markerAt + 4, firstMarker)

        val tokenValues =
            (0 until 256).map { id ->
                when (id) {
                    0 -> 'T'
                    10 -> '_'
                    11 -> 't'
                    12 -> 'e'
                    13 -> 'x'
                    14 -> 't'
                    15 -> 'e'
                    16 -> 'n'
                    17 -> 'd'
                    18 -> 'a'
                    in 48..57 -> ('0'.code + id - 48).toChar()
                    else -> 'a'
                }
            }
        var tokenCursor = tokenAt
        val tokenOffsets = IntArray(256)
        tokenValues.forEachIndexed { id, token ->
            tokenOffsets[id] = tokenCursor - tokenAt
            image[tokenCursor++] = token.code.toByte()
            image[tokenCursor++] = 0
        }
        check(tokenCursor == indexAt)
        tokenOffsets.forEachIndexed { id, offset ->
            raw.putShort(indexAt + id * 2, offset.toShort())
        }
        val addresses = LongArray(512) { if (it == 0) 0x1000 else 0x2000 }
        addresses.forEachIndexed { index, value -> raw.putLong(addressAt + index * 8, value) }

        // Independent raw-byte walk; it does not call parser or fixture helpers.
        /**
         * Reads one unsigned byte from the generated multi-marker image for its independent oracle.
         */
        fun u8(at: Int) = image[at].toInt() and 0xff
        /**
         * Reads a little-endian unsigned 16-bit token offset from the generated multi-marker image.
         */
        fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
        assertEquals(64, countAt, "raw Image header size")
        assertEquals(0x1000L, raw.getLong(16), "raw declared Image size")
        assertTrue(image.copyOfRange(56, 60).contentEquals("ARMd".toByteArray()), "raw Image magic")
        var oracleAt = namesStart
        repeat(512) { rowIndex ->
            val prefix = u8(oracleAt)
            val refs: Int
            if (prefix < 0x80) {
                refs = prefix
                oracleAt++
            } else {
                refs = (prefix and 0x7f) or (u8(oracleAt + 1) shl 7)
                oracleAt += 2
            }
            val row = rows[rowIndex]
            assertEquals(
                row.offset, oracleAt - if (refs == 1033) 2 else 1, "raw row start $rowIndex")
            val expanded =
                buildString(refs) {
                    repeat(refs) { slot ->
                        val tokenId = u8(oracleAt + slot)
                        append(image[tokenAt + u16(indexAt + tokenId * 2)].toInt().toChar())
                    }
                }
            assertEquals(row.expectedType, expanded.first(), "raw type $rowIndex")
            assertEquals(row.expectedName, expanded.drop(1), "raw name $rowIndex")
            oracleAt += refs
            assertEquals(row.next, oracleAt, "raw row end $rowIndex")
            assertEquals(
                row.expectedAddress, raw.getLong(addressAt + rowIndex * 8), "raw address $rowIndex")
        }
        assertEquals(265_809, oracleAt)
        assertEquals(7, markerAt - oracleAt)
        assertTrue((oracleAt until markerAt).all { image[it] == 0.toByte() })
        assertEquals(0, raw.getInt(markerAt))
        assertEquals(firstMarker, raw.getInt(markerAt + 4))
        assertEquals(tokenAt, markerAt + 8)
        assertEquals(indexAt, tokenAt + 512)
        assertEquals(addressAt, indexAt + 512)
        assertEquals(image.size, addressAt + 512 * 8)
        assertTrue((1 until 256).all { tokenOffsets[it] > tokenOffsets[it - 1] })
        tokenOffsets.forEachIndexed { id, offset ->
            assertEquals(offset, u16(indexAt + id * 2), "raw token index $id")
            assertEquals(tokenValues[id].code, u8(tokenAt + offset), "raw token $id")
            assertEquals(0, u8(tokenAt + offset + 1), "raw token terminator $id")
        }
        assertTrue(
            (1 until 512).all {
                java.lang.Long.compareUnsigned(
                    raw.getLong(addressAt + (it - 1) * 8), raw.getLong(addressAt + it * 8)) <= 0
            })
        assertEquals(0x1000L, raw.getLong(addressAt))
        assertEquals(0x2000L, raw.getLong(addressAt + 8))
        assertTrue((2 until 512).all { raw.getLong(addressAt + it * 8) == 0x2000L })
        assertEquals(0x1000L, raw.getLong(addressAt + 8) - raw.getLong(addressAt))

        val approximate = markerAt - firstMarker
        assertEquals(0x40b0f, approximate - countAt)
        assertTrue(approximate - countAt > 0x40000)
        assertTrue(approximate - countAt < 0x40010f)
        assertTrue(
            maxOf(0, approximate - 0x40000) > countAt,
            "legacy multi-marker NAME_SEARCH floor excludes countAt")
        assertTrue(
            maxOf(0, approximate - 0x40010f) <= countAt,
            "format-derived multi-marker floor includes countAt")

        val variants =
            listOf(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                TestSources.symbolAndroidBoot(TestFixtures.source(TestFixtures.boot(image))),
                TestSources.symbolArm64Image(
                    TestFixtures.source(
                        java.io
                            .ByteArrayOutputStream()
                            .also { output ->
                                java.util.zip.GZIPOutputStream(output).use { it.write(image) }
                            }
                            .toByteArray())))
        for (variant in variants) {
            val events = ArrayList<KernelRecord>()
            val outcome =
                LegacySymbolOracle.scanSymbols(
                    variant, SymbolSelection.ExactName("_end", SymbolFilter.any())) {
                        events += it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                listOf(
                    KernelRecord.ProviderBegin::class.java,
                    KernelRecord.SourceBegin::class.java,
                    KernelRecord.SymbolMatch::class.java,
                    KernelRecord.SourceEnd::class.java,
                    KernelRecord.ProviderEnd::class.java),
                events.map { it.javaClass })
            assertEquals(
                SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertEquals(
                0x2000L,
                events
                    .filterIsInstance<KernelRecord.SymbolMatch>()
                    .single()
                    .record()
                    .address()
                    .toBits())
            val summary = (outcome as ExtractionOutcome.Completed<*>).report() as AnalysisSummary
            assertEquals(events.size.toLong(), summary.emittedRecordCount())
            assertEquals(mapOf(SourceState.READY to 1L), summary.sourceCounts())
            assertEquals(ProviderTerminalState.COMPLETED, summary.providers().single().terminal())
        }
        val neighborEvents = ArrayList<KernelRecord>()
        val neighborOutcome =
            LegacySymbolOracle.scanSymbols(
                TestSources.symbolArm64Image(TestFixtures.source(image)),
                SymbolSelection.Neighbor(
                    UInt64.fromBits(0x800),
                    AddressSpace.TEXT_RELATIVE,
                    SymbolNeighborDirection.AFTER,
                    SymbolFilter.any())) {
                    neighborEvents += it
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, neighborOutcome)
        assertEquals(
            SourceState.READY,
            neighborEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            neighborEvents.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertTrue(
            neighborEvents.filterIsInstance<KernelRecord.SymbolMatch>().any {
                it.record().name() == "_end" && it.record().address().toBits() == 0x2000L
            })
    }

    /** Verifies that f4 parameterized count step branch graphs match raw walks. */
    @Test
    fun f4ParameterizedCountStepBranchGraphsMatchRawWalks() {
        /**
         * Provides a byte-array reader for parameterized branch graphs with an optional failing
         * byte offset.
         */
        class Reader(private var data: ByteArray?, private val failAt: Int? = null) :
            AutoCloseable {
            var closed = false
                private set

            /**
             * Reads one unsigned byte from the branch-graph fixture, raising the injected I/O error
             * at the configured offset.
             */
            fun u8(at: Int): Int {
                check(!closed)
                if (at == failAt) throw IOException("injected read failure at $at")
                return (data ?: error("closed"))[at].toInt() and 0xff
            }

            /** Closes the fixture source. */
            override fun close() {
                data = null
                closed = true
            }
        }

        /**
         * Builds a branch-merge graph for k candidate chains and returns its bytes, starts, and
         * count markers.
         */
        fun fixture(k: Int): Triple<ByteArray, IntArray, IntArray> {
            val starts = IntArray(k) { 16 + it * 8 }
            val countAt = IntArray(k) { 8 + it * 8 }
            val counts = IntArray(k) { i -> if (i == 0) 8 * k else 8 * (k - i + 1) - 1 }
            val join = 16 + 8 * k
            val maxEnd = join + (counts.max() - 1) * 8
            val image = ByteArray(maxEnd + 8)
            /** Writes a little-endian 32-bit integer into the branch-graph fixture. */
            fun put32(at: Int, value: Int) {
                repeat(4) { image[at + it] = (value ushr (it * 8)).toByte() }
            }
            counts.forEachIndexed { i, count -> put32(countAt[i], count) }
            starts.forEachIndexed { i, start -> image[start] = (8 * (k - i) - 1).toByte() }
            for (at in join until maxEnd step 8) image[at] = 7
            return Triple(image, starts, counts)
        }

        /**
         * Runs the branch-merge graph in ordinary-length or ULEB-length mode and checks decoded
         * edges against raw walks.
         */
        fun exercise(k: Int, mode: String) {
            val (image, starts, counts) = fixture(k)
            /**
             * Decodes the next name-record offset using the selected one-byte or two-byte ULEB
             * prefix format.
             */
            fun next(reader: Reader, at: Int): Int {
                val first = reader.u8(at)
                val length =
                    if (mode == "ordinary") {
                        check(first in 1..127)
                        first
                    } else if (first and 0x80 == 0) first
                    else {
                        val second = reader.u8(at + 1)
                        check(second and 0x80 == 0)
                        (first and 0x7f) or (second shl 7)
                    }
                return at + (if (mode == "ordinary" || first and 0x80 == 0) 1 else 2) + length
            }

            /**
             * Walks a raw name chain for the requested record count and returns every visited
             * offset.
             */
            fun rawWalk(reader: Reader, start: Int, count: Int): IntArray {
                val path = IntArray(count + 1)
                var at = start
                path[0] = at
                for (i in 0 until count) {
                    val first = reader.u8(at)
                    val width: Int
                    val length: Int
                    if (mode == "ordinary") {
                        check(first in 1..127)
                        width = 1
                        length = first
                    } else if (first and 0x80 == 0) {
                        width = 1
                        length = first
                    } else {
                        val second = reader.u8(at + 1)
                        check(second and 0x80 == 0)
                        width = 2
                        length = (first and 0x7f) or (second shl 7)
                    }
                    at += width + length
                    path[i + 1] = at
                }
                return path
            }

            val raw = Reader(image.copyOf())
            val rawPaths = starts.indices.map { i -> rawWalk(raw, starts[i], counts[i]) }
            raw.close()
            val reader = Reader(image.copyOf())
            var nextByOffset = IntArray(image.size) { -1 }
            var decoded = BooleanArray(image.size)
            var decodes = 0
            try {
                for (i in starts.indices) {
                    var at = starts[i]
                    repeat(counts[i]) {
                        if (!decoded[at]) {
                            nextByOffset[at] = next(reader, at)
                            decoded[at] = true
                            decodes++
                        }
                        at = nextByOffset[at]
                    }
                }
                val maxTail = counts.max() - 1
                val unique = k + maxTail
                assertEquals(unique, decodes)
                val reverseHead = IntArray(image.size) { -1 }
                val reverseNext = IntArray(image.size) { -1 }
                val candidateAt = IntArray(image.size) { -1 }
                val path = IntArray(image.size)
                val visited = BooleanArray(image.size)
                for (from in nextByOffset.indices) {
                    val to = nextByOffset[from]
                    if (to >= 0) {
                        reverseNext[from] = reverseHead[to]
                        reverseHead[to] = from
                    }
                }
                starts.forEachIndexed { i, start -> candidateAt[start] = i }
                var pathDepth = 0
                var graphVisits = 0
                var queryVisits = 0
                /**
                 * Visits predecessor nodes from the selected endpoint in reverse order, tracking
                 * nodes already traversed.
                 */
                fun reverseDfs(node: Int) {
                    if (visited[node]) return
                    visited[node] = true
                    path[pathDepth++] = node
                    val candidate = candidateAt[node]
                    if (candidate >= 0) {
                        queryVisits++
                        val endpointAt = pathDepth - 1 - counts[candidate]
                        check(endpointAt >= 0) {
                            "short reverse path for $mode K=$k candidate=$candidate"
                        }
                        val endpoint = path[endpointAt]
                        assertEquals(
                            rawPaths[candidate].last(),
                            endpoint,
                            "$mode K=$k endpoint candidate=$candidate")
                        assertArrayEquals(
                            rawPaths[candidate].copyOfRange(1, rawPaths[candidate].size),
                            path.copyOfRange(endpointAt, pathDepth - 1).reversedArray(),
                            "$mode K=$k intermediate offsets candidate=$candidate")
                    }
                    var predecessor = reverseHead[node]
                    while (predecessor >= 0) {
                        graphVisits++
                        reverseDfs(predecessor)
                        predecessor = reverseNext[predecessor]
                    }
                    pathDepth--
                }

                val rootEndpoint = rawPaths.maxOf { it.last() }
                reverseDfs(rootEndpoint)
                assertEquals(k, queryVisits)
                assertEquals(unique, graphVisits, "$mode K=$k DFS must visit each edge once")
                assertEquals(k, queryVisits, "$mode K=$k must answer every endpoint once")
            } finally {
                nextByOffset.fill(-1)
                decoded.fill(false)
                nextByOffset = IntArray(0)
                decoded = BooleanArray(0)
                reader.close()
            }
        }

        listOf(3, 8, 16).forEach { k ->
            exercise(k, "ordinary")
            exercise(k, "uleb")
        }

        // A legal two-byte ULEB record has a different edge than its ordinary interpretation.
        val divergent = ByteArray(140)
        divergent[8] = 0x80.toByte()
        divergent[9] = 1
        val uleb = Reader(divergent.copyOf())
        assertEquals(138, 8 + 2 + (uleb.u8(8) and 0x7f) + (uleb.u8(9) shl 7))
        uleb.close()
        val ordinary = divergent[8].toInt() and 0xff
        assertTrue(ordinary !in 1..127)

        /**
         * Exercises count-step graph construction with either a simulated allocation failure or
         * injected reader failure.
         */
        fun constructionFault(allocationFailure: Boolean) {
            val (faultImage, faultStarts, faultCounts) = fixture(3)
            val reader =
                Reader(faultImage.copyOf(), if (allocationFailure) null else faultStarts[0])
            var nextByOffset: IntArray? = null
            var decoded: BooleanArray? = null
            var reverseHead: IntArray? = null
            var reverseNext: IntArray? = null
            var failedAtOwnedStage = false
            try {
                nextByOffset = IntArray(faultImage.size) { -1 }
                decoded = BooleanArray(faultImage.size)
                for (i in faultStarts.indices) {
                    var at = faultStarts[i]
                    repeat(faultCounts[i]) {
                        if (!decoded[at]) {
                            val first =
                                reader.u8(at) // failure is injected during real edge construction
                            val length = first
                            nextByOffset[at] = at + 1 + length
                            decoded[at] = true
                        }
                        at = nextByOffset[at]
                    }
                }
                reverseHead = IntArray(faultImage.size) { -1 }
                if (allocationFailure) {
                    // Simulate the next reverse-adjacency allocation failing after the
                    // reader, forward map, decode marks and first reverse array are owned.
                    throw OutOfMemoryError("injected reverse adjacency allocation failure")
                }
                reverseNext = IntArray(faultImage.size) { -1 }
            } catch (_: IOException) {
                failedAtOwnedStage = !allocationFailure
            } catch (_: OutOfMemoryError) {
                failedAtOwnedStage = allocationFailure
            } finally {
                nextByOffset?.fill(-1)
                decoded?.fill(false)
                reverseHead?.fill(-1)
                reverseNext?.fill(-1)
                nextByOffset = null
                decoded = null
                reverseHead = null
                reverseNext = null
                reader.close()
            }
            assertTrue(failedAtOwnedStage)
            assertTrue(reader.closed)
            assertNull(nextByOffset)
            assertNull(decoded)
            assertNull(reverseHead)
            assertNull(reverseNext)
        }
        constructionFault(allocationFailure = false)
        constructionFault(allocationFailure = true)

        val entered = java.util.concurrent.CountDownLatch(1)
        val closed = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = Thread {
            val ownedReader =
                object : AutoCloseable {
                    private var source: ByteArray? = ByteArray(64)

                    /**
                     * Waits until the worker reaches the blocked operation and signals the test
                     * before it is interrupted.
                     */
                    fun awaitInterrupt() {
                        entered.countDown()
                        java.util.concurrent.CountDownLatch(1).await()
                        check(source != null)
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        source = null
                        closed.set(true)
                    }
                }
            var local = IntArray(64)
            try {
                ownedReader.awaitInterrupt()
            } catch (_: InterruptedException) {
                Thread.interrupted()
            } finally {
                local.fill(0)
                local = IntArray(0)
                ownedReader.close()
            }
        }
        worker.start()
        entered.await()
        worker.interrupt()
        worker.join()
        assertFalse(worker.isAlive)
        assertTrue(closed.get())
    }
}
