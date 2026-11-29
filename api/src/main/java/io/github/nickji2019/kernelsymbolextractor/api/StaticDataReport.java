package io.github.nickji2019.kernelsymbolextractor.api;

/** Typed view of one completed static Image data query. */
public final class StaticDataReport implements ProviderExtractionReport {
    private final ExtractionRequestSet request;
    private final ExtractorBuildIdentity producer;
    private final ProviderReport provider;
    private final ProviderCandidateCache candidates;

    public StaticDataReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            ProviderReport provider) {
        ProviderReportQueries.validate(request, producer, provider, ProviderKind.STATIC_DATA);
        this.request = request;
        this.producer = producer;
        this.provider = provider;
        this.candidates = new ProviderCandidateCache(request, provider);
    }

    @Override public ExtractionRequestSet request() { return request; }
    @Override public ExtractorBuildIdentity producer() { return producer; }
    @Override public ProviderReport provider() { return provider; }
    @Override public FactLookup<FactValue> fact(String key) { return candidates.fact(key); }

    @Override public boolean equals(Object other) {
        return other instanceof StaticDataReport that && request.equals(that.request)
                && producer.equals(that.producer) && provider.equals(that.provider);
    }
    @Override public int hashCode() { return java.util.Objects.hash(request, producer, provider); }
    @Override public String toString() {
        return "StaticDataReport[request=" + request + ", producer=" + producer + ", provider=" + provider + "]";
    }

    public ProbeLookup<FactValue.InitializedObjectValue> initializedObject(String symbol, String type) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.InitializedObject(symbol, type), FactValue.InitializedObjectValue.class);
    }
}
