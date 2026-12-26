/*
 * Links a derived fact to the fact that supports its computation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Links a supporting fact query to one of its candidate values.
 *
 * @param query fact query to evaluate
 * @param candidate candidate value
 */
public record DependencyLink(FactQuery<?> query, ValueCandidate<? extends FactValue> candidate) {
    /** Requires a query and candidate whose value has the query's declared type. */
    public DependencyLink {
        ModelSupport.require(query, "query");
        ModelSupport.require(candidate, "candidate");
        if (!query.valueClass().isInstance(candidate.value()))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "candidate");
    }

    /**
     * Compares dependency links by query and candidate content.
     *
     * @param other object to compare with this value
     * @return whether the objects are equal
     */
    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    /**
     * Returns a hash code consistent with dependency-link equality.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {});
    }
}
