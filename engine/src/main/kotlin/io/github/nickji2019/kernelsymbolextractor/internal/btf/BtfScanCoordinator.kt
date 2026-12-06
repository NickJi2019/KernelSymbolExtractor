package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** Direct scalar BTF records over one owned read lease. */
internal object BtfScanCoordinator {
    private class SinkFailed(cause: Exception) : RuntimeException(cause)
    private class FactState {
        var first: FactValue? = null
        var second: FactValue? = null
        var winner: KernelRecord.CandidateRef? = null
        var nextOrdinal = 0L
        var failed = false
        var missing = false
        var layoutCandidates = 0L
        var layoutConflict = false

        fun accept(value: FactValue, ref: KernelRecord.CandidateRef) {
            if (first == null) { first = value; winner = ref }
            else if (first != value && second == null) second = value
            if (winner == null || compare(ref, winner!!) < 0) winner = ref
            nextOrdinal = Math.addExact(nextOrdinal, 1)
        }

        fun acceptLayout(ref: KernelRecord.CandidateRef, same: Boolean) {
            if (winner == null) winner = ref
            if (!same) layoutConflict = true
            layoutCandidates = Math.addExact(layoutCandidates, 1)
            nextOrdinal = Math.addExact(nextOrdinal, 1)
        }

        private fun compare(a: KernelRecord.CandidateRef, b: KernelRecord.CandidateRef): Int {
            val source = a.source().sourceOrdinal().compareTo(b.source().sourceOrdinal())
            if (source != 0) return source
            val probe = a.probeOrdinal().compareTo(b.probeOrdinal())
            return if (probe != 0) probe else a.candidateOrdinal().compareTo(b.candidateOrdinal())
        }
    }

    fun scan(request: AnalysisRequest?, input: BtfInput.Raw,
        sink: KernelRecordSink, metrics: BtfScanMetrics? = null): ExtractionOutcome<AnalysisSummary> =
        scanSource(request, input.source(), SourceKind.RAW_BTF, input.target(), sink, metrics)

    fun scanSource(request: AnalysisRequest?, sourceInput: ArtifactSource, kind: SourceKind,
        target: BtfTarget, sink: KernelRecordSink,
        metrics: BtfScanMetrics? = null,
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
        layoutFaults: LayoutTokenStore.Faults = LayoutTokenStore.Faults.NONE): ExtractionOutcome<AnalysisSummary> {
        if (request == null || request.queries().any { it !is FactQuery.MemberOffset &&
                it !is FactQuery.TypeSize && it !is FactQuery.EnumValue &&
                it !is FactQuery.StructLayout }) return rejected("btf.stream_scalar_only")
        val checkpoint = OperationCheckpoint()
        try { checkpoint.check() } catch (stop: OperationStop) {
            return ExtractionOutcome.Cancelled(stop.reason)
        }
        val ref = KernelRecord.SourceRef(0, 0)
        val states = Array(request.queries().size) { FactState() }
        val layouts = LayoutTokenStore(request.queries().size, layoutFaults)
        var count = 0L
        var knownSize: Long? = null
        var detectedFormat = DetectedFormat.UNKNOWN
        var steps: List<ArtifactConversionStep> = emptyList()
        var sourceReason = "btf.malformed"
        var sinkFailure = false
        fun emit(record: KernelRecord) {
            checkpoint.check()
            try { sink.accept(record) } catch (error: Exception) {
                sinkFailure = true
                throw SinkFailed(error)
            }
            count = Math.addExact(count, 1)
        }
        fun method(ordinal: Int): EvidenceMethod {
            val query = request.queries()[ordinal]
            val recipe = when (query) {
                is FactQuery.MemberOffset -> "btf.member_offset"
                is FactQuery.TypeSize -> "btf.type_size"
                is FactQuery.EnumValue -> "btf.enum_value"
                is FactQuery.StructLayout -> "btf.struct_layout"
                else -> throw IllegalStateException("Validated query changed")
            }
            return EvidenceMethod(ProviderKind.BTF, EvidenceFamily.TYPE_INFO, StableCode(recipe),
                setOf(query.factKind()))
        }
        fun probeState(ordinal: Int, state: KernelRecord.SourceProbeState.State, reason: String) {
            val query = request.queries()[ordinal]
            emit(KernelRecord.SourceProbeState(query, method(ordinal), ref,
                ordinal, 0, state, StableCode(reason)))
        }
        val outcome = try {
            emit(KernelRecord.ProviderBegin(0, ProviderKind.BTF))
            emit(KernelRecord.SourceBegin(ref, kind))
            val sourceState: SourceState = try {
                SourceReader.use(sourceInput, checkpoint, classifyAccessDenial = true) { source ->
                    knownSize = source.size
                    if (source.size == 0L) return@use SourceState.EMPTY
                    fun scanTable(table: BoundedReader, endianness: Endianness): Pair<SourceState, String> {
                        val reader = BtfByteReader.Source(table, endianness, metrics)
                        val index = try {
                            BtfIndex.parse(reader, endianness, StandardLimits.btf, checkpoint, true, metrics)
                        } catch (problem: BtfProblem) {
                            return Pair(if (problem.code == "btf.limit_exceeded") SourceState.LIMIT_EXCEEDED
                                else SourceState.BTF_CORRUPT, problem.code)
                        }
                        index.scanQueries(request.queries(), checkpoint,
                        { ordinal, found ->
                            val query = request.queries()[ordinal]
                            val value: FactValue = when (query) {
                                is FactQuery.MemberOffset -> FactValue.OffsetValue(
                                    UInt64.fromBits(found.value), OffsetBase.STRUCT_MEMBER)
                                is FactQuery.TypeSize -> FactValue.OffsetValue(
                                    UInt64.fromBits(found.value), OffsetBase.TYPE_SIZE)
                                is FactQuery.EnumValue -> FactValue.SignedValue(found.value)
                                else -> throw IllegalStateException("Validated query changed")
                            }
                            val state = states[ordinal]
                            val candidate = KernelRecord.CandidateRef(ref, ordinal, 0, state.nextOrdinal)
                            emit(KernelRecord.ScalarCandidate(query, method(ordinal), candidate,
                                value, EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(found.recordOffset),
                                    UInt64.fromBits(found.recordLength.toLong()))))
                            state.accept(value, candidate)
                        }, { ordinal, found, traverse ->
                            val query = request.queries()[ordinal] as FactQuery.StructLayout
                            val state = states[ordinal]
                            val candidate = KernelRecord.CandidateRef(ref, ordinal, 0, state.nextOrdinal)
                            emit(KernelRecord.LayoutCandidateBegin(query,
                                method(ordinal), candidate,
                                EvidenceLocation.ArtifactByteRange(UInt64.fromBits(found.recordOffset),
                                    UInt64.fromBits(found.recordLength.toLong()))))
                            layouts.begin(ordinal)
                            try {
                                traverse { step ->
                                    val record: KernelRecord = when (step) {
                                        is BtfIndex.LayoutStep.Begin ->
                                            KernelRecord.LayoutTypeBegin(candidate, step.shape)
                                        is BtfIndex.LayoutStep.Member ->
                                            KernelRecord.LayoutMember(candidate, step.name,
                                                UInt64.fromBits(step.bitOffset), step.bitWidth)
                                        BtfIndex.LayoutStep.End -> KernelRecord.LayoutTypeEnd(candidate)
                                    }
                                    layouts.token(record)
                                    emit(record)
                                }
                                emit(KernelRecord.LayoutCandidateEnd(candidate))
                                state.acceptLayout(candidate, layouts.end())
                            } catch (problem: BtfProblem) {
                                layouts.abort()
                                emit(KernelRecord.LayoutCandidateAbort(candidate, StableCode(problem.code)))
                                throw problem
                            } catch (problem: OptionalReadFailed) {
                                layouts.abort()
                                emit(KernelRecord.LayoutCandidateAbort(candidate,
                                    StableCode("input.read_failed")))
                                throw problem
                            }
                        }, { ordinal, found, problem ->
                            val state = states[ordinal]
                            if (problem != null) {
                                state.failed = true
                                probeState(ordinal, KernelRecord.SourceProbeState.State.FAILED, problem.code)
                            } else if (!found) {
                                state.missing = true
                                probeState(ordinal, KernelRecord.SourceProbeState.State.MISS, "btf.not_found")
                            }
                        })
                        return Pair(SourceState.READY, "provider.completed")
                    }
                    if (kind == SourceKind.RAW_BTF) {
                        val endianness = if (target == BtfTarget.AARCH64_LE)
                            Endianness.LITTLE else Endianness.BIG
                        val (state, reason) = scanTable(source, endianness)
                        sourceReason = reason
                        detectedFormat = if (state == SourceState.READY)
                            DetectedFormat.RAW_BTF else DetectedFormat.UNKNOWN
                        state
                    } else {
                        val located = ArtifactResolver.streamBtf(source, kind, target, checkpoint,
                            scratchFaults,
                            ::scanTable)
                        detectedFormat = located.format
                        steps = located.steps
                        sourceReason = located.reason
                        located.state
                    }
                }
            } catch (_: OptionalOpenFailed) { SourceState.READ_FAILED
            } catch (_: OptionalReadFailed) { SourceState.READ_FAILED
            } catch (_: OptionalAccessDenied) { SourceState.DENIED }
            val hard = sourceState in setOf(SourceState.BTF_CORRUPT, SourceState.BTF_AMBIGUOUS,
                SourceState.SOURCE_CORRUPT, SourceState.TARGET_MISMATCH, SourceState.LIMIT_EXCEEDED)
            val terminal = when {
                hard || (sourceState == SourceState.READY && states.any { it.failed }) ->
                    ProviderTerminalState.FAILED
                sourceState == SourceState.READY -> ProviderTerminalState.COMPLETED
                else -> ProviderTerminalState.NOT_APPLICABLE
            }
            val reason = StableCode(if (sourceState == SourceState.READY)
                if (terminal == ProviderTerminalState.FAILED) "btf.probe_failed"
                else "provider.completed" else if (kind != SourceKind.RAW_BTF &&
                sourceState !in setOf(SourceState.READ_FAILED, SourceState.DENIED, SourceState.EMPTY))
                sourceReason else when (sourceState) {
                SourceState.READY -> "provider.completed"
                SourceState.EMPTY -> "input.empty"
                SourceState.DENIED -> "input.denied"
                SourceState.READ_FAILED -> "input.read_failed"
                SourceState.LIMIT_EXCEEDED -> "btf.limit_exceeded"
                else -> "btf.malformed"
            })
            emit(KernelRecord.SourceEnd(ref, detectedFormat, sourceState,
                knownSize?.let(UInt64::fromBits), steps, reason))
            emit(KernelRecord.ProviderEnd(0, terminal, reason))
            for ((ordinal, query) in request.queries().withIndex()) {
                val state = states[ordinal]
                val end: KernelRecord.FactEnd = when {
                    hard -> KernelRecord.FactEnd.Failed(ordinal, query)
                    sourceState != SourceState.READY -> KernelRecord.FactEnd.Unavailable(ordinal, query)
                    state.failed -> KernelRecord.FactEnd.Failed(ordinal, query)
                    state.second != null || state.layoutConflict ->
                        KernelRecord.FactEnd.Conflict(ordinal, query)
                    state.first != null || state.layoutCandidates > 0 -> {
                        val policy = when (val verification = when (query) {
                            is FactQuery.MemberOffset -> query.verification()
                            is FactQuery.TypeSize -> query.verification()
                            is FactQuery.EnumValue -> query.verification()
                            is FactQuery.StructLayout -> query.verification()
                            else -> throw IllegalStateException("Validated query changed")
                        }) {
                            is VerificationPolicy.RequireIndependentFamilies -> verification.minimum() <= 1
                            is VerificationPolicy.AllowIndependentRecipes -> false
                        }
                        KernelRecord.FactEnd.Value(ordinal, query, state.winner!!,
                            VerificationLevel.SINGLE_SOURCE, policy)
                    }
                    else -> KernelRecord.FactEnd.Missing(ordinal, query)
                }
                emit(end)
            }
            ExtractionOutcome.Completed(AnalysisSummary(BuildIdentityProvider.current(),
                listOf(ProviderSummary(ProviderKind.BTF, terminal, reason)),
                mapOf(sourceState to 1L), count, false))
        } catch (stop: OperationStop) {
            ExtractionOutcome.Cancelled(stop.reason)
        } catch (_: InputCleanupFailed) {
            failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (_: ScratchResourceFailed) {
            failed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (problem: LayoutTokenStore.Problem) {
            failed(if (problem.cleanup()) FailureStage.CLEANUP else FailureStage.RESOURCE,
                if (problem.cleanup()) "resource.cleanup_failed" else "resource.scratch_failed")
        } catch (_: OutOfMemoryError) {
            failed(FailureStage.RESOURCE, "resource.allocation_failed")
        } catch (failure: InputFailed) {
            failed(FailureStage.COORDINATION, failure.detail.value())
        } catch (_: Exception) {
            val stopped = try { checkpoint.check(); null } catch (stop: OperationStop) { stop }
            if (stopped != null) ExtractionOutcome.Cancelled(stopped.reason)
            else failed(FailureStage.COORDINATION, if (sinkFailure) "scan.sink_failed"
                else "scan.provider_failed")
        }
        return try { layouts.close(); outcome }
        catch (_: LayoutTokenStore.Problem) { failed(FailureStage.CLEANUP, "resource.cleanup_failed") }
    }

    private fun rejected(detail: String): ExtractionOutcome.Rejected<AnalysisSummary> =
        ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    private fun failed(stage: FailureStage, detail: String): ExtractionOutcome.Failed<AnalysisSummary> =
        ExtractionOutcome.Failed(stage,
            ExtractionFailure(StableCode("scan.failed"), StableCode(detail)))
}
