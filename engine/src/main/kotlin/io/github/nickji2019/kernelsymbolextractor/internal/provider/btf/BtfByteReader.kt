/*
 * Provides endian-aware byte access to BTF data backed by memory or a bounded source.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Two input owners with one BTF decoding interface. */
internal sealed class BtfByteReader(
    val size: Long, private val little: Boolean, val metrics: BtfScanMetrics? = null
) {
    protected val byteOrder: ByteOrder
        get() = if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN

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
        return readU32(offset)
    }

    /** Keeps byte-wise reads as the fallback for cache misses and window boundaries. */
    protected open fun readU32(offset: Long): Long {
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
        private val view = bytes.asReadOnlyBuffer().order(byteOrder)

        override fun readU32(offset: Long): Long {
            metrics?.bytes(4)
            return view.getInt(offset.toInt()).toLong() and 0xffff_ffffL
        }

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
        private class Window(var start: Long, var block: ByteBuffer, var lastUse: Long)

        private val windows = arrayOfNulls<Window>(16)
        private var recent: Window? = null
        private var refillBuffer: ByteBuffer? = null
        private var clock = 0L

        override fun readU32(offset: Long): Long {
            val hot = recent
            if (hot != null && offset >= hot.start && offset - hot.start <= hot.block.remaining() - 4) {
                // Preserve the recency ordering of the four byte accesses this replaces.
                clock += 4
                hot.lastUse = clock
                metrics?.bytes(4)
                return hot.block.getInt((offset - hot.start).toInt()).toLong() and 0xffff_ffffL
            }
            return super.readU32(offset)
        }

        /** Returns the byte at the requested source offset, reusing or loading a cache window. */
        override fun readByte(offset: Long): Byte {
            clock++
            val hot = recent
            if (hot != null && offset >= hot.start && offset - hot.start < hot.block.remaining()) {
                hot.lastUse = clock
                return hot.block.get((offset - hot.start).toInt())
            }
            var replacement = 0
            for (i in windows.indices) {
                val window = windows[i]
                if (window != null && offset >= window.start && offset - window.start < window.block.remaining()) {
                    window.lastUse = clock
                    recent = window
                    return window.block.get((offset - window.start).toInt())
                }
                val oldest = windows[replacement]
                if (oldest != null && (window == null || window.lastUse < oldest.lastUse)) replacement = i
            }
            // Random type/string references need a read window, not the source's maximum request.
            val slotBytes = 16_384
            val start = (offset / slotBytes) * slotBytes
            val length = minOf(slotBytes.toLong(), size - start).toInt()
            // Fill separately: a partial read failure must leave every cached window intact.
            val block = refillBuffer ?: ByteBuffer.allocate(minOf(size, slotBytes.toLong()).toInt())
            refillBuffer = block
            block.clear().limit(length)
            source.readInto(start, block)
            if (block.hasRemaining())
                throw InputFailed(StableCode("input.source_contract"))
            block.flip().order(byteOrder)
            val previous = windows[replacement]
            val window = if (previous == null) {
                refillBuffer = null
                Window(start, block, clock)
            } else {
                refillBuffer = previous.block
                previous.start = start
                previous.block = block
                previous.lastUse = clock
                previous
            }
            windows[replacement] = window
            recent = window
            metrics?.read(length)
            metrics?.cached(windows.sumOf { it?.block?.remaining() ?: 0 })
            return block.get((offset - start).toInt())
        }
    }
}
