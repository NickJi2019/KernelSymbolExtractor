package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/**
 * Raw probe candidates and the outcome of every source, before fact policy.
 */
public record ProbeLookup<T extends FactValue>(CandidateResolution<T> candidateResolution,
                                               List<SourceProbeResult<T>> sources) {
    public ProbeLookup {
        ModelSupport.require(candidateResolution, "candidateResolution");
        sources = ModelSupport.copyList(sources, "sources");
        if (candidateResolution instanceof NotRequested<?> && !sources.isEmpty())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "sources");
    }

    public sealed interface CandidateResolution<T extends FactValue> permits Value, Conflict,
            NoCandidate, Invalid, NotRequested {
    }

    public record Value<T extends FactValue>(T value) implements CandidateResolution<T> {
        public Value {
            ModelSupport.require(value, "value");
        }
    }

    public record Conflict<T extends FactValue>(List<T> values) implements CandidateResolution<T> {
        public Conflict {
            values = ModelSupport.copyList(values, "values");
        }
    }

    public record NoCandidate<T extends FactValue>() implements CandidateResolution<T> {
    }

    public record Invalid<T extends FactValue>() implements CandidateResolution<T> {
    }

    public record NotRequested<T extends FactValue>() implements CandidateResolution<T> {
    }
}
