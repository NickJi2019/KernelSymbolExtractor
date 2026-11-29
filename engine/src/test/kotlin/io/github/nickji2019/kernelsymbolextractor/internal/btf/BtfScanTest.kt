package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.io.RandomAccessFile
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assumptions.assumeTrue

internal class BtfScanTest {
    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    @Test fun rawScalarScanEmitsFactsBeforeReturningAndClosesOneLease() {
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens, closes, reads)
        val request = AnalysisRequest(listOf(
            FactQuery.MemberOffset("offset", "foo", listOf("bar"), policy),
            FactQuery.TypeSize("size", "foo", policy),
            FactQuery.EnumValue("enum", "enumx", "value", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
            records::add)
        val completed = assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val values = records.filterIsInstance<KernelRecord.ScalarCandidate>()
        assertEquals(listOf(4L, 16L, 7L), values.map { when (val value = it.value()) {
            is FactValue.OffsetValue -> value.value().toBits()
            is FactValue.SignedValue -> value.value()
            else -> throw AssertionError(value)
        } })
        assertEquals(listOf(SourceKind.RAW_BTF), records.filterIsInstance<KernelRecord.SourceBegin>()
            .map { it.kind() })
        assertEquals(DetectedFormat.RAW_BTF,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().format())
        assertEquals(3, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
        assertEquals(records.size.toLong(), (completed.report() as AnalysisSummary).emittedRecordCount())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 0)
    }

    @Test fun invalidRequestIsRejectedBeforeOpeningSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        val request = AnalysisRequest(listOf(FactQuery.InitializedObject("object", "symbol", "foo", policy)))
        val outcome = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
            { throw AssertionError("No event expected") })
        assertInstanceOf(ExtractionOutcome.Rejected::class.java, outcome)
        assertEquals(0, opens.get())
    }

    @Test fun rawLayoutAndScalarQueriesStreamOneCompleteTree() {
        val request = AnalysisRequest(listOf(
            FactQuery.StructLayout("layout", "foo", policy),
            FactQuery.TypeSize("size", "foo", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
            BtfInput.Raw(TestFixtures.source(TestFixtures.btf()), BtfTarget.AARCH64_LE)),
            records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        val shapes = records.filterIsInstance<KernelRecord.LayoutTypeBegin>().map { it.shape() }
        assertEquals(2, shapes.size)
        assertInstanceOf(LayoutShape.Struct::class.java, shapes[0])
        assertInstanceOf(LayoutShape.Unsupported::class.java, shapes[1])
        val member = records.filterIsInstance<KernelRecord.LayoutMember>().single()
        assertEquals("bar", member.name())
        assertEquals(32L, member.bitOffset().toBits())
        assertEquals(0, member.bitWidth())
        assertEquals(2, records.filterIsInstance<KernelRecord.FactEnd.Value>().size)
    }

    @Test fun duplicateLayoutsCompareFullTreeAndReportConflict() {
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy)))
        val different = ArrayList<KernelRecord>()
        val result = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
            BtfInput.Raw(TestFixtures.source(TestFixtures.btf(duplicate = true)),
                BtfTarget.AARCH64_LE)), different::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(2, different.filterIsInstance<KernelRecord.LayoutCandidateEnd>().size)
        assertInstanceOf(KernelRecord.FactEnd.Conflict::class.java,
            different.filterIsInstance<KernelRecord.FactEnd>().single())

        val sameBytes = TestFixtures.btf(duplicate = true)
        ByteBuffer.wrap(sameBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(104, 32)
        val same = ArrayList<KernelRecord>()
        val sameResult = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
            BtfInput.Raw(TestFixtures.source(sameBytes), BtfTarget.AARCH64_LE)), same::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, sameResult)
        assertInstanceOf(KernelRecord.FactEnd.Value::class.java,
            same.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    @Test fun kindFlagSeparatesWidthFromPreciseBitOffset() {
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy)))
        val records = ArrayList<KernelRecord>()
        val result = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
            BtfInput.Raw(TestFixtures.source(TestFixtures.btf(bitfield = true)),
                BtfTarget.AARCH64_LE)), records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        val member = records.filterIsInstance<KernelRecord.LayoutMember>().single()
        assertEquals(32L, member.bitOffset().toBits())
        assertEquals(3, member.bitWidth())
        assertInstanceOf(KernelRecord.FactEnd.Value::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    @Test fun deeplyNestedAndWideLayoutsStreamPastOldObjectLimits() {
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "root", policy)))
        for ((bytes, expectedMembers) in listOf(
            layoutBtf(65, 1) to 65,
            layoutBtf(1, 5_000) to 5_000)) {
            var members = 0
            var largestRead = 0
            var heapHighWater = 0L
            var scratchHighWater = 0L
            val source = ArtifactSource {
                object : ArtifactSource.ReadLease {
                    override fun size() = bytes.size.toLong()
                    override fun readFully(offset: Long, length: Int): ByteChunk {
                        largestRead = maxOf(largestRead, length)
                        return ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length)
                            .slice().asReadOnlyBuffer())
                    }
                    override fun close() {}
                }
            }
            var terminal: KernelRecord.FactEnd? = null
            val result = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE))) {
                if (it is KernelRecord.LayoutMember) {
                    members++
                    if (members % 1024 == 0) {
                        val runtime = Runtime.getRuntime()
                        heapHighWater = maxOf(heapHighWater,
                            runtime.totalMemory() - runtime.freeMemory())
                        Files.list(Path.of(System.getProperty("java.io.tmpdir"))).use { dirs ->
                            scratchHighWater = maxOf(scratchHighWater, dirs
                                .filter { path -> path.fileName.toString().startsWith("kse-layout-") }
                                .mapToLong { path -> Files.size(path.resolve("tokens")) }.sum())
                        }
                    }
                }
                if (it is KernelRecord.FactEnd) terminal = it
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(expectedMembers, members)
            assertInstanceOf(KernelRecord.FactEnd.Value::class.java, terminal)
            assertTrue(largestRead in 1..ByteChunk.MAX_BYTES)
            if (expectedMembers >= 1024) {
                assertTrue(heapHighWater > 0)
                assertTrue(scratchHighWater > 0)
                println("KSE_E2B_JVM members=$members heap_high_water=$heapHighWater " +
                    "scratch_high_water=$scratchHighWater max_source_read=$largestRead")
            }
        }
    }

    @Test fun arrayCountUsesUnsignedU32WithoutExpandingElements() {
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "root", policy)))
        for (count in listOf(0L, 65L, 0xffff_ffffL)) {
            val shapes = ArrayList<LayoutShape>()
            val result = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), BtfInput.Raw(
                    TestFixtures.source(arrayLayoutBtf(count)), BtfTarget.AARCH64_LE))) {
                if (it is KernelRecord.LayoutTypeBegin) shapes += it.shape()
            }
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(count, (shapes[1] as LayoutShape.Array).count().toBits())
            assertEquals(3, shapes.size)
        }
    }

    @Test fun streamedLayoutRetainsEmptyAnonymousAndCycleShapes() {
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy)))
        val emptyTypes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putInt(4 shl 24).putInt(8).array()
        val empty = ArrayList<KernelRecord>()
        assertInstanceOf(ExtractionOutcome.Completed::class.java,
            KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
                BtfInput.Raw(TestFixtures.source(btfWithTypes(emptyTypes,
                    byteArrayOf(0) + "foo\u0000".toByteArray())), BtfTarget.AARCH64_LE)), empty::add))
        assertEquals(0, (empty.filterIsInstance<KernelRecord.LayoutTypeBegin>().single()
            .shape() as LayoutShape.Struct).memberCount())
        assertTrue(empty.any { it is KernelRecord.LayoutCandidateEnd })

        for ((nameOffset, reason) in listOf(9 to "btf.type_cycle",
            0 to "btf.anonymous_member")) {
            val bytes = TestFixtures.btf()
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(24 + 16 + 12, nameOffset)
                putInt(24 + 16 + 16, 2)
            }
            val records = ArrayList<KernelRecord>()
            val result = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
                BtfInput.Raw(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)), records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(if (nameOffset == 0) "" else "bar",
                records.filterIsInstance<KernelRecord.LayoutMember>().single().name())
            assertEquals(reason, (records.filterIsInstance<KernelRecord.LayoutTypeBegin>()
                .last().shape() as LayoutShape.Unsupported).reason().value())
            assertInstanceOf(KernelRecord.FactEnd.Value::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    @Test fun layoutReadFailureAfterBeginAbortsIncompleteTree() {
        val small = TestFixtures.btf()
        val types = ByteBuffer.wrap(small).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val strings = 3 * 1024 * 1024
        val bytes = small.copyOf(24 + types + strings)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(20, strings)
            putInt(24 + 16, 1024 * 1024 - 5)
            putInt(24 + 16 + 12, strings - 5)
        }
        "foo\u0000".toByteArray().copyInto(bytes, 24 + types + 1024 * 1024 - 5)
        "bar\u0000".toByteArray().copyInto(bytes, 24 + types + strings - 5)
        val fail = AtomicBoolean()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (fail.get()) throw IOException("late layout read")
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length)
                        .slice().asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
        val records = ArrayList<KernelRecord>()
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy)))
        val result = KernelExtractors.scan(request, ProviderCall(KernelExtractors.btf(),
            BtfInput.Raw(source, BtfTarget.AARCH64_LE))) { record ->
            records += record
            if (record is KernelRecord.LayoutCandidateBegin) fail.set(true)
        }
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(1, records.filterIsInstance<KernelRecord.LayoutCandidateAbort>().size)
        assertEquals(SourceState.READ_FAILED,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertInstanceOf(KernelRecord.FactEnd.Unavailable::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    @Test fun layoutComparisonScratchFaultsAreTypedAndCleaned() {
        fun scratchDirs(): Set<String> = Files.list(Path.of(System.getProperty("java.io.tmpdir")))
            .use { paths -> paths.filter { it.fileName.toString().startsWith("kse-layout-") }
                .map { it.fileName.toString() }.toList().toSet() }
        val before = scratchDirs()
        val request = AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy)))
        for (stage in listOf("create", "write", "read", "delete")) {
            val closes = AtomicInteger()
            val faults = object : LayoutTokenStore.Faults {
                override fun beforeCreate() { if (stage == "create") throw IOException("create") }
                override fun beforeWrite() { if (stage == "write") throw IOException("write") }
                override fun beforeRead() { if (stage == "read") throw IOException("read") }
                override fun beforeDelete() { if (stage == "delete") throw IOException("delete") }
            }
            val result = BtfScanCoordinator.scanSource(request,
                TestFixtures.source(TestFixtures.btf(duplicate = true), closes = closes),
                SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, KernelRecordSink { },
                layoutFaults = faults)
            val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result, stage)
            assertEquals(if (stage == "delete") FailureStage.CLEANUP else FailureStage.RESOURCE,
                failed.stage(), stage)
            assertEquals(1, closes.get(), stage)
            assertEquals(before, scratchDirs(), stage)
        }
    }

    @Test fun sourceAndLayoutScratchCleanupBothRunWithOneCleanupTerminal() {
        fun scratchDirs(): Set<String> = Files.list(Path.of(System.getProperty("java.io.tmpdir")))
            .use { paths -> paths.filter { it.fileName.toString().startsWith("kse-layout-") }
                .map { it.fileName.toString() }.toList().toSet() }
        val before = scratchDirs()
        val bytes = TestFixtures.btf()
        val closes = AtomicInteger()
        val source = ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk =
                    ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length)
                        .slice().asReadOnlyBuffer())
                override fun close() { closes.incrementAndGet(); throw IOException("source close") }
            }
        }
        val deletes = AtomicInteger()
        val result = BtfScanCoordinator.scanSource(
            AnalysisRequest(listOf(FactQuery.StructLayout("layout", "foo", policy))),
            source, SourceKind.RAW_BTF, BtfTarget.AARCH64_LE, KernelRecordSink { },
            layoutFaults = object : LayoutTokenStore.Faults {
                override fun beforeDelete() { deletes.incrementAndGet(); throw IOException("scratch delete") }
            })
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
        assertEquals(FailureStage.CLEANUP, failed.stage())
        assertEquals(1, closes.get())
        assertEquals(1, deletes.get())
        assertEquals(before, scratchDirs())
    }

    private fun layoutBtf(depth: Int, members: Int): ByteArray {
        val typeBytes = ByteBuffer.allocate(depth * 24 + (members - 1) * 12 + 16)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (id in 1..depth) {
            val count = if (id == depth) members else 1
            typeBytes.putInt(if (id == 1) 1 else 11).putInt((4 shl 24) or count).putInt(8)
            repeat(count) {
                typeBytes.putInt(6).putInt(if (id == depth) depth + 1 else id + 1)
                    .putInt(it * 8)
            }
        }
        typeBytes.putInt(16).putInt(1 shl 24).putInt(4).putInt(32)
        return btfWithTypes(typeBytes.array().copyOf(typeBytes.position()),
            byteArrayOf(0) + "root\u0000next\u0000node\u0000int\u0000".toByteArray())
    }

    private fun arrayLayoutBtf(count: Long): ByteArray {
        val types = ByteBuffer.allocate(24 + 24 + 16).order(ByteOrder.LITTLE_ENDIAN)
        types.putInt(1).putInt((4 shl 24) or 1).putInt(8)
            .putInt(6).putInt(2).putInt(0)
        types.putInt(0).putInt(3 shl 24).putInt(0)
            .putInt(3).putInt(3).putInt(count.toInt())
        types.putInt(11).putInt(1 shl 24).putInt(4).putInt(32)
        return btfWithTypes(types.array(),
            byteArrayOf(0) + "root\u0000item\u0000int\u0000".toByteArray())
    }

    private fun btfWithTypes(types: ByteArray, names: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putShort(0xeb9f.toShort()).put(1).put(0)
            .putInt(24).putInt(0).putInt(types.size).putInt(types.size).putInt(names.size)
        return header.array() + types + names
    }

    @Test fun bitfieldFailureDoesNotCommitOtherFacts() {
        val source = TestFixtures.source(TestFixtures.btf(bitfield = true))
        val request = AnalysisRequest(listOf(
            FactQuery.MemberOffset("offset", "foo", listOf("bar"), policy),
            FactQuery.TypeSize("size", "foo", policy)))
        val records = ArrayList<KernelRecord>()
        val outcome = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
            records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
        assertEquals(ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().first())
        assertInstanceOf(KernelRecord.FactEnd.Value::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().last())
    }

    @Test fun rawInputOverOldStringAndTypeLimitsUsesBoundedReads() {
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("absent", "no_such_type", policy)))
        val cases = listOf(
            virtualBtf(1, 129 * 1024 * 1024),
            virtualBtf(1_000_001, 5))
        for ((index, source) in cases.withIndex()) {
            val metrics = BtfScanMetrics()
            val records = ArrayList<KernelRecord>()
            val outcome = BtfScanCoordinator.scan(request,
                BtfInput.Raw(source, BtfTarget.AARCH64_LE), KernelRecordSink(records::add), metrics)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertInstanceOf(KernelRecord.FactEnd.Missing::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
            assertTrue(metrics.maxReadBytes in 1..ByteChunk.MAX_BYTES)
            assertTrue(metrics.maxCachedBytes in 1..ByteChunk.MAX_BYTES)
            assertTrue(metrics.maxCheckpointPages >= 1)
            assertEquals(3, metrics.completeTypePasses)
            assertTrue(metrics.heapHighWaterBytes > 0)
            println("KSE_E1_JVM case=$index heap_high_water=${metrics.heapHighWaterBytes} " +
                "cached_bytes=${metrics.maxCachedBytes} " +
                "checkpoint_pages=${metrics.maxCheckpointPages} type_passes=${metrics.completeTypePasses}")
        }
    }

    @Test fun realRawBtfScansMatchCompactProviderValues() {
        data class Case(val variable: String, val offset: Long, val length: Long, val size: Long,
            val member: Long?)
        val cases = listOf(
            Case("KSE_TEST_BOOT_IMAGE", 36_569_676L, 5_788_519L, 4_608L, 1_312L),
            Case("KSE_TEST_ELF_VMLINUX", 23_548_552L, 5_870_685L, 4_800L, 1_440L),
            Case("KSE_TEST_LIVE_BTF_FILE", 0L, 5_731_074L, -1L, null))
        assumeTrue(cases.all { System.getenv(it.variable) != null })
        for (case in cases) {
            val path = Path.of(System.getenv(case.variable))
            assertTrue(Files.isRegularFile(path), case.variable)
            val request = AnalysisRequest(listOf(
                FactQuery.TypeSize("size", "task_struct", policy),
                FactQuery.MemberOffset("mm", "task_struct", listOf("mm"), policy)))
            val source = fileSource(path, case.offset, case.length)
            val input = BtfInput.Raw(source, BtfTarget.AARCH64_LE)
            val records = ArrayList<KernelRecord>()
            val scanned = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), input), records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, scanned)
            assertEquals(SourceState.READY,
                records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            val values = records.filterIsInstance<KernelRecord.ScalarCandidate>()
                .associate { it.factKey() to (it.value() as FactValue.OffsetValue).value().toBits() }
            assertEquals(setOf("size", "mm"), values.keys)
            if (case.size > 0) assertEquals(case.size, values["size"])
            if (case.member != null) assertEquals(case.member, values["mm"])
            assertTrue(records.filterIsInstance<KernelRecord.FactEnd>().all {
                it is KernelRecord.FactEnd.Value })
            val extracted = assertInstanceOf(ExtractionOutcome.Completed::class.java,
                KernelExtractors.btf().extract(request, input)).report() as ProviderFactReport
            for (query in request.queries()) {
                val result = extracted.fact(query.key())!!
                assertTrue(result.usable())
                assertEquals(values[query.key()],
                    (result.candidates().single().value() as FactValue.OffsetValue).value().toBits())
            }
        }
    }

    @Test fun sinkFailureAndCleanupFailureCloseLeaseOnce() {
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("size", "foo", policy)))
        val closes = AtomicInteger()
        val source = ArtifactSource {
            val bytes = TestFixtures.btf()
            object : ArtifactSource.ReadLease {
                override fun size() = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteChunk =
                    ByteChunk.copyOf(ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer())
                override fun close() { closes.incrementAndGet(); throw IOException("close failed") }
            }
        }
        val result = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
            { if (it is KernelRecord.ScalarCandidate) throw IllegalStateException("sink failed") })
        val failed = assertInstanceOf(ExtractionOutcome.Failed::class.java, result)
        assertEquals(FailureStage.CLEANUP, failed.stage())
        assertEquals(1, closes.get())
    }

    @Test fun interruptedCallerDoesNotOpenRawSource() {
        val opens = AtomicInteger()
        val source = TestFixtures.source(TestFixtures.btf(), opens)
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("size", "foo", policy)))
        Thread.currentThread().interrupt()
        try {
            val result = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
                { throw AssertionError("No record expected") })
            assertInstanceOf(ExtractionOutcome.Cancelled::class.java, result)
            assertEquals(0, opens.get())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally { Thread.interrupted() }
    }

    @Test fun checkpointPageBoundaryFollowsValidTypeCount() {
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("missing", "absent", policy)))
        for ((count, pages) in listOf(131_072 to 1, 131_073 to 2)) {
            val metrics = BtfScanMetrics()
            val records = ArrayList<KernelRecord>()
            val result = BtfScanCoordinator.scan(request,
                BtfInput.Raw(virtualBtf(count, 5), BtfTarget.AARCH64_LE),
                KernelRecordSink(records::add), metrics)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(pages, metrics.maxCheckpointPages)
            assertInstanceOf(KernelRecord.FactEnd.Missing::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    @Test fun checkpointPlanUsesCheckedU32Boundary() {
        val lastTypeInPage = 2_730L * 1_024 * 128
        assertEquals(2_730, BtfIndex.checkpointPageCount(lastTypeInPage * 12))
        assertEquals(2_731, BtfIndex.checkpointPageCount((lastTypeInPage + 1) * 12))
        assertEquals(2_731, BtfIndex.checkpointPageCount(0xffff_ffffL))
        assertThrows(BtfProblem::class.java) {
            BtfIndex.checkpointPageCount(0x1_0000_0000L)
        }
    }

    @Test fun memberPathDeeperThanOldSixtyFourLevelCeilingIsFound() {
        val strings = byteArrayOf(0) + "deep\u0000next\u0000leaf\u0000".toByteArray()
        val typeLength = 66 * 24 + 16
        val data = ByteBuffer.allocate(24 + typeLength + strings.size).order(ByteOrder.LITTLE_ENDIAN)
        data.putShort(0xeb9f.toShort()).put(1).put(0)
        data.putInt(24).putInt(0).putInt(typeLength).putInt(typeLength).putInt(strings.size)
        for (index in 0..65) {
            data.putInt(if (index == 0) 1 else 0).putInt((4 shl 24) or 1).putInt(8)
            data.putInt(if (index == 65) 11 else 6).putInt(if (index == 65) 67 else index + 2)
                .putInt(0)
        }
        data.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
        data.put(strings)
        val request = AnalysisRequest(listOf(FactQuery.MemberOffset("deep_offset", "deep",
            List(65) { "next" } + "leaf", policy)))
        val metrics = BtfScanMetrics()
        val records = ArrayList<KernelRecord>()
        val result = BtfScanCoordinator.scan(request,
            BtfInput.Raw(TestFixtures.source(data.array()), BtfTarget.AARCH64_LE),
            KernelRecordSink(records::add), metrics)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(0L, (records.filterIsInstance<KernelRecord.ScalarCandidate>().single().value()
            as FactValue.OffsetValue).value().toBits())
        assertTrue(metrics.maxPathFrames > 64)
    }

    @Test fun lateReadFailureInvalidatesEarlierTentativeCandidate() {
        val failReads = AtomicBoolean()
        val closes = AtomicInteger()
        val underlying = virtualBtf(100_000, 5)
        val source = ArtifactSource {
            val lease = underlying.openRead()
            object : ArtifactSource.ReadLease {
                override fun size() = lease.size()
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    if (failReads.get()) throw IOException("late read failed")
                    return lease.readFully(offset, length)
                }
                override fun close() { closes.incrementAndGet(); lease.close() }
            }
        }
        var candidateCount = 0
        var sourceState: SourceState? = null
        var providerState: ProviderTerminalState? = null
        var factEnd: KernelRecord.FactEnd? = null
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("size", "int", policy)))
        val outcome = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
            { record ->
                when (record) {
                    is KernelRecord.ScalarCandidate -> { candidateCount++; failReads.set(true) }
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

    @Test fun badLaterDuplicateTypeInvalidatesEarlierCandidate() {
        val bytes = TestFixtures.btf(duplicate = true)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(88, (4 shl 24) or 1 or Int.MIN_VALUE)
            putInt(104, (3 shl 24) or 64)
        }
        val request = AnalysisRequest(listOf(FactQuery.MemberOffset("offset", "foo",
            listOf("bar"), policy)))
        val records = ArrayList<KernelRecord>()
        val result = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(),
                BtfInput.Raw(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)), records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(1, records.filterIsInstance<KernelRecord.ScalarCandidate>().size)
        assertEquals(KernelRecord.SourceProbeState.State.FAILED,
            records.filterIsInstance<KernelRecord.SourceProbeState>().single().state())
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(ProviderTerminalState.FAILED,
            records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
        assertInstanceOf(KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    @Test fun emptyAndTruncatedHeadersHaveDistinctTypedTerminals() {
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("size", "foo", policy)))
        val oversized = TestFixtures.btf().copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(20, Int.MAX_VALUE)
        }
        for ((bytes, expected) in listOf(
            ByteArray(0) to SourceState.EMPTY,
            byteArrayOf(0x9f.toByte()) to SourceState.BTF_CORRUPT,
            TestFixtures.btf().copyOf(12) to SourceState.BTF_CORRUPT,
            TestFixtures.btf().copyOf(23) to SourceState.BTF_CORRUPT,
            ByteArray(24) to SourceState.BTF_CORRUPT,
            oversized to SourceState.BTF_CORRUPT)) {
            val records = ArrayList<KernelRecord>()
            val outcome = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(),
                    BtfInput.Raw(TestFixtures.source(bytes), BtfTarget.AARCH64_LE)), records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome)
            assertEquals(expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            if (expected == SourceState.EMPTY) {
                assertInstanceOf(KernelRecord.FactEnd.Unavailable::class.java,
                    records.filterIsInstance<KernelRecord.FactEnd>().single())
            } else {
                assertInstanceOf(KernelRecord.FactEnd.Failed::class.java,
                    records.filterIsInstance<KernelRecord.FactEnd>().single())
            }
        }
    }

    @Test fun rawOpenFailuresAreUnavailableWithTypedSourceState() {
        val request = AnalysisRequest(listOf(FactQuery.TypeSize("size", "foo", policy)))
        for ((source, expected) in listOf(
            ArtifactSource { throw IOException("open failed") } to SourceState.READ_FAILED,
            ArtifactSource { throw AccessDeniedException("denied") } to SourceState.DENIED)) {
            val records = ArrayList<KernelRecord>()
            val result = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
                records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            assertEquals(expected, records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
            assertEquals(ProviderTerminalState.NOT_APPLICABLE,
                records.filterIsInstance<KernelRecord.ProviderEnd>().single().terminal())
            assertInstanceOf(KernelRecord.FactEnd.Unavailable::class.java,
                records.filterIsInstance<KernelRecord.FactEnd>().single())
        }
    }

    @Test fun duplicateSameValueKeepsFirstWinnerAndThirdDistinctValueConflicts() {
        val request = AnalysisRequest(listOf(FactQuery.MemberOffset("offset", "foo",
            listOf("bar"), policy)))
        for ((offsets, expected) in listOf(
            listOf(32, 32) to KernelRecord.FactEnd.Value::class.java,
            listOf(32, 32, 64, 96) to KernelRecord.FactEnd.Conflict::class.java)) {
            val strings = byteArrayOf(0) + "foo\u0000bar\u0000".toByteArray()
            val typeLength = 16 + offsets.size * 24
            val buffer = ByteBuffer.allocate(24 + typeLength + strings.size)
                .order(ByteOrder.LITTLE_ENDIAN)
            buffer.putShort(0xeb9f.toShort()).put(1).put(0)
            buffer.putInt(24).putInt(0).putInt(typeLength).putInt(typeLength).putInt(strings.size)
            buffer.putInt(0).putInt(1 shl 24).putInt(4).putInt(32)
            for (offset in offsets) {
                buffer.putInt(1).putInt((4 shl 24) or 1).putInt(16)
                buffer.putInt(5).putInt(1).putInt(offset)
            }
            buffer.put(strings)
            val records = ArrayList<KernelRecord>()
            val result = KernelExtractors.scan(request,
                ProviderCall(KernelExtractors.btf(), BtfInput.Raw(
                    TestFixtures.source(buffer.array()), BtfTarget.AARCH64_LE)), records::add)
            assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
            val candidates = records.filterIsInstance<KernelRecord.ScalarCandidate>()
            assertEquals(offsets.map { it / 8L }, candidates.map {
                (it.value() as FactValue.OffsetValue).value().toBits() })
            val terminal = records.filterIsInstance<KernelRecord.FactEnd>().single()
            assertInstanceOf(expected, terminal)
            if (terminal is KernelRecord.FactEnd.Value)
                assertEquals(candidates.first().candidate(), terminal.winner())
        }
    }

    @Test fun anonymousStructCycleFailsOnlyItsProbe() {
        val strings = byteArrayOf(0) + "foo\u0000leaf\u0000".toByteArray()
        val buffer = ByteBuffer.allocate(24 + 24 + strings.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0xeb9f.toShort()).put(1).put(0)
        buffer.putInt(24).putInt(0).putInt(24).putInt(24).putInt(strings.size)
        buffer.putInt(1).putInt((4 shl 24) or 1).putInt(8)
        buffer.putInt(0).putInt(1).putInt(0)
        buffer.put(strings)
        val request = AnalysisRequest(listOf(FactQuery.MemberOffset("offset", "foo",
            listOf("leaf"), policy)))
        val records = ArrayList<KernelRecord>()
        val result = KernelExtractors.scan(request,
            ProviderCall(KernelExtractors.btf(),
                BtfInput.Raw(TestFixtures.source(buffer.array()), BtfTarget.AARCH64_LE)), records::add)
        assertInstanceOf(ExtractionOutcome.Completed::class.java, result)
        assertEquals(SourceState.READY,
            records.filterIsInstance<KernelRecord.SourceEnd>().single().state())
        assertEquals(KernelRecord.SourceProbeState.State.FAILED,
            records.filterIsInstance<KernelRecord.SourceProbeState>().single().state())
        assertInstanceOf(KernelRecord.FactEnd.Failed::class.java,
            records.filterIsInstance<KernelRecord.FactEnd>().single())
    }

    private fun fileSource(path: Path, base: Long, length: Long): ArtifactSource = ArtifactSource {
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

    private fun virtualBtf(typeCount: Int, stringBytes: Int): ArtifactSource {
        require(stringBytes >= 5)
        val typeLength = typeCount.toLong() * 16
        val size = 24L + typeLength + stringBytes
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0xeb9f.toShort()).put(1).put(0)
            putInt(24).putInt(0).putInt(typeLength.toInt())
            putInt(typeLength.toInt()).putInt(stringBytes)
        }.array()
        val type = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(1).putInt(1 shl 24).putInt(4).putInt(32)
        }.array()
        return ArtifactSource {
            object : ArtifactSource.ReadLease {
                override fun size() = size
                override fun readFully(offset: Long, length: Int): ByteChunk {
                    val bytes = ByteArray(length)
                    for (index in bytes.indices) {
                        val at = offset + index
                        bytes[index] = when {
                            at < 24 -> header[at.toInt()]
                            at < 24 + typeLength -> type[((at - 24) % 16).toInt()]
                            at in (25 + typeLength)..(28 + typeLength) ->
                                "int\u0000".toByteArray()[((at - 25 - typeLength)).toInt()]
                            else -> 0
                        }
                    }
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
                }
                override fun close() {}
            }
        }
    }
}
