package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader

/** Small random-read window cache for an Image-backed kallsyms table. */
internal class IndexedImageBytes(private val reader: BoundedReader, val size: Long) {
    private val pageSize = 65_536
    private val pages = object : LinkedHashMap<Long, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) = size > 8
    }

    operator fun get(index: Long): Byte {
        require(index >= 0 && index < size)
        val page = index / pageSize
        val bytes = try {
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

    fun copyOfRange(start: Long, end: Long): ByteArray {
        require(start >= 0 && end >= start && end <= size && end - start <= Int.MAX_VALUE)
        return try {
            ByteArray((end - start).toInt()) { get(start + it) }
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }
}
