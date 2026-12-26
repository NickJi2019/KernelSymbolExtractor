/*
 * Defines a nonnegative half-open interval with checked arithmetic for its end offset.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Checked half-open interval in a source or logical view.
 *
 * @param start inclusive start
 * @param endExclusive exclusive end
 */
public record CheckedInterval(UInt64 start, UInt64 endExclusive) {
    /**
     * Requires a nonnegative start and length whose sum is representable as an unsigned 64-bit
     * value.
     */
    public CheckedInterval {
        ModelSupport.require(start, "start");
        ModelSupport.require(endExclusive, "endExclusive");
        if (Long.compareUnsigned(endExclusive.toBits(), start.toBits()) < 0)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "interval");
    }
}
