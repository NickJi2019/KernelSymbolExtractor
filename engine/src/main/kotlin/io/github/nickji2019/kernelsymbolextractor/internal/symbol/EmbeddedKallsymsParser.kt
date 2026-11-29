package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.OwnedImageReader
import io.github.nickji2019.kernelsymbolextractor.internal.input.DecodedKernelImage
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.charset.StandardCharsets

internal data class EmbeddedImage(val reader: BoundedReader, val size: Int,
    val declaredSize: Long, val endianness: Endianness, val format: DetectedFormat,
    val steps: List<ArtifactConversionStep>)

internal class TokenScanMetrics {
    var scannedBytes: Long = 0
        internal set
    var candidateProbes: Long = 0
        internal set
    var maxResidentParts: Int = 0
        internal set
}

/** Recovers only structurally unique kallsyms tables from a prepared ARM64 Image. */
internal object EmbeddedKallsymsParser {
    private const val ALIGN = 8
    private const val MAX_SYMBOLS = 1_000_000
    private const val MAX_TOKEN = 256
    private const val MAX_NAME = 4096
    private const val MAX_WORK = 67_108_864
    private const val MARKER_WINDOW = 4 * 1024 * 1024
    private const val NAME_SEARCH = 0x40000
    private val types = "aAbBcCdDeEfFgGiInNpPrRsStTuUvVwW?-".toSet()
    private val digitRun = (0..9).flatMap { listOf(('0'.code + it).toByte(), 0.toByte()) }
        .toByteArray()

    private class Work(private val checkpoint: OperationCheckpoint) {
        private var count = 0
        fun tick(amount: Int = 1) {
            checkpoint.check()
            if (amount < 0 || count > MAX_WORK - amount)
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.scan_limit")
            count += amount
        }
    }

    private data class TokenSpan(val offset: Long, val length: Long)
    private data class Tokens(val start: Int, val index: Int, val values: Array<TokenSpan>)
    private data class Names(val countAt: Int, val count: Int, val first: Int,
        val markerAt: Int, val markers: List<Int>, val tokens: Array<TokenSpan>,
        val tokenIndex: Int, val uleb: Boolean)
    private data class Candidate(val names: Names, val mode: String, val tableAt: Int,
        val end: Int) {
        fun equivalent(other: Candidate): Boolean = tableAt == other.tableAt && end == other.end &&
            names.countAt == other.names.countAt && names.count == other.names.count &&
            names.uleb == other.names.uleb && mode == other.mode
    }

    fun parse(image: PreparedSymbolImage.Ready, kind: SourceKind, wanted: Set<String>,
        checkpoint: OperationCheckpoint): SymbolSourceData = parse(EmbeddedImage(
            OwnedImageReader(DecodedKernelImage(image.bytes, image.size, 0), checkpoint),
            image.size, image.declaredSize, image.endianness, image.format, image.steps),
            kind, wanted, checkpoint)

    fun parse(image: EmbeddedImage, kind: SourceKind, wanted: Set<String>,
        checkpoint: OperationCheckpoint): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data = scan(image, kind, wanted, checkpoint, false, { entries += it })
        return if (data.state == SourceState.READY) data.copy(entries = entries) else data
    }

    fun walk(image: EmbeddedImage, kind: SourceKind,
        checkpoint: OperationCheckpoint, accept: (SymbolEntry) -> Unit): SymbolSourceData =
        scan(image, kind, null, checkpoint, false, accept)

    fun walkTokenStreaming(image: EmbeddedImage, kind: SourceKind,
        checkpoint: OperationCheckpoint, accept: (SymbolEntry) -> Unit,
        metrics: TokenScanMetrics? = null): SymbolSourceData =
        scan(image, kind, null, checkpoint, true, accept, metrics)

    private fun scan(image: EmbeddedImage, kind: SourceKind, wanted: Set<String>?,
        checkpoint: OperationCheckpoint, streamingTokens: Boolean,
        accept: (SymbolEntry) -> Unit, metrics: TokenScanMetrics? = null): SymbolSourceData {
        val bytes = IndexedImageBytes(image.reader, image.size)
        val size = image.size
        val order = image.endianness
        val work = Work(checkpoint)
        var nameTables = 0
        var selected: Candidate? = null
        for (token in tokenCandidates(bytes, size, order, work, streamingTokens, checkpoint,
            metrics)) {
            val lower = maxOf(0, token.start - MARKER_WINDOW)
            var markerAt = align(lower)
            while (markerAt + 4 <= token.start) {
                work.tick()
                val markers = readMarkers(bytes, size, markerAt, token.start, order)
                if (markers != null) {
                    val minimum = (markers.size - 1) * 256 + 1
                    val maximum = minOf(MAX_SYMBOLS, markers.size * 256)
                    val approximate = markerAt - markers.last()
                    if (approximate >= 8) {
                        var countAt = approximate and -ALIGN
                        val floor = maxOf(0, approximate - NAME_SEARCH)
                        while (countAt >= floor) {
                            work.tick()
                            val count = u32(bytes, size, countAt, order)
                            if (count != null && count in minimum..maximum &&
                                zero(bytes, size, countAt + 4, countAt + 8)) {
                                var ordinaryNamesSeen = false
                                for (uleb in listOf(false, true)) {
                                    val nameLayout = parseNames(bytes, size, countAt + 8,
                                        count, markerAt, markers, token.values, uleb, work)
                                        ?: continue
                                    if (uleb && !nameLayout && ordinaryNamesSeen) continue
                                    if (!uleb) ordinaryNamesSeen = true
                                    nameTables++
                                    val block = Names(countAt, count, countAt + 8,
                                        markerAt, markers, token.values, token.index, uleb)
                                    for (mode in listOf("old-absolute", "old-relative",
                                        "old-percpu", "new-absolute", "new-relative",
                                        "new-percpu")) {
                                        val candidate = decodeAddresses(bytes, size,
                                            image.declaredSize, order, block, token,
                                            mode, work) ?: continue
                                        if (selected != null) {
                                            if (!selected.equivalent(candidate))
                                                return data(SourceState.SYMBOL_AMBIGUOUS,
                                                    "symbol.ambiguous", image, kind)
                                            continue
                                        }
                                        selected = candidate
                                    }
                                }
                            }
                            countAt -= ALIGN
                        }
                    }
                }
                markerAt += ALIGN
            }
        }
        if (selected != null) {
            if (!emitEntries(bytes, size, image, selected, wanted, work, accept))
                return data(SourceState.SOURCE_CORRUPT, "symbol.address_table_corrupt", image, kind)
            return data(SourceState.READY, "symbol.ready", image, kind)
        }
        return if (nameTables > 0) data(SourceState.SOURCE_CORRUPT,
            "symbol.address_table_corrupt", image, kind)
        else data(SourceState.SYMBOL_ABSENT, "symbol.no_table", image, kind)
    }

    private fun data(state: SourceState, reason: String, image: EmbeddedImage,
        kind: SourceKind, entries: List<SymbolEntry> = emptyList()) = SymbolSourceData(
        state, reason, image.format, null, kind, AddressSpace.STATIC_VIRTUAL,
        entries, image.steps)

    private fun parseTokens(bytes: IndexedImageBytes, size: Int, start: Int, digitAt: Int,
        order: Endianness): Tokens? {
        if (start and 7 != 0) return null
        val values = Array(256) { TokenSpan(0, 0) }
        val offsets = IntArray(256)
        var cursor = start
        for (index in 0 until 256) {
            offsets[index] = cursor - start
            if (index == '0'.code && cursor != digitAt) return null
            val endLimit = minOf(size, cursor + MAX_TOKEN + 1)
            var end = cursor
            while (end < endLimit && bytes[end] != 0.toByte()) end++
            if (end == cursor || end == endLimit) return null
            if ((cursor until end).any { bytes[it].toInt() !in 0x20..0x7e }) return null
            values[index] = TokenSpan(cursor.toLong(), (end - cursor).toLong())
            cursor = end + 1
        }
        val indexAt = align(cursor)
        if (!zero(bytes, size, cursor, indexAt) || indexAt > size - 512) return null
        for (index in 0 until 256) if (u16(bytes, size, indexAt + 2 * index,
            order) != offsets[index]) return null
        return Tokens(start, indexAt, values)
    }

    private data class TokenPart(val start: Int, val length: Int,
        val lastNonPrintable: Int, val first: Byte)
    private data class PendingDigits(val start: Int, val due: Long)

    private fun tokenCandidates(bytes: IndexedImageBytes, size: Int, order: Endianness,
        work: Work, streaming: Boolean, checkpoint: OperationCheckpoint,
        metrics: TokenScanMetrics?): Sequence<Tokens> = sequence {
        if (!streaming) {
            var cursor = 0
            while (cursor <= size - digitRun.size) {
                checkpoint.check()
                if (bytes[cursor] == digitRun[0] && matches(bytes, size, cursor, digitRun)) {
                    var start = align(maxOf(0, cursor - '0'.code * (MAX_TOKEN + 1)))
                    while (start <= cursor) {
                        work.tick()
                        parseTokens(bytes, size, start, cursor, order)?.let { yield(it) }
                        start += ALIGN
                    }
                }
                cursor++
            }
            return@sequence
        }
        val parts = ArrayDeque<TokenPart>(256)
        val pending = ArrayDeque<PendingDigits>()
        var segmentStart = 0
        var lastNonPrintable = -1
        var first = 0.toByte()
        var nulCount = 0L
        var candidateProbes = 0L
        for (at in 0 until size) {
            if (at and 0xffff == 0) checkpoint.check()
            val value = bytes[at]
            if (value != 0.toByte()) {
                if (at == segmentStart) first = value
                if (value.toInt() !in 0x20..0x7e) lastNonPrintable = at
                continue
            }
            val length = at - segmentStart
            nulCount++
            if (length == 0) {
                parts.clear()
                pending.clear()
            } else {
                if (parts.size == 256) parts.removeFirst()
                parts.addLast(TokenPart(segmentStart, length, lastNonPrintable, first))
                if (metrics != null && parts.size > metrics.maxResidentParts)
                    metrics.maxResidentParts = parts.size
                if (pending.isNotEmpty() && pending.first().due == nulCount) {
                    val due = pending.removeFirst()
                    val snapshot = parts.toList()
                    if (snapshot.size == 256) {
                        candidateProbes++
                        checkedTokens(bytes, size, order, due.start, at, snapshot)?.let { yield(it) }
                    }
                }
                if (first == '9'.code.toByte() && length == 1 && parts.size >= 10) {
                    val tail = parts.takeLast(10)
                    if (tail.indices.all { index ->
                        tail[index].length == 1 && tail[index].first == ('0'.code + index).toByte()
                    }) pending.addLast(PendingDigits(tail.first().start, nulCount + 198))
                }
            }
            segmentStart = at + 1
            lastNonPrintable = -1
            first = 0
        }
        metrics?.scannedBytes = size.toLong()
        metrics?.candidateProbes = candidateProbes
    }

    private fun checkedTokens(bytes: IndexedImageBytes, size: Int, order: Endianness,
        digitAt: Int, finalNul: Int, parts: List<TokenPart>): Tokens? {
        val after = finalNul.toLong() + 1
        val indexAt = ((after + 7) and -8L)
        if (indexAt > size.toLong() - 512 || !zero(bytes, size, after.toInt(), indexAt.toInt()))
            return null
        val offset48 = u16(bytes, size, indexAt.toInt() + 96, order) ?: return null
        val start = digitAt.toLong() - offset48
        val first = parts[0]
        // The preceding marker can end in a nonzero byte, so token zero may begin inside this segment.
        if (start < first.start || start >= first.start.toLong() + first.length ||
            first.lastNonPrintable.toLong() >= start || parts[48].start != digitAt ||
            start and 7L != 0L) return null
        val spans = Array(256) { TokenSpan(0, 0) }
        for (index in 0 until 256) {
            val part = parts[index]
            val expected = u16(bytes, size, indexAt.toInt() + index * 2, order) ?: return null
            val tokenStart = if (index == 0) start else part.start.toLong()
            val tokenLength = part.start.toLong() + part.length - tokenStart
            if (tokenLength <= 0 || index != 0 && part.lastNonPrintable >= part.start ||
                tokenStart - start != expected.toLong() ||
                tokenStart + tokenLength >= after) return null
            spans[index] = TokenSpan(tokenStart, tokenLength)
        }
        return Tokens(start.toInt(), indexAt.toInt(), spans)
    }

    private fun readMarkers(bytes: IndexedImageBytes, size: Int, start: Int, limit: Int,
        order: Endianness): List<Int>? {
        if (start and 7 != 0 || start + 4 > limit) return null
        if (u32(bytes, size, start, order) != 0) return null
        val markers = ArrayList<Int>()
        markers += 0
        var cursor = start + 4
        while (cursor + 4 <= limit && markers.size < (MAX_SYMBOLS + 255) / 256) {
            val next = u32(bytes, size, cursor, order) ?: break
            val delta = next - markers.last()
            if (next <= markers.last() || delta !in 0x200..0x40000) break
            markers += next
            cursor += 4
        }
        if (align(cursor) != limit || !zero(bytes, size, cursor, limit)) return null
        return markers
    }

    private fun parseNames(bytes: IndexedImageBytes, size: Int, start: Int, count: Int,
        markerAt: Int, markers: List<Int>, tokens: Array<TokenSpan>, uleb: Boolean,
        work: Work): Boolean? {
        var hasText = false
        var hasEnd = false
        var extension = false
        val valid = visitNames(bytes, size, start, count, markerAt, markers, tokens, uleb,
            work) { _, type, name, extended ->
            if (extended) extension = true
            if (name == "_text") hasText = true
            if (name == "_end") hasEnd = true
            type in types
        }
        return if (valid && hasText && hasEnd) extension else null
    }

    private fun visitNames(bytes: IndexedImageBytes, size: Int, start: Int, count: Int,
        markerAt: Int, markers: List<Int>, tokens: Array<TokenSpan>, uleb: Boolean,
        work: Work, accept: (Int, Char, String, Boolean) -> Boolean): Boolean {
        if (count !in 1..MAX_SYMBOLS || markers.size != (count + 255) / 256) return false
        val decoded = ByteArray(MAX_NAME + 1)
        var cursor = start
        for (index in 0 until count) {
            work.tick()
            if (index % 256 == 0 && cursor - start != markers[index / 256]) return false
            if (cursor >= markerAt) return false
            var length = bytes[cursor++].toInt() and 0xff
            var extended = false
            if (uleb && length and 0x80 != 0) {
                if (cursor >= markerAt || bytes[cursor].toInt() and 0x80 != 0) return false
                length = (length and 0x7f) or ((bytes[cursor++].toInt() and 0xff) shl 7)
                extended = true
            }
            if (length == 0 || length > 0x3fff || cursor > markerAt - length) return false
            var used = 0
            for (at in cursor until cursor + length) {
                work.tick()
                val token = tokens[bytes[at].toInt() and 0xff]
                if (token.length > MAX_NAME - used) return false
                for (part in 0 until token.length.toInt())
                    decoded[used + part] = bytes[(token.offset + part).toInt()]
                used += token.length.toInt()
            }
            work.tick(used)
            if (used < 2) return false
            val type = decoded[0].toInt().toChar()
            if (type !in types || (1 until used).any {
                (decoded[it].toInt() and 0xff) !in 0x21..0x7e
            }) return false
            if (!accept(index, type, String(decoded, 1, used - 1, StandardCharsets.US_ASCII),
                    extended)) return false
            cursor += length
        }
        return align(cursor) == markerAt && zero(bytes, size, cursor, markerAt)
    }

    private data class AddressLayout(val tableAt: Int, val baseAt: Int, val width: Int,
        val base: Long, val end: Int)

    private fun layout(bytes: IndexedImageBytes, size: Int, order: Endianness,
        names: Names, tokens: Tokens, mode: String): AddressLayout? {
        val relative = !mode.endsWith("absolute")
        val old = mode.startsWith("old")
        val width = if (relative) 4 else 8
        val tableBytes = names.count.toLong() * width
        if (tableBytes > Int.MAX_VALUE) return null
        val tableAt = if (old) {
            if (relative) names.countAt - 8 - align(tableBytes.toInt())
            else names.countAt - align(tableBytes.toInt())
        } else align(tokens.index + 512)
        val baseAt = if (relative) {
            if (old) names.countAt - 8 else align(tableAt + tableBytes.toInt())
        } else -1
        val tableEnd = tableAt.toLong() + tableBytes
        if (tableAt < 0 || tableEnd > size || (old && tableEnd > names.countAt) ||
            (!old && tableAt < tokens.index + 512) ||
            (relative && (baseAt < tableEnd || baseAt > size - 8)) ||
            (old && relative && !zero(bytes, size, tableEnd.toInt(), baseAt)) ||
            (old && !relative && !zero(bytes, size, tableEnd.toInt(), names.countAt)) ||
            (!old && relative && !zero(bytes, size, tableEnd.toInt(), baseAt))) return null
        val base = if (relative) u64(bytes, size, baseAt, order) ?: return null else 0L
        return AddressLayout(tableAt, baseAt, width, base,
            if (relative) baseAt + 8 else tableEnd.toInt())
    }

    private fun entryAddress(bytes: IndexedImageBytes, size: Int, order: Endianness,
        index: Int, mode: String, layout: AddressLayout): Pair<Long, Boolean>? {
        val offset = layout.tableAt + index * layout.width
        val relative = layout.width == 4
        val raw = if (relative) u32(bytes, size, offset, order)?.toLong() ?: return null
            else u64(bytes, size, offset, order) ?: return null
        val absolutePerCpu = mode.endsWith("percpu") && raw.toInt() >= 0
        val address = when {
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

    private fun decodeAddresses(bytes: IndexedImageBytes, size: Int, imageSize: Long,
        order: Endianness, names: Names, tokens: Tokens, mode: String,
        work: Work): Candidate? {
        val addressLayout = layout(bytes, size, order, names, tokens, mode) ?: return null
        var text: Long? = null
        var end: Long? = null
        var lastOrdinary: Long? = null
        var firstOrdinary: Long? = null
        val valid = visitNames(bytes, size, names.first, names.count, names.markerAt,
            names.markers, names.tokens, names.uleb, work) { index, type, name, _ ->
            val decoded = entryAddress(bytes, size, order, index, mode, addressLayout)
                ?: return@visitNames false
            val (address, absolutePerCpu) = decoded
            val ordinary = type != 'A' && type != 'a' && !absolutePerCpu
            if (ordinary && address != 0L) {
                if (lastOrdinary != null && java.lang.Long.compareUnsigned(address,
                        lastOrdinary!!) < 0) return@visitNames false
                if (firstOrdinary == null) firstOrdinary = address
                lastOrdinary = address
            }
            if (ordinary && name == "_text" && address != 0L) {
                if (text != null && text != address) return@visitNames false
                text = address
            }
            if (ordinary && name == "_end" && address != 0L) {
                if (end != null && end != address) return@visitNames false
                end = address
            }
            true
        }
        if (!valid) return null
        val startText = text ?: return null
        val stopText = end ?: return null
        if (java.lang.Long.compareUnsigned(stopText, startText) <= 0 ||
            stopText.toULong() - startText.toULong() != imageSize.toULong() ||
            (addressLayout.width == 4 && addressLayout.base != startText) ||
            firstOrdinary != null && java.lang.Long.compareUnsigned(firstOrdinary!!, startText) < 0 ||
            lastOrdinary != null && java.lang.Long.compareUnsigned(lastOrdinary!!, stopText) > 0)
            return null
        return Candidate(names, mode, addressLayout.tableAt, addressLayout.end)
    }

    private fun emitEntries(bytes: IndexedImageBytes, size: Int, image: EmbeddedImage,
        candidate: Candidate, wanted: Set<String>?, work: Work,
        accept: (SymbolEntry) -> Unit): Boolean {
        val names = candidate.names
        val order = image.endianness
        val addressLayout = layout(bytes, size, order, names,
            Tokens(0, names.tokenIndex, names.tokens), candidate.mode) ?: return false
        return visitNames(bytes, size, names.first, names.count, names.markerAt,
            names.markers, names.tokens, names.uleb, work) { index, type, name, _ ->
            val decoded = entryAddress(bytes, size, order, index, candidate.mode, addressLayout)
                ?: return@visitNames false
            val (address, absolutePerCpu) = decoded
            if (wanted == null || name in wanted || name == "_text" || name == "_end") {
                val location = EvidenceLocation.ArtifactByteRange(UInt64.fromBits(
                    (addressLayout.tableAt + index * addressLayout.width).toLong()),
                    UInt64.fromBits(addressLayout.width.toLong()))
                val supports = if (addressLayout.width == 4) listOf(SupportObservation(
                    ProbeSpec.SymbolAddress("_text", AddressSpace.STATIC_VIRTUAL),
                    FactValue.AddressValue(UInt64.fromBits(addressLayout.base),
                        AddressSpace.STATIC_VIRTUAL),
                    EvidenceLocation.ArtifactByteRange(UInt64.fromBits(addressLayout.baseAt.toLong()),
                        UInt64.fromBits(8)), EvidenceFamily.SYMBOL_TABLE, emptyList()))
                    else emptyList()
                accept(SymbolEntry(name, address, type, location, supports,
                    type == 'A' || type == 'a' || absolutePerCpu,
                    if (absolutePerCpu) SymbolCategory.PERCPU else textCategory(type)))
            }
            true
        }
    }

    private fun align(value: Int): Int = (value + ALIGN - 1) and -ALIGN

    private fun matches(bytes: IndexedImageBytes, size: Int, at: Int, pattern: ByteArray): Boolean =
        at >= 0 && at <= size - pattern.size && pattern.indices.all { bytes[at + it] == pattern[it] }

    private fun zero(bytes: IndexedImageBytes, size: Int, from: Int, to: Int): Boolean =
        from >= 0 && to >= from && to <= size && (from until to).all { bytes[it] == 0.toByte() }

    private fun u16(bytes: IndexedImageBytes, size: Int, at: Int, order: Endianness): Int? {
        if (at < 0 || at > size - 2) return null
        val a = bytes[at].toInt() and 0xff
        val b = bytes[at + 1].toInt() and 0xff
        return if (order == Endianness.LITTLE) a or (b shl 8) else (a shl 8) or b
    }

    private fun u32(bytes: IndexedImageBytes, size: Int, at: Int, order: Endianness): Int? {
        if (at < 0 || at > size - 4) return null
        var result = 0
        for (index in 0..3) {
            val shift = if (order == Endianness.LITTLE) index * 8 else (3 - index) * 8
            result = result or ((bytes[at + index].toInt() and 0xff) shl shift)
        }
        return result
    }

    private fun u64(bytes: IndexedImageBytes, size: Int, at: Int, order: Endianness): Long? {
        if (at < 0 || at > size - 8) return null
        var result = 0L
        for (index in 0..7) {
            val shift = if (order == Endianness.LITTLE) index * 8 else (7 - index) * 8
            result = result or ((bytes[at + index].toLong() and 0xffL) shl shift)
        }
        return result
    }
}
