package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** One input source in the original order of its provider call. */
public record SourceReport(SourceKind sourceKind, DetectedFormat detectedFormat,
        SourceState state, UInt64 sourceByteCount,
        StableCode reasonCode, List<ArtifactConversionStep> conversionSteps,
        List<ProviderObservation> observations, List<DamageObservation> damageObservations) {
    public SourceReport(SourceKind sourceKind, DetectedFormat detectedFormat,
            SourceState state, UInt64 sourceByteCount, StableCode reasonCode,
            List<ArtifactConversionStep> conversionSteps, List<ProviderObservation> observations) {
        this(sourceKind, detectedFormat, state, sourceByteCount, reasonCode, conversionSteps,
                observations, List.of());
    }
    public SourceReport {
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(detectedFormat, "detectedFormat");
        ModelSupport.require(state, "state");
        ModelSupport.require(reasonCode, "reasonCode");
        ModelSupport.require(conversionSteps, "conversionSteps");
        conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
        observations = ModelSupport.copyList(observations, "observations");
        damageObservations = ModelSupport.copyList(damageObservations, "damageObservations");
        if (state == SourceState.NOT_OPENED && (detectedFormat != DetectedFormat.UNKNOWN
                || sourceByteCount != null || !conversionSteps.isEmpty())) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "state");
        }
        if (sourceByteCount == null && state != SourceState.READ_FAILED && state != SourceState.DENIED
                && state != SourceState.NOT_OPENED) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "sourceByteCount");
        }
        if (state == SourceState.EMPTY && sourceByteCount.compareTo(UInt64.fromBits(0)) != 0) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "sourceByteCount");
        }
    }

}
