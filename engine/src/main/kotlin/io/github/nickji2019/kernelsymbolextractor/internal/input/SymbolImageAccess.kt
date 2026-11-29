package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer

internal sealed interface PreparedSymbolAccess {
    data class Invalid(val state: SourceState, val reason: String,
        val format: DetectedFormat, val steps: List<ArtifactConversionStep>) : PreparedSymbolAccess
    data class Ready(val reader: BoundedReader, val size: Int, val declaredSize: Long,
        val endianness: Endianness, val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>) : PreparedSymbolAccess
}

/** Owns a decoded Image view only during this call; compressed data uses private scratch. */
internal object SymbolImageAccess {
    fun <T> use(source: SourceReader, kind: SourceKind, checkpoint: OperationCheckpoint,
        action: (PreparedSymbolAccess) -> T): T =
        useInternal(source, kind, checkpoint, false, ScratchImageFaults.NONE, action)

    fun <T> useStreaming(source: SourceReader, kind: SourceKind, checkpoint: OperationCheckpoint,
        faults: ScratchImageFaults = ScratchImageFaults.NONE,
        action: (PreparedSymbolAccess) -> T): T =
        useInternal(source, kind, checkpoint, true, faults, action)

    private fun <T> useInternal(source: SourceReader, kind: SourceKind,
        checkpoint: OperationCheckpoint, streaming: Boolean, faults: ScratchImageFaults,
        action: (PreparedSymbolAccess) -> T): T {
        val steps = ArrayList<ArtifactConversionStep>(2)
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        val root = if (prefix.remaining() >= 8 && ArtifactResolver.ascii(prefix, 0, 8) == "ANDROID!")
            DetectedFormat.ANDROID_BOOT else ArtifactResolver.kernelFormat(prefix)
        fun invalid(state: SourceState, reason: String) = action(
            PreparedSymbolAccess.Invalid(state, reason, root, steps.toList()))
        if (kind == SourceKind.ANDROID_BOOT && root != DetectedFormat.ANDROID_BOOT ||
            kind == SourceKind.ARM64_IMAGE && root !in setOf(DetectedFormat.ARM64_IMAGE,
                DetectedFormat.GZIP, DetectedFormat.LZ4_LEGACY))
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        var offset = 0L
        var length = source.size
        var payloadFormat = root
        if (kind == SourceKind.ANDROID_BOOT) {
            if (prefix.remaining() < 44) return invalid(SourceState.SOURCE_CORRUPT,
                "input.boot_corrupt")
            val version = ArtifactResolver.littleInt(prefix, 40)
            val headerSize = ArtifactResolver.littleInt(prefix, 20)
            val kernelSize = if (streaming) ArtifactResolver.littleInt(prefix, 8).toLong() and
                0xffff_ffffL else ArtifactResolver.littleInt(prefix, 8).toLong()
            if (version !in 3..4) return invalid(SourceState.FORMAT_UNSUPPORTED,
                "input.format_unsupported")
            if (headerSize !in 1580..4096 || kernelSize < 1 || source.size < 4096L ||
                kernelSize > source.size - 4096L)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            if (streaming && kernelSize > Int.MAX_VALUE)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            offset = 4096L
            length = kernelSize
            payloadFormat = ArtifactResolver.kernelFormat(source.readFully(offset,
                minOf(length, 64L).toInt()).asReadOnlyBuffer())
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            steps += ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                UInt64.fromBits(offset), UInt64.fromBits(length), payloadFormat,
                UInt64.fromBits(length))
        }
        fun ready(reader: BoundedReader, size: Long): T {
            if (streaming && size > Int.MAX_VALUE)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            if (size < 64L || size > Int.MAX_VALUE) return invalid(SourceState.FORMAT_UNSUPPORTED,
                "input.kernel_format_unsupported")
            val header = reader.readFully(0, 64).asReadOnlyBuffer()
            val checked = ArtifactResolver.imageCheck(header)
            if (checked != null) return invalid(checked, "input.kernel_corrupt")
            val declared = ArtifactResolver.littleLong(header, 16)
            if (declared == 0L) return invalid(SourceState.FORMAT_UNSUPPORTED,
                "symbol.image_size_unavailable")
            val endianness = if (ArtifactResolver.littleLong(header, 24) and 1L == 0L)
                Endianness.LITTLE else Endianness.BIG
            return action(PreparedSymbolAccess.Ready(reader, size.toInt(), declared,
                endianness, root, steps.toList()))
        }
        if (payloadFormat == DetectedFormat.ARM64_IMAGE) {
            if (length > CompressedKernelDecoder.MAX_IMAGE_BYTES && !streaming)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            return ready(SlicedImage(source, offset, length), length)
        }
        if (payloadFormat != DetectedFormat.GZIP && payloadFormat != DetectedFormat.LZ4_LEGACY)
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        return ScratchImage.use(checkpoint, faults) { scratch ->
            val info = try { CompressedKernelDecoder.decodeTo(source, offset, length,
                payloadFormat, checkpoint, if (streaming) Int.MAX_VALUE.toLong() else
                    CompressedKernelDecoder.MAX_IMAGE_BYTES.toLong(), scratch, streaming)
            } catch (problem: CompressedKernelProblem) {
                return@use invalid(problem.state, problem.reason)
            }
            scratch.finish()
            steps += ArtifactConversionStep(if (payloadFormat == DetectedFormat.GZIP)
                ArtifactConversionOperation.GZIP_DECOMPRESS else
                ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS, UInt64.fromBits(0),
                UInt64.fromBits(info.consumed), DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(info.size))
            ready(scratch, info.size)
        }
    }

    private class SlicedImage(private val source: SourceReader, private val start: Long,
        override val size: Long) : BoundedReader {
        override fun readFully(offset: Long, length: Int): ByteChunk {
            if (offset < 0 || length < 1 || offset > size || length.toLong() > size - offset)
                throw InputFailed(StableCode("input.invalid_range"))
            return source.readFully(start + offset, length)
        }
    }
}
