package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Caller-selected, half-open TEXT_RELATIVE AArch64 range. */
public record CodeRange(UInt64 start, UInt64 end) {
    public CodeRange {
        ModelSupport.require(start, "start");
        ModelSupport.require(end, "end");
        long length = end.toBits() - start.toBits();
        if ((start.toBits() & 3) != 0 || (end.toBits() & 3) != 0
                || end.compareTo(start) <= 0 || Long.compareUnsigned(length, Long.MAX_VALUE) > 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "codeRange");
    }

    public long byteLength() { return end.toBits() - start.toBits(); }
    public long wordCount() { return byteLength() / 4; }
}
