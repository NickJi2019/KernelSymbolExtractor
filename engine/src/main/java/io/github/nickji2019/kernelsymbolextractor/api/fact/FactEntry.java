package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One typed query and its result in a provider report.
 */
public record FactEntry<T extends FactValue>(FactQuery<T> query, FactResult<T> result) {
    public FactEntry {
        ModelSupport.require(query, "query");
        ModelSupport.require(result, "result");
        FactGraph.validateQueryResult(query, result);
    }
}
