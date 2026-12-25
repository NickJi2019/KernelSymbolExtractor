package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Set;

/** A named proof role and its accepted exact symbol names, resolved against this call's inputs. */
public record CodeFunctionRequirement(String role, Set<String> symbolNames) {
    public CodeFunctionRequirement {
        ModelSupport.requireString(role, "role");
        symbolNames = java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(
                ModelSupport.require(symbolNames, "symbolNames")));
        if (symbolNames.isEmpty()) throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "symbolNames");
        symbolNames.forEach(name -> ModelSupport.requireSymbolText(name, "symbolNames"));
    }
}
