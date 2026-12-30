/*
 * Tests ELF BTF discovery across claimed spans, conversion routes, failures, and public reports.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.KernelResources
import io.github.nickji2019.kernelsymbolextractor.PreparedAnalyzerTestSupport
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Checks ELF-based BTF location and preparation behavior through internal and public routes. */
internal class ElfBtfLocatorTest {
    private val names = byteArrayOf(0) + ".shstrtab\u0000.BTF\u0000.BTF_ids\u0000".toByteArray()
    private val limits = StandardLimits.btf

    /** Builds an ELF fixture containing the specified BTF payload and section metadata. */
    private fun elf(
        btf: ByteArray = TestFixtures.btf(),
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        count: Int = 4,
        nameIndex: Int = 1,
        duplicate: Boolean = false
    ): ByteArray {
        val tableEnd = 64 + count * 64
        val btfOffset = tableEnd + 192
        val bytes = ByteArray(btfOffset + btf.size)
        val header = ByteBuffer.wrap(bytes).order(order)
        bytes[0] = 0x7f
        "ELF".toByteArray().copyInto(bytes, 1)
        bytes[4] = 2
        bytes[5] = if (order == ByteOrder.LITTLE_ENDIAN) 1 else 2
        bytes[6] = 1
        header
            .putShort(16, 3.toShort())
            .putShort(18, 183.toShort())
            .putInt(20, 1)
            .putLong(40, 64L)
            .putShort(52, 64.toShort())
            .putShort(58, 64.toShort())
            .putShort(60, count.toShort())
            .putShort(62, nameIndex.toShort())
        /** Encodes one ELF section header into the supplied buffer. */
        fun section(index: Int, name: Int, type: Int, flags: Long, offset: Long, length: Long) {
            val at = 64 + index * 64
            header
                .putInt(at, name)
                .putInt(at + 4, type)
                .putLong(at + 8, flags)
                .putLong(at + 24, offset)
                .putLong(at + 32, length)
        }
        section(nameIndex, 1, 3, 0, tableEnd.toLong(), names.size.toLong())
        section(2, 11, 1, 2, btfOffset.toLong(), btf.size.toLong())
        section(3, 16, 1, 0, 0, 0)
        if (duplicate) section(4, 11, 1, 0, btfOffset.toLong(), btf.size.toLong())
        names.copyInto(bytes, tableEnd)
        btf.copyInto(bytes, btfOffset)
        return bytes
    }

    /** Edits an ELF fixture using the requested byte order and field changes. */
    private fun edit(
        bytes: ByteArray,
        order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
        block: (ByteBuffer) -> Unit
    ): ByteArray = bytes.copyOf().also { block(ByteBuffer.wrap(it).order(order)) }

    /** Converts bytes to a BTF table for the requested target. */
    private fun convert(
        bytes: ByteArray,
        target: BtfTarget = BtfTarget.AARCH64_LE,
        kind: SourceKind = SourceKind.ELF_VMLINUX
    ): BtfMaterial =
        assertInstanceOf(
                BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(TestSources.borrow(TestFixtures.source(bytes)), kind, target, limits))
            .material()

    /** Creates a virtual source with a logical size and close counter. */
    private fun virtualSource(
        bytes: ByteArray,
        size: Long,
        closes: AtomicInteger = AtomicInteger()
    ): ArtifactSource = ArtifactSource {
        object : ArtifactSource.ReadLease {
            /** Returns the virtual source's declared size. */
            override fun size() = size

            /** Reads a range from the virtual source. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val output = ByteArray(length)
                for (index in output.indices) {
                    val position = offset + index
                    if (position < bytes.size) output[index] = bytes[position.toInt()]
                }
                return ModelSupport.copyBytes(ByteBuffer.wrap(output).asReadOnlyBuffer())
            }

            /** Closes the virtual source and increments its close count. */
            override fun close() {
                closes.incrementAndGet()
            }
        }
    }

    /** Creates a file-backed artifact source. */
    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        val size = file.length()
        object : ArtifactSource.ReadLease {
            /** Returns the file source size. */
            override fun size() = size

            /** Reads a file source range. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                require(offset >= 0 && length > 0 && offset <= size - length)
                val bytes = ByteArray(length)
                file.seek(offset)
                file.readFully(bytes)
                return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }

            /** Closes the file source. */
            override fun close() = file.close()
        }
    }

    /** Creates a malformed BTF type table containing nested magic bytes. */
    private fun malformedTypeTableWithNestedMagic(): ByteArray {
        // A geometrically valid outer span: 24-byte header, 104-byte type area, 8-byte
        // string table. The zeroed type area is intentionally invalid to the typed parser.
        val bytes = ByteArray(136)
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        header
            .putShort(0, 0xeb9f.toShort())
            .put(2, 1)
            .put(3, 0)
            .putInt(4, 24)
            .putInt(8, 0)
            .putInt(12, 104)
            .putInt(16, 104)
            .putInt(20, 8)
        // An invalid magic-bearing header within the outer type payload.
        header.putShort(30, 0xeb9f.toShort()).put(32, 1).put(33, 0).putInt(34, 0)
        // A valid-looking, 48-byte geometry header wholly within that same payload.
        header
            .putShort(40, 0xeb9f.toShort())
            .put(42, 1)
            .put(43, 0)
            .putInt(44, 24)
            .putInt(48, 0)
            .putInt(52, 16)
            .putInt(56, 16)
            .putInt(60, 8)
        return bytes
    }

    /** Creates a geometry-only BTF fixture of the requested length. */
    private fun geometryOnlyBtf(length: Int): ByteArray {
        require(length >= 32 && (length - 32) % 4 == 0)
        return ByteArray(length).also { bytes ->
            ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0, 0xeb9f.toShort())
                .put(2, 1)
                .put(3, 0)
                .putInt(4, 24)
                .putInt(8, 0)
                .putInt(12, length - 32)
                .putInt(16, length - 32)
                .putInt(20, 8)
        }
    }

    /** Extracts raw struct facts from BTF bytes for an independent oracle. */
    private fun rawBtfStructFacts(bytes: ByteArray): LongArray {
        val btf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val typeStart = 24L + btf.getInt(8).toLong()
        val typeEnd = typeStart + btf.getInt(12).toLong()
        val stringStart = 24L + btf.getInt(16).toLong()
        val stringEnd = stringStart + btf.getInt(20).toLong()
        /** Reads a null-terminated string at the specified BTF string-table offset. */
        fun string(offset: Int): String {
            require(offset >= 0 && stringStart + offset < stringEnd)
            var end = stringStart.toInt() + offset
            while (end < stringEnd.toInt() && bytes[end] != 0.toByte()) end++
            require(end < stringEnd.toInt())
            return String(
                bytes,
                stringStart.toInt() + offset,
                end - stringStart.toInt() - offset,
                Charsets.UTF_8)
        }

        var taskSize = -1L
        var taskMmBits = -1L
        var credSize = -1L
        var taskRecordOffset = -1L
        var taskMmRecordOffset = -1L
        var credRecordOffset = -1L
        var position = typeStart.toInt()
        while (position < typeEnd.toInt()) {
            val nameOffset = btf.getInt(position)
            val info = btf.getInt(position + 4)
            val kind = (info ushr 24) and 0x1f
            val count = info and 0xffff
            val sizeOrType = btf.getInt(position + 8)
            if (kind == 4 && string(nameOffset) == "task_struct") {
                taskSize = sizeOrType.toLong()
                taskRecordOffset = position.toLong()
                repeat(count) { memberIndex ->
                    val member = position + 12 + memberIndex * 12
                    if (string(btf.getInt(member)) == "mm") {
                        taskMmBits = (btf.getInt(member + 8).toLong() and 0x00ff_ffffL)
                        taskMmRecordOffset = member.toLong()
                    }
                }
            }
            if (kind == 4 && string(nameOffset) == "cred") {
                credSize = sizeOrType.toLong()
                credRecordOffset = position.toLong()
            }
            val extra =
                when (kind) {
                    1,
                    14,
                    17 -> 4L
                    3 -> 12L
                    4,
                    5,
                    15 -> count.toLong() * 12L
                    6,
                    13 -> count.toLong() * 8L
                    19 -> count.toLong() * 12L
                    else -> 0L
                }
            position = Math.toIntExact(position.toLong() + 12L + extra)
        }
        assertEquals(typeEnd.toInt(), position)
        assertEquals(176L, credSize)
        return longArrayOf(
            taskSize, taskMmBits, credSize, taskRecordOffset, taskMmRecordOffset, credRecordOffset)
    }

    /** Verifies a real issue 798 boot image skips in-span magic and returns public BTF facts. */
    @Test
    fun realIssue798BootSkipsInSpanMagicAndReturnsPublicBtfFacts() {
        val pathText = System.getenv("KSE_TEST_798_BOOT_IMAGE")
        org.junit.jupiter.api.Assumptions.assumeTrue(
            pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(requireNotNull(pathText))
        val bootSize = Files.size(path)
        assertEquals(100_663_296L, bootSize)
        val bootSha256 = java.security.MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                bootSha256.update(buffer, 0, count)
            }
        }
        assertEquals(
            "754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52",
            bootSha256.digest().joinToString("") { "%02x".format(it) })
        val btfOffset = 23_364_588L
        val btfLength = 5_638_518
        val boot =
            RandomAccessFile(path.toFile(), "r").use { file ->
                val header = ByteArray(4096 + 64)
                file.readFully(header)
                assertEquals("ANDROID!", String(header, 0, 8, Charsets.US_ASCII))
                assertEquals(4, ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(40))
                assertEquals("ARMd", String(header, 4096 + 56, 4, Charsets.US_ASCII))
                file.seek(btfOffset)
                ByteArray(btfLength).also(file::readFully)
            }
        val header = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f.toShort(), header.getShort(0))
        assertEquals(1, header.get(2).toInt())
        assertEquals(24, header.getInt(4))
        assertEquals(0, header.getInt(8))
        assertEquals(3_332_028, header.getInt(12))
        assertEquals(3_332_028, header.getInt(16))
        assertEquals(2_306_466, header.getInt(20))
        val rawFacts = rawBtfStructFacts(boot)
        assertEquals(4_800L, rawFacts[0])
        assertEquals(11_520L, rawFacts[1])
        assertEquals(
            0x0001eb9fL,
            ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .getInt((26_561_660L - btfOffset).toInt())
                .toLong() and 0xffff_ffffL)

        val raw =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertRaw(TestFixtures.source(boot), BtfTarget.AARCH64_LE))
                .material()
        val converted =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertBoot(fileSource(path), BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceKind.RAW_BTF, raw.sourceKind())
        assertEquals(SourceState.READY, raw.state())
        assertEquals(SourceState.READY, converted.state())
        assertEquals(boot.size, raw.data().remaining())
        assertEquals(5_638_518L, raw.sourceByteCount().toBits())
        assertEquals(100_663_296L, converted.sourceByteCount().toBits())
        val rawBytes = ByteArray(raw.data().remaining())
        raw.data().asReadOnlyBuffer().get(rawBytes)
        assertArrayEquals(boot, rawBytes)
        val convertedBytes = ByteArray(converted.data().remaining())
        converted.data().asReadOnlyBuffer().get(convertedBytes)
        assertArrayEquals(boot, convertedBytes)
        assertTrue(raw.conversionSteps().isEmpty())
        assertEquals(
            ArtifactConversionOperation.BOOT_KERNEL_SLICE,
            converted.conversionSteps().first().operation())
        assertEquals(4_096L, converted.conversionSteps().first().inputOffset().toBits())
        assertEquals(
            ArtifactConversionOperation.IMAGE_BTF_SLICE,
            converted.conversionSteps().last().operation())
        assertEquals(23_360_492L, converted.conversionSteps().last().inputOffset().toBits())

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val taskSizeQuery = FactQuery.typeSize("task_struct", policy)
        val taskMmQuery = FactQuery.memberOffset("task_struct", listOf("mm"), policy)
        val credSizeQuery = FactQuery.typeSize("cred", policy)
        val request = AnalysisRequest(listOf(taskSizeQuery, taskMmQuery, credSizeQuery))
        val compactOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(converted)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, compactOutcome)
        val compact = (compactOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(ProviderTerminalState.COMPLETED, compact.attempts().single().terminal())
        val compactSource = compact.sources().single()
        assertEquals(SourceKind.ANDROID_BOOT, compactSource.sourceKind())
        assertEquals(SourceState.READY, compactSource.state())
        assertEquals(UInt64.fromBits(100_663_296L), compactSource.sourceByteCount())
        val compactLocation =
            compact.result(taskSizeQuery).candidates().single().evidence().single().location()
                as EvidenceLocation.ViewAndLeaf
        assertEquals(
            converted.conversionSteps().map { it.operation() },
            (compactLocation.provenance() as ViewProvenance.SingleSourcePath).steps().map {
                it.operation()
            })
        assertEquals(request, compact.request())
        val expectedValues = mapOf("task.size" to 4_800L, "task.mm" to 1_440L, "cred.size" to 176L)
        val expectedLocations =
            mapOf("task.size" to rawFacts[3], "task.mm" to rawFacts[4], "cred.size" to rawFacts[5])
        for ((key, expected) in expectedValues) {
            val query =
                when (key) {
                    "task.size" -> taskSizeQuery
                    "task.mm" -> taskMmQuery
                    else -> credSizeQuery
                }
            val fact = compact.result(query)
            assertEquals(FactState.VALUE, fact.state())
            assertTrue(fact.complete())
            assertTrue(fact.usable())
            assertEquals(
                expected,
                (fact.candidates().single().value() as FactValue.OffsetValue).value().toBits())
            val location =
                assertInstanceOf(
                    EvidenceLocation.ViewAndLeaf::class.java,
                    fact.candidates().single().evidence().single().location())
            val viewRange =
                assertInstanceOf(
                    EvidenceLocation.ArtifactByteRange::class.java, location.viewLocation())
            val leafRange =
                assertInstanceOf(
                    EvidenceLocation.ArtifactByteRange::class.java, location.leafLocation())
            val viewOffset = expectedLocations.getValue(key)
            assertEquals(viewOffset, viewRange.offset().toBits())
            assertEquals(viewRange.length(), leafRange.length())
            assertEquals(btfOffset + viewOffset, leafRange.offset().toBits())
            assertTrue(
                viewRange.offset().toBits() + viewRange.length().toBits() <= btfLength.toLong())
            assertTrue(leafRange.offset().toBits() + leafRange.length().toBits() <= bootSize)
            assertSame(compactSource, location.source())
            val provenance =
                assertInstanceOf(ViewProvenance.SingleSourcePath::class.java, location.provenance())
            assertSame(compactSource, provenance.source())
            assertInstanceOf(ViewTerminal.Completed::class.java, provenance.terminal())
            assertEquals(
                listOf(
                    ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                    ArtifactConversionOperation.IMAGE_BTF_SLICE),
                provenance.steps().map { it.operation() })
        }
        val records = ArrayList<KernelRecord>()
        val result =
            TestSources.scanBoot(
                request, fileSource(path), BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(
            SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val scanSource = records.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(UInt64.fromBits(100_663_296L), scanSource.sourceByteCount())
        assertEquals(converted.conversionSteps(), scanSource.conversionSteps())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        val candidates =
            records.filterIsInstance<KernelRecord.ScalarCandidate>().associateBy { it.query() }
        assertEquals(
            4_800L,
            (candidates.getValue(taskSizeQuery).value() as FactValue.OffsetValue).value().toBits())
        assertEquals(
            1_440L,
            (candidates.getValue(taskMmQuery).value() as FactValue.OffsetValue).value().toBits())
        assertEquals(
            176L,
            (candidates.getValue(credSizeQuery).value() as FactValue.OffsetValue).value().toBits())
        assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        assertEquals(
            mapOf(
                taskSizeQuery to rawFacts[3],
                taskMmQuery to rawFacts[4],
                credSizeQuery to rawFacts[5]),
            candidates.mapValues { (_, candidate) ->
                assertInstanceOf(
                        EvidenceLocation.ArtifactByteRange::class.java, candidate.location())
                    .offset()
                    .toBits()
            })
        assertTrue(
            records.filterIsInstance<KernelRecord.FactEnd.Value>().all { it.policySatisfied() })
        val scanSummary = (result as ExtractionOutcome.Completed<AnalysisSummary>).report()
        assertEquals(compact.producer(), scanSummary.producer())
        assertEquals(
            mapOf(taskSizeQuery to 4_800L, taskMmQuery to 1_440L, credSizeQuery to 176L),
            candidates.mapValues { (_, candidate) ->
                (candidate.value() as FactValue.OffsetValue).value().toBits()
            })
    }

    /** Verifies a claimed image span owns nested magic even when its typed parse fails. */
    @Test
    fun imageSpanClaimsNestedMagicButTypedFailureDoesNotFallBack() {
        val outer = malformedTypeTableWithNestedMagic()
        val image = TestFixtures.image(outer)

        // Independent raw-byte geometry oracle for the outer span and both in-span headers.
        val outerHeader = ByteBuffer.wrap(outer).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f.toShort(), outerHeader.getShort(0))
        assertEquals(24, outerHeader.getInt(4))
        assertEquals(104, outerHeader.getInt(12))
        assertEquals(104, outerHeader.getInt(16))
        assertEquals(8, outerHeader.getInt(20))
        assertEquals(0xeb9f.toShort(), outerHeader.getShort(30))
        assertEquals(0, outerHeader.getInt(34))
        assertEquals(0xeb9f.toShort(), outerHeader.getShort(40))
        assertEquals(48, 24 + 16 + 8)
        assertEquals(0, outerHeader.get(128).toInt())
        assertEquals(0, outerHeader.get(135).toInt())

        val converted =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(
                        TestFixtures.source(image), BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceState.READY, converted.state())
        assertEquals(
            outer.toList(),
            converted.data().asReadOnlyBuffer().let { buffer ->
                List(buffer.remaining()) { buffer.get() }
            })
        assertEquals(
            ArtifactConversionOperation.IMAGE_BTF_SLICE,
            converted.conversionSteps().single().operation())
        assertEquals(128L, converted.conversionSteps().single().inputOffset().toBits())

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val query = FactQuery.typeSize("foo", policy)
        val request = AnalysisRequest.of(query)
        val directOutcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(converted)))
        assertInstanceOf(ExtractionOutcome.Completed::class.java, directOutcome)
        val direct = (directOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(ProviderTerminalState.COMPLETED, direct.attempts().single().terminal())
        assertEquals(SourceState.PARTIAL, direct.sources().single().state())
        assertFalse(direct.result(query).usable())
        val records = ArrayList<KernelRecord>()
        val outcome =
            TestSources.scanImage(
                request, TestFixtures.source(image), BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(
            SourceState.PARTIAL,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(
            ProviderTerminalState.COMPLETED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(
            KernelRecord.FactEnd.Partial::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
        assertTrue(records.filterIsInstance<KernelRecord.ScalarCandidate>().isEmpty())
    }

    /** Verifies image search includes the first byte at a span end and handles chunk boundaries. */
    @Test
    fun imageSearchChecksTheFirstByteAtSpanEndAndAcrossChunkBoundary() {
        val first = TestFixtures.btf()
        val secondOffset = 64 + first.size
        val adjacent = ByteArray(secondOffset + first.size)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(adjacent, 56)
        ByteBuffer.wrap(adjacent).order(ByteOrder.LITTLE_ENDIAN).putLong(16, adjacent.size.toLong())
        first.copyInto(adjacent, 64)
        first.copyInto(adjacent, secondOffset)
        assertEquals(
            SourceState.BTF_AMBIGUOUS,
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(
                        TestFixtures.source(adjacent), BtfTarget.AARCH64_LE))
                .material()
                .state())

        val boundaryFirst = geometryOnlyBtf(65_472)
        val boundaryImage = ByteArray(65_536 + first.size)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(boundaryImage, 56)
        ByteBuffer.wrap(boundaryImage)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(16, boundaryImage.size.toLong())
        boundaryFirst.copyInto(boundaryImage, 64)
        first.copyInto(boundaryImage, 65_536)
        assertEquals(
            65_472, ByteBuffer.wrap(boundaryFirst).order(ByteOrder.LITTLE_ENDIAN).getInt(12) + 32)
        assertEquals(
            SourceState.BTF_AMBIGUOUS,
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(
                        TestFixtures.source(boundaryImage), BtfTarget.AARCH64_LE))
                .material()
                .state())

        val crossingOffset = 65_534
        val crossing = ByteArray(crossingOffset + first.size)
        "ARMd".toByteArray(Charsets.US_ASCII).copyInto(crossing, 56)
        ByteBuffer.wrap(crossing).order(ByteOrder.LITTLE_ENDIAN).putLong(16, crossing.size.toLong())
        first.copyInto(crossing, crossingOffset)
        val material =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(
                        TestFixtures.source(crossing), BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceState.READY, material.state())
        assertEquals(
            crossingOffset.toLong(), material.conversionSteps().single().inputOffset().toBits())
    }

    /** Verifies invalid headers outside claimed spans remain fatal on either side of a span. */
    @Test
    fun imageInvalidHeadersOutsideClaimedSpanRemainFatalBeforeOrAfterIt() {
        val valid = TestFixtures.btf()
        val malformed =
            ByteBuffer.allocate(24)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(0)
                .putInt(0)
                .putInt(16)
                .putInt(16)
                .putInt(8)
                .array()
        val before =
            ByteArray(64 + malformed.size + valid.size).also { image ->
                "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
                malformed.copyInto(image, 64)
                valid.copyInto(image, 64 + malformed.size)
            }
        val after =
            ByteArray(64 + valid.size + malformed.size).also { image ->
                "ARMd".toByteArray(Charsets.US_ASCII).copyInto(image, 56)
                valid.copyInto(image, 64)
                malformed.copyInto(image, 64 + valid.size)
            }
        for (image in listOf(before, after)) {
            val material =
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        TestSources.convertImage(
                            TestFixtures.source(image), BtfTarget.AARCH64_LE))
                    .material()
            assertEquals(SourceState.BTF_CORRUPT, material.state())
            assertNull(material.data())
        }
    }

    /** Verifies magic bytes inside a string payload are treated as data within a claimed span. */
    @Test
    fun imageStringPayloadMagicIsDataInsideClaimedSpan() {
        val table = ByteArray(120)
        val fields = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        fields
            .putShort(0, 0xeb9f.toShort())
            .put(2, 1)
            .put(3, 0)
            .putInt(4, 24)
            .putInt(8, 0)
            .putInt(12, 16)
            .putInt(16, 16)
            .putInt(20, 80)
            .putInt(24, 1)
            .putInt(28, 1 shl 24)
            .putInt(32, 4)
            .putInt(36, 32)
        table[41] = 'f'.code.toByte()
        table[42] = 'o'.code.toByte()
        table[43] = 'o'.code.toByte()
        table[44] = 0
        // Malformed and valid-looking magic live in the unreferenced outer string payload.
        fields.putShort(48, 0xeb9f.toShort()).put(50, 1).put(51, 0).putInt(52, 0)
        fields
            .putShort(56, 0xeb9f.toShort())
            .put(58, 1)
            .put(59, 0)
            .putInt(60, 24)
            .putInt(64, 0)
            .putInt(68, 16)
            .putInt(72, 16)
            .putInt(76, 8)
        val image = TestFixtures.image(table)

        // Independent string-table oracle: payload spans [40,120), starts/ends in NUL,
        // and both signatures sit within it rather than in a distinct table.
        assertEquals(120, table.size)
        assertEquals(0, table[40].toInt())
        assertEquals("foo", String(table, 41, 3, Charsets.US_ASCII))
        assertEquals(0, table[44].toInt())
        assertEquals(
            0xeb9f.toShort(), ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN).getShort(48))
        assertEquals(0, ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN).getInt(52))
        assertEquals(
            0xeb9f.toShort(), ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN).getShort(56))
        assertEquals(0, table.last().toInt())
        val material =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(
                        TestFixtures.source(image), BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceState.READY, material.state())
        assertEquals(
            table.toList(),
            material.data().asReadOnlyBuffer().let { buffer ->
                List(buffer.remaining()) { buffer.get() }
            })
        assertEquals(128L, material.conversionSteps().single().inputOffset().toBits())
    }

    /** Verifies all five public conversion routes return the same owned BTF table. */
    @Test
    fun allFivePublicConversionRoutesReturnTheSameOwnedBtfTable() {
        val btf = TestFixtures.btf()
        val image = TestFixtures.image(btf)
        val inputs =
            listOf(
                TestSources.convertRaw(TestFixtures.source(btf), BtfTarget.AARCH64_LE),
                TestSources.convertSysfs(
                    TestFixtures.source(btf), BtfTarget.AARCH64_LE),
                TestSources.convertBoot(
                    TestFixtures.source(TestFixtures.boot(image)), BtfTarget.AARCH64_LE),
                TestSources.convertImage(
                    TestFixtures.source(image), BtfTarget.AARCH64_LE),
                TestSources.convertElf(
                    TestFixtures.source(elf(btf)), BtfTarget.AARCH64_LE),
            )
        val materials =
            inputs.map { outcome ->
                val completed =
                    assertInstanceOf(BtfConversionOutcome.Completed::class.java, outcome)
                assertEquals(SourceState.READY, completed.material().state())
                completed.material()
            }
        assertEquals(
            listOf(
                SourceKind.RAW_BTF,
                SourceKind.SYSFS_BTF_VMLINUX,
                SourceKind.ANDROID_BOOT,
                SourceKind.ARM64_IMAGE,
                SourceKind.ELF_VMLINUX),
            materials.map { it.sourceKind() })
        materials.forEach { material ->
            assertEquals(btf.size, material.data().remaining())
            assertEquals(
                ByteBuffer.wrap(btf).asReadOnlyBuffer(), material.data().asReadOnlyBuffer())
        }
        assertEquals(0, materials[0].conversionSteps().size)
        assertEquals(0, materials[1].conversionSteps().size)
        assertEquals(2, materials[2].conversionSteps().size)
        assertEquals(1, materials[3].conversionSteps().size)
        assertEquals(1, materials[4].conversionSteps().size)
    }

    /**
     * Verifies public ARM64 image discovery finds a valid tail BTF after one million false headers.
     */
    @Test
    fun publicArm64ImageFindsValidTailBtfAfterOneMillionFalseMagicHeaders() {
        val falseHeaderCount = 1_000_001
        val falseHeaderBytes = 24
        val falseHeadersOffset = 64L
        val validBtfOffset = falseHeadersOffset + falseHeaderCount.toLong() * falseHeaderBytes
        val validBtfLength = 48
        val imageLength = validBtfOffset + validBtfLength
        val falseHeader =
            ByteBuffer.allocate(falseHeaderBytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0xffff_ffff.toInt())
                .putInt(16)
                .putInt(0xffff_ffff.toInt())
                .putInt(8)
                .array()
        val validBtf =
            ByteBuffer.allocate(validBtfLength)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0xeb9f.toShort())
                .put(1)
                .put(0)
                .putInt(24)
                .putInt(0)
                .putInt(16)
                .putInt(16)
                .putInt(8)
                .putInt(1)
                .putInt(1 shl 24)
                .putInt(4)
                .putInt(32)
                .put(
                    byteArrayOf(
                        0,
                        't'.code.toByte(),
                        'a'.code.toByte(),
                        'r'.code.toByte(),
                        'g'.code.toByte(),
                        'e'.code.toByte(),
                        't'.code.toByte(),
                        0))
                .array()
        val imageHeader =
            ByteArray(64).also {
                "ARMd".toByteArray(Charsets.US_ASCII).copyInto(it, 56)
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, imageLength)
            }

        // Independent byte oracle: validate the Image header, every synthetic false header's
        // signature and out-of-range offsets, then the exact tail BTF header/type/string bytes.
        assertEquals("ARMd", String(imageHeader, 56, 4, Charsets.US_ASCII))
        assertEquals(
            imageLength, ByteBuffer.wrap(imageHeader).order(ByteOrder.LITTLE_ENDIAN).getLong(16))
        val tail = ByteBuffer.wrap(validBtf).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f.toShort(), tail.getShort(0))
        assertEquals(1, tail.get(2).toInt())
        assertEquals(24, tail.getInt(4))
        assertEquals(0, tail.getInt(8))
        assertEquals(16, tail.getInt(12))
        assertEquals(16, tail.getInt(16))
        assertEquals(8, tail.getInt(20))
        assertEquals(1, tail.getInt(24))
        assertEquals(1 shl 24, tail.getInt(28))
        assertEquals(4, tail.getInt(32))
        assertEquals(32, tail.getInt(36))
        assertEquals("target\u0000", String(validBtf, 41, 7, Charsets.US_ASCII))

        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the virtual image size. */
                override fun size() = imageLength

                /** Reads the requested virtual image range. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    require(offset >= 0 && length > 0 && offset <= imageLength - length)
                    val bytes = ByteArray(length)
                    var cursor = offset
                    val end = offset + length
                    while (cursor < end) {
                        when {
                            cursor < 64L -> {
                                val count = minOf(end - cursor, 64L - cursor).toInt()
                                imageHeader.copyInto(
                                    bytes,
                                    (cursor - offset).toInt(),
                                    cursor.toInt(),
                                    cursor.toInt() + count)
                                cursor += count
                            }

                            cursor < validBtfOffset -> {
                                val count = minOf(end - cursor, validBtfOffset - cursor).toInt()
                                var copied = 0
                                while (copied < count) {
                                    val inHeader =
                                        ((cursor - falseHeadersOffset + copied) % falseHeaderBytes)
                                            .toInt()
                                    val part = minOf(count - copied, falseHeaderBytes - inHeader)
                                    falseHeader.copyInto(
                                        bytes,
                                        (cursor - offset).toInt() + copied,
                                        inHeader,
                                        inHeader + part)
                                    copied += part
                                }
                                cursor += count
                            }

                            else -> {
                                val count = (end - cursor).toInt()
                                validBtf.copyInto(
                                    bytes,
                                    (cursor - offset).toInt(),
                                    (cursor - validBtfOffset).toInt(),
                                    (cursor - validBtfOffset).toInt() + count)
                                cursor += count
                            }
                        }
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }

                /** Closes the virtual image source. */
                override fun close() = Unit
            }
        }

        // Read the entire false-header span in bounded chunks and independently establish that
        // exactly 1,000,001 signatures exist and both table offsets exceed each candidate's
        // remaining Image bytes, the resolver's Noise condition.
        var signatures = 0
        var scanOffset = falseHeadersOffset
        while (scanOffset < validBtfOffset) {
            val count = minOf(65_536L, validBtfOffset - scanOffset).toInt()
            val chunk =
                source.openRead().use { lease ->
                    lease.readFully(scanOffset, count).asReadOnlyBuffer()
                }
            for (index in 0 until count - 1) {
                if ((chunk.get(index).toInt() and 0xff) != 0x9f ||
                    (chunk.get(index + 1).toInt() and 0xff) != 0xeb)
                    continue
                val absolute = scanOffset + index
                if (absolute < falseHeadersOffset || absolute >= validBtfOffset) continue
                assertEquals(0, (absolute - falseHeadersOffset) % falseHeaderBytes)
                val at = index
                if (at + falseHeaderBytes <= count) {
                    val candidate = chunk.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    assertEquals(1, candidate.get(at + 2).toInt())
                    assertEquals(0, candidate.get(at + 3).toInt())
                    assertEquals(24, candidate.getInt(at + 4))
                    assertEquals(0xffff_ffffL, candidate.getInt(at + 8).toLong() and 0xffff_ffffL)
                    assertEquals(0xffff_ffffL, candidate.getInt(at + 16).toLong() and 0xffff_ffffL)
                } else {
                    val candidate =
                        source.openRead().use { lease ->
                            lease
                                .readFully(absolute, falseHeaderBytes)
                                .asReadOnlyBuffer()
                                .order(ByteOrder.LITTLE_ENDIAN)
                        }
                    assertEquals(1, candidate.get(2).toInt())
                    assertEquals(0, candidate.get(3).toInt())
                    assertEquals(24, candidate.getInt(4))
                    assertEquals(0xffff_ffffL, candidate.getInt(8).toLong() and 0xffff_ffffL)
                    assertEquals(0xffff_ffffL, candidate.getInt(16).toLong() and 0xffff_ffffL)
                }
                val available = imageLength - absolute
                assertTrue(0xffff_ffffL > available)
                signatures++
            }
            scanOffset += count
        }
        assertEquals(falseHeaderCount, signatures)

        val converted =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertImage(source, BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceKind.ARM64_IMAGE, converted.sourceKind())
        assertEquals(DetectedFormat.ARM64_IMAGE, converted.detectedFormat())
        assertEquals(SourceState.READY, converted.state())
        assertEquals(validBtfLength, converted.data().remaining())
        val step = converted.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.IMAGE_BTF_SLICE, step.operation())
        assertEquals(validBtfOffset, step.inputOffset().toBits())
        assertEquals(validBtfLength.toLong(), step.inputLength().toBits())
        assertEquals(validBtfLength.toLong(), step.outputByteCount().toBits())

        val query = FactQuery.typeSize("target", VerificationPolicy.RequireIndependentFamilies(1))
        val result =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(converted)))
        val report =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result).report()
                as ProviderFactReport
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
        val sourceReport = report.sources().single()
        assertEquals(SourceState.READY, sourceReport.state())
        val fact = report.result(query)
        assertEquals(FactState.VALUE, fact.state())
        assertTrue(fact.complete())
        assertTrue(fact.usable())
        assertEquals(
            4L,
            fact.candidates().single().value().let {
                (it as FactValue.OffsetValue).value().toBits()
            })
        val location =
            assertInstanceOf(
                EvidenceLocation.ViewAndLeaf::class.java,
                fact.candidates().single().evidence().single().location())
        assertEquals(
            listOf(step.operation()),
            (location.provenance() as ViewProvenance.SingleSourcePath).steps().map {
                it.operation()
            })
        assertEquals(
            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(12)),
            location.viewLocation())
        // Evidence covers the complete BTF type record; the IMAGE_BTF_SLICE step retains
        // the enclosing Image coordinates separately.
        val leafRange = location.leafLocation() as EvidenceLocation.ArtifactByteRange
        assertEquals(validBtfOffset + 24L, leafRange.offset().toBits())
        assertEquals(12L, leafRange.length().toBits())
        assertTrue(leafRange.offset().toBits() <= imageLength - leafRange.length().toBits())
    }

    /**
     * Verifies public raw conversion distinguishes read-resource and cleanup terminals after
     * discovery.
     */
    @Test
    fun publicRawConversionKeepsReadResourceAndCleanupTerminalsDistinctAfterDiscovery() {
        val btf = TestFixtures.btf()
        /** Creates a source that fails at the selected operation. */
        fun source(fault: String): ArtifactSource = ArtifactSource {
            if (fault == "open") throw IOException("controlled open failure")
            object : ArtifactSource.ReadLease {
                /** Returns the fault-injecting source size. */
                override fun size() = btf.size.toLong()

                /** Reads from the fault-injecting source and applies its configured failure. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset == 0L && length == btf.size)
                        when (fault) {
                            "read" -> throw IOException("controlled table read failure")
                            "oom",
                            "oom_cleanup" ->
                                throw OutOfMemoryError("controlled table allocation failure")
                            "contract" ->
                                return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(
                                            btf.copyOfRange(
                                                offset.toInt(), offset.toInt() + length - 1))
                                        .asReadOnlyBuffer())
                        }
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(btf.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the fault-injecting source. */
                override fun close() {
                    if (fault == "oom_cleanup") throw IOException("controlled lease close failure")
                }
            }
        }

        val read = TestSources.convertRaw(source("read"), BtfTarget.AARCH64_LE)
        val readMaterial =
            assertInstanceOf(BtfConversionOutcome.Completed::class.java, read).material()
        assertEquals(SourceState.READ_FAILED, readMaterial.state())
        assertEquals(DetectedFormat.RAW_BTF, readMaterial.detectedFormat())
        assertNull(readMaterial.data())

        val open =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    TestSources.convertRaw(source("open"), BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceState.READ_FAILED, open.state())
        assertEquals("input.open_failed", open.reasonCode().value())

        val contract =
            assertInstanceOf(
                BtfConversionOutcome.Failed::class.java,
                TestSources.convertRaw(source("contract"), BtfTarget.AARCH64_LE))
        assertEquals(FailureStage.COORDINATION, contract.stage())
        assertEquals("input.source_contract", contract.failure().detailCode().value())

        val oom =
            assertInstanceOf(
                BtfConversionOutcome.Failed::class.java,
                TestSources.convertRaw(source("oom"), BtfTarget.AARCH64_LE))
        assertEquals(FailureStage.RESOURCE, oom.stage())
        assertEquals("resource.allocation_failed", oom.failure().detailCode().value())

        val cleanup =
            assertInstanceOf(
                BtfConversionOutcome.Failed::class.java,
                TestSources.convertRaw(source("oom_cleanup"), BtfTarget.AARCH64_LE))
        assertEquals(FailureStage.CLEANUP, cleanup.stage())
        assertEquals("resource.cleanup_failed", cleanup.failure().detailCode().value())
    }

    /** Verifies the ELF route returns an owned BTF table and direct report. */
    @Test
    fun elfRouteReturnsOwnedBtfAndDirectReport() {
        val btf = TestFixtures.btf()
        val bytes = elf(btf + ByteArray(16))
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val extractor = EngineBridge
        val material =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    extractor.convertBtf(
                        TestSources.borrow(TestFixtures.source(bytes, opens, closes)),
                        SourceKind.ELF_VMLINUX,
                        BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceKind.ELF_VMLINUX, material.sourceKind())
        assertEquals(DetectedFormat.ELF, material.detectedFormat())
        assertEquals(SourceState.READY, material.state())
        assertEquals(btf.size, material.data()!!.remaining())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        val step = material.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
        assertEquals(UInt64.fromBits(512), step.inputOffset())
        assertEquals(UInt64.fromBits((btf.size + 16).toLong()), step.inputLength())
        assertEquals(UInt64.fromBits(btf.size.toLong()), step.outputByteCount())
        assertEquals(DetectedFormat.RAW_BTF, step.outputFormat())
        val query = FactQuery.memberOffset("foo", "bar")
        val request = AnalysisRequest.of(query)
        val outcome =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(material)))
        val report =
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome).report()
                as ProviderFactReport
        assertEquals(
            UInt64.fromBits(4),
            (report.result(query).candidates().single().value() as FactValue.OffsetValue).value())
        assertEquals(SourceKind.ELF_VMLINUX, report.sources().single().sourceKind())
        assertEquals(1, opens.get())
    }

    /** Verifies prepared ELF BTF preserves the padded section prefix mapping. */
    @Test
    fun directPreparedElfBtfPreservesPaddedSectionPrefixMapping() {
        val btf = TestFixtures.btf()
        val bytes = elf(btf + ByteArray(16))
        val prepared =
            assertInstanceOf(
                PreparationOutcome.Ready::class.java,
                KernelResources.prepare(TestSources.elfVmlinux(TestFixtures.source(bytes))))
        val owner = prepared.resources()
        try {
            val table = assertInstanceOf(BtfTable::class.java, owner.resources().single())
            assertEquals(1, table.origin().steps().size)
            val step = table.origin().steps().single()
            assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
            assertEquals(512L, step.inputOffset().toBits())
            assertTrue(step.inputLength().toBits() > step.outputByteCount().toBits())
            assertEquals((btf.size + 16).toLong(), step.inputLength().toBits())
            assertEquals(btf.size.toLong(), step.outputByteCount().toBits())
            assertEquals(1, table.origin().mappings().size)
            val originMapping =
                assertInstanceOf(
                    CoordinateMapping.Exact::class.java, table.origin().mappings().single())
            assertEquals(step.inputOffset(), originMapping.inputOffset())
            assertEquals(UInt64.fromBits(0), originMapping.outputOffset())
            assertEquals(step.outputByteCount(), originMapping.length())

            val query = FactQuery.memberOffset("foo", "bar")
            val report =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        KernelExtractors.btf().extract(AnalysisRequest.of(query), table))
                    .report() as ProviderFactReport
            assertEquals(bytes.size.toLong(), report.sources().single().sourceByteCount().toBits())
            val location =
                assertInstanceOf(
                    EvidenceLocation.ViewAndLeaf::class.java,
                    report.result(query).candidates().single().evidence().single().location())
            val provenance =
                assertInstanceOf(ViewProvenance.SingleSourcePath::class.java, location.provenance())
            val conversion = provenance.steps().single()
            assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, conversion.operation())
            assertEquals(step.inputOffset(), conversion.inputOffset())
            assertEquals(step.inputLength(), conversion.inputLength())
            val exact = assertInstanceOf(CoordinateMapping.Exact::class.java, conversion.mapping())
            assertEquals(step.outputByteCount(), exact.length())
            assertTrue(
                java.math
                    .BigInteger(exact.length().toUnsignedString())
                    .compareTo(java.math.BigInteger(conversion.inputLength().toUnsignedString())) <=
                    0)

            val legacyMaterial =
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        EngineBridge.convertBtf(
                            TestSources.borrow(TestFixtures.source(bytes)),
                            SourceKind.ELF_VMLINUX,
                            BtfTarget.AARCH64_LE))
                    .material()
            val legacy =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                            .extract(
                                AnalysisRequest.of(query),
                                BtfInput.Materials(listOf(legacyMaterial))))
                    .report() as ProviderFactReport
            val analyzer =
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        PreparedAnalyzerTestSupport.analyze(
                            AnalysisRequest.of(query),
                            TestSources.inputVmlinux(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)))
                    .report() as CombinedFactReport
            val expectedValue = report.result(query).candidates().single().value()
            assertEquals(expectedValue, legacy.result(query).candidates().single().value())
            assertEquals(expectedValue, analyzer.result(query).candidates().single().value())
        } finally {
            owner.close()
        }
    }

    /**
     * Verifies big-endian ELF and executable images are accepted while a wrong target is rejected.
     */
    @Test
    fun bigEndianAndExecutableAreAcceptedButWrongTargetIsNot() {
        val big = elf(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN), ByteOrder.BIG_ENDIAN)
        assertEquals(SourceState.READY, convert(big, BtfTarget.AARCH64_BE).state())
        assertEquals(SourceState.TARGET_MISMATCH, convert(big).state())
        val executable = edit(elf()) { it.putShort(16, 2.toShort()) }
        assertEquals(SourceState.READY, convert(executable).state())
        val btfWrongEndian = elf(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN))
        assertEquals(SourceState.BTF_CORRUPT, convert(btfWrongEndian).state())
    }

    /**
     * Verifies a public big-endian ELF BTF report against independent enum and type expectations.
     */
    @Test
    fun publicBigEndianElfBtfReportMatchesIndependentEnumAndTypeOracle() {
        val btf = TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN)
        val bytes = elf(btf, ByteOrder.BIG_ENDIAN)
        val elfOracle = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        assertEquals(64L, elfOracle.getLong(40))
        assertEquals(64, elfOracle.getShort(58).toInt() and 0xffff)
        assertEquals(4, elfOracle.getShort(60).toInt() and 0xffff)
        assertEquals(1, elfOracle.getShort(62).toInt() and 0xffff)
        assertEquals(512L, elfOracle.getLong(64 + 2 * 64 + 24))
        assertEquals(btf.size.toLong(), elfOracle.getLong(64 + 2 * 64 + 32))
        val btfOracle = ByteBuffer.wrap(btf).order(ByteOrder.BIG_ENDIAN)
        assertEquals(0xeb9f, btfOracle.getShort(0).toInt() and 0xffff)
        assertEquals(1, btfOracle.get(2).toInt())
        assertEquals(24, btfOracle.getInt(4))
        assertEquals(24, btfOracle.getInt(12))
        assertEquals(24, btfOracle.getInt(16))
        assertEquals(1, btfOracle.getInt(24))
        assertEquals((19 shl 24) or 1 or Int.MIN_VALUE, btfOracle.getInt(28))
        assertEquals(8, btfOracle.getInt(32))
        assertEquals(7, btfOracle.getInt(36))
        assertEquals(-7, btfOracle.getInt(40).toLong() or (btfOracle.getInt(44).toLong() shl 32))
        assertEquals('e'.code.toByte(), btf[49])
        assertEquals('v'.code.toByte(), btf[55])

        val converted =
            (TestSources.convertElf(TestFixtures.source(bytes), BtfTarget.AARCH64_BE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READY, converted.state())
        assertEquals(DetectedFormat.ELF, converted.detectedFormat())
        assertArrayEquals(
            btf,
            ByteArray(converted.data().remaining()).also { converted.data().asReadOnlyBuffer().get(it) })
        val step = converted.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
        assertEquals(512L, step.inputOffset().toBits())
        assertEquals(btf.size.toLong(), step.inputLength().toBits())
        assertEquals(DetectedFormat.RAW_BTF, step.outputFormat())
        assertEquals(btf.size.toLong(), step.outputByteCount().toBits())

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val enumQuery = FactQuery.enumValue("enumx", "value", policy)
        val sizeQuery = FactQuery.typeSize("enumx", policy)
        val request = AnalysisRequest(listOf(enumQuery, sizeQuery))
        val extraction =
            io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess.provider()
                .extract(request, BtfInput.Materials(listOf(converted)))
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val enumResult: FactResult<FactValue.SignedValue> = report.result(enumQuery)
        assertTrue(enumResult.usable())
        assertEquals(-7, enumResult.candidates().single().value().value())
        val sizeResult: FactResult<FactValue.OffsetValue> = report.result(sizeQuery)
        assertTrue(sizeResult.usable())
        assertEquals(8L, sizeResult.candidates().single().value().value().toBits())
        val source = report.sources().single()
        assertEquals(SourceKind.ELF_VMLINUX, source.sourceKind())
        assertEquals(DetectedFormat.ELF, source.detectedFormat())
        assertEquals(SourceState.READY, source.state())
        val enumLocation =
            assertInstanceOf(
                EvidenceLocation.ViewAndLeaf::class.java,
                enumResult.candidates().single().evidence().single().location())
        val sizeLocation =
            assertInstanceOf(
                EvidenceLocation.ViewAndLeaf::class.java,
                sizeResult.candidates().single().evidence().single().location())
        assertEquals(
            listOf(step.operation()),
            (enumLocation.provenance() as ViewProvenance.SingleSourcePath).steps().map {
                it.operation()
            })
        assertEquals(
            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(36), UInt64.fromBits(12)),
            enumLocation.leafLocation())
        assertEquals(
            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(12)),
            sizeLocation.leafLocation())

        val wrongEndianBtf = elf(btf, ByteOrder.LITTLE_ENDIAN)
        val wrongEndian =
            (TestSources.convertElf(
                    TestFixtures.source(wrongEndianBtf), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.BTF_CORRUPT, wrongEndian.state())
        assertNull(wrongEndian.data())
        assertEquals("btf.malformed", wrongEndian.reasonCode().value())
    }

    /** Verifies absent, duplicate, and wrong-route candidates retain distinct outcomes. */
    @Test
    fun absentDuplicateAndWrongRouteStayDistinct() {
        assertEquals(SourceState.BTF_ABSENT, convert(edit(elf()) { it.putInt(192, 16) }).state())
        assertEquals(SourceState.BTF_AMBIGUOUS, convert(elf(count = 5, duplicate = true)).state())
        val noSections =
            edit(elf()) { it.putLong(40, 0L).putShort(60, 0.toShort()).putShort(62, 0.toShort()) }
        assertEquals(SourceState.BTF_ABSENT, convert(noSections).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED, convert(TestFixtures.btf()).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(elf(), kind = SourceKind.RAW_BTF).state())
    }

    /** Verifies malformed ELF headers and sentinels are reported as source corruption. */
    @Test
    fun malformedHeadersAndSentinelsAreSourceCorrupt() {
        assertEquals(SourceState.SOURCE_CORRUPT, convert(elf().copyOf(40)).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(edit(elf()) { it.putShort(52, 32.toShort()) }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(edit(elf()) { it.putLong(40, Long.MAX_VALUE) }).state())
        assertEquals(SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putInt(68, 1) }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(
                    edit(elf()) {
                        it.putLong(40, 0L).putShort(60, 0.toShort()).putShort(62, 1.toShort())
                    })
                .state())
        assertEquals(
            SourceState.SOURCE_CORRUPT,
            convert(edit(elf()) { it.putLong(224, Long.MAX_VALUE) }).state())
    }

    /** Verifies unsupported ELF and section features receive typed failure reasons. */
    @Test
    fun unsupportedElfAndSectionFeaturesAreTyped() {
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.put(4, 1.toByte()) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.put(5, 3.toByte()) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(edit(elf()) { it.putShort(18, 62.toShort()) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(20, 2) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(48, 1) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(edit(elf()) { it.putShort(58, 32.toShort()) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(edit(elf()) { it.putShort(62, 0.toShort()) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(edit(elf()) { it.putLong(136, 0x800L) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED,
            convert(edit(elf()) { it.putLong(200, 0x800L) }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(edit(elf()) { it.putInt(196, 8) }).state())
    }

    /** Verifies name-table boundaries and BTF header failures receive typed results. */
    @Test
    fun nameTableBoundariesAndBtfHeaderFailuresAreTyped() {
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.put(320, 1.toByte()) }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.put(344, 1.toByte()) }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(elf()) { it.putInt(192, 1000) }).state())
        assertEquals(
            SourceState.BTF_CORRUPT, convert(edit(elf()) { it.put(512, 1.toByte()) }).state())
        assertEquals(SourceState.BTF_CORRUPT, convert(edit(elf()) { it.putLong(224, 0L) }).state())
        val emptyNames =
            edit(elf()) { it.putLong(160, 0L).putInt(128, 0).putInt(192, 0).putInt(256, 0) }
        assertEquals(SourceState.BTF_ABSENT, convert(emptyNames).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(emptyNames) { it.putInt(192, 11) }).state())
    }

    /** Verifies extended section count and name index are accepted within the configured cap. */
    @Test
    fun extendedCountAndNameIndexAreAcceptedWithinTheCap() {
        val bytes = elf(count = 65_536, nameIndex = 65_535)
        val extended =
            edit(bytes) {
                it.putShort(60, 0.toShort()).putShort(62, 0xffff.toShort())
                it.putLong(96, 65_536L).putInt(104, 65_535)
            }
        assertEquals(SourceState.READY, convert(extended).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(extended) { it.putLong(96, 57L) }).state())
        assertEquals(
            SourceState.SOURCE_CORRUPT, convert(edit(extended) { it.putInt(104, 57) }).state())
    }

    /** Verifies extended section counts and name tables beyond former caps against a raw oracle. */
    @Test
    fun extendedSectionCountAndNameTablesCrossFormerCapsWithRawOracle() {
        val sectionCount = 65_537
        val sectionTableEnd = 64L + sectionCount * ElfSectionCodec.SECTION_BYTES
        val extended =
            edit(elf(count = sectionCount)) {
                it.putShort(60, 0.toShort()).putLong(96, sectionCount.toLong())
            }
        val header = ByteBuffer.wrap(extended).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, header.getShort(58).toInt() and 0xffff)
        assertEquals(0, header.getShort(60).toInt() and 0xffff)
        assertEquals(sectionCount.toLong(), header.getLong(96))
        assertEquals(1, header.getShort(62).toInt() and 0xffff)
        assertEquals(sectionTableEnd, header.getLong(64 + 64 + 24))
        assertEquals(names.size.toLong(), header.getLong(64 + 64 + 32))
        assertEquals(11, header.getInt(64 + 2 * 64))
        assertEquals(1, header.getInt(64 + 2 * 64 + 4))
        assertEquals(sectionTableEnd + 192, header.getLong(64 + 2 * 64 + 24))
        assertEquals(TestFixtures.btf().size.toLong(), header.getLong(64 + 2 * 64 + 32))
        val sectionMaterial =
            (TestSources.convertElf(TestFixtures.source(extended), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READY, sectionMaterial.state())
        assertEquals(TestFixtures.btf().size, sectionMaterial.data().remaining())

        /** Builds an ELF fixture whose section-name table has the requested size. */
        fun elfWithNameTableSize(nameSize: Int): ByteArray {
            val btf = TestFixtures.btf()
            val base = elf(btf)
            val newBtfOffset = 320 + nameSize
            val result = ByteArray(newBtfOffset + btf.size)
            base.copyInto(result, 0, 0, 320)
            names.copyInto(result, 320)
            btf.copyInto(result, newBtfOffset)
            ByteBuffer.wrap(result)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(160, nameSize.toLong())
                .putLong(216, newBtfOffset.toLong())
            return result
        }
        for (nameSize in listOf(1_048_576, 1_048_577)) {
            val bytes = elfWithNameTableSize(nameSize)
            val raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(nameSize.toLong(), raw.getLong(160))
            assertEquals(320L, raw.getLong(64 + 64 + 24))
            assertEquals(320L + nameSize, raw.getLong(64 + 2 * 64 + 24))
            assertEquals(TestFixtures.btf().size.toLong(), raw.getLong(64 + 2 * 64 + 32))
            val material =
                (TestSources.convertElf(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)
                        as BtfConversionOutcome.Completed)
                    .material()
            assertEquals(SourceState.READY, material.state())
            assertEquals(TestFixtures.btf().size, material.data().remaining())
        }

        val base = elf()
        val btfAtMax = edit(base) { it.putLong(224, Integer.MAX_VALUE.toLong()) }
        val declared = 512L + Integer.MAX_VALUE
        val within =
            (TestSources.convertElf(
                    virtualSource(btfAtMax, declared), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READY, within.state())
        assertEquals(
            UInt64.fromBits(Integer.MAX_VALUE.toLong()),
            within.conversionSteps().single().inputLength())
        val tooLarge = edit(base) { it.putLong(224, Integer.MAX_VALUE.toLong() + 1) }
        val oversizedSection =
            (TestSources.convertElf(
                    virtualSource(tooLarge, declared + 1), BtfTarget.AARCH64_LE)
                    as BtfConversionOutcome.Completed)
                .material()
        assertEquals(SourceState.READY, oversizedSection.state())
        assertEquals(TestFixtures.btf().size, oversizedSection.data().remaining())
        assertEquals(
            UInt64.fromBits(Integer.MAX_VALUE.toLong() + 1),
            oversizedSection.conversionSteps().single().inputLength())
    }

    /**
     * Verifies read failure preserves ELF format reporting while close failure discards material.
     */
    @Test
    fun readFailureKeepsElfFormatAndCloseFailureDiscardsMaterial() {
        val bytes = elf()
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the fault-injecting ELF source size. */
                override fun size() = bytes.size.toLong()

                /** Reads from the fault-injecting ELF source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (reads.incrementAndGet() == 3) throw IOException("read failed")
                    return ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())
                }

                /** Closes the fault-injecting ELF source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        val result =
            ExtractionCoordinator.convert(
                TestSources.borrow(source), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                as BtfConversionOutcome.Completed
        assertEquals(SourceState.READ_FAILED, result.material().state())
        assertEquals(DetectedFormat.ELF, result.material().detectedFormat())
        assertEquals(UInt64.fromBits(bytes.size.toLong()), result.material().sourceByteCount())
        assertTrue(result.material().conversionSteps().isEmpty())
        assertEquals(1, closes.get())
        val badClose = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the source size for a close-failure fixture. */
                override fun size() = bytes.size.toLong()

                /** Reads a range from the close-failure source. */
                override fun readFully(offset: Long, length: Int) =
                    ModelSupport.copyBytes(
                        ByteBuffer.wrap(bytes.copyOfRange(offset.toInt(), offset.toInt() + length))
                            .asReadOnlyBuffer())

                /** Closes the close-failure source and triggers its configured cleanup fault. */
                override fun close() {
                    throw IOException("close failed")
                }
            }
        }
        assertEquals(
            FailureStage.CLEANUP,
            (ExtractionCoordinator.convert(
                    TestSources.borrow(badClose), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits)
                    as BtfConversionOutcome.Failed)
                .stage())
    }

    /**
     * Verifies interruption cancels before source open or during reading and closes an acquired
     * lease.
     */
    @Test
    fun interruptCancelsBeforeOpeningOrDuringReadAndClosesLease() {
        val bytes = elf()
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val source = TestFixtures.source(bytes, opens, closes)
        try {
            Thread.currentThread().interrupt()
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                ExtractionCoordinator.convert(
                    TestSources.borrow(source), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits))
            assertEquals(0, opens.get())
        } finally {
            Thread.interrupted()
        }
        val interrupted = ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the source size for interruption tests. */
                override fun size() = bytes.size.toLong()

                /** Reads a requested range from the interruption test source. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    Thread.currentThread().interrupt()
                    throw IOException("interrupted")
                }

                /** Closes the interruption test source. */
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
        try {
            assertEquals(
                BtfConversionOutcome.Cancelled(CancellationReason.CALLER_REQUEST),
                ExtractionCoordinator.convert(
                    TestSources.borrow(interrupted), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE, limits))
            assertTrue(Thread.currentThread().isInterrupted)
            assertEquals(1, closes.get())
        } finally {
            Thread.interrupted()
        }
    }
}
