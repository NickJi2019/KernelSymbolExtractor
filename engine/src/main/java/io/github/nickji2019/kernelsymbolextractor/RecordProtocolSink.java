/*
 * Checks record ordering, references, fact results, and resource-backed layout tokens before
 * accepting a scan summary.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore;

import java.util.*;

/** Checks final source and fact terminals without retaining emitted fact values. */
final class RecordProtocolSink implements KernelRecordSink, AutoCloseable {
    private final Thread owner = Thread.currentThread();
    private final AnalysisRequest request;
    private final boolean rawBtf;
    private final SourceKind directBtfKind;
    private final RawFactState[] rawFacts;
    private final Map<KernelRecord.SourceRef, RawFactState[]> rawSourceFacts = new HashMap<>();
    private final LayoutTokenStore layouts;
    private final ArrayDeque<LayoutFrame> layoutStack = new ArrayDeque<>();
    private final KernelRecordSink downstream;
    private final Map<KernelRecord.SourceRef, SourceState> sources = new HashMap<>();
    private final List<KernelRecord.SourceEnd> pendingSourceEnds = new ArrayList<>();
    private final Set<Integer> factsEnded = new HashSet<>();
    private final EnumMap<SourceState, Long> counts = new EnumMap<>(SourceState.class);
    private KernelRecord.CandidateRef activeLayout;
    private KernelRecord.CandidateRef abortedLayout;
    private boolean layoutRootSeen;
    private boolean providerBegun;
    private boolean providerEnded;
    private ProviderKind providerKind;
    private KernelRecord.ProviderEnd providerEnd;
    private boolean failed;
    private boolean protocolRejected;
    private boolean downstreamFailed;
    private LayoutTokenStore.Problem layoutProblem;
    private long count;

    /**
     * Creates a checked sink for a request and downstream consumer using the default source
     * interpretation.
     */
    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream) {
        this(request, downstream, false);
    }

    /** Creates a checked sink with an explicit flag indicating a raw BTF stream. */
    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream, boolean rawBtf) {
        this(request, downstream, rawBtf ? SourceKind.RAW_BTF : null);
    }

    /** Creates a checked sink whose direct BTF records belong to the supplied source kind. */
    RecordProtocolSink(
            AnalysisRequest request, KernelRecordSink downstream, SourceKind directBtfKind) {
        this(request, downstream, directBtfKind, LayoutTokenStore.Faults.NONE);
    }

    /**
     * Creates a checked sink with explicit direct-BTF source kind and injectable layout-token
     * faults.
     */
    RecordProtocolSink(
            AnalysisRequest request,
            KernelRecordSink downstream,
            SourceKind directBtfKind,
            LayoutTokenStore.Faults layoutFaults) {
        this.request = request;
        this.directBtfKind = directBtfKind;
        this.rawBtf = directBtfKind != null;
        this.rawFacts =
                rawBtf
                        ? java.util.stream.IntStream.range(0, request.queries().size())
                                .mapToObj(ignored -> new RawFactState())
                                .toArray(RawFactState[]::new)
                        : null;
        this.layouts = rawBtf ? new LayoutTokenStore(request.queries().size(), layoutFaults) : null;
        this.downstream = downstream;
    }

    /** Creates a sink wrapper for legacy record streams that do not carry a request. */
    RecordProtocolSink(KernelRecordSink downstream) {
        this.request = null;
        this.rawBtf = false;
        this.directBtfKind = null;
        this.rawFacts = null;
        this.layouts = null;
        this.downstream = downstream;
    }

    /**
     * Validates and forwards a record, recording protocol or downstream failures for later
     * reconciliation.
     */
    @Override
    public void accept(KernelRecord record) throws Exception {
        if (failed || Thread.currentThread() != owner || Thread.currentThread().isInterrupted()) {
            failed = true;
            protocolRejected = true;
            throw bad();
        }
        final long nextCount;
        try {
            check(record);
            nextCount = Math.addExact(count, 1);
        } catch (Exception error) {
            if (error instanceof LayoutTokenStore.Problem problem) layoutProblem = problem;
            failed = true;
            protocolRejected = true;
            throw error;
        }
        try {
            if (rawBtf && record instanceof KernelRecord.SourceEnd end) {
                pendingSourceEnds.add(end);
            } else {
                if (rawBtf && record instanceof KernelRecord.ProviderEnd) {
                    try {
                        layouts.close();
                    } catch (LayoutTokenStore.Problem problem) {
                        layoutProblem = problem;
                        throw problem;
                    }
                    for (KernelRecord.SourceEnd end : pendingSourceEnds) downstream.accept(end);
                    pendingSourceEnds.clear();
                }
                downstream.accept(record);
            }
        } catch (Exception error) {
            failed = true;
            if (!(error instanceof LayoutTokenStore.Problem)) downstreamFailed = true;
            throw error;
        }
        count = nextCount;
    }

    /**
     * Applies the next protocol transition for a record and rejects records inconsistent with the
     * current stream state.
     */
    private void check(KernelRecord record) {
        if (abortedLayout != null
                && !(record instanceof KernelRecord.SourceProbeState)
                && !(record instanceof KernelRecord.SourceEnd)) throw bad();
        if (activeLayout != null
                && !(record instanceof KernelRecord.LayoutTypeBegin)
                && !(record instanceof KernelRecord.LayoutMember)
                && !(record instanceof KernelRecord.LayoutTypeEnd)
                && !(record instanceof KernelRecord.LayoutCandidateEnd)
                && !(record instanceof KernelRecord.LayoutCandidateAbort)) throw bad();
        if (record instanceof KernelRecord.ProviderBegin begin) {
            if (providerBegun || begin.providerOrdinal() != 0) throw bad();
            providerBegun = true;
            providerKind = begin.kind();
            return;
        }
        if (!providerBegun) throw bad();
        if (record instanceof KernelRecord.SymbolMatch match) {
            if (request != null
                    || providerKind != ProviderKind.SYMBOL
                    || providerEnded
                    || !open(match.source())) throw bad();
            return;
        }
        if (record instanceof KernelRecord.SourceBegin begin) {
            if (providerEnded
                    || begin.source().providerOrdinal() != 0
                    || sources.containsKey(begin.source())
                    || (rawBtf
                            && (providerKind != ProviderKind.BTF
                                    || begin.kind() != directBtfKind
                                    || begin.source().sourceOrdinal() != sources.size())))
                throw bad();
            sources.put(begin.source(), null);
            if (rawBtf) rawSourceFacts.put(begin.source(), newRawFactStates());
            return;
        }
        if (record instanceof KernelRecord.FactCandidate candidate) {
            if (rawBtf
                    || request == null
                    || providerEnded
                    || !open(candidate.candidate().source())
                    || !fact(candidate.candidate().factOrdinal(), candidate.query())
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind)))
                throw bad();
            return;
        }
        if (record instanceof KernelRecord.RecoveryCandidate candidate) {
            int ordinal = candidate.candidate().factOrdinal();
            RawFactState[] sourceStates = rawSourceFacts.get(candidate.candidate().source());
            if (!rawBtf
                    || request == null
                    || providerEnded
                    || !open(candidate.candidate().source())
                    || !fact(ordinal, candidate.query())
                    || candidate.candidate().probeOrdinal() != 0
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind))
                    || sourceStates == null
                    || candidate.candidate().candidateOrdinal()
                            != sourceStates[ordinal].nextCandidate
                    || sourceStates[ordinal].probeState != null
                    || !rawValueMatches(candidate.query(), candidate.value())) throw bad();
            RawFactState local = sourceStates[ordinal];
            boolean unique = candidate.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE;
            if (local.nextCandidate != 0
                    && (unique || local.first != null || local.recoveryDamage == null
                            || candidate.query() instanceof FactQuery.StructLayout
                            || !local.recoveryDamage.equals(candidate.damage()))) throw bad();
            local.recoveryDamage = candidate.damage();
            local.nextCandidate = Math.addExact(local.nextCandidate, 1);
            local.recoveryCandidates.add(candidate.candidate());
            RawFactState aggregate = rawFacts[ordinal];
            aggregate.recoveryCandidates.add(candidate.candidate());
            if (unique) {
                if (!aggregate.authoritative)
                    acceptRawValue(aggregate, candidate.value(), candidate.candidate());
                acceptRawValue(local, candidate.value(), candidate.candidate());
            } else aggregate.partial = true;
            return;
        }
        if (record instanceof KernelRecord.ScalarCandidate candidate) {
            if (request == null
                    || providerEnded
                    || !open(candidate.candidate().source())
                    || !fact(candidate.candidate().factOrdinal(), candidate.query())
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind)))
                throw bad();
            if (rawBtf) acceptRawCandidate(candidate);
            return;
        }
        if (record instanceof KernelRecord.LayoutCandidateBegin begin) {
            int ordinal = begin.candidate().factOrdinal();
            RawFactState[] sourceFacts = rawSourceFacts.get(begin.candidate().source());
            if (!rawBtf
                    || providerEnded
                    || activeLayout != null
                    || abortedLayout != null
                    || !open(begin.candidate().source())
                    || !fact(ordinal, begin.query())
                    || !(request.queries().get(ordinal) instanceof FactQuery.StructLayout query)
                    || !begin.method().equals(evidenceMethod(query, ProviderKind.BTF))
                    || begin.candidate().probeOrdinal() != 0
                    || sourceFacts == null
                    || sourceFacts[ordinal].recoveryDamage != null
                    || begin.candidate().candidateOrdinal() != sourceFacts[ordinal].nextCandidate
                    || sourceFacts[ordinal].probeState != null) throw bad();
            layouts.begin(ordinal);
            activeLayout = begin.candidate();
            layoutRootSeen = false;
            return;
        }
        if (record instanceof KernelRecord.LayoutTypeBegin begin) {
            layoutToken(begin.candidate(), begin);
            if (layoutStack.isEmpty()) {
                if (layoutRootSeen || !(begin.shape() instanceof LayoutShape.Struct)) throw bad();
                layoutRootSeen = true;
            } else {
                LayoutFrame parent = layoutStack.peek();
                if (parent.shape instanceof LayoutShape.Struct) {
                    if (!parent.memberPending) throw bad();
                    parent.memberPending = false;
                    parent.children++;
                } else if (parent.shape instanceof LayoutShape.Array) {
                    if (parent.children != 0) throw bad();
                    parent.children = 1;
                } else throw bad();
            }
            layoutStack.push(new LayoutFrame(begin.shape()));
            return;
        }
        if (record instanceof KernelRecord.LayoutMember member) {
            layoutToken(member.candidate(), member);
            if (layoutStack.isEmpty()) throw bad();
            LayoutFrame parent = layoutStack.peek();
            if (!(parent.shape instanceof LayoutShape.Struct struct)
                    || parent.memberPending
                    || parent.children >= struct.memberCount()) throw bad();
            parent.memberPending = true;
            return;
        }
        if (record instanceof KernelRecord.LayoutTypeEnd end) {
            layoutToken(end.candidate(), end);
            if (layoutStack.isEmpty()) throw bad();
            LayoutFrame frame = layoutStack.peek();
            if (frame.memberPending
                    || frame.shape instanceof LayoutShape.Struct struct
                            && frame.children != struct.memberCount()
                    || frame.shape instanceof LayoutShape.Array && frame.children != 1) throw bad();
            layoutStack.pop();
            return;
        }
        if (record instanceof KernelRecord.LayoutCandidateEnd end) {
            if (!end.candidate().equals(activeLayout) || !layoutRootSeen || !layoutStack.isEmpty())
                throw bad();
            RawFactState[] sourceFacts = rawSourceFacts.get(end.candidate().source());
            RawFactState state = sourceFacts[end.candidate().factOrdinal()];
            RawFactState aggregate = rawFacts[end.candidate().factOrdinal()];
            boolean same = layouts.end();
            if (state.winner == null) state.winner = end.candidate();
            if (!same) state.layoutConflict = true;
            state.layoutCandidates++;
            state.nextCandidate++;
            aggregate.beginOrdinaryEvidence();
            if (aggregate.winner == null) aggregate.winner = end.candidate();
            if (!same) aggregate.layoutConflict = true;
            aggregate.layoutCandidates++;
            aggregate.nextCandidate++;
            activeLayout = null;
            return;
        }
        if (record instanceof KernelRecord.LayoutCandidateAbort abort) {
            if (!abort.candidate().equals(activeLayout)) throw bad();
            layouts.abort();
            layoutStack.clear();
            rawSourceFacts
                    .get(abort.candidate().source())[abort.candidate().factOrdinal()]
                    .nextCandidate++;
            activeLayout = null;
            abortedLayout = abort.candidate();
            return;
        }
        if (record instanceof KernelRecord.SourceProbeState state) {
            if (request == null
                    || providerEnded
                    || !open(state.source())
                    || !fact(state.factOrdinal(), state.query())
                    || !state.method().equals(evidenceMethod(state.query(), providerKind)))
                throw bad();
            if (rawBtf) acceptRawProbeState(state);
            if (abortedLayout != null) {
                if (state.state() != KernelRecord.SourceProbeState.State.FAILED
                        || state.factOrdinal() != abortedLayout.factOrdinal()
                        || state.probeOrdinal() != abortedLayout.probeOrdinal()
                        || !state.source().equals(abortedLayout.source())) throw bad();
                abortedLayout = null;
            }
            return;
        }
        if (record instanceof KernelRecord.SourceEnd end) {
            if (providerEnded || !open(end.source())) throw bad();
            if (abortedLayout != null) {
                if (end.state() == SourceState.READY
                        || !end.source().equals(abortedLayout.source())) throw bad();
                abortedLayout = null;
            }
            if (rawBtf
                    && ((end.state() == SourceState.READY && !formatMatchesDirectBtf(end.format()))
                            || !rawSourceState(end.state()))) throw bad();
            if (rawBtf) checkRecoveryDamage(end);
            if (rawBtf && end.state() == SourceState.READY) checkRawSourceEnd(end.source());
            if (rawBtf && end.state() == SourceState.PARTIAL) {
                if (end.damageObservations().isEmpty()) throw bad();
                for (RawFactState state : rawSourceFacts.get(end.source())) state.partial = true;
                checkRawSourceEnd(end.source());
            }
            sources.put(end.source(), end.state());
            counts.merge(end.state(), 1L, Long::sum);
            return;
        }
        if (record instanceof KernelRecord.ProviderEnd end) {
            if (providerEnded || end.providerOrdinal() != 0 || sources.containsValue(null))
                throw bad();
            if (rawBtf && end.terminal() != rawTerminal()) throw bad();
            providerEnded = true;
            providerEnd = end;
            return;
        }
        if (!providerEnded) throw bad();
        if (record instanceof KernelRecord.FactInvalidReason reason) {
            if (request == null
                    || !fact(reason.factOrdinal(), reason.query())
                    || factsEnded.contains(reason.factOrdinal())) throw bad();
            if (rawBtf) {
                if (sources.values().stream().noneMatch(state -> state == SourceState.READY)
                        || rawFacts[reason.factOrdinal()].failed
                        || !reason.reason()
                                .equals(
                                        new io.github.nickji2019.kernelsymbolextractor.api.id
                                                .StableCode("fact.type_mismatch"))) throw bad();
                rawFacts[reason.factOrdinal()].invalidCount =
                        Math.addExact(rawFacts[reason.factOrdinal()].invalidCount, 1);
            }
            return;
        }
        if (record instanceof KernelRecord.FactEnd end) {
            if (request == null
                    || !fact(end.factOrdinal(), end.query())
                    || !factsEnded.add(end.factOrdinal())) throw bad();
            if (rawBtf) checkRawFactEnd(end);
            if (end instanceof KernelRecord.FactEnd.Value value
                    && sources.get(value.winner().source()) != SourceState.READY
                    && !isUniqueRecovery(value)) throw bad();
            return;
        }
        throw bad();
    }

    /** The ordinary terminal checks have already verified the winning reference and policy. */
    private boolean isUniqueRecovery(KernelRecord.FactEnd.Value value) {
        var ref = value.winner();
        if (!rawBtf || sources.get(ref.source()) != SourceState.PARTIAL) return false;
        RawFactState fact = rawFacts[value.factOrdinal()];
        RawFactState local = rawSourceFacts.get(ref.source())[value.factOrdinal()];
        return !fact.authoritative && !fact.partial && ref.equals(local.winner)
                && local.recoveryCandidates.size() == 1 && ref.equals(local.recoveryCandidates.get(0));
    }

    /** Checks whether the source reference has been opened in this provider stream. */
    private boolean open(KernelRecord.SourceRef source) {
        return sources.containsKey(source) && sources.get(source) == null;
    }

    /** Checks whether the given fact ordinal and query identify a requested fact in this stream. */
    private boolean fact(int ordinal, FactQuery<?> query) {
        return ordinal >= 0
                && ordinal < request.queries().size()
                && request.queries().get(ordinal).equals(query);
    }

    /** Checks whether the completed summary agrees with all records accepted by this sink. */
    boolean valid(AnalysisSummary summary) {
        return !failed
                && providerEnded
                && (!rawBtf || !sources.isEmpty())
                && factsEnded.size() == (request == null ? 0 : request.queries().size())
                && count == summary.emittedRecordCount()
                && counts.equals(summary.sourceCounts())
                && summary.providers()
                        .equals(
                                java.util.List.of(
                                        new ProviderSummary(
                                                providerKind,
                                                providerEnd.terminal(),
                                                providerEnd.reason())));
    }

    /** Returns the number of records accepted by the protocol checker. */
    long count() {
        return count;
    }

    /**
     * Returns the layout-token problem captured while validating records, or null when none
     * occurred.
     */
    LayoutTokenStore.Problem layoutProblem() {
        return layoutProblem;
    }

    /** Reports whether a record violated the stream protocol. */
    boolean protocolRejected() {
        return protocolRejected;
    }

    /** Reports whether forwarding a record to the downstream sink failed. */
    boolean downstreamFailed() {
        return downstreamFailed;
    }

    /** Creates fresh per-fact state for raw BTF validation. */
    private RawFactState[] newRawFactStates() {
        return java.util.stream.IntStream.range(0, request.queries().size())
                .mapToObj(ignored -> new RawFactState())
                .toArray(RawFactState[]::new);
    }

    /** Tracks or validates the layout token associated with a candidate record. */
    private void layoutToken(KernelRecord.CandidateRef ref, KernelRecord record) {
        if (!ref.equals(activeLayout)) throw bad();
        layouts.token(record);
    }

    /** Selects the evidence method required for a query and provider combination. */
    private EvidenceMethod evidenceMethod(FactQuery<?> query, ProviderKind kind) {
        String recipe;
        if (query instanceof FactQuery.MemberOffset) recipe = "btf.member_offset";
        else if (query instanceof FactQuery.TypeSize) recipe = "btf.type_size";
        else if (query instanceof FactQuery.StructLayout) recipe = "btf.struct_layout";
        else if (query instanceof FactQuery.EnumValue) recipe = "btf.enum_value";
        else if (query instanceof FactQuery.SymbolLookup) recipe = "symbol.lookup";
        else if (query instanceof FactQuery.SymbolNeighbor) recipe = "symbol.neighbor";
        else if (query instanceof FactQuery.InitializedObject) recipe = "static.initialized_object";
        else throw bad();
        return new EvidenceMethod(
                kind,
                ProviderProbeCatalog.family(kind),
                new StableCode(recipe),
                java.util.Set.of(query.factKind()));
    }

    /** Validates and records a scalar candidate in the raw BTF protocol. */
    private void acceptRawCandidate(KernelRecord.ScalarCandidate candidate) {
        int ordinal = candidate.candidate().factOrdinal();
        if (request.queries().get(ordinal) instanceof FactQuery.StructLayout) throw bad();
        RawFactState state = rawFacts[ordinal];
        RawFactState[] sourceStates = rawSourceFacts.get(candidate.candidate().source());
        if (sourceStates == null
                || candidate.candidate().probeOrdinal() != 0
                || candidate.candidate().candidateOrdinal() != sourceStates[ordinal].nextCandidate
                || sourceStates[ordinal].recoveryDamage != null
                || !candidate
                        .method()
                        .equals(evidenceMethod(request.queries().get(ordinal), ProviderKind.BTF))
                || sourceStates[ordinal].probeState != null) throw bad();
        FactQuery<?> query = request.queries().get(ordinal);
        boolean valueMatches =
                query instanceof FactQuery.MemberOffset
                        ? candidate.value() instanceof FactValue.OffsetValue offset
                                && offset.offsetBase() == OffsetBase.STRUCT_MEMBER
                        : query instanceof FactQuery.TypeSize
                                ? candidate.value() instanceof FactValue.OffsetValue offset
                                        && offset.offsetBase() == OffsetBase.TYPE_SIZE
                                : candidate.value() instanceof FactValue.SignedValue;
        if (!valueMatches) {
            state.expectedInvalidCount = Math.addExact(state.expectedInvalidCount, 1);
            state.nextCandidate = Math.addExact(state.nextCandidate, 1);
            sourceStates[ordinal].expectedInvalidCount =
                    Math.addExact(sourceStates[ordinal].expectedInvalidCount, 1);
            sourceStates[ordinal].nextCandidate =
                    Math.addExact(sourceStates[ordinal].nextCandidate, 1);
            return;
        }
        state.beginOrdinaryEvidence();
        if (state.first == null) state.first = candidate.value();
        else if (!state.first.equals(candidate.value()) && state.second == null)
            state.second = candidate.value();
        if (state.winner == null || compare(candidate.candidate(), state.winner) < 0)
            state.winner = candidate.candidate();
        state.nextCandidate = Math.addExact(state.nextCandidate, 1);
        RawFactState local = sourceStates[ordinal];
        if (local.first == null) local.first = candidate.value();
        else if (!local.first.equals(candidate.value()) && local.second == null)
            local.second = candidate.value();
        if (local.winner == null || compare(candidate.candidate(), local.winner) < 0)
            local.winner = candidate.candidate();
        local.nextCandidate = Math.addExact(local.nextCandidate, 1);
        local.authoritative = true;
    }

    /** Checks whether a raw candidate value has the type and shape required by a query. */
    private boolean rawValueMatches(FactQuery<?> query, FactValue value) {
        return query instanceof FactQuery.MemberOffset
                ? value instanceof FactValue.OffsetValue offset
                        && offset.offsetBase() == OffsetBase.STRUCT_MEMBER
                : query instanceof FactQuery.TypeSize
                        ? value instanceof FactValue.OffsetValue offset
                                && offset.offsetBase() == OffsetBase.TYPE_SIZE
                        : query instanceof FactQuery.StructLayout
                                ? value instanceof FactValue.StructLayoutValue
                                : value instanceof FactValue.SignedValue;
    }

    /** Validates and records a raw fact value and its candidate reference. */
    private void acceptRawValue(
            RawFactState state, FactValue value, KernelRecord.CandidateRef ref) {
        if (state.first == null) state.first = value;
        else if (!state.first.equals(value) && state.second == null) state.second = value;
        if (state.winner == null || compare(ref, state.winner) < 0) state.winner = ref;
    }

    /** Validates and records the completion state of a raw source probe. */
    private void acceptRawProbeState(KernelRecord.SourceProbeState probe) {
        RawFactState[] sourceStates = rawSourceFacts.get(probe.source());
        if (sourceStates == null
                || probe.probeOrdinal() != 0
                || !probe.method()
                        .equals(
                                evidenceMethod(
                                        request.queries().get(probe.factOrdinal()),
                                        ProviderKind.BTF))
                || sourceStates[probe.factOrdinal()].probeState != null
                || (probe.state() != KernelRecord.SourceProbeState.State.FAILED
                        && sourceStates[probe.factOrdinal()].nextCandidate != 0)) throw bad();
        RawFactState state = sourceStates[probe.factOrdinal()];
        state.probeState = probe.state();
        state.failed = probe.state() == KernelRecord.SourceProbeState.State.FAILED;
        if (probe.state() == KernelRecord.SourceProbeState.State.UNAVAILABLE)
            rawFacts[probe.factOrdinal()].partial = true;
        if (state.failed) rawFacts[probe.factOrdinal()].failed = true;
    }

    /** Computes the provider terminal state implied by the raw stream. */
    private ProviderTerminalState rawTerminal() {
        if (sources.isEmpty()) throw bad();
        if (sources.values().stream()
                .anyMatch(
                        source ->
                                source == SourceState.BTF_AMBIGUOUS
                                        || source == SourceState.SOURCE_CORRUPT
                                        || source == SourceState.LIMIT_EXCEEDED))
            return ProviderTerminalState.FAILED;
        if (sources.values().stream()
                .anyMatch(
                        source ->
                                source == SourceState.READ_FAILED
                                        || source == SourceState.DENIED
                                        || source == SourceState.EMPTY
                                        || source == SourceState.NOT_OPENED))
            return ProviderTerminalState.NOT_APPLICABLE;
        if (sources.values().stream()
                .anyMatch(
                        source ->
                                source == SourceState.READY
                                        || source == SourceState.PARTIAL
                                        || source == SourceState.TARGET_MISMATCH
                                        || source == SourceState.BTF_CORRUPT))
            return java.util.Arrays.stream(rawFacts).anyMatch(state -> state.failed)
                    ? ProviderTerminalState.FAILED
                    : ProviderTerminalState.COMPLETED;
        return ProviderTerminalState.NOT_APPLICABLE;
    }

    /** Checks whether raw sources have all reached states that permit fact completion. */
    private boolean rawSourcesReady() {
        return sources.values().stream()
                        .anyMatch(
                                source ->
                                        source == SourceState.READY
                                                || source == SourceState.PARTIAL)
                && sources.values().stream()
                        .noneMatch(
                                source ->
                                        source == SourceState.READ_FAILED
                                                || source == SourceState.DENIED
                                                || source == SourceState.EMPTY
                                                || source == SourceState.NOT_OPENED);
    }

    /** Check every terminal, including those which do not commit any usable source data. */
    private void checkRecoveryDamage(KernelRecord.SourceEnd end) {
        RawFactState[] local = rawSourceFacts.get(end.source());
        for (int i = 0; i < local.length; i++) {
            DamageObservation damage = local[i].recoveryDamage;
            if (damage != null && (end.state() != SourceState.PARTIAL
                    || !end.damageObservations().contains(damage))) throw bad();
            if (local[i].probeState == KernelRecord.SourceProbeState.State.UNAVAILABLE
                    && ((end.state() != SourceState.PARTIAL && end.state() != SourceState.BTF_CORRUPT)
                            || end.damageObservations().isEmpty())) throw bad();
        }
    }

    /** Validates the terminal record for a raw source against its accumulated probe state. */
    private void checkRawSourceEnd(KernelRecord.SourceRef source) {
        RawFactState[] states = rawSourceFacts.get(source);
        if (states == null) throw bad();
        for (int ordinal = 0; ordinal < states.length; ordinal++) {
            RawFactState state = states[ordinal];
            boolean layout = request.queries().get(ordinal) instanceof FactQuery.StructLayout;
            if (state.failed) continue;
            if (layout
                    ? state.layoutCandidates == 0 && state.probeState == null && state.recoveryDamage == null
                    : state.first == null
                            && state.probeState == null
                            && state.recoveryCandidates.isEmpty()) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.UNAVAILABLE
                    && !state.partial) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.MISS
                    && (layout ? state.layoutCandidates != 0 : state.first != null)) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.MISS) {
                RawFactState aggregate = rawFacts[ordinal];
                if (layout ? aggregate.layoutCandidates == 0 : aggregate.first == null)
                    aggregate.probeState = KernelRecord.SourceProbeState.State.MISS;
            }
        }
    }

    /** Checks whether a source state is valid in a raw BTF stream. */
    private boolean rawSourceState(SourceState state) {
        return state == SourceState.READY
                || state == SourceState.PARTIAL
                || state == SourceState.BTF_CORRUPT
                || state == SourceState.BTF_AMBIGUOUS
                || state == SourceState.SOURCE_CORRUPT
                || state == SourceState.TARGET_MISMATCH
                || state == SourceState.LIMIT_EXCEEDED
                || state == SourceState.BTF_ABSENT
                || state == SourceState.FORMAT_UNSUPPORTED
                || state == SourceState.EMPTY
                || state == SourceState.READ_FAILED
                || state == SourceState.DENIED
                || state == SourceState.NOT_OPENED;
    }

    /** Checks whether the detected format is allowed for this direct BTF source. */
    private boolean formatMatchesDirectBtf(DetectedFormat format) {
        return switch (directBtfKind) {
            case RAW_BTF, SYSFS_BTF_VMLINUX -> format == DetectedFormat.RAW_BTF;
            case ANDROID_BOOT -> format == DetectedFormat.ANDROID_BOOT;
            case ARM64_IMAGE ->
                    format == DetectedFormat.ARM64_IMAGE
                            || format == DetectedFormat.GZIP
                            || format == DetectedFormat.LZ4_LEGACY;
            case ELF_VMLINUX -> format == DetectedFormat.ELF;
            default -> false;
        };
    }

    /** Validates the terminal record for a raw fact against its candidates and diagnostics. */
    private void checkRawFactEnd(KernelRecord.FactEnd end) {
        RawFactState state = rawFacts[end.factOrdinal()];
        boolean ready = rawSourcesReady();
        // Recovery records carry a complete typed value, so use the same reference, conflict
        // and policy checks as other recovered values. Token trees keep their own validation.
        if (request.queries().get(end.factOrdinal()) instanceof FactQuery.StructLayout
                && (state.layoutCandidates != 0 || (!state.partial && state.recoveryCandidates.isEmpty()))) {
            checkLayoutFactEnd(end, state, ready);
            return;
        }
        if (ready && !state.failed && state.invalidCount != state.expectedInvalidCount) throw bad();
        if (ready
                && !state.failed
                && !state.partial
                && state.first == null
                && state.probeState == null
                && state.recoveryCandidates.isEmpty()) throw bad();
        if (state.partial && !state.authoritative && !(end instanceof KernelRecord.FactEnd.Partial))
            throw bad();
        if (state.partial && !state.authoritative && end instanceof KernelRecord.FactEnd.Partial) {
            if (!((KernelRecord.FactEnd.Partial) end)
                    .unresolvedRecoveryCandidates()
                    .equals(state.recoveryCandidates)) throw bad();
            return;
        }
        if (ready && state.probeState == KernelRecord.SourceProbeState.State.UNAVAILABLE)
            throw bad();
        if (!ready && state.probeState == KernelRecord.SourceProbeState.State.MISS) throw bad();
        if (ready && state.failed) {
            if (!(end instanceof KernelRecord.FactEnd.Failed)) throw bad();
            return;
        }
        if (rawTerminal() == ProviderTerminalState.FAILED && !ready) {
            if (!(end instanceof KernelRecord.FactEnd.Failed)) throw bad();
            return;
        }
        if (!ready) {
            if (!(end instanceof KernelRecord.FactEnd.Unavailable)) throw bad();
            return;
        }
        if (state.invalidCount > 0) {
            if (!(end instanceof KernelRecord.FactEnd.Invalid invalid)
                    || invalid.reasonCount() != state.invalidCount) throw bad();
        } else if (state.second != null) {
            if (!(end instanceof KernelRecord.FactEnd.Conflict)) throw bad();
        } else if (state.first != null) {
            if (!(end instanceof KernelRecord.FactEnd.Value value)
                    || !value.winner().equals(state.winner)
                    || value.level() != VerificationLevel.SINGLE_SOURCE
                    || value.policySatisfied() != rawPolicy(end.factOrdinal())) throw bad();
        } else if (!(end instanceof KernelRecord.FactEnd.Missing)
                || state.probeState != KernelRecord.SourceProbeState.State.MISS) throw bad();
    }

    /**
     * Validates the terminal record for a layout fact against its layout token and readiness state.
     */
    private void checkLayoutFactEnd(KernelRecord.FactEnd end, RawFactState state, boolean ready) {
        if (ready && !state.failed && state.layoutCandidates == 0 && state.probeState == null)
            throw bad();
        if (ready && state.failed) {
            if (!(end instanceof KernelRecord.FactEnd.Failed)) throw bad();
        } else if (rawTerminal() == ProviderTerminalState.FAILED && !ready) {
            if (!(end instanceof KernelRecord.FactEnd.Failed)) throw bad();
        } else if (!ready) {
            if (!(end instanceof KernelRecord.FactEnd.Unavailable)) throw bad();
        } else if (state.layoutConflict) {
            if (!(end instanceof KernelRecord.FactEnd.Conflict)) throw bad();
        } else if (state.layoutCandidates > 0) {
            if (!(end instanceof KernelRecord.FactEnd.Value value)
                    || !value.winner().equals(state.winner)
                    || value.level() != VerificationLevel.SINGLE_SOURCE
                    || value.policySatisfied() != rawPolicy(end.factOrdinal())) throw bad();
        } else if (!(end instanceof KernelRecord.FactEnd.Missing)
                || state.probeState != KernelRecord.SourceProbeState.State.MISS) throw bad();
    }

    /** Checks the verification policy selected for a raw fact ordinal. */
    private boolean rawPolicy(int ordinal) {
        FactQuery<?> query = request.queries().get(ordinal);
        VerificationPolicy policy =
                query instanceof FactQuery.MemberOffset member
                        ? member.verification()
                        : query instanceof FactQuery.TypeSize size
                                ? size.verification()
                                : query instanceof FactQuery.EnumValue value
                                        ? value.verification()
                                        : ((FactQuery.StructLayout) query).verification();
        return policy instanceof VerificationPolicy.RequireIndependentFamilies family
                && family.minimum() <= 1;
    }

    /** Orders candidate references by their stream identity and ordinals. */
    private int compare(KernelRecord.CandidateRef a, KernelRecord.CandidateRef b) {
        int source = Integer.compare(a.source().sourceOrdinal(), b.source().sourceOrdinal());
        if (source != 0) return source;
        int probe = Integer.compare(a.probeOrdinal(), b.probeOrdinal());
        return probe != 0 ? probe : Long.compare(a.candidateOrdinal(), b.candidateOrdinal());
    }

    /** Creates the exception used when a record violates the protocol. */
    private IllegalStateException bad() {
        failed = true;
        return new IllegalStateException("Invalid kernel record sequence");
    }

    /** Closes any layout-token storage owned by this sink. */
    @Override
    public void close() {
        if (layouts != null) layouts.close();
    }

    /** Stores candidate and terminal state accumulated for one raw fact. */
    private static final class RawFactState {
        final List<KernelRecord.CandidateRef> recoveryCandidates = new ArrayList<>();
        FactValue first;
        FactValue second;
        KernelRecord.CandidateRef winner;
        long nextCandidate;
        long invalidCount;
        long expectedInvalidCount;
        KernelRecord.SourceProbeState.State probeState;
        boolean failed;
        boolean partial;
        boolean authoritative;
        long layoutCandidates;
        boolean layoutConflict;
        DamageObservation recoveryDamage;

        /** Keep recovery references for validation, but rank ordinary candidates separately. */
        void beginOrdinaryEvidence() {
            if (authoritative) return;
            first = null;
            second = null;
            winner = null;
            authoritative = true;
        }
    }

    /** Tracks the layout shape and token state for an open layout fact. */
    private static final class LayoutFrame {
        final LayoutShape shape;
        int children;
        boolean memberPending;

        /** Initializes layout validation state for the supplied shape. */
        LayoutFrame(LayoutShape shape) {
            this.shape = shape;
        }
    }
}
