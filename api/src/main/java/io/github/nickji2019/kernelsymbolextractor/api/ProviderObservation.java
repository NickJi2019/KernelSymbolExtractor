package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;

/** One requested probe result within a single SourceReport. */
public sealed interface ProviderObservation permits ProviderObservation.Candidate,
        ProviderObservation.Miss, ProviderObservation.Unavailable, ProviderObservation.Failed {
    String factKey();
    ProbeSpec probe();

    record Candidate(String factKey, ProbeSpec probe, FactValue value, EvidenceLocation location,
            List<SupportObservation> supports) implements ProviderObservation {
        public Candidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            supports = ModelSupport.copyList(supports, "supports");
        }
    }
    record Miss(String factKey, ProbeSpec probe, StableCode reason) implements ProviderObservation {
        public Miss {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }
    record Unavailable(String factKey, ProbeSpec probe, StableCode reason) implements ProviderObservation {
        public Unavailable {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }
    record Failed(String factKey, ProbeSpec probe, StableCode reason) implements ProviderObservation {
        public Failed {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }
}
