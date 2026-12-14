package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** A report capability for querying structure member offsets. */
public interface MemberOffsetResults {
    ProbeLookup<FactValue.OffsetValue> memberOffset(String type, List<String> memberPath);
}
