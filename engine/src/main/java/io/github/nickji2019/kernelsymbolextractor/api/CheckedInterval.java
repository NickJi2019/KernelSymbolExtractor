package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Checked half-open interval in a source or logical view.
 */
public record CheckedInterval(UInt64 start, UInt64 endExclusive) {
    public CheckedInterval {
        ModelSupport.require(start, "start");
        ModelSupport.require(endExclusive, "endExclusive");
        if (Long.compareUnsigned(endExclusive.toBits(), start.toBits()) < 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "interval");
    }
}
