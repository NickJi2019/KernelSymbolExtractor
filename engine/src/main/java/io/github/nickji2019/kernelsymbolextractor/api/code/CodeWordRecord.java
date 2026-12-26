/*
 * Represents one decoded instruction word and its mapped location.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One actual four-byte instruction at proven resource and text-relative coordinates.
 *
 * @param textRelativePc text-relative PC
 * @param imageOffset image offset
 * @param encodedWordLe little-endian instruction encoding
 */
public record CodeWordRecord(UInt64 textRelativePc, UInt64 imageOffset, int encodedWordLe) {
    /** Requires a valid address, word width, and mapping metadata. */
    public CodeWordRecord {
        ModelSupport.require(textRelativePc, "textRelativePc");
        ModelSupport.require(imageOffset, "imageOffset");
        if ((textRelativePc.toBits() & 3) != 0 || (imageOffset.toBits() & 3) != 0)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "instructionAlignment");
    }
}
