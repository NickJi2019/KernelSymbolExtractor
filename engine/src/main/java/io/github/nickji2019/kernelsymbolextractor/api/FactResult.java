package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** Typed candidate result for one requested kernel fact. */
public record FactResult<T extends FactValue>(FactState state, boolean complete,
        List<ValueCandidate<T>> candidates, List<FactAttempt> attempts,
        List<StableCode> diagnostics, List<SupportingFact<?>> supportingFacts,
        List<RecoveredCandidate<T>> recoveredCandidates) {
    public FactResult(FactState state, boolean complete, List<ValueCandidate<T>> candidates,
            List<FactAttempt> attempts, List<StableCode> diagnostics) {
        this(state, complete, candidates, attempts, diagnostics, List.of(), List.of());
    }
    public FactResult(FactState state, boolean complete, List<ValueCandidate<T>> candidates,
            List<FactAttempt> attempts, List<StableCode> diagnostics,
            List<SupportingFact<?>> supportingFacts) {
        this(state, complete, candidates, attempts, diagnostics, supportingFacts, List.of());
    }
    public FactResult {
        ModelSupport.require(state, "state");
        candidates = ModelSupport.copyList(candidates, "candidates");
        attempts = ModelSupport.copyList(attempts, "attempts");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        supportingFacts = ModelSupport.copyList(supportingFacts, "supportingFacts");
        recoveredCandidates = ModelSupport.copyList(recoveredCandidates, "recoveredCandidates");
        boolean ownInvalid = state == FactState.INVALID
                || state != FactState.PARTIAL && !diagnostics.isEmpty();
        boolean ownFailed = state == FactState.FAILED;
        boolean ownConflict = state == FactState.CONFLICT;
        boolean ownPartial = state == FactState.PARTIAL;
        java.util.LinkedHashSet<StableCode> allDiagnostics = new java.util.LinkedHashSet<>(diagnostics);
        boolean hiddenFailed = false;
        boolean hiddenInvalid = false;
        boolean hiddenConflict = false;
        for (SupportingFact<?> supporting : supportingFacts) {
            FactResult<?> nested = supporting.result();
            allDiagnostics.addAll(nested.diagnostics());
            hiddenInvalid |= nested.state() == FactState.INVALID;
            hiddenFailed |= nested.state() == FactState.FAILED;
            hiddenConflict |= nested.state() == FactState.CONFLICT;
            complete &= nested.complete();
        }
        diagnostics = List.copyOf(allDiagnostics);
        if (ownInvalid || hiddenInvalid) state = FactState.INVALID;
        else if (ownFailed || hiddenFailed) state = FactState.FAILED;
        else if (ownConflict || hiddenConflict) state = FactState.CONFLICT;
        else if (ownPartial) state = FactState.PARTIAL;
        if (state == FactState.INVALID || state == FactState.FAILED || state == FactState.PARTIAL || hiddenConflict)
            complete = false;
        boolean uniqueValues = candidates.stream().map(ValueCandidate::value).distinct().count() == candidates.size();
        boolean supportedConflict = hiddenConflict;
        if (!uniqueValues || state == FactState.VALUE && candidates.size() != 1
                || state == FactState.CONFLICT && !(candidates.size() >= 2
                        || !complete && supportedConflict)
                || (state == FactState.NO_CANDIDATE || state == FactState.UNSUPPORTED) && !candidates.isEmpty()
                || (state == FactState.FAILED || state == FactState.INVALID || state == FactState.UNSUPPORTED)
                        && complete
                || state == FactState.PARTIAL && (complete || !candidates.isEmpty()))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "result");
    }

    public boolean usable() {
        return state == FactState.VALUE && complete && !candidates.isEmpty() && candidates.get(0).policySatisfied();
    }
    @Override public boolean equals(Object other) { return SupportStructure.graphEquals(this, other); }
    @Override public int hashCode() { return SupportStructure.graphHash(this, () -> {}); }
}
