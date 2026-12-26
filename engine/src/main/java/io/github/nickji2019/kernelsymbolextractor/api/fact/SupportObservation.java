package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.List;
import java.util.Optional;

/**
 * An observation nested in a candidate's evidence. Follow {@link #supports()}
 * to inspect the observations behind this one. A result can also expose
 * separate query results through {@link FactResult#supportingFacts()}.
 *
 * @param query          the query addressed by this observation
 * @param value          the observed value
 * @param method         the evidence method used for the observation
 * @param location       where the evidence was observed
 * @param source         the source attempt, when explicitly recorded
 * @param supports       observations supporting this one
 * @param dependencyLink the associated query and candidate, when recorded
 */
public record SupportObservation(FactQuery<?> query, FactValue value, EvidenceMethod method,
                                 EvidenceLocation location, Optional<SourceAttempt> source,
                                 List<SupportObservation> supports,
                                 Optional<DependencyLink> dependencyLink) {
    public SupportObservation(FactQuery<?> query, FactValue value, EvidenceMethod method,
                              EvidenceLocation location, List<SupportObservation> supports) {
        this(query, value, method, location, Optional.empty(), supports, Optional.empty());
    }

    public SupportObservation(FactQuery<?> query, FactValue value, EvidenceMethod method,
                              EvidenceLocation location, SourceAttempt source, List<SupportObservation> supports,
                              Optional<DependencyLink> dependencyLink) {
        this(query, value, method, location, Optional.of(ModelSupport.require(source, "source")),
                supports, dependencyLink);
    }

    public SupportObservation(FactQuery<?> query, FactValue value, EvidenceMethod method,
                              EvidenceLocation location, List<SupportObservation> supports,
                              Optional<DependencyLink> dependencyLink) {
        this(query, value, method, location, Optional.empty(), supports, dependencyLink);
    }

    public SupportObservation(FactQuery<?> query, FactValue value, EvidenceMethod method,
                              EvidenceLocation location, SourceAttempt source, List<SupportObservation> supports) {
        this(query, value, method, location, source, supports, Optional.empty());
    }

    public SupportObservation {
        ModelSupport.require(query, "query");
        ModelSupport.require(value, "value");
        ModelSupport.require(method, "method");
        ModelSupport.require(location, "location");
        ModelSupport.require(source, "source");
        supports = ModelSupport.copyList(supports, "supports");
        ModelSupport.require(dependencyLink, "dependencyLink");
        if (!method.supports(query) || (source.isPresent() && !query.scope().equals(source.get().scope()))
                || (source.isPresent() && (source.get().state() != SourceState.READY
                || source.get().providerAttempt().kind() != method.providerKind()))
                || (location instanceof EvidenceLocation.ViewAndLeaf view
                && source.orElse(null) != view.source()))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "method");
        if (dependencyLink.isPresent() && !dependencyLink.get().query().equals(query))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "dependencyLink");
    }

    /**
     * @return the family of this observation's evidence method
     */
    public EvidenceFamily family() {
        return method.family();
    }

    @Override
    public boolean equals(Object other) {
        return SupportStructure.equals(this, other);
    }

    @Override
    public int hashCode() {
        return SupportStructure.hash(this);
    }
}
