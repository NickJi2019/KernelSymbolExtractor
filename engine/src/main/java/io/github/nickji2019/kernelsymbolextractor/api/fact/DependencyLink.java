package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * The complete winning companion fact used to read an initialized object.
 */
public record DependencyLink(FactQuery<?> query, ValueCandidate<? extends FactValue> candidate) {
    public DependencyLink {
        ModelSupport.require(query, "query");
        ModelSupport.require(candidate, "candidate");
        if (!query.valueClass().isInstance(candidate.value())) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "candidate");
    }

    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {
        });
    }
}
