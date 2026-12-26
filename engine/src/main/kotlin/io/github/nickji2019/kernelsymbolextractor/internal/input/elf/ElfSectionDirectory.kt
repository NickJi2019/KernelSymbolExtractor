/*
 * Reads ELF section headers and validates their names, extents, and layout before resource
 * discovery.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One validated ELF64 directory. Entries are decoded once and retained by original index. */
internal class ElfSectionDirectory
private constructor(
    val order: ByteOrder,
    val endianness: Endianness,
    val sectionOffset: Long,
    val sections: List<Section>,
    val nameTableIndex: Int?,
    val machine: Int,
    val rootSize: Long,
    private val source: BoundedReader,
    private val nameTable: Section?,
) {
    /** Stores the decoded fields and name of one ELF section header. */
    internal data class Section(
        val index: Int,
        val nameOffset: Long,
        val type: Long,
        val flags: Long,
        val address: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val info: Long,
        val alignment: Long,
        val entrySize: Long,
        val validRange: Boolean
    )

    /** Reports a malformed section directory with its source state and stable reason. */
    internal class Invalid(val state: SourceState, val reason: String) : RuntimeException()

    private val decodedNames = HashMap<Long, String>()
    private val exactNameResults = HashMap<Pair<Long, String>, Boolean>()

    /**
     * Checks an ASCII selector with bounded reads and never materializes an arbitrary section name.
     */
    fun hasExactName(section: Section, expected: String, checkpoint: OperationCheckpoint): Boolean {
        val table = nameTable ?: return false
        val start = section.nameOffset
        decodedNames[start]?.let {
            return it == expected
        }
        exactNameResults[start to expected]?.let {
            return it
        }
        if (start <= 0L ||
            start >= table.size ||
            expected.any { it.code > 0x7f } ||
            expected.length.toLong() >= table.size - start)
            return false
        checkpoint.check()
        val bytes = source.readFully(table.offset + start, expected.length + 1).asReadOnlyBuffer()
        val matches =
            expected.indices.all { (bytes.get(it).toInt() and 0xff) == expected[it].code } &&
                bytes.get(expected.length).toInt() == 0
        exactNameResults[start to expected] = matches
        if (matches) decodedNames[start] = expected
        return matches
    }

    /** Reads a section name from the section-name string table under the character limit. */
    fun name(
        section: Section,
        checkpoint: OperationCheckpoint,
        maxCharacters: Int = Int.MAX_VALUE
    ): String {
        require(maxCharacters >= 0)
        val table = nameTable ?: return ""
        if (section.nameOffset == 0L) return ""
        return decodedNames.getOrPut(section.nameOffset) {
            if (section.nameOffset < 0 || section.nameOffset >= table.size) fail()
            val remaining = table.size - section.nameOffset
            if (remaining > maxCharacters.toLong()) {
                var cursor = section.nameOffset
                var length = 0
                var terminated = false
                while (cursor < table.size && !terminated) {
                    checkpoint.check()
                    val amount = minOf(64L * 1024, table.size - cursor).toInt()
                    val block = source.readFully(table.offset + cursor, amount).asReadOnlyBuffer()
                    while (block.hasRemaining()) {
                        if (block.get().toInt() == 0) {
                            terminated = true
                            break
                        }
                        if (length == maxCharacters)
                            fail(SourceState.LIMIT_EXCEEDED, "input.elf_section_name_limit")
                        length++
                    }
                    if (!terminated) cursor += amount
                }
                if (!terminated) fail()
            }
            val output = StringBuilder()
            var cursor = section.nameOffset
            while (cursor < table.size) {
                checkpoint.check()
                val amount = minOf(64L * 1024, table.size - cursor).toInt()
                val block = source.readFully(table.offset + cursor, amount).asReadOnlyBuffer()
                var terminated = false
                while (block.hasRemaining()) {
                    val value = block.get().toInt() and 0xff
                    if (value == 0) {
                        terminated = true
                        break
                    }
                    if (output.length == maxCharacters)
                        fail(SourceState.LIMIT_EXCEEDED, "input.elf_section_name_limit")
                    output.append(value.toChar())
                }
                if (terminated) return@getOrPut output.toString()
                cursor += amount
            }
            fail()
        }
    }

    companion object {
        private const val SHN_LORESERVE = 0xff00L
        private const val SHN_XINDEX = 0xffffL
        private const val PN_XNUM = 0xffffL

        /** Represents a half-open file range used to detect section overlap. */
        private data class Range(val start: Long, val end: Long)

        /** Throws the section-directory failure associated with the supplied state and reason. */
        private fun fail(
            state: SourceState = SourceState.SOURCE_CORRUPT,
            code: String = "input.elf_corrupt"
        ): Nothing = throw Invalid(state, code)

        /** Checks whether a section range fits inside the source without overflowing. */
        private fun inside(offset: Long, length: Long, size: Long): Boolean =
            offset >= 0 && length >= 0 && offset <= size && length <= size - offset

        /** Reads an unsigned 16-bit ELF field using the directory byte order. */
        private fun u16(b: ByteBuffer, i: Int) = b.getShort(i).toInt() and 0xffff

        /** Reads an unsigned 32-bit ELF field using the directory byte order. */
        private fun u32(b: ByteBuffer, i: Int) = b.getInt(i).toLong() and 0xffff_ffffL

        /** Reads an unsigned 64-bit ELF field while preserving its bit pattern in a `Long`. */
        private fun u64(b: ByteBuffer, i: Int): Long = b.getLong(i)

        /** Reads and validates the ELF section directory from a bounded source. */
        fun read(source: BoundedReader, checkpoint: OperationCheckpoint): ElfSectionDirectory {
            if (source.size == 0L) fail(SourceState.EMPTY, "input.empty")
            if (source.size < 4 ||
                source.readFully(0, 4).asReadOnlyBuffer().let {
                    it.get(0) != 0x7f.toByte() ||
                        it.get(1) != 'E'.code.toByte() ||
                        it.get(2) != 'L'.code.toByte() ||
                        it.get(3) != 'F'.code.toByte()
                })
                fail(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            if (source.size < 64) fail()
            checkpoint.check()
            val hBytes = source.readFully(0, 64).asReadOnlyBuffer()
            val cls = hBytes.get(4).toInt() and 255
            val enc = hBytes.get(5).toInt() and 255
            if (cls != 2 || enc !in 1..2 || (hBytes.get(6).toInt() and 255) != 1)
                fail(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val order = if (enc == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val h = hBytes.duplicate().order(order)
            if (u16(h, 52) != 64) fail()
            if (u16(h, 16) !in 2..3 || u16(h, 18) != 183 || u32(h, 20) != 1L || u32(h, 48) != 0L)
                fail(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val shoff = u64(h, 40)
            val phoff = u64(h, 32)
            val phentsize = u16(h, 54)
            val phnum = u16(h, 56)
            val shentsize = u16(h, 58)
            val encodedCount = u16(h, 60)
            val encodedNames = u16(h, 62)
            if (shoff < 0 || phoff < 0) fail()
            if (shoff == 0L && encodedCount == 0) {
                if (encodedNames != 0 || phnum == PN_XNUM.toInt()) fail()
                val metadata = arrayListOf(Range(0, 64))
                if (phnum != 0) {
                    if (phentsize != 56) fail()
                    val bytes =
                        try {
                            Math.multiplyExact(phentsize.toLong(), phnum.toLong())
                        } catch (_: ArithmeticException) {
                            fail()
                        }
                    if (!inside(phoff, bytes, source.size)) fail()
                    metadata += Range(phoff, phoff + bytes)
                }
                ensureNonOverlapping(metadata)
                return ElfSectionDirectory(
                    order,
                    if (enc == 1) Endianness.LITTLE else Endianness.BIG,
                    0,
                    emptyList(),
                    null,
                    183,
                    source.size,
                    source,
                    null)
            }
            if (shoff < 64 || !inside(shoff, 64, source.size)) fail()
            if (shentsize != 64) fail(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val zeroBytes = source.readFully(shoff, 64).asReadOnlyBuffer().order(order)
            val zero = decode(zeroBytes, 0)
            if (zero.nameOffset != 0L ||
                zero.type != 0L ||
                zero.flags != 0L ||
                zero.address != 0L ||
                zero.offset != 0L ||
                zero.alignment != 0L ||
                zero.entrySize != 0L)
                fail()
            val count =
                if (encodedCount == 0) {
                    if (zero.size < SHN_LORESERVE) fail()
                    zero.size
                } else {
                    if (encodedCount.toLong() >= SHN_LORESERVE || zero.size != 0L) fail()
                    encodedCount.toLong()
                }
            if (count < 1 ||
                !inside(
                    shoff,
                    try {
                        Math.multiplyExact(count, 64L)
                    } catch (_: ArithmeticException) {
                        fail()
                    },
                    source.size))
                fail()
            if (count > Int.MAX_VALUE) fail(SourceState.LIMIT_EXCEEDED, "input.elf_section_limit")
            val nameIndex =
                if (encodedNames == SHN_XINDEX.toInt()) {
                    if (zero.link < SHN_LORESERVE || zero.link >= count) fail()
                    zero.link
                } else {
                    if (encodedNames.toLong() >= SHN_LORESERVE || zero.link != 0L) fail()
                    encodedNames.toLong()
                }
            val effectivePhnum =
                if (phnum == PN_XNUM.toInt()) {
                    if (zero.info < PN_XNUM) fail()
                    zero.info
                } else {
                    if (zero.info != 0L) fail()
                    phnum.toLong()
                }
            val ranges = ArrayList<Range>()
            ranges += Range(0, 64)
            if (effectivePhnum > 0) {
                if (phentsize != 56) fail()
                val len =
                    try {
                        Math.multiplyExact(56L, effectivePhnum)
                    } catch (_: ArithmeticException) {
                        fail()
                    }
                if (!inside(phoff, len, source.size)) fail()
                ranges += Range(phoff, phoff + len)
            }
            val shlen = count * 64L
            ranges += Range(shoff, shoff + shlen)
            ensureNonOverlapping(ranges)

            val sections = ArrayList<Section>(count.toInt())
            val fileRanges = ArrayList<Range>()
            for (index in 0 until count.toInt()) {
                checkpoint.check()
                val entryOffset = shoff + index * 64L
                val decoded =
                    if (index == 0) zero
                    else
                        decode(
                            source.readFully(entryOffset, 64).asReadOnlyBuffer().order(order),
                            index)
                val validRange =
                    decoded.offset >= 0 &&
                        decoded.size >= 0 &&
                        inside(decoded.offset, decoded.size, source.size)
                sections += decoded.copy(validRange = validRange)
                if (index != 0 &&
                    decoded.type != 0L &&
                    decoded.type != 8L &&
                    decoded.size > 0 &&
                    decoded.offset >= 0 &&
                    validRange)
                    fileRanges += Range(decoded.offset, decoded.offset + decoded.size)
            }
            ensureNonOverlapping(ranges + fileRanges)

            if (nameIndex >= count) fail()
            val nameSection = if (nameIndex == 0L) null else sections[nameIndex.toInt()]
            if (nameSection == null) {
                if (sections.any { it.nameOffset != 0L }) fail()
                return ElfSectionDirectory(
                    order,
                    if (enc == 1) Endianness.LITTLE else Endianness.BIG,
                    shoff,
                    sections,
                    null,
                    183,
                    source.size,
                    source,
                    null)
            }
            if (nameSection.type != 3L || (nameSection.flags and 0x800L) != 0L)
                fail(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            if (!nameSection.validRange ||
                nameSection.size == 0L && sections.any { it.nameOffset != 0L })
                fail()
            if (nameSection.size == 0L) {
                if (sections.any { it.nameOffset != 0L }) fail()
                return ElfSectionDirectory(
                    order,
                    if (enc == 1) Endianness.LITTLE else Endianness.BIG,
                    shoff,
                    sections,
                    nameIndex.toInt(),
                    183,
                    source.size,
                    source,
                    nameSection)
            }
            if (source.readFully(nameSection.offset, 1).asReadOnlyBuffer().get(0).toInt() != 0 ||
                source
                    .readFully(nameSection.offset + nameSection.size - 1, 1)
                    .asReadOnlyBuffer()
                    .get(0)
                    .toInt() != 0)
                fail()
            for (s in sections) {
                checkpoint.check()
                if (s.nameOffset < 0 || s.nameOffset >= nameSection.size && s.nameOffset != 0L)
                    fail()
            }
            return ElfSectionDirectory(
                order,
                if (enc == 1) Endianness.LITTLE else Endianness.BIG,
                shoff,
                sections,
                nameIndex.toInt(),
                183,
                source.size,
                source,
                nameSection)
        }

        /** Decodes one section header from the selected byte order. */
        private fun decode(b: ByteBuffer, index: Int): Section =
            Section(
                index,
                u32(b, 0),
                u32(b, 4),
                u64(b, 8),
                u64(b, 16),
                u64(b, 24),
                u64(b, 32),
                u32(b, 40),
                u32(b, 44),
                u64(b, 48),
                u64(b, 56),
                true)

        /** Rejects overlapping file ranges among sections that occupy file data. */
        private fun ensureNonOverlapping(ranges: List<Range>) {
            val sorted =
                ranges
                    .filter { it.end > it.start }
                    .sortedWith(compareBy<Range> { it.start }.thenBy { it.end })
            var previous: Range? = null
            for (range in sorted) {
                if (previous != null && range.start < previous.end) fail()
                previous = range
            }
        }
    }
}
