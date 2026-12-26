/*
 * Binds a provider to its input and exposes the provider operations for that call.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A caller-selected provider and its Java input for one blocking analysis.
 *
 * @param <I> provider input type
 * @param provider evidence provider to invoke
 * @param input provider input
 */
public record ProviderCall<I>(KernelEvidenceProvider<I> provider, I input) {
    /**
     * Creates a call for a provider and input pair.
     *
     * @param provider provider whose kind and input are captured by this call
     * @param input input passed to the provider for this call
     */
    public ProviderCall(KernelEvidenceProvider<I> provider, I input) {
        this.provider = ModelSupport.require(provider, "provider");
        this.input = ModelSupport.require(input, "input");
    }

    /**
     * Returns the kind of the bound provider.
     *
     * @return provider kind for this call
     */
    public ProviderKind kind() {
        return provider.kind();
    }

    /**
     * Checks whether the provider supports a fact query.
     *
     * @param query fact query being evaluated
     * @return whether the provider supports the query for this input
     */
    public boolean supports(FactQuery<?> query) {
        return provider.supports(query, input);
    }

    /**
     * Runs extraction for the bound input and supplied analysis request.
     *
     * @param request analysis request being processed
     * @return provider extraction outcome
     */
    public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request) {
        return provider.extract(request, input);
    }
}
