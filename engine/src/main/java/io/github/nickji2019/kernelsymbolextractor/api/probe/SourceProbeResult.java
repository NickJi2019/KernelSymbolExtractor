package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;

/**
 * One source's raw response to a requested probe.
 */
public sealed interface SourceProbeResult<T extends FactValue> permits SourceProbeResult.Candidates,
        SourceProbeResult.Miss, SourceProbeResult.Unavailable, SourceProbeResult.Failed {
    SourceState state();

    record Candidates<T extends FactValue>(SourceState state, List<T> values)
            implements SourceProbeResult<T> {
        public Candidates {
            ModelSupport.require(state, "state");
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty())
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "values");
        }
    }

    record Miss<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        public Miss {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }

    record Unavailable<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        public Unavailable {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }

    record Failed<T extends FactValue>(SourceState state, StableCode reason)
            implements SourceProbeResult<T> {
        public Failed {
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }
}
