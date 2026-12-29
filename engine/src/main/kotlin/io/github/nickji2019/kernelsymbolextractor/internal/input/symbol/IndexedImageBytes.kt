/*
 * Provides cached random access to bytes in an image-backed kallsyms table.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteBuffer

/** Small random-read window cache for an Image-backed kallsyms table. */
internal class IndexedImageBytes(private val reader: BoundedReader, val size: Long) {
    private val pageSize = 65_536
    // Primitive keys avoid boxing when names and token pages alternate.
    private val pageIds = LongArray(8) { -1L }
    private val pages = arrayOfNulls<ByteArray>(8)
    private val lastUse = LongArray(8)
    private var clock = 0L
    private var hotPage = -1L
    private var hotBytes: ByteArray? = null
    private var spare: ByteArray? = null

    /** Checks residency without fetching a page or changing its recency. */
    fun isOnCurrentPage(index: Long): Boolean = index in 0 until size && index / pageSize == hotPage

    /** Returns the byte at an image offset, loading its page into the bounded cache as needed. */
    operator fun get(index: Long): Byte {
        require(index >= 0 && index < size)
        val page = index / pageSize
        if (page == hotPage) return hotBytes!![(index % pageSize).toInt()]
        var slot = 0
        while (slot < pages.size && pageIds[slot] != page) slot++
        val bytes =
            try {
                if (slot < pages.size) pages[slot]!! else {
                    val start = page * pageSize.toLong()
                    val count = minOf(pageSize.toLong(), size - start).toInt()
                    val result = spare?.takeIf { it.size >= count } ?: ByteArray(count)
                    reader.readInto(start, ByteBuffer.wrap(result, 0, count))
                    result
                }
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        // Publish and change recency only after the source has filled the page.
        if (slot == pages.size) {
            slot = 0
            for (candidate in 1 until pages.size) {
                if (lastUse[candidate] < lastUse[slot]) slot = candidate
            }
            // Only an evicted page may be reused; a failed fill cannot corrupt the cache.
            spare = pages[slot]
            pageIds[slot] = page
            pages[slot] = bytes
        }
        lastUse[slot] = ++clock
        hotPage = page
        hotBytes = bytes
        return bytes[(index % pageSize).toInt()]
    }

    /** Reads four bytes in order, using one cache lookup when they share a page. */
    fun unsignedInt(index: Long, littleEndian: Boolean): Long {
        require(index >= 0 && index <= size - 4)
        // get() selects the first byte's page as hotBytes, including on a cache hit.
        val a = get(index).toLong() and 255L
        val offset = (index % pageSize).toInt()
        val b: Long
        val c: Long
        val d: Long
        if (offset <= pageSize - 4) {
            val bytes = hotBytes!!
            b = bytes[offset + 1].toLong() and 255L
            c = bytes[offset + 2].toLong() and 255L
            d = bytes[offset + 3].toLong() and 255L
        } else {
            // Read in address order so a page-load failure leaves the same cache state as get().
            b = get(index + 1).toLong() and 255L
            c = get(index + 2).toLong() and 255L
            d = get(index + 3).toLong() and 255L
        }
        return if (littleEndian) {
            a or (b shl 8) or (c shl 16) or (d shl 24)
        } else {
            (a shl 24) or (b shl 16) or (c shl 8) or d
        }
    }

    /** Copies the requested image interval into a new byte array. */
    fun copyOfRange(start: Long, end: Long): ByteArray {
        require(start >= 0 && end >= start && end <= size && end - start <= Int.MAX_VALUE)
        return try {
            ByteArray((end - start).toInt()) { get(start + it) }
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }
}
