/*
 * Discovers and converts embedded kernel artifacts into bounded prepared images and BTF
 * resources.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input

import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess.ReadFaultKind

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
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfEnvelope.ByteSpan
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfEnvelope.Candidate
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfEnvelope.Span
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfBtfLocator
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.CompressedKernelDecoder
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.CompressedKernelProblem
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ascii
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.imageCheck
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.kernelFormat
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.littleInt
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.littleLong
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.nio.ByteBuffer

/** Signals that an artifact's target does not match the requested kernel target. */
internal class TargetMismatch : RuntimeException()

/** Pairs resolved BTF material with any damaged occurrence found beside it. */
internal data class ResolvedBtfOccurrence(
    val material: BtfMaterial,
    val damage: DamageObservation? = null
)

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
    internal data class DiscoveredTable(
        val sourceOffset: Long,
        val imageOffset: Long,
        val length: Long,
        val endianness: Endianness,
        val checked: List<ByteSpan>
    )

    /**
     * Describes a damaged BTF occurrence, including inspected and unknown spans and any proven
     * envelope boundary.
     */
    internal data class DiscoveredDamage(
        val sourceOffset: Long,
        val imageOffset: Long,
        val checked: List<ByteSpan>,
        val unknown: List<ByteSpan>,
        val provenEnvelopeEnd: Long?,
        val reason: StableCode
    )

    /** Represents discovery as absent, invalid, or containing tables and damage records. */
    internal sealed interface DiscoverySet {
        /** Indicates that no BTF occurrence was found in the inspected image. */
        data object Absent : DiscoverySet

        /** Reports that BTF discovery found an invalid occurrence and its stable reason. */
        data class Invalid(val code: StableCode) : DiscoverySet

        /** Returns discovered valid tables together with damaged BTF occurrences. */
        data class Ready(val tables: List<DiscoveredTable>, val damages: List<DiscoveredDamage>) :
            DiscoverySet
    }

    /** One repeated Image view in a serial call. No reader, window or parsed table survives a read. */
    internal class PreparedImageDiscovery(val image: Arm64Image) {
        private var complete: DiscoverySet? = null
        private var failure: ReadFaultKind? = null

        fun locate(reader: BoundedReader, checkpoint: OperationCheckpoint): DiscoverySet {
            checkpoint.check()
            complete?.let { return it }
            when (failure) {
                ReadFaultKind.READ -> throw OptionalReadFailed()
                ReadFaultKind.DENIED -> throw OptionalAccessDenied()
                else -> Unit
            }
            val found = try {
                discoverBtfOccurrences(reader, 0L, image.size(), checkpoint)
            } catch (error: OptionalReadFailed) {
                failure = ReadFaultKind.READ
                throw error
            } catch (error: OptionalAccessDenied) {
                failure = ReadFaultKind.DENIED
                throw error
            }
            checkpoint.check()
            complete = found
            return found
        }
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
        preparedDiscovery: PreparedImageDiscovery? = null,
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
            preparedDiscovery = preparedDiscovery,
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
        preparedDiscovery: PreparedImageDiscovery? = null,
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
                BtfEnvelope.hasMagic(prefix, 0) -> DetectedFormat.RAW_BTF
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
                        if (preparedDiscovery != null && reader === source &&
                            offset == 0L && size == preparedDiscovery.image.size())
                            preparedDiscovery.locate(reader, checkpoint)
                        else discoverBtfOccurrences(reader, offset, size, checkpoint)) {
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
                val checked = BtfEnvelope.inspect(source, 0, source.size, 0)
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
                        val checked = BtfEnvelope.inspect(source, found.offset, found.size, 0)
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
        val bytes = ByteBuffer.allocate(minOf(imageSize, 65_539L).toInt())
        val data = bytes.array()
        while (cursor < imageSize) {
            checkpoint.check()
            val length = minOf(imageSize - cursor, 65_539L).toInt()
            bytes.clear().limit(length)
            source.readInto(Math.addExact(imageOffset, cursor), bytes)
            if (bytes.hasRemaining()) throw InputFailed(StableCode("input.source_contract"))
            bytes.flip()
            val inspected = minOf(65_536, length - 3)
            var skipTo: Long? = null
            for (index in 0 until inspected) {
                val first = data[index].toInt() and 0xff
                if (first != BtfEnvelope.MAGIC_LOW && first != BtfEnvelope.MAGIC_HIGH) continue
                if (!BtfEnvelope.hasMagic(bytes, index) ||
                    (bytes.get(index + 2).toInt() and 0xff) != 1 ||
                    (bytes.get(index + 3).toInt() and 0xff) != 0)
                    continue
                signatures = Math.addExact(signatures, 1)
                if (signatures > StandardLimits.btf.maxBtfTypes().toLong())
                    return DiscoverySet.Invalid(StableCode("btf.limit_exceeded"))
                when (val checked =
                    BtfEnvelope.inspect(source, imageOffset, imageSize, cursor + index.toLong())) {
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
        checkpoint: OperationCheckpoint,
        discovery: PreparedImageDiscovery? = null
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
                preparedDiscovery = discovery?.takeIf { it.image === resource },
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

    /** Checks that an image header's architecture and endianness match the requested BTF target. */
    private fun verifyImageTarget(header: ByteBuffer, target: BtfTarget) {
        val flags = littleLong(header, 24)
        if (((flags and 1L) != 0L) != (target == BtfTarget.AARCH64_BE)) throw TargetMismatch()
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
        val bytes = ByteBuffer.allocate(minOf(imageSize.coerceAtLeast(0), 65_539L).toInt())
        val data = bytes.array()
        while (cursor < imageSize) {
            checkpoint?.check()
            val length = minOf(imageSize - cursor, 65_539L).toInt()
            bytes.clear().limit(length)
            source.readInto(imageOffset + cursor, bytes)
            if (bytes.hasRemaining()) throw InputFailed(StableCode("input.source_contract"))
            bytes.flip()
            val inspected = minOf(65_536, length - 3)
            var skipTo: Long? = null
            for (index in 0 until inspected) {
                val first = data[index].toInt() and 0xff
                if (first != BtfEnvelope.MAGIC_LOW && first != BtfEnvelope.MAGIC_HIGH) continue
                if (!BtfEnvelope.hasMagic(bytes, index) ||
                    (bytes.get(index + 2).toInt() and 0xff) != 1 ||
                    (bytes.get(index + 3).toInt() and 0xff) != 0)
                    continue
                if (++signatures > (limits?.maxBtfTypes()?.toLong() ?: Long.MAX_VALUE))
                    return Discovery.Invalid(StableCode("btf.limit_exceeded"))
                when (val checked =
                    BtfEnvelope.inspect(source, imageOffset, imageSize, cursor + index.toLong())) {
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
}
