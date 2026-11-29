package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;
import java.util.Optional;

/** A bounded supporting observation nested under the candidate it supports. */
public record SupportObservation(ProbeSpec probe, FactValue value, EvidenceLocation location,
        EvidenceFamily family, List<SupportObservation> supports,
        Optional<DependencyLink> dependencyLink) {
    public SupportObservation(ProbeSpec probe, FactValue value, EvidenceLocation location,
            EvidenceFamily family, List<SupportObservation> supports) {
        this(probe, value, location, family, supports, Optional.empty());
    }
    public SupportObservation {
        ModelSupport.require(probe, "probe");
        ModelSupport.require(value, "value");
        ModelSupport.require(location, "location");
        ModelSupport.require(family, "family");
        supports = ModelSupport.copyList(supports, "supports");
        ModelSupport.require(dependencyLink, "dependencyLink");
    }
}
