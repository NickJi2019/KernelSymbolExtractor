package io.github.nickji2019.kernelsymbolextractor.api;

/** One typed query and its result in a provider report. */
public record FactEntry<T extends FactValue>(FactQuery<T> query, FactResult<T> result) {
    public FactEntry {
        ModelSupport.require(query, "query");
        ModelSupport.require(result, "result");
        for (ValueCandidate<T> candidate : result.candidates())
            if (!query.valueClass().isInstance(candidate.value()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "result");
    }
}
