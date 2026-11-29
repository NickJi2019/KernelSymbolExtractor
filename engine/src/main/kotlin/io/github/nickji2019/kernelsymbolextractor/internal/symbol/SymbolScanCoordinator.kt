package io.github.nickji2019.kernelsymbolextractor.internal.symbol

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.PreparedSymbolAccess
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolImageAccess
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** A single caller-thread scan with no retained symbol table. */
internal object SymbolScanCoordinator {
    fun scan(input: SymbolInput, selection: SymbolSelection,
        sink: KernelRecordSink,
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE): ExtractionOutcome<AnalysisSummary> {
        val checkpoint = OperationCheckpoint()
        var count = 0L
        var sinkFailure = false
        val ref = KernelRecord.SourceRef(0, 0)
        fun emit(record: KernelRecord) {
            checkpoint.check()
            try { sink.accept(record) } catch (error: Exception) {
                sinkFailure = true
                throw error
            }
            count = Math.addExact(count, 1)
        }
        val kind = when (input) {
            is SymbolInput.SystemMap -> SourceKind.SYSTEM_MAP
            is SymbolInput.KallsymsText -> SourceKind.KALLSYMS_TEXT
            is SymbolInput.ProcKallsyms -> SourceKind.PROC_KALLSYMS
            is SymbolInput.AndroidBoot -> SourceKind.ANDROID_BOOT
            is SymbolInput.Arm64Image -> SourceKind.ARM64_IMAGE
            is SymbolInput.Vmlinux -> SourceKind.ELF_VMLINUX
        }
        val space = when (input) {
            is SymbolInput.ProcKallsyms -> AddressSpace.RUNTIME_VIRTUAL
            is SymbolInput.KallsymsText -> input.declaredSpace()
            else -> AddressSpace.STATIC_VIRTUAL
        }
        return try {
            emit(KernelRecord.ProviderBegin(0, ProviderKind.SYMBOL))
            emit(KernelRecord.SourceBegin(ref, kind))
            val chosen = ArrayList<SymbolEntry>()
            var nearest: Long? = null
            var knownSize: Long? = null
            var textAnchor: Long? = null
            fun accept(entry: SymbolEntry) {
                if (selection is SymbolSelection.Neighbor) {
                    if ((selection.space() != space && selection.space() != AddressSpace.TEXT_RELATIVE) ||
                        entry.address == 0L ||
                        !SymbolSelectionRules.filter(entry, selection.filter())) return
                    val coordinate = if (selection.space() == AddressSpace.TEXT_RELATIVE) {
                        val anchor = textAnchor ?: return
                        if (java.lang.Long.compareUnsigned(entry.address, anchor) < 0) return
                        entry.address.toULong().minus(anchor.toULong()).toLong()
                    } else entry.address
                    val comparison = java.lang.Long.compareUnsigned(coordinate,
                        selection.target().toBits())
                    if (selection.direction() == SymbolNeighborDirection.BEFORE && comparison >= 0 ||
                        selection.direction() == SymbolNeighborDirection.AFTER && comparison <= 0) return
                    val best = nearest
                    val improvement = best == null || (selection.direction() == SymbolNeighborDirection.BEFORE &&
                        java.lang.Long.compareUnsigned(coordinate, best) > 0) ||
                        (selection.direction() == SymbolNeighborDirection.AFTER &&
                            java.lang.Long.compareUnsigned(coordinate, best) < 0)
                    if (improvement) { nearest = coordinate; chosen.clear() }
                    if (nearest == coordinate) chosen += entry
                } else if (SymbolSelectionRules.matches(entry, selection)) {
                    emit(KernelRecord.SymbolMatch(ref, entry.record(space)))
                }
            }
            val data = try {
                SourceReader.use(input.source(), checkpoint, classifyAccessDenial = true) { source ->
                    knownSize = source.size
                    if (source.size == 0L) return@use SymbolSourceData(SourceState.EMPTY,
                        "input.empty", DetectedFormat.UNKNOWN, 0, kind, space)
                    fun walkWithAnchor(walk: ((SymbolEntry) -> Unit) -> SymbolSourceData): SymbolSourceData {
                        if (selection is SymbolSelection.Neighbor &&
                            selection.space() == AddressSpace.TEXT_RELATIVE) {
                            var anchor: Long? = null
                            var conflicting = false
                            val first = walk { entry ->
                                if (entry.name == "_text" && !entry.absolute && entry.address != 0L) {
                                    if (anchor == null) anchor = entry.address
                                    else if (anchor != entry.address) conflicting = true
                                }
                            }
                            if (first.state != SourceState.READY) return first
                            if (anchor == null || conflicting) return first.copy(state = SourceState.SYMBOL_ABSENT,
                                reason = "symbol.text_anchor_unavailable")
                            textAnchor = anchor
                        }
                        return walk(::accept)
                    }
                    when (input) {
                        is SymbolInput.SystemMap, is SymbolInput.KallsymsText,
                            is SymbolInput.ProcKallsyms ->
                            walkWithAnchor { visitor ->
                                TextSymbolParser.walkStreaming(source, kind, space, checkpoint, visitor)
                            }
                        is SymbolInput.Vmlinux ->
                            walkWithAnchor { visitor ->
                                ElfSymbolParser.walkStreaming(source, checkpoint, visitor)
                            }
                        is SymbolInput.AndroidBoot, is SymbolInput.Arm64Image ->
                            SymbolImageAccess.useStreaming(source, kind, checkpoint, scratchFaults) { prepared ->
                                when (prepared) {
                                    is PreparedSymbolAccess.Invalid -> SymbolSourceData(
                                        prepared.state, prepared.reason, prepared.format,
                                        source.size, kind, space, steps = prepared.steps)
                                    is PreparedSymbolAccess.Ready -> walkWithAnchor { visitor ->
                                        EmbeddedKallsymsParser.walkTokenStreaming(EmbeddedImage(prepared.reader,
                                            prepared.size, prepared.declaredSize,
                                            prepared.endianness, prepared.format, prepared.steps),
                                            kind, checkpoint, visitor).copy(sourceSize = source.size)
                                    }
                                }
                            }
                    }
                }
            } catch (_: OptionalOpenFailed) {
                SymbolSourceData(SourceState.READ_FAILED, "input.open_failed",
                    DetectedFormat.UNKNOWN, null, kind, space)
            } catch (_: OptionalReadFailed) {
                SymbolSourceData(SourceState.READ_FAILED, "input.read_failed",
                    DetectedFormat.UNKNOWN, null, kind, space)
            } catch (_: OptionalAccessDenied) {
                SymbolSourceData(SourceState.DENIED, "input.denied",
                    DetectedFormat.UNKNOWN, null, kind, space)
            } catch (problem: SymbolProblem) {
                SymbolSourceData(problem.state, problem.reason, DetectedFormat.UNKNOWN,
                    knownSize, kind, space)
            }
            if (data.state == SourceState.READY && selection is SymbolSelection.Neighbor) {
                chosen.sortWith(compareBy<SymbolEntry> { it.name }.thenBy { it.location.toString() })
                for (entry in chosen) emit(KernelRecord.SymbolMatch(ref, entry.record(space)))
            }
            emit(KernelRecord.SourceEnd(ref, data.format, data.state,
                data.sourceSize?.let(UInt64::fromBits), data.steps, StableCode(data.reason)))
            val terminal = when (data.state) {
                SourceState.READY -> ProviderTerminalState.COMPLETED
                SourceState.SOURCE_CORRUPT, SourceState.SYMBOL_AMBIGUOUS,
                    SourceState.LIMIT_EXCEEDED -> ProviderTerminalState.FAILED
                else -> ProviderTerminalState.NOT_APPLICABLE
            }
            val reason = StableCode(if (data.state == SourceState.READY)
                "provider.completed" else data.reason)
            emit(KernelRecord.ProviderEnd(0, terminal, reason))
            ExtractionOutcome.Completed(AnalysisSummary(BuildIdentityProvider.current(),
                listOf(ProviderSummary(ProviderKind.SYMBOL, terminal, reason)),
                mapOf(data.state to 1L), count, false))
        } catch (stop: OperationStop) {
            ExtractionOutcome.Cancelled(stop.reason)
        } catch (_: InputCleanupFailed) {
            ExtractionOutcome.Failed(FailureStage.CLEANUP,
                ExtractionFailure(StableCode("scan.failed"), StableCode("resource.cleanup_failed")))
        } catch (_: SymbolAllocationFailure) {
            ExtractionOutcome.Failed(FailureStage.RESOURCE,
                ExtractionFailure(StableCode("scan.failed"), StableCode("resource.allocation_failed")))
        } catch (failure: InputFailed) {
            ExtractionOutcome.Failed(if (failure.detail.value().startsWith("scratch."))
                FailureStage.RESOURCE else FailureStage.COORDINATION,
                ExtractionFailure(StableCode("scan.failed"), StableCode(
                    if (failure.detail.value().startsWith("scratch."))
                        "resource.scratch_failed" else "scan.provider_failed")))
        } catch (_: Exception) {
            ExtractionOutcome.Failed(FailureStage.COORDINATION,
                ExtractionFailure(StableCode("scan.failed"), StableCode(if (sinkFailure)
                    "scan.sink_failed" else "scan.provider_failed")))
        }
    }
}
