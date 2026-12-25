package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DependencyLink;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ViewProvenance;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;
import java.util.Set;

/**
 * Internal validated observations from one built-in provider invocation, before ledger assembly.
 *
 * @hidden
 */
public final class ObservationBatch {
    private final AnalysisRequest request;
    private final ExtractorBuildIdentity producer;
    private final ProviderKind kind;
    private final List<FactEntry<?>> entries;
    private final List<ProviderAttempt> attempts;
    private final List<SourceAttempt> sources;

    public ObservationBatch(AnalysisRequest request, ExtractorBuildIdentity producer,
            ProviderKind kind, List<FactEntry<?>> entries, List<ProviderAttempt> attempts,
            List<SourceAttempt> sources) {
        if (request == null || producer == null || kind == null || entries == null
                || attempts == null || sources == null) throw new NullPointerException();
        this.request = request;
        this.producer = producer;
        this.kind = kind;
        this.entries = List.copyOf(entries);
        this.attempts = List.copyOf(attempts);
        this.sources = List.copyOf(sources);
        if (this.entries.size() != request.queries().size()) throw new IllegalArgumentException("entries");
        for (int index = 0; index < this.entries.size(); index++)
            if (this.entries.get(index).query() != request.queries().get(index))
                throw new IllegalArgumentException("entry order");
        if (this.entries.stream().anyMatch(entry -> entry.result() == null))
            throw new IllegalArgumentException("missing result");
        validateClosure(kind, producer, this.entries, this.attempts, this.sources);
    }

    public AnalysisRequest request() { return request; }
    public ExtractorBuildIdentity producer() { return producer; }
    public ProviderKind kind() { return kind; }
    public List<FactEntry<?>> entries() { return entries; }
    public List<ProviderAttempt> attempts() { return attempts; }
    public List<SourceAttempt> sources() { return sources; }

    public FactResult<?> resultOrNull(FactQuery<?> query) {
        for (FactEntry<?> entry : entries) if (entry.query().equals(query)) return entry.result();
        return null;
    }

    private static void validateClosure(ProviderKind kind, ExtractorBuildIdentity producer,
            List<FactEntry<?>> entries, List<ProviderAttempt> attempts, List<SourceAttempt> sources) {
        Set<ProviderAttempt> providerAttempts = identitySet();
        providerAttempts.addAll(attempts);
        Set<SourceAttempt> sourceAttempts = identitySet();
        sourceAttempts.addAll(sources);
        for (ProviderAttempt attempt : attempts)
            if (attempt.kind() != kind || !attempt.producer().equals(producer))
                throw new IllegalArgumentException("provider attempt identity");
        for (SourceAttempt source : sources)
            if (source.providerAttempt() == null || !providerAttempts.contains(source.providerAttempt()))
                throw new IllegalArgumentException("source attempt closure");
        Set<FactResult<?>> supportingActive = identitySet();
        Set<FactResult<?>> supportingValidated = identitySet();
        Set<SupportObservation> supportActive = identitySet();
        for (FactEntry<?> entry : entries)
            for (SupportingFact<?> support : entry.result().supportingFacts())
                prevalidateSupportingResult(support.query(), support.result(), supportingActive,
                        supportingValidated, supportActive);
        Set<SourceAttempt> permittedExternalSources = identitySet();
        Set<FactResult<?>> supportingVisited = identitySet();
        for (FactEntry<?> entry : entries)
            collectSupportingSources(entry.result(), permittedExternalSources, supportingVisited);
        Set<FactResult<?>> dependencyActive = identitySet();
        Set<FactResult<?>> dependencyDone = identitySet();
        for (FactEntry<?> entry : entries)
            for (SupportingFact<?> support : entry.result().supportingFacts())
                validateResult(kind, support.query(), support.result(), providerAttempts, sourceAttempts,
                        permittedExternalSources, dependencyActive, dependencyDone, false);
        Set<FactResult<?>> active = identitySet();
        Set<FactResult<?>> done = identitySet();
        for (FactEntry<?> entry : entries) validateResult(kind, entry.query(), entry.result(), providerAttempts,
                sourceAttempts, permittedExternalSources, active, done, true);
    }

    private static void validateResult(ProviderKind kind, FactQuery<?> query, FactResult<?> result,
            Set<ProviderAttempt> providerAttempts, Set<SourceAttempt> sourceAttempts,
            Set<SourceAttempt> permittedExternalSources,
            Set<FactResult<?>> active, Set<FactResult<?>> done, boolean local) {
        if (done.contains(result)) return;
        if (!active.add(result)) throw new IllegalArgumentException("observation cycle");
        for (FactAttempt attempt : result.attempts()) {
            if (!attempt.query().equals(query)) throw new IllegalArgumentException("fact attempt query");
            if (local && attempt instanceof FactAttempt.FromProvider from
                    && !providerAttempts.contains(from.provider()))
                throw new IllegalArgumentException("fact attempt provider closure");
            if (local && attempt instanceof FactAttempt.FromSource from
                    && !sourceAttempts.contains(from.source()))
                throw new IllegalArgumentException("fact attempt source closure");
            if (attempt instanceof FactAttempt.FromSource from && from.viewProvenance().isPresent()) {
                Set<SourceAttempt> lineage = identitySet();
                collectProvenanceSources(from.viewProvenance().get(), lineage);
                for (SourceAttempt source : lineage)
                    if (local ? !sourceAttempts.contains(source)
                            : !sourceAttempts.contains(source) && !permittedExternalSources.contains(source))
                        throw new IllegalArgumentException("fact attempt view source closure");
            }
        }
        for (ValueCandidate<?> candidate : result.candidates())
            for (FactEvidence evidence : candidate.evidence())
                validateEvidence(kind, query, evidence, sourceAttempts, permittedExternalSources,
                        local, identitySet());
        for (SupportingFact<?> support : result.supportingFacts())
            validateResult(kind, support.query(), support.result(), providerAttempts, sourceAttempts,
                    permittedExternalSources, active, done, false);
        active.remove(result);
        done.add(result);
    }



    private static void prevalidateSupportingResult(FactQuery<?> query, FactResult<?> result,
            Set<FactResult<?>> active, Set<FactResult<?>> done,
            Set<SupportObservation> activeSupports) {
        if (done.contains(result)) return;
        if (!active.add(result)) throw new IllegalArgumentException("observation cycle");
        for (FactAttempt attempt : result.attempts())
            if (!attempt.query().equals(query)) throw new IllegalArgumentException("fact attempt query");
        for (ValueCandidate<?> candidate : result.candidates()) {
            if (!query.valueClass().isInstance(candidate.value()))
                throw new IllegalArgumentException("supporting candidate value");
            for (FactEvidence evidence : candidate.evidence())
                prevalidateEvidence(query, evidence, activeSupports);
        }
        for (SupportingFact<?> support : result.supportingFacts())
            prevalidateSupportingResult(support.query(), support.result(), active, done, activeSupports);
        active.remove(result);
        done.add(result);
    }

    private static void prevalidateEvidence(FactQuery<?> query, FactEvidence evidence,
            Set<SupportObservation> activeSupports) {
        if (!evidence.method().supports(query)
                || !evidence.source().scope().equals(query.scope())
                || evidence.providerKind() != evidence.source().providerAttempt().kind())
            throw new IllegalArgumentException("supporting evidence identity");
        if (evidence instanceof CandidateEvidence ordinary) {
            if (ordinary.factKind() != query.factKind() || evidence.source().state() != SourceState.READY)
                throw new IllegalArgumentException("supporting evidence identity");
        } else if (!(evidence instanceof RecoveryEvidence recovered)
                || recovered.source().state() != SourceState.PARTIAL
                || recovered.status() != RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                || evidence.providerKind() != ProviderKind.BTF) {
            throw new IllegalArgumentException("supporting recovery identity");
        }
        if (evidence.location() instanceof EvidenceLocation.ViewAndLeaf view
                && view.source() != evidence.source())
            throw new IllegalArgumentException("view leaf source binding");
        for (SupportObservation support : evidence.supports())
            prevalidateSupport(support, activeSupports);
    }

    private static void prevalidateSupport(SupportObservation support,
            Set<SupportObservation> activeSupports) {
        if (!activeSupports.add(support)) throw new IllegalArgumentException("support cycle");
        if (!support.method().supports(support.query()))
            throw new IllegalArgumentException("support method identity");
        support.source().ifPresent(source -> {
            if (source.state() != SourceState.READY || !source.scope().equals(support.query().scope())
                    || source.providerAttempt().kind() != support.method().providerKind())
                throw new IllegalArgumentException("support source identity");
        });
        DependencyLink link = support.dependencyLink().orElse(null);
        if (link != null) {
            if (!link.query().equals(support.query()) || !link.candidate().value().equals(support.value())
                    || !link.query().valueClass().isInstance(link.candidate().value())
                    || link.candidate().evidence().isEmpty())
                throw new IllegalArgumentException("dependency link binding");
            boolean bound = link.candidate().evidence().stream().anyMatch(evidence ->
                    evidence.method().equals(support.method())
                            && evidence.location().equals(support.location())
                            && support.source().orElse(null) == evidence.source()
                            && evidence.supports().equals(support.supports()));
            if (!bound) throw new IllegalArgumentException("dependency link provenance binding");
            for (FactEvidence evidence : link.candidate().evidence())
                prevalidateEvidence(link.query(), evidence, activeSupports);
        }
        for (SupportObservation child : support.supports())
            prevalidateSupport(child, activeSupports);
        activeSupports.remove(support);
    }

    private static void collectSupportingSources(FactResult<?> result, Set<SourceAttempt> sources,
            Set<FactResult<?>> visited) {
        if (!visited.add(result)) return;
        for (SupportingFact<?> supporting : result.supportingFacts()) {
            FactResult<?> nested = supporting.result();
            for (FactAttempt attempt : nested.attempts()) {
                if (attempt instanceof FactAttempt.FromSource from) {
                    sources.add(from.source());
                    from.viewProvenance().ifPresent(path -> collectProvenanceSources(path, sources));
                }
            }
            for (ValueCandidate<?> candidate : nested.candidates())
                for (FactEvidence evidence : candidate.evidence()) {
                    sources.add(evidence.source());
                    collectProvenanceSources(evidence.location(), sources);
                }
            collectSupportingSources(nested, sources, visited);
        }
    }

    private static void validateEvidence(ProviderKind kind, FactQuery<?> query, FactEvidence evidence,
            Set<SourceAttempt> localSources, Set<SourceAttempt> permittedExternalSources,
            boolean local, Set<SupportObservation> active) {
        boolean validEvidence = evidence instanceof CandidateEvidence ordinary
                ? ordinary.factKind() == query.factKind() && evidence.source().state() == SourceState.READY
                : evidence instanceof RecoveryEvidence recovered
                    && recovered.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                    && evidence.source().state() == SourceState.PARTIAL && kind == ProviderKind.BTF;
        if (!validEvidence || !evidence.method().supports(query)
                || !evidence.source().scope().equals(query.scope())
                || evidence.providerKind() != evidence.source().providerAttempt().kind()
                || local && (evidence.providerKind() != kind || !localSources.contains(evidence.source()))
                || !local && !permittedExternalSources.contains(evidence.source()))
            throw new IllegalArgumentException("evidence identity/source closure");
        validateLocation(evidence.location(), evidence.source(), localSources, permittedExternalSources);
        for (SupportObservation support : evidence.supports())
            validateSupport(support, localSources, permittedExternalSources, active);
    }

    private static void validateSupport(SupportObservation support, Set<SourceAttempt> localSources,
            Set<SourceAttempt> inheritedExternal, Set<SupportObservation> active) {
        if (!active.add(support)) throw new IllegalArgumentException("support cycle");
        Set<SourceAttempt> permittedExternal = identitySet();
        permittedExternal.addAll(inheritedExternal);
        DependencyLink link = support.dependencyLink().orElse(null);
        if (link != null) {
            if (!link.query().equals(support.query()) || !link.candidate().value().equals(support.value())
                    || link.candidate().evidence().isEmpty())
                throw new IllegalArgumentException("dependency link binding");
            boolean boundEvidence = link.candidate().evidence().stream().anyMatch(evidence ->
                    evidence.method().equals(support.method())
                            && evidence.location().equals(support.location())
                            && support.source().orElse(null) == evidence.source()
                            && evidence.supports().equals(support.supports()));
            if (!boundEvidence) throw new IllegalArgumentException("dependency link provenance binding");
            for (FactEvidence evidence : link.candidate().evidence()) {
                FactQuery<?> query = link.query();
                if (evidence instanceof CandidateEvidence ordinary
                        && ordinary.factKind() != query.factKind() || !evidence.method().supports(query)
                        || evidence instanceof RecoveryEvidence
                        || !evidence.source().scope().equals(query.scope())
                        || evidence.source().state() != SourceState.READY
                        || evidence.providerKind() != evidence.source().providerAttempt().kind())
                    throw new IllegalArgumentException("dependency link evidence identity");
                if (!localSources.contains(evidence.source())
                        && !permittedExternal.contains(evidence.source()))
                    throw new IllegalArgumentException("dependency link source closure");
                validateLocation(evidence.location(), evidence.source(), localSources, permittedExternal);
                for (SupportObservation child : evidence.supports())
                    validateSupport(child, localSources, permittedExternal, active);
            }
        }
        if (support.source().isPresent()) {
            SourceAttempt source = support.source().get();
            if (!localSources.contains(source) && !permittedExternal.contains(source))
                throw new IllegalArgumentException("orphan support source");
            if (source.state() != SourceState.READY || !source.scope().equals(support.query().scope())
                    || source.providerAttempt().kind() != support.method().providerKind())
                throw new IllegalArgumentException("support source identity");
        } else if (support.location() instanceof EvidenceLocation.ViewAndLeaf) {
            throw new IllegalArgumentException("support provenance source missing");
        }
        validateLocation(support.location(), support.source().orElse(null), localSources, permittedExternal);
        for (SupportObservation child : support.supports())
            validateSupport(child, localSources, permittedExternal, active);
        active.remove(support);
    }

    private static void validateLocation(EvidenceLocation location, SourceAttempt source,
            Set<SourceAttempt> localSources, Set<SourceAttempt> permittedExternal) {
        if (!(location instanceof EvidenceLocation.ViewAndLeaf view)) return;
        if (source == null || view.source() != source)
            throw new IllegalArgumentException("view leaf source binding");
        Set<SourceAttempt> lineage = identitySet();
        collectProvenanceSources(view.provenance(), lineage);
        if (!lineage.contains(source)) throw new IllegalArgumentException("view provenance missing leaf");
        for (SourceAttempt item : lineage)
            if (!localSources.contains(item) && !permittedExternal.contains(item))
                throw new IllegalArgumentException("orphan view provenance source");
    }

    private static void collectProvenanceSources(EvidenceLocation location, Set<SourceAttempt> target) {
        if (location instanceof EvidenceLocation.ViewAndLeaf view)
            collectProvenanceSources(view.provenance(), target);
    }

    private static void collectProvenanceSources(ViewProvenance provenance, Set<SourceAttempt> target) {
        if (provenance instanceof ViewProvenance.SingleSourcePath path) {
            target.add(path.root());
            target.add(path.source());
        } else if (provenance instanceof ViewProvenance.CompositeView composite) {
            for (ViewProvenance.Contribution item : composite.contributions()) {
                item.source().ifPresent(target::add);
                collectProvenanceSources(item.inputProvenance(), target);
            }
        }
    }

    private static <T> Set<T> identitySet() {
        return java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    }
}
