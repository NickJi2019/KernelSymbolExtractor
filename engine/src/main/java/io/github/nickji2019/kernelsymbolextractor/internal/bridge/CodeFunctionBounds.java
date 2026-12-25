package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import java.util.List;

/** An Image/section bounded closed reachable CFG, independent of neighboring symbols. */
@InternalEngineApi
public record CodeFunctionBounds(boolean complete, long endPcExclusive, String reason,
        List<CodeWordRecord> instructions) {
    public CodeFunctionBounds { instructions = List.copyOf(instructions); }
}
