/*
 * Streams selected symbol records to the caller's sink and returns a summary without retaining
 * the full symbol table.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.ElfSymbolCompanion
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.KernelImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.PreparedImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** A single caller-thread scan with no retained symbol table. */
internal object SymbolScanCoordinator {
    /**
     * Identifies allocation points used to exercise failure handling in neighbor and record output
     * paths.
     */
    internal enum class AllocationPoint {
        NEIGHBOR_LIST_CREATE,
        NEIGHBOR_TIE_APPEND,
        NEIGHBOR_TIE_SORT,
        SYMBOL_RECORD
    }

    /**
     * Scans a prepared symbol resource using its borrowed reader and writes matching records to the
     * sink.
     */
    fun scanPrepared(
        resource: KernelResource,
        selection: SymbolSelection,
        sink: KernelRecordSink,
        borrow: PreparedResourcesAccess.CallBorrow,
        allocationFault: ((AllocationPoint) -> Unit)? = null
    ): ExtractionOutcome<AnalysisSummary> {
        val root = resource.origin().root()
        val input =
            when (resource) {
                is SymbolText ->
                    when (resource.origin().sourceKind()) {
                        SourceKind.SYSTEM_MAP -> SymbolInput.SystemMap(root)
                        SourceKind.KALLSYMS_TEXT ->
                            SymbolInput.KallsymsText(root, resource.addressSpace())
                        SourceKind.PROC_KALLSYMS -> SymbolInput.ProcKallsyms(root)
                        else ->
                            return ExtractionOutcome.Rejected(
                                RejectionStage.REQUEST_VALIDATION,
                                ExtractionFailure(
                                    StableCode("request.invalid"),
                                    StableCode("symbol.input_invalid")))
                    }

                is ElfSymbolTable -> SymbolInput.Vmlinux(root)
                is Arm64Image,
                is EmbeddedKallsymsTable ->
                    when (resource.origin().sourceKind()) {
                        SourceKind.ANDROID_BOOT -> SymbolInput.AndroidBoot(root)
                        SourceKind.ARM64_IMAGE -> SymbolInput.Arm64Image(root)
                        else ->
                            return ExtractionOutcome.Rejected(
                                RejectionStage.REQUEST_VALIDATION,
                                ExtractionFailure(
                                    StableCode("request.invalid"),
                                    StableCode("symbol.input_invalid")))
                    }

                else ->
                    return ExtractionOutcome.Rejected(
                        RejectionStage.REQUEST_VALIDATION,
                        ExtractionFailure(
                            StableCode("request.invalid"), StableCode("symbol.input_invalid")))
            }
        return scan(
            input,
            selection,
            sink,
            allocationFault = allocationFault,
            preparedResource = resource,
            preparedBorrow = borrow)
    }

    /**
     * Scans a symbol input on the caller thread, streams matches to the sink, and summarizes the
     * terminal provider state.
     */
    fun scan(
        input: SymbolInput,
        selection: SymbolSelection,
        sink: KernelRecordSink,
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
        allocationFault: ((AllocationPoint) -> Unit)? = null,
        preparedResource: KernelResource? = null,
        preparedBorrow: PreparedResourcesAccess.CallBorrow? = null
    ): ExtractionOutcome<AnalysisSummary> {
        val checkpoint = OperationCheckpoint()
        var count = 0L
        var sinkFailure = false
        val ref = KernelRecord.SourceRef(0, 0)
        /**
         * Checks cancellation, writes one record to the sink, and increments the emitted-record
         * count.
         */
        fun emit(record: KernelRecord) {
            checkpoint.check()
            try {
                sink.accept(record)
            } catch (error: Exception) {
                sinkFailure = true
                throw error
            }
            count = Math.addExact(count, 1)
        }

        val kind =
            when (input) {
                is SymbolInput.SystemMap -> SourceKind.SYSTEM_MAP
                is SymbolInput.KallsymsText -> SourceKind.KALLSYMS_TEXT
                is SymbolInput.ProcKallsyms -> SourceKind.PROC_KALLSYMS
                is SymbolInput.AndroidBoot -> SourceKind.ANDROID_BOOT
                is SymbolInput.Arm64Image -> SourceKind.ARM64_IMAGE
                is SymbolInput.Vmlinux -> SourceKind.ELF_VMLINUX
            }
        val space =
            when (input) {
                is SymbolInput.ProcKallsyms -> AddressSpace.RUNTIME_VIRTUAL
                is SymbolInput.KallsymsText -> input.declaredSpace()
                else -> AddressSpace.STATIC_VIRTUAL
            }

        /** Converts a parsed symbol entry into the public record used for scan output. */
        fun symbolMatch(entry: SymbolEntry): KernelRecord.SymbolMatch {
            val record =
                try {
                    allocationFault?.invoke(AllocationPoint.SYMBOL_RECORD)
                    entry.record(space)
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
            return try {
                KernelRecord.SymbolMatch(ref, record)
            } catch (_: OutOfMemoryError) {
                throw SymbolAllocationFailure()
            }
        }
        return try {
            emit(KernelRecord.ProviderBegin(0, ProviderKind.SYMBOL))
            emit(KernelRecord.SourceBegin(ref, kind))
            val chosen =
                try {
                    allocationFault?.invoke(AllocationPoint.NEIGHBOR_LIST_CREATE)
                    ArrayList<SymbolEntry>()
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
            var nearest: Long? = null
            var knownSize: Long? = null
            var textAnchor: Long? = null
            /**
             * Filters or emits one parsed symbol according to the requested exact, fragment, or
             * neighbor selection.
             */
            fun accept(entry: SymbolEntry) {
                if (selection is SymbolSelection.Neighbor) {
                    if ((selection.space() != space &&
                        selection.space() != AddressSpace.TEXT_RELATIVE) ||
                        entry.address == 0L ||
                        !SymbolSelectionRules.filter(entry, selection.filter()))
                        return
                    val coordinate =
                        if (selection.space() == AddressSpace.TEXT_RELATIVE) {
                            val anchor = textAnchor ?: return
                            if (java.lang.Long.compareUnsigned(entry.address, anchor) < 0) return
                            entry.address.toULong().minus(anchor.toULong()).toLong()
                        } else entry.address
                    val comparison =
                        java.lang.Long.compareUnsigned(coordinate, selection.target().toBits())
                    if (selection.direction() == SymbolNeighborDirection.BEFORE &&
                        comparison >= 0 ||
                        selection.direction() == SymbolNeighborDirection.AFTER && comparison <= 0)
                        return
                    val best = nearest
                    val improvement =
                        best == null ||
                            (selection.direction() == SymbolNeighborDirection.BEFORE &&
                                java.lang.Long.compareUnsigned(coordinate, best) > 0) ||
                            (selection.direction() == SymbolNeighborDirection.AFTER &&
                                java.lang.Long.compareUnsigned(coordinate, best) < 0)
                    if (improvement) {
                        nearest = coordinate
                        chosen.clear()
                    }
                    if (nearest == coordinate)
                        try {
                            allocationFault?.invoke(AllocationPoint.NEIGHBOR_TIE_APPEND)
                            chosen.add(entry)
                        } catch (_: OutOfMemoryError) {
                            throw SymbolAllocationFailure()
                        }
                } else if (SymbolSelectionRules.matches(entry, selection)) {
                    emit(symbolMatch(entry))
                }
            }

            val data =
                try {
                    /**
                     * Parses a direct resource with the matching text, ELF, or embedded kallsyms
                     * reader.
                     */
                    fun parse(source: SourceReader, direct: KernelResource?): SymbolSourceData {
                        knownSize =
                            if (direct == null) source.size
                            else preparedBorrow!!.rootSourceSize(direct)
                        if (source.size == 0L)
                            return SymbolSourceData(
                                SourceState.EMPTY,
                                "input.empty",
                                DetectedFormat.UNKNOWN,
                                knownSize,
                                kind,
                                space)
                        /**
                         * Discovers the `_text` anchor before running a text-relative neighbor
                         * scan.
                         */
                        fun walkWithAnchor(
                            walk: ((SymbolEntry) -> Unit) -> SymbolSourceData
                        ): SymbolSourceData {
                            if (selection is SymbolSelection.Neighbor &&
                                selection.space() == AddressSpace.TEXT_RELATIVE) {
                                var anchor: Long? = null
                                var conflicting = false
                                val first = walk { entry ->
                                    if (entry.name == "_text" &&
                                        !entry.absolute &&
                                        entry.address != 0L) {
                                        if (anchor == null) anchor = entry.address
                                        else if (anchor != entry.address) conflicting = true
                                    }
                                }
                                if (first.state != SourceState.READY) return first
                                if (anchor == null || conflicting)
                                    return first.copy(
                                        state = SourceState.SYMBOL_ABSENT,
                                        reason = "symbol.text_anchor_unavailable")
                                textAnchor = anchor
                            }
                            return walk(::accept)
                        }
                        if (direct != null) {
                            val origin = direct.origin()
                            val parsed =
                                when (direct) {
                                    is SymbolText ->
                                        walkWithAnchor { visitor ->
                                            TextSymbolParser.walkStreaming(
                                                source,
                                                kind,
                                                direct.addressSpace(),
                                                checkpoint,
                                                visitor)
                                        }

                                    is ElfSymbolTable ->
                                        walkWithAnchor { visitor ->
                                            ElfSymbolParser.walkPrepared(
                                                source,
                                                direct,
                                                preparedBorrow!!.elfSymbolTableSupport(direct)
                                                    as ElfSymbolCompanion,
                                                preparedBorrow,
                                                checkpoint) { entry ->
                                                    visitor(rootElfEntry(entry, direct))
                                                }
                                        }

                                    is Arm64Image,
                                    is EmbeddedKallsymsTable -> {
                                        val parent =
                                            direct as? Arm64Image
                                                ?: (direct as EmbeddedKallsymsTable).image()
                                        if (parent.declaredImageSize()?.toBits() == 0L) {
                                            SymbolSourceData(
                                                SourceState.FORMAT_UNSUPPORTED,
                                                "symbol.image_size_unavailable",
                                                origin.format(),
                                                knownSize,
                                                kind,
                                                space,
                                                steps = origin.steps())
                                        } else {
                                            val image =
                                                EmbeddedImage(
                                                    source,
                                                    parent.size(),
                                                    parent.declaredImageSize()?.toBits()
                                                        ?: parent.size(),
                                                    parent.endianness(),
                                                    origin.format(),
                                                    origin.steps())

                                            /**
                                             * Scans a prepared ELF or kallsyms table and reports a
                                             * validated text anchor when available.
                                             */
                                            fun walkLocated(
                                                visitor: (SymbolEntry) -> Unit,
                                                anchor: ((Long) -> Unit)? = null
                                            ): SymbolSourceData =
                                                if (direct is EmbeddedKallsymsTable)
                                                    EmbeddedKallsymsParser.walkTable(
                                                        direct,
                                                        image,
                                                        kind,
                                                        checkpoint,
                                                        visitor,
                                                        selection,
                                                        anchor)
                                                else
                                                    EmbeddedKallsymsParser.walkPrepared(
                                                        parent,
                                                        image,
                                                        kind,
                                                        checkpoint,
                                                        visitor,
                                                        selection,
                                                        anchor)
                                            if (selection is SymbolSelection.Neighbor &&
                                                selection.space() == AddressSpace.TEXT_RELATIVE)
                                                walkLocated(::accept) { anchor ->
                                                    textAnchor = anchor
                                                }
                                            else walkWithAnchor { visitor -> walkLocated(visitor) }
                                        }
                                    }

                                    else ->
                                        return SymbolSourceData(
                                            SourceState.FORMAT_UNSUPPORTED,
                                            "symbol.input_invalid",
                                            origin.format(),
                                            knownSize,
                                            kind,
                                            space)
                                }
                            return parsed.copy(
                                sourceSize = knownSize,
                                format = origin.format(),
                                steps = origin.steps())
                        }
                        return when (input) {
                            is SymbolInput.SystemMap,
                            is SymbolInput.KallsymsText,
                            is SymbolInput.ProcKallsyms ->
                                walkWithAnchor { visitor ->
                                    TextSymbolParser.walkStreaming(
                                        source, kind, space, checkpoint, visitor)
                                }

                            is SymbolInput.Vmlinux ->
                                walkWithAnchor { visitor ->
                                    ElfSymbolParser.walkStreaming(source, checkpoint, visitor)
                                }

                            is SymbolInput.AndroidBoot,
                            is SymbolInput.Arm64Image ->
                                KernelImageAccess.useStreaming(
                                    source, kind, checkpoint, scratchFaults) { prepared ->
                                        when (prepared) {
                                            is PreparedImageAccess.Invalid ->
                                                SymbolSourceData(
                                                    prepared.state,
                                                    prepared.reason,
                                                    prepared.format,
                                                    source.size,
                                                    kind,
                                                    space,
                                                    steps = prepared.steps)

                                            is PreparedImageAccess.Ready -> {
                                                val image =
                                                    EmbeddedImage(
                                                        prepared.reader,
                                                        prepared.size,
                                                        prepared.declaredSize,
                                                        prepared.endianness,
                                                        prepared.format,
                                                        prepared.steps)
                                                if (selection is SymbolSelection.Neighbor &&
                                                    selection.space() ==
                                                        AddressSpace.TEXT_RELATIVE) {
                                                    EmbeddedKallsymsParser.walkTokenStreaming(
                                                            image,
                                                            kind,
                                                            checkpoint,
                                                            ::accept,
                                                            selection,
                                                            onValidatedTextAnchor = { anchor ->
                                                                textAnchor = anchor
                                                            })
                                                        .copy(sourceSize = source.size)
                                                } else
                                                    walkWithAnchor { visitor ->
                                                        EmbeddedKallsymsParser.walkTokenStreaming(
                                                                image,
                                                                kind,
                                                                checkpoint,
                                                                visitor,
                                                                selection)
                                                            .copy(sourceSize = source.size)
                                                    }
                                            }
                                        }
                                    }
                        }
                    }
                    if (preparedResource == null)
                        SourceReader.use(input.source(), checkpoint, classifyAccessDenial = true) {
                            source ->
                            parse(source, null)
                        }
                    else
                        parse(
                            SourceReader.fromPrepared(
                                preparedBorrow!!, preparedResource, checkpoint),
                            preparedResource)
                } catch (_: OptionalOpenFailed) {
                    SymbolSourceData(
                        SourceState.READ_FAILED,
                        "input.open_failed",
                        DetectedFormat.UNKNOWN,
                        null,
                        kind,
                        space)
                } catch (_: OptionalReadFailed) {
                    SymbolSourceData(
                        SourceState.READ_FAILED,
                        "input.read_failed",
                        DetectedFormat.UNKNOWN,
                        null,
                        kind,
                        space)
                } catch (_: OptionalAccessDenied) {
                    SymbolSourceData(
                        SourceState.DENIED,
                        "input.denied",
                        DetectedFormat.UNKNOWN,
                        null,
                        kind,
                        space)
                } catch (failure: InputFailed) {
                    if (preparedResource == null ||
                        failure.detail.value() == "input.source_contract")
                        throw failure
                    SymbolSourceData(
                        SourceState.SOURCE_CORRUPT,
                        failure.detail.value(),
                        preparedResource.origin().format() ?: DetectedFormat.UNKNOWN,
                        knownSize,
                        kind,
                        space,
                        steps = preparedResource.origin().steps() ?: emptyList())
                } catch (problem: SymbolProblem) {
                    SymbolSourceData(
                        problem.state,
                        problem.reason,
                        preparedResource?.origin()?.format() ?: DetectedFormat.UNKNOWN,
                        knownSize,
                        kind,
                        space,
                        steps = preparedResource?.origin()?.steps() ?: emptyList())
                }
            if (data.state == SourceState.READY && selection is SymbolSelection.Neighbor) {
                try {
                    allocationFault?.invoke(AllocationPoint.NEIGHBOR_TIE_SORT)
                    chosen.sortWith(
                        compareBy<SymbolEntry> { it.name }.thenBy { it.location.toString() })
                } catch (_: OutOfMemoryError) {
                    throw SymbolAllocationFailure()
                }
                for (entry in chosen) emit(symbolMatch(entry))
            }
            emit(
                KernelRecord.SourceEnd(
                    ref,
                    data.format,
                    data.state,
                    data.sourceSize?.let(UInt64::fromBits),
                    data.steps,
                    StableCode(data.reason)))
            val terminal =
                when (data.state) {
                    SourceState.READY -> ProviderTerminalState.COMPLETED
                    SourceState.SOURCE_CORRUPT,
                    SourceState.SYMBOL_AMBIGUOUS,
                    SourceState.LIMIT_EXCEEDED -> ProviderTerminalState.FAILED

                    else -> ProviderTerminalState.NOT_APPLICABLE
                }
            val reason =
                StableCode(
                    if (data.state == SourceState.READY) "provider.completed" else data.reason)
            emit(KernelRecord.ProviderEnd(0, terminal, reason))
            ExtractionOutcome.Completed(
                AnalysisSummary(
                    BuildIdentityProvider.current(),
                    listOf(ProviderSummary(ProviderKind.SYMBOL, terminal, reason)),
                    mapOf(data.state to 1L),
                    count,
                    false))
        } catch (stop: OperationStop) {
            ExtractionOutcome.Cancelled(stop.reason)
        } catch (_: InputCleanupFailed) {
            ExtractionOutcome.Failed(
                FailureStage.CLEANUP,
                ExtractionFailure(StableCode("scan.failed"), StableCode("resource.cleanup_failed")))
        } catch (_: ScratchResourceFailed) {
            ExtractionOutcome.Failed(
                FailureStage.RESOURCE,
                ExtractionFailure(StableCode("scan.failed"), StableCode("resource.scratch_failed")))
        } catch (_: SymbolAllocationFailure) {
            resourceAllocationFailure()
        } catch (allocation: OutOfMemoryError) {
            if (preparedResource == null) throw allocation
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else resourceAllocationFailure()
        } catch (failure: InputFailed) {
            ExtractionOutcome.Failed(
                if (failure.detail.value().startsWith("scratch.")) FailureStage.RESOURCE
                else FailureStage.COORDINATION,
                ExtractionFailure(
                    StableCode("scan.failed"),
                    StableCode(
                        if (failure.detail.value().startsWith("scratch.")) "resource.scratch_failed"
                        else "scan.provider_failed")))
        } catch (_: Exception) {
            ExtractionOutcome.Failed(
                FailureStage.COORDINATION,
                ExtractionFailure(
                    StableCode("scan.failed"),
                    StableCode(if (sinkFailure) "scan.sink_failed" else "scan.provider_failed")))
        }
    }

    /** Returns the standard resource-allocation failure outcome for a streaming symbol scan. */
    internal fun resourceAllocationFailure(): ExtractionOutcome<AnalysisSummary> =
        ExtractionOutcome.Failed(
            FailureStage.RESOURCE,
            ExtractionFailure(StableCode("scan.failed"), StableCode("resource.allocation_failed")))

    /**
     * Rebases an ELF symbol's address and evidence coordinates from its companion table to the root
     * artifact.
     */
    private fun rootElfEntry(entry: SymbolEntry, table: ElfSymbolTable): SymbolEntry {
        val range = entry.location as? EvidenceLocation.ArtifactByteRange ?: return entry
        val rootOffset =
            java.math
                .BigInteger(table.origin().sourceOffset().toUnsignedString())
                .add(java.math.BigInteger(range.offset().toUnsignedString()))
        if (rootOffset.bitLength() > 64) throw InputFailed(StableCode("input.source_contract"))
        return entry.copy(
            location =
                EvidenceLocation.ArtifactByteRange(
                    UInt64.fromBits(rootOffset.toLong()), range.length()))
    }
}
