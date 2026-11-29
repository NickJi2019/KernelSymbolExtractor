package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.io.RandomAccessFile
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

internal class BtfContainerScanTest {
    private val request = AnalysisRequest(listOf(
        FactQuery.MemberOffset("offset", "foo", listOf("bar"),
            VerificationPolicy.RequireIndependentFamilies(1)),
        FactQuery.TypeSize("size", "foo", VerificationPolicy.RequireIndependentFamilies(1))))

    @Test fun explicitSourceRoutesShareScalarResultsAndOneLease() {
        val mixed = AnalysisRequest(request.queries() + FactQuery.StructLayout(
            "layout", "foo", VerificationPolicy.RequireIndependentFamilies(1)))
        val btf = TestFixtures.btf()
        val image = TestFixtures.image(btf)
        val gzip = ByteArrayOutputStream().also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
            .toByteArray()
        val lz4Block = ByteArrayOutputStream().also { output ->
            output.write(0xf0)
            var remaining = image.size - 15
            while (remaining >= 255) { output.write(255); remaining -= 255 }
            output.write(remaining)
            output.write(image)
        }.toByteArray()
        val lz4 = ByteArrayOutputStream().also { output ->
            output.write(byteArrayOf(2, 0x21, 0x4c, 0x18))
            repeat(4) { output.write(lz4Block.size ushr (it * 8) and 255) }
            output.write(lz4Block)
        }.toByteArray()
        val cases = listOf(
            Triple(SourceKind.SYSFS_BTF_VMLINUX, btf, DetectedFormat.RAW_BTF),
            Triple(SourceKind.ARM64_IMAGE, image, DetectedFormat.ARM64_IMAGE),
            Triple(SourceKind.ARM64_IMAGE, gzip, DetectedFormat.GZIP),
            Triple(SourceKind.ARM64_IMAGE, lz4, DetectedFormat.LZ4_LEGACY),
            Triple(SourceKind.ANDROID_BOOT, TestFixtures.boot(image), DetectedFormat.ANDROID_BOOT),
            Triple(SourceKind.ANDROID_BOOT, TestFixtures.boot(gzip), DetectedFormat.ANDROID_BOOT))
        for ((kind, bytes, format) in cases) {
            val opens = AtomicInteger()
            val closes = AtomicInteger()
            val records = ArrayList<KernelRecord>()
            val source = TestFixtures.source(bytes, opens, closes)
            val result = when (kind) {
                SourceKind.SYSFS_BTF_VMLINUX -> KernelBtfConversions.scanFromSysfsVmlinux(
                    mixed, source, BtfTarget.AARCH64_LE, records::add)
                SourceKind.ARM64_IMAGE -> KernelBtfConversions.scanFromArm64Image(
                    mixed, source, BtfTarget.AARCH64_LE, records::add)
                SourceKind.ANDROID_BOOT -> KernelBtfConversions.scanFromAndroidBoot(
                    mixed, source, BtfTarget.AARCH64_LE, records::add)
                else -> throw AssertionError(kind)
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result, kind.toString())
            assertEquals(listOf(4L, 16L), records.filterIsInstance<KernelRecord.ScalarCandidate>()
                .map { (it.value() as FactValue.OffsetValue).value().toBits() }, kind.toString())
            assertEquals(1, records.filterIsInstance<KernelRecord.LayoutCandidateEnd>().size,
                kind.toString())
            assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size,
                kind.toString())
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

    @Test fun gzipTailBeyondOldPaddingLimitAndMalformedMethodHaveTypedTerminals() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip = ByteArrayOutputStream().also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
            .toByteArray()
        val accepted = ArrayList<KernelRecord>()
        val valid = KernelBtfConversions.scanFromArm64Image(request,
            TestFixtures.source(gzip + ByteArray(1_048_577)), BtfTarget.AARCH64_LE, accepted::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, valid)
        assertEquals(SourceState.READY, accepted.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val rejected = ArrayList<KernelRecord>()
        val badMethod = gzip.copyOf().also { it[2] = 7 }
        val outcome = KernelBtfConversions.scanFromArm64Image(request,
            TestFixtures.source(badMethod), BtfTarget.AARCH64_LE, rejected::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(SourceState.FORMAT_UNSUPPORTED,
            rejected.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(ProviderTerminalState.NOT_APPLICABLE,
            rejected.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        val longName = gzip.copyOfRange(0, 10).also { it[3] = 8 } +
            ByteArray(1_048_577) { 1 } + byteArrayOf(0) + gzip.copyOfRange(10, gzip.size)
        val nameRecords = ArrayList<KernelRecord>()
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromArm64Image(request, TestFixtures.source(longName),
                BtfTarget.AARCH64_LE, nameRecords::add))
        assertEquals(SourceState.READY, nameRecords.filterIsInstance<KernelRecord.SourceEnd>()
            .single().state())
        for ((bytes, expected) in listOf(
            (gzip + gzip) to SourceState.FORMAT_UNSUPPORTED,
            (gzip + byteArrayOf(0x55)) to SourceState.SOURCE_CORRUPT,
            gzip.copyOf(gzip.size - 1) to SourceState.SOURCE_CORRUPT,
            gzip.copyOf().also { it[it.lastIndex - 7] = (it[it.lastIndex - 7].toInt() xor 1).toByte() }
                to SourceState.SOURCE_CORRUPT)) {
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                KernelBtfConversions.scanFromArm64Image(request, TestFixtures.source(bytes),
                    BtfTarget.AARCH64_LE, records::add))
            assertEquals(expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    @Test fun gzipDecodedImageBeyondOld128MiBLimitStillScans() {
        val compressed = ByteArrayOutputStream().also { output ->
            GZIPOutputStream(output).use { zip ->
                zip.write(TestFixtures.image(TestFixtures.btf()))
                val zeros = ByteArray(65_536)
                repeat(2_048) { zip.write(zeros) }
            }
        }.toByteArray()
        fun scratchDirs(): Set<String> = Files.list(Path.of(System.getProperty("java.io.tmpdir")))
            .use { paths -> paths.filter { it.fileName.toString().startsWith("kse-image-") }
                .map { it.fileName.toString() }.toList().toSet() }
        val before = scratchDirs()
        val records = ArrayList<KernelRecord>()
        val outcome = KernelBtfConversions.scanFromArm64Image(request,
            TestFixtures.source(compressed), BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome,
            "${if (outcome is ExtractionOutcome.Failed) outcome.failure().detailCode().value()
                else outcome.javaClass.simpleName}")
        val end = records.filterIsInstance<KernelRecord.SourceEnd>().single()
        assertEquals(SourceState.READY, end.state())
        assertTrue(end.conversionSteps().first().outputByteCount().toBits() > 134_217_728L)
        assertEquals(before, scratchDirs())
        assertEquals(listOf(4L, 16L), records.filterIsInstance<KernelRecord.ScalarCandidate>()
            .map { (it.value() as FactValue.OffsetValue).value().toBits() })
    }

    @Test fun sysfsBtfTableBeyondOld128MiBMaterialLimitStillScans() {
        val small = TestFixtures.btf()
        val typeBytes = ByteBuffer.wrap(small).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val longStrings = 129 * 1024 * 1024
        val large = small.copyOf(24 + typeBytes + longStrings)
        ByteBuffer.wrap(large).order(ByteOrder.LITTLE_ENDIAN).putInt(20, longStrings)
        val records = ArrayList<KernelRecord>()
        val metrics = BtfScanMetrics()
        val outcome = BtfScanCoordinator.scanSource(request, TestFixtures.source(large),
            SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE,
            KernelRecordSink(records::add), metrics)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(listOf(4L, 16L), records.filterIsInstance<KernelRecord.ScalarCandidate>()
            .map { (it.value() as FactValue.OffsetValue).value().toBits() })
        assertTrue(metrics.maxCachedBytes in 1..ByteChunk.MAX_BYTES)
    }

    @Test fun bootSourceBeyondOldArtifactLimitScansSelectedKernelPayload() {
        val boot = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = 200L * 1024 * 1024
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val bytes = ByteArray(length)
                    if (offset < boot.size) {
                        val count = minOf(length.toLong(), boot.size - offset).toInt()
                        boot.copyInto(bytes, 0, offset.toInt(), offset.toInt() + count)
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        val records = ArrayList<KernelRecord>()
        val outcome = KernelBtfConversions.scanFromAndroidBoot(request, source,
            BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(200L * 1024 * 1024,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().sourceByteCount().toBits())
        assertEquals(1, closes.get())
    }

    @Test fun invalidBootAndElfBoundsHaveSourceTerminals() {
        val badBoot = TestFixtures.boot(TestFixtures.image(TestFixtures.btf()))
        ByteBuffer.wrap(badBoot).order(ByteOrder.LITTLE_ENDIAN).putInt(8, Int.MAX_VALUE)
        val bootRecords = ArrayList<KernelRecord>()
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromAndroidBoot(request, TestFixtures.source(badBoot),
                BtfTarget.AARCH64_LE, bootRecords::add))
        assertEquals(SourceState.SOURCE_CORRUPT,
            bootRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        val elf = ByteArray(64)
        val header = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        header.put(0, 0x7f).put(1, 'E'.code.toByte()).put(2, 'L'.code.toByte())
            .put(3, 'F'.code.toByte()).put(4, 2).put(5, 1).put(6, 1)
            .putShort(16, 2).putShort(18, 183).putInt(20, 1).putLong(40, 4096)
            .putShort(52, 64).putShort(58, 64).putShort(60, 1)
        val elfRecords = ArrayList<KernelRecord>()
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelBtfConversions.scanFromVmlinux(request, TestFixtures.source(elf),
                BtfTarget.AARCH64_LE, elfRecords::add))
        assertEquals(SourceState.SOURCE_CORRUPT,
            elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
    }

    @Test fun interruptedContainerRequestDoesNotOpenSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.boot(TestFixtures.image(TestFixtures.btf())), opens)
        Thread.currentThread().interrupt()
        try {
            val result = KernelBtfConversions.scanFromAndroidBoot(request, source,
                BtfTarget.AARCH64_LE) { throw AssertionError("No event") }
            assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
            assertEquals(0, opens.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally { Thread.interrupted() }
    }

    @Test fun legacyLz4EncodedBlockBoundaryKeepsFormatLimit() {
        val maximum = 8_388_608 + 8_388_608 / 255 + 16
        fun header(length: Int): ByteArray = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x184c2102).putInt(length).array()
        for ((length, expected) in listOf(maximum to SourceState.SOURCE_CORRUPT,
            (maximum + 1) to SourceState.LIMIT_EXCEEDED)) {
            val records = ArrayList<KernelRecord>()
            assertInstanceOf(ExtractionOutcome.Completed::class.java,
                KernelBtfConversions.scanFromArm64Image(request,
                    TestFixtures.source(header(length)), BtfTarget.AARCH64_LE, records::add))
            assertEquals(expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        }
    }

    @Test fun unsupportedQueryIsRejectedBeforeOpeningContainer() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.boot(TestFixtures.image(TestFixtures.btf())), opens)
        val unsupported = AnalysisRequest(listOf(FactQuery.InitializedObject("object", "symbol", "foo",
            VerificationPolicy.RequireIndependentFamilies(1))))
        val result = KernelBtfConversions.scanFromAndroidBoot(unsupported, source,
            BtfTarget.AARCH64_LE) { throw AssertionError("No event") }
        assertInstanceOf(ExtractionOutcome.Rejected::class.java, result)
        assertEquals(0, opens.get())
    }

    @Test fun realA301SoBootMatchesRawSliceWhenAvailable() {
        val location = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(location != null && Files.isRegularFile(Path.of(location)))
        val path = Path.of(location)
        val source = fileSource(path)
        val records = ArrayList<KernelRecord>()
        val realRequest = AnalysisRequest(listOf(
            FactQuery.MemberOffset("mm", "task_struct", listOf("mm"),
                VerificationPolicy.RequireIndependentFamilies(1)),
            FactQuery.TypeSize("size", "task_struct",
                VerificationPolicy.RequireIndependentFamilies(1)),
            FactQuery.StructLayout("layout", "task_struct",
                VerificationPolicy.RequireIndependentFamilies(1))))
        val result = KernelBtfConversions.scanFromAndroidBoot(realRequest, source,
            BtfTarget.AARCH64_LE, records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result,
            "${if (result is ExtractionOutcome.Failed) result.stage().toString() + ':' +
                result.failure().detailCode().value() else result.javaClass.simpleName} events=${records.size}")
        assertEquals(SourceState.READY, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(listOf(1312L, 4608L), records.filterIsInstance<KernelRecord.ScalarCandidate>()
            .map { (it.value() as FactValue.OffsetValue).value().toBits() })
        assertTrue(records.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    @Test fun realGkiElfAndPixelSysfsBtfScanWhenAvailable() {
        val inputs = Path.of("..").resolve("build/test-input")
        val elfPath = inputs.resolve("gki-android15-6.6-2024-08-r7-vmlinux")
        val btfPath = inputs.resolve("pixel5-live-vmlinux.btf")
        assumeTrue(Files.isRegularFile(elfPath) && Files.isRegularFile(btfPath))
        val query = AnalysisRequest(listOf(
            FactQuery.TypeSize("task_size", "task_struct",
                VerificationPolicy.RequireIndependentFamilies(1)),
            FactQuery.StructLayout("layout", "task_struct",
                VerificationPolicy.RequireIndependentFamilies(1))))
        val elfRecords = ArrayList<KernelRecord>()
        val elf = KernelBtfConversions.scanFromVmlinux(query, fileSource(elfPath),
            BtfTarget.AARCH64_LE, elfRecords::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, elf,
            "${if (elf is ExtractionOutcome.Failed) elf.failure().detailCode().value() else elf.javaClass.simpleName}")
        assertEquals(SourceState.READY, elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(DetectedFormat.ELF, elfRecords.filterIsInstance<KernelRecord.SourceEnd>().single().format())
        assertEquals(4800L, (elfRecords.filterIsInstance<KernelRecord.ScalarCandidate>()
            .single().value() as FactValue.OffsetValue).value().toBits())
        assertTrue(elfRecords.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(2, elfRecords.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        val sysfsRecords = ArrayList<KernelRecord>()
        val sysfs = KernelBtfConversions.scanFromSysfsVmlinux(query, fileSource(btfPath),
            BtfTarget.AARCH64_LE, sysfsRecords::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, sysfs)
        assertEquals(SourceState.READY, sysfsRecords.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertTrue((sysfsRecords.filterIsInstance<KernelRecord.ScalarCandidate>()
            .single().value() as FactValue.OffsetValue).value().toBits() > 0)
        assertTrue(sysfsRecords.any { it is KernelRecord.LayoutCandidateEnd })
        assertEquals(2, sysfsRecords.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    @Test fun compressedSinkFailureAndSourceCloseFailureStillDeleteScratch() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip = ByteArrayOutputStream().also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
            .toByteArray()
        val base = TestFixtures.source(gzip)
        val closed = AtomicInteger()
        val source = ArtifactSource {
            val lease = base.openRead()
            object : ArtifactSource.ReadLease {
                override fun size() = lease.size()
                override fun readFully(offset: Long, length: Int) = lease.readFully(offset, length)
                override fun close() {
                    lease.close()
                    closed.incrementAndGet()
                    throw IOException("close failed")
                }
            }
        }
        fun scratchDirs(): Set<String> = Files.list(Path.of(System.getProperty("java.io.tmpdir")))
            .use { paths -> paths.filter { it.fileName.toString().startsWith("kse-image-") }
                .map { it.fileName.toString() }.toList().toSet() }
        val before = scratchDirs()
        val result = KernelBtfConversions.scanFromArm64Image(request, source,
            BtfTarget.AARCH64_LE) { record ->
            if (record is KernelRecord.ScalarCandidate) throw IllegalStateException("sink failed")
        }
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, result).stage())
        assertEquals(1, closed.get())
        assertEquals(before, scratchDirs())
    }

    @Test fun scratchFaultsHaveResourceOrCleanupStagesAndCloseSource() {
        val image = TestFixtures.image(TestFixtures.btf())
        val gzip = ByteArrayOutputStream().also { GZIPOutputStream(it).use { zip -> zip.write(image) } }
            .toByteArray()
        val cases = listOf(
            "create" to object : ScratchImageFaults {
                override fun beforeCreate(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "append" to object : ScratchImageFaults {
                override fun beforeAppend(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "append+close" to object : ScratchImageFaults {
                override fun beforeAppend(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "read" to object : ScratchImageFaults {
                override fun beforeRead(): Unit = throw InputFailed(StableCode("scratch.injected"))
            },
            "delete" to object : ScratchImageFaults {
                override fun beforeDelete(): Unit = throw IOException("delete injected")
            })
        for ((case, faults) in cases) {
            val closes = AtomicInteger()
            val base = TestFixtures.source(gzip)
            val source = ArtifactSource {
                val lease = base.openRead()
                object : ArtifactSource.ReadLease {
                    override fun size() = lease.size()
                    override fun readFully(offset: Long, length: Int) = lease.readFully(offset, length)
                    override fun close() {
                        lease.close()
                        closes.incrementAndGet()
                        if (case == "append+close") throw IOException("source close injected")
                    }
                }
            }
            val records = ArrayList<KernelRecord>()
            val outcome = BtfScanCoordinator.scanSource(request, source, SourceKind.ARM64_IMAGE,
                BtfTarget.AARCH64_LE, KernelRecordSink(records::add), scratchFaults = faults)
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, outcome, case)
            assertEquals(if (case == "delete" || case == "append+close") FailureStage.CLEANUP
                else FailureStage.RESOURCE,
                failed.stage(), case)
            assertEquals(1, closes.get(), case)
            assertTrue(records.none { it is KernelRecord.SourceEnd }, case)
        }
    }

    @Test fun sourceReadAndInterruptStillGiveCleanupPrecedenceWhenScratchDeleteFails() {
        val gzip = ByteArrayOutputStream().also { GZIPOutputStream(it).use { zip ->
            zip.write(TestFixtures.image(TestFixtures.btf()))
        } }.toByteArray()
        val deleteFailure = object : ScratchImageFaults {
            override fun beforeDelete(): Unit = throw IOException("delete injected")
        }
        val reads = AtomicInteger()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = gzip.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (reads.incrementAndGet() >= 3) throw IOException("read injected")
                    return ByteChunk.copyOf(ByteBuffer.wrap(gzip, offset.toInt(), length)
                        .asReadOnlyBuffer())
                }
                override fun close() { closes.incrementAndGet() }
            }
        }
        val readResult = BtfScanCoordinator.scanSource(request, source, SourceKind.ARM64_IMAGE,
            BtfTarget.AARCH64_LE, KernelRecordSink { }, scratchFaults = deleteFailure)
        assertEquals(FailureStage.CLEANUP,
            assertInstanceOf(ExtractionOutcome.Failed::class.java, readResult).stage())
        assertEquals(1, closes.get())

        val interruptClose = AtomicInteger()
        val interruptFaults = object : ScratchImageFaults {
            override fun beforeAppend() { Thread.currentThread().interrupt() }
            override fun beforeDelete(): Unit = throw IOException("delete injected")
        }
        try {
            val interrupted = BtfScanCoordinator.scanSource(request,
                TestFixtures.source(gzip, closes = interruptClose), SourceKind.ARM64_IMAGE,
                BtfTarget.AARCH64_LE, KernelRecordSink { }, scratchFaults = interruptFaults)
            assertEquals(FailureStage.CLEANUP,
                assertInstanceOf(ExtractionOutcome.Failed::class.java, interrupted).stage())
            assertEquals(1, interruptClose.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally { Thread.interrupted() }
    }

    private fun fileSource(path: Path): ArtifactSource = ArtifactSource {
        val file = RandomAccessFile(path.toFile(), "r")
        object : ArtifactSource.ReadLease {
            override fun size() = file.length()
            override fun readFully(offset: Long, length: Int): ByteChunk {
                val bytes = ByteArray(length)
                file.seek(offset)
                file.readFully(bytes)
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
            }
            override fun close() = file.close()
        }
    }
}
