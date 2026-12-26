/*
 * Reads text symbol sources line by line while preserving source locations and status.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader

/** Signals that symbol parsing could not allocate required storage. */
internal class SymbolAllocationFailure : RuntimeException()

/** Strict streaming System.map and kallsyms text reader. */
internal object TextSymbolParser {
    private const val EAGER_MAX_BYTES = 64L * 1024 * 1024
    private const val EAGER_MAX_RECORDS = 1_000_000L
    private const val EAGER_MAX_LINE = 4096

    /** Parses the requested symbol entries from a source reader. */
    fun parse(
        source: SourceReader,
        kind: SourceKind,
        space: AddressSpace,
        wanted: Set<String>,
        checkpoint: OperationCheckpoint
    ): SymbolSourceData {
        val entries = ArrayList<SymbolEntry>()
        val data =
            walk(source, kind, space, checkpoint, streaming = false) { entry ->
                if (entry.name in wanted || entry.name == "_text") entries += entry
            }
        return data.copy(entries = entries)
    }

    /** Walks parsed symbols from a source and passes each entry to the consumer. */
    fun walk(
        source: SourceReader,
        kind: SourceKind,
        space: AddressSpace,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData = walk(source, kind, space, checkpoint, false, accept)

    /** Streams parsed symbols from a source with bounded working storage. */
    fun walkStreaming(
        source: SourceReader,
        kind: SourceKind,
        space: AddressSpace,
        checkpoint: OperationCheckpoint,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData = walk(source, kind, space, checkpoint, true, accept)

    /** Reads source blocks, validates each line, and emits accepted symbol entries. */
    private fun walk(
        source: SourceReader,
        kind: SourceKind,
        space: AddressSpace,
        checkpoint: OperationCheckpoint,
        streaming: Boolean = true,
        accept: (SymbolEntry) -> Unit
    ): SymbolSourceData {
        try {
            if (source.size == 0L)
                return SymbolSourceData(
                    SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN, 0, kind, space)
            if (!streaming && source.size > EAGER_MAX_BYTES)
                throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.text_limit")
            var bytes = ByteArray(4096)
            var lineLength = 0
            var lineStart = 0L
            var lineNumber = 0L
            var records = 0L
            var ordinaryRecords = 0L
            var ordinaryNonZero = 0L

            /** Validates and processes the buffered line ending at the supplied source offset. */
            fun acceptLine(end: Long) {
                checkpoint.check()
                if (!streaming && lineLength > EAGER_MAX_LINE)
                    throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.line_limit")
                val parsed =
                    when (val result = SymbolTextRecordSyntax.parse(bytes, lineLength, kind)) {
                        SymbolTextRecordSyntax.ParsedLine.Empty -> null
                        is SymbolTextRecordSyntax.ParsedLine.Valid -> result.record
                        SymbolTextRecordSyntax.ParsedLine.Malformed ->
                            throw SymbolProblem(SourceState.SOURCE_CORRUPT, "symbol.text_malformed")
                    }
                if (parsed != null) {
                    if (!streaming && records == EAGER_MAX_RECORDS)
                        throw SymbolProblem(SourceState.LIMIT_EXCEEDED, "symbol.record_limit")
                    if (records == Long.MAX_VALUE)
                        throw SymbolProblem(
                            SourceState.LIMIT_EXCEEDED, "symbol.record_unrepresentable")
                    records++
                    if (parsed.module == null) {
                        val absolute = parsed.type == 'A' || parsed.type == 'a'
                        if (!absolute) {
                            ordinaryRecords++
                            if (parsed.address != 0L) ordinaryNonZero++
                        }
                        val location =
                            if (kind == SourceKind.PROC_KALLSYMS)
                                EvidenceLocation.LiveRecord(UInt64.fromBits(lineNumber))
                            else
                                EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(lineStart), UInt64.fromBits(end - lineStart))
                        accept(
                            SymbolEntry(
                                parsed.name,
                                parsed.address,
                                parsed.type,
                                location,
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
                            if (bytes.size == Int.MAX_VALUE)
                                throw SymbolProblem(
                                    SourceState.LIMIT_EXCEEDED, "symbol.line_unrepresentable")
                            bytes =
                                bytes.copyOf(
                                    minOf(Int.MAX_VALUE.toLong(), bytes.size.toLong() * 2L).toInt())
                        }
                        bytes[lineLength++] = byte
                    }
                }
                position += count
            }
            if (lineLength > 0) acceptLine(source.size)
            val state =
                when {
                    ordinaryRecords == 0L -> SourceState.SYMBOL_ABSENT
                    space == AddressSpace.RUNTIME_VIRTUAL && ordinaryNonZero == 0L ->
                        SourceState.REDACTED
                    else -> SourceState.READY
                }
            return SymbolSourceData(
                state,
                when (state) {
                    SourceState.READY -> "symbol.ready"
                    SourceState.REDACTED -> "symbol.redacted"
                    else -> "symbol.no_table"
                },
                if (records > 0) DetectedFormat.SYMBOL_TEXT else DetectedFormat.UNKNOWN,
                source.size,
                kind,
                space)
        } catch (_: OutOfMemoryError) {
            throw SymbolAllocationFailure()
        }
    }
}
