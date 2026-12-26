/*
 * Defines the state and result payload returned by probing one source.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;

/**
 * One source's raw response to a requested probe.
 *
 * @param <T> fact value type returned by this source probe result
 */
public sealed interface SourceProbeResult<T extends FactValue>
        permits SourceProbeResult.Candidates,
                SourceProbeResult.Miss,
                SourceProbeResult.Unavailable,
                SourceProbeResult.Failed {
    /**
     * Returns the state reached while probing the source.
     *
     * @return source or probe state
     */
    SourceState state();

    /**
     * Carries all candidate values found for a source in the reported state.
     *
     * @param <T> fact value type
     * @param state state of the source or probe
     * @param values candidate fact values
     */
    record Candidates<T extends FactValue>(SourceState state, List<T> values)
            implements SourceProbeResult<T> {
        /** Validates and stores a source state and immutable candidate list. */
        public Candidates {
            ModelSupport.require(state, "state");
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "values");
        }
    }

    /**
     * Carries the reason a source probe produced no candidate.
     *
     * @param <T> fact value type
     * @param state state of the source or probe
     * @param reason stable explanation code
     */
    record Miss<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        /** Validates a source state and stable miss reason. */
        public Miss {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Carries the reason a source probe could not be attempted.
     *
     * @param <T> fact value type
     * @param state state of the source or probe
     * @param reason stable explanation code
     */
    record Unavailable<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        /** Validates a source state and stable unavailability reason. */
        public Unavailable {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Carries the reason a source probe failed.
     *
     * @param <T> fact value type
     * @param state state of the source or probe
     * @param reason stable explanation code
     */
    record Failed<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        /** Validates a source state and stable failure reason. */
        public Failed {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }
}
