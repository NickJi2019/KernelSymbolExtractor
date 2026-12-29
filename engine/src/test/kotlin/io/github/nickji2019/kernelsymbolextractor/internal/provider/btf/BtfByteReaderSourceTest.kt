package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.IdentityHashMap
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BtfByteReaderSourceTest {
    @Test
    fun repeatedEvictionsReuseStorageAcrossFullAndShortTailPages() {
        val bytes = ByteArray(16_384 * 32 + 7) { (it * 31 + it / 131).toByte() }
        for (endian in Endianness.values()) {
            val arrays = Collections.newSetFromMap(IdentityHashMap<ByteArray, Boolean>())
            var reads = 0
            val source = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer = error("must fill caller storage")
                override fun readInto(offset: Long, destination: ByteBuffer) {
                    reads++
                    arrays += destination.array()
                    destination.put(bytes, offset.toInt(), destination.remaining())
                }
            }
            val order = if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val oracle = ByteBuffer.wrap(bytes).order(order)
            val reader = BtfByteReader.Source(source, endian)
            repeat(4) {
                for (page in 0..32) {
                    val at = page * 16_384
                    assertEquals(oracle.getInt(at).toLong() and 0xffff_ffffL, reader.u32(at.toLong()))
                    assertEquals(bytes[minOf(at + 6, bytes.lastIndex)], reader.byte(minOf(at + 6, bytes.lastIndex).toLong()))
                }
            }
            assertEquals(132, reads)
            assertEquals(17, arrays.size)
            assertEquals(17 * 16_384, arrays.sumOf { it.size })
        }
    }

    @Test
    fun partialAndShortRefillsPreserveEveryOldWindowAndReuseTheSameStagingStorage() {
        for (short in listOf(false, true)) {
            var fail = true
            var reads = 0
            val arrays = Collections.newSetFromMap(IdentityHashMap<ByteArray, Boolean>())
            val source = object : BoundedReader {
                override val size = 20L * 16_384
                override fun readFully(offset: Long, length: Int): ByteBuffer = error("must fill caller storage")
                override fun readInto(offset: Long, destination: ByteBuffer) {
                    reads++
                    arrays += destination.array()
                    val page = (offset / 16_384).toInt()
                    if (page == 16 && fail) {
                        repeat(7) { destination.put(99) }
                        if (short) return
                        throw IOException("partial fill")
                    }
                    while (destination.hasRemaining()) destination.put(page.toByte())
                }
            }
            val reader = BtfByteReader.Source(source, Endianness.LITTLE)
            for (page in 0..15) assertEquals(page.toByte(), reader.byte(page * 16_384L))
            if (short) assertEquals("input.source_contract",
                assertThrows(InputFailed::class.java) { reader.byte(16 * 16_384L) }.detail.value())
            else assertThrows(IOException::class.java) { reader.byte(16 * 16_384L) }
            for (page in 0..15) assertEquals(page.toByte(), reader.byte(page * 16_384L + 3))
            assertEquals(17, reads)
            fail = false
            assertEquals(16.toByte(), reader.byte(16 * 16_384L))
            assertEquals(18, reads)
            assertEquals(17, arrays.size)
            assertEquals(0.toByte(), reader.byte(0))
            assertEquals(17, arrays.size)
        }
    }

    @Test
    fun completeValuesAcrossWindowsEvictionAndTailMatchIndependentBuffer() {
        val bytes = ByteArray(65_536 * 5 + 7) { (it * 31 + it / 131).toByte() }
        for (endian in Endianness.values()) {
            val source = object : BoundedReader {
                override val size = bytes.size.toLong()
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    assertTrue(length in 1..16_384)
                    return ByteBuffer.wrap(bytes, offset.toInt(), length).slice().asReadOnlyBuffer()
                }
            }
            val metrics = BtfScanMetrics()
            val reader = BtfByteReader.Source(source, endian, metrics)
            val expected = ByteBuffer.wrap(bytes).order(if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            for (at in listOf(0, 16_383, 32_767, 65_534, 131_071, 262_143, 17, bytes.size - 4, 65_535))
                assertEquals(expected.getInt(at).toLong() and 0xffffffffL, reader.u32(at.toLong()))
            assertEquals(bytes.last(), reader.byte(source.size - 1))
            assertTrue(metrics.maxCachedBytes <= 262_144)
            assertThrows(BtfProblem::class.java) { reader.byte(-1) }
            assertThrows(BtfProblem::class.java) { reader.byte(source.size) }
            assertThrows(BtfProblem::class.java) { reader.u32(source.size - 3) }
        }
    }

    @Test
    fun failedWindowLoadPreservesExistingWindowsAndCanRetryAtLongOffsets() {
        val base = 1L shl 32
        var fail = true
        val reads = ArrayList<Long>()
        val source = object : BoundedReader {
            override val size = base + 65_536 * 4L + 3
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += offset
                if (offset == base + 131_072 && fail) throw IOException("injected")
                return ByteBuffer.wrap(ByteArray(length) { ((offset + it) / 65_536).toByte() })
            }
        }
        val reader = BtfByteReader.Source(source, Endianness.LITTLE)
        assertEquals(0.toByte(), reader.byte(base))
        assertEquals(1.toByte(), reader.byte(base + 65_536))
        assertThrows(IOException::class.java) { reader.byte(base + 131_072) }
        assertEquals(0.toByte(), reader.byte(base + 12))
        assertEquals(1.toByte(), reader.byte(base + 65_537))
        assertEquals(3, reads.size)
        fail = false
        assertEquals(2.toByte(), reader.byte(base + 131_072))
        assertEquals(0.toByte(), reader.byte(base))
        assertEquals(4.toByte(), reader.byte(source.size - 1))
    }

    @Test
    fun fullCacheKeepsInterleavedPagesAndFailedEvictionDoesNotDiscardThem() {
        val reads = ArrayList<Long>()
        var fail = true
        val source = object : BoundedReader {
            override val size = 16_384L * 20
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val page = offset / 16_384
                reads += page
                if (page == 16L && fail) throw IOException("injected")
                return ByteBuffer.wrap(ByteArray(length) { page.toByte() }).asReadOnlyBuffer()
            }
        }
        val metrics = BtfScanMetrics()
        val reader = BtfByteReader.Source(source, Endianness.LITTLE, metrics)
        for (page in 0L..15L) assertEquals(page.toByte(), reader.byte(page * 16_384))
        assertEquals(262_144, metrics.maxCachedBytes)
        assertThrows(IOException::class.java) { reader.byte(16L * 16_384) }
        for (page in 0L..15L) assertEquals(page.toByte(), reader.byte(page * 16_384 + 7))
        repeat(100) { assertEquals(0.toByte(), reader.byte(it.toLong())) }
        assertEquals((0L..16L).toList(), reads)
        fail = false
        assertEquals(16.toByte(), reader.byte(16L * 16_384))
        assertEquals(0.toByte(), reader.byte(123))
        assertEquals(1.toByte(), reader.byte(16_384))
        assertEquals((0L..16L).toList() + listOf(16L, 1L), reads)
        assertEquals(262_144, metrics.maxCachedBytes)
    }
}
