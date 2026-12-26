/*
 * Records the outcome and metadata for reading one input source.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

/**
 * Immutable identity node for one source handled by a provider invocation.
 *
 * @param scope scope of the fact
 * @param sourceKind kind of source artifact
 * @param detectedFormat detected format of the source
 * @param state state of the source or probe
 * @param reason stable explanation code
 * @param sourceByteCount source artifact byte count
 * @param providerAttempt provider attempt associated with the source
 */
public record SourceAttempt(
        FactScope scope,
        SourceKind sourceKind,
        DetectedFormat detectedFormat,
        SourceState state,
        StableCode reason,
        UInt64 sourceByteCount,
        ProviderAttempt providerAttempt) {
    /**
     * Validates source scope, format, state, byte count, and provider association.
     *
     * @param scope scope of the fact
     * @param sourceKind kind of source artifact
     * @param detectedFormat detected format of the source
     * @param state state of the source or probe
     * @param reason stable explanation code
     * @param sourceByteCount source artifact byte count
     * @param providerAttempt provider attempt associated with the source
     */
    public SourceAttempt(
            FactScope scope,
            SourceKind sourceKind,
            DetectedFormat detectedFormat,
            SourceState state,
            StableCode reason,
            UInt64 sourceByteCount,
            ProviderAttempt providerAttempt) {
        this.scope = ModelSupport.require(scope, "scope");
        this.sourceKind = ModelSupport.require(sourceKind, "sourceKind");
        this.detectedFormat = ModelSupport.require(detectedFormat, "detectedFormat");
        this.state = ModelSupport.require(state, "state");
        this.reason = ModelSupport.require(reason, "reason");
        this.sourceByteCount = sourceByteCount;
        this.providerAttempt = ModelSupport.require(providerAttempt, "providerAttempt");
        if ((state == SourceState.READY || state == SourceState.PARTIAL) && sourceByteCount == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        if (state == SourceState.PARTIAL && providerAttempt.kind() != ProviderKind.BTF)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "state");
    }
}
