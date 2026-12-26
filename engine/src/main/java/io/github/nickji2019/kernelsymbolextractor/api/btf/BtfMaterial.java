/*
 * Associates a BTF table with its source origin and owned bytes.
 */

package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;

import java.util.List;

/**
 * Public, reconstructible result of one source-specific BTF conversion. The root source byte count
 * can be smaller than the extracted BTF after decompression.
 *
 * @param sourceKind source kind
 * @param detectedFormat detected format
 * @param target rule target
 * @param state state value
 * @param reasonCode stable reason code
 * @param sourceByteCount source byte count
 * @param conversionSteps conversion steps
 * @param data BTF data
 */
public record BtfMaterial(
        SourceKind sourceKind,
        DetectedFormat detectedFormat,
        BtfTarget target,
        SourceState state,
        StableCode reasonCode,
        UInt64 sourceByteCount,
        List<ArtifactConversionStep> conversionSteps,
        BtfData data) {
    /** Requires a valid origin and BTF data for the material. */
    public BtfMaterial {
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(detectedFormat, "detectedFormat");
        ModelSupport.require(target, "target");
        ModelSupport.require(state, "state");
        if (state == SourceState.SYMBOL_ABSENT
                || state == SourceState.SYMBOL_AMBIGUOUS
                || state == SourceState.REDACTED
                || state == SourceState.DENIED) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "state");
        }
        ModelSupport.require(reasonCode, "reasonCode");
        ModelSupport.require(conversionSteps, "conversionSteps");
        conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
        if ((state == SourceState.READY) == (data == null)) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "data");
        }
        if (sourceByteCount == null && state != SourceState.READ_FAILED) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        }
        if (state == SourceState.EMPTY && sourceByteCount.compareTo(UInt64.fromBits(0)) != 0) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sourceByteCount");
        }
    }
}
