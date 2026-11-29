package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import java.util.List;

/** One direct provider report, with its raw observations retained for stateless merge. */
public final class ProviderFactReport implements FactReport {
    private final AnalysisRequest request;
    private final ProviderExtractionReport direct;
    private final RecognitionReport projected;
    private final FactReportProjection facts;

    public ProviderFactReport(AnalysisRequest request, ProviderExtractionReport direct) {
        this.request = ModelSupport.require(request, "request");
        this.direct = ModelSupport.require(direct, "direct");
        if (!direct.request().equals(AnalysisRequestAdapter.toLegacy(request))) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "request");
        this.projected = new RecognitionReport(AnalysisRequestAdapter.toLegacy(request), direct.producer(),
                List.of(new ProviderAttempt.Completed(0, direct.provider())));
        this.facts = new FactReportProjection(request, projected);
    }

    public ProviderExtractionReport direct() { return direct; }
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
