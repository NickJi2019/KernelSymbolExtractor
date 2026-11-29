package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Typed view of one completed BTF provider invocation. */
public final class BtfReport implements ProviderExtractionReport, MemberOffsetResults {
    private final ExtractionRequestSet request;
    private final ExtractorBuildIdentity producer;
    private final ProviderReport provider;
    private final ProviderCandidateCache candidates;

    public BtfReport(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            ProviderReport provider) {
        ProviderReportQueries.validate(request, producer, provider, ProviderKind.BTF);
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
        return other instanceof BtfReport that && request.equals(that.request)
                && producer.equals(that.producer) && provider.equals(that.provider);
    }
    @Override public int hashCode() { return java.util.Objects.hash(request, producer, provider); }
    @Override public String toString() {
        return "BtfReport[request=" + request + ", producer=" + producer + ", provider=" + provider + "]";
    }

    @Override public ProbeLookup<FactValue.OffsetValue> memberOffset(String type, List<String> path) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.BtfMemberOffset(type, path), FactValue.OffsetValue.class);
    }
    public ProbeLookup<FactValue.OffsetValue> typeSize(String type) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.BtfTypeSize(type), FactValue.OffsetValue.class);
    }
    public ProbeLookup<FactValue.SignedValue> enumValue(String type, String member) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.BtfEnumValue(type, member), FactValue.SignedValue.class);
    }
    public ProbeLookup<FactValue.StructLayoutValue> layoutOf(String type) {
        return ProviderReportQueries.lookup(request, provider,
                new ProbeSpec.BtfStructLayout(type), FactValue.StructLayoutValue.class);
    }
}
