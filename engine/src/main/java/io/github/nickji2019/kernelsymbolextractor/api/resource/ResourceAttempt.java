package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Stable record for a root or child material considered during preparation.
 */
public record ResourceAttempt(ArtifactSource root, SourceKind sourceKind, SourceState state,
                              StableCode code, UInt64 sourceOffset, UInt64 sourceLength, Integer childIndex) {
    public ResourceAttempt {
        ModelSupport.require(root, "root");
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(state, "state");
        ModelSupport.require(code, "code");
        ModelSupport.require(sourceOffset, "sourceOffset");
        ModelSupport.require(sourceLength, "sourceLength");
        if (childIndex != null && childIndex < 0) throw new IllegalArgumentException("childIndex");
    }
}
