package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;
import java.util.Map;

/** Builds the immutable per-report candidate index at most once. */
final class ProviderCandidateCache {
    private final ExtractionRequestSet request;
    private final ProviderReport provider;
    private volatile Map<String, CandidateResult<FactValue>> facts;

    ProviderCandidateCache(ExtractionRequestSet request, ProviderReport provider) {
        this.request = request;
        this.provider = provider;
    }

    FactLookup<FactValue> fact(String key) {
        Map<String, CandidateResult<FactValue>> ready = facts;
        if (ready == null) {
            synchronized (this) {
                ready = facts;
                if (ready == null) {
                    ready = CandidateProjection.project(request,
                            List.of(new ProviderAttempt.Completed(0, provider)));
                    facts = ready;
                }
            }
        }
        CandidateResult<FactValue> found = ready.get(key);
        return found == null ? new FactLookup.NotRequested<>() : found;
    }
}
