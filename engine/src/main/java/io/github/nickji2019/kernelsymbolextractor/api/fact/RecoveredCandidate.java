/*
 * Pairs a recovered fact value with evidence and recovery metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A value retained from a damaged source. The recovery status describes what could be established
 * about this observation. A value unique within one occurrence can still have unresolved
 * alternatives elsewhere.
 *
 * @param <T> the query's value type
 * @param query the query for which the observation was retained
 * @param value the value observed in the damaged source
 * @param evidence provenance and recovery status of the observation
 * @param damage description of the damage affecting the source
 * @see FactResult#recoveredCandidates()
 * @see FactResult#usable()
 */
public record RecoveredCandidate<T extends FactValue>(
        FactQuery<T> query, T value, RecoveryEvidence evidence, DamageObservation damage) {
    /** Validates the recovered candidate's value, evidence, and status. */
    public RecoveredCandidate {
        ModelSupport.require(query, "query");
        ModelSupport.require(value, "value");
        ModelSupport.require(evidence, "evidence");
        ModelSupport.require(damage, "damage");
        if (!query.valueClass().isInstance(value)
                || evidence.method().providerKind() != ProviderKind.BTF)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "recovery");
    }
}
