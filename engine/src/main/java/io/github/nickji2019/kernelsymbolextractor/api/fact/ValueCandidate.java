/*
 * Carries one candidate fact value, evidence level, policy result, and evidence list.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * One distinct value and the evidence for it. A candidate can satisfy the query's policy while
 * another candidate conflicts with it. Check the enclosing {@link FactResult#usable()} before
 * consuming a value.
 *
 * @param <T> the value type declared by the query
 * @param value the value shared by the observations in this candidate
 * @param evidenceLevel classification of the evidence by method family and recipe
 * @param policySatisfied whether this candidate's evidence meets the query's requirements
 * @param evidence nonempty list of observations supporting the value
 */
public record ValueCandidate<T extends FactValue>(
        T value,
        VerificationLevel evidenceLevel,
        boolean policySatisfied,
        List<FactEvidence> evidence) {
    /**
     * Creates a candidate from evidence items supplied as varargs.
     *
     * @param value fact value
     * @param evidenceLevel verification level of the evidence
     * @param policySatisfied whether the verification policy is satisfied
     * @param evidence evidence supporting the candidate
     */
    public ValueCandidate(
            T value,
            VerificationLevel evidenceLevel,
            boolean policySatisfied,
            FactEvidence... evidence) {
        this(value, evidenceLevel, policySatisfied, List.of(evidence));
    }

    /**
     * Creates a candidate from a collection of evidence items.
     *
     * @param value fact value
     * @param evidenceLevel verification level of the evidence
     * @param policySatisfied whether the verification policy is satisfied
     * @param evidence evidence supporting the candidate
     */
    public ValueCandidate(
            T value,
            VerificationLevel evidenceLevel,
            boolean policySatisfied,
            Collection<? extends FactEvidence> evidence) {
        this(value, evidenceLevel, policySatisfied, new ArrayList<>(evidence));
    }

    /** Validates and copies candidate value and evidence metadata. */
    public ValueCandidate {
        ModelSupport.require(value, "value");
        ModelSupport.require(evidenceLevel, "evidenceLevel");
        evidence = ModelSupport.copyList(evidence, "evidence");
        if (evidence.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "evidence");
    }

    /**
     * Compares candidates by value, verification metadata, and evidence.
     *
     * @param other object to compare with this candidate
     * @return whether the supplied object is equal to this value
     */
    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    /**
     * Hashes candidate value, verification metadata, and evidence.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {});
    }
}
