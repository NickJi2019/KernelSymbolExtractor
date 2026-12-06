package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import java.io.RandomAccessFile
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

internal class BtfEvidenceProviderTest {
    @Test fun cumulativeObservationCountsUseLongAcrossSourcesButCandidateListsStayIntBounded() {
        assertEquals(Int.MAX_VALUE.toLong() + 1L,
            BtfEvidenceProvider.checkedObservationTotal(Int.MAX_VALUE.toLong(), 1L, Long.MAX_VALUE))
        assertThrows(UnrepresentableBtfCount::class.java) {
            BtfEvidenceProvider.checkedObservationTotal(Long.MAX_VALUE, 1L, Long.MAX_VALUE)
        }
        assertThrows(EvidenceReconciler.LimitExceeded::class.java) {
            BtfEvidenceProvider.checkedObservationTotal(64L, 1L, 64L)
        }
        assertThrows(UnrepresentableBtfCount::class.java) {
            BtfEvidenceProvider.checkedCandidateTotal(Int.MAX_VALUE.toLong(), 1L, Int.MAX_VALUE)
        }
    }

    @Test fun publicFromRawAndMaterialsExtractPreserveValidFormerLimitPlusOneBytes() {
        val tableSize = 134_217_729
        val stringLength = tableSize - 40
        val bytes = largeValidBtfPrefix(tableSize)
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = sparseSource(tableSize.toLong(), listOf(0L to bytes), opens, closes, reads)
        val conversion: BtfConversionOutcome = KernelBtfConversions.fromRaw(source, BtfTarget.AARCH64_LE)
        val material = (conversion as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READY, material.state())
        assertEquals(DetectedFormat.RAW_BTF, material.detectedFormat())
        assertEquals(tableSize, material.data().size())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 100)

        assertFullLargeBtfOracle(material.data(), tableSize, bytes)

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val query = FactQuery.typeSize("int", policy)
        val request = AnalysisRequest(listOf(query))
        val extraction: ExtractionOutcome<ProviderFactReport> = KernelExtractors.btf().extract(
            request, BtfInput.Materials(listOf(material)))
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val fact: FactResult<FactValue.OffsetValue> = report.result(query)
        assertTrue(fact.usable())
        val value = fact.candidates().single().value() as FactValue.OffsetValue
        assertEquals(4L, value.value().toBits())
    }

    @Test fun publicAndroidBootConversionStreamsEmbeddedFormerLimitPlusOneBtf() {
        val tableSize = 134_217_729
        val btfPrefix = largeValidBtfPrefix(tableSize)
        val imageSize = 128L + tableSize
        val tableOffset = 4096L + 128L
        val bootHeader = ByteArray(4096).also {
            "ANDROID!".toByteArray().copyInto(it)
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, imageSize.toInt()).putInt(20, 1580).putInt(40, 4)
        }
        val imageHeader = ByteArray(64).also { "ARMd".toByteArray().copyInto(it, 56) }
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = sparseSource(4096L + imageSize,
            listOf(0L to bootHeader, 4096L to imageHeader, tableOffset to btfPrefix),
            opens, closes, reads)
        val conversion: BtfConversionOutcome = KernelBtfConversions.fromAndroidBoot(
            source, BtfTarget.AARCH64_LE)
        val material = (conversion as BtfConversionOutcome.Completed).material()
        assertEquals(SourceKind.ANDROID_BOOT, material.sourceKind())
        assertEquals(DetectedFormat.ANDROID_BOOT, material.detectedFormat())
        assertEquals(SourceState.READY, material.state())
        assertEquals(tableSize, material.data().size())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 100)
        assertEquals(listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
            ArtifactConversionOperation.IMAGE_BTF_SLICE), material.conversionSteps().map { it.operation() })
        assertFullLargeBtfOracle(material.data(), tableSize, btfPrefix)
    }

    @Test fun publicRawConversionAndExtractionUseJavaIntRepresentationBoundaryWithoutAllocation() {
        val tableSize = Int.MAX_VALUE.toLong() + 1L
        val prefix = largeValidBtfPrefix(tableSize)
        val converted: BtfConversionOutcome = KernelBtfConversions.fromRaw(
            sparseSource(tableSize, listOf(0L to prefix)), BtfTarget.AARCH64_LE)
        val material = (converted as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.LIMIT_EXCEEDED, material.state())
        assertEquals("btf.limit_exceeded", material.reasonCode().value())
        assertNull(material.data())

        val query = FactQuery.typeSize("int",
            VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val extraction: ExtractionOutcome<ProviderFactReport> = KernelExtractors.btf().extract(
            request, BtfInput.Raw(sparseSource(tableSize, listOf(0L to prefix)), BtfTarget.AARCH64_LE))
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertFalse(report.result(query).usable())
        assertTrue(report.result(query).candidates().isEmpty())
        assertEquals(SourceState.LIMIT_EXCEEDED,
            report.sources().single().state())
    }

    private fun <T> measure(label: String, action: () -> T): T {
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        val start = System.nanoTime()
        val value = action()
        val elapsedMillis = (System.nanoTime() - start) / 1_000_000.0
        val peakPoolBytes = pools.sumOf { it.peakUsage.used }
        println("KSE_REAL_SAMPLE $label elapsed_ms=$elapsedMillis heap_pool_peak_sum_bytes=$peakPoolBytes")
        return value
    }

    private fun sparseSource(size: Long, segments: List<Pair<Long, ByteArray>>,
        opens: AtomicInteger = AtomicInteger(), closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()): ArtifactSource = ArtifactSource {
        opens.incrementAndGet()
        object : ArtifactSource.ReadLease {
            override fun size() = size
            override fun readFully(offset: Long, length: Int): ByteChunk {
                reads.incrementAndGet()
                require(offset >= 0 && length > 0 && offset <= size && length.toLong() <= size - offset)
                val block = ByteArray(length)
                val end = offset + length
                for ((segmentOffset, segment) in segments) {
                    val overlapStart = maxOf(offset, segmentOffset)
                    val overlapEnd = minOf(end, segmentOffset + segment.size)
                    if (overlapStart < overlapEnd) {
                        segment.copyInto(block, (overlapStart - offset).toInt(),
                            (overlapStart - segmentOffset).toInt(), (overlapEnd - segmentOffset).toInt())
                    }
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(block).asReadOnlyBuffer())
            }
            override fun close() { closes.incrementAndGet() }
        }
    }

    private fun largeValidBtfPrefix(tableSize: Int): ByteArray {
        val stringsLength = tableSize - 40
        return ByteBuffer.allocate(45).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0, 0xeb9f.toShort()).put(2, 1).put(3, 0)
            putInt(4, 24).putInt(8, 0).putInt(12, 16)
                .putInt(16, 16).putInt(20, stringsLength)
            putInt(24, 1).putInt(28, 1 shl 24).putInt(32, 4).putInt(36, 32)
            put(41, 'i'.code.toByte()).put(42, 'n'.code.toByte()).put(43, 't'.code.toByte())
        }.array()
    }

    private fun largeValidBtfPrefix(tableSize: Long): ByteArray {
        val stringsLength = tableSize - 40L
        require(stringsLength in 1L..0xffff_ffffL)
        return ByteBuffer.allocate(45).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0, 0xeb9f.toShort()).put(2, 1).put(3, 0)
            putInt(4, 24).putInt(8, 0).putInt(12, 16)
                .putInt(16, 16).putInt(20, stringsLength.toInt())
            putInt(24, 1).putInt(28, 1 shl 24).putInt(32, 4).putInt(36, 32)
            put(41, 'i'.code.toByte()).put(42, 'n'.code.toByte()).put(43, 't'.code.toByte())
        }.array()
    }

    private fun assertFullLargeBtfOracle(data: BtfData, tableSize: Int, prefix: ByteArray) {
        val expectedDigest = MessageDigest.getInstance("SHA-256")
        expectedDigest.update(prefix)
        val zeroes = ByteArray(1 shl 20)
        var zeroCount = tableSize - prefix.size
        while (zeroCount > 0) {
            val count = minOf(zeroCount, zeroes.size)
            expectedDigest.update(zeroes, 0, count)
            zeroCount -= count
        }
        val actualDigest = MessageDigest.getInstance("SHA-256")
        actualDigest.update(data.asReadOnlyBuffer())
        assertArrayEquals(expectedDigest.digest(), actualDigest.digest())
        val copied = data.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xeb9f, copied.getShort(0).toInt() and 0xffff)
        assertEquals(24, copied.getInt(4))
        assertEquals(16, copied.getInt(12))
        assertEquals(16, copied.getInt(16))
        assertEquals(tableSize - 40, copied.getInt(20))
        assertEquals(1, copied.getInt(24))
        assertEquals(1 shl 24, copied.getInt(28))
        assertEquals(4, copied.getInt(32))
        assertEquals(32, copied.getInt(36))
        assertEquals('i'.code.toByte(), copied.get(41))
        assertEquals('t'.code.toByte(), copied.get(43))
        assertEquals(0.toByte(), copied.get(44))
        assertEquals(0.toByte(), copied.get(tableSize - 1))
    }

    private fun convert(bytes: ByteArray, kind: SourceKind = SourceKind.RAW_BTF,
        target: BtfTarget = BtfTarget.AARCH64_LE,
        limits: ExtractionLimits = TestFixtures.limits(),
        opens: AtomicInteger = AtomicInteger(), closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()): BtfMaterial =
        assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            ExtractionCoordinator.convert(TestFixtures.source(bytes, opens, closes, reads),
                kind, target, limits)).material()

    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    private fun member(typeName: String, vararg path: String) =
        FactQuery.memberOffset(typeName, path.toList(), policy)

    private fun size(typeName: String) = FactQuery.typeSize(typeName, policy)

    private fun layout(typeName: String) = FactQuery.structLayout(typeName, policy)

    private fun report(request: AnalysisRequest, materials: List<BtfMaterial>): ProviderFactReport {
        val outcome = KernelExtractors.btf().extract(request, BtfInput.Materials(materials))
        return assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome).report()
                as ProviderFactReport
    }

    private fun fileSource(path: Path, base: Long = 0L,
        length: Long = Files.size(path) - base): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            override fun size() = length
            override fun readFully(offset: Long, count: Int): ByteChunk {
                val bytes = ByteArray(count)
                file.seek(base + offset)
                file.readFully(bytes)
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }
            override fun close() = file.close()
        }
    }

    @Test fun rawAndSysfsAreDifferentSourceKindsButSameDetectedFormat() {
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val bytes = TestFixtures.btf()
        val raw = convert(bytes, opens = opens, closes = closes, reads = reads)
        val sysfs = convert(bytes, SourceKind.SYSFS_BTF_VMLINUX)
        assertEquals(SourceState.READY, raw.state())
        assertEquals(SourceKind.RAW_BTF, raw.sourceKind())
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX, sysfs.sourceKind())
        assertEquals(DetectedFormat.RAW_BTF, sysfs.detectedFormat())
        assertTrue(raw.conversionSteps().isEmpty())
        assertEquals(bytes.size, raw.data()!!.size())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        val before = reads.get()
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(raw))
        assertEquals(before, reads.get())
        val fact = result.result(query)
        assertEquals(FactState.VALUE, fact.state())
        assertEquals(FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
            fact.candidates().single().value())
        assertEquals(VerificationLevel.SINGLE_SOURCE, fact.candidates().single().evidenceLevel())
        assertEquals(SourceKind.RAW_BTF, result.sources().single().sourceKind())
    }

    @Test fun bootAndImageRoutesExposeCompletedSlices() {
        val image = TestFixtures.image(TestFixtures.btf())
        val boot = convert(TestFixtures.boot(image), SourceKind.ANDROID_BOOT)
        val rawImage = convert(image, SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.READY, boot.state())
        assertEquals(SourceState.READY, rawImage.state())
        assertEquals(listOf(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
            ArtifactConversionOperation.IMAGE_BTF_SLICE),
            boot.conversionSteps().map { it.operation() })
        assertEquals(1, rawImage.conversionSteps().size)
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(boot, rawImage))
        assertEquals(2, result.sources().size)
        assertEquals(VerificationLevel.SINGLE_SOURCE,
            result.result(query).candidates().single().evidenceLevel())
    }

    @Test fun absentMalformedWrongRouteAndTargetMismatchAreDistinct() {
        val absent = convert(TestFixtures.image(null), SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.BTF_ABSENT, absent.state())
        val query = member("foo", "bar")
        val noTable = report(AnalysisRequest.of(query), listOf(absent))
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, noTable.attempts().single().terminal())
        assertEquals(FactState.NO_CANDIDATE, noTable.result(query).state())
        assertEquals(SourceState.BTF_CORRUPT, convert(TestFixtures.btf().copyOf().also {
            it[4] = 1
        }).state())
        assertEquals(SourceState.FORMAT_UNSUPPORTED,
            convert(TestFixtures.image(TestFixtures.btf())).state())
        val mismatch = convert(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN))
        assertEquals(SourceState.TARGET_MISMATCH, mismatch.state())
        assertEquals(SourceState.READY,
            convert(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN),
                target = BtfTarget.AARCH64_BE).state())
    }

    @Test fun anyHardSourcePreventsAllCandidatesInThatProviderCall() {
        val query = member("foo", "bar")
        val request = AnalysisRequest.of(query)
        val ready = convert(TestFixtures.btf())
        val corrupt = convert(TestFixtures.btf().copyOf().also { it[4] = 1 })
        val result = report(request, listOf(ready, corrupt))
        assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
        assertEquals(listOf(SourceState.READY, SourceState.BTF_CORRUPT),
            result.sources().map { it.state() })
        assertEquals(FactState.FAILED, result.result(query).state())
    }

    @Test fun twoDistinctEmbeddedTablesAreAmbiguous() {
        val table = TestFixtures.btf()
        val image = ByteArray(128 + table.size * 2 + 8)
        "ARMd".toByteArray().copyInto(image, 56)
        table.copyInto(image, 128)
        table.copyInto(image, 128 + table.size + 8)
        val material = convert(image, SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.BTF_AMBIGUOUS, material.state())
        assertNull(material.data())
    }

    @Test fun queryFailureDoesNotHideOtherProbe() {
        val memberQuery = member("foo", "bar")
        val sizeQuery = size("foo")
        val request = AnalysisRequest(listOf(memberQuery, sizeQuery))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
        assertEquals(FactState.FAILED, result.result(memberQuery).state())
        assertEquals(FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
            result.result(sizeQuery).candidates().single().value())
    }

    @Test fun bitfieldFailureDoesNotHideStructLayout() {
        val memberQuery = member("foo", "bar")
        val layoutQuery = layout("foo")
        val request = AnalysisRequest(listOf(memberQuery, layoutQuery))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
        val value = result.result(layoutQuery).candidates().single().value() as FactValue.StructLayoutValue
        assertTrue(value.layout().members().single().type() is LayoutType.UnsupportedType)
    }

    @Test fun duplicateBtfTypeValuesConflict() {
        val query = member("foo", "bar")
        val shifted = TestFixtures.btf().copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(60, 64)
        }
        val result = report(AnalysisRequest.of(query),
            listOf(convert(TestFixtures.btf()), convert(shifted)))
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal(),
            "sources=${result.sources().map { it.state() to it.reason().value() }}")
        assertTrue(result.sources().all { it.state() == SourceState.READY })
        assertEquals(FactState.CONFLICT, result.result(query).state())
        assertEquals(2, result.result(query).candidates().size)
    }

    @Test fun duplicateNamedStructCannotSupplyInitializedObjectLayout() {
        val query = layout("foo")
        val request = AnalysisRequest.of(query)
        val result = report(request, listOf(convert(TestFixtures.btf(duplicate = true))))
        assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
        assertEquals(SourceState.BTF_AMBIGUOUS, result.sources().single().state())
        assertEquals(FactState.FAILED, result.result(query).state())
    }

    @Test fun reconstructedReadyWithMalformedBytesBecomesCorruptSource() {
        val original = convert(TestFixtures.btf())
        val forged = BtfMaterial(original.sourceKind(), original.detectedFormat(), original.target(),
            SourceState.READY, original.reasonCode(), original.sourceByteCount(),
            original.conversionSteps(), BtfData.copyOf(ByteBuffer.wrap(byteArrayOf(1))))
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(forged))
        assertEquals(SourceState.BTF_CORRUPT, result.sources().single().state())
        assertEquals(ProviderTerminalState.FAILED, result.attempts().single().terminal())
    }

    @Test fun extractionNeedsAtLeastOneMaterialAndBtfProbe() {
        val material = convert(TestFixtures.btf())
        val query = member("foo", "bar")
        val request = AnalysisRequest.of(query)
        assertThrows(ModelConstructionException::class.java) { BtfInput.Materials(emptyList()) }
        val symbolQuery = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL)
        val symbolOnly = AnalysisRequest.of(symbolQuery)
        assertTrue(KernelExtractors.btf().extract(symbolOnly, BtfInput.Materials(listOf(material)))
            is ExtractionOutcome.Rejected)
    }

    @Test fun realA301soBootFourFieldsAndRawSlice() {
        val pathText = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        val digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))
            .joinToString("") { "%02x".format(it) }
        assertEquals("5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027", digest)
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val waiterSize = size("rt_mutex_waiter")
        val waiterPi = member("rt_mutex_waiter", "pi_tree_entry")
        val request = AnalysisRequest(listOf(taskSize, taskMm, waiterSize, waiterPi))
        val boot = measure("a301so_boot_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(fileSource(path), SourceKind.ANDROID_BOOT,
                    BtfTarget.AARCH64_LE, StandardLimits.btf)).material()
        }
        assertEquals(SourceState.READY, boot.state())
        val result = measure("a301so_btf_extract") {
            report(request, listOf(boot))
        }
        val expected = listOf(taskSize to 4608L, taskMm to 1312L,
            waiterSize to 88L, waiterPi to 24L)
        for ((query, number) in expected) {
            val value = result.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(number), (value as FactValue.OffsetValue).value())
        }
        val steps = boot.conversionSteps()
        val btfOffset = steps[0].inputOffset().toBits() + steps[1].inputOffset().toBits()
        val btfLength = boot.data()!!.size().toLong()
        assertEquals(36_569_676L, btfOffset)
        assertEquals(5_788_519L, btfLength)
        val raw = measure("a301so_raw_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(fileSource(path, btfOffset, btfLength), SourceKind.RAW_BTF,
                    BtfTarget.AARCH64_LE, StandardLimits.btf)).material()
        }
        val mixed = report(request, listOf(boot, raw))
        assertEquals(listOf(SourceKind.ANDROID_BOOT, SourceKind.RAW_BTF),
            mixed.sources().map { it.sourceKind() })
        for ((query, number) in expected) {
            val value = mixed.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(number), (value as FactValue.OffsetValue).value())
        }
    }

    @Test fun realGkiRawBtfMatchesDwarf() {
        val pathText = System.getenv("KSE_TEST_ELF_VMLINUX")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        assertEquals(173_513_248L, Files.size(path))
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        assertEquals("7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b",
            digest.digest().joinToString("") { "%02x".format(it) })
        val raw = measure("gki_raw_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(fileSource(path, 23_548_552L, 5_870_685L),
                    SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, StandardLimits.btf)).material()
        }
        assertEquals(SourceState.READY, raw.state())
        val extractor = EngineBridge
        val elf = measure("gki_elf_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                extractor.convertBtf(fileSource(path), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE)).material()
        }
        assertEquals(SourceState.READY, elf.state())
        assertEquals(SourceKind.ELF_VMLINUX, elf.sourceKind())
        assertEquals(DetectedFormat.ELF, elf.detectedFormat())
        assertEquals(5_870_685, elf.data()!!.size())
        val step = elf.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
        assertEquals(UInt64.fromBits(23_548_552L), step.inputOffset())
        assertEquals(UInt64.fromBits(5_870_685L), step.inputLength())
        assertEquals(UInt64.fromBits(5_870_685L), step.outputByteCount())
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val taskCred = member("task_struct", "cred")
        val request = AnalysisRequest(listOf(taskSize, taskMm, taskCred))
        val result = measure("gki_btf_extract") {
            report(request, listOf(raw))
        }
        val elfResult = measure("gki_elf_btf_extract") {
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                KernelExtractors.btf().extract(request, BtfInput.Materials(listOf(elf))))
                .report() as ProviderFactReport
        }
        assertEquals(SourceKind.ELF_VMLINUX,
            elfResult.sources().single().sourceKind())
        for ((query, expected) in listOf(taskSize to 4_800L,
            taskMm to 1_440L, taskCred to 2_080L)) {
            val value = result.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(expected), (value as FactValue.OffsetValue).value())
            val elfValue = elfResult.result(query).candidates().single().value()
            assertEquals(value, elfValue)
        }
    }

    @Test fun realAvdLiveSysfsBtfUsesDeclaredSourceRoute() {
        val pathText = System.getenv("KSE_TEST_LIVE_BTF_FILE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        assertEquals(5_731_074L, Files.size(path))
        val digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))
            .joinToString("") { "%02x".format(it) }
        assertEquals("757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022", digest)

        val extractor = EngineBridge
        val material = measure("pixel5_live_sysfs_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                extractor.convertBtf(fileSource(path), SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE)).material()
        }
        assertEquals(SourceState.READY, material.state())
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX, material.sourceKind())
        assertEquals(DetectedFormat.RAW_BTF, material.detectedFormat())
        assertTrue(material.conversionSteps().isEmpty())
        val rawImageText = System.getenv("KSE_TEST_RAW_ARM64_IMAGE")
        if (rawImageText != null) {
            val rawImagePath = Path.of(rawImageText)
            assertTrue(Files.isRegularFile(rawImagePath))
            assertEquals(46_754_304L, Files.size(rawImagePath))
            val image = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                extractor.convertBtf(fileSource(rawImagePath), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE)).material()
            assertEquals(SourceState.READY, image.state())
            assertEquals(SourceKind.ARM64_IMAGE, image.sourceKind())
            assertEquals(DetectedFormat.ARM64_IMAGE, image.detectedFormat())
            assertEquals(UInt64.fromBits(35_968_196L),
                image.conversionSteps().single().inputOffset())
            assertEquals(material.data()!!.asReadOnlyBuffer(), image.data()!!.asReadOnlyBuffer())
        }
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val taskCred = member("task_struct", "cred")
        val request = AnalysisRequest(listOf(taskSize, taskMm, taskCred))
        val report = measure("pixel5_live_sysfs_extract") {
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                KernelExtractors.btf().extract(request, BtfInput.Materials(listOf(material))))
                .report() as ProviderFactReport
        }
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX,
            report.sources().single().sourceKind())
        for (query in listOf(taskSize, taskMm, taskCred)) {
            val result = report.result(query)
            assertEquals(FactState.VALUE, result.state(), "${query.factKind()}: $result")
            assertTrue(((result.candidates().single().value() as FactValue.OffsetValue)
                .value().toBits()) > 0L)
        }
    }

    @Test fun realAvdGzipAndReencodedLegacyLz4MatchRawImageAndLiveBtf() {
        val gzipText = System.getenv("KSE_TEST_GZIP_IMAGE")
        val lz4Text = System.getenv("KSE_TEST_LZ4_LEGACY_IMAGE")
        val rawText = System.getenv("KSE_TEST_RAW_ARM64_IMAGE")
        val liveText = System.getenv("KSE_TEST_LIVE_BTF_FILE")
        assumeTrue(listOf(gzipText, lz4Text, rawText, liveText).all {
            it != null && Files.isRegularFile(Path.of(it))
        })
        val gzipPath = Path.of(gzipText!!)
        val lz4Path = Path.of(lz4Text!!)
        val rawPath = Path.of(rawText!!)
        val livePath = Path.of(liveText!!)
        fun digest(path: Path): String {
            val hash = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path).use { input ->
                val block = ByteArray(65_536)
                while (true) {
                    val count = input.read(block)
                    if (count < 0) break
                    hash.update(block, 0, count)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it) }
        }
        assertEquals("251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374",
            digest(gzipPath))
        assertEquals("feadc1b26179863a8bffb48b4966051e0f50e951b3984c6a0bb4cc1ef3165db3",
            digest(lz4Path))
        assertEquals("a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035",
            digest(rawPath))
        assertEquals("757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022",
            digest(livePath))
        val extractor = EngineBridge
        fun convertPath(path: Path): BtfMaterial = assertInstanceOf(
            BtfConversionOutcome.Completed::class.java,
            extractor.convertBtf(fileSource(path), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE)).material()
        val gzip = measure("pixel5_gzip_convert") { convertPath(gzipPath) }
        val lz4 = measure("pixel5_legacy_lz4_convert") { convertPath(lz4Path) }
        val raw = convertPath(rawPath)
        val live = assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            extractor.convertBtf(fileSource(livePath), SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE)).material()
        assertEquals(SourceState.READY, gzip.state())
        assertEquals(SourceState.READY, lz4.state())
        assertEquals(DetectedFormat.GZIP, gzip.detectedFormat())
        assertEquals(DetectedFormat.LZ4_LEGACY, lz4.detectedFormat())
        assertEquals(SourceKind.ARM64_IMAGE, gzip.sourceKind())
        assertEquals(SourceKind.ARM64_IMAGE, lz4.sourceKind())
        for ((material, operation, inputSize) in listOf(
            Triple(gzip, ArtifactConversionOperation.GZIP_DECOMPRESS, Files.size(gzipPath)),
            Triple(lz4, ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS, Files.size(lz4Path)))) {
            val steps = material.conversionSteps()
            assertEquals(listOf(operation, ArtifactConversionOperation.IMAGE_BTF_SLICE),
                steps.map { it.operation() })
            assertEquals(UInt64.fromBits(0), steps[0].inputOffset())
            assertEquals(UInt64.fromBits(inputSize), steps[0].inputLength())
            assertEquals(UInt64.fromBits(46_754_304), steps[0].outputByteCount())
            assertEquals(UInt64.fromBits(35_968_196), steps[1].inputOffset())
            assertEquals(live.data()!!.asReadOnlyBuffer(), material.data()!!.asReadOnlyBuffer())
        }
        assertEquals(raw.data()!!.asReadOnlyBuffer(), gzip.data()!!.asReadOnlyBuffer())
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val request = AnalysisRequest(listOf(taskSize, taskMm))
        val rawFacts = report(request, listOf(raw))
        for (material in listOf(gzip, lz4)) {
            val facts = report(request, listOf(material))
            for (query in listOf(taskSize, taskMm))
                assertEquals(rawFacts.result(query), facts.result(query))
        }
    }
}
