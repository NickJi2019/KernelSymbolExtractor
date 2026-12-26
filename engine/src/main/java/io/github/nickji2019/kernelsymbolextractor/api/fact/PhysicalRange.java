/*
 * Describes a base and size as an unsigned physical address range.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A non-empty half-open physical address range with a representable exclusive end.
 *
 * @param base physical base address
 * @param size physical range size in bytes
 */
public record PhysicalRange(UInt64 base, UInt64 size) {
    /** Validates non-null range components and a positive size. */
    public PhysicalRange {
        ModelSupport.require(base, "base");
        ModelSupport.require(size, "size");
        if (size.toBits() == 0L)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "size");
        long end = base.toBits() + size.toBits();
        if (Long.compareUnsigned(end, base.toBits()) <= 0)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "size");
    }
}
