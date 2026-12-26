package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Source-local BTF damage, separate from query attempts and provider terminal state.
 */
public record DamageObservation(StableCode reason, List<DamageRange> checkedRanges,
                                List<DamageRange> unknownRanges) {
    public DamageObservation {
        ModelSupport.require(reason, "reason");
        checkedRanges = ModelSupport.copyList(checkedRanges, "checkedRanges");
        unknownRanges = ModelSupport.copyList(unknownRanges, "unknownRanges");
    }
}
