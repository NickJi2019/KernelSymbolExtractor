package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal class BtfNamedLookupTest {
    @Test
    fun missingNameStillChecksEveryRecordHeader() {
        for (endian in Endianness.values()) {
            val metrics = BtfScanMetrics()
            val table = duplicateStructTable(endian, metrics)
            val visitsBeforeLookup = metrics.structuralVisits

            assertTrue(table.enumValues("missing", "value", 8, OperationCheckpoint()).isEmpty())
            assertEquals(2051L, metrics.structuralVisits - visitsBeforeLookup)
        }
    }

    @Test
    fun duplicateCandidatesKeepSourceOrder() {
        for (endian in Endianness.values()) {
            val table = duplicateStructTable(endian)

            val offsets = table.memberOffsets("root", listOf("a"), 8, OperationCheckpoint())
            val sizes = table.typeSizes("root", 8, OperationCheckpoint())
            assertEquals(listOf(0L, 4L), offsets.map { it.value })
            assertEquals(listOf(4L, 8L), sizes.map { it.value })
        }
    }

    @Test
    fun candidateLimitRejectsAdditionalMatches() {
        for (endian in Endianness.values()) {
            val table = duplicateStructTable(endian)

            assertThrows(BtfProblem::class.java) {
                table.memberOffsets("root", listOf("a"), 1, OperationCheckpoint())
            }
        }
    }

    @Test
    fun missingNameLookupHonorsCancellation() {
        for (endian in Endianness.values()) {
            val table = duplicateStructTable(endian)

            Thread.currentThread().interrupt()
            try {
                assertThrows(OperationStop::class.java) {
                    table.enumValues("missing", "value", 8, OperationCheckpoint())
                }
            } finally {
                Thread.interrupted()
            }
        }
    }

    private fun duplicateStructTable(
        endian: Endianness,
        metrics: BtfScanMetrics = BtfScanMetrics()
    ): BtfIndex {
        // String offsets: int = 1, root = 5, a = 10.
        val strings = "\u0000int\u0000root\u0000a\u0000".toByteArray()
        // 2049 INT records cross two checkpoint intervals, then two same-name STRUCTs.
        // STRUCT members reference type 1 and place a at bit offsets 0 and 32.
        val records = List(2049) { intArrayOf(1, 1 shl 24, 4, 32) } + listOf(
            intArrayOf(5, (4 shl 24) or 1, 4, 10, 1, 0),
            intArrayOf(5, (4 shl 24) or 1, 8, 10, 1, 32)
        )
        val typeLength = records.sumOf { it.size * 4 }
        val byteOrder = if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val bytes = ByteBuffer.allocate(24 + typeLength + strings.size).order(byteOrder)
        bytes.putShort(0xeb9f.toShort()).put(1).put(0)
        bytes.putInt(24) // Header length; section offsets are relative to its end.
        bytes.putInt(0).putInt(typeLength)
        bytes.putInt(typeLength).putInt(strings.size)
        records.forEach { record -> record.forEach(bytes::putInt) }
        bytes.put(strings).flip()
        return BtfIndex.parse(
            BtfByteReader.Memory(bytes, endian, metrics),
            endian,
            StandardLimits.btf,
            OperationCheckpoint(),
            streaming = true,
            metrics = metrics,
            allowPartialPrefix = false
        )
    }
}
