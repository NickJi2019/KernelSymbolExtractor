/*
 * Reads Android vendor boot v3/v4 headers and discovers DTB spans in the header-declared DTB
 * region.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Discovers concatenated FDTs from the exact vendor_boot v3/v4 `dtb_size` region. */
internal class VendorBootParser(
    private val source: BoundedReader,
    private val checkpoint: OperationCheckpoint,
    private val allowEmptyDtb: Boolean = false,
) {
    /** Creates a parser with empty DTB regions disallowed by default. */
    constructor(
        source: BoundedReader,
        checkpoint: OperationCheckpoint
    ) : this(source, checkpoint, false)

    /** Returns the parsed vendor boot version, page size, DTB range, and child tree spans. */
    internal data class Image(
        val version: Int,
        val pageSize: Long,
        val dtbOffset: Long,
        val dtbSize: Long,
        val children: List<FdtSpan>
    )

    /**
     * Validates the vendor_boot header and ranges, then discovers child DTBs and validates v4
     * trailing tables.
     */
    fun parse(): Image {
        if (source.size < V3_HEADER_SIZE || !source.bytes(0, 8).contentEquals(MAGIC))
            throw ContainerMalformed("vendor_boot.header")
        val version = u32(8)
        if (version != 3L && version != 4L) throw ContainerMalformed("vendor_boot.version")
        val expectedHeader = if (version == 3L) V3_HEADER_SIZE else V4_HEADER_SIZE
        val pageSize = u32(12)
        val headerSize = u32(2096)
        val ramdiskSize = u32(24)
        val dtbSize = u32(2100)
        if (pageSize !in SUPPORTED_PAGE_SIZES ||
            headerSize != expectedHeader.toLong() ||
            source.size < expectedHeader)
            throw ContainerMalformed("vendor_boot.header")

        val dataStart = align(expectedHeader.toLong(), pageSize)
        val ramdiskEnd = add(dataStart, ramdiskSize)
        val dtbOffset = align(ramdiskEnd, pageSize)
        val dtbEnd = add(dtbOffset, dtbSize)
        if (dtbSize == 0L && !allowEmptyDtb || dtbEnd > source.size)
            throw ContainerMalformed("vendor_boot.dtb_range")

        if (version == 4L) validateV4Tail(dtbEnd, pageSize)
        val children = if (dtbSize == 0L) emptyList() else discoverDtbRegion(dtbOffset, dtbSize)
        return Image(version.toInt(), pageSize, dtbOffset, dtbSize, children)
    }

    /**
     * Walks the declared DTB region as concatenated FDTs, rejecting gaps, malformed headers, and
     * size mismatches.
     */
    private fun discoverDtbRegion(start: Long, length: Long): List<FdtSpan> {
        val end = add(start, length)
        var cursor = start
        val spans = ArrayList<FdtSpan>()
        while (cursor < end) {
            checkpoint.check()
            if (end - cursor < 8 || source.bytes(cursor, 4).let(::be32) != FDT_MAGIC)
                throw ContainerMalformed("vendor_boot.dtb_child")
            val totalSize = source.bytes(cursor + 4, 4).let(::be32)
            if (totalSize < 40 || totalSize > end - cursor)
                throw ContainerMalformed("vendor_boot.dtb_child")
            val span = FdtSpan(cursor, totalSize, spans.size)
            spans.add(span)
            cursor = add(cursor, totalSize)
        }
        if (cursor != end || spans.isEmpty()) throw ContainerMalformed("vendor_boot.dtb_size")
        return spans.toList()
    }

    /**
     * Checks the v4 ramdisk table size and ensures its table and bootconfig fit after the DTB
     * region.
     */
    private fun validateV4Tail(dtbEnd: Long, pageSize: Long) {
        val tableSize = u32(2112)
        val entryCount = u32(2116)
        val entrySize = u32(2120)
        val bootconfigSize = u32(2124)
        if (entrySize != V4_RAMDISK_ENTRY_SIZE || tableSize != multiply(entryCount, entrySize))
            throw ContainerMalformed("vendor_boot.v4_table")
        val tableOffset = align(dtbEnd, pageSize)
        val tableEnd = add(tableOffset, tableSize)
        val bootconfigOffset = align(tableEnd, pageSize)
        val bootconfigEnd = add(bootconfigOffset, bootconfigSize)
        if (bootconfigEnd > source.size) throw ContainerMalformed("vendor_boot.v4_tail")
    }

    /** Reads a little-endian 32-bit field from the bounded source. */
    private fun u32(offset: Long): Long = source.bytes(offset, 4).let(::le32)

    /**
     * Rounds a nonnegative offset up to the requested alignment, failing when the result would
     * overflow.
     */
    private fun align(value: Long, alignment: Long): Long {
        if (alignment <= 0 || value > Long.MAX_VALUE - (alignment - 1))
            throw ContainerMalformed("vendor_boot.range")
        return ((value + alignment - 1) / alignment) * alignment
    }

    /** Adds nonnegative image offsets or lengths with overflow detection. */
    private fun add(a: Long, b: Long): Long {
        if (a < 0 || b < 0 || a > Long.MAX_VALUE - b) throw ContainerMalformed("vendor_boot.range")
        return a + b
    }

    /** Multiplies image sizes with overflow detection. */
    private fun multiply(a: Long, b: Long): Long {
        if (a < 0 || b < 0 || a != 0L && b > Long.MAX_VALUE / a)
            throw ContainerMalformed("vendor_boot.range")
        return a * b
    }

    /** Decodes four bytes as an unsigned little-endian 32-bit integer. */
    private fun le32(bytes: ByteArray): Long =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffff_ffffL

    /** Decodes four bytes as an unsigned big-endian 32-bit integer. */
    private fun be32(bytes: ByteArray): Long =
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL

    companion object {
        private val MAGIC = "VNDRBOOT".toByteArray(Charsets.US_ASCII)
        private const val FDT_MAGIC = 0xd00dfeedL
        private const val V3_HEADER_SIZE = 2112
        private const val V4_HEADER_SIZE = 2128
        private const val V4_RAMDISK_ENTRY_SIZE = 108L
        private val SUPPORTED_PAGE_SIZES = setOf(2048L, 4096L, 8192L, 16384L)
    }
}
