/*
 * Names an offset value bound by a code relation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A rule-local byte-offset binding, shared by name across relational clauses.
 *
 * @param name identifier
 */
public record OffsetVariable(String name) {
    /** Requires a valid identifier suitable for use in a code expression. */
    public OffsetVariable {
        ModelSupport.require(name, "name");
        if (!name.matches("[a-zA-Z][a-zA-Z0-9_]{0,63}"))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "offsetVariable");
    }
}
