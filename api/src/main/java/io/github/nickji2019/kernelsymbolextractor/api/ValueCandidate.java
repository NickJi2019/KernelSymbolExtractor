package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** One distinct typed value and all evidence that produced it. */
public record ValueCandidate<T extends FactValue>(T value, VerificationLevel confidence,
        boolean policySatisfied, List<CandidateEvidence> evidence) {
    public ValueCandidate {
        ModelSupport.require(value, "value");
        ModelSupport.require(confidence, "confidence");
        evidence = ModelSupport.copyList(evidence, "evidence");
        if (evidence.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "evidence");
    }
}
