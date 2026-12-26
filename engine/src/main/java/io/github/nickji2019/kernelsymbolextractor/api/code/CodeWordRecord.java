package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** One actual four-byte instruction at proven resource and text-relative coordinates. */
public record CodeWordRecord(UInt64 textRelativePc, UInt64 imageOffset, int encodedWordLe) {
    public CodeWordRecord {
        ModelSupport.require(textRelativePc,"textRelativePc"); ModelSupport.require(imageOffset,"imageOffset");
        if ((textRelativePc.toBits() & 3) != 0 || (imageOffset.toBits() & 3) != 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,"instructionAlignment");
    }
}
