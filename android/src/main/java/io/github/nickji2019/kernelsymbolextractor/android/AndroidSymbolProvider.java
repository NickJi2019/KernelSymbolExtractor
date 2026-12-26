package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;

/**
 * Queries one caller-declared symbol source per blocking call.
 */
public final class AndroidSymbolProvider implements KernelEvidenceProvider<KernelResource> {
    private final KernelEvidenceProvider<KernelResource> delegate = KernelExtractors.symbols();

    @Override
    public ProviderKind kind() {
        return delegate.kind();
    }

    @Override
    public boolean supports(FactQuery<?> query, KernelResource input) {
        return delegate.supports(query, input);
    }

    @Override
    public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, KernelResource input) {
        return delegate.extract(request, input);
    }
}
