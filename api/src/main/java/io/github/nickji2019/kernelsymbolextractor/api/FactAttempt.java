package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** One typed query's relationship to an attempted provider call or source. */
public sealed interface FactAttempt permits FactAttempt.FromSource,
        FactAttempt.FromProvider, FactAttempt.NoInput {
    FactQuery<?> query();
    State state();
    StableCode reason();

    enum State { CANDIDATE, MISS, UNAVAILABLE, FAILED, SKIPPED, NO_INPUT }

    record FromSource(FactQuery<?> query, SourceAttempt source, State state,
            StableCode reason) implements FactAttempt {
        public FromSource {
            ModelSupport.require(query, "query");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            if (state == State.NO_INPUT || !query.scope().equals(source.scope())) invalid();
        }
    }

    record FromProvider(FactQuery<?> query, ProviderAttempt provider, State state,
            StableCode reason) implements FactAttempt {
        public FromProvider {
            ModelSupport.require(query, "query");
            ModelSupport.require(provider, "provider");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            if (state == State.NO_INPUT) invalid();
        }
    }

    record NoInput(FactQuery<?> query, StableCode reason) implements FactAttempt {
        public NoInput {
            ModelSupport.require(query, "query");
            ModelSupport.require(reason, "reason");
        }
        @Override public State state() { return State.NO_INPUT; }
    }

    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "attempt");
    }
}
