/*
 * Tests BTF container scanning across direct and image sources, recovery, and scratch cleanup.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/** Checks BTF container scanning and source lifecycle across direct and compressed paths. */
internal class BtfContainerScanTest {
    private val request =
        AnalysisRequest(
            listOf(
                FactQuery.memberOffset(
                    "foo", listOf("bar"), VerificationPolicy.RequireIndependentFamilies(1)),
                FactQuery.typeSize("foo", VerificationPolicy.RequireIndependentFamilies(1))))

    /** Verifies explicit source routes share scalar results and acquire one lease. */
    @Test
    fun explicitSourceRoutesShareScalarResultsAndOneLease() {
        val mixed =
            AnalysisRequest(
                request.queries() +
                    FactQuery.structLayout("foo", VerificationPolicy.RequireIndependentFamilies(1)))
        val btf = TestFixtures.btf()
        val image = TestFixtures.image(btf)
        val gzip =
            ByteArrayOutputStream()
                .also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
                .toByteArray()
        val lz4Block =
            ByteArrayOutputStream()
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
            ByteArrayOutputStream()
                .also { output ->
                    output.write(byteArrayOf(2, 0x21, 0x4c, 0x18))
                    repeat(4) { output.write(lz4Block.size ushr (it * 8) and 255) }
                    output.write(lz4Block)
                }
                .toByteArray()
        val cases =
            listOf(
                Triple(SourceKind.SYSFS_BTF_VMLINUX, btf, DetectedFormat.RAW_BTF),
                Triple(SourceKind.ARM64_IMAGE, image, DetectedFormat.ARM64_IMAGE),
                Triple(SourceKind.ARM64_IMAGE, gzip, DetectedFormat.GZIP),
                Triple(SourceKind.ARM64_IMAGE, lz4, DetectedFormat.LZ4_LEGACY),
                Triple(
                    SourceKind.ANDROID_BOOT, TestFixtures.boot(image), DetectedFormat.ANDROID_BOOT),
                Triple(
                    SourceKind.ANDROID_BOOT, TestFixtures.boot(gzip), DetectedFormat.ANDROID_BOOT))
        for ((kind, bytes, format) in cases) {
            val opens = AtomicInteger()
            val closes = AtomicInteger()
            val records = ArrayList<KernelRecord>()
            val source = TestFixtures.source(bytes, opens, closes)
            val result =
                when (kind) {
                    SourceKind.SYSFS_BTF_VMLINUX ->
                        KernelBtfConversions.scanFromSysfsVmlinux(
                            mixed, source, BtfTarget.AARCH64_LE, records::add)

                    SourceKind.ARM64_IMAGE ->
                        KernelBtfConversions.scanFromArm64Image(
                            mixed, source, BtfTarget.AARCH64_LE, records::add)

                    SourceKind.ANDROID_BOOT ->
                        KernelBtfConversions.scanFromAndroidBoot(
                            mixed, source, BtfTarget.AARCH64_LE, records::add)

                    else -> throw AssertionError(kind)
                }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result, kind.toString())
            assertEquals(
                listOf(4L, 16L),
                records.filterIsInstance<KernelRecord.ScalarCandidate>().map {
                    (it.value() as FactValue.OffsetValue).value().toBits()
                },
                kind.toString())
            assertEquals(
                1,
                records.filterIsInstance<KernelRecord.LayoutCandidateEnd>().size,
                kind.toString())
            assertEquals(
                3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size, kind.toString())
            assertEquals(kind, records.filterIsInstance<KernelRecord.SourceBegin>().single().kind())
            val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(SourceState.READY, end.state(), kind.toString())
            assertEquals(format, end.format(), kind.toString())
            assertEquals(1, opens.get())
            assertEquals(1, closes.get())
            if (kind == SourceKind.SYSFS_BTF_VMLINUX) assertTrue(end.conversionSteps().isEmpty())
            else assertTrue(end.conversionSteps().isNotEmpty())
        }
    }

    /**
     * Verifies damaged image occurrences remain partial without poisoning a ready sibling in either
     * order.
     */
    @Test
    fun damagedImageOccurrencesArePartialAndDoNotPoisonReadySiblingInEitherOrder() {
        val good = TestFixtures.btf()
        val bad =
            good.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 0) }

        /** Builds an image containing the supplied BTF tables. */
        fun image(tables: List<ByteArray>): ByteArray {
            val size = 128 + tables.sumOf { it.size + 8 }
            return ByteArray(size).also { bytes ->
                "ARMd".toByteArray().copyInto(bytes, 56)
                var offset = 128
                for (table in tables) {
                    table.copyInto(bytes, offset)
                    offset += table.size + 8
                }
            }
        }
        for (tables in listOf(listOf(good, bad), listOf(bad, good))) {
            val records = ArrayList<KernelRecord>()
            val outcome =
                KernelBtfConversions.scanFromArm64Image(
                    request, TestFixtures.source(image(tables)), BtfTarget.AARCH64_LE, records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            val ends = records.filterIsInstance<KernelRecord.SourceEnd>()
            assertEquals(1, ends.count { it.state() == SourceState.READY })
            assertEquals(1, ends.count { it.state() == SourceState.PARTIAL })
            assertEquals(1, ends.count { it.damageObservations().isNotEmpty() })
            assertEquals(2, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        }
    }

    /** Verifies malformed envelopes skip nested fake magic and damage-only scans complete. */
    @Test
    fun malformedEnvelopeSkipsNestedFakeBtfMagicAndDamageOnlyScanCompletes() {
        val nested = TestFixtures.btf()
        val types = ByteBuffer.wrap(nested).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val stringsOffset = ByteBuffer.wrap(nested).order(ByteOrder.LITTLE_ENDIAN).getInt(16)
        val strings = nested.copyOfRange(24 + stringsOffset, nested.size)
        val outerHeader =
            nested.copyOfRange(0, 24).also {
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, nested.size)
                    .putInt(16, nested.size)
            }
        val malformedEnvelope = outerHeader + nested + strings
        malformedEnvelope[malformedEnvelope.lastIndex] = 1
        assertTrue(types > 0)
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelBtfConversions.scanFromArm64Image(
                request,
                TestFixtures.source(TestFixtures.image(malformedEnvelope)),
                BtfTarget.AARCH64_LE,
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val ends = records.filterIsInstance<KernelRecord.SourceEnd>()
        assertEquals(
            1, ends.size, "the embedded table-shaped bytes are inside one malformed envelope")
        assertEquals(SourceState.PARTIAL, ends.single().state())
        assertTrue(ends.single().damageObservations().single().checkedRanges().isNotEmpty())
        assertTrue(ends.single().damageObservations().single().unknownRanges().isNotEmpty())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
    }

    /**
     * Verifies direct image streaming emits checked recovery candidates for a partial BTF table.
     */
    @Test
    fun directImageStreamEmitsCheckedRecoveryCandidatesForPartialBtfTable() {
        val complete = TestFixtures.btf()
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val typeLength = header.getInt(12)
        val stringsOffset = header.getInt(16)
        val types = complete.copyOfRange(24, 24 + typeLength)
        val strings = complete.copyOfRange(24 + stringsOffset, complete.size)
        val damagedRecord =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .array()
        val partial =
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + damagedRecord.size)
                    .putInt(16, typeLength + damagedRecord.size)
            } + types + damagedRecord + strings
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelBtfConversions.scanFromArm64Image(
                request,
                TestFixtures.source(TestFixtures.image(partial)),
                BtfTarget.AARCH64_LE,
                records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val source = records.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.PARTIAL, source.state())
        assertEquals(1, source.damageObservations().size)
        val recovered = records.filterIsInstance<KernelRecord.RecoveryCandidate>()
        assertEquals(2, recovered.size)
        assertTrue(recovered.all { it.status() == RecoveryStatus.UNIQUENESS_UNRESOLVED })
        assertEquals(
            setOf(4L, 16L),
            recovered.map { (it.value() as FactValue.OffsetValue).value().toBits() }.toSet())
        assertEquals(2, records.filterIsInstance<KernelRecord.FactEnd.Partial>().size)
    }

    /** Verifies partial image recovery matches eager and prepared field results. */
    @Test
    fun partialImageRecoveryMatchesEagerAndPreparedFields() {
        val complete = TestFixtures.btf()
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val typeLength = header.getInt(12)
        val stringsOffset = header.getInt(16)
        val damagedRecord =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .array()
        val partial =
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + damagedRecord.size)
                    .putInt(16, typeLength + damagedRecord.size)
            } +
                complete.copyOfRange(24, 24 + typeLength) +
                damagedRecord +
                complete.copyOfRange(24 + stringsOffset, complete.size)
        val image = TestFixtures.image(partial)

        val directRecords = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromArm64Image(
                request, TestFixtures.source(image), BtfTarget.AARCH64_LE, directRecords::add))
        val directRecoveries = directRecords.filterIsInstance<KernelRecord.RecoveryCandidate>()
        assertEquals(2, directRecoveries.size)

        val converted =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    KernelBtfConversions.fromArm64Image(
                        TestFixtures.source(image), BtfTarget.AARCH64_LE))
                .material()
        val rawProvider =
            BtfEvidenceProvider.collect(
                listOf(converted),
                listOf(
                    RequestedProbe("member", ProbeSpec.BtfMemberOffset("foo", listOf("bar"))),
                    RequestedProbe("size", ProbeSpec.BtfTypeSize("foo"))),
                io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits.btf,
                OperationCheckpoint(),
                TestFixtures.producer)
        val rawRequest =
            ExtractionRequestSet(
                listOf(
                    FactRequirement(
                        "member",
                        FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                        true,
                        listOf(ProbeSpec.BtfMemberOffset("foo", listOf("bar"))),
                        emptyList(),
                        VerificationPolicy.RequireIndependentFamilies(1)),
                    FactRequirement(
                        "size",
                        FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                        true,
                        listOf(ProbeSpec.BtfTypeSize("foo")),
                        emptyList(),
                        VerificationPolicy.RequireIndependentFamilies(1))))
        assertTrue(
            ProviderReportContractValidator.valid(rawRequest, rawProvider), rawProvider.toString())
        val eagerOutcome =
            LegacyBtfTestAccess.provider().extract(request, BtfInput.Materials(listOf(converted)))
        val eager =
            assertInstanceOf(
                    ExtractionOutcome.Completed::class.java,
                    eagerOutcome,
                    if (eagerOutcome is ExtractionOutcome.Failed)
                        eagerOutcome.failure().detailCode().value()
                    else eagerOutcome.toString())
                .report() as ProviderFactReport
        assertEquals(SourceState.PARTIAL, eager.sources().single().state())

        val prepared =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(KernelSource.arm64Image(TestFixtures.source(image))))
                .resources()
        try {
            val resource = prepared.resources().single()
            val preparedRecords = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelExtractors.btf().scan(request, resource, preparedRecords::add))
            val preparedRecoveries =
                preparedRecords.filterIsInstance<KernelRecord.RecoveryCandidate>()
            assertEquals(2, preparedRecoveries.size)
            assertEquals(
                SourceState.PARTIAL,
                preparedRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())

            for ((ordinal, query) in request.queries().withIndex()) {
                val direct = directRecoveries.single { it.query() == query }
                val preparedRecovery = preparedRecoveries.single { it.query() == query }
                val eagerRecovery = eager.result(query).recoveredCandidates().single()
                assertEquals(direct.value(), eagerRecovery.value())
                assertEquals(direct.value(), preparedRecovery.value())
                assertEquals(direct.status(), eagerRecovery.evidence().status())
                assertEquals(direct.status(), preparedRecovery.status())
                val eagerLocation =
                    assertInstanceOf(
                        EvidenceLocation.ViewAndLeaf::class.java,
                        eagerRecovery.evidence().location())
                assertEquals(direct.location(), eagerLocation.viewLocation())
                val directRange = direct.location() as EvidenceLocation.ArtifactByteRange
                assertEquals(
                    EvidenceLocation.ArtifactByteRange(
                        UInt64.fromBits(128 + directRange.offset().toBits()), directRange.length()),
                    eagerLocation.leafLocation())
                assertEquals(direct.location(), preparedRecovery.location())
                assertEquals(ordinal, direct.candidate().factOrdinal())
                assertEquals(ordinal, preparedRecovery.candidate().factOrdinal())
                assertEquals(
                    direct.damage().unknownRanges().map { it.logicalRange() },
                    eagerRecovery.damage().unknownRanges().map { it.logicalRange() })
                assertTrue(
                    eagerRecovery.damage().unknownRanges().all {
                        it.sourceLocation() is EvidenceLocation.ViewAndLeaf
                    })
                assertEquals(direct.damage(), preparedRecovery.damage())
                assertEquals(FactState.PARTIAL, eager.result(query).state())
                assertInstanceOf(
                    KernelRecord.FactEnd.Partial::class.java,
                    directRecords.filterIsInstance<KernelRecord.FactEnd>().single {
                        it.query() == query
                    })
                assertInstanceOf(
                    KernelRecord.FactEnd.Partial::class.java,
                    preparedRecords.filterIsInstance<KernelRecord.FactEnd>().single {
                        it.query() == query
                    })
            }
            val directSource = directRecords.filterIsInstance<KernelRecord.SourceEnd>().single()
            val preparedSource = preparedRecords.filterIsInstance<KernelRecord.SourceEnd>().single()
            assertEquals(directSource.damageObservations(), preparedSource.damageObservations())
        } finally {
            prepared.close()
        }
    }

    /** Verifies first-record damage matches direct, eager, and prepared image paths. */
    @Test
    fun firstRecordDamageMatchesDirectEagerAndPreparedImagePaths() {
        val damaged =
            ByteBuffer.allocate(37)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(12)
                .putInt(12)
                .putInt(1)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .put(0)
                .array()
        val image = TestFixtures.image(damaged)
        val query = request.queries().first()
        val memberQuery = query as FactQuery.MemberOffset

        val coordinatorRecords = ArrayList<KernelRecord>()
        val coordinatorOutcome =
            BtfScanCoordinator.scanSource(
                AnalysisRequest(listOf(query)),
                TestFixtures.source(image),
                SourceKind.ARM64_IMAGE,
                BtfTarget.AARCH64_LE,
                coordinatorRecords::add)
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            coordinatorOutcome,
            if (coordinatorOutcome is ExtractionOutcome.Failed)
                "${coordinatorOutcome.failure().detailCode().value()} records=$coordinatorRecords"
            else coordinatorOutcome.toString())

        val directRecords = ArrayList<KernelRecord>()
        val directOutcome =
            KernelBtfConversions.scanFromArm64Image(
                AnalysisRequest(listOf(query)),
                TestFixtures.source(image),
                BtfTarget.AARCH64_LE,
                directRecords::add)
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            directOutcome,
            if (directOutcome is ExtractionOutcome.Failed)
                directOutcome.failure().detailCode().value()
            else directOutcome.toString())
        val directEnd = directRecords.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.BTF_CORRUPT, directEnd.state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            directRecords.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(
            KernelRecord.FactEnd.Partial::class.java,
            directRecords.filterIsInstance<KernelRecord.FactEnd>().single())

        val material =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    KernelBtfConversions.fromArm64Image(
                        TestFixtures.source(image), BtfTarget.AARCH64_LE))
                .material()
        val eagerOutcome =
            LegacyBtfTestAccess.provider()
                .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(material)))
        val eager =
            assertInstanceOf(
                    ExtractionOutcome.Completed::class.java, eagerOutcome, eagerOutcome.toString())
                .report() as ProviderFactReport
        assertEquals(FactState.PARTIAL, eager.result(query).state())
        assertEquals(SourceState.BTF_CORRUPT, eager.sources().single().state())
        val rawProvider =
            BtfEvidenceProvider.collect(
                listOf(material),
                listOf(
                    RequestedProbe(
                        "member",
                        ProbeSpec.BtfMemberOffset(
                            memberQuery.typeName(), memberQuery.memberPath()))),
                io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits.btf,
                OperationCheckpoint(),
                TestFixtures.producer)

        val prepared =
            assertInstanceOf(
                    PreparationOutcome.Ready::class.java,
                    KernelResources.prepare(KernelSource.arm64Image(TestFixtures.source(image))))
                .resources()
        try {
            val preparedRecords = ArrayList<KernelRecord>()
            val preparedOutcome =
                KernelExtractors.btf()
                    .scan(
                        AnalysisRequest(listOf(query)),
                        prepared.resources().single(),
                        preparedRecords::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, preparedOutcome)
            assertEquals(
                SourceState.BTF_CORRUPT,
                preparedRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(
                ProviderTerminalState.COMPLETED,
                preparedRecords.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertInstanceOf(
                KernelRecord.FactEnd.Partial::class.java,
                preparedRecords.filterIsInstance<KernelRecord.FactEnd>().single())
            assertEquals(
                directEnd.damageObservations().single().checkedRanges().map { it.logicalRange() },
                rawProvider.sources().single().damageObservations().single().checkedRanges().map {
                    it.logicalRange()
                })
            assertEquals(
                directEnd.damageObservations().single().unknownRanges().map { it.logicalRange() },
                rawProvider.sources().single().damageObservations().single().unknownRanges().map {
                    it.logicalRange()
                })
            assertEquals(
                directEnd.damageObservations().single().checkedRanges().map { it.logicalRange() },
                preparedRecords
                    .filterIsInstance<KernelRecord.SourceEnd>()
                    .single()
                    .damageObservations()
                    .single()
                    .checkedRanges()
                    .map { it.logicalRange() })
            assertEquals(
                directEnd.damageObservations().single().unknownRanges().map { it.logicalRange() },
                preparedRecords
                    .filterIsInstance<KernelRecord.SourceEnd>()
                    .single()
                    .damageObservations()
                    .single()
                    .unknownRanges()
                    .map { it.logicalRange() })
        } finally {
            prepared.close()
        }
    }

    /**
     * Verifies first-record damage and a ready sibling produce equivalent results in either image
     * order.
     */
    @Test
    fun firstRecordDamageAndReadySiblingMatchInBothImageOrders() {
        val damaged =
            ByteBuffer.allocate(37)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(12)
                .putInt(12)
                .putInt(1)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .put(0)
                .array()
        val ready = TestFixtures.btf()
        val query = request.queries().first()
        for (tables in listOf(listOf(damaged, ready), listOf(ready, damaged))) {
            val multiImage =
                ByteArray(128 + tables.sumOf { it.size + 8 }).also { bytes ->
                    "ARMd".toByteArray().copyInto(bytes, 56)
                    var offset = 128
                    for (table in tables) {
                        table.copyInto(bytes, offset)
                        offset += table.size + 8
                    }
                }
            val expectedStates =
                tables.map { table ->
                    if (table === damaged) SourceState.BTF_CORRUPT else SourceState.READY
                }

            val directRecords = ArrayList<KernelRecord>()
            val directOutcome =
                KernelBtfConversions.scanFromArm64Image(
                    AnalysisRequest(listOf(query)),
                    TestFixtures.source(multiImage),
                    BtfTarget.AARCH64_LE,
                    directRecords::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome)
            assertEquals(
                expectedStates,
                directRecords.filterIsInstance<KernelRecord.SourceEnd>().map { it.state() })
            assertEquals(
                ProviderTerminalState.COMPLETED,
                directRecords.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            val directDamagedSource =
                directRecords.filterIsInstance<KernelRecord.SourceEnd>().single {
                    it.state() == SourceState.BTF_CORRUPT
                }
            val directFact =
                assertInstanceOf(
                    KernelRecord.FactEnd.Value::class.java,
                    directRecords.filterIsInstance<KernelRecord.FactEnd>().single())
            val directCandidate =
                directRecords.filterIsInstance<KernelRecord.ScalarCandidate>().single()

            val materials =
                tables.map { table ->
                    assertInstanceOf(
                            BtfConversionOutcome.Completed::class.java,
                            KernelBtfConversions.fromArm64Image(
                                TestFixtures.source(TestFixtures.image(table)),
                                BtfTarget.AARCH64_LE))
                        .material()
                }
            val eagerOutcome =
                LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(materials))
            val eager =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        eagerOutcome,
                        eagerOutcome.toString())
                    .report() as ProviderFactReport
            val memberQuery = query as FactQuery.MemberOffset
            val rawProvider =
                BtfEvidenceProvider.collect(
                    materials,
                    listOf(
                        RequestedProbe(
                            "member",
                            ProbeSpec.BtfMemberOffset(
                                memberQuery.typeName(), memberQuery.memberPath()))),
                    io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits.btf,
                    OperationCheckpoint(),
                    TestFixtures.producer)
            assertEquals(expectedStates, eager.sources().map { it.state() })
            assertEquals(FactState.VALUE, eager.result(query).state())
            assertTrue(eager.result(query).complete())
            assertTrue(eager.result(query).usable())
            assertEquals(directCandidate.value(), eager.result(query).candidates().single().value())
            val eagerDamage =
                rawProvider
                    .sources()
                    .single { it.state() == SourceState.BTF_CORRUPT }
                    .damageObservations()
                    .single()
            assertEquals(
                directDamagedSource.damageObservations().single().checkedRanges().map {
                    it.logicalRange()
                },
                eagerDamage.checkedRanges().map { it.logicalRange() })
            assertEquals(
                directDamagedSource.damageObservations().single().unknownRanges().map {
                    it.logicalRange()
                },
                eagerDamage.unknownRanges().map { it.logicalRange() })

            val prepared =
                assertInstanceOf(
                        PreparationOutcome.Ready::class.java,
                        KernelResources.prepare(
                            KernelSource.arm64Image(TestFixtures.source(multiImage))))
                    .resources()
            try {
                val preparedRecords = ArrayList<KernelRecord>()
                val preparedOutcome =
                    KernelExtractors.btf()
                        .scan(
                            AnalysisRequest(listOf(query)),
                            prepared.resources().single(),
                            preparedRecords::add)
                assertInstanceOf(ExtractionOutcome.Completed::class.java, preparedOutcome)
                assertEquals(
                    expectedStates,
                    preparedRecords.filterIsInstance<KernelRecord.SourceEnd>().map { it.state() })
                assertEquals(
                    ProviderTerminalState.COMPLETED,
                    preparedRecords
                        .filterIsInstance<KernelRecord.ProviderEnd>()
                        .single()
                        .terminal())
                val preparedFact =
                    assertInstanceOf(
                        KernelRecord.FactEnd.Value::class.java,
                        preparedRecords.filterIsInstance<KernelRecord.FactEnd>().single())
                val preparedDamagedSource =
                    preparedRecords.filterIsInstance<KernelRecord.SourceEnd>().single {
                        it.state() == SourceState.BTF_CORRUPT
                    }
                val preparedCandidate =
                    preparedRecords.filterIsInstance<KernelRecord.ScalarCandidate>().single()
                assertEquals(directFact.winner(), preparedFact.winner())
                assertEquals(directCandidate.value(), preparedCandidate.value())
                assertEquals(
                    directDamagedSource.damageObservations().single().checkedRanges().map {
                        it.logicalRange()
                    },
                    preparedDamagedSource.damageObservations().single().checkedRanges().map {
                        it.logicalRange()
                    })
                assertEquals(
                    directDamagedSource.damageObservations().single().unknownRanges().map {
                        it.logicalRange()
                    },
                    preparedDamagedSource.damageObservations().single().unknownRanges().map {
                        it.logicalRange()
                    })
            } finally {
                prepared.close()
            }
        }
    }

    /**
     * Verifies relevant partial state survives later provable-miss damage in either occurrence
     * order.
     */
    @Test
    fun relevantPartialStateSurvivesLaterProvableMissDamageInEitherOrder() {
        val relevantUnknown = run {
            val complete = TestFixtures.btf()
            val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
            val typeLength = header.getInt(12)
            val stringsOffset = header.getInt(16)
            val damagedRecord =
                ByteBuffer.allocate(12)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(0)
                    .putInt(31 shl 24)
                    .putInt(0)
                    .array()
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + damagedRecord.size)
                    .putInt(16, typeLength + damagedRecord.size)
            } +
                complete.copyOfRange(24, 24 + typeLength) +
                damagedRecord +
                complete.copyOfRange(24 + stringsOffset, complete.size)
        }
        val provableMissDamage = run {
            val strings = byteArrayOf(0) + "valid\u0000value\u0000bad\u0000".toByteArray()
            val types =
                ByteBuffer.allocate(40)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(1)
                    .putInt((6 shl 24) or 1)
                    .putInt(4)
                    .putInt(7)
                    .putInt(1)
                    .putInt(13)
                    .putInt((6 shl 24) or 1)
                    .putInt(4)
                    .putInt(999)
                    .putInt(2)
                    .array()
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(types.size)
                .putInt(types.size)
                .putInt(strings.size)
                .array() + types + strings
        }
        val query =
            FactQuery.enumValue(
                "missing", "value", VerificationPolicy.RequireIndependentFamilies(1))
        for (tables in
            listOf(
                listOf(relevantUnknown, provableMissDamage),
                listOf(provableMissDamage, relevantUnknown))) {
            val image =
                ByteArray(128 + tables.sumOf { it.size + 8 }).also { bytes ->
                    "ARMd".toByteArray().copyInto(bytes, 56)
                    var offset = 128
                    for (table in tables) {
                        table.copyInto(bytes, offset)
                        offset += table.size + 8
                    }
                }
            val records = ArrayList<KernelRecord>()
            val outcome =
                KernelBtfConversions.scanFromArm64Image(
                    AnalysisRequest(listOf(query)),
                    TestFixtures.source(image),
                    BtfTarget.AARCH64_LE,
                    records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(2, records.filterIsInstance<KernelRecord.SourceEnd>().size)
            assertEquals(
                tables.map { table ->
                    if (table.contentEquals(relevantUnknown))
                        KernelRecord.SourceProbeState.State.UNAVAILABLE
                    else KernelRecord.SourceProbeState.State.MISS
                },
                records
                    .filterIsInstance<KernelRecord.SourceProbeState>()
                    .sortedBy { it.source().sourceOrdinal() }
                    .map { it.state() })
            assertEquals(1, records.filterIsInstance<KernelRecord.FactEnd.Partial>().size)
            assertEquals(0, records.filterIsInstance<KernelRecord.FactEnd.Missing>().size)
        }
    }

    /**
     * Verifies gzip tails beyond the former padding limit and malformed methods have typed
     * terminals.
     */
    @Test
    fun gzipTailBeyondOldPaddingLimitAndMalformedMethodHaveTypedTerminals() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip =
            ByteArrayOutputStream()
                .also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
                .toByteArray()
        val accepted = ArrayList<KernelRecord>()
        val valid =
            KernelBtfConversions.scanFromArm64Image(
                request,
                TestFixtures.source(gzip + ByteArray(1_048_577)),
                BtfTarget.AARCH64_LE,
                accepted::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, valid)
        assertEquals(
            SourceState.READY, accepted.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val rejected = ArrayList<KernelRecord>()
        val badMethod = gzip.copyOf().also { it[2] = 7 }
        val outcome =
            KernelBtfConversions.scanFromArm64Image(
                request, TestFixtures.source(badMethod), BtfTarget.AARCH64_LE, rejected::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            rejected.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.NOT_APPLICABLE,
            rejected.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        val longName =
            gzip.copyOfRange(0, 10).also { it[3] = 8 } +
                ByteArray(1_048_577) { 1 } +
                byteArrayOf(0) +
                gzip.copyOfRange(10, gzip.size)
        val nameRecords = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromArm64Image(
                request, TestFixtures.source(longName), BtfTarget.AARCH64_LE, nameRecords::add))
        assertEquals(
            SourceState.READY,
            nameRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        for ((bytes, expected) in
            listOf(
                (gzip + gzip) to SourceState.FORMAT_UNSUPPORTED,
                (gzip + byteArrayOf(0x55)) to SourceState.SOURCE_CORRUPT,
                gzip.copyOf(gzip.size - 1) to SourceState.SOURCE_CORRUPT,
                gzip.copyOf().also {
                    it[it.lastIndex - 7] = (it[it.lastIndex - 7].toInt() xor 1).toByte()
                } to SourceState.SOURCE_CORRUPT)) {
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelBtfConversions.scanFromArm64Image(
                    request, TestFixtures.source(bytes), BtfTarget.AARCH64_LE, records::add))
            assertEquals(
                expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies gzip-decoded images beyond the former 128 MiB limit are scanned. */
    @Test
    fun gzipDecodedImageBeyondOld128MiBLimitStillScans() {
        val compressed =
            ByteArrayOutputStream()
                .also { output ->
                    GZIPOutputStream(output).use { zip ->
                        zip.write(TestFixtures.image(TestFixtures.btf()))
                        val zeros = ByteArray(65_536)
                        repeat(2_048) { zip.write(zeros) }
                    }
                }
                .toByteArray()

        /** Returns scratch-directory paths currently created by the test harness. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-image-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelBtfConversions.scanFromArm64Image(
                request, TestFixtures.source(compressed), BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            outcome,
            "${
                if (outcome is ExtractionOutcome.Failed) outcome.failure().detailCode().value()
                else outcome.javaClass.simpleName
            }")
        val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.READY, end.state())
        assertTrue(end.conversionSteps().first().outputByteCount().toBits() > 134_217_728L)
        assertEquals(before, scratchDirs())
        assertEquals(
            listOf(4L, 16L),
            records.filterIsInstance<KernelRecord.ScalarCandidate>().map {
                (it.value() as FactValue.OffsetValue).value().toBits()
            })
    }

    /** Verifies a sysfs BTF table larger than the former 128 MiB material limit is scanned. */
    @Test
    fun sysfsBtfTableBeyondOld128MiBMaterialLimitStillScans() {
        val small = TestFixtures.btf()
        val typeBytes = ByteBuffer.wrap(small).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val longStrings = 129 * 1024 * 1024
        val large = small.copyOf(24 + typeBytes + longStrings)
        ByteBuffer.wrap(large).order(ByteOrder.LITTLE_ENDIAN).putInt(20, longStrings)
        val records = ArrayList<KernelRecord>()
        val metrics = BtfScanMetrics()
        val outcome =
            BtfScanCoordinator.scanSource(
                request,
                TestFixtures.source(large),
                SourceKind.SYSFS_BTF_VMLINUX,
                BtfTarget.AARCH64_LE,
                KernelRecordSink(records::add),
                metrics)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            listOf(4L, 16L),
            records.filterIsInstance<KernelRecord.ScalarCandidate>().map {
                (it.value() as FactValue.OffsetValue).value().toBits()
            })
        assertTrue(metrics.maxCachedBytes in 1..ByteChunk.MAX_BYTES)
    }

    /** Verifies a large boot source scans its selected kernel payload. */
    @Test
    fun bootSourceBeyondOldArtifactLimitScansSelectedKernelPayload() {
        val boot = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the boot source size. */
                override fun size() = 200L * 1024 * 1024

                /** Reads the requested boot source range. */
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val bytes = ByteArray(length)
                    if (offset < boot.size) {
                        val count = minOf(length.toLong(), boot.size - offset).toInt()
                        boot.copyInto(bytes, 0, offset.toInt(), offset.toInt() + count)
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the boot source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val records = ArrayList<KernelRecord>()
        val outcome =
            KernelBtfConversions.scanFromAndroidBoot(
                request, source, BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            200L * 1024 * 1024,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().sourceByteCount().toBits())
        assertEquals(1, closes.get())
    }

    /** Verifies invalid boot and ELF bounds produce source-level terminal results. */
    @Test
    fun invalidBootAndElfBoundsHaveSourceTerminals() {
        val badBoot = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        ByteBuffer.wrap(badBoot).order(ByteOrder.LITTLE_ENDIAN).putInt(8, Int.MAX_VALUE)
        val bootRecords = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromAndroidBoot(
                request, TestFixtures.source(badBoot), BtfTarget.AARCH64_LE, bootRecords::add))
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            bootRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val elf = ByteArray(64)
        val header = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        header
            .put(0, 0x7f)
            .put(1, 'E'.code.toByte())
            .put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte())
            .put(4, 2)
            .put(5, 1)
            .put(6, 1)
            .putShort(16, 2)
            .putShort(18, 183)
            .putInt(20, 1)
            .putLong(40, 4096)
            .putShort(52, 64)
            .putShort(58, 64)
            .putShort(60, 1)
        val elfRecords = ArrayList<KernelRecord>()
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromVmlinux(
                request, TestFixtures.source(elf), BtfTarget.AARCH64_LE, elfRecords::add))
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    /** Verifies an interrupted container request does not open its source. */
    @Test
    fun interruptedContainerRequestDoesNotOpenSource() {
        val opens = AtomicInteger()
        val source =
            TestFixtures.source(TestFixtures.boot(TestFixtures.image(TestFixtures.btf())), opens)
        Thread.currentThread().interrupt()
        try {
            val result =
                KernelBtfConversions.scanFromAndroidBoot(request, source, BtfTarget.AARCH64_LE) {
                    throw AssertionError("No event")
                }
            assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
            assertEquals(0, opens.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies a legacy LZ4 encoded block boundary retains its format limit. */
    @Test
    fun legacyLz4EncodedBlockBoundaryKeepsFormatLimit() {
        val maximum = 8_388_608 + 8_388_608 / 255 + 16
        /** Creates a BTF header fixture with the specified type-section length. */
        fun header(length: Int): ByteArray =
            ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x184c2102)
                .putInt(length)
                .array()
        for ((length, expected) in
            listOf(
                maximum to SourceState.SOURCE_CORRUPT,
                (maximum + 1) to SourceState.LIMIT_EXCEEDED)) {
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(
                ExtractionOutcome.Completed::class.java,
                KernelBtfConversions.scanFromArm64Image(
                    request,
                    TestFixtures.source(header(length)),
                    BtfTarget.AARCH64_LE,
                    records::add))
            assertEquals(
                expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    /** Verifies unsupported queries are rejected before opening the container. */
    @Test
    fun unsupportedQueryIsRejectedBeforeOpeningContainer() {
        val opens = AtomicInteger()
        val source =
            TestFixtures.source(TestFixtures.boot(TestFixtures.image(TestFixtures.btf())), opens)
        val unsupported =
            AnalysisRequest(
                listOf(
                    FactQuery.initializedObject(
                        "symbol", "foo", VerificationPolicy.RequireIndependentFamilies(1))))
        val result =
            KernelBtfConversions.scanFromAndroidBoot(unsupported, source, BtfTarget.AARCH64_LE) {
                throw AssertionError("No event")
            }
        assertInstanceOf(ExtractionOutcome.Rejected::class.java, result)
        assertEquals(0, opens.get())
    }

    /** Verifies a real A301SO boot image matches its raw slice when available. */
    @Test
    fun realA301SoBootMatchesRawSliceWhenAvailable() {
        val location = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(location != null && Files.isRegularFile(Path.of(location)))
        val path = Path.of(location)
        val source = fileSource(path)
        val records = ArrayList<KernelRecord>()
        val realRequest =
            AnalysisRequest(
                listOf(
                    FactQuery.memberOffset(
                        "task_struct",
                        listOf("mm"),
                        VerificationPolicy.RequireIndependentFamilies(1)),
                    FactQuery.typeSize(
                        "task_struct", VerificationPolicy.RequireIndependentFamilies(1)),
                    FactQuery.structLayout(
                        "task_struct", VerificationPolicy.RequireIndependentFamilies(1))))
        val result =
            KernelBtfConversions.scanFromAndroidBoot(
                realRequest, source, BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            result,
            "${
                if (result is ExtractionOutcome.Failed) result.stage().toString() + ':' +
                        result.failure().detailCode().value() else result.javaClass.simpleName
            } events=${records.size}")
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            listOf(1312L, 4608L),
            records.filterIsInstance<KernelRecord.ScalarCandidate>().map {
                (it.value() as FactValue.OffsetValue).value().toBits()
            })
        assertTrue(records.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    /** Verifies real GKI ELF and Pixel sysfs BTF sources are scanned when available. */
    @Test
    fun realGkiElfAndPixelSysfsBtfScanWhenAvailable() {
        val inputs = Path.of("..").resolve("build/test-input")
        val elfPath = inputs.resolve("gki-android15-6.6-2024-08-r7-vmlinux")
        val btfPath = inputs.resolve("pixel5-live-vmlinux.btf")
        assumeTrue(Files.isRegularFile(elfPath) && Files.isRegularFile(btfPath))
        val query =
            AnalysisRequest(
                listOf(
                    FactQuery.typeSize(
                        "task_struct", VerificationPolicy.RequireIndependentFamilies(1)),
                    FactQuery.structLayout(
                        "task_struct", VerificationPolicy.RequireIndependentFamilies(1))))
        val elfRecords = ArrayList<KernelRecord>()
        val elf =
            KernelBtfConversions.scanFromVmlinux(
                query, fileSource(elfPath), BtfTarget.AARCH64_LE, elfRecords::add)
        assertInstanceOf(
            ExtractionOutcome.Completed::class.java,
            elf,
            "${if (elf is ExtractionOutcome.Failed) elf.failure().detailCode().value() else elf.javaClass.simpleName}")
        assertEquals(
            SourceState.READY,
            elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            DetectedFormat.ELF,
            elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().format())
        assertEquals(
            4800L,
            (elfRecords.filterIsInstance<KernelRecord.ScalarCandidate>().single().value()
                    as FactValue.OffsetValue)
                .value()
                .toBits())
        assertTrue(elfRecords.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(2, elfRecords.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        val sysfsRecords = ArrayList<KernelRecord>()
        val sysfs =
            KernelBtfConversions.scanFromSysfsVmlinux(
                query, fileSource(btfPath), BtfTarget.AARCH64_LE, sysfsRecords::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, sysfs)
        assertEquals(
            SourceState.READY,
            sysfsRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue(
            (sysfsRecords.filterIsInstance<KernelRecord.ScalarCandidate>().single().value()
                    as FactValue.OffsetValue)
                .value()
                .toBits() > 0)
        assertTrue(sysfsRecords.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(2, sysfsRecords.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    /** Verifies sink and source-close failures still remove compressed scratch files. */
    @Test
    fun compressedSinkFailureAndSourceCloseFailureStillDeleteScratch() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip =
            ByteArrayOutputStream()
                .also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
                .toByteArray()
        val base = TestFixtures.source(gzip)
        val closed = AtomicInteger()
        val source = ArtifactSource {
            val lease = base.openRead()
            object : ArtifactSource.ReadLease {
                /** Returns the fault-injecting source size. */
                override fun size() = lease.size()

                /** Reads from the fault-injecting source. */
                override fun readFully(offset: Long, length: Int) = lease.readFully(offset, length)

                /** Closes the fault-injecting source. */
                override fun close() {
                    lease.close()
                    closed.incrementAndGet()
                    throw IOException("close failed")
                }
            }
        }

        /** Returns the scratch directories created by the test harness. */
        fun scratchDirs(): Set<String> =
            Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { paths ->
                paths
                    .filter { it.fileName.toString().startsWith("kse-image-") }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }

        val before = scratchDirs()
        val result =
            KernelBtfConversions.scanFromArm64Image(request, source, BtfTarget.AARCH64_LE) { record
                ->
                if (record is KernelRecord.ScalarCandidate)
                    throw IllegalStateException("sink failed")
            }
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, result).stage())
        assertEquals(1, closed.get())
        assertEquals(before, scratchDirs())
    }

    /** Verifies scratch failures receive resource or cleanup stages and close the source. */
    @Test
    fun scratchFaultsHaveResourceOrCleanupStagesAndCloseSource() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip =
            ByteArrayOutputStream()
                .also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
                .toByteArray()
        val cases =
            listOf(
                "create" to
                    object : ScratchImageFaults {
                        /** Injects failure before creating a scratch file. */
                        override fun beforeCreate(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "append" to
                    object : ScratchImageFaults {
                        /** Injects failure before appending decoded data to scratch storage. */
                        override fun beforeAppend(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "append+close" to
                    object : ScratchImageFaults {
                        /** Injects failure before appending the selected scratch payload. */
                        override fun beforeAppend(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "read" to
                    object : ScratchImageFaults {
                        /** Injects failure before reading the scratch payload. */
                        override fun beforeRead(): Unit =
                            throw InputFailed(StableCode("scratch.injected"))
                    },
                "delete" to
                    object : ScratchImageFaults {
                        /** Injects failure while deleting scratch storage. */
                        override fun beforeDelete(): Unit = throw IOException("delete injected")
                    })
        for ((case, faults) in cases) {
            val closes = AtomicInteger()
            val base = TestFixtures.source(gzip)
            val source = ArtifactSource {
                val lease = base.openRead()
                object : ArtifactSource.ReadLease {
                    /** Returns the fault-injecting source size. */
                    override fun size() = lease.size()

                    /** Reads the requested range from the source. */
                    override fun readFully(offset: Long, length: Int) =
                        lease.readFully(offset, length)

                    /** Closes the source. */
                    override fun close() {
                        lease.close()
                        closes.incrementAndGet()
                        if (case == "append+close") throw IOException("source close injected")
                    }
                }
            }
            val records = ArrayList<KernelRecord>()
            val outcome =
                BtfScanCoordinator.scanSource(
                    request,
                    source,
                    SourceKind.ARM64_IMAGE,
                    BtfTarget.AARCH64_LE,
                    KernelRecordSink(records::add),
                    scratchFaults = faults)
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome, case)
            assertEquals(
                if (case == "delete" || case == "append+close") FailureStage.CLEANUP
                else FailureStage.RESOURCE,
                failed.stage(),
                case)
            assertEquals(1, closes.get(), case)
            assertTrue(records.none { it is KernelRecord.SourceEnd }, case)
        }
    }

    /** Verifies source read failure and interruption preserve cleanup-failure precedence. */
    @Test
    fun sourceReadAndInterruptStillGiveCleanupPrecedenceWhenScratchDeleteFails() {
        val gzip =
            ByteArrayOutputStream()
                .also {
                    GZIPOutputStream(it).use { zip ->
                        zip.write(TestFixtures.image(TestFixtures.btf()))
                    }
                }
                .toByteArray()
        val deleteFailure =
            object : ScratchImageFaults {
                /** Injects failure while deleting scratch storage. */
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            }
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the source size for cleanup-precedence cases. */
                override fun size() = gzip.size.toLong()

                /** Reads from the cleanup-precedence source. */
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (reads.incrementAndGet() >= 3) throw IOException("read injected")
                    return ByteChunk.copyOf(
                        ByteBuffer.wrap(gzip, offset.toInt(), length).asReadOnlyBuffer())
                }

                /** Closes the cleanup-precedence source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val readResult =
            BtfScanCoordinator.scanSource(
                request,
                source,
                SourceKind.ARM64_IMAGE,
                BtfTarget.AARCH64_LE,
                KernelRecordSink {},
                scratchFaults = deleteFailure)
        assertEquals(
            FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, readResult).stage())
        assertEquals(1, closes.get())

        val interruptClose = AtomicInteger()
        val interruptFaults =
            object : ScratchImageFaults {
                /** Injects failure before appending to scratch storage. */
                override fun beforeAppend() {
                    Thread.currentThread().interrupt()
                }

                /** Injects failure while deleting scratch storage. */
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            }
        try {
            val interrupted =
                BtfScanCoordinator.scanSource(
                    request,
                    TestFixtures.source(gzip, closes = interruptClose),
                    SourceKind.ARM64_IMAGE,
                    BtfTarget.AARCH64_LE,
                    KernelRecordSink {},
                    scratchFaults = interruptFaults)
            assertEquals(
                FailureStage.CLEANUP,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, interrupted).stage())
            assertEquals(1, interruptClose.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    /** Verifies a second image-table read failure closes every begun source after cleanup. */
    @Test
    fun secondImageTableReadFailureEndsEveryBegunSourceAfterCleanup() {
        val table = TestFixtures.btf()
        val secondOffset = 128 + table.size + 16
        val image = ByteArray(secondOffset + table.size)
        TestFixtures.image(table).copyInto(image)
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.size.toLong())
        table.copyInto(image, secondOffset)
        val query =
            FactQuery.memberOffset("foo", "bar", VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest.of(query)
        for ((denied, expectedState) in
            listOf(false to SourceState.READ_FAILED, true to SourceState.DENIED)) {
            val failSecondTable = AtomicBoolean(false)
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    /** Returns the image source size. */
                    override fun size() = image.size.toLong()

                    /** Reads a range from the image source. */
                    override fun readFully(offset: Long, length: Int): ByteChunk {
                        if (failSecondTable.get()) {
                            if (denied) throw AccessDeniedException("second table denied")
                            throw IOException("second table read failed")
                        }
                        return ByteChunk.copyOf(
                            ByteBuffer.wrap(image, offset.toInt(), length)
                                .slice()
                                .asReadOnlyBuffer())
                    }

                    /** Closes the image source. */
                    override fun close() = Unit
                }
            }
            val records = ArrayList<KernelRecord>()
            val result =
                KernelBtfConversions.scanFromArm64Image(
                    request,
                    source,
                    BtfTarget.AARCH64_LE,
                    KernelRecordSink { record ->
                        records += record
                        if (record is KernelRecord.SourceBegin &&
                            record.source().sourceOrdinal() == 1)
                            failSecondTable.set(true)
                    })
            val summary =
                assertInstanceOf(ExtractionOutcome.Completed::class.java, result).report()
                    as AnalysisSummary
            val begins = records.filterIsInstance<KernelRecord.SourceBegin>()
            val ends = records.filterIsInstance<KernelRecord.SourceEnd>()
            assertEquals(listOf(0, 1), begins.map { it.source().sourceOrdinal() })
            assertEquals(listOf(0, 1), ends.map { it.source().sourceOrdinal() })
            assertEquals(listOf(SourceState.READY, expectedState), ends.map { it.state() })
            val secondBegin =
                records.indexOfFirst {
                    it is KernelRecord.SourceBegin && it.source().sourceOrdinal() == 1
                }
            val firstEnd = records.indexOfFirst { it is KernelRecord.SourceEnd }
            val providerEnd = records.indexOfFirst { it is KernelRecord.ProviderEnd }
            assertTrue(secondBegin >= 0 && firstEnd > secondBegin)
            assertTrue(providerEnd > records.indexOfLast { it is KernelRecord.SourceEnd })
            assertEquals(
                mapOf(SourceState.READY to 1L, expectedState to 1L), summary.sourceCounts())
            assertInstanceOf(
                KernelRecord.FactEnd.Unavailable::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    /** Creates a file-backed artifact source for integration fixtures. */
    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            /** Returns the file source size. */
            override fun size() = file.length()

            /** Reads a requested file source range. */
            override fun readFully(offset: Long, length: Int): ByteChunk {
                val bytes = ByteArray(length)
                file.seek(offset)
                file.readFully(bytes)
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            /** Closes the file source. */
            override fun close() = file.close()
        }
    }
}
