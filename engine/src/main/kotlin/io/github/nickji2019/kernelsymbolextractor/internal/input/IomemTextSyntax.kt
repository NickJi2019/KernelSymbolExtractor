/*
 * Recognizes iomem text syntax and returns a bounded resource classification.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint

/** Streaming format recognition only; it does not interpret labels as physical-load evidence. */
internal object IomemTextSyntax {
    /** Classifies the source as a valid iomem text resource or returns its format failure. */
    fun classify(
        source: BoundedReader,
        checkpoint: OperationCheckpoint
    ): DirectResourceClassification {
        if (source.size == 0L)
            return DirectResourceClassification(
                SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN)
        var phase = 0
        var digits = 0
        var first = 0L
        var last = 0L
        var label = false
        /** Returns the unsupported-format classification used for malformed iomem text. */
        fun malformed() =
            DirectResourceClassification(
                SourceState.FORMAT_UNSUPPORTED, "iomem.text_malformed", DetectedFormat.UNKNOWN)

        var position = 0L
        while (position < source.size) {
            checkpoint.check()
            val count = minOf(65536L, source.size - position).toInt()
            val bytes = source.readFully(position, count).asReadOnlyBuffer()
            repeat(count) { index ->
                checkpoint.check()
                val value = bytes[index].toInt() and 255
                val hex =
                    when (value) {
                        in 48..57 -> value - 48
                        in 65..70 -> value - 55
                        in 97..102 -> value - 87
                        else -> -1
                    }
                when (phase) {
                    0 ->
                        if (value == 32 || value == 9 || value == 10 || value == 13) Unit
                        else if (hex >= 0) {
                            phase = 1
                            first = hex.toLong()
                            digits = 1
                        } else return malformed()

                    1 ->
                        if (hex >= 0 && digits < 16) {
                            first = (first shl 4) or hex.toLong()
                            digits++
                        } else if (value == 45) {
                            phase = 2
                            digits = 0
                        } else return malformed()

                    2 ->
                        if (hex >= 0 && digits < 16) {
                            last = (last shl 4) or hex.toLong()
                            digits++
                        } else if (digits > 0 && (value == 32 || value == 9 || value == 58)) {
                            if (java.lang.Long.compareUnsigned(last, first) < 0) return malformed()
                            phase = if (value == 58) 4 else 3
                        } else return malformed()

                    3 ->
                        if (value == 58) phase = 4
                        else if (value != 32 && value != 9) return malformed()
                    4 ->
                        if (value == 10 || value == 13) {
                            if (label)
                                return DirectResourceClassification(
                                    SourceState.READY,
                                    "resource.ready",
                                    DetectedFormat.IOMEM_TEXT,
                                    source.size)
                            return malformed()
                        } else if (value < 32 || value > 126) return malformed()
                        else if (value != 32) label = true
                }
            }
            position += count
        }
        return if (phase == 4 && label)
            DirectResourceClassification(
                SourceState.READY, "resource.ready", DetectedFormat.IOMEM_TEXT, source.size)
        else malformed()
    }
}
