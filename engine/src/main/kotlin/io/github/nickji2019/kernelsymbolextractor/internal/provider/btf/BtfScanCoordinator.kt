/*
 * Scans requested BTF scalar and structure-layout facts and emits their candidate records.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource

import java.nio.ByteBuffer
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfEnvelope
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.session.*

/** Direct scalar BTF records over one owned read lease. */
internal object BtfScanCoordinator {
    /** Wraps a sink exception so it can be distinguished from parser and resource failures. */
    private class SinkFailed(cause: Exception) : RuntimeException(cause)

    /** Accumulates candidate and terminal-state information for one requested fact. */
    private class FactState {
        var first: FactValue? = null
        var second: FactValue? = null
        var winner: KernelRecord.CandidateRef? = null
        var nextOrdinal = 0L
        var failed = false
        var missing = false
        var partial = false
        var authoritative = false
        val unresolvedRecovery = ArrayList<KernelRecord.CandidateRef>()
        var layoutCandidates = 0L
        var layoutConflict = false

        /**
         * Tracks a candidate value and retains the earliest source, probe, and candidate ordinal as
         * winner.
         */
        fun accept(value: FactValue, ref: KernelRecord.CandidateRef) {
            if (first == null) {
                first = value
                winner = ref
            } else if (first != value && second == null) second = value
            if (winner == null || compare(ref, winner!!) < 0) winner = ref
            nextOrdinal = Math.addExact(nextOrdinal, 1)
        }

        /** A complete occurrence takes precedence over tentative recovery values in either order. */
        fun beginAuthoritative() {
            if (authoritative) return
            first = null
            second = null
            winner = null
            authoritative = true
        }

        /** Tracks structure-layout candidates and whether distinct layouts conflict. */
        fun acceptLayout(ref: KernelRecord.CandidateRef, same: Boolean) {
            if (winner == null) winner = ref
            if (!same) layoutConflict = true
            layoutCandidates = Math.addExact(layoutCandidates, 1)
            nextOrdinal = Math.addExact(nextOrdinal, 1)
        }

        /** Orders candidates by source ordinal, then probe ordinal, then candidate ordinal. */
        private fun compare(a: KernelRecord.CandidateRef, b: KernelRecord.CandidateRef): Int {
            val source = a.source().sourceOrdinal().compareTo(b.source().sourceOrdinal())
            if (source != 0) return source
            val probe = a.probeOrdinal().compareTo(b.probeOrdinal())
            return if (probe != 0) probe else a.candidateOrdinal().compareTo(b.candidateOrdinal())
        }
    }

    /** Scans raw BTF input and reports typed fact records to the sink. */
    fun scan(
        request: AnalysisRequest?,
        input: BtfInput.Raw,
        sink: KernelRecordSink,
        metrics: BtfScanMetrics? = null
    ): ExtractionOutcome<AnalysisSummary> =
        scanSource(request, input.source(), SourceKind.RAW_BTF, input.target(), sink, metrics)

    /**
     * Scans one prepared BTF table or Image view while the caller holds its admitted owner token.
     */
    fun scanPrepared(
        request: AnalysisRequest?,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow,
        sink: KernelRecordSink
    ): ExtractionOutcome<AnalysisSummary> {
        return scanPrepared(request, resource, borrow, sink, LayoutTokenStore.Faults.NONE)
    }

    /** Scans a prepared BTF table or image through the caller's existing resource borrow. */
    internal fun scanPrepared(
        request: AnalysisRequest?,
        resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow,
        sink: KernelRecordSink,
        layoutFaults: LayoutTokenStore.Faults
    ): ExtractionOutcome<AnalysisSummary> {
        val origin = resource.origin()
        val target =
            when (resource) {
                is BtfTable -> resource.target()
                is Arm64Image ->
                    if (resource.endianness() == Endianness.LITTLE) BtfTarget.AARCH64_LE
                    else BtfTarget.AARCH64_BE

                else -> return rejected("btf.input_invalid")
            }
        val routeKind = if (resource is Arm64Image) SourceKind.ARM64_IMAGE else SourceKind.RAW_BTF
        val rootBytes = borrow.rootSourceSize(resource)
        val source = KernelSourceAccess.create(routeKind, ArtifactSource {
            object : ArtifactSource.ReadLease {
                /** Returns the prepared resource's bounded byte size. */
                override fun size(): Long = resource.size()

                /** Reads a bounded byte chunk through the admitted resource borrow. */
                override fun readFully(offset: Long, length: Int): ByteBuffer =
                    borrow.readFully(resource, offset, length)

                override fun readInto(offset: Long, destination: ByteBuffer) = borrow.readInto(resource, offset, destination)

                /** Closes the local borrowed reader without closing the caller-owned resource. */
                override fun close() {}
            }
        }, target, null)
        val projectedSink =
            object : KernelRecordSink {
                /**
                 * Converts prepared resource records into the coordinator's internal sink stream.
                 */
                override fun accept(record: KernelRecord) {
                    when (record) {
                        is KernelRecord.SourceBegin ->
                            sink.accept(
                                KernelRecord.SourceBegin(record.source(), origin.sourceKind()))

                        is KernelRecord.SourceEnd ->
                            sink.accept(
                                KernelRecord.SourceEnd(
                                    record.source(),
                                    origin.format(),
                                    record.state(),
                                    UInt64.fromBits(rootBytes),
                                    origin.steps() + record.conversionSteps(),
                                    record.reason(),
                                    record.damageObservations()))

                        else -> sink.accept(record)
                    }
                }
            }
        return scanSource(
            request, source, routeKind, target, projectedSink, layoutFaults = layoutFaults)
    }

    /**
     * Runs one BTF scan over an artifact source and emits provider, source, probe, and candidate
     * records.
     */
    fun scanSource(
        request: AnalysisRequest?,
        sourceInput: KernelSource,
        kind: SourceKind,
        target: BtfTarget,
        sink: KernelRecordSink,
        metrics: BtfScanMetrics? = null,
        scratchFaults: ScratchImageFaults = ScratchImageFaults.NONE,
        layoutFaults: LayoutTokenStore.Faults = LayoutTokenStore.Faults.NONE
    ): ExtractionOutcome<AnalysisSummary> {
        if (request == null ||
            request.queries().any {
                it !is FactQuery.MemberOffset &&
                    it !is FactQuery.TypeSize &&
                    it !is FactQuery.EnumValue &&
                    it !is FactQuery.StructLayout
            })
            return rejected("btf.stream_scalar_only")
        val checkpoint = OperationCheckpoint()
        try {
            checkpoint.check()
        } catch (stop: OperationStop) {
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
        var nextSourceOrdinal = 0
        val sourceStateCounts = mutableMapOf<SourceState, Long>()

        /** Stores the detected format and conversion steps for a source that has begun scanning. */
        data class BegunSource(val format: DetectedFormat, val steps: List<ArtifactConversionStep>)

        val begunSources = linkedMapOf<KernelRecord.SourceRef, BegunSource>()

        /**
         * Stores a source-end record until all earlier source records can be published in order.
         */
        data class PendingSourceEnd(
            val source: KernelRecord.SourceRef,
            val format: DetectedFormat,
            val state: SourceState,
            val steps: List<ArtifactConversionStep>,
            val reason: String,
            val damage: List<DamageObservation> = emptyList()
        )

        val pendingSourceEnds = ArrayList<PendingSourceEnd>()
        /** Checks cancellation, forwards a record to the sink, and increments the emitted count. */
        fun emit(record: KernelRecord) {
            checkpoint.check()
            try {
                sink.accept(record)
            } catch (error: Exception) {
                sinkFailure = true
                throw SinkFailed(error)
            }
            count = Math.addExact(count, 1)
        }

        /** Builds the evidence method for the query at the given request ordinal. */
        fun method(ordinal: Int): EvidenceMethod {
            val query = request.queries()[ordinal]
            val recipe =
                when (query) {
                    is FactQuery.MemberOffset -> "btf.member_offset"
                    is FactQuery.TypeSize -> "btf.type_size"
                    is FactQuery.EnumValue -> "btf.enum_value"
                    is FactQuery.StructLayout -> "btf.struct_layout"
                    else -> throw IllegalStateException("Validated query changed")
                }
            return EvidenceMethod(
                ProviderKind.BTF,
                EvidenceFamily.TYPE_INFO,
                StableCode(recipe),
                setOf(query.factKind()))
        }

        /** Emits an unavailable or failed state for one query against a particular source. */
        fun probeState(
            sourceRef: KernelRecord.SourceRef,
            ordinal: Int,
            state: KernelRecord.SourceProbeState.State,
            reason: String
        ) {
            val query = request.queries()[ordinal]
            emit(
                KernelRecord.SourceProbeState(
                    query, method(ordinal), sourceRef, ordinal, 0, state, StableCode(reason)))
        }

        /** Emits the start marker for a source and remembers its initial metadata. */
        fun sourceBegin(sourceRef: KernelRecord.SourceRef) {
            emit(KernelRecord.SourceBegin(sourceRef, kind))
            begunSources[sourceRef] = BegunSource(DetectedFormat.UNKNOWN, emptyList())
        }

        /** Queues one terminal source record with its conversion and damage information. */
        fun sourceEnd(
            sourceRef: KernelRecord.SourceRef,
            format: DetectedFormat,
            sourceState: SourceState,
            sourceSteps: List<ArtifactConversionStep>,
            reason: String,
            damage: List<DamageObservation> = emptyList()
        ) {
            if (pendingSourceEnds.none { it.source == sourceRef })
                pendingSourceEnds +=
                    PendingSourceEnd(
                        sourceRef,
                        format,
                        sourceState,
                        sourceSteps.toList(),
                        reason,
                        damage.toList())
        }

        /** Publishes a queued source-end record and updates terminal-state counts. */
        fun publishSourceEnd(end: PendingSourceEnd) {
            emit(
                KernelRecord.SourceEnd(
                    end.source,
                    end.format,
                    end.state,
                    knownSize?.let(UInt64::fromBits),
                    end.steps,
                    StableCode(end.reason),
                    end.damage))
            sourceStateCounts[end.state] =
                Math.addExact(sourceStateCounts.getOrDefault(end.state, 0L), 1L)
        }

        var layoutCleanup: LayoutTokenStore.Problem? = null
        var layoutsClosed = false
        val outcome =
            try {
                emit(KernelRecord.ProviderBegin(0, ProviderKind.BTF))
                sourceBegin(ref)
                val sourceState: SourceState =
                    try {
                        SourceReader.use(sourceInput, checkpoint, classifyAccessDenial = true) {
                            source ->
                            knownSize = source.size
                            if (source.size == 0L) return@use SourceState.EMPTY
                            /**
                             * Parses a BTF table, emits matching probe results, and returns its
                             * terminal source state.
                             */
                            fun scanTable(
                                table: BoundedReader,
                                endianness: Endianness,
                                sourceRef: KernelRecord.SourceRef,
                                sourceSteps: List<ArtifactConversionStep>,
                                sourceFormat: DetectedFormat,
                                endSource: Boolean
                            ): Pair<SourceState, String> {
                                val localStates = Array(request.queries().size) { FactState() }
                                val reader = BtfByteReader.Source(table, endianness, metrics)
                                val index =
                                    try {
                                        BtfIndex.parse(
                                            reader,
                                            endianness,
                                            StandardLimits.btf,
                                            checkpoint,
                                            true,
                                            metrics,
                                            allowPartialPrefix = endSource)
                                    } catch (problem: BtfProblem) {
                                        val state =
                                            if (problem.code == "btf.limit_exceeded")
                                                SourceState.LIMIT_EXCEEDED
                                            else SourceState.BTF_CORRUPT
                                        if (state == SourceState.BTF_CORRUPT) {
                                            /**
                                             * Converts checked BTF byte spans into damage ranges
                                             * with artifact-byte locations.
                                             */
                                            fun ranges(spans: List<BtfByteSpan>) =
                                                spans.map { span ->
                                                    val end =
                                                        Math.addExact(span.offset, span.length)
                                                    DamageRange(
                                                        CheckedInterval(
                                                            UInt64.fromBits(span.offset),
                                                            UInt64.fromBits(end)),
                                                        EvidenceLocation.ArtifactByteRange(
                                                            UInt64.fromBits(span.offset),
                                                            UInt64.fromBits(span.length)))
                                                }

                                            val unknown =
                                                if (problem.checkedRanges.isEmpty() &&
                                                    problem.unknownRanges.isEmpty() &&
                                                    table.size > 0L)
                                                    listOf(BtfByteSpan(0, table.size))
                                                else problem.unknownRanges
                                            val damage =
                                                DamageObservation(
                                                    StableCode(problem.code),
                                                    ranges(problem.checkedRanges),
                                                    ranges(unknown))
                                            for (ordinal in request.queries().indices) {
                                                states[ordinal].partial = true
                                                probeState(
                                                    sourceRef,
                                                    ordinal,
                                                    KernelRecord.SourceProbeState.State.UNAVAILABLE,
                                                    problem.code)
                                            }
                                            sourceEnd(
                                                sourceRef,
                                                sourceFormat,
                                                state,
                                                sourceSteps,
                                                problem.code,
                                                listOf(damage))
                                        } else if (endSource) {
                                            sourceEnd(
                                                sourceRef,
                                                sourceFormat,
                                                state,
                                                sourceSteps,
                                                problem.code)
                                        }
                                        return Pair(state, problem.code)
                                    }
                                if (endSource && index.hasDamage) {
                                    index.prepareRepeatedNames(sequence {
                                        for (query in request.queries()) {
                                            val name = when (query) {
                                                is FactQuery.MemberOffset -> query.typeName()
                                                is FactQuery.TypeSize -> query.typeName()
                                                is FactQuery.EnumValue -> query.typeName()
                                                is FactQuery.StructLayout -> query.typeName()
                                                else -> throw IllegalStateException("Validated BTF query changed")
                                            }
                                            yield(name)
                                            if (query is FactQuery.StructLayout) yield(name)
                                        }
                                    }, checkpoint)
                                    val damage = index.damageObservation()
                                    for ((ordinal, query) in request.queries().withIndex()) {
                                        checkpoint.check()
                                        val probe =
                                            when (query) {
                                                is FactQuery.MemberOffset ->
                                                    ProbeSpec.BtfMemberOffset(
                                                        query.typeName(), query.memberPath())

                                                is FactQuery.TypeSize ->
                                                    ProbeSpec.BtfTypeSize(query.typeName())
                                                is FactQuery.EnumValue ->
                                                    ProbeSpec.BtfEnumValue(
                                                        query.typeName(), query.memberName())

                                                is FactQuery.StructLayout ->
                                                    ProbeSpec.BtfStructLayout(query.typeName())
                                                else ->
                                                    throw IllegalStateException(
                                                        "Validated BTF query changed")
                                            }
                                        var found = emptyList<BtfIndex.Found>()
                                        var layoutValue: FactValue? = null
                                        var layoutLocation: EvidenceLocation? = null
                                        var uncertain = index.hasRelevantFault(probe)
                                        try {
                                            when (query) {
                                                is FactQuery.MemberOffset ->
                                                    found =
                                                        index.memberOffsets(
                                                            query.typeName(),
                                                            query.memberPath(),
                                                            StandardLimits.btf
                                                                .maxCandidatesPerFact(),
                                                            checkpoint,
                                                            true)

                                                is FactQuery.TypeSize ->
                                                    found =
                                                        index.typeSizes(
                                                            query.typeName(),
                                                            StandardLimits.btf
                                                                .maxCandidatesPerFact(),
                                                            checkpoint,
                                                            true)

                                                is FactQuery.EnumValue ->
                                                    found =
                                                        index.enumValues(
                                                            query.typeName(),
                                                            query.memberName(),
                                                            StandardLimits.btf
                                                                .maxCandidatesPerFact(),
                                                            checkpoint,
                                                            true)

                                                is FactQuery.StructLayout -> {
                                                    val layout =
                                                        index.structLayout(
                                                            query.typeName(), checkpoint)
                                                    if (layout != null) {
                                                        index.validateRecoveryTypeName(
                                                            query.typeName(), checkpoint)
                                                        layoutValue =
                                                            FactValue.StructLayoutValue(
                                                                layout.layout)
                                                        layoutLocation =
                                                            EvidenceLocation.ArtifactByteRange(
                                                                UInt64.fromBits(
                                                                    layout.recordOffset),
                                                                UInt64.fromBits(
                                                                    layout.recordLength.toLong()))
                                                    }
                                                }

                                                else ->
                                                    throw IllegalStateException(
                                                        "Validated BTF query changed")
                                            }
                                        } catch (problem: BtfProblem) {
                                            if (problem.code == "btf.limit_exceeded") {
                                                if (endSource)
                                                    sourceEnd(
                                                        sourceRef,
                                                        sourceFormat,
                                                        SourceState.LIMIT_EXCEEDED,
                                                        sourceSteps,
                                                        problem.code)
                                                return Pair(
                                                    SourceState.LIMIT_EXCEEDED, problem.code)
                                            }
                                            uncertain = true
                                            states[ordinal].partial = true
                                            probeState(
                                                sourceRef,
                                                ordinal,
                                                KernelRecord.SourceProbeState.State.UNAVAILABLE,
                                                problem.code)
                                            continue
                                        }
                                        val proved =
                                            found.filter { item ->
                                                try {
                                                    index.validateRecoveryClosure(
                                                        item.typeId, checkpoint)
                                                    true
                                                } catch (_: BtfProblem) {
                                                    uncertain = true
                                                    false
                                                }
                                            }
                                        val count =
                                            if (query is FactQuery.StructLayout) {
                                                if (layoutValue == null) 0 else 1
                                            } else proved.size
                                        if (count == 0) {
                                            val localPartial =
                                                uncertain || index.unknownSuffix != null
                                            states[ordinal].partial =
                                                states[ordinal].partial || localPartial
                                            probeState(
                                                sourceRef,
                                                ordinal,
                                                if (localPartial)
                                                    KernelRecord.SourceProbeState.State.UNAVAILABLE
                                                else KernelRecord.SourceProbeState.State.MISS,
                                                if (localPartial) damage.reason().value()
                                                else "btf.not_found")
                                            continue
                                        }
                                        val unique =
                                            count == 1 && !uncertain && index.unknownSuffix == null
                                        if (!unique) states[ordinal].partial = true
                                        val items =
                                            if (query is FactQuery.StructLayout)
                                                listOf<BtfIndex.Found?>(null)
                                            else proved.map { it }
                                        for (item in items) {
                                            val value =
                                                layoutValue
                                                    ?: when (query) {
                                                        is FactQuery.MemberOffset ->
                                                            FactValue.OffsetValue(
                                                                UInt64.fromBits(item!!.value),
                                                                OffsetBase.STRUCT_MEMBER)

                                                        is FactQuery.TypeSize ->
                                                            FactValue.OffsetValue(
                                                                UInt64.fromBits(item!!.value),
                                                                OffsetBase.TYPE_SIZE)

                                                        is FactQuery.EnumValue ->
                                                            FactValue.SignedValue(item!!.value)
                                                        else ->
                                                            throw IllegalStateException(
                                                                "Validated query changed")
                                                    }
                                            val location =
                                                layoutLocation
                                                    ?: EvidenceLocation.ArtifactByteRange(
                                                        UInt64.fromBits(item!!.recordOffset),
                                                        UInt64.fromBits(item.recordLength.toLong()))
                                            val local = localStates[ordinal]
                                            val candidate =
                                                KernelRecord.CandidateRef(
                                                    sourceRef, ordinal, 0, local.nextOrdinal)
                                            emit(
                                                KernelRecord.RecoveryCandidate(
                                                    query,
                                                    method(ordinal),
                                                    candidate,
                                                    value,
                                                    location,
                                                    if (unique)
                                                        RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                                                    else RecoveryStatus.UNIQUENESS_UNRESOLVED,
                                                    damage))
                                            local.accept(value, candidate)
                                            // A later damaged occurrence can make earlier recoveries unresolved.
                                            states[ordinal].unresolvedRecovery += candidate
                                            if (unique && !states[ordinal].authoritative)
                                                states[ordinal].accept(value, candidate)
                                        }
                                    }
                                    if (endSource)
                                        sourceEnd(
                                            sourceRef,
                                            sourceFormat,
                                            SourceState.PARTIAL,
                                            sourceSteps,
                                            "btf.partial",
                                            listOf(damage))
                                    return Pair(SourceState.PARTIAL, "btf.partial")
                                }
                                var operationLimit = false
                                index.scanQueries(
                                    request.queries(),
                                    checkpoint,
                                    { ordinal, found ->
                                        val query = request.queries()[ordinal]
                                        val value: FactValue =
                                            when (query) {
                                                is FactQuery.MemberOffset ->
                                                    FactValue.OffsetValue(
                                                        UInt64.fromBits(found.value),
                                                        OffsetBase.STRUCT_MEMBER)

                                                is FactQuery.TypeSize ->
                                                    FactValue.OffsetValue(
                                                        UInt64.fromBits(found.value),
                                                        OffsetBase.TYPE_SIZE)

                                                is FactQuery.EnumValue ->
                                                    FactValue.SignedValue(found.value)
                                                else ->
                                                    throw IllegalStateException(
                                                        "Validated query changed")
                                            }
                                        val local = localStates[ordinal]
                                        val candidate =
                                            KernelRecord.CandidateRef(
                                                sourceRef, ordinal, 0, local.nextOrdinal)
                                        emit(
                                            KernelRecord.ScalarCandidate(
                                                query,
                                                method(ordinal),
                                                candidate,
                                                value,
                                                EvidenceLocation.ArtifactByteRange(
                                                    UInt64.fromBits(found.recordOffset),
                                                    UInt64.fromBits(found.recordLength.toLong()))))
                                        local.accept(value, candidate)
                                        states[ordinal].beginAuthoritative()
                                        states[ordinal].accept(value, candidate)
                                    },
                                    { ordinal, found, traverse ->
                                        val query =
                                            request.queries()[ordinal] as FactQuery.StructLayout
                                        val local = localStates[ordinal]
                                        val candidate =
                                            KernelRecord.CandidateRef(
                                                sourceRef, ordinal, 0, local.nextOrdinal)
                                        emit(
                                            KernelRecord.LayoutCandidateBegin(
                                                query,
                                                method(ordinal),
                                                candidate,
                                                EvidenceLocation.ArtifactByteRange(
                                                    UInt64.fromBits(found.recordOffset),
                                                    UInt64.fromBits(found.recordLength.toLong()))))
                                        layouts.begin(ordinal)
                                        try {
                                            traverse { step ->
                                                val record: KernelRecord =
                                                    when (step) {
                                                        is BtfIndex.LayoutStep.Begin ->
                                                            KernelRecord.LayoutTypeBegin(
                                                                candidate, step.shape)

                                                        is BtfIndex.LayoutStep.Member ->
                                                            KernelRecord.LayoutMember(
                                                                candidate,
                                                                step.name,
                                                                UInt64.fromBits(step.bitOffset),
                                                                step.bitWidth)

                                                        BtfIndex.LayoutStep.End ->
                                                            KernelRecord.LayoutTypeEnd(candidate)
                                                    }
                                                layouts.token(record)
                                                emit(record)
                                            }
                                            emit(KernelRecord.LayoutCandidateEnd(candidate))
                                            val same = layouts.end()
                                            local.acceptLayout(candidate, same)
                                            states[ordinal].beginAuthoritative()
                                            states[ordinal].acceptLayout(candidate, same)
                                        } catch (problem: BtfProblem) {
                                            layouts.abort()
                                            emit(
                                                KernelRecord.LayoutCandidateAbort(
                                                    candidate, StableCode(problem.code)))
                                            throw problem
                                        } catch (problem: OptionalReadFailed) {
                                            layouts.abort()
                                            emit(
                                                KernelRecord.LayoutCandidateAbort(
                                                    candidate, StableCode("input.read_failed")))
                                            throw problem
                                        } catch (problem: OptionalAccessDenied) {
                                            layouts.abort()
                                            emit(
                                                KernelRecord.LayoutCandidateAbort(
                                                    candidate, StableCode("input.denied")))
                                            throw problem
                                        }
                                    },
                                    { ordinal, found, problem ->
                                        val state = localStates[ordinal]
                                        if (problem != null) {
                                            if (problem.code == "btf.limit_exceeded")
                                                operationLimit = true
                                            state.failed = true
                                            states[ordinal].failed = true
                                            probeState(
                                                sourceRef,
                                                ordinal,
                                                KernelRecord.SourceProbeState.State.FAILED,
                                                problem.code)
                                        } else if (!found) {
                                            state.missing = true
                                            probeState(
                                                sourceRef,
                                                ordinal,
                                                KernelRecord.SourceProbeState.State.MISS,
                                                "btf.not_found")
                                        }
                                    })
                                if (operationLimit) {
                                    if (endSource)
                                        sourceEnd(
                                            sourceRef,
                                            sourceFormat,
                                            SourceState.LIMIT_EXCEEDED,
                                            sourceSteps,
                                            "btf.limit_exceeded")
                                    return Pair(SourceState.LIMIT_EXCEEDED, "btf.limit_exceeded")
                                }
                                if (endSource)
                                    sourceEnd(
                                        sourceRef,
                                        sourceFormat,
                                        SourceState.READY,
                                        sourceSteps,
                                        "provider.completed")
                                return Pair(SourceState.READY, "provider.completed")
                            }
                            if (kind == SourceKind.RAW_BTF) {
                                val endianness =
                                    if (target == BtfTarget.AARCH64_LE) Endianness.LITTLE
                                    else Endianness.BIG
                                val (state, reason) =
                                    scanTable(
                                        source,
                                        endianness,
                                        ref,
                                        emptyList(),
                                        DetectedFormat.RAW_BTF,
                                        false)
                                sourceReason = reason
                                detectedFormat =
                                    if (state == SourceState.READY) DetectedFormat.RAW_BTF
                                    else DetectedFormat.UNKNOWN
                                state
                            } else {
                                val located =
                                    ArtifactResolver.streamBtfOccurrences(
                                        source,
                                        kind,
                                        target,
                                        checkpoint,
                                        scratchFaults,
                                        onTable = { table, endianness, tableSteps, sourceFormat ->
                                            val ordinal = nextSourceOrdinal
                                            nextSourceOrdinal = Math.addExact(nextSourceOrdinal, 1)
                                            val sourceRef = KernelRecord.SourceRef(0, ordinal)
                                            if (ordinal > 0) sourceBegin(sourceRef)
                                            begunSources[sourceRef] =
                                                BegunSource(sourceFormat, tableSteps.toList())
                                            scanTable(
                                                table,
                                                endianness,
                                                sourceRef,
                                                tableSteps,
                                                sourceFormat,
                                                endSource = true)
                                        },
                                        onDamage = {
                                            imageOffset,
                                            checked,
                                            unknown,
                                            reason,
                                            damageSteps,
                                            sourceFormat ->
                                            val ordinal = nextSourceOrdinal
                                            nextSourceOrdinal = Math.addExact(nextSourceOrdinal, 1)
                                            val sourceRef = KernelRecord.SourceRef(0, ordinal)
                                            if (ordinal > 0) sourceBegin(sourceRef)
                                            begunSources[sourceRef] =
                                                BegunSource(sourceFormat, damageSteps.toList())
                                            /**
                                             * Converts artifact resolver byte spans into damage
                                             * ranges with artifact-byte locations.
                                             */
                                            fun ranges(spans: List<BtfEnvelope.ByteSpan>) =
                                                spans.map { span ->
                                                    val start =
                                                        Math.addExact(imageOffset, span.offset)
                                                    val end = Math.addExact(start, span.length)
                                                    DamageRange(
                                                        CheckedInterval(
                                                            UInt64.fromBits(start),
                                                            UInt64.fromBits(end)),
                                                        EvidenceLocation.ArtifactByteRange(
                                                            UInt64.fromBits(start),
                                                            UInt64.fromBits(span.length)))
                                                }

                                            val damage =
                                                DamageObservation(
                                                    reason, ranges(checked), ranges(unknown))
                                            for (queryOrdinal in request.queries().indices) {
                                                states[queryOrdinal].partial = true
                                                probeState(
                                                    sourceRef,
                                                    queryOrdinal,
                                                    KernelRecord.SourceProbeState.State.UNAVAILABLE,
                                                    reason.value())
                                            }
                                            sourceEnd(
                                                sourceRef,
                                                sourceFormat,
                                                SourceState.PARTIAL,
                                                damageSteps,
                                                reason.value(),
                                                listOf(damage))
                                        })
                                detectedFormat = located.format
                                steps = located.steps
                                sourceReason = located.reason
                                if (pendingSourceEnds.isEmpty())
                                    sourceEnd(
                                        ref, detectedFormat, located.state, steps, located.reason)
                                located.state
                            }
                        }
                    } catch (_: OptionalOpenFailed) {
                        SourceState.READ_FAILED
                    } catch (_: OptionalReadFailed) {
                        SourceState.READ_FAILED
                    } catch (_: OptionalAccessDenied) {
                        SourceState.DENIED
                    }
                // Layout comparison owns scratch storage too. Close it before any source or
                // provider
                // success terminal can commit tentative candidate events.
                layouts.close()
                layoutsClosed = true
                val hard =
                    sourceState in
                        setOf(
                            SourceState.BTF_AMBIGUOUS,
                            SourceState.SOURCE_CORRUPT,
                            SourceState.TARGET_MISMATCH,
                            SourceState.LIMIT_EXCEEDED)
                val terminal =
                    when {
                        hard || (sourceState == SourceState.READY && states.any { it.failed }) ->
                            ProviderTerminalState.FAILED

                        sourceState in
                            setOf(
                                SourceState.READY, SourceState.PARTIAL, SourceState.BTF_CORRUPT) ->
                            ProviderTerminalState.COMPLETED

                        else -> ProviderTerminalState.NOT_APPLICABLE
                    }
                val reason =
                    StableCode(
                        if (sourceState in
                            setOf(SourceState.READY, SourceState.PARTIAL, SourceState.BTF_CORRUPT))
                            if (terminal == ProviderTerminalState.FAILED) "btf.probe_failed"
                            else "provider.completed"
                        else if (kind != SourceKind.RAW_BTF &&
                            sourceState !in
                                setOf(
                                    SourceState.READ_FAILED, SourceState.DENIED, SourceState.EMPTY))
                            sourceReason
                        else
                            when (sourceState) {
                                SourceState.READY -> "provider.completed"
                                SourceState.EMPTY -> "input.empty"
                                SourceState.DENIED -> "input.denied"
                                SourceState.READ_FAILED -> "input.read_failed"
                                SourceState.LIMIT_EXCEEDED -> "btf.limit_exceeded"
                                else -> "btf.malformed"
                            })
                for ((sourceRef, sourceMeta) in begunSources) {
                    if (pendingSourceEnds.none { it.source == sourceRef }) {
                        val terminalReason =
                            when (sourceState) {
                                SourceState.READY,
                                SourceState.PARTIAL -> "provider.completed"
                                SourceState.EMPTY -> "input.empty"
                                SourceState.DENIED -> "input.denied"
                                SourceState.READ_FAILED -> "input.read_failed"
                                SourceState.LIMIT_EXCEEDED -> "btf.limit_exceeded"
                                else -> sourceReason
                            }
                        sourceEnd(
                            sourceRef,
                            if (sourceMeta.format == DetectedFormat.UNKNOWN) detectedFormat
                            else sourceMeta.format,
                            sourceState,
                            if (sourceMeta.steps.isEmpty()) steps else sourceMeta.steps,
                            terminalReason)
                    }
                }
                // SourceEnd commits a source's tentative records. Delay it until the source lease
                // and
                // any Image scratch owner have both closed successfully; cleanup failure must not
                // publish a READY terminal for bytes whose operation did not complete.
                pendingSourceEnds.forEach(::publishSourceEnd)
                emit(KernelRecord.ProviderEnd(0, terminal, reason))
                for ((ordinal, query) in request.queries().withIndex()) {
                    val state = states[ordinal]
                    val end: KernelRecord.FactEnd =
                        when {
                            hard -> KernelRecord.FactEnd.Failed(ordinal, query)
                            state.partial && !state.authoritative ->
                                KernelRecord.FactEnd.Partial(
                                    ordinal,
                                    query,
                                    state.unresolvedRecovery,
                                    StableCode("btf.unknown_suffix"))

                            sourceState !in setOf(SourceState.READY, SourceState.PARTIAL) ->
                                KernelRecord.FactEnd.Unavailable(ordinal, query)

                            state.failed -> KernelRecord.FactEnd.Failed(ordinal, query)
                            state.second != null || state.layoutConflict ->
                                KernelRecord.FactEnd.Conflict(ordinal, query)

                            state.first != null || state.layoutCandidates > 0 -> {
                                val policy =
                                    when (val verification =
                                        when (query) {
                                            is FactQuery.MemberOffset -> query.verification()
                                            is FactQuery.TypeSize -> query.verification()
                                            is FactQuery.EnumValue -> query.verification()
                                            is FactQuery.StructLayout -> query.verification()
                                            else ->
                                                throw IllegalStateException(
                                                    "Validated query changed")
                                        }) {
                                        is VerificationPolicy.RequireIndependentFamilies ->
                                            verification.minimum() <= 1
                                        is VerificationPolicy.AllowIndependentRecipes -> false
                                    }
                                KernelRecord.FactEnd.Value(
                                    ordinal,
                                    query,
                                    state.winner!!,
                                    VerificationLevel.SINGLE_SOURCE,
                                    policy)
                            }

                            else -> KernelRecord.FactEnd.Missing(ordinal, query)
                        }
                    emit(end)
                }
                ExtractionOutcome.Completed(
                    AnalysisSummary(
                        BuildIdentityProvider.current(),
                        listOf(ProviderSummary(ProviderKind.BTF, terminal, reason)),
                        sourceStateCounts.toMap(),
                        count,
                        false))
            } catch (stop: OperationStop) {
                ExtractionOutcome.Cancelled(stop.reason)
            } catch (_: InputCleanupFailed) {
                failed(FailureStage.CLEANUP, "resource.cleanup_failed")
            } catch (_: ScratchResourceFailed) {
                failed(FailureStage.RESOURCE, "resource.scratch_failed")
            } catch (problem: LayoutTokenStore.Problem) {
                failed(
                    if (problem.cleanup()) FailureStage.CLEANUP else FailureStage.RESOURCE,
                    if (problem.cleanup()) "resource.cleanup_failed" else "resource.scratch_failed")
            } catch (_: OutOfMemoryError) {
                failed(FailureStage.RESOURCE, "resource.allocation_failed")
            } catch (failure: InputFailed) {
                failed(FailureStage.COORDINATION, failure.detail.value())
            } catch (_: Exception) {
                val stopped =
                    try {
                        checkpoint.check()
                        null
                    } catch (stop: OperationStop) {
                        stop
                    }
                if (stopped != null) ExtractionOutcome.Cancelled(stopped.reason)
                else
                    failed(
                        FailureStage.COORDINATION,
                        if (sinkFailure) "scan.sink_failed" else "scan.provider_failed")
            } finally {
                if (!layoutsClosed) {
                    try {
                        layouts.close()
                    } catch (problem: LayoutTokenStore.Problem) {
                        layoutCleanup = problem
                    }
                }
            }
        if (layoutCleanup != null) return failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        return outcome
    }

    /** Returns a request-validation rejection with a stable reason code. */
    private fun rejected(detail: String): ExtractionOutcome.Rejected<AnalysisSummary> =
        ExtractionOutcome.Rejected(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /** Returns a failed analysis outcome with the supplied failure stage and reason. */
    private fun failed(
        stage: FailureStage,
        detail: String
    ): ExtractionOutcome.Failed<AnalysisSummary> =
        ExtractionOutcome.Failed(
            stage, ExtractionFailure(StableCode("scan.failed"), StableCode(detail)))
}
