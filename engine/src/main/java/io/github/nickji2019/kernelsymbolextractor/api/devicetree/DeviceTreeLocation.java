/*
 * Identifies the source location of a device-tree record.
 */

package io.github.nickji2019.kernelsymbolextractor.api.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Exact leaf and root coordinates for one original device-tree byte range.
 *
 * @param leaf leaf child
 * @param leafViewOffset leaf view offset
 * @param rootOffset root source offset
 * @param sourceByteLength source byte length
 * @param recipeCode recipe code
 */
public record DeviceTreeLocation(
        DeviceTreeChild leaf,
        UInt64 leafViewOffset,
        UInt64 rootOffset,
        UInt64 sourceByteLength,
        StableCode recipeCode) {
    /** Requires a valid source location and offset information. */
    public DeviceTreeLocation {
        ModelSupport.require(leaf, "leaf");
        ModelSupport.require(leafViewOffset, "leafViewOffset");
        ModelSupport.require(rootOffset, "rootOffset");
        ModelSupport.require(sourceByteLength, "sourceByteLength");
        ModelSupport.require(recipeCode, "recipeCode");
    }
}
