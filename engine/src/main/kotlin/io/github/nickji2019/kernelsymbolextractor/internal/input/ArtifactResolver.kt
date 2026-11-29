package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalReadFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteBuffer

internal class TargetMismatch : RuntimeException()
internal class ScratchResourceFailed : RuntimeException()

internal sealed interface PreparedSymbolImage {
    data class Invalid(val state: SourceState, val reason: String, val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>) : PreparedSymbolImage
    data class Ready(val bytes: ByteArray, val size: Int, val declaredSize: Long,
        val endianness: Endianness, val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>) : PreparedSymbolImage
}

/** Converts only the caller-selected source route into an owned BTF table. */
internal object ArtifactResolver {
    internal data class StreamResult(val state: SourceState, val reason: String,
        val format: DetectedFormat, val steps: List<ArtifactConversionStep>)

    /** One selected source route; the callback sees only a bounded BTF table. */
    fun streamBtf(source: SourceReader, kind: SourceKind, target: BtfTarget,
        checkpoint: OperationCheckpoint, scratchFaults: ScratchImageFaults,
        onTable: (BoundedReader, Endianness) -> Pair<SourceState, String>): StreamResult {
        var format = DetectedFormat.UNKNOWN
        val steps = ArrayList<ArtifactConversionStep>(3)
        fun result(state: SourceState, reason: String) =
            StreamResult(state, reason, format, steps.toList())
        if (source.size == 0L) return result(SourceState.EMPTY, "input.empty")
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        format = when {
            prefix.remaining() >= 8 && ascii(prefix, 0, 8) == "ANDROID!" -> DetectedFormat.ANDROID_BOOT
            kernelFormat(prefix) != DetectedFormat.UNKNOWN -> kernelFormat(prefix)
            magicBtf(prefix, 0) -> DetectedFormat.RAW_BTF
            prefix.remaining() >= 4 && (prefix.get(0).toInt() and 255) == 0x7f &&
                ascii(prefix, 1, 3) == "ELF" -> DetectedFormat.ELF
            else -> DetectedFormat.UNKNOWN
        }
        val accepted = when (kind) {
            SourceKind.SYSFS_BTF_VMLINUX -> format == DetectedFormat.RAW_BTF
            SourceKind.ANDROID_BOOT -> format == DetectedFormat.ANDROID_BOOT
            SourceKind.ARM64_IMAGE -> format in setOf(DetectedFormat.ARM64_IMAGE,
                DetectedFormat.GZIP, DetectedFormat.LZ4_LEGACY)
            SourceKind.ELF_VMLINUX -> format == DetectedFormat.ELF
            else -> false
        }
        if (!accepted) return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")

        fun scanLocated(reader: BoundedReader, discovery: Discovery): StreamResult {
            when (discovery) {
                Discovery.Absent -> return result(SourceState.BTF_ABSENT, "btf.no_table")
                is Discovery.Invalid -> return result(when (discovery.code.value()) {
                    "btf.ambiguous" -> SourceState.BTF_AMBIGUOUS
                    "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                    else -> SourceState.BTF_CORRUPT
                }, discovery.code.value())
                is Discovery.Ready -> {
                    if ((discovery.endianness == Endianness.LITTLE) !=
                        (target == BtfTarget.AARCH64_LE))
                        return result(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
                    val base = discovery.sourceOffset
                    val tableSize = discovery.length
                    val table = object : BoundedReader {
                        override val size = tableSize
                        override fun readFully(offset: Long, length: Int): ByteChunk {
                            if (offset < 0 || length < 1 || offset > tableSize ||
                                length.toLong() > tableSize - offset)
                                throw InputFailed(StableCode("input.invalid_range"))
                            return reader.readFully(base + offset, length)
                        }
                    }
                    val (state, reason) = onTable(table, discovery.endianness)
                    return result(state, reason)
                }
            }
        }

        fun scanImage(reader: BoundedReader, offset: Long, size: Long): StreamResult {
            val discovery = discoverBtf(reader, offset, size, null, checkpoint)
            if (discovery is Discovery.Ready) steps += ArtifactConversionStep(
                ArtifactConversionOperation.IMAGE_BTF_SLICE,
                UInt64.fromBits(discovery.imageOffset), UInt64.fromBits(discovery.length),
                DetectedFormat.RAW_BTF, UInt64.fromBits(discovery.length))
            return scanLocated(reader, discovery)
        }

        fun compressed(offset: Long, length: Long, compression: DetectedFormat): StreamResult =
            try { ScratchImage.use(checkpoint, scratchFaults) { scratch ->
                val info = CompressedKernelDecoder.decodeTo(source, offset, length, compression,
                    checkpoint, Long.MAX_VALUE, scratch::append, streaming = true)
                scratch.finish()
                if (scratch.size < 64L) return@use result(SourceState.FORMAT_UNSUPPORTED,
                    "input.kernel_format_unsupported")
                val header = scratch.readFully(0, 64).asReadOnlyBuffer()
                if (ascii(header, 56, 4) != "ARMd") return@use result(
                    SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
                imageCheck(header)?.let { return@use result(it,
                    if (it == SourceState.FORMAT_UNSUPPORTED) "input.kernel_format_unsupported"
                    else "input.kernel_corrupt") }
                try { verifyImageTarget(header, target) }
                catch (_: TargetMismatch) { return@use result(SourceState.TARGET_MISMATCH,
                    "btf.target_mismatch") }
                steps += ArtifactConversionStep(if (compression == DetectedFormat.GZIP)
                    ArtifactConversionOperation.GZIP_DECOMPRESS
                    else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                    UInt64.fromBits(0), UInt64.fromBits(info.consumed),
                    DetectedFormat.ARM64_IMAGE, UInt64.fromBits(info.size))
                scanImage(scratch, 0, scratch.size)
            } } catch (failure: InputFailed) {
                if (failure.detail.value().startsWith("scratch.")) throw ScratchResourceFailed()
                throw failure
            }

        try {
            if (kind == SourceKind.SYSFS_BTF_VMLINUX) {
                val checked = inspectBtfCandidate(source, 0, source.size, 0)
                return scanLocated(source, when (checked) {
                    is Candidate.Valid -> Discovery.Ready(checked.span.sourceOffset, 0,
                        checked.span.length, checked.span.endianness)
                    is Candidate.Invalid -> Discovery.Invalid(checked.code)
                    Candidate.Noise -> Discovery.Invalid(StableCode("btf.malformed"))
                })
            }
            if (kind == SourceKind.ELF_VMLINUX) {
                return when (val found = ElfBtfLocator.locateStreaming(source, prefix, target, checkpoint)) {
                    ElfBtfLocator.Result.Absent -> result(SourceState.BTF_ABSENT, "btf.no_table")
                    is ElfBtfLocator.Result.Invalid -> result(found.state, found.reason)
                    is ElfBtfLocator.Result.Ready -> {
                        val checked = inspectBtfCandidate(source, found.offset, found.size, 0)
                        val discovery = when (checked) {
                            is Candidate.Valid -> Discovery.Ready(checked.span.sourceOffset, 0,
                                checked.span.length, checked.span.endianness)
                            is Candidate.Invalid -> Discovery.Invalid(checked.code)
                            Candidate.Noise -> Discovery.Invalid(StableCode("btf.malformed"))
                        }
                        if (discovery is Discovery.Ready) steps += ArtifactConversionStep(
                            ArtifactConversionOperation.ELF_BTF_SECTION, UInt64.fromBits(found.offset),
                            UInt64.fromBits(found.size), DetectedFormat.RAW_BTF,
                            UInt64.fromBits(discovery.length))
                        scanLocated(source, discovery)
                    }
                }
            }
            var offset = 0L
            var length = source.size
            if (kind == SourceKind.ANDROID_BOOT) {
                if (prefix.remaining() < 44) return result(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                val version = littleInt(prefix, 40)
                if (version !in 3..4) return result(SourceState.FORMAT_UNSUPPORTED,
                    "input.format_unsupported")
                val headerSize = littleInt(prefix, 20)
                val kernelSize = littleInt(prefix, 8).toLong() and 0xffff_ffffL
                if (headerSize !in 1580..4096 || kernelSize < 1L || source.size < 4096L ||
                    kernelSize > source.size - 4096L)
                    return result(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                offset = 4096L
                length = kernelSize
            }
            val imagePrefix = source.readFully(offset, minOf(length, 64L).toInt()).asReadOnlyBuffer()
            val payloadFormat = kernelFormat(imagePrefix)
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return result(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            if (kind == SourceKind.ANDROID_BOOT) steps += ArtifactConversionStep(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE, UInt64.fromBits(offset),
                UInt64.fromBits(length), payloadFormat, UInt64.fromBits(length))
            if (payloadFormat == DetectedFormat.GZIP || payloadFormat == DetectedFormat.LZ4_LEGACY)
                return compressed(offset, length, payloadFormat)
            imageCheck(imagePrefix)?.let { return result(it,
                if (it == SourceState.FORMAT_UNSUPPORTED) "input.kernel_format_unsupported"
                else "input.kernel_corrupt") }
            try { verifyImageTarget(imagePrefix, target) }
            catch (_: TargetMismatch) { return result(SourceState.TARGET_MISMATCH, "btf.target_mismatch") }
            return scanImage(source, offset, length)
        } catch (failure: CompressedKernelProblem) {
            return result(failure.state, failure.reason)
        }
    }
    private sealed interface Discovery {
        data object Absent : Discovery
        data class Invalid(val code: StableCode) : Discovery
        data class Ready(val sourceOffset: Long, val imageOffset: Long,
            val length: Long, val endianness: Endianness) : Discovery
    }

    fun convert(source: SourceReader, kind: SourceKind, target: BtfTarget,
        limits: ExtractionLimits, checkpoint: OperationCheckpoint): BtfMaterial {
        var format = DetectedFormat.UNKNOWN
        val steps = ArrayList<ArtifactConversionStep>(2)
        fun material(state: SourceState, reason: String, data: BtfData? = null) =
            BtfMaterial(kind, format, target, state, StableCode(reason), UInt64.fromBits(source.size),
                steps.toList(), data)
        try {
            if (source.size == 0L)
                return material(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
            val bootMagic = prefix.remaining() >= 8 && ascii(prefix, 0, 8) == "ANDROID!"
            val btfMagic = prefix.remaining() >= 2 && magicBtf(prefix, 0)
            val elfMagic = prefix.remaining() >= 4 &&
                (prefix.get(0).toInt() and 0xff) == 0x7f && ascii(prefix, 1, 3) == "ELF"
            val kernelDetected = kernelFormat(prefix)
            format = when {
                bootMagic -> DetectedFormat.ANDROID_BOOT
                kernelDetected != DetectedFormat.UNKNOWN -> kernelDetected
                btfMagic -> DetectedFormat.RAW_BTF
                elfMagic -> DetectedFormat.ELF
                else -> DetectedFormat.UNKNOWN
            }
            val accepted = when (kind) {
                SourceKind.RAW_BTF, SourceKind.SYSFS_BTF_VMLINUX -> format == DetectedFormat.RAW_BTF
                SourceKind.ANDROID_BOOT -> format == DetectedFormat.ANDROID_BOOT
                SourceKind.ARM64_IMAGE -> format == DetectedFormat.ARM64_IMAGE ||
                    format == DetectedFormat.GZIP || format == DetectedFormat.LZ4_LEGACY
                SourceKind.ELF_VMLINUX -> format == DetectedFormat.ELF
                else -> false
            }
            if (!accepted)
                return material(SourceState.FORMAT_UNSUPPORTED,
                "input.format_unsupported")

            var imageOffset = 0L
            var imageSize = source.size
            var activeReader: BoundedReader = source
            var elfSection: ElfBtfLocator.Result.Ready? = null
            fun prepareCompressed(payloadFormat: DetectedFormat, offset: Long, length: Long) {
                val decoded = CompressedKernelDecoder.decode(source, offset, length,
                    payloadFormat, checkpoint)
                activeReader = OwnedImageReader(decoded, checkpoint)
                imageOffset = 0L
                imageSize = decoded.size.toLong()
                val header = if (imageSize >= 64L)
                    activeReader.readFully(0, 64).asReadOnlyBuffer() else null
                if (header == null || ascii(header, 56, 4) != "ARMd")
                    throw CompressedKernelProblem(SourceState.FORMAT_UNSUPPORTED,
                        "input.kernel_format_unsupported")
                val check = imageCheck(header)
                if (check != null) throw CompressedKernelProblem(check,
                    if (check == SourceState.FORMAT_UNSUPPORTED)
                        "input.kernel_format_unsupported" else "input.kernel_corrupt")
                steps += ArtifactConversionStep(
                    if (payloadFormat == DetectedFormat.GZIP)
                        ArtifactConversionOperation.GZIP_DECOMPRESS
                    else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                    UInt64.fromBits(0), UInt64.fromBits(decoded.consumed),
                    DetectedFormat.ARM64_IMAGE, UInt64.fromBits(imageSize))
                verifyImageTarget(header, target)
            }
            if (kind == SourceKind.ANDROID_BOOT) {
                if (prefix.remaining() < 44)
                    return material(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                val version = littleInt(prefix, 40)
                if (version !in 3..4)
                    return material(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
                val headerSize = littleInt(prefix, 20)
                val kernelSize = littleInt(prefix, 8)
                if (headerSize !in 1580..4096 || kernelSize < 1 ||
                    source.size < 4096L || kernelSize.toLong() > source.size - 4096L)
                    return material(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                imageOffset = 4096L
                imageSize = kernelSize.toLong()
                val payloadPrefix = source.readFully(imageOffset, minOf(imageSize, 64L).toInt())
                    .asReadOnlyBuffer()
                val payloadFormat = kernelFormat(payloadPrefix)
                if (payloadFormat == DetectedFormat.UNKNOWN)
                    return material(SourceState.FORMAT_UNSUPPORTED,
                        "input.kernel_format_unsupported")
                if (payloadFormat == DetectedFormat.ARM64_IMAGE) {
                    val check = imageCheck(payloadPrefix)
                    if (check != null) return material(check,
                        if (check == SourceState.FORMAT_UNSUPPORTED)
                            "input.kernel_format_unsupported" else "input.boot_corrupt")
                    try { verifyImageTarget(payloadPrefix, target) }
                    catch (_: TargetMismatch) { return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch") }
                    steps += ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        UInt64.fromBits(imageOffset), UInt64.fromBits(imageSize),
                        DetectedFormat.ARM64_IMAGE, UInt64.fromBits(imageSize))
                } else {
                    steps += ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        UInt64.fromBits(imageOffset), UInt64.fromBits(imageSize), payloadFormat,
                        UInt64.fromBits(imageSize))
                    prepareCompressed(payloadFormat, imageOffset, imageSize)
                }
            } else if (kind == SourceKind.ARM64_IMAGE) {
                if (format == DetectedFormat.GZIP || format == DetectedFormat.LZ4_LEGACY)
                    prepareCompressed(format, 0, source.size)
                else {
                    val check = imageCheck(prefix)
                    if (check != null) return material(check,
                        if (check == SourceState.FORMAT_UNSUPPORTED)
                            "input.kernel_format_unsupported" else "input.kernel_corrupt")
                    try { verifyImageTarget(prefix, target) }
                    catch (_: TargetMismatch) { return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch") }
                }
            } else if (kind == SourceKind.ELF_VMLINUX) {
                when (val located = ElfBtfLocator.locate(source, prefix, target, checkpoint)) {
                    ElfBtfLocator.Result.Absent -> return material(SourceState.BTF_ABSENT, "btf.no_table")
                    is ElfBtfLocator.Result.Invalid -> return material(located.state, located.reason)
                    is ElfBtfLocator.Result.Ready -> {
                        imageOffset = located.offset
                        imageSize = located.size
                        elfSection = located
                    }
                }
            } else {
                val little = (prefix.get(0).toInt() and 0xff) == 0x9f
                if (little != (target == BtfTarget.AARCH64_LE))
                    return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
            }

            val discovery = if (format == DetectedFormat.RAW_BTF || kind == SourceKind.ELF_VMLINUX) {
                val base = if (kind == SourceKind.ELF_VMLINUX) imageOffset else 0L
                val available = if (kind == SourceKind.ELF_VMLINUX) imageSize else source.size
                when (val checked = inspectBtfCandidate(source, base, available, 0)) {
                    is Candidate.Valid -> Discovery.Ready(checked.span.sourceOffset, 0,
                        checked.span.length, checked.span.endianness)
                    is Candidate.Invalid -> Discovery.Invalid(checked.code)
                    Candidate.Noise -> Discovery.Invalid(StableCode("btf.malformed"))
                }
            } else discoverBtf(activeReader, imageOffset, imageSize, limits)
            if (discovery is Discovery.Ready && elfSection != null &&
                discovery.endianness != elfSection.endianness)
                return material(SourceState.BTF_CORRUPT, "btf.malformed")
            if (discovery is Discovery.Ready &&
                (discovery.endianness == Endianness.LITTLE) != (target == BtfTarget.AARCH64_LE))
                return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
            when (discovery) {
                Discovery.Absent -> return material(SourceState.BTF_ABSENT, "btf.no_table")
                is Discovery.Invalid -> return material(when (discovery.code.value()) {
                    "btf.ambiguous" -> SourceState.BTF_AMBIGUOUS
                    "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                    else -> SourceState.BTF_CORRUPT
                }, discovery.code.value())
                is Discovery.Ready -> {
                    if (discovery.length <= 0 || discovery.length > BtfData.MAX_BYTES ||
                        discovery.length > limits.maxTemporaryBytes().toBits())
                        return material(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
                    val owned = ByteArray(discovery.length.toInt())
                    var cursor = 0
                    while (cursor < owned.size) {
                        checkpoint.check()
                        val chunk = minOf(ByteChunk.MAX_BYTES, owned.size - cursor)
                        activeReader.readFully(discovery.sourceOffset + cursor, chunk).asReadOnlyBuffer()
                            .get(owned, cursor, chunk)
                        cursor += chunk
                    }
                    if (elfSection != null) steps += ArtifactConversionStep(
                        ArtifactConversionOperation.ELF_BTF_SECTION,
                        UInt64.fromBits(elfSection.offset), UInt64.fromBits(elfSection.size),
                        DetectedFormat.RAW_BTF, UInt64.fromBits(discovery.length))
                    else if (format != DetectedFormat.RAW_BTF) steps += ArtifactConversionStep(
                        ArtifactConversionOperation.IMAGE_BTF_SLICE,
                        UInt64.fromBits(discovery.imageOffset), UInt64.fromBits(discovery.length),
                        DetectedFormat.RAW_BTF, UInt64.fromBits(discovery.length))
                    return material(SourceState.READY, "btf.ready", BtfData.copyOf(ByteBuffer.wrap(owned)))
                }
            }
        } catch (failure: CompressedKernelProblem) {
            return material(failure.state, failure.reason)
        } catch (_: TargetMismatch) {
            return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
        } catch (_: OptionalReadFailed) {
            checkpoint.check()
            return material(SourceState.READ_FAILED, "input.read_failed")
        }
    }

    /** Prepares one caller-selected boot or Image for the Symbol provider. */
    fun prepareSymbolImage(source: SourceReader, kind: SourceKind,
        checkpoint: OperationCheckpoint): PreparedSymbolImage {
        val steps = ArrayList<ArtifactConversionStep>(2)
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        val rootFormat = if (prefix.remaining() >= 8 && ascii(prefix, 0, 8) == "ANDROID!")
            DetectedFormat.ANDROID_BOOT else kernelFormat(prefix)
        fun invalid(state: SourceState, reason: String) =
            PreparedSymbolImage.Invalid(state, reason, rootFormat, steps.toList())
        if ((kind == SourceKind.ANDROID_BOOT && rootFormat != DetectedFormat.ANDROID_BOOT) ||
            (kind == SourceKind.ARM64_IMAGE && rootFormat !in setOf(DetectedFormat.ARM64_IMAGE,
                DetectedFormat.GZIP, DetectedFormat.LZ4_LEGACY)))
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        var payloadOffset = 0L
        var payloadSize = source.size
        var payloadFormat = rootFormat
        if (kind == SourceKind.ANDROID_BOOT) {
            if (prefix.remaining() < 44) return invalid(SourceState.SOURCE_CORRUPT,
                "input.boot_corrupt")
            val version = littleInt(prefix, 40)
            if (version !in 3..4) return invalid(SourceState.FORMAT_UNSUPPORTED,
                "input.format_unsupported")
            val headerSize = littleInt(prefix, 20)
            val kernelSize = littleInt(prefix, 8)
            if (headerSize !in 1580..4096 || kernelSize < 1 || source.size < 4096L ||
                kernelSize.toLong() > source.size - 4096L)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            payloadOffset = 4096L
            payloadSize = kernelSize.toLong()
            payloadFormat = kernelFormat(source.readFully(payloadOffset,
                minOf(payloadSize, 64L).toInt()).asReadOnlyBuffer())
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        }
        val bytes: ByteArray
        val size: Int
        if (payloadFormat == DetectedFormat.GZIP || payloadFormat == DetectedFormat.LZ4_LEGACY) {
            if (kind == SourceKind.ANDROID_BOOT) steps += ArtifactConversionStep(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE, UInt64.fromBits(payloadOffset),
                UInt64.fromBits(payloadSize), payloadFormat, UInt64.fromBits(payloadSize))
            val decoded = try {
                CompressedKernelDecoder.decode(source, payloadOffset, payloadSize,
                    payloadFormat, checkpoint)
            } catch (problem: CompressedKernelProblem) {
                return invalid(problem.state, problem.reason)
            }
            bytes = decoded.bytes
            size = decoded.size
            if (size < 64) return invalid(SourceState.FORMAT_UNSUPPORTED,
                "input.kernel_format_unsupported")
            val header = ByteBuffer.wrap(bytes, 0, 64)
            if (ascii(header, 56, 4) != "ARMd")
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            val check = imageCheck(header)
            if (check != null) return invalid(check, "input.kernel_corrupt")
            steps += ArtifactConversionStep(
                if (payloadFormat == DetectedFormat.GZIP)
                    ArtifactConversionOperation.GZIP_DECOMPRESS
                else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                UInt64.fromBits(0), UInt64.fromBits(decoded.consumed),
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(size.toLong()))
        } else {
            if (payloadSize > CompressedKernelDecoder.MAX_IMAGE_BYTES)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            size = payloadSize.toInt()
            bytes = ByteArray(size)
            var position = 0
            while (position < size) {
                checkpoint.check()
                val count = minOf(ByteChunk.MAX_BYTES, size - position)
                source.readFully(payloadOffset + position, count).asReadOnlyBuffer()
                    .get(bytes, position, count)
                position += count
            }
            val header = ByteBuffer.wrap(bytes, 0, minOf(64, size))
            val check = imageCheck(header)
            if (check != null) return invalid(check, "input.kernel_corrupt")
            if (kind == SourceKind.ANDROID_BOOT) steps += ArtifactConversionStep(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE, UInt64.fromBits(payloadOffset),
                UInt64.fromBits(payloadSize), DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(payloadSize))
        }
        val header = ByteBuffer.wrap(bytes, 0, 64)
        val declared = littleLong(header, 16)
        if (declared == 0L) return invalid(SourceState.FORMAT_UNSUPPORTED,
            "symbol.image_size_unavailable")
        val endianness = if (littleLong(header, 24) and 1L == 0L)
            Endianness.LITTLE else Endianness.BIG
        return PreparedSymbolImage.Ready(bytes, size, declared, endianness,
            rootFormat, steps.toList())
    }

    internal fun kernelFormat(bytes: ByteBuffer): DetectedFormat = when {
        bytes.remaining() >= 2 &&
            (bytes.get(0).toInt() and 0xff) == 0x1f &&
            (bytes.get(1).toInt() and 0xff) == 0x8b -> DetectedFormat.GZIP
        bytes.remaining() >= 4 &&
            (bytes.get(0).toInt() and 0xff) == 0x02 &&
            (bytes.get(1).toInt() and 0xff) == 0x21 &&
            (bytes.get(2).toInt() and 0xff) == 0x4c &&
            (bytes.get(3).toInt() and 0xff) == 0x18 -> DetectedFormat.LZ4_LEGACY
        bytes.remaining() >= 60 && ascii(bytes, 56, 4) == "ARMd" ->
            DetectedFormat.ARM64_IMAGE
        else -> DetectedFormat.UNKNOWN
    }

    internal fun imageCheck(header: ByteBuffer): SourceState? {
        if (header.remaining() < 64 || ascii(header, 56, 4) != "ARMd")
            return SourceState.SOURCE_CORRUPT
        val imageSize = littleLong(header, 16)
        if (imageSize in 1..63) return SourceState.SOURCE_CORRUPT
        val flags = littleLong(header, 24)
        if (flags ushr 4 != 0L || (32..48 step 8).any { littleLong(header, it) != 0L })
            return SourceState.FORMAT_UNSUPPORTED
        return null
    }

    private fun verifyImageTarget(header: ByteBuffer, target: BtfTarget) {
        val flags = littleLong(header, 24)
        if (((flags and 1L) != 0L) != (target == BtfTarget.AARCH64_BE))
            throw TargetMismatch()
    }

    private data class Span(val sourceOffset: Long, val imageOffset: Long,
        val length: Long, val endianness: Endianness)
    private sealed interface Candidate {
        data object Noise : Candidate
        data class Valid(val span: Span) : Candidate
        data class Invalid(val code: StableCode) : Candidate
    }

    private fun discoverBtf(source: BoundedReader, imageOffset: Long,
        imageSize: Long, limits: ExtractionLimits?, checkpoint: OperationCheckpoint? = null): Discovery {
        var cursor = 0L
        var valid: Span? = null
        var invalid: StableCode? = null
        var signatures = 0L
        while (cursor < imageSize) {
            checkpoint?.check()
            val length = minOf(imageSize - cursor, 65_539L).toInt()
            val bytes = source.readFully(imageOffset + cursor, length).asReadOnlyBuffer()
            val inspected = minOf(65_536, length - 1)
            for (index in 0 until inspected) {
                if (index + 3 >= length || !magicBtf(bytes, index) ||
                    (bytes.get(index + 2).toInt() and 0xff) != 1 ||
                    (bytes.get(index + 3).toInt() and 0xff) != 0) continue
                if (++signatures > (limits?.maxBtfTypes()?.toLong() ?: Long.MAX_VALUE))
                    return Discovery.Invalid(StableCode("btf.limit_exceeded"))
                when (val checked = inspectBtfCandidate(source, imageOffset, imageSize,
                    cursor + index.toLong())) {
                    Candidate.Noise -> Unit
                    is Candidate.Valid -> {
                        if (valid != null && valid != checked.span)
                            return Discovery.Invalid(StableCode("btf.ambiguous"))
                        valid = checked.span
                    }
                    is Candidate.Invalid -> invalid = checked.code
                }
            }
            cursor += minOf(65_536L, imageSize - cursor)
        }
        if (invalid != null) return Discovery.Invalid(invalid)
        val span = valid ?: return Discovery.Absent
        return Discovery.Ready(span.sourceOffset, span.imageOffset, span.length, span.endianness)
    }

    private fun inspectBtfCandidate(source: BoundedReader, imageOffset: Long,
        imageSize: Long, relativeOffset: Long): Candidate {
        val malformed = Candidate.Invalid(StableCode("btf.malformed"))
        if (relativeOffset > imageSize - 24) return malformed
        val bytes = source.readFully(imageOffset + relativeOffset, 24).asReadOnlyBuffer()
        if (!magicBtf(bytes, 0)) return malformed
        val little = (bytes.get(0).toInt() and 0xff) == 0x9f
        if ((bytes.get(2).toInt() and 0xff) != 1 || (bytes.get(3).toInt() and 0xff) != 0)
            return Candidate.Invalid(StableCode("btf.kind_unsupported"))
        fun word(offset: Int): Long {
            var value = 0L
            for (index in 0..3) {
                val byte = bytes.get(offset + index).toLong() and 0xffL
                value = value or (byte shl (if (little) index * 8 else (3 - index) * 8))
            }
            return value
        }
        val headerLength = word(4)
        val typeOffset = word(8)
        val typeLength = word(12)
        val stringOffset = word(16)
        val stringLength = word(20)
        val available = imageSize - relativeOffset
        if (typeOffset > available && stringOffset > available) return Candidate.Noise
        if (headerLength < 24L || typeOffset % 4L != 0L || stringLength < 1L) return malformed
        val typeStart: Long
        val typeEnd: Long
        val stringStart: Long
        val stringEnd: Long
        try {
            typeStart = Math.addExact(headerLength, typeOffset)
            typeEnd = Math.addExact(typeStart, typeLength)
            stringStart = Math.addExact(headerLength, stringOffset)
            stringEnd = Math.addExact(stringStart, stringLength)
        } catch (_: ArithmeticException) {
            return malformed
        }
        if (typeEnd > stringStart || stringEnd > available ||
            typeEnd > available || stringEnd <= headerLength) return malformed
        val absoluteStringStart = imageOffset + relativeOffset + stringStart
        if (source.readFully(absoluteStringStart, 1).asReadOnlyBuffer().get(0).toInt() != 0 ||
            source.readFully(absoluteStringStart + stringLength - 1, 1).asReadOnlyBuffer().get(0).toInt() != 0)
            return malformed
        return Candidate.Valid(Span(imageOffset + relativeOffset, relativeOffset,
            maxOf(typeEnd, stringEnd), if (little) Endianness.LITTLE else Endianness.BIG))
    }

    private fun magicBtf(bytes: ByteBuffer, offset: Int): Boolean {
        if (offset + 1 >= bytes.remaining()) return false
        val first = bytes.get(offset).toInt() and 0xff
        val second = bytes.get(offset + 1).toInt() and 0xff
        return (first == 0x9f && second == 0xeb) || (first == 0xeb && second == 0x9f)
    }

    internal fun littleInt(bytes: ByteBuffer, offset: Int): Int =
        (bytes.get(offset).toInt() and 0xff) or
            ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
            ((bytes.get(offset + 2).toInt() and 0xff) shl 16) or
            ((bytes.get(offset + 3).toInt() and 0xff) shl 24)

    internal fun littleLong(bytes: ByteBuffer, offset: Int): Long {
        var value = 0L
        for (index in 0..7)
            value = value or ((bytes.get(offset + index).toLong() and 0xffL) shl (index * 8))
        return value
    }

    internal fun ascii(bytes: ByteBuffer, offset: Int, count: Int): String =
        String(ByteArray(count) { bytes.get(offset + it) }, Charsets.US_ASCII)
}
