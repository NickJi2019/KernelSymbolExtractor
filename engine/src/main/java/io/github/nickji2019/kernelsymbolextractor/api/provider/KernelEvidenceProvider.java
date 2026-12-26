/*
 * Defines a provider that extracts facts from an input for an analysis request.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;

/**
 * One blocking provider call over caller-owned Java inputs.
 *
 * @param <I> provider kind
 */
public interface KernelEvidenceProvider<I> {
    /**
     * Returns the kind of extraction this provider performs.
     *
     * @return provider kind
     */
    ProviderKind kind();

    /**
     * Whether this provider can answer the query using this exact input source view.
     *
     * @param query fact query being evaluated
     * @param input provider input
     * @return whether the provider supports the query and input
     */
    boolean supports(FactQuery<?> query, I input);

    /**
     * Extracts requested facts from an input and returns a structured outcome.
     *
     * @param request analysis request being processed
     * @param input provider input
     * @return provider extraction outcome
     */
    ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, I input);
}
