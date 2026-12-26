/*
 * Summarizes the result of provider analysis, including completion state and fact outcomes.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;
import java.util.Map;

/**
 * Small terminal metadata; the emitted records are owned by the caller.
 *
 * @param producer extractor build that produced the report
 * @param providers provider summaries included in the analysis
 * @param sourceCounts counts of sources by state
 * @param emittedRecordCount number of records emitted
 * @param diagnosticsTruncated whether diagnostics were truncated
 */
public record AnalysisSummary(
        ExtractorBuildIdentity producer,
        List<ProviderSummary> providers,
        Map<SourceState, Long> sourceCounts,
        long emittedRecordCount,
        boolean diagnosticsTruncated) {
    /** Validates and stores an immutable summary of provider analysis. */
    public AnalysisSummary {
        ModelSupport.require(producer, "producer");
        providers = ModelSupport.copyList(providers, "providers");
        sourceCounts = Map.copyOf(ModelSupport.require(sourceCounts, "sourceCounts"));
        if (emittedRecordCount < 0 || sourceCounts.values().stream().anyMatch(count -> count < 0))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "count");
    }
}
