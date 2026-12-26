/*
 * Defines the provider observations emitted for each fact probe.
 */

package io.github.nickji2019.kernelsymbolextractor.api.probe;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** One requested probe result within a single SourceReport. */
public sealed interface ProviderObservation
        permits ProviderObservation.Candidate,
                ProviderObservation.Miss,
                ProviderObservation.Unavailable,
                ProviderObservation.Failed,
                ProviderObservation.RecoveryCandidate {
    /**
     * Returns the fact key associated with this observation.
     *
     * @return probe specification associated with the observation
     */
    String factKey();

    /**
     * Returns the probe associated with this observation.
     *
     * @return probe specification associated with the observation
     */
    ProbeSpec probe();

    /**
     * Records a provider candidate value with its location and supporting observations.
     *
     * @param factKey key of the requested fact
     * @param probe probe specification
     * @param value fact value
     * @param location location of the evidence in its source
     * @param supports supporting observations
     */
    record Candidate(
            String factKey,
            ProbeSpec probe,
            FactValue value,
            EvidenceLocation location,
            List<SupportObservation> supports)
            implements ProviderObservation {
        /** Validates and stores a candidate observation and its support evidence. */
        public Candidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            supports = ModelSupport.copyList(supports, "supports");
        }
    }

    /**
     * Records that the provider found no candidate for a fact probe and gives the reason.
     *
     * @param factKey key of the requested fact
     * @param probe probe specification
     * @param reason stable explanation code
     */
    record Miss(String factKey, ProbeSpec probe, StableCode reason) implements ProviderObservation {
        /** Validates and stores a miss observation and its stable reason code. */
        public Miss {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Records that the provider could not attempt a fact probe and gives the reason.
     *
     * @param factKey key of the requested fact
     * @param probe probe specification
     * @param reason stable explanation code
     */
    record Unavailable(String factKey, ProbeSpec probe, StableCode reason)
            implements ProviderObservation {
        /** Validates and stores an unavailable observation and its stable reason code. */
        public Unavailable {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Records a recovered candidate and the damage observation that qualifies its recovery status.
     *
     * @param factKey key of the requested fact
     * @param probe probe specification
     * @param value fact value
     * @param location location of the evidence in its source
     * @param status recovery status of the candidate
     * @param damage observed damage associated with the recovery candidate
     */
    record RecoveryCandidate(
            String factKey,
            ProbeSpec probe,
            FactValue value,
            EvidenceLocation location,
            RecoveryStatus status,
            DamageObservation damage)
            implements ProviderObservation {
        /** Validates and stores a recovery candidate with its evidence and damage context. */
        public RecoveryCandidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(status, "status");
            ModelSupport.require(damage, "damage");
        }
    }

    /**
     * Records a provider failure for a fact probe with a stable reason code.
     *
     * @param factKey key of the requested fact
     * @param probe probe specification
     * @param reason stable explanation code
     */
    record Failed(String factKey, ProbeSpec probe, StableCode reason)
            implements ProviderObservation {
        /** Validates and stores a failed observation and its stable reason code. */
        public Failed {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(reason, "reason");
        }
    }
}
