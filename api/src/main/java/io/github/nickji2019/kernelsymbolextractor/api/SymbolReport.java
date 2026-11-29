package io.github.nickji2019.kernelsymbolextractor.api;

/** Typed view of one completed symbol provider invocation. */
public final class SymbolReport implements ProviderExtractionReport {
    private final ExtractionRequestSet request;
    private final ExtractorBuildIdentity producer;
    private final ProviderReport provider;
    private final ProviderCandidateCache candidates;

    public SymbolReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            ProviderReport provider) {
        ProviderReportQueries.validate(request, producer, provider, ProviderKind.SYMBOL);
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
        return other instanceof SymbolReport that && request.equals(that.request)
                && producer.equals(that.producer) && provider.equals(that.provider);
    }
    @Override public int hashCode() { return java.util.Objects.hash(request, producer, provider); }
    @Override public String toString() {
        return "SymbolReport[request=" + request + ", producer=" + producer + ", provider=" + provider + "]";
    }

    public ProbeLookup<FactValue.AddressValue> addressOf(String name, AddressSpace space) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.SymbolAddress(name, space), FactValue.AddressValue.class);
    }
}
