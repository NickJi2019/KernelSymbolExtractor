/*
 * Provides the Android adapter for prepared static-data facts.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput;

/** Reads caller-selected static Image words in one blocking provider call. */
public final class AndroidStaticDataProvider implements KernelEvidenceProvider<StaticDataInput> {
    /**
     * Returns the provider kind implemented by this Android adapter.
     *
     * @return provider kind identifying the implementation
     */
    @Override
    public ProviderKind kind() {
        return ProviderKind.STATIC_DATA;
    }

    /**
     * Reports whether the adapter can answer the query from the supplied static-data input.
     *
     * @param query fact query to evaluate
     * @param input prepared input supplied to the provider
     * @return whether the provider supports the query and input
     */
    @Override
    public boolean supports(FactQuery<?> query, StaticDataInput input) {
        return KernelExtractors.staticData().supports(query, input);
    }

    /**
     * Extracts requested facts from the static-data input and returns the provider outcome.
     *
     * @param request analysis request specifying the facts to evaluate
     * @param input prepared input supplied to the provider
     * @return provider extraction outcome for the requested facts
     */
    @Override
    public ExtractionOutcome<ProviderFactReport> extract(
            AnalysisRequest request, StaticDataInput input) {
        return KernelExtractors.staticData().extract(request, input);
    }
}
