package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** One source's answer to one requested probe, including missing input. */
public record FactAttempt(int callOrdinal, int sourceOrdinal, int probeOrdinal,
        State state, StableCode reason) {
    public FactAttempt {
        if (callOrdinal < -1 || sourceOrdinal < -1 || probeOrdinal < 0
                || (callOrdinal == -1 && sourceOrdinal != -1))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "ordinal");
        ModelSupport.require(state, "state");
        ModelSupport.require(reason, "reason");
    }
    public enum State { CANDIDATE, MISS, UNAVAILABLE, FAILED, SKIPPED, NO_INPUT }
}
