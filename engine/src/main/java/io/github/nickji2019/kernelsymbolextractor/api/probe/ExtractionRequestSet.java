/*
 * Represents an immutable set of fact requirements submitted for extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.HashSet;
import java.util.List;

/**
 * Facts requested by the caller, in report iteration order.
 *
 * @param facts fact requirements in report iteration order
 */
public record ExtractionRequestSet(List<FactRequirement> facts) {
    /**
     * Creates a request set from fact requirements, validating and defensively copying its
     * contents.
     *
     * @param facts fact requirements in the request
     */
    public ExtractionRequestSet(List<FactRequirement> facts) {
        this.facts = ModelSupport.copyList(facts, "facts");
        if (this.facts.isEmpty()) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "facts");
        }
        HashSet<String> keys = new HashSet<>();
        for (FactRequirement fact : this.facts) {
            if (!keys.add(fact.key())) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.DUPLICATE_KEY, "facts");
            }
        }
    }

    /**
     * Compares this request set with another object by its fact requirements.
     *
     * @param other object to compare with this request set
     * @return whether the supplied object is equal to this value
     */
    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ExtractionRequestSet that && facts.equals(that.facts);
    }
}
