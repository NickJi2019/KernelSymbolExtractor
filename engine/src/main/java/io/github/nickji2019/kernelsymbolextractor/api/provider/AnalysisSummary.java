package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;
import java.util.Map;

/**
 * Small terminal metadata; the emitted records are owned by the caller.
 */
public record AnalysisSummary(ExtractorBuildIdentity producer, List<ProviderSummary> providers,
                              Map<SourceState, Long> sourceCounts, long emittedRecordCount,
                              boolean diagnosticsTruncated) {
    public AnalysisSummary {
        ModelSupport.require(producer, "producer");
        providers = ModelSupport.copyList(providers, "providers");
        sourceCounts = Map.copyOf(ModelSupport.require(sourceCounts, "sourceCounts"));
        if (emittedRecordCount < 0 || sourceCounts.values().stream().anyMatch(count -> count < 0))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "count");
    }
}
