/*
 * Finds BTF and symbol-table resources in an ELF vmlinux image.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.elf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfEnvelope
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfResourceSpec.Type
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint

/**
 * Describes one resource extraction attempt from an ELF section, including its source range and
 * optional child index.
 */
internal data class ElfResourceAttemptSpec(
    val state: SourceState,
    val code: String,
    val offset: Long,
    val length: Long,
    val child: Int?,
    val type: Type? = null,
)

/** Describes a prepared resource backed by an ELF section and its relevant content sizes. */
internal data class ElfResourceSpec(
    val type: Type,
    val section: ElfSectionDirectory.Section,
    val name: String,
    val size: Long,
    val btfSize: Long = size,
    val support: ElfSymbolCompanion? = null,
) {
    /** Classifies ELF resources supported by the vmlinux preparation path. */
    enum class Type {
        BTF,
        SYMBOLS,
        DATA
    }
}

/** Stores the relevant metadata and source bounds for one ELF symbol-table section. */
internal data class ElfSymbolSpan(
    val index: Int,
    val nameOffset: Long,
    val name: String?,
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

/** Groups a symbol table with its string table and optional section-index support tables. */
internal data class ElfSymbolCompanion(
    val directory: List<ElfSymbolSpan>,
    val stringTable: ElfSymbolSpan,
    val sectionNameTable: ElfSymbolSpan?,
    val sectionIndexTables: List<ElfSymbolSpan>,
)

/** Returns ELF architecture metadata, resource attempts, and prepared resource specifications. */
internal data class ElfVmlinuxClassification(
    val endianness: Endianness,
    val machine: Int,
    val attempts: List<ElfResourceAttemptSpec>,
    val resources: List<ElfResourceSpec>,
)

/** Classifies validated ELF section views without decoding symbol/BTF facts. */
internal object ElfVmlinuxResourceClassifier {
    private const val SHT_PROGBITS = 1L
    private const val SHT_SYMTAB = 2L
    private const val SHT_STRTAB = 3L
    private const val SHT_NOBITS = 8L
    private const val SHT_SYMTAB_SHNDX = 18L
    private const val SHF_ALLOC = 2L
    private const val SHF_EXECINSTR = 4L
    private const val SHF_COMPRESSED = 0x800L

    /**
     * Classifies ELF sections and builds resource specifications for the requested vmlinux input.
     */
    fun classify(
        source: BoundedReader,
        checkpoint: OperationCheckpoint,
        maxSectionNameChars: Int = Int.MAX_VALUE,
        requested: Set<Type> = Type.entries.toSet()
    ): ElfVmlinuxClassification {
        require(maxSectionNameChars >= 0)
        val dir = ElfSectionDirectory.read(source, checkpoint)
        val attempts = ArrayList<ElfResourceAttemptSpec>()
        val views = ArrayList<ElfResourceSpec>()
        attempts +=
            ElfResourceAttemptSpec(SourceState.READY, "resource.ready", 0, dir.rootSize, null)

        val btfCandidates = ArrayList<ElfSectionDirectory.Section>()
        val symbolCandidates = ArrayList<ElfSectionDirectory.Section>()
        for (section in dir.sections) {
            if (section.index == 0) continue
            val symbol = Type.SYMBOLS in requested && section.type == SHT_SYMTAB
            if (!symbol && Type.BTF !in requested) continue
            // A section named .BTF cannot also supply symbols, even in a symbols-only request.
            if (dir.hasExactName(section, ".BTF", checkpoint)) {
                if (Type.BTF in requested) btfCandidates += section
            } else if (symbol) symbolCandidates += section
        }
        if (Type.BTF in requested && btfCandidates.isEmpty()) {
            val missingNames = dir.sections.isNotEmpty() && dir.nameTableIndex == null
            attempts +=
                ElfResourceAttemptSpec(
                    if (missingNames) SourceState.FORMAT_UNSUPPORTED else SourceState.BTF_ABSENT,
                    if (missingNames) "btf.section_unsupported" else "btf.no_table",
                    0, dir.rootSize, null, Type.BTF)
        }
        if (Type.SYMBOLS in requested && symbolCandidates.isEmpty())
            attempts +=
                ElfResourceAttemptSpec(
                    SourceState.SYMBOL_ABSENT, "symbol.no_table", 0, dir.rootSize, null, Type.SYMBOLS)

        if (btfCandidates.size > 1) {
            btfCandidates.forEach {
                attempts += Type.BTF.sectionAttempt(it, dir, SourceState.BTF_AMBIGUOUS, "btf.ambiguous")
            }
        } else if (btfCandidates.size == 1) {
            val s = btfCandidates.single()
            val bad =
                when {
                    !s.validRange -> Pair(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
                    s.type != SHT_PROGBITS || s.flags and SHF_COMPRESSED != 0L ->
                        Pair(SourceState.FORMAT_UNSUPPORTED, "btf.section_unsupported")

                    s.size == 0L -> Pair(SourceState.BTF_CORRUPT, "btf.malformed")
                    else -> null
                }
            if (bad != null) attempts += Type.BTF.sectionAttempt(s, dir, bad.first, bad.second)
            else
                when (val candidate =
                    BtfEnvelope.inspect(
                        source, s.offset, s.size, 0, requireAlignedTypeLength = true)) {
                    is BtfEnvelope.Candidate.Valid ->
                        if (candidate.span.endianness != dir.endianness) {
                            attempts +=
                                Type.BTF.sectionAttempt(s, dir, SourceState.BTF_CORRUPT, "btf.malformed")
                        } else {
                            views +=
                                ElfResourceSpec(
                                    ElfResourceSpec.Type.BTF,
                                    s,
                                    dir.name(s, checkpoint),
                                    candidate.span.length,
                                    candidate.span.length)
                            attempts += Type.BTF.sectionAttempt(s, dir, SourceState.READY, "resource.ready")
                        }

                    is BtfEnvelope.Candidate.Invalid -> {
                        val reason = candidate.code.value()
                        val state =
                            if (reason == "btf.kind_unsupported") SourceState.FORMAT_UNSUPPORTED
                            else SourceState.BTF_CORRUPT
                        attempts +=
                            Type.BTF.sectionAttempt(
                                s,
                                dir,
                                state,
                                if (state == SourceState.FORMAT_UNSUPPORTED) "btf.kind_unsupported"
                                else "btf.malformed")
                    }

                    BtfEnvelope.Candidate.Noise ->
                        attempts += Type.BTF.sectionAttempt(s, dir, SourceState.BTF_CORRUPT, "btf.malformed")
                }
        }

        if (symbolCandidates.size > 1) {
            symbolCandidates.forEach {
                attempts +=
                    Type.SYMBOLS.sectionAttempt(it, dir, SourceState.SYMBOL_AMBIGUOUS, "symbol.ambiguous")
            }
        } else if (symbolCandidates.size == 1) {
            val s = symbolCandidates.single()
            val string =
                if (s.link >= 0 && s.link < dir.sections.size) dir.sections[s.link.toInt()]
                else null
            val status =
                when {
                    !s.validRange -> Pair(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
                    s.type != SHT_SYMTAB -> Pair(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
                    s.flags and SHF_COMPRESSED != 0L ->
                        Pair(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_compressed_unsupported")

                    s.entrySize != 24L || s.size < 24 || s.size % 24 != 0L ->
                        Pair(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")

                    string == null ||
                        string.type != SHT_STRTAB ||
                        !string.validRange ||
                        string.size == 0L -> Pair(SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")

                    string.flags and SHF_COMPRESSED != 0L ->
                        Pair(SourceState.FORMAT_UNSUPPORTED, "symbol.elf_compressed_unsupported")

                    else -> null
                }
            if (status != null) attempts += Type.SYMBOLS.sectionAttempt(s, dir, status.first, status.second)
            else {
                val linked = string ?: error("validated linked STRTAB missing")
                checkpoint.check()
                val stringStart = source.readFully(linked.offset, 1).asReadOnlyBuffer().get(0)
                val sentinel = source.readFully(s.offset, 24).asReadOnlyBuffer()
                if (stringStart.toInt() != 0 ||
                    (0 until 24).any { sentinel.get(it).toInt() != 0 }) {
                    attempts +=
                        Type.SYMBOLS.sectionAttempt(s, dir, SourceState.SOURCE_CORRUPT, "symbol.elf_corrupt")
                } else {
                    try {
                        val companions =
                            dir.sections
                                .filter {
                                    it.type == SHT_SYMTAB_SHNDX && it.link == s.index.toLong()
                                }
                                .sortedBy { it.index }
                                .map { c -> c.toSymbolSpan(null) }
                        val support = linked.toSymbolSpan(null)
                        val namesSpan = dir.nameTableIndex?.let { dir.sections[it] }
                        val optionalNames = namesSpan?.toSymbolSpan(null)
                        val directory = dir.sections.map { it.toSymbolSpan(null) }
                        val companion =
                            ElfSymbolCompanion(directory, support, optionalNames, companions)
                        views +=
                            ElfResourceSpec(
                                ElfResourceSpec.Type.SYMBOLS,
                                s,
                                dir.name(s, checkpoint, maxSectionNameChars),
                                s.size,
                                support = companion)
                        attempts += Type.SYMBOLS.sectionAttempt(s, dir, SourceState.READY, "resource.ready")
                    } catch (failure: ElfSectionDirectory.Invalid) {
                        attempts += Type.SYMBOLS.sectionAttempt(s, dir, failure.state, failure.reason)
                    }
                }
            }
        }

        if (Type.DATA in requested)
            enumerateData(dir, checkpoint, maxSectionNameChars, btfCandidates, symbolCandidates, views, attempts)

        val sortedViews =
            views.sortedWith(
                compareBy<ElfResourceSpec> { it.section.offset }.thenBy { it.section.index })
        val rootAndSummaries = attempts.takeWhile { it.child == null }
        val children =
            attempts
                .filter { it.child != null }
                .sortedWith(compareBy<ElfResourceAttemptSpec> { it.offset }.thenBy { it.child })
        return ElfVmlinuxClassification(
            dir.endianness, dir.machine, rootAndSummaries + children, sortedViews)
    }

    private fun enumerateData(
        dir: ElfSectionDirectory,
        checkpoint: OperationCheckpoint,
        maxSectionNameChars: Int,
        btfCandidates: List<ElfSectionDirectory.Section>,
        symbolCandidates: List<ElfSectionDirectory.Section>,
        views: MutableList<ElfResourceSpec>,
        attempts: MutableList<ElfResourceAttemptSpec>
    ) {
        val readySymbolCandidates = views.filter { it.type == ElfResourceSpec.Type.SYMBOLS }
        val ownedCompanionIndices =
            readySymbolCandidates.mapNotNull { it.support?.stringTable?.index }.toSet()
        val extendedCompanionIndices =
            dir.sections
                .filter {
                    it.type == SHT_SYMTAB_SHNDX &&
                        it.link.toInt() in readySymbolCandidates.map { it.section.index }
                }
                .map { it.index }
                .toSet()
        val handled =
            btfCandidates.map { it.index }.toSet() + symbolCandidates.map { it.index }.toSet()
        for (s in dir.sections.drop(1)) {
            checkpoint.check()
            if (s.index in handled ||
                s.index == dir.nameTableIndex ||
                s.index in ownedCompanionIndices ||
                s.index in extendedCompanionIndices ||
                s.type == 0L ||
                s.type == SHT_NOBITS ||
                s.size == 0L)
                continue
            if (s.type == SHT_PROGBITS && s.flags and SHF_ALLOC != 0L) {
                val isCode = s.flags and SHF_EXECINSTR != 0L
                val failure =
                    when {
                        !s.validRange -> Pair(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
                        s.flags and SHF_COMPRESSED != 0L ->
                            Pair(SourceState.FORMAT_UNSUPPORTED, "input.elf_section_unsupported")

                        else ->
                            try {
                                if (s.size - 1 > 0 &&
                                    java.lang.Long.compareUnsigned(
                                        s.address + (s.size - 1), s.address) < 0)
                                    Pair(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
                                else null
                            } catch (_: Throwable) {
                                Pair(SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
                            }
                    }
                if (failure != null)
                    attempts += Type.DATA.sectionAttempt(s, dir, failure.first, failure.second)
                else if (!isCode) {
                    try {
                        views +=
                            ElfResourceSpec(
                                ElfResourceSpec.Type.DATA,
                                s,
                                dir.name(s, checkpoint, maxSectionNameChars),
                                s.size)
                        attempts += Type.DATA.sectionAttempt(s, dir, SourceState.READY, "resource.ready")
                    } catch (failure: ElfSectionDirectory.Invalid) {
                        attempts += Type.DATA.sectionAttempt(s, dir, failure.state, failure.reason)
                    }
                }
            } else if (!s.validRange) {
                attempts += Type.DATA.sectionAttempt(s, dir, SourceState.SOURCE_CORRUPT, "input.elf_corrupt")
            }
        }
    }

    private fun Type.sectionAttempt(
        s: ElfSectionDirectory.Section,
        dir: ElfSectionDirectory,
        state: SourceState,
        code: String
    ) =
        ElfResourceAttemptSpec(
            state,
            code,
            if (s.validRange) s.offset else dir.sectionOffset + s.index * 64L,
            if (s.validRange) s.size else 64L,
            s.index, this)

    /** Converts an ELF section header into a bounded symbol-span descriptor. */
    private fun ElfSectionDirectory.Section.toSymbolSpan(name: String?) =
        ElfSymbolSpan(
            index,
            nameOffset,
            name,
            type,
            flags,
            address,
            if (validRange) offset else -1L,
            size,
            link,
            info,
            alignment,
            entrySize,
            validRange)
}
