/*
 * Collects the typed fact entries and provenance reported by one provider.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.*;

/** One provider's immutable, typed fact results. */
public final class ProviderFactReport implements FactReport {
    private final AnalysisRequest request;
    private final ExtractorBuildIdentity producer;
    private final Map<FactQuery<?>, FactResult<? extends FactValue>> facts;
    private final List<ProviderAttempt> primaryAttempts;
    private final List<SourceAttempt> primarySources;
    private final List<ProviderAttempt> attempts;
    private final List<SourceAttempt> sources;

    /**
     * Construct a provider report without caller keys or legacy report objects.
     *
     * @param request analysis request
     * @param producer extractor build identity
     * @param kind provider kind
     * @param entries fact entries
     * @param sources source attempts
     * @param attempt provider attempt
     */
    public ProviderFactReport(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            ProviderKind kind,
            List<FactEntry<?>> entries,
            List<SourceAttempt> sources,
            ProviderAttempt attempt) {
        this.request = ModelSupport.require(request, "request");
        this.producer = ModelSupport.require(producer, "producer");
        ModelSupport.require(kind, "kind");
        ModelSupport.require(attempt, "attempt");
        if (attempt.kind() != kind)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "attempt");
        this.facts = validateEntries(request, entries);
        List<SourceAttempt> ownedSources = ModelSupport.copyList(sources, "sources");
        for (SourceAttempt source : ownedSources)
            if (source.providerAttempt() != attempt)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "sources");
        FactGraph.Ledger ledger =
                FactGraph.close(this.facts.values(), List.of(attempt), ownedSources);
        SupportingFact.validateAcyclicResults(this.facts.values());
        this.primaryAttempts = List.of(attempt);
        this.primarySources = ownedSources;
        this.attempts = ledger.attempts();
        this.sources = ledger.sources();
        FactGraph.validateProviderGraph(this.facts, kind, attempt, this.primarySources);
        for (Map.Entry<FactQuery<?>, FactResult<? extends FactValue>> entry :
                this.facts.entrySet()) {
            for (FactAttempt factAttempt : entry.getValue().attempts()) {
                if (!factAttempt.query().equals(entry.getKey())
                        || !belongs(factAttempt, attempt, this.sources))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "attempts");
            }
            for (ValueCandidate<?> candidate : entry.getValue().candidates())
                for (FactEvidence evidence : candidate.evidence()) {
                    SourceAttempt source = evidence.source();
                    boolean recovery =
                            evidence instanceof RecoveryEvidence recovered
                                    && recovered.source().state() == SourceState.PARTIAL
                                    && recovered.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                                    && kind == ProviderKind.BTF;
                    boolean ordinaryCandidate =
                            evidence instanceof CandidateEvidence ordinary
                                    && ordinary.factKind() == entry.getKey().factKind()
                                    && source.state() == SourceState.READY
                                    && supportsMatch(
                                            entry.getKey(),
                                            evidence.supports(),
                                            source,
                                            entry.getValue().supportingFacts());
                    if (source.sourceKind() != evidence.sourceKind()
                            || source.detectedFormat() != evidence.detectedFormat()
                            || !source.scope().equals(entry.getKey().scope())
                            || source.providerAttempt() != attempt
                            || !containsIdentity(this.sources, source)
                            || evidence.providerKind() != kind
                            || !evidence.method().supports(entry.getKey())
                            || !(ordinaryCandidate || recovery))
                        throw new ModelConstructionException(
                                ModelConstructionException.Reason.INVALID_VALUE, "evidence");
                }
        }
    }

    /**
     * Checks whether the observation support graph matches a query's reachable supporting facts and
     * source.
     */
    static boolean supportsMatch(
            FactQuery<?> query,
            List<SupportObservation> observations,
            SourceAttempt source,
            List<SupportingFact<?>> reachable) {
        java.util.ArrayDeque<SupportObservation> pending = new java.util.ArrayDeque<>(observations);
        while (!pending.isEmpty()) {
            SupportObservation observation = pending.pop();
            if (!observation.method().supports(observation.query())
                    || !observation.query().scope().equals(query.scope())
                    || observation.source().isPresent()
                            && observation.source().get() != source
                            && !containsSource(reachable, observation.source().get())
                    || observation.dependencyLink().isPresent()
                            && !observation
                                    .dependencyLink()
                                    .get()
                                    .query()
                                    .equals(observation.query())) return false;
            for (SupportObservation nested : observation.supports()) pending.push(nested);
        }
        return true;
    }

    /** Checks whether a source is referenced by any supporting fact. */
    private static boolean containsSource(
            List<SupportingFact<?>> supporting, SourceAttempt source) {
        java.util.Set<FactResult<?>> visited =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<FactResult<?>> pending = new java.util.ArrayDeque<>();
        for (SupportingFact<?> fact : supporting) pending.push(fact.result());
        while (!pending.isEmpty()) {
            FactResult<?> result = pending.pop();
            if (!visited.add(result)) continue;
            for (ValueCandidate<?> candidate : result.candidates())
                for (FactEvidence evidence : candidate.evidence())
                    if (evidence.source() == source) return true;
            for (SupportingFact<?> fact : result.supportingFacts()) pending.push(fact.result());
        }
        return false;
    }

    /** Checks whether a fact attempt belongs to the provider attempt and source set. */
    private static boolean belongs(
            FactAttempt attempt, ProviderAttempt provider, List<SourceAttempt> sources) {
        if (attempt instanceof FactAttempt.NoInput) return true;
        if (attempt instanceof FactAttempt.FromProvider call) return call.provider() == provider;
        FactAttempt.FromSource fromSource = (FactAttempt.FromSource) attempt;
        SourceAttempt source = fromSource.source();
        if (source.providerAttempt() != provider || !containsIdentity(sources, source))
            return false;
        if (fromSource.viewProvenance().isEmpty()) return true;
        Set<SourceAttempt> lineage = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        collectPathSources(fromSource.viewProvenance().get(), lineage);
        return lineage.stream()
                .allMatch(
                        item ->
                                item.providerAttempt() == provider
                                        && containsIdentity(sources, item));
    }

    /** Collects source attempts referenced by a provenance path. */
    private static void collectPathSources(ViewProvenance path, Set<SourceAttempt> sources) {
        if (path instanceof ViewProvenance.SingleSourcePath single) {
            sources.add(single.root());
            sources.add(single.source());
        } else
            for (ViewProvenance.Contribution item :
                    ((ViewProvenance.CompositeView) path).contributions()) {
                item.source().ifPresent(sources::add);
                collectPathSources(item.inputProvenance(), sources);
            }
    }

    /** Checks source membership by object identity. */
    private static boolean containsIdentity(List<SourceAttempt> sources, SourceAttempt target) {
        for (SourceAttempt source : sources) if (source == target) return true;
        return false;
    }

    /** Validates report entries against the analysis request and returns them keyed by query. */
    private static Map<FactQuery<?>, FactResult<? extends FactValue>> validateEntries(
            AnalysisRequest request, List<FactEntry<?>> entries) {
        List<FactEntry<?>> checked = ModelSupport.copyList(entries, "entries");
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> values = new LinkedHashMap<>();
        for (FactEntry<?> entry : checked) {
            FactGraph.validateQueryResult(entry.query(), entry.result());
            if (!request.queries().contains(entry.query())
                    || values.put(entry.query(), entry.result()) != null)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "entries");
            if (entry.result().state() == FactState.CONFLICT
                    && entry.result().candidates().isEmpty()
                    && !isInitializedObjectDependencyConflict(entry.query(), entry.result()))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "entries");
            validateInitializedObjectState(entry.query(), entry.result());
            for (ValueCandidate<?> candidate : entry.result().candidates()) {
                if (!entry.query().valueClass().isInstance(candidate.value()))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (entry.query() instanceof FactQuery.SymbolLookup query
                        && (!(candidate.value() instanceof FactValue.AddressValue address)
                                || address.addressSpace() != query.addressSpace()
                                || !address.sectionName().equals(query.sectionName())))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (entry.query() instanceof FactQuery.SymbolNeighbor query
                        && (!(candidate.value() instanceof FactValue.SymbolNeighborValue neighbor)
                                || neighbor.addressSpace() != query.addressSpace()))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (candidate.evidence().isEmpty()
                        || candidate.evidenceLevel() != evidenceLevel(candidate.evidence())
                        || candidate.policySatisfied()
                                != policySatisfied(entry.query(), candidate.evidence()))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "entries");
            }
        }
        if (values.size() != request.queries().size())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "entries");
        for (FactQuery<?> query : request.queries())
            if (!values.containsKey(query))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "entries");
        return Collections.unmodifiableMap(values);
    }

    /** Detects dependency states that make an initialized-object result internally conflicting. */
    private static boolean isInitializedObjectDependencyConflict(
            FactQuery<?> query, FactResult<?> result) {
        if (!(query instanceof FactQuery.InitializedObject object) || result.complete())
            return false;
        FactQuery.StructLayout layout =
                FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        object.scope(),
                        object.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        object.verification());
        boolean hasLayout = false, hasSymbol = false, hasConflict = false;
        for (SupportingFact<?> supporting : result.supportingFacts()) {
            if (supporting.query().equals(layout)) hasLayout = true;
            else if (supporting.query().equals(symbol)) hasSymbol = true;
            else return false;
            if (supporting.result().state() == FactState.CONFLICT
                    && supporting.result().candidates().size() >= 2
                    && supporting.result().candidates().stream()
                                    .map(ValueCandidate::value)
                                    .distinct()
                                    .count()
                            >= 2) hasConflict = true;
        }
        return hasLayout && hasSymbol && hasConflict;
    }

    /** Validates that initialized-object result states agree with their dependency results. */
    private static void validateInitializedObjectState(FactQuery<?> query, FactResult<?> result) {
        if (!(query instanceof FactQuery.InitializedObject object)
                || result.supportingFacts().isEmpty()) return;
        FactQuery.StructLayout layout =
                FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        object.scope(),
                        object.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        object.verification());
        boolean hasLayout = false,
                hasSymbol = false,
                invalid = false,
                failed = false,
                conflict = false;
        for (SupportingFact<?> supporting : result.supportingFacts()) {
            if (supporting.query().equals(layout)) hasLayout = true;
            else if (supporting.query().equals(symbol)) hasSymbol = true;
            else
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "supportingFacts");
            invalid |= supporting.result().state() == FactState.INVALID;
            failed |= supporting.result().state() == FactState.FAILED;
            conflict |= supporting.result().state() == FactState.CONFLICT;
        }
        if (!hasLayout
                || !hasSymbol
                || invalid && result.state() != FactState.INVALID
                || !invalid && failed && result.state() != FactState.FAILED
                || !invalid
                        && !failed
                        && conflict
                        && (result.state() != FactState.CONFLICT || !result.candidates().isEmpty())
                || !invalid
                        && !failed
                        && !conflict
                        && result.state() == FactState.VALUE
                        && result.candidates().isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "supportingFacts");
        if ((invalid || failed || conflict) && result.complete())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "complete");
    }

    /** Computes the evidence level represented by evidence items. */
    static VerificationLevel evidenceLevel(List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(
                evidence);
    }

    /** Checks whether evidence satisfies the verification policy of a query. */
    static boolean policySatisfied(FactQuery<?> query, List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence
                .satisfies(query, evidence);
    }

    /**
     * Returns the analysis request associated with this provider report.
     *
     * @return analysis request associated with the report
     */
    @Override
    public AnalysisRequest request() {
        return request;
    }

    /**
     * Returns the build identity of the provider that produced this report.
     *
     * @return extractor build that produced the report
     */
    @Override
    public ExtractorBuildIdentity producer() {
        return producer;
    }

    /**
     * Returns the provider kind represented by this report.
     *
     * @return provider kind
     */
    public ProviderKind kind() {
        return attempts.get(0).kind();
    }

    /**
     * Returns the provider attempts recorded in the report.
     *
     * @return provider attempts in the report
     */
    @Override
    public List<ProviderAttempt> attempts() {
        return attempts;
    }

    /**
     * Returns the source attempts recorded in the report.
     *
     * @return source attempts in the report
     */
    @Override
    public List<SourceAttempt> sources() {
        return sources;
    }

    /** Returns provider attempts for the primary report layer. */
    List<ProviderAttempt> primaryAttempts() {
        return primaryAttempts;
    }

    /** Returns source attempts for the primary report layer. */
    List<SourceAttempt> primarySources() {
        return primarySources;
    }

    /**
     * Returns the typed result for a query, rejecting queries with incompatible value types.
     *
     * @param <T> fact value type
     * @param query fact query being evaluated
     * @return result for the requested fact query
     */
    @Override
    public <T extends FactValue> FactResult<T> result(FactQuery<T> query) {
        ModelSupport.require(query, "query");
        if (!request.queries().contains(query))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "query");
        @SuppressWarnings("unchecked")
        FactResult<T> found = (FactResult<T>) facts.get(query);
        return found;
    }

    /** Returns the report's immutable query-to-result mapping. */
    Map<FactQuery<?>, FactResult<? extends FactValue>> typedFacts() {
        return facts;
    }
}
