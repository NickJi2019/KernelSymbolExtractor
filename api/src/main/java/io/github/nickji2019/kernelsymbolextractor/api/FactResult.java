package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** Typed candidate result for one requested kernel fact. */
public record FactResult<T extends FactValue>(FactState state, boolean complete,
        List<ValueCandidate<T>> candidates, List<FactAttempt> attempts,
        List<StableCode> diagnostics) {
    public FactResult {
        CandidateResult<T> checked = new CandidateResult<>(state, complete, candidates, attempts, diagnostics);
        candidates = checked.candidates();
        attempts = checked.attempts();
        diagnostics = checked.diagnostics();
    }

    public boolean usable() {
        return state == FactState.VALUE && complete && candidates.get(0).policySatisfied();
    }
}
