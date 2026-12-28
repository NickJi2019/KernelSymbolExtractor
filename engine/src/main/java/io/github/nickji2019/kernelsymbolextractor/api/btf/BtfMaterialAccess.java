package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import java.nio.ByteBuffer;
import java.util.List;

/** Same-version ownership transfer after conversion has filled exclusive storage.
     * @hidden
     */
@InternalEngineApi
public final class BtfMaterialAccess {
    private BtfMaterialAccess() {}
    /** The caller relinquishes every writable alias of data.
     * @param sourceKind declared source format
     * @param detectedFormat detected container format
     * @param target declared kernel target
     * @param state conversion terminal state
     * @param reasonCode stable conversion reason
     * @param sourceByteCount root byte count, or null if opening failed
     * @param conversionSteps conversion history
     * @param data exclusively owned table bytes for READY, otherwise null
     * @return immutable conversion material retaining the supplied storage
     * @hidden
     */
    @InternalEngineApi
    public static BtfMaterial fromOwned(SourceKind sourceKind, DetectedFormat detectedFormat, BtfTarget target, SourceState state, StableCode reasonCode, UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps, ByteBuffer data) {
        return new BtfMaterial(sourceKind, detectedFormat, target, state, reasonCode, sourceByteCount, conversionSteps, data, true);
    }
}
