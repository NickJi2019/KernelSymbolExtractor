package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;

/** One observation with direct references to its source and supporting observations. */
public record CandidateEvidence(FactKind factKind, EvidenceMethod method, SourceAttempt source,
        EvidenceLocation location, List<SupportObservation> supports,
        java.util.Optional<CodeRuleObservation> codeRule) implements FactEvidence {
    public CandidateEvidence(FactKind factKind, EvidenceMethod method, SourceAttempt source,
            EvidenceLocation location, List<SupportObservation> supports) {
        this(factKind, method, source, location, supports, java.util.Optional.empty());
    }
    public CandidateEvidence {
        ModelSupport.require(factKind, "factKind");
        ModelSupport.require(method, "method");
        ModelSupport.require(codeRule, "codeRule");
        if (codeRule.isPresent() && (method.providerKind() != ProviderKind.ARM64_DISASSEMBLY
                || codeRule.get().terminal() != CodeRuleObservation.Terminal.MATCH))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "codeRule");
        ModelSupport.require(source, "source");
        ModelSupport.require(location, "location");
        supports = ModelSupport.copyList(supports, "supports");
        if (!method.supports(factKind) || source.state() != SourceState.READY)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "evidence");
    }

    public ProviderKind providerKind() { return method.providerKind(); }
    public EvidenceFamily family() { return method.family(); }
    public SourceKind sourceKind() { return source.sourceKind(); }
    public DetectedFormat detectedFormat() { return source.detectedFormat(); }
}
