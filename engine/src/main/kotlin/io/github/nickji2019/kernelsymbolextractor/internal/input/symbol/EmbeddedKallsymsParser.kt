/*
 * Parses a prepared ARM64 image for embedded kallsyms data and returns its symbol-source result.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection
import io.github.nickji2019.kernelsymbolextractor.internal.input.ImageSymbolIndex
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedKernelImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.DecodedKernelImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.OwnedImageReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.charset.StandardCharsets

/** Carries the bounded byte view and image metadata needed to inspect an embedded symbol table. */
internal data class EmbeddedImage(
    val reader: BoundedReader,
    val size: Long,
    val declaredSize: Long,
    val endianness: Endianness,
    val format: DetectedFormat,
    val steps: List<ArtifactConversionStep>
)

/**
 * Describes one located kallsyms table, including its symbol count, encoding, and evidence ranges.
 */
internal data class LocatedKallsyms(
    override val ordinal: Int,
    val metadata: Any,
    val symbolCount: Long,
    val encoding: EmbeddedKallsymsTable.Encoding,
    val regions: List<EvidenceLocation.ArtifactByteRange>
) : ImageSymbolIndex.Location

/** Pairs a scan result with the located kallsyms tables retained for later emission. */
internal data class PreparedKallsymsIndex(
    val data: SymbolSourceData,
    override val locations: List<LocatedKallsyms>
) : ImageSymbolIndex {
    val located: LocatedKallsyms?
        get() = locations.singleOrNull()
}

/** Recovers only structurally unique kallsyms tables from a prepared ARM64 Image. */
internal object EmbeddedKallsymsParser {
    private const val ABSOLUTE = 1
    private const val TEXT_ANCHOR = 2
    private const val END_ANCHOR = 4
    private const val ALIGN = 8
    private const val MAX_SYMBOLS = 1_000_000
    private const val MAX_TOKEN = 256
    private const val MAX_NAME = 4096
    private const val MAX_SINGLE_OBJECT_BYTES = Int.MAX_VALUE - 8
    private const val MAX_WORK = 67_108_864L
    private const val MARKER_WINDOW = 4 * 1024 * 1024L
    private const val MAX_ENCODED_NAME_GROUP = 256L * (0x3fffL + 2L)
    private const val COUNT_HEADER_BYTES = 8L
    private val types = "aAbBcCdDeEfFgGiInNpPrRsStTuUvVwW?-".toSet()
    private val digitRun =
        (0..9).flatMap { listOf(('0'.code + it).toByte(), 0.toByte()) }.toByteArray()

    /**
     * Checks cancellation and scan-work limits while the parser explores possible table layouts.
     */
    private class Work(private val checkpoint: OperationCheckpoint, private val limit: Long?) {
        private var count = 0L

        /**
         * Accounts for one unit of parser work and checks cancellation and the configured limit.
         */
        fun tick(amount: Long = 1L) {
            checkpoint.check()
            if (limit != null && (amount < 0 || count > limit - amount))
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
            if (limit != null) count = Math.addExact(count, amount)
        }
    }

    /** Identifies a byte range containing one token in the kallsyms token table. */
    private data class TokenSpan(val offset: Long, val length: Long)

    /** Stores the token-table start, index location, and token byte ranges. */
    private data class Tokens(val start: Long, val index: Long, val values: Array<TokenSpan>)

    /** Describes the start, count, and byte order of a kallsyms marker array. */
    private data class Markers(val start: Long, val count: Long, val endianness: Endianness)

    /**
     * Captures the count, name area, marker array, token table, and name encoding for a candidate.
     */
    private data class Names(
        val countAt: Long,
        val count: Long,
        val first: Long,
        val markerAt: Long,
        val markers: Markers,
        val tokens: Array<TokenSpan>,
        val tokenStart: Long,
        val tokenIndex: Long,
        val uleb: Boolean
    )

    /** Stores validation facts collected while walking a candidate name sequence. */
    private data class NameFacts(
        val hasHighLengthBit: Boolean,
        val flags: ByteArray,
        val tokenReferences: IntArray? = null,
        val expandedBytes: IntArray? = null
    )

    /** Describes a possible kallsyms table layout and the validated facts associated with it. */
    private data class Candidate(
        val names: Names,
        val mode: String,
        val tableAt: Long,
        val end: Long,
        val textAnchor: Long
    )

    /** Searches a prepared kernel image for selected embedded kallsyms symbols. */
    fun parse(
        image: PreparedKernelImage.Ready,
        kind: SourceKind,
        wanted: Set<String>,
        checkpoint: OperationCheckpoint
    ): SymbolSourceData =
        parse(
            EmbeddedImage(
                OwnedImageReader(DecodedKernelImage(image.bytes, image.size, 0), checkpoint),
                image.size.toLong(),
                image.declaredSize,
                image.endianness,
                image.format,
                image.steps),
            kind,
            wanted,
            checkpoint)

    /** Searches an existing embedded image view for selected kallsyms symbols. */
    fun parse(
        image: EmbeddedImage,
        kind: SourceKind,
        wanted: Set<String>,
        checkpoint: OperationCheckpoint
    ): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data = scan(image, kind, wanted, checkpoint, false, { entries += it })
        return if (data.state == SourceState.READY) data.copy(entries = entries) else data
    }

    /** Walks all validated symbols in an embedded image and passes each entry to the consumer. */
    fun walk(
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData = scan(image, kind, null, checkpoint, false, accept)

    /**
     * Walks symbols while parsing token data incrementally, optionally applying a selection and
     * reporting the validated text anchor.
     */
    fun walkTokenStreaming(
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection? = null,
        onValidatedTextAnchor: ((Long) -> Unit)? = null
    ): SymbolSourceData =
        scan(image, kind, null, checkpoint, true, accept, onValidatedTextAnchor, selection)

    /** Locates structurally valid kallsyms tables without emitting their symbol entries. */
    fun locate(
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint
    ): PreparedKallsymsIndex {
        val located = ArrayList<LocatedKallsyms>()
        val data =
            try {
                scan(
                    image,
                    kind,
                    null,
                    checkpoint,
                    true,
                    {},
                    emit = false,
                    independentTables = true,
                    onLocated = { candidate ->
                        located +=
                            LocatedKallsyms(
                                located.size,
                                candidate,
                                candidate.names.count,
                                EmbeddedKallsymsTable.Encoding.valueOf(
                                    candidate.mode.uppercase().replace('-', '_')),
                                candidateRegions(candidate))
                    })
            } catch (problem: SymbolProblem) {
                data(problem.state, problem.reason, image, kind)
            }
        return PreparedKallsymsIndex(data, java.util.List.copyOf(located))
    }

    /**
     * Emits symbols from the kallsyms index prepared with the parent image, or performs a streaming
     * walk when no index is available.
     */
    fun walkPrepared(
        parent: Arm64Image,
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection? = null,
        onValidatedTextAnchor: ((Long) -> Unit)? = null,
        exactNames: Set<String>? = null
    ): SymbolSourceData {
        val index =
            parent.symbolIndex()
                ?: return walkTokenStreaming(
                    image, kind, checkpoint, accept, selection, onValidatedTextAnchor)
        return walkIndex(index, image, kind, checkpoint, accept, selection, onValidatedTextAnchor, exactNames)
    }

    /** Emits symbols from the metadata of a previously located kallsyms table. */
    fun walkTable(
        table: EmbeddedKallsymsTable,
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection? = null,
        onValidatedTextAnchor: ((Long) -> Unit)? = null,
        exactNames: Set<String>? = null
    ): SymbolSourceData {
        val located = table.symbolLocation()
        return emitLocated(
            located, image, kind, checkpoint, accept, selection, onValidatedTextAnchor, exactNames)
    }

    /** Walks each located table in the prepared index and stops if a table cannot be emitted. */
    private fun walkIndex(
        index: PreparedKallsymsIndex,
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection?,
        onValidatedTextAnchor: ((Long) -> Unit)?,
        exactNames: Set<String>?
    ): SymbolSourceData {
        if (index.locations.isEmpty()) return data(index.data.state, index.data.reason, image, kind)
        for (located in index.locations) {
            val parsed =
                emitLocated(
                    located, image, kind, checkpoint, accept, selection, onValidatedTextAnchor, exactNames)
            if (parsed.state != SourceState.READY) return parsed
        }
        return data(SourceState.READY, "symbol.ready", image, kind)
    }

    /** Emits entries for one located table and reports whether its address table remains valid. */
    private fun emitLocated(
        located: LocatedKallsyms,
        image: EmbeddedImage,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection?,
        onValidatedTextAnchor: ((Long) -> Unit)?,
        exactNames: Set<String>?
    ): SymbolSourceData {
        val candidate = located.metadata as Candidate
        onValidatedTextAnchor?.invoke(candidate.textAnchor)
        val valid =
            emitEntries(
                IndexedImageBytes(image.reader, image.size),
                image.size,
                image,
                candidate,
                exactNames,
                Work(checkpoint, null),
                accept,
                selection)
        return if (valid) data(SourceState.READY, "symbol.ready", image, kind)
        else data(SourceState.SOURCE_CORRUPT, "symbol.address_table_corrupt", image, kind)
    }

    /**
     * Searches for token, marker, name, and address structures, then emits or records validated
     * table candidates.
     */
    private fun scan(
        image: EmbeddedImage,
        kind: SourceKind,
        wanted: Set<String>?,
        checkpoint: OperationCheckpoint,
        streamingTokens: Boolean,
        accept: (SymbolEntry) -> Unit,
        onValidatedTextAnchor: ((Long) -> Unit)? = null,
        selection: SymbolSelection? = null,
        emit: Boolean = true,
        independentTables: Boolean = false,
        onLocated: ((Candidate) -> Unit)? = null
    ): SymbolSourceData {
        val bytes = IndexedImageBytes(image.reader, image.size)
        val size = image.size
        val order = image.endianness
        val work = Work(checkpoint, if (streamingTokens) null else MAX_WORK)
        var badAddressTable = false
        var quotaExceeded = false
        var ambiguous = false
        var selected: Candidate? = null
        val independent = ArrayList<Candidate>()
        for (token in tokenCandidates(bytes, size, order, work, streamingTokens, checkpoint)) {
            val lower = if (streamingTokens) 0L else maxOf(0L, token.start - MARKER_WINDOW)
            var markerAt = align(lower)
            while (token.start >= 4 && markerAt <= token.start - 4) {
                work.tick()
                val markerPrefix =
                    readMarkers(
                        bytes, size, markerAt, token.start, order, streamingTokens, checkpoint)
                if (markerPrefix != null &&
                    possibleSuffix(markerAt, token.start, markerPrefix.count) &&
                    !hasDuplicateSequencePrefix(bytes, markerPrefix, token.start)) {
                    val markers = markerPrefix
                    var lowestApproximate = markerAt
                    var prefix = 1L
                    while (prefix <= markers.count) {
                        val prefixAt =
                            checkedAdd(markers.start, Math.multiplyExact(prefix - 1L, 4L))
                        val prefixOffset = u32(bytes, size, prefixAt, order)
                        if (prefixOffset < 0) break
                        lowestApproximate = minOf(lowestApproximate, markerAt - prefixOffset)
                        prefix++
                    }
                    if (markerAt >= 8) {
                        var countAt = markerAt and -ALIGN.toLong()
                        // The final marker offset ends before the last group. Recovering
                        // countAt from that geometry must also account for the 8-byte
                        // count/base header and up to 7 bytes of marker alignment.
                        val floor =
                            maxOf(
                                0L,
                                lowestApproximate -
                                    MAX_ENCODED_NAME_GROUP -
                                    COUNT_HEADER_BYTES -
                                    (ALIGN - 1L))
                        while (countAt >= floor) {
                            work.tick()
                            val count = u32(bytes, size, countAt, order)
                            val countEnd = checkedAdd(countAt, 8)
                            if (count in 1L..0x1000000L &&
                                zero(bytes, size, checkedAdd(countAt, 4), countEnd)) {
                                val requiredMarkers = (count + 255L) / 256L
                                if (requiredMarkers > markers.count) {
                                    countAt -= ALIGN
                                    continue
                                }
                                val candidateMarkerAt =
                                    checkedAdd(
                                        markerAt, Math.multiplyExact(requiredMarkers - 1L, 4L))
                                val markerOffset = u32(bytes, size, candidateMarkerAt, order)
                                val approximate =
                                    if (markerOffset >= 0)
                                        markerAt - markerOffset
                                    else -1L
                                val inNameRange =
                                    approximate >= countAt &&
                                        approximate - countAt <=
                                            MAX_ENCODED_NAME_GROUP + COUNT_HEADER_BYTES + ALIGN - 1L
                                if (!inNameRange ||
                                    count < (requiredMarkers - 1L) * 256L + 1L ||
                                    count > requiredMarkers * 256L) {
                                    countAt -= ALIGN
                                    continue
                                }
                                val candidateMarkers =
                                    Markers(markers.start, requiredMarkers, order)
                                val countForNames =
                                    if (streamingTokens) count
                                    else
                                        try {
                                            checkedCompactSymbolCount(count).toLong()
                                        } catch (_: SymbolProblem) {
                                            quotaExceeded = true
                                            countAt -= ALIGN
                                            continue
                                        }
                                if (!validMarkerSuffix(
                                    bytes,
                                    size,
                                    candidateMarkers,
                                    token.start,
                                    countForNames,
                                    checkpoint)) {
                                    countAt -= ALIGN
                                    continue
                                }
                                var ordinaryNamesValid = false
                                var sameLengthEncoding = false
                                for (uleb in listOf(false, true)) {
                                    // Without a high length bit both encodings consume identical rows.
                                    // Keep the compact path's original work accounting.
                                    if (uleb && streamingTokens && sameLengthEncoding)
                                        break
                                    val facts =
                                        parseNames(
                                            bytes,
                                            size,
                                            countAt + 8,
                                            countForNames,
                                            markerAt,
                                            candidateMarkers,
                                            token.values,
                                            uleb,
                                            work,
                                            streamingTokens) ?: continue
                                    if (uleb && !facts.hasHighLengthBit && ordinaryNamesValid) continue
                                    if (!uleb) {
                                        ordinaryNamesValid = true
                                        sameLengthEncoding = !facts.hasHighLengthBit
                                    }
                                    var hadAddressLayout = false
                                    val block =
                                        Names(
                                            countAt,
                                            countForNames,
                                            countAt + 8,
                                            markerAt,
                                            candidateMarkers,
                                            token.values,
                                            token.start,
                                            token.index,
                                            uleb)
                                    for (mode in
                                        listOf(
                                            "old-absolute",
                                            "old-relative",
                                            "old-percpu",
                                            "new-absolute",
                                            "new-relative",
                                            "new-percpu")) {
                                        val candidate =
                                            decodeAddresses(
                                                bytes,
                                                size,
                                                image.declaredSize,
                                                order,
                                                block,
                                                token,
                                                facts,
                                                mode,
                                                work) ?: continue
                                        hadAddressLayout = true
                                        if (independentTables) {
                                            if (independent.any {
                                                candidateEquivalent(
                                                    bytes, size, it, candidate, work)
                                            })
                                                continue
                                            if (independent.any {
                                                !disjointCandidates(it, candidate)
                                            })
                                                ambiguous = true
                                            else {
                                                independent += candidate
                                                if (selected == null) selected = candidate
                                            }
                                            continue
                                        }
                                        if (selected != null) {
                                            val equivalent =
                                                if (streamingTokens)
                                                    candidateEquivalent(
                                                        bytes, size, selected, candidate, work)
                                                else
                                                    selected.tableAt == candidate.tableAt &&
                                                        selected.end == candidate.end &&
                                                        selected.names.countAt ==
                                                            candidate.names.countAt &&
                                                        selected.names.count ==
                                                            candidate.names.count &&
                                                        selected.names.uleb ==
                                                            candidate.names.uleb &&
                                                        selected.mode == candidate.mode
                                            if (!equivalent) {
                                                if (!streamingTokens)
                                                    return data(
                                                        SourceState.SYMBOL_AMBIGUOUS,
                                                        "symbol.ambiguous",
                                                        image,
                                                        kind)
                                                ambiguous = true
                                            }
                                            continue
                                        }
                                        selected = candidate
                                    }
                                    if (!hadAddressLayout) badAddressTable = true
                                }
                            }
                            countAt -= ALIGN.toLong()
                        }
                    }
                }
                markerAt = checkedAdd(markerAt, ALIGN.toLong())
            }
        }
        if (ambiguous) return data(SourceState.SYMBOL_AMBIGUOUS, "symbol.ambiguous", image, kind)
        if (quotaExceeded) return data(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit", image, kind)
        if (selected != null) {
            if (independentTables) independent.forEach { onLocated?.invoke(it) }
            else onLocated?.invoke(selected)
            if (!emit) return data(SourceState.READY, "symbol.ready", image, kind)
            onValidatedTextAnchor?.invoke(selected.textAnchor)
            if (!emitEntries(bytes, size, image, selected, wanted, work, accept, selection))
                return data(SourceState.SOURCE_CORRUPT, "symbol.address_table_corrupt", image, kind)
            return data(SourceState.READY, "symbol.ready", image, kind)
        }
        return if (badAddressTable)
            data(SourceState.SOURCE_CORRUPT, "symbol.address_table_corrupt", image, kind)
        else data(SourceState.SYMBOL_ABSENT, "symbol.no_table", image, kind)
    }

    /**
     * Returns the artifact byte ranges that identify the data regions used by a kallsyms candidate.
     */
    private fun candidateRegions(candidate: Candidate): List<EvidenceLocation.ArtifactByteRange> {
        val names = candidate.names
        /** Creates an artifact range spanning the supplied start and end offsets. */
        fun range(start: Long, end: Long) =
            EvidenceLocation.ArtifactByteRange(UInt64.fromBits(start), UInt64.fromBits(end - start))
        return listOf(
            range(candidate.tableAt, candidate.end),
            range(names.countAt, names.markerAt),
            range(names.markers.start, names.markers.start + names.markers.count * 4),
            range(names.tokenStart, names.tokenIndex + 512))
    }

    /** Checks whether the regions occupied by two candidate tables are disjoint. */
    private fun disjointCandidates(left: Candidate, right: Candidate): Boolean =
        candidateRegions(left).all { first ->
            candidateRegions(right).all { second ->
                val firstStart = first.offset().toBits()
                val secondStart = second.offset().toBits()
                firstStart + first.length().toBits() <= secondStart ||
                    secondStart + second.length().toBits() <= firstStart
            }
        }

    /** Builds source metadata for a parser state and optional symbol entries. */
    private fun data(
        state: SourceState,
        reason: String,
        image: EmbeddedImage,
        kind: SourceKind,
        entries: List<SymbolEntry> = emptyList()
    ) =
        SymbolSourceData(
            state,
            reason,
            image.format,
            null,
            kind,
            AddressSpace.STATIC_VIRTUAL,
            entries,
            image.steps)

    /**
     * Validates a possible token dictionary and its offset index at the supplied start position.
     */
    private fun parseTokens(
        bytes: IndexedImageBytes,
        size: Long,
        start: Long,
        digitAt: Long,
        order: Endianness,
        checkpoint: OperationCheckpoint
    ): Tokens? {
        if (start and 7L != 0L) return null
        val values: Array<TokenSpan>
        val offsets: IntArray
        try {
            values = Array(256) { TokenSpan(0, 0) }
            offsets = IntArray(256)
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
        var cursor = start
        for (index in 0 until 256) {
            checkpoint.check()
            val tokenOffset = cursor - start
            if (tokenOffset > 0xffff) return null
            offsets[index] = tokenOffset.toInt()
            if (index == '0'.code && cursor != digitAt) return null
            val endLimit = minOf(size, checkedAdd(cursor, MAX_TOKEN.toLong() + 1))
            var end = cursor
            while (end < endLimit && bytes[end] != 0.toByte()) {
                if (end and 0xfffL == 0L) checkpoint.check()
                end++
            }
            if (end == cursor || end == endLimit) return null
            var printableAt = cursor
            while (printableAt < end) {
                if (printableAt and 0xfffL == 0L) checkpoint.check()
                if (bytes[printableAt].toInt() !in 0x20..0x7e) return null
                printableAt++
            }
            values[index] = TokenSpan(cursor, end - cursor)
            cursor = checkedAdd(end, 1)
        }
        val indexAt = align(cursor)
        if (!zero(bytes, size, cursor, indexAt) || indexAt > size - 512) return null
        for (index in 0 until 256) {
            checkpoint.check()
            if (u16(bytes, size, indexAt + 2L * index, order) != offsets[index]) return null
        }
        return Tokens(start, indexAt, values)
    }

    /**
     * Converts a declared symbol count to the compact supported range, reporting a scan limit when
     * it cannot be represented.
     */
    internal fun checkedCompactSymbolCount(count: Long): Int {
        if (count !in 1L..MAX_SYMBOLS.toLong())
            throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
        return count.toInt()
    }

    /** Identifies one token region while considering candidate dictionaries. */
    private class TokenPart(var start: Long, var length: Long)

    /** Enumerates token dictionary candidates using the selected eager or streaming strategy. */
    private fun tokenCandidates(
        bytes: IndexedImageBytes,
        size: Long,
        order: Endianness,
        work: Work,
        streaming: Boolean,
        checkpoint: OperationCheckpoint,
    ): Sequence<Tokens> = sequence {
        if (!streaming) {
            var cursor = 0L
            while (cursor <= size - digitRun.size) {
                checkpoint.check()
                if (bytes[cursor] == digitRun[0] && matches(bytes, size, cursor, digitRun)) {
                    var start = align(maxOf(0L, cursor - '0'.code * (MAX_TOKEN + 1)))
                    while (start <= cursor) {
                        work.tick()
                        parseTokens(bytes, size, start, cursor, order, checkpoint)?.let {
                            yield(it)
                        }
                        start += ALIGN
                    }
                }
                cursor++
            }
            return@sequence
        }
        val parts =
            try {
                ArrayDeque<TokenPart>(264)
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        var rejectedIndexAt = -1L
        var segmentStart = 0L
        var at = 0L
        while (at < size) {
            if (at and 0xffffL == 0L) checkpoint.check()
            val value = bytes[at]
            if (value != 0.toByte()) {
                at++
                continue
            }
            // checkedTokens copies spans before yielding; no candidate retains these parts.
            val part = if (parts.size == 264) parts.removeFirst() else TokenPart(0, 0)
            part.start = segmentStart
            part.length = at - segmentStart
            parts.addLast(part)
            at = checkedAdd(at, 1)
            segmentStart = at
            val indexAt = align(at)
            if (parts.size < 256 || indexAt > size - 512) continue

            // Only the index prefix is independent of the current token boundaries.
            // A later NUL at the same alignment has a suffix of the already checked padding.
            if (indexAt == rejectedIndexAt) {
                checkpoint.check()
                continue
            }
            if (!zero(bytes, size, at, indexAt)) continue
            checkpoint.check()
            // The aligned index has 512 bytes in range. Both u16 offsets share one page.
            val prefix = u32(bytes, size, indexAt, order).toInt()
            val littleEndian = order == Endianness.LITTLE
            val firstOffset = if (littleEndian) prefix and 0xffff else prefix ushr 16
            val secondOffset = if (littleEndian) prefix ushr 16 else prefix and 0xffff
            if (firstOffset != 0 || secondOffset == 0) {
                // Keep the normal read path if the index starts on the next page.
                if (bytes.isOnCurrentPage(at - 1)) rejectedIndexAt = indexAt
                continue
            }
            checkedTokens(bytes, size, order, indexAt, secondOffset, parts, checkpoint)?.let {
                yield(it)
            }
        }
    }

    /** Validates the remaining offsets and reconstructs spans for this token boundary. */
    private fun checkedTokens(
        bytes: IndexedImageBytes,
        size: Long,
        order: Endianness,
        indexAt: Long,
        secondOffset: Int,
        parts: ArrayDeque<TokenPart>,
        checkpoint: OperationCheckpoint
    ): Tokens? {
        var previousIndex = secondOffset
        for (index in 2 until 256) {
            val value = u16(bytes, size, indexAt + index * 2L, order)
            if (value <= previousIndex) return null
            previousIndex = value
        }
        val candidateParts =
            try {
                parts.toList().takeLast(256)
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        val finalTokenStart = candidateParts[255].start
        val lastIndex = u16(bytes, size, indexAt + 510, order)
        if (lastIndex < 0) return null
        val start = finalTokenStart - lastIndex
        val first = candidateParts[0]
        // Token zero may begin after non-printable bytes belonging to the previous region.
        if (start < first.start ||
            start > Math.addExact(first.start, first.length) ||
            start and 7L != 0L)
            return null
        val values =
            try {
                Array(256) { TokenSpan(0, 0) }
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        for (index in 0 until 256) {
            val part = candidateParts[index]
            val tokenStart = if (index == 0) start else part.start
            val tokenLength = checkedAdd(part.start, part.length) - tokenStart
            val expected = u16(bytes, size, indexAt + index * 2L, order)
            if (expected < 0 ||
                tokenLength < 0 ||
                tokenStart - start != expected.toLong() ||
                checkedAdd(tokenStart, tokenLength) != part.start + part.length)
                return null
            var offset = tokenStart
            while (offset < checkedAdd(tokenStart, tokenLength)) {
                if (offset and 0xfffL == 0L) checkpoint.check()
                if (bytes[offset].toInt() !in 0x20..0x7e) return null
                offset++
            }
            values[index] = TokenSpan(tokenStart, tokenLength)
        }
        return Tokens(start, indexAt, values)
    }

    /** Reads a marker array prefix while enforcing the selected scan constraints. */
    private fun readMarkers(
        bytes: IndexedImageBytes,
        size: Long,
        start: Long,
        limit: Long,
        order: Endianness,
        streamingTokens: Boolean,
        checkpoint: OperationCheckpoint
    ): Markers? {
        if (start and 7 != 0L ||
            limit < 4 ||
            start > limit - 4 ||
            u32(bytes, size, start, order) != 0L)
            return null
        var count = 1L
        var previous = 0L
        var cursor = start + 4L
        while (cursor <= limit - 4 && (streamingTokens || count < (MAX_SYMBOLS + 255) / 256)) {
            if (count and 0xffL == 0L) checkpoint.check()
            val next = u32(bytes, size, cursor, order)
            if (next < 0) break
            if (!markerDeltaAllowed(previous, next, streamingTokens)) break
            previous = next
            count++
            cursor = checkedAdd(cursor, 4)
        }
        return Markers(start, count, order)
    }

    /**
     * Checks whether the marker and token positions can form the suffix geometry of a candidate
     * table.
     */
    private fun possibleSuffix(markerStart: Long, tokenStart: Long, maxMarkerCount: Long): Boolean {
        val gap = tokenStart - markerStart
        if (gap < 4) return false

        // Legacy tables have only the marker array and its alignment padding.
        val legacyFirst = maxOf(1L, (gap - 7L) / 4L)
        val legacyLast = gap / 4L
        var markerCount = legacyFirst
        while (markerCount <= legacyLast && markerCount <= maxMarkerCount) {
            if (align(checkedAdd(markerStart, Math.multiplyExact(markerCount, 4L))) == tokenStart)
                return true
            markerCount++
        }

        // BE24 sequences contribute three bytes per symbol and four marker bytes
        // per 256 symbols. The geometry bounds marker count to a few values.
        val estimate = gap / (4L + 3L * 256L)
        markerCount = maxOf(1L, estimate - 2L)
        val last = minOf(maxMarkerCount, estimate + 2L)
        while (markerCount <= last) {
            val markerEnd = checkedAdd(markerStart, Math.multiplyExact(markerCount, 4L))
            val seqStart = align(markerEnd)
            if (seqStart <= tokenStart) {
                val seqGap = tokenStart - seqStart
                var count = maxOf(1L, (seqGap - 7L) / 3L)
                val countLast = minOf(0x1000000L, seqGap / 3L)
                while (count <= countLast) {
                    if ((count + 255L) / 256L == markerCount &&
                        align(checkedAdd(seqStart, Math.multiplyExact(count, 3L))) == tokenStart)
                        return true
                    count++
                }
            }
            markerCount++
        }
        return false
    }

    /** Rejects only an unavoidable duplicate. Surviving sequences still need full validation. */
    private fun hasDuplicateSequencePrefix(
        bytes: IndexedImageBytes,
        markers: Markers,
        tokenStart: Long
    ): Boolean {
        if (markers.count != 1L) return false
        // One aligned marker occupies 8 bytes. The next 8 can hold a single padded
        // entry, so neither a legacy table nor a one-entry sequence is ruled out early.
        if (tokenStart - markers.start <= 2L * ALIGN) return false
        val start = markers.start + ALIGN
        if (!bytes.isOnCurrentPage(start) || !bytes.isOnCurrentPage(start + 5)) return false
        // BE24 equality is bytewise, independent of the image's byte order.
        return bytes[start] == bytes[start + 3] &&
            bytes[start + 1] == bytes[start + 4] &&
            bytes[start + 2] == bytes[start + 5]
    }

    /**
     * Validates that marker offsets form a suffix consistent with the token start and symbol count.
     */
    private fun validMarkerSuffix(
        bytes: IndexedImageBytes,
        size: Long,
        markers: Markers,
        tokenStart: Long,
        symbolCount: Long,
        checkpoint: OperationCheckpoint
    ): Boolean {
        if (symbolCount !in 1L..0x1000000L || markers.count != (symbolCount + 255L) / 256L)
            return false
        val markerEnd = checkedAdd(markers.start, Math.multiplyExact(markers.count, 4L))
        val seqStart = align(markerEnd)
        if (seqStart > tokenStart || !zero(bytes, size, markerEnd, seqStart)) return false

        // Legacy kernels place token strings immediately after the padded marker table.
        if (seqStart == tokenStart) return true

        val seqBytes = Math.multiplyExact(symbolCount, 3L)
        val seqEnd = checkedAdd(seqStart, seqBytes)
        if (align(seqEnd) != tokenStart || !zero(bytes, size, seqEnd, tokenStart)) return false
        val bitmapBytes = Math.addExact(symbolCount, 7L) / 8L
        val seen =
            try {
                ByteArray(bitmapBytes.toInt())
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        var index = 0L
        while (index < symbolCount) {
            if (index and 0xfffL == 0L) checkpoint.check()
            val at = checkedAdd(seqStart, Math.multiplyExact(index, 3L))
            val value =
                ((bytes[at].toInt() and 0xff) shl 16) or
                    ((bytes[at + 1].toInt() and 0xff) shl 8) or
                    (bytes[at + 2].toInt() and 0xff)
            if (value.toLong() >= symbolCount) return false
            val slot = value ushr 3
            val bit = 1 shl (value and 7)
            if (seen[slot].toInt() and bit != 0) return false
            seen[slot] = (seen[slot].toInt() or bit).toByte()
            index++
        }
        return true
    }

    /** Checks the marker sequence suffix using a bounded reader. */
    internal fun validateSequenceSuffix(
        reader: BoundedReader,
        size: Long,
        markerStart: Long,
        markerCount: Long,
        tokenStart: Long,
        symbolCount: Long,
        checkpoint: OperationCheckpoint
    ): Boolean =
        validMarkerSuffix(
            IndexedImageBytes(reader, size),
            size,
            Markers(markerStart, markerCount, Endianness.LITTLE),
            tokenStart,
            symbolCount,
            checkpoint)

    /** Checks whether the next marker delta is valid for the selected token-reading mode. */
    internal fun markerDeltaAllowed(previous: Long, next: Long, streamingTokens: Boolean): Boolean {
        val maximumDelta = if (streamingTokens) 0x400100L else 0x40000L
        return previous in 0L..0xffff_ffffL &&
            next in 0L..0xffff_ffffL &&
            next > previous &&
            next - previous in 0x200L..maximumDelta
    }

    /** Walks the encoded symbol names and collects facts needed to validate candidate layouts. */
    private fun parseNames(
        bytes: IndexedImageBytes,
        size: Long,
        start: Long,
        count: Long,
        markerAt: Long,
        markers: Markers,
        tokens: Array<TokenSpan>,
        uleb: Boolean,
        work: Work,
        streamingTokens: Boolean
    ): NameFacts? {
        var hasText = false
        var hasEnd = false
        var hasHighLengthBit = false
        // The count comes from an untrusted candidate. Grow only as rows pass validation.
        var flags = ByteArray(0)
        val references: IntArray?
        val expanded: IntArray?
        try {
            references = if (streamingTokens) null else IntArray(count.toInt())
            expanded = if (streamingTokens) null else IntArray(count.toInt())
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
        val valid =
            visitNames(
                bytes,
                size,
                start,
                count,
                markerAt,
                markers,
                tokens,
                uleb,
                work,
                streamingTokens) {
                    index,
                    type,
                    isText,
                    isEnd,
                    _,
                    highLengthBit,
                    tokenCount,
                    expandedCount,
                    _ ->
                    if (highLengthBit) hasHighLengthBit = true
                    if (isText) hasText = true
                    if (isEnd) hasEnd = true
                    val row = index.toInt()
                    if (row == flags.size) {
                        val capacity = minOf(count.toInt(), maxOf(256, row * 2))
                        try {
                            flags = flags.copyOf(capacity)
                        } catch (_: OutOfMemoryError) {
                            throw SymbolAllocationFailure()
                        }
                    }
                    var bits = if (type == 'A' || type == 'a') ABSOLUTE else 0
                    if (isText) bits = bits or TEXT_ANCHOR
                    if (isEnd) bits = bits or END_ANCHOR
                    flags[row] = bits.toByte()
                    references?.set(row, tokenCount)
                    expanded?.set(row, expandedCount)
                    type in types
                }
        if (!valid || !hasText || !hasEnd) return null
        return NameFacts(hasHighLengthBit, flags, references, expanded)
    }

    /** Visits encoded names, optionally filtering them through a symbol selection. */
    private fun visitNames(
        bytes: IndexedImageBytes,
        size: Long,
        start: Long,
        count: Long,
        markerAt: Long,
        markers: Markers,
        tokens: Array<TokenSpan>,
        uleb: Boolean,
        work: Work,
        streamingTokens: Boolean,
        selection: SymbolSelection? = null,
        nameHashes: IntArray? = null,
        accept: (Long, Char, Boolean, Boolean, Boolean, Boolean, Int, Int, () -> String) -> Boolean
    ): Boolean {
        if (count < 1 || count > (markerAt - start) / 2L || markers.count != (count + 255L) / 256L)
            return false
        var cursor = start
        var index = 0L
        while (index < count) {
            work.tick()
            if (index % 256L == 0L) {
                val markerAt = checkedAdd(markers.start, Math.multiplyExact(index / 256L, 4L))
                if (cursor - start != u32(bytes, size, markerAt, markers.endianness)) return false
            }
            if (cursor >= markerAt) return false
            var length = bytes[cursor].toInt() and 0xff
            cursor = checkedAdd(cursor, 1)
            val highLengthBit = length and 0x80 != 0
            if (uleb && highLengthBit) {
                if (cursor >= markerAt || bytes[cursor].toInt() and 0x80 != 0) return false
                length = (length and 0x7f) or ((bytes[cursor].toInt() and 0xff) shl 7)
                cursor = checkedAdd(cursor, 1)
            }
            if (length == 0 || length > 0x3fff || cursor > markerAt - length) return false
            var used = 0
            var references = 0
            var expandedAt = 0
            var type: Char? = null
            var nameHash = 0
            var textMatch = true
            var endMatch = true
            val textName = "_text"
            val endName = "_end"
            for (at in cursor until cursor + length) {
                work.tick()
                references++
                val token = tokens[bytes[at].toInt() and 0xff]
                if (token.length > MAX_SINGLE_OBJECT_BYTES.toLong() - used.toLong())
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
                if (!streamingTokens && token.length > MAX_NAME.toLong() - used.toLong())
                    return false
                for (part in 0 until token.length.toInt()) {
                    val value = bytes[Math.addExact(token.offset, part.toLong())].toInt() and 0xff
                    if (expandedAt == 0) {
                        val decodedType = value.toChar()
                        if (decodedType !in types) return false
                        type = decodedType
                    } else {
                        if (value !in 0x21..0x7e) return false
                        // ASCII bytes after the type letter have the same hash as the decoded String.
                        if (nameHashes != null) nameHash = 31 * nameHash + value
                        val nameAt = expandedAt - 1
                        if (nameAt >= textName.length || value != textName[nameAt].code)
                            textMatch = false
                        if (nameAt >= endName.length || value != endName[nameAt].code)
                            endMatch = false
                    }
                    expandedAt++
                }
                used = Math.addExact(used, token.length.toInt())
            }
            work.tick(used.toLong())
            if (used < 2) return false
            val nameBytes = used
            val nameStart = cursor
            val nameReferences = length
            val nameFactory = {
                work.tick(nameBytes.toLong())
                val decoded =
                    try {
                        ByteArray(nameBytes)
                    } catch (_: OutOfMemoryError) {
                        throw SymbolAllocationFailure()
                    }
                var decodedAt = 0
                for (at in nameStart until nameStart + nameReferences) {
                    work.tick()
                    val token = tokens[bytes[at].toInt() and 0xff]
                    for (part in 0 until token.length.toInt()) decoded[decodedAt++] =
                        bytes[Math.addExact(token.offset, part.toLong())]
                }
                try {
                    String(decoded, 1, nameBytes - 1, StandardCharsets.US_ASCII)
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
            }
            val matchesSelection = when {
                nameHashes != null -> nameHashes.binarySearch(nameHash) >= 0
                selection == null || selection is SymbolSelection.Neighbor -> true
                else -> selectionNameMatches(bytes, cursor, length, tokens, selection, work)
            }
            if (!accept(
                index,
                type!!,
                used == textName.length + 1 && textMatch,
                used == endName.length + 1 && endMatch,
                matchesSelection,
                highLengthBit,
                references,
                used,
                nameFactory))
                return false
            cursor += length
            index++
        }
        return align(cursor) == markerAt && zero(bytes, size, cursor, markerAt)
    }

    /** Stores the computed address-table position, width, base, and end boundary. */
    private data class AddressLayout(
        val tableAt: Long,
        val baseAt: Long,
        val width: Int,
        val base: Long,
        val end: Long
    )

    /** Describes one encoded name's reference area and the byte offset following it. */
    private data class EncodedName(val referencesAt: Long, val referenceCount: Int, val next: Long)

    /** Checks whether two candidate tables decode to the same symbol data. */
    private fun candidateEquivalent(
        bytes: IndexedImageBytes,
        size: Long,
        left: Candidate,
        right: Candidate,
        work: Work
    ): Boolean {
        val a = left.names
        val b = right.names
        if (left.tableAt != right.tableAt ||
            left.end != right.end ||
            left.mode != right.mode ||
            left.textAnchor != right.textAnchor ||
            a.countAt != b.countAt ||
            a.count != b.count ||
            a.first != b.first ||
            a.markerAt != b.markerAt ||
            a.markers.start != b.markers.start ||
            a.markers.count != b.markers.count ||
            a.tokenStart != b.tokenStart ||
            a.tokenIndex != b.tokenIndex ||
            a.tokens.size != b.tokens.size ||
            a.tokens.indices.any { a.tokens[it] != b.tokens[it] })
            return false
        if (a.uleb == b.uleb) return true

        var aCursor = a.first
        var bCursor = b.first
        var row = 0L
        while (row < a.count) {
            work.tick()
            val aName = encodedName(bytes, size, aCursor, a.markerAt, a.uleb) ?: return false
            val bName = encodedName(bytes, size, bCursor, b.markerAt, b.uleb) ?: return false
            if (!sameExpandedName(bytes, aName, a.tokens, bName, b.tokens, work)) return false
            aCursor = aName.next
            bCursor = bName.next
            row++
        }
        return aCursor == bCursor &&
            align(aCursor) == a.markerAt &&
            zero(bytes, size, aCursor, a.markerAt)
    }

    /** Reads the reference count and following offset for one encoded symbol name. */
    private fun encodedName(
        bytes: IndexedImageBytes,
        size: Long,
        start: Long,
        markerAt: Long,
        uleb: Boolean
    ): EncodedName? {
        if (start >= markerAt) return null
        var cursor = start
        var references = bytes[cursor].toInt() and 0xff
        cursor++
        if (uleb && references and 0x80 != 0) {
            if (cursor >= markerAt || bytes[cursor].toInt() and 0x80 != 0) return null
            references = (references and 0x7f) or ((bytes[cursor].toInt() and 0xff) shl 7)
            cursor++
        }
        if (references == 0 || references > 0x3fff || cursor > markerAt - references) return null
        return EncodedName(cursor, references, cursor + references)
    }

    /** Compares two names after expanding their token references. */
    private fun sameExpandedName(
        bytes: IndexedImageBytes,
        left: EncodedName,
        leftTokens: Array<TokenSpan>,
        right: EncodedName,
        rightTokens: Array<TokenSpan>,
        work: Work
    ): Boolean {
        var leftReferences = 0
        var rightReferences = 0
        var leftPart = 0L
        var rightPart = 0L
        var leftSpan = TokenSpan(0, 0)
        var rightSpan = TokenSpan(0, 0)
        var leftRemaining = 0L
        var rightRemaining = 0L
        while (leftRemaining > 0 ||
            leftReferences < left.referenceCount ||
            rightRemaining > 0 ||
            rightReferences < right.referenceCount) {
            if (leftRemaining == 0L) {
                if (leftReferences >= left.referenceCount) return false
                leftSpan = leftTokens[bytes[left.referencesAt + leftReferences].toInt() and 0xff]
                leftReferences++
                leftPart = 0L
                leftRemaining = leftSpan.length
            }
            if (rightRemaining == 0L) {
                if (rightReferences >= right.referenceCount) return false
                rightSpan =
                    rightTokens[bytes[right.referencesAt + rightReferences].toInt() and 0xff]
                rightReferences++
                rightPart = 0L
                rightRemaining = rightSpan.length
            }
            val amount = minOf(leftRemaining, rightRemaining)
            var index = 0L
            while (index < amount) {
                work.tick()
                if (bytes[leftSpan.offset + leftPart + index] !=
                    bytes[rightSpan.offset + rightPart + index])
                    return false
                index++
            }
            leftPart += amount
            rightPart += amount
            leftRemaining -= amount
            rightRemaining -= amount
        }
        return true
    }

    /** Computes the address-table layout for a candidate name and token sequence. */
    private fun layout(
        bytes: IndexedImageBytes,
        size: Long,
        order: Endianness,
        names: Names,
        tokens: Tokens,
        mode: String
    ): AddressLayout? {
        val relative = !mode.endsWith("absolute")
        val old = mode.startsWith("old")
        val width = if (relative) 4 else 8
        val tableBytes =
            try {
                Math.multiplyExact(names.count, width.toLong())
            } catch (_: ArithmeticException) {
                return null
            }
        val tableAt =
            if (old) {
                if (relative) names.countAt - 8L - align(tableBytes)
                else names.countAt - align(tableBytes)
            } else align(checkedAdd(tokens.index, 512))
        val baseAt =
            if (relative) {
                if (old) names.countAt - 8L else align(checkedAdd(tableAt, tableBytes))
            } else -1L
        val tableEnd =
            try {
                Math.addExact(tableAt, tableBytes)
            } catch (_: ArithmeticException) {
                return null
            }
        if (tableAt < 0 ||
            tableEnd > size ||
            (old && tableEnd > names.countAt) ||
            (!old && tableAt < checkedAdd(tokens.index, 512)) ||
            (relative && (baseAt < tableEnd || baseAt > size - 8)) ||
            (old && relative && !zero(bytes, size, tableEnd, baseAt)) ||
            (old && !relative && !zero(bytes, size, tableEnd, names.countAt)) ||
            (!old && relative && !zero(bytes, size, tableEnd, baseAt)))
            return null
        val base = if (relative) u64(bytes, size, baseAt, order) ?: return null else 0L
        return AddressLayout(
            tableAt, baseAt, width, base, if (relative) checkedAdd(baseAt, 8L) else tableEnd)
    }

    /** Decodes one symbol address according to the selected table mode. */
    private fun entryAddress(
        bytes: IndexedImageBytes,
        size: Long,
        order: Endianness,
        index: Long,
        mode: String,
        layout: AddressLayout
    ): Pair<Long, Boolean>? {
        val offset =
            try {
                Math.addExact(layout.tableAt, Math.multiplyExact(index, layout.width.toLong()))
            } catch (_: ArithmeticException) {
                return null
            }
        val relative = layout.width == 4
        val raw =
            if (relative) {
                val bits = u32(bytes, size, offset, order)
                if (bits < 0) return null
                bits
            } else u64(bytes, size, offset, order) ?: return null
        val absolutePerCpu = mode.endsWith("percpu") && raw.toInt() >= 0
        val address =
            when {
                !relative -> raw
                mode.endsWith("percpu") && raw.toInt() < 0 -> {
                    val value = layout.base.toULong() - 1uL - raw.toInt().toLong().toULong()
                    if (value < layout.base.toULong()) return null
                    value.toLong()
                }

                mode.endsWith("percpu") -> raw
                else -> {
                    val value = layout.base.toULong() + raw.toULong()
                    if (value < layout.base.toULong()) return null
                    value.toLong()
                }
            }
        return address to absolutePerCpu
    }

    /** Validates an address layout against the symbol names and image text boundaries. */
    private fun decodeAddresses(
        bytes: IndexedImageBytes,
        size: Long,
        imageSize: Long,
        order: Endianness,
        names: Names,
        tokens: Tokens,
        facts: NameFacts,
        mode: String,
        work: Work
    ): Candidate? {
        val addressLayout = layout(bytes, size, order, names, tokens, mode) ?: return null
        var text: Long? = null
        var end: Long? = null
        var lastOrdinary: Long? = null
        var firstOrdinary: Long? = null
        // Every layout still validates its own addresses, using the same verified name rows.
        for (row in facts.flags.indices) {
            work.tick()
            if (facts.tokenReferences != null && facts.expandedBytes != null) {
                repeat(facts.tokenReferences[row]) { work.tick() }
                work.tick(facts.expandedBytes[row].toLong())
            }
            val (address, absolutePerCpu) =
                entryAddress(bytes, size, order, row.toLong(), mode, addressLayout) ?: return null
            val flags = facts.flags[row].toInt()
            if (absolutePerCpu || flags and ABSOLUTE != 0 || address == 0L) continue
            if (lastOrdinary != null && java.lang.Long.compareUnsigned(address, lastOrdinary) < 0)
                return null
            if (firstOrdinary == null) firstOrdinary = address
            lastOrdinary = address
            if (flags and TEXT_ANCHOR != 0) {
                if (text != null && text != address) return null
                text = address
            }
            if (flags and END_ANCHOR != 0) {
                if (end != null && end != address) return null
                end = address
            }
        }
        val startText = text ?: return null
        val stopText = end ?: return null
        if (java.lang.Long.compareUnsigned(stopText, startText) <= 0 ||
            stopText.toULong() - startText.toULong() != imageSize.toULong() ||
            (addressLayout.width == 4 && addressLayout.base != startText) ||
            firstOrdinary != null && java.lang.Long.compareUnsigned(firstOrdinary, startText) < 0 ||
            lastOrdinary != null && java.lang.Long.compareUnsigned(lastOrdinary, stopText) > 0)
            return null
        return Candidate(names, mode, addressLayout.tableAt, addressLayout.end, startText)
    }

    /** Decodes and emits selected symbol entries from a validated candidate table. */
    private fun emitEntries(
        bytes: IndexedImageBytes,
        size: Long,
        image: EmbeddedImage,
        candidate: Candidate,
        wanted: Set<String>?,
        work: Work,
        accept: (SymbolEntry) -> Unit,
        selection: SymbolSelection? = null
    ): Boolean {
        val names = candidate.names
        val order = image.endianness
        val addressLayout =
            layout(
                bytes,
                size,
                order,
                names,
                Tokens(0L, names.tokenIndex, names.tokens),
                candidate.mode) ?: return false

        /** Constructs a symbol entry with its address, source evidence, and classification. */
        fun emit(index: Long, type: Char, name: String, address: Long, absolutePerCpu: Boolean) {
            val entry =
                try {
                    val location =
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(
                                Math.addExact(
                                    addressLayout.tableAt,
                                    Math.multiplyExact(index, addressLayout.width.toLong()))),
                            UInt64.fromBits(addressLayout.width.toLong()))
                    val supports =
                        if (addressLayout.width == 4)
                            listOf(
                                SupportObservation(
                                    FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL),
                                    FactValue.AddressValue(
                                        UInt64.fromBits(addressLayout.base),
                                        AddressSpace.STATIC_VIRTUAL),
                                    EvidenceMethod.forQuery(
                                        ProviderKind.SYMBOL,
                                        FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL)),
                                    EvidenceLocation.ArtifactByteRange(
                                        UInt64.fromBits(addressLayout.baseAt.toLong()),
                                        UInt64.fromBits(8)),
                                    emptyList()))
                        else emptyList()
                    SymbolEntry(
                        name,
                        address,
                        type,
                        location,
                        supports,
                        type == 'A' || type == 'a' || absolutePerCpu,
                        if (absolutePerCpu) SymbolCategory.PERCPU else textCategory(type))
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
            accept(entry)
        }

        /** Reads the decoded address and per-CPU classification for one symbol index. */
        fun readAddress(index: Long): Pair<Long, Boolean>? =
            entryAddress(bytes, size, order, index, candidate.mode, addressLayout)

        val neighbor = selection as? SymbolSelection.Neighbor
        if (neighbor != null) {
            val selectedIndices =
                try {
                    ArrayList<Long>()
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
            var nearest: Long? = null
            val expectedSpace =
                neighbor.space() == AddressSpace.STATIC_VIRTUAL ||
                    neighbor.space() == AddressSpace.TEXT_RELATIVE
            if (!expectedSpace) return true
            val valid =
                visitNames(
                    bytes,
                    size,
                    names.first,
                    names.count,
                    names.markerAt,
                    names.markers,
                    names.tokens,
                    names.uleb,
                    work,
                    true) { index, type, _, _, _, _, _, _, _ ->
                        val (address, absolutePerCpu) =
                            readAddress(index) ?: return@visitNames false
                        val category =
                            if (absolutePerCpu) SymbolCategory.PERCPU else textCategory(type)
                        val filter = neighbor.filter()
                        if (address == 0L ||
                            filter.category().isPresent && category != filter.category().get() ||
                            filter.rawLetters().isPresent && type !in filter.rawLetters().get())
                            return@visitNames true
                        val coordinate =
                            if (neighbor.space() == AddressSpace.TEXT_RELATIVE) {
                                if (java.lang.Long.compareUnsigned(address, candidate.textAnchor) <
                                    0)
                                    return@visitNames true
                                address.toULong().minus(candidate.textAnchor.toULong()).toLong()
                            } else address
                        val comparison =
                            java.lang.Long.compareUnsigned(coordinate, neighbor.target().toBits())
                        if (neighbor.direction() == SymbolNeighborDirection.BEFORE &&
                            comparison >= 0 ||
                            neighbor.direction() == SymbolNeighborDirection.AFTER &&
                                comparison <= 0)
                            return@visitNames true
                        val best = nearest
                        val better =
                            best == null ||
                                neighbor.direction() == SymbolNeighborDirection.BEFORE &&
                                    java.lang.Long.compareUnsigned(coordinate, best) > 0 ||
                                neighbor.direction() == SymbolNeighborDirection.AFTER &&
                                    java.lang.Long.compareUnsigned(coordinate, best) < 0
                        if (better) {
                            nearest = coordinate
                            selectedIndices.clear()
                        }
                        if (nearest == coordinate)
                            try {
                                selectedIndices.add(index)
                            } catch (_: OutOfMemoryError) {
                                throw SymbolAllocationFailure()
                            }
                        true
                    }
            if (!valid) return false
            if (selectedIndices.isEmpty()) return true
            var selectedAt = 0
            return visitNames(
                bytes,
                size,
                names.first,
                names.count,
                names.markerAt,
                names.markers,
                names.tokens,
                names.uleb,
                work,
                true) { index, type, _, _, _, _, _, _, nameFactory ->
                    if (selectedAt < selectedIndices.size && selectedIndices[selectedAt] == index) {
                        selectedAt++
                        val (address, absolutePerCpu) =
                            readAddress(index) ?: return@visitNames false
                        emit(index, type, nameFactory(), address, absolutePerCpu)
                    }
                    true
                }
        }
        // This filter only rejects impossible matches. The full name is checked before emission.
        val nameHashes = wanted?.let {
            val hashes = IntArray(it.size + 2)
            hashes[0] = "_text".hashCode()
            hashes[1] = "_end".hashCode()
            var index = 2
            for (name in it) hashes[index++] = name.hashCode()
            hashes.sort()
            hashes
        }
        return visitNames(
            bytes,
            size,
            names.first,
            names.count,
            names.markerAt,
            names.markers,
            names.tokens,
            names.uleb,
            work,
            true,
            selection,
            nameHashes) { index, type, _, _, matchesSelection, _, _, _, nameFactory ->
                val (address, absolutePerCpu) = readAddress(index) ?: return@visitNames false
                val category = if (absolutePerCpu) SymbolCategory.PERCPU else textCategory(type)
                if (selection != null &&
                    !selectionFilterMatches(type, category, selection.filter()))
                    return@visitNames true
                if (!matchesSelection) return@visitNames true
                val name = nameFactory()
                if (wanted != null && name !in wanted && name != "_text" && name != "_end")
                    return@visitNames true
                emit(index, type, name, address, absolutePerCpu)
                true
            }
    }

    /** Checks whether a symbol type and category satisfy the requested filter. */
    private fun selectionFilterMatches(
        type: Char,
        category: SymbolCategory,
        filter: SymbolFilter
    ): Boolean =
        (!filter.category().isPresent || category == filter.category().get()) &&
            (!filter.rawLetters().isPresent || type in filter.rawLetters().get())

    /** Tests whether an encoded name matches the exact-name or fragment selection. */
    private fun selectionNameMatches(
        bytes: IndexedImageBytes,
        payloadAt: Long,
        references: Int,
        tokens: Array<TokenSpan>,
        selection: SymbolSelection,
        work: Work
    ): Boolean {
        val targetName = (selection as? SymbolSelection.ExactName)?.name()
        val fragments = (selection as? SymbolSelection.AllFragments)?.fragments()
        if (targetName == null && fragments == null) return true
        var nameLength = 0L
        for (reference in 0 until references) {
            work.tick()
            val span = tokens[bytes[payloadAt + reference].toInt() and 0xff]
            nameLength =
                try {
                    Math.addExact(nameLength, span.length)
                } catch (_: ArithmeticException) {
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
                }
        }
        if (nameLength < 2L) return false
        val textLength = nameLength - 1L
        if (targetName != null) {
            if (textLength != targetName.length.toLong()) return false
            var compared = 0
            for (reference in 0 until references) {
                val span = tokens[bytes[payloadAt + reference].toInt() and 0xff]
                for (part in 0 until span.length.toInt()) {
                    val value = bytes[Math.addExact(span.offset, part.toLong())].toInt() and 0xff
                    if (compared == 0) {
                        compared++
                        continue
                    }
                    work.tick()
                    if (value != targetName[compared - 1].code) return false
                    compared++
                }
            }
            return true
        }
        for (fragment in fragments!!) {
            if (fragment.length.toLong() > textLength) return false
            val folded: IntArray
            val prefix: IntArray
            try {
                folded = IntArray(fragment.length)
                prefix = IntArray(fragment.length)
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
            for (index in fragment.indices) folded[index] = foldAscii(fragment[index]).code
            var matched = 0
            for (index in 1 until fragment.length) {
                while (matched > 0 && folded[index] != folded[matched]) matched =
                    prefix[matched - 1]
                if (folded[index] == folded[matched]) matched++
                prefix[index] = matched
            }
            matched = 0
            var nameIndex = 0L
            var found = false
            for (reference in 0 until references) {
                val span = tokens[bytes[payloadAt + reference].toInt() and 0xff]
                for (part in 0 until span.length.toInt()) {
                    val value = bytes[Math.addExact(span.offset, part.toLong())].toInt() and 0xff
                    if (nameIndex++ == 0L) continue
                    work.tick()
                    val char = foldAscii(value.toChar()).code
                    while (matched > 0 && char != folded[matched]) matched = prefix[matched - 1]
                    if (char == folded[matched]) matched++
                    if (matched == folded.size) {
                        found = true
                        break
                    }
                }
                if (found) break
            }
            if (!found) return false
        }
        return true
    }

    /** Folds an ASCII uppercase character to lowercase while leaving other characters unchanged. */
    private fun foldAscii(char: Char): Char = if (char in 'A'..'Z') char + 32 else char

    /** Converts an integer byte value to its ASCII case-folded character. */
    private fun foldAscii(value: Int): Char = foldAscii(value.toChar())

    /** Adds offsets while converting arithmetic overflow into a scan-limit problem. */
    internal fun checkedAdd(left: Long, right: Long): Long =
        try {
            Math.addExact(left, right)
        } catch (_: ArithmeticException) {
            throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
        }

    /** Rounds an offset up to the parser's required alignment. */
    private fun align(value: Long): Long = checkedAdd(value, ALIGN - 1L) and -ALIGN.toLong()

    /** Checks that a byte pattern matches at a range wholly within the image. */
    private fun matches(
        bytes: IndexedImageBytes,
        size: Long,
        at: Long,
        pattern: ByteArray
    ): Boolean =
        at >= 0 &&
            at <= size - pattern.size &&
            pattern.indices.all { bytes[at + it.toLong()] == pattern[it] }

    /** Checks that every byte in the requested image interval is zero. */
    private fun zero(bytes: IndexedImageBytes, size: Long, from: Long, to: Long): Boolean {
        if (from < 0 || to < from || to > size) return false
        var cursor = from
        while (cursor < to) {
            if (bytes[cursor] != 0.toByte()) return false
            cursor++
        }
        return true
    }

    /**
     * Reads 0..65535 in the supplied byte order, or -1 when out of range.
     */
    private fun u16(bytes: IndexedImageBytes, size: Long, at: Long, order: Endianness): Int {
        if (at < 0 || at > size - 2) return -1
        val a = bytes[at].toInt() and 0xff
        val b = bytes[at + 1L].toInt() and 0xff
        return if (order == Endianness.LITTLE) a or (b shl 8) else (a shl 8) or b
    }

    /**
     * Reads 0..0xffffffff in the supplied byte order, or -1 when out of range.
     * The negative sentinel avoids boxing and cannot collide with an unsigned 32-bit value.
     */
    internal fun u32(bytes: IndexedImageBytes, size: Long, at: Long, order: Endianness): Long {
        if (at < 0 || at > size - 4) return -1L
        return bytes.unsignedInt(at, littleEndian = order == Endianness.LITTLE)
    }

    /** Reads a 64-bit value in the supplied byte order, or returns null when out of range. */
    private fun u64(bytes: IndexedImageBytes, size: Long, at: Long, order: Endianness): Long? {
        if (at < 0 || at > size - 8) return null
        var result = 0L
        for (index in 0..7) {
            val shift = if (order == Endianness.LITTLE) index * 8 else (7 - index) * 8
            result = result or ((bytes[at + index.toLong()].toLong() and 0xffL) shl shift)
        }
        return result
    }
}
