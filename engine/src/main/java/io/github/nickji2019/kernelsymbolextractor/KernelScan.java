package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.btf.LayoutTokenStore;
import java.util.EnumMap;
import java.util.List;

/** Synchronous record delivery for one direct provider call. */
public final class KernelScan {
    private KernelScan() {}

    /** Same-version bridge for explicitly selected BTF container scans. */
    @InternalEngineApi
    public static ExtractionOutcome<AnalysisSummary> scanBtfSourceInternal(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink) {
        return scanBtfSource(request, source, kind, target, sink,
                LayoutTokenStore.Faults.NONE, LayoutTokenStore.Faults.NONE);
    }

    static ExtractionOutcome<AnalysisSummary> scanBtfSourceForTest(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink, LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        return scanBtfSource(request, source, kind, target, sink, providerFaults, validatorFaults);
    }

    private static ExtractionOutcome<AnalysisSummary> scanBtfSource(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink, LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        if (request == null || source == null || kind == null || target == null || sink == null
                || (kind != SourceKind.SYSFS_BTF_VMLINUX && kind != SourceKind.ANDROID_BOOT
                && kind != SourceKind.ARM64_IMAGE && kind != SourceKind.ELF_VMLINUX))
            return rejected("request.invalid");
        if (request.queries().stream().anyMatch(query -> !(query instanceof FactQuery.MemberOffset)
                && !(query instanceof FactQuery.TypeSize) && !(query instanceof FactQuery.EnumValue)
                && !(query instanceof FactQuery.StructLayout)))
            return rejected("btf.stream_scalar_only");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(request, sink, kind, validatorFaults);
        ExtractionOutcome<AnalysisSummary> result;
        try {
            ExtractionOutcome<AnalysisSummary> outcome =
                    EngineBridge.scanBtfSourceWithLayoutFaults(request, source, kind, target,
                            checked, providerFaults);
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary> && checked.count() != 0)
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else result = outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            else if (invalid instanceof LayoutTokenStore.Problem problem)
                result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                        problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
            else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
        if (checked.layoutProblem() != null && !cleanupFailure(result)) {
            LayoutTokenStore.Problem problem = checked.layoutProblem();
            result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                    problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
        }
        try { checked.close(); }
        catch (LayoutTokenStore.Problem cleanup) {
            return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
        }
        return result;
    }

    /** Same-version Android bridge; the public consumer entry is AndroidKernelExtractors.scanCode. */
    @InternalEngineApi
    public static ExtractionOutcome<CodeScanSummary> scanCodeInternal(CodeInput input,
            CodeRange range, KernelRecordSink sink, Aarch64Decoder.Factory factory) {
        if (input == null || range == null || sink == null || factory == null)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"), new StableCode("code.null")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        UInt64 mapping = input instanceof CodeInput.AndroidBoot boot
                ? boot.textImageOffset() : ((CodeInput.Arm64Image) input).textImageOffset();
        RecordProtocolSink checked = new RecordProtocolSink(range, mapping, sink);
        try {
            ExtractionOutcome<CodeScanSummary> outcome =
                    EngineBridge.scanCode(input, range, factory, checked);
            if (outcome instanceof ExtractionOutcome.Completed<CodeScanSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Rejected<CodeScanSummary>
                    && checked.count() != 0)
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        if (input == null || selection == null || sink == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(sink);
        try {
            ExtractionOutcome<AnalysisSummary> outcome = EngineBridge.scanSymbols(input, selection, checked);
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
    }

    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        if (request == null || call == null || sink == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checkedSink = new RecordProtocolSink(request, sink,
                call.input() instanceof BtfInput.Raw);
        if (call.provider() instanceof KernelStreamingProvider<?> streaming) {
            @SuppressWarnings("unchecked") KernelStreamingProvider<I> typed = (KernelStreamingProvider<I>) streaming;
            ExtractionOutcome<AnalysisSummary> result;
            try {
                ExtractionOutcome<AnalysisSummary> outcome = typed.scan(request, call.input(), checkedSink);
                if (outcome == null) result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                        && !checkedSink.valid(completed.report()))
                    result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary>
                        && checkedSink.count() != 0)
                    result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else result = outcome;
            }
            catch (RuntimeException invalid) {
                if (Thread.currentThread().isInterrupted())
                    result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                else if (invalid instanceof LayoutTokenStore.Problem problem)
                    result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                            problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
                else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
            }
            if (checkedSink.layoutProblem() != null && !cleanupFailure(result)) {
                LayoutTokenStore.Problem problem = checkedSink.layoutProblem();
                result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                        problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
            }
            try { checkedSink.close(); }
            catch (LayoutTokenStore.Problem cleanup) {
                return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            }
            return result;
        }
        ExtractionOutcome<ProviderFactReport> extracted;
        try { extracted = call.extract(request); }
        catch (RuntimeException invalid) { return failed(FailureStage.COORDINATION, "scan.provider_failed"); }
        if (extracted == null) return failed(FailureStage.COORDINATION, "scan.provider_failed");
        if (extracted instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (extracted instanceof ExtractionOutcome.Failed<ProviderFactReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        if (extracted instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled)
            return new ExtractionOutcome.Cancelled<>(cancelled.reason());

        ProviderFactReport report = ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
        if (!request.equals(report.request()) || call.kind() != report.kind())
            return failed(FailureStage.RECONCILIATION, "scan.report_invalid");
        try {
            Emitter emitter = new Emitter(checkedSink, request);
            emitter.send(new KernelRecord.ProviderBegin(0, call.kind()));
            for (SourceAttempt source : report.sources()) emitter.sourceBegin(source);
            emitter.candidates(report);
            for (SourceAttempt source : report.sources()) emitter.sourceEnd(source);
            ProviderAttempt provider = report.attempts().get(0);
            emitter.send(new KernelRecord.ProviderEnd(0, provider.terminal(), provider.reason()));
            emitter.facts(report);
            EnumMap<SourceState, Long> counts = new EnumMap<>(SourceState.class);
            for (SourceAttempt source : report.sources()) counts.merge(source.state(), 1L, Long::sum);
            AnalysisSummary summary = new AnalysisSummary(report.producer(),
                    List.of(new ProviderSummary(provider.kind(), provider.terminal(), provider.reason())),
                    counts, emitter.count, false);
            if (!checkedSink.valid(summary))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return new ExtractionOutcome.Completed<>(summary);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (Exception sinkFailure) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.sink_failed");
        }
    }

    static ExtractionOutcome<AnalysisSummary> scanEagerBtf(
            AnalysisRequest request, BtfInput input, KernelRecordSink sink) {
        KernelEvidenceProvider<BtfInput> eager = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, BtfInput selected) {
                return KernelExtractors.btf().supports(query, selected);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest requested, BtfInput selected) {
                return KernelExtractors.btf().extract(requested, selected);
            }
        };
        return scan(request, new ProviderCall<>(eager, input), sink);
    }

    private static final class Emitter {
        private final KernelRecordSink sink;
        private final AnalysisRequest request;
        private final List<FactRequirement> requirements;
        private final java.util.IdentityHashMap<SourceAttempt, Integer> sourceOrdinals = new java.util.IdentityHashMap<>();
        long count;

        Emitter(KernelRecordSink sink, AnalysisRequest request) {
            this.sink = sink;
            this.request = request;
            this.requirements = AnalysisRequestAdapter.toLegacy(request).facts();
        }

        void send(KernelRecord record) throws Exception {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            sink.accept(record);
            count = Math.addExact(count, 1);
        }

        void sourceBegin(SourceAttempt source) throws Exception {
            sourceOrdinals.computeIfAbsent(source, ignored -> sourceOrdinals.size());
            send(new KernelRecord.SourceBegin(new KernelRecord.SourceRef(0,
                    sourceOrdinals.get(source)), source.sourceKind()));
        }

        void sourceEnd(SourceAttempt source) throws Exception {
            send(new KernelRecord.SourceEnd(new KernelRecord.SourceRef(0,
                    sourceOrdinals.get(source)), source.detectedFormat(), source.state(),
                    source.sourceByteCount(), List.of(), source.reason()));
        }

        void candidates(ProviderFactReport report) throws Exception {
            for (int factOrdinal = 0; factOrdinal < request.queries().size(); factOrdinal++) {
                FactQuery<?> query = request.queries().get(factOrdinal);
                FactResult<?> result = report.result(castQuery(query));
                java.util.IdentityHashMap<SourceAttempt, Long> ordinals = new java.util.IdentityHashMap<>();
                for (ValueCandidate<?> candidate : result.candidates()) {
                    for (CandidateEvidence evidence : candidate.evidence()) {
                        int probeOrdinal = probeOrdinal(query, evidence);
                        if (probeOrdinal < 0) throw new IllegalStateException("unrequested probe");
                        long candidateOrdinal = ordinals.getOrDefault(evidence.source(), 0L);
                        ordinals.put(evidence.source(), Math.addExact(candidateOrdinal, 1L));
                        KernelRecord.CandidateRef ref = new KernelRecord.CandidateRef(
                                new KernelRecord.SourceRef(0, sourceOrdinals.get(evidence.source())),
                                factOrdinal, probeOrdinal, candidateOrdinal);
                        if (candidate.value() instanceof FactValue.StructLayoutValue
                                || candidate.value() instanceof FactValue.InitializedObjectValue)
                            send(new KernelRecord.FactCandidate(query, evidence.method(), ref,
                                    candidate.value(), evidence.location()));
                        else send(new KernelRecord.ScalarCandidate(query, evidence.method(), ref,
                                candidate.value(), evidence.location()));
                    }
                }
            }
        }

        void facts(ProviderFactReport report) throws Exception {
            for (int ordinal = 0; ordinal < request.queries().size(); ordinal++) {
                FactQuery<?> query = request.queries().get(ordinal);
                FactResult<? extends FactValue> result = report.result(query);
                for (StableCode diagnostic : result.diagnostics())
                    send(new KernelRecord.FactInvalidReason(ordinal, query, diagnostic));
                KernelRecord.FactEnd end;
                if (result.state() == FactState.VALUE) {
                    ValueCandidate<?> candidate = result.candidates().get(0);
                    CandidateEvidence evidence = candidate.evidence().get(0);
                    int probeOrdinal = probeOrdinal(query, evidence);
                    if (probeOrdinal < 0) throw new IllegalStateException("unrequested probe");
                    long candidateOrdinal = candidateOrdinal(result, evidence);
                    end = new KernelRecord.FactEnd.Value(ordinal, query,
                            new KernelRecord.CandidateRef(new KernelRecord.SourceRef(
                                    0, sourceOrdinals.get(evidence.source())), ordinal,
                                    probeOrdinal,
                                    candidateOrdinal), candidate.evidenceLevel(),
                            candidate.policySatisfied());
                } else if (result.state() == FactState.CONFLICT) {
                    end = new KernelRecord.FactEnd.Conflict(ordinal, query);
                } else if (result.state() == FactState.INVALID) {
                    end = new KernelRecord.FactEnd.Invalid(ordinal, query, result.diagnostics().size());
                } else if (result.state() == FactState.FAILED) {
                    end = new KernelRecord.FactEnd.Failed(ordinal, query);
                } else if (result.state() == FactState.UNSUPPORTED) {
                    end = new KernelRecord.FactEnd.Unavailable(ordinal, query);
                } else {
                    end = new KernelRecord.FactEnd.Missing(ordinal, query);
                }
                send(end);
            }
        }

        private int probeOrdinal(FactQuery<?> query, CandidateEvidence evidence) {
            return evidence.method().supports(query) && requirements.get(request.queries().indexOf(query))
                    .probes().size() == 1 ? 0 : -1;
        }

        private long candidateOrdinal(FactResult<?> result, CandidateEvidence target) {
            long ordinal = 0;
            for (ValueCandidate<?> candidate : result.candidates()) for (CandidateEvidence evidence : candidate.evidence()) {
                if (evidence == target) return ordinal;
                if (evidence.source() == target.source()) ordinal = Math.addExact(ordinal, 1L);
            }
            throw new IllegalStateException("candidate evidence missing");
        }

        private static VerificationPolicy verification(FactQuery<?> query) {
            if (query instanceof FactQuery.MemberOffset value) return value.verification();
            if (query instanceof FactQuery.TypeSize value) return value.verification();
            if (query instanceof FactQuery.StructLayout value) return value.verification();
            if (query instanceof FactQuery.EnumValue value) return value.verification();
            if (query instanceof FactQuery.SymbolLookup value) return value.verification();
            if (query instanceof FactQuery.SymbolNeighbor value) return value.verification();
            return ((FactQuery.InitializedObject) query).verification();
        }

        @SuppressWarnings("unchecked")
        private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
            return (FactQuery<T>) query;
        }
    }

    private static ExtractionOutcome.Rejected<AnalysisSummary> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static boolean cleanupFailure(ExtractionOutcome<?> result) {
        return result instanceof ExtractionOutcome.Failed<?> failure
                && failure.stage() == FailureStage.CLEANUP;
    }

    private static <R> ExtractionOutcome.Failed<R> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage,
                new ExtractionFailure(new StableCode("scan.failed"), new StableCode(detail)));
    }
}
