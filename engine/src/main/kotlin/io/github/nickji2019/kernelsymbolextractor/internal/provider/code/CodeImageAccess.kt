package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import java.nio.ByteOrder

internal class CodeImageProblem(val state: SourceState, val detail: String,
    val format: DetectedFormat) : RuntimeException()

internal data class PreparedCodeImage(val payloadOffset: Long, val payloadSize: Long,
    val effectiveSize: Long, val format: DetectedFormat,
    val steps: List<ArtifactConversionStep>)

/** The single raw Image/Android boot header and mapping rule for both Code paths. */
internal object CodeImageAccess {
    fun prepare(source: BoundedReader, boot: Boolean): PreparedCodeImage {
        if (source.size == 0L)
            throw CodeImageProblem(SourceState.EMPTY, "input.empty", DetectedFormat.UNKNOWN)
        var format = DetectedFormat.UNKNOWN
        var payloadOffset = 0L
        var payloadSize = source.size
        if (boot) {
            val prefix = source.readFully(0, minOf(source.size, 64L).toInt())
                .asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
            if (prefix.remaining() < 8 || (0 until 8).any {
                    prefix.get(it) != "ANDROID!"[it].code.toByte()
                }) throw CodeImageProblem(SourceState.FORMAT_UNSUPPORTED,
                "code.not_android_boot", format)
            format = DetectedFormat.ANDROID_BOOT
            if (source.size < 4096L)
                throw CodeImageProblem(SourceState.SOURCE_CORRUPT, "code.boot_corrupt", format)
            val version = prefix.getInt(40)
            if (version !in 3..4)
                throw CodeImageProblem(SourceState.FORMAT_UNSUPPORTED, "code.boot_version", format)
            val headerSize = prefix.getInt(20)
            val kernelSize = Integer.toUnsignedLong(prefix.getInt(8))
            if (headerSize !in 1580..4096 || kernelSize < 1 ||
                kernelSize > source.size - 4096L)
                throw CodeImageProblem(SourceState.SOURCE_CORRUPT, "code.boot_corrupt", format)
            payloadOffset = 4096L
            payloadSize = kernelSize
        }
        if (payloadSize < 64L)
            throw CodeImageProblem(SourceState.FORMAT_UNSUPPORTED, "code.not_raw_image", format)
        val header = source.readFully(payloadOffset, 64).asReadOnlyBuffer()
            .order(ByteOrder.LITTLE_ENDIAN)
        if ((56..59).map { header.get(it).toInt().toChar() }.joinToString("") != "ARMd")
            throw CodeImageProblem(SourceState.FORMAT_UNSUPPORTED, "code.not_raw_image", format)
        if (!boot) format = DetectedFormat.ARM64_IMAGE
        val declared = header.getLong(16)
        val flags = header.getLong(24)
        if (declared < 0L || declared in 1L..63L)
            throw CodeImageProblem(SourceState.SOURCE_CORRUPT, "code.image_size", format)
        if (flags ushr 4 != 0L || listOf(32, 40, 48).any { header.getLong(it) != 0L })
            throw CodeImageProblem(if (boot) SourceState.SOURCE_CORRUPT
                else SourceState.FORMAT_UNSUPPORTED, "code.image_flags", format)
        if (flags and 1L != 0L)
            throw CodeImageProblem(SourceState.TARGET_MISMATCH, "code.big_endian", format)
        val effective = if (declared == 0L) payloadSize else minOf(declared, payloadSize)
        val steps = if (boot) listOf(ArtifactConversionStep(
            ArtifactConversionOperation.BOOT_KERNEL_SLICE,
            UInt64.fromBits(payloadOffset), UInt64.fromBits(payloadSize),
            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(payloadSize))) else emptyList()
        return PreparedCodeImage(payloadOffset, payloadSize, effective, format, steps)
    }

    fun prepare(image: Arm64Image): PreparedCodeImage {
        val format = image.origin().format()
        val declared = image.declaredImageSize().toBits()
        if (declared < 0L || declared in 1L..63L)
            throw CodeImageProblem(SourceState.SOURCE_CORRUPT, "code.image_size", format)
        if (image.endianness() == Endianness.BIG)
            throw CodeImageProblem(SourceState.TARGET_MISMATCH, "code.big_endian", format)
        val effective = if (declared == 0L) image.size() else minOf(declared, image.size())
        return PreparedCodeImage(0L, image.size(), effective, format, image.origin().steps())
    }

    fun mappedOffset(image: PreparedCodeImage, textImageOffset: Long, range: CodeRange): Long? {
        val start = textImageOffset + range.start().toBits()
        val end = textImageOffset + range.end().toBits()
        if (java.lang.Long.compareUnsigned(start, textImageOffset) < 0 ||
            java.lang.Long.compareUnsigned(end, textImageOffset) < 0 ||
            java.lang.Long.compareUnsigned(end, image.effectiveSize) > 0) return null
        return start
    }
}
