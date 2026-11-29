package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal class SymbolAllocationFailure : RuntimeException()

/** Strict streaming System.map and kallsyms text reader. */
internal object TextSymbolParser {
    private const val EAGER_MAX_BYTES = 64L * 1024 * 1024
    private const val EAGER_MAX_RECORDS = 1_000_000L
    private const val EAGER_MAX_LINE = 4096

    fun parse(source: SourceReader, kind: SourceKind, space: AddressSpace,
        wanted: Set<String>, checkpoint: OperationCheckpoint): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data = walk(source, kind, space, checkpoint, streaming = false) { entry ->
            if (entry.name in wanted || entry.name == "_text") entries += entry
        }
        return data.copy(entries = entries)
    }

    fun walk(source: SourceReader, kind: SourceKind, space: AddressSpace,
        checkpoint: OperationCheckpoint, accept: (SymbolEntry) -> Unit): SymbolSourceData =
        walk(source, kind, space, checkpoint, false, accept)

    fun walkStreaming(source: SourceReader, kind: SourceKind, space: AddressSpace,
        checkpoint: OperationCheckpoint, accept: (SymbolEntry) -> Unit): SymbolSourceData =
        walk(source, kind, space, checkpoint, true, accept)

    private fun walk(source: SourceReader, kind: SourceKind, space: AddressSpace,
        checkpoint: OperationCheckpoint, streaming: Boolean = true,
        accept: (SymbolEntry) -> Unit): SymbolSourceData {
        try {
        if (source.size == 0L) return SymbolSourceData(SourceState.EMPTY, "input.empty",
            DetectedFormat.UNKNOWN, 0, kind, space)
        if (!streaming && source.size > EAGER_MAX_BYTES)
            throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.text_limit")
        var bytes = ByteArray(4096)
        var lineLength = 0
        var lineStart = 0L
        var lineNumber = 0L
        var records = 0L
        var ordinaryRecords = 0L
        var ordinaryNonZero = 0L

        fun acceptLine(end: Long) {
            checkpoint.check()
            if (!streaming && lineLength > EAGER_MAX_LINE)
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.line_limit")
            val length = if (lineLength > 0 && bytes[lineLength - 1] == 13.toByte())
                lineLength - 1 else lineLength
            val line = try {
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, length)).toString().trim(' ', '\t')
            } catch (_: CharacterCodingException) {
                throw SymbolProblem(SourceState.SOURCE_CORRUPT, "symbol.text_malformed")
            }
            if (line.isNotEmpty()) {
                val parts = line.split(Regex("[ \\t]+"))
                if (parts.size !in 3..4 || parts[0].length !in 1..16 ||
                    !parts[0].all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } ||
                    parts[1].length != 1 || parts[2].isEmpty() || parts[2].any {
                        it.isWhitespace() || it.isISOControl()
                    } ||
                    (parts.size == 4 && (kind == SourceKind.SYSTEM_MAP ||
                        parts[3].length < 3 || !parts[3].startsWith('[') ||
                        !parts[3].endsWith(']'))))
                    throw SymbolProblem(SourceState.SOURCE_CORRUPT, "symbol.text_malformed")
                val address = try { java.lang.Long.parseUnsignedLong(parts[0], 16) }
                    catch (_: NumberFormatException) {
                        throw SymbolProblem(SourceState.SOURCE_CORRUPT, "symbol.text_malformed")
                    }
                if (!streaming && records == EAGER_MAX_RECORDS) throw SymbolProblem(
                    SourceState.LIMIT_EXCEEDED, "symbol.record_limit")
                if (records == Long.MAX_VALUE) throw SymbolProblem(SourceState.LIMIT_EXCEEDED,
                    "symbol.record_unrepresentable")
                records++
                if (parts.size == 3) {
                    val absolute = parts[1] == "A" || parts[1] == "a"
                    if (!absolute) {
                        ordinaryRecords++
                        if (address != 0L) ordinaryNonZero++
                    }
                    val location = if (kind == SourceKind.PROC_KALLSYMS)
                        EvidenceLocation.LiveRecord(UInt64.fromBits(lineNumber))
                    else EvidenceLocation.ArtifactByteRange(UInt64.fromBits(lineStart),
                        UInt64.fromBits(end - lineStart))
                    accept(SymbolEntry(parts[2], address, parts[1][0], location,
                        absolute = absolute))
                }
            }
            lineNumber++
            lineLength = 0
            lineStart = end
        }

        var position = 0L
        while (position < source.size) {
            checkpoint.check()
            val count = minOf(65_536L, source.size - position).toInt()
            val block = source.readFully(position, count).asReadOnlyBuffer()
            for (index in 0 until count) {
                val byte = block.get(index)
                if (byte == 10.toByte()) acceptLine(position + index + 1L)
                else {
                    if (lineLength == bytes.size) {
                        if (!streaming && bytes.size >= EAGER_MAX_LINE)
                            throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.line_limit")
                        if (bytes.size == Int.MAX_VALUE) throw SymbolProblem(
                            SourceState.LIMIT_EXCEEDED, "symbol.line_unrepresentable")
                        bytes = bytes.copyOf(minOf(Int.MAX_VALUE.toLong(),
                            bytes.size.toLong() * 2L).toInt())
                    }
                    bytes[lineLength++] = byte
                }
            }
            position += count
        }
        if (lineLength > 0) acceptLine(source.size)
        val state = when {
            ordinaryRecords == 0L -> SourceState.SYMBOL_ABSENT
            space == AddressSpace.RUNTIME_VIRTUAL && ordinaryNonZero == 0L -> SourceState.REDACTED
            else -> SourceState.READY
        }
        return SymbolSourceData(state, when (state) {
            SourceState.READY -> "symbol.ready"
            SourceState.REDACTED -> "symbol.redacted"
            else -> "symbol.no_table"
        }, if (records > 0) DetectedFormat.SYMBOL_TEXT else DetectedFormat.UNKNOWN,
            source.size, kind, space)
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }
}
