/*
 * Exercises the BTF evidence provider against synthetic fixtures and real kernel artifacts,
 * including recovery, query isolation, and source limits.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.TestSources
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport

import io.github.nickji2019.kernelsymbolextractor.KernelBtfConversions
import io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess
import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.TestFixtures
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.EvidenceReconciler
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.RequestedProbe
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

/**
 * Checks BTF evidence-provider recovery and query behavior across malformed, partial, and complete
 * inputs.
 */
internal class BtfEvidenceProviderTest {
    /** Repeated partial names reuse exact-offset outcomes without poisoning valid suffixes. */
    @Test
    fun repeatedPartialNamesReuseSuccessfulAndMalformedDecodes() {
        val longName = "x".repeat(4096).toByteArray()
        val cases = listOf(
            Triple(byteArrayOf(0) + longName + byteArrayOf(0, 0xff.toByte(), 0), 1, false),
            Triple(byteArrayOf(0) + longName + byteArrayOf(0xff.toByte(), 0), 1, true),
            Triple(byteArrayOf(0, 0xff.toByte()) + longName + byteArrayOf(0), 2, false))
        for ((strings, offset, malformed) in cases) {
            val metrics = BtfScanMetrics()
            val index = parseNameReferences(strings, List(64) { offset }, 0,
                Endianness.LITTLE, true, metrics)
            assertEquals(1L, metrics.nameDecodes)
            assertEquals(63L, metrics.nameCacheHits)
            assertEquals(1, metrics.maxCachedNameEntries)
            assertEquals(if (malformed) 0L else 8192L, metrics.maxCachedNameBytes)
            assertEquals(if (malformed) 64 else 0, index.recordFaults.size)
            assertEquals(1, index.stringFaults.size)
            if (malformed) assertTrue(index.recordFaults.values.all { it.name == null })
        }
        val strings = byteArrayOf(0, 0xff.toByte()) + longName + byteArrayOf(0)
        val mixed = parseNameReferences(strings, List(64) { if (it % 2 == 0) 1 else 2 },
            999, Endianness.LITTLE, true)
        assertTrue(mixed.recordFaults.values.filter { it.recordId % 2 == 1 }.all { it.name == null })
        assertTrue(mixed.recordFaults.values.filter { it.recordId % 2 == 0 }.all { it.name == "x".repeat(4096) })
    }

    /** The entry limit uses access order and evicted offsets are decoded again. */
    @Test
    fun decodedNameCacheEvictsLeastRecentlyUsedOffsetsAtItsEntryLimit() {
        val text = StringBuilder("\u0000")
        val offsets = List(4097) { ordinal -> text.length.also { text.append("n$ordinal\u0000") } }
        val strings = text.toString().toByteArray() + byteArrayOf(0xff.toByte(), 0)
        val sequence = offsets.take(4096) + offsets[0] + offsets.last() + offsets[0] + offsets[1]
        val metrics = BtfScanMetrics()
        val index = parseNameReferences(strings, sequence, 0, Endianness.LITTLE, true, metrics)
        assertTrue(index.recordFaults.isEmpty())
        assertEquals(4096, metrics.maxCachedNameEntries)
        assertTrue(metrics.maxCachedNameBytes <= 1_048_576L)
        assertEquals(4098L, metrics.nameDecodes)
        assertEquals(2L, metrics.nameCacheHits)
    }

    /** Character payload has its own cap; an oversized name remains accepted without caching. */
    @Test
    fun decodedNameCacheBoundsPayloadAndDoesNotRejectOversizedNames() {
        val name = "x".repeat(8192)
        val strings = ("\u0000" + (name + "\u0000").repeat(65)).toByteArray() + byteArrayOf(0xff.toByte(), 0)
        val metrics = BtfScanMetrics()
        val index = parseNameReferences(strings, List(65) { 1 + it * 8193 } + 1,
            0, Endianness.LITTLE, true, metrics)
        assertTrue(index.recordFaults.isEmpty())
        assertEquals(64, metrics.maxCachedNameEntries)
        assertEquals(1_048_576L, metrics.maxCachedNameBytes)
        assertEquals(66L, metrics.nameDecodes)

        val oversized = ("\u0000" + "x".repeat(524289) + "\u0000").toByteArray() + byteArrayOf(0xff.toByte(), 0)
        val oversizeMetrics = BtfScanMetrics()
        val large = parseNameReferences(oversized, listOf(1, 1, 1), 0,
            Endianness.LITTLE, true, oversizeMetrics)
        assertTrue(large.recordFaults.isEmpty())
        assertEquals(3L, oversizeMetrics.nameDecodes)
        assertEquals(0, oversizeMetrics.maxCachedNameEntries)
        assertEquals(0L, oversizeMetrics.maxCachedNameBytes)
    }

    /** Cached diagnostic strings cannot cross index ownership, and clean records need no cache. */
    @Test
    fun nameReuseStaysWithinItsIndexAndCleanValidationDoesNotCreateEntries() {
        for (name in listOf("first", "other")) {
            val strings = ("\u0000$name\u0000").toByteArray()
            val metrics = BtfScanMetrics()
            val faulty = parseNameReferences(strings, List(64) { 1 }, 999,
                Endianness.LITTLE, false, metrics)
            assertTrue(faulty.recordFaults.values.all { it.name == name })
            assertEquals(1L, metrics.nameDecodes)
            assertEquals(63L, metrics.nameCacheHits)
            val cleanMetrics = BtfScanMetrics()
            val clean = parseNameReferences(strings, List(64) { 1 }, 0,
                Endianness.LITTLE, false, cleanMetrics)
            assertFalse(clean.hasDamage)
            assertEquals(0L, cleanMetrics.nameDecodes)
            assertEquals(0, cleanMetrics.maxCachedNameEntries)
        }
    }

    /** Preserves code-point suffixes, empty names, and the first failed record field. */
    @Test
    fun cleanStringProofPreservesNameBoundariesAndDiagnosticNames() {
        val strings = "\u0000a¢中😀ok\u0000".toByteArray(Charsets.UTF_8)
        val valid = listOf(0, 1, 2, 4, 7, 11, 12, 13)
        val invalid = listOf(3, 5, 6, 8, 9, 10, strings.size, -1)
        for (endian in Endianness.values()) {
            for (partial in listOf(false, true)) {
                val clean = parseNameReferences(strings, valid, 0, endian, partial)
                assertFalse(clean.hasDamage)
                val faulty = parseNameReferences(strings, valid + invalid, 999, endian, partial)
                assertTrue(faulty.stringFaults.isEmpty())
                assertEquals(valid.size + invalid.size, faulty.recordFaults.size)
                for ((ordinal, offset) in (valid + invalid).withIndex()) {
                    val validName = ordinal < valid.size
                    val expectedName =
                        if (validName) {
                            val end = (offset until strings.size).first { strings[it] == 0.toByte() }
                            String(strings, offset, end - offset, Charsets.UTF_8)
                        }
                        else null
                    assertEquals(
                        BtfIndex.RecordFault(
                            ordinal + 1, 8, expectedName,
                            24L + ordinal * 12 + if (validName) 8 else 0,
                            4, "btf.malformed"),
                        faulty.recordFaults[ordinal + 1],
                        "endian=$endian partial=$partial nameOffset=$offset")
                }
            }
        }
    }

    /** Keeps strict rejection and partial name failure for every malformed encoding class. */
    @Test
    fun damagedStringsKeepEncodingFailuresAndRecoverableSuffixes() {
        val malformed = listOf(
            byteArrayOf(0xc0.toByte(), 0xaf.toByte()),
            byteArrayOf(0xe0.toByte(), 0x80.toByte(), 0xaf.toByte()),
            byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte()),
            byteArrayOf(0xf4.toByte(), 0x90.toByte(), 0x80.toByte(), 0x80.toByte()),
            byteArrayOf(0xef.toByte(), 0xbf.toByte(), 0xbd.toByte()),
            byteArrayOf(0xe4.toByte(), 0xb8.toByte()),
            byteArrayOf(0xff.toByte()))
        for (endian in Endianness.values()) {
            for (bad in malformed) {
                val strings = byteArrayOf(0) + bad + byteArrayOf(0)
                assertEquals("btf.malformed", assertThrows(BtfProblem::class.java) {
                    parseNameReferences(strings, listOf(1), 999, endian, false)
                }.code)
                val partial = parseNameReferences(strings, listOf(1), 999, endian, true)
                assertEquals(1, partial.stringFaults.size)
                assertEquals(BtfIndex.RecordFault(1, 8, null, 24, 4, "btf.malformed"),
                    partial.recordFaults[1])
            }
            val strings = byteArrayOf(0, 0xff.toByte(), 'o'.code.toByte(), 'k'.code.toByte(), 0)
            val suffix = parseNameReferences(strings, listOf(1, 2), 999, endian, true)
            assertEquals(BtfIndex.RecordFault(1, 8, null, 24, 4, "btf.malformed"), suffix.recordFaults[1])
            assertEquals(BtfIndex.RecordFault(2, 8, "ok", 44, 4, "btf.malformed"), suffix.recordFaults[2])
            val damage = suffix.stringFaults.single()
            assertEquals(49L, damage.checkedOffset)
            assertEquals(1L, damage.checkedLength)
            assertEquals(50L, damage.unknownOffset)
            assertEquals(2L, damage.unknownLength)
            assertEquals(52L, damage.terminatorOffset)
            val unterminated = byteArrayOf(0, 'o'.code.toByte(), 'k'.code.toByte())
            assertThrows(BtfProblem::class.java) {
                parseNameReferences(unterminated, listOf(1), 999, endian, false)
            }
            val partial = parseNameReferences(unterminated, listOf(1), 999, endian, true)
            assertEquals(BtfIndex.RecordFault(1, 8, null, 24, 4, "btf.malformed"), partial.recordFaults[1])
            assertNull(partial.stringFaults.single().terminatorOffset)
        }
    }

    /** Lazy diagnostic decoding still works after source-window eviction and preserves cancel. */
    @Test
    fun diagnosticNameCrossesSourceWindowsAndStringValidationRemainsCancellable() {
        val window = KernelResource.MAX_READ_BYTES / 2
        val nameOffset = window - 1 - 36
        val strings = ByteArray(window * 2 + 64)
        "中ok".toByteArray(Charsets.UTF_8).copyInto(strings, nameOffset)
        for (endian in Endianness.values()) {
            val bytes = nameReferenceBtf(strings, listOf(nameOffset), 999, endian)
            var cancel = false
            var reads = 0
            val reader = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    assertTrue(length in 1..window)
                    reads++
                    if (cancel && offset >= window) Thread.currentThread().interrupt()
                    return ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
                }
            }
            for (partial in listOf(false, true)) {
                val index = BtfIndex.parse(BtfByteReader.Source(reader, endian), endian,
                    StandardLimits.btf, OperationCheckpoint(), false, allowPartialPrefix = partial)
                assertTrue(index.stringFaults.isEmpty())
                assertEquals(BtfIndex.RecordFault(1, 8, "中ok", 32, 4, "btf.malformed"), index.recordFaults[1])
            }
            assertTrue(reads >= 6, "both parses cross three source windows")
            cancel = true
            try {
                assertThrows(OperationStop::class.java) {
                    BtfIndex.parse(BtfByteReader.Source(reader, endian), endian,
                        StandardLimits.btf, OperationCheckpoint(), false)
                }
                assertTrue(Thread.currentThread().isInterrupted)
            } finally {
                Thread.interrupted()
            }
        }
    }

    /** Parses typedef name references without imposing query-specific traversal. */
    private fun parseNameReferences(
        strings: ByteArray, offsets: List<Int>, type: Int, endian: Endianness, partial: Boolean,
        metrics: BtfScanMetrics? = null
    ): BtfIndex = BtfIndex.parse(
        BtfByteReader.Memory(ByteBuffer.wrap(nameReferenceBtf(strings, offsets, type, endian)), endian),
        endian, StandardLimits.btf, OperationCheckpoint(), false, metrics, allowPartialPrefix = partial)

    /** Builds a compact BTF table whose only varying fields are names and a type reference. */
    private fun nameReferenceBtf(
        strings: ByteArray, offsets: List<Int>, type: Int, endian: Endianness
    ): ByteArray {
        val typeBytes = offsets.size * 12
        val buffer = ByteBuffer.allocate(24 + typeBytes + strings.size)
            .order(if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        buffer.putShort(0xeb9f.toShort()).put(1.toByte()).put(0.toByte()).putInt(24)
            .putInt(0).putInt(typeBytes).putInt(typeBytes).putInt(strings.size)
        for (offset in offsets) buffer.putInt(offset).putInt(8 shl 24).putInt(type)
        return buffer.put(strings).array()
    }

    /** Verifies that checkpoint pages round up partial type records without under allocation. */
    @Test
    fun checkpointPagesRoundUpPartialTypeRecordsWithoutUnderAllocation() {
        assertEquals(0, BtfIndex.checkpointPageCount(0))
        assertEquals(1, BtfIndex.checkpointPageCount(1))
        assertEquals(1, BtfIndex.checkpointPageCount(11))
        assertEquals(1, BtfIndex.checkpointPageCount(12))
        assertEquals(2, BtfIndex.checkpointPageCount(12L * 131_072 + 1))
    }

    /**
     * Verifies that partial prefix keeps checked records and marks the remaining type bytes
     * unknown.
     */
    @Test
    fun partialPrefixKeepsCheckedRecordsAndMarksTheRemainingTypeBytesUnknown() {
        val complete = TestFixtures.btf()
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val typeLength = header.getInt(12)
        val stringStart = 24 + typeLength
        val typeBytes = complete.copyOfRange(24, stringStart)
        val strings = complete.copyOfRange(stringStart, complete.size)
        val damagedRecord =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .array()
        val malformed =
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + damagedRecord.size)
                    .putInt(16, typeLength + damagedRecord.size)
            } + typeBytes + damagedRecord + strings
        val reader = BtfByteReader.Memory(ByteBuffer.wrap(malformed), Endianness.LITTLE)
        val index =
            BtfIndex.parse(
                reader,
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertEquals(
            BtfIndex.UnknownSuffix(
                24L + typeLength, 24L + typeLength + damagedRecord.size, "btf.kind_unsupported"),
            index.unknownSuffix)
        assertTrue(index.memberOffsets("foo", listOf("bar"), 8, OperationCheckpoint()).isNotEmpty())
        index.validateRecoveryClosure(2, OperationCheckpoint())

        val badReference =
            complete.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(24 + 16 + 16, 99)
            }
        val badReferenceIndex =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(badReference), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertTrue(badReferenceIndex.hasDamage)
        assertEquals(
            "btf.malformed",
            assertThrows(BtfProblem::class.java) {
                    badReferenceIndex.validateRecoveryClosure(2, OperationCheckpoint())
                }
                .code)

        val cyclic =
            complete.copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(24 + 16 + 16, 2)
            }
        val cyclicIndex =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(cyclic), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false)
        assertEquals(
            "btf.type_cycle",
            assertThrows(BtfProblem::class.java) {
                    cyclicIndex.validateRecoveryClosure(2, OperationCheckpoint())
                }
                .code)

        val truncatedRecord =
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + 4)
                    .putInt(16, typeLength + 4)
            } + typeBytes + byteArrayOf(0, 0, 0, 0) + strings
        val truncatedIndex =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(truncatedRecord), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertEquals(
            BtfIndex.UnknownSuffix(24L + typeLength, 24L + typeLength + 4, "btf.malformed"),
            truncatedIndex.unknownSuffix)
    }

    /**
     * Verifies that framed typed fault does not hide later records and is scoped by kind and name.
     */
    @Test
    fun framedTypedFaultDoesNotHideLaterRecordsAndIsScopedByKindAndName() {
        val validTyped = enumSequenceBtf(badRecordName = "bad", badNameOffset = false)
        val index =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(validTyped), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        val enumProbe = ProbeSpec.BtfEnumValue("enumx", "value")
        assertEquals(1, index.recordFaults.size)
        assertEquals(2, index.recordFaults.keys.single())
        assertFalse(index.hasRelevantFault(ProbeSpec.BtfEnumValue("enumy", "value")))
        assertEquals(
            listOf(7L),
            index.enumValues("enumy", "value", 8, OperationCheckpoint()).map { it.value })

        val unreadableName = enumSequenceBtf(badRecordName = "bad", badNameOffset = true)
        val unreadableIndex =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(unreadableName), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertFalse(unreadableIndex.hasRelevantFault(enumProbe))
        assertFalse(
            unreadableIndex.hasRelevantFault(ProbeSpec.BtfMemberOffset("foo", listOf("bar"))))
        assertEquals(
            listOf(7L),
            unreadableIndex.enumValues("enumy", "value", 8, OperationCheckpoint()).map { it.value })
        val typedDamage = unreadableIndex.damageObservation()
        val typedFault = unreadableIndex.recordFaults.values.single()
        assertEquals(4, typedFault.length, "the failed name-offset field is one encoded u32")
        assertTrue(
            typedDamage.checkedRanges().any {
                it.logicalRange().start().toBits() == typedFault.offset &&
                    it.logicalRange().endExclusive().toBits() == typedFault.offset + 4
            })
        assertTrue(
            typedDamage.unknownRanges().any {
                it.logicalRange().start().toBits() == typedFault.offset + 4
            },
            "the unread remainder of the record stays unknown")
    }

    /** Verifies that unrelated malformed string does not erase a closed recovery candidate. */
    @Test
    fun unrelatedMalformedStringDoesNotEraseAClosedRecoveryCandidate() {
        val complete = TestFixtures.btf()
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val oldStringLength = header.getInt(20)
        val malformedTail =
            byteArrayOf(0xff.toByte()) + "unvalidated-tail".toByteArray() + byteArrayOf(0)
        val bytes = complete + malformedTail
        ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(20, oldStringLength + malformedTail.size)
        val index =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(bytes), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertTrue(index.hasDamage)
        assertEquals(1, index.stringFaults.size)
        val stringFault = index.stringFaults.single()
        assertEquals(
            1L,
            stringFault.checkedLength,
            "only the malformed lead byte is UTF-8 validated as the fault")
        assertEquals(
            malformedTail.size.toLong() - 2,
            stringFault.unknownLength,
            "bytes after the malformed byte and before the terminator remain unvalidated")
        assertEquals(
            bytes.size.toLong() - 1,
            stringFault.terminatorOffset,
            "the terminator is checked as a separate one-byte interval")
        assertTrue(
            index.damageObservation().checkedRanges.any { range ->
                range.logicalRange().start().toBits() == bytes.size.toLong() - 1 &&
                    range.logicalRange().endExclusive().toBits() == bytes.size.toLong()
            })
        assertTrue(index.recordFaults.isEmpty())
        assertThrows(BtfProblem::class.java) {
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(bytes), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = false)
        }

        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.memberOffset(
                "foo", listOf("bar"), VerificationPolicy.RequireIndependentFamilies(1))
        val outcome =
            LegacyBtfTestAccess.provider()
                .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(material)))
        assertTrue(outcome is ExtractionOutcome.Completed<*>, describe(outcome))
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(SourceState.PARTIAL, report.sources().single().state())
        assertEquals(
            FactState.VALUE,
            report.result(query).state(),
            report.result(query).attempts().toString())
        assertTrue(report.result(query).usable())

        val unterminated = complete + byteArrayOf(0xff.toByte())
        ByteBuffer.wrap(unterminated).order(ByteOrder.LITTLE_ENDIAN).putInt(20, oldStringLength + 1)
        val unterminatedIndex =
            try {
                BtfIndex.parse(
                    BtfByteReader.Memory(ByteBuffer.wrap(unterminated), Endianness.LITTLE),
                    Endianness.LITTLE,
                    StandardLimits.btf,
                    OperationCheckpoint(),
                    streaming = false,
                    allowPartialPrefix = true)
            } catch (problem: BtfProblem) {
                throw AssertionError(problem.code, problem)
            }
        val direct = unterminatedIndex.memberOffsets("foo", listOf("bar"), 8, OperationCheckpoint())
        assertTrue(direct.isNotEmpty(), direct.toString())
        try {
            unterminatedIndex.validateRecoveryClosure(direct.single().typeId, OperationCheckpoint())
        } catch (problem: BtfProblem) {
            throw AssertionError(problem.code, problem)
        }
        val unterminatedMaterial =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(unterminated.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(unterminated)))
        val unterminatedOutcome =
            LegacyBtfTestAccess.provider()
                .extract(
                    AnalysisRequest(listOf(query)),
                    BtfInput.Materials(listOf(unterminatedMaterial)))
        assertTrue(
            unterminatedOutcome is ExtractionOutcome.Completed<*>, unterminatedOutcome.toString())
        val unterminatedReport =
            (unterminatedOutcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(
            FactState.VALUE,
            unterminatedReport.result(query).state(),
            unterminatedReport.result(query).attempts().toString())
        assertTrue(unterminatedReport.result(query).usable())
    }

    /**
     * Verifies that public extraction promotes a recovery proven independent of typed damaged
     * sibling record.
     */
    @Test
    fun publicExtractionPromotesARecoveryProvenIndependentOfTypedDamagedSiblingRecord() {
        val bytes = enumSequenceBtf(badRecordName = "broken", badNameOffset = false)
        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.enumValue("enumy", "value", VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val outcome =
            LegacyBtfTestAccess.provider().extract(request, BtfInput.Materials(listOf(material)))
        assertTrue(outcome is ExtractionOutcome.Completed<*>)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val result = report.result(query)
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
        assertEquals(SourceState.PARTIAL, report.sources().single().state())
        assertEquals(FactState.VALUE, result.state())
        assertTrue(result.usable())
        assertEquals(
            listOf(7L), result.candidates().map { (it.value() as FactValue.SignedValue).value() })
        assertEquals(
            RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE,
            result.candidates().single().evidence().single().let {
                (it as RecoveryEvidence).status()
            })
    }

    /** Verifies that ready value survives query local failed BTF sibling. */
    @Test
    fun readyValueSurvivesQueryLocalFailedBtfSibling() {
        val good = TestFixtures.enum64Btf(7, signed = false)
        val bad = TestFixtures.enum64Btf(Long.MIN_VALUE, signed = false)
        val badIndex =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(bad), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertNull(badIndex.unknownSuffix)
        assertTrue(badIndex.recordFaults.isEmpty(), badIndex.recordFaults.toString())
        assertEquals(
            "btf.enum_out_of_range",
            assertThrows(BtfProblem::class.java) {
                    badIndex.enumValues("enumx", "value", 8, OperationCheckpoint())
                }
                .code)
        /** Wraps fixture bytes as a BTF material for provider tests. */
        fun material(bytes: ByteArray) =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))

        val query =
            FactQuery.enumValue("enumx", "value", VerificationPolicy.RequireIndependentFamilies(1))
        val raw =
            BtfEvidenceProvider.collect(
                listOf(material(good), material(bad)),
                listOf(RequestedProbe("fact.enum", ProbeSpec.BtfEnumValue("enumx", "value"))),
                StandardLimits.btf,
                OperationCheckpoint(),
                TestFixtures.producer)
        val rawRequest =
            ExtractionRequestSet(
                listOf(
                    FactRequirement(
                        "fact.enum",
                        FactValueType.SignedType.instance(),
                        true,
                        listOf(ProbeSpec.BtfEnumValue("enumx", "value")),
                        emptyList(),
                        VerificationPolicy.RequireIndependentFamilies(1))))
        assertTrue(ProviderReportContractValidator.valid(rawRequest, raw), raw.toString())
        val outcome =
            LegacyBtfTestAccess.provider()
                .extract(
                    AnalysisRequest(listOf(query)),
                    BtfInput.Materials(listOf(material(good), material(bad))))
        assertTrue(outcome is ExtractionOutcome.Completed<*>, describe(outcome))
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
        assertEquals(
            FactState.VALUE,
            report.result(query).state(),
            report.result(query).attempts().toString())
        assertTrue(report.result(query).usable())
    }

    /** Verifies that ready value survives damaged sibling in either material order. */
    @Test
    fun readyValueSurvivesDamagedSiblingInEitherMaterialOrder() {
        val good = TestFixtures.btf()
        val bad = withUnsupportedTypeSuffix(TestFixtures.enum64Btf(7, signed = false))
        /** Wraps fixture bytes as a BTF material for provider tests. */
        fun material(bytes: ByteArray) =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))

        val query =
            FactQuery.memberOffset(
                "foo", listOf("bar"), VerificationPolicy.RequireIndependentFamilies(1))
        for (ordered in
            listOf(listOf(material(good), material(bad)), listOf(material(bad), material(good)))) {
            val outcome =
                LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(ordered))
            assertTrue(outcome is ExtractionOutcome.Completed<*>, describe(outcome))
            val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
            assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
            assertEquals(
                FactState.VALUE,
                report.result(query).state(),
                report.result(query).attempts().toString())
            assertTrue(report.result(query).usable())
            assertTrue(report.result(query).complete())
            assertEquals(1, report.result(query).candidates().size)
            assertTrue(report.sources().any { it.state() == SourceState.PARTIAL })
        }
    }

    /** Verifies that partial recovery does not call multiple same name matches unique. */
    @Test
    fun partialRecoveryDoesNotCallMultipleSameNameMatchesUnique() {
        val bytes = enumRepeatedBtf(duplicate = true, badSameName = false)
        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.enumValue("enumy", "value", VerificationPolicy.RequireIndependentFamilies(1))
        val report =
            (LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed<ProviderFactReport>)
                .report()
        val result = report.result(query)
        assertEquals(FactState.PARTIAL, result.state())
        assertFalse(result.usable())
        assertEquals(2, result.recoveredCandidates().size)
        assertTrue(
            result.recoveredCandidates().all {
                it.evidence().status() == RecoveryStatus.UNIQUENESS_UNRESOLVED
            })
    }

    /** Verifies that same name typed fault keeps valid recovery but blocks uniqueness. */
    @Test
    fun sameNameTypedFaultKeepsValidRecoveryButBlocksUniqueness() {
        val bytes = enumRepeatedBtf(duplicate = false, badSameName = true)
        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.enumValue("enumy", "value", VerificationPolicy.RequireIndependentFamilies(1))
        val report =
            (LegacyBtfTestAccess.provider()
                    .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(material)))
                    as ExtractionOutcome.Completed<ProviderFactReport>)
                .report()
        val result = report.result(query)
        assertEquals(FactState.PARTIAL, result.state())
        assertFalse(result.usable())
        assertEquals(1, result.recoveredCandidates().size)
        assertEquals(
            7L, (result.recoveredCandidates().single().value() as FactValue.SignedValue).value())
        assertEquals(
            RecoveryStatus.UNIQUENESS_UNRESOLVED,
            result.recoveredCandidates().single().evidence().status())
    }

    /** Verifies that same name candidate with malformed closure string cannot promote. */
    @Test
    fun sameNameCandidateWithMalformedClosureStringCannotPromote() {
        val bytes = enumWithMalformedSiblingMemberName()
        val index =
            BtfIndex.parse(
                BtfByteReader.Memory(ByteBuffer.wrap(bytes), Endianness.LITTLE),
                Endianness.LITTLE,
                StandardLimits.btf,
                OperationCheckpoint(),
                streaming = false,
                allowPartialPrefix = true)
        assertEquals(
            listOf(7L, 7L),
            index.enumValues("enumy", "value", 8, OperationCheckpoint()).map { it.value })
        assertEquals(
            "btf.malformed",
            assertThrows(BtfProblem::class.java) {
                    index.validateRecoveryClosure(2, OperationCheckpoint())
                }
                .code)

        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.enumValue("enumy", "value", VerificationPolicy.RequireIndependentFamilies(1))
        val outcome =
            LegacyBtfTestAccess.provider()
                .extract(AnalysisRequest(listOf(query)), BtfInput.Materials(listOf(material)))
        assertTrue(outcome is ExtractionOutcome.Completed<*>, describe(outcome))
        val result =
            (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report().result(query)
        assertEquals(FactState.PARTIAL, result.state())
        assertFalse(result.usable())
        assertEquals(1, result.recoveredCandidates().size)
        assertEquals(
            RecoveryStatus.UNIQUENESS_UNRESOLVED,
            result.recoveredCandidates().single().evidence().status())
    }

    /** Builds an enum BTF fixture with selectable damaged record-name or name-offset data. */
    private fun enumSequenceBtf(badRecordName: String, badNameOffset: Boolean): ByteArray {
        val strings =
            byteArrayOf(0) +
                "enumx\u0000value\u0000".toByteArray() +
                badRecordName.toByteArray() +
                byteArrayOf(0) +
                "enumy\u0000".toByteArray()
        val badRecordNameOffset = if (badNameOffset) 999 else 13
        val types =
            ByteBuffer.allocate(60)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1)
                .putInt((6 shl 24) or 1)
                .putInt(4)
                .putInt(7)
                .putInt(1)
                .putInt(badRecordNameOffset)
                .putInt((6 shl 24) or 1)
                .putInt(4)
                .putInt(999)
                .putInt(2)
                .putInt(14 + badRecordName.length)
                .putInt((6 shl 24) or 1)
                .putInt(4)
                .putInt(7)
                .putInt(7)
                .array()
        val header =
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
                .array()
        return header + types + strings
    }

    /** Builds an enum BTF fixture with optional duplicate entries and a damaged same-name entry. */
    private fun enumRepeatedBtf(duplicate: Boolean, badSameName: Boolean): ByteArray {
        val base = enumSequenceBtf("bad", badNameOffset = false)
        val header = ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN)
        val typeLength = header.getInt(12)
        val enumyName = 14 + "bad".length
        val types = base.copyOfRange(24, 24 + typeLength)
        // Record 2 has a readable enumy type name and an invalid member-name offset.
        if (badSameName)
            ByteBuffer.wrap(types)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(20, enumyName)
                .putInt(20 + 12, 999)
        val appended =
            if (!duplicate) ByteArray(0)
            else
                ByteBuffer.allocate(20)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(enumyName)
                    .putInt((6 shl 24) or 1)
                    .putInt(4)
                    .putInt(7)
                    .putInt(8)
                    .array()
        val strings = base.copyOfRange(24 + typeLength, base.size)
        val newTypes = types + appended
        val newHeader =
            base.copyOfRange(0, 24).also {
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, newTypes.size)
                    .putInt(16, newTypes.size)
            }
        return newHeader + newTypes + strings
    }

    /** Builds a BTF fixture whose sibling struct member name is malformed. */
    private fun enumWithMalformedSiblingMemberName(): ByteArray {
        val base = enumSequenceBtf("bad", badNameOffset = false)
        val header = ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN)
        val oldTypeLength = header.getInt(12)
        val oldStringLength = header.getInt(20)
        val enumyName = 14 + "bad".length
        val badStringName = oldStringLength
        val oldTypes = base.copyOfRange(24, 24 + oldTypeLength)
        val firstType = oldTypes.copyOfRange(0, 20)
        val secondHeader =
            oldTypes.copyOfRange(20, 32).also {
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(0, enumyName)
                    .putInt(4, (6 shl 24) or 2)
                    .putInt(8, 4)
            }
        val firstEntry =
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(7).putInt(7).array()
        val badNamedEntry =
            ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(badStringName)
                .putInt(8)
                .array()
        val thirdType = oldTypes.copyOfRange(40, 60)
        val types = firstType + secondHeader + firstEntry + badNamedEntry + thirdType
        val strings =
            base.copyOfRange(24 + oldTypeLength, base.size) + byteArrayOf(0xff.toByte(), 0)
        val newHeader =
            base.copyOfRange(0, 24).also {
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, types.size)
                    .putInt(16, types.size)
                    .putInt(20, oldStringLength + 2)
            }
        return newHeader + types + strings
    }

    /** Appends an unsupported type record to a complete BTF fixture. */
    private fun withUnsupportedTypeSuffix(complete: ByteArray): ByteArray {
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val oldTypeLength = header.getInt(12)
        val oldStringOffset = header.getInt(16)
        val suffix =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .array()
        val newTypes = complete.copyOfRange(24, 24 + oldTypeLength) + suffix
        val strings = complete.copyOfRange(24 + oldStringOffset, complete.size)
        val newHeader =
            complete.copyOfRange(0, 24).also {
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, newTypes.size)
                    .putInt(16, newTypes.size)
            }
        return newHeader + newTypes + strings
    }

    /** Formats an extraction outcome for assertion diagnostics. */
    private fun describe(outcome: ExtractionOutcome<*>): String =
        when (outcome) {
            is ExtractionOutcome.Rejected<*> ->
                "rejected ${outcome.stage()} ${
            outcome.failure().code().value()
        } ${outcome.failure().detailCode().value()}"

            is ExtractionOutcome.Failed<*> ->
                "failed ${outcome.stage()} ${
            outcome.failure().code().value()
        } ${outcome.failure().detailCode().value()}"

            is ExtractionOutcome.Cancelled<*> -> "cancelled ${outcome.reason()}"
            is ExtractionOutcome.Completed<*> -> "completed"
        }

    /**
     * Verifies that public materials extraction retains a unique prefix candidate as partial
     * recovery.
     */
    @Test
    fun publicMaterialsExtractionRetainsAUniquePrefixCandidateAsPartialRecovery() {
        val complete = TestFixtures.btf()
        val header = ByteBuffer.wrap(complete).order(ByteOrder.LITTLE_ENDIAN)
        val typeLength = header.getInt(12)
        val stringStart = 24 + typeLength
        val typeBytes = complete.copyOfRange(24, stringStart)
        val strings = complete.copyOfRange(stringStart, complete.size)
        val damagedRecord =
            ByteBuffer.allocate(12)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0)
                .putInt(31 shl 24)
                .putInt(0)
                .array()
        val bytes =
            ByteArray(24).also {
                complete.copyInto(it, 0, 0, 24)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(12, typeLength + damagedRecord.size)
                    .putInt(16, typeLength + damagedRecord.size)
            } + typeBytes + damagedRecord + strings
        val material =
            BtfMaterial(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE,
                SourceState.READY,
                StableCode("provider.completed"),
                UInt64.fromBits(bytes.size.toLong()),
                emptyList(),
                TestSources.tableBytes(ByteBuffer.wrap(bytes)))
        val query =
            FactQuery.memberOffset(
                "foo", listOf("bar"), VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val outcome =
            LegacyBtfTestAccess.provider().extract(request, BtfInput.Materials(listOf(material)))

        assertTrue(outcome is ExtractionOutcome.Completed<*>)
        val report = (outcome as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val result = report.result(query)
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().single().terminal())
        assertEquals(SourceState.PARTIAL, report.sources().single().state())
        assertEquals(FactState.PARTIAL, result.state())
        assertFalse(result.usable())
        assertTrue(result.candidates().isEmpty())
        val recovered = result.recoveredCandidates().single()
        assertEquals(RecoveryStatus.UNIQUENESS_UNRESOLVED, recovered.evidence().status())
        assertEquals(4L, (recovered.value() as FactValue.OffsetValue).value().toBits())
        assertEquals(1, recovered.damage().unknownRanges().size)
    }

    /**
     * Verifies that cumulative observation counts use long across sources but candidate lists stay
     * int bounded.
     */
    @Test
    fun cumulativeObservationCountsUseLongAcrossSourcesButCandidateListsStayIntBounded() {
        assertEquals(
            Int.MAX_VALUE.toLong() + 1L,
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

    /**
     * Verifies that public from raw and materials extract preserve valid former limit plus one
     * bytes.
     */
    @Test
    fun publicFromRawAndMaterialsExtractPreserveValidFormerLimitPlusOneBytes() {
        val tableSize = 134_217_729
        val stringLength = tableSize - 40
        val bytes = largeValidBtfPrefix(tableSize)
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source = sparseSource(tableSize.toLong(), listOf(0L to bytes), opens, closes, reads)
        val conversion: BtfConversionOutcome =
            TestSources.convertRaw(source, BtfTarget.AARCH64_LE)
        val material = (conversion as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.READY, material.state())
        assertEquals(DetectedFormat.RAW_BTF, material.detectedFormat())
        assertEquals(tableSize, material.data().remaining())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 100)

        assertFullLargeBtfOracle(material.data(), tableSize, bytes)

        val policy = VerificationPolicy.RequireIndependentFamilies(1)
        val query = FactQuery.typeSize("int", policy)
        val request = AnalysisRequest(listOf(query))
        val extraction: ExtractionOutcome<ProviderFactReport> =
            LegacyBtfTestAccess.provider().extract(request, BtfInput.Materials(listOf(material)))
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        val fact: FactResult<FactValue.OffsetValue> = report.result(query)
        assertTrue(fact.usable())
        val value = fact.candidates().single().value() as FactValue.OffsetValue
        assertEquals(4L, value.value().toBits())
    }

    /** Verifies that public android boot conversion streams embedded former limit plus one BTF. */
    @Test
    fun publicAndroidBootConversionStreamsEmbeddedFormerLimitPlusOneBtf() {
        val tableSize = 134_217_729
        val btfPrefix = largeValidBtfPrefix(tableSize)
        val imageSize = 128L + tableSize
        val tableOffset = 4096L + 128L
        val bootHeader =
            ByteArray(4096).also {
                "ANDROID!".toByteArray().copyInto(it)
                ByteBuffer.wrap(it)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(8, imageSize.toInt())
                    .putInt(20, 1580)
                    .putInt(40, 4)
            }
        val imageHeader = ByteArray(64).also { "ARMd".toByteArray().copyInto(it, 56) }
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val source =
            sparseSource(
                4096L + imageSize,
                listOf(0L to bootHeader, 4096L to imageHeader, tableOffset to btfPrefix),
                opens,
                closes,
                reads)
        val conversion: BtfConversionOutcome =
            TestSources.convertBoot(source, BtfTarget.AARCH64_LE)
        val material = (conversion as BtfConversionOutcome.Completed).material()
        assertEquals(SourceKind.ANDROID_BOOT, material.sourceKind())
        assertEquals(DetectedFormat.ANDROID_BOOT, material.detectedFormat())
        assertEquals(SourceState.READY, material.state())
        assertEquals(tableSize, material.data().remaining())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        assertTrue(reads.get() > 100)
        assertEquals(
            listOf(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                ArtifactConversionOperation.IMAGE_BTF_SLICE),
            material.conversionSteps().map { it.operation() })
        assertFullLargeBtfOracle(material.data(), tableSize, btfPrefix)
    }

    /**
     * Verifies that public raw conversion and extraction use java int representation boundary
     * without allocation.
     */
    @Test
    fun publicRawConversionAndExtractionUseJavaIntRepresentationBoundaryWithoutAllocation() {
        val tableSize = Int.MAX_VALUE.toLong() + 1L
        val prefix = largeValidBtfPrefix(tableSize)
        val converted: BtfConversionOutcome =
            TestSources.convertRaw(
                sparseSource(tableSize, listOf(0L to prefix)), BtfTarget.AARCH64_LE)
        val material = (converted as BtfConversionOutcome.Completed).material()
        assertEquals(SourceState.LIMIT_EXCEEDED, material.state())
        assertEquals("btf.limit_exceeded", material.reasonCode().value())
        assertNull(material.data())

        val query = FactQuery.typeSize("int", VerificationPolicy.RequireIndependentFamilies(1))
        val request = AnalysisRequest(listOf(query))
        val extraction: ExtractionOutcome<ProviderFactReport> =
            LegacyBtfTestAccess.provider()
                .extract(
                    request,
                    TestSources.rawInput(
                        sparseSource(tableSize, listOf(0L to prefix)), BtfTarget.AARCH64_LE))
        val report = (extraction as ExtractionOutcome.Completed<ProviderFactReport>).report()
        assertFalse(report.result(query).usable())
        assertTrue(report.result(query).candidates().isEmpty())
        assertEquals(SourceState.LIMIT_EXCEEDED, report.sources().single().state())
    }

    /** Measures an action and includes its label in performance-test diagnostics. */
    private fun <T> measure(label: String, action: () -> T): T {
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        val start = System.nanoTime()
        val value = action()
        val elapsedMillis = (System.nanoTime() - start) / 1_000_000.0
        val peakPoolBytes = pools.sumOf { it.peakUsage.used }
        println(
            "KSE_REAL_SAMPLE $label elapsed_ms=$elapsedMillis heap_pool_peak_sum_bytes=$peakPoolBytes")
        return value
    }

    /**
     * Creates a sparse artifact source from virtual size and byte segments while tracking opened
     * leases.
     */
    private fun sparseSource(
        size: Long,
        segments: List<Pair<Long, ByteArray>>,
        opens: AtomicInteger = AtomicInteger(),
        closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()
    ): ArtifactSource = ArtifactSource {
        opens.incrementAndGet()
        object : ArtifactSource.ReadLease {
            /** Returns the fixture source size in bytes. */
            override fun size() = size

            /** Returns the requested fixture byte range or reports the configured source fault. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads.incrementAndGet()
                require(
                    offset >= 0 && length > 0 && offset <= size && length.toLong() <= size - offset)
                val block = ByteArray(length)
                val end = offset + length
                for ((segmentOffset, segment) in segments) {
                    val overlapStart = maxOf(offset, segmentOffset)
                    val overlapEnd = minOf(end, segmentOffset + segment.size)
                    if (overlapStart < overlapEnd) {
                        segment.copyInto(
                            block,
                            (overlapStart - offset).toInt(),
                            (overlapStart - segmentOffset).toInt(),
                            (overlapEnd - segmentOffset).toInt())
                    }
                }
                return ModelSupport.copyBytes(ByteBuffer.wrap(block).asReadOnlyBuffer())
            }

            /** Closes the fixture source. */
            override fun close() {
                closes.incrementAndGet()
            }
        }
    }

    /** Builds a valid BTF prefix sized for the requested type-table length. */
    private fun largeValidBtfPrefix(tableSize: Int): ByteArray {
        val stringsLength = tableSize - 40
        return ByteBuffer.allocate(45)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                putShort(0, 0xeb9f.toShort()).put(2, 1).put(3, 0)
                putInt(4, 24).putInt(8, 0).putInt(12, 16).putInt(16, 16).putInt(20, stringsLength)
                putInt(24, 1).putInt(28, 1 shl 24).putInt(32, 4).putInt(36, 32)
                put(41, 'i'.code.toByte()).put(42, 'n'.code.toByte()).put(43, 't'.code.toByte())
            }
            .array()
    }

    /** Builds a valid BTF prefix using a 64-bit type-table size. */
    private fun largeValidBtfPrefix(tableSize: Long): ByteArray {
        val stringsLength = tableSize - 40L
        require(stringsLength in 1L..0xffff_ffffL)
        return ByteBuffer.allocate(45)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                putShort(0, 0xeb9f.toShort()).put(2, 1).put(3, 0)
                putInt(4, 24)
                    .putInt(8, 0)
                    .putInt(12, 16)
                    .putInt(16, 16)
                    .putInt(20, stringsLength.toInt())
                putInt(24, 1).putInt(28, 1 shl 24).putInt(32, 4).putInt(36, 32)
                put(41, 'i'.code.toByte()).put(42, 'n'.code.toByte()).put(43, 't'.code.toByte())
            }
            .array()
    }

    /** Checks parsed BTF data against the complete large-input oracle. */
    private fun assertFullLargeBtfOracle(data: ByteBuffer, tableSize: Int, prefix: ByteArray) {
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

    /** Converts bytes into BTF material with the requested source kind. */
    private fun convert(
        bytes: ByteArray,
        kind: SourceKind = SourceKind.RAW_BTF,
        target: BtfTarget = BtfTarget.AARCH64_LE,
        limits: ExtractionLimits = TestFixtures.limits(),
        opens: AtomicInteger = AtomicInteger(),
        closes: AtomicInteger = AtomicInteger(),
        reads: AtomicInteger = AtomicInteger()
    ): BtfMaterial =
        assertInstanceOf(
                BtfConversionOutcome.Completed::class.java,
                ExtractionCoordinator.convert(
                    TestSources.borrow(TestFixtures.source(bytes, opens, closes, reads)), kind, target, limits))
            .material()

    private val policy = VerificationPolicy.RequireIndependentFamilies(1)

    /** Creates a member-offset query for the named type and member path. */
    private fun member(typeName: String, vararg path: String) =
        FactQuery.memberOffset(typeName, path.toList(), policy)

    /** Creates a type-size query for the named type. */
    private fun size(typeName: String) = FactQuery.typeSize(typeName, policy)

    /** Creates a type-layout query for the named type. */
    private fun layout(typeName: String) = FactQuery.structLayout(typeName, policy)

    /** Runs the provider against the request and materials and returns its fact report. */
    private fun report(request: AnalysisRequest, materials: List<BtfMaterial>): ProviderFactReport {
        val outcome = LegacyBtfTestAccess.provider().extract(request, BtfInput.Materials(materials))
        return assertInstanceOf(ExtractionOutcome.Completed::class.java, outcome).report()
            as ProviderFactReport
    }

    /** Creates an artifact source over the selected range of a file. */
    private fun fileSource(
        path: Path,
        base: Long = 0L,
        length: Long = Files.size(path) - base
    ): ArtifactSource = ArtifactSource {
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

    /** Verifies that raw and sysfs are different source kinds but same detected format. */
    @Test
    fun rawAndSysfsAreDifferentSourceKindsButSameDetectedFormat() {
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
        assertEquals(bytes.size, raw.data()!!.remaining())
        assertEquals(1, opens.get())
        assertEquals(1, closes.get())
        val before = reads.get()
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(raw))
        assertEquals(before, reads.get())
        val fact = result.result(query)
        assertEquals(FactState.VALUE, fact.state())
        assertEquals(
            FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
            fact.candidates().single().value())
        assertEquals(VerificationLevel.SINGLE_SOURCE, fact.candidates().single().evidenceLevel())
        assertEquals(SourceKind.RAW_BTF, result.sources().single().sourceKind())
    }

    /** Verifies that boot and image routes expose completed slices. */
    @Test
    fun bootAndImageRoutesExposeCompletedSlices() {
        val image = TestFixtures.image(TestFixtures.btf())
        val boot = convert(TestFixtures.boot(image), SourceKind.ANDROID_BOOT)
        val rawImage = convert(image, SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.READY, boot.state())
        assertEquals(SourceState.READY, rawImage.state())
        assertEquals(
            listOf(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                ArtifactConversionOperation.IMAGE_BTF_SLICE),
            boot.conversionSteps().map { it.operation() })
        assertEquals(1, rawImage.conversionSteps().size)
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(boot, rawImage))
        assertEquals(2, result.sources().size)
        assertEquals(
            VerificationLevel.SINGLE_SOURCE,
            result.result(query).candidates().single().evidenceLevel())
    }

    /** Verifies that absent malformed wrong route and target mismatch are distinct. */
    @Test
    fun absentMalformedWrongRouteAndTargetMismatchAreDistinct() {
        val absent = convert(TestFixtures.image(null), SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.BTF_ABSENT, absent.state())
        val query = member("foo", "bar")
        val noTable = report(AnalysisRequest.of(query), listOf(absent))
        assertEquals(ProviderTerminalState.NOT_APPLICABLE, noTable.attempts().single().terminal())
        assertEquals(FactState.NO_CANDIDATE, noTable.result(query).state())
        assertEquals(
            SourceState.BTF_CORRUPT,
            convert(TestFixtures.btf().copyOf().also { it[4] = 1 }).state())
        assertEquals(
            SourceState.FORMAT_UNSUPPORTED, convert(TestFixtures.image(TestFixtures.btf())).state())
        val mismatch = convert(TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN))
        assertEquals(SourceState.TARGET_MISMATCH, mismatch.state())
        assertEquals(
            SourceState.READY,
            convert(
                    TestFixtures.enum64Btf(-7, true, ByteOrder.BIG_ENDIAN),
                    target = BtfTarget.AARCH64_BE)
                .state())
    }

    /** Verifies that corrupt BTF occurrence does not abort completed provider scan. */
    @Test
    fun corruptBtfOccurrenceDoesNotAbortCompletedProviderScan() {
        val query = member("foo", "bar")
        val request = AnalysisRequest.of(query)
        val ready = convert(TestFixtures.btf())
        val corrupt = convert(TestFixtures.btf().copyOf().also { it[4] = 1 })
        val result = report(request, listOf(ready, corrupt))
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal())
        assertEquals(
            listOf(SourceState.READY, SourceState.BTF_CORRUPT), result.sources().map { it.state() })
        assertEquals(FactState.VALUE, result.result(query).state())
    }

    /** Verifies that two distinct embedded tables are ambiguous. */
    @Test
    fun twoDistinctEmbeddedTablesAreAmbiguous() {
        val table = TestFixtures.btf()
        val image = ByteArray(128 + table.size * 2 + 8)
        "ARMd".toByteArray().copyInto(image, 56)
        table.copyInto(image, 128)
        table.copyInto(image, 128 + table.size + 8)
        val material = convert(image, SourceKind.ARM64_IMAGE)
        assertEquals(SourceState.BTF_AMBIGUOUS, material.state())
        assertNull(material.data())
    }

    /** Verifies that query failure does not hide other probe. */
    @Test
    fun queryFailureDoesNotHideOtherProbe() {
        val memberQuery = member("foo", "bar")
        val sizeQuery = size("foo")
        val request = AnalysisRequest(listOf(memberQuery, sizeQuery))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal())
        assertEquals(FactState.FAILED, result.result(memberQuery).state())
        assertEquals(
            FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE),
            result.result(sizeQuery).candidates().single().value())
    }

    /** Verifies that bitfield failure does not hide struct layout. */
    @Test
    fun bitfieldFailureDoesNotHideStructLayout() {
        val memberQuery = member("foo", "bar")
        val layoutQuery = layout("foo")
        val request = AnalysisRequest(listOf(memberQuery, layoutQuery))
        val result = report(request, listOf(convert(TestFixtures.btf(bitfield = true))))
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal())
        val value =
            result.result(layoutQuery).candidates().single().value() as FactValue.StructLayoutValue
        assertTrue(value.layout().members().single().type() is LayoutType.UnsupportedType)
    }

    /** Verifies that duplicate BTF type values conflict. */
    @Test
    fun duplicateBtfTypeValuesConflict() {
        val query = member("foo", "bar")
        val shifted =
            TestFixtures.btf().copyOf().also {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(60, 64)
            }
        val result =
            report(AnalysisRequest.of(query), listOf(convert(TestFixtures.btf()), convert(shifted)))
        assertEquals(
            ProviderTerminalState.COMPLETED,
            result.attempts().single().terminal(),
            "sources=${result.sources().map { it.state() to it.reason().value() }}")
        assertTrue(result.sources().all { it.state() == SourceState.READY })
        assertEquals(FactState.CONFLICT, result.result(query).state())
        assertEquals(2, result.result(query).candidates().size)
    }

    /** Verifies that duplicate named struct cannot supply initialized object layout. */
    @Test
    fun duplicateNamedStructCannotSupplyInitializedObjectLayout() {
        val query = layout("foo")
        val request = AnalysisRequest.of(query)
        val result = report(request, listOf(convert(TestFixtures.btf(duplicate = true))))
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal())
        assertEquals(SourceState.READY, result.sources().single().state())
        assertEquals(FactState.FAILED, result.result(query).state())
    }

    /** Verifies that reconstructed ready with malformed bytes becomes corrupt source. */
    @Test
    fun reconstructedReadyWithMalformedBytesBecomesCorruptSource() {
        val original = convert(TestFixtures.btf())
        val forged =
            BtfMaterial(
                original.sourceKind(),
                original.detectedFormat(),
                original.target(),
                SourceState.READY,
                original.reasonCode(),
                original.sourceByteCount(),
                original.conversionSteps(),
                TestSources.tableBytes(ByteBuffer.wrap(byteArrayOf(1))))
        val query = member("foo", "bar")
        val result = report(AnalysisRequest.of(query), listOf(forged))
        assertEquals(SourceState.BTF_CORRUPT, result.sources().single().state())
        assertEquals(ProviderTerminalState.COMPLETED, result.attempts().single().terminal())
    }

    /** Verifies that extraction needs at least one material and BTF probe. */
    @Test
    fun extractionNeedsAtLeastOneMaterialAndBtfProbe() {
        val material = convert(TestFixtures.btf())
        val query = member("foo", "bar")
        val request = AnalysisRequest.of(query)
        assertThrows(ModelConstructionException::class.java) { BtfInput.Materials(emptyList()) }
        val symbolQuery = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL)
        val symbolOnly = AnalysisRequest.of(symbolQuery)
        assertTrue(
            LegacyBtfTestAccess.provider().extract(symbolOnly, BtfInput.Materials(listOf(material)))
                is ExtractionOutcome.Rejected)
    }

    /** Verifies that real a301so boot four fields and raw slice. */
    @Test
    fun realA301soBootFourFieldsAndRawSlice() {
        val pathText = System.getenv("KSE_TEST_BOOT_IMAGE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        val digest =
            MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)).joinToString("") {
                "%02x".format(it)
            }
        assertEquals("5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027", digest)
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val waiterSize = size("rt_mutex_waiter")
        val waiterPi = member("rt_mutex_waiter", "pi_tree_entry")
        val request = AnalysisRequest(listOf(taskSize, taskMm, waiterSize, waiterPi))
        val boot =
            measure("a301so_boot_convert") {
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        ExtractionCoordinator.convert(
                            TestSources.borrow(fileSource(path)),
                            SourceKind.ANDROID_BOOT,
                            BtfTarget.AARCH64_LE,
                            StandardLimits.btf))
                    .material()
            }
        assertEquals(SourceState.READY, boot.state())
        val result = measure("a301so_btf_extract") { report(request, listOf(boot)) }
        val expected =
            listOf(taskSize to 4608L, taskMm to 1312L, waiterSize to 88L, waiterPi to 24L)
        for ((query, number) in expected) {
            val value = result.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(number), (value as FactValue.OffsetValue).value())
        }
        val steps = boot.conversionSteps()
        val btfOffset = steps[0].inputOffset().toBits() + steps[1].inputOffset().toBits()
        val btfLength = boot.data()!!.remaining().toLong()
        assertEquals(36_569_676L, btfOffset)
        assertEquals(5_788_519L, btfLength)
        val raw =
            measure("a301so_raw_convert") {
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        ExtractionCoordinator.convert(
                            TestSources.borrow(fileSource(path, btfOffset, btfLength)),
                            SourceKind.RAW_BTF,
                            BtfTarget.AARCH64_LE,
                            StandardLimits.btf))
                    .material()
            }
        val mixed = report(request, listOf(boot, raw))
        assertEquals(
            listOf(SourceKind.ANDROID_BOOT, SourceKind.RAW_BTF),
            mixed.sources().map { it.sourceKind() })
        for ((query, number) in expected) {
            val value = mixed.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(number), (value as FactValue.OffsetValue).value())
        }
    }

    /** Verifies that real gki raw BTF matches DWARF. */
    @Test
    fun realGkiRawBtfMatchesDwarf() {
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
        assertEquals(
            "7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b",
            digest.digest().joinToString("") { "%02x".format(it) })
        val raw =
            measure("gki_raw_convert") {
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        ExtractionCoordinator.convert(
                            TestSources.borrow(fileSource(path, 23_548_552L, 5_870_685L)),
                            SourceKind.RAW_BTF,
                            BtfTarget.AARCH64_LE,
                            StandardLimits.btf))
                    .material()
            }
        assertEquals(SourceState.READY, raw.state())
        val extractor = EngineBridge
        val elf =
            measure("gki_elf_convert") {
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        extractor.convertBtf(
                            TestSources.borrow(fileSource(path)), SourceKind.ELF_VMLINUX, BtfTarget.AARCH64_LE))
                    .material()
            }
        assertEquals(SourceState.READY, elf.state())
        assertEquals(SourceKind.ELF_VMLINUX, elf.sourceKind())
        assertEquals(DetectedFormat.ELF, elf.detectedFormat())
        assertEquals(5_870_685, elf.data()!!.remaining())
        val step = elf.conversionSteps().single()
        assertEquals(ArtifactConversionOperation.ELF_BTF_SECTION, step.operation())
        assertEquals(UInt64.fromBits(23_548_552L), step.inputOffset())
        assertEquals(UInt64.fromBits(5_870_685L), step.inputLength())
        assertEquals(UInt64.fromBits(5_870_685L), step.outputByteCount())
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val taskCred = member("task_struct", "cred")
        val request = AnalysisRequest(listOf(taskSize, taskMm, taskCred))
        val result = measure("gki_btf_extract") { report(request, listOf(raw)) }
        val elfResult =
            measure("gki_elf_btf_extract") {
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        LegacyBtfTestAccess.provider()
                            .extract(request, BtfInput.Materials(listOf(elf))))
                    .report() as ProviderFactReport
            }
        assertEquals(SourceKind.ELF_VMLINUX, elfResult.sources().single().sourceKind())
        for ((query, expected) in
            listOf(taskSize to 4_800L, taskMm to 1_440L, taskCred to 2_080L)) {
            val value = result.result(query).candidates().single().value()
            assertEquals(UInt64.fromBits(expected), (value as FactValue.OffsetValue).value())
            val elfValue = elfResult.result(query).candidates().single().value()
            assertEquals(value, elfValue)
        }
    }

    /** Verifies that real avd live sysfs BTF uses declared source route. */
    @Test
    fun realAvdLiveSysfsBtfUsesDeclaredSourceRoute() {
        val pathText = System.getenv("KSE_TEST_LIVE_BTF_FILE")
        assumeTrue(pathText != null && Files.isRegularFile(Path.of(pathText)))
        val path = Path.of(pathText!!)
        assertEquals(5_731_074L, Files.size(path))
        val digest =
            MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)).joinToString("") {
                "%02x".format(it)
            }
        assertEquals("757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022", digest)

        val extractor = EngineBridge
        val material =
            measure("pixel5_live_sysfs_convert") {
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        extractor.convertBtf(
                            TestSources.borrow(fileSource(path)), SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE))
                    .material()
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
            val image =
                assertInstanceOf(
                        BtfConversionOutcome.Completed::class.java,
                        extractor.convertBtf(
                            TestSources.borrow(fileSource(rawImagePath)), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE))
                    .material()
            assertEquals(SourceState.READY, image.state())
            assertEquals(SourceKind.ARM64_IMAGE, image.sourceKind())
            assertEquals(DetectedFormat.ARM64_IMAGE, image.detectedFormat())
            assertEquals(
                UInt64.fromBits(35_968_196L), image.conversionSteps().single().inputOffset())
            assertEquals(material.data()!!.asReadOnlyBuffer(), image.data()!!.asReadOnlyBuffer())
        }
        val taskSize = size("task_struct")
        val taskMm = member("task_struct", "mm")
        val taskCred = member("task_struct", "cred")
        val request = AnalysisRequest(listOf(taskSize, taskMm, taskCred))
        val report =
            measure("pixel5_live_sysfs_extract") {
                assertInstanceOf(
                        ExtractionOutcome.Completed::class.java,
                        LegacyBtfTestAccess.provider()
                            .extract(request, BtfInput.Materials(listOf(material))))
                    .report() as ProviderFactReport
            }
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX, report.sources().single().sourceKind())
        for (query in listOf(taskSize, taskMm, taskCred)) {
            val result = report.result(query)
            assertEquals(FactState.VALUE, result.state(), "${query.factKind()}: $result")
            assertTrue(
                ((result.candidates().single().value() as FactValue.OffsetValue).value().toBits()) >
                    0L)
        }
    }

    /** Verifies that real avd gzip and reencoded legacy LZ4 match raw image and live BTF. */
    @Test
    fun realAvdGzipAndReencodedLegacyLz4MatchRawImageAndLiveBtf() {
        val gzipText = System.getenv("KSE_TEST_GZIP_IMAGE")
        val lz4Text = System.getenv("KSE_TEST_LZ4_LEGACY_IMAGE")
        val rawText = System.getenv("KSE_TEST_RAW_ARM64_IMAGE")
        val liveText = System.getenv("KSE_TEST_LIVE_BTF_FILE")
        assumeTrue(
            listOf(gzipText, lz4Text, rawText, liveText).all {
                it != null && Files.isRegularFile(Path.of(it))
            })
        val gzipPath = Path.of(gzipText!!)
        val lz4Path = Path.of(lz4Text!!)
        val rawPath = Path.of(rawText!!)
        val livePath = Path.of(liveText!!)
        /** Computes a file digest for fixture identity checks. */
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
        assertEquals(
            "251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374", digest(gzipPath))
        assertEquals(
            "feadc1b26179863a8bffb48b4966051e0f50e951b3984c6a0bb4cc1ef3165db3", digest(lz4Path))
        assertEquals(
            "a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035", digest(rawPath))
        assertEquals(
            "757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022", digest(livePath))
        val extractor = EngineBridge
        /** Converts a fixture path into BTF material. */
        fun convertPath(path: Path): BtfMaterial =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    extractor.convertBtf(
                        TestSources.borrow(fileSource(path)), SourceKind.ARM64_IMAGE, BtfTarget.AARCH64_LE))
                .material()

        val gzip = measure("pixel5_gzip_convert") { convertPath(gzipPath) }
        val lz4 = measure("pixel5_legacy_lz4_convert") { convertPath(lz4Path) }
        val raw = convertPath(rawPath)
        val live =
            assertInstanceOf(
                    BtfConversionOutcome.Completed::class.java,
                    extractor.convertBtf(
                        TestSources.borrow(fileSource(livePath)), SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE))
                .material()
        assertEquals(SourceState.READY, gzip.state())
        assertEquals(SourceState.READY, lz4.state())
        assertEquals(DetectedFormat.GZIP, gzip.detectedFormat())
        assertEquals(DetectedFormat.LZ4_LEGACY, lz4.detectedFormat())
        assertEquals(SourceKind.ARM64_IMAGE, gzip.sourceKind())
        assertEquals(SourceKind.ARM64_IMAGE, lz4.sourceKind())
        for ((material, operation, inputSize) in
            listOf(
                Triple(gzip, ArtifactConversionOperation.GZIP_DECOMPRESS, Files.size(gzipPath)),
                Triple(
                    lz4, ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS, Files.size(lz4Path)))) {
            val steps = material.conversionSteps()
            assertEquals(
                listOf(operation, ArtifactConversionOperation.IMAGE_BTF_SLICE),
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
            for (query in listOf(taskSize, taskMm)) assertEquals(
                rawFacts.result(query), facts.result(query))
        }
    }
}
