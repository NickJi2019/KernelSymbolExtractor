package io.github.nickji2019.kernelsymbolextractor.api;

/** A caller-selected provider and its Java input for one blocking analysis. */
public final class ProviderCall<I> {
    private final KernelEvidenceProvider<I> provider;
    private final I input;

    public ProviderCall(KernelEvidenceProvider<I> provider, I input) {
        this.provider = ModelSupport.require(provider, "provider");
        this.input = ModelSupport.require(input, "input");
    }

    public ProviderKind kind() { return provider.kind(); }
    public KernelEvidenceProvider<I> provider() { return provider; }
    public I input() { return input; }
    public boolean supports(FactQuery<?> query) { return provider.supports(query, input); }
    public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request) {
        return provider.extract(request, input);
    }
}
