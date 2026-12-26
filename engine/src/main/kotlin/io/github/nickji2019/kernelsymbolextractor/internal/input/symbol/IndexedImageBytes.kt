/*
 * Provides cached random access to bytes in an image-backed kallsyms table.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader

/** Small random-read window cache for an Image-backed kallsyms table. */
internal class IndexedImageBytes(private val reader: BoundedReader, val size: Long) {
    private val pageSize = 65_536
    private val pages =
        object : LinkedHashMap<Long, ByteArray>(8, 0.75f, true) {
            /**
             * Evicts the least recently used page when the cache exceeds its eight-page capacity.
             */
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) =
                size > 8
        }

    /** Returns the byte at an image offset, loading its page into the bounded cache as needed. */
    operator fun get(index: Long): Byte {
        require(index >= 0 && index < size)
        val page = index / pageSize
        val bytes =
            try {
                pages.getOrPut(page) {
                    val start = page * pageSize.toLong()
                    val count = minOf(pageSize.toLong(), size - start).toInt()
                    val result = ByteArray(count)
                    reader.readFully(start, count).asReadOnlyBuffer().get(result)
                    result
                }
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        return bytes[(index % pageSize).toInt()]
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
