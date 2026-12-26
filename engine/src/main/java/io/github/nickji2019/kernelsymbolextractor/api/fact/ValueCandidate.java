package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * One distinct value and the evidence for it. A candidate can satisfy the
 * query's policy while another candidate conflicts with it. Check the enclosing
 * {@link FactResult#usable()} before consuming a value.
 *
 * @param <T>             the value type declared by the query
 * @param value           the value shared by the observations in this candidate
 * @param evidenceLevel   classification of the evidence by method family and recipe
 * @param policySatisfied whether this candidate's evidence meets the query's requirements
 * @param evidence        nonempty list of observations supporting the value
 */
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

    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {
        });
    }
}
