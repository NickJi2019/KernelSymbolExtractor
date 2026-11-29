package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ElfBtfLocator
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Reads the ordinary ELF64 AArch64 .symtab without trusting section names. */
internal object ElfSymbolParser {
    private const val EAGER_MAX_SECTIONS = 65_536L
    private const val EAGER_MAX_SYMBOLS = 1_000_000L
    private const val EAGER_MAX_STRINGS = 64L * 1024 * 1024
    private const val EAGER_MAX_NAME = 4096
    private const val SYMBOLS_PER_BLOCK = 2730
    private const val SHF_COMPRESSED = 0x800L
    private const val SHF_ALLOC = 0x2L

    fun parse(source: SourceReader, wanted: Set<String>, checkpoint: OperationCheckpoint): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data = walk(source, checkpoint, streaming = false) { entry ->
            if (entry.name in wanted || entry.name == "_text") entries += entry
        }
        return if (data.state == SourceState.READY) data.copy(entries = entries) else data
    }

    fun walk(source: SourceReader, checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit): SymbolSourceData =
        walk(source, checkpoint, false, accept)

    fun walkStreaming(source: SourceReader, checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit): SymbolSourceData =
        walk(source, checkpoint, true, accept)

    private fun walk(source: SourceReader, checkpoint: OperationCheckpoint,
        streaming: Boolean = true,
        accept: (SymbolEntry) -> Unit): SymbolSourceData {
        try {
        val kind = SourceKind.ELF_VMLINUX
        val space = AddressSpace.STATIC_VIRTUAL
        if (source.size == 0L) return SymbolSourceData(SourceState.EMPTY, "input.empty",
            DetectedFormat.UNKNOWN, 0, kind, space)
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        if (prefix.remaining() < 4 || prefix.get(0) != 0x7f.toByte() ||
            prefix.get(1) != 'E'.code.toByte() || prefix.get(2) != 'L'.code.toByte() ||
            prefix.get(3) != 'F'.code.toByte())
            return SymbolSourceData(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported",
                DetectedFormat.UNKNOWN, source.size, kind, space)
        fun result(state: SourceState, reason: String, entries: List<SymbolEntry> = emptyList()) =
            SymbolSourceData(state, reason, DetectedFormat.ELF, source.size, kind, space, entries)
        if (prefix.remaining() < 64) return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
        val encoding = ElfBtfLocator.unsignedByte(prefix, 5)
        if (ElfBtfLocator.unsignedByte(prefix, 4) != 2 || encoding !in 1..2 ||
            ElfBtfLocator.unsignedByte(prefix, 6) != 1)
            return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        val order = if (encoding == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val header = prefix.duplicate().order(order)
        if (ElfBtfLocator.unsignedShort(header, 16) !in 2..3 ||
            ElfBtfLocator.unsignedShort(header, 18) != 183 ||
            ElfBtfLocator.unsignedInt(header, 20) != 1L ||
            ElfBtfLocator.unsignedInt(header, 48) != 0L)
            return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        if (ElfBtfLocator.unsignedShort(header, 52) != 64)
            return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
        val sectionOffset = header.getLong(40)
        val entrySize = ElfBtfLocator.unsignedShort(header, 58)
        val encodedCount = ElfBtfLocator.unsignedShort(header, 60)
        if (sectionOffset == 0L && encodedCount == 0)
            return result(SourceState.SYMBOL_ABSENT, "symbol.no_table")
        if (sectionOffset <= 0 || !ElfBtfLocator.inside(sectionOffset, 64, source.size))
            return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
        if (entrySize != ElfBtfLocator.SECTION_BYTES)
            return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_section_unsupported")
        val first = ElfBtfLocator.section(source.readFully(sectionOffset, 64).asReadOnlyBuffer(),
            0, order)
        if (first.name != 0L || first.type != 0L || first.flags != 0L ||
            first.address != 0L || first.offset != 0L || first.alignment != 0L ||
            first.entrySize != 0L)
            return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
        val count = if (encodedCount == 0) first.size else encodedCount.toLong()
        if (!streaming && count > EAGER_MAX_SECTIONS)
            return result(SourceState.LIMIT_EXCEEDED, "symbol.elf_section_limit")
        if (count < 1 || (encodedCount == 0 && count < 0xff00) ||
            (encodedCount != 0 && first.size != 0L) ||
            count > (source.size - sectionOffset) / 64L)
            return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
        fun sectionAt(index: Long): ElfBtfLocator.Section {
            checkpoint.check()
            return ElfBtfLocator.section(source.readFully(sectionOffset + index * 64L,
                64).asReadOnlyBuffer(), 0, order)
        }
        var symtabIndex = -1L
        var symtab: ElfBtfLocator.Section? = null
        var sectionCursor = 1L
        while (sectionCursor < count) {
            val candidate = sectionAt(sectionCursor)
            if (candidate.type == 2L) {
                if (symtab != null) return result(SourceState.SYMBOL_AMBIGUOUS, "symbol.ambiguous")
                symtab = candidate
                symtabIndex = sectionCursor
            }
            sectionCursor++
        }
        if (symtab == null) return result(SourceState.SYMBOL_ABSENT, "symbol.no_table")
        val selected = symtab
        if (selected.flags and SHF_COMPRESSED != 0L)
            return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_compressed_unsupported")
        if (selected.entrySize != 24L || selected.size < 24L || selected.size % 24L != 0L ||
            !ElfBtfLocator.inside(selected.offset, selected.size, source.size) ||
            selected.link <= 0 || selected.link >= count)
            return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
        val symbolCount = selected.size / 24L
        if (!streaming && symbolCount > EAGER_MAX_SYMBOLS)
            return result(SourceState.LIMIT_EXCEEDED, "symbol.elf_symbol_limit")
        val strtab = sectionAt(selected.link)
        if (strtab.type != 3L || !ElfBtfLocator.inside(strtab.offset, strtab.size, source.size) ||
            strtab.size < 1L)
            return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
        if (strtab.flags and SHF_COMPRESSED != 0L)
            return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_compressed_unsupported")
        if (!streaming && strtab.size > EAGER_MAX_STRINGS)
            return result(SourceState.LIMIT_EXCEEDED, "symbol.elf_string_limit")
        if (source.readFully(strtab.offset, 1).asReadOnlyBuffer().get(0) != 0.toByte())
            return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
        if ((0 until 24).any {
                source.readFully(selected.offset + it, 1).asReadOnlyBuffer().get(0) != 0.toByte()
            })
            return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
        val nameIndex = ElfBtfLocator.unsignedShort(header, 62)
        val sectionNames = if (nameIndex > 0 && nameIndex.toLong() < count) {
            val names = sectionAt(nameIndex.toLong())
            if (names.type == 3L && names.flags and SHF_COMPRESSED == 0L &&
                ElfBtfLocator.inside(names.offset, names.size, source.size)) names else null
        } else null
        var cachedTargetIndex = -1
        var cachedTargetSection: ElfBtfLocator.Section? = null
        var cachedSectionIndex = -1
        var cachedSectionName: String? = null
        var blockStart = -1L
        var symbolBlock = ByteBuffer.allocate(0)
        for (index in 1L until symbolCount) {
            checkpoint.check()
            val base = index * 24L
            val start = index / SYMBOLS_PER_BLOCK * SYMBOLS_PER_BLOCK
            if (start != blockStart) {
                val entries = minOf(SYMBOLS_PER_BLOCK.toLong(), symbolCount - start).toInt()
                symbolBlock = source.readFully(selected.offset + start * 24L,
                    entries * 24).asReadOnlyBuffer().order(order)
                blockStart = start
            }
            val table = symbolBlock.duplicate().order(order)
            table.position(((index - blockStart) * 24L).toInt())
            table.limit(table.position() + 24)
            val entry = table.slice().order(order)
            val nameOffset = ElfBtfLocator.unsignedInt(entry, 0)
            val info = ElfBtfLocator.unsignedByte(entry, 4)
            val type = info and 0xf
            val binding = info ushr 4
            val sectionIndex = ElfBtfLocator.unsignedShort(entry, 6)
            val address = entry.getLong(8)
            val size = entry.getLong(16)
            if (sectionIndex == 0xffff) {
                var associated: ElfBtfLocator.Section? = null
                var associatedIndex = 1L
                while (associatedIndex < count && associated == null) {
                    val candidate = sectionAt(associatedIndex)
                    if (candidate.type == 18L && candidate.link == symtabIndex)
                        associated = candidate
                    associatedIndex++
                }
                if (associated == null || associated.entrySize != 4L ||
                    associated.size != symbolCount * 4L ||
                    !ElfBtfLocator.inside(associated.offset, associated.size, source.size))
                    return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
                return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_extended_index_unsupported")
            }
            if (sectionIndex in 0xff00..0xffef || sectionIndex in 0xfff3..0xfffe ||
                (sectionIndex !in setOf(0, 0xfff1, 0xfff2) && sectionIndex.toLong() >= count))
                return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (nameOffset == 0L) continue
            if (nameOffset >= strtab.size) return result(SourceState.SOURCE_CORRUPT,
                "symbol.elf_corrupt")
            val name = readName(source, strtab.offset, strtab.size, nameOffset, checkpoint,
                streaming)
                ?: return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (name.isEmpty() || name.any { it.isISOControl() })
                return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (sectionIndex == 0) continue
            val targetSection = if (sectionIndex.toLong() < count) {
                if (cachedTargetIndex != sectionIndex) {
                    cachedTargetSection = sectionAt(sectionIndex.toLong())
                    cachedTargetIndex = sectionIndex
                }
                cachedTargetSection
            } else null
            if (targetSection != null && targetSection.flags and SHF_ALLOC == 0L) continue
            val sectionName = if (targetSection != null && sectionNames != null) {
                if (cachedSectionIndex != sectionIndex) {
                    cachedSectionName = readName(source, sectionNames.offset, sectionNames.size,
                        targetSection.name, checkpoint, streaming)
                    cachedSectionIndex = sectionIndex
                }
                cachedSectionName
            } else null
            val category = when {
                sectionIndex == 0xfff1 -> SymbolCategory.ABSOLUTE
                sectionName == ".data..percpu" || sectionName?.startsWith(".data..percpu.") == true ->
                    SymbolCategory.PERCPU
                type == 2 -> SymbolCategory.FUNCTION
                type == 1 -> SymbolCategory.DATA
                type == 0 -> SymbolCategory.UNKNOWN
                else -> SymbolCategory.OTHER
            }
            accept(SymbolEntry(name, address, '?', EvidenceLocation.ArtifactByteRange(
                UInt64.fromBits(selected.offset + base), UInt64.fromBits(24)),
                absolute = category == SymbolCategory.ABSOLUTE || category == SymbolCategory.PERCPU,
                category = category, binding = binding.toString(), section = sectionName,
                size = size, rawType = null, elfType = type, elfSectionIndex = sectionIndex))
        }
        return result(SourceState.READY, "symbol.ready")
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }

    private fun readName(source: SourceReader, base: Long, size: Long,
        offset: Long, checkpoint: OperationCheckpoint, streaming: Boolean): String? {
        if (offset < 0 || offset >= size) return null
        val bytes = java.io.ByteArrayOutputStream()
        var cursor = offset
        while (cursor < size) {
            checkpoint.check()
            if (!streaming && bytes.size() > EAGER_MAX_NAME)
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.elf_name_limit")
            val length = minOf(256L, size - cursor).toInt()
            val block = source.readFully(base + cursor, length).asReadOnlyBuffer()
            for (index in 0 until length) {
                val byte = block.get(index)
                if (byte == 0.toByte()) {
                    return try {
                        StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
                    } catch (_: CharacterCodingException) { null }
                }
                if (bytes.size() == Int.MAX_VALUE) throw SymbolProblem(
                    SourceState.LIMIT_EXCEEDED, "symbol.elf_name_unrepresentable")
                bytes.write(byte.toInt())
                if (!streaming && bytes.size() > EAGER_MAX_NAME)
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.elf_name_limit")
            }
            cursor += length
        }
        return null
    }
}
