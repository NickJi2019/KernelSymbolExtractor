package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;

/**
 * A provider that emits tentative records while its blocking call is still active.
 */
public interface KernelStreamingProvider<I> extends KernelEvidenceProvider<I> {
    ExtractionOutcome<AnalysisSummary> scan(AnalysisRequest request, I input, KernelRecordSink sink);
}
