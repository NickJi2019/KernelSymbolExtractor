package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** One raw 32-bit word and the decoder's exact knowledge at that PC. */
public record CodeWordRecord(UInt64 textRelativePc, UInt64 imageOffset,
        int encodedWordLeBits, Decode decode) {
    public CodeWordRecord {
        ModelSupport.require(textRelativePc, "textRelativePc");
        ModelSupport.require(imageOffset, "imageOffset");
        ModelSupport.require(decode, "decode");
        if ((textRelativePc.toBits() & 3) != 0 || (imageOffset.toBits() & 3) != 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "codeWordAddress");
        if (decode instanceof Decode.Recognized recognized
                && !recognized.instruction().pc().equals(textRelativePc))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "instructionPc");
    }

    public sealed interface Decode permits Decode.Recognized, Decode.Other, Decode.Undecoded {
        record Recognized(Aarch64Instruction instruction) implements Decode {
            public Recognized { ModelSupport.require(instruction, "instruction"); }
        }
        record Other() implements Decode {}
        record Undecoded() implements Decode {}
    }
}
