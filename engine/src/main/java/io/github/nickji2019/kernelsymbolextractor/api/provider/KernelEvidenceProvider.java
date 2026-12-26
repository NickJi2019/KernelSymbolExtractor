package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;

/**
 * One blocking provider call over caller-owned Java inputs.
 */
public interface KernelEvidenceProvider<I> {
    ProviderKind kind();

    /**
     * Whether this provider can answer the query using this exact input source view.
     */
    boolean supports(FactQuery<?> query, I input);

    ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, I input);
}
