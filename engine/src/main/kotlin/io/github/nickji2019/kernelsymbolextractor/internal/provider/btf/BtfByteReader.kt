/*
 * Provides endian-aware byte access to BTF data backed by memory or a bounded source.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteBuffer

/** Two input owners with one BTF decoding interface. */
internal sealed class BtfByteReader(
    val size: Long, private val little: Boolean, val metrics: BtfScanMetrics? = null
) {
    /** Reads one byte from the concrete BTF input owner. */
    protected abstract fun readByte(offset: Long): Byte

    /** Returns a checked byte at a BTF offset. */
    fun byte(offset: Long): Byte {
        if (offset < 0 || offset >= size) throw BtfProblem("btf.malformed")
        metrics?.bytes(1)
        return readByte(offset)
    }

    /** Reads an unsigned 32-bit value using the reader's byte order. */
    fun u32(offset: Long): Long {
        if (offset < 0 || offset > size - 4) throw BtfProblem("btf.malformed")
        var value = 0L
        for (i in 0..3) {
            val part = byte(offset + i).toLong() and 255L
            value = value or (part shl (if (little) i * 8 else (3 - i) * 8))
        }
        return value
    }

    /** Reads BTF bytes from a read-only in-memory buffer. */
    class Memory(private val bytes: ByteBuffer, endianness: Endianness, metrics: BtfScanMetrics? = null) :
        BtfByteReader(bytes.remaining().toLong(), endianness == Endianness.LITTLE, metrics) {
        private val view = bytes.asReadOnlyBuffer()

        /** Returns the byte at the requested memory offset. */
        override fun readByte(offset: Long): Byte = view.get(offset.toInt())
    }

    /** Reads BTF data from a bounded source using a small window cache. */
    class Source(
        private val source: BoundedReader,
        endianness: Endianness,
        metrics: BtfScanMetrics? = null
    ) : BtfByteReader(source.size, endianness == Endianness.LITTLE, metrics) {
        /** Tracks one cached source window and its most recent access time. */
        private data class Window(val start: Long, val block: ByteBuffer, var lastUse: Long)

        private var first: Window? = null
        private var second: Window? = null
        private var clock = 0L

        /** Returns the byte at the requested source offset, reusing or loading a cache window. */
        override fun readByte(offset: Long): Byte {
            clock++
            val one = first
            if (one != null && offset >= one.start && offset - one.start < one.block.remaining()) {
                one.lastUse = clock
                return one.block.get((offset - one.start).toInt())
            }
            val two = second
            if (two != null && offset >= two.start && offset - two.start < two.block.remaining()) {
                two.lastUse = clock
                return two.block.get((offset - two.start).toInt())
            }
            val slotBytes = io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource.MAX_READ_BYTES / 2
            val start = (offset / slotBytes) * slotBytes
            val length = minOf(slotBytes.toLong(), size - start).toInt()
            val loaded = Window(start, source.readFully(start, length).asReadOnlyBuffer(), clock)
            if (one == null) first = loaded
            else if (two == null) second = loaded
            else if (one.lastUse <= two.lastUse) first = loaded else second = loaded
            metrics?.read(length)
            metrics?.cached((first?.block?.remaining() ?: 0) + (second?.block?.remaining() ?: 0))
            return loaded.block.get((offset - start).toInt())
        }
    }
}
