/*
 * Classifies declared FDT container kinds into bounded tree resources and records unsuccessful
 * source attempts.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input.fdt

import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint

/**
 * Records the state, stable code, source range, and optional child ordinal for one FDT
 * classification attempt.
 */
internal data class FdtAttemptSpec(
    val state: SourceState,
    val code: String,
    val offset: Long,
    val length: Long,
    val childIndex: Int? = null
)

/**
 * Describes a located FDT resource, including its root range, detected format, conversion
 * operation, and optional DTBO metadata.
 */
internal data class FdtResourceSpec(
    val format: DetectedFormat,
    val rootOffset: Long,
    val sourceLength: Long,
    val size: Long,
    val childIndex: Int?,
    val operation: ArtifactConversionOperation?,
    val dtboEntry: DtbMetadata? = null
)

/** Preserves the declared size and DTBO identifier, revision, and custom fields for an entry. */
internal data class DtbMetadata(
    val declaredSize: Long,
    val id: Long,
    val revision: Long,
    val custom: List<Long>
)

/** Groups the source attempts and usable FDT resources produced by classification. */
internal data class FdtResourceClassification(
    val attempts: List<FdtAttemptSpec>,
    val resources: List<FdtResourceSpec>
)

/** Selectors within one declared root. ELF children have no stable public ordinal. */
internal class FdtSelection(val indices: Set<Int>, val elfSpans: Set<Pair<Long, Long>>)

/** Routes only explicitly declared FDT source families. */
internal object FdtResourceClassifier {
    /**
     * Rejects non-FDT source kinds, handles empty or mismatched magic, then dispatches to the
     * matching container classifier.
     */
    fun classify(
        root: BoundedReader,
        kind: SourceKind,
        checkpoint: OperationCheckpoint,
        selected: FdtSelection? = null
    ): FdtResourceClassification {
        if (kind !in FDT_SOURCE_KINDS) throw IllegalArgumentException("not an FDT source kind")
        if (root.size == 0L) return terminal(SourceState.EMPTY, "input.empty", 0)
        if (!hasMagic(root, kind))
            return terminal(SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported", root.size)
        return when (kind) {
            SourceKind.RAW_FDT -> raw(root)
            SourceKind.VENDOR_BOOT -> vendorBoot(root, checkpoint, selected)
            SourceKind.DTBO -> dtbo(root, checkpoint, selected)
            SourceKind.ELF_DEVICE_TREES -> elf(root, checkpoint, selected)
            else -> error("validated FDT source kind")
        }
    }

    /** Validates a raw FDT envelope and returns one resource spanning its declared tree size. */
    private fun raw(root: BoundedReader): FdtResourceClassification {
        val envelope =
            try {
                FdtEnvelope.read(root)
            } catch (failure: ContainerMalformed) {
                return terminal(state(failure.reason), stable(failure.reason), root.size)
            }
        return FdtResourceClassification(
            listOf(FdtAttemptSpec(SourceState.READY, "resource.ready", 0, envelope.totalSize)),
            listOf(
                FdtResourceSpec(
                    DetectedFormat.FDT, 0, envelope.totalSize, envelope.totalSize, 0, null)))
    }

    /**
     * Parses vendor_boot and classifies each DTB child span, retaining failed children as attempts.
     */
    private fun vendorBoot(
        root: BoundedReader,
        checkpoint: OperationCheckpoint,
        selected: FdtSelection?
    ): FdtResourceClassification {
        val image =
            try {
                VendorBootParser(root, checkpoint, allowEmptyDtb = true).parse()
            } catch (failure: ContainerMalformed) {
                val (state, code) = containerTerminal(failure.reason, "vendor_boot")
                return terminal(state, code, root.size)
            }
        if (image.dtbSize == 0L) return terminal(SourceState.EMPTY, "vendor_boot.no_dtb", root.size)
        val attempts = ArrayList<FdtAttemptSpec>()
        attempts += FdtAttemptSpec(SourceState.READY, "resource.ready", 0, root.size)
        val resources = ArrayList<FdtResourceSpec>()
        for (span in image.children) {
            checkpoint.check()
            if (selected != null && span.ordinal !in selected.indices) continue
            val (envelope, failure) = envelope(span.reader(root))
            if (envelope == null) {
                val (state, code) = contentTerminal(failure!!)
                attempts += FdtAttemptSpec(state, code, span.offset, span.size, span.ordinal)
            } else {
                attempts +=
                    FdtAttemptSpec(
                        SourceState.READY, "resource.ready", span.offset, span.size, span.ordinal)
                resources +=
                    FdtResourceSpec(
                        DetectedFormat.VENDOR_BOOT,
                        span.offset,
                        span.size,
                        envelope.totalSize,
                        span.ordinal,
                        ArtifactConversionOperation.VENDOR_BOOT_DTB_SLICE)
            }
        }
        return FdtResourceClassification(attempts, resources)
    }

    /**
     * Parses the DTBO table and classifies each entry, attaching its table metadata to valid
     * resources.
     */
    private fun dtbo(
        root: BoundedReader,
        checkpoint: OperationCheckpoint,
        selected: FdtSelection?
    ): FdtResourceClassification {
        val image =
            try {
                DtboTableParser(root, checkpoint).parse()
            } catch (failure: ContainerMalformed) {
                val (state, code) = containerTerminal(failure.reason, "dtbo")
                return terminal(state, code, root.size)
            }
        if (image.entries.isEmpty())
            return terminal(SourceState.EMPTY, "dtbo.no_entries", root.size)
        val attempts = ArrayList<FdtAttemptSpec>()
        attempts += FdtAttemptSpec(SourceState.READY, "resource.ready", 0, root.size)
        val resources = ArrayList<FdtResourceSpec>()
        for (entry in image.entries) {
            checkpoint.check()
            if (selected != null && entry.ordinal !in selected.indices) continue
            val (header, failure) = envelope(entry.reader(root))
            if (header == null) {
                val (state, code) = contentTerminal(failure!!)
                attempts += FdtAttemptSpec(state, code, entry.offset, entry.size, entry.ordinal)
            } else {
                attempts +=
                    FdtAttemptSpec(
                        SourceState.READY,
                        "resource.ready",
                        entry.offset,
                        entry.size,
                        entry.ordinal)
                resources +=
                    FdtResourceSpec(
                        DetectedFormat.DTBO,
                        entry.offset,
                        entry.size,
                        header.totalSize,
                        entry.ordinal,
                        ArtifactConversionOperation.DTBO_ENTRY_SLICE,
                        DtbMetadata(entry.size, entry.id, entry.revision, entry.custom))
            }
        }
        return FdtResourceClassification(attempts, resources)
    }

    /** Locates FDT payloads in ELF load segments and returns them as slice resources. */
    private fun elf(
        root: BoundedReader,
        checkpoint: OperationCheckpoint,
        selected: FdtSelection?
    ): FdtResourceClassification {
        val image =
            try {
                ElfFdtLocator(root, checkpoint).locateForPreparation()
            } catch (failure: ContainerMalformed) {
                val code = stable(failure.reason)
                val state =
                    when (failure.reason) {
                        "input.empty" -> SourceState.EMPTY
                        "input.format_unsupported",
                        "elf_fdt.ident",
                        "elf_fdt.version" -> SourceState.FORMAT_UNSUPPORTED
                        else -> SourceState.SOURCE_CORRUPT
                    }
                return terminal(state, code, root.size)
            }
        if (image.children.isEmpty())
            return terminal(SourceState.EMPTY, "elf_fdt.no_blob", root.size)
        val attempts = ArrayList<FdtAttemptSpec>()
        attempts += FdtAttemptSpec(SourceState.READY, "resource.ready", 0, root.size)
        val resources =
            image.children.mapNotNull { span ->
                checkpoint.check()
                // Candidate validity and overlap are shared, so filter only after location.
                if (selected != null && (span.offset to span.size) !in selected.elfSpans)
                    return@mapNotNull null
                attempts +=
                    FdtAttemptSpec(SourceState.READY, "resource.ready", span.offset, span.size)
                FdtResourceSpec(
                    DetectedFormat.ELF,
                    span.offset,
                    span.size,
                    span.size,
                    null,
                    ArtifactConversionOperation.ELF_PT_LOAD_FDT_SLICE)
            }
        return FdtResourceClassification(attempts, resources)
    }

    /** Converts FDT envelope parsing into a nullable envelope and failure reason pair. */
    private fun envelope(reader: BoundedReader): Pair<FdtEnvelope?, String?> =
        try {
            FdtEnvelope.read(reader) to null
        } catch (failure: ContainerMalformed) {
            null to failure.reason
        }

    /**
     * Creates a classification with one terminal attempt covering the inspected source and no
     * resources.
     */
    private fun terminal(state: SourceState, code: String, rootSize: Long) =
        FdtResourceClassification(listOf(FdtAttemptSpec(state, code, 0, rootSize)), emptyList())

    /**
     * Maps an FDT content failure to the corresponding unsupported-version or corrupt-header state
     * and code.
     */
    private fun contentTerminal(reason: String): Pair<SourceState, String> =
        when (reason) {
            "fdt.version" -> SourceState.FORMAT_UNSUPPORTED to "fdt.version"
            else -> SourceState.SOURCE_CORRUPT to "fdt.header"
        }

    /** Maps a container failure to its source state and stable container code. */
    private fun containerTerminal(reason: String, prefix: String): Pair<SourceState, String> =
        when {
            reason == "${prefix}.version" -> SourceState.FORMAT_UNSUPPORTED to reason
            reason == "vendor_boot.dtb_range" && prefix == "vendor_boot" ->
                SourceState.SOURCE_CORRUPT to reason
            else -> SourceState.SOURCE_CORRUPT to reason
        }

    /** Maps an FDT envelope reason to its source state. */
    private fun state(reason: String): SourceState =
        when (reason) {
            "fdt.version" -> SourceState.FORMAT_UNSUPPORTED
            else -> SourceState.SOURCE_CORRUPT
        }

    /**
     * Preserves known stable FDT and container failure codes, falling back to the generic FDT
     * header code.
     */
    private fun stable(reason: String): String =
        when (reason) {
            "input.empty",
            "input.format_unsupported",
            "elf_fdt.header",
            "elf_fdt.ident",
            "elf_fdt.version",
            "elf_fdt.header_size",
            "elf_fdt.program_headers",
            "elf_fdt.extended_program_count",
            "elf_fdt.load_range",
            "elf_fdt.range",
            "elf_fdt.ambiguous_file_ownership",
            "elf_fdt.overlapping_candidates",
            "fdt.header",
            "fdt.version",
            "vendor_boot.header",
            "vendor_boot.version",
            "vendor_boot.dtb_range",
            "vendor_boot.dtb_child",
            "vendor_boot.dtb_size",
            "vendor_boot.v4_table",
            "vendor_boot.v4_tail",
            "vendor_boot.range",
            "dtbo.header",
            "dtbo.magic",
            "dtbo.version",
            "dtbo.entries_range",
            "dtbo.payload_range",
            "dtbo.payload_overlap",
            "dtbo.range" -> reason

            else -> "fdt.header"
        }

    /** Checks the source prefix against the magic associated with the declared FDT source kind. */
    private fun hasMagic(root: BoundedReader, kind: SourceKind): Boolean {
        val magic =
            when (kind) {
                SourceKind.RAW_FDT -> FDT_MAGIC
                SourceKind.VENDOR_BOOT -> VENDOR_BOOT_MAGIC
                SourceKind.DTBO -> DTBO_MAGIC
                SourceKind.ELF_DEVICE_TREES -> ELF_MAGIC
                else -> return false
            }
        if (root.size < magic.size) return false
        return root.bytes(0, magic.size).contentEquals(magic)
    }

    private val FDT_SOURCE_KINDS =
        setOf(
            SourceKind.RAW_FDT,
            SourceKind.VENDOR_BOOT,
            SourceKind.DTBO,
            SourceKind.ELF_DEVICE_TREES)
    private val FDT_MAGIC = byteArrayOf(0xd0.toByte(), 0x0d, 0xfe.toByte(), 0xed.toByte())
    private val VENDOR_BOOT_MAGIC = "VNDRBOOT".toByteArray(Charsets.US_ASCII)
    private val DTBO_MAGIC = byteArrayOf(0xd7.toByte(), 0xb7.toByte(), 0xab.toByte(), 0x1e)
    private val ELF_MAGIC = byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
}
