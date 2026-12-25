package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import java.util.List;

/** Immutable output of the typed structural pattern solver, before report projection. */
@InternalEngineApi
public record CodePatternEvaluation(List<UInt64> byteOffsets, boolean complete, boolean noMatch,
        String reason, List<CodeWordRecord> instructions) {
    public CodePatternEvaluation { byteOffsets = List.copyOf(byteOffsets); instructions = List.copyOf(instructions); }
}
