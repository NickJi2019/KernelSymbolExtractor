/*
 * Prepares Android boot or raw kernel inputs as scoped ARM64 image readers and records conversion
 * steps.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.image

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer

/** Defines the invalid and ready outcomes returned when preparing a kernel image. */
internal sealed interface PreparedImageAccess {
    /**
     * Describes an image preparation failure with its source state, stable reason, detected format,
     * and conversions completed.
     */
    data class Invalid(
        val state: SourceState,
        val reason: String,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedImageAccess

    /**
     * Describes a prepared image reader with actual and declared sizes, byte order, source format,
     * and conversion history.
     */
    data class Ready(
        val reader: BoundedReader,
        val size: Long,
        val declaredSize: Long,
        val endianness: Endianness,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedImageAccess
}

/** Material owner result; consumers receive only [access] and borrow it synchronously. */
internal class OwnedPreparedImageAccess
internal constructor(
    val access: PreparedImageAccess,
    private val scratchOwner: ScratchImage?,
) : AutoCloseable {
    /**
     * Closes the prepared-image scope and releases its scratch owner when the image used temporary
     * storage.
     */
    override fun close() {
        scratchOwner?.close()
    }
}

/** Owns a decoded Image view only during this call; compressed data uses private scratch. */
internal object KernelImageAccess {
    /**
     * Prepares an image, runs the callback while any decoded scratch remains owned, and closes
     * temporary storage on return.
     */
    fun <T> use(
        source: SourceReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        action: (PreparedImageAccess) -> T
    ): T = useInternal(source, kind, checkpoint, false, ScratchImageFaults.NONE, false, action)

    /**
     * Prepares an image for incremental consumers, optionally classifying scratch I/O failures as
     * resource failures.
     */
    fun <T> useStreaming(
        source: SourceReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        faults: ScratchImageFaults = ScratchImageFaults.NONE,
        classifyScratchFailures: Boolean = false,
        action: (PreparedImageAccess) -> T
    ): T = useInternal(source, kind, checkpoint, true, faults, classifyScratchFailures, action)

    /** Prepares one reusable Image view. The caller owns and must close the returned value. */
    fun prepareStreaming(
        source: SourceReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        faults: ScratchImageFaults = ScratchImageFaults.NONE,
        classifyScratchFailures: Boolean = false
    ): OwnedPreparedImageAccess {
        val steps = ArrayList<ArtifactConversionStep>(2)
        val prefix =
            if (source.size == 0L) ByteBuffer.allocate(0).asReadOnlyBuffer()
            else source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        val root =
            if (prefix.remaining() >= 8 && ArtifactResolver.ascii(prefix, 0, 8) == "ANDROID!")
                DetectedFormat.ANDROID_BOOT
            else ArtifactResolver.kernelFormat(prefix)

        /**
         * Builds the invalid result passed to the scoped consumer, retaining conversion steps
         * already discovered.
         */
        fun invalid(state: SourceState, reason: String) =
            OwnedPreparedImageAccess(
                PreparedImageAccess.Invalid(state, reason, root, steps.toList()), null)
        if (source.size == 0L) return invalid(SourceState.EMPTY, "input.empty")
        if (kind == SourceKind.ANDROID_BOOT && root != DetectedFormat.ANDROID_BOOT ||
            kind == SourceKind.ARM64_IMAGE &&
                root !in
                    setOf(
                        DetectedFormat.ARM64_IMAGE, DetectedFormat.GZIP, DetectedFormat.LZ4_LEGACY))
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        var offset = 0L
        var length = source.size
        var payload = root
        if (kind == SourceKind.ANDROID_BOOT) {
            if (prefix.remaining() < 44)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            val version = ArtifactResolver.littleInt(prefix, 40)
            val headerSize = ArtifactResolver.littleInt(prefix, 20)
            val kernelSize = ArtifactResolver.littleInt(prefix, 8).toLong() and 0xffff_ffffL
            if (version !in 3..4)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            if (headerSize !in 1580..4096 ||
                kernelSize < 1 ||
                source.size < 4096L ||
                kernelSize > source.size - 4096L)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            offset = 4096L
            length = kernelSize
            payload =
                ArtifactResolver.kernelFormat(
                    source.readFully(offset, minOf(length, 64L).toInt()).asReadOnlyBuffer())
            if (payload == DetectedFormat.UNKNOWN)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            steps +=
                ArtifactConversionStep(
                    ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                    UInt64.fromBits(offset),
                    UInt64.fromBits(length),
                    payload,
                    UInt64.fromBits(length))
        }
        /**
         * Validates the ARM64 image header and supplies a ready reader together with its scratch
         * owner.
         */
        fun ready(
            reader: BoundedReader,
            imageSize: Long,
            owner: ScratchImage? = null
        ): OwnedPreparedImageAccess {
            if (imageSize < 64L) {
                owner?.close()
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            }
            val header = reader.readFully(0, 64).asReadOnlyBuffer()
            val checked = ArtifactResolver.imageCheck(header)
            if (checked != null) {
                owner?.close()
                return invalid(checked, "input.kernel_corrupt")
            }
            val declared = ArtifactResolver.littleLong(header, 16)
            if (declared == 0L) {
                owner?.close()
                return invalid(SourceState.FORMAT_UNSUPPORTED, "symbol.image_size_unavailable")
            }
            val endianness =
                if (ArtifactResolver.littleLong(header, 24) and 1L == 0L) Endianness.LITTLE
                else Endianness.BIG
            return OwnedPreparedImageAccess(
                PreparedImageAccess.Ready(
                    reader, imageSize, declared, endianness, root, steps.toList()),
                owner)
        }
        if (payload == DetectedFormat.ARM64_IMAGE)
            return ready(SlicedImage(source, offset, length), length)
        if (payload != DetectedFormat.GZIP && payload != DetectedFormat.LZ4_LEGACY)
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        val scratch =
            try {
                ScratchImage.create(checkpoint, faults)
            } catch (failure: InputFailed) {
                if (classifyScratchFailures && failure.detail.value().startsWith("scratch."))
                    throw ScratchResourceFailed()
                throw failure
            }
        try {
            val info =
                CompressedKernelDecoder.decodeTo(
                    source,
                    offset,
                    length,
                    payload,
                    checkpoint,
                    Long.MAX_VALUE,
                    scratch,
                    streaming = true)
            scratch.finish()
            steps +=
                ArtifactConversionStep(
                    if (payload == DetectedFormat.GZIP) ArtifactConversionOperation.GZIP_DECOMPRESS
                    else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                    UInt64.fromBits(0),
                    UInt64.fromBits(info.consumed),
                    DetectedFormat.ARM64_IMAGE,
                    UInt64.fromBits(info.size))
            return ready(scratch, info.size, scratch)
        } catch (failure: Throwable) {
            try {
                scratch.close()
            } catch (cleanup: Throwable) {
                cleanup.addSuppressed(failure)
                throw cleanup
            }
            if (failure is InputFailed &&
                classifyScratchFailures &&
                failure.detail.value().startsWith("scratch."))
                throw ScratchResourceFailed()
            throw failure
        }
    }

    /**
     * Detects boot-kernel slices, validates ARM64 headers, decompresses supported payloads, and
     * invokes the action within the scratch lifetime.
     */
    private fun <T> useInternal(
        source: SourceReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        streaming: Boolean,
        faults: ScratchImageFaults,
        classifyScratchFailures: Boolean = false,
        action: (PreparedImageAccess) -> T
    ): T {
        val steps = ArrayList<ArtifactConversionStep>(2)
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        val root =
            if (prefix.remaining() >= 8 && ArtifactResolver.ascii(prefix, 0, 8) == "ANDROID!")
                DetectedFormat.ANDROID_BOOT
            else ArtifactResolver.kernelFormat(prefix)

        /** Passes an invalid image state and reason to the enclosing action. */
        fun invalid(state: SourceState, reason: String) =
            action(PreparedImageAccess.Invalid(state, reason, root, steps.toList()))
        if (kind == SourceKind.ANDROID_BOOT && root != DetectedFormat.ANDROID_BOOT ||
            kind == SourceKind.ARM64_IMAGE &&
                root !in
                    setOf(
                        DetectedFormat.ARM64_IMAGE, DetectedFormat.GZIP, DetectedFormat.LZ4_LEGACY))
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        var offset = 0L
        var length = source.size
        var payloadFormat = root
        if (kind == SourceKind.ANDROID_BOOT) {
            if (prefix.remaining() < 44)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            val version = ArtifactResolver.littleInt(prefix, 40)
            val headerSize = ArtifactResolver.littleInt(prefix, 20)
            val kernelSize =
                if (streaming) ArtifactResolver.littleInt(prefix, 8).toLong() and 0xffff_ffffL
                else ArtifactResolver.littleInt(prefix, 8).toLong()
            if (version !in 3..4)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            if (headerSize !in 1580..4096 ||
                kernelSize < 1 ||
                source.size < 4096L ||
                kernelSize > source.size - 4096L)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            offset = 4096L
            length = kernelSize
            payloadFormat =
                ArtifactResolver.kernelFormat(
                    source.readFully(offset, minOf(length, 64L).toInt()).asReadOnlyBuffer())
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            steps +=
                ArtifactConversionStep(
                    ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                    UInt64.fromBits(offset),
                    UInt64.fromBits(length),
                    payloadFormat,
                    UInt64.fromBits(length))
        }
        /**
         * Validates a reader’s ARM64 header and invokes the enclosing action with image metadata.
         */
        fun ready(reader: BoundedReader, size: Long): T {
            if (size < 64L)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            val header = reader.readFully(0, 64).asReadOnlyBuffer()
            val checked = ArtifactResolver.imageCheck(header)
            if (checked != null) return invalid(checked, "input.kernel_corrupt")
            val declared = ArtifactResolver.littleLong(header, 16)
            if (declared == 0L)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "symbol.image_size_unavailable")
            val endianness =
                if (ArtifactResolver.littleLong(header, 24) and 1L == 0L) Endianness.LITTLE
                else Endianness.BIG
            return action(
                PreparedImageAccess.Ready(reader, size, declared, endianness, root, steps.toList()))
        }
        if (payloadFormat == DetectedFormat.ARM64_IMAGE) {
            if (length > CompressedKernelDecoder.MAX_IMAGE_BYTES && !streaming)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            return ready(SlicedImage(source, offset, length), length)
        }
        if (payloadFormat != DetectedFormat.GZIP && payloadFormat != DetectedFormat.LZ4_LEGACY)
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        return try {
            ScratchImage.use(checkpoint, faults) { scratch ->
                val info =
                    try {
                        CompressedKernelDecoder.decodeTo(
                            source,
                            offset,
                            length,
                            payloadFormat,
                            checkpoint,
                            if (streaming) Long.MAX_VALUE
                            else CompressedKernelDecoder.MAX_IMAGE_BYTES.toLong(),
                            scratch,
                            streaming)
                    } catch (problem: CompressedKernelProblem) {
                        return@use invalid(problem.state, problem.reason)
                    }
                scratch.finish()
                steps +=
                    ArtifactConversionStep(
                        if (payloadFormat == DetectedFormat.GZIP)
                            ArtifactConversionOperation.GZIP_DECOMPRESS
                        else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                        UInt64.fromBits(0),
                        UInt64.fromBits(info.consumed),
                        DetectedFormat.ARM64_IMAGE,
                        UInt64.fromBits(info.size))
                ready(scratch, info.size)
            }
        } catch (failure: InputFailed) {
            if (classifyScratchFailures && failure.detail.value().startsWith("scratch."))
                throw ScratchResourceFailed()
            throw failure
        }
    }

    /** Exposes a bounded subrange of a source reader as an image reader. */
    private class SlicedImage(
        private val source: SourceReader,
        private val start: Long,
        override val size: Long
    ) : BoundedReader {
        /**
         * Translates an image-relative read into a range-checked read from the selected source
         * slice.
         */
        override fun readFully(offset: Long, length: Int): ByteBuffer {
            if (offset < 0 || length < 1 || offset > size || length.toLong() > size - offset)
                throw InputFailed(StableCode("input.invalid_range"))
            return source.readFully(start + offset, length)
        }

        override fun readInto(offset: Long, destination: ByteBuffer) {
            val length = destination.remaining()
            if (offset < 0 || length < 1 || offset > size || length.toLong() > size - offset)
                throw InputFailed(StableCode("input.invalid_range"))
            source.readInto(start + offset, destination)
        }
    }
}
