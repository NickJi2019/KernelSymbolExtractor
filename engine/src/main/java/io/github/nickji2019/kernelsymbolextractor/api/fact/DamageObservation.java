/*
 * Describes observed damage to an input source and its affected range.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Source-local BTF damage, separate from query attempts and provider terminal state.
 *
 * @param reason reason code
 * @param checkedRanges checked ranges
 * @param unknownRanges unknown ranges
 */
public record DamageObservation(
        StableCode reason, List<DamageRange> checkedRanges, List<DamageRange> unknownRanges) {
    /** Requires a reason and copies the checked and unknown damage ranges. */
    public DamageObservation {
        ModelSupport.require(reason, "reason");
        checkedRanges = ModelSupport.copyList(checkedRanges, "checkedRanges");
        unknownRanges = ModelSupport.copyList(unknownRanges, "unknownRanges");
    }
}
