package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;

/** Reads caller-selected static Image words in one blocking provider call. */
public final class AndroidStaticDataProvider implements KernelEvidenceProvider<StaticDataInput> {
    @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
    @Override public boolean supports(FactQuery<?> query, StaticDataInput input) {
        return KernelExtractors.staticData().supports(query, input);
    }
    @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, StaticDataInput input) {
        return KernelExtractors.staticData().extract(request, input);
    }
}
