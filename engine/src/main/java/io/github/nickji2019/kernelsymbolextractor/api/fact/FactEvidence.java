/*
 * Defines the provenance and support metadata attached to each candidate value.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;

import java.util.List;

/** Evidence carried by a candidate, including values retained from damaged sources. */
public sealed interface FactEvidence permits CandidateEvidence, RecoveryEvidence {
    /**
     * Returns the method by which this candidate was established.
     *
     * @return evidence method
     */
    EvidenceMethod method();

    /**
     * Returns the source attempt that produced this evidence.
     *
     * @return source attempt associated with the evidence
     */
    SourceAttempt source();

    /**
     * Returns the location within or derived from the source.
     *
     * @return evidence location
     */
    EvidenceLocation location();

    /**
     * Returns the supporting observations used to derive or corroborate this evidence.
     *
     * @return support observations for the evidence
     */
    default List<SupportObservation> supports() {
        return List.of();
    }

    /**
     * Returns the provider kind associated with the evidence method.
     *
     * @return provider kind associated with the evidence
     */
    default ProviderKind providerKind() {
        return method().providerKind();
    }

    /**
     * Returns the evidence family associated with the evidence method.
     *
     * @return evidence family associated with the evidence
     */
    default EvidenceFamily family() {
        return method().family();
    }

    /**
     * Returns the source kind associated with the source attempt.
     *
     * @return source kind associated with the evidence
     */
    default SourceKind sourceKind() {
        return source().sourceKind();
    }

    /**
     * Returns the detected format associated with the source attempt.
     *
     * @return detected source format
     */
    default DetectedFormat detectedFormat() {
        return source().detectedFormat();
    }
}
