/*
 * Provides provenance and support observations for a candidate fact value.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;
import java.util.Optional;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWitnessSelection;

/** One observation with direct references to its source and supporting observations. */
public record CandidateEvidence(
        FactKind factKind,
        EvidenceMethod method,
        SourceAttempt source,
        EvidenceLocation location,
        List<SupportObservation> supports,
        Optional<CodeRuleObservation> codeRule,
        Optional<CodeWitnessSelection> codeSelection)
        implements FactEvidence {
    /**
     * Requires the candidate kind, evidence method, source, location, and support list.
     *
     * @param factKind fact kind
     * @param method evidence method
     * @param source source attempt for the evidence
     * @param location source location
     * @param supports supporting observations
     */
    public CandidateEvidence(
            FactKind factKind,
            EvidenceMethod method,
            SourceAttempt source,
            EvidenceLocation location,
            List<SupportObservation> supports) {
        this(factKind, method, source, location, supports, Optional.empty(), Optional.empty());
    }

    /** Validates evidence metadata and copies support observations into an immutable list. */
    public CandidateEvidence {
        ModelSupport.require(factKind, "factKind");
        ModelSupport.require(method, "method");
        ModelSupport.require(source, "source");
        ModelSupport.require(location, "location");
        supports = ModelSupport.copyList(supports, "supports");
        ModelSupport.require(codeRule, "codeRule");
        ModelSupport.require(codeSelection, "codeSelection");
        boolean code = method.providerKind() == ProviderKind.ARM64_DISASSEMBLY;
        if (code != (method.family() == EvidenceFamily.CODE_ANALYSIS)
                || code != codeRule.isPresent()
                || code != codeSelection.isPresent())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "codeEvidence");
        if (code) {
            var observation = codeRule.get();
            FactKind expected =
                    observation.rule()
                                    instanceof
                                    io.github.nickji2019.kernelsymbolextractor.api.code
                                            .CodePredicateRule
                            ? FactKind.CODE_PREDICATE
                            : FactKind.MEMBER_OFFSET;
            if (factKind != expected
                    || observation.terminal() != CodeRuleObservation.Terminal.MATCH
                    || observation.semanticProof().isEmpty()
                    || codeSelection.get().witnessIndexes().stream()
                            .anyMatch(
                                    i -> i >= observation.semanticProof().get().witnesses().size()))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "codeEvidence");
        }
        if (!method.supports(factKind) || source.state() != SourceState.READY)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "evidence");
    }

    /**
     * Returns the provider kind associated with this evidence method.
     *
     * @return provider kind that produced the evidence
     */
    public ProviderKind providerKind() {
        return method.providerKind();
    }

    /**
     * Returns the evidence family associated with this evidence method.
     *
     * @return evidence family that produced the evidence
     */
    public EvidenceFamily family() {
        return method.family();
    }

    /**
     * Returns the source kind that produced this evidence.
     *
     * @return source kind associated with the evidence
     */
    public SourceKind sourceKind() {
        return source.sourceKind();
    }

    /**
     * Returns the detected artifact format for this evidence source.
     *
     * @return detected format associated with the evidence
     */
    public DetectedFormat detectedFormat() {
        return source.detectedFormat();
    }
}
