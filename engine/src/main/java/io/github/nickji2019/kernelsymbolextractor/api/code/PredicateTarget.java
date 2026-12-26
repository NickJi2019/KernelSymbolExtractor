/*
 * Identifies the target of a boolean code predicate rule.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

/** A caller-owned key for a boolean observation, without a product-specific interpretation. */
public record PredicateTarget(String key) implements CodeTarget {
    /** Requires a valid nonblank predicate key. */
    public PredicateTarget {
        ModelSupport.requireString(key, "key");
        if (key.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "key");
    }

    @Override
    public boolean matches(FactQuery<?> query) {
        return query instanceof FactQuery.CodePredicate predicate
                && predicate.key().equals(key)
                && predicate.scope().equals(FactScope.kernelImage());
    }
}
