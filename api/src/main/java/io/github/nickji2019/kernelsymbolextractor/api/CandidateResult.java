package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** Final candidate groups and completeness for one requested fact. */
public record CandidateResult<T extends FactValue>(FactState state, boolean complete,
        List<ValueCandidate<T>> candidates, List<FactAttempt> attempts,
        List<StableCode> diagnostics) implements FactLookup<T> {
    public CandidateResult {
        ModelSupport.require(state, "state");
        candidates = ModelSupport.copyList(candidates, "candidates");
        attempts = ModelSupport.copyList(attempts, "attempts");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        if ((state == FactState.VALUE && candidates.size() != 1)
                || (state == FactState.CONFLICT && candidates.size() < 2)
                || ((state == FactState.NO_CANDIDATE || state == FactState.UNSUPPORTED
                    || state == FactState.FAILED) && !candidates.isEmpty()))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "candidates");
    }

    /** A unique, complete value that meets the caller's verification policy. */
    public boolean usable() {
        return state == FactState.VALUE && complete && candidates.get(0).policySatisfied();
    }
}
