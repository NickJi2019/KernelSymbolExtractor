package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class EmbeddedScalarReadTest {
    @Test
    fun unsignedValuesKeepAllBitsAcrossPagesAndAtLongOffsets() {
        val values = listOf(0L, 127L, 128L, 0x7fffffffL, 0x80000000L, 0xffffffffL)
        // Last same-page start, each cross-page start, and offsets beyond the 32-bit range.
        val offsets = listOf(
            0L, 65_532L, 65_533L, 65_534L, 65_535L,
            (1L shl 32) + 65_532L, (1L shl 32) + 65_534L
        )
        for (endian in Endianness.values()) {
            val byteOrder = if (endian == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            for (value in values) {
                for (at in offsets) {
                    val bytes = ByteBuffer.allocate(4)
                        .order(byteOrder)
                        .putInt(value.toInt())
                        .array()
                    val source = object : BoundedReader {
                        override val size = at + 4
                        override fun readFully(offset: Long, length: Int): ByteBuffer {
                            val page = ByteArray(length) { i ->
                                if (offset + i in at until at + 4) bytes[(offset + i - at).toInt()] else 0
                            }
                            return ByteBuffer.wrap(page)
                        }
                    }
                    val image = IndexedImageBytes(source, source.size)
                    assertEquals(value, EmbeddedKallsymsParser.u32(image, source.size, at, endian))
                }
            }
        }
    }

    @Test
    fun crossPageFailurePreservesTheFirstPageAndRetriesTheSecond() {
        val reads = ArrayList<Long>()
        var fail = true
        val source = object : BoundedReader {
            override val size = 65_538L
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += offset
                if (offset == 65_536L && fail) throw IOException("second page")
                return ByteBuffer.wrap(ByteArray(length) { (offset + it).toByte() })
            }
        }
        val image = IndexedImageBytes(source, source.size)
        assertThrows(IOException::class.java) { image.unsignedInt(65_534L, littleEndian = true) }
        assertTrue(image.isOnCurrentPage(65_534))
        assertFalse(image.isOnCurrentPage(65_536))
        assertEquals(0xfe.toByte(), image[65_534])
        fail = false
        assertEquals(0x0100fffeL, image.unsignedInt(65_534L, littleEndian = true))
        assertEquals(listOf(0L, 65_536L, 65_536L), reads)
    }

    @Test
    fun outOfRangeDoesNotReadAndAccessFailuresRemainFailures() {
        val failure = IOException("injected")
        val source = object : BoundedReader {
            override val size = 4L
            override fun readFully(offset: Long, length: Int): ByteBuffer = throw failure
        }
        val indexed = IndexedImageBytes(source, source.size)
        for (endian in Endianness.values()) {
            for (size in 0L..3L) {
                assertEquals(-1L, EmbeddedKallsymsParser.u32(indexed, size, 0, endian))
            }
            for (at in listOf(-1L, 1L, Long.MAX_VALUE)) {
                assertEquals(-1L, EmbeddedKallsymsParser.u32(indexed, 4, at, endian))
            }
            val thrown = assertThrows(IOException::class.java) {
                EmbeddedKallsymsParser.u32(indexed, 4, 0, endian)
            }
            assertSame(failure, thrown)
        }
    }
}
