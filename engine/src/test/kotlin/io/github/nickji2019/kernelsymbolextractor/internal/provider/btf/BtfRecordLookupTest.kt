package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BtfRecordLookupTest {
    @Test
    fun randomTargetsKeepCoordinatesAtBothSidesOfCheckpointBoundaries() {
        for (endian in Endianness.values()) {
            val metrics = BtfScanMetrics()
            val index = parse(BtfByteReader.Memory(table(257, endian), endian, metrics), endian, metrics)
            for (id in listOf(128, 129, 256, 257, 1, 127, 255, 128)) {
                val before = metrics.byteWork
                val record = lookup(index, id)
                val preceding = id - 1
                val expectedOffset = 24L + ((preceding + 1) / 2) * 16L + (preceding / 2) * 12L
                assertEquals(id, field(record, "id"))
                assertEquals(expectedOffset, field(record, "offset"))
                assertEquals(if (id % 2 == 1) 16 else 12, field(record, "length"))
                assertEquals(12L * ((id - 1) % 128 + 1), metrics.byteWork - before)
            }
            for (id in listOf(0, 258)) {
                val before = metrics.byteWork
                assertEquals("btf.malformed", assertThrows(BtfProblem::class.java) { lookup(index, id) }.code)
                assertEquals(before, metrics.byteWork)
            }
        }
    }

    @Test
    fun uncachedPrecedingHeaderStillPropagatesSourceFailure() {
        for (endian in Endianness.values()) {
            val bytes = table(20_000, endian)
            var fail = false
            var failures = 0
            val source = object : BoundedReader {
                override val size = bytes.remaining().toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (fail) {
                        failures++
                        throw IOException("injected preceding-header read")
                    }
                    return bytes.duplicate().position(offset.toInt()).limit(offset.toInt() + length).slice()
                }
            }
            val metrics = BtfScanMetrics()
            val index = parse(BtfByteReader.Source(source, endian, metrics), endian, metrics)
            fail = true
            assertThrows(IOException::class.java) { lookup(index, 128) }
            assertEquals(1, failures)
            fail = false
            assertEquals(128, field(lookup(index, 128), "id"))
        }
    }

    @Test
    fun lengthOnlyHeaderPreservesAllFieldReadsAndMalformedPrecedence() {
        val method = BtfIndex.Companion::class.java.getDeclaredMethod("recordLengthAt",
            java.lang.Long.TYPE, java.lang.Long.TYPE, BtfByteReader::class.java).apply { isAccessible = true }
        fun length(buffer: ByteBuffer, end: Long, endian: Endianness, metrics: BtfScanMetrics): Long =
            try { method.invoke(BtfIndex.Companion, 0L, end, BtfByteReader.Memory(buffer, endian, metrics)) as Long }
            catch (failure: InvocationTargetException) { throw failure.targetException }
        for (endian in listOf(Endianness.LITTLE, Endianness.BIG)) {
            val order = if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            for (kind in 1..19) for (vlen in listOf(0, 1, 65535)) {
                val extra = when (kind) {
                    1, 14, 17 -> 4
                    3 -> 12
                    4, 5, 15, 19 -> vlen * 12
                    6, 13 -> vlen * 8
                    else -> 0
                }
                val bytes = ByteBuffer.allocate(12 + extra).order(order)
                bytes.putInt(-1).putInt((kind shl 24) or vlen).putInt(-1).rewind()
                val metrics = BtfScanMetrics()
                assertEquals(12L + extra, length(bytes, bytes.remaining().toLong(), endian, metrics))
                assertEquals(12L, metrics.byteWork)
                assertEquals(1L, metrics.structuralVisits)
                if (extra > 0) {
                    val error = assertThrows(BtfProblem::class.java) {
                        length(bytes, 11L + extra, endian, BtfScanMetrics())
                    }
                    assertEquals("btf.malformed", error.code)
                }
            }
            for (size in 0..11) {
                val metrics = BtfScanMetrics()
                val error = assertThrows(BtfProblem::class.java) {
                    length(ByteBuffer.allocate(size), size.toLong(), endian, metrics)
                }
                assertEquals("btf.malformed", error.code)
                assertEquals(0L, metrics.byteWork)
            }
            // Unsupported kind is decided only after the third u32 read succeeds.
            for (size in listOf(8, 12)) {
                val bytes = ByteBuffer.allocate(size).order(order).putInt(0).putInt(31 shl 24)
                bytes.rewind()
                val metrics = BtfScanMetrics()
                val error = assertThrows(BtfProblem::class.java) { length(bytes, 12L, endian, metrics) }
                assertEquals(if (size == 8) "btf.malformed" else "btf.kind_unsupported", error.code)
                assertEquals(size.toLong(), metrics.byteWork)
            }
        }
    }

    private fun lookup(index: BtfIndex, id: Int): Any {
        val method = BtfIndex::class.java.getDeclaredMethod("record", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
        return try { method.invoke(index, id) }
        catch (failure: InvocationTargetException) { throw failure.targetException }
    }

    private fun field(record: Any, name: String): Any =
        record.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(record)

    private fun parse(reader: BtfByteReader, endian: Endianness, metrics: BtfScanMetrics): BtfIndex =
        BtfIndex.parse(reader, endian, StandardLimits.btf, OperationCheckpoint(), streaming = true, metrics = metrics)

    private fun table(count: Int, endian: Endianness): ByteBuffer {
        val typeBytes = ((count + 1) / 2) * 16 + (count / 2) * 12
        return ByteBuffer.allocate(24 + typeBytes + 1)
            .order(if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            .apply {
                putShort(0xeb9f.toShort()).put(1).put(0).putInt(24)
                putInt(0).putInt(typeBytes).putInt(typeBytes).putInt(1)
                for (id in 1..count) {
                    putInt(0)
                    if (id % 2 == 1) putInt(1 shl 24).putInt(4).putInt(32)
                    else putInt(2 shl 24).putInt(0)
                }
                put(0).flip()
            }
    }
}
