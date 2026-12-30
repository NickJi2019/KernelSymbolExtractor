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
import java.nio.ByteBuffer;

/**
 * Public, reconstructible result of one source-specific BTF conversion. The root source byte count
 * can be smaller than the extracted BTF after decompression.
 *
 * <p>The constructor copies the remaining input window. Each data accessor returns a fresh
 * read-only cursor over the independent result bytes; changing a returned cursor does not affect
 * equality or hash codes. A non-ready material has no data.
 */
public final class BtfMaterial {
    private final SourceKind sourceKind;
    private final DetectedFormat detectedFormat;
    private final BtfTarget target;
    private final SourceState state;
    private final StableCode reasonCode;
    private final UInt64 sourceByteCount;
    private final List<ArtifactConversionStep> conversionSteps;
    private final ByteBuffer data;

    /**
     * Reconstructs a material with an independent snapshot of the remaining bytes.
     * @param sourceKind selected source format
     * @param detectedFormat detected container format
     * @param target declared kernel target
     * @param state conversion terminal state
     * @param reasonCode stable conversion reason
     * @param sourceByteCount root byte count, or null if opening failed
     * @param conversionSteps conversion history
     * @param data remaining table bytes for READY, otherwise null
     */
    public BtfMaterial(SourceKind sourceKind, DetectedFormat detectedFormat, BtfTarget target, SourceState state, StableCode reasonCode, UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps, ByteBuffer data) {
        this(sourceKind, detectedFormat, target, state, reasonCode, sourceByteCount, conversionSteps, data, false);
    }

    BtfMaterial(SourceKind sourceKind, DetectedFormat detectedFormat, BtfTarget target, SourceState state, StableCode reasonCode, UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps, ByteBuffer data, boolean owned) {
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
        data = data == null ? null : (owned ? ModelSupport.readOnlyBytes(data, Integer.MAX_VALUE) : ModelSupport.copyBytes(data, Integer.MAX_VALUE));
        this.sourceKind = sourceKind;
        this.detectedFormat = detectedFormat;
        this.target = target;
        this.state = state;
        this.reasonCode = reasonCode;
        this.sourceByteCount = sourceByteCount;
        this.conversionSteps = conversionSteps;
        this.data = data;
    }

    /** {@return declared source format} */
    public SourceKind sourceKind() { return sourceKind; }

    /** {@return detected container format} */
    public DetectedFormat detectedFormat() { return detectedFormat; }

    /** {@return declared kernel target} */
    public BtfTarget target() { return target; }

    /** {@return conversion terminal state} */
    public SourceState state() { return state; }

    /** {@return stable conversion reason} */
    public StableCode reasonCode() { return reasonCode; }

    /** {@return root byte count, or null if opening failed} */
    public UInt64 sourceByteCount() { return sourceByteCount; }

    /** {@return immutable conversion history} */
    public List<ArtifactConversionStep> conversionSteps() { return conversionSteps; }

    /** {@return independent read-only cursor over result bytes, or null when not ready} */
    public ByteBuffer data() { return data == null ? null : data.asReadOnlyBuffer(); }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof BtfMaterial that && java.util.Objects.equals(sourceKind, that.sourceKind) && java.util.Objects.equals(detectedFormat, that.detectedFormat) && java.util.Objects.equals(target, that.target) && java.util.Objects.equals(state, that.state) && java.util.Objects.equals(reasonCode, that.reasonCode) && java.util.Objects.equals(sourceByteCount, that.sourceByteCount) && java.util.Objects.equals(conversionSteps, that.conversionSteps) && java.util.Objects.equals(data, that.data);
    }
    @Override public int hashCode() { return java.util.Objects.hash(sourceKind, detectedFormat, target, state, reasonCode, sourceByteCount, conversionSteps, data); }
    @Override public String toString() { return "BtfMaterial[state=" + state + ", bytes=" + (data == null ? 0 : data.remaining()) + "]"; }
}
