package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;
import java.util.Collection;
import java.util.ArrayList;

/** One distinct typed value and all evidence that produced it. */
public record ValueCandidate<T extends FactValue>(T value, VerificationLevel evidenceLevel,
        boolean policySatisfied, List<FactEvidence> evidence) {
    public ValueCandidate(T value, VerificationLevel evidenceLevel, boolean policySatisfied,
            FactEvidence... evidence) {
        this(value, evidenceLevel, policySatisfied, List.of(evidence));
    }
    public ValueCandidate(T value, VerificationLevel evidenceLevel, boolean policySatisfied,
            Collection<? extends FactEvidence> evidence) {
        this(value, evidenceLevel, policySatisfied, new ArrayList<>(evidence));
    }
    public ValueCandidate {
        ModelSupport.require(value, "value");
        ModelSupport.require(evidenceLevel, "evidenceLevel");
        evidence = ModelSupport.copyList(evidence, "evidence");
        if (evidence.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "evidence");
    }
    @Override public boolean equals(Object other) { return SupportStructure.graphEquals(this, other); }
    @Override public int hashCode() { return SupportStructure.graphHash(this, () -> {}); }
}
