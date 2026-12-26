package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;

import java.util.List;

/**
 * Evidence carried by a candidate, including values retained from damaged sources.
 */
public sealed interface FactEvidence permits CandidateEvidence, RecoveryEvidence {
    EvidenceMethod method();

    SourceAttempt source();

    EvidenceLocation location();

    default List<SupportObservation> supports() {
        return List.of();
    }

    default ProviderKind providerKind() {
        return method().providerKind();
    }

    default EvidenceFamily family() {
        return method().family();
    }

    default SourceKind sourceKind() {
        return source().sourceKind();
    }

    default DetectedFormat detectedFormat() {
        return source().detectedFormat();
    }
}
