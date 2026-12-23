package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.FdtParser;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.FdtValues;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.FdtSpan;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.VendorBootParser;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.DtboTableParser;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.ElfFdtLocator;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.OverlayComposer;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.DeviceTreeTableEntry;
import io.github.nickji2019.kernelsymbolextractor.internal.devicetree.ContainerMalformed;
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalReadFailed;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalAccessDenied;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Blocking coordination of caller-selected providers with one final fact projection. */
public final class KernelAnalyzer {
    /**
     * Analyzes caller-selected prepared resources without reopening their source roots.
     * The caller retains ownership of every resource and its PreparedResources owner.
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), List.of());
    }

    /**
     * Runs explicit external calls before borrowing selected prepared BTF and Symbol resources.
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources, List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, and mapped Image StaticData phases under one call borrow.
     * Image mappings are keyed by the selected {@link Arm64Image} object identity.
     * The caller retains ownership of every resource and its PreparedResources owner.
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param textImageOffsets byte offsets of {@code _text} in the selected Images
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources, Map<Arm64Image, UInt64> textImageOffsets,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, textImageOffsets, Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, typed DeviceTree and mapped StaticData under one call borrow.
     * DeviceTree selectors remain detached from resource ownership; each selected FDT child must be
     * explicitly associated with its still-open prepared blob in {@code deviceTreeBindings}.
     * @param request caller query set
     * @param resources caller-selected BTF, Symbol, and Image views
     * @param textImageOffsets byte offsets of {@code _text} for selected Images
     * @param deviceTreeBindings selector-to-blob associations for selected FDT children
     * @param externalCalls explicitly selected external provider calls
     * @return one final caller-only report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources, Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, textImageOffsets, deviceTreeBindings, externalCalls, List.of());
    }

    ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources, Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls, List<ResourceAttempt> emptyRootAttempts) {
        return analyzePrepared(request, resources, textImageOffsets, deviceTreeBindings, externalCalls,
                emptyRootAttempts, CodeRules.builtin());
    }

    ExtractionOutcome<CombinedFactReport> analyzePrepared(AnalysisRequest request,
            List<? extends KernelResource> resources, Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls, List<ResourceAttempt> emptyRootAttempts,
            CodeRuleSet rules) {
        if (request == null || resources == null || textImageOffsets == null
                || deviceTreeBindings == null || externalCalls == null)
            return rejected("request.invalid");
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
                        || !(entry.getValue() instanceof UInt64 offset)) return rejected("request.invalid");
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
                        || !(entry.getValue() instanceof FdtBlob blob)) return rejected("request.invalid");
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
            FactDependencyGraph graph = CodeRuleCoordinator.plan(EngineBridge.planPreparedAnalysis(request), rules);
            graph.recordPreparationAttempts(emptyRootAttempts);
            AnalysisRequest planned = graph.getPlannedRequest();
            String bindingFailure = validatePreparedBindings(planned, fdtBindings);
            if (bindingFailure != null) return rejected(bindingFailure);
            ExtractionOutcome<CombinedFactReport> external = calls.isEmpty()
                    ? null : analyzeExternalCalls(planned, calls);
            if (external != null && !(external instanceof ExtractionOutcome.Completed<CombinedFactReport>))
                return preparedExternalFailure(external);
            if (external instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
                try { graph.recordExternal(completed.report()); }
                catch (RuntimeException invalid) { return preparedReportInvalid(); }
            }

            ArrayList<KernelResource> eligible = new ArrayList<>();
            ArrayList<PreparedStep> steps = new ArrayList<>();
            IdentityHashMap<KernelResource, Boolean> scheduledSymbols = new IdentityHashMap<>();
            for (KernelResource resource : selected) {
                List<? extends KernelResource> symbolViews = resource instanceof Arm64Image image
                        ? PreparedResourcesAccess.embeddedKallsymsTables(image) : List.of(resource);
                if (symbolViews.isEmpty()) symbolViews = List.of(resource);
                for (KernelResource symbolView : symbolViews) {
                    if (scheduledSymbols.put(symbolView, Boolean.TRUE) != null) continue;
                    AnalysisRequest symbols = supportedPreparedRequest(planned, KernelExtractors.symbols(), symbolView);
                    if (symbols == null) continue;
                    if (eligible.stream().noneMatch(item -> item == symbolView)) eligible.add(symbolView);
                    steps.add(new PreparedStep(symbolView, ProviderKind.SYMBOL, symbols));
                }
                AnalysisRequest btf = supportedPreparedRequest(planned, KernelExtractors.btf(), resource);
                boolean code = CodeRuleCoordinator.accepts(resource) && request.queries().stream()
                        .anyMatch(query -> rules.rules().stream().anyMatch(rule -> CodeRuleCoordinator.applies(query, rule)));
                if ((btf != null || code) && eligible.stream().noneMatch(item -> item == resource)) eligible.add(resource);
                if (btf != null) steps.add(new PreparedStep(resource, ProviderKind.BTF, btf));
            }
            List<FdtBlob> typedBlobs = completePreparedFdtBlobs(planned, fdtBindings);
            for (FdtBlob blob : typedBlobs) if (eligible.stream().noneMatch(item -> item == blob))
                eligible.add(blob);
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            PreparedResourcesAccess.CallBorrow borrow = null;
            try {
                if (!eligible.isEmpty()) {
                    try { borrow = PreparedResourcesAccess.borrow(eligible); }
                    catch (IllegalStateException closed) {
                        return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(new StableCode("input.invalid"),
                                        new StableCode("resource.closed")));
                    } catch (IllegalArgumentException invalid) { return rejected("request.invalid"); }
                    catch (OutOfMemoryError allocation) {
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                        return resourceFailure();
                    }
                }
                ArrayList<ObservationBatch> observations = new ArrayList<>();
                for (PreparedStep step : steps) {
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    ExtractionOutcome<ProviderReport> raw = step.kind == ProviderKind.SYMBOL
                            ? KernelExtractors.extractPreparedSymbolsBorrowed(step.request, step.resource, borrow)
                            : KernelExtractors.extractPreparedBtfBorrowed(step.request, step.resource, borrow);
                    KernelEvidenceProvider<?> provider = step.kind == ProviderKind.SYMBOL
                            ? KernelExtractors.symbols() : KernelExtractors.btf();
                    Object input = step.resource;
                    if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
                        ExtractionOutcome<ObservationBatch> projected = KernelExtractors.projectAnalyzerObservations(
                                step.request, new ExtractionOutcome.Completed<>(completed.report()), null, input);
                        if (projected instanceof ExtractionOutcome.Completed<ObservationBatch> done)
                            observations.add(done.report());
                        else if (projected instanceof ExtractionOutcome.Cancelled<ObservationBatch>)
                            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                        else return preparedReportInvalid();
                    } else if (raw instanceof ExtractionOutcome.Cancelled<ProviderReport>) {
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    } else if (raw instanceof ExtractionOutcome.Rejected<ProviderReport> rejected) {
                        observations.add(stoppedReport(step.request, provider, input,
                                rejected.failure().detailCode()));
                    } else if (raw instanceof ExtractionOutcome.Failed<ProviderReport> failed) {
                        String detail = failed.failure().detailCode().value();
                        if (detail.equals("input.source_contract"))
                            return failed(FailureStage.COORDINATION, "input.source_contract");
                        if (detail.equals("resource.scratch_failed"))
                            return failed(FailureStage.RESOURCE, "resource.scratch_failed");
                        if (detail.equals("resource.allocation_failed"))
                            return failed(FailureStage.RESOURCE, "resource.allocation_failed");
                        if (failed.stage() == FailureStage.CLEANUP || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
                        observations.add(stoppedReport(step.request, provider, input, failed.failure().detailCode()));
                    }
                }

                if (!typedBlobs.isEmpty()) {
                    OperationCheckpoint checkpoint = new OperationCheckpoint();
                    IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions = new IdentityHashMap<>();
                    observations.addAll(collectPreparedDeviceTree(planned, fdtBindings,
                            borrow, checkpoint, compositions));
                    observations.addAll(collectPreparedPhysicalLayout(planned, observations, borrow,
                            checkpoint, compositions));
                }

                if (request.queries().stream().anyMatch(query -> query instanceof FactQuery.MemberOffset
                        && query.providers().allows(ProviderKind.ARM64_DISASSEMBLY))) {
                    for (ObservationBatch observation : observations) graph.record(observation);
                    observations.clear();
                    CombinedFactReport codeDependencies = graph.mergePlanned();
                    observations.addAll(CodeRuleCoordinator.collect(request, rules, selected, codeDependencies, borrow));
                }

                boolean hasMappedStaticData = planned.queries().stream().anyMatch(query ->
                        query instanceof FactQuery.InitializedObject object
                                && object.scope().equals(FactScope.kernelImage()))
                        && selected.stream().anyMatch(resource -> resource instanceof Arm64Image image
                                && offsets.containsKey(image));
                if (hasMappedStaticData) {
                    for (ObservationBatch observation : observations) {
                        try { graph.record(observation); }
                        catch (RuntimeException invalid) { return preparedReportInvalid(); }
                    }
                    observations.clear();
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    CombinedFactReport dependencies;
                    try { dependencies = graph.mergePlanned(); }
                    catch (RuntimeException invalid) { return preparedReportInvalid(); }
                    for (KernelResource resource : selected) {
                        if (!(resource instanceof Arm64Image image)) continue;
                        UInt64 textImageOffset = offsets.get(image);
                        if (textImageOffset == null) continue;
                        StaticDataInput.AndroidBootWithFacts input = new StaticDataInput.AndroidBootWithFacts(
                                image.origin().root(), textImageOffset, dependencies);
                        List<FactQuery<?>> staticQueries = planned.queries().stream()
                                .filter(query -> query instanceof FactQuery.InitializedObject object
                                        && object.scope().equals(FactScope.kernelImage())
                                        && KernelExtractors.staticData().supports(query, input))
                                .collect(Collectors.toList());
                        if (staticQueries.isEmpty()) continue;
                        AnalysisRequest staticRequest = new AnalysisRequest(staticQueries);
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                        ExtractionOutcome<ProviderReport> raw = EngineBridge.extractPreparedStaticData(
                                AnalysisRequestAdapter.toLegacy(staticRequest), staticRequest,
                                input, image, borrow);
                        if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
                            ExtractionOutcome<ObservationBatch> projected = KernelExtractors.projectAnalyzerObservations(
                                    staticRequest, new ExtractionOutcome.Completed<>(completed.report()),
                                    dependencies, input);
                            if (projected instanceof ExtractionOutcome.Completed<ObservationBatch> done)
                                observations.add(done.report());
                            else if (projected instanceof ExtractionOutcome.Cancelled<ObservationBatch>)
                                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                            else return preparedReportInvalid();
                        } else if (raw instanceof ExtractionOutcome.Cancelled<ProviderReport>) {
                            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                        } else if (raw instanceof ExtractionOutcome.Rejected<ProviderReport> rejected) {
                            observations.add(stoppedReport(staticRequest, KernelExtractors.staticData(), input,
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
                                return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
                            observations.add(stoppedReport(staticRequest, KernelExtractors.staticData(), input,
                                    failed.failure().detailCode()));
                        }
                    }
                }
                for (ObservationBatch observation : observations) {
                    try { graph.record(observation); }
                    catch (RuntimeException invalid) { return preparedReportInvalid(); }
                }
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                try { return new ExtractionOutcome.Completed<>(graph.merge()); }
                catch (RuntimeException invalid) { return preparedReportInvalid(); }
            } finally {
                if (borrow != null) {
                    try { borrow.close(); }
                    catch (RuntimeException cleanup) {
                        throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.CLEANUP,
                                new ExtractionFailure(new StableCode("cleanup.failed"),
                                        new StableCode("resource.cleanup_failed"))));
                    }
                }
            }
        } catch (CodeRuleCoordinator.CleanupFailure cleanup) {
            return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
        } catch (AnalyzerOutcomeException stopped) {
            @SuppressWarnings("unchecked")
            ExtractionOutcome<CombinedFactReport> outcome =
                    (ExtractionOutcome<CombinedFactReport>) stopped.outcome;
            return outcome;
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.RESOURCE, "resource.allocation_failed");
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

    private static ExtractionOutcome<CombinedFactReport> preparedExternalFailure(
            ExtractionOutcome<CombinedFactReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected
                && rejected.failure().detailCode().value().equals("producer.mismatch"))
            return preparedReportInvalid();
        if (outcome instanceof ExtractionOutcome.Failed<CombinedFactReport> failed
                && failed.stage() == FailureStage.RECONCILIATION)
            return preparedReportInvalid();
        return outcome;
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> preparedReportInvalid() {
        return new ExtractionOutcome.Failed<>(FailureStage.RECONCILIATION,
                new ExtractionFailure(new StableCode("analysis.failed"),
                        new StableCode("analysis.report_invalid")));
    }

    private record PreparedStep(KernelResource resource, ProviderKind kind, AnalysisRequest request) {}

    @SuppressWarnings("unchecked")
    private static AnalysisRequest supportedPreparedRequest(AnalysisRequest planned,
            KernelEvidenceProvider<?> provider, KernelResource resource) {
        KernelEvidenceProvider<KernelResource> typed = (KernelEvidenceProvider<KernelResource>) provider;
        List<FactQuery<?>> queries = planned.queries().stream()
                .filter(query -> query.providers().allows(provider.kind()) && typed.supports(query, resource)).collect(Collectors.toList());
        return queries.isEmpty() ? null : new AnalysisRequest(queries);
    }

    private static String validatePreparedBindings(AnalysisRequest planned,
            Map<DeviceTreeChild, FdtBlob> bindings) {
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null || !query.providers().allows(query instanceof FactQuery.PhysicalRegion
                    || query instanceof FactQuery.KernelPhysicalLoad || query instanceof FactQuery.KernelPhysicalOffset
                    ? ProviderKind.PHYSICAL_LAYOUT : ProviderKind.DEVICE_TREE)) continue;
            for (DeviceTreeChild child : selectedChildren(view)) {
                FdtBlob blob = bindings.get(child);
                if (blob != null && !bindingMatches(child, blob))
                    return "request.invalid/device_tree.binding_selector_mismatch";
            }
        }
        return null;
    }

    private static boolean bindingMatches(DeviceTreeChild child, FdtBlob blob) {
        SourceKind kind = sourceKind(child.input());
        ResourceOrigin origin = blob.origin();
        if (origin.sourceKind() != kind) return false;
        if (child.input() instanceof KernelInput.RawFdt)
            return child.childIndex() != null && child.childIndex() == 0
                    && blob.childIndex().isPresent() && blob.childIndex().getAsInt() == 0
                    && blob.dtboEntry().isEmpty();
        if (child.input() instanceof KernelInput.VendorBoot)
            return child.childIndex() != null && blob.childIndex().isPresent()
                    && blob.childIndex().getAsInt() == child.childIndex() && blob.dtboEntry().isEmpty();
        if (child.input() instanceof KernelInput.Dtbo)
            return child.childIndex() != null && blob.childIndex().isPresent()
                    && blob.childIndex().getAsInt() == child.childIndex() && blob.dtboEntry().isPresent();
        if (child.input() instanceof KernelInput.ElfWithDeviceTrees)
            return child.usesElfSpan() && blob.childIndex().isEmpty() && blob.dtboEntry().isEmpty()
                    && PreparedResourcesAccess.fdtBlobRootOffset(blob) == child.elfOffset().toBits()
                    && blob.size() == child.elfTotalSize().toBits();
        return false;
    }

    private static List<FdtBlob> completePreparedFdtBlobs(AnalysisRequest planned,
            Map<DeviceTreeChild, FdtBlob> bindings) {
        ArrayList<FdtBlob> result = new ArrayList<>();
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null || !query.providers().allows(query instanceof FactQuery.PhysicalRegion
                    || query instanceof FactQuery.KernelPhysicalLoad || query instanceof FactQuery.KernelPhysicalOffset
                    ? ProviderKind.PHYSICAL_LAYOUT : ProviderKind.DEVICE_TREE)) continue;
            List<DeviceTreeChild> children = selectedChildren(view);
            if (children.stream().anyMatch(child -> !bindings.containsKey(child))) continue;
            for (DeviceTreeChild child : children) {
                FdtBlob blob = bindings.get(child);
                if (result.stream().noneMatch(item -> item == blob)) result.add(blob);
            }
        }
        return List.copyOf(result);
    }

    private static List<ObservationBatch> collectPreparedDeviceTree(AnalysisRequest planned,
            Map<DeviceTreeChild, FdtBlob> bindings,
            PreparedResourcesAccess.CallBorrow borrow, OperationCheckpoint checkpoint,
            IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions) {
        ArrayList<ObservationBatch> reports = new ArrayList<>();
        ArrayList<PreparedBaseGroup> bases = new ArrayList<>();
        ArrayList<PreparedOverlayGroup> overlays = new ArrayList<>();
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null || !query.providers().allows(query instanceof FactQuery.PhysicalRegion
                    || query instanceof FactQuery.KernelPhysicalLoad || query instanceof FactQuery.KernelPhysicalOffset
                    ? ProviderKind.PHYSICAL_LAYOUT : ProviderKind.DEVICE_TREE)) continue;
            List<DeviceTreeChild> children = selectedChildren(view);
            if (children.stream().anyMatch(child -> !bindings.containsKey(child))) continue;
            if (view instanceof DeviceTreeView.Base base) {
                PreparedBaseGroup group = bases.stream().filter(item -> item.view == base
                        && item.scope.equals(query.scope())).findFirst().orElse(null);
                if (group == null) { group = new PreparedBaseGroup(base, query.scope()); bases.add(group); }
                group.queries.add(query);
            } else {
                PreparedOverlayGroup group = overlays.stream().filter(item -> item.view == view
                        && item.scope.equals(query.scope())).findFirst().orElse(null);
                if (group == null) { group = new PreparedOverlayGroup((DeviceTreeView.Overlay) view, query.scope()); overlays.add(group); }
                group.queries.add(query);
            }
        }
        for (PreparedBaseGroup group : bases) {
            checkpoint.check();
            FdtBlob blob = bindings.get(group.child);
            FdtSpan span = preparedSpan(group.child, blob);
            FdtParser.Tree tree = null;
            String failure = null;
            SourceState state = SourceState.READY;
            boolean all = false;
            java.util.HashSet<kotlin.Pair<String, String>> properties = new java.util.HashSet<>();
            for (FactQuery<?> query : group.queries) {
                if (requiresAllDeviceTreeProperties(query)) all = true;
                else properties.addAll(selectedPropertiesFor(query));
            }
            try {
                tree = new FdtParser((BoundedReader) EngineBridge.preparedFdtReader(blob, borrow), checkpoint)
                        .parse(all ? null : properties);
            } catch (FdtParser.Malformed malformed) {
                failure = malformed.getMessage(); state = SourceState.SOURCE_CORRUPT;
            } catch (FdtParser.OutputCapacity capacity) {
                throw preparedResourceFailure(capacity.getReason());
            } catch (OptionalAccessDenied denied) {
                failure = "input.denied"; state = SourceState.DENIED;
            } catch (OptionalReadFailed readFailure) {
                failure = "input.read_failed"; state = SourceState.READ_FAILED;
            } catch (OperationStop stopped) {
                throw preparedCancelled(stopped);
            }
            ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader());
            ProviderAttempt attempt = new ProviderAttempt(ProviderKind.DEVICE_TREE,
                    failure == null ? ProviderTerminalState.COMPLETED : ProviderTerminalState.FAILED,
                    new StableCode(failure == null ? "none" : failure), producer, List.of());
            SourceAttempt source = preparedChildSource(group.scope, blob, state, failure, attempt);
            SourceAttempt root = blob.origin().sourceKind() == SourceKind.RAW_FDT
                    ? source : preparedRootSource(group.scope, blob, borrow, attempt);
            ViewProvenance.SingleSourcePath path = preparedSourcePath(root, source, blob, failure);
            List<SourceAttempt> sources = root == source ? List.of(source) : List.of(root, source);
            ArrayList<FactEntry<?>> entries = new ArrayList<>(planned.queries().size());
            for (FactQuery<?> query : planned.queries()) entries.add(group.queries.contains(query)
                    ? deviceTreeEntry(query, tree, failure, source, span, path) : unsupportedEntry(query));
            reports.add(new ObservationBatch(planned, producer, ProviderKind.DEVICE_TREE,
                    entries, List.of(attempt), sources));
        }
        for (PreparedOverlayGroup group : overlays) {
            checkpoint.check();
            ArrayList<PreparedOverlayChild> preparedMaterials = new ArrayList<>();
            for (DeviceTreeChild child : selectedChildren(group.view)) {
                FdtBlob blob = bindings.get(child);
                preparedMaterials.add(new PreparedOverlayChild(child, blob,
                        loadPreparedOverlayChild(child, blob, borrow, checkpoint)));
            }
            List<OverlayChildMaterial> materials = preparedMaterials.stream()
                    .map(PreparedOverlayChild::material).collect(Collectors.toList());
            PreparedOverlayChild failedMaterial = materials.stream()
                    .map(item -> preparedMaterials.stream().filter(prepared -> prepared.material == item)
                            .findFirst().orElseThrow()).filter(item -> item.material.failure() != null)
                    .findFirst().orElse(null);
            String failure = failedMaterial == null ? null : failedMaterial.material.failure();
            DeviceTreeChild failureChild = failedMaterial == null ? null : failedMaterial.material.child();
            boolean unsupported = false;
            OverlayComposer.Result composed = null;
            if (failure == null) try {
                OverlayComposer composer = new OverlayComposer(checkpoint);
                composed = composer.apply(composerInput(materials.get(0)), materials.subList(1, materials.size())
                        .stream().map(KernelAnalyzer::composerInput).collect(Collectors.toList()));
                compositions.put(group.view, composed);
            } catch (OverlayComposer.Failure invalid) {
                failure = invalid.getCode(); unsupported = invalid.getUnsupported();
                if (invalid.getChild() != null) failureChild = invalid.getChild();
            } catch (OperationStop stopped) {
                throw preparedCancelled(stopped);
            } catch (OutOfMemoryError allocation) {
                throw new AnalyzerOutcomeException(resourceFailure());
            }
            ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader());
            ProviderAttempt attempt = new ProviderAttempt(ProviderKind.DEVICE_TREE,
                    failure == null ? ProviderTerminalState.COMPLETED : ProviderTerminalState.FAILED,
                    new StableCode(failure == null ? "none" : failure), producer, List.of());
            IdentityHashMap<FdtBlob, SourceAttempt> roots = new IdentityHashMap<>();
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources = new IdentityHashMap<>();
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths = new IdentityHashMap<>();
            ArrayList<SourceAttempt> sources = new ArrayList<>();
            for (PreparedOverlayChild material : preparedMaterials) {
                FdtBlob priorOwnerBlob = roots.keySet().stream().filter(item -> borrow.sharesOwner(item, material.blob))
                        .findFirst().orElse(null);
                SourceAttempt root = priorOwnerBlob == null ? null : roots.get(priorOwnerBlob);
                if (root == null) {
                    root = preparedRootSource(group.scope, material.blob, borrow, attempt);
                    roots.put(material.blob, root);
                    sources.add(root);
                }
                SourceAttempt childSource = preparedChildSource(group.scope, material.blob,
                        material.material.state(), material.material.failure(), attempt);
                childSources.put(material.material.child(), childSource);
                childPaths.put(material.material.child(), preparedSourcePath(root, childSource,
                        material.blob, material.material.failure()));
                sources.add(childSource);
            }
            ArrayList<ViewProvenance.Contribution> contributions = new ArrayList<>(materials.size());
            for (int index = 0; index < materials.size(); index++) {
                OverlayChildMaterial material = materials.get(index);
                contributions.add(new ViewProvenance.Contribution(index == 0 ? ContributionRole.BASE
                        : ContributionRole.OVERLAY, childPaths.get(material.child())));
            }
            ViewTerminal terminal = failure == null ? ViewTerminal.completed()
                    : ViewTerminal.failed(new StableCode(failure));
            ViewProvenance.CompositeView provenance = new ViewProvenance.CompositeView(
                    new StableCode("device_tree.overlay.apply"), contributions, terminal);
            ArrayList<FactEntry<?>> entries = new ArrayList<>(planned.queries().size());
            for (FactQuery<?> query : planned.queries()) entries.add(group.queries.contains(query)
                    ? overlayFactEntry(query, composed, provenance, materials, childSources, childPaths,
                            failure, unsupported, failureChild)
                    : unsupportedEntry(query));
            reports.add(new ObservationBatch(planned, producer, ProviderKind.DEVICE_TREE,
                    entries, List.of(attempt), sources));
        }
        return reports;
    }

    private static List<ObservationBatch> collectPreparedPhysicalLayout(AnalysisRequest planned,
            List<ObservationBatch> reports, PreparedResourcesAccess.CallBorrow borrow,
            OperationCheckpoint checkpoint,
            IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions) {
        ArrayList<ObservationBatch> result = new ArrayList<>();
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(KernelAnalyzer.class.getClassLoader());
        for (FactQuery<?> query : planned.queries()) {
            if (!query.providers().allows(ProviderKind.PHYSICAL_LAYOUT)) continue;
            if (!(query instanceof FactQuery.PhysicalRegion || query instanceof FactQuery.KernelPhysicalLoad
                    || query instanceof FactQuery.KernelPhysicalOffset)) continue;
            DeviceTreeView view = query instanceof FactQuery.PhysicalRegion value ? value.view()
                    : query instanceof FactQuery.KernelPhysicalLoad value ? value.view()
                    : ((FactQuery.KernelPhysicalOffset) query).view();
            FactQuery.DeviceTreeProperty generated = FactQuery.deviceTreeProperty(view,
                    "/sw/uefi/uefiplat", "payload");
            FactQuery.DeviceTreeProperty propertyQuery = planned.queries().stream()
                    .filter(item -> item instanceof FactQuery.DeviceTreeProperty property && property.equals(generated))
                    .map(item -> (FactQuery.DeviceTreeProperty) item).findFirst().orElse(null);
            if (propertyQuery == null) continue;
            FactResult<?> propertyResult = null;
            for (ObservationBatch batch : reports) {
                if (batch.kind() != ProviderKind.DEVICE_TREE) continue;
                FactResult<?> candidate = batch.resultOrNull(propertyQuery);
                if (hasSelectedPropertyObservation(candidate, propertyQuery)) { propertyResult = candidate; break; }
            }
            if (propertyResult == null) continue;
            OverlayComposer.Result composition = propertyQuery.view() instanceof DeviceTreeView.Overlay overlay
                    ? compositions.get(overlay) : null;
            result.add(physicalLayoutEntry(query, propertyQuery, propertyResult, producer, checkpoint, composition));
        }
        return result;
    }

    private static FdtSpan preparedSpan(DeviceTreeChild child, FdtBlob blob) {
        long rootOffset = PreparedResourcesAccess.fdtBlobRootOffset(blob);
        int ordinal = child.childIndex() == null ? 0 : child.childIndex();
        return new FdtSpan(rootOffset, blob.size(), ordinal);
    }

    private static OverlayChildMaterial loadPreparedOverlayChild(DeviceTreeChild child, FdtBlob blob,
            PreparedResourcesAccess.CallBorrow borrow, OperationCheckpoint checkpoint) {
        FdtSpan span = preparedSpan(child, blob);
        FdtParser.Tree tree = null;
        String failure = null;
        SourceState state = SourceState.READY;
        try {
            checkpoint.check();
            tree = new FdtParser((BoundedReader) EngineBridge.preparedFdtReader(blob, borrow), checkpoint).parse(null);
        } catch (FdtParser.Malformed malformed) {
            failure = malformed.getMessage(); state = SourceState.SOURCE_CORRUPT;
        } catch (FdtParser.OutputCapacity capacity) {
            throw preparedResourceFailure(capacity.getReason());
        } catch (OptionalAccessDenied denied) {
            failure = "input.denied"; state = SourceState.DENIED;
        } catch (OptionalReadFailed readFailure) {
            failure = "input.read_failed"; state = SourceState.READ_FAILED;
        } catch (OperationStop stopped) {
            throw preparedCancelled(stopped);
        }
        return new OverlayChildMaterial(child, span, tree, null, failure, state);
    }

    private static SourceAttempt preparedRootSource(FactScope scope, FdtBlob blob,
            PreparedResourcesAccess.CallBorrow borrow, ProviderAttempt attempt) {
        ResourceOrigin origin = blob.origin();
        return new SourceAttempt(scope, origin.sourceKind(), origin.format(), SourceState.READY,
                new StableCode("resource.ready"), UInt64.fromBits(borrow.rootSourceSize(blob)), attempt);
    }

    private static SourceAttempt preparedChildSource(FactScope scope, FdtBlob blob,
            SourceState state, String failure,
            ProviderAttempt attempt) {
        DetectedFormat format = state == SourceState.READ_FAILED || state == SourceState.DENIED
                ? DetectedFormat.UNKNOWN : DetectedFormat.FDT;
        return new SourceAttempt(scope, SourceKind.RAW_FDT, format, state,
                new StableCode(failure == null ? "fdt.ready" : failure),
                UInt64.fromBits(blob.size()), attempt);
    }

    private static ViewProvenance.SingleSourcePath preparedSourcePath(SourceAttempt root,
            SourceAttempt source, FdtBlob blob, String failure) {
        ArrayList<ViewProvenance.Conversion> conversions = new ArrayList<>();
        ResourceOrigin origin = blob.origin();
        if (!origin.steps().isEmpty()) {
            ArtifactConversionStep step = origin.steps().get(origin.steps().size() - 1);
            CoordinateMapping mapping = origin.mappings().isEmpty() ? null
                    : origin.mappings().get(origin.mappings().size() - 1);
            if (step.operation() == ArtifactConversionOperation.DTBO_ENTRY_SLICE) {
                long declaredSize = blob.dtboEntry().orElseThrow().declaredSize();
                mapping = new CoordinateMapping.Exact(step.inputOffset(), UInt64.fromBits(0),
                        UInt64.fromBits(blob.size()));
                conversions.add(new ViewProvenance.Conversion(step.operation(), step.inputOffset(),
                        UInt64.fromBits(declaredSize), DetectedFormat.FDT, UInt64.fromBits(blob.size()), mapping));
            } else {
                if (mapping == null) mapping = new CoordinateMapping.ContainerRangeOnly(
                        step.inputOffset(), step.inputLength());
                conversions.add(new ViewProvenance.Conversion(step.operation(), step.inputOffset(),
                        step.inputLength(), step.outputFormat(), UInt64.fromBits(blob.size()), mapping));
            }
        }
        ViewTerminal terminal = failure == null ? ViewTerminal.completed()
                : ViewTerminal.failed(new StableCode(failure));
        return new ViewProvenance.SingleSourcePath(root, source, conversions, terminal);
    }

    private static AnalyzerOutcomeException preparedResourceFailure(String reason) {
        return new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                new ExtractionFailure(new StableCode("resource.failed"), new StableCode(reason))));
    }

    private static AnalyzerOutcomeException preparedCancelled(OperationStop stopped) {
        return new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(stopped.getReason()));
    }

    private static final class PreparedBaseGroup {
        final DeviceTreeView.Base view;
        final DeviceTreeChild child;
        final FactScope scope;
        final ArrayList<FactQuery<?>> queries = new ArrayList<>();
        PreparedBaseGroup(DeviceTreeView.Base view, FactScope scope) {
            this.view = view; this.child = view.baseChild(); this.scope = scope;
        }
    }

    private static final class PreparedOverlayGroup {
        final DeviceTreeView.Overlay view;
        final FactScope scope;
        final ArrayList<FactQuery<?>> queries = new ArrayList<>();
        PreparedOverlayGroup(DeviceTreeView.Overlay view, FactScope scope) { this.view = view; this.scope = scope; }
    }

    private record PreparedOverlayChild(DeviceTreeChild child, FdtBlob blob, OverlayChildMaterial material) {}

    /** Projects view-bound firmware layout facts from the already completed F1 property observation. */

    private static boolean hasSelectedPropertyObservation(FactResult<?> result,
            FactQuery.DeviceTreeProperty query) {
        if (result == null) return false;
        DeviceTreeView view = query.view();
        for (FactAttempt attempt : result.attempts()) {
            if (!(attempt instanceof FactAttempt.FromSource from) || !from.query().equals(query)
                    || from.source().providerAttempt().kind() != ProviderKind.DEVICE_TREE
                    || from.viewProvenance().isEmpty()) continue;
            ViewProvenance provenance = from.viewProvenance().get();
            if (view instanceof DeviceTreeView.Base && provenance instanceof ViewProvenance.SingleSourcePath path
                    && path.source() == from.source()) return true;
            if (view instanceof DeviceTreeView.Overlay overlay && provenance instanceof ViewProvenance.CompositeView composite
                    && composite.contributions().size() == overlay.overlays().size() + 1
                    && composite.contributions().get(0).role() == ContributionRole.BASE
                    && composite.contributions().stream().skip(1)
                            .allMatch(item -> item.role() == ContributionRole.OVERLAY)
                    && composite.contributions().stream().anyMatch(item -> item.source().orElse(null) == from.source()))
                return true;
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ObservationBatch physicalLayoutEntry(FactQuery<?> query,
            FactQuery.DeviceTreeProperty propertyQuery, FactResult<?> propertyResult,
            ExtractorBuildIdentity producer, OperationCheckpoint checkpoint,
            OverlayComposer.Result overlayComposition) {
        boolean overlay = propertyQuery.view() instanceof DeviceTreeView.Overlay;
        FactAttempt.FromSource parentAttempt = propertyResult.attempts().stream()
                .filter(FactAttempt.FromSource.class::isInstance).map(FactAttempt.FromSource.class::cast)
                .findFirst().orElse(null);
        ViewProvenance parentPath = parentAttempt == null ? null
                : parentAttempt.viewProvenance().orElse(null);
        SourceAttempt selectedSource = parentAttempt == null ? null : parentAttempt.source();
        if (propertyResult.state() == FactState.VALUE && !propertyResult.candidates().isEmpty()
                && !propertyResult.candidates().get(0).evidence().isEmpty())
            selectedSource = propertyResult.candidates().get(0).evidence().get(0).source();
        SourceAttempt parentSource = parentPath instanceof ViewProvenance.SingleSourcePath single
                ? single.source() : selectedSource;
        ProviderTerminalState providerState = ProviderTerminalState.COMPLETED;
        String providerReason = "none";
        ViewTerminal selectedViewTerminal = parentPath == null ? null : parentPath.terminal();
        if (selectedViewTerminal instanceof ViewTerminal.Failed failedView) {
            providerState = ProviderTerminalState.FAILED;
            providerReason = failedView.reason().value();
        } else if (parentAttempt != null && parentAttempt.state() == FactAttempt.State.FAILED) {
            providerState = ProviderTerminalState.FAILED;
            providerReason = parentAttempt.reason().value();
        } else if (parentAttempt != null && parentAttempt.state() == FactAttempt.State.UNAVAILABLE) {
            // ProviderTerminalState has no UNSUPPORTED value. Keep the selected view's
            // unavailable terminal; a sibling's batch-wide failure is not this view's cause.
            providerState = ProviderTerminalState.NOT_APPLICABLE;
            providerReason = parentAttempt.reason().value();
        } else if ((propertyResult.state() == FactState.FAILED || propertyResult.state() == FactState.INVALID
                || propertyResult.state() == FactState.UNSUPPORTED)
                && parentAttempt == null) {
            providerState = propertyResult.state() == FactState.UNSUPPORTED
                    ? ProviderTerminalState.NOT_APPLICABLE : ProviderTerminalState.FAILED;
            providerReason = propertyResult.state() == FactState.UNSUPPORTED
                    ? "device_tree.property.unsupported" : "device_tree.property.failed";
        }
        OverlayComposer.PropertyOrigin overlayOrigin = overlayComposition == null ? null
                : overlayComposition.getOrigins().get(new OverlayComposer.PropertyKey(
                        "/sw/uefi/uefiplat", "payload"));
        boolean transformedProperty = overlay && propertyResult.state() == FactState.VALUE
                && query instanceof FactQuery.PhysicalRegion
                && (overlayOrigin == null || !overlayOrigin.getExactSourceBytes());
        List<io.github.nickji2019.kernelsymbolextractor.internal.physical.MemoryMapParser.Entry> parsedRows = null;
        String parseFailure = null;
        if (!transformedProperty && propertyResult.state() == FactState.VALUE
                && query instanceof FactQuery.PhysicalRegion) {
            FactValue.DeviceTreePropertyValue property = (FactValue.DeviceTreePropertyValue)
                    propertyResult.candidates().get(0).value();
            try {
                parsedRows = new io.github.nickji2019.kernelsymbolextractor.internal.physical.MemoryMapParser(checkpoint)
                        .parse(property.bytes(), ((FactQuery.PhysicalRegion) query).label());
            } catch (io.github.nickji2019.kernelsymbolextractor.internal.physical.MemoryMapParser.Invalid invalid) {
                parseFailure = invalid.getMessage();
                providerState = ProviderTerminalState.FAILED;
                providerReason = parseFailure;
            } catch (io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop stopped) {
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(stopped.getReason()));
            }
        }
        ProviderAttempt provider = new ProviderAttempt(ProviderKind.PHYSICAL_LAYOUT, providerState,
                new StableCode(providerReason), producer, List.of());
        ArrayList<SourceAttempt> sources = new ArrayList<>();
        ViewProvenance path = null;
        SourceAttempt source = null;
        if (parentPath != null) {
            path = copyPhysicalProvenance(parentPath, provider, sources, new IdentityHashMap<>());
            source = findCopiedSource(parentPath, path, selectedSource);
        } else if (parentSource != null) {
            source = copyPhysicalSource(parentSource, provider);
            sources.add(source);
            path = new ViewProvenance.SingleSourcePath(source, source, List.of(),
                    parentSource.state() == SourceState.READY ? ViewTerminal.completed()
                            : ViewTerminal.failed(parentSource.reason()));
        }

        FactEntry<?> entry;
        if (transformedProperty) {
            entry = physicalTerminal(query, propertyQuery, propertyResult, provider, source, path,
                    FactState.UNSUPPORTED, "physical_layout.transformed_property_no_exact_line", false);
        } else if (parseFailure != null) {
            entry = physicalTerminal(query, propertyQuery, propertyResult, provider, source, path,
                    FactState.INVALID, parseFailure, false);
        } else if (propertyResult.state() == FactState.FAILED || propertyResult.state() == FactState.INVALID
                || propertyResult.state() == FactState.UNSUPPORTED) {
            FactState state = propertyResult.state() == FactState.INVALID ? FactState.FAILED : propertyResult.state();
            String reason = parentAttempt == null ? "device_tree.property.failed" : parentAttempt.reason().value();
            entry = physicalTerminal(query, propertyQuery, propertyResult, provider, source, path,
                    state, reason, false);
        } else if (!(query instanceof FactQuery.PhysicalRegion)) {
            entry = physicalTerminal(query, propertyQuery, propertyResult, provider, source, path,
                    FactState.NO_CANDIDATE, "physical_layout.value_not_observed", true);
        } else if (propertyResult.state() == FactState.NO_CANDIDATE) {
            entry = physicalTerminal(query, propertyQuery, propertyResult, provider, source, path,
                    FactState.NO_CANDIDATE, "device_tree.property.absent", true);
        } else {
            FactQuery.PhysicalRegion region = (FactQuery.PhysicalRegion) query;
            EvidenceLocation.ViewAndLeaf propertyLocation = (EvidenceLocation.ViewAndLeaf)
                    propertyResult.candidates().get(0).evidence().get(0).location();
            try {
                ArrayList<ValueCandidate<?>> candidates = new ArrayList<>();
                LinkedHashMap<PhysicalRegionKey, ArrayList<CandidateEvidence>> grouped = new LinkedHashMap<>();
                EvidenceLocation.ArtifactByteRange viewProperty = (EvidenceLocation.ArtifactByteRange)
                        propertyLocation.viewLocation();
                EvidenceLocation.ArtifactByteRange leafProperty = (EvidenceLocation.ArtifactByteRange)
                        propertyLocation.leafLocation();
                for (var row : parsedRows) {
                    long base;
                    long leaf;
                    try {
                        base = Math.addExact(viewProperty.offset().toBits(), row.getLineStart());
                        leaf = Math.addExact(leafProperty.offset().toBits(), row.getLineStart());
                    } catch (ArithmeticException overflow) {
                        throw new IllegalStateException("physical_layout.location_overflow", overflow);
                    }
                    EvidenceLocation location = new EvidenceLocation.ViewAndLeaf(
                            new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(base), UInt64.fromBits(row.getLineLength())),
                            new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(leaf), UInt64.fromBits(row.getLineLength())),
                            path, source);
                    EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, query);
                    CandidateEvidence evidence = new CandidateEvidence(query.factKind(), method, source,
                            location, List.of());
                    PhysicalRegionKey key = new PhysicalRegionKey(row.getBase(), row.getSize(), row.getLabel());
                    grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(evidence);
                }
                for (Map.Entry<PhysicalRegionKey, ArrayList<CandidateEvidence>> group : grouped.entrySet()) {
                    PhysicalRegionKey key = group.getKey();
                    FactValue.PhysicalRegionValue value = new FactValue.PhysicalRegionValue(key.label(),
                            new PhysicalRange(UInt64.fromBits(key.base()), UInt64.fromBits(key.size())));
                    candidates.add(new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE, true,
                            group.getValue()));
                }
                SupportingFact<FactValue.DeviceTreePropertyValue> support = new SupportingFact<>(propertyQuery,
                        (FactResult<FactValue.DeviceTreePropertyValue>) propertyResult);
                FactState state = candidates.size() > 1 ? FactState.CONFLICT
                        : candidates.isEmpty() ? FactState.NO_CANDIDATE : FactState.VALUE;
                FactAttempt attempt = new FactAttempt.FromSource(query, source,
                        candidates.isEmpty() ? FactAttempt.State.MISS : FactAttempt.State.CANDIDATE,
                        new StableCode(candidates.isEmpty() ? "physical_layout.region.absent" : "none"),
                        java.util.Optional.of(path));
                entry = new FactEntry(query, new FactResult(state, true, candidates, List.of(attempt),
                        List.of(), List.of(support)));
            } catch (io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop stopped) {
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(stopped.getReason()));
            }
        }
        return new ObservationBatch(new AnalysisRequest(List.of(query)), producer, ProviderKind.PHYSICAL_LAYOUT,
                List.of(entry), List.of(provider), sources);
    }

    private record PhysicalRegionKey(long base, long size, String label) {}

    @SuppressWarnings({"unchecked", "rawtypes"})

    private record OverlayChildMaterial(DeviceTreeChild child, FdtSpan span, FdtParser.Tree tree,
            String rootFailure, String failure, SourceState state) {}

    private static OverlayComposer.Input composerInput(OverlayChildMaterial material) {
        return new OverlayComposer.Input(material.child(), material.span(), material.tree());
    }

    private static FactEntry<?> overlayFactEntry(FactQuery<?> query, OverlayComposer.Result composed,
            ViewProvenance.CompositeView provenance, List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths,
            String failure, boolean unsupported,
            DeviceTreeChild failureChild) {
        if (failure != null) {
            SourceAttempt source = childSources.get(failureChild == null ? materials.get(0).child() : failureChild);
            StableCode reason = new StableCode(failure);
            return entry(query, new FactResult<>(unsupported ? FactState.UNSUPPORTED : FactState.FAILED,
                    false, List.of(), List.of(new FactAttempt.FromSource(query, source,
                            unsupported ? FactAttempt.State.UNAVAILABLE : FactAttempt.State.FAILED,
                            reason, java.util.Optional.of(provenance))), List.of()));
        }
        if (query instanceof FactQuery.DeviceTreeNode node) {
            FdtParser.Node found = composed.getTree().getNodes().stream()
                    .filter(item -> item.getPath().equals(node.path())).findFirst().orElse(null);
            if (found == null) return overlayMiss(node, materials, childSources, provenance, "fdt.node.absent");
            OverlayComposer.NodeOrigin origin = composed.getNodeOrigins().get(node.path());
            SourceAttempt source = origin == null ? childSources.get(materials.get(0).child())
                    : childSources.get(origin.getChild());
            EvidenceLocation leaf = origin == null ? new EvidenceLocation.Derived("device_tree.overlay.node")
                    : new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getRootOffset()), UInt64.fromBits(4));
            EvidenceLocation location = new EvidenceLocation.ViewAndLeaf(
                    origin == null ? new EvidenceLocation.Derived("device_tree.overlay.node")
                            : new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getViewOffset()), UInt64.fromBits(4)),
                    leaf, provenance, source);
            List<SupportObservation> supports = overlayControlSupports(query.scope(),
                    origin == null ? List.of() : origin.getControls(), childSources, childPaths);
            return overlayCandidate(node, new FactValue.DeviceTreeNodeValue(node.path()), source,
                    location, provenance, "device_tree.overlay.node", supports);
        }
        if (query instanceof FactQuery.DeviceTreeMemory || query instanceof FactQuery.DeviceTreeReservedMemory)
            return overlayStructuredMemoryEntry(query, composed, provenance, materials, childSources, childPaths);
        String path = query instanceof FactQuery.DeviceTreeProperty property ? property.path()
                : ((FactQuery.DeviceTreeCompatible) query).path();
        String name = query instanceof FactQuery.DeviceTreeProperty property ? property.propertyName() : "compatible";
        FdtParser.Property property = composed.getTree().getProperties().stream()
                .filter(item -> item.getPath().equals(path) && item.getName().equals(name)).findFirst().orElse(null);
        if (property == null) return overlayMiss(query, materials, childSources, provenance, "fdt.property.absent");
        OverlayComposer.PropertyOrigin origin = composed.getOrigins().get(new OverlayComposer.PropertyKey(path, name));
        SourceAttempt source = childSources.get(origin.getChild());
        EvidenceLocation location = new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getViewOffset()),
                        UInt64.fromBits(origin.getLength())),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getRootOffset()),
                        UInt64.fromBits(origin.getLength())), provenance, source);
        String recipe = "device_tree.overlay." + origin.getRecipe().name().toLowerCase(java.util.Locale.ROOT);
        List<SupportObservation> supports = overlayControlSupports(query.scope(), origin.getControls(),
                childSources, childPaths);
        if (query instanceof FactQuery.DeviceTreeProperty exact)
            return overlayCandidate(exact, new FactValue.DeviceTreePropertyValue(path, name, property.getBytes()),
                    source, location, provenance, recipe, supports);
        FactQuery.DeviceTreeCompatible compatible = (FactQuery.DeviceTreeCompatible) query;
        try {
            return overlayCandidate(compatible, new FactValue.DeviceTreeCompatibleValue(path,
                    FdtValues.INSTANCE.compatible(property.getBytes())), source, location, provenance, recipe, supports);
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(compatible, new FactResult<>(FactState.INVALID, false, List.of(),
                    List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.FAILED, reason,
                            java.util.Optional.of(provenance))), List.of(reason)));
        }
    }

    private static FactEntry<?> overlayMiss(FactQuery<?> query, List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> sources, ViewProvenance.CompositeView provenance, String reason) {
        SourceAttempt source = sources.get(materials.get(0).child());
        return entry(query, new FactResult<>(FactState.NO_CANDIDATE, true, List.of(),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.MISS,
                        new StableCode(reason), java.util.Optional.of(provenance))), List.of()));
    }

    private static List<SupportObservation> overlayControlSupports(FactScope scope,
            List<OverlayComposer.ControlOrigin> controls,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> sources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> paths) {
        ArrayList<SupportObservation> result = new ArrayList<>(controls.size());
        for (OverlayComposer.ControlOrigin control : controls) {
            FactQuery.DeviceTreeProperty supportQuery = new FactQuery.DeviceTreeProperty(scope,
                    DeviceTreeView.base(control.getChild()), control.getPath(), control.getName());
            SourceAttempt source = sources.get(control.getChild());
            EvidenceLocation location = new EvidenceLocation.ViewAndLeaf(
                    new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(control.getViewOffset()),
                            UInt64.fromBits(control.getLength())),
                    new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(control.getRootOffset()),
                            UInt64.fromBits(control.getLength())), paths.get(control.getChild()), source);
            EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, supportQuery);
            result.add(new SupportObservation(supportQuery,
                    new FactValue.DeviceTreePropertyValue(control.getPath(), control.getName(), control.getBytes()),
                    method, location, source, List.of()));
        }
        return List.copyOf(result);
    }

    private static <T extends FactValue> FactEntry<T> overlayCandidate(FactQuery<T> query, T value,
            SourceAttempt source, EvidenceLocation location, ViewProvenance.CompositeView provenance,
            String recipe, List<SupportObservation> supports) {
        EvidenceMethod method = new EvidenceMethod(ProviderKind.DEVICE_TREE, EvidenceFamily.IMAGE_METADATA,
                new StableCode(recipe), java.util.Set.of(query.factKind()));
        CandidateEvidence evidence = new CandidateEvidence(query.factKind(), method, source, location, supports);
        ValueCandidate<T> candidate = new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE, true,
                List.of(evidence));
        return new FactEntry<>(query, new FactResult<>(FactState.VALUE, true, List.of(candidate),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.CANDIDATE,
                        new StableCode("none"), java.util.Optional.of(provenance))), List.of()));
    }

    private static List<DeviceTreeChild> selectedChildren(DeviceTreeView view) {
        if (view instanceof DeviceTreeView.Base) return List.of(view.baseChild());
        DeviceTreeView.Overlay overlay = (DeviceTreeView.Overlay) view;
        ArrayList<DeviceTreeChild> selected = new ArrayList<>(overlay.overlays().size() + 1);
        selected.add(overlay.baseChild());
        selected.addAll(overlay.overlays());
        return selected;
    }

    private static DeviceTreeView deviceTreeView(FactQuery<?> query) {
        if (query instanceof FactQuery.DeviceTreeNode node) return node.view();
        if (query instanceof FactQuery.DeviceTreeProperty property) return property.view();
        if (query instanceof FactQuery.DeviceTreeCompatible compatible) return compatible.view();
        if (query instanceof FactQuery.DeviceTreeMemory memory) return memory.view();
        if (query instanceof FactQuery.DeviceTreeReservedMemory reserved) return reserved.view();
        throw new IllegalArgumentException("not a device-tree query");
    }

    private static FactEntry<?> overlayStructuredMemoryEntry(FactQuery<?> query, OverlayComposer.Result composed,
            ViewProvenance.CompositeView provenance, List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths) {
        FdtParser.Tree tree = composed.getTree();
        SourceAttempt source = childSources.get(materials.get(0).child());
        boolean reserved = query instanceof FactQuery.DeviceTreeReservedMemory;
        try {
            List<FdtValues.MemoryNode> nodes = reserved ? FdtValues.INSTANCE.reservedMemoryNodes(tree)
                    : FdtValues.INSTANCE.memoryNodes(tree);
            if (nodes.isEmpty()) return overlayMiss(query, materials, childSources, provenance,
                    reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent");
            ArrayList<FactValue.DeviceTreeRange> ranges = new ArrayList<>();
            for (FdtValues.MemoryNode node : nodes) for (FdtValues.Range range : node.getRanges())
                ranges.add(new FactValue.DeviceTreeRange(node.getPath(), UInt64.fromBits(range.getBase()),
                        UInt64.fromBits(range.getSize())));
            FactValue value = reserved ? new FactValue.DeviceTreeReservedMemoryValue(ranges)
                    : new FactValue.DeviceTreeMemoryValue(ranges);
            java.util.LinkedHashSet<OverlayComposer.PropertyKey> used = new java.util.LinkedHashSet<>();
            for (FdtValues.MemoryNode node : nodes) {
                used.add(new OverlayComposer.PropertyKey(node.getPath(), "reg"));
                if (!reserved) used.add(new OverlayComposer.PropertyKey(node.getPath(), "device_type"));
                int slash = node.getPath().lastIndexOf('/');
                String parent = slash <= 0 ? "/" : node.getPath().substring(0, slash);
                used.add(new OverlayComposer.PropertyKey(parent, "#address-cells"));
                used.add(new OverlayComposer.PropertyKey(parent, "#size-cells"));
            }
            ArrayList<CandidateEvidence> evidence = new ArrayList<>();
            for (OverlayComposer.PropertyKey key : used) {
                OverlayComposer.PropertyOrigin origin = composed.getOrigins().get(key);
                if (origin == null) continue;
                SourceAttempt leafSource = childSources.get(origin.getChild());
                EvidenceLocation location = new EvidenceLocation.ViewAndLeaf(
                        new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getViewOffset()),
                                UInt64.fromBits(origin.getLength())),
                        new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(origin.getRootOffset()),
                                UInt64.fromBits(origin.getLength())), provenance, leafSource);
                evidence.add(new CandidateEvidence(query.factKind(),
                        new EvidenceMethod(ProviderKind.DEVICE_TREE, EvidenceFamily.IMAGE_METADATA,
                                new StableCode("device_tree.overlay." + origin.getRecipe().name()
                                        .toLowerCase(java.util.Locale.ROOT)), java.util.Set.of(query.factKind())),
                        leafSource, location, overlayControlSupports(query.scope(), origin.getControls(),
                                childSources, childPaths)));
            }
            if (evidence.isEmpty()) return overlayMiss(query, materials, childSources, provenance,
                    reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent");
            return typedCompositeCandidateEntry(castQuery(query), query.valueClass().cast(value),
                    evidence, source, provenance);
        } catch (FdtValues.Unrepresentable unsupported) {
            StableCode reason = new StableCode(unsupported.getReason());
            return entry(query, new FactResult<>(FactState.UNSUPPORTED, false, List.of(),
                    List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.UNAVAILABLE,
                            reason, java.util.Optional.of(provenance))), List.of()));
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(query, new FactResult<>(FactState.INVALID, false, List.of(),
                    List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.FAILED,
                            reason, java.util.Optional.of(provenance))), List.of(reason)));
        }
    }

    private static <T extends FactValue> FactEntry<T> typedCompositeCandidateEntry(FactQuery<T> query, T value,
            List<CandidateEvidence> evidence, SourceAttempt source, ViewProvenance.CompositeView provenance) {
        ValueCandidate<T> candidate = new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE,
                true, evidence);
        return new FactEntry<>(query, new FactResult<>(FactState.VALUE, true, List.of(candidate),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.CANDIDATE,
                        new StableCode("none"), java.util.Optional.of(provenance))), List.of()));
    }

    private static DeviceTreeView deviceTreeViewOrNull(FactQuery<?> query) {
        return isDeviceTreeQuery(query) ? deviceTreeView(query) : null;
    }

    private static boolean isDeviceTreeQuery(FactQuery<?> query) {
        return query instanceof FactQuery.DeviceTreeNode || query instanceof FactQuery.DeviceTreeProperty
                || query instanceof FactQuery.DeviceTreeCompatible || query instanceof FactQuery.DeviceTreeMemory
                || query instanceof FactQuery.DeviceTreeReservedMemory;
    }

    private static boolean requiresAllDeviceTreeProperties(FactQuery<?> query) {
        return query instanceof FactQuery.DeviceTreeMemory || query instanceof FactQuery.DeviceTreeReservedMemory;
    }

    private static java.util.Set<kotlin.Pair<String, String>> selectedPropertiesFor(FactQuery<?> query) {
        if (query instanceof FactQuery.DeviceTreeProperty property)
            return java.util.Set.of(new kotlin.Pair<>(property.path(), property.propertyName()));
        if (query instanceof FactQuery.DeviceTreeCompatible compatible)
            return java.util.Set.of(new kotlin.Pair<>(compatible.path(), "compatible"));
        return java.util.Set.of();
    }

    private static EvidenceLocation leafLocation(FdtSpan span, long viewOffset, int length,
            ViewProvenance.SingleSourcePath path, SourceAttempt source) {
        if (span == null) throw new IllegalArgumentException("missing span for candidate evidence");
        long rootOffset = Math.addExact(span.getOffset(), viewOffset);
        return new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(viewOffset), UInt64.fromBits(length)),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(rootOffset), UInt64.fromBits(length)),
                path, source);
    }

    private static <T extends FactValue> FactEntry<T> unsupportedEntry(FactQuery<T> query) {
        return new FactEntry<>(query, new FactResult<>(FactState.UNSUPPORTED, false,
                List.of(), List.of(), List.of()));
    }

    private static FactEntry<?> structuredMemoryEntry(FactQuery<?> query, FdtParser.Tree tree,
            SourceAttempt source, FdtSpan span, ViewProvenance.SingleSourcePath provenance,
            boolean reserved) {
        try {
            List<FdtValues.MemoryNode> nodes = reserved ? FdtValues.INSTANCE.reservedMemoryNodes(tree)
                    : FdtValues.INSTANCE.memoryNodes(tree);
            if (nodes.isEmpty()) return miss(castQuery(query), source,
                    reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent", provenance);
            ArrayList<FactValue.DeviceTreeRange> ranges = new ArrayList<>();
            ArrayList<CandidateEvidence> evidence = new ArrayList<>();
            java.util.LinkedHashSet<kotlin.Pair<String, String>> used = new java.util.LinkedHashSet<>();
            for (FdtValues.MemoryNode node : nodes) {
                used.add(new kotlin.Pair<>(node.getPath(), "reg"));
                if (!reserved) used.add(new kotlin.Pair<>(node.getPath(), "device_type"));
                int slash = node.getPath().lastIndexOf('/');
                String parent = slash <= 0 ? "/" : node.getPath().substring(0, slash);
                for (String cellName : List.of("#address-cells", "#size-cells"))
                    used.add(new kotlin.Pair<>(parent, cellName));
                for (FdtValues.Range range : node.getRanges()) ranges.add(
                        new FactValue.DeviceTreeRange(node.getPath(), UInt64.fromBits(range.getBase()),
                                UInt64.fromBits(range.getSize())));
            }
            for (FdtParser.Property property : tree.getProperties()) {
                if (!used.contains(new kotlin.Pair<>(property.getPath(), property.getName()))) continue;
                EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, query);
                evidence.add(new CandidateEvidence(query.factKind(), method, source,
                        leafLocation(span, property.getOffset(), property.getBytes().length, provenance, source),
                        List.of()));
            }
            if (evidence.isEmpty()) return miss(castQuery(query), source,
                    reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent", provenance);
            FactValue value = reserved ? new FactValue.DeviceTreeReservedMemoryValue(ranges)
                    : new FactValue.DeviceTreeMemoryValue(ranges);
            return typedCandidateEntry(castQuery(query), query.valueClass().cast(value), evidence, source, provenance);
        } catch (FdtValues.Unrepresentable unsupported) {
            StableCode reason = new StableCode(unsupported.getReason());
            return entry(query, new FactResult<>(FactState.UNSUPPORTED, false, List.of(),
                    List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.UNAVAILABLE,
                            reason, java.util.Optional.of(provenance))), List.of()));
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(query, new FactResult<>(FactState.INVALID, false, List.of(),
                    List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.FAILED,
                            reason, java.util.Optional.of(provenance))), List.of(reason)));
        }
    }

    private static <T extends FactValue> FactEntry<T> typedCandidateEntry(FactQuery<T> query, T value,
            List<CandidateEvidence> evidence, SourceAttempt source, ViewProvenance.SingleSourcePath provenance) {
        ValueCandidate<T> candidate = new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE,
                true, evidence);
        return new FactEntry<>(query, new FactResult<>(FactState.VALUE, true, List.of(candidate),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.CANDIDATE,
                        new StableCode("none"), java.util.Optional.of(provenance))), List.of()));
    }

    private static FactEntry<?> deviceTreeEntry(FactQuery<?> query,
            FdtParser.Tree tree, String parseFailure, SourceAttempt source, FdtSpan span,
            ViewProvenance.SingleSourcePath provenance) {
        if (parseFailure != null) return failedEntry(query, source, parseFailure, provenance);
        if (query instanceof FactQuery.DeviceTreeNode node) {
            FdtParser.Node found = tree.getNodes().stream().filter(item -> item.getPath().equals(node.path()))
                    .findFirst().orElse(null);
            if (found == null) return miss(node, source, "fdt.node.absent", provenance);
            return candidate(node, new FactValue.DeviceTreeNodeValue(node.path()), source,
                    leafLocation(span, found.getOffset(), 4, provenance, source), provenance);
        }
        if (query instanceof FactQuery.DeviceTreeMemory memory)
            return structuredMemoryEntry(memory, tree, source, span, provenance, false);
        if (query instanceof FactQuery.DeviceTreeReservedMemory reserved)
            return structuredMemoryEntry(reserved, tree, source, span, provenance, true);
        FdtParser.Property property;
        String path;
        if (query instanceof FactQuery.DeviceTreeProperty exact) {
            path = exact.path();
            property = tree.getProperties().stream().filter(item -> item.getPath().equals(path)
                    && item.getName().equals(exact.propertyName())).findFirst().orElse(null);
            if (property == null) return miss(exact, source, "fdt.property.absent", provenance);
            return candidate(exact, new FactValue.DeviceTreePropertyValue(path,
                    property.getName(), property.getBytes()), source,
                    leafLocation(span, property.getOffset(), property.getBytes().length, provenance, source), provenance);
        }
        if (query instanceof FactQuery.DeviceTreeCompatible compatible) {
            path = compatible.path();
            property = tree.getProperties().stream().filter(item -> item.getPath().equals(path)
                    && item.getName().equals("compatible")).findFirst().orElse(null);
            if (property == null) return miss(compatible, source, "fdt.compatible.absent", provenance);
            try {
                return candidate(compatible, new FactValue.DeviceTreeCompatibleValue(path,
                        FdtValues.INSTANCE.compatible(property.getBytes())), source,
                        leafLocation(span, property.getOffset(), property.getBytes().length, provenance, source), provenance);
            } catch (FdtParser.Malformed malformed) {
                StableCode reason = new StableCode(malformed.getMessage());
                return new FactEntry<>(compatible, new FactResult<>(FactState.INVALID, false, List.of(),
                        List.of(new FactAttempt.FromSource(query, source,
                                FactAttempt.State.FAILED, reason, java.util.Optional.of(provenance))), List.of(reason)));
            }
        }
        throw new IllegalArgumentException("unsupported raw FDT query");
    }

    private static <T extends FactValue> FactEntry<T> failedEntry(FactQuery<T> query,
            SourceAttempt source, String reason, ViewProvenance.SingleSourcePath path) {
        StableCode failure = new StableCode(reason);
        return new FactEntry<>(query, new FactResult<>(FactState.FAILED, false, List.of(),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.FAILED, failure,
                        java.util.Optional.of(path))), List.of()));
    }

    private static <T extends FactValue> FactEntry<T> miss(FactQuery<T> query,
            SourceAttempt source, String reason, ViewProvenance.SingleSourcePath path) {
        return new FactEntry<>(query, new FactResult<>(FactState.NO_CANDIDATE, true, List.of(),
                List.of(new FactAttempt.FromSource(query, source, FactAttempt.State.MISS,
                        new StableCode(reason), java.util.Optional.of(path))), List.of()));
    }

    private static <T extends FactValue> FactEntry<T> candidate(FactQuery<T> query, T value,
            SourceAttempt source, EvidenceLocation location, ViewProvenance.SingleSourcePath path) {
        EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, query);
        CandidateEvidence evidence = new CandidateEvidence(query.factKind(), method, source,
                location, List.of());
        ValueCandidate<T> candidate = new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE,
                true, List.of(evidence));
        return new FactEntry<>(query, new FactResult<>(FactState.VALUE, true,
                List.of(candidate), List.of(new FactAttempt.FromSource(query, source,
                        FactAttempt.State.CANDIDATE, new StableCode("none"), java.util.Optional.of(path))), List.of()));
    }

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
    private static final class AnalyzerOutcomeException extends RuntimeException {
        final ExtractionOutcome<?> outcome;
        AnalyzerOutcomeException(ExtractionOutcome<?> outcome) { this.outcome = outcome; }
    }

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

    private ExtractionOutcome<CombinedFactReport> analyzeInternal(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        if (request == null || calls == null) return rejected("request.invalid");
        List<ProviderCall<?>> owned;
        try { owned = List.copyOf(calls); }
        catch (RuntimeException invalid) { return rejected("request.invalid"); }
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        if (owned.isEmpty()) return complete(request, List.of());

        ArrayList<AttemptResult> gathered = new ArrayList<>();
        for (int index = 0; index < owned.size(); index++) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            ProviderCall<?> call = owned.get(index);
            List<FactQuery<?>> supported = request.queries().stream().filter(query -> query.providers().allows(call.kind()) && call.supports(query))
                    .collect(Collectors.toList());
            if (supported.isEmpty()) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.NOT_APPLICABLE,
                        new StableCode("analysis.no_matching_query"), null,
                        call.provider(), call.input()));
                continue;
            }
            AnalysisRequest providerRequest;
            try { providerRequest = new AnalysisRequest(supported); }
            catch (RuntimeException invalid) { return rejected("request.invalid"); }
            ExtractionOutcome<ProviderFactReport> outcome;
            try { outcome = call.extract(providerRequest); }
            catch (RuntimeException providerFailure) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        new StableCode("analysis.provider_failed"), null,
                        call.provider(), call.input()));
                continue;
            }
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed) {
                ProviderFactReport report = completed.report();
                if (!providerRequest.equals(report.request()) || call.kind() != report.kind())
                    return rejected("provider.report_capability_mismatch");
                try {
                    validateCapabilities(providerRequest, call, report);
                    ProviderFactReport expanded = expandToRequest(request, providerRequest, report);
                    gathered.add(new AttemptResult(index, expanded, null, null, report.producer(),
                            call.provider(), call.input()));
                } catch (ProviderContractFailure invalid) {
                    return rejected("provider.report_capability_mismatch");
                } catch (RuntimeException invalid) {
                    return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
                }
            } else if (outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        rejected.failure().detailCode(), null, call.provider(), call.input()));
            } else if (outcome instanceof ExtractionOutcome.Failed<ProviderFactReport> providerFailure) {
                if (providerFailure.stage() == FailureStage.CLEANUP
                        || providerFailure.stage() == FailureStage.INTERNAL_INVARIANT)
                    return new ExtractionOutcome.Failed<>(providerFailure.stage(), providerFailure.failure());
                if (call.input() instanceof StaticDataInput.AndroidBootWithFacts
                        && providerFailure.failure().detailCode().value().equals("input.source_contract"))
                    return new ExtractionOutcome.Failed<>(FailureStage.COORDINATION, providerFailure.failure());
                if (providerFailure.stage() == FailureStage.RESOURCE) {
                    gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                            providerFailure.failure().detailCode(), null, call.provider(), call.input()));
                } else gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        providerFailure.failure().detailCode(), null, call.provider(), call.input()));
            } else if (outcome instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled) {
                return new ExtractionOutcome.Cancelled<>(cancelled.reason());
            }
        }
        return complete(request, gathered);
    }

    private static ProviderFactReport expandToRequest(AnalysisRequest request,
            AnalysisRequest providerRequest, ProviderFactReport report) {
        ProviderAttempt primary = report.attempts().stream()
                .filter(attempt -> attempt.kind() == report.kind()).findFirst()
                .orElseThrow(ProviderContractFailure::new);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (providerRequest.queries().contains(query)) {
                entries.add(entry(query, report.result(castQuery(query))));
            } else {
                entries.add(entry(query, new FactResult<>(FactState.UNSUPPORTED, false,
                        List.of(), List.of(), List.of(), List.of())));
            }
        }
        List<SourceAttempt> primarySources = report.sources().stream()
                .filter(source -> source.providerAttempt() == primary).collect(Collectors.toList());
        return new ProviderFactReport(request, report.producer(), report.kind(), entries,
                primarySources, primary);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static FactEntry<?> entry(FactQuery query, FactResult result) {
        return new FactEntry(query, result);
    }

    private ExtractionOutcome<CombinedFactReport> complete(AnalysisRequest request,
            List<AttemptResult> gathered) {
        try {
            ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                    KernelAnalyzer.class.getClassLoader());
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
                    reports.add(stoppedReport(request, producer, item.provider, item.input,
                            item.terminal, item.reason));
                }
            }
            return new ExtractionOutcome.Completed<>(CombinedFactReport.merge(request, producer, reports));
        } catch (RuntimeException invalid) {
            return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
        }
    }

    private static Object sourceOf(Object input) {
        if (input instanceof BtfInput.Raw raw) return raw.source();
        if (input instanceof SymbolInput symbols) return symbols.source();
        if (input instanceof StaticDataInput data) return data.source();
        if (input instanceof CodeInput.Arm64Image image) return image.source();
        if (input instanceof CodeInput.AndroidBoot boot) return boot.source();
        return null;
    }



    private static SourceAttempt findCopiedSource(ViewProvenance original, ViewProvenance copied,
            SourceAttempt preferred) {
        if (preferred == null) return null;
        if (original instanceof ViewProvenance.SingleSourcePath sourcePath
                && copied instanceof ViewProvenance.SingleSourcePath copiedPath) {
            if (sourcePath.source() == preferred) return copiedPath.source();
            if (sourcePath.root() == preferred) return copiedPath.root();
            return null;
        }
        if (!(original instanceof ViewProvenance.CompositeView originalComposite)
                || !(copied instanceof ViewProvenance.CompositeView copiedComposite)
                || originalComposite.contributions().size() != copiedComposite.contributions().size()) return null;
        for (int index = 0; index < originalComposite.contributions().size(); index++) {
            ViewProvenance.Contribution originalContribution = originalComposite.contributions().get(index);
            ViewProvenance.Contribution copiedContribution = copiedComposite.contributions().get(index);
            if (originalContribution.source().orElse(null) == preferred)
                return copiedContribution.source().orElse(null);
            SourceAttempt nested = findCopiedSource(originalContribution.inputProvenance(),
                    copiedContribution.inputProvenance(), preferred);
            if (nested != null) return nested;
        }
        return null;
    }



    private static SourceAttempt copyPhysicalSource(SourceAttempt source, ProviderAttempt provider) {
        return new SourceAttempt(source.scope(), source.sourceKind(), source.detectedFormat(), source.state(),
                source.reason(), source.sourceByteCount(), provider);
    }



    private static ViewProvenance copyPhysicalProvenance(ViewProvenance original, ProviderAttempt provider,
            List<SourceAttempt> sources, IdentityHashMap<SourceAttempt, SourceAttempt> copied) {
        if (original instanceof ViewProvenance.SingleSourcePath path) {
            SourceAttempt root = copied.computeIfAbsent(path.root(), item -> {
                SourceAttempt result = copyPhysicalSource(item, provider); sources.add(result); return result;
            });
            SourceAttempt source = copied.computeIfAbsent(path.source(), item -> {
                SourceAttempt result = copyPhysicalSource(item, provider); sources.add(result); return result;
            });
            return new ViewProvenance.SingleSourcePath(root, source, path.steps(), path.terminal());
        }
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) original;
        ArrayList<ViewProvenance.Contribution> contributions = new ArrayList<>();
        for (ViewProvenance.Contribution contribution : composite.contributions()) {
            ViewProvenance input = copyPhysicalProvenance(contribution.inputProvenance(), provider, sources, copied);
            SourceAttempt source = input instanceof ViewProvenance.SingleSourcePath single ? single.source() : null;
            contributions.add(new ViewProvenance.Contribution(contribution.role(), input,
                    java.util.Optional.ofNullable(source)));
        }
        return new ViewProvenance.CompositeView(composite.operation(), contributions, composite.terminal());
    }


    private static FactEntry<?> physicalTerminal(FactQuery<?> query, FactQuery.DeviceTreeProperty propertyQuery,
            FactResult<?> propertyResult, ProviderAttempt provider, SourceAttempt source,
            ViewProvenance path, FactState state, String reason, boolean complete) {
        if (source == null) throw new IllegalStateException("physical layout source missing");
        FactAttempt.State attemptState = switch (state) {
            case NO_CANDIDATE -> FactAttempt.State.MISS;
            case UNSUPPORTED -> FactAttempt.State.UNAVAILABLE;
            default -> FactAttempt.State.FAILED;
        };
        FactResult result = new FactResult(state, complete, List.of(),
                List.of(new FactAttempt.FromSource(query, source, attemptState, new StableCode(reason),
                        java.util.Optional.of(path))), List.of(),
                List.of(new SupportingFact(propertyQuery, propertyResult)));
        return new FactEntry(query, result);
    }



    private static ObservationBatch stoppedReport(AnalysisRequest request,
            KernelEvidenceProvider<?> provider, Object input, StableCode reason) {
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzer.class.getClassLoader());
        ProviderAttempt attempt = new ProviderAttempt(provider.kind(), ProviderTerminalState.FAILED,
                reason, producer, List.of());
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) entries.add(stoppedEntry(query, provider, input, attempt, reason));
        return new ObservationBatch(request, producer, provider.kind(), entries, List.of(attempt), List.of());
    }



    private static <T extends FactValue> FactEntry<T> stoppedEntry(FactQuery<T> query,
            KernelEvidenceProvider<?> provider, Object input, ProviderAttempt attempt, StableCode reason) {
        boolean supported = supports(provider, query, input);
        FactResult<T> result = supported
                ? new FactResult<>(FactState.FAILED, false, List.of(),
                        List.of(new FactAttempt.FromProvider(query, attempt, FactAttempt.State.FAILED, reason)), List.of())
                : new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    private static ProviderFactReport stoppedReport(AnalysisRequest request, ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider, Object input, ProviderTerminalState terminal, StableCode reason) {
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        ProviderAttempt attempt = new ProviderAttempt(provider.kind(), terminal, reason, producer, List.of());
        for (FactQuery<?> query : request.queries())
            entries.add(stoppedEntry(query, provider, input, terminal, reason, attempt));
        return new ProviderFactReport(request, producer, provider.kind(), entries, List.of(),
                attempt);
    }

    private static <T extends FactValue> FactEntry<T> stoppedEntry(FactQuery<T> query,
            KernelEvidenceProvider<?> provider, Object input, ProviderTerminalState terminal, StableCode reason,
            ProviderAttempt attempt) {
        FactResult<T> result = terminal == ProviderTerminalState.NOT_APPLICABLE
                ? new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of())
                : supports(provider, query, input)
                    ? new FactResult<>(FactState.FAILED, false, List.of(),
                            List.of(new FactAttempt.FromProvider(query, attempt, FactAttempt.State.FAILED, reason)),
                            List.of())
                : new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    private static void validateCapabilities(AnalysisRequest request, ProviderCall<?> call,
            ProviderFactReport report) {
        validateCapabilities(request, call.provider(), call.input(), report);
    }

    private static void validateCapabilities(AnalysisRequest request, KernelEvidenceProvider<?> provider,
            Object input, ProviderFactReport report) {
        for (FactQuery<?> query : request.queries()) {
            boolean supported = supports(provider, query, input);
            FactResult<?> result = report.result(castQuery(query));
            if (!supported && (result.state() != FactState.UNSUPPORTED || !result.candidates().isEmpty()
                    || result.attempts().stream().anyMatch(item -> item.state() != FactAttempt.State.NO_INPUT
                            && item.state() != FactAttempt.State.SKIPPED)))
                throw new ProviderContractFailure();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    @SuppressWarnings("unchecked")
    private static boolean supports(KernelEvidenceProvider<?> provider, FactQuery<?> query, Object input) {
        return query.providers().allows(provider.kind()) && ((KernelEvidenceProvider<Object>) provider).supports(query, input);
    }

    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage, new ExtractionFailure(
                new StableCode("analysis.failed"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> resourceFailure() {
        return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                new ExtractionFailure(new StableCode("resource.failed"),
                        new StableCode("resource.allocation_failed")));
    }

    private record AttemptResult(int ordinal, ProviderFactReport report,
            ProviderTerminalState terminal, StableCode reason, ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider, Object input) {}
    private static final class ProviderCancelled extends RuntimeException {}
    private static final class ProviderContractFailure extends RuntimeException {}
    private static final class ProviderHardFailure extends RuntimeException {
        final FailureStage stage;
        final ExtractionFailure failure;
        ProviderHardFailure(FailureStage stage, ExtractionFailure failure) {
            this.stage = stage;
            this.failure = failure;
        }
    }
}
