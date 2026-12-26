/*
 * Provides lookup operations for member-offset results.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;

import java.util.List;

/** A report capability for querying structure member offsets. */
public interface MemberOffsetResults {
    /**
     * Looks up an offset for a member path within the named type.
     *
     * @param type type name
     * @param memberPath ordered member names within the type
     * @return candidate resolution and per-source probe results
     */
    ProbeLookup<FactValue.OffsetValue> memberOffset(String type, List<String> memberPath);
}
