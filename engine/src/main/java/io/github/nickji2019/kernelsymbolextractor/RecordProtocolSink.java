package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutShape;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderProbeCatalog;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    private KernelRecord.CandidateRef activeLayout;
    private KernelRecord.CandidateRef abortedLayout;
    private boolean layoutRootSeen;
    private final CodeRange codeRange;
    private final UInt64 textImageOffset;
    private final KernelRecordSink downstream;
    private final Map<KernelRecord.SourceRef, SourceState> sources = new HashMap<>();
    private final List<KernelRecord.SourceEnd> pendingSourceEnds = new ArrayList<>();
    private final Set<Integer> factsEnded = new HashSet<>();
    private final EnumMap<SourceState, Long> counts = new EnumMap<>(SourceState.class);
    private boolean providerBegun;
    private boolean providerEnded;
    private ProviderKind providerKind;
    private KernelRecord.ProviderEnd providerEnd;
    private boolean failed;
    private boolean protocolRejected;
    private boolean downstreamFailed;
    private LayoutTokenStore.Problem layoutProblem;
    private long count;
    private long codeWords;
    private long recognizedWords;
    private long otherWords;
    private long undecodedWords;

    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream) {
        this(request, downstream, false);
    }

    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream, boolean rawBtf) {
        this(request, downstream, rawBtf ? SourceKind.RAW_BTF : null);
    }

    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream, SourceKind directBtfKind) {
        this(request, downstream, directBtfKind, LayoutTokenStore.Faults.NONE);
    }

    RecordProtocolSink(AnalysisRequest request, KernelRecordSink downstream, SourceKind directBtfKind,
            LayoutTokenStore.Faults layoutFaults) {
        this.request = request;
        this.directBtfKind = directBtfKind;
        this.rawBtf = directBtfKind != null;
        this.rawFacts = rawBtf ? java.util.stream.IntStream.range(0, request.queries().size())
                .mapToObj(ignored -> new RawFactState()).toArray(RawFactState[]::new) : null;
        this.layouts = rawBtf ? new LayoutTokenStore(request.queries().size(), layoutFaults) : null;
        this.codeRange = null;
        this.textImageOffset = null;
        this.downstream = downstream;
    }

    RecordProtocolSink(KernelRecordSink downstream) {
        this.request = null;
        this.rawBtf = false;
        this.directBtfKind = null;
        this.rawFacts = null;
        this.layouts = null;
        this.codeRange = null;
        this.textImageOffset = null;
        this.downstream = downstream;
    }

    RecordProtocolSink(CodeRange range, UInt64 textImageOffset, KernelRecordSink downstream) {
        this.request = null;
        this.rawBtf = false;
        this.directBtfKind = null;
        this.rawFacts = null;
        this.layouts = null;
        this.codeRange = range;
        this.textImageOffset = textImageOffset;
        this.downstream = downstream;
    }

    @Override public void accept(KernelRecord record) throws Exception {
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

    private void check(KernelRecord record) {
        if (abortedLayout != null && !(record instanceof KernelRecord.SourceProbeState)
                && !(record instanceof KernelRecord.SourceEnd)) throw bad();
        if (activeLayout != null && !(record instanceof KernelRecord.LayoutTypeBegin)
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
            if (request != null || codeRange != null || providerKind != ProviderKind.SYMBOL || providerEnded
                    || !open(match.source())) throw bad();
            return;
        }
        if (record instanceof KernelRecord.CodeWord word) {
            if (codeRange == null || providerKind != ProviderKind.ARM64_DISASSEMBLY
                    || providerEnded || !open(word.source()) || word.source().sourceOrdinal() != 0
                    || codeWords >= codeRange.wordCount()) throw bad();
            long expectedPc = codeRange.start().toBits() + codeWords * 4;
            long expectedOffset = textImageOffset.toBits() + expectedPc;
            if (Long.compareUnsigned(expectedPc, codeRange.start().toBits()) < 0
                    || Long.compareUnsigned(expectedOffset, textImageOffset.toBits()) < 0
                    || word.record().textRelativePc().toBits() != expectedPc
                    || word.record().imageOffset().toBits() != expectedOffset) throw bad();
            codeWords++;
            if (word.record().decode() instanceof CodeWordRecord.Decode.Recognized) recognizedWords++;
            else if (word.record().decode() instanceof CodeWordRecord.Decode.Other) otherWords++;
            else undecodedWords++;
            return;
        }
        if (record instanceof KernelRecord.SourceBegin begin) {
            if (providerEnded || begin.source().providerOrdinal() != 0
                    || sources.containsKey(begin.source()) || (codeRange != null
                    && (begin.source().sourceOrdinal() != 0 || !sources.isEmpty()))
                    || (rawBtf && (providerKind != ProviderKind.BTF
                    || begin.kind() != directBtfKind
                    || begin.source().sourceOrdinal() != sources.size()))) throw bad();
            sources.put(begin.source(), null);
            if (rawBtf) rawSourceFacts.put(begin.source(), newRawFactStates());
            return;
        }
        if (record instanceof KernelRecord.FactCandidate candidate) {
            if (rawBtf || request == null || providerEnded || !open(candidate.candidate().source())
                    || !fact(candidate.candidate().factOrdinal(), candidate.query())
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind))) throw bad();
            return;
        }
        if (record instanceof KernelRecord.RecoveryCandidate candidate) {
            int ordinal = candidate.candidate().factOrdinal();
            RawFactState[] sourceStates = rawSourceFacts.get(candidate.candidate().source());
            if (!rawBtf || request == null || providerEnded || !open(candidate.candidate().source())
                    || !fact(ordinal, candidate.query()) || candidate.candidate().probeOrdinal() != 0
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind))
                    || sourceStates == null || candidate.candidate().candidateOrdinal()
                        != sourceStates[ordinal].nextCandidate
                    || sourceStates[ordinal].probeState != null
                    || !rawValueMatches(candidate.query(), candidate.value())) throw bad();
            RawFactState local = sourceStates[ordinal];
            local.nextCandidate = Math.addExact(local.nextCandidate, 1);
            local.recoveryCandidates.add(candidate.candidate());
            RawFactState aggregate = rawFacts[ordinal];
            aggregate.recoveryCandidates.add(candidate.candidate());
            if (candidate.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE) {
                acceptRawValue(aggregate, candidate.value(), candidate.candidate());
                acceptRawValue(local, candidate.value(), candidate.candidate());
            } else aggregate.partial = true;
            return;
        }
        if (record instanceof KernelRecord.ScalarCandidate candidate) {
            if (request == null || providerEnded || !open(candidate.candidate().source())
                    || !fact(candidate.candidate().factOrdinal(), candidate.query())
                    || !candidate.method().equals(evidenceMethod(candidate.query(), providerKind))) throw bad();
            if (rawBtf) acceptRawCandidate(candidate);
            return;
        }
        if (record instanceof KernelRecord.LayoutCandidateBegin begin) {
            int ordinal = begin.candidate().factOrdinal();
            RawFactState[] sourceFacts = rawSourceFacts.get(begin.candidate().source());
            if (!rawBtf || providerEnded || activeLayout != null || abortedLayout != null
                    || !open(begin.candidate().source()) || !fact(ordinal, begin.query())
                    || !(request.queries().get(ordinal) instanceof FactQuery.StructLayout query)
                    || !begin.method().equals(evidenceMethod(query, ProviderKind.BTF))
                    || begin.candidate().probeOrdinal() != 0
                    || sourceFacts == null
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
                    || parent.memberPending || parent.children >= struct.memberCount()) throw bad();
            parent.memberPending = true;
            return;
        }
        if (record instanceof KernelRecord.LayoutTypeEnd end) {
            layoutToken(end.candidate(), end);
            if (layoutStack.isEmpty()) throw bad();
            LayoutFrame frame = layoutStack.peek();
            if (frame.memberPending || frame.shape instanceof LayoutShape.Struct struct
                    && frame.children != struct.memberCount() ||
                    frame.shape instanceof LayoutShape.Array && frame.children != 1) throw bad();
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
            rawSourceFacts.get(abort.candidate().source())[abort.candidate().factOrdinal()].nextCandidate++;
            activeLayout = null;
            abortedLayout = abort.candidate();
            return;
        }
        if (record instanceof KernelRecord.SourceProbeState state) {
            if (request == null || providerEnded || !open(state.source())
                    || !fact(state.factOrdinal(), state.query())
                    || !state.method().equals(evidenceMethod(state.query(), providerKind))) throw bad();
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
                if (end.state() == SourceState.READY || !end.source().equals(abortedLayout.source()))
                    throw bad();
                abortedLayout = null;
            }
            if (rawBtf && ((end.state() == SourceState.READY && !formatMatchesDirectBtf(end.format()))
                    || !rawSourceState(end.state()))) throw bad();
            if (rawBtf && end.state() == SourceState.READY)
                checkRawSourceEnd(end.source());
            if (rawBtf && end.state() == SourceState.PARTIAL) {
                if (end.damageObservations().isEmpty()) throw bad();
                for (RawFactState state : rawSourceFacts.get(end.source())) state.partial = true;
                checkRawSourceEnd(end.source());
            }
            if (codeRange != null && end.state() == SourceState.READY
                    && codeWords != codeRange.wordCount()) throw bad();
            sources.put(end.source(), end.state());
            counts.merge(end.state(), 1L, Long::sum);
            return;
        }
        if (record instanceof KernelRecord.ProviderEnd end) {
            if (providerEnded || end.providerOrdinal() != 0 || sources.containsValue(null)) throw bad();
            if (rawBtf && end.terminal() != rawTerminal()) throw bad();
            providerEnded = true;
            providerEnd = end;
            return;
        }
        if (!providerEnded) throw bad();
        if (record instanceof KernelRecord.FactInvalidReason reason) {
            if (request == null || !fact(reason.factOrdinal(), reason.query())
                    || factsEnded.contains(reason.factOrdinal())) throw bad();
            if (rawBtf) {
                if (sources.values().stream().noneMatch(state -> state == SourceState.READY)
                        || rawFacts[reason.factOrdinal()].failed
                        || !reason.reason().equals(new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "fact.type_mismatch"))) throw bad();
                rawFacts[reason.factOrdinal()].invalidCount = Math.addExact(
                        rawFacts[reason.factOrdinal()].invalidCount, 1);
            }
            return;
        }
        if (record instanceof KernelRecord.FactEnd end) {
            if (request == null || !fact(end.factOrdinal(), end.query())
                    || !factsEnded.add(end.factOrdinal())) throw bad();
            if (rawBtf) checkRawFactEnd(end);
            if (end instanceof KernelRecord.FactEnd.Value value
                    && sources.get(value.winner().source()) != SourceState.READY) throw bad();
            return;
        }
        throw bad();
    }

    private boolean open(KernelRecord.SourceRef source) {
        return sources.containsKey(source) && sources.get(source) == null;
    }

    private boolean fact(int ordinal, FactQuery<?> query) {
        return ordinal >= 0 && ordinal < request.queries().size()
                && request.queries().get(ordinal).equals(query);
    }

    boolean valid(AnalysisSummary summary) {
        return codeRange == null && !failed && providerEnded && (!rawBtf || !sources.isEmpty())
                && factsEnded.size() == (request == null ? 0 : request.queries().size())
                && count == summary.emittedRecordCount() && counts.equals(summary.sourceCounts())
                && summary.providers().equals(java.util.List.of(new ProviderSummary(
                        providerKind, providerEnd.terminal(), providerEnd.reason())));
    }

    boolean valid(CodeScanSummary summary) {
        if (codeRange == null || failed || !providerEnded || sources.size() != 1
                || providerKind != ProviderKind.ARM64_DISASSEMBLY
                || !summary.range().equals(codeRange)
                || summary.emittedWords() != codeWords
                || summary.recognizedWords() != recognizedWords
                || summary.otherWords() != otherWords
                || summary.undecodedWords() != undecodedWords
                || summary.rawCoverageComplete() != (sources.get(new KernelRecord.SourceRef(0, 0))
                        == SourceState.READY && codeWords == codeRange.wordCount())) return false;
        AnalysisSummary analysis = summary.analysis();
        return count == analysis.emittedRecordCount() && counts.equals(analysis.sourceCounts())
                && analysis.providers().equals(java.util.List.of(new ProviderSummary(
                        providerKind, providerEnd.terminal(), providerEnd.reason())));
    }

    long count() { return count; }
    LayoutTokenStore.Problem layoutProblem() { return layoutProblem; }
    boolean protocolRejected() { return protocolRejected; }
    boolean downstreamFailed() { return downstreamFailed; }

    private static final class RawFactState {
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
        final List<KernelRecord.CandidateRef> recoveryCandidates = new ArrayList<>();
        long layoutCandidates;
        boolean layoutConflict;
    }

    private RawFactState[] newRawFactStates() {
        return java.util.stream.IntStream.range(0, request.queries().size())
                .mapToObj(ignored -> new RawFactState()).toArray(RawFactState[]::new);
    }

    private static final class LayoutFrame {
        final LayoutShape shape;
        int children;
        boolean memberPending;
        LayoutFrame(LayoutShape shape) { this.shape = shape; }
    }

    private void layoutToken(KernelRecord.CandidateRef ref, KernelRecord record) {
        if (!ref.equals(activeLayout)) throw bad();
        layouts.token(record);
    }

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
        return new EvidenceMethod(kind, ProviderProbeCatalog.family(kind), new StableCode(recipe),
                java.util.Set.of(query.factKind()));
    }

    private void acceptRawCandidate(KernelRecord.ScalarCandidate candidate) {
        int ordinal = candidate.candidate().factOrdinal();
        if (request.queries().get(ordinal) instanceof FactQuery.StructLayout) throw bad();
        RawFactState state = rawFacts[ordinal];
        RawFactState[] sourceStates = rawSourceFacts.get(candidate.candidate().source());
        if (sourceStates == null || candidate.candidate().probeOrdinal() != 0
                || candidate.candidate().candidateOrdinal() != sourceStates[ordinal].nextCandidate
                || !candidate.method().equals(evidenceMethod(request.queries().get(ordinal), ProviderKind.BTF))
                || sourceStates[ordinal].probeState != null)
            throw bad();
        FactQuery<?> query = request.queries().get(ordinal);
        boolean valueMatches = query instanceof FactQuery.MemberOffset
                ? candidate.value() instanceof FactValue.OffsetValue offset
                    && offset.offsetBase() == OffsetBase.STRUCT_MEMBER
                : query instanceof FactQuery.TypeSize
                    ? candidate.value() instanceof FactValue.OffsetValue offset
                        && offset.offsetBase() == OffsetBase.TYPE_SIZE
                    : candidate.value() instanceof FactValue.SignedValue;
        if (!valueMatches) {
            state.expectedInvalidCount = Math.addExact(state.expectedInvalidCount, 1);
            state.nextCandidate = Math.addExact(state.nextCandidate, 1);
            sourceStates[ordinal].expectedInvalidCount = Math.addExact(
                    sourceStates[ordinal].expectedInvalidCount, 1);
            sourceStates[ordinal].nextCandidate = Math.addExact(sourceStates[ordinal].nextCandidate, 1);
            return;
        }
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
        state.authoritative = true;
        local.authoritative = true;
    }

    private boolean rawValueMatches(FactQuery<?> query, FactValue value) {
        return query instanceof FactQuery.MemberOffset
                ? value instanceof FactValue.OffsetValue offset && offset.offsetBase() == OffsetBase.STRUCT_MEMBER
                : query instanceof FactQuery.TypeSize
                    ? value instanceof FactValue.OffsetValue offset && offset.offsetBase() == OffsetBase.TYPE_SIZE
                    : query instanceof FactQuery.StructLayout ? value instanceof FactValue.StructLayoutValue
                    : value instanceof FactValue.SignedValue;
    }

    private void acceptRawValue(RawFactState state, FactValue value, KernelRecord.CandidateRef ref) {
        if (state.first == null) state.first = value;
        else if (!state.first.equals(value) && state.second == null) state.second = value;
        if (state.winner == null || compare(ref, state.winner) < 0) state.winner = ref;
    }

    private void acceptRawProbeState(KernelRecord.SourceProbeState probe) {
        RawFactState[] sourceStates = rawSourceFacts.get(probe.source());
        if (sourceStates == null || probe.probeOrdinal() != 0
                || !probe.method().equals(evidenceMethod(request.queries().get(probe.factOrdinal()), ProviderKind.BTF))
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

    private ProviderTerminalState rawTerminal() {
        if (sources.isEmpty()) throw bad();
        if (sources.values().stream().anyMatch(source -> source == SourceState.BTF_AMBIGUOUS
                || source == SourceState.SOURCE_CORRUPT
                || source == SourceState.LIMIT_EXCEEDED)) return ProviderTerminalState.FAILED;
        if (sources.values().stream().anyMatch(source -> source == SourceState.READ_FAILED
                || source == SourceState.DENIED || source == SourceState.EMPTY
                || source == SourceState.NOT_OPENED)) return ProviderTerminalState.NOT_APPLICABLE;
        if (sources.values().stream().anyMatch(source -> source == SourceState.READY
                || source == SourceState.PARTIAL || source == SourceState.TARGET_MISMATCH
                || source == SourceState.BTF_CORRUPT))
            return java.util.Arrays.stream(rawFacts).anyMatch(state -> state.failed)
                    ? ProviderTerminalState.FAILED : ProviderTerminalState.COMPLETED;
        return ProviderTerminalState.NOT_APPLICABLE;
    }

    private boolean rawSourcesReady() {
        return sources.values().stream().anyMatch(source -> source == SourceState.READY
                || source == SourceState.PARTIAL)
                && sources.values().stream().noneMatch(source -> source == SourceState.READ_FAILED
                || source == SourceState.DENIED || source == SourceState.EMPTY
                || source == SourceState.NOT_OPENED);
    }

    private void checkRawSourceEnd(KernelRecord.SourceRef source) {
        RawFactState[] states = rawSourceFacts.get(source);
        if (states == null) throw bad();
        for (int ordinal = 0; ordinal < states.length; ordinal++) {
            RawFactState state = states[ordinal];
            boolean layout = request.queries().get(ordinal) instanceof FactQuery.StructLayout;
            if (state.failed) continue;
            if (layout ? state.layoutCandidates == 0 && state.probeState == null
                    : state.first == null && state.probeState == null
                        && state.recoveryCandidates.isEmpty()) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.UNAVAILABLE && !state.partial) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.MISS
                    && (layout ? state.layoutCandidates != 0 : state.first != null)) throw bad();
            if (state.probeState == KernelRecord.SourceProbeState.State.MISS) {
                RawFactState aggregate = rawFacts[ordinal];
                if (layout ? aggregate.layoutCandidates == 0 : aggregate.first == null)
                    aggregate.probeState = KernelRecord.SourceProbeState.State.MISS;
            }
        }
    }

    private boolean rawSourceState(SourceState state) {
        return state == SourceState.READY || state == SourceState.PARTIAL || state == SourceState.BTF_CORRUPT
                || state == SourceState.BTF_AMBIGUOUS || state == SourceState.SOURCE_CORRUPT
                || state == SourceState.TARGET_MISMATCH || state == SourceState.LIMIT_EXCEEDED
                || state == SourceState.BTF_ABSENT || state == SourceState.FORMAT_UNSUPPORTED
                || state == SourceState.EMPTY || state == SourceState.READ_FAILED
                || state == SourceState.DENIED || state == SourceState.NOT_OPENED;
    }

    private boolean formatMatchesDirectBtf(DetectedFormat format) {
        return switch (directBtfKind) {
            case RAW_BTF, SYSFS_BTF_VMLINUX -> format == DetectedFormat.RAW_BTF;
            case ANDROID_BOOT -> format == DetectedFormat.ANDROID_BOOT;
            case ARM64_IMAGE -> format == DetectedFormat.ARM64_IMAGE
                    || format == DetectedFormat.GZIP || format == DetectedFormat.LZ4_LEGACY;
            case ELF_VMLINUX -> format == DetectedFormat.ELF;
            default -> false;
        };
    }

    private void checkRawFactEnd(KernelRecord.FactEnd end) {
        RawFactState state = rawFacts[end.factOrdinal()];
        boolean ready = rawSourcesReady();
        if (request.queries().get(end.factOrdinal()) instanceof FactQuery.StructLayout) {
            checkLayoutFactEnd(end, state, ready);
            return;
        }
        if (ready && !state.failed
                && state.invalidCount != state.expectedInvalidCount) throw bad();
        if (ready && !state.failed && !state.partial && state.first == null && state.probeState == null
                && state.recoveryCandidates.isEmpty())
            throw bad();
        if (state.partial && !state.authoritative && !(end instanceof KernelRecord.FactEnd.Partial)) throw bad();
        if (state.partial && !state.authoritative && end instanceof KernelRecord.FactEnd.Partial) {
            if (!((KernelRecord.FactEnd.Partial) end).unresolvedRecoveryCandidates().equals(state.recoveryCandidates))
                throw bad();
            return;
        }
        if (ready && state.probeState == KernelRecord.SourceProbeState.State.UNAVAILABLE)
            throw bad();
        if (!ready && state.probeState == KernelRecord.SourceProbeState.State.MISS)
            throw bad();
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

    private void checkLayoutFactEnd(KernelRecord.FactEnd end, RawFactState state,
            boolean ready) {
        if (ready && !state.failed && state.layoutCandidates == 0 && state.probeState == null)
            throw bad();
        if (state.partial && !state.authoritative && state.layoutCandidates == 0
                && !(end instanceof KernelRecord.FactEnd.Partial)) throw bad();
        if (state.partial && !state.authoritative && state.layoutCandidates == 0
                && end instanceof KernelRecord.FactEnd.Partial) return;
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

    private boolean rawPolicy(int ordinal) {
        FactQuery<?> query = request.queries().get(ordinal);
        VerificationPolicy policy = query instanceof FactQuery.MemberOffset member ? member.verification()
                : query instanceof FactQuery.TypeSize size ? size.verification()
                : query instanceof FactQuery.EnumValue value ? value.verification()
                : ((FactQuery.StructLayout) query).verification();
        return policy instanceof VerificationPolicy.RequireIndependentFamilies family
                && family.minimum() <= 1;
    }

    private int compare(KernelRecord.CandidateRef a, KernelRecord.CandidateRef b) {
        int source = Integer.compare(a.source().sourceOrdinal(), b.source().sourceOrdinal());
        if (source != 0) return source;
        int probe = Integer.compare(a.probeOrdinal(), b.probeOrdinal());
        return probe != 0 ? probe : Long.compare(a.candidateOrdinal(), b.candidateOrdinal());
    }

    private IllegalStateException bad() {
        failed = true;
        return new IllegalStateException("Invalid kernel record sequence");
    }

    @Override public void close() {
        if (layouts != null) layouts.close();
    }
}
