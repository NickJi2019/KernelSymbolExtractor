package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** Terminal result of one planned provider call. */
public sealed interface ProviderAttempt permits ProviderAttempt.Completed, ProviderAttempt.Stopped {
    int callOrdinal();
    ProviderKind kind();

    record Completed(int callOrdinal, ProviderReport report) implements ProviderAttempt {
        public Completed {
            if (callOrdinal < 0) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "callOrdinal");
            ModelSupport.require(report, "report");
        }
        @Override public ProviderKind kind() { return report.kind(); }
    }

    record Stopped(int callOrdinal, ProviderKind kind, State state, StableCode reason)
            implements ProviderAttempt {
        public Stopped {
            if (callOrdinal < 0) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "callOrdinal");
            ModelSupport.require(kind, "kind");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
        }
    }

    enum State { REJECTED, FAILED, CANCELLED, SKIPPED }
}
