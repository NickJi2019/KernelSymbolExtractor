/*
 * Discovers and converts embedded kernel artifacts into bounded prepared images and BTF
 * resources.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource

import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterialAccess
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageRange
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfBtfLocator
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.CompressedKernelDecoder
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.CompressedKernelProblem
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.nio.ByteBuffer

/** Signals that an artifact's target does not match the requested kernel target. */
internal class TargetMismatch : RuntimeException()

/** Signals failure while allocating or using a scratch resource during artifact resolution. */
class ScratchResourceFailed : RuntimeException()

/** Pairs resolved BTF material with any damaged occurrence found beside it. */
internal data class ResolvedBtfOccurrence(
    val material: BtfMaterial,
    val damage: DamageObservation? = null
)

/**
 * Represents either a rejected kernel image or a validated image ready for further artifact
 * discovery.
 */
internal sealed interface PreparedKernelImage {
    /**
     * Describes a prepared-image failure with its source state, reason, format, and conversion
     * history.
     */
    data class Invalid(
        val state: SourceState,
        val reason: String,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedKernelImage

    /**
     * Carries validated image bytes, their logical size, endianness, detected format, and
     * conversion history.
     */
    data class Ready(
        val bytes: ByteArray,
        val size: Int,
        val declaredSize: Long,
        val endianness: Endianness,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    ) : PreparedKernelImage
}

/** Converts only the caller-selected source route into an owned BTF table. */
internal object ArtifactResolver {
    private fun copyTable(length: Int, reader: BoundedReader, checkpoint: OperationCheckpoint, base: Long = 0): ByteBuffer {
        val result = ByteBuffer.allocate(length)
        var offset = base
        while (result.hasRemaining()) {
            checkpoint.check()
            val count = minOf(KernelResource.MAX_READ_BYTES, result.remaining())
            val part = result.slice().apply { limit(count) }
            reader.readInto(offset, part)
            if (part.hasRemaining()) throw InputFailed(StableCode("input.source_contract"))
            result.position(result.position() + count)
            offset = Math.addExact(offset, count.toLong())
        }
        return result.flip().asReadOnlyBuffer()
    }

    /** Carries the state and conversion details produced while streaming artifact resolution. */
    internal data class StreamResult(
        val state: SourceState,
        val reason: String,
        val format: DetectedFormat,
        val steps: List<ArtifactConversionStep>
    )

    /** Describes one discovered BTF table and the byte spans inspected to validate it. */
    private data class DiscoveredTable(
        val sourceOffset: Long,
        val imageOffset: Long,
        val length: Long,
        val endianness: Endianness,
        val checked: List<ByteSpan>
    )

    /** Represents a byte range in a source or converted image. */
    internal data class ByteSpan(val offset: Long, val length: Long)

    /**
     * Describes a damaged BTF occurrence, including inspected and unknown spans and any proven
     * envelope boundary.
     */
    private data class DiscoveredDamage(
        val sourceOffset: Long,
        val imageOffset: Long,
        val checked: List<ByteSpan>,
        val unknown: List<ByteSpan>,
        val provenEnvelopeEnd: Long?,
        val reason: StableCode
    )

    /** Represents discovery as absent, invalid, or containing tables and damage records. */
    private sealed interface DiscoverySet {
        /** Indicates that no BTF occurrence was found in the inspected image. */
        data object Absent : DiscoverySet

        /** Reports that BTF discovery found an invalid occurrence and its stable reason. */
        data class Invalid(val code: StableCode) : DiscoverySet

        /** Returns discovered valid tables together with damaged BTF occurrences. */
        data class Ready(val tables: List<DiscoveredTable>, val damages: List<DiscoveredDamage>) :
            DiscoverySet
    }

    /** One selected source route; the callback sees only a bounded BTF table. */
    fun streamBtf(
        source: SourceReader,
        kind: SourceKind,
        target: BtfTarget,
        checkpoint: OperationCheckpoint,
        scratchFaults: ScratchImageFaults,
        onTable: (BoundedReader, Endianness) -> Pair<SourceState, String>
    ): StreamResult {
        return streamBtfInternal(
            source,
            kind,
            target,
            checkpoint,
            scratchFaults,
            multiTableImage = false,
            onTable = { table, endianness, _, _ -> onTable(table, endianness) })
    }

    /**
     * Enumerates complete tables in an Image synchronously, retaining each table's physical span.
     */
    internal fun streamBtfOccurrences(
        source: SourceReader,
        kind: SourceKind,
        target: BtfTarget,
        checkpoint: OperationCheckpoint,
        scratchFaults: ScratchImageFaults,
        onTable:
            (BoundedReader, Endianness, List<ArtifactConversionStep>, DetectedFormat) -> Pair<
                    SourceState, String>,
        onDamage:
            (
                Long,
                List<ByteSpan>,
                List<ByteSpan>,
                StableCode,
                List<ArtifactConversionStep>,
                DetectedFormat) -> Unit =
            { _, _, _, _, _, _ ->
            }
    ): StreamResult =
        streamBtfInternal(
            source,
            kind,
            target,
            checkpoint,
            scratchFaults,
            multiTableImage = true,
            onTable = onTable,
            onDamage = onDamage)

    /**
     * Streams BTF tables from a source while tracking conversion steps, damage, and per-table
     * callbacks.
     */
    private fun streamBtfInternal(
        source: SourceReader,
        kind: SourceKind,
        target: BtfTarget,
        checkpoint: OperationCheckpoint,
        scratchFaults: ScratchImageFaults,
        multiTableImage: Boolean,
        onTable:
            (BoundedReader, Endianness, List<ArtifactConversionStep>, DetectedFormat) -> Pair<
                    SourceState, String>,
        onDamage:
            (
                Long,
                List<ByteSpan>,
                List<ByteSpan>,
                StableCode,
                List<ArtifactConversionStep>,
                DetectedFormat) -> Unit =
            { _, _, _, _, _, _ ->
            }
    ): StreamResult {
        var format = DetectedFormat.UNKNOWN
        val steps = ArrayList<ArtifactConversionStep>(3)
        /**
         * Creates a streaming result from the current state, reason, format, and accumulated
         * conversion steps.
         */
        fun result(state: SourceState, reason: String) =
            StreamResult(state, reason, format, steps.toList())
        if (source.size == 0L) return result(SourceState.EMPTY, "input.empty")
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        format =
            when {
                prefix.remaining() >= 8 && ascii(prefix, 0, 8) == "ANDROID!" ->
                    DetectedFormat.ANDROID_BOOT
                kernelFormat(prefix) != DetectedFormat.UNKNOWN -> kernelFormat(prefix)
                magicBtf(prefix, 0) -> DetectedFormat.RAW_BTF
                prefix.remaining() >= 4 &&
                    (prefix.get(0).toInt() and 255) == 0x7f &&
                    ascii(prefix, 1, 3) == "ELF" -> DetectedFormat.ELF

                else -> DetectedFormat.UNKNOWN
            }
        val accepted =
            when (kind) {
                SourceKind.RAW_BTF,
                SourceKind.SYSFS_BTF_VMLINUX -> format == DetectedFormat.RAW_BTF
                SourceKind.ANDROID_BOOT -> format == DetectedFormat.ANDROID_BOOT
                SourceKind.ARM64_IMAGE ->
                    format in
                        setOf(
                            DetectedFormat.ARM64_IMAGE,
                            DetectedFormat.GZIP,
                            DetectedFormat.LZ4_LEGACY)

                SourceKind.ELF_VMLINUX -> format == DetectedFormat.ELF
                else -> false
            }
        if (!accepted) return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")

        /** Scans a located BTF table and records the supplied table conversion steps. */
        fun scanLocated(
            reader: BoundedReader,
            discovery: Discovery,
            tableSteps: List<ArtifactConversionStep> = steps.toList()
        ): StreamResult {
            when (discovery) {
                Discovery.Absent -> return result(SourceState.BTF_ABSENT, "btf.no_table")
                is Discovery.Invalid ->
                    return result(
                        when (discovery.code.value()) {
                            "btf.ambiguous" -> SourceState.BTF_AMBIGUOUS
                            "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                            else -> SourceState.BTF_CORRUPT
                        },
                        discovery.code.value())

                is Discovery.Ready -> {
                    if ((discovery.endianness == Endianness.LITTLE) !=
                        (target == BtfTarget.AARCH64_LE))
                        return result(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
                    val base = discovery.sourceOffset
                    val tableSize = discovery.length
                    val table =
                        object : BoundedReader {
                            override val size = tableSize

                            /** Reads a bounded byte range from the source reader. */
                            override fun readFully(offset: Long, length: Int): ByteBuffer {
                                if (offset < 0 ||
                                    length < 1 ||
                                    offset > tableSize ||
                                    length.toLong() > tableSize - offset)
                                    throw InputFailed(StableCode("input.invalid_range"))
                                return reader.readFully(base + offset, length)
                            }

                            override fun readInto(offset: Long, destination: ByteBuffer) {
                                val length = destination.remaining()
                                if (offset < 0 ||
                                    length < 1 ||
                                    offset > tableSize ||
                                    length.toLong() > tableSize - offset)
                                    throw InputFailed(StableCode("input.invalid_range"))
                                reader.readInto(base + offset, destination)
                            }
                        }
                    val (state, reason) = onTable(table, discovery.endianness, tableSteps, format)
                    return result(state, reason)
                }
            }
        }

        /** Scans one BTF image range and returns its streaming status. */
        fun scanImage(reader: BoundedReader, offset: Long, size: Long): StreamResult {
            if (multiTableImage) {
                val occurrences =
                    when (val discovered =
                        discoverBtfOccurrences(reader, offset, size, checkpoint)) {
                        DiscoverySet.Absent -> return result(SourceState.BTF_ABSENT, "btf.no_table")
                        is DiscoverySet.Invalid ->
                            return result(
                                when (discovered.code.value()) {
                                    "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                                    else -> SourceState.BTF_CORRUPT
                                },
                                discovered.code.value())

                        is DiscoverySet.Ready -> discovered
                    }
                val events =
                    (occurrences.tables.map { it.imageOffset to it } +
                            occurrences.damages.map { it.imageOffset to it })
                        .sortedBy { it.first }
                var partial = false
                for ((_, event) in events) {
                    checkpoint.check()
                    if (event is DiscoveredDamage) {
                        onDamage(
                            event.imageOffset,
                            event.checked,
                            event.unknown,
                            event.reason,
                            steps.toList(),
                            format)
                        partial = true
                        continue
                    }
                    val occurrence = event as DiscoveredTable
                    if ((occurrence.endianness == Endianness.LITTLE) !=
                        (target == BtfTarget.AARCH64_LE)) {
                        onDamage(
                            occurrence.imageOffset,
                            occurrence.checked,
                            complement(occurrence.length, occurrence.checked),
                            StableCode("btf.target_mismatch"),
                            steps.toList(),
                            format)
                        partial = true
                        continue
                    }
                    val tableSteps =
                        steps +
                            ArtifactConversionStep(
                                ArtifactConversionOperation.IMAGE_BTF_SLICE,
                                UInt64.fromBits(occurrence.imageOffset),
                                UInt64.fromBits(occurrence.length),
                                DetectedFormat.RAW_BTF,
                                UInt64.fromBits(occurrence.length))
                    val table = boundedTable(reader, occurrence.sourceOffset, occurrence.length)
                    val (state, reason) = onTable(table, occurrence.endianness, tableSteps, format)
                    if (state == SourceState.LIMIT_EXCEEDED)
                        return result(SourceState.LIMIT_EXCEEDED, reason)
                    if (state != SourceState.READY) partial = true
                }
                return result(
                    if (partial) SourceState.PARTIAL else SourceState.READY,
                    if (partial) "btf.partial" else "provider.completed")
            }
            val discovery = discoverBtf(reader, offset, size, null, checkpoint)
            if (discovery is Discovery.Ready)
                steps +=
                    ArtifactConversionStep(
                        ArtifactConversionOperation.IMAGE_BTF_SLICE,
                        UInt64.fromBits(discovery.imageOffset),
                        UInt64.fromBits(discovery.length),
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(discovery.length))
            return scanLocated(reader, discovery)
        }

        /**
         * Decompresses an artifact range using the detected compression format, then scans the
         * result.
         */
        fun compressed(offset: Long, length: Long, compression: DetectedFormat): StreamResult =
            try {
                ScratchImage.use(checkpoint, scratchFaults) { scratch ->
                    val info =
                        CompressedKernelDecoder.decodeTo(
                            source,
                            offset,
                            length,
                            compression,
                            checkpoint,
                            Long.MAX_VALUE,
                            scratch::append,
                            streaming = true)
                    scratch.finish()
                    steps +=
                        ArtifactConversionStep(
                            if (compression == DetectedFormat.GZIP)
                                ArtifactConversionOperation.GZIP_DECOMPRESS
                            else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                            UInt64.fromBits(0),
                            UInt64.fromBits(info.consumed),
                            DetectedFormat.ARM64_IMAGE,
                            UInt64.fromBits(info.size))
                    if (scratch.size < 64L)
                        return@use result(
                            SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
                    val header = scratch.readFully(0, 64).asReadOnlyBuffer()
                    if (ascii(header, 56, 4) != "ARMd")
                        return@use result(
                            SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
                    imageCheck(header)?.let {
                        return@use result(
                            it,
                            if (it == SourceState.FORMAT_UNSUPPORTED)
                                "input.kernel_format_unsupported"
                            else "input.kernel_corrupt")
                    }
                    try {
                        verifyImageTarget(header, target)
                    } catch (_: TargetMismatch) {
                        return@use result(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
                    }
                    scanImage(scratch, 0, scratch.size)
                }
            } catch (failure: InputFailed) {
                if (failure.detail.value().startsWith("scratch.")) throw ScratchResourceFailed()
                throw failure
            }

        try {
            if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX) {
                val checked = inspectBtfCandidate(source, 0, source.size, 0)
                return scanLocated(
                    source,
                    when (checked) {
                        is Candidate.Valid ->
                            Discovery.Ready(
                                checked.span.sourceOffset,
                                0,
                                checked.span.length,
                                checked.span.endianness)

                        is Candidate.Invalid -> Discovery.Invalid(checked.code)
                        Candidate.Noise -> Discovery.Invalid(StableCode("btf.malformed"))
                    })
            }
            if (kind == SourceKind.ELF_VMLINUX) {
                return when (val found =
                    ElfBtfLocator.locateStreaming(source, prefix, target, checkpoint)) {
                    ElfBtfLocator.Result.Absent -> result(SourceState.BTF_ABSENT, "btf.no_table")
                    is ElfBtfLocator.Result.Invalid -> result(found.state, found.reason)
                    is ElfBtfLocator.Result.Ready -> {
                        val checked = inspectBtfCandidate(source, found.offset, found.size, 0)
                        if (checked is Candidate.Valid &&
                            checked.span.endianness != found.endianness)
                            return result(SourceState.BTF_CORRUPT, "btf.malformed")
                        val discovery =
                            when (checked) {
                                is Candidate.Valid ->
                                    Discovery.Ready(
                                        checked.span.sourceOffset,
                                        0,
                                        checked.span.length,
                                        checked.span.endianness)

                                is Candidate.Invalid -> Discovery.Invalid(checked.code)
                                Candidate.Noise -> Discovery.Invalid(StableCode("btf.malformed"))
                            }
                        if (discovery is Discovery.Ready)
                            steps +=
                                ArtifactConversionStep(
                                    ArtifactConversionOperation.ELF_BTF_SECTION,
                                    UInt64.fromBits(found.offset),
                                    UInt64.fromBits(found.size),
                                    DetectedFormat.RAW_BTF,
                                    UInt64.fromBits(discovery.length))
                        scanLocated(source, discovery)
                    }
                }
            }
            var offset = 0L
            var length = source.size
            if (kind == SourceKind.ANDROID_BOOT) {
                if (prefix.remaining() < 44)
                    return result(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                val version = littleInt(prefix, 40)
                if (version !in 3..4)
                    return result(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
                val headerSize = littleInt(prefix, 20)
                val kernelSize = littleInt(prefix, 8).toLong() and 0xffff_ffffL
                if (headerSize !in 1580..4096 ||
                    kernelSize < 1L ||
                    source.size < 4096L ||
                    kernelSize > source.size - 4096L)
                    return result(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
                offset = 4096L
                length = kernelSize
            }
            val imagePrefix =
                source.readFully(offset, minOf(length, 64L).toInt()).asReadOnlyBuffer()
            val payloadFormat = kernelFormat(imagePrefix)
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return result(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            if (kind == SourceKind.ANDROID_BOOT)
                steps +=
                    ArtifactConversionStep(
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        UInt64.fromBits(offset),
                        UInt64.fromBits(length),
                        payloadFormat,
                        UInt64.fromBits(length))
            if (payloadFormat == DetectedFormat.GZIP || payloadFormat == DetectedFormat.LZ4_LEGACY)
                return compressed(offset, length, payloadFormat)
            imageCheck(imagePrefix)?.let {
                return result(
                    it,
                    if (it == SourceState.FORMAT_UNSUPPORTED) "input.kernel_format_unsupported"
                    else "input.kernel_corrupt")
            }
            try {
                verifyImageTarget(imagePrefix, target)
            } catch (_: TargetMismatch) {
                return result(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
            }
            return scanImage(source, offset, length)
        } catch (failure: CompressedKernelProblem) {
            return result(failure.state, failure.reason)
        } catch (_: OptionalReadFailed) {
            checkpoint.check()
            return result(SourceState.READ_FAILED, "input.read_failed")
        }
    }

    /** Represents an embedded BTF discovery result as absent, invalid, or a validated span. */
    private sealed interface Discovery {
        /** Indicates that the inspected container has no embedded BTF table. */
        data object Absent : Discovery

        /** Reports an invalid embedded BTF table and its stable reason. */
        data class Invalid(val code: StableCode) : Discovery

        /** Describes the location, length, and byte order of one validated BTF table. */
        data class Ready(
            val sourceOffset: Long,
            val imageOffset: Long,
            val length: Long,
            val endianness: Endianness
        ) : Discovery
    }

    /** Wraps a bounded reader so accesses are limited to one table within the containing image. */
    private fun boundedTable(reader: BoundedReader, base: Long, tableSize: Long): BoundedReader =
        object : BoundedReader {
            override val size = tableSize

            /** Reads bytes relative to the bounded table, rejecting reads outside its extent. */
            override fun readFully(offset: Long, length: Int): ByteBuffer {
                if (offset < 0 ||
                    length < 1 ||
                    offset > tableSize ||
                    length.toLong() > tableSize - offset)
                    throw InputFailed(StableCode("input.invalid_range"))
                return reader.readFully(Math.addExact(base, offset), length)
            }

            override fun readInto(offset: Long, destination: ByteBuffer) {
                val length = destination.remaining()
                if (offset < 0 ||
                    length < 1 ||
                    offset > tableSize ||
                    length.toLong() > tableSize - offset)
                    throw InputFailed(StableCode("input.invalid_range"))
                reader.readInto(Math.addExact(base, offset), destination)
            }
        }

    /**
     * Finds BTF table occurrences within an image range and records damage encountered during
     * discovery.
     */
    private fun discoverBtfOccurrences(
        source: BoundedReader,
        imageOffset: Long,
        imageSize: Long,
        checkpoint: OperationCheckpoint
    ): DiscoverySet {
        if (imageOffset < 0 ||
            imageSize < 0 ||
            imageOffset > source.size ||
            imageSize > source.size - imageOffset)
            return DiscoverySet.Invalid(StableCode("btf.malformed"))
        var cursor = 0L
        var signatures = 0L
        val damages = ArrayList<DiscoveredDamage>()
        val tables = ArrayList<DiscoveredTable>()
        while (cursor < imageSize) {
            checkpoint.check()
            val length = minOf(imageSize - cursor, 65_539L).toInt()
            val bytes =
                source.readFully(Math.addExact(imageOffset, cursor), length).asReadOnlyBuffer()
            val inspected = minOf(65_536, length - 1)
            var skipTo: Long? = null
            for (index in 0 until inspected) {
                if (index + 3 >= length ||
                    !magicBtf(bytes, index) ||
                    (bytes.get(index + 2).toInt() and 0xff) != 1 ||
                    (bytes.get(index + 3).toInt() and 0xff) != 0)
                    continue
                signatures = Math.addExact(signatures, 1)
                if (signatures > StandardLimits.btf.maxBtfTypes().toLong())
                    return DiscoverySet.Invalid(StableCode("btf.limit_exceeded"))
                when (val checked =
                    inspectBtfCandidate(source, imageOffset, imageSize, cursor + index.toLong())) {
                    Candidate.Noise -> Unit
                    is Candidate.Valid -> {
                        val spanEnd =
                            try {
                                Math.addExact(checked.span.imageOffset, checked.span.length)
                            } catch (_: ArithmeticException) {
                                return DiscoverySet.Invalid(StableCode("btf.malformed"))
                            }
                        if (spanEnd <= checked.span.imageOffset || spanEnd > imageSize)
                            return DiscoverySet.Invalid(StableCode("btf.malformed"))
                        tables +=
                            DiscoveredTable(
                                checked.span.sourceOffset,
                                checked.span.imageOffset,
                                checked.span.length,
                                checked.span.endianness,
                                checked.span.checked)
                        skipTo = spanEnd
                        break
                    }

                    is Candidate.Invalid -> {
                        val occurrenceOffset = cursor + index.toLong()
                        damages +=
                            DiscoveredDamage(
                                Math.addExact(imageOffset, occurrenceOffset),
                                occurrenceOffset,
                                checked.checked,
                                checked.unknown,
                                checked.provenEnvelopeEnd,
                                checked.code)
                        if (checked.provenEnvelopeEnd != null) {
                            skipTo = Math.addExact(occurrenceOffset, checked.provenEnvelopeEnd)
                            break
                        }
                    }
                }
            }
            cursor = skipTo ?: cursor + minOf(65_536L, imageSize - cursor)
        }
        return if (tables.isEmpty() && damages.isEmpty()) DiscoverySet.Absent
        else DiscoverySet.Ready(tables.toList(), damages.toList())
    }

    /** Converts an artifact source to BTF material for the specified source kind and target. */
    fun convert(
        source: SourceReader,
        kind: SourceKind,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): BtfMaterial {
        var data: ByteBuffer? = null
        val streamed =
            streamBtf(source, kind, target, checkpoint, ScratchImageFaults.NONE) { table, _ ->
                if (table.size < 1L || table.size > Int.MAX_VALUE.toLong()) {
                    Pair(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
                } else {
                    data =
                        copyTable(table.size.toInt(), table, checkpoint)
                    checkpoint.check()
                    Pair(SourceState.READY, "btf.ready")
                }
            }
        return BtfMaterialAccess.fromOwned(
            kind,
            streamed.format,
            target,
            streamed.state,
            StableCode(streamed.reason),
            UInt64.fromBits(source.size),
            streamed.steps,
            if (streamed.state == SourceState.READY) data else null)
    }

    /**
     * Extracts BTF from one already-prepared view without reopening its root or decoding it again.
     */
    fun convertPreparedResource(
        resource: KernelResource,
        reader: SourceReader,
        rootSourceSize: Long,
        checkpoint: OperationCheckpoint
    ): BtfMaterial {
        val origin = resource.origin()
        val target =
            when (resource) {
                is BtfTable -> resource.target()
                is Arm64Image ->
                    if (resource.endianness() == Endianness.LITTLE) BtfTarget.AARCH64_LE
                    else BtfTarget.AARCH64_BE

                else -> throw InputFailed(StableCode("input.source_contract"))
            }

        /** Creates BTF material with the supplied source state, reason, and conversion steps. */
        fun material(
            state: SourceState,
            reason: String,
            steps: List<ArtifactConversionStep> = origin.steps(),
            data: ByteBuffer? = null
        ) =
            BtfMaterialAccess.fromOwned(
                origin.sourceKind(),
                origin.format(),
                target,
                state,
                StableCode(reason),
                UInt64.fromBits(rootSourceSize),
                steps,
                data)

        if (resource is BtfTable) {
            if (resource.size() !in 1..Int.MAX_VALUE.toLong())
                return material(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
            val copied =
                copyTable(resource.size().toInt(), reader, checkpoint)
            checkpoint.check()
            return material(SourceState.READY, "btf.ready", data = copied)
        }

        resource as Arm64Image
        var data: ByteBuffer? = null
        val streamed =
            streamBtf(
                reader, SourceKind.ARM64_IMAGE, target, checkpoint, ScratchImageFaults.NONE) {
                    table,
                    _ ->
                    if (table.size !in 1L..Int.MAX_VALUE.toLong())
                        Pair(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
                    else {
                        data =
                            copyTable(table.size.toInt(), table, checkpoint)
                        checkpoint.check()
                        Pair(SourceState.READY, "btf.ready")
                    }
                }
        val steps = origin.steps() + streamed.steps
        return material(
            streamed.state,
            streamed.reason,
            steps,
            if (streamed.state == SourceState.READY) data else null)
    }

    /** Converts each complete table in one already-selected Image into an independent material. */
    fun convertPreparedOccurrences(
        resource: KernelResource,
        reader: SourceReader,
        rootSourceSize: Long,
        checkpoint: OperationCheckpoint
    ): List<ResolvedBtfOccurrence> {
        if (resource !is Arm64Image)
            return listOf(
                ResolvedBtfOccurrence(
                    convertPreparedResource(resource, reader, rootSourceSize, checkpoint)))
        val origin = resource.origin()
        val target =
            if (resource.endianness() == Endianness.LITTLE) BtfTarget.AARCH64_LE
            else BtfTarget.AARCH64_BE
        val materials = ArrayList<ResolvedBtfOccurrence>()
        val streamed =
            streamBtfOccurrences(
                reader,
                SourceKind.ARM64_IMAGE,
                target,
                checkpoint,
                ScratchImageFaults.NONE,
                onTable = { table, _, tableSteps, _ ->
                    if (table.size !in 1L..Int.MAX_VALUE.toLong()) {
                        val steps = origin.steps() + tableSteps
                        materials +=
                            ResolvedBtfOccurrence(
                                BtfMaterialAccess.fromOwned(
                                    origin.sourceKind(),
                                    origin.format(),
                                    target,
                                    SourceState.LIMIT_EXCEEDED,
                                    StableCode("btf.limit_exceeded"),
                                    UInt64.fromBits(rootSourceSize),
                                    steps,
                                    null))
                        Pair(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
                    } else {
                        val data =
                            copyTable(table.size.toInt(), table, checkpoint)
                        checkpoint.check()
                        materials +=
                            ResolvedBtfOccurrence(
                                BtfMaterialAccess.fromOwned(
                                    origin.sourceKind(),
                                    origin.format(),
                                    target,
                                    SourceState.READY,
                                    StableCode("btf.ready"),
                                    UInt64.fromBits(rootSourceSize),
                                    origin.steps() + tableSteps,
                                    data))
                        Pair(SourceState.READY, "btf.ready")
                    }
                },
                onDamage = { imageOffset, checked, unknown, reason, damageSteps, _ ->
                    /** Coalesces inspected byte spans into normalized ranges. */
                    fun ranges(spans: List<ByteSpan>) =
                        spans.map { span ->
                            val start = Math.addExact(imageOffset, span.offset)
                            val end = Math.addExact(start, span.length)
                            DamageRange(
                                CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                                EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(start), UInt64.fromBits(span.length)))
                        }

                    val damage = DamageObservation(reason, ranges(checked), ranges(unknown))
                    val state =
                        if (reason.value() == "btf.target_mismatch") SourceState.TARGET_MISMATCH
                        else SourceState.PARTIAL
                    materials +=
                        ResolvedBtfOccurrence(
                            BtfMaterialAccess.fromOwned(
                                origin.sourceKind(),
                                origin.format(),
                                target,
                                state,
                                reason,
                                UInt64.fromBits(rootSourceSize),
                                origin.steps() + damageSteps,
                                null),
                            damage)
                })
        if (materials.isNotEmpty()) return materials.toList()
        return listOf(
            ResolvedBtfOccurrence(
                BtfMaterialAccess.fromOwned(
                    origin.sourceKind(),
                    origin.format(),
                    target,
                    streamed.state,
                    StableCode(streamed.reason),
                    UInt64.fromBits(rootSourceSize),
                    origin.steps() + streamed.steps,
                    null)))
    }

    /** Builds BTF material from an Image already prepared and owned by the analyzer scope. */
    fun convertPreparedImage(
        view: MaterialView,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): BtfMaterial {
        val reader =
            view.reader
                ?: return BtfMaterialAccess.fromOwned(
                    view.sourceKind,
                    view.rootFormat,
                    target,
                    view.terminal,
                    StableCode(view.reason),
                    UInt64.fromBits(view.sourceSize),
                    view.steps,
                    null)
        val imageSize = minOf(view.declaredImageSize ?: 0L, reader.size)
        /** Creates prepared-image status with accumulated conversion steps. */
        fun material(
            state: SourceState,
            reason: String,
            steps: List<ArtifactConversionStep> = view.steps,
            data: ByteBuffer? = null
        ) =
            BtfMaterialAccess.fromOwned(
                view.sourceKind,
                view.rootFormat,
                target,
                state,
                StableCode(reason),
                UInt64.fromBits(view.sourceSize),
                steps,
                data)
        if (imageSize < 64L)
            return material(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        val header = reader.readFully(0, 64).asReadOnlyBuffer()
        val imageProblem = imageCheck(header)
        if (imageProblem != null) return material(imageProblem, "input.kernel_corrupt")
        try {
            verifyImageTarget(header, target)
        } catch (_: TargetMismatch) {
            return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
        }
        val found = discoverBtf(reader, 0, imageSize, null, checkpoint)
        if (found !is Discovery.Ready)
            return when (found) {
                Discovery.Absent -> material(SourceState.BTF_ABSENT, "btf.no_table")
                is Discovery.Invalid ->
                    material(
                        when (found.code.value()) {
                            "btf.ambiguous" -> SourceState.BTF_AMBIGUOUS
                            "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                            else -> SourceState.BTF_CORRUPT
                        },
                        found.code.value())

                is Discovery.Ready -> error("unreachable")
            }
        if ((found.endianness == Endianness.LITTLE) != (target == BtfTarget.AARCH64_LE))
            return material(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
        val steps =
            view.steps +
                ArtifactConversionStep(
                    ArtifactConversionOperation.IMAGE_BTF_SLICE,
                    UInt64.fromBits(found.imageOffset),
                    UInt64.fromBits(found.length),
                    DetectedFormat.RAW_BTF,
                    UInt64.fromBits(found.length))
        if (found.length !in 1..Int.MAX_VALUE.toLong())
            return material(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded", steps)
        val table =
            object : BoundedReader {
                override val size = found.length

                /** Reads a bounded range from the current streaming image. */
                override fun readFully(offset: Long, length: Int): ByteBuffer {
                    if (offset < 0 ||
                        length < 1 ||
                        offset > size ||
                        length.toLong() > size - offset)
                        throw InputFailed(StableCode("input.invalid_range"))
                    return reader.readFully(found.sourceOffset + offset, length)
                }

                override fun readInto(offset: Long, destination: ByteBuffer) {
                    val length = destination.remaining()
                    if (offset < 0 ||
                        length < 1 ||
                        offset > size ||
                        length.toLong() > size - offset)
                        throw InputFailed(StableCode("input.invalid_range"))
                    reader.readInto(found.sourceOffset + offset, destination)
                }
            }
        val copied =
            copyTable(found.length.toInt(), table, checkpoint)
        return material(SourceState.READY, "btf.ready", steps, copied)
    }

    /** Converts all complete BTF occurrences from a prepared Image view, retaining each slice. */
    fun convertPreparedImageOccurrences(
        view: MaterialView,
        target: BtfTarget,
        checkpoint: OperationCheckpoint
    ): List<BtfMaterial> {
        val reader =
            view.reader
                ?: return listOf(
                    BtfMaterialAccess.fromOwned(
                        view.sourceKind,
                        view.rootFormat,
                        target,
                        view.terminal,
                        StableCode(view.reason),
                        UInt64.fromBits(view.sourceSize),
                        view.steps,
                        null))
        // A prepared Image's reader is the selected logical view. Keep header format/target
        // validation below, but scan the whole bounded view just like the streaming path.
        val imageSize = reader.size
        /** Records an invalid prepared-image state and its reason. */
        fun invalid(state: SourceState, reason: String) =
            listOf(
                BtfMaterialAccess.fromOwned(
                    view.sourceKind,
                    view.rootFormat,
                    target,
                    state,
                    StableCode(reason),
                    UInt64.fromBits(view.sourceSize),
                    view.steps,
                    null))
        if (imageSize < 64L)
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        val header = reader.readFully(0, 64).asReadOnlyBuffer()
        imageCheck(header)?.let {
            return invalid(it, "input.kernel_corrupt")
        }
        try {
            verifyImageTarget(header, target)
        } catch (_: TargetMismatch) {
            return invalid(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
        }
        val found =
            when (val found = discoverBtfOccurrences(reader, 0, imageSize, checkpoint)) {
                DiscoverySet.Absent -> return invalid(SourceState.BTF_ABSENT, "btf.no_table")
                is DiscoverySet.Invalid ->
                    return invalid(
                        when (found.code.value()) {
                            "btf.limit_exceeded" -> SourceState.LIMIT_EXCEEDED
                            else -> SourceState.BTF_CORRUPT
                        },
                        found.code.value())

                is DiscoverySet.Ready -> found
            }
        val materials = ArrayList<BtfMaterial>(found.tables.size + found.damages.size)
        for (table in found.tables) {
            checkpoint.check()
            if ((table.endianness == Endianness.LITTLE) != (target == BtfTarget.AARCH64_LE))
                return invalid(SourceState.TARGET_MISMATCH, "btf.target_mismatch")
            val steps =
                view.steps +
                    ArtifactConversionStep(
                        ArtifactConversionOperation.IMAGE_BTF_SLICE,
                        UInt64.fromBits(table.imageOffset),
                        UInt64.fromBits(table.length),
                        DetectedFormat.RAW_BTF,
                        UInt64.fromBits(table.length))
            if (table.length !in 1L..Int.MAX_VALUE.toLong())
                return invalid(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
            val bounded = boundedTable(reader, table.sourceOffset, table.length)
            val data =
                copyTable(table.length.toInt(), bounded, checkpoint)
            materials +=
                BtfMaterialAccess.fromOwned(
                    view.sourceKind,
                    view.rootFormat,
                    target,
                    SourceState.READY,
                    StableCode("btf.ready"),
                    UInt64.fromBits(view.sourceSize),
                    steps,
                    data)
        }
        for (damage in found.damages) {
            checkpoint.check()
            materials +=
                BtfMaterialAccess.fromOwned(
                    view.sourceKind,
                    view.rootFormat,
                    target,
                    SourceState.PARTIAL,
                    damage.reason,
                    UInt64.fromBits(view.sourceSize),
                    view.steps,
                    null)
        }
        return materials.toList()
    }

    /** Prepares one caller-selected boot or Image for the Symbol provider. */
    fun prepareSymbolImage(
        source: SourceReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint
    ): PreparedKernelImage {
        val steps = ArrayList<ArtifactConversionStep>(2)
        val prefix = source.readFully(0, minOf(source.size, 64L).toInt()).asReadOnlyBuffer()
        val rootFormat =
            if (prefix.remaining() >= 8 && ascii(prefix, 0, 8) == "ANDROID!")
                DetectedFormat.ANDROID_BOOT
            else kernelFormat(prefix)

        /**
         * Builds an invalid prepared-image result using the root format and recorded conversion
         * steps.
         */
        fun invalid(state: SourceState, reason: String) =
            PreparedKernelImage.Invalid(state, reason, rootFormat, steps.toList())
        if ((kind == SourceKind.ANDROID_BOOT && rootFormat != DetectedFormat.ANDROID_BOOT) ||
            (kind == SourceKind.ARM64_IMAGE &&
                rootFormat !in
                    setOf(
                        DetectedFormat.ARM64_IMAGE,
                        DetectedFormat.GZIP,
                        DetectedFormat.LZ4_LEGACY)))
            return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
        var payloadOffset = 0L
        var payloadSize = source.size
        var payloadFormat = rootFormat
        if (kind == SourceKind.ANDROID_BOOT) {
            if (prefix.remaining() < 44)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            val version = littleInt(prefix, 40)
            if (version !in 3..4)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported")
            val headerSize = littleInt(prefix, 20)
            val kernelSize = littleInt(prefix, 8)
            if (headerSize !in 1580..4096 ||
                kernelSize < 1 ||
                source.size < 4096L ||
                kernelSize.toLong() > source.size - 4096L)
                return invalid(SourceState.SOURCE_CORRUPT, "input.boot_corrupt")
            payloadOffset = 4096L
            payloadSize = kernelSize.toLong()
            payloadFormat =
                kernelFormat(
                    source
                        .readFully(payloadOffset, minOf(payloadSize, 64L).toInt())
                        .asReadOnlyBuffer())
            if (payloadFormat == DetectedFormat.UNKNOWN)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
        }
        val bytes: ByteArray
        val size: Int
        if (payloadFormat == DetectedFormat.GZIP || payloadFormat == DetectedFormat.LZ4_LEGACY) {
            if (kind == SourceKind.ANDROID_BOOT)
                steps +=
                    ArtifactConversionStep(
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        UInt64.fromBits(payloadOffset),
                        UInt64.fromBits(payloadSize),
                        payloadFormat,
                        UInt64.fromBits(payloadSize))
            val decoded =
                try {
                    CompressedKernelDecoder.decode(
                        source, payloadOffset, payloadSize, payloadFormat, checkpoint)
                } catch (problem: CompressedKernelProblem) {
                    return invalid(problem.state, problem.reason)
                }
            bytes = decoded.bytes
            size = decoded.size
            if (size < 64)
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            val header = ByteBuffer.wrap(bytes, 0, 64)
            if (ascii(header, 56, 4) != "ARMd")
                return invalid(SourceState.FORMAT_UNSUPPORTED, "input.kernel_format_unsupported")
            val check = imageCheck(header)
            if (check != null) return invalid(check, "input.kernel_corrupt")
            steps +=
                ArtifactConversionStep(
                    if (payloadFormat == DetectedFormat.GZIP)
                        ArtifactConversionOperation.GZIP_DECOMPRESS
                    else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS,
                    UInt64.fromBits(0),
                    UInt64.fromBits(decoded.consumed),
                    DetectedFormat.ARM64_IMAGE,
                    UInt64.fromBits(size.toLong()))
        } else {
            if (payloadSize > CompressedKernelDecoder.MAX_IMAGE_BYTES)
                return invalid(SourceState.LIMIT_EXCEEDED, "symbol.image_limit")
            size = payloadSize.toInt()
            bytes = ByteArray(size)
            var position = 0
            while (position < size) {
                checkpoint.check()
                val count = minOf(KernelResource.MAX_READ_BYTES, size - position)
                source
                    .readFully(payloadOffset + position, count)
                    .asReadOnlyBuffer()
                    .get(bytes, position, count)
                position += count
            }
            val header = ByteBuffer.wrap(bytes, 0, minOf(64, size))
            val check = imageCheck(header)
            if (check != null) return invalid(check, "input.kernel_corrupt")
            if (kind == SourceKind.ANDROID_BOOT)
                steps +=
                    ArtifactConversionStep(
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                        UInt64.fromBits(payloadOffset),
                        UInt64.fromBits(payloadSize),
                        DetectedFormat.ARM64_IMAGE,
                        UInt64.fromBits(payloadSize))
        }
        val header = ByteBuffer.wrap(bytes, 0, 64)
        val declared = littleLong(header, 16)
        if (declared == 0L)
            return invalid(SourceState.FORMAT_UNSUPPORTED, "symbol.image_size_unavailable")
        val endianness =
            if (littleLong(header, 24) and 1L == 0L) Endianness.LITTLE else Endianness.BIG
        return PreparedKernelImage.Ready(
            bytes, size, declared, endianness, rootFormat, steps.toList())
    }

    /** Identifies the kernel image format from its header. */
    internal fun kernelFormat(bytes: ByteBuffer): DetectedFormat =
        when {
            bytes.remaining() >= 2 &&
                (bytes.get(0).toInt() and 0xff) == 0x1f &&
                (bytes.get(1).toInt() and 0xff) == 0x8b -> DetectedFormat.GZIP

            bytes.remaining() >= 4 &&
                (bytes.get(0).toInt() and 0xff) == 0x02 &&
                (bytes.get(1).toInt() and 0xff) == 0x21 &&
                (bytes.get(2).toInt() and 0xff) == 0x4c &&
                (bytes.get(3).toInt() and 0xff) == 0x18 -> DetectedFormat.LZ4_LEGACY

            bytes.remaining() >= 60 && ascii(bytes, 56, 4) == "ARMd" -> DetectedFormat.ARM64_IMAGE

            else -> DetectedFormat.UNKNOWN
        }

    /** Checks whether an image header is structurally supported. */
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

    /** Checks that an image header's architecture and endianness match the requested BTF target. */
    private fun verifyImageTarget(header: ByteBuffer, target: BtfTarget) {
        val flags = littleLong(header, 24)
        if (((flags and 1L) != 0L) != (target == BtfTarget.AARCH64_BE)) throw TargetMismatch()
    }

    /** Describes a BTF candidate span and the byte ranges inspected to establish it. */
    internal data class Span(
        val sourceOffset: Long,
        val imageOffset: Long,
        val length: Long,
        val endianness: Endianness,
        val checked: List<ByteSpan> = emptyList()
    )

    /** Represents a candidate discovered while scanning for BTF. */
    internal sealed interface Candidate {
        /** Indicates bytes that do not form a BTF table candidate. */
        data object Noise : Candidate

        /** Carries the location of a structurally valid BTF table candidate. */
        data class Valid(val span: Span) : Candidate

        /**
         * Carries an invalid candidate's reason, checked ranges, unknown ranges, and proven
         * envelope boundary.
         */
        data class Invalid(
            val code: StableCode,
            val checked: List<ByteSpan>,
            val unknown: List<ByteSpan>,
            val provenEnvelopeEnd: Long?
        ) : Candidate
    }

    /**
     * Scans an image range for BTF candidates while respecting optional extraction limits and
     * cancellation.
     */
    private fun discoverBtf(
        source: BoundedReader,
        imageOffset: Long,
        imageSize: Long,
        limits: ExtractionLimits?,
        checkpoint: OperationCheckpoint? = null
    ): Discovery {
        var cursor = 0L
        var valid: Span? = null
        var invalid: StableCode? = null
        var signatures = 0L
        while (cursor < imageSize) {
            checkpoint?.check()
            val length = minOf(imageSize - cursor, 65_539L).toInt()
            val bytes = source.readFully(imageOffset + cursor, length).asReadOnlyBuffer()
            val inspected = minOf(65_536, length - 1)
            var skipTo: Long? = null
            for (index in 0 until inspected) {
                if (index + 3 >= length ||
                    !magicBtf(bytes, index) ||
                    (bytes.get(index + 2).toInt() and 0xff) != 1 ||
                    (bytes.get(index + 3).toInt() and 0xff) != 0)
                    continue
                if (++signatures > (limits?.maxBtfTypes()?.toLong() ?: Long.MAX_VALUE))
                    return Discovery.Invalid(StableCode("btf.limit_exceeded"))
                when (val checked =
                    inspectBtfCandidate(source, imageOffset, imageSize, cursor + index.toLong())) {
                    Candidate.Noise -> Unit
                    is Candidate.Valid -> {
                        if (valid != null && valid != checked.span)
                            return Discovery.Invalid(StableCode("btf.ambiguous"))
                        valid = checked.span
                        val spanEnd =
                            try {
                                Math.addExact(checked.span.imageOffset, checked.span.length)
                            } catch (_: ArithmeticException) {
                                return Discovery.Invalid(StableCode("btf.malformed"))
                            }
                        if (spanEnd <= checked.span.imageOffset || spanEnd > imageSize)
                            return Discovery.Invalid(StableCode("btf.malformed"))
                        skipTo = spanEnd
                        break
                    }

                    is Candidate.Invalid -> invalid = checked.code
                }
            }
            cursor = skipTo ?: cursor + minOf(65_536L, imageSize - cursor)
        }
        if (invalid != null) return Discovery.Invalid(invalid)
        val span = valid ?: return Discovery.Absent
        return Discovery.Ready(span.sourceOffset, span.imageOffset, span.length, span.endianness)
    }

    /** Inspects one potential BTF table and classifies its envelope and internal ranges. */
    internal fun inspectBtfCandidate(
        source: BoundedReader,
        imageOffset: Long,
        imageSize: Long,
        relativeOffset: Long,
        requireAlignedTypeLength: Boolean = false
    ): Candidate {
        val checked = ArrayList<ByteSpan>()
        var provenEnvelopeEnd: Long? = null
        /** Returns byte spans whose contents could not be established by the inspection. */
        fun unknown(): List<ByteSpan> {
            val limit = imageSize - relativeOffset
            var cursor = 0L
            val gaps = ArrayList<ByteSpan>()
            for (span in checked.sortedBy { it.offset }) {
                if (span.offset > cursor) gaps += ByteSpan(cursor, span.offset - cursor)
                cursor = maxOf(cursor, Math.addExact(span.offset, span.length))
            }
            if (cursor < limit) gaps += ByteSpan(cursor, limit - cursor)
            return gaps
        }

        /** Creates an invalid-candidate result using the supplied reason code. */
        fun invalid(code: String = "btf.malformed") =
            Candidate.Invalid(StableCode(code), checked.toList(), unknown(), provenEnvelopeEnd)
        if (relativeOffset < 0 || relativeOffset >= imageSize) return invalid()
        val available = imageSize - relativeOffset
        if (available < 4) {
            if (available > 0) checked += ByteSpan(0, available)
            return invalid()
        }
        val signature =
            source.readFully(Math.addExact(imageOffset, relativeOffset), 4).asReadOnlyBuffer()
        checked += ByteSpan(0, 4)
        if (!magicBtf(signature, 0)) return invalid()
        val little = (signature.get(0).toInt() and 0xff) == 0x9f
        if ((signature.get(2).toInt() and 0xff) != 1 || (signature.get(3).toInt() and 0xff) != 0)
            return invalid("btf.kind_unsupported")
        /** Reads a 32-bit little-endian word from the current candidate buffer. */
        fun word(offset: Int): Long {
            val bytes =
                source
                    .readFully(
                        Math.addExact(imageOffset, Math.addExact(relativeOffset, offset.toLong())),
                        4)
                    .asReadOnlyBuffer()
            checked += ByteSpan(offset.toLong(), 4)
            var value = 0L
            for (index in 0..3) {
                val byte = bytes.get(index).toLong() and 0xffL
                value = value or (byte shl (if (little) index * 8 else (3 - index) * 8))
            }
            return value
        }
        if (available < 24) return invalid()
        val headerLength = word(4)
        val typeOffset = word(8)
        val typeLength = word(12)
        val stringOffset = word(16)
        val stringLength = word(20)
        if (typeOffset > available && stringOffset > available) return Candidate.Noise
        if (headerLength < 24L ||
            typeOffset % 4L != 0L ||
            requireAlignedTypeLength && typeLength % 4L != 0L ||
            stringLength < 1L)
            return invalid()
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
            return invalid()
        }
        if (typeEnd > stringStart ||
            stringEnd > available ||
            typeEnd > available ||
            stringEnd <= headerLength)
            return invalid()
        provenEnvelopeEnd = maxOf(typeEnd, stringEnd)
        val absoluteStringStart = imageOffset + relativeOffset + stringStart
        checked += ByteSpan(stringStart, 1)
        val firstStringByte =
            source.readFully(absoluteStringStart, 1).asReadOnlyBuffer().get(0).toInt()
        checked += ByteSpan(stringStart + stringLength - 1, 1)
        val finalStringByte =
            source
                .readFully(absoluteStringStart + stringLength - 1, 1)
                .asReadOnlyBuffer()
                .get(0)
                .toInt()
        if (firstStringByte != 0 || finalStringByte != 0) return invalid()
        return Candidate.Valid(
            Span(
                imageOffset + relativeOffset,
                relativeOffset,
                maxOf(typeEnd, stringEnd),
                if (little) Endianness.LITTLE else Endianness.BIG,
                checked.toList()))
    }

    /** Checks whether the BTF magic bytes occur at the specified buffer offset. */
    private fun magicBtf(bytes: ByteBuffer, offset: Int): Boolean {
        if (offset + 1 >= bytes.remaining()) return false
        val first = bytes.get(offset).toInt() and 0xff
        val second = bytes.get(offset + 1).toInt() and 0xff
        return (first == 0x9f && second == 0xeb) || (first == 0xeb && second == 0x9f)
    }

    /** Returns the portions of a bounded range not covered by the supplied spans. */
    private fun complement(limit: Long, spans: List<ByteSpan>): List<ByteSpan> {
        var cursor = 0L
        val gaps = ArrayList<ByteSpan>()
        for (span in spans.sortedBy { it.offset }) {
            if (span.offset > cursor) gaps += ByteSpan(cursor, span.offset - cursor)
            cursor = maxOf(cursor, Math.addExact(span.offset, span.length))
        }
        if (cursor < limit) gaps += ByteSpan(cursor, limit - cursor)
        return gaps
    }

    /** Reads a little-endian 32-bit integer from a byte buffer. */
    internal fun littleInt(bytes: ByteBuffer, offset: Int): Int =
        (bytes.get(offset).toInt() and 0xff) or
            ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
            ((bytes.get(offset + 2).toInt() and 0xff) shl 16) or
            ((bytes.get(offset + 3).toInt() and 0xff) shl 24)

    /** Reads a little-endian 64-bit integer from a byte buffer. */
    internal fun littleLong(bytes: ByteBuffer, offset: Int): Long {
        var value = 0L
        for (index in 0..7) value =
            value or ((bytes.get(offset + index).toLong() and 0xffL) shl (index * 8))
        return value
    }

    /** Decodes a fixed byte range as ASCII text. */
    internal fun ascii(bytes: ByteBuffer, offset: Int, count: Int): String =
        String(ByteArray(count) { bytes.get(offset + it) }, Charsets.US_ASCII)
}
