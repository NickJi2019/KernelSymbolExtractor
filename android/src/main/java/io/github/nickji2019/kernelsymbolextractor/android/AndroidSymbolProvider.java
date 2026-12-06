package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.SymbolInput;

/** Queries one caller-declared symbol source per blocking call. */
public final class AndroidSymbolProvider implements KernelEvidenceProvider<SymbolInput> {
    private final KernelEvidenceProvider<SymbolInput> delegate = KernelExtractors.symbols();

    @Override public ProviderKind kind() { return delegate.kind(); }
    @Override public boolean supports(FactQuery<?> query, SymbolInput input) {
        return delegate.supports(query, input);
    }
    @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, SymbolInput input) {
        return delegate.extract(request, input);
    }
}
