package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.HashSet;
import java.util.List;

/**
 * Immutable, ordered facts shared by direct, combined, and merge calls.
 */
public record AnalysisRequest(List<FactQuery<?>> queries) {
    public AnalysisRequest {
        queries = ModelSupport.copyList(queries, "queries");
        if (queries.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "queries");
        if (new HashSet<>(queries).size() != queries.size()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "queries");
    }

    public static AnalysisRequest of(FactQuery<?>... queries) {
        ModelSupport.require(queries, "queries");
        return new AnalysisRequest(List.of(queries));
    }
}
