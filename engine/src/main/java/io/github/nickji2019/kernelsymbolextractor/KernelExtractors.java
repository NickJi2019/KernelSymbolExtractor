package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.IdentityHashMap;
import java.util.List;

/** Built-in pure JVM providers and stateless report combination. */
public final class KernelExtractors {
    private KernelExtractors() {}

    public static KernelAnalyzer analyzer() { return new KernelAnalyzer(); }

    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        return KernelScan.scan(request, call, sink);
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanSymbols(input, selection, sink);
    }

    public static KernelStreamingProvider<BtfInput> btf() {
        return new KernelStreamingProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, BtfInput input) {
                if (request == null || input == null)
                    return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                            new ExtractionFailure(new StableCode("request.invalid"),
                                    new StableCode("btf.input_invalid")));
                if (input instanceof BtfInput.Raw raw)
                    return direct(request, EngineBridge.extractRawBtf(
                            request == null ? null : AnalysisRequestAdapter.toLegacy(request), raw));
                if (!(input instanceof BtfInput.Materials materials))
                    return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                            new ExtractionFailure(new StableCode("request.invalid"),
                                    new StableCode("btf.input_invalid")));
                return direct(request, EngineBridge.extractBtf(
                        request == null ? null : AnalysisRequestAdapter.toLegacy(request), materials.values()));
            }
            @Override public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, BtfInput input, KernelRecordSink sink) {
                if (input instanceof BtfInput.Raw raw) return EngineBridge.scanRawBtf(request, raw, sink);
                return KernelScan.scanEagerBtf(request, input, sink);
            }
        };
    }

    public static KernelEvidenceProvider<SymbolInput> symbols() {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                return direct(request, EngineBridge.extractSymbols(
                        request == null ? null : AnalysisRequestAdapter.toLegacy(request), input));
            }
        };
    }

    public static KernelEvidenceProvider<StaticDataInput> staticData() {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, StaticDataInput input) {
                return direct(request, EngineBridge.extractStaticData(
                        request == null ? null : AnalysisRequestAdapter.toLegacy(request), input));
            }
        };
    }

    public static ExtractionOutcome<CombinedFactReport> merge(
            AnalysisRequest request, List<ProviderFactReport> reports) {
        if (request == null || reports == null || reports.isEmpty()) return rejected("request.invalid");
        List<ProviderFactReport> owned;
        try { owned = List.copyOf(reports); }
        catch (RuntimeException malformed) { return rejected("request.invalid"); }
        IdentityHashMap<ProviderFactReport, Boolean> seen = new IdentityHashMap<>();
        IdentityHashMap<ProviderExtractionReport, Boolean> seenDirect = new IdentityHashMap<>();
        IdentityHashMap<ProviderReport, Boolean> seenAttempts = new IdentityHashMap<>();
        for (ProviderFactReport report : owned) {
            if (seen.put(report, true) != null || seenDirect.put(report.direct(), true) != null
                    || seenAttempts.put(report.direct().provider(), true) != null)
                return rejected("report.duplicate");
            if (!request.equals(report.request())) return rejected("request.mismatch");
            if (!owned.get(0).producer().equals(report.producer())) return rejected("producer.mismatch");
        }
        List<ProviderExtractionReport> direct = owned.stream().map(ProviderFactReport::direct).toList();
        try {
            List<ProviderAttempt> attempts = java.util.stream.IntStream.range(0, direct.size())
                    .mapToObj(index -> (ProviderAttempt) new ProviderAttempt.Completed(
                            index, direct.get(index).provider())).toList();
            return new ExtractionOutcome.Completed<>(new CombinedFactReport(
                    request, direct.get(0).producer(), attempts));
        } catch (RuntimeException invalid) {
            return rejected("report.invalid");
        }
    }

    private static <R extends ProviderExtractionReport> ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request, ExtractionOutcome<R> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<R> completed) {
            try { return new ExtractionOutcome.Completed<>(new ProviderFactReport(request, completed.report())); }
            catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(FailureStage.RECONCILIATION,
                        new ExtractionFailure(new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<R> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<R> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(((ExtractionOutcome.Cancelled<R>) outcome).reason());
    }

    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }
}
