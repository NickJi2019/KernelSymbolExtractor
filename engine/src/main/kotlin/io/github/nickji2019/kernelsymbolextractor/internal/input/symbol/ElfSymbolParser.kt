/*
 * Walks ELF symbol table records and supplies parsed symbol entries to the consumer.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory
import io.github.nickji2019.kernelsymbolextractor.internal.format.elf.ElfSectionCodec
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfSymbolCompanion
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfSymbolSpan
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    /** Collects only requested names from the ELF symbol walk into a SymbolSourceData result. */
    fun parse(
        source: SourceReader,
        wanted: Set<String>,
        checkpoint: OperationCheckpoint
    ): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data =
            walk(source, checkpoint, streaming = false) { entry ->
                if (entry.name in wanted || entry.name == "_text") entries += entry
            }
        return if (data.state == SourceState.READY) data.copy(entries = entries) else data
    }

    /** Walks ELF symbol entries and calls the consumer for each accepted row. */
    fun walk(
        source: SourceReader,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData = walk(source, checkpoint, false, accept)

    /** Walks ELF symbol entries without eager section, symbol, or string-table size caps. */
    fun walkStreaming(
        source: SourceReader,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData = walk(source, checkpoint, true, accept)

    /** Walks the already selected table and only its frozen companion sections. */
    fun walkPrepared(
        source: SourceReader,
        table: ElfSymbolTable,
        support: ElfSymbolCompanion,
        borrow: PreparedResourcesAccess.CallBorrow,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData {
        val kind = SourceKind.ELF_VMLINUX
        val space = AddressSpace.STATIC_VIRTUAL
        val directory = support.directory
        /** Builds an ELF source result using the supplied state and reason. */
        fun result(state: SourceState, reason: String) =
            SymbolSourceData(state, reason, DetectedFormat.ELF, source.size, kind, space)
        try {
            checkpoint.check()
            if (source.size == 0L) return result(SourceState.EMPTY, "input.empty")
            val selectedIndex = table.sectionIndex()
            if (selectedIndex !in directory.indices)
                return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            val selected = directory[selectedIndex]
            val strings = support.stringTable
            if (selected.type != 2L ||
                selected.flags and SHF_COMPRESSED != 0L ||
                selected.entrySize != 24L ||
                selected.size < 24L ||
                selected.size % 24L != 0L ||
                !selected.validRange ||
                selected.size != source.size ||
                strings.type != 3L ||
                strings.flags and SHF_COMPRESSED != 0L ||
                !strings.validRange ||
                strings.size < 1L ||
                strings.index.toLong() != selected.link)
                return result(
                    if (selected.flags and SHF_COMPRESSED != 0L ||
                        strings.flags and SHF_COMPRESSED != 0L)
                        SourceState.FORMAT_UNSUPPORTED
                    else SourceState.SOURCE_CORRUPT,
                    if (selected.flags and SHF_COMPRESSED != 0L ||
                        strings.flags and SHF_COMPRESSED != 0L)
                        "symbol.elf_compressed_unsupported"
                    else "symbol.elf_corrupt")
            val order =
                if (table.endianness() == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN
                else ByteOrder.BIG_ENDIAN
            val stringReader = companionReader(table, strings, borrow, checkpoint)
            val names =
                support.sectionNameTable
                    ?.takeIf { it.type == 3L && it.validRange && it.flags and SHF_COMPRESSED == 0L }
                    ?.let { companionReader(table, it, borrow, checkpoint) }
            val symbolCount = selected.size / 24L
            var cachedTargetIndex = -1
            var cachedTarget: SectionDescriptor? = null
            var cachedSectionIndex = -1
            var cachedSectionName: String? = null
            val interpreter =
                RecordInterpreter(
                    directory.size.toLong(),
                    strings.size,
                    extendedIndexValid = {
                        val companion =
                            support.sectionIndexTables.firstOrNull {
                                it.link == selectedIndex.toLong()
                            }
                        companion != null &&
                            companion.entrySize == 4L &&
                            companion.size == symbolCount * 4L &&
                            companion.validRange
                    },
                    readSymbolName = { nameOffset ->
                        readName(stringReader, 0, strings.size, nameOffset, checkpoint, true)
                    },
                    sectionAt = { sectionIndex ->
                        if (cachedTargetIndex != sectionIndex) {
                            val span = directory[sectionIndex]
                            cachedTarget =
                                SectionDescriptor(
                                    sectionIndex, span.type, span.flags, span.nameOffset)
                            cachedTargetIndex = sectionIndex
                        }
                        cachedTarget
                    },
                    sectionName = { section ->
                        if (names == null) null
                        else {
                            if (cachedSectionIndex != section.index) {
                                cachedSectionName =
                                    readName(
                                        names, 0, names.size, section.nameOffset, checkpoint, true)
                                cachedSectionIndex = section.index
                            }
                            cachedSectionName
                        }
                    })
            var blockStart = -1L
            var symbolBlock = ByteBuffer.allocate(0)
            for (index in 1L until symbolCount) {
                checkpoint.check()
                val base = Math.multiplyExact(index, 24L)
                val start = 1L + (index - 1L) / SYMBOLS_PER_BLOCK * SYMBOLS_PER_BLOCK
                if (start != blockStart) {
                    val entries = minOf(SYMBOLS_PER_BLOCK.toLong(), symbolCount - start).toInt()
                    symbolBlock =
                        source.readFully(start * 24L, entries * 24).asReadOnlyBuffer().order(order)
                    blockStart = start
                }
                val tableBytes = symbolBlock.duplicate().order(order)
                tableBytes.position(((index - blockStart) * 24L).toInt())
                tableBytes.limit(tableBytes.position() + 24)
                val entry = tableBytes.slice().order(order)
                val record = decodeRecord(entry)
                when (val interpreted =
                    interpreter.interpret(
                        record,
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(base), UInt64.fromBits(24)))) {
                    RowResult.Skip -> continue
                    is RowResult.Invalid -> return result(interpreted.state, interpreted.reason)
                    is RowResult.Entry -> accept(interpreted.value)
                }
            }
            return result(SourceState.READY, "symbol.ready")
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }

    /** Creates a reader for one ELF companion symbol span using the admitted resource borrow. */
    private fun companionReader(
        table: ElfSymbolTable,
        span: ElfSymbolSpan,
        borrow: PreparedResourcesAccess.CallBorrow,
        checkpoint: OperationCheckpoint
    ): SourceReader =
        SourceReader.fromPreparedElfCompanion(borrow, table, span.index, span.size, checkpoint)

    /**
     * Validates the ELF64 ARM64 header and section table, then interprets the selected symbol table
     * rows.
     */
    private fun walk(
        source: SourceReader,
        checkpoint: OperationCheckpoint,
        streaming: Boolean = true,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData {
        try {
            val kind = SourceKind.ELF_VMLINUX
            val space = AddressSpace.STATIC_VIRTUAL
            if (source.size == 0L)
                return SymbolSourceData(
                    SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN, 0, kind, space)
            val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
            if (prefix.remaining() < 4 ||
                prefix.get(0) != 0x7f.toByte() ||
                prefix.get(1) != 'E'.code.toByte() ||
                prefix.get(2) != 'L'.code.toByte() ||
                prefix.get(3) != 'F'.code.toByte())
                return SymbolSourceData(
                    SourceState.FORMAT_UNSUPPORTED,
                    "input.format_unsupported",
                    DetectedFormat.UNKNOWN,
                    source.size,
                    kind,
                    space)
            /** Builds an ELF source result with the supplied entries and terminal state. */
            fun result(
                state: SourceState,
                reason: String,
                entries: List<SymbolEntry> = emptyList()
            ) =
                SymbolSourceData(
                    state, reason, DetectedFormat.ELF, source.size, kind, space, entries)
            if (prefix.remaining() < 64)
                return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            val encoding = ElfSectionCodec.unsignedByte(prefix, 5)
            if (ElfSectionCodec.unsignedByte(prefix, 4) != 2 ||
                encoding !in 1..2 ||
                ElfSectionCodec.unsignedByte(prefix, 6) != 1)
                return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val order = if (encoding == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val header = prefix.duplicate().order(order)
            if (ElfSectionCodec.unsignedShort(header, 16) !in 2..3 ||
                ElfSectionCodec.unsignedShort(header, 18) != 183 ||
                ElfSectionCodec.unsignedInt(header, 20) != 1L ||
                ElfSectionCodec.unsignedInt(header, 48) != 0L)
                return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            if (ElfSectionCodec.unsignedShort(header, 52) != 64)
                return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            val sectionOffset = header.getLong(40)
            val entrySize = ElfSectionCodec.unsignedShort(header, 58)
            val encodedCount = ElfSectionCodec.unsignedShort(header, 60)
            if (sectionOffset == 0L && encodedCount == 0)
                return result(SourceState.SYMBOL_ABSENT, "symbol.no_table")
            if (sectionOffset <= 0 || !ElfSectionCodec.inside(sectionOffset, 64, source.size))
                return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            if (entrySize != ElfSectionCodec.SECTION_BYTES)
                return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_section_unsupported")
            val first =
                ElfSectionCodec.section(
                    source.readFully(sectionOffset, 64).asReadOnlyBuffer(), 0, order)
            if (first.name != 0L ||
                first.type != 0L ||
                first.flags != 0L ||
                first.address != 0L ||
                first.offset != 0L ||
                first.alignment != 0L ||
                first.entrySize != 0L)
                return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            val count = if (encodedCount == 0) first.size else encodedCount.toLong()
            if (!streaming && count > EAGER_MAX_SECTIONS)
                return result(SourceState.LIMIT_EXCEEDED, "symbol.elf_section_limit")
            if (count < 1 ||
                (encodedCount == 0 && count < 0xff00) ||
                (encodedCount != 0 && first.size != 0L) ||
                count > (source.size - sectionOffset) / 64L)
                return result(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            /**
             * Reads one ELF section header at its table index after checking the operation
             * checkpoint.
             */
            fun sectionAt(index: Long): ElfSectionCodec.Section {
                checkpoint.check()
                return ElfSectionCodec.section(
                    source.readFully(sectionOffset + index * 64L, 64).asReadOnlyBuffer(), 0, order)
            }

            var symtabIndex = -1L
            var symtab: ElfSectionCodec.Section? = null
            var sectionCursor = 1L
            while (sectionCursor < count) {
                val candidate = sectionAt(sectionCursor)
                if (candidate.type == 2L) {
                    if (symtab != null)
                        return result(SourceState.SYMBOL_AMBIGUOUS, "symbol.ambiguous")
                    symtab = candidate
                    symtabIndex = sectionCursor
                }
                sectionCursor++
            }
            if (symtab == null) return result(SourceState.SYMBOL_ABSENT, "symbol.no_table")
            val selected = symtab
            if (selected.flags and SHF_COMPRESSED != 0L)
                return result(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_compressed_unsupported")
            if (selected.entrySize != 24L ||
                selected.size < 24L ||
                selected.size % 24L != 0L ||
                !ElfSectionCodec.inside(selected.offset, selected.size, source.size) ||
                selected.link <= 0 ||
                selected.link >= count)
                return result(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            val symbolCount = selected.size / 24L
            if (!streaming && symbolCount > EAGER_MAX_SYMBOLS)
                return result(SourceState.LIMIT_EXCEEDED, "symbol.elf_symbol_limit")
            val strtab = sectionAt(selected.link)
            if (strtab.type != 3L ||
                !ElfSectionCodec.inside(strtab.offset, strtab.size, source.size) ||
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
            val nameIndex = ElfSectionCodec.unsignedShort(header, 62)
            val sectionNames =
                if (nameIndex > 0 && nameIndex.toLong() < count) {
                    val names = sectionAt(nameIndex.toLong())
                    if (names.type == 3L &&
                        names.flags and SHF_COMPRESSED == 0L &&
                        ElfSectionCodec.inside(names.offset, names.size, source.size))
                        names
                    else null
                } else null
            var cachedTargetIndex = -1
            var cachedTargetSection: SectionDescriptor? = null
            var cachedSectionIndex = -1
            var cachedSectionName: String? = null
            val interpreter =
                RecordInterpreter(
                    count,
                    strtab.size,
                    extendedIndexValid = {
                        var associated: ElfSectionCodec.Section? = null
                        var associatedIndex = 1L
                        while (associatedIndex < count && associated == null) {
                            val candidate = sectionAt(associatedIndex)
                            if (candidate.type == 18L && candidate.link == symtabIndex)
                                associated = candidate
                            associatedIndex++
                        }
                        associated != null &&
                            associated.entrySize == 4L &&
                            associated.size == symbolCount * 4L &&
                            ElfSectionCodec.inside(associated.offset, associated.size, source.size)
                    },
                    readSymbolName = { nameOffset ->
                        readName(
                            source, strtab.offset, strtab.size, nameOffset, checkpoint, streaming)
                    },
                    sectionAt = { sectionIndex ->
                        if (cachedTargetIndex != sectionIndex) {
                            val section = sectionAt(sectionIndex.toLong())
                            cachedTargetSection =
                                SectionDescriptor(
                                    sectionIndex, section.type, section.flags, section.name)
                            cachedTargetIndex = sectionIndex
                        }
                        cachedTargetSection
                    },
                    sectionName = { section ->
                        if (sectionNames == null) null
                        else {
                            if (cachedSectionIndex != section.index) {
                                cachedSectionName =
                                    readName(
                                        source,
                                        sectionNames.offset,
                                        sectionNames.size,
                                        section.nameOffset,
                                        checkpoint,
                                        streaming)
                                cachedSectionIndex = section.index
                            }
                            cachedSectionName
                        }
                    })
            var blockStart = -1L
            var symbolBlock = ByteBuffer.allocate(0)
            for (index in 1L until symbolCount) {
                checkpoint.check()
                val base = index * 24L
                val start = index / SYMBOLS_PER_BLOCK * SYMBOLS_PER_BLOCK
                if (start != blockStart) {
                    val entries = minOf(SYMBOLS_PER_BLOCK.toLong(), symbolCount - start).toInt()
                    symbolBlock =
                        source
                            .readFully(selected.offset + start * 24L, entries * 24)
                            .asReadOnlyBuffer()
                            .order(order)
                    blockStart = start
                }
                val table = symbolBlock.duplicate().order(order)
                table.position(((index - blockStart) * 24L).toInt())
                table.limit(table.position() + 24)
                val entry = table.slice().order(order)
                val record = decodeRecord(entry)
                when (val interpreted =
                    interpreter.interpret(
                        record,
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(selected.offset + base), UInt64.fromBits(24)))) {
                    RowResult.Skip -> continue
                    is RowResult.Invalid -> return result(interpreted.state, interpreted.reason)
                    is RowResult.Entry -> accept(interpreted.value)
                }
            }
            return result(SourceState.READY, "symbol.ready")
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }

    /**
     * Reads a NUL-terminated UTF-8 string from a bounded section, returning null for invalid
     * offsets or malformed text.
     */
    private fun readName(
        source: BoundedReader,
        base: Long,
        size: Long,
        offset: Long,
        checkpoint: OperationCheckpoint,
        streaming: Boolean
    ): String? {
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
                            .decode(ByteBuffer.wrap(bytes.toByteArray()))
                            .toString()
                    } catch (_: CharacterCodingException) {
                        null
                    }
                }
                if (bytes.size() == Int.MAX_VALUE)
                    throw SymbolProblem(
                        SourceState.LIMIT_EXCEEDED, "symbol.elf_name_unrepresentable")
                bytes.write(byte.toInt())
                if (!streaming && bytes.size() > EAGER_MAX_NAME)
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.elf_name_limit")
            }
            cursor += length
        }
        return null
    }

    /** Holds the decoded fields needed to interpret one ELF64 symbol-table row. */
    private data class ParsedRecord(
        val nameOffset: Long,
        val type: Int,
        val binding: Int,
        val sectionIndex: Int,
        val address: Long,
        val size: Long
    )

    /** Holds section metadata needed to classify a symbol and resolve its section name. */
    private data class SectionDescriptor(
        val index: Int,
        val type: Long,
        val flags: Long,
        val nameOffset: Long
    )

    /** Defines the row outcomes: skip, parsed entry, or invalid source with a reason. */
    private sealed interface RowResult {
        /** Marks a symbol row that is intentionally omitted from the output. */
        data object Skip : RowResult

        /** Carries a normalized symbol entry accepted from an ELF row. */
        data class Entry(val value: SymbolEntry) : RowResult

        /** Carries the state and reason that invalidate an ELF symbol row or table. */
        data class Invalid(val state: SourceState, val reason: String) : RowResult
    }

    /** Shared per-record name, section-index, allocation and SymbolEntry interpretation. */
    private class RecordInterpreter(
        private val sectionCount: Long,
        private val stringSize: Long,
        private val extendedIndexValid: () -> Boolean,
        private val readSymbolName: (Long) -> String?,
        private val sectionAt: (Int) -> SectionDescriptor?,
        private val sectionName: (SectionDescriptor) -> String?
    ) {

        /**
         * Validates a symbol’s section and name, skips non-allocated or undefined entries, and
         * creates normalized evidence for accepted rows.
         */
        fun interpret(record: ParsedRecord, location: EvidenceLocation): RowResult {
            val sectionIndex = record.sectionIndex
            if (sectionIndex == 0xffff) {
                return if (extendedIndexValid())
                    RowResult.Invalid(
                        SourceState.FORMAT_UNSUPPORTED, "symbol.elf_extended_index_unsupported")
                else RowResult.Invalid(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            }
            if (sectionIndex in 0xff00..0xffef ||
                sectionIndex in 0xfff3..0xfffe ||
                (sectionIndex !in setOf(0, 0xfff1, 0xfff2) &&
                    sectionIndex.toLong() >= sectionCount))
                return RowResult.Invalid(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (record.nameOffset == 0L) return RowResult.Skip
            if (record.nameOffset >= stringSize)
                return RowResult.Invalid(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            val name =
                readSymbolName(record.nameOffset)
                    ?: return RowResult.Invalid(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (name.isEmpty() || name.any { it.isISOControl() })
                return RowResult.Invalid(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
            if (sectionIndex == 0) return RowResult.Skip
            val target = if (sectionIndex.toLong() < sectionCount) sectionAt(sectionIndex) else null
            if (target != null && target.flags and SHF_ALLOC == 0L) return RowResult.Skip
            val resolvedName = target?.let(sectionName)
            val category = classifySection(sectionIndex, record.type, resolvedName)
            return RowResult.Entry(
                SymbolEntry(
                    name,
                    record.address,
                    '?',
                    location,
                    absolute =
                        category == SymbolCategory.ABSOLUTE || category == SymbolCategory.PERCPU,
                    category = category,
                    binding = record.binding.toString(),
                    section = resolvedName,
                    size = record.size,
                    rawType = null,
                    elfType = record.type,
                    elfSectionIndex = sectionIndex))
        }
    }

    /** Shared ELF symbol-record interpretation for the prepared and legacy directory walkers. */
    private fun decodeRecord(entry: ByteBuffer): ParsedRecord {
        val info = ElfSectionCodec.unsignedByte(entry, 4)
        return ParsedRecord(
            ElfSectionCodec.unsignedInt(entry, 0),
            info and 0xf,
            info ushr 4,
            ElfSectionCodec.unsignedShort(entry, 6),
            entry.getLong(8),
            entry.getLong(16))
    }

    /** Maps ELF section index, symbol type, and section name to the extractor’s symbol category. */
    private fun classifySection(
        sectionIndex: Int,
        type: Int,
        sectionName: String?
    ): SymbolCategory =
        when {
            sectionIndex == 0xfff1 -> SymbolCategory.ABSOLUTE
            sectionName == ".data..percpu" || sectionName?.startsWith(".data..percpu.") == true ->
                SymbolCategory.PERCPU

            type == 2 -> SymbolCategory.FUNCTION
            type == 1 -> SymbolCategory.DATA
            type == 0 -> SymbolCategory.UNKNOWN
            else -> SymbolCategory.OTHER
        }
}
