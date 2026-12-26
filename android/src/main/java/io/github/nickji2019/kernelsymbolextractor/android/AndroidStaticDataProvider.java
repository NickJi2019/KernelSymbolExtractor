package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput;

/**
 * Reads caller-selected static Image words in one blocking provider call.
 */
public final class AndroidStaticDataProvider implements KernelEvidenceProvider<StaticDataInput> {
    @Override
    public ProviderKind kind() {
        return ProviderKind.STATIC_DATA;
    }

    @Override
    public boolean supports(FactQuery<?> query, StaticDataInput input) {
        return KernelExtractors.staticData().supports(query, input);
    }

    @Override
    public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, StaticDataInput input) {
        return KernelExtractors.staticData().extract(request, input);
    }
}
