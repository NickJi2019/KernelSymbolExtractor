package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.KernelResource;

/** Queries one caller-declared symbol source per blocking call. */
public final class AndroidSymbolProvider implements KernelEvidenceProvider<KernelResource> {
    private final KernelEvidenceProvider<KernelResource> delegate = KernelExtractors.symbols();

    @Override public ProviderKind kind() { return delegate.kind(); }
    @Override public boolean supports(FactQuery<?> query, KernelResource input) {
        return delegate.supports(query, input);
    }
    @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, KernelResource input) {
        return delegate.extract(request, input);
    }
}
