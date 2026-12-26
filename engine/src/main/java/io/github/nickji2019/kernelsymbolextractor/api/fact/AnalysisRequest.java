/*
 * Defines an ordered set of typed fact queries to evaluate in one analysis request.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.HashSet;
import java.util.List;

/**
 * Immutable, ordered facts shared by direct, combined, and merge calls.
 *
 * @param queries fact queries
 */
public record AnalysisRequest(List<FactQuery<?>> queries) {
    /** Requires an immutable, nonempty query list without duplicate queries. */
    public AnalysisRequest {
        queries = ModelSupport.copyList(queries, "queries");
        if (queries.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
        if (new HashSet<>(queries).size() != queries.size())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
    }

    /**
     * Creates a request from the supplied ordered queries.
     *
     * @param queries fact queries
     * @return analysis request containing the supplied queries
     */
    public static AnalysisRequest of(FactQuery<?>... queries) {
        ModelSupport.require(queries, "queries");
        return new AnalysisRequest(List.of(queries));
    }
}
