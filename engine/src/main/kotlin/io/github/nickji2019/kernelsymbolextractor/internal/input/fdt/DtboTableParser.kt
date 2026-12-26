/*
 * Validates and enumerates the images described by an Android DTBO table.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Parses AOSP DT table version 0 without interpreting IDs as hardware-selection policy. */
internal class DtboTableParser(
    private val source: BoundedReader,
    private val checkpoint: OperationCheckpoint,
) {
    /** Stores a DTBO table's declared size, page size, and entries. */
    internal data class Image(
        val totalSize: Long,
        val pageSize: Long,
        val entries: List<DeviceTreeTableEntry>
    )

    /** Parses the table header and entries into a validated image description. */
    fun parse(): Image {
        if (source.size < HEADER_SIZE) throw ContainerMalformed("dtbo.header")
        val header = source.bytes(0, HEADER_SIZE.toInt())
        val values = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        if (u32(values, 0) != MAGIC) throw ContainerMalformed("dtbo.magic")
        val totalSize = u32(values, 4)
        val headerSize = u32(values, 8)
        val entrySize = u32(values, 12)
        val entryCount = u32(values, 16)
        val entriesOffset = u32(values, 20)
        val pageSize = u32(values, 24)
        val version = u32(values, 28)
        if (version != 0L) throw ContainerMalformed("dtbo.version")
        if (totalSize < HEADER_SIZE ||
            totalSize > source.size ||
            headerSize < HEADER_SIZE ||
            headerSize > totalSize ||
            entrySize < ENTRY_SIZE ||
            entriesOffset < headerSize ||
            pageSize == 0L)
            throw ContainerMalformed("dtbo.header")
        val entriesBytes = multiply(entryCount, entrySize)
        val entriesEnd = add(entriesOffset, entriesBytes)
        if (entriesEnd > totalSize) throw ContainerMalformed("dtbo.entries_range")

        val entries = ArrayList<DeviceTreeTableEntry>()
        val payloadSpans = ArrayList<Pair<Long, Long>>()
        for (index in 0 until entryCount.toInt()) {
            checkpoint.check()
            val entryOffset = add(entriesOffset, multiply(index.toLong(), entrySize))
            val fixed =
                ByteBuffer.wrap(source.bytes(entryOffset, ENTRY_SIZE.toInt()))
                    .order(ByteOrder.BIG_ENDIAN)
            val size = u32(fixed, 0)
            val offset = u32(fixed, 4)
            val id = u32(fixed, 8)
            val revision = u32(fixed, 12)
            val custom = (0 until 4).map { u32(fixed, 16 + it * 4) }
            val end = add(offset, size)
            if (size < 40 || offset < entriesEnd || end > totalSize)
                throw ContainerMalformed("dtbo.payload_range")
            payloadSpans.add(offset to end)
            entries.add(DeviceTreeTableEntry(index, offset, size, id, revision, custom))
        }
        payloadSpans.sortBy { it.first }
        for (index in 1 until payloadSpans.size) {
            checkpoint.check()
            if (payloadSpans[index].first < payloadSpans[index - 1].second)
                throw ContainerMalformed("dtbo.payload_overlap")
        }
        return Image(totalSize, pageSize, entries.toList())
    }

    /** Adds two nonnegative table offsets with overflow checking. */
    private fun add(a: Long, b: Long): Long {
        if (a < 0 || b < 0 || a > Long.MAX_VALUE - b) throw ContainerMalformed("dtbo.range")
        return a + b
    }

    /** Multiplies table dimensions with overflow checking. */
    private fun multiply(a: Long, b: Long): Long {
        if (a < 0 || b < 0 || a != 0L && b > Long.MAX_VALUE / a)
            throw ContainerMalformed("dtbo.range")
        return a * b
    }

    /** Reads an unsigned 32-bit big-endian table field. */
    private fun u32(buffer: ByteBuffer, offset: Int): Long =
        buffer.getInt(offset).toLong() and 0xffff_ffffL

    companion object {
        private const val MAGIC = 0xd7b7ab1eL
        private const val HEADER_SIZE = 32L
        private const val ENTRY_SIZE = 32L
    }
}
