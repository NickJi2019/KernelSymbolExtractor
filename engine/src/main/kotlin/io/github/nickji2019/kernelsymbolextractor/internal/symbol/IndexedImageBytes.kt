package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader

/** Small random-read window cache for an Image-backed kallsyms table. */
internal class IndexedImageBytes(private val reader: BoundedReader, val size: Int) {
    private val pageSize = 65_536
    private val pages = object : LinkedHashMap<Int, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?) = size > 8
    }

    operator fun get(index: Int): Byte {
        require(index in 0 until size)
        val page = index / pageSize
        val bytes = pages.getOrPut(page) {
            val start = page.toLong() * pageSize
            val count = minOf(pageSize.toLong(), size.toLong() - start).toInt()
            val result = ByteArray(count)
            reader.readFully(start, count).asReadOnlyBuffer().get(result)
            result
        }
        return bytes[index % pageSize]
    }

    fun copyOfRange(start: Int, end: Int): ByteArray = ByteArray(end - start) { get(start + it) }
}
