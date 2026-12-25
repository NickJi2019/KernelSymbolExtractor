package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReportProjectionBridge;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveredCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    private ExtractorBuildIdentity producer;
    private final List<ResourceAttempt> preparationAttempts = new ArrayList<>();

    /** Preparation diagnostics for roots that produced no provider-consumable views. */
    public void recordPreparationAttempts(List<ResourceAttempt> attempts) {
        preparationAttempts.addAll(List.copyOf(attempts));
    }

    public FactDependencyGraph(AnalysisRequest callerRequest, AnalysisRequest plannedRequest,
            List<FactQuery<?>> callerQueries, List<FactQuery<?>> hiddenQueries,
            List<ObjectDependencyEdge> edges) {
        this.callerRequest = java.util.Objects.requireNonNull(callerRequest);
        this.plannedRequest = java.util.Objects.requireNonNull(plannedRequest);
        this.callerQueries = List.copyOf(callerQueries);
        this.hiddenQueries = List.copyOf(hiddenQueries);
        this.edges = List.copyOf(edges);
        if (!this.callerQueries.equals(callerRequest.queries()))
            throw new IllegalArgumentException("caller query plan mismatch");
        for (FactQuery<?> hidden : this.hiddenQueries)
            if (!plannedRequest.queries().contains(hidden)) throw new IllegalArgumentException("hidden query missing");
        for (ObjectDependencyEdge edge : this.edges)
            if (!callerRequest.queries().contains(edge.key().owner())
                    || !plannedRequest.queries().contains(edge.nodeKey().query()))
                throw new IllegalArgumentException("dependency edge outside plan");
    }

    public AnalysisRequest getCallerRequest() { return callerRequest; }
    public AnalysisRequest getPlannedRequest() { return plannedRequest; }
    public List<FactQuery<?>> getCallerQueries() { return callerQueries; }
    public List<FactQuery<?>> getHiddenQueries() { return hiddenQueries; }
    public List<ObjectDependencyEdge> getEdges() { return edges; }

    public void record(ObservationBatch batch) {
        java.util.Objects.requireNonNull(batch);
        for (FactQuery<?> query : batch.request().queries()) {
            boolean retained = false;
            for (FactQuery<?> planned : plannedRequest.queries())
                if (planned == query) { retained = true; break; }
            if (!retained) throw new IllegalArgumentException("observation outside exact planned request");
        }
        selectProducer(batch.producer());
        observations.add(batch);
    }

    public void recordExternal(FactReport report) {
        java.util.Objects.requireNonNull(report);
        if (!plannedRequest.equals(report.request()))
            throw new IllegalArgumentException("external projection request mismatch");
        selectProducer(report.producer());
        externalReports.add(report);
    }

    private void selectProducer(ExtractorBuildIdentity candidate) {
        if (producer == null) producer = candidate;
        else if (!producer.equals(candidate)) throw new IllegalArgumentException("producer mismatch");
    }

    public CombinedFactReport merge() { return project(true); }

    public CombinedFactReport mergePlanned() { return project(false); }

    private CombinedFactReport project(boolean callerOnly) {
        ExtractorBuildIdentity selectedProducer = producer == null
                ? BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader()) : producer;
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

        for (ResourceAttempt preparation : preparationAttempts) {
            java.util.LinkedHashSet<ProviderKind> kinds = new java.util.LinkedHashSet<>();
            for (FactQuery<?> query : callerQueries)
                for (ProviderKind kind : query.providers().kinds())
                    if (preparationProvider(preparation.sourceKind(), kind)) kinds.add(kind);
            for (ProviderKind kind : kinds) {
                ProviderAttempt skipped = new ProviderAttempt(kind, ProviderTerminalState.NOT_APPLICABLE,
                        preparation.code(), selectedProducer, List.of());
                attempts.add(skipped);
                java.util.LinkedHashSet<FactScope> scopes = new java.util.LinkedHashSet<>();
                for (FactQuery<?> query : callerQueries) if (query.providers().allows(kind)) scopes.add(query.scope());
                for (FactScope scope : scopes) sources.add(new SourceAttempt(scope, preparation.sourceKind(),
                        DetectedFormat.UNKNOWN, preparation.state(), preparation.code(),
                        preparation.sourceLength(), skipped));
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
            for (FactReport report : externalReports) queryObservations.add(report.result(castQuery(query)));
            completedNodes.put(query, mergeNode(query, queryObservations));
        }

        AnalysisRequest outputRequest = callerOnly ? callerRequest : plannedRequest;
        List<FactQuery<?>> outputQueries = callerOnly ? callerQueries : plannedRequest.queries();
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> projection = new LinkedHashMap<>();
        for (FactQuery<?> query : outputQueries) projection.put(query, completedNodes.get(query));
        return CombinedFactReportProjectionBridge.project(outputRequest, selectedProducer,
                projection, attempts, sources);
    }

    private static boolean preparationProvider(SourceKind source, ProviderKind provider) {
        return switch (source) {
            case IOMEM -> provider == ProviderKind.PHYSICAL_LAYOUT;
            case RAW_BTF, SYSFS_BTF_VMLINUX -> provider == ProviderKind.BTF;
            case SYSTEM_MAP, KALLSYMS_TEXT, PROC_KALLSYMS -> provider == ProviderKind.SYMBOL;
            case RAW_FDT, VENDOR_BOOT, DTBO, ELF_DEVICE_TREES -> provider == ProviderKind.DEVICE_TREE;
            case ANDROID_BOOT, ARM64_IMAGE, ELF_VMLINUX -> provider == ProviderKind.BTF
                    || provider == ProviderKind.SYMBOL || provider == ProviderKind.ARM64_DISASSEMBLY
                    || provider == ProviderKind.STATIC_DATA;
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private FactResult<? extends FactValue> mergeNode(FactQuery<?> query,
            List<FactResult<?>> inputs) {
        LinkedHashMap<FactValue, ArrayList<FactEvidence>> groups = new LinkedHashMap<>();
        ArrayList<FactAttempt> attempts = new ArrayList<>();
        LinkedHashSet<StableCode> diagnostics = new LinkedHashSet<>();
        LinkedHashMap<FactQuery<?>, SupportingFact<?>> supports = new LinkedHashMap<>();
        ArrayList<FactResult<?>> participating = new ArrayList<>();
        ArrayList<RecoveredCandidate<?>> recovered = new ArrayList<>();
        boolean complete = true;
        for (ResourceAttempt preparation : preparationAttempts)
            attempts.add(new FactAttempt.NoInput((FactQuery) query, preparation.code()));
        for (FactResult<?> input : inputs) {
            // Non-applicable coverage can still explain an attempted derivation with real facts.
            for (SupportingFact<?> support : input.supportingFacts())
                supports.putIfAbsent(support.query(), support);
            if (!applies(input)) { attempts.addAll(input.attempts()); continue; }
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
                attempts.add(new FactAttempt.NoInput((FactQuery) query, new StableCode("analysis.no_input")));
        }
        boolean hasAuthoritativeCandidate = participating.stream().flatMap(result -> result.candidates().stream())
                .flatMap(candidate -> candidate.evidence().stream())
                .anyMatch(evidence -> evidence instanceof CandidateEvidence
                        && evidence.source().state() == SourceState.READY);
        if (hasAuthoritativeCandidate) {
            groups.clear();
            for (FactResult<?> result : participating)
                for (ValueCandidate<?> candidate : result.candidates()) {
                    List<FactEvidence> authoritative = candidate.evidence().stream()
                            .filter(evidence -> evidence instanceof CandidateEvidence
                                    && evidence.source().state() == SourceState.READY).collect(Collectors.toList());
                    if (!authoritative.isEmpty()) groups.computeIfAbsent(candidate.value(),
                            ignored -> new ArrayList<>()).addAll(authoritative);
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
            candidates.add(new ValueCandidate<>(group.getKey(), evidenceLevel(evidence),
                    candidatePolicySatisfied(query, evidence), evidence));
        }
        FactState state = participating.isEmpty() && !inputs.isEmpty()
                && inputs.stream().allMatch(input -> input.state() == FactState.UNSUPPORTED)
                ? FactState.UNSUPPORTED : finalState(participating, candidates, recovered, diagnostics);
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
                else if (layout.state() == FactState.CONFLICT || symbol.state() == FactState.CONFLICT) {
                    state = FactState.CONFLICT;
                    candidates.clear();
                }
                if (state == FactState.INVALID || state == FactState.FAILED || state == FactState.CONFLICT)
                    complete = false;
            }
        }
        return new FactResult(state, complete && state != FactState.INVALID
                && state != FactState.FAILED && state != FactState.PARTIAL,
                candidates, attempts, List.copyOf(diagnostics), List.copyOf(supports.values()), recovered);
    }

    private FactResult<?> dependencyResult(FactQuery.InitializedObject owner, FactKind kind) {
        for (ObjectDependencyEdge edge : edges)
            if (edge.key().owner().equals(owner) && edge.key().kind() == kind)
                return completedNodes.get(edge.nodeKey().query());
        return null;
    }

    private FactQuery<?> dependencyQuery(FactQuery.InitializedObject owner, FactKind kind) {
        for (ObjectDependencyEdge edge : edges)
            if (edge.key().owner().equals(owner) && edge.key().kind() == kind)
                return edge.nodeKey().query();
        throw new IllegalStateException("planned object dependency edge missing");
    }

    private static boolean applies(FactResult<?> result) {
        if (result.state() == FactState.UNSUPPORTED) return false;
        if (!result.candidates().isEmpty()) return true;
        if (result.state() != FactState.UNSUPPORTED && result.attempts().isEmpty()) return true;
        return result.attempts().stream().anyMatch(attempt -> attempt.state() != FactAttempt.State.NO_INPUT
                && attempt.state() != FactAttempt.State.SKIPPED
                && (!(attempt instanceof FactAttempt.FromSource from)
                    || from.source().state() != SourceState.BTF_ABSENT && from.source().state() != SourceState.SYMBOL_ABSENT));
    }

    private static FactState finalState(List<FactResult<?>> results,
            List<ValueCandidate<?>> candidates, List<RecoveredCandidate<?>> recovered,
            LinkedHashSet<StableCode> diagnostics) {
        if (results.stream().anyMatch(result -> result.state() != FactState.PARTIAL
                && !result.diagnostics().isEmpty())
                || results.stream().anyMatch(result -> result.state() == FactState.INVALID))
            return FactState.INVALID;
        if (results.stream().anyMatch(result -> result.state() == FactState.FAILED)) return FactState.FAILED;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL)
                && results.stream().flatMap(result -> result.candidates().stream())
                        .flatMap(candidate -> candidate.evidence().stream())
                        .noneMatch(evidence -> evidence instanceof CandidateEvidence
                                && evidence.source().state() == SourceState.READY)) return FactState.PARTIAL;
        if (candidates.size() > 1 || results.stream().anyMatch(result ->
                result.state() == FactState.CONFLICT && result.candidates().isEmpty())) return FactState.CONFLICT;
        if (candidates.size() == 1) return FactState.VALUE;
        if (!recovered.isEmpty()) return FactState.PARTIAL;
        if (results.stream().anyMatch(result -> result.state() == FactState.PARTIAL)) return FactState.PARTIAL;
        if (!results.isEmpty() && results.stream().allMatch(result -> result.state() == FactState.UNSUPPORTED))
            return FactState.UNSUPPORTED;
        return FactState.NO_CANDIDATE;
    }

    private static VerificationLevel evidenceLevel(List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(evidence);
    }

    private static boolean candidatePolicySatisfied(FactQuery<?> query, List<FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.satisfies(query, evidence);
    }

    private static VerificationPolicy verification(FactQuery<?> query) {
        if (query instanceof FactQuery.MemberOffset value) return value.verification();
        if (query instanceof FactQuery.TypeSize value) return value.verification();
        if (query instanceof FactQuery.StructLayout value) return value.verification();
        if (query instanceof FactQuery.EnumValue value) return value.verification();
        if (query instanceof FactQuery.SymbolLookup value) return value.verification();
        if (query instanceof FactQuery.SymbolNeighbor value) return value.verification();
        return ((FactQuery.InitializedObject) query).verification();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SupportingFact<?> supporting(FactQuery<?> query, FactResult<?> result) {
        return new SupportingFact((FactQuery) query, (FactResult) result);
    }

    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    public record DependencyNodeKey(FactQuery<?> query) {
        public DependencyNodeKey { java.util.Objects.requireNonNull(query); }
    }
    public record ObjectDependencyEdgeKey(FactQuery.InitializedObject owner, FactKind kind) {
        public ObjectDependencyEdgeKey {
            java.util.Objects.requireNonNull(owner);
            java.util.Objects.requireNonNull(kind);
        }
    }
    public record ObjectDependencyEdge(ObjectDependencyEdgeKey key, DependencyNodeKey nodeKey) {
        public ObjectDependencyEdge {
            java.util.Objects.requireNonNull(key);
            java.util.Objects.requireNonNull(nodeKey);
        }
    }
}
