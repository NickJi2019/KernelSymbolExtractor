package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.ReportMerger
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import java.io.RandomAccessFile
import java.io.IOException
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.file.AccessDeniedException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

internal class SymbolProviderTest {
    private fun scratchCount(): Long = Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use {
        stream -> stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
    }

    private fun measureSymbolScan(label: String, scan: () -> Unit) {
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        val scratchBefore = scratchCount()
        scan()
        assertEquals(scratchBefore, scratchCount(), "$label scratch cleanup")
        println("symbol-scan-peak label=$label heapPoolPeakUsedBytes=" +
            pools.sumOf { it.peakUsage.used })
    }

    private fun probeText(probe: ProbeSpec): String = when (probe) {
        is ProbeSpec.SymbolAddress -> "${probe.symbolName()}:${probe.requestedSpace()}"
        else -> probe.javaClass.simpleName
    }

    private fun valueText(value: FactValue): String = when (value) {
        is FactValue.AddressValue -> "${value.value()}:${value.addressSpace()}"
        else -> value.javaClass.simpleName
    }

    private fun supportText(support: SupportObservation): String =
        "${probeText(support.probe())}=${valueText(support.value())}@" +
            "${support.location()}:${support.family()}" +
            support.supports().joinToString(prefix = "[", postfix = "]") { supportText(it) }

    private fun request(vararg names: String, space: AddressSpace = AddressSpace.STATIC_VIRTUAL) =
        ExtractionRequestSet(names.map { name -> TestFixtures.fact(name,
            FactValueType.AddressType(space), ProbeSpec.SymbolAddress(name, space)) })

    private fun report(request: ExtractionRequestSet, input: SymbolInput,
        real: Boolean = false): SymbolReport {
        val outcome = SymbolExtractionCoordinator.extract(request, input,
            if (real) StandardLimits.btf else TestFixtures.limits()) { TestFixtures.producer }
        assertTrue(outcome is ExtractionOutcome.Completed, when (outcome) {
            is ExtractionOutcome.Failed -> "${outcome.stage()}: ${outcome.failure().detailCode().value()}"
            is ExtractionOutcome.Rejected -> "${outcome.stage()}: ${outcome.failure().detailCode().value()}"
            else -> outcome.toString()
        })
        val report = (outcome as ExtractionOutcome.Completed).report() as SymbolReport
        if (real) {
            println("symbol-report version=${report.producer().version()} " +
                "request=${request.facts().map { fact ->
                    "${fact.key()}:${fact.valueType().javaClass.simpleName}:" +
                        fact.probes().joinToString { probeText(it) }
                }}")
            report.providers().forEach { provider ->
                println("symbol-provider kind=${provider.kind()} terminal=${provider.terminal()} " +
                    "reason=${provider.reasonCode().value()} version=${provider.producer().version()} " +
                    "diagnostics=${provider.diagnostics()}")
                provider.sources().forEach { source ->
                    println("symbol-source kind=${source.sourceKind()} format=${source.detectedFormat()} " +
                        "state=${source.state()} bytes=${source.sourceByteCount()} " +
                        "reason=${source.reasonCode().value()} steps=${source.conversionSteps().map {
                            "${it.operation()}@${it.inputOffset()}+${it.inputLength()}:" +
                                "${it.outputFormat()}:${it.outputByteCount()}"
                        }}")
                    source.observations().forEach { observation ->
                        val head = "${observation.factKey()}:${probeText(observation.probe())}"
                        println("symbol-observation " + when (observation) {
                            is ProviderObservation.Candidate -> "$head Candidate=" +
                                "${valueText(observation.value())}@${observation.location()} " +
                                "supports=${observation.supports().map { supportText(it) }}"
                            is ProviderObservation.Miss -> "$head Miss=${observation.reason().value()}"
                            is ProviderObservation.Unavailable ->
                                "$head Unavailable=${observation.reason().value()}"
                            is ProviderObservation.Failed -> "$head Failed=${observation.reason().value()}"
                        })
                    }
                }
            }
            report.facts().forEach { (key, result) ->
                val resolution = result.resolution()
                println("symbol-fact $key=" + when (resolution) {
                    is FactResolution.Value -> "${valueText(resolution.value())} level=${resolution.level()} " +
                        "policy=${resolution.policySatisfied()} dependencies=${result.dependencyKeys()}"
                    else -> resolution.javaClass.simpleName
                })
            }
        }
        return report
    }

    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            override fun size() = file.length()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                val data = ByteArray(length)
                file.seek(offset)
                file.readFully(data)
                return ByteChunk.copyOf(ByteBuffer.wrap(data).asReadOnlyBuffer())
            }
            override fun close() = file.close()
        }
    }

    private fun value(report: SymbolReport, key: String): Long =
        ((report.facts()[key]!!.resolution() as FactResolution.Value)
            .value() as FactValue.AddressValue).value().toBits()

    private fun embedded(newLayout: Boolean, mode: String,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN): ByteArray {
        val count = 4
        val relative = mode != "absolute"
        val width = if (relative) 4 else 8
        val bytes = ByteArray(2048)
        val buffer = ByteBuffer.wrap(bytes).order(order)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(16, 0x1000).putLong(24,
                if (order == ByteOrder.BIG_ENDIAN) 1 else 0)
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
        val tokenAt = (markerAt + 4 + 7) and -8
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
        val raw = when (mode) {
            "absolute" -> longArrayOf(0x1000, 0x1800, 0x2000, 0x2000)
            "relative" -> longArrayOf(0, 0x800, 0x1000, 0x1000)
            else -> longArrayOf(-1, -0x801, -0x1001, 0x3000)
        }
        for (index in 0 until count) if (relative) buffer.putInt(addressAt + index * 4,
            raw[index].toInt()) else buffer.putLong(addressAt + index * 8, raw[index])
        if (relative) {
            val baseAt = if (newLayout) (addressAt + count * 4 + 7) and -8 else countAt - 8
            buffer.putLong(baseAt, 0x1000)
        }
        return bytes
    }

    private fun embeddedWithLongToken(length: Int, referenced: Boolean): Pair<ByteArray, String> {
        val longName = "a".repeat(length)
        val bytes = ByteArray(length + 4096)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, 0x1000)
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, 4)
        var cursor = 72
        val names = listOf("T_text".toByteArray(),
            if (referenced) byteArrayOf('D'.code.toByte(), 'Z'.code.toByte())
            else "Dinit_task".toByteArray(),
            "T_end".toByteArray(), "Dpercpu".toByteArray())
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
            val token = if (index == if (referenced) 'Z'.code else 255) longName
                else if (index in 32..126) index.toChar().toString() else "x"
            for (char in token) bytes[cursor++] = char.code.toByte()
            bytes[cursor++] = 0
        }
        val indexAt = (cursor + 7) and -8
        for (index in 0 until 256) buffer.putShort(indexAt + index * 2, offsets[index].toShort())
        val addressAt = (indexAt + 512 + 7) and -8
        for ((index, value) in intArrayOf(0, 0x800, 0x1000, 0x1000).withIndex())
            buffer.putInt(addressAt + index * 4, value)
        buffer.putLong((addressAt + 16 + 7) and -8, 0x1000)
        return bytes to if (referenced) longName else "init_task"
    }

    @Test fun publicSymbolScanReadsReferencedLongTokenWithoutCopyingTablePayload() {
        for ((length, referenced) in listOf(300 to true, 5000 to false)) {
            val (image, name) = embeddedWithLongToken(length, referenced)
            val records = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(
                SymbolInput.Arm64Image(TestFixtures.source(image)),
                SymbolSelection.ExactName(name, SymbolFilter.any())) { records += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(0x1800L,
                records.filterIsInstance<KernelRecord.SymbolMatch>().single().record().address().toBits())
        }
    }

    @Test fun publicSymbolScanRejectsBrokenLongTokenIndexAndTerminator() {
        val (good, name) = embeddedWithLongToken(300, true)
        val digitRun = (0..9).flatMap { listOf(('0'.code + it).toByte(), 0.toByte()) }
            .toByteArray()
        val digitAt = good.indices.first { at -> at + digitRun.size <= good.size &&
            digitRun.indices.all { good[at + it] == digitRun[it] } }
        val tokenAt = digitAt - 48 * 2
        val indexAt = (tokenAt + 512 + 299 + 7) and -8
        val finalNul = tokenAt + 512 + 299 - 1
        val broken = listOf(
            good.clone().also { it[indexAt + 96] = 0x7f },
            good.clone().also { image ->
                for (at in finalNul until indexAt) image[at] = 'x'.code.toByte()
            })
        for ((case, image) in broken.withIndex()) {
            val records = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(
                SymbolInput.Arm64Image(TestFixtures.source(image)),
                SymbolSelection.ExactName(name, SymbolFilter.any())) { records += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.SYMBOL_ABSENT,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state(), "case=$case")
            assertTrue(records.none { it is KernelRecord.SymbolMatch })
        }
    }

    @Test fun publicSymbolScanAcceptsBigEndianMarkerWithoutZeroBeforeTokenTable() {
        val bytes = ByteArray(8192)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(16, 0x1000).putLong(24, 1)
        "ARMd".toByteArray().copyInto(bytes, 56)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(64, 257)
        val first = 72
        var cursor = first
        var secondMarker = 0
        repeat(257) { index ->
            if (index == 256) secondMarker = cursor - first
            val name = when (index) {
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
            buffer.putInt(addressAt + index * 4, when (index) {
                0 -> 0
                256 -> 0x1000
                else -> 0x800
            })
        }
        buffer.putLong((addressAt + 257 * 4 + 7) and -8, 0x1000)
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.Arm64Image(TestFixtures.source(bytes)),
            SymbolSelection.ExactName("_end", SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(0x2000L,
            records.filterIsInstance<KernelRecord.SymbolMatch>().single().record().address().toBits())

        val invalid = listOf(
            bytes.clone().also { it[tokenAt] = 1 },
            bytes.clone().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN)
                .putShort(indexAt + 96, 95) },
            bytes.clone().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN)
                .putShort(indexAt + 96, 99) },
            bytes.clone().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN)
                .putShort(indexAt + 2, 0) })
        for ((case, image) in invalid.withIndex()) {
            val rejected = ArrayList<KernelRecord>()
            val terminal = KernelExtractors.scanSymbols(
                SymbolInput.Arm64Image(TestFixtures.source(image)),
                SymbolSelection.ExactName("_end", SymbolFilter.any())) { rejected += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, terminal)
            assertEquals(SourceState.SYMBOL_ABSENT,
                rejected.filterIsInstance<KernelRecord.SourceEnd>().single().state(), "case=$case")
            assertTrue(rejected.none { it is KernelRecord.SymbolMatch })
        }
    }

    @Test fun denseFalseDigitRunsKeepTokenFrontEndLinear() {
        val pattern = (0..9).flatMap { listOf(('0'.code + it).toByte(), 0.toByte()) }
            .toByteArray()
        var previous: Pair<Long, Long>? = null
        for (repetitions in listOf(2000, 4000)) {
            val image = ByteArray(pattern.size * repetitions)
            repeat(repetitions) { pattern.copyInto(image, it * pattern.size) }
            var backingRead = 0L
            val reader = object : BoundedReader {
                override val size = image.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    backingRead += length
                    return ByteChunk.copyOf(ByteBuffer.wrap(image, offset.toInt(), length)
                        .asReadOnlyBuffer())
                }
            }
            val metrics = TokenScanMetrics()
            val result = EmbeddedKallsymsParser.walkTokenStreaming(EmbeddedImage(reader,
                image.size, 0x1000, Endianness.LITTLE, DetectedFormat.ARM64_IMAGE,
                emptyList()), SourceKind.ARM64_IMAGE, OperationCheckpoint(), {}, metrics)
            assertEquals(SourceState.SYMBOL_ABSENT, result.state)
            assertEquals(image.size.toLong(), metrics.scannedBytes)
            assertTrue(metrics.candidateProbes > 0)
            assertTrue(metrics.maxResidentParts <= 256)
            assertTrue(backingRead <= 2L * image.size)
            println("token-front-scan bytes=${metrics.scannedBytes} " +
                "candidateProbes=${metrics.candidateProbes} backingRead=$backingRead " +
                "maxResidentParts=${metrics.maxResidentParts}")
            previous?.let { (oldBytes, oldProbes) ->
                assertEquals(oldBytes * 2, metrics.scannedBytes)
                // The first 256 token slots need at most 26 ten-token runs to fill.
                assertTrue(metrics.candidateProbes <= oldProbes * 2 + 26)
            }
            previous = metrics.scannedBytes to metrics.candidateProbes
        }
    }

    @Test fun unusedLongFinalTokenKeepsBoundedFrontEndResidency() {
        for (length in listOf(5000, 10000)) {
            val (image, _) = embeddedWithLongToken(length, false)
            var backingRead = 0L
            val reader = object : BoundedReader {
                override val size = image.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    backingRead += length
                    return ByteChunk.copyOf(ByteBuffer.wrap(image, offset.toInt(), length)
                        .asReadOnlyBuffer())
                }
            }
            val metrics = TokenScanMetrics()
            val data = EmbeddedKallsymsParser.walkTokenStreaming(EmbeddedImage(reader,
                image.size, 0x1000, Endianness.LITTLE, DetectedFormat.ARM64_IMAGE,
                emptyList()), SourceKind.ARM64_IMAGE, OperationCheckpoint(), {}, metrics)
            assertEquals(SourceState.READY, data.state)
            assertEquals(image.size.toLong(), metrics.scannedBytes)
            assertEquals(1, metrics.candidateProbes)
            assertEquals(256, metrics.maxResidentParts)
            assertTrue(backingRead <= 2L * image.size)
            println("token-front-long length=$length scanned=${metrics.scannedBytes} " +
                "candidateProbes=${metrics.candidateProbes} backingRead=$backingRead " +
                "maxResidentParts=${metrics.maxResidentParts}")
        }
    }

    private fun elf(order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        symtabType: Int = 2, link: Int = 2, entrySize: Long = 24,
        flags: Long = 0): ByteArray {
        val bytes = ByteArray(512)
        val buffer = ByteBuffer.wrap(bytes).order(order)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = if (order == ByteOrder.LITTLE_ENDIAN) 1 else 2
        bytes[6] = 1
        buffer.putShort(16, 2).putShort(18, 183).putInt(20, 1)
            .putLong(40, 64).putShort(52, 64).putShort(58, 64).putShort(60, 4)
        buffer.putInt(128 + 4, symtabType).putLong(128 + 8, flags)
            .putLong(128 + 24, 320).putLong(128 + 32, 48)
            .putInt(128 + 40, link).putLong(128 + 56, entrySize)
        buffer.putInt(192 + 4, 3).putLong(192 + 24, 368).putLong(192 + 32, 11)
        buffer.putInt(256 + 4, 1).putLong(256 + 8, 2)
        buffer.putInt(344, 1)
        bytes[348] = 2
        buffer.putShort(350, 3).putLong(352, 0x1234)
        "\u0000init_task\u0000".toByteArray().copyInto(bytes, 368)
        return bytes
    }

    @Test fun systemMapReturnsRequestedAddressesAndPreservesTextAnchor() {
        val source = TestFixtures.source("0000000000001000 T _text\n0000000000001200 D init_task\n".toByteArray())
        val result = report(request("init_task", "_text"), SymbolInput.SystemMap(source))
        assertEquals(SourceState.READY, result.providers().single().sources().single().state())
        assertEquals(DetectedFormat.SYMBOL_TEXT,
            result.providers().single().sources().single().detectedFormat())
        assertEquals(0x1200L, value(result, "init_task"))
        assertEquals(0x1000L, value(result, "_text"))
    }

    @Test fun textVariantsHandleModulesAbsoluteNamesRedactionAndSpace() {
        val rows = ("0000000000001000 T _text\n" +
            "0000000000001200 A init_task\n" +
            "0000000000001300 D init_task\n" +
            "0000000000001400 T module_only [module]\n").toByteArray()
        val static = report(request("init_task", "module_only"),
            SymbolInput.KallsymsText(TestFixtures.source(rows), AddressSpace.STATIC_VIRTUAL))
        assertEquals(0x1300L, value(static, "init_task"))
        assertTrue(static.facts()["module_only"]!!.resolution() is FactResolution.Missing)
        val wrongSpace = report(request("init_task", space = AddressSpace.RUNTIME_VIRTUAL),
            SymbolInput.SystemMap(TestFixtures.source(rows)))
        assertTrue(wrongSpace.facts()["init_task"]!!.resolution() is FactResolution.Missing)
        val zero = ("0000000000000000 T _text\n" +
            "0000000000000000 D init_task\n").toByteArray()
        val redacted = report(request("init_task", space = AddressSpace.RUNTIME_VIRTUAL),
            SymbolInput.ProcKallsyms(TestFixtures.source(zero)))
        assertEquals(SourceState.REDACTED,
            redacted.providers().single().sources().single().state())
        assertTrue(redacted.facts()["init_task"]!!.resolution() is FactResolution.Missing)
    }

    @Test fun duplicateValuesAndTextAnchorFailuresRemainExplicit() {
        val duplicate = ("1000 T _text\n1200 D init_task\n1200 D init_task\n" +
            "1300 D init_task\n").toByteArray()
        val conflict = report(request("init_task"),
            SymbolInput.SystemMap(TestFixtures.source(duplicate)))
        assertEquals(2, (conflict.facts()["init_task"]!!.resolution()
            as FactResolution.Conflict).values().size)
        val limited = assertInstanceOf(ExtractionOutcome.Completed::class.java,
            SymbolExtractionCoordinator.extract(request("init_task"),
                SymbolInput.SystemMap(TestFixtures.source(duplicate)),
                TestFixtures.limits(maxCandidatesPerFact = 1)) { TestFixtures.producer }).report() as SymbolReport
        assertEquals(SourceState.LIMIT_EXCEEDED,
            limited.providers().single().sources().single().state())
        assertEquals(ProviderTerminalState.FAILED, limited.providers().single().terminal())
        assertTrue(limited.facts()["init_task"]!!.resolution() is FactResolution.Missing)
        val relative = report(request("init_task", space = AddressSpace.TEXT_RELATIVE),
            SymbolInput.SystemMap(TestFixtures.source("1000 T _text\n1200 D init_task\n".toByteArray())))
        assertEquals(0x200L, value(relative, "init_task"))
        val anchored = relative.providers().single().sources().single().observations().single()
            as ProviderObservation.Candidate
        assertEquals("_text", (anchored.supports().single().probe()
            as ProbeSpec.SymbolAddress).symbolName())
        for (rows in listOf("1200 D init_task\n",
            "1000 T _text\n1100 T _text\n1200 D init_task\n",
            "1000 T _text\n0f00 D init_task\n",
            "1000 T _text\n0f00 D init_task\n1200 D init_task\n")) {
            val missing = report(request("init_task", space = AddressSpace.TEXT_RELATIVE),
                SymbolInput.SystemMap(TestFixtures.source(rows.toByteArray())))
            assertTrue(missing.facts()["init_task"]!!.resolution() is FactResolution.Missing)
        }
    }

    @Test fun textLineAndRecordBudgetsHaveInclusiveBoundaries() {
        val prefix = "1000 T "
        val exact = (prefix + "x".repeat(4096 - prefix.length)).toByteArray()
        val valid = report(request("init_task"),
            SymbolInput.SystemMap(TestFixtures.source(exact)))
        assertEquals(SourceState.READY, valid.providers().single().sources().single().state())
        val over = report(request("init_task"),
            SymbolInput.SystemMap(TestFixtures.source(exact + byteArrayOf('x'.code.toByte()))))
        assertEquals(SourceState.LIMIT_EXCEEDED,
            over.providers().single().sources().single().state())
        val million = "0 T x\n".repeat(1_000_000).toByteArray()
        fun state(bytes: ByteArray) = (assertInstanceOf(ExtractionOutcome.Completed::class.java,
            SymbolExtractionCoordinator.extract(request("init_task"),
                SymbolInput.SystemMap(TestFixtures.source(bytes)), StandardLimits.btf) {
                TestFixtures.producer
            }).report() as SymbolReport).providers().single().sources().single().state()
        assertEquals(SourceState.READY, state(million))
        assertEquals(SourceState.LIMIT_EXCEEDED,
            state(million + "0 T x\n".toByteArray()))
    }

    @Test fun malformedTextAndAccessDenialAreTypedAndCloseLease() {
        for (bytes in listOf(byteArrayOf(0xff.toByte(), 10),
            "not a symbol row\n".toByteArray(),
            "1000 T name\u0000suffix\n".toByteArray(),
            ("1000 T " + "x".repeat(4097)).toByteArray())) {
            val result = report(request("init_task"), SymbolInput.SystemMap(TestFixtures.source(bytes)))
            assertTrue(result.providers().single().sources().single().state() in
                setOf(SourceState.SOURCE_CORRUPT, SourceState.LIMIT_EXCEEDED))
            assertEquals(ProviderTerminalState.FAILED, result.providers().single().terminal())
        }
        val denied = report(request("init_task"), SymbolInput.ProcKallsyms(
            ArtifactSource { throw AccessDeniedException("test") }))
        assertEquals(SourceState.DENIED, denied.providers().single().sources().single().state())
        assertNull(denied.providers().single().sources().single().sourceByteCount())
        val closes = java.util.concurrent.atomic.AtomicInteger()
        val source = TestFixtures.source("1000 T init_task\n".toByteArray(), closes = closes)
        report(request("init_task"), SymbolInput.SystemMap(source))
        assertEquals(1, closes.get())
    }

    @Test fun openReadCleanupAndInterruptionHaveDistinctOutcomes() {
        val request = request("init_task")
        val openFailed = report(request, SymbolInput.SystemMap(
            ArtifactSource { throw IOException("test") }))
        assertEquals(SourceState.READ_FAILED,
            openFailed.providers().single().sources().single().state())
        assertNull(openFailed.providers().single().sources().single().sourceByteCount())
        val readFailed = report(request, SymbolInput.SystemMap(ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = 20L
                override fun readFully(offset: Long, length: Int): ByteChunk =
                    throw IOException("test")
                override fun close() {}
            }
        }))
        assertEquals(SourceState.READ_FAILED,
            readFailed.providers().single().sources().single().state())
        assertEquals(UInt64.fromBits(20),
            readFailed.providers().single().sources().single().sourceByteCount())
        val cleanup = SymbolExtractionCoordinator.extract(request,
            SymbolInput.SystemMap(ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = 17L
                    override fun readFully(offset: Long, length: Int) =
                        ByteChunk.copyOf(ByteBuffer.wrap("1000 T init_task\n".toByteArray())
                            .asReadOnlyBuffer())
                    override fun close(): Unit = throw IOException("test")
                }
            }), TestFixtures.limits()) { TestFixtures.producer }
        assertEquals(FailureStage.CLEANUP, (cleanup as ExtractionOutcome.Failed).stage())
        val opens = java.util.concurrent.atomic.AtomicInteger()
        val source = ArtifactSource {
            opens.incrementAndGet()
            throw IllegalStateException("unexpected open")
        }
        val cancelled = try {
            Thread.currentThread().interrupt()
            SymbolExtractionCoordinator.extract(request, SymbolInput.SystemMap(source),
                TestFixtures.limits()) { TestFixtures.producer }
        } finally { Thread.interrupted() }
        assertTrue(cancelled is ExtractionOutcome.Cancelled)
        assertEquals(0, opens.get())
    }

    @Test fun realGkiSymtabMatchesNm() {
        val text = System.getenv("KSE_TEST_ELF_VMLINUX")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val result = report(request("_text", "init_task", "init_cred"),
            SymbolInput.Vmlinux(fileSource(Path.of(text!!))), real = true)
        assertEquals(SourceState.READY, result.providers().single().sources().single().state())
        assertEquals(0xffffffc080000000uL.toLong(), value(result, "_text"))
        assertEquals(0xffffffc08202cac0uL.toLong(), value(result, "init_task"))
        assertEquals(0xffffffc08203ed30uL.toLong(), value(result, "init_cred"))
    }

    @Test fun realProcKallsymsSnapshotStreamsRawInitTask() {
        val path = System.getenv("KSE_TEST_PROC_KALLSYMS")
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)))
        val snapshot = Path.of(path!!)
        val expected = Files.lines(snapshot).use { lines ->
            lines.filter { it.endsWith(" init_task") }.findFirst().orElseThrow()
        }.substringBefore(' ').toULong(16).toLong()
        val matches = ArrayList<SymbolRecord>()
        val endings = ArrayList<KernelRecord.SourceEnd>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.ProcKallsyms(fileSource(snapshot)),
            SymbolSelection.ExactName("init_task", SymbolFilter.any())) { record ->
            if (record is KernelRecord.SymbolMatch) matches += record.record()
            if (record is KernelRecord.SourceEnd) endings += record
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(expected, matches.single().address().toBits())
        assertEquals(AddressSpace.RUNTIME_VIRTUAL, matches.single().addressSpace())
        assertEquals(if (expected == 0L) SourceState.REDACTED else SourceState.READY,
            endings.single().state())
    }

    @Test fun realGkiSymtabScanPreservesNmTypeAndRouteName() {
        val text = System.getenv("KSE_TEST_ELF_VMLINUX")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val input = SymbolInput.Vmlinux(fileSource(Path.of(text!!)))
        fun scan(selection: SymbolSelection): List<SymbolRecord> {
            val events = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(input, selection) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
            assertEquals(SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            return events.filterIsInstance<KernelRecord.SymbolMatch>().map { it.record() }
        }
        val task = scan(SymbolSelection.ExactName("init_task", SymbolFilter.any())).single()
        assertEquals(0xffffffc08202cac0uL.toLong(), task.address().toBits())
        assertEquals(SymbolCategory.DATA, task.category())
        assertEquals(1, task.elfType().get())
        assertTrue(task.rawType().isEmpty)
        var routes = emptyList<SymbolRecord>()
        measureSymbolScan("gki_elf") {
            routes = scan(SymbolSelection.AllFragments(
                listOf("tcp", "zerocopy", "receive"), SymbolFilter.any()))
        }
        assertTrue(routes.any { it.name() == "tcp_zerocopy_receive" &&
            it.category() == SymbolCategory.FUNCTION &&
            it.address().toBits() == 0xffffffc080e61eb4uL.toLong() })
    }

    @Test fun realA301soBootRecoversEmbeddedTable() {
        val text = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val result = report(request("_text", "init_task", "init_cred"),
            SymbolInput.AndroidBoot(fileSource(Path.of(text!!))), real = true)
        assertEquals(SourceState.READY, result.providers().single().sources().single().state())
        assertTrue(value(result, "_text") != 0L)
        assertTrue(value(result, "init_task") != 0L)
        assertTrue(value(result, "init_cred") != 0L)
        val relative = report(request("init_task", "init_cred",
            space = AddressSpace.TEXT_RELATIVE),
            SymbolInput.AndroidBoot(fileSource(Path.of(text))), real = true)
        assertEquals(46_412_800L, value(relative, "init_task"))
        assertEquals(46_126_472L, value(relative, "init_cred"))
    }

    @Test fun real510BootMatchesAttachedKallsymsSnapshot() {
        val boot = System.getenv("KSE_TEST_510_BOOT_IMAGE")
        val symbols = System.getenv("KSE_TEST_510_KALLSYMS")
        assumeTrue(boot != null && symbols != null && Files.isRegularFile(Path.of(boot)) &&
            Files.isRegularFile(Path.of(symbols)))
        val names = arrayOf("_text", "init_task", "init_cred")
        val fromBoot = report(request(*names),
            SymbolInput.AndroidBoot(fileSource(Path.of(boot!!))), real = true)
        val fromText = report(request(*names, space = AddressSpace.RUNTIME_VIRTUAL),
            SymbolInput.KallsymsText(fileSource(Path.of(symbols!!)),
                AddressSpace.RUNTIME_VIRTUAL), real = true)
        for (name in names) assertEquals(value(fromText, name) - value(fromText, "_text"),
            value(fromBoot, name) - value(fromBoot, "_text"), name)
        assertEquals(0x278bf80L, value(fromBoot, "init_task") - value(fromBoot, "_text"))
        assertEquals(0x27a0bf8L, value(fromBoot, "init_cred") - value(fromBoot, "_text"))
        fun record(input: SymbolInput): SymbolRecord {
            val events = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(input,
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            return events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        }
        val bootRecord = record(SymbolInput.AndroidBoot(fileSource(Path.of(boot))))
        val textRecord = record(SymbolInput.KallsymsText(fileSource(Path.of(symbols)),
            AddressSpace.RUNTIME_VIRTUAL))
        assertEquals(textRecord.address().toBits() - value(fromText, "_text"),
            bootRecord.address().toBits() - value(fromBoot, "_text"))
        assertEquals(textRecord.category(), bootRecord.category())
        assertEquals(textRecord.rawType(), bootRecord.rawType())
    }

    @Test fun realMondrianBootMatchesLiveKallsymsSnapshot() {
        val boot = System.getenv("KSE_TEST_MONDRIAN_BOOT_IMAGE")
        val symbols = System.getenv("KSE_TEST_MONDRIAN_KALLSYMS")
        assumeTrue(boot != null && symbols != null && Files.isRegularFile(Path.of(boot)) &&
            Files.isRegularFile(Path.of(symbols)))
        val names = arrayOf("_text", "init_task", "init_cred")
        val static = report(request(*names),
            SymbolInput.AndroidBoot(fileSource(Path.of(boot!!))), real = true)
        val runtime = report(request(*names, space = AddressSpace.RUNTIME_VIRTUAL),
            SymbolInput.ProcKallsyms(fileSource(Path.of(symbols!!))), real = true)
        for (name in names) assertEquals(value(runtime, name) - value(runtime, "_text"),
            value(static, name) - value(static, "_text"), name)
        assertEquals(SourceState.READY, static.providers().single().sources().single().state())
        assertEquals(SourceState.READY, runtime.providers().single().sources().single().state())
    }

    @Test fun realA301soBootStreamsSelectedRawRecord() {
        val path = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)))
        val events = ArrayList<KernelRecord>()
        var outcome: ExtractionOutcome<AnalysisSummary>? = null
        measureSymbolScan("a301so_boot") {
            outcome = KernelExtractors.scanSymbols(
                SymbolInput.AndroidBoot(fileSource(Path.of(path!!))),
                SymbolSelection.ExactName("init_cred", SymbolFilter.any())) { events += it }
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
        val matches = events.filterIsInstance<KernelRecord.SymbolMatch>()
        assertEquals(1, matches.size)
        assertEquals("init_cred", matches.single().record().name())
        assertEquals(SourceState.READY,
            events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    @Test fun realSdkImagesClassifyEmbeddedSymbols() {
        val paths = listOf(
            Triple(System.getenv("KSE_TEST_RAW_ARM64_IMAGE"), 45_686_016L, 45_401_304L),
            Triple(System.getenv("KSE_TEST_GZIP_IMAGE"), 45_686_016L, 45_401_304L),
            Triple(System.getenv("KSE_TEST_GZIP_66_IMAGE"), 34_261_696L, 34_336_048L))
        assumeTrue(paths.all { it.first != null && Files.isRegularFile(Path.of(it.first)) })
        for ((path, task, cred) in paths) {
            val result = report(request("init_task", "init_cred",
                space = AddressSpace.TEXT_RELATIVE),
                SymbolInput.Arm64Image(fileSource(Path.of(path!!))), real = true)
            assertEquals(SourceState.READY,
                result.providers().single().sources().single().state())
            assertEquals(task, value(result, "init_task"))
            assertEquals(cred, value(result, "init_cred"))
            val events = ArrayList<KernelRecord>()
            var scanned: ExtractionOutcome<AnalysisSummary>? = null
            measureSymbolScan("sdk_${if (path.endsWith("raw")) "raw" else "gzip"}_$task") {
                scanned = KernelExtractors.scanSymbols(
                    SymbolInput.Arm64Image(fileSource(Path.of(path))),
                    SymbolSelection.ExactName("init_task", SymbolFilter.any())) { events += it }
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, scanned)
            val record = events.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
            assertEquals("init_task", record.name())
            assertEquals(SymbolCategory.DATA, record.category())
            assertEquals(SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    @Test fun sdkRawAndReencodedLegacyLz4ScanSameSymbolRecord() {
        val raw = System.getenv("KSE_TEST_RAW_ARM64_IMAGE")
        val lz4 = System.getenv("KSE_TEST_LZ4_LEGACY_IMAGE")
        assumeTrue(raw != null && lz4 != null && Files.isRegularFile(Path.of(raw)) &&
            Files.isRegularFile(Path.of(lz4)))
        fun scan(path: String): Pair<SymbolRecord, KernelRecord.SourceEnd> {
            var found: SymbolRecord? = null
            var terminal: KernelRecord.SourceEnd? = null
            var outcome: ExtractionOutcome<AnalysisSummary>? = null
            measureSymbolScan(if (path == lz4) "sdk_reencoded_legacy_lz4" else "sdk_raw") {
                outcome = KernelExtractors.scanSymbols(
                    SymbolInput.Arm64Image(fileSource(Path.of(path))),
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
    }

    @Test fun realAvdProcSnapshotReportsRedactedAddresses() {
        val text = System.getenv("KSE_TEST_PROC_KALLSYMS")
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)))
        val result = report(request("init_task", "_text",
            space = AddressSpace.RUNTIME_VIRTUAL),
            SymbolInput.ProcKallsyms(fileSource(Path.of(text!!))), real = true)
        val source = result.providers().single().sources().single()
        assertEquals(SourceKind.PROC_KALLSYMS, source.sourceKind())
        assertEquals(SourceState.REDACTED, source.state())
        assertTrue(result.facts().values.all { it.resolution() is FactResolution.Missing })
    }

    @Test fun oldAndNewEmbeddedLayoutsAndAddressModes() {
        for ((newLayout, mode, order) in listOf(
            Triple(false, "absolute", ByteOrder.LITTLE_ENDIAN),
            Triple(false, "relative", ByteOrder.LITTLE_ENDIAN),
            Triple(true, "absolute", ByteOrder.LITTLE_ENDIAN),
            Triple(true, "relative", ByteOrder.LITTLE_ENDIAN),
            Triple(true, "percpu", ByteOrder.LITTLE_ENDIAN),
            Triple(true, "relative", ByteOrder.BIG_ENDIAN))) {
            val result = report(request("_text", "init_task", "percpu"),
                SymbolInput.Arm64Image(TestFixtures.source(embedded(newLayout, mode, order))))
            assertEquals(SourceState.READY, result.providers().single().sources().single().state(),
                "$newLayout $mode")
            assertEquals(0x1000L, value(result, "_text"))
            assertEquals(0x1800L, value(result, "init_task"))
            if (mode == "percpu") assertTrue(
                result.facts()["percpu"]!!.resolution() is FactResolution.Missing)
            else assertEquals(0x2000L, value(result, "percpu"))
        }
    }

    @Test fun compressedImageScanUsesAndDeletesPrivateScratch() {
        val encoded = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { it.write(embedded(true, "relative")) }
        }.toByteArray()
        fun scratchCount(): Long = Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use {
            stream -> stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
        }
        val before = scratchCount()
        SourceReader.use(TestFixtures.source(encoded), OperationCheckpoint()) { source ->
            SymbolImageAccess.use(source, SourceKind.ARM64_IMAGE, OperationCheckpoint()) { prepared ->
                assertInstanceOf(PreparedSymbolAccess.Ready::class.java, prepared)
            }
        }
        val events = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.Arm64Image(TestFixtures.source(encoded)),
            SymbolSelection.ExactName("init_task", SymbolFilter.any())) { events += it }
        if (outcome is ExtractionOutcome.Failed)
            fail<Unit>("${outcome.stage()}: ${outcome.failure().detailCode().value()}")
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, outcome.toString())
        assertEquals(SourceState.READY,
            events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(0x1800L,
            events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().address().toBits())
        assertEquals(before, scratchCount())
    }

    @Test fun legacyLz4ImageScanUsesAndDeletesPrivateScratch() {
        val raw = embedded(true, "relative")
        val block = java.io.ByteArrayOutputStream().also { output ->
            output.write(0xf0)
            var extension = raw.size - 15
            while (extension >= 255) { output.write(255); extension -= 255 }
            output.write(extension)
            output.write(raw)
        }.toByteArray()
        val encoded = ByteBuffer.allocate(4 + 4 + block.size + 4)
            .order(ByteOrder.LITTLE_ENDIAN).putInt(0x184c2102).putInt(block.size)
            .put(block).putInt(0).array()
        fun scratchCount(): Long = Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use {
            stream -> stream.filter { it.fileName.toString().startsWith("kse-image-") }.count()
        }
        val before = scratchCount()
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.Arm64Image(TestFixtures.source(encoded)),
            SymbolSelection.ExactName("init_task", SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(0x1800L,
            records.filterIsInstance<KernelRecord.SymbolMatch>().single().record().address().toBits())
        assertEquals(before, scratchCount())
    }

    @Test fun scanSymbolsAcceptsLargeRawBootGzipAndLegacyLz4Images() {
        val image = embedded(true, "relative")
        val imageSize = 128 * 1024 * 1024 + 1024 * 1024
        fun virtualImage(boot: Boolean, version: Int = 3): ArtifactSource = ArtifactSource {
            val header = ByteArray(4096)
            if (boot) {
                "ANDROID!".toByteArray().copyInto(header)
                ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(8, imageSize).putInt(20, 1580).putInt(40, version)
            }
            val base = if (boot) 4096L else 0L
            object : ArtifactSource.ReadLease {
                override fun size() = base + imageSize
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val result = ByteArray(length)
                    if (boot && offset < base) header.copyInto(result, 0, offset.toInt(),
                        minOf(header.size, (offset + length).toInt()))
                    val at = offset - base
                    if (at < image.size && at + length > 0) {
                        val start = maxOf(0L, at).toInt()
                        val end = minOf(image.size.toLong(), at + length).toInt()
                        image.copyInto(result, (start - at).toInt(), start, end)
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        val gzip = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { zip ->
                zip.write(image)
                val zero = ByteArray(65_536)
                repeat((imageSize - image.size) / zero.size) { zip.write(zero) }
            }
        }.toByteArray()
        fun legacyLz4(): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            fun word(value: Int) { repeat(4) { output.write(value ushr (8 * it) and 255) } }
            word(0x184c2102)
            repeat(17) { blockIndex ->
                val blockSize = if (blockIndex == 16) 1024 * 1024 else 8 * 1024 * 1024
                val literals = if (blockIndex == 0) image else ByteArray(0)
                val block = java.io.ByteArrayOutputStream()
                block.write((minOf(literals.size, 15) shl 4) or 15)
                if (literals.size >= 15) {
                    var remaining = literals.size - 15
                    while (remaining >= 255) { block.write(255); remaining -= 255 }
                    block.write(remaining)
                }
                block.write(literals)
                block.write(0)
                block.write(0)
                var remaining = blockSize - literals.size - 19
                while (remaining >= 255) { block.write(255); remaining -= 255 }
                block.write(remaining)
                val encoded = block.toByteArray()
                word(encoded.size)
                output.write(encoded)
            }
            word(0)
            return output.toByteArray()
        }
        measureSymbolScan("large_symbol_images") {
        val cases = listOf(
            "raw" to SymbolInput.Arm64Image(virtualImage(false)),
            "boot_v3" to SymbolInput.AndroidBoot(virtualImage(true)),
            "boot_v4" to SymbolInput.AndroidBoot(virtualImage(true, 4)),
            "gzip" to SymbolInput.Arm64Image(TestFixtures.source(gzip)),
            "lz4" to SymbolInput.Arm64Image(TestFixtures.source(legacyLz4())))
        for ((label, input) in cases) {
            val events = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(input,
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome, label)
            val end = events.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, end.state(), label)
            assertEquals(when (label) {
                "raw" -> emptyList()
                "boot_v3", "boot_v4" -> listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE)
                "gzip" -> listOf(ArtifactConversionOperation.GZIP_DECOMPRESS)
                else -> listOf(ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS)
            }, end.conversionSteps().map { it.operation() }, label)
            assertEquals(0x1800L,
                events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().address().toBits(),
                label)
            assertEquals(listOf(KernelRecord.ProviderBegin::class.java,
                KernelRecord.SourceBegin::class.java, KernelRecord.SymbolMatch::class.java,
                KernelRecord.SourceEnd::class.java, KernelRecord.ProviderEnd::class.java),
                events.map { it.javaClass }, label)
        }
        val largeGzip = SymbolInput.Arm64Image(TestFixtures.source(gzip))
        for (selection in listOf<SymbolSelection>(
            SymbolSelection.AllFragments(listOf("init", "task"), SymbolFilter.any()),
            SymbolSelection.Neighbor(UInt64.fromBits(0x900), AddressSpace.TEXT_RELATIVE,
                SymbolNeighborDirection.BEFORE, SymbolFilter.any()))) {
            val events = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scanSymbols(largeGzip, selection) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.READY,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals("init_task",
                events.filterIsInstance<KernelRecord.SymbolMatch>().single().record().name())
        }
        }
    }

    @Test fun scanSymbolsReportsIntImageBoundaryAsLimit() {
        val image = embedded(true, "relative")
        fun source(boot: Boolean, payloadSize: Long = Int.MAX_VALUE.toLong() + 1): ArtifactSource = ArtifactSource {
            val header = ByteArray(4096)
            if (boot) {
                "ANDROID!".toByteArray().copyInto(header)
                ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(8, payloadSize.toInt()).putInt(20, 1580).putInt(40, 3)
            }
            object : ArtifactSource.ReadLease {
                override fun size() = payloadSize + if (boot) 4096 else 0
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val result = ByteArray(length)
                    val base = if (boot) 4096L else 0L
                    if (boot && offset < base)
                        header.copyInto(result, 0, offset.toInt(), (offset + length).toInt())
                    if (offset >= base && offset < base + image.size)
                        image.copyInto(result, 0, (offset - base).toInt(),
                            (offset - base + length).toInt())
                    return ByteChunk.copyOf(ByteBuffer.wrap(result).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        for (boot in listOf(false, true)) {
            SourceReader.use(source(boot, Int.MAX_VALUE.toLong()), OperationCheckpoint()) { reader ->
                SymbolImageAccess.useStreaming(reader, if (boot) SourceKind.ANDROID_BOOT else
                    SourceKind.ARM64_IMAGE, OperationCheckpoint()) { prepared ->
                    assertEquals(Int.MAX_VALUE,
                        assertInstanceOf(PreparedSymbolAccess.Ready::class.java, prepared).size)
                }
            }
            val events = ArrayList<KernelRecord>()
            val input = if (boot) SymbolInput.AndroidBoot(source(true))
                else SymbolInput.Arm64Image(source(false))
            val outcome = KernelExtractors.scanSymbols(input,
                SymbolSelection.ExactName("init_task", SymbolFilter.any())) { events += it }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.LIMIT_EXCEEDED,
                events.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(ProviderTerminalState.FAILED,
                events.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        }
    }

    @Test fun symbolScratchFailuresHaveResourceOrCleanupStages() {
        val encoded = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { it.write(embedded(true, "relative")) }
        }.toByteArray()
        val cases = listOf(
            "create" to object : ScratchImageFaults {
                override fun beforeCreate(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "append" to object : ScratchImageFaults {
                override fun beforeAppend(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "read" to object : ScratchImageFaults {
                override fun beforeRead(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "delete" to object : ScratchImageFaults {
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            })
        for ((label, faults) in cases) {
            val closes = java.util.concurrent.atomic.AtomicInteger()
            val underlying = TestFixtures.source(encoded)
            val source = ArtifactSource {
                val lease = underlying.openRead()
                object : ArtifactSource.ReadLease {
                    override fun size() = lease.size()
                    override fun readFully(offset: Long, length: Int) = lease.readFully(offset, length)
                    override fun close() { closes.incrementAndGet(); lease.close() }
                }
            }
            val events = ArrayList<KernelRecord>()
            val outcome = SymbolScanCoordinator.scan(SymbolInput.Arm64Image(source),
                SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                KernelRecordSink(events::add), faults)
            assertEquals(if (label == "delete") FailureStage.CLEANUP else FailureStage.RESOURCE,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome).stage(), label)
            assertEquals(1, closes.get(), label)
            assertTrue(events.none { it is KernelRecord.SourceEnd }, label)
        }
    }

    @Test fun symbolScratchCleanupOverridesSinkAndInterrupt() {
        val encoded = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { it.write(embedded(true, "relative")) }
        }.toByteArray()
        val deletionFault = object : ScratchImageFaults {
            override fun beforeDelete(): Unit = throw IOException("delete injected")
        }
        val sink = SymbolScanCoordinator.scan(SymbolInput.Arm64Image(TestFixtures.source(encoded)),
            SymbolSelection.ExactName("init_task", SymbolFilter.any()),
            KernelRecordSink { event ->
                if (event is KernelRecord.SymbolMatch) throw IOException("sink injected")
            }, deletionFault)
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, sink).stage())

        val interruptFault = object : ScratchImageFaults {
            override fun beforeRead() { Thread.currentThread().interrupt() }
            override fun beforeDelete(): Unit = throw IOException("delete injected")
        }
        try {
            val interrupted = SymbolScanCoordinator.scan(
                SymbolInput.Arm64Image(TestFixtures.source(encoded)),
                SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                KernelRecordSink { }, interruptFault)
            assertEquals(FailureStage.CLEANUP,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, interrupted).stage())
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun symbolSourceReadAndCloseFailuresPreserveTerminalPriority() {
        val encoded = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { it.write(embedded(true, "relative")) }
        }.toByteArray()
        fun source(failRead: Boolean, failClose: Boolean,
            closes: java.util.concurrent.atomic.AtomicInteger): ArtifactSource = ArtifactSource {
            val lease = TestFixtures.source(encoded).openRead()
            var reads = 0
            object : ArtifactSource.ReadLease {
                override fun size() = lease.size()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (failRead && ++reads == 2) throw IOException("read injected")
                    return lease.readFully(offset, length)
                }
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
        val read = SymbolScanCoordinator.scan(
            SymbolInput.Arm64Image(source(true, false, readCloses)), selection,
            KernelRecordSink(readEvents::add))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, read)
        assertEquals(SourceState.READ_FAILED,
            readEvents.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(1, readCloses.get())

        val cleanupFault = object : ScratchImageFaults {
            override fun beforeDelete(): Unit = throw IOException("delete injected")
        }
        val doubleCloses = java.util.concurrent.atomic.AtomicInteger()
        val double = SymbolScanCoordinator.scan(
            SymbolInput.Arm64Image(source(true, false, doubleCloses)), selection,
            KernelRecordSink { }, cleanupFault)
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, double).stage())
        assertEquals(1, doubleCloses.get())

        val closeCloses = java.util.concurrent.atomic.AtomicInteger()
        val close = SymbolScanCoordinator.scan(
            SymbolInput.Arm64Image(source(false, true, closeCloses)), selection,
            KernelRecordSink { })
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, close).stage())
        assertEquals(1, closeCloses.get())
    }

    @Test fun embeddedStructuralBoundariesRejectCorruptionAndMultipleTables() {
        fun state(bytes: ByteArray) = report(request("init_task"),
            SymbolInput.Arm64Image(TestFixtures.source(bytes)))
            .providers().single().sources().single().state()
        val base = embedded(true, "relative")
        val empty = ByteArray(2048).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0x1000)
            "ARMd".toByteArray().copyInto(it, 56)
        }
        assertEquals(SourceState.SYMBOL_ABSENT, state(empty))
        val tokenAt = base.indices.first { at -> at + 19 < base.size &&
            (0..9).all { digit -> base[at + digit * 2] == ('0'.code + digit).toByte() &&
                base[at + digit * 2 + 1] == 0.toByte() } }
        val indexAt = tokenAt - '0'.code * 2 + 512
        val brokenIndex = base.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(indexAt, 1)
        }
        assertEquals(SourceState.SYMBOL_ABSENT, state(brokenIndex))
        val brokenNames = base.copyOf().also { it[72] = 0 }
        assertEquals(SourceState.SYMBOL_ABSENT, state(brokenNames))
        val brokenAddresses = base.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(indexAt + 512, 0x7fffffff)
        }
        assertEquals(SourceState.SOURCE_CORRUPT, state(brokenAddresses))
        val double = ByteArray(4096)
        base.copyInto(double, 0)
        base.copyInto(double, 2112, 64, 2048)
        assertEquals(SourceState.SYMBOL_AMBIGUOUS, state(double))
        val noSize = base.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 0)
        }
        assertEquals(SourceState.FORMAT_UNSUPPORTED, state(noSize))
        val truncatedGzip = byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0)
        val compressed = report(request("init_task"),
            SymbolInput.Arm64Image(TestFixtures.source(truncatedGzip)))
        assertEquals(SourceState.SOURCE_CORRUPT,
            compressed.providers().single().sources().single().state())
    }

    @Test fun elfSymtabSupportsBothEndiannessesAndRejectsBrokenSectionContracts() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val report = report(request("init_task"),
                SymbolInput.Vmlinux(TestFixtures.source(elf(order))))
            assertEquals(0x1234L, value(report, "init_task"))
            assertEquals(DetectedFormat.ELF,
                report.providers().single().sources().single().detectedFormat())
        }
        for ((bytes, state) in listOf(
            elf(symtabType = 11) to SourceState.SYMBOL_ABSENT,
            elf(link = 9) to SourceState.SOURCE_CORRUPT,
            elf(entrySize = 16) to SourceState.SOURCE_CORRUPT,
            elf(flags = 0x800) to SourceState.FORMAT_UNSUPPORTED,
            elf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(350, 0xffff.toShort()) } to SourceState.SOURCE_CORRUPT
        )) {
            val result = report(request("init_task"),
                SymbolInput.Vmlinux(TestFixtures.source(bytes)))
            assertEquals(state, result.providers().single().sources().single().state())
            assertTrue(result.facts()["init_task"]!!.resolution() is FactResolution.Missing)
        }
    }

    @Test fun elfScanRetainsRealTypeAndSizeWithoutForgedTextLetter() {
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scanSymbols(
            SymbolInput.Vmlinux(TestFixtures.source(elf())),
            SymbolSelection.ExactName("init_task", SymbolFilter.any())) { records += it }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val match = records.filterIsInstance<KernelRecord.SymbolMatch>().single().record()
        assertEquals(SymbolCategory.FUNCTION, match.category())
        assertTrue(match.rawType().isEmpty)
        assertEquals(2, match.elfType().get())
        assertTrue(match.elfSectionIndex().get() > 0)
        assertEquals(0L, match.size().get().toBits())
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    @Test fun mergeRejectsSourceStatesFromTheWrongProviderFamily() {
        val spec = ProbeSpec.SymbolAddress("init_task", AddressSpace.STATIC_VIRTUAL)
        val symbolRequest = request("init_task")
        val symbolSource = SourceReport(SourceKind.SYSTEM_MAP, DetectedFormat.UNKNOWN,
            SourceState.BTF_ABSENT, UInt64.fromBits(4), StableCode("btf.no_table"),
            emptyList(), listOf(ProviderObservation.Unavailable("init_task", spec,
                StableCode("btf.no_table"))))
        assertThrows(ModelConstructionException::class.java) { SymbolReport(symbolRequest, TestFixtures.producer,
            ProviderReport(ProviderKind.SYMBOL,
                ProviderTerminalState.NOT_APPLICABLE, StableCode("symbol.unavailable"),
                TestFixtures.producer, emptyList(), listOf(symbolSource))) }

        val btfRequest = TestFixtures.memberRequest()
        val btfSpec = btfRequest.facts().single().probes().single()
        val btfSource = SourceReport(SourceKind.RAW_BTF, DetectedFormat.UNKNOWN,
            SourceState.DENIED, null, StableCode("input.denied"), emptyList(),
            listOf(ProviderObservation.Unavailable("task_struct.cred", btfSpec,
                StableCode("input.denied"))))
        assertThrows(ModelConstructionException::class.java) { BtfReport(btfRequest, TestFixtures.producer,
            ProviderReport(ProviderKind.BTF, ProviderTerminalState.NOT_APPLICABLE,
                StableCode("btf.unavailable"), TestFixtures.producer, emptyList(),
                listOf(btfSource))) }
    }
}
