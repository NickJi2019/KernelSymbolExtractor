/*
 * Stores one typed candidate value with its evidence and verification policy result.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One typed query and its result in a provider report.
 *
 * @param <T> fact value subtype
 * @param query fact query
 * @param result result for the query
 */
public record FactEntry<T extends FactValue>(FactQuery<T> query, FactResult<T> result) {
    /** Requires a non-null value, evidence list, evidence level, and policy status. */
    public FactEntry {
        ModelSupport.require(query, "query");
        ModelSupport.require(result, "result");
        FactGraph.validateQueryResult(query, result);
    }
}
