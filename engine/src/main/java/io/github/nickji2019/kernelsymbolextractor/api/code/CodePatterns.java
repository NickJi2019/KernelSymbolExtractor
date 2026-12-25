package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;

/** Convenient immutable structural descriptions for caller rules. */
public final class CodePatterns {
    private CodePatterns() {}
    public static EntryArgument argument(int index) { return new EntryArgument(index); }
    public static OffsetPattern.ReturnedLoad returnedLoad(String function, EntryArgument base, ScalarWidth width) {
        return new OffsetPattern.ReturnedLoad(function, base, width);
    }
    public static OffsetPattern.CallArgumentAddress callArgumentAddress(String function,
            EntryArgument base, String callee, int calleeArgument) {
        return new OffsetPattern.CallArgumentAddress(function, base, callee, calleeArgument);
    }
}
