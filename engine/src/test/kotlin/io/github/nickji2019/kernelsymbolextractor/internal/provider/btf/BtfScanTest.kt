/*
 * Covers prepared and raw BTF extraction and scanning, with checks for layout streaming, resource
 * ownership, failure states, and large inputs.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.*
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter
import io.github.nickji2019.kernelsymbolextractor.api.provider.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Checks BTF scanning through prepared resources, direct and generic APIs, and streamed layouts.
 */
internal class BtfScanTest {
    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    /**
     * Verifies that prepared BTF resource supports direct extract and scan with root provenance.
     */
    @Test
    fun preparedBtfResourceSupportsDirectExtractAndScanWithRootProvenance() {
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens, closes, reads)
        val prepared =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
        val owner = prepared.resources()
        try {
            val table = assertInstanceOf(BtfTable::class.java, owner.resources().single())
            val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
            val extracted =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().extract(request, table))
            val report = extracted.report() as ProviderFactReport
            assertEquals(
                4L,
                (report.result(request.queries().single()).candidates().single().value()
                        as FactValue.OffsetValue)
                    .value()
                    .toBits())

            val records = ArrayList<KernelRecord>()
            val scanned =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().scan(request, table, records::add))
            assertEquals(
                4L,
                records.filterIsInstance<KernelRecord.ScalarCandidate>().single().value().let {
                    (it as FactValue.OffsetValue).value().toBits()
                })
            assertEquals(
                SourceKind.RAW_BTF,
                records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
            val sourceEnd = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(DetectedFormat.RAW_BTF, sourceEnd.format())
            assertEquals(TestFixtures.btf().size.toLong(), sourceEnd.sourceByteCount().toBits())
            assertEquals(
                records.size.toLong(), (scanned.report() as AnalysisSummary).emittedRecordCount())
            val genericRecords = ArrayList<KernelRecord>()
            val genericScan =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.scan(
                        request, ProviderCall(KernelExtractors.btf(), table), genericRecords::add))
            assertEquals(records, genericRecords)
            assertEquals(
                records.size.toLong(),
                (genericScan.report() as AnalysisSummary).emittedRecordCount())
            assertEquals(1, opens.get())
            assertEquals(0, closes.get())
            assertTrue(reads.get() > 0)
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /** Verifies that prepared ARM64 image direct extract and scan stay within the image view. */
    @Test
    fun preparedArm64ImageDirectExtractAndScanStayWithinTheImageView() {
        val btf = TestFixtures.btf()
        val image = ByteArray(256 + btf.size)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.size.toLong())
        btf.copyInto(image, 256)
        val boot = ByteArray(4096 + image.size)
        "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(boot)
        ByteBuffer.wrap(boot)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(8, image.size)
            .putInt(20, 1580)
            .putInt(40, 4)
        image.copyInto(boot, 4096)
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val source = TestFixtures.source(boot, opens, closes)
        val prepared =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.androidBoot(source)))
        val owner = prepared.resources()
        try {
            val view = assertInstanceOf(Arm64Image::class.java, owner.resources().single())
            val query = FactQuery.memberOffset("foo", "bar", policy)
            val request = AnalysisRequest(listOf(query))
            val extracted =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().extract(request, view))
            val report = extracted.report() as ProviderFactReport
            assertEquals(
                4L,
                (report.result(query).candidates().single().value() as FactValue.OffsetValue)
                    .value()
                    .toBits())

            val records = ArrayList<KernelRecord>()
            val scanned =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().scan(request, view, records::add))
            assertEquals(
                4L,
                records.filterIsInstance<KernelRecord.ScalarCandidate>().single().value().let {
                    (it as FactValue.OffsetValue).value().toBits()
                })
            val begin = records.filterIsInstance<KernelRecord.SourceBegin>().single()
            assertEquals(SourceKind.ANDROID_BOOT, begin.kind())
            val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(DetectedFormat.ANDROID_BOOT, end.format())
            assertEquals(boot.size.toLong(), end.sourceByteCount().toBits())
            assertTrue(
                end.conversionSteps().any {
                    it.operation() == ArtifactConversionOperation.BOOT_KERNEL_SLICE
                })
            assertEquals(
                records.size.toLong(), (scanned.report() as AnalysisSummary).emittedRecordCount())
            assertEquals(1, opens.get())
            assertEquals(0, closes.get())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /** Verifies that image direct scan retains each complete BTF occurrence and combines values. */
    @Test
    fun imageDirectScanRetainsEachCompleteBtfOccurrenceAndCombinesValues() {
        val fixtureDir = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR")
        assumeTrue(
            fixtureDir != null, "set KSE_BTF_MULTI_FIXTURE_DIR to the external fixture directory")
        val first = Files.readAllBytes(Path.of(fixtureDir, "synthetic-complete-one-table.btf"))
        val secondValue =
            Files.readAllBytes(Path.of(fixtureDir, "synthetic-complete-second-table.btf"))
        assertEquals(82, first.size)
        assertEquals(82, secondValue.size)
        /** Computes a SHA-256 digest of fixture bytes. */
        fun sha256(bytes: ByteArray) =
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
        assertEquals(
            "e0d5be7c1d8639ec12f295992d0fdf5eaaedfe09ba70a4772f503087fa5a6057", sha256(first))
        assertEquals(
            "e51d06dc83ceb94b387c638caea228033a08b5edfe1e98b4688fca219f5a1550", sha256(secondValue))
        /**
         * Scans two BTF fixtures separated by a gap and returns records with the provider report.
         */
        fun scan(second: ByteArray, gap: Int): Pair<List<KernelRecord>, ProviderFactReport> {
            val secondOffset = 256 + first.size + gap
            val image = ByteArray(secondOffset + second.size)
            "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
            ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.size.toLong())
            first.copyInto(image, 256)
            second.copyInto(image, secondOffset)
            if (gap >= 4)
                byteArrayOf(0x9f.toByte(), 0xeb.toByte(), 2, 0)
                    .copyInto(image, 256 + first.size + gap / 2)
            val boot = ByteArray(4096 + image.size)
            "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(boot)
            ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, image.size)
                .putInt(20, 1580)
                .putInt(40, 4)
            image.copyInto(boot, 4096)
            val owner =
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(
                            TestSources.androidBoot(TestFixtures.source(boot))))
                    .resources()
            try {
                val records = ArrayList<KernelRecord>()
                val query = FactQuery.memberOffset("sample", "field", policy)
                val request = AnalysisRequest(listOf(query))
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().scan(request, owner.resources().single(), records::add))
                val eager =
                    assertInstanceOf(
                            ExtractionOutcome.Completed::class.java,
                            KernelExtractors.btf().extract(request, owner.resources().single()))
                        .report() as ProviderFactReport
                return records to eager
            } finally {
                owner.close()
            }
        }

        val (same, sameEager) = scan(first, 0)
        val sameCandidates = same.filterIsInstance<KernelRecord.ScalarCandidate>()
        assertEquals(
            listOf(4L, 4L),
            sameCandidates.map { (it.value() as FactValue.OffsetValue).value().toBits() })
        assertEquals(
            listOf(256L, 256L + first.size.toLong()),
            same.filterIsInstance<KernelRecord.SourceEnd>().map { end ->
                end.conversionSteps().last().inputOffset().toBits()
            })
        assertInstanceOf(
            KernelRecord.FactEnd.Value::class.java,
            same.filterIsInstance<KernelRecord.FactEnd>().single())
        assertEquals(
            FactState.VALUE, sameEager.result(sameEager.request().queries().single()).state())
        assertEquals(
            listOf(256L, 256L + first.size.toLong()),
            sameEager
                .result(sameEager.request().queries().single())
                .candidates()
                .single()
                .evidence()
                .map { evidence ->
                    val location = evidence.location() as EvidenceLocation.ViewAndLeaf
                    val provenance = location.provenance() as ViewProvenance.SingleSourcePath
                    provenance
                        .steps()
                        .single { it.operation() == ArtifactConversionOperation.IMAGE_BTF_SLICE }
                        .inputOffset()
                        .toBits()
                })

        val (different, differentEager) = scan(secondValue, 70_000)
        assertEquals(
            listOf(4L, 8L),
            different.filterIsInstance<KernelRecord.ScalarCandidate>().map {
                (it.value() as FactValue.OffsetValue).value().toBits()
            })
        assertInstanceOf(
            KernelRecord.FactEnd.Conflict::class.java,
            different.filterIsInstance<KernelRecord.FactEnd>().single())
        assertEquals(
            FactState.CONFLICT,
            differentEager.result(differentEager.request().queries().single()).state())
        assertEquals(
            2, differentEager.result(differentEager.request().queries().single()).candidates().size)
    }

    /**
     * Verifies that prepared image BTF scan and eager extract keep distinct read failure contracts.
     */
    @Test
    fun preparedImageBtfScanAndEagerExtractKeepDistinctReadFailureContracts() {
        val btf = TestFixtures.btf()
        val image = ByteArray(256 + btf.size)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.size.toLong())
        btf.copyInto(image, 256)
        val boot = ByteArray(4096 + image.size)
        "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(boot)
        ByteBuffer.wrap(boot)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(8, image.size)
            .putInt(20, 1580)
            .putInt(40, 4)
        image.copyInto(boot, 4096)

        for ((fault, expected) in
            listOf(
                "access" to SourceState.DENIED,
                "security" to SourceState.DENIED,
                "io" to SourceState.READ_FAILED)) {
            val denyReads = AtomicBoolean(false)
            val closes = AtomicInteger()
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size(): Long = boot.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        if (denyReads.get())
                            when (fault) {
                                "access" -> throw AccessDeniedException("denied")
                                "security" -> throw SecurityException("denied")
                                "io" -> throw IOException("read")
                                else -> return ModelSupport.copyBytes(ByteBuffer.allocate(0))
                            }
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(boot, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {
                        closes.incrementAndGet()
                    }
                }
            }
            val owner =
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(TestSources.androidBoot(source)))
                    .resources()
            val view = owner.resources().single() as Arm64Image
            denyReads.set(true)
            val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
            val records = ArrayList<KernelRecord>()
            val scanOutcome = KernelExtractors.btf().scan(request, view, records::add)
            val scan =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java, scanOutcome, "$fault: $scanOutcome")
            assertEquals(
                mapOf(expected to 1L), (scan.report() as AnalysisSummary).sourceCounts(), fault)
            val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(expected, end.state(), fault)
            assertEquals(
                if (expected == SourceState.DENIED) "input.denied" else "input.read_failed",
                end.reason().value(),
                fault)
            assertEquals(
                SourceKind.ANDROID_BOOT,
                records.filterIsInstance<KernelRecord.SourceBegin>().single().kind(),
                fault)
            assertEquals(DetectedFormat.ANDROID_BOOT, end.format(), fault)
            assertEquals(boot.size.toLong(), end.sourceByteCount()?.toBits(), fault)
            assertEquals(1, end.conversionSteps().size, fault)
            assertEquals(1, view.origin().steps().size, fault)
            assertTrue(records.none { it is KernelRecord.ScalarCandidate }, fault)
            val eager = KernelExtractors.btf().extract(request, view)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, eager)
            val report = (eager as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(SourceState.READ_FAILED, report.sources().single().state(), fault)
            assertEquals("input.read_failed", report.sources().single().reason().value(), fault)
            assertEquals(SourceKind.ANDROID_BOOT, report.sources().single().sourceKind(), fault)
            assertEquals(
                DetectedFormat.ANDROID_BOOT, report.sources().single().detectedFormat(), fault)
            assertEquals(
                boot.size.toLong(), report.sources().single().sourceByteCount()?.toBits(), fault)
            assertTrue(report.result(request.queries().single()).candidates().isEmpty(), fault)
            owner.close()
            assertEquals(1, closes.get(), fault)
        }
    }

    /** Verifies that real a301 prepared image direct BTF scan matches frozen task mm. */
    @Test
    fun realA301PreparedImageDirectBtfScanMatchesFrozenTaskMm() {
        val pathText = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        assertEquals(47_517_696L, Files.size(path))
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val block = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(block)
                if (read < 0) break
                digest.update(block, 0, read)
            }
        }
        assertEquals(
            "5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027",
            digest.digest().joinToString("") { "%02x".format(it) })
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.androidBoot(fileSource(path, 0, Files.size(path)))))
                .resources()
        try {
            val image = owner.resources().filterIsInstance<Arm64Image>().single()
            val table = owner.resources().filterIsInstance<EmbeddedKallsymsTable>().single()
            assertEquals(listOf(image, table), owner.resources())
            assertSame(image, table.image())
            val query = FactQuery.memberOffset("task_struct", "mm", policy)
            val request = AnalysisRequest(listOf(query))
            val extracted =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        KernelExtractors.btf().extract(request, image))
                    .report() as ProviderFactReport
            assertEquals(
                1312L,
                (extracted.result(query).candidates().single().value() as FactValue.OffsetValue)
                    .value()
                    .toBits())

            val records = ArrayList<KernelRecord>()
            val scanned = KernelExtractors.btf().scan(request, image, records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, scanned)
            assertEquals(
                SourceKind.ANDROID_BOOT,
                records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
            val sourceEnd = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, sourceEnd.state())
            assertEquals(DetectedFormat.ANDROID_BOOT, sourceEnd.format())
            assertEquals(Files.size(path), sourceEnd.sourceByteCount().toBits())
            assertTrue(
                sourceEnd.conversionSteps().any {
                    it.operation() == ArtifactConversionOperation.BOOT_KERNEL_SLICE
                })
            assertEquals(
                1312L,
                (records.filterIsInstance<KernelRecord.ScalarCandidate>().single().value()
                        as FactValue.OffsetValue)
                    .value()
                    .toBits())
        } finally {
            owner.close()
        }
    }

    /** Verifies that prepared multi table extraction uses one ledger and preserves caller order. */
    @Test
    fun preparedMultiTableExtractionUsesOneLedgerAndPreservesCallerOrder() {
        val firstOpens = AtomicInteger()
        val firstCloses = AtomicInteger()
        val secondOpens = AtomicInteger()
        val secondCloses = AtomicInteger()
        val secondBytes = TestFixtures.btf() + ByteArray(8)
        val first =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), firstOpens, firstCloses),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val second =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(secondBytes, secondOpens, secondCloses),
                            BtfTarget.AARCH64_LE)))
                .resources()
        try {
            val firstTable = first.resources().single() as BtfTable
            val secondTable = second.resources().single() as BtfTable
            val query = FactQuery.memberOffset("foo", "bar", policy)
            val outcome =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.extractBtf(
                        AnalysisRequest(listOf(query)), listOf(firstTable, secondTable)))
            val report = outcome.report() as ProviderFactReport
            assertEquals(1, report.attempts().size)
            assertEquals(2, report.sources().size)
            assertEquals(
                listOf(TestFixtures.btf().size.toLong(), secondBytes.size.toLong()),
                report.sources().map { it.sourceByteCount().toBits() })
            assertEquals(
                listOf(SourceKind.RAW_BTF, SourceKind.RAW_BTF),
                report.sources().map { it.sourceKind() })
            assertEquals(
                4L,
                (report.result(query).candidates().single().value() as FactValue.OffsetValue)
                    .value()
                    .toBits())
            assertEquals(1, firstOpens.get())
            assertEquals(1, secondOpens.get())
            assertEquals(0, firstCloses.get())
            assertEquals(0, secondCloses.get())
            val duplicate =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        KernelExtractors.extractBtf(
                            AnalysisRequest(listOf(query)), listOf(firstTable, firstTable)))
                    .report() as ProviderFactReport
            assertEquals(
                2,
                duplicate.sources().size,
                "repeated table occurrences remain separate source attempts")
            assertEquals(1, firstOpens.get(), "borrowing duplicate views must not reopen the owner")
        } finally {
            first.close()
            second.close()
        }
        assertEquals(1, firstCloses.get())
        assertEquals(1, secondCloses.get())
    }

    /**
     * Verifies that prepared multi table hard source prevents candidates in either caller order.
     */
    @Test
    fun preparedMultiTableHardSourcePreventsCandidatesInEitherCallerOrder() {
        val query = FactQuery.memberOffset("foo", "bar", policy)
        val malformed =
            TestFixtures.btf().also {
                // Keep the BTF header and section extents valid, but make the first type name
                // offset invalid.
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(24, Int.MAX_VALUE)
            }
        val orders =
            listOf(listOf(TestFixtures.btf(), malformed), listOf(malformed, TestFixtures.btf()))
        for ((index, sources) in orders.withIndex()) {
            val owners =
                sources.map { bytes ->
                    assertInstanceOf(
                            PreparationOutcome.Ready::class.java,
                            KernelResources.prepare(
                                TestSources.rawBtf(
                                    TestFixtures.source(bytes), BtfTarget.AARCH64_LE)))
                        .resources()
                }
            try {
                val tables = owners.map { it.resources().single() as BtfTable }
                val outcome =
                    assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        KernelExtractors.extractBtf(AnalysisRequest(listOf(query)), tables))
                val report = outcome.report() as ProviderFactReport
                assertEquals(
                    ProviderTerminalState.COMPLETED,
                    report.attempts().single().terminal(),
                    "order $index")
                val expectedStates =
                    if (index == 0) listOf(SourceState.READY, SourceState.PARTIAL)
                    else listOf(SourceState.PARTIAL, SourceState.READY)
                assertEquals(expectedStates, report.sources().map { it.state() }, "order $index")
                assertEquals(FactState.VALUE, report.result(query).state(), "order $index")
                assertTrue(report.result(query).complete(), "a complete source settles the query")
                assertTrue(
                    report.result(query).usable(),
                    "a damaged independent table cannot poison READY evidence")
                assertEquals(1, report.result(query).candidates().size)
            } finally {
                owners.forEach(PreparedResources::close)
            }
        }
    }

    /**
     * Verifies that prepared multi table candidate and observation limits aggregate across
     * resources.
     */
    @Test
    fun preparedMultiTableCandidateAndObservationLimitsAggregateAcrossResources() {
        val query = FactQuery.memberOffset("foo", "bar", policy)
        val owners =
            List(2) {
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(
                            TestSources.rawBtf(
                                TestFixtures.source(TestFixtures.btf()), BtfTarget.AARCH64_LE)))
                    .resources()
            }
        val tables = owners.map { it.resources().single() as BtfTable }
        val borrow = PreparedResourcesAccess.borrow(tables)
        try {
            val request = AnalysisRequestAdapter.toLegacy(AnalysisRequest(listOf(query)))
            for (limits in
                listOf(
                    TestFixtures.limits(maxCandidatesPerFact = 1),
                    TestFixtures.limits(maxProviderObservations = 1))) {
                val result =
                    ExtractionCoordinator.extractPreparedBtf(request, tables, borrow, limits)
                val rejected = assertInstanceOf(ExtractionOutcome.Rejected::class.java, result)
                assertEquals("object.limit", rejected.failure().detailCode().value())
            }
        } finally {
            borrow.close()
            owners.forEach(PreparedResources::close)
        }
    }

    /** Verifies that prepared direct scan propagates layout scratch and cleanup failures. */
    @Test
    fun preparedDirectScanPropagatesLayoutScratchAndCleanupFailures() {
        /** Lists the scratch directories left by a scan test. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-layout-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        for (store in listOf("provider", "validator")) for (faultStage in
            listOf("create", "write", "read", "delete")) {
            val closes = AtomicInteger()
            val owner =
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(
                            TestSources.rawBtf(
                                TestFixtures.source(
                                    TestFixtures.btf(duplicate = true), closes = closes),
                                BtfTarget.AARCH64_LE)))
                    .resources()
            val faults =
                object : LayoutTokenStore.Faults {
                    /** Injects the configured fault before scratch creation. */
                    override fun beforeCreate() {
                        if (faultStage == "create") throw IOException("create")
                    }

                    /** Injects the configured fault before scratch data is written. */
                    override fun beforeWrite() {
                        if (faultStage == "write") throw IOException("write")
                    }

                    /** Injects the configured fault before scratch data is read. */
                    override fun beforeRead() {
                        if (faultStage == "read") throw IOException("read")
                    }

                    /** Injects the configured fault before scratch cleanup. */
                    override fun beforeDelete() {
                        if (faultStage == "delete") throw IOException("delete")
                    }
                }
            try {
                val table = owner.resources().single() as BtfTable
                val events = ArrayList<KernelRecord>()
                val outcome =
                    PreparedBtfScanTestAccess.scanWithLayoutFaults(
                        request,
                        table,
                        events::add,
                        if (store == "provider") faults else LayoutTokenStore.Faults.NONE,
                        if (store == "validator") faults else LayoutTokenStore.Faults.NONE)
                val failed =
                    assertInstanceOf(
                        ExtractionOutcome.Failed::class.java, outcome, "$store $faultStage")
                assertEquals(
                    if (faultStage == "delete") FailureStage.CLEANUP else FailureStage.RESOURCE,
                    failed.stage(),
                    "$store $faultStage")
                if (faultStage == "delete") {
                    assertTrue(
                        events.none {
                            it is KernelRecord.SourceEnd || it is KernelRecord.ProviderEnd
                        },
                        "$store $faultStage must not commit success terminals")
                }
                assertEquals(
                    0,
                    closes.get(),
                    "$store $faultStage: scan releases its borrow, not the caller owner")
                assertEquals(before, scratchDirs(), "$store $faultStage")
                assertEquals(0x9f, table.readFully(0, 1).asReadOnlyBuffer().get().toInt() and 0xff)
            } finally {
                owner.close()
            }
            assertEquals(1, closes.get(), "$store $faultStage")
        }
    }

    /**
     * Verifies that prepared direct scan closes layout and owner borrows when sink throws error.
     */
    @Test
    fun preparedDirectScanClosesLayoutAndOwnerBorrowsWhenSinkThrowsError() {
        /** Lists the scratch directories left by a scan test. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-layout-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val closes = AtomicInteger()
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(
                                TestFixtures.btf(duplicate = true), closes = closes),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val table = owner.resources().single() as BtfTable
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        val thrown =
            assertThrows(AssertionError::class.java) {
                KernelExtractors.btf().scan(request, table) { record ->
                    if (record is KernelRecord.LayoutCandidateBegin)
                        throw AssertionError("sink assertion")
                }
            }
        assertEquals("sink assertion", thrown.message)
        assertEquals(before, scratchDirs())
        val closed = CountDownLatch(1)
        val closer = Thread {
            owner.close()
            closed.countDown()
        }
        closer.start()
        assertTrue(
            closed.await(5, TimeUnit.SECONDS), "owner close must finish after Error unwinds borrow")
        closer.join(5000)
        assertFalse(closer.isAlive)
        assertEquals(1, closes.get())
        assertThrows(IllegalStateException::class.java) { table.readFully(0, 1) }
    }

    /** Verifies that prepared direct scan releases borrow when sink throws out of memory error. */
    @Test
    fun preparedDirectScanReleasesBorrowWhenSinkThrowsOutOfMemoryError() {
        val closes = AtomicInteger()
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), closes = closes),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val table = owner.resources().single() as BtfTable
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
        val result =
            KernelExtractors.btf().scan(request, table) {
                throw OutOfMemoryError("after borrow admission")
            }
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
        assertEquals(FailureStage.RESOURCE, failed.stage())
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value())
        val closed = CountDownLatch(1)
        val closer = Thread {
            owner.close()
            closed.countDown()
        }
        closer.isDaemon = true
        closer.start()
        assertTrue(
            closed.await(5, TimeUnit.SECONDS), "owner close must finish after OOME unwinds borrow")
        closer.join(5000)
        assertFalse(closer.isAlive)
        assertEquals(1, closes.get())
        assertThrows(IllegalStateException::class.java) { table.readFully(0, 1) }
    }

    /** Verifies that outer validator resource fault preserves cancellation unless cleanup fails. */
    @Test
    fun outerValidatorResourceFaultPreservesCancellationUnlessCleanupFails() {
        for (cleanupFails in listOf(false, true)) {
            val closes = AtomicInteger()
            val owner =
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(
                            TestSources.rawBtf(
                                TestFixtures.source(
                                    TestFixtures.btf(duplicate = true), closes = closes),
                                BtfTarget.AARCH64_LE)))
                    .resources()
            val table = owner.resources().single() as BtfTable
            val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
            val events = ArrayList<KernelRecord>()
            val faults =
                object : LayoutTokenStore.Faults {
                    /** Injects the configured fault before scratch data is written. */
                    override fun beforeWrite() {
                        Thread.currentThread().interrupt()
                        throw IOException("validator write after interrupt")
                    }

                    /** Injects the configured fault before scratch cleanup. */
                    override fun beforeDelete() {
                        if (cleanupFails) throw IOException("validator cleanup")
                    }
                }
            try {
                val result =
                    PreparedBtfScanTestAccess.scanWithLayoutFaults(
                        request, table, events::add, LayoutTokenStore.Faults.NONE, faults)
                if (cleanupFails) {
                    val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
                    assertEquals(FailureStage.CLEANUP, failed.stage())
                    assertEquals("resource.cleanup_failed", failed.failure().detailCode().value())
                } else {
                    val cancelled =
                        assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
                    assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason())
                    assertTrue(Thread.currentThread().isInterrupted)
                }
            } finally {
                Thread.interrupted()
                owner.close()
            }
            assertEquals(1, closes.get())
        }
    }

    /**
     * Verifies that direct prepared layout access denial aborts candidate before denied source end.
     */
    @Test
    fun directPreparedLayoutAccessDenialAbortsCandidateBeforeDeniedSourceEnd() {
        // The queried struct points to a distant type that is outside the reader's two cached
        // windows.
        val bytes = layoutWithDistantMemberType(typeCount = 200_000, targetTypeId = 80_000)
        val denyAfterLayoutBegin = AtomicBoolean(false)
        val deniedReads = AtomicInteger()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (denyAfterLayoutBegin.get()) {
                        deniedReads.incrementAndGet()
                        throw AccessDeniedException("denied after layout begin")
                    }
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                .resources()
        try {
            val table = owner.resources().single() as BtfTable
            val records = ArrayList<KernelRecord>()
            val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
            val outcome =
                KernelExtractors.btf().scan(request, table) { record ->
                    records += record
                    if (record is KernelRecord.LayoutCandidateBegin) denyAfterLayoutBegin.set(true)
                }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertTrue(
                deniedReads.get() > 0,
                "the denial must occur after LayoutCandidateBegin; members=${records.count { it is KernelRecord.LayoutMember }} records=${records.size}")
            val begin = records.indexOfFirst { it is KernelRecord.LayoutCandidateBegin }
            val abort = records.indexOfFirst { it is KernelRecord.LayoutCandidateAbort }
            val sourceEnd = records.indexOfFirst { it is KernelRecord.SourceEnd }
            assertTrue(begin >= 0 && abort > begin && sourceEnd > abort)
            assertEquals(
                "input.denied",
                (records[abort] as KernelRecord.LayoutCandidateAbort).reason().value())
            assertEquals(SourceState.DENIED, (records[sourceEnd] as KernelRecord.SourceEnd).state())
            assertInstanceOf(
                KernelRecord.FactEnd.Unavailable::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /**
     * Verifies that admitted direct scan finishes after close starts and public reads are rejected.
     */
    @Test
    fun admittedDirectScanFinishesAfterCloseStartsAndPublicReadsAreRejected() {
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), opens, closes),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val table = owner.resources().single() as BtfTable
        val enteredSink = CountDownLatch(1)
        val releaseSink = CountDownLatch(1)
        val scannerOutcome = AtomicReference<ExtractionOutcome<AnalysisSummary>>()
        val scannerFailure = AtomicReference<Throwable>()
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
        val scanner = Thread {
            try {
                scannerOutcome.set(
                    KernelExtractors.btf().scan(request, table) { record ->
                        if (record is KernelRecord.SourceBegin) {
                            enteredSink.countDown()
                            if (!releaseSink.await(5, TimeUnit.SECONDS))
                                error("sink release timeout")
                        }
                    })
            } catch (failure: Throwable) {
                scannerFailure.set(failure)
            }
        }
        val closer = PreparedCloseProbe(owner)
        scanner.start()
        try {
            assertTrue(enteredSink.await(5, TimeUnit.SECONDS))
            closer.startAndAwaitWait()
            assertThrows(IllegalStateException::class.java) { table.readFully(0, 1) }
            assertEquals(0, closes.get())
        } finally {
            releaseSink.countDown()
            scanner.join(5000)
            closer.awaitCompletion()
        }
        assertFalse(scanner.isAlive)
        assertNull(scannerFailure.get())
        assertInstanceOf(ExtractionOutcome.Completed::class.java, scannerOutcome.get())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
    }

    /** Verifies that direct scan rejects same thread sink close without releasing the owner. */
    @Test
    fun directScanRejectsSameThreadSinkCloseWithoutReleasingTheOwner() {
        val closes = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), AtomicInteger(), closes)
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                .resources()
        try {
            val table = owner.resources().single() as BtfTable
            val reentrant = AtomicReference<Throwable>()
            val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
            val result =
                KernelExtractors.btf().scan(request, table) { record ->
                    if (record is KernelRecord.SourceBegin)
                        try {
                            owner.close()
                        } catch (failure: Throwable) {
                            reentrant.set(failure)
                        }
                }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertInstanceOf(IllegalStateException::class.java, reentrant.get())
            assertEquals(0, closes.get())
            assertEquals(0x9f, table.readFully(0, 1).asReadOnlyBuffer().get().toInt() and 0xff)
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /** Verifies that failed later owner admission unwinds earlier owner token. */
    @Test
    fun failedLaterOwnerAdmissionUnwindsEarlierOwnerToken() {
        val firstCloses = AtomicInteger()
        val secondCloses = AtomicInteger()
        val first =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), AtomicInteger(), firstCloses),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val second =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), AtomicInteger(), secondCloses),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val firstTable = first.resources().single() as BtfTable
        val secondTable = second.resources().single() as BtfTable
        second.close()
        val firstCloseDone = CountDownLatch(1)
        val firstCloseFailure = AtomicReference<Throwable>()
        try {
            val query = FactQuery.memberOffset("foo", "bar", policy)
            val rejected =
                assertInstanceOf(
                    ExtractionOutcome.Rejected::class.java,
                    KernelExtractors.extractBtf(
                        AnalysisRequest(listOf(query)), listOf(firstTable, secondTable)))
            assertEquals(RejectionStage.INPUT_ACQUISITION, rejected.stage())
            assertEquals("resource.closed", rejected.failure().detailCode().value())
            assertEquals(0, firstCloses.get())
            assertEquals(0x9f, firstTable.readFully(0, 1).asReadOnlyBuffer().get().toInt() and 0xff)
        } finally {
            val closer = Thread {
                try {
                    first.close()
                } catch (failure: Throwable) {
                    firstCloseFailure.set(failure)
                } finally {
                    firstCloseDone.countDown()
                }
            }
            closer.isDaemon = true
            closer.start()
            assertTrue(
                firstCloseDone.await(5, TimeUnit.SECONDS),
                "failed later-owner admission must unwind the first owner token")
            closer.join(5000)
        }
        assertNull(firstCloseFailure.get())
        assertEquals(1, firstCloses.get())
        assertEquals(1, secondCloses.get())
        assertThrows(IllegalStateException::class.java) { firstTable.readFully(0, 1) }
    }

    /**
     * Verifies that closed direct and generic scan reject identically without reading or emitting.
     */
    @Test
    fun closedDirectAndGenericScanRejectIdenticallyWithoutReadingOrEmitting() {
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.rawBtf(
                            TestFixtures.source(TestFixtures.btf(), closes = closes, reads = reads),
                            BtfTarget.AARCH64_LE)))
                .resources()
        val table = owner.resources().single() as BtfTable
        val query = FactQuery.memberOffset("foo", "bar", policy)
        val request = AnalysisRequest(listOf(query))
        assertFalse(KernelExtractors.btf().supports(null, table))
        assertFalse(KernelExtractors.btf().supports(query, null))
        owner.close()
        val readCount = reads.get()
        val directEvents = ArrayList<KernelRecord>()
        val genericEvents = ArrayList<KernelRecord>()
        val direct = KernelExtractors.btf().scan(request, table, directEvents::add)
        val generic =
            KernelExtractors.scan(
                request, ProviderCall(KernelExtractors.btf(), table), genericEvents::add)
        val expectedStage = RejectionStage.INPUT_ACQUISITION
        val expectedCode = "input.invalid"
        val expectedDetail = "resource.closed"
        for (outcome in listOf(direct, generic)) {
            val rejected = assertInstanceOf(ExtractionOutcome.Rejected::class.java, outcome)
            assertEquals(expectedStage, rejected.stage())
            assertEquals(expectedCode, rejected.failure().code().value())
            assertEquals(expectedDetail, rejected.failure().detailCode().value())
        }
        assertTrue(directEvents.isEmpty())
        assertTrue(genericEvents.isEmpty())
        assertEquals(readCount, reads.get())
        assertEquals(1, closes.get())
    }

    /** Verifies that direct and generic reject wrong prepared resource with stable BTF reason. */
    @Test
    fun directAndGenericRejectWrongPreparedResourceWithStableBtfReason() {
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(
                        TestSources.kallsymsText(
                            TestFixtures.source(
                                "ffffffffffffffff T _text\n".toByteArray(),
                                closes = closes,
                                reads = reads),
                            AddressSpace.STATIC_VIRTUAL)))
                .resources()
        val symbols = owner.resources().single() as SymbolText
        val readCount = reads.get()
        val query = FactQuery.memberOffset("foo", "bar", policy)
        val request = AnalysisRequest(listOf(query))
        val directEvents = ArrayList<KernelRecord>()
        val genericEvents = ArrayList<KernelRecord>()
        val direct = KernelExtractors.btf().scan(request, symbols, directEvents::add)
        val generic =
            KernelExtractors.scan(
                request, ProviderCall(KernelExtractors.btf(), symbols), genericEvents::add)
        for (outcome in listOf(direct, generic)) {
            val rejected = assertInstanceOf(ExtractionOutcome.Rejected::class.java, outcome)
            assertEquals(RejectionStage.REQUEST_VALIDATION, rejected.stage())
            assertEquals("request.invalid", rejected.failure().code().value())
            assertEquals("btf.input_invalid", rejected.failure().detailCode().value())
        }
        assertTrue(directEvents.isEmpty())
        assertTrue(genericEvents.isEmpty())
        assertEquals(readCount, reads.get())
        owner.close()
        assertEquals(1, closes.get())
    }

    /** Verifies that prepared direct extract and scan retain ordinary read failure state. */
    @Test
    fun preparedDirectExtractAndScanRetainOrdinaryReadFailureState() {
        val bytes = TestFixtures.btf()
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val failRead = AtomicBoolean()
        val source = ArtifactSource {
            opens.incrementAndGet()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (failRead.get()) throw IOException("read failed after prepare")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                            .slice()
                            .asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val prepared =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
        val owner = prepared.resources()
        try {
            val table = owner.resources().single() as BtfTable
            val query = FactQuery.memberOffset("foo", "bar", policy)
            val request = AnalysisRequest(listOf(query))
            failRead.set(true)
            val extraction =
                assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    KernelExtractors.btf().extract(request, table))
            val report = extraction.report() as ProviderFactReport
            assertEquals(SourceState.READ_FAILED, report.sources().single().state())
            assertEquals(FactState.NO_CANDIDATE, report.result(query).state())

            val records = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.btf().scan(request, table, records::add))
            assertEquals(
                SourceState.READ_FAILED,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.NOT_APPLICABLE,
                records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertEquals(1, opens.get())
            assertEquals(0, closes.get())
        } finally {
            owner.close()
        }
        assertEquals(1, closes.get())
    }

    /**
     * Verifies that prepared direct extract and scan keep short chunk as source contract failure.
     */
    @Test
    fun preparedDirectExtractAndScanKeepShortChunkAsSourceContractFailure() {
        val bytes = TestFixtures.btf()
        val shortRead = AtomicBoolean()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val resultLength = if (shortRead.get()) length - 1 else length
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), resultLength)
                            .slice()
                            .asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                .resources()
        try {
            val table = owner.resources().single() as BtfTable
            val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
            shortRead.set(true)
            val extraction =
                assertInstanceOf(
                    ExtractionOutcome.Failed::class.java,
                    KernelExtractors.btf().extract(request, table))
            assertEquals(FailureStage.COORDINATION, extraction.stage())
            assertEquals("input.source_contract", extraction.failure().detailCode().value())
            val scan =
                assertInstanceOf(
                    ExtractionOutcome.Failed::class.java,
                    KernelExtractors.btf().scan(request, table) {})
            assertEquals(FailureStage.COORDINATION, scan.stage())
            assertEquals("input.source_contract", scan.failure().detailCode().value())
        } finally {
            owner.close()
        }
    }

    /** Verifies that prepared direct extract and scan prefer interrupt over read failure. */
    @Test
    fun preparedDirectExtractAndScanPreferInterruptOverReadFailure() {
        val bytes = TestFixtures.btf()
        val interruptAndFail = AtomicBoolean()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size(): Long = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (interruptAndFail.getAndSet(false)) {
                        Thread.currentThread().interrupt()
                        throw IOException("interrupted source failure")
                    }
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                            .slice()
                            .asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
        val owner =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)))
                .resources()
        try {
            val table = owner.resources().single() as BtfTable
            val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", "bar", policy)))
            interruptAndFail.set(true)
            assertInstanceOf(
                ExtractionOutcome.Cancelled::class.java,
                KernelExtractors.btf().extract(request, table))
            assertTrue(Thread.currentThread().isInterrupted)
            Thread.interrupted()

            interruptAndFail.set(true)
            assertInstanceOf(
                ExtractionOutcome.Cancelled::class.java,
                KernelExtractors.btf().scan(request, table) {})
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
            owner.close()
        }
    }

    /** Verifies that raw scalar scan emits facts before returning and closes one lease. */
    @Test
    fun rawScalarScanEmitsFactsBeforeReturningAndClosesOneLease() {
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens, closes, reads)
        val request =
            AnalysisRequest(
                listOf(
                    FactQuery.memberOffset("foo", listOf("bar"), policy),
                    FactQuery.typeSize("foo", policy),
                    FactQuery.enumValue("enumx", "value", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                records::add)
        val completed = assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val values = records.filterIsInstance<KernelRecord.ScalarCandidate>()
        assertEquals(
            listOf(4L, 16L, 7L),
            values.map {
                when (val value = it.value()) {
                    is FactValue.OffsetValue -> value.value().toBits()
                    is FactValue.SignedValue -> value.value()
                    else -> throw AssertionError(value)
                }
            })
        assertEquals(
            listOf("btf.member_offset", "btf.type_size", "btf.enum_value"),
            values.map { it.method().recipeCode().value() })
        assertEquals(
            listOf(SourceKind.RAW_BTF),
            records.filterIsInstance<KernelRecord.SourceBegin>().map { it.kind() })
        assertEquals(
            DetectedFormat.RAW_BTF,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().format())
        assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        assertEquals(
            records.size.toLong(), (completed.report() as AnalysisSummary).emittedRecordCount())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 0)
    }

    /** Verifies that invalid request is rejected before opening source. */
    @Test
    fun invalidRequestIsRejectedBeforeOpeningSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        val request = AnalysisRequest(listOf(FactQuery.initializedObject("symbol", "foo", policy)))
        val outcome =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                { throw AssertionError("No event expected") })
        assertInstanceOf(ExtractionOutcome.Rejected::class.java, outcome)
        assertEquals(0, opens.get())
    }

    /** Verifies that raw layout and scalar queries stream one complete tree. */
    @Test
    fun rawLayoutAndScalarQueriesStreamOneCompleteTree() {
        val request =
            AnalysisRequest(
                listOf(FactQuery.structLayout("foo", policy), FactQuery.typeSize("foo", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(TestFixtures.source(TestFixtures.btf()), BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val shapes = records.filterIsInstance<KernelRecord.LayoutTypeBegin>().map { it.shape() }
        assertEquals(2, shapes.size)
        assertEquals(
            "btf.struct_layout",
            records
                .filterIsInstance<KernelRecord.LayoutCandidateBegin>()
                .single()
                .method()
                .recipeCode()
                .value())
        assertInstanceOf(LayoutShape.Struct::class.java, shapes[0])
        assertInstanceOf(LayoutShape.Unsupported::class.java, shapes[1])
        val member = records.filterIsInstance<KernelRecord.LayoutMember>().single()
        assertEquals("bar", member.name())
        assertEquals(32L, member.bitOffset().toBits())
        assertEquals(0, member.bitWidth())
        assertEquals(2, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    /** Verifies that public BTF report builds layout past former depth and array caps. */
    @Test
    fun publicBtfReportBuildsLayoutPastFormerDepthAndArrayCaps() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("root", policy)))
        val outcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(
                    request,
                    TestSources.rawInput(TestFixtures.source(layoutBtf(17, 65)), BtfTarget.AARCH64_LE))
        val report =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome).report()
                as ProviderFactReport
        var layout =
            (report.result(request.queries().single()).candidates().single().value()
                    as FactValue.StructLayoutValue)
                .layout()
        var nested = 1
        while (layout.members().size == 1 &&
            layout.members().single().type() is LayoutType.StructType) {
            layout = layout.members().single().type() as LayoutType.StructType
            nested++
        }
        assertEquals(17, nested)
        assertEquals(65, layout.members().size)
    }

    /**
     * Verifies that public materials preserve seventeen steps through report merge analyzer and
     * scan.
     */
    @Test
    fun publicMaterialsPreserveSeventeenStepsThroughReportMergeAnalyzerAndScan() {
        val query = FactQuery.memberOffset("foo", listOf("bar"), policy)
        val request = AnalysisRequest.of(query)
        val expectedSteps =
            (0 until 17).map { index ->
                ArtifactConversionStep(
                    ArtifactConversionOperation.IMAGE_BTF_SLICE,
                    UInt64.fromBits(index.toLong()),
                    UInt64.fromBits(1),
                    DetectedFormat.RAW_BTF,
                    UInt64.fromBits(1))
            }
        val mutableSteps = expectedSteps.toMutableList()
        val raw = TestFixtures.btf()
        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("btf.ready"),
                UInt64.fromBits(raw.size.toLong()),
                mutableSteps,
                TestSources.tableBytes(ByteBuffer.wrap(raw)))
        mutableSteps.clear()
        val submitted = mutableListOf(material)
        val input = BtfInput.Materials(submitted)
        submitted.clear()

        val directOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, input)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome)
        val direct = (directOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val directLocation =
            direct.result(query).candidates().single().evidence().single().location()
        val directView = assertInstanceOf(EvidenceLocation.ViewAndLeaf::class.java, directLocation)
        val directPath =
            assertInstanceOf(ViewProvenance.SingleSourcePath::class.java, directView.provenance())
        assertEquals(
            expectedSteps.map { it.operation() }, directPath.steps().map { it.operation() })
        assertTrue(direct.result(query).usable())
        assertEquals(
            4L,
            (direct.result(query).candidates().single().value() as FactValue.OffsetValue)
                .value()
                .toBits())

        val mergeOutcome = KernelExtractors.merge(request, listOf(direct))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, mergeOutcome)
        val merged = (mergeOutcome as ExtractionOutcome.Completed<CombinedFactReport>).report()
        assertTrue(merged.result(query).usable())
        assertEquals(
            directLocation,
            merged.result(query).candidates().single().evidence().single().location())

        val analyzeOutcome =
            PreparedAnalyzerTestSupport.analyze(
                request,
                emptyList(),
                listOf(
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        input)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, analyzeOutcome)
        val analyzed = (analyzeOutcome as ExtractionOutcome.Completed<CombinedFactReport>).report()
        val analyzedEvidence = analyzed.result(query).candidates().single().evidence().single()
        val analyzedLocation =
            assertInstanceOf(EvidenceLocation.ViewAndLeaf::class.java, analyzedEvidence.location())
        assertEquals(directView.viewLocation(), analyzedLocation.viewLocation())
        assertEquals(directView.leafLocation(), analyzedLocation.leafLocation())
        val analyzedPath =
            assertInstanceOf(
                ViewProvenance.SingleSourcePath::class.java, analyzedLocation.provenance())
        assertEquals(
            expectedSteps.map { it.operation() }, analyzedPath.steps().map { it.operation() })
        assertSame(analyzedEvidence.source(), analyzedLocation.source())
        assertSame(analyzedEvidence.source(), analyzedPath.source())
        assertEquals(FactState.VALUE, analyzed.result(query).state())
        assertEquals(
            direct.result(query).candidates().single().value(),
            analyzed.result(query).candidates().single().value())

        val records = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .scan(request, input, records::add))
        assertTrue(
            records.filterIsInstance<KernelRecord.SourceEnd>().single().conversionSteps().isEmpty())
        assertEquals(1, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    /** Verifies that public materials exceed former material and candidate caps. */
    @Test
    fun publicMaterialsExceedFormerMaterialAndCandidateCaps() {
        val query = FactQuery.typeSize("foo", policy)
        val request = AnalysisRequest.of(query)
        val bytes = intTypesBtf(1, "foo")
        val data = TestSources.tableBytes(ByteBuffer.wrap(bytes))
        val materials =
            List(33) {
                BtfMaterial(
                    SourceKind.RAW_BTF,
                    DetectedFormat.RAW_BTF,
                    BtfTarget.AARCH64_LE,
                    SourceState.READY,
                    StableCode("btf.ready"),
                    UInt64.fromBits(bytes.size.toLong()),
                    emptyList(),
                    data)
            }
        val manyMaterialsOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(materials))
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            manyMaterialsOutcome,
            if (manyMaterialsOutcome is ExtractionOutcome.Failed<*>)
                "${manyMaterialsOutcome.stage()}/${manyMaterialsOutcome.failure().detailCode().value()}"
            else manyMaterialsOutcome.toString())
        val manyMaterials =
            (manyMaterialsOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(33, manyMaterials.sources().size)
        assertEquals(33, manyMaterials.result(query).candidates().single().evidence().size)
        assertTrue(manyMaterials.result(query).usable())

        val candidateMaterial = rawMaterial(intTypesBtf(1, "foo"))
        val candidateOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(List(257) { candidateMaterial }))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, candidateOutcome)
        val candidateReport =
            (candidateOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val candidates = candidateReport.result(query).candidates()
        assertEquals(257, candidates.single().evidence().size)
        assertTrue(candidateReport.result(query).usable())
        assertEquals(
            4L,
            (candidateReport.result(query).candidates().single().value() as FactValue.OffsetValue)
                .value()
                .toBits())
    }

    /** Verifies that compact materials accept one million and one types with tail oracle. */
    @Test
    fun compactMaterialsAcceptOneMillionAndOneTypesWithTailOracle() {
        val bytes = intTypesBtf(1_000_001, "filler", "target")
        val typeBytes = 1_000_001 * 16
        val tailOffset = 24 + 1_000_000 * 16
        val oracle = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f.toShort(), oracle.getShort(0))
        assertEquals(24, oracle.getInt(4))
        assertEquals(typeBytes, oracle.getInt(12))
        assertEquals(19, oracle.getInt(20))
        assertEquals(8, oracle.getInt(tailOffset))
        assertEquals(1 shl 24, oracle.getInt(tailOffset + 4))
        assertEquals(4, oracle.getInt(tailOffset + 8))
        assertEquals(32, oracle.getInt(tailOffset + 12))
        assertEquals("target\u0000", String(bytes, 24 + typeBytes + 8, 7, Charsets.US_ASCII))

        val query = FactQuery.typeSize("target", policy)
        val request = AnalysisRequest.of(query)
        val outcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(rawMaterial(bytes))))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val source = report.sources().single()
        assertEquals(SourceState.READY, source.state())
        val evidence = report.result(query).candidates().single().evidence().single()
        val location =
            assertInstanceOf(EvidenceLocation.ArtifactByteRange::class.java, evidence.location())
        assertEquals(tailOffset.toLong(), location.offset().toBits())
        assertEquals(
            4L,
            (report.result(query).candidates().single().value() as FactValue.OffsetValue)
                .value()
                .toBits())
    }

    /**
     * Verifies that public raw scan and compact report find present type at129 mi b string tail.
     */
    @Test
    fun publicRawScanAndCompactReportFindPresentTypeAt129MiBStringTail() {
        val stringBytes = 135_266_304
        val typeLength = 16
        val tailNameOffset = 135_266_297
        val source = virtualTailBtf(typeCount = 1, stringBytes = stringBytes)
        val oracle =
            source.openRead().use { lease ->
                val header =
                    lease.readFully(0, 24).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(0xeb9f.toShort(), header.getShort(0))
                assertEquals(1, header.get(2).toInt())
                assertEquals(24, header.getInt(4))
                assertEquals(0, header.getInt(8))
                assertEquals(typeLength, header.getInt(12))
                assertEquals(typeLength, header.getInt(16))
                assertEquals(stringBytes, header.getInt(20))
                val type = lease.readFully(24, 16).asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(tailNameOffset, type.getInt(0))
                assertEquals(1 shl 24, type.getInt(4))
                assertEquals(4, type.getInt(8))
                assertEquals(32, type.getInt(12))
                val target = ByteArray(7)
                lease.readFully(40L + tailNameOffset, target.size).asReadOnlyBuffer().get(target)
                assertArrayEquals("target\u0000".toByteArray(Charsets.US_ASCII), target)
                lease.size()
            }
        assertEquals(135_266_344L, oracle)
        assertPublicRawTailValue(source, expectedSourceBytes = oracle, expectedRecordOffset = 24L)
    }

    /** Verifies that public raw scan and compact report find present million and first type. */
    @Test
    fun publicRawScanAndCompactReportFindPresentMillionAndFirstType() {
        val count = 1_000_001
        val bytes = intTypesBtf(count, "filler", "target")
        val typeLength = 16_000_016
        val tailRecordOffset = 16_000_024
        val tailNameOffset = 8
        val oracle = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f.toShort(), oracle.getShort(0))
        assertEquals(1, oracle.get(2).toInt())
        assertEquals(24, oracle.getInt(4))
        assertEquals(0, oracle.getInt(8))
        assertEquals(typeLength, oracle.getInt(12))
        assertEquals(typeLength, oracle.getInt(16))
        assertEquals(19, oracle.getInt(20))
        assertEquals(tailNameOffset, oracle.getInt(tailRecordOffset))
        assertEquals(1 shl 24, oracle.getInt(tailRecordOffset + 4))
        assertEquals(4, oracle.getInt(tailRecordOffset + 8))
        assertEquals(32, oracle.getInt(tailRecordOffset + 12))
        assertEquals("target\u0000", String(bytes, 16_000_048, 7, Charsets.US_ASCII))
        assertEquals(count, (tailRecordOffset - 24) / 16 + 1)

        assertPublicRawTailValue(
            TestFixtures.source(bytes), bytes.size.toLong(), tailRecordOffset.toLong())
    }

    /**
     * Checks a public raw scan result and its observed source-byte and record-offset boundaries.
     */
    private fun assertPublicRawTailValue(
        source: ArtifactSource,
        expectedSourceBytes: Long,
        expectedRecordOffset: Long
    ) {
        val query = FactQuery.typeSize("target", policy)
        val request = AnalysisRequest.of(query)

        val records = ArrayList<KernelRecord>()
        val scan =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, scan)
        assertEquals(
            SourceKind.RAW_BTF,
            records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        val scalar = records.filterIsInstance<KernelRecord.ScalarCandidate>().single()
        assertEquals(query, scalar.query())
        assertEquals("btf.type_size", scalar.method().recipeCode().value())
        assertEquals(4L, (scalar.value() as FactValue.OffsetValue).value().toBits())
        val scanLocation =
            assertInstanceOf(EvidenceLocation.ArtifactByteRange::class.java, scalar.location())
        assertEquals(expectedRecordOffset, scanLocation.offset().toBits())
        val factEnd =
            assertInstanceOf(
                KernelRecord.FactEnd.Value::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        assertEquals(query, factEnd.query())
        assertTrue(factEnd.policySatisfied())

        val extraction =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, TestSources.rawInput(source, BtfTarget.AARCH64_LE))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, extraction)
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(ProviderKind.BTF, report.kind())
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
        val sourceReport = report.sources().single()
        assertEquals(SourceKind.RAW_BTF, sourceReport.sourceKind())
        assertEquals(DetectedFormat.RAW_BTF, sourceReport.detectedFormat())
        assertEquals(SourceState.READY, sourceReport.state())
        assertEquals(UInt64.fromBits(expectedSourceBytes), sourceReport.sourceByteCount())
        assertEquals(expectedSourceBytes, sourceReport.sourceByteCount().toBits())
        val fact = report.result(query)
        assertEquals(
            4L, (fact.candidates().single().value() as FactValue.OffsetValue).value().toBits())
        val reportLocation =
            assertInstanceOf(
                EvidenceLocation.ArtifactByteRange::class.java,
                fact.candidates().single().evidence().single().location())
        assertEquals(expectedRecordOffset, reportLocation.offset().toBits())
        assertEquals(FactState.VALUE, fact.state())
        assertTrue(fact.complete())
        assertTrue(fact.usable())
        assertEquals(
            4L, (fact.candidates().single().value() as FactValue.OffsetValue).value().toBits())
        assertEquals(
            expectedRecordOffset,
            fact.candidates().single().evidence().single().location().let {
                (it as EvidenceLocation.ArtifactByteRange).offset().toBits()
            })
    }

    /** Verifies that compact materials build typed layout past former depth. */
    @Test
    fun compactMaterialsBuildTypedLayoutPastFormerDepth() {
        val bytes = layoutBtf(65, 1)
        val request = AnalysisRequest(listOf(FactQuery.structLayout("root", policy)))
        val outcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(rawMaterial(bytes))))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        var layout =
            (report.result(request.queries().single()).candidates().single().value()
                    as FactValue.StructLayoutValue)
                .layout()
        var depth = 1
        while (layout.members().size == 1 &&
            layout.members().single().type() is LayoutType.StructType) {
            layout = layout.members().single().type() as LayoutType.StructType
            depth++
        }
        assertEquals(65, depth)
        assertEquals(1, layout.members().size)
        assertTrue(report.result(request.queries().single()).usable())
    }

    /**
     * Verifies that analyzer carries sixty five thousand unique BTF queries through static data.
     */
    @Test
    fun analyzerCarriesSixtyFiveThousandUniqueBtfQueriesThroughStaticData() {
        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val queries = ArrayList<FactQuery<*>>(65_540)
        repeat(65_537) { index -> queries += FactQuery.typeSize("foo.$index", policy) }
        val objectQuery = FactQuery.initializedObject("init_small", "foo", policy)
        queries += objectQuery
        queries += FactQuery.structLayout(objectQuery.scope(), objectQuery.typeName(), policy)
        queries +=
            FactQuery.symbol(
                objectQuery.scope(), objectQuery.symbolName(), AddressSpace.TEXT_RELATIVE, policy)
        val request = AnalysisRequest(queries)
        val bytes = TestFixtures.btf()
        val material = rawMaterial(bytes)
        val btfInput = BtfInput.Materials(listOf(material))
        val systemMap =
            TestFixtures.source(
                "ffffffc000000000 T _text\nffffffc000000040 T init_small\n"
                    .toByteArray(Charsets.US_ASCII))

        val directOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, btfInput)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome)
        val direct = (directOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(1, direct.sources().size)
        assertEquals(FactState.NO_CANDIDATE, direct.result(queries.first()).state())
        assertEquals(FactState.NO_CANDIDATE, direct.result(queries[65_536]).state())

        val image = syntheticBootImage()
        val analyzedOutcome =
            PreparedAnalyzerTestSupport.analyze(
                request,
                listOf(
                    TestSources.inputRawBtf(TestFixtures.source(bytes), BtfTarget.AARCH64_LE),
                    TestSources.inputSystemMap(systemMap),
                    TestSources.inputAndroidBoot(
                        TestFixtures.source(image), BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                emptyList())
        assertInstanceOf(ExtractionOutcome.Completed::class.java, analyzedOutcome)
        val analyzed = (analyzedOutcome as ExtractionOutcome.Completed<CombinedFactReport>).report()
        val btfCall = analyzed.attempts().first { it.kind() == ProviderKind.BTF }
        val staticCall = analyzed.attempts().single { it.kind() == ProviderKind.STATIC_DATA }
        val btfSource = analyzed.sources().single { it.providerAttempt() === btfCall }
        val staticSource = analyzed.sources().single { it.providerAttempt() === staticCall }
        assertEquals(SourceState.READY, btfSource.state())
        // This Image has no kallsyms table. Its absence is not a competing Symbol search;
        // the independent System.map dependency remains complete and permits the read.
        assertEquals(SourceState.READY, staticSource.state())
        assertEquals("provider.completed", staticSource.reason().value())
        assertEquals(FactState.PARTIAL, analyzed.result(queries.first()).state())
        assertEquals(FactState.PARTIAL, analyzed.result(queries[65_536]).state())
        val objectResult = analyzed.result(objectQuery)
        assertEquals(FactState.VALUE, objectResult.state())
        assertTrue(objectResult.complete())
        assertTrue(objectResult.usable())
        val layoutQuery =
            FactQuery.structLayout(objectQuery.scope(), objectQuery.typeName(), policy)
        val symbolQuery =
            FactQuery.symbol(
                objectQuery.scope(), objectQuery.symbolName(), AddressSpace.TEXT_RELATIVE, policy)
        val layoutSupport =
            objectResult.supportingFacts().single { it.query() == layoutQuery }.result()
        val symbolSupport =
            objectResult.supportingFacts().single { it.query() == symbolQuery }.result()
        assertEquals(FactState.VALUE, layoutSupport.state())
        assertTrue(layoutSupport.complete())
        assertTrue(layoutSupport.usable())
        assertEquals(FactState.VALUE, symbolSupport.state())
        assertTrue(symbolSupport.complete())
        assertTrue(symbolSupport.usable())
        assertTrue(
            symbolSupport.candidates().single().evidence().all {
                it.source().sourceKind() == SourceKind.SYSTEM_MAP
            })
        assertTrue(
            symbolSupport.attempts().any {
                it is FactAttempt.FromSource && it.source().state() == SourceState.SYMBOL_ABSENT
            })
        assertEquals(1, symbolSupport.candidates().size)
        assertEquals(
            listOf(
                FactQuery.structLayout(objectQuery.scope(), objectQuery.typeName(), policy),
                FactQuery.symbol(
                    objectQuery.scope(),
                    objectQuery.symbolName(),
                    AddressSpace.TEXT_RELATIVE,
                    policy)),
            objectResult.supportingFacts().map { it.query() })
        assertEquals(1, objectResult.candidates().size)
        val objectValue =
            objectResult.candidates().single().value() as FactValue.InitializedObjectValue
        assertEquals("init_small", objectValue.symbolName())
        assertEquals("foo", objectValue.typeName())
        assertEquals(64L, objectValue.textRelativeOffset().toBits())
        assertTrue(
            objectResult.candidates().single().evidence().all {
                it.providerKind() == ProviderKind.STATIC_DATA
            })
        val directMiss = direct.result(queries[65_536])
        val analyzedMiss = analyzed.result(queries[65_536])
        assertEquals(FactState.NO_CANDIDATE, directMiss.state())
        assertEquals(FactState.PARTIAL, analyzedMiss.state())
        assertFalse(analyzedMiss.attempts().any { it.state() == FactAttempt.State.FAILED })
        // The damaged Android boot BTF occurrence remains query-local partial evidence.
        assertEquals(5, analyzed.attempts().size)
    }

    /** Verifies that duplicate layouts compare full tree and report conflict. */
    @Test
    fun duplicateLayoutsCompareFullTreeAndReportConflict() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        val different = ArrayList<KernelRecord>()
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(
                        TestFixtures.source(TestFixtures.btf(duplicate = true)),
                        BtfTarget.AARCH64_LE)),
                different::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(2, different.filterIsInstance<KernelRecord.LayoutCandidateEnd>().size)
        assertInstanceOf(
            KernelRecord.FactEnd.Conflict::class.java,
            different.filterIsInstance<KernelRecord.FactEnd>().single())

        val sameBytes = TestFixtures.btf(duplicate = true)
        ByteBuffer.wrap(sameBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(104, 32)
        val same = ArrayList<KernelRecord>()
        val sameResult =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(TestFixtures.source(sameBytes), BtfTarget.AARCH64_LE)),
                same::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, sameResult)
        assertInstanceOf(
            KernelRecord.FactEnd.Value::class.java,
            same.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    /** Verifies that kind flag separates width from precise bit offset. */
    @Test
    fun kindFlagSeparatesWidthFromPreciseBitOffset() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        val records = ArrayList<KernelRecord>()
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(
                        TestFixtures.source(TestFixtures.btf(bitfield = true)),
                        BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        val member = records.filterIsInstance<KernelRecord.LayoutMember>().single()
        assertEquals(32L, member.bitOffset().toBits())
        assertEquals(3, member.bitWidth())
        assertInstanceOf(
            KernelRecord.FactEnd.Value::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    /** Verifies that deeply nested and wide layouts stream past old object limits. */
    @Test
    fun deeplyNestedAndWideLayoutsStreamPastOldObjectLimits() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("root", policy)))
        for ((bytes, expectedMembers) in
            listOf(layoutBtf(65, 1) to 65, layoutBtf(1, 5_000) to 5_000)) {
            var members = 0
            var largestRead = 0
            var heapHighWater = 0L
            var scratchHighWater = 0L
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the fixture source size in bytes. */
                    override fun size() = bytes.size.toLong()

                    /**
                     * Returns the requested fixture byte range or reports the configured source
                     * fault.
                     */
                    override fun readFully(offset: Long, length: Int): ByteBuffer {
                        largestRead = maxOf(largestRead, length)
                        return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }

                    /** Closes the fixture source. */
                    override fun close() {}
                }
            }
            var terminal: KernelRecord.FactEnd? = null
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(source, BtfTarget.AARCH64_LE))) {
                        if (it is KernelRecord.LayoutMember) {
                            members++
                            if (members % 1024 == 0) {
                                val runtime = Runtime.getRuntime()
                                heapHighWater =
                                    maxOf(
                                        heapHighWater, runtime.totalMemory() - runtime.freeMemory())
                                Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { dirs
                                    ->
                                    scratchHighWater =
                                        maxOf(
                                            scratchHighWater,
                                            dirs
                                                .filter { path ->
                                                    path.fileName
                                                        .toString()
                                                        .startsWith("kse-layout-")
                                                }
                                                .mapToLong { path ->
                                                    Files.size(path.resolve("tokens"))
                                                }
                                                .sum())
                                }
                            }
                        }
                        if (it is KernelRecord.FactEnd) terminal = it
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(expectedMembers, members)
            assertInstanceOf(KernelRecord.FactEnd.Value::class.java, terminal)
            assertTrue(largestRead in 1..KernelResource.MAX_READ_BYTES)
            if (expectedMembers >= 1024) {
                assertTrue(heapHighWater > 0)
                assertTrue(scratchHighWater > 0)
                println(
                    "KSE_E2B_JVM members=$members heap_high_water=$heapHighWater " +
                        "scratch_high_water=$scratchHighWater max_source_read=$largestRead")
            }
        }
    }

    /** Verifies that array count uses unsigned u32 without expanding elements. */
    @Test
    fun arrayCountUsesUnsignedU32WithoutExpandingElements() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("root", policy)))
        for (count in listOf(0L, 65L, 0xffff_ffffL)) {
            val shapes = ArrayList<LayoutShape>()
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(
                            TestFixtures.source(arrayLayoutBtf(count)), BtfTarget.AARCH64_LE))) {
                        if (it is KernelRecord.LayoutTypeBegin) shapes += it.shape()
                    }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(count, (shapes[1] as LayoutShape.Array).count().toBits())
            assertEquals(3, shapes.size)
        }
    }

    /** Verifies that streamed layout retains empty anonymous and cycle shapes. */
    @Test
    fun streamedLayoutRetainsEmptyAnonymousAndCycleShapes() {
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        val emptyTypes =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1)
                .putInt(4 shl 24)
                .putInt(8)
                .array()
        val empty = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(
                        TestFixtures.source(
                            btfWithTypes(emptyTypes, byteArrayOf(0) + "foo\u0000".toByteArray())),
                        BtfTarget.AARCH64_LE)),
                empty::add))
        assertEquals(
            0,
            (empty.filterIsInstance<KernelRecord.LayoutTypeBegin>().single().shape()
                    as LayoutShape.Struct)
                .memberCount())
        assertTrue(empty.any { it is KernelRecord.LayoutCandidateEnd })

        for ((nameOffset, reason) in listOf(9 to "btf.type_cycle", 0 to "btf.anonymous_member")) {
            val bytes = TestFixtures.btf()
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(24 + 16 + 12, nameOffset)
                putInt(24 + 16 + 16, 2)
            }
            val records = ArrayList<KernelRecord>()
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)),
                    records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(
                if (nameOffset == 0) "" else "bar",
                records.filterIsInstance<KernelRecord.LayoutMember>().single().name())
            assertEquals(
                reason,
                (records.filterIsInstance<KernelRecord.LayoutTypeBegin>().last().shape()
                        as LayoutShape.Unsupported)
                    .reason()
                    .value())
            assertInstanceOf(
                KernelRecord.FactEnd.Value::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    /** Verifies that layout read failure after begin aborts incomplete tree. */
    @Test
    fun layoutReadFailureAfterBeginAbortsIncompleteTree() {
        // The member's type is outside the retained head/tail windows when layout begins.
        // Cached names alone must not prevent this fixture from reaching a late source read.
        val bytes = layoutWithDistantMemberType(typeCount = 200_000, targetTypeId = 80_000)
        val fail = AtomicBoolean()
        val failedReads = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (fail.get()) {
                        failedReads.incrementAndGet()
                        throw IOException("late layout read")
                    }
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
        val records = ArrayList<KernelRecord>()
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE))) { record ->
                    records += record
                    if (record is KernelRecord.LayoutCandidateBegin) fail.set(true)
                }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertTrue(failedReads.get() > 0, "The fixture must inject a source read failure after begin")
        assertEquals(1, records.filterIsInstance<KernelRecord.LayoutCandidateBegin>().size)
        assertEquals(0, records.filterIsInstance<KernelRecord.LayoutCandidateEnd>().size)
        assertEquals(1, records.filterIsInstance<KernelRecord.LayoutCandidateAbort>().size)
        assertEquals(
            SourceState.READ_FAILED,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertInstanceOf(
            KernelRecord.FactEnd.Unavailable::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    /** Verifies that layout comparison scratch faults are typed and cleaned. */
    @Test
    fun layoutComparisonScratchFaultsAreTypedAndCleaned() {
        /** Lists scratch directories created by the layout-comparison scan fixture. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-layout-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val request = AnalysisRequest(listOf(FactQuery.structLayout("foo", policy)))
        for (stage in listOf("create", "write", "read", "delete")) {
            val closes = AtomicInteger()
            val faults =
                object : LayoutTokenStore.Faults {
                    /** Injects the configured fault before scratch creation. */
                    override fun beforeCreate() {
                        if (stage == "create") throw IOException("create")
                    }

                    /** Injects the configured fault before scratch data is written. */
                    override fun beforeWrite() {
                        if (stage == "write") throw IOException("write")
                    }

                    /** Injects the configured fault before scratch data is read. */
                    override fun beforeRead() {
                        if (stage == "read") throw IOException("read")
                    }

                    /** Injects the configured fault before scratch cleanup. */
                    override fun beforeDelete() {
                        if (stage == "delete") throw IOException("delete")
                    }
                }
            val result =
                BtfScanCoordinator.scanSource(
                    request,
                    TestSources.borrow(TestFixtures.source(TestFixtures.btf(duplicate = true), closes = closes)),
                    SourceKind.RAW_BTF,
                    BtfTarget.AARCH64_LE,
                    KernelRecordSink {},
                    layoutFaults = faults)
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result, stage)
            assertEquals(
                if (stage == "delete") FailureStage.CLEANUP else FailureStage.RESOURCE,
                failed.stage(),
                stage)
            assertEquals(1, closes.get(), stage)
            assertEquals(before, scratchDirs(), stage)
        }
    }

    /** Verifies that source and layout scratch cleanup both run with one cleanup terminal. */
    @Test
    fun sourceAndLayoutScratchCleanupBothRunWithOneCleanupTerminal() {
        /** Lists scratch directories created by the cleanup-order test. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-layout-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val bytes = TestFixtures.btf()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                    throw IOException("source close")
                }
            }
        }
        val deletes = AtomicInteger()
        val result =
            BtfScanCoordinator.scanSource(
                AnalysisRequest(listOf(FactQuery.structLayout("foo", policy))),
                TestSources.borrow(source),
                SourceKind.RAW_BTF,
                BtfTarget.AARCH64_LE,
                KernelRecordSink {},
                layoutFaults =
                    object : LayoutTokenStore.Faults {
                        /** Injects the configured fault before scratch cleanup. */
                        override fun beforeDelete() {
                            deletes.incrementAndGet()
                            throw IOException("scratch delete")
                        }
                    })
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
        assertEquals(FailureStage.CLEANUP, failed.stage())
        assertEquals(1, closes.get())
        assertEquals(1, deletes.get())
        assertEquals(before, scratchDirs())
    }

    /** Builds a BTF layout fixture with the requested nesting depth and member count. */
    private fun layoutBtf(depth: Int, members: Int): ByteArray {
        val typeBytes =
            ByteBuffer.allocate(depth * 24 + (members - 1) * 12 + 16).order(ByteOrder.LITTLE_ENDIAN)
        for (id in 1..depth) {
            val count = if (id == depth) members else 1
            typeBytes.putInt(if (id == 1) 1 else 11).putInt((4 shl 24) or count).putInt(8)
            repeat(count) {
                typeBytes.putInt(6).putInt(if (id == depth) depth + 1 else id + 1).putInt(it * 8)
            }
        }
        typeBytes.putInt(16).putInt(1 shl 24).putInt(4).putInt(32)
        return btfWithTypes(
            typeBytes.array().copyOf(typeBytes.position()),
            byteArrayOf(0) + "root\u0000next\u0000node\u0000int\u0000".toByteArray())
    }

    /** Builds a BTF array-layout fixture with the requested element count. */
    private fun arrayLayoutBtf(count: Long): ByteArray {
        val types = ByteBuffer.allocate(24 + 24 + 16).order(ByteOrder.LITTLE_ENDIAN)
        types.putInt(1).putInt((4 shl 24) or 1).putInt(8).putInt(6).putInt(2).putInt(0)
        types.putInt(0).putInt(3 shl 24).putInt(0).putInt(3).putInt(3).putInt(count.toInt())
        types.putInt(11).putInt(1 shl 24).putInt(4).putInt(32)
        return btfWithTypes(
            types.array(), byteArrayOf(0) + "root\u0000item\u0000int\u0000".toByteArray())
    }

    /** Combines type and string sections into a BTF byte fixture. */
    private fun btfWithTypes(types: ByteArray, names: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header
            .putShort(0xeb9f.toShort())
            .put(1)
            .put(0)
            .putInt(24)
            .putInt(0)
            .putInt(types.size)
            .putInt(types.size)
            .putInt(names.size)
        return header.array() + types + names
    }

    /** Wraps raw bytes as BTF material for scan tests. */
    private fun rawMaterial(bytes: ByteArray): BtfMaterial =
        BtfMaterial(
            SourceKind.RAW_BTF,
            DetectedFormat.RAW_BTF,
            BtfTarget.AARCH64_LE,
            SourceState.READY,
            StableCode("btf.ready"),
            UInt64.fromBits(bytes.size.toLong()),
            emptyList(),
            TestSources.tableBytes(ByteBuffer.wrap(bytes)))

    /** Builds a BTF fixture containing integer types and an optional distinct final name. */
    private fun intTypesBtf(count: Int, repeatedName: String, lastName: String? = null): ByteArray {
        require(count > 0)
        val names =
            byteArrayOf(0) + "filler\u0000target\u0000foo\u0000".toByteArray(Charsets.US_ASCII)
        val offsets = mapOf("filler" to 1, "target" to 8, "foo" to 15)
        val types =
            ByteBuffer.allocate(Math.multiplyExact(count, 16)).order(ByteOrder.LITTLE_ENDIAN)
        repeat(count) { index ->
            val name = if (index == count - 1 && lastName != null) lastName else repeatedName
            types.putInt(offsets.getValue(name)).putInt(1 shl 24).putInt(4).putInt(32)
        }
        return btfWithTypes(types.array(), names)
    }

    /**
     * Creates a virtual BTF source with a type table and string-table tail of the requested sizes.
     */
    private fun virtualTailBtf(typeCount: Int, stringBytes: Int): ArtifactSource {
        require(typeCount > 0 && stringBytes >= 10)
        val typeLength = typeCount.toLong() * 16L
        val size = 24L + typeLength + stringBytes
        val targetNameOffset = stringBytes - 7
        val header =
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply {
                    putShort(0xeb9f.toShort()).put(1).put(0)
                    putInt(24)
                        .putInt(0)
                        .putInt(typeLength.toInt())
                        .putInt(typeLength.toInt())
                        .putInt(stringBytes)
                }
                .array()
        val ordinaryType =
            ByteBuffer.allocate(16)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply { putInt(1).putInt(1 shl 24).putInt(4).putInt(32) }
                .array()
        val targetType =
            ByteBuffer.allocate(16)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply { putInt(targetNameOffset).putInt(1 shl 24).putInt(4).putInt(32) }
                .array()
        val targetString = "target\u0000".toByteArray(Charsets.US_ASCII)
        return ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = size

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    require(offset >= 0 && length > 0 && offset <= size - length)
                    val bytes = ByteArray(length)
                    for (index in bytes.indices) {
                        val position = offset + index
                        bytes[index] =
                            when {
                                position < 24L -> header[position.toInt()]
                                position < 24L + typeLength -> {
                                    val relative = position - 24L
                                    val record = (relative / 16L).toInt()
                                    val within = (relative % 16L).toInt()
                                    val type =
                                        if (record == typeCount - 1) targetType else ordinaryType
                                    type[within]
                                }

                                position == 24L + typeLength + 1L -> 'f'.code.toByte()
                                position == 24L + typeLength + 2L -> 0.toByte()
                                position >= size - 7L ->
                                    targetString[(position - (size - 7L)).toInt()]
                                else -> 0.toByte()
                            }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() = Unit
            }
        }
    }

    /** Builds a synthetic boot image containing the test BTF payload. */
    private fun syntheticBootImage(): ByteArray {
        val image = ByteArray(256)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.size.toLong())
        val boot = ByteArray(4096 + image.size)
        "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(boot)
        ByteBuffer.wrap(boot)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(8, image.size)
            .putInt(20, 1580)
            .putInt(40, 4)
        TestFixtures.btf().copyOf(12).copyInto(image, 200)
        image.copyInto(boot, 4096)
        return boot
    }

    /** Verifies that bitfield failure does not commit other facts. */
    @Test
    fun bitfieldFailureDoesNotCommitOtherFacts() {
        val source = TestFixtures.source(TestFixtures.btf(bitfield = true))
        val request =
            AnalysisRequest(
                listOf(
                    FactQuery.memberOffset("foo", listOf("bar"), policy),
                    FactQuery.typeSize("foo", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(
            KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().first())
        assertInstanceOf(
            KernelRecord.FactEnd.Value::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().last())
    }

    /** Verifies that raw input over old string and type limits uses bounded reads. */
    @Test
    fun rawInputOverOldStringAndTypeLimitsUsesBoundedReads() {
        val request = AnalysisRequest(listOf(FactQuery.typeSize("no_such_type", policy)))
        val cases = listOf(virtualBtf(1, 129 * 1024 * 1024), virtualBtf(1_000_001, 5))
        for ((index, source) in cases.withIndex()) {
            val metrics = BtfScanMetrics()
            val records = ArrayList<KernelRecord>()
            val outcome =
                BtfScanCoordinator.scan(
                    request,
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE),
                    KernelRecordSink(records::add),
                    metrics)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(
                SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertInstanceOf(
                KernelRecord.FactEnd.Missing::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
            assertTrue(metrics.maxReadBytes in 1..KernelResource.MAX_READ_BYTES)
            assertTrue(metrics.maxCachedBytes in 1..KernelResource.MAX_READ_BYTES)
            assertTrue(metrics.maxCheckpointPages >= 1)
            assertEquals(3, metrics.completeTypePasses)
            assertTrue(metrics.heapHighWaterBytes > 0)
            println(
                "KSE_E1_JVM case=$index heap_high_water=${metrics.heapHighWaterBytes} " +
                    "cached_bytes=${metrics.maxCachedBytes} " +
                    "checkpoint_pages=${metrics.maxCheckpointPages} type_passes=${metrics.completeTypePasses}")
        }
    }

    /** Verifies that real raw BTF scans match compact provider values. */
    @Test
    fun realRawBtfScansMatchCompactProviderValues() {
        /** Describes the expected variable layout values for a BTF scan case. */
        data class Case(
            val variable: String,
            val offset: Long,
            val length: Long,
            val size: Long,
            val member: Long?
        )

        val cases =
            listOf(
                Case("KSE_TEST_BOOT_IMAGE", 36_569_676L, 5_788_519L, 4_608L, 1_312L),
                Case("KSE_TEST_ELF_VMLINUX", 23_548_552L, 5_870_685L, 4_800L, 1_440L),
                Case("KSE_TEST_LIVE_BTF_FILE", 0L, 5_731_074L, -1L, null))
        assumeTrue(cases.all { System.getenv(it.variable) != null })
        for (case in cases) {
            val path = Path.of(System.getenv(case.variable))
            assertTrue(Files.isRegularFile(path), case.variable)
            val request =
                AnalysisRequest(
                    listOf(
                        FactQuery.typeSize("task_struct", policy),
                        FactQuery.memberOffset("task_struct", listOf("mm"), policy)))
            val source = fileSource(path, case.offset, case.length)
            val input = TestSources.rawInput(source, BtfTarget.AARCH64_LE)
            val records = ArrayList<KernelRecord>()
            val scanned =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        input),
                    records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, scanned)
            assertEquals(
                SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            val values =
                records.filterIsInstance<KernelRecord.ScalarCandidate>().associate {
                    it.query() to (it.value() as FactValue.OffsetValue).value().toBits()
                }
            assertEquals(request.queries().toSet(), values.keys)
            if (case.size > 0) assertEquals(case.size, values[request.queries()[0]])
            if (case.member != null) assertEquals(case.member, values[request.queries()[1]])
            assertTrue(
                records.filterIsInstance<KernelRecord.FactEnd>().all {
                    it is KernelRecord.FactEnd.Value
                })
            val extracted =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                            .extract(request, input))
                    .report() as ProviderFactReport
            for (query in request.queries()) {
                val result = extracted.result(query)
                assertTrue(result.usable())
                assertEquals(
                    values[query],
                    (result.candidates().single().value() as FactValue.OffsetValue)
                        .value()
                        .toBits())
            }
        }
    }

    /** Verifies that sink failure and cleanup failure close lease once. */
    @Test
    fun sinkFailureAndCleanupFailureCloseLeaseOnce() {
        val request = AnalysisRequest(listOf(FactQuery.typeSize("foo", policy)))
        val closes = AtomicInteger()
        val source = ArtifactSource {
            val bytes = TestFixtures.btf()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = bytes.size.toLong()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                    throw IOException("close failed")
                }
            }
        }
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                {
                    if (it is KernelRecord.ScalarCandidate)
                        throw IllegalStateException("sink failed")
                })
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
        assertEquals(FailureStage.CLEANUP, failed.stage())
        assertEquals(1, closes.get())
    }

    /** Verifies that interrupted caller does not open raw source. */
    @Test
    fun interruptedCallerDoesNotOpenRawSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        val request = AnalysisRequest(listOf(FactQuery.typeSize("foo", policy)))
        Thread.currentThread().interrupt()
        try {
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                    { throw AssertionError("No record expected") })
            assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
            assertEquals(0, opens.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies that checkpoint page boundary follows valid type count. */
    @Test
    fun checkpointPageBoundaryFollowsValidTypeCount() {
        val request = AnalysisRequest(listOf(FactQuery.typeSize("absent", policy)))
        for ((count, pages) in listOf(131_072 to 1, 131_073 to 2)) {
            val metrics = BtfScanMetrics()
            val records = ArrayList<KernelRecord>()
            val result =
                BtfScanCoordinator.scan(
                    request,
                    TestSources.rawInput(virtualBtf(count, 5), BtfTarget.AARCH64_LE),
                    KernelRecordSink(records::add),
                    metrics)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(pages, metrics.maxCheckpointPages)
            assertInstanceOf(
                KernelRecord.FactEnd.Missing::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    /** Verifies that checkpoint plan uses checked u32 boundary. */
    @Test
    fun checkpointPlanUsesCheckedU32Boundary() {
        val lastTypeInPage = 2_730L * 1_024 * 128
        assertEquals(2_730, BtfIndex.checkpointPageCount(lastTypeInPage * 12))
        assertEquals(2_731, BtfIndex.checkpointPageCount((lastTypeInPage + 1) * 12))
        assertEquals(2_731, BtfIndex.checkpointPageCount(0xffff_ffffL))
        assertThrows(BtfProblem::class.java) { BtfIndex.checkpointPageCount(0x1_0000_0000L) }
    }

    /** Verifies that member path deeper than old sixty four level ceiling is found. */
    @Test
    fun memberPathDeeperThanOldSixtyFourLevelCeilingIsFound() {
        val strings = byteArrayOf(0) + "deep\u0000next\u0000leaf\u0000".toByteArray()
        val typeLength = 66 * 24 + 16
        val data =
            ByteBuffer.allocate(24 + typeLength + strings.size).order(ByteOrder.LITTLE_ENDIAN)
        data.putShort(0xeb9f.toShort()).put(1).put(0)
        data.putInt(24).putInt(0).putInt(typeLength).putInt(typeLength).putInt(strings.size)
        for (index in 0..65) {
            data.putInt(if (index == 0) 1 else 0).putInt((4 shl 24) or 1).putInt(8)
            data
                .putInt(if (index == 65) 11 else 6)
                .putInt(if (index == 65) 67 else index + 2)
                .putInt(0)
        }
        data.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
        data.put(strings)
        val request =
            AnalysisRequest(
                listOf(FactQuery.memberOffset("deep", List(65) { "next" } + "leaf", policy)))
        val metrics = BtfScanMetrics()
        val records = ArrayList<KernelRecord>()
        val result =
            BtfScanCoordinator.scan(
                request,
                TestSources.rawInput(TestFixtures.source(data.array()), BtfTarget.AARCH64_LE),
                KernelRecordSink(records::add),
                metrics)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(
            0L,
            (records.filterIsInstance<KernelRecord.ScalarCandidate>().single().value()
                    as FactValue.OffsetValue)
                .value()
                .toBits())
        assertTrue(metrics.maxPathFrames > 64)
    }

    /** Verifies that late read failure invalidates earlier tentative candidate. */
    @Test
    fun lateReadFailureInvalidatesEarlierTentativeCandidate() {
        val failReads = AtomicBoolean()
        val closes = AtomicInteger()
        val underlying = virtualBtf(100_000, 5)
        val source = ArtifactSource {
            val lease = underlying.openRead()
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = lease.size()

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (failReads.get()) throw IOException("late read failed")
                    return lease.readFully(offset, length)
                }

                /** Closes the fixture source. */
                override fun close() {
                    closes.incrementAndGet()
                    lease.close()
                }
            }
        }
        var candidateCount = 0
        var sourceState: SourceState? = null
        var providerState: ProviderTerminalState? = null
        var factEnd: KernelRecord.FactEnd? = null
        val request = AnalysisRequest(listOf(FactQuery.typeSize("int", policy)))
        val outcome =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                { record ->
                    when (record) {
                        is KernelRecord.ScalarCandidate -> {
                            candidateCount++
                            failReads.set(true)
                        }

                        is KernelRecord.SourceEnd -> sourceState = record.state()
                        is KernelRecord.ProviderEnd -> providerState = record.terminal()
                        is KernelRecord.FactEnd -> factEnd = record
                        else -> Unit
                    }
                })
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertTrue(candidateCount > 0)
        assertEquals(SourceState.READ_FAILED, sourceState)
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, providerState)
        assertInstanceOf(KernelRecord.FactEnd.Unavailable::class.java, factEnd)
        assertEquals(1, closes.get())
    }

    /** Verifies that bad later duplicate type invalidates earlier candidate. */
    @Test
    fun badLaterDuplicateTypeInvalidatesEarlierCandidate() {
        val bytes = TestFixtures.btf(duplicate = true)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(88, (4 shl 24) or 1 or Int.MIN_VALUE)
            putInt(104, (3 shl 24) or 64)
        }
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", listOf("bar"), policy)))
        val records = ArrayList<KernelRecord>()
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(1, records.filterIsInstance<KernelRecord.ScalarCandidate>().size)
        assertEquals(
            KernelRecord.SourceProbeState.State.FAILED,
            records.filterIsInstance<KernelRecord.SourceProbeState>().single().state())
        assertEquals(
            "btf.member_offset",
            records
                .filterIsInstance<KernelRecord.SourceProbeState>()
                .single()
                .method()
                .recipeCode()
                .value())
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(
            KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    /** Verifies that empty and truncated headers have distinct typed terminals. */
    @Test
    fun emptyAndTruncatedHeadersHaveDistinctTypedTerminals() {
        val request = AnalysisRequest(listOf(FactQuery.typeSize("foo", policy)))
        val oversized =
            TestFixtures.btf().copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(20, Int.MAX_VALUE)
            }
        val undersizedTypeSections =
            listOf(1, 8, 11).map { length ->
                ByteBuffer.allocate(25 + length)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(0xeb9f.toShort())
                    .put(1)
                    .put(0)
                    .putInt(24)
                    .putInt(0)
                    .putInt(length)
                    .putInt(length)
                    .putInt(1)
                    .put(ByteArray(length))
                    .put(0)
                    .array()
            }
        for ((bytes, expected) in
            listOf(
                ByteArray(0) to SourceState.EMPTY,
                byteArrayOf(0x9f.toByte()) to SourceState.BTF_CORRUPT,
                TestFixtures.btf().copyOf(12) to SourceState.BTF_CORRUPT,
                TestFixtures.btf().copyOf(23) to SourceState.BTF_CORRUPT,
                ByteArray(24) to SourceState.BTF_CORRUPT,
                oversized to SourceState.BTF_CORRUPT) +
                undersizedTypeSections.map { it to SourceState.BTF_CORRUPT }) {
            val records = ArrayList<KernelRecord>()
            val outcome =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)),
                    records::add)
            val summary =
                assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome).report()
                    as AnalysisSummary
            assertEquals(mapOf(expected to 1L), summary.sourceCounts())
            assertEquals(
                expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            if (expected == SourceState.BTF_CORRUPT) {
                assertEquals(
                    ProviderTerminalState.COMPLETED,
                    records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
                assertInstanceOf(
                    KernelRecord.FactEnd.Partial::class.java,
                    records.filterIsInstance<KernelRecord.FactEnd>().single())
                val damage =
                    records
                        .filterIsInstance<KernelRecord.SourceEnd>()
                        .single()
                        .damageObservations()
                        .single()
                assertTrue(
                    (damage.checkedRanges() + damage.unknownRanges()).all { range ->
                        range.logicalRange().endExclusive().toBits() <= bytes.size.toLong()
                    })
                assertFalse(
                    damage.checkedRanges().any { checked ->
                        damage.unknownRanges().any { unknown ->
                            checked.logicalRange().start().toBits() <
                                unknown.logicalRange().endExclusive().toBits() &&
                                unknown.logicalRange().start().toBits() <
                                    checked.logicalRange().endExclusive().toBits()
                        }
                    })
                if (bytes.size < 24) {
                    assertTrue(damage.checkedRanges().isEmpty())
                    assertEquals(
                        listOf(0L to bytes.size.toLong()),
                        damage.unknownRanges().map {
                            it.logicalRange().start().toBits() to
                                it.logicalRange().endExclusive().toBits()
                        })
                } else if (bytes.size == 24 && bytes.all { it == 0.toByte() }) {
                    assertEquals(
                        listOf(0L to 1L),
                        damage.checkedRanges().map {
                            it.logicalRange().start().toBits() to
                                it.logicalRange().endExclusive().toBits()
                        })
                }
            }
            if (expected == SourceState.EMPTY) {
                assertInstanceOf(
                    KernelRecord.FactEnd.Unavailable::class.java,
                    records.filterIsInstance<KernelRecord.FactEnd>().single())
            }
        }
    }

    /** Verifies that raw open failures are unavailable with typed source state. */
    @Test
    fun rawOpenFailuresAreUnavailableWithTypedSourceState() {
        val request = AnalysisRequest(listOf(FactQuery.typeSize("foo", policy)))
        for ((source, expected) in
            listOf(
                ArtifactSource { throw IOException("open failed") } to SourceState.READ_FAILED,
                ArtifactSource { throw AccessDeniedException("denied") } to SourceState.DENIED)) {
            val records = ArrayList<KernelRecord>()
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                    records::add)
            val summary =
                assertInstanceOf(ExtractionOutcome.Completed::class.java, result).report()
                    as AnalysisSummary
            assertEquals(mapOf(expected to 1L), summary.sourceCounts())
            assertEquals(
                expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.NOT_APPLICABLE,
                records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertInstanceOf(
                KernelRecord.FactEnd.Unavailable::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    /** Verifies that synthetic stream summary counts distinct source states independently. */
    @Test
    fun syntheticStreamSummaryCountsDistinctSourceStatesIndependently() {
        val query = FactQuery.typeSize("foo", policy)
        val request = AnalysisRequest(listOf(query))
        val input = BtfInput.Materials(listOf(rawMaterial(TestFixtures.btf())))
        val delegate = io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
        val producer =
            (delegate.extract(request, input) as ExtractionOutcome.Completed<ProviderFactReport>)
                .report()
                .producer()
        val good = KernelRecord.SourceRef(0, 0)
        val damaged = KernelRecord.SourceRef(0, 1)
        // Synthetic protocol accounting only; this does not exercise parser recovery from a
        // READY BTF occurrence followed by a corrupt BTF occurrence.
        val provider =
            object : KernelStreamingProvider<BtfInput.Materials> {
                /** Returns the synthetic provider kind. */
                override fun kind() = ProviderKind.BTF

                /** Reports whether the delegate supports the query for material input. */
                override fun supports(query: FactQuery<*>, input: BtfInput.Materials) = true

                /** Delegates material extraction to the wrapped provider. */
                override fun extract(request: AnalysisRequest, input: BtfInput.Materials) =
                    delegate.extract(request, input)

                /** Delegates material scanning and forwards emitted records to the sink. */
                override fun scan(
                    request: AnalysisRequest,
                    input: BtfInput.Materials,
                    sink: KernelRecordSink
                ): ExtractionOutcome<AnalysisSummary> {
                    var count = 0L
                    /** Forwards one record to the test sink. */
                    fun emit(record: KernelRecord) {
                        sink.accept(record)
                        count++
                    }
                    emit(KernelRecord.ProviderBegin(0, ProviderKind.BTF))
                    emit(KernelRecord.SourceBegin(good, SourceKind.ARM64_IMAGE))
                    emit(
                        KernelRecord.SourceEnd(
                            good,
                            DetectedFormat.ARM64_IMAGE,
                            SourceState.READY,
                            UInt64.fromBits(128),
                            emptyList(),
                            StableCode("provider.completed")))
                    emit(KernelRecord.SourceBegin(damaged, SourceKind.ARM64_IMAGE))
                    emit(
                        KernelRecord.SourceEnd(
                            damaged,
                            DetectedFormat.ARM64_IMAGE,
                            SourceState.BTF_CORRUPT,
                            UInt64.fromBits(64),
                            emptyList(),
                            StableCode("btf.malformed")))
                    emit(
                        KernelRecord.ProviderEnd(
                            0, ProviderTerminalState.FAILED, StableCode("btf.malformed")))
                    emit(KernelRecord.FactEnd.Failed(0, query))
                    val summary =
                        AnalysisSummary(
                            producer,
                            listOf(
                                ProviderSummary(
                                    ProviderKind.BTF,
                                    ProviderTerminalState.FAILED,
                                    StableCode("btf.malformed"))),
                            mapOf(SourceState.READY to 1L, SourceState.BTF_CORRUPT to 1L),
                            count,
                            false)
                    return ExtractionOutcome.Completed(summary)
                }
            }
        val records = ArrayList<KernelRecord>()
        val result = KernelExtractors.scan(request, ProviderCall(provider, input), records::add)
        val summary =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result).report()
                as AnalysisSummary
        assertEquals(
            mapOf(SourceState.READY to 1L, SourceState.BTF_CORRUPT to 1L), summary.sourceCounts())
        assertEquals(2, records.filterIsInstance<KernelRecord.SourceEnd>().size)
    }

    /** Verifies that duplicate same value keeps first winner and third distinct value conflicts. */
    @Test
    fun duplicateSameValueKeepsFirstWinnerAndThirdDistinctValueConflicts() {
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", listOf("bar"), policy)))
        for ((offsets, expected) in
            listOf(
                listOf(32, 32) to KernelRecord.FactEnd.Value::class.java,
                listOf(32, 32, 64, 96) to KernelRecord.FactEnd.Conflict::class.java)) {
            val strings = byteArrayOf(0) + "foo\u0000bar\u0000".toByteArray()
            val typeLength = 16 + offsets.size * 24
            val buffer =
                ByteBuffer.allocate(24 + typeLength + strings.size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putShort(0xeb9f.toShort()).put(1).put(0)
            buffer.putInt(24).putInt(0).putInt(typeLength).putInt(typeLength).putInt(strings.size)
            buffer.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
            for (offset in offsets) {
                buffer.putInt(1).putInt((4 shl 24) or 1).putInt(16)
                buffer.putInt(5).putInt(1).putInt(offset)
            }
            buffer.put(strings)
            val records = ArrayList<KernelRecord>()
            val result =
                KernelExtractors.scan(
                    request,
                    ProviderCall(
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                        TestSources.rawInput(TestFixtures.source(buffer.array()), BtfTarget.AARCH64_LE)),
                    records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            val candidates = records.filterIsInstance<KernelRecord.ScalarCandidate>()
            assertEquals(
                offsets.map { it / 8L },
                candidates.map { (it.value() as FactValue.OffsetValue).value().toBits() })
            val terminal = records.filterIsInstance<KernelRecord.FactEnd>().single()
            assertInstanceOf(expected, terminal)
            if (terminal is KernelRecord.FactEnd.Value)
                assertEquals(candidates.first().candidate(), terminal.winner())
        }
    }

    /** Verifies that anonymous struct cycle fails only its probe. */
    @Test
    fun anonymousStructCycleFailsOnlyItsProbe() {
        val strings = byteArrayOf(0) + "foo\u0000leaf\u0000".toByteArray()
        val buffer = ByteBuffer.allocate(24 + 24 + strings.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0xeb9f.toShort()).put(1).put(0)
        buffer.putInt(24).putInt(0).putInt(24).putInt(24).putInt(strings.size)
        buffer.putInt(1).putInt((4 shl 24) or 1).putInt(8)
        buffer.putInt(0).putInt(1).putInt(0)
        buffer.put(strings)
        val request = AnalysisRequest(listOf(FactQuery.memberOffset("foo", listOf("leaf"), policy)))
        val records = ArrayList<KernelRecord>()
        val result =
            KernelExtractors.scan(
                request,
                ProviderCall(
                    io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider(),
                    TestSources.rawInput(TestFixtures.source(buffer.array()), BtfTarget.AARCH64_LE)),
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            KernelRecord.SourceProbeState.State.FAILED,
            records.filterIsInstance<KernelRecord.SourceProbeState>().single().state())
        assertInstanceOf(
            KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    /** Creates a file-backed source over the requested base and length. */
    private fun fileSource(path: Path, base: Long, length: Long): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            /** Returns the fixture source size in bytes. */
            override fun size() = length

            /** Returns the requested fixture byte range or reports the configured source fault. */
            override fun readFully(offset: Long, count: Int): ByteBuffer {
                val bytes = ByteArray(count)
                file.seek(base + offset)
                file.readFully(bytes)
                return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            /** Closes the fixture source. */
            override fun close() = file.close()
        }
    }

    /** Builds a BTF fixture with a target member type placed at the requested type ID. */
    private fun layoutWithDistantMemberType(typeCount: Int, targetTypeId: Int): ByteArray {
        require(targetTypeId in 2..typeCount)
        val strings = byteArrayOf(0) + "foo\u0000bar\u0000".toByteArray()
        val typeLength = 12L + 12L + (typeCount - 1L) * 12L + 4L
        val types = ByteBuffer.allocate(typeLength.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        types.putInt(1).putInt((4 shl 24) or 1).putInt(4)
        types.putInt(5).putInt(targetTypeId).putInt(0)
        for (id in 2..typeCount) {
            if (id == targetTypeId) types.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
            else types.putInt(0).putInt(2 shl 24).putInt(0)
        }
        val actualTypeLength = types.position()
        val header =
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(actualTypeLength)
                .putInt(actualTypeLength)
                .putInt(strings.size)
                .array()
        return header + types.array().copyOf(actualTypeLength) + strings
    }

    /** Creates a virtual BTF source with the requested type count and string-table size. */
    private fun virtualBtf(typeCount: Int, stringBytes: Int): ArtifactSource {
        require(stringBytes >= 5)
        val typeLength = typeCount.toLong() * 16
        val size = 24L + typeLength + stringBytes
        val header =
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply {
                    putShort(0xeb9f.toShort()).put(1).put(0)
                    putInt(24).putInt(0).putInt(typeLength.toInt())
                    putInt(typeLength.toInt()).putInt(stringBytes)
                }
                .array()
        val type =
            ByteBuffer.allocate(16)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply { putInt(1).putInt(1 shl 24).putInt(4).putInt(32) }
                .array()
        return ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fixture source size in bytes. */
                override fun size() = size

                /**
                 * Returns the requested fixture byte range or reports the configured source fault.
                 */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    val bytes = ByteArray(length)
                    for (index in bytes.indices) {
                        val at = offset + index
                        bytes[index] =
                            when {
                                at < 24 -> header[at.toInt()]
                                at < 24 + typeLength -> type[((at - 24) % 16).toInt()]
                                at in (25 + typeLength)..(28 + typeLength) ->
                                    "int\u0000".toByteArray()[((at - 25 - typeLength)).toInt()]

                                else -> 0
                            }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the fixture source. */
                override fun close() {}
            }
        }
    }
}
