package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Optional;

/** Optional output projection. Inspect rawResult for all original conflicts and completeness. */
public record FactOutput<T extends FactValue>(FactResult<T> rawResult, FactOutputState state,
                                             boolean outputUsable, Optional<ValueCandidate<T>> selectedCandidate,
                                             OutputSelection selection) {
    public FactOutput {
        ModelSupport.require(rawResult, "rawResult"); ModelSupport.require(state, "state");
        ModelSupport.require(selectedCandidate, "selectedCandidate"); ModelSupport.require(selection, "selection");
        if (outputUsable != selectedCandidate.isPresent()
                || selectedCandidate.isPresent() && rawResult.candidates().stream().noneMatch(c -> c == selectedCandidate.get())
                || state != FactOutputState.from(rawResult.state()) && !(state == FactOutputState.CONFLICT_WITH_USABLE_VALUE && rawResult.state() == FactState.CONFLICT && outputUsable)
                || outputUsable && !rawResult.usable() && !(selection.autoSelect()
                    && (selection.reason() == OutputSelection.Reason.CONSISTENT_WITH_GAPS && rawResult.state() == FactState.VALUE
                    || selection.reason() == OutputSelection.Reason.CONFLICT_SELECTED && state == FactOutputState.CONFLICT_WITH_USABLE_VALUE)))
            throw new IllegalArgumentException("output");
    }
}
