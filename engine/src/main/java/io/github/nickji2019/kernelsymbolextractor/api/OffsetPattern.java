package io.github.nickji2019.kernelsymbolextractor.api;

/** Structural instruction/value-flow obligation; contains no decoder or mutable execution state. */
public sealed interface OffsetPattern permits OffsetPattern.ReturnedLoad, OffsetPattern.CallArgumentAddress {
    String function();
    EntryArgument base();
    record ReturnedLoad(String function, EntryArgument base, ScalarWidth width) implements OffsetPattern {
        public ReturnedLoad {
            ModelSupport.requireSymbolText(function, "function");
            ModelSupport.require(base, "base"); ModelSupport.require(width, "width");
        }
    }
    record CallArgumentAddress(String function, EntryArgument base, String callee,
            int calleeArgument) implements OffsetPattern {
        public CallArgumentAddress {
            ModelSupport.requireSymbolText(function, "function"); ModelSupport.require(base, "base");
            ModelSupport.requireSymbolText(callee, "callee");
            if (calleeArgument < 0) throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "calleeArgument");
        }
    }
}
