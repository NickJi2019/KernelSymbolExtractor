/*
 * Describes one preparation attempt and the resources or failure it produced.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Stable record for a root or child material considered during preparation.
 *
 * @param root artifact that was submitted for preparation
 * @param sourceKind kind of source artifact
 * @param state state of the source or probe
 * @param code stable result code
 * @param sourceOffset starting byte offset in the root source
 * @param sourceLength byte length in the root source
 * @param childIndex zero-based child artifact index
 */
public record ResourceAttempt(
        ArtifactSource root,
        SourceKind sourceKind,
        SourceState state,
        StableCode code,
        UInt64 sourceOffset,
        UInt64 sourceLength,
        Integer childIndex) {
    /** Validates and stores an immutable preparation attempt result. */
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
