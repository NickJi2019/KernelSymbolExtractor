/*
 * Classifies direct prepared resources before they enter the extraction pipeline.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolTextRecordSyntax
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteOrder

/** Describes a direct resource's classification state, reason, format, and optional size. */
internal data class DirectResourceClassification(
    val state: SourceState,
    val code: String,
    val format: DetectedFormat,
    val resourceSize: Long? = null,
    val endianness: Endianness? = null,
)

/**
 * Classifies caller-selected standalone BTF and symbol-text sources without parsing their facts.
 */
internal object DirectResourceClassifier {
    private const val WINDOW_BYTES = 65_536

    /**
     * Classifies a bounded resource using its source kind, optional BTF target, and address space.
     */
    fun classify(
        source: BoundedReader,
        kind: SourceKind,
        target: BtfTarget?,
        addressSpace: AddressSpace?,
        checkpoint: OperationCheckpoint,
        maxLineBytes: Int = Int.MAX_VALUE,
        faults: DirectResourceFaults = DirectResourceFaults.NONE
    ): DirectResourceClassification {
        require(maxLineBytes > 0)
        return try {
            when (kind) {
                SourceKind.IOMEM -> IomemTextSyntax.classify(source, checkpoint)
                SourceKind.RAW_BTF,
                SourceKind.SYSFS_BTF_VMLINUX ->
                    classifyBtf(
                        source,
                        target ?: throw InputFailed(StableCode("input.source_contract")),
                        checkpoint)

                SourceKind.SYSTEM_MAP,
                SourceKind.KALLSYMS_TEXT,
                SourceKind.PROC_KALLSYMS -> {
                    if (addressSpace == null) throw InputFailed(StableCode("input.source_contract"))
                    classifyText(source, kind, checkpoint, maxLineBytes, faults)
                }

                else -> throw InputFailed(StableCode("input.source_contract"))
            }
        } catch (_: OutOfMemoryError) {
            throw InputFailed(StableCode("resource.allocation_failed"))
        }
    }

    /** Validates a direct BTF resource against the requested BTF target. */
    private fun classifyBtf(
        source: BoundedReader,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): DirectResourceClassification {
        if (source.size == 0L)
            return DirectResourceClassification(
                SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN)
        checkpoint.check()
        val magic = source.readFully(0, minOf(source.size, 2L).toInt()).asReadOnlyBuffer()
        if (!isBtfMagic(magic))
            return DirectResourceClassification(
                SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported", DetectedFormat.UNKNOWN)
        checkpoint.check()
        return when (val candidate =
            ArtifactResolver.inspectBtfCandidate(source, 0, source.size, 0)) {
            ArtifactResolver.Candidate.Noise -> corruptBtf()
            is ArtifactResolver.Candidate.Invalid -> {
                if (candidate.code.value() == "btf.kind_unsupported")
                    DirectResourceClassification(
                        SourceState.FORMAT_UNSUPPORTED,
                        candidate.code.value(),
                        DetectedFormat.RAW_BTF)
                else corruptBtf()
            }

            is ArtifactResolver.Candidate.Valid -> {
                val header = source.readFully(0, 24).asReadOnlyBuffer()
                val order =
                    if (candidate.span.endianness == Endianness.LITTLE) ByteOrder.LITTLE_ENDIAN
                    else ByteOrder.BIG_ENDIAN
                val typeLength =
                    header.duplicate().order(order).getInt(12).toLong() and 0xffff_ffffL
                if (typeLength % 4L != 0L) return corruptBtf()
                if (candidate.span.endianness !=
                    if (target == BtfTarget.AARCH64_LE) Endianness.LITTLE else Endianness.BIG)
                    DirectResourceClassification(
                        SourceState.TARGET_MISMATCH, "btf.target_mismatch", DetectedFormat.RAW_BTF)
                else
                    DirectResourceClassification(
                        SourceState.READY,
                        "resource.ready",
                        DetectedFormat.RAW_BTF,
                        candidate.span.length,
                        candidate.span.endianness)
            }
        }
    }

    /**
     * Classifies a text resource while enforcing line limits and injected construction fault
     * points.
     */
    private fun classifyText(
        source: BoundedReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        maxLineBytes: Int,
        faults: DirectResourceFaults
    ): DirectResourceClassification {
        if (source.size == 0L)
            return DirectResourceClassification(
                SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN)
        faults.beforeStreamingParserInitialization()
        var parser = SymbolTextRecordSyntax.StreamingParser(kind)
        var lineLength = 0L
        var position = 0L
        while (position < source.size) {
            checkpoint.check()
            val count = minOf(WINDOW_BYTES.toLong(), source.size - position).toInt()
            val block = source.readFully(position, count).asReadOnlyBuffer()
            for (index in 0 until count) {
                checkpoint.check()
                val byte = block.get(index)
                if (byte == '\n'.code.toByte()) {
                    when (parser.finish()) {
                        SymbolTextRecordSyntax.StreamLine.EMPTY -> {
                            parser = SymbolTextRecordSyntax.StreamingParser(kind)
                            lineLength = 0L
                        }

                        SymbolTextRecordSyntax.StreamLine.MALFORMED -> return malformedText()
                        SymbolTextRecordSyntax.StreamLine.VALID -> {
                            return DirectResourceClassification(
                                SourceState.READY,
                                "resource.ready",
                                DetectedFormat.SYMBOL_TEXT,
                                source.size)
                        }
                    }
                } else {
                    if (lineLength == maxLineBytes.toLong())
                        return DirectResourceClassification(
                            SourceState.LIMIT_EXCEEDED,
                            "symbol.line_unrepresentable",
                            DetectedFormat.SYMBOL_TEXT)
                    lineLength++
                    parser.offer(byte.toInt() and 0xff)
                }
            }
            position += count
        }
        if (lineLength > 0)
            when (parser.finish()) {
                SymbolTextRecordSyntax.StreamLine.EMPTY -> Unit
                SymbolTextRecordSyntax.StreamLine.MALFORMED -> return malformedText()
                SymbolTextRecordSyntax.StreamLine.VALID ->
                    return DirectResourceClassification(
                        SourceState.READY,
                        "resource.ready",
                        DetectedFormat.SYMBOL_TEXT,
                        source.size)
            }
        return DirectResourceClassification(
            SourceState.SYMBOL_ABSENT, "symbol.no_table", DetectedFormat.SYMBOL_TEXT)
    }

    /** Returns the standard unsupported-format result for malformed text input. */
    private fun malformedText() =
        DirectResourceClassification(
            SourceState.SOURCE_CORRUPT, "symbol.text_malformed", DetectedFormat.SYMBOL_TEXT)

    /** Returns the standard invalid-format result for corrupt BTF input. */
    private fun corruptBtf() =
        DirectResourceClassification(
            SourceState.BTF_CORRUPT, "btf.malformed", DetectedFormat.RAW_BTF)

    /** Checks whether a header buffer begins with the BTF magic value. */
    private fun isBtfMagic(bytes: java.nio.ByteBuffer): Boolean {
        if (bytes.remaining() < 2) return false
        val first = bytes.get(0).toInt() and 0xff
        val second = bytes.get(1).toInt() and 0xff
        return (first == 0x9f && second == 0xeb) || (first == 0xeb && second == 0x9f)
    }
}
