package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Exact leaf and root coordinates for one original device-tree byte range.
 */
public record DeviceTreeLocation(DeviceTreeChild leaf, UInt64 leafViewOffset, UInt64 rootOffset,
                                 UInt64 sourceByteLength, StableCode recipeCode) {
    public DeviceTreeLocation {
        ModelSupport.require(leaf, "leaf");
        ModelSupport.require(leafViewOffset, "leafViewOffset");
        ModelSupport.require(rootOffset, "rootOffset");
        ModelSupport.require(sourceByteLength, "sourceByteLength");
        ModelSupport.require(recipeCode, "recipeCode");
    }
}
