package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import java.util.List;

/** One completed analyzer or pure merge projection over provider attempts. */
public final class CombinedFactReport implements FactReport {
    private final AnalysisRequest request;
    private final RecognitionReport projected;
    private final FactReportProjection facts;

    public CombinedFactReport(AnalysisRequest request, ExtractorBuildIdentity producer,
            List<ProviderAttempt> attempts) {
        this.request = ModelSupport.require(request, "request");
        this.projected = new RecognitionReport(AnalysisRequestAdapter.toLegacy(request), producer, attempts);
        ObjectDependencyContractValidator.validate(request, projected);
        this.facts = new FactReportProjection(request, projected);
    }

    @Override public AnalysisRequest request() { return request; }
    @Override public ExtractorBuildIdentity producer() { return projected.producer(); }
    @Override public List<ProviderReport> providers() { return projected.providers(); }
    @Override public List<ProviderAttempt> attempts() { return projected.attempts(); }
    @Override public List<SourceAttempt> sources() { return projected.sources(); }
    @Override public <T extends FactValue> FactResult<T> result(FactQuery<T> query) {
        return facts.result(query);
    }
    @Override public FactResult<? extends FactValue> fact(String key) { return facts.fact(key); }
}
