package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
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

    private fun convert(bytes: ByteArray, kind: SourceKind = SourceKind.RAW_BTF,
        target: BtfTarget = BtfTarget.AARCH64_LE,
        limits: ExtractionLimits = TestFixtures.limits(),
        opens: AtomicInteger = AtomicInteger(), closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()): BtfMaterial =
        assertInstanceOf(BtfConversionOutcome.Completed::class.java,
            ExtractionCoordinator.convert(TestFixtures.source(bytes, opens, closes, reads),
                kind, target, limits)).material()

    private fun report(request: ExtractionRequestSet, materials: List<BtfMaterial>,
        limits: ExtractionLimits = TestFixtures.limits()): BtfReport =
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            ExtractionCoordinator.extractBtf(request, materials, limits) { TestFixtures.producer }).report() as BtfReport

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
        val result = report(TestFixtures.memberRequest(), listOf(raw))
        assertEquals(before, reads.get())
        val value = result.facts()["task_struct.cred"]!!.resolution() as FactResolution.Value
        assertEquals(FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER), value.value())
        assertEquals(VerificationLevel.SINGLE_SOURCE, value.level())
        assertEquals(SourceKind.RAW_BTF, result.providers().single().sources().single().sourceKind())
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
        val result = report(TestFixtures.memberRequest(), listOf(boot, rawImage))
        assertEquals(2, result.providers().single().sources().size)
        assertEquals(VerificationLevel.SINGLE_SOURCE,
            (result.facts()["task_struct.cred"]!!.resolution() as FactResolution.Value).level())
    }

    @Test fun absentMalformedWrongRouteAndTargetMismatchAreDistinct() {
        val absent = convert(TestFixtures.image(null), SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.BTF_ABSENT, absent.state())
        val noTable = report(TestFixtures.memberRequest(), listOf(absent))
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, noTable.providers().single().terminal())
        assertTrue(noTable.facts()["task_struct.cred"]!!.resolution() is FactResolution.Missing)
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
        val request = TestFixtures.memberRequest()
        val ready = convert(TestFixtures.btf())
        val corrupt = convert(TestFixtures.btf().copyOf().also { it[4] = 1 })
        val result = report(request, listOf(ready, corrupt))
        assertEquals(ProviderTerminalState.FAILED, result.providers().single().terminal())
        assertTrue(result.providers().single().sources().first().observations().all {
            it is ProviderObservation.Unavailable
        })
        assertTrue(result.providers().single().sources().last().observations().all {
            it is ProviderObservation.Failed
        })
        assertTrue(result.facts()["task_struct.cred"]!!.resolution() is FactResolution.Missing)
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
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("member", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("foo", listOf("bar"))),
            TestFixtures.fact("size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("foo"))))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.FAILED, result.providers().single().terminal())
        assertTrue(result.facts()["member"]!!.resolution() is FactResolution.Missing)
        assertEquals(FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
            (result.facts()["size"]!!.resolution() as FactResolution.Value).value())
    }

    @Test fun bitfieldFailureDoesNotHideStructLayout() {
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("member", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("foo", listOf("bar"))),
            TestFixtures.fact("layout", FactValueType.StructLayoutType(),
                ProbeSpec.BtfStructLayout("foo"))))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.FAILED, result.provider().terminal())
        assertTrue(result.layoutOf("foo").candidateResolution() is ProbeLookup.Value<*>)
        val layout = (result.layoutOf("foo").candidateResolution() as ProbeLookup.Value).value().layout()
        assertTrue(layout.members().single().type() is LayoutType.UnsupportedType)
    }

    @Test fun duplicateBtfTypeValuesConflict() {
        val result = report(TestFixtures.memberRequest(),
            listOf(convert(TestFixtures.btf(duplicate = true))))
            .facts()["task_struct.cred"]!!.resolution()
        assertEquals(2, (result as FactResolution.Conflict).values().size)
    }

    @Test fun duplicateNamedStructCannotSupplyInitializedObjectLayout() {
        val request = ExtractionRequestSet(listOf(TestFixtures.fact("layout",
            FactValueType.StructLayoutType(), ProbeSpec.BtfStructLayout("foo"))))
        val result = report(request, listOf(convert(TestFixtures.btf(duplicate = true))))
        assertEquals(ProviderTerminalState.FAILED, result.provider().terminal())
        assertEquals(SourceState.BTF_AMBIGUOUS, result.provider().sources().single().state())
        assertTrue(result.layoutOf("foo").candidateResolution() is ProbeLookup.NoCandidate<*>)
    }

    @Test fun reconstructedReadyWithMalformedBytesBecomesCorruptSource() {
        val original = convert(TestFixtures.btf())
        val forged = BtfMaterial(original.sourceKind(), original.detectedFormat(), original.target(),
            SourceState.READY, original.reasonCode(), original.sourceByteCount(),
            original.conversionSteps(), BtfData.copyOf(ByteBuffer.wrap(byteArrayOf(1))))
        val result = report(TestFixtures.memberRequest(), listOf(forged))
        assertEquals(SourceState.BTF_CORRUPT, result.providers().single().sources().single().state())
        assertEquals(ProviderTerminalState.FAILED, result.providers().single().terminal())
    }

    @Test fun extractionNeedsAtLeastOneMaterialAndBtfProbe() {
        val material = convert(TestFixtures.btf())
        assertTrue(ExtractionCoordinator.extractBtf(TestFixtures.memberRequest(), emptyList(),
            TestFixtures.limits()) is ExtractionOutcome.Rejected)
        val symbolOnly = ExtractionRequestSet(listOf(TestFixtures.fact("init_task",
            FactValueType.AddressType(AddressSpace.STATIC_VIRTUAL),
            ProbeSpec.SymbolAddress("init_task", AddressSpace.STATIC_VIRTUAL))))
        assertTrue(ExtractionCoordinator.extractBtf(symbolOnly, listOf(material),
            TestFixtures.limits()) is ExtractionOutcome.Rejected)
    }

    @Test fun realA301soBootFourFieldsAndRawSlice() {
        val pathText = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        val digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))
            .joinToString("") { "%02x".format(it) }
        assertEquals("5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027", digest)
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("task.size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("task_struct")),
            TestFixtures.fact("task.mm", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("mm"))),
            TestFixtures.fact("waiter.size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("rt_mutex_waiter")),
            TestFixtures.fact("waiter.pi", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("rt_mutex_waiter", listOf("pi_tree_entry")))))
        val boot = measure("a301so_boot_convert") {
            assertInstanceOf(BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(fileSource(path), SourceKind.ANDROID_BOOT,
                    BtfTarget.AARCH64_LE, StandardLimits.btf)).material()
        }
        assertEquals(SourceState.READY, boot.state())
        val result = measure("a301so_btf_extract") {
            report(request, listOf(boot), StandardLimits.btf)
        }
        val expected = mapOf("task.size" to 4608L, "task.mm" to 1312L,
            "waiter.size" to 88L, "waiter.pi" to 24L)
        for ((key, number) in expected) {
            val value = (result.facts()[key]!!.resolution() as FactResolution.Value).value()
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
        val mixed = report(request, listOf(boot, raw), StandardLimits.btf)
        assertEquals(listOf(SourceKind.ANDROID_BOOT, SourceKind.RAW_BTF),
            mixed.providers().single().sources().map { it.sourceKind() })
        for ((key, number) in expected) {
            val value = (mixed.facts()[key]!!.resolution() as FactResolution.Value).value()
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
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("task.size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("task_struct")),
            TestFixtures.fact("task.mm", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("mm"))),
            TestFixtures.fact("task.cred", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("cred")))))
        val result = measure("gki_btf_extract") {
            report(request, listOf(raw), StandardLimits.btf)
        }
        val elfResult = measure("gki_elf_btf_extract") {
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                extractor.extractBtf(request, listOf(elf))).report() as BtfReport
        }
        assertEquals(SourceKind.ELF_VMLINUX,
            elfResult.providers().single().sources().single().sourceKind())
        for ((key, expected) in mapOf("task.size" to 4_800L,
            "task.mm" to 1_440L, "task.cred" to 2_080L)) {
            val value = (result.facts()[key]!!.resolution() as FactResolution.Value).value()
            assertEquals(UInt64.fromBits(expected), (value as FactValue.OffsetValue).value())
            val elfValue = (elfResult.facts()[key]!!.resolution() as FactResolution.Value).value()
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
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("task.size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("task_struct")),
            TestFixtures.fact("task.mm", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("mm"))),
            TestFixtures.fact("task.cred", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("cred")))))
        val report = measure("pixel5_live_sysfs_extract") {
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                extractor.extractBtf(request, listOf(material))).report() as BtfReport
        }
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX,
            report.providers().single().sources().single().sourceKind())
        for (key in listOf("task.size", "task.mm", "task.cred")) {
            val resolution = report.facts()[key]!!.resolution()
            assertTrue(resolution is FactResolution.Value, "$key: $resolution")
            assertTrue(((resolution as FactResolution.Value).value() as FactValue.OffsetValue)
                .value().toBits() > 0L)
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
        val request = ExtractionRequestSet(listOf(
            TestFixtures.fact("task.size", FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                ProbeSpec.BtfTypeSize("task_struct")),
            TestFixtures.fact("task.mm", FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                ProbeSpec.BtfMemberOffset("task_struct", listOf("mm")))))
        val rawFacts = report(request, listOf(raw), StandardLimits.btf).facts()
        for (material in listOf(gzip, lz4)) {
            val facts = report(request, listOf(material), StandardLimits.btf).facts()
            for (key in listOf("task.size", "task.mm"))
                assertEquals(rawFacts[key]!!.resolution(), facts[key]!!.resolution())
        }
    }
}
