/*
 * Collects typed fact results and provider and source provenance for one analysis request.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/**
 * Immutable results for the queries in one request, from a single provider or a combination.
 *
 * <p>Look up each requested query with {@link #result(FactQuery)}. Check {@link
 * FactResult#usable()} before consuming its value. If the check fails, inspect that result's state,
 * attempts and diagnostics. Other queries in the same report can still have usable values.
 *
 * <p>To trace a candidate, follow its {@link FactEvidence#source()} to the source attempt and then
 * {@link SourceAttempt#providerAttempt()} to the provider invocation.
 */
public sealed interface FactReport permits ProviderFactReport, CombinedFactReport {
    /**
     * Identifies the request to which these results belong.
     *
     * @return the ordered queries covered by this report
     */
    AnalysisRequest request();

    /**
     * Identifies the build that recorded the evidence.
     *
     * @return the library build that produced this report
     */
    ExtractorBuildIdentity producer();

    /**
     * Looks up an existing result by query equality. The scope and any verification policy are part
     * of the query, so two policies can yield separate results for the same fact.
     *
     * <p>A requested query with no candidate still has a result. Passing a null query or one
     * outside the request throws {@link ModelConstructionException}.
     *
     * @param <T> the query's value type
     * @param query a query equal to one in {@link #request()}
     * @return the stored result, including when the query has no candidate
     * @throws ModelConstructionException if the query is null or absent from the request
     */
    <T extends FactValue> FactResult<T> result(FactQuery<T> query);

    /**
     * Returns the ordinary output without automatic conflict or gap selection.
     *
     * @param <T> fact value subtype
     * @param query fact query
     * @return output for the query
     */
    default <T extends FactValue> FactOutput<T> output(FactQuery<T> query) {
        return output(query, false);
    }

    /**
     * Returns an immutable output projection. The switch defaults to false via {@link
     * #output(FactQuery)}. Explicit selection preserves the original report, all opposing
     * candidates and incomplete coverage. A selected conflict is labelled
     * CONFLICT_WITH_USABLE_VALUE; agreement is not a probability.
     *
     * @param <T> fact value subtype
     * @param query fact query
     * @param autoSelect whether automatic candidate selection is enabled
     * @return output for the query using the requested selection behavior
     */
    default <T extends FactValue> FactOutput<T> output(FactQuery<T> query, boolean autoSelect) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.OutputSelector.select(
                query, result(query), autoSelect);
    }

    /**
     * Lists the providers that took part in the analysis.
     *
     * @return provider invocations recorded across the report
     */
    java.util.List<ProviderAttempt> attempts();

    /**
     * Lists the input attempts associated with this report.
     *
     * @return source attempts recorded across the report
     */
    java.util.List<SourceAttempt> sources();
}
