/*
 * Plans fact dependencies, records provider batches, and projects merged results back to
 * caller-visible queries.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;

import java.util.*;
import java.util.stream.Collectors;

/** Per-invocation fact nodes, owner edges, validated observations, and final ledger. */
public final class FactDependencyGraph {
    private final AnalysisRequest callerRequest;
    private final AnalysisRequest plannedRequest;
    private final List<FactQuery<?>> callerQueries;
    private final List<FactQuery<?>> hiddenQueries;
    private final List<ObjectDependencyEdge> edges;
    private final List<ObservationBatch> observations = new ArrayList<>();
    private final List<FactReport> externalReports = new ArrayList<>();
    private final LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> completedNodes =
            new LinkedHashMap<>();

    /** Explicit enumeration covers the full request. Selected roots cover only assigned facts. */
    private record EmptyPreparation(
            ResourceAttempt attempt,
            Map<ProviderKind, Set<FactScope>> scopes,
            Set<FactQuery<?>> covered) {}

    private final List<EmptyPreparation> preparationAttempts = new ArrayList<>();
    private ExtractorBuildIdentity producer;

    /**
     * Creates a graph from caller and planned requests, hidden dependencies, and object-dependency
     * edges.
     */
    public FactDependencyGraph(
            AnalysisRequest callerRequest,
            AnalysisRequest plannedRequest,
            List<FactQuery<?>> callerQueries,
            List<FactQuery<?>> hiddenQueries,
            List<ObjectDependencyEdge> edges) {
        this.callerRequest = java.util.Objects.requireNonNull(callerRequest);
        this.plannedRequest = java.util.Objects.requireNonNull(plannedRequest);
        this.callerQueries = List.copyOf(callerQueries);
        this.hiddenQueries = List.copyOf(hiddenQueries);
        this.edges = List.copyOf(edges);
        if (!this.callerQueries.equals(callerRequest.queries()))
            throw new IllegalArgumentException("caller query plan mismatch");
        for (FactQuery<?> hidden : this.hiddenQueries)
            if (!plannedRequest.queries().contains(hidden))
                throw new IllegalArgumentException("hidden query missing");
        for (ObjectDependencyEdge edge : this.edges)
            if (!callerRequest.queries().contains(edge.key().owner())
                    || !plannedRequest.queries().contains(edge.nodeKey().query()))
                throw new IllegalArgumentException("dependency edge outside plan");
    }

    /**
     * Returns whether a result contains an applicable observation or candidate for dependency
     * resolution.
     */
    private static boolean applies(FactResult<?> result) {
        if (result.state() == FactState.UNSUPPORTED) return false;
        if (!result.candidates().isEmpty()) return true;
        if (result.state() != FactState.UNSUPPORTED && result.attempts().isEmpty()) return true;
        return result.attempts().stream()
                .anyMatch(
                        attempt ->
                                attempt.state() != FactAttempt.State.NO_INPUT
                                        && attempt.state() != FactAttempt.State.SKIPPED
                                        && (!(attempt instanceof FactAttempt.FromSource from)
                                                || from.source().state() != SourceState.BTF_ABSENT
                                                        && from.source().state()
                                                                != SourceState.SYMBOL_ABSENT));
    }

    /**
     * Derives the final fact state from observations, candidates, recovered candidates, and
     * diagnostics.
     */
    private static FactState finalState(
            List<FactResult<?>> results,
            List<ValueCandidate<?>> candidates,
            List<RecoveredCandidate<?>> recovered,
            LinkedHashSet<StableCode> diagnostics) {
        if (results.stream()
                        .anyMatch(
                                result ->
                                        result.state() != FactState.PARTIAL
                                                && !result.diagnostics().isEmpty())
                || results.stream().anyMatch(result -> result.state() == FactState.INVALID))
            return FactState.INVALID;
        if (results.stream().anyMatch(result -> result.state() == FactState.FAILED))
            return FactState.FAILED;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL)
                && results.stream()
                        .flatMap(result -> result.candidates().stream())
                        .flatMap(candidate -> candidate.evidence().stream())
                        .noneMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY))
            return FactState.PARTIAL;
        if (candidates.size() > 1
                || results.stream()
                        .anyMatch(
                                result ->
                                        result.state() == FactState.CONFLICT
                                                && result.candidates().isEmpty()))
            return FactState.CONFLICT;
        if (candidates.size() == 1) return FactState.VALUE;
        if (!recovered.isEmpty()) return FactState.PARTIAL;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL))
            return FactState.PARTIAL;
        if (!results.isEmpty()
                && results.stream().allMatch(result -> result.state() == FactState.UNSUPPORTED))
            return FactState.UNSUPPORTED;
        return FactState.NO_CANDIDATE;
    }

    /** Determines the verification level supported by a collection of evidence. */
    private static VerificationLevel evidenceLevel(List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(
                evidence);
    }

    /** Checks whether the query's candidate policy is satisfied by the supplied evidence. */
    private static boolean candidatePolicySatisfied(
            FactQuery<?> query, List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence
                .satisfies(query, evidence);
    }

    /** Returns the verification policy required by a query. */
    private static VerificationPolicy verification(FactQuery<?> query) {
        if (query instanceof FactQuery.MemberOffset value) return value.verification();
        if (query instanceof FactQuery.TypeSize value) return value.verification();
        if (query instanceof FactQuery.StructLayout value) return value.verification();
        if (query instanceof FactQuery.EnumValue value) return value.verification();
        if (query instanceof FactQuery.SymbolLookup value) return value.verification();
        if (query instanceof FactQuery.SymbolNeighbor value) return value.verification();
        return ((FactQuery.InitializedObject) query).verification();
    }

    /** Resolves a dependency query to its result in the recorded observations. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SupportingFact<?> supporting(FactQuery<?> query, FactResult<?> result) {
        return new SupportingFact(query, result);
    }

    /** Casts a query to the fact-value type needed by dependency lookup. */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    /** Preparation diagnostics for roots that produced no provider-consumable views. */
    public void recordPreparationAttempt(ResourceAttempt attempt, List<ProviderKind> providers) {
        var scopes = new LinkedHashMap<ProviderKind, Set<FactScope>>();
        for (var kind : providers) {
            var selected = new LinkedHashSet<FactScope>();
            for (var query : callerQueries)
                if (query.providers().allows(kind)) selected.add(query.scope());
            scopes.put(kind, selected);
        }
        preparationAttempts.add(new EmptyPreparation(attempt, scopes, null));
    }

    /** High-level preparations have exact assignments, including hidden queries. */
    public void recordSelectedPreparation(
            ResourceAttempt attempt, Map<ProviderKind, ? extends List<? extends FactQuery<?>>> bindings) {
        var scopes = new LinkedHashMap<ProviderKind, Set<FactScope>>();
        var covered = new HashSet<FactQuery<?>>();
        bindings.forEach((kind, queries) -> {
            var selected = new LinkedHashSet<FactScope>();
            for (var query : queries) {
                selected.add(query.scope());
                covered.add(query);
            }
            scopes.put(kind, selected);
        });
        preparationAttempts.add(new EmptyPreparation(attempt, scopes, covered));
    }

    /** Returns the original request made by the caller. */
    public AnalysisRequest getCallerRequest() {
        return callerRequest;
    }

    /** Returns the dependency-expanded request that providers should execute. */
    public AnalysisRequest getPlannedRequest() {
        return plannedRequest;
    }

    /** Returns the queries explicitly requested by the caller. */
    public List<FactQuery<?>> getCallerQueries() {
        return callerQueries;
    }

    /** Returns hidden queries added to satisfy dependencies. */
    public List<FactQuery<?>> getHiddenQueries() {
        return hiddenQueries;
    }

    /** Returns the object-dependency edges recorded in the graph. */
    public List<ObjectDependencyEdge> getEdges() {
        return edges;
    }

    /** Records a provider's observation batch and incorporates its entries into the graph. */
    public void record(ObservationBatch batch) {
        java.util.Objects.requireNonNull(batch);
        for (FactQuery<?> query : batch.request().queries()) {
            boolean retained = false;
            for (FactQuery<?> planned : plannedRequest.queries())
                if (planned == query) {
                    retained = true;
                    break;
                }
            if (!retained)
                throw new IllegalArgumentException("observation outside exact planned request");
        }
        selectProducer(batch.producer());
        observations.add(batch);
    }

    /** Records an external report as observations eligible for merge and projection. */
    public void recordExternal(FactReport report) {
        java.util.Objects.requireNonNull(report);
        if (!plannedRequest.equals(report.request()))
            throw new IllegalArgumentException("external projection request mismatch");
        selectProducer(report.producer());
        externalReports.add(report);
    }

    /** Selects and validates the producer build identity used for the merged report. */
    private void selectProducer(ExtractorBuildIdentity candidate) {
        if (producer == null) producer = candidate;
        else if (!producer.equals(candidate))
            throw new IllegalArgumentException("producer mismatch");
    }

    /** Merges all recorded observations and returns caller-visible results. */
    public CombinedFactReport merge() {
        return merge(FactDependencyGraph.class.getClassLoader());
    }

    /** Uses the entry point's loader only when no recorded producer supplies the identity. */
    public CombinedFactReport merge(ClassLoader identityLoader) {
        return project(true, identityLoader);
    }

    /** Merges observations while retaining the planned dependency-expanded query set. */
    public CombinedFactReport mergePlanned() {
        return mergePlanned(FactDependencyGraph.class.getClassLoader());
    }

    /** Uses the entry point's loader only when no recorded producer supplies the identity. */
    public CombinedFactReport mergePlanned(ClassLoader identityLoader) {
        return project(false, identityLoader);
    }

    /** Projects merged results either to caller queries or the full planned request. */
    private CombinedFactReport project(boolean callerOnly, ClassLoader identityLoader) {
        ExtractorBuildIdentity selectedProducer =
                producer == null ? BuildIdentityProvider.INSTANCE.current(identityLoader) : producer;
        ArrayList<ProviderAttempt> attempts = new ArrayList<>();
        ArrayList<SourceAttempt> sources = new ArrayList<>();
        for (ObservationBatch batch : observations) {
            attempts.addAll(batch.attempts());
            sources.addAll(batch.sources());
        }
        for (FactReport report : externalReports) {
            attempts.addAll(report.attempts());
            sources.addAll(report.sources());
        }

        for (EmptyPreparation empty : preparationAttempts) {
            ResourceAttempt preparation = empty.attempt();
            for (ProviderKind kind : empty.scopes().keySet()) {
                ProviderAttempt skipped =
                        new ProviderAttempt(
                                kind,
                                ProviderTerminalState.NOT_APPLICABLE,
                                preparation.code(),
                                selectedProducer,
                                List.of());
                attempts.add(skipped);
                for (FactScope scope : empty.scopes().get(kind))
                    sources.add(
                            new SourceAttempt(
                                    scope,
                                    preparation.sourceKind(),
                                    DetectedFormat.UNKNOWN,
                                    preparation.state(),
                                    preparation.code(),
                                    preparation.sourceLength(),
                                    skipped));
            }
        }

        ArrayList<FactQuery<?>> evaluationOrder = new ArrayList<>();
        for (FactQuery<?> query : plannedRequest.queries())
            if (!(query instanceof FactQuery.InitializedObject)) evaluationOrder.add(query);
        for (FactQuery<?> query : plannedRequest.queries())
            if (query instanceof FactQuery.InitializedObject) evaluationOrder.add(query);
        completedNodes.clear();
        for (FactQuery<?> query : evaluationOrder) {
            ArrayList<FactResult<?>> queryObservations = new ArrayList<>();
            for (ObservationBatch batch : observations) {
                FactResult<?> value = batch.resultOrNull(query);
                if (value != null) queryObservations.add(value);
            }
            for (FactReport report : externalReports)
                queryObservations.add(report.result(castQuery(query)));
            completedNodes.put(query, mergeNode(query, queryObservations));
        }

        AnalysisRequest outputRequest = callerOnly ? callerRequest : plannedRequest;
        List<FactQuery<?>> outputQueries = callerOnly ? callerQueries : plannedRequest.queries();
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> projection =
                new LinkedHashMap<>();
        for (FactQuery<?> query : outputQueries) projection.put(query, completedNodes.get(query));
        return CombinedFactReportProjectionBridge.project(
                outputRequest, selectedProducer, projection, attempts, sources);
    }

    /** Builds a result entry for a dependency query from its supporting observations. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private FactResult<? extends FactValue> mergeNode(
            FactQuery<?> query, List<FactResult<?>> inputs) {
        LinkedHashMap<FactValue, ArrayList<FactEvidence>> groups = new LinkedHashMap<>();
        ArrayList<FactAttempt> attempts = new ArrayList<>();
        LinkedHashSet<StableCode> diagnostics = new LinkedHashSet<>();
        LinkedHashMap<FactQuery<?>, SupportingFact<?>> supports = new LinkedHashMap<>();
        ArrayList<FactResult<?>> participating = new ArrayList<>();
        ArrayList<RecoveredCandidate<?>> recovered = new ArrayList<>();
        boolean complete = true;
        for (EmptyPreparation empty : preparationAttempts)
            if (empty.covered() == null || empty.covered().contains(query))
                attempts.add(new FactAttempt.NoInput(query, empty.attempt().code()));
        for (FactResult<?> input : inputs) {
            // Non-applicable coverage can still explain an attempted derivation with real facts.
            for (SupportingFact<?> support : input.supportingFacts())
                supports.putIfAbsent(support.query(), support);
            if (!applies(input)) {
                attempts.addAll(input.attempts());
                continue;
            }
            participating.add(input);
            complete &= input.complete();
            attempts.addAll(input.attempts());
            diagnostics.addAll(input.diagnostics());
            recovered.addAll(input.recoveredCandidates());
            for (ValueCandidate<?> candidate : input.candidates())
                groups.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>())
                        .addAll(candidate.evidence());
        }
        if (participating.isEmpty()) {
            complete = false;
            if (attempts.isEmpty())
                attempts.add(new FactAttempt.NoInput(query, new StableCode("analysis.no_input")));
        }
        boolean hasAuthoritativeCandidate =
                participating.stream()
                        .flatMap(result -> result.candidates().stream())
                        .flatMap(candidate -> candidate.evidence().stream())
                        .anyMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY);
        if (hasAuthoritativeCandidate) {
            groups.clear();
            for (FactResult<?> result : participating)
                for (ValueCandidate<?> candidate : result.candidates()) {
                    List<FactEvidence> authoritative =
                            candidate.evidence().stream()
                                    .filter(
                                            evidence ->
                                                    evidence instanceof CandidateEvidence
                                                            && evidence.source().state()
                                                                    == SourceState.READY)
                                    .collect(Collectors.toList());
                    if (!authoritative.isEmpty())
                        groups.computeIfAbsent(candidate.value(), ignored -> new ArrayList<>())
                                .addAll(authoritative);
                }
        } else if (participating.stream().anyMatch(result -> result.state() == FactState.PARTIAL)) {
            groups.clear();
        }
        if (hasAuthoritativeCandidate) {
            complete = true;
            diagnostics.clear();
            for (FactResult<?> result : participating) {
                if (result.state() != FactState.PARTIAL) {
                    complete &= result.complete();
                    diagnostics.addAll(result.diagnostics());
                }
            }
        }
        ArrayList<ValueCandidate<?>> candidates = new ArrayList<>();
        for (Map.Entry<FactValue, ArrayList<FactEvidence>> group : groups.entrySet()) {
            List<FactEvidence> evidence = List.copyOf(group.getValue());
            candidates.add(
                    new ValueCandidate<>(
                            group.getKey(),
                            evidenceLevel(evidence),
                            candidatePolicySatisfied(query, evidence),
                            evidence));
        }
        FactState state =
                participating.isEmpty()
                                && !inputs.isEmpty()
                                && inputs.stream()
                                        .allMatch(input -> input.state() == FactState.UNSUPPORTED)
                        ? FactState.UNSUPPORTED
                        : finalState(participating, candidates, recovered, diagnostics);
        if (query instanceof FactQuery.InitializedObject object) {
            FactResult<?> layout = dependencyResult(object, FactKind.STRUCT_LAYOUT);
            FactResult<?> symbol = dependencyResult(object, FactKind.SYMBOL_LOOKUP);
            if (layout != null && symbol != null) {
                supports.clear();
                FactQuery<?> layoutQuery = dependencyQuery(object, FactKind.STRUCT_LAYOUT);
                FactQuery<?> symbolQuery = dependencyQuery(object, FactKind.SYMBOL_LOOKUP);
                supports.put(layoutQuery, supporting(layoutQuery, layout));
                supports.put(symbolQuery, supporting(symbolQuery, symbol));
                complete &= layout.complete() && symbol.complete();
                if (layout.state() == FactState.INVALID || symbol.state() == FactState.INVALID)
                    state = FactState.INVALID;
                else if (layout.state() == FactState.FAILED || symbol.state() == FactState.FAILED)
                    state = FactState.FAILED;
                else if (layout.state() == FactState.CONFLICT
                        || symbol.state() == FactState.CONFLICT) {
                    state = FactState.CONFLICT;
                    candidates.clear();
                }
                if (state == FactState.INVALID
                        || state == FactState.FAILED
                        || state == FactState.CONFLICT) complete = false;
            }
        }
        return new FactResult(
                state,
                complete
                        && state != FactState.INVALID
                        && state != FactState.FAILED
                        && state != FactState.PARTIAL,
                candidates,
                attempts,
                List.copyOf(diagnostics),
                List.copyOf(supports.values()),
                recovered);
    }

    /** Returns the recorded result for a fact owned by an initialized object. */
    private FactResult<?> dependencyResult(FactQuery.InitializedObject owner, FactKind kind) {
        for (ObjectDependencyEdge edge : edges)
            if (edge.key().owner().equals(owner) && edge.key().kind() == kind)
                return completedNodes.get(edge.nodeKey().query());
        return null;
    }

    /** Finds the dependency query associated with an initialized object's requested fact kind. */
    private FactQuery<?> dependencyQuery(FactQuery.InitializedObject owner, FactKind kind) {
        for (ObjectDependencyEdge edge : edges)
            if (edge.key().owner().equals(owner) && edge.key().kind() == kind)
                return edge.nodeKey().query();
        throw new IllegalStateException("planned object dependency edge missing");
    }

    /** Identifies a dependency graph node by its fact query. */
    public record DependencyNodeKey(FactQuery<?> query) {
        /** Requires a non-null query for a dependency node key. */
        public DependencyNodeKey {
            java.util.Objects.requireNonNull(query);
        }
    }

    /** Identifies an initialized-object dependency edge by owner and fact kind. */
    public record ObjectDependencyEdgeKey(FactQuery.InitializedObject owner, FactKind kind) {
        /** Requires a non-null owner and fact kind for an object dependency edge key. */
        public ObjectDependencyEdgeKey {
            java.util.Objects.requireNonNull(owner);
            java.util.Objects.requireNonNull(kind);
        }
    }

    /** Connects an initialized-object fact requirement to its query node. */
    public record ObjectDependencyEdge(ObjectDependencyEdgeKey key, DependencyNodeKey nodeKey) {
        /** Requires non-null edge and node keys for an object dependency edge. */
        public ObjectDependencyEdge {
            java.util.Objects.requireNonNull(key);
            java.util.Objects.requireNonNull(nodeKey);
        }
    }
}
