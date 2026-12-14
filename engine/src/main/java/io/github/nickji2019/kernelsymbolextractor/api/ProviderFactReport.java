package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One provider's immutable, typed fact results. */
public final class ProviderFactReport implements FactReport {
    private final AnalysisRequest request;
    private final ExtractorBuildIdentity producer;
    private final Map<FactQuery<?>, FactResult<? extends FactValue>> facts;
    private final List<ProviderAttempt> primaryAttempts;
    private final List<SourceAttempt> primarySources;
    private final List<ProviderAttempt> attempts;
    private final List<SourceAttempt> sources;

    /** Construct a provider report without caller keys or legacy report objects. */
    public ProviderFactReport(AnalysisRequest request, ExtractorBuildIdentity producer,
            ProviderKind kind, List<FactEntry<?>> entries, List<SourceAttempt> sources,
            ProviderAttempt attempt) {
        this.request = ModelSupport.require(request, "request");
        this.producer = ModelSupport.require(producer, "producer");
        ModelSupport.require(kind, "kind");
        ModelSupport.require(attempt, "attempt");
        if (attempt.kind() != kind)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "attempt");
        this.facts = validateEntries(request, entries);
        List<SourceAttempt> ownedSources = ModelSupport.copyList(sources, "sources");
        for (SourceAttempt source : ownedSources) if (source.providerAttempt() != attempt)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "sources");
        FactGraph.Ledger ledger = FactGraph.close(this.facts.values(), List.of(attempt), ownedSources);
        SupportingFact.validateAcyclicResults(this.facts.values());
        this.primaryAttempts = List.of(attempt);
        this.primarySources = ownedSources;
        this.attempts = ledger.attempts();
        this.sources = ledger.sources();
        FactGraph.validateProviderGraph(this.facts, kind, attempt, this.primarySources);
        for (Map.Entry<FactQuery<?>, FactResult<? extends FactValue>> entry : this.facts.entrySet()) {
            for (FactAttempt factAttempt : entry.getValue().attempts()) {
                if (!factAttempt.query().equals(entry.getKey())
                        || !belongs(factAttempt, attempt, this.sources))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "attempts");
            }
            for (ValueCandidate<?> candidate : entry.getValue().candidates())
                for (FactEvidence evidence : candidate.evidence()) {
                    SourceAttempt source = evidence.source();
                    boolean recovery = evidence instanceof RecoveryEvidence recovered
                            && recovered.source().state() == SourceState.PARTIAL
                            && recovered.status() == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE
                            && kind == ProviderKind.BTF;
                    boolean ordinaryCandidate = evidence instanceof CandidateEvidence ordinary
                            && ordinary.factKind() == entry.getKey().factKind()
                            && source.state() == SourceState.READY
                            && supportsMatch(entry.getKey(), evidence.supports(), source,
                                    entry.getValue().supportingFacts());
                    if (source.sourceKind() != evidence.sourceKind()
                            || source.detectedFormat() != evidence.detectedFormat()
                            || !source.scope().equals(entry.getKey().scope())
                            || source.providerAttempt() != attempt || !containsIdentity(this.sources, source)
                            || evidence.providerKind() != kind || !evidence.method().supports(entry.getKey())
                            || !(ordinaryCandidate || recovery))
                        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "evidence");
                }
        }
    }

    static boolean supportsMatch(FactQuery<?> query, List<SupportObservation> observations,
            SourceAttempt source, List<SupportingFact<?>> reachable) {
        java.util.ArrayDeque<SupportObservation> pending = new java.util.ArrayDeque<>(observations);
        while (!pending.isEmpty()) {
            SupportObservation observation = pending.pop();
            if (!observation.method().supports(observation.query())
                    || !observation.query().scope().equals(query.scope())
                    || observation.source().isPresent()
                            && observation.source().get() != source
                            && !containsSource(reachable, observation.source().get())
                    || observation.dependencyLink().isPresent()
                            && !observation.dependencyLink().get().query().equals(observation.query())) return false;
            for (SupportObservation nested : observation.supports()) pending.push(nested);
        }
        return true;
    }

    private static boolean containsSource(List<SupportingFact<?>> supporting, SourceAttempt source) {
        java.util.Set<FactResult<?>> visited = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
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

    private static boolean belongs(FactAttempt attempt, ProviderAttempt provider, List<SourceAttempt> sources) {
        if (attempt instanceof FactAttempt.NoInput) return true;
        if (attempt instanceof FactAttempt.FromProvider call) return call.provider() == provider;
        FactAttempt.FromSource fromSource = (FactAttempt.FromSource) attempt;
        SourceAttempt source = fromSource.source();
        if (source.providerAttempt() != provider || !containsIdentity(sources, source)) return false;
        if (fromSource.viewProvenance().isEmpty()) return true;
        Set<SourceAttempt> lineage = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        collectPathSources(fromSource.viewProvenance().get(), lineage);
        return lineage.stream().allMatch(item -> item.providerAttempt() == provider
                && containsIdentity(sources, item));
    }

    private static void collectPathSources(ViewProvenance path, Set<SourceAttempt> sources) {
        if (path instanceof ViewProvenance.SingleSourcePath single) {
            sources.add(single.root());
            sources.add(single.source());
        } else for (ViewProvenance.Contribution item :
                ((ViewProvenance.CompositeView) path).contributions()) {
            item.source().ifPresent(sources::add);
            collectPathSources(item.inputProvenance(), sources);
        }
    }

    private static boolean containsIdentity(List<SourceAttempt> sources, SourceAttempt target) {
        for (SourceAttempt source : sources) if (source == target) return true;
        return false;
    }

    private static Map<FactQuery<?>, FactResult<? extends FactValue>> validateEntries(
            AnalysisRequest request, List<FactEntry<?>> entries) {
        List<FactEntry<?>> checked = ModelSupport.copyList(entries, "entries");
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> values = new LinkedHashMap<>();
        for (FactEntry<?> entry : checked) {
            FactGraph.validateQueryResult(entry.query(), entry.result());
            if (!request.queries().contains(entry.query()) || values.put(entry.query(), entry.result()) != null)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
            if (entry.result().state() == FactState.CONFLICT && entry.result().candidates().isEmpty()
                    && !isInitializedObjectDependencyConflict(entry.query(), entry.result()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
            validateInitializedObjectState(entry.query(), entry.result());
            for (ValueCandidate<?> candidate : entry.result().candidates()) {
                if (!entry.query().valueClass().isInstance(candidate.value()))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (entry.query() instanceof FactQuery.SymbolLookup query
                        && (!(candidate.value() instanceof FactValue.AddressValue address)
                                || address.addressSpace() != query.addressSpace()
                                || !address.sectionName().equals(query.sectionName())))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (entry.query() instanceof FactQuery.SymbolNeighbor query
                        && (!(candidate.value() instanceof FactValue.SymbolNeighborValue neighbor)
                                || neighbor.addressSpace() != query.addressSpace()))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
                if (candidate.evidence().isEmpty()
                        || candidate.evidenceLevel() != evidenceLevel(candidate.evidence())
                        || candidate.policySatisfied() != policySatisfied(entry.query(), candidate.evidence()))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
            }
        }
        if (values.size() != request.queries().size())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
        for (FactQuery<?> query : request.queries()) if (!values.containsKey(query))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "entries");
        return Collections.unmodifiableMap(values);
    }

    private static boolean isInitializedObjectDependencyConflict(FactQuery<?> query, FactResult<?> result) {
        if (!(query instanceof FactQuery.InitializedObject object) || result.complete()) return false;
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
        FactQuery.SymbolLookup symbol = FactQuery.symbol(object.scope(), object.symbolName(),
                AddressSpace.TEXT_RELATIVE, object.verification());
        boolean hasLayout = false, hasSymbol = false, hasConflict = false;
        for (SupportingFact<?> supporting : result.supportingFacts()) {
            if (supporting.query().equals(layout)) hasLayout = true;
            else if (supporting.query().equals(symbol)) hasSymbol = true;
            else return false;
            if (supporting.result().state() == FactState.CONFLICT
                    && supporting.result().candidates().size() >= 2
                    && supporting.result().candidates().stream().map(ValueCandidate::value).distinct().count() >= 2)
                hasConflict = true;
        }
        return hasLayout && hasSymbol && hasConflict;
    }

    private static void validateInitializedObjectState(FactQuery<?> query, FactResult<?> result) {
        if (!(query instanceof FactQuery.InitializedObject object) || result.supportingFacts().isEmpty()) return;
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), object.typeName(),
                object.verification());
        FactQuery.SymbolLookup symbol = FactQuery.symbol(object.scope(), object.symbolName(),
                AddressSpace.TEXT_RELATIVE, object.verification());
        boolean hasLayout = false, hasSymbol = false, invalid = false, failed = false, conflict = false;
        for (SupportingFact<?> supporting : result.supportingFacts()) {
            if (supporting.query().equals(layout)) hasLayout = true;
            else if (supporting.query().equals(symbol)) hasSymbol = true;
            else throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "supportingFacts");
            invalid |= supporting.result().state() == FactState.INVALID;
            failed |= supporting.result().state() == FactState.FAILED;
            conflict |= supporting.result().state() == FactState.CONFLICT;
        }
        if (!hasLayout || !hasSymbol || invalid && result.state() != FactState.INVALID
                || !invalid && failed && result.state() != FactState.FAILED
                || !invalid && !failed && conflict
                        && (result.state() != FactState.CONFLICT || !result.candidates().isEmpty())
                || !invalid && !failed && !conflict && result.state() == FactState.VALUE
                        && result.candidates().isEmpty())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "supportingFacts");
        if ((invalid || failed || conflict) && result.complete())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "complete");
    }

    static VerificationLevel evidenceLevel(List<FactEvidence> evidence) {
        Set<EvidenceFamily> families = new LinkedHashSet<>();
        Set<EvidenceRecipe> recipes = new LinkedHashSet<>();
        for (FactEvidence item : evidence) {
            EvidenceFamily family = item.method().family();
            families.add(family);
            recipes.add(new EvidenceRecipe(family, item.method().recipeCode()));
        }
        return families.size() > 1 ? VerificationLevel.CROSS_METHOD
                : recipes.size() > 1 ? VerificationLevel.SAME_METHOD : VerificationLevel.SINGLE_SOURCE;
    }

    private static boolean policySatisfied(FactQuery<?> query, List<FactEvidence> evidence) {
        if (query instanceof FactQuery.DeviceTreeNode || query instanceof FactQuery.DeviceTreeProperty
                || query instanceof FactQuery.DeviceTreeCompatible || query instanceof FactQuery.DeviceTreeMemory
                || query instanceof FactQuery.DeviceTreeReservedMemory
                || query instanceof FactQuery.PhysicalRegion || query instanceof FactQuery.KernelPhysicalLoad
                || query instanceof FactQuery.KernelPhysicalOffset) return !evidence.isEmpty();
        VerificationPolicy policy;
        if (query instanceof FactQuery.MemberOffset value) policy = value.verification();
        else if (query instanceof FactQuery.TypeSize value) policy = value.verification();
        else if (query instanceof FactQuery.StructLayout value) policy = value.verification();
        else if (query instanceof FactQuery.EnumValue value) policy = value.verification();
        else if (query instanceof FactQuery.SymbolLookup value) policy = value.verification();
        else if (query instanceof FactQuery.SymbolNeighbor value) policy = value.verification();
        else policy = ((FactQuery.InitializedObject) query).verification();
        if (policy instanceof VerificationPolicy.RequireIndependentFamilies required)
            return evidence.stream().map(item -> item.method().family())
                    .distinct().count() >= required.minimum();
        VerificationPolicy.AllowIndependentRecipes recipes = (VerificationPolicy.AllowIndependentRecipes) policy;
        return recipes.family() != EvidenceFamily.DERIVED
                && evidence.stream().filter(item -> item.method().family() == recipes.family())
                        .map(item -> item.method().recipeCode()).distinct().count() >= recipes.minimum();
    }

    private record EvidenceRecipe(EvidenceFamily family,
            io.github.nickji2019.kernelsymbolextractor.api.id.StableCode recipeCode) {}

    @Override public AnalysisRequest request() { return request; }
    @Override public ExtractorBuildIdentity producer() { return producer; }
    public ProviderKind kind() { return attempts.get(0).kind(); }
    @Override public List<ProviderAttempt> attempts() { return attempts; }
    @Override public List<SourceAttempt> sources() { return sources; }
    List<ProviderAttempt> primaryAttempts() { return primaryAttempts; }
    List<SourceAttempt> primarySources() { return primarySources; }
    @Override public <T extends FactValue> FactResult<T> result(FactQuery<T> query) {
        ModelSupport.require(query, "query");
        if (!request.queries().contains(query)) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "query");
        @SuppressWarnings("unchecked") FactResult<T> found = (FactResult<T>) facts.get(query);
        return found;
    }

    Map<FactQuery<?>, FactResult<? extends FactValue>> typedFacts() { return facts; }
}
