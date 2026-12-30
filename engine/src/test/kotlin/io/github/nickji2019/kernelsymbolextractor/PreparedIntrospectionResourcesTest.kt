/*
 * Tests ownership and semantic classification of prepared introspection resources.
 */

package io.github.nickji2019.kernelsymbolextractor

import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionPhase
import io.github.nickji2019.kernelsymbolextractor.api.execution.ExtractionOptions
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.internal.input.DirectResourceFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolProblem
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.discoverImageSymbols
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.symbolIndex
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks prepared resource reuse, resource semantics, and locator failure reporting. */
class PreparedIntrospectionResourcesTest {
    @Test
    fun baseImageDoesNotReadSymbolPayloadAndLegacyBridgeStillRoundTrips() {
        val bytes = imageWithKallsymsAndBtf()
        val closes = AtomicInteger()
        val root = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    require(offset == 0L && length == 64) { "unexpected payload read" }
                    return ByteBuffer.wrap(bytes.copyOf(64)).asReadOnlyBuffer()
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        val input = TestSources.arm64Image(root)
        val base = EngineBridge.prepareResources(
            input, ScratchImageFaults.NONE, DirectResourceFaults.NONE, discoverImage = null)
        assertTrue(base is PreparationOutcome.Ready, base.toString())
        (base as PreparationOutcome.Ready).resources().use { owner ->
            val image = owner.resources().single() as Arm64Image
            assertNull(PreparedResourcesAccess.embeddedKallsymsIndex(image))
            val legacy = Any()
            PreparedResourcesAccess.setEmbeddedKallsymsIndex(image, legacy)
            assertSame(legacy, PreparedResourcesAccess.embeddedKallsymsIndex(image))
            assertThrows(IllegalStateException::class.java) {
                PreparedResourcesAccess.setEmbeddedKallsymsIndex(image, Any())
            }
            val invalid = EvidenceLocation.ArtifactByteRange(UInt64.fromBits(image.size()), UInt64.fromBits(1))
            val error = assertThrows(ModelConstructionException::class.java) {
                PreparedResourcesAccess.addEmbeddedKallsymsTable(
                    owner, image, 1, EmbeddedKallsymsTable.Encoding.OLD_ABSOLUTE, listOf(invalid), null)
            }
            assertEquals("parserMetadata", error.fieldName())
            val metadata = Any()
            val table = PreparedResourcesAccess.addEmbeddedKallsymsTable(
                owner, image, 1, EmbeddedKallsymsTable.Encoding.OLD_ABSOLUTE, emptyList(), metadata)
            assertSame(metadata, PreparedResourcesAccess.embeddedKallsymsMetadata(table))
        }
        assertEquals(1, closes.get())
        assertInstanceOf(PreparationOutcome.Failed::class.java, KernelResources.prepare(input))
        assertEquals(2, closes.get())
    }

    @Test
    fun emptyDiscoveryIsReusedWithoutScanningAgain() {
        val input = KernelSource.arm64Image(ByteBuffer.wrap(TestFixtures.image(null)))
        val ready = KernelResources.prepare(input) as PreparationOutcome.Ready
        ready.resources().use { owner ->
            val image = owner.resources().single() as Arm64Image
            val index = checkNotNull(image.symbolIndex())
            assertTrue(index.locations.isEmpty())
            val unreadable = object : BoundedReader {
                override val size = image.size()
                override fun readFully(offset: Long, length: Int): ByteBuffer = error("rescan")
            }
            val embedded = EmbeddedImage(unreadable, image.size(), image.declaredImageSize().toBits(),
                image.endianness(), image.origin().format(), image.origin().steps())
            val result = EmbeddedKallsymsParser.walkPrepared(
                image, embedded, SourceKind.ARM64_IMAGE, OperationCheckpoint(), { error("entry") })
            assertEquals(index.data.state, result.state)
            assertEquals(index.data.reason, result.reason)
        }
    }

    @Test
    fun compressedBootSharesOneScratchAcrossMixedReadsAndSkipsUnselectedRoot() {
        val compressed = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(compressed).use { it.write(imageWithKallsymsAndBtf()) }
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val root = TestSources.androidBoot(source(TestFixtures.boot(compressed.toByteArray()), opens, closes))
        val size = FactQuery.typeSize("int", ProviderKind.BTF)
        val symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val unused = FactQuery.symbol("init_task", AddressSpace.RUNTIME_VIRTUAL, ProviderKind.SYMBOL)
        assertTrue(KernelExtractors.extract(root, unused).sources().isEmpty())
        assertEquals(0, opens.get())

        fun checkMixed(report: CombinedFactReport) {
            assertTrue(report.result(size).usable())
            assertEquals(4L, report.result(size).candidates().single().value().value().toBits())
            assertTrue(report.result(symbol).usable())
            assertEquals(0x1800L, report.result(symbol).candidates().single().value().value().toBits())
            assertEquals(1, report.result(symbol).candidates().single().evidence().size)
        }
        checkMixed(KernelExtractors.extract(root, size, symbol))
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())

        val events = mutableListOf<String>()
        val faults = object : ScratchImageFaults {
            override fun beforeCreate() { events += "create" }
            override fun beforeDelete() { events += "delete-rootCloses=" + closes.get() }
        }
        val prepared = EngineBridge.prepareResources(root, faults, DirectResourceFaults.NONE) { owner, image, checkpoint ->
            events += "discovery"
            discoverImageSymbols(owner, image, checkpoint)
        } as PreparationOutcome.Ready
        prepared.resources().use { owner ->
            val request = AnalysisRequest.of(size, symbol)
            repeat(2) {
                checkMixed(completed(KernelExtractors.analyzer().analyzePrepared(request, owner.resources())))
                assertEquals(listOf("create", "discovery"), events)
                assertEquals(1, closes.get())
            }
        }
        assertEquals(listOf("create", "discovery", "delete-rootCloses=1"), events)
        assertEquals(2, opens.get())
        assertEquals(2, closes.get())
    }

    @Test
    fun compressedImageTransfersOnceAndUnwindsScratchBeforeRootOnCancellation() {
        val compressed = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(compressed).use { it.write(imageWithKallsymsAndBtf()) }
        val boot = TestFixtures.boot(compressed.toByteArray())
        for (cancel in listOf(false, true)) {
            val opens = AtomicInteger()
            val closes = AtomicInteger()
            val events = mutableListOf<String>()
            val faults = object : ScratchImageFaults {
                override fun beforeCreate() { events += "create" }
                override fun beforeDelete() { events += "delete-rootCloses=" + closes.get() }
            }
            val input = TestSources.androidBoot(source(boot, opens, closes))
            val outcome = EngineBridge.prepareResources(input, faults, DirectResourceFaults.NONE,
                if (!cancel) null else { _, image, checkpoint ->
                    assertNull(PreparedResourcesAccess.embeddedKallsymsIndex(image))
                    events += "discovery"
                    Thread.currentThread().interrupt()
                    try { checkpoint.check() } finally { Thread.interrupted() }
                })
            if (cancel) {
                assertInstanceOf(PreparationOutcome.Cancelled::class.java, outcome)
                assertEquals(listOf("create", "discovery", "delete-rootCloses=0"), events)
            } else {
                (outcome as PreparationOutcome.Ready).resources().use { owner ->
                    val image = owner.resources().single() as Arm64Image
                    assertNull(PreparedResourcesAccess.embeddedKallsymsIndex(image))
                    assertEquals(3, image.readFully(64, 4).order(ByteOrder.LITTLE_ENDIAN).int)
                    assertEquals(0, closes.get())
                }
                assertEquals(listOf("create", "delete-rootCloses=0"), events)
            }
            assertEquals(1, opens.get())
            assertEquals(1, closes.get())
        }
    }

    /**
     * Verifies a prepared kallsyms child reuses its image occurrence and is excluded as BTF input.
     */
    @Test
    fun preparedKallsymsChildReusesItsImageOccurrenceAndDoesNotBecomeBtfInput() {
        val bytes = imageWithKallsymsAndBtf()
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val prepared =
            KernelResources.prepare(TestSources.arm64Image(source(bytes, opens, closes)))
        assertTrue(prepared is PreparationOutcome.Ready, prepared.toString())
        val owner = (prepared as PreparationOutcome.Ready).resources()
        val image = owner.resources().filterIsInstance<Arm64Image>().single()
        val table = owner.resources().filterIsInstance<EmbeddedKallsymsTable>().single()
        assertSame(image, table.image())
        assertEquals(3, table.symbolCount())
        assertTrue(table.regions().size > 1)
        val btf = FactQuery.typeSize("int", ProviderKind.BTF)
        assertFalse(KernelExtractors.btf().supports(btf, table))
        val symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        var retained: CombinedFactReport? = null
        try {
            val btfReport =
                completed(
                    KernelExtractors.analyzer()
                        .analyzePrepared(AnalysisRequest.of(btf), owner.resources()))
            assertTrue(btfReport.result(btf).usable(), btfReport.result(btf).toString())
            assertEquals(4, btfReport.result(btf).candidates().single().value().value().toBits())
            assertEquals(1, btfReport.attempts().size)
            for (selection in listOf(listOf(image, table), listOf(image), listOf(table))) {
                val report =
                    completed(
                        KernelExtractors.analyzer()
                            .analyzePrepared(AnalysisRequest.of(symbol), selection))
                val result = report.result(symbol)
                assertTrue(result.usable(), result.toString())
                assertEquals(0x1800, result.candidates().single().value().value().toBits())
                assertEquals(1, result.candidates().single().evidence().size)
                assertEquals(1, result.attempts().size)
                retained = report
            }
            assertEquals(1, opens.get())
            assertEquals(0, closes.get(), "analyzePrepared only borrows the caller's owner")
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
        assertEquals(
            0x1800, retained!!.result(symbol).candidates().single().value().value().toBits())
    }

    @Test
    fun selectedPreparationLeavesDiscoveryToTheExecutingProvider() {
        val input = TestSources.arm64Image(source(imageWithKallsymsAndBtf(), AtomicInteger(), AtomicInteger()))
        val request = AnalysisRequest.of(FactQuery.symbol("jOit_task", AddressSpace.TEXT_RELATIVE))
        val plan = PreparedSelection.plan(listOf(input), request, CodeRuleSet(emptyList()))
        val selected = EngineBridge.prepareSelected(plan, 0, input) as PreparationOutcome.Ready
        selected.resources().use { owner ->
            val image = owner.resources().filterIsInstance<Arm64Image>().single()
            assertNull(image.symbolIndex())
            assertEquals(listOf(image), owner.resources())
            val owned = completed(PreparedAnalysisAccess.analyze(
                plan, CodeRuleSet(emptyList()), owner.resources(), emptyMap(), emptyMap()))
            assertTrue(owned.result(request.queries().single()).candidates().isEmpty())
            assertNull(image.symbolIndex())
            assertEquals(listOf(image), owner.resources())
            val missing = completed(KernelExtractors.analyzer().analyzePrepared(request, owner.resources()))
            assertTrue(missing.result(request.queries().single()).candidates().isEmpty())
            // A different request must walk the original table, not treat the subset as exhaustive.
            val hit = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
            val report = completed(KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(hit), owner.resources()))
            assertEquals(0x1800L, report.result(hit).candidates().single().value().value().toBits())
        }
        val explicit = KernelResources.prepare(input) as PreparationOutcome.Ready
        explicit.resources().use { owner ->
            val image = owner.resources().filterIsInstance<Arm64Image>().single()
            assertNull(image.symbolIndex()!!.locations.single().exactNames)
        }
    }

    @Test
    fun selectedRowsStillRequireAddressReadsAndHonorInterruption() {
        val bytes = imageWithKallsymsAndBtf()
        val input = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
        val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val plan = PreparedSelection.plan(listOf(input), AnalysisRequest.of(query), CodeRuleSet(emptyList()))
        val selected = EngineBridge.prepareSelected(plan, 0, input) as PreparationOutcome.Ready
        selected.resources().use { owner ->
            val parent = owner.resources().single() as Arm64Image
            val index = PreparedResourcesAccess.borrow(listOf(parent)).use { borrow ->
                val checkpoint = OperationCheckpoint()
                val source = SourceReader.fromPrepared(borrow, parent, checkpoint)
                EmbeddedKallsymsParser.locate(
                    EmbeddedImage(source, parent.size(), parent.declaredImageSize().toBits(),
                        parent.endianness(), parent.origin().format(), parent.origin().steps()),
                    SourceKind.ARM64_IMAGE, checkpoint, setOf("init_task"))
            }
            assertEquals(setOf("init_task"), index.locations.single().exactNames)
            assertNull(parent.symbolIndex())
            var reads = 0
            val reader = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    reads++
                    throw IOException("address unavailable")
                }
            }
            val image = EmbeddedImage(reader, reader.size, reader.size, Endianness.LITTLE,
                DetectedFormat.ARM64_IMAGE, emptyList())
            fun walk() = EmbeddedKallsymsParser.walkIndex(
                index, image, SourceKind.ARM64_IMAGE, OperationCheckpoint(),
                { error("unexpected symbol") }, null, null, setOf("init_task"))
            assertThrows(IOException::class.java) { walk() }
            assertEquals(1, reads)
            try {
                Thread.currentThread().interrupt()
                assertThrows(OperationStop::class.java) { walk() }
                assertEquals(1, reads)
            } finally {
                Thread.interrupted()
            }
        }
    }

    @Test
    fun ownedNegativeDiscoveryReadsOnlyOncePerCall() {
        val bytes = imageWithKallsymsAndBtf()
        bytes.fill(1, 64)
        var scans = 0
        val input = TestSources.arm64Image(ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (length == bytes.size) scans++
                    return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                }
                override fun close() = Unit
            }
        })
        val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val other = FactQuery.symbol("missing", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        repeat(2) {
            val report = KernelExtractors.extract(listOf(input, input), query, other)
            assertTrue(report.result(query).candidates().isEmpty())
            assertEquals(it + 1, scans)
        }
    }

    @Test
    fun ownedTablesShareOneProgressStepButKeepDistinctVotesAndNeighborQueries() {
        val bytes = imageWithKallsymsAndBtf(8192)
        imageWithKallsymsAndBtf(8192, 0x1810).copyInto(bytes, 4160, 64, 1500)
        val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val near = FactQuery.symbolNeighbor(
            UInt64.fromBits(0x1700), AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.AFTER)
        for (workers in listOf(1, 2)) {
            val roots = List(2) { TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger())) }
            val task = KernelExtractors.extractAsync(roots, ExtractionOptions(workers), query, near)
            val report = task.await()
            val result = report.result(query)
            assertEquals(FactState.CONFLICT, result.state())
            assertEquals(listOf(0x1800L, 0x1810L), result.candidates().map { it.value().value().toBits() })
            assertTrue(result.candidates().all { it.evidence().size == 2 })
            assertTrue(report.result(near).candidates().isNotEmpty())
            val progress = task.progress()
            assertEquals(listOf(1L, 1L), progress.sources().map { it.totalSteps().asLong })
            assertEquals(progress.totalUnits().asLong, progress.completedUnits())
        }
    }

    @Test
    fun ownedInterruptedLocatorDoesNotPublishAbsenceAndCleanupStillWins() {
        val bytes = imageWithKallsymsAndBtf()
        val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        for (failClose in listOf(false, true)) {
            val closes = AtomicInteger()
            val root = TestSources.arm64Image(ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = bytes.size.toLong()
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (length == 64) return ByteBuffer.wrap(bytes, 0, length).slice()
                        Thread.currentThread().interrupt()
                        throw IOException("cancelled read")
                    }
                    override fun close() {
                        closes.incrementAndGet()
                        if (failClose) throw IOException("cleanup")
                    }
                }
            })
            val task = KernelExtractors.extractAsync(root, query)
            if (failClose) {
                val error = assertThrows(KernelExtractionException::class.java) { task.await() }
                assertEquals(KernelExtractionPhase.CLEANUP, error.phase())
            } else {
                val error = assertThrows(KernelExtractionCancelledException::class.java) { task.await() }
                assertEquals(KernelExtractionPhase.ANALYSIS, error.phase())
            }
            assertEquals(1, closes.get())
        }
    }

    @Test
    fun ownedDiscoveryFailureIsHardAndRunsOnlyAfterAllRootsAreReady() {
        val bytes = imageWithKallsymsAndBtf()
        val payloads = AtomicInteger()
        val closes = AtomicInteger()
        fun root(failHeader: Boolean) = TestSources.arm64Image(ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (length != 64) {
                        payloads.incrementAndGet()
                        throw IOException("symbol payload")
                    }
                    if (failHeader) throw IOException("image header")
                    return ByteBuffer.wrap(bytes, 0, length).slice()
                }
                override fun close() { closes.incrementAndGet() }
            }
        })
        val symbol = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val first = root(false)
        val failed = assertThrows(KernelExtractionException::class.java) { KernelExtractors.extract(first, symbol) }
        assertEquals(KernelExtractionPhase.ANALYSIS, failed.phase())
        assertEquals("resource.read_failed", failed.code())
        assertEquals(failed.code(), failed.detailCode())
        assertEquals(1, payloads.get())
        assertEquals(1, closes.get())
        for (workers in listOf(1, 2)) {
            val task = KernelExtractors.extractAsync(listOf(first, root(true)), ExtractionOptions(workers), symbol)
            val header = assertThrows(KernelExtractionException::class.java) { task.await() }
            assertEquals(KernelExtractionPhase.PREPARATION, header.phase())
            assertEquals(1, payloads.get())
        }
        assertEquals(5, closes.get())
    }

    @Test
    fun compressedLengthFilterPreservesAnchorsCollisionsAndUnusedSpaces() {
        val hit = FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
        val miss = FactQuery.symbol("x".repeat(73), AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        for (space in listOf(false, true)) {
            val bytes = imageWithKallsymsAndBtf()
            // Replace the fixture's unused space to exercise the strict single-page path.
            if (!space) bytes[104 + 2 * 32] = 'x'.code.toByte()
            fun root() = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
            assertTrue(KernelExtractors.extract(root(), miss).result(miss).candidates().isEmpty())
            val report = KernelExtractors.extract(root(), hit)
            assertEquals(0x800L, report.result(hit).candidates().single().value().value().toBits())
        }
    }

    @Test
    fun compressedLengthMissStillRejectsBadTypeAndReferencedSpace() {
        for (badType in listOf(true, false)) {
            val bytes = imageWithKallsymsAndBtf()
            // The middle row is not requested. Its type and body must still be legal.
            if (badType) {
                bytes[104 + 2 * 32] = 'x'.code.toByte()
                bytes[80] = '!'.code.toByte()
            } else {
                bytes[81] = 32
            }
            val reader = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int) =
                    ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
            }
            val image = EmbeddedImage(reader, reader.size, reader.size, Endianness.LITTLE,
                DetectedFormat.ARM64_IMAGE, emptyList())
            fun locate(names: Set<String>?) = EmbeddedKallsymsParser.locate(
                image, SourceKind.ARM64_IMAGE, OperationCheckpoint(), names)
            val full = locate(null)
            val filtered = locate(setOf("_text"))
            assertTrue(full.locations.isEmpty())
            assertTrue(filtered.locations.isEmpty())
            assertEquals(full.data.state, filtered.data.state)
            assertEquals(full.data.reason, filtered.data.reason)
        }
    }

    @Test
    fun tokenIndexAtOrAcrossPageBoundaryPreservesAllEndings() {
        val size = 3 * 65536
        val indexAt = 104 + 512
        for (shift in listOf(-256, -8, 0, 8, 256)) {
            val bytes = imageWithKallsymsAndBtf(size)
            val original = bytes.copyOfRange(64, indexAt + 512 + 24)
            bytes.fill(1, 64)
            original.copyInto(bytes, 65536 + shift - indexAt + 64)
            val root = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
            val hit = FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
            val result = KernelExtractors.extract(root, hit).result(hit)
            assertEquals(0x800L, result.candidates().single().value().value().toBits(), "shift=$shift")
        }
    }

    @Test
    fun ordinaryExactMatchesKeepIndependentEvidenceAndRejectHashCollisions() {
        val hit = FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
        val miss = FactQuery.symbol("jOit_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        for (second in listOf(0x1800L, 0x1810L)) {
            val bytes = imageWithKallsymsAndBtf(8192)
            imageWithKallsymsAndBtf(8192, second).copyInto(bytes, 4160, 64, 1500)
            val root = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
            val report = KernelExtractors.extract(root, hit, miss)
            assertTrue(report.result(miss).candidates().isEmpty())
            val result = report.result(hit)
            assertTrue(result.complete())
            if (second == 0x1800L) {
                assertEquals(2, result.candidates().single().evidence().size)
                assertEquals(0x800L, result.candidates().single().value().value().toBits())
            } else {
                assertEquals(FactState.CONFLICT, result.state())
                assertEquals(listOf(0x800L, 0x810L), result.candidates().map { it.value().value().toBits() })
            }
        }
    }

    @Test
    fun exactQueriesOnOneOwnerKeepAnchorsAndRejectNameHashCollisions() {
        val bytes = imageWithKallsymsAndBtf()
        val input = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
        val hit = FactQuery.symbol("init_task", AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL)
        val collision = "jOit_task"
        assertEquals("init_task".hashCode(), collision.hashCode())
        val miss = FactQuery.symbol(collision, AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
        val ready = KernelResources.prepare(input) as PreparationOutcome.Ready
        ready.resources().use { owner ->
            val analyzer = KernelExtractors.analyzer()
            val missing = completed(analyzer.analyzePrepared(AnalysisRequest.of(miss), owner.resources()))
            assertTrue(missing.result(miss).candidates().isEmpty())
            val both = completed(analyzer.analyzePrepared(AnalysisRequest.of(hit, miss), owner.resources()))
            assertEquals(0x800L, both.result(hit).candidates().single().value().value().toBits())
            assertTrue(both.result(miss).candidates().isEmpty())
        }
    }

    /**
     * Verifies independent physical tables participate without multiplying parent and child
     * occurrences.
     */
    @Test
    fun emptyDictionaryBetweenRealTablesDoesNotHideEitherOccurrence() {
        val bytes = imageWithKallsymsAndBtf(8192)
        imageWithKallsymsAndBtf(8192, 0x1810).copyInto(bytes, 4160, 64, 1500)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        repeat(256) { buffer.putShort(3072 + it * 2, it.toShort()) }
        val input = TestSources.arm64Image(source(bytes, AtomicInteger(), AtomicInteger()))
        val ready = KernelResources.prepare(input) as PreparationOutcome.Ready
        ready.resources().use { owner ->
            assertEquals(2, owner.resources().filterIsInstance<EmbeddedKallsymsTable>().size)
            val query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
            val report = completed(KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query), owner.resources()))
            assertEquals(listOf(0x1800L, 0x1810L), report.result(query).candidates().map { it.value().value().toBits() })
            assertFalse(report.result(query).usable())
        }
    }

    @Test
    fun physicallyIndependentTablesParticipateWithoutParentChildAmplification() {
        for (secondAddress in listOf(0x1800L, 0x1810L)) {
            val bytes = imageWithKallsymsAndBtf(8192)
            val second = imageWithKallsymsAndBtf(8192, secondAddress)
            second.copyInto(bytes, 4096 + 64, 64, 1500)
            val closes = AtomicInteger()
            val prepared =
                KernelResources.prepare(
                    TestSources.arm64Image(source(bytes, AtomicInteger(), closes)))
            assertTrue(prepared is PreparationOutcome.Ready, prepared.toString())
            val owner = (prepared as PreparationOutcome.Ready).resources()
            try {
                val parent = owner.resources().filterIsInstance<Arm64Image>().single()
                val tables = owner.resources().filterIsInstance<EmbeddedKallsymsTable>()
                assertEquals(2, tables.size)
                val index = checkNotNull(parent.symbolIndex())
                assertSame(index, PreparedResourcesAccess.embeddedKallsymsIndex(parent))
                val original = index.locations.toList()
                assertThrows(UnsupportedOperationException::class.java) {
                    java.util.Collections.swap(index.locations, 0, 1)
                }
                assertThrows(UnsupportedOperationException::class.java) {
                    (index.locations as MutableList).removeAt(0)
                }
                val first = tables.first()
                assertThrows(IllegalArgumentException::class.java) {
                    PreparedResourcesAccess.addEmbeddedKallsymsTable(
                        owner, parent, first.symbolCount(), first.encoding(), first.regions(),
                        original.first().copy(ordinal = 1))
                }
                assertEquals(3, owner.resources().size)
                tables.forEachIndexed { ordinal, table ->
                    assertSame(original[ordinal], PreparedResourcesAccess.embeddedKallsymsMetadata(table))
                }
                val query =
                    FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)
                // Selecting the parent still includes its other occurrence when one child is also
                // selected.
                val report =
                    completed(
                        KernelExtractors.analyzer()
                            .analyzePrepared(
                                AnalysisRequest.of(query), listOf(parent, tables.first())))
                val result = report.result(query)
                assertTrue(result.complete(), result.toString())
                if (secondAddress == 0x1800L) {
                    assertTrue(result.usable(), result.toString())
                    assertEquals(1, result.candidates().size)
                    assertEquals(2, result.candidates().single().evidence().size)
                    assertEquals(
                        VerificationLevel.SINGLE_SOURCE,
                        result.candidates().single().evidenceLevel())
                } else {
                    assertEquals(FactState.CONFLICT, result.state())
                    assertEquals(2, result.candidates().size)
                    assertFalse(result.usable())
                }
                assertEquals(2, result.attempts().size)
                assertEquals(0, closes.get())
            } finally {
                owner.close()
            }
            assertEquals(1, closes.get())
        }
    }

    /** Verifies iomem is treated as read-only text without implicit kernel-load semantics. */
    @Test
    fun iomemIsAReadOnlyTextResourceWithoutImplicitKernelLoadSemantics() {
        val text =
            "00001000-00001fff : System RAM\n  00001200-000012ff : Kernel code\n".toByteArray()
        val closes = AtomicInteger()
        val prepared =
            KernelResources.prepare(TestSources.iomem(source(text, AtomicInteger(), closes)))
        assertTrue(prepared is PreparationOutcome.Ready)
        val owner = (prepared as PreparationOutcome.Ready).resources()
        try {
            val resource = owner.resources().single() as IomemText
            assertEquals(DetectedFormat.IOMEM_TEXT, resource.origin().format())
            val copy = ByteArray(text.size)
            resource.readFully(0, text.size).asReadOnlyBuffer().get(copy)
            assertArrayEquals(text, copy)
            assertEquals(0, closes.get())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /**
     * Verifies a locator limit retains its library failure reason instead of being attributed to
     * the source contract.
     */
    @Test
    fun locatorLimitRetainsItsLibraryReasonInsteadOfBlamingTheSourceContract() {
        val reader =
            object : BoundedReader {
                override val size = 4096L

                /** Returns a typed limit-exceeded symbol failure for locator reads. */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
            }
        val index =
            EmbeddedKallsymsParser.locate(
                EmbeddedImage(
                    reader, 4096, 4096, Endianness.LITTLE, DetectedFormat.ARM64_IMAGE, emptyList()),
                SourceKind.ARM64_IMAGE,
                OperationCheckpoint())
        assertEquals(SourceState.LIMIT_EXCEEDED, index.data.state)
        assertEquals("symbol.scan_limit", index.data.reason)
        assertNull(index.located)
    }

    /** Extracts the completed combined report from an extraction outcome for assertions. */
    private fun completed(outcome: ExtractionOutcome<CombinedFactReport>): CombinedFactReport {
        assertTrue(outcome is ExtractionOutcome.Completed, outcome.toString())
        return (outcome as ExtractionOutcome.Completed).report()
    }

    /** Creates a counted artifact source over bytes. */
    private fun source(bytes: ByteArray, opens: AtomicInteger, closes: AtomicInteger) =
        ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the source's byte length. */
                override fun size() = bytes.size.toLong()

                /** Reads the specified source range. */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())

                /** Closes the counted source and records the close. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }

    /** Builds an image fixture containing kallsyms and BTF at the requested size. */
    private fun imageWithKallsymsAndBtf(size: Int = 4096, initTask: Long = 0x1800): ByteArray {
        val bytes = ByteArray(size)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putLong(16, bytes.size.toLong())
        "ARMd".toByteArray().copyInto(bytes, 56)
        buffer.putInt(64, 3)
        var cursor = 72
        for (name in listOf("T_text", "Dinit_task", "T_end")) {
            bytes[cursor++] = name.length.toByte()
            name.toByteArray().copyInto(bytes, cursor)
            cursor += name.length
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
        longArrayOf(0x1000, initTask, 0x1000 + size.toLong()).forEachIndexed { index, address ->
            buffer.putLong(addressAt + index * 8, address)
        }
        val strings = byteArrayOf(0, 'i'.code.toByte(), 'n'.code.toByte(), 't'.code.toByte(), 0)
        buffer.position(2048)
        buffer.putShort(0xeb9f.toShort()).put(1.toByte()).put(0.toByte())
        buffer.putInt(24).putInt(0).putInt(16).putInt(16).putInt(strings.size)
        buffer.putInt(1).putInt(1 shl 24).putInt(4).putInt(32).put(strings)
        return bytes
    }
}
