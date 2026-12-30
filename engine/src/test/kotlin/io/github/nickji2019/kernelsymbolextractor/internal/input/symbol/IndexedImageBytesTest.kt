package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.io.IOException
import java.nio.ByteBuffer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class IndexedImageBytesTest {
    @Test
    fun probeLeavesCrossPageIndexAndPreservesSparseAndDenseBoundaryTails() {
        val page = ByteArray(65536) { 1 }
        page.fill(0, 0, 4092)
        page[8191] = 0
        page[8192] = 0
        page[8193] = 0
        page[65535] = 0
        val reader = object : BoundedReader {
            override val size = 131072L
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                assertEquals(0L, offset)
                return ByteBuffer.wrap(page)
            }
        }
        val bytes = IndexedImageBytes(reader, reader.size)
        val checkpoint = OperationCheckpoint()
        assertEquals(8192L, bytes.nextProbeEnd(0, false, checkpoint))
        assertEquals(4092L - 257, bytes.boundaryTail(0, 8184, 257))
        assertEquals(8192L, bytes.boundaryTail(8192, 65528, 257))
        assertEquals(65536L, bytes.nextProbeEnd(8192, false, checkpoint))
        assertEquals(4096L, bytes.nextProbeEnd(0, true, checkpoint))
    }

    @Test
    fun zeroSearchStopsBeforeNextPageAndRetriesFailedTailFill() {
        val base = 1L shl 32
        val tail = base + 65_536
        val reads = ArrayList<Long>()
        val source = object : BoundedReader {
            override val size = tail + 3
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += offset
                if (offset == tail && reads.size == 2) throw IOException("tail")
                return ByteBuffer.wrap(ByteArray(length) { 1 }.also {
                    if (offset == base) it[0] = 0 else it[1] = 0
                })
            }
        }
        val bytes = IndexedImageBytes(source, source.size)
        assertEquals(base, bytes.findZeroInPage(base))
        assertEquals(tail, bytes.findZeroInPage(base + 1))
        assertFalse(bytes.isOnCurrentPage(tail))
        assertEquals(listOf(base), reads)
        assertThrows(IOException::class.java) { bytes.findZeroInPage(tail) }
        assertTrue(bytes.isOnCurrentPage(base))
        assertEquals(tail + 1, bytes.findZeroInPage(tail))
        assertEquals(source.size, bytes.findZeroInPage(tail + 2))
        assertFalse(bytes.isOnCurrentPage(source.size))
        assertEquals(listOf(base, tail, tail), reads)
    }

    @Test
    fun evictedArraysAreReusedWithoutPublishingPartialOrOversizedTailPages() {
        val arrays = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ByteArray, Boolean>())
        val reads = ArrayList<Pair<Long, Int>>()
        var fail = false
        val source = object : BoundedReader {
            override val size = 65_536L * 20 + 13
            override fun readFully(offset: Long, length: Int): ByteBuffer = throw AssertionError()
            override fun readInto(offset: Long, destination: ByteBuffer) {
                arrays += destination.array()
                reads += offset to destination.remaining()
                if (fail) {
                    destination.put(99.toByte())
                    throw IOException("partial spare fill")
                }
                while (destination.hasRemaining()) {
                    destination.put((offset / 65_536 + destination.position()).toByte())
                }
            }
        }
        val image = IndexedImageBytes(source, source.size)
        for (page in 0L..11) assertEquals(page.toByte(), image[page * 65_536])
        assertEquals(9, arrays.size)
        fail = true
        assertThrows(IOException::class.java) { image[12L * 65_536] }
        for (page in 4L..11) assertEquals(page.toByte(), image[page * 65_536])
        assertEquals(13, reads.size)
        fail = false
        for (page in 12L..20) assertEquals(page.toByte(), image[page * 65_536])
        assertEquals(9, arrays.size)
        assertEquals(20L * 65_536 to 13, reads.last())
        assertEquals(32.toByte(), image[source.size - 1])
        assertThrows(IllegalArgumentException::class.java) { image[source.size] }
        assertArrayEquals(byteArrayOf(20, 21, 22), image.copyOfRange(20L * 65_536, 20L * 65_536 + 3))
    }

    @Test
    fun interleavedHighPagesMatchIndependentAccessOrderAndFailureOracle() {
        val actualReads = ArrayList<Long>()
        var failingPage = -1L
        val source = object : BoundedReader {
            override val size = 65_536L * 100_000
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                val page = offset / 65_536
                actualReads += page
                if (page == failingPage) throw IOException("injected full-cache miss")
                return ByteBuffer.wrap(ByteArray(length) { (page * 31 + it).toByte() })
            }
        }
        val image = IndexedImageBytes(source, source.size)
        val expectedReads = ArrayList<Long>()
        val oracle = LinkedHashMap<Long, Unit>(8, 0.75f, true)
        val random = java.util.Random(17983)
        val accesses = (0L..7).map { 90_000L + it } +
            List(1_000) { 90_000L + random.nextInt(17) }
        for ((step, page) in accesses.withIndex()) {
            val offset = step % 65_536
            if (!oracle.containsKey(page)) {
                if (step % 11 == 0) {
                    failingPage = page
                    expectedReads += page
                    assertThrows(IOException::class.java) { image[page * 65_536 + offset] }
                    failingPage = -1
                    // A failed miss must leave every old page readable without another fill.
                    for (cached in oracle.keys.toList()) {
                        assertEquals((cached * 31 + offset).toByte(), image[cached * 65_536 + offset])
                        oracle[cached]
                    }
                }
                expectedReads += page
                oracle[page] = Unit
                if (oracle.size > 8) oracle.remove(oracle.keys.first())
            } else oracle[page]
            assertEquals((page * 31 + offset).toByte(), image[page * 65_536 + offset])
        }
        assertEquals(expectedReads, actualReads)
    }

    @Test
    fun directFillUsesOwnedPagesAndDoesNotPublishAPartialFailure() {
        val expected = ByteArray(65_536 + 17) { (it * 31 + it / 997).toByte() }
        val input = expected.copyOf()
        var fail = true
        var fills = 0
        val source = object : BoundedReader {
            override val size = input.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteBuffer =
                throw AssertionError("direct-fill source must not allocate an intermediate block")
            override fun readInto(offset: Long, destination: ByteBuffer) {
                fills++
                if (offset != 0L && fail) {
                    destination.put(99.toByte())
                    throw IOException("injected after partial fill")
                }
                destination.put(input, offset.toInt(), destination.remaining())
            }
        }
        val image = IndexedImageBytes(source, source.size)
        assertEquals(expected[0], image[0])
        input[0] = 0
        input[1] = 0
        assertEquals(expected[1], image[1])
        assertThrows(IOException::class.java) { image[65_536] }
        assertEquals(expected[1], image[1])
        fail = false
        assertArrayEquals(expected.copyOfRange(65_532, expected.size), image.copyOfRange(65_532, source.size))
        assertEquals(3, fills)
    }

    @Test
    fun sequentialAndCrossPageReadsKeepIndependentBytesAndTailBounds() {
        val bytes = ByteArray(65_536 * 10 + 19) { (it * 37 + it / 997).toByte() }
        val reads = ArrayList<Long>()
        val source = object : BoundedReader {
            override val size = bytes.size.toLong()
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += offset
                return ByteBuffer.wrap(bytes, offset.toInt(), length).slice()
            }
        }
        val image = IndexedImageBytes(source, source.size)
        assertArrayEquals(bytes, image.copyOfRange(0, source.size))
        assertEquals(11, reads.size)
        assertArrayEquals(bytes.copyOfRange(65_531, 65_547), image.copyOfRange(65_531, 65_547))
        assertEquals(bytes.last(), image[source.size - 1])
        assertThrows(IllegalArgumentException::class.java) { image[-1] }
        assertThrows(IllegalArgumentException::class.java) { image[source.size] }
    }

    @Test
    fun repeatedLatestPageDoesNotChangeEvictionOrRetainAnExtraPage() {
        val reads = ArrayList<Long>()
        val source = object : BoundedReader {
            override val size = 65_536L * 10
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                reads += offset / 65_536
                return ByteBuffer.wrap(ByteArray(length) { (offset / 65_536).toByte() })
            }
        }
        val image = IndexedImageBytes(source, source.size)
        for (page in 0L..7) assertEquals(page.toByte(), image[page * 65_536])
        repeat(100) { assertEquals(0.toByte(), image[it.toLong()]) }
        assertEquals(8.toByte(), image[8L * 65_536])
        assertEquals(0.toByte(), image[123])
        assertEquals(1.toByte(), image[65_536])
        assertEquals((0L..7).toList() + listOf(8L, 1L), reads)
    }

    @Test
    fun failedPageLoadLeavesPreviousBytesUsableAndCanBeRetried() {
        var fail = true
        val source = object : BoundedReader {
            override val size = 65_536L * 2
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                if (offset != 0L && fail) throw IOException("injected")
                return ByteBuffer.wrap(ByteArray(length) { (offset / 65_536 + 17).toByte() })
            }
        }
        val image = IndexedImageBytes(source, source.size)
        assertEquals(17.toByte(), image[0])
        assertThrows(IOException::class.java) { image[65_536] }
        assertEquals(17.toByte(), image[1])
        fail = false
        assertEquals(18.toByte(), image[65_536])
        assertEquals(17.toByte(), image[0])
    }
}
