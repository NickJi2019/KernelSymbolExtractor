package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleDemand;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata.StaticDataMappings;
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedAnalysis;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.session.DeviceTreeSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.session.TreePropertyObservation;
import io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException;
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedOperation;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;

import java.util.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;
import java.util.stream.Collectors;

import static io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException.resourceFailure;

/** Coordinates one prepared analysis using only the operations supplied by the entry point. */
final class AnalysisCoordinator {
    private final CodeRuleSet codeRules;
    private final AnalysisBindings bindings;
    private final ClassLoader identityLoader;

    AnalysisCoordinator(CodeRuleSet codeRules, AnalysisBindings bindings, ClassLoader identityLoader) {
        this.codeRules = codeRules;
        this.bindings = bindings;
        this.identityLoader = identityLoader;
    }

    /** Maps invalid prepared-provider reports to a failed combined analysis outcome. */
    private static ExtractionOutcome<CombinedFactReport> preparedExternalFailure(
            ExtractionOutcome<CombinedFactReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected
                && rejected.failure().detailCode().value().equals("producer.mismatch"))
            return preparedReportInvalid();
        if (outcome instanceof ExtractionOutcome.Failed<CombinedFactReport> failed
                && failed.stage() == FailureStage.RECONCILIATION) return preparedReportInvalid();
        return outcome;
    }

    /** Creates the failure outcome used when a prepared provider report violates its contract. */
    private static ExtractionOutcome.Failed<CombinedFactReport> preparedReportInvalid() {
        return new ExtractionOutcome.Failed<>(
                FailureStage.RECONCILIATION,
                new ExtractionFailure(
                        new StableCode("analysis.failed"),
                        new StableCode("analysis.report_invalid")));
    }

    /** Builds the provider-supported subset of a planned request for a prepared resource. */
    @SuppressWarnings("unchecked")
    private static AnalysisRequest supportedPreparedRequest(
            AnalysisRequest planned, KernelEvidenceProvider<?> provider, KernelResource resource) {
        KernelEvidenceProvider<KernelResource> typed =
                (KernelEvidenceProvider<KernelResource>) provider;
        List<FactQuery<?>> queries =
                planned.queries().stream()
                        .filter(
                                query ->
                                        query.providers().allows(provider.kind())
                                                && typed.supports(query, resource))
                        .collect(Collectors.toList());
        return queries.isEmpty() ? null : new AnalysisRequest(queries);
    }

    /** Validates that every requested device-tree child has a compatible prepared blob binding. */
    private static String validatePreparedBindings(
            AnalysisRequest planned, Map<DeviceTreeChild, FdtBlob> bindings) {
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = DeviceTreeSelection.selectedView(query);
            if (view == null) continue;
            for (DeviceTreeChild child : DeviceTreeSelection.selectedChildren(view)) {
                FdtBlob blob = bindings.get(child);
                if (blob != null && !bindingMatches(child, blob))
                    return "request.invalid/device_tree.binding_selector_mismatch";
            }
        }
        return null;
    }

    /** Checks that a prepared blob corresponds to the requested device-tree child. */
    private static boolean bindingMatches(DeviceTreeChild child, FdtBlob blob) {
        SourceKind kind = sourceKind(child.input());
        ResourceOrigin origin = blob.origin();
        if (origin.sourceKind() != kind) return false;
        if (child.input() instanceof KernelInput.RawFdt)
            return child.childIndex() != null
                    && child.childIndex() == 0
                    && blob.childIndex().isPresent()
                    && blob.childIndex().getAsInt() == 0
                    && blob.dtboEntry().isEmpty();
        if (child.input() instanceof KernelInput.VendorBoot)
            return child.childIndex() != null
                    && blob.childIndex().isPresent()
                    && blob.childIndex().getAsInt() == child.childIndex()
                    && blob.dtboEntry().isEmpty();
        if (child.input() instanceof KernelInput.Dtbo)
            return child.childIndex() != null
                    && blob.childIndex().isPresent()
                    && blob.childIndex().getAsInt() == child.childIndex()
                    && blob.dtboEntry().isPresent();
        if (child.input() instanceof KernelInput.ElfWithDeviceTrees)
            return child.usesElfSpan()
                    && blob.childIndex().isEmpty()
                    && blob.dtboEntry().isEmpty()
                    && PreparedResourcesAccess.fdtBlobRootOffset(blob) == child.elfOffset().toBits()
                    && blob.size() == child.elfTotalSize().toBits();
        return false;
    }

    /** Returns the complete ordered set of prepared FDT blobs needed by the plan. */
    private static List<FdtBlob> completePreparedFdtBlobs(
            AnalysisRequest planned, Map<DeviceTreeChild, FdtBlob> bindings) {
        ArrayList<FdtBlob> result = new ArrayList<>();
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = DeviceTreeSelection.selectedView(query);
            if (view == null) continue;
            List<DeviceTreeChild> children = DeviceTreeSelection.selectedChildren(view);
            if (children.stream().anyMatch(child -> !bindings.containsKey(child))) continue;
            for (DeviceTreeChild child : children) {
                FdtBlob blob = bindings.get(child);
                // Use identity here so distinct prepared blobs remain distinct even when their
                // value fields compare equal.
                if (result.stream().noneMatch(item -> item == blob)) result.add(blob);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Projects view-bound firmware layout facts from the already completed F1 property observation.
     */
    @SuppressWarnings("unchecked")
    private static SourceKind sourceKind(KernelInput input) {
        return input.source().kind();
    }

    /** Expands a provider's partial report to cover the full analysis request. */
    private static ProviderFactReport expandToRequest(
            AnalysisRequest request, AnalysisRequest providerRequest, ProviderFactReport report) {
        ProviderAttempt primary =
                report.attempts().stream()
                        .filter(attempt -> attempt.kind() == report.kind())
                        .findFirst()
                        .orElseThrow(ProviderContractFailure::new);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (providerRequest.queries().contains(query)) {
                entries.add(entry(query, report.result(castQuery(query))));
            } else {
                entries.add(
                        entry(
                                query,
                                new FactResult<>(
                                        FactState.UNSUPPORTED,
                                        false,
                                        List.of(),
                                        List.of(),
                                        List.of(),
                                        List.of())));
            }
        }
        List<SourceAttempt> primarySources =
                report.sources().stream()
                        .filter(source -> source.providerAttempt() == primary)
                        .collect(Collectors.toList());
        return new ProviderFactReport(
                request, report.producer(), report.kind(), entries, primarySources, primary);
    }

    /** Documents the unchecked model casts used in the following projection helper. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static FactEntry<?> entry(FactQuery query, FactResult result) {
        return new FactEntry(query, result);
    }

    /** Returns the source object represented by a provider input. */
    private static Object sourceOf(Object input) {
        if (input instanceof BtfInput.Raw raw) return raw.source();
        if (input instanceof SymbolInput symbols) return symbols.source();
        if (input instanceof StaticDataInput data) return data.source();
        return null;
    }

    /** Creates an observation batch marking a provider call as stopped for the given reason. */
    private ObservationBatch stoppedReport(
            AnalysisRequest request,
            KernelEvidenceProvider<?> provider,
            Object input,
            StableCode reason) {
        ExtractorBuildIdentity producer =
                BuildIdentityProvider.INSTANCE.current(identityLoader);
        ProviderAttempt attempt =
                new ProviderAttempt(
                        provider.kind(), ProviderTerminalState.FAILED, reason, producer, List.of());
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries())
            entries.add(stoppedEntry(query, provider, input, attempt, reason));
        return new ObservationBatch(
                request, producer, provider.kind(), entries, List.of(attempt), List.of());
    }

    /** Creates a stopped fact entry with provider and source attempt context. */
    private static <T extends FactValue> FactEntry<T> stoppedEntry(
            FactQuery<T> query,
            KernelEvidenceProvider<?> provider,
            Object input,
            ProviderAttempt attempt,
            StableCode reason) {
        boolean supported = supports(provider, query, input);
        FactResult<T> result =
                supported
                        ? new FactResult<>(
                                FactState.FAILED,
                                false,
                                List.of(),
                                List.of(
                                        new FactAttempt.FromProvider(
                                                query, attempt, FactAttempt.State.FAILED, reason)),
                                List.of())
                        : new FactResult<>(
                                FactState.UNSUPPORTED, false, List.of(), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    /** Creates a provider report whose terminal state records the stopped call. */
    private static ProviderFactReport stoppedReport(
            AnalysisRequest request,
            ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider,
            Object input,
            ProviderTerminalState terminal,
            StableCode reason) {
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        ProviderAttempt attempt =
                new ProviderAttempt(provider.kind(), terminal, reason, producer, List.of());
        for (FactQuery<?> query : request.queries())
            entries.add(stoppedEntry(query, provider, input, terminal, reason, attempt));
        return new ProviderFactReport(
                request, producer, provider.kind(), entries, List.of(), attempt);
    }

    /** Creates a stopped fact entry with the requested terminal state and attempt. */
    private static <T extends FactValue> FactEntry<T> stoppedEntry(
            FactQuery<T> query,
            KernelEvidenceProvider<?> provider,
            Object input,
            ProviderTerminalState terminal,
            StableCode reason,
            ProviderAttempt attempt) {
        FactResult<T> result =
                terminal == ProviderTerminalState.NOT_APPLICABLE
                        ? new FactResult<>(
                                FactState.UNSUPPORTED, false, List.of(), List.of(), List.of())
                        : supports(provider, query, input)
                                ? new FactResult<>(
                                        FactState.FAILED,
                                        false,
                                        List.of(),
                                        List.of(
                                                new FactAttempt.FromProvider(
                                                        query,
                                                        attempt,
                                                        FactAttempt.State.FAILED,
                                                        reason)),
                                        List.of())
                                : new FactResult<>(
                                        FactState.UNSUPPORTED,
                                        false,
                                        List.of(),
                                        List.of(),
                                        List.of());
        return new FactEntry<>(query, result);
    }

    /**
     * Checks that a returned report contains only capabilities the provider declared for the
     * request.
     */
    private static void validateCapabilities(
            AnalysisRequest request, ProviderCall<?> call, ProviderFactReport report) {
        validateCapabilities(request, call.provider(), call.input(), report);
    }

    /** Checks report capabilities against the provider's support declaration for this input. */
    private static void validateCapabilities(
            AnalysisRequest request,
            KernelEvidenceProvider<?> provider,
            Object input,
            ProviderFactReport report) {
        for (FactQuery<?> query : request.queries()) {
            boolean supported = supports(provider, query, input);
            FactResult<?> result = report.result(castQuery(query));
            if (!supported
                    && (result.state() != FactState.UNSUPPORTED
                            || !result.candidates().isEmpty()
                            || result.attempts().stream()
                                    .anyMatch(
                                            item ->
                                                    item.state() != FactAttempt.State.NO_INPUT
                                                            && item.state()
                                                                    != FactAttempt.State.SKIPPED)))
                throw new ProviderContractFailure();
        }
    }

    /** Casts a request query to its value type after provider support has been established. */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    /** Returns whether the provider supports this query for the given input. */
    @SuppressWarnings("unchecked")
    private static boolean supports(
            KernelEvidenceProvider<?> provider, FactQuery<?> query, Object input) {
        return query.providers().allows(provider.kind())
                && ((KernelEvidenceProvider<Object>) provider).supports(query, input);
    }

    /** Creates a rejected outcome for a combined analysis report. */
    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(
                RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    /** Creates a failed combined analysis outcome at the specified stage. */
    private static ExtractionOutcome.Failed<CombinedFactReport> failed(
            FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(
                stage,
                new ExtractionFailure(new StableCode("analysis.failed"), new StableCode(detail)));
    }

    /** High-level task coordination; explicit prepared callers retain their serial contract. */
    ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls,
            List<ResourceAttempt> emptyRootAttempts,
            ExtractionExecution execution,
            PreparedSelection ownedPlan) {
        if (request == null
                || resources == null
                || textImageOffsets == null
                || deviceTreeBindings == null
                || externalCalls == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        List<KernelResource> selected;
        List<ProviderCall<?>> calls;
        StaticDataMappings mappings;
        LinkedHashMap<DeviceTreeChild, FdtBlob> fdtBindings;
        try {
            mappings = new StaticDataMappings(textImageOffsets);
            ArrayList<KernelResource> selectedSnapshot = new ArrayList<>(resources.size());
            for (Object resource : resources) {
                if (!(resource instanceof KernelResource typed)) return rejected("request.invalid");
                selectedSnapshot.add(typed);
            }
            selected = List.copyOf(selectedSnapshot);
            fdtBindings = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) deviceTreeBindings).entrySet()) {
                if (!(entry.getKey() instanceof DeviceTreeChild child)
                        || !(entry.getValue() instanceof FdtBlob blob))
                    return rejected("request.invalid");
                FdtBlob previous = fdtBindings.putIfAbsent(child, blob);
                if (previous != null && previous != blob)
                    return rejected("request.invalid/device_tree.binding_conflict");
            }
            ArrayList<ProviderCall<?>> callSnapshot = new ArrayList<>(externalCalls.size());
            for (Object call : externalCalls) {
                if (!(call instanceof ProviderCall<?> typed)) return rejected("request.invalid");
                callSnapshot.add(typed);
            }
            calls = List.copyOf(callSnapshot);
        } catch (RuntimeException invalid) {
            return rejected("request.invalid");
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return resourceFailure();
        }
        try {
            var demands = ownedPlan != null
                    ? ownedPlan.getCodeDemands() : CodeRuleDemand.select(request, codeRules);
            FactDependencyGraph graph = ownedPlan != null
                    ? ownedPlan.getGraph() : PreparedAnalysis.planWithDemands(request, demands);
            for (var attempt : emptyRootAttempts)
                graph.recordPreparationAttempt(
                        attempt, PreparedOperation.emptyProviders(attempt.sourceKind(), request));
            AnalysisRequest planned = graph.getPlannedRequest();
            String bindingFailure = validatePreparedBindings(planned, fdtBindings);
            if (bindingFailure != null) return rejected(bindingFailure);
            ExtractionOutcome<CombinedFactReport> external =
                    calls.isEmpty() ? null : analyzeExternalCalls(planned, calls);
            if (external != null
                    && !(external instanceof ExtractionOutcome.Completed<CombinedFactReport>))
                return preparedExternalFailure(external);
            if (external instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
                try {
                    graph.recordExternal(completed.report());
                } catch (RuntimeException invalid) {
                    return preparedReportInvalid();
                }
            }

            ArrayList<KernelResource> eligible = new ArrayList<>();
            boolean hasCode = !demands.isEmpty();
            if (hasCode)
                for (KernelResource resource : selected)
                    if (resource instanceof Arm64Image
                            && eligible.stream().noneMatch(existing -> existing == resource))
                        eligible.add(resource);
            ArrayList<PreparedStep> steps = new ArrayList<>();
            // Identity is local to one call. A repeated view may need independent
            // attempts even when its input discovery can be shared.
            var reads = new IdentityHashMap<AnalysisBindings.Operation,
                    IdentityHashMap<KernelResource, AnalysisBindings.BorrowedRead>>();
            for (KernelResource resource : selected) {
                for (var operation : bindings.operations()) {
                    var byView = reads.computeIfAbsent(operation, ignored -> new IdentityHashMap<>());
                    for (KernelResource view : operation.views().apply(resource)) {
                        if (byView.containsKey(view)) {
                            if (operation.deduplicateViews()) continue;
                            if (execution == null) byView.computeIfAbsent(view, operation.repeatedRead());
                        } else {
                            // First occurrence uses the ordinary reader. A second can bind
                            // one call-local reader before either step runs.
                            byView.put(view, null);
                        }
                        AnalysisRequest subset = supportedPreparedRequest(planned, operation.provider(), view);
                        if (subset == null) continue;
                        if (eligible.stream().noneMatch(item -> item == view)) eligible.add(view);
                        steps.add(new PreparedStep(view, operation, subset));
                    }
                }
            }
            List<FdtBlob> typedBlobs = completePreparedFdtBlobs(planned, fdtBindings);
            for (FdtBlob blob : typedBlobs)
                if (eligible.stream().noneMatch(item -> item == blob)) eligible.add(blob);
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            PreparedResourcesAccess.CallBorrow borrow = null;
            try {
                if (!eligible.isEmpty()) {
                    try {
                        borrow = PreparedResourcesAccess.borrow(eligible);
                    } catch (IllegalStateException closed) {
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("input.invalid"),
                                        new StableCode("resource.closed")));
                    } catch (IllegalArgumentException invalid) {
                        return rejected("request.invalid");
                    } catch (OutOfMemoryError allocation) {
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        return resourceFailure();
                    }
                }
                ArrayList<ObservationBatch> observations = new ArrayList<>();
                if (execution == null) {
                    for (PreparedStep step : steps) {
                        var read = reads.get(step.operation).get(step.resource);
                        if (read == null) read = step.operation.extract();
                        observations.addAll(analyzeStep(step, borrow, read, ownedPlan != null));
                    }
                } else {
                    List<Integer> stepSources = new ArrayList<>();
                    for (PreparedStep step : steps) stepSources.add(execution.sourceIndex(step.resource));
                    if (hasCode) stepSources.add(-1);
                    execution.plan(stepSources);
                    List<List<ObservationBatch>> batches = execution.map(steps,
                            step -> KernelSourceAccess.identity(step.resource.origin().root()), step -> {
                                int sourceIndex = execution.sourceIndex(step.resource);
                                execution.stepStarted(sourceIndex);
                                List<ObservationBatch> batch;
                                try (PreparedResourcesAccess.CallBorrow workerBorrow =
                                        PreparedResourcesAccess.borrow(List.of(step.resource))) {
                                    batch = analyzeStep(step, workerBorrow, step.operation.extract(), ownedPlan != null);
                                }
                                execution.stepFinished(sourceIndex);
                                return batch;
                            });
                    for (List<ObservationBatch> batch : batches) observations.addAll(batch);
                }

                if (!typedBlobs.isEmpty()) {
                    OperationCheckpoint checkpoint = new OperationCheckpoint();
                    var properties = new ArrayList<TreePropertyObservation>();
                    observations.addAll(bindings.treeRead().run(
                            planned, fdtBindings, borrow, checkpoint, properties, identityLoader));
                    observations.addAll(bindings.physicalRead().run(
                            planned, properties, checkpoint, identityLoader));
                }

                if (mappings.needed(planned, selected)) {
                    for (ObservationBatch observation : observations) {
                        try {
                            graph.record(observation);
                        } catch (RuntimeException invalid) {
                            return preparedReportInvalid();
                        }
                    }
                    observations.clear();
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    CombinedFactReport dependencies;
                    try {
                        dependencies = graph.mergePlanned(identityLoader);
                    } catch (RuntimeException invalid) {
                        return preparedReportInvalid();
                    }
                    for (KernelResource resource : selected) {
                        if (!(resource instanceof Arm64Image image)) continue;
                        var input = mappings.inputFor(image, dependencies);
                        if (input == null) continue;
                        var staticRequest = StaticDataMappings.supportedRequest(
                                planned, bindings.staticData(), input);
                        if (staticRequest == null) continue;
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        ExtractionOutcome<ProviderReport> raw =
                                bindings.staticRead().run(
                                        AnalysisRequestAdapter.toLegacy(staticRequest),
                                        staticRequest,
                                        input,
                                        image,
                                        borrow);
                        if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
                            ExtractionOutcome<ObservationBatch> projected =
                                    ProviderProjection.projectAnalyzerObservations(
                                            staticRequest,
                                            new ExtractionOutcome.Completed<>(completed.report()),
                                            dependencies,
                                            input);
                            if (projected
                                    instanceof ExtractionOutcome.Completed<ObservationBatch> done)
                                observations.add(done.report());
                            else if (projected
                                    instanceof ExtractionOutcome.Cancelled<ObservationBatch>)
                                return new ExtractionOutcome.Cancelled<>(
                                        CancellationReason.CALLER_REQUEST);
                            else return preparedReportInvalid();
                        } else if (raw instanceof ExtractionOutcome.Cancelled<ProviderReport>) {
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        } else if (raw
                                instanceof ExtractionOutcome.Rejected<ProviderReport> rejected) {
                            observations.add(
                                    stoppedReport(
                                            staticRequest,
                                            bindings.staticData(),
                                            input,
                                            rejected.failure().detailCode()));
                        } else if (raw instanceof ExtractionOutcome.Failed<ProviderReport> failed) {
                            String detail = failed.failure().detailCode().value();
                            if (detail.equals("input.source_contract"))
                                return failed(FailureStage.COORDINATION, "input.source_contract");
                            if (detail.equals("resource.scratch_failed")
                                    || detail.equals("resource.allocation_failed"))
                                return failed(FailureStage.RESOURCE, detail);
                            if (failed.stage() == FailureStage.CLEANUP
                                    || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                                return new ExtractionOutcome.Failed<>(
                                        failed.stage(), failed.failure());
                            observations.add(
                                    stoppedReport(
                                            staticRequest,
                                            bindings.staticData(),
                                            input,
                                            failed.failure().detailCode()));
                        }
                    }
                }
                for (ObservationBatch observation : observations) {
                    try {
                        graph.record(observation);
                    } catch (RuntimeException invalid) {
                        return preparedReportInvalid();
                    }
                }
                if (hasCode) {
                    if (execution != null) execution.stepStarted(-1);
                    CombinedFactReport dependencies = graph.mergePlanned(identityLoader);
                    for (ObservationBatch observation :
                            bindings.codeRead().run(demands, selected, dependencies, borrow))
                        graph.record(observation);
                    if (execution != null) execution.stepFinished(-1);
                }
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                if (execution != null) execution.reconciling();
                try {
                    return new ExtractionOutcome.Completed<>(
                            graph.merge(identityLoader));
                } catch (RuntimeException invalid) {
                    return preparedReportInvalid();
                }
            } finally {
                if (borrow != null) {
                    try {
                        borrow.close();
                    } catch (RuntimeException cleanup) {
                        throw new AnalyzerOutcomeException(
                                new ExtractionOutcome.Failed<>(
                                        FailureStage.CLEANUP,
                                        new ExtractionFailure(
                                                new StableCode("cleanup.failed"),
                                                new StableCode("resource.cleanup_failed"))));
                    }
                }
            }
        } catch (AnalyzerOutcomeException stopped) {
            @SuppressWarnings("unchecked")
            ExtractionOutcome<CombinedFactReport> outcome =
                    (ExtractionOutcome<CombinedFactReport>) stopped.outcome;
            return outcome;
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.RESOURCE, "resource.allocation_failed");
        } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException cancelled) {
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException failed) {
            throw failed;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            if (PreparedAnalysis.isSourceContractFailure(invalid))
                return failed(FailureStage.COORDINATION, "input.source_contract");
            if (PreparedAnalysis.isScratchResourceFailure(invalid))
                return failed(FailureStage.RESOURCE, "resource.scratch_failed");
            return failed(FailureStage.COORDINATION, "analysis.failed");
        }
    }

    /** Shared per-step classification, used by serial and worker-owned borrows. */
    private List<ObservationBatch> analyzeStep(PreparedStep step,
            PreparedResourcesAccess.CallBorrow borrow, AnalysisBindings.BorrowedRead read, boolean owned) {
        ArrayList<ObservationBatch> observations = new ArrayList<>();
        if (Thread.currentThread().isInterrupted())
            throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST));
        if (owned && step.resource instanceof Arm64Image image && step.operation.ownedImageRead() != null) {
            step.operation.ownedImageRead().run(step.request, image, borrow,
                    raw -> projectStep(step, raw, observations));
        } else {
            projectStep(step, read.run(step.request, step.resource, borrow), observations);
        }
        return observations;
    }

    private void projectStep(PreparedStep step, ExtractionOutcome<ProviderReport> raw,
            List<ObservationBatch> observations) {
        KernelEvidenceProvider<?> provider = step.operation.provider();
        Object input = step.resource;
        if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            ExtractionOutcome<ObservationBatch> projected =
                    ProviderProjection.projectAnalyzerObservations(
                            step.request,
                            new ExtractionOutcome.Completed<>(completed.report()),
                            null,
                            input);
            if (projected instanceof ExtractionOutcome.Completed<ObservationBatch> done)
                observations.add(done.report());
            else if (projected instanceof ExtractionOutcome.Cancelled<ObservationBatch>)
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(
                        CancellationReason.CALLER_REQUEST));
            else throw new AnalyzerOutcomeException(preparedReportInvalid());
        } else if (raw instanceof ExtractionOutcome.Cancelled<ProviderReport>) {
            throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST));
        } else if (raw instanceof ExtractionOutcome.Rejected<ProviderReport> rejected) {
            observations.add(
                    stoppedReport(
                            step.request,
                            provider,
                            input,
                            rejected.failure().detailCode()));
        } else if (raw instanceof ExtractionOutcome.Failed<ProviderReport> failed) {
            String detail = failed.failure().detailCode().value();
            if (detail.equals("input.source_contract"))
                throw new AnalyzerOutcomeException(failed(FailureStage.COORDINATION, "input.source_contract"));
            if (detail.equals("resource.scratch_failed"))
                throw new AnalyzerOutcomeException(failed(FailureStage.RESOURCE, "resource.scratch_failed"));
            if (detail.equals("resource.allocation_failed"))
                throw new AnalyzerOutcomeException(failed(FailureStage.RESOURCE, "resource.allocation_failed"));
            if (failed.stage() == FailureStage.CLEANUP
                    || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(failed.stage(), failed.failure()));
            observations.add(
                    stoppedReport(
                            step.request,
                            provider,
                            input,
                            failed.failure().detailCode()));
        }
    }

    /** Runs externally supplied provider calls and gathers their reports. */
    private ExtractionOutcome<CombinedFactReport> analyzeExternalCalls(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        try {
            return analyzeInternal(request, calls);
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return resourceFailure();
        }
    }

    /** Runs the analyzer's internal provider calls and gathers their reports. */
    private ExtractionOutcome<CombinedFactReport> analyzeInternal(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        if (request == null || calls == null) return rejected("request.invalid");
        List<ProviderCall<?>> owned;
        try {
            owned = List.copyOf(calls);
        } catch (RuntimeException invalid) {
            return rejected("request.invalid");
        }
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        if (owned.isEmpty()) return complete(request, List.of());

        ArrayList<AttemptResult> gathered = new ArrayList<>();
        for (int index = 0; index < owned.size(); index++) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            ProviderCall<?> call = owned.get(index);
            List<FactQuery<?>> supported =
                    request.queries().stream()
                            .filter(
                                    query ->
                                            query.providers().allows(call.kind())
                                                    && call.supports(query))
                            .collect(Collectors.toList());
            if (supported.isEmpty()) {
                gathered.add(
                        new AttemptResult(
                                index,
                                null,
                                ProviderTerminalState.NOT_APPLICABLE,
                                new StableCode("analysis.no_matching_query"),
                                null,
                                call.provider(),
                                call.input()));
                continue;
            }
            AnalysisRequest providerRequest;
            try {
                providerRequest = new AnalysisRequest(supported);
            } catch (RuntimeException invalid) {
                return rejected("request.invalid");
            }
            ExtractionOutcome<ProviderFactReport> outcome;
            try {
                outcome = call.extract(providerRequest);
            } catch (RuntimeException providerFailure) {
                gathered.add(
                        new AttemptResult(
                                index,
                                null,
                                ProviderTerminalState.FAILED,
                                new StableCode("analysis.provider_failed"),
                                null,
                                call.provider(),
                                call.input()));
                continue;
            }
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed) {
                ProviderFactReport report = completed.report();
                if (!providerRequest.equals(report.request()) || call.kind() != report.kind())
                    return rejected("provider.report_capability_mismatch");
                try {
                    validateCapabilities(providerRequest, call, report);
                    ProviderFactReport expanded = expandToRequest(request, providerRequest, report);
                    gathered.add(
                            new AttemptResult(
                                    index,
                                    expanded,
                                    null,
                                    null,
                                    report.producer(),
                                    call.provider(),
                                    call.input()));
                } catch (ProviderContractFailure invalid) {
                    return rejected("provider.report_capability_mismatch");
                } catch (RuntimeException invalid) {
                    return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
                }
            } else if (outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected) {
                gathered.add(
                        new AttemptResult(
                                index,
                                null,
                                ProviderTerminalState.FAILED,
                                rejected.failure().detailCode(),
                                null,
                                call.provider(),
                                call.input()));
            } else if (outcome
                    instanceof ExtractionOutcome.Failed<ProviderFactReport> providerFailure) {
                if (providerFailure.stage() == FailureStage.CLEANUP
                        || providerFailure.stage() == FailureStage.INTERNAL_INVARIANT)
                    return new ExtractionOutcome.Failed<>(
                            providerFailure.stage(), providerFailure.failure());
                if (call.input() instanceof StaticDataInput.AndroidBootWithFacts
                        && providerFailure
                                .failure()
                                .detailCode()
                                .value()
                                .equals("input.source_contract"))
                    return new ExtractionOutcome.Failed<>(
                            FailureStage.COORDINATION, providerFailure.failure());
                if (providerFailure.stage() == FailureStage.RESOURCE) {
                    gathered.add(
                            new AttemptResult(
                                    index,
                                    null,
                                    ProviderTerminalState.FAILED,
                                    providerFailure.failure().detailCode(),
                                    null,
                                    call.provider(),
                                    call.input()));
                } else
                    gathered.add(
                            new AttemptResult(
                                    index,
                                    null,
                                    ProviderTerminalState.FAILED,
                                    providerFailure.failure().detailCode(),
                                    null,
                                    call.provider(),
                                    call.input()));
            } else if (outcome
                    instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled) {
                return new ExtractionOutcome.Cancelled<>(cancelled.reason());
            }
        }
        return complete(request, gathered);
    }

    /** Combines gathered provider attempts into the final report for the request. */
    private ExtractionOutcome<CombinedFactReport> complete(
            AnalysisRequest request, List<AttemptResult> gathered) {
        try {
            ExtractorBuildIdentity producer =
                    BuildIdentityProvider.INSTANCE.current(identityLoader);
            ArrayList<ProviderFactReport> reports = new ArrayList<>();
            IdentityHashMap<ProviderFactReport, Boolean> seenReports = new IdentityHashMap<>();
            for (AttemptResult item : gathered) {
                if (item.producer != null && !item.producer.equals(producer))
                    return rejected("producer.mismatch");
                if (item.report != null && seenReports.put(item.report, true) != null)
                    return failed(FailureStage.RECONCILIATION, "analysis.duplicate_report");
                if (item.report != null) {
                    reports.add(item.report);
                } else {
                    reports.add(
                            stoppedReport(
                                    request,
                                    producer,
                                    item.provider,
                                    item.input,
                                    item.terminal,
                                    item.reason));
                }
            }
            return new ExtractionOutcome.Completed<>(
                    CombinedFactReport.merge(request, producer, reports));
        } catch (RuntimeException invalid) {
            return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
        }
    }

    /** Pairs a prepared resource with its bound operation and supported request. */
    private record PreparedStep(
            KernelResource resource, AnalysisBindings.Operation operation, AnalysisRequest request) {}

    /** Carries one provider call's order, report, terminal state, identity, provider, and input. */
    private record AttemptResult(
            int ordinal,
            ProviderFactReport report,
            ProviderTerminalState terminal,
            StableCode reason,
            ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider,
            Object input) {}

    /** Signals that a provider call was cancelled before producing its report. */
    private static final class ProviderCancelled extends RuntimeException {}

    /** Signals that a provider returned a report that violates the provider contract. */
    private static final class ProviderContractFailure extends RuntimeException {}

    /** Carries a hard provider failure that must terminate analysis. */
    private static final class ProviderHardFailure extends RuntimeException {
        final FailureStage stage;
        final ExtractionFailure failure;

        /** Creates a hard provider failure with the stage and underlying extraction failure. */
        ProviderHardFailure(FailureStage stage, ExtractionFailure failure) {
            this.stage = stage;
            this.failure = failure;
        }
    }
}
