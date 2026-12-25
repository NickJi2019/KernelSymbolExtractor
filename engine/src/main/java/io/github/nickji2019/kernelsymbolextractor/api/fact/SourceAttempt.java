package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

/** Immutable identity node for one source handled by a provider invocation. */
public final class SourceAttempt {
    private final FactScope scope;
    private final SourceKind sourceKind;
    private final DetectedFormat detectedFormat;
    private final SourceState state;
    private final StableCode reason;
    private final UInt64 sourceByteCount;
    private final ProviderAttempt providerAttempt;

    public SourceAttempt(FactScope scope, SourceKind sourceKind, DetectedFormat detectedFormat,
            SourceState state, StableCode reason, UInt64 sourceByteCount,
            ProviderAttempt providerAttempt) {
        this.scope = ModelSupport.require(scope, "scope");
        this.sourceKind = ModelSupport.require(sourceKind, "sourceKind");
        this.detectedFormat = ModelSupport.require(detectedFormat, "detectedFormat");
        this.state = ModelSupport.require(state, "state");
        this.reason = ModelSupport.require(reason, "reason");
        this.sourceByteCount = sourceByteCount;
        this.providerAttempt = ModelSupport.require(providerAttempt, "providerAttempt");
        if ((state == SourceState.READY || state == SourceState.PARTIAL) && sourceByteCount == null)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        if (state == SourceState.PARTIAL && providerAttempt.kind() != ProviderKind.BTF)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "state");
    }

    public FactScope scope() { return scope; }
    public SourceKind sourceKind() { return sourceKind; }
    public DetectedFormat detectedFormat() { return detectedFormat; }
    public SourceState state() { return state; }
    public StableCode reason() { return reason; }
    public UInt64 sourceByteCount() { return sourceByteCount; }
    public ProviderAttempt providerAttempt() { return providerAttempt; }
}
