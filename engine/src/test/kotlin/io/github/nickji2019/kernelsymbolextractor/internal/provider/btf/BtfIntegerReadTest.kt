package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BtfIntegerReadTest {
    @Test
    fun memoryReadsMatchIndependentBufferForBothOrdersAndStorageKinds() {
        for (endian in Endianness.values()) {
            val order = order(endian)
            val bytes = ByteArray(71) { (it * 31 + 7).toByte() }
            val expected = ByteBuffer.wrap(bytes).order(order)
            for ((i, value) in listOf(0, 1, Int.MAX_VALUE, Int.MIN_VALUE, -1).withIndex())
                expected.putInt(i * 4, value)
            for (direct in listOf(false, true)) for (readOnly in listOf(false, true)) {
                val backing = if (direct) ByteBuffer.allocateDirect(bytes.size + 8) else ByteBuffer.allocate(bytes.size + 8)
                backing.position(5).put(bytes).flip().position(5)
                val slice = backing.slice()
                val input = if (readOnly) slice.asReadOnlyBuffer() else slice
                input.order(if (order == ByteOrder.LITTLE_ENDIAN) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
                input.mark()
                val originalOrder = input.order()
                val metrics = BtfScanMetrics()
                val reader = BtfByteReader.Memory(input, endian, metrics)
                for (at in 0..bytes.size - 4)
                    assertEquals(expected.getInt(at).toLong() and 0xffff_ffffL, reader.u32(at.toLong()))
                assertEquals(4L * (bytes.size - 3), metrics.byteWork)
                val work = metrics.byteWork
                for (at in listOf(-1L, Long.MIN_VALUE, Long.MAX_VALUE, bytes.size - 3L))
                    assertEquals("btf.malformed", assertThrows(BtfProblem::class.java) { reader.u32(at) }.code)
                assertEquals(work, metrics.byteWork)
                assertEquals(0, input.position())
                assertEquals(bytes.size, input.limit())
                assertEquals(originalOrder, input.order())
                input.reset()
                assertEquals(0, input.position())
            }
        }
    }

    @Test
    fun mixedIntegerReadsKeepTheSameWindowLoadsAndWorkAsByteReads() {
        val bytes = ByteArray(16_384 * 20 + 3) { (it * 37 + it / 16384).toByte() }
        for (endian in Endianness.values()) {
            val actualLoads = ArrayList<Long>()
            val scalarLoads = ArrayList<Long>()
            fun source(loads: MutableList<Long>) = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    loads += offset
                    return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
                }
            }
            val actualMetrics = BtfScanMetrics()
            val scalarMetrics = BtfScanMetrics()
            val actual = BtfByteReader.Source(source(actualLoads), endian, actualMetrics)
            val scalar = BtfByteReader.Source(source(scalarLoads), endian, scalarMetrics)
            val expected = ByteBuffer.wrap(bytes).order(order(endian))
            for (page in 0L..15L) {
                assertEquals(scalar.byte(page * 16384), actual.byte(page * 16384))
                // First read is hot; this also exercises the complete four-byte page tail.
                for (relative in listOf(4L, 16_380L)) {
                    val at = page * 16384 + relative
                    assertEquals(scalarU32(scalar, at, endian), actual.u32(at))
                }
            }
            val offsets = listOf(7L, 16383L, 16382L, 16L * 16384, 123L, 16384L,
                19L * 16384, bytes.size - 4L, 0L, 15L * 16384 + 16380)
            for (at in offsets) {
                assertEquals(expected.getInt(at.toInt()).toLong() and 0xffff_ffffL, actual.u32(at))
                assertEquals(expected.getInt(at.toInt()).toLong() and 0xffff_ffffL, scalarU32(scalar, at, endian))
                assertEquals(scalarLoads, actualLoads)
                assertEquals(scalarMetrics.byteWork, actualMetrics.byteWork)
                assertEquals(scalarMetrics.maxCachedBytes, actualMetrics.maxCachedBytes)
            }
        }
    }

    @Test
    fun failedCrossWindowReadPreservesPartialWorkAndRetry() {
        for (endian in Endianness.values()) {
            var fail = true
            val loads = ArrayList<Long>()
            val source = object : BoundedReader {
                override val size = 32768L
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    loads += offset
                    if (offset == 16384L && fail) throw IOException("second window")
                    return ByteBuffer.wrap(ByteArray(length) { (offset + it).toByte() })
                }
            }
            val metrics = BtfScanMetrics()
            val reader = BtfByteReader.Source(source, endian, metrics)
            reader.byte(0)
            val before = metrics.byteWork
            assertThrows(IOException::class.java) { reader.u32(16382) }
            assertEquals(3L, metrics.byteWork - before)
            assertEquals(listOf(0L, 16384L), loads)
            assertEquals(0.toByte(), reader.byte(0))
            assertEquals(2, loads.size)
            fail = false
            val expected = ByteBuffer.wrap(byteArrayOf(0xfe.toByte(), 0xff.toByte(), 0, 1)).order(order(endian))
            assertEquals(expected.int.toLong() and 0xffff_ffffL, reader.u32(16382))
            assertEquals(listOf(0L, 16384L, 16384L), loads)
        }
    }

    private fun scalarU32(reader: BtfByteReader, at: Long, endian: Endianness): Long {
        var result = 0L
        for (i in 0..3) {
            val shift = if (endian == Endianness.LITTLE) i * 8 else (3 - i) * 8
            result = result or ((reader.byte(at + i).toLong() and 255L) shl shift)
        }
        return result
    }

    private fun order(endian: Endianness): ByteOrder =
        if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
}
