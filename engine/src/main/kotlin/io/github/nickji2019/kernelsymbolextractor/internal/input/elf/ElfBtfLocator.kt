/*
 * Finds a validated BTF section in an ELF file and reports absent or malformed sections
 * distinctly.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfData
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.SECTION_BYTES
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.Section
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.inside
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.section
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.unsignedByte
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.unsignedInt
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec.unsignedShort
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Locates one ordinary BTF section; BTF contents remain owned by ArtifactResolver. */
internal object ElfBtfLocator {
    private const val SHN_LORESERVE = 0xff00
    private const val SHN_XINDEX = 0xffff
    private const val PN_XNUM = 0xffff

    /** Represents ELF BTF lookup as absent, invalid, or a located section. */
    sealed interface Result {
        /** Indicates that the ELF file has no BTF section. */
        data object Absent : Result

        /** Carries the failure state and reason when ELF BTF lookup cannot validate the section. */
        data class Invalid(val state: SourceState, val reason: String) : Result

        /** Carries the BTF section's file offset, size, and byte order. */
        data class Ready(val offset: Long, val size: Long, val endianness: Endianness) : Result
    }

    private val corrupt = Result.Invalid(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
    private val unsupported =
        Result.Invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
    private val sectionUnsupported =
        Result.Invalid(SourceState.FORMAT_UNSUPPORTED, "btf.section_unsupported")
    private val limit = Result.Invalid(SourceState.LIMIT_EXCEEDED, "limit.exceeded")

    /** Locates and validates a BTF section using the ELF prefix and requested target. */
    fun locate(
        source: SourceReader,
        prefix: ByteBuffer,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): Result {
        if (prefix.remaining() < 64) return corrupt
        val elfClass = unsignedByte(prefix, 4)
        val encoding = unsignedByte(prefix, 5)
        val identVersion = unsignedByte(prefix, 6)
        if (elfClass != 2 || encoding !in 1..2 || identVersion != 1) return unsupported
        val order = if (encoding == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val header = prefix.duplicate().order(order)
        val type = unsignedShort(header, 16)
        val machine = unsignedShort(header, 18)
        if (type !in 2..3 ||
            machine != 183 ||
            unsignedInt(header, 20) != 1L ||
            unsignedInt(header, 48) != 0L)
            return unsupported
        if (unsignedShort(header, 52) != 64) return corrupt
        val endianness = if (encoding == 1) Endianness.LITTLE else Endianness.BIG
        if ((target == BtfTarget.AARCH64_LE) != (encoding == 1))
            return Result.Invalid(SourceState.TARGET_MISMATCH, "btf.target_mismatch")

        val sectionOffset = header.getLong(40)
        val entrySize = unsignedShort(header, 58)
        val encodedCount = unsignedShort(header, 60)
        val encodedNameIndex = unsignedShort(header, 62)
        val encodedProgramCount = unsignedShort(header, 56)
        if (sectionOffset == 0L && encodedCount == 0) {
            if (encodedNameIndex != 0 || encodedProgramCount == PN_XNUM) return corrupt
            return Result.Absent
        }
        if (sectionOffset <= 0) return corrupt
        if (entrySize != SECTION_BYTES) return unsupported
        if (!inside(sectionOffset, SECTION_BYTES.toLong(), source.size)) return corrupt
        val first =
            section(source.readFully(sectionOffset, SECTION_BYTES).asReadOnlyBuffer(), 0, order)
        if (first.name != 0L ||
            first.type != 0L ||
            first.flags != 0L ||
            first.address != 0L ||
            first.offset != 0L ||
            first.alignment != 0L ||
            first.entrySize != 0L)
            return corrupt

        val count: Long =
            if (encodedCount == 0) {
                if (first.size < SHN_LORESERVE) return corrupt
                first.size
            } else {
                if (encodedCount >= SHN_LORESERVE || first.size != 0L) return corrupt
                encodedCount.toLong()
            }
        if (count > Int.MAX_VALUE.toLong() / SECTION_BYTES) return limit
        if (count < 1 || !inside(sectionOffset, count * SECTION_BYTES, source.size)) return corrupt

        val nameIndex: Long =
            if (encodedNameIndex == SHN_XINDEX) {
                if (first.link < SHN_LORESERVE || first.link >= count) return corrupt
                first.link
            } else {
                if (encodedNameIndex >= SHN_LORESERVE || first.link != 0L) return corrupt
                encodedNameIndex.toLong()
            }
        if ((encodedProgramCount == PN_XNUM && first.info < PN_XNUM) ||
            (encodedProgramCount != PN_XNUM && first.info != 0L))
            return corrupt
        if (nameIndex >= count) return corrupt
        if (nameIndex == 0L) return unsupported

        val table = readBytes(source, sectionOffset, (count * SECTION_BYTES).toInt(), checkpoint)
        val sectionTable = ByteBuffer.wrap(table).order(order)
        val nameSection = section(sectionTable, nameIndex.toInt(), order)
        if (nameSection.type != 3L) return unsupported
        if ((nameSection.flags and 0x800L) != 0L) return unsupported
        if (!inside(nameSection.offset, nameSection.size, source.size)) return corrupt
        if (nameSection.size > Int.MAX_VALUE.toLong()) return limit

        val names =
            if (nameSection.size == 0L) ByteArray(0)
            else readBytes(source, nameSection.offset, nameSection.size.toInt(), checkpoint)
        if (names.isNotEmpty() && (names[0].toInt() != 0 || names.last().toInt() != 0))
            return corrupt
        var found: Section? = null
        for (index in 0 until count.toInt()) {
            checkpoint.check()
            val candidate = section(sectionTable, index, order)
            if (names.isEmpty()) {
                if (candidate.name != 0L) return corrupt
                continue
            }
            if (candidate.name >= names.size || candidate.name < 0L) return corrupt
            if (!isBtfName(names, candidate.name.toInt())) continue
            if (found != null) return Result.Invalid(SourceState.BTF_AMBIGUOUS, "btf.ambiguous")
            found = candidate
        }
        val btf = found ?: return Result.Absent
        if (btf.type != 1L || (btf.flags and 0x800L) != 0L) return sectionUnsupported
        if (!inside(btf.offset, btf.size, source.size)) return corrupt
        if (btf.size > BtfData.MAX_BYTES) return limit
        if (btf.size == 0L) return Result.Invalid(SourceState.BTF_CORRUPT, "btf.malformed")
        return Result.Ready(btf.offset, btf.size, endianness)
    }

    /** The streaming route reads section headers and names on demand. */
    fun locateStreaming(
        source: SourceReader,
        prefix: ByteBuffer,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): Result {
        if (prefix.remaining() < 64) return corrupt
        val elfClass = unsignedByte(prefix, 4)
        val encoding = unsignedByte(prefix, 5)
        if (elfClass != 2 || encoding !in 1..2 || unsignedByte(prefix, 6) != 1) return unsupported
        val order = if (encoding == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val header = prefix.duplicate().order(order)
        if (unsignedShort(header, 16) !in 2..3 ||
            unsignedShort(header, 18) != 183 ||
            unsignedInt(header, 20) != 1L ||
            unsignedInt(header, 48) != 0L)
            return unsupported
        if (unsignedShort(header, 52) != 64) return corrupt
        val endianness = if (encoding == 1) Endianness.LITTLE else Endianness.BIG
        if ((target == BtfTarget.AARCH64_LE) != (encoding == 1))
            return Result.Invalid(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
        val sectionOffset = header.getLong(40)
        val encodedCount = unsignedShort(header, 60)
        val encodedNameIndex = unsignedShort(header, 62)
        val encodedProgramCount = unsignedShort(header, 56)
        if (sectionOffset == 0L && encodedCount == 0) {
            if (encodedNameIndex != 0 || encodedProgramCount == PN_XNUM) return corrupt
            return Result.Absent
        }
        if (sectionOffset <= 0) return corrupt
        if (unsignedShort(header, 58) != SECTION_BYTES) return unsupported
        /** Decodes the indexed section header when its location is valid. */
        fun sectionAt(index: Long): Section? {
            if (index < 0 || index > (Long.MAX_VALUE - sectionOffset) / SECTION_BYTES) return null
            val offset = sectionOffset + index * SECTION_BYTES
            if (!inside(offset, SECTION_BYTES.toLong(), source.size)) return null
            checkpoint.check()
            return section(source.readFully(offset, SECTION_BYTES).asReadOnlyBuffer(), 0, order)
        }

        val first = sectionAt(0) ?: return corrupt
        if (first.name != 0L ||
            first.type != 0L ||
            first.flags != 0L ||
            first.address != 0L ||
            first.offset != 0L ||
            first.alignment != 0L ||
            first.entrySize != 0L)
            return corrupt
        val count =
            if (encodedCount == 0) {
                if (first.size < SHN_LORESERVE) return corrupt
                first.size
            } else {
                if (encodedCount >= SHN_LORESERVE || first.size != 0L) return corrupt
                encodedCount.toLong()
            }
        if (count < 1 || count > (source.size - sectionOffset) / SECTION_BYTES) return corrupt
        val nameIndex =
            if (encodedNameIndex == SHN_XINDEX) {
                if (first.link < SHN_LORESERVE || first.link >= count) return corrupt
                first.link
            } else {
                if (encodedNameIndex >= SHN_LORESERVE || first.link != 0L) return corrupt
                encodedNameIndex.toLong()
            }
        if ((encodedProgramCount == PN_XNUM && first.info < PN_XNUM) ||
            (encodedProgramCount != PN_XNUM && first.info != 0L))
            return corrupt
        if (nameIndex >= count) return corrupt
        if (nameIndex == 0L) return unsupported
        val names = sectionAt(nameIndex) ?: return corrupt
        if (names.type != 3L || (names.flags and 0x800L) != 0L) return unsupported
        if (!inside(names.offset, names.size, source.size)) return corrupt
        if (names.size > 0L &&
            (source.readFully(names.offset, 1).asReadOnlyBuffer().get(0).toInt() != 0 ||
                source
                    .readFully(names.offset + names.size - 1, 1)
                    .asReadOnlyBuffer()
                    .get(0)
                    .toInt() != 0))
            return corrupt
        var found: Section? = null
        var index = 0L
        while (index < count) {
            val candidate = sectionAt(index) ?: return corrupt
            if (names.size == 0L) {
                if (candidate.name != 0L) return corrupt
            } else {
                if (candidate.name < 0L || candidate.name >= names.size) return corrupt
                if (candidate.name <= names.size - 5) {
                    val bytes =
                        source.readFully(names.offset + candidate.name, 5).asReadOnlyBuffer()
                    if (bytes.get(0) == '.'.code.toByte() &&
                        bytes.get(1) == 'B'.code.toByte() &&
                        bytes.get(2) == 'T'.code.toByte() &&
                        bytes.get(3) == 'F'.code.toByte() &&
                        bytes.get(4).toInt() == 0) {
                        if (found != null)
                            return Result.Invalid(SourceState.BTF_AMBIGUOUS, "btf.ambiguous")
                        found = candidate
                    }
                }
            }
            index++
        }
        val btf = found ?: return Result.Absent
        if (btf.type != 1L || (btf.flags and 0x800L) != 0L) return sectionUnsupported
        if (!inside(btf.offset, btf.size, source.size)) return corrupt
        if (btf.size == 0L) return Result.Invalid(SourceState.BTF_CORRUPT, "btf.malformed")
        return Result.Ready(btf.offset, btf.size, endianness)
    }

    /** Reads a bounded byte range from a source with cancellation checks. */
    internal fun readBytes(
        source: SourceReader,
        offset: Long,
        length: Int,
        checkpoint: OperationCheckpoint
    ): ByteArray {
        val result = ByteArray(length)
        var cursor = 0
        while (cursor < length) {
            checkpoint.check()
            val chunk = minOf(ByteChunk.MAX_BYTES, length - cursor)
            source.readFully(offset + cursor, chunk).asReadOnlyBuffer().get(result, cursor, chunk)
            cursor += chunk
        }
        return result
    }

    /** Checks whether a section-name string is exactly the `.BTF` name. */
    private fun isBtfName(names: ByteArray, start: Int): Boolean =
        start <= names.size - 5 &&
            names[start] == '.'.code.toByte() &&
            names[start + 1] == 'B'.code.toByte() &&
            names[start + 2] == 'T'.code.toByte() &&
            names[start + 3] == 'F'.code.toByte() &&
            names[start + 4].toInt() == 0
}
