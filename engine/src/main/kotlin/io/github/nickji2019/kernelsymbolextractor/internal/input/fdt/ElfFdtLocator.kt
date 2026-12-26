/*
 * Finds FDT blobs embedded in file-backed ELF segments.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Finds fully validated FDTs only inside file-backed ELF PT_LOAD intervals. */
internal class ElfFdtLocator(
    private val source: BoundedReader,
    private val checkpoint: OperationCheckpoint,
) {
    /** Describes a file-backed ELF segment by offset and file size. */
    internal data class Segment(val offset: Long, val fileSize: Long) {
        val end: Long
            get() = offset + fileSize
    }

    /** Returns ELF class, byte order, scanned segments, and FDT spans discovered within them. */
    internal data class Image(
        val elfClass: Int,
        val byteOrder: ByteOrder,
        val segments: List<Segment>,
        val children: List<FdtSpan>
    )

    /** Reads the ELF program headers and scans eligible segments for FDT envelopes. */
    fun locate(): Image = locate(forPreparation = false)

    /**
     * New preparation path with distinct root-format terminals and non-materializing FDT checks.
     */
    fun locateForPreparation(): Image = locate(forPreparation = true)

    /**
     * Shared ELF header, program-header, file-backed segment, and candidate scan. The policy
     * changes only legacy terminal order/empty-PHT compatibility and FDT validation.
     */
    private fun locate(forPreparation: Boolean): Image {
        if (forPreparation) {
            if (source.size == 0L) throw ContainerMalformed("input.empty")
            if (source.size < ELF_MAGIC.size ||
                !source.bytes(0, ELF_MAGIC.size).contentEquals(ELF_MAGIC))
                throw ContainerMalformed("input.format_unsupported")
            if (source.size < 16L) throw ContainerMalformed("elf_fdt.header")
        } else if (source.size < ELF32_HEADER_SIZE ||
            !source.bytes(0, ELF_MAGIC.size).contentEquals(ELF_MAGIC)) {
            throw ContainerMalformed("elf_fdt.header")
        }

        val ident = source.bytes(0, 16)
        val elfClass = ident[4].toInt() and 255
        val encoding = ident[5].toInt() and 255
        if (elfClass !in 1..2 || encoding !in 1..2 || (ident[6].toInt() and 255) != 1)
            throw ContainerMalformed("elf_fdt.ident")
        val order = if (encoding == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val headerSize = if (elfClass == 1) ELF32_HEADER_SIZE else ELF64_HEADER_SIZE
        if (source.size < headerSize) throw ContainerMalformed("elf_fdt.header")
        val header = ByteBuffer.wrap(source.bytes(0, headerSize.toInt())).order(order)
        if (u32(header, 20) != 1L) throw ContainerMalformed("elf_fdt.version")
        val encodedHeaderSize = if (elfClass == 1) u16(header, 40) else u16(header, 52)
        val expectedHeaderSize =
            if (elfClass == 1) ELF32_HEADER_SIZE.toInt() else ELF64_HEADER_SIZE.toInt()
        if (encodedHeaderSize != expectedHeaderSize) throw ContainerMalformed("elf_fdt.header_size")
        val programOffset = if (elfClass == 1) u32(header, 28) else positiveLong(header.getLong(32))
        val programEntrySize = if (elfClass == 1) u16(header, 42) else u16(header, 54)
        val encodedProgramCount = if (elfClass == 1) u16(header, 44) else u16(header, 56)
        if (forPreparation && programOffset == 0L && encodedProgramCount == 0)
            return Image(elfClass, order, emptyList(), emptyList())

        val minimumProgramEntrySize = if (elfClass == 1) ELF32_PROGRAM_SIZE else ELF64_PROGRAM_SIZE
        if (encodedProgramCount > 0 && programEntrySize < minimumProgramEntrySize ||
            encodedProgramCount == 0 &&
                programEntrySize != 0 &&
                programEntrySize < minimumProgramEntrySize)
            throw ContainerMalformed("elf_fdt.program_headers")
        val programCount =
            if (encodedProgramCount == PN_XNUM) extendedProgramCount(header, elfClass, order)
            else encodedProgramCount.toLong()
        val tableBytes = multiply(programCount, programEntrySize.toLong())
        val tableEnd = add(programOffset, tableBytes)
        if (programOffset < headerSize || tableEnd > source.size)
            throw ContainerMalformed("elf_fdt.program_headers")

        val segments = ArrayList<Segment>()
        var index = 0L
        while (index < programCount) {
            checkpoint.check()
            val at = add(programOffset, multiply(index, programEntrySize.toLong()))
            val entry = ByteBuffer.wrap(source.bytes(at, minimumProgramEntrySize)).order(order)
            if (u32(entry, 0) == PT_LOAD) {
                val offset: Long
                val fileSize: Long
                val memorySize: Long
                if (elfClass == 1) {
                    offset = u32(entry, 4)
                    fileSize = u32(entry, 16)
                    memorySize = u32(entry, 20)
                } else {
                    offset = positiveLong(entry.getLong(8))
                    fileSize = positiveLong(entry.getLong(32))
                    memorySize = positiveLong(entry.getLong(40))
                }
                val segmentEnd = add(offset, fileSize)
                if (fileSize > memorySize || segmentEnd > source.size)
                    throw ContainerMalformed("elf_fdt.load_range")
                if (fileSize > 0) segments.add(Segment(offset, fileSize))
            }
            index++
        }
        segments.sortBy { it.offset }
        for (segmentIndex in 1 until segments.size) {
            checkpoint.check()
            if (segments[segmentIndex].offset < segments[segmentIndex - 1].end)
                throw ContainerMalformed("elf_fdt.ambiguous_file_ownership")
        }

        val children = ArrayList<FdtSpan>()
        for (segment in segments) scanSegment(segment, children, forPreparation)
        children.sortBy { it.offset }
        for (childIndex in 1 until children.size) {
            checkpoint.check()
            if (children[childIndex].offset <
                children[childIndex - 1].offset + children[childIndex - 1].size)
                throw ContainerMalformed("elf_fdt.overlapping_candidates")
        }
        val ordered = children.mapIndexed { childIndex, child -> child.copy(ordinal = childIndex) }
        return Image(elfClass, order, segments.toList(), ordered)
    }

    /** Reads the true program-header count when ELF uses the extended-count encoding. */
    private fun extendedProgramCount(header: ByteBuffer, elfClass: Int, order: ByteOrder): Long {
        val sectionOffset = if (elfClass == 1) u32(header, 32) else positiveLong(header.getLong(40))
        val sectionEntrySize = if (elfClass == 1) u16(header, 46) else u16(header, 58)
        val encodedSectionCount = if (elfClass == 1) u16(header, 48) else u16(header, 60)
        val expectedSectionSize = if (elfClass == 1) ELF32_SECTION_SIZE else ELF64_SECTION_SIZE
        if (sectionOffset == 0L || sectionEntrySize != expectedSectionSize)
            throw ContainerMalformed("elf_fdt.extended_program_count")
        val sectionZeroEnd = add(sectionOffset, sectionEntrySize.toLong())
        if (sectionZeroEnd > source.size) throw ContainerMalformed("elf_fdt.extended_program_count")
        val sectionZero =
            ByteBuffer.wrap(source.bytes(sectionOffset, expectedSectionSize)).order(order)
        if (u32(sectionZero, 0) != 0L || u32(sectionZero, 4) != 0L)
            throw ContainerMalformed("elf_fdt.extended_program_count")
        val sectionCount =
            if (elfClass == 1) {
                val size = u32(sectionZero, 20)
                if (encodedSectionCount == 0) {
                    if (size < SHN_LORESERVE)
                        throw ContainerMalformed("elf_fdt.extended_program_count")
                    size
                } else {
                    if (size != 0L) throw ContainerMalformed("elf_fdt.extended_program_count")
                    encodedSectionCount.toLong()
                }
            } else {
                val size = positiveLong(sectionZero.getLong(32))
                if (encodedSectionCount == 0) {
                    if (size < SHN_LORESERVE)
                        throw ContainerMalformed("elf_fdt.extended_program_count")
                    size
                } else {
                    if (size != 0L) throw ContainerMalformed("elf_fdt.extended_program_count")
                    encodedSectionCount.toLong()
                }
            }
        val sectionTableBytes = multiply(sectionCount, sectionEntrySize.toLong())
        if (sectionCount == 0L || add(sectionOffset, sectionTableBytes) > source.size)
            throw ContainerMalformed("elf_fdt.extended_program_count")
        val actualProgramCount = if (elfClass == 1) u32(sectionZero, 28) else u32(sectionZero, 44)
        if (actualProgramCount < PN_XNUM.toLong())
            throw ContainerMalformed("elf_fdt.extended_program_count")
        return actualProgramCount
    }

    /** Scans one file-backed segment for FDT blobs and records their spans. */
    private fun scanSegment(
        segment: Segment,
        children: MutableList<FdtSpan>,
        forPreparation: Boolean
    ) {
        val end = segment.end
        var blockStart = align4(segment.offset)
        while (blockStart < end) {
            checkpoint.check()
            val blockLength = minOf(SCAN_BLOCK_BYTES.toLong(), end - blockStart).toInt()
            val block = source.bytes(blockStart, blockLength)
            var index = 0
            while (index <= block.size - 4) {
                checkpoint.check()
                val offset = blockStart + index
                if (readBe32(block, index) == FDT_MAGIC && end - offset >= FDT_HEADER_SIZE) {
                    val totalSize = source.bytes(offset + 4, 4).let(::be32)
                    if (totalSize >= FDT_HEADER_SIZE && totalSize <= end - offset) {
                        val span = FdtSpan(offset, totalSize, children.size)
                        val valid =
                            if (forPreparation) {
                                FdtStructureValidator.isValid(span.reader(source), checkpoint)
                            } else {
                                try {
                                    FdtParser(span.reader(source), checkpoint).parse()
                                    true
                                } catch (_: FdtParser.Malformed) {
                                    false
                                }
                            }
                        if (valid) children.add(span)
                    }
                }
                index += 4
            }
            blockStart += blockLength
            if (blockLength % 4 != 0 && blockStart < end) blockStart = align4(blockStart)
        }
    }

    /** Rounds a byte count up to the next four-byte boundary with overflow checks. */
    private fun align4(value: Long): Long {
        if (value > Long.MAX_VALUE - 3) throw ContainerMalformed("elf_fdt.range")
        return (value + 3) and -4L
    }

    /** Adds nonnegative byte positions while checking for overflow. */
    private fun add(left: Long, right: Long): Long {
        if (left < 0 || right < 0 || left > Long.MAX_VALUE - right)
            throw ContainerMalformed("elf_fdt.range")
        return left + right
    }

    /** Multiplies byte dimensions while checking for overflow. */
    private fun multiply(left: Long, right: Long): Long {
        if (left < 0 || right < 0 || left != 0L && right > Long.MAX_VALUE / left)
            throw ContainerMalformed("elf_fdt.range")
        return left * right
    }

    /**
     * Converts an unsigned ELF quantity to a positive supported `Long`, rejecting invalid values.
     */
    private fun positiveLong(value: Long): Long {
        if (value < 0) throw ContainerMalformed("elf_fdt.range")
        return value
    }

    /** Reads an unsigned 16-bit ELF field in the selected byte order. */
    private fun u16(buffer: ByteBuffer, offset: Int): Int =
        buffer.getShort(offset).toInt() and 0xffff

    /** Reads an unsigned 32-bit ELF field in the selected byte order. */
    private fun u32(buffer: ByteBuffer, offset: Int): Long =
        buffer.getInt(offset).toLong() and 0xffff_ffffL

    /** Reads a four-byte big-endian word from a byte array. */
    private fun be32(bytes: ByteArray): Long =
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL

    /** Reads an unsigned four-byte big-endian value at the supplied array offset. */
    private fun readBe32(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffff_ffffL

    companion object {
        private val ELF_MAGIC = byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
        private const val FDT_MAGIC = 0xd00dfeedL
        private const val FDT_HEADER_SIZE = 40L
        private const val ELF32_HEADER_SIZE = 52L
        private const val ELF64_HEADER_SIZE = 64L
        private const val ELF32_PROGRAM_SIZE = 32
        private const val ELF64_PROGRAM_SIZE = 56
        private const val ELF32_SECTION_SIZE = 40
        private const val ELF64_SECTION_SIZE = 64
        private const val PT_LOAD = 1L
        private const val PN_XNUM = 0xffff
        private const val SHN_LORESERVE = 0xff00L
        private const val SCAN_BLOCK_BYTES = 64 * 1024
    }
}
