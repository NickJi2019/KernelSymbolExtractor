/*
 * Represents a result of resolving probe candidates, including value, conflict and terminal
 * states.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Raw probe candidates and the outcome of every source, before fact policy.
 *
 * @param <T> fact value type
 * @param candidateResolution resolution of the candidate values
 * @param sources per-source probe results included in the lookup
 */
public record ProbeLookup<T extends FactValue>(
        CandidateResolution<T> candidateResolution, List<SourceProbeResult<T>> sources) {
    /** Validates a probe lookup and stores its candidate resolutions. */
    public ProbeLookup {
        ModelSupport.require(candidateResolution, "candidateResolution");
        sources = ModelSupport.copyList(sources, "sources");
        if (candidateResolution instanceof NotRequested<?> && !sources.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sources");
    }

    /**
     * Represents the possible outcomes when resolving a requested fact's candidates.
     *
     * @param <T> fact value type
     */
    public sealed interface CandidateResolution<T extends FactValue>
            permits Value, Conflict, NoCandidate, Invalid, NotRequested {}

    /**
     * Carries the unique resolved fact value.
     *
     * @param <T> fact value type
     * @param value fact value
     */
    public record Value<T extends FactValue>(T value) implements CandidateResolution<T> {
        /** Stores the resolved non-null value. */
        public Value {
            ModelSupport.require(value, "value");
        }
    }

    /**
     * Carries the values that conflict for a requested fact.
     *
     * @param <T> fact value type
     * @param values candidate fact values
     */
    public record Conflict<T extends FactValue>(List<T> values) implements CandidateResolution<T> {
        /** Requires and stores the candidate values establishing a conflict. */
        public Conflict {
            values = ModelSupport.copyList(values, "values");
        }
    }

    /**
     * Indicates that no provider produced a candidate for the requested probe.
     *
     * @param <T> fact value type
     */
    public record NoCandidate<T extends FactValue>() implements CandidateResolution<T> {}

    /**
     * Indicates that provider results for the requested probe failed contract validation.
     *
     * @param <T> fact value type
     */
    public record Invalid<T extends FactValue>() implements CandidateResolution<T> {}

    /**
     * Indicates that the requested probe was not included in the request.
     *
     * @param <T> fact value type
     */
    public record NotRequested<T extends FactValue>() implements CandidateResolution<T> {}
}
