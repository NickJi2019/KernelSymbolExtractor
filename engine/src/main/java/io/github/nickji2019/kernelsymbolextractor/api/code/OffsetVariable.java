package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** A rule-local byte-offset binding, shared by name across relational clauses. */
public record OffsetVariable(String name) {
    public OffsetVariable {
        ModelSupport.require(name, "name");
        if (!name.matches("[a-zA-Z][a-zA-Z0-9_]{0,63}"))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "offsetVariable");
    }
}
