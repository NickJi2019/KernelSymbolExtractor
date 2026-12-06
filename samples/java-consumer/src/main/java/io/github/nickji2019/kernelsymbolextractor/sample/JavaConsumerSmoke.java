package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.nio.ByteBuffer;
import java.util.List;

/** Compiled only against staged public Maven artifacts. */
public final class JavaConsumerSmoke {
    private JavaConsumerSmoke() {}

    public static void main(String[] args) {
        if (!verifyExternalProviderAnalyzerContract())
            throw new IllegalStateException("external provider analyzer contract failed");
    }

    public static ExtractionOutcome<ProviderFactReport> extractBtf(
            KernelEvidenceProvider<BtfInput> provider, AnalysisRequest request, BtfInput input) {
        return provider.extract(request, input);
    }

    public static ExtractionOutcome<ProviderFactReport> extractSymbols(
            KernelEvidenceProvider<SymbolInput> provider,
            AnalysisRequest request, SymbolInput input) {
        return provider.extract(request, input);
    }

    public static BtfMaterial constructMaterial() {
        return new BtfMaterial(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE, SourceState.READY, new StableCode("btf.ready"),
                UInt64.fromBits(1), List.of(), BtfData.copyOf(ByteBuffer.wrap(new byte[] {1})));
    }

    public static ProviderFactReport constructReport() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "cred");
        AnalysisRequest request = AnalysisRequest.of(query);
        ProviderAttempt attempt = providerAttempt();
        FactResult<FactValue.OffsetValue> result = new FactResult<>(FactState.NO_CANDIDATE,
                true, List.of(), List.of(new FactAttempt.FromProvider(query, attempt,
                        FactAttempt.State.MISS, new StableCode("btf.absent"))), List.of());
        return new ProviderFactReport(request, producerIdentity(), ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)), List.of(), attempt);
    }

    public static <T extends FactValue> FactResult<T> typedFact(FactReport report, FactQuery<T> query) {
        return report.result(query);
    }

    public static FactResult<FactValue.OffsetValue> memberOffset(
            FactReport report, String type, List<String> memberPath) {
        return report.result(FactQuery.memberOffset(type, memberPath,
                new VerificationPolicy.RequireIndependentFamilies(1)));
    }

    public static KernelEvidenceProvider<BtfInput> btfFromJvm() {
        return KernelExtractors.btf();
    }

    public static KernelEvidenceProvider<SymbolInput> symbolsFromJvm() {
        return KernelExtractors.symbols();
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbolRecords(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelExtractors.scanSymbols(input, selection, sink);
    }

    public static AnalysisRequest initializedObjectRequest() {
        return AnalysisRequest.of(FactQuery.initializedObject("init_cred", "cred"));
    }

    /** Exercises declared external facts and fail-closed rejection through the public analyzer. */
    public static boolean verifyExternalProviderAnalyzerContract() {
        FactQuery.TypeSize declared = FactQuery.typeSize("task_struct");
        AnalysisRequest positiveRequest = AnalysisRequest.of(declared);
        KernelEvidenceProvider<String> positiveProvider = externalProvider(declared, false);
        ExtractionOutcome<CombinedFactReport> positive = KernelExtractors.analyzer().analyze(
                positiveRequest, List.of(), List.of(new ProviderCall<>(positiveProvider, "typed")));
        if (!(positive instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
            throw new IllegalStateException("declared candidate outcome: " + describe(positive));
        FactResult<FactValue.OffsetValue> positiveResult = completed.report().result(declared);
        if (!positiveResult.usable() || positiveResult.candidates().isEmpty()
                || ((FactValue.OffsetValue) positiveResult.candidates().get(0).value())
                        .value().toBits() != 24L)
            throw new IllegalStateException("declared candidate result: " + positiveResult.state()
                    + ", complete=" + positiveResult.complete() + ", candidates="
                    + positiveResult.candidates().size());

        FactQuery.TypeSize undeclared = FactQuery.typeSize("cred");
        AnalysisRequest negativeRequest = AnalysisRequest.of(declared, undeclared);
        KernelEvidenceProvider<String> negativeProvider = externalProvider(declared, true);
        ExtractionOutcome<CombinedFactReport> negative = KernelExtractors.analyzer().analyze(
                negativeRequest, List.of(), List.of(new ProviderCall<>(negativeProvider, "typed")));
        if (!(negative instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected)
                || rejected.stage() != RejectionStage.REQUEST_VALIDATION
                || !"provider.report_capability_mismatch".equals(rejected.failure().detailCode().value()))
            throw new IllegalStateException("undeclared candidate outcome: " + describe(negative));
        return true;
    }

    private static String describe(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return "Rejected " + rejected.stage() + " " + rejected.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return "Failed " + failed.stage() + " " + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled)
            return "Cancelled " + cancelled.reason();
        return outcome.getClass().getSimpleName();
    }

    private static KernelEvidenceProvider<String> externalProvider(
            FactQuery.TypeSize declared, boolean emitUndeclaredCandidate) {
        ExtractorBuildIdentity producer = producerIdentity();
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> requested, String input) {
                return "typed".equals(input) && declared.equals(requested);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, String input) {
                if (!"typed".equals(input)) return new ExtractionOutcome.Rejected<>(
                        RejectionStage.REQUEST_VALIDATION, new ExtractionFailure(
                                new StableCode("request.invalid"), new StableCode("request.mismatch")));
                ProviderAttempt provider = new ProviderAttempt(kind(), ProviderTerminalState.COMPLETED,
                        new StableCode("external.completed"), producer, List.of());
                SourceAttempt source = new SourceAttempt(declared.scope(), SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF, SourceState.READY, new StableCode("external.ready"),
                        UInt64.fromBits(1), provider);
                java.util.ArrayList<FactEntry<?>> entries = new java.util.ArrayList<>();
                AnalysisRequest returnedRequest = emitUndeclaredCandidate
                        ? AnalysisRequest.of(declared, FactQuery.typeSize("cred")) : request;
                for (FactQuery<?> query : returnedRequest.queries()) {
                    boolean emit = declared.equals(query) || emitUndeclaredCandidate;
                    entries.add(emit ? externalCandidate(query, source)
                            : externalUnsupported(query));
                }
                ProviderFactReport report = new ProviderFactReport(returnedRequest, producer, kind(), entries,
                        List.of(source), provider);
                return new ExtractionOutcome.Completed<>(report);
            }
        };
    }

    private static <T extends FactValue> FactEntry<T> externalCandidate(
            FactQuery<T> query, SourceAttempt source) {
        FactValue value = new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE);
        T typed = query.valueClass().cast(value);
        CandidateEvidence evidence = new CandidateEvidence(query.factKind(),
                EvidenceMethod.forQuery(ProviderKind.BTF, query), source,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(0), UInt64.fromBits(1)), List.of());
        ValueCandidate<T> candidate = new ValueCandidate<>(typed, VerificationLevel.SINGLE_SOURCE,
                true, List.of(evidence));
        FactResult<T> result = new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    private static <T extends FactValue> FactEntry<T> externalUnsupported(FactQuery<T> query) {
        return new FactEntry<>(query, new FactResult<>(FactState.UNSUPPORTED, false,
                List.of(), List.of(), List.of()));
    }

    private static ExtractorBuildIdentity producerIdentity() {
        FactQuery.SymbolLookup identityQuery = FactQuery.symbol("build_identity_probe",
                AddressSpace.STATIC_VIRTUAL, SymbolFilter.any(),
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(identityQuery);
        ArtifactSource emptySource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 0; }
            @Override public ByteChunk readFully(long offset, int length) {
                throw new IllegalArgumentException("empty identity source");
            }
            @Override public void close() {}
        };
        ExtractionOutcome<ProviderFactReport> outcome = KernelExtractors.symbols().extract(
                request, new SymbolInput.SystemMap(emptySource));
        if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed)
            return completed.report().producer();
        throw new IllegalStateException("unable to obtain provider build identity: " + describe(outcome));
    }

    private static ProviderAttempt providerAttempt() {
        return new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.NOT_APPLICABLE,
                new StableCode("provider.no_candidate"), producerIdentity(), List.of());
    }
}
