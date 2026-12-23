package io.github.nickji2019.kernelsymbolextractor.api;

/** Zero-based ABI entry argument selected by a caller-authored rule. */
public record EntryArgument(int index) {
    public EntryArgument {
        if (index < 0) throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "index");
    }
}
