/*
 * Describes one source's format, state, conversions, observations and damage evidence.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;

/**
 * One source's terminal preparation/provider observations, in the order recorded by the provider
 * call. Conversion steps describe how the selected input view was derived; damage observations
 * retain localized input damage without implying that all other bytes were unusable.
 *
 * @param sourceKind selected source route
 * @param detectedFormat detected source format, or {@link DetectedFormat#UNKNOWN} if unavailable
 * @param state terminal source state
 * @param sourceByteCount byte count when the source size is known, otherwise {@code null}
 * @param reasonCode stable reason code for this source state
 * @param conversionSteps conversions applied while deriving this view
 * @param observations provider observations associated with this source
 * @param damageObservations localized damage observations retained for this source
 */
public record SourceReport(
        SourceKind sourceKind,
        DetectedFormat detectedFormat,
        SourceState state,
        UInt64 sourceByteCount,
        StableCode reasonCode,
        List<ArtifactConversionStep> conversionSteps,
        List<ProviderObservation> observations,
        List<DamageObservation> damageObservations) {
    /**
     * Creates a source report from its kind, detected format, state, byte count, conversion
     * history, observations and damage details.
     *
     * @param sourceKind kind of source artifact
     * @param detectedFormat detected format of the source
     * @param state state of the source or probe
     * @param sourceByteCount source artifact byte count
     * @param reasonCode stable explanation code
     * @param conversionSteps conversion steps applied to the source
     * @param observations provider observations for the source
     */
    public SourceReport(
            SourceKind sourceKind,
            DetectedFormat detectedFormat,
            SourceState state,
            UInt64 sourceByteCount,
            StableCode reasonCode,
            List<ArtifactConversionStep> conversionSteps,
            List<ProviderObservation> observations) {
        this(
                sourceKind,
                detectedFormat,
                state,
                sourceByteCount,
                reasonCode,
                conversionSteps,
                observations,
                List.of());
    }

    /** Validates and stores a source report, including its observation and conversion lists. */
    public SourceReport {
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(detectedFormat, "detectedFormat");
        ModelSupport.require(state, "state");
        ModelSupport.require(reasonCode, "reasonCode");
        ModelSupport.require(conversionSteps, "conversionSteps");
        conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
        observations = ModelSupport.copyList(observations, "observations");
        damageObservations = ModelSupport.copyList(damageObservations, "damageObservations");
        if (state == SourceState.NOT_OPENED
                && (detectedFormat != DetectedFormat.UNKNOWN
                        || sourceByteCount != null
                        || !conversionSteps.isEmpty())) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "state");
        }
        if (sourceByteCount == null
                && state != SourceState.READ_FAILED
                && state != SourceState.DENIED
                && state != SourceState.NOT_OPENED) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        }
        if (state == SourceState.EMPTY && sourceByteCount.compareTo(UInt64.fromBits(0)) != 0) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        }
    }
}
