package io.github.nickji2019.kernelsymbolextractor.api;

/** Immutable value found in a damaged source, with explicit damage and certainty. */
public record RecoveredCandidate<T extends FactValue>(FactQuery<T> query, T value,
        RecoveryEvidence evidence, DamageObservation damage) {
    public RecoveredCandidate {
        ModelSupport.require(query, "query");
        ModelSupport.require(value, "value");
        ModelSupport.require(evidence, "evidence");
        ModelSupport.require(damage, "damage");
        if (!query.valueClass().isInstance(value) || evidence.method().providerKind() != ProviderKind.BTF)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "recovery");
    }
}
