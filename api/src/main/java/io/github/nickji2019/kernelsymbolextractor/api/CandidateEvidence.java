package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** One raw observation, identified by its original call, source and observation order. */
public record CandidateEvidence(int callOrdinal, int sourceOrdinal, int observationOrdinal,
        ProviderKind providerKind, SourceKind sourceKind, DetectedFormat detectedFormat,
        ProbeSpec probe, EvidenceLocation location, List<SupportObservation> supports) {
    public CandidateEvidence {
        if (callOrdinal < 0 || sourceOrdinal < 0 || observationOrdinal < 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "ordinal");
        ModelSupport.require(providerKind, "providerKind");
        ModelSupport.require(sourceKind, "sourceKind");
        ModelSupport.require(detectedFormat, "detectedFormat");
        ModelSupport.require(probe, "probe");
        ModelSupport.require(location, "location");
        supports = ModelSupport.copyList(supports, "supports");
    }
}
