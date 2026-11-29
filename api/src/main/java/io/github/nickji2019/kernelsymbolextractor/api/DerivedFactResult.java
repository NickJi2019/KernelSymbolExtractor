package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Resolution and direct derived dependencies for one requested fact. */
public record DerivedFactResult(FactResolution resolution, List<String> dependencyKeys) {
    public DerivedFactResult {
        ModelSupport.require(resolution, "resolution");
        dependencyKeys = ModelSupport.copyList(dependencyKeys, "dependencyKeys");
        for (String key : dependencyKeys) ModelSupport.requireFactKey(key, "dependencyKeys");
    }
}
