package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** One requested probe result within a single SourceReport. */
public sealed interface ProviderObservation permits ProviderObservation.Candidate,
        ProviderObservation.Miss, ProviderObservation.Unavailable, ProviderObservation.Failed,
        ProviderObservation.RecoveryCandidate {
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

    record RecoveryCandidate(String factKey, ProbeSpec probe, FactValue value,
            EvidenceLocation location, RecoveryStatus status, DamageObservation damage)
            implements ProviderObservation {
        public RecoveryCandidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(status, "status");
            ModelSupport.require(damage, "damage");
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
