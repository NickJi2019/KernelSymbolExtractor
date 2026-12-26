/*
 * Defines a provider that streams analysis records to a sink.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;

/**
 * A provider that emits tentative records while its blocking call is still active.
 *
 * @param <I> provider input type
 */
public interface KernelStreamingProvider<I> extends KernelEvidenceProvider<I> {
    /**
     * Scans an input for an analysis request and emits its records to the supplied sink.
     *
     * @param request analysis request being processed
     * @param input provider input
     * @param sink record sink for streaming results
     * @return streaming scan outcome
     */
    ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, I input, KernelRecordSink sink);
}
