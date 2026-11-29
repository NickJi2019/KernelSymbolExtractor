package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** Provenance for one source in one completed provider call. */
public record SourceAttempt(int callOrdinal, int sourceOrdinal, SourceKind sourceKind,
        DetectedFormat detectedFormat, SourceState state, StableCode reason) {
    public SourceAttempt {
        if (callOrdinal < 0 || sourceOrdinal < 0) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "ordinal");
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(detectedFormat, "detectedFormat");
        ModelSupport.require(state, "state");
        ModelSupport.require(reason, "reason");
    }
}
