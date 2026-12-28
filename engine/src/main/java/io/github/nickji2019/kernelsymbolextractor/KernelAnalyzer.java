/*
 * Coordinates prepared resource analysis and merges provider results into one fact report.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleCoordinator;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.OverlayComposer;
import io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException;
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;

import java.util.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;
import java.util.stream.Collectors;

import static io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.PreparedDeviceTreeProvider.*;
import static io.github.nickji2019.kernelsymbolextractor.internal.provider.physical.PhysicalLayoutProvider.collectPreparedPhysicalLayout;
import static io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException.resourceFailure;

/** Blocking coordination of caller-selected providers with one final fact projection. */
public final class KernelAnalyzer {
    private final CodeRuleSet codeRules;

    /** Creates an analyzer with no code rules; callers supply rules explicitly. */
    public KernelAnalyzer() {
        this(new CodeRuleSet(List.of()));
    }

    /** Creates an analyzer using the supplied code rules. */
    KernelAnalyzer(CodeRuleSet codeRules) {
        this.codeRules = codeRules;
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
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null
                    || !query.providers()
                            .allows(
                                    query instanceof FactQuery.PhysicalRegion
                                                    || query instanceof FactQuery.KernelPhysicalLoad
                                                    || query
                                                            instanceof
                                                            FactQuery.KernelPhysicalOffset
                                            ? ProviderKind.PHYSICAL_LAYOUT
                                            : ProviderKind.DEVICE_TREE)) continue;
            for (DeviceTreeChild child : selectedChildren(view)) {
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
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null
                    || !query.providers()
                            .allows(
                                    query instanceof FactQuery.PhysicalRegion
                                                    || query instanceof FactQuery.KernelPhysicalLoad
                                                    || query
                                                            instanceof
                                                            FactQuery.KernelPhysicalOffset
                                            ? ProviderKind.PHYSICAL_LAYOUT
                                            : ProviderKind.DEVICE_TREE)) continue;
            List<DeviceTreeChild> children = selectedChildren(view);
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
        if (input instanceof KernelInput.AndroidBoot) return SourceKind.ANDROID_BOOT;
        if (input instanceof KernelInput.Arm64Image) return SourceKind.ARM64_IMAGE;
        if (input instanceof KernelInput.Vmlinux) return SourceKind.ELF_VMLINUX;
        if (input instanceof KernelInput.SystemMap) return SourceKind.SYSTEM_MAP;
        if (input instanceof KernelInput.KallsymsText) return SourceKind.KALLSYMS_TEXT;
        if (input instanceof KernelInput.ProcKallsyms) return SourceKind.PROC_KALLSYMS;
        if (input instanceof KernelInput.RawFdt) return SourceKind.RAW_FDT;
        if (input instanceof KernelInput.VendorBoot) return SourceKind.VENDOR_BOOT;
        if (input instanceof KernelInput.Dtbo) return SourceKind.DTBO;
        if (input instanceof KernelInput.ElfWithDeviceTrees) return SourceKind.ELF_DEVICE_TREES;
        throw new IllegalArgumentException("input has no symbol source kind");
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
    private static ObservationBatch stoppedReport(
            AnalysisRequest request,
            KernelEvidenceProvider<?> provider,
            Object input,
            StableCode reason) {
        ExtractorBuildIdentity producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader());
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

    /**
     * Analyzes caller-selected prepared resources without reopening their source roots. The caller
     * retains ownership of every resource and its PreparedResources owner.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request, List<? extends KernelResource> resources) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), List.of());
    }

    /**
     * Runs explicit external calls before borrowing selected prepared BTF and Symbol resources.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, and mapped Image StaticData phases under one call borrow. Image
     * mappings are keyed by the selected {@link Arm64Image} object identity. The caller retains
     * ownership of every resource and its PreparedResources owner.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param textImageOffsets byte offsets of {@code _text} in the selected Images
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, textImageOffsets, Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, typed DeviceTree and mapped StaticData under one call borrow.
     * DeviceTree selectors remain detached from resource ownership; each selected FDT child must be
     * explicitly associated with its still-open prepared blob in {@code deviceTreeBindings}.
     *
     * @param request caller query set
     * @param resources caller-selected BTF, Symbol, and Image views
     * @param textImageOffsets byte offsets of {@code _text} for selected Images
     * @param deviceTreeBindings selector-to-blob associations for selected FDT children
     * @param externalCalls explicitly selected external provider calls
     * @return one final caller-only report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(
                request, resources, textImageOffsets, deviceTreeBindings, externalCalls, List.of());
    }

    /**
     * Analyzes prepared resources, binds image and device-tree metadata, and combines their
     * provider facts.
     */
    ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls,
            List<ResourceAttempt> emptyRootAttempts) {
        return analyzePrepared(request, resources, textImageOffsets, deviceTreeBindings,
                externalCalls, emptyRootAttempts, null);
    }

    /** High-level task coordination; explicit prepared callers retain their serial contract. */
    ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls,
            List<ResourceAttempt> emptyRootAttempts,
            ExtractionExecution execution) {
        if (request == null
                || resources == null
                || textImageOffsets == null
                || deviceTreeBindings == null
                || externalCalls == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        List<KernelResource> selected;
        List<ProviderCall<?>> calls;
        IdentityHashMap<Arm64Image, UInt64> offsets;
        LinkedHashMap<DeviceTreeChild, FdtBlob> fdtBindings;
        try {
            offsets = new IdentityHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) textImageOffsets).entrySet()) {
                if (!(entry.getKey() instanceof Arm64Image image)
                        || !(entry.getValue() instanceof UInt64 offset))
                    return rejected("request.invalid");
                offsets.put(image, offset);
            }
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
            FactDependencyGraph graph =
                    CodeRuleCoordinator.plan(EngineBridge.planPreparedAnalysis(request), codeRules);
            graph.recordPreparationAttempts(emptyRootAttempts);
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
            boolean hasCode = CodeRuleCoordinator.requested(request, codeRules);
            if (hasCode)
                for (KernelResource resource : selected)
                    if (resource instanceof Arm64Image
                            && eligible.stream().noneMatch(existing -> existing == resource))
                        eligible.add(resource);
            ArrayList<PreparedStep> steps = new ArrayList<>();
            IdentityHashMap<KernelResource, Boolean> scheduledSymbols = new IdentityHashMap<>();
            for (KernelResource resource : selected) {
                List<? extends KernelResource> symbolViews =
                        resource instanceof Arm64Image image
                                ? PreparedResourcesAccess.embeddedKallsymsTables(image)
                                : List.of(resource);
                if (symbolViews.isEmpty()) symbolViews = List.of(resource);
                for (KernelResource symbolView : symbolViews) {
                    if (scheduledSymbols.put(symbolView, Boolean.TRUE) != null) continue;
                    AnalysisRequest symbols =
                            supportedPreparedRequest(
                                    planned, KernelExtractors.symbols(), symbolView);
                    if (symbols == null) continue;
                    if (eligible.stream().noneMatch(item -> item == symbolView))
                        eligible.add(symbolView);
                    steps.add(new PreparedStep(symbolView, ProviderKind.SYMBOL, symbols));
                }
                AnalysisRequest btf =
                        supportedPreparedRequest(planned, KernelExtractors.btf(), resource);
                if (btf != null && eligible.stream().noneMatch(item -> item == resource))
                    eligible.add(resource);
                if (btf != null) steps.add(new PreparedStep(resource, ProviderKind.BTF, btf));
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
                    for (PreparedStep step : steps) observations.addAll(analyzeStep(step, borrow));
                } else {
                    List<Integer> stepSources = new ArrayList<>();
                    for (PreparedStep step : steps) stepSources.add(execution.sourceIndex(step.resource));
                    if (hasCode) stepSources.add(-1);
                    execution.plan(stepSources);
                    List<List<ObservationBatch>> batches = execution.map(steps,
                            step -> step.resource.origin().root(), step -> {
                                int sourceIndex = execution.sourceIndex(step.resource);
                                execution.stepStarted(sourceIndex);
                                List<ObservationBatch> batch;
                                try (PreparedResourcesAccess.CallBorrow workerBorrow =
                                        PreparedResourcesAccess.borrow(List.of(step.resource))) {
                                    batch = analyzeStep(step, workerBorrow);
                                }
                                execution.stepFinished(sourceIndex);
                                return batch;
                            });
                    for (List<ObservationBatch> batch : batches) observations.addAll(batch);
                }

                if (!typedBlobs.isEmpty()) {
                    OperationCheckpoint checkpoint = new OperationCheckpoint();
                    IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions =
                            new IdentityHashMap<>();
                    observations.addAll(
                            collectPreparedDeviceTree(
                                    planned,
                                    fdtBindings,
                                    borrow,
                                    checkpoint,
                                    compositions,
                                    KernelAnalyzer.class.getClassLoader()));
                    observations.addAll(
                            collectPreparedPhysicalLayout(
                                    planned,
                                    observations,
                                    borrow,
                                    checkpoint,
                                    compositions,
                                    KernelAnalyzer.class.getClassLoader()));
                }

                boolean hasMappedStaticData =
                        planned.queries().stream()
                                        .anyMatch(
                                                query ->
                                                        query
                                                                        instanceof
                                                                        FactQuery.InitializedObject
                                                                                object
                                                                && object.scope()
                                                                        .equals(
                                                                                FactScope
                                                                                        .kernelImage()))
                                && selected.stream()
                                        .anyMatch(
                                                resource ->
                                                        resource instanceof Arm64Image image
                                                                && offsets.containsKey(image));
                if (hasMappedStaticData) {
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
                        dependencies = graph.mergePlanned();
                    } catch (RuntimeException invalid) {
                        return preparedReportInvalid();
                    }
                    for (KernelResource resource : selected) {
                        if (!(resource instanceof Arm64Image image)) continue;
                        UInt64 textImageOffset = offsets.get(image);
                        if (textImageOffset == null) continue;
                        StaticDataInput.AndroidBootWithFacts input =
                                new StaticDataInput.AndroidBootWithFacts(
                                        image.origin().root(), textImageOffset, dependencies);
                        List<FactQuery<?>> staticQueries =
                                planned.queries().stream()
                                        .filter(
                                                query ->
                                                        query
                                                                        instanceof
                                                                        FactQuery.InitializedObject
                                                                                object
                                                                && object.scope()
                                                                        .equals(
                                                                                FactScope
                                                                                        .kernelImage())
                                                                && KernelExtractors.staticData()
                                                                        .supports(query, input))
                                        .collect(Collectors.toList());
                        if (staticQueries.isEmpty()) continue;
                        AnalysisRequest staticRequest = new AnalysisRequest(staticQueries);
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        ExtractionOutcome<ProviderReport> raw =
                                EngineBridge.extractPreparedStaticData(
                                        AnalysisRequestAdapter.toLegacy(staticRequest),
                                        staticRequest,
                                        input,
                                        image,
                                        borrow);
                        if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
                            ExtractionOutcome<ObservationBatch> projected =
                                    KernelExtractors.projectAnalyzerObservations(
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
                                            KernelExtractors.staticData(),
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
                                            KernelExtractors.staticData(),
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
                    CombinedFactReport dependencies = graph.mergePlanned();
                    for (ObservationBatch observation :
                            CodeRuleCoordinator.collect(
                                    request, codeRules, selected, dependencies, borrow))
                        graph.record(observation);
                    if (execution != null) execution.stepFinished(-1);
                }
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                if (execution != null) execution.reconciling();
                try {
                    return new ExtractionOutcome.Completed<>(graph.merge());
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
            if (EngineBridge.isSourceContractFailure(invalid))
                return failed(FailureStage.COORDINATION, "input.source_contract");
            if (EngineBridge.isScratchResourceFailure(invalid))
                return failed(FailureStage.RESOURCE, "resource.scratch_failed");
            return failed(FailureStage.COORDINATION, "analysis.failed");
        }
    }

    /** Shared per-step classification, used by serial and worker-owned borrows. */
    private static List<ObservationBatch> analyzeStep(PreparedStep step,
            PreparedResourcesAccess.CallBorrow borrow) {
        ArrayList<ObservationBatch> observations = new ArrayList<>();
        if (Thread.currentThread().isInterrupted())
            throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST));
        ExtractionOutcome<ProviderReport> raw =
                step.kind == ProviderKind.SYMBOL
                        ? KernelExtractors.extractPreparedSymbolsBorrowed(
                                step.request, step.resource, borrow)
                        : KernelExtractors.extractPreparedBtfBorrowed(
                                step.request, step.resource, borrow);
        KernelEvidenceProvider<?> provider =
                step.kind == ProviderKind.SYMBOL
                        ? KernelExtractors.symbols()
                        : KernelExtractors.btf();
        Object input = step.resource;
        if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            ExtractionOutcome<ObservationBatch> projected =
                    KernelExtractors.projectAnalyzerObservations(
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
        return observations;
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
                    BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader());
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

    /** Pairs a prepared resource with its provider kind and supported request. */
    private record PreparedStep(
            KernelResource resource, ProviderKind kind, AnalysisRequest request) {}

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
