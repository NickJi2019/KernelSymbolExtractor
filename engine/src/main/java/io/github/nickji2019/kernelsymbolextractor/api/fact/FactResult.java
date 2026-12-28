/*
 * Stores one fact's state, candidate values, attempts, diagnostics, and supporting facts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * The result for one query. Use {@link #usable()} to decide whether to take the sole candidate's
 * value. The state, completeness and evidence answer different questions.
 *
 * <p>A {@link FactState#VALUE} result has one candidate. It can still be incomplete or have
 * insufficient evidence for the requested policy. Conversely, a complete search can end with no
 * candidate or with conflicting values. A conflict in a supporting fact can also leave a result in
 * conflict even when it has fewer than two candidates of its own.
 *
 * <p>For {@link FactState#PARTIAL}, the ordinary candidate list is empty. Inspect {@link
 * #recoveredCandidates()} for observations retained from damaged input and {@link #diagnostics()}
 * for details.
 *
 * @param <T> the value type declared by the query
 * @param state the query's outcome after accounting for supporting facts
 * @param complete whether coverage is complete for this query and its supporting facts
 * @param candidates distinct values and their evidence, with no preference implied by order
 * @param attempts query-specific records of provider, source or missing-input outcomes
 * @param diagnostics diagnostic codes, including those from supporting facts
 * @param supportingFacts results used to derive or explain this result
 * @param recoveredCandidates observations retained with their recovery and damage information
 */
public record FactResult<T extends FactValue>(
        FactState state,
        boolean complete,
        List<ValueCandidate<T>> candidates,
        List<FactAttempt> attempts,
        List<StableCode> diagnostics,
        List<SupportingFact<?>> supportingFacts,
        List<RecoveredCandidate<T>> recoveredCandidates) {
    /**
     * Creates a fact result without explicit supporting facts.
     *
     * @param state fact state
     * @param complete whether the result is complete
     * @param candidates candidate values
     * @param attempts query attempts
     * @param diagnostics diagnostic codes
     */
    public FactResult(
            FactState state,
            boolean complete,
            List<ValueCandidate<T>> candidates,
            List<FactAttempt> attempts,
            List<StableCode> diagnostics) {
        this(state, complete, candidates, attempts, diagnostics, List.of(), List.of());
    }

    /**
     * Creates a fact result with candidate evidence and an explicit support graph.
     *
     * @param state fact state
     * @param complete whether the result is complete
     * @param candidates candidate values
     * @param attempts query attempts
     * @param diagnostics diagnostic codes
     * @param supportingFacts supporting facts
     */
    public FactResult(
            FactState state,
            boolean complete,
            List<ValueCandidate<T>> candidates,
            List<FactAttempt> attempts,
            List<StableCode> diagnostics,
            List<SupportingFact<?>> supportingFacts) {
        this(state, complete, candidates, attempts, diagnostics, supportingFacts, List.of());
    }

    /**
     * Validates state consistency, candidates, attempts, diagnostics, and support relationships.
     */
    public FactResult {
        ModelSupport.require(state, "state");
        candidates = ModelSupport.copyList(candidates, "candidates");
        attempts = ModelSupport.copyList(attempts, "attempts");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        supportingFacts = ModelSupport.copyList(supportingFacts, "supportingFacts");
        recoveredCandidates = ModelSupport.copyList(recoveredCandidates, "recoveredCandidates");
        boolean ownInvalid =
                state == FactState.INVALID || state != FactState.PARTIAL && !diagnostics.isEmpty();
        boolean ownFailed = state == FactState.FAILED;
        boolean ownConflict = state == FactState.CONFLICT;
        boolean ownPartial = state == FactState.PARTIAL;
        java.util.LinkedHashSet<StableCode> allDiagnostics =
                new java.util.LinkedHashSet<>(diagnostics);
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
        if (state == FactState.INVALID
                || state == FactState.FAILED
                || state == FactState.PARTIAL
                || hiddenConflict) complete = false;
        boolean uniqueValues =
                candidates.stream().map(ValueCandidate::value).distinct().count()
                        == candidates.size();
        boolean supportedConflict = hiddenConflict;
        if (!uniqueValues
                || state == FactState.VALUE && candidates.size() != 1
                || state == FactState.CONFLICT
                        && !(candidates.size() >= 2 || !complete && supportedConflict)
                || (state == FactState.NO_CANDIDATE || state == FactState.UNSUPPORTED)
                        && !candidates.isEmpty()
                || (state == FactState.FAILED
                                || state == FactState.INVALID
                                || state == FactState.UNSUPPORTED)
                        && complete
                || state == FactState.PARTIAL && (complete || !candidates.isEmpty()))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "result");
    }

    /**
     * Tests whether this result supplies a value under the query's verification policy. A recovered
     * observation alone cannot satisfy this check.
     *
     * @return true for a unique policy-satisfying value with complete coverage or qualified
     *     local Code support; recovered observations remain unusable
     */
    public boolean usable() {
        return state == FactState.VALUE
                && (complete || io.github.nickji2019.kernelsymbolextractor.api.internal.LocalCodeEvidence.qualifiedWithoutCoverage(this))
                && !candidates.isEmpty()
                && candidates.get(0).policySatisfied();
    }

    /**
     * Compares result contents, including its candidate and support evidence.
     *
     * @param other object to compare
     * @return whether this value is equal to the specified object
     */
    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    /**
     * Hashes the same state and evidence used by equality.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {});
    }
}
