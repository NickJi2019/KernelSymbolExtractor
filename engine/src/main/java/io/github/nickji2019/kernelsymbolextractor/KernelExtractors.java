/*
 * Provides configured extraction, provider adapters, and projection from provider reports to
 * typed facts.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactResolver;
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedOperation;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.internal.PreparedStaticDataReportValidator;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleCoordinator;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.PreparedDeviceTreeProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.physical.PhysicalLayoutProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.FactTargetProjection;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.stream.Collectors;

import static io.github.nickji2019.kernelsymbolextractor.internal.reconcile.FactTargetProjection.checkMergeInterrupted;

/**
 * Blocking JVM extraction, synchronous scan, and report-combination entry points. Resources
 * prepared by {@link #extract(KernelSource, FactQuery[])} are owned and closed by that call;
 * prepared-resource methods borrow views and require the caller to keep their owner open.
 */
public final class KernelExtractors {
    /** Direct BTF provider over caller-selected prepared resources. */
    private static final KernelStreamingProvider<KernelResource> BTF_PROVIDER =
            new RecordScan.CheckedPrepared() {
                /**
                 * Returns the kind represented by this resource provider.
                 *
                 * @return provider kind identifying the implementation
                 */
                @Override
                public ProviderKind kind() {
                    return ProviderKind.BTF;
                }

                /**
                 * Reports whether this provider supports the query for the supplied kernel
                 * resource.
                 *
                 * @param query fact query to evaluate
                 * @param resource prepared kernel resource to inspect
                 * @return whether the provider supports the query and input
                 */
                @Override
                public boolean supports(FactQuery<?> query, KernelResource resource) {
                    return PreparedOperation.supports(kind(), query)
                            && (resource instanceof BtfTable || resource instanceof Arm64Image);
                }

                /**
                 * Extracts typed facts from the supplied prepared kernel resource.
                 *
                 * @param request analysis request specifying the facts to evaluate
                 * @param resource prepared kernel resource to inspect
                 * @return extraction result for the requested facts
                 */
                @Override
                public ExtractionOutcome<ProviderFactReport> extract(
                        AnalysisRequest request, KernelResource resource) {
                    if (request == null
                            || resource == null
                            || !(resource instanceof BtfTable || resource instanceof Arm64Image))
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("btf.input_invalid")));
                    try {
                        return ProviderProjection.direct(
                                request,
                                EngineBridge.extractPreparedBtf(
                                        AnalysisRequestAdapter.toLegacy(request),
                                        List.of(resource)),
                                null,
                                resource);
                    } catch (OutOfMemoryError allocation) {
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        return new ExtractionOutcome.Failed<>(
                                FailureStage.RESOURCE,
                                new ExtractionFailure(
                                        new StableCode("resource.failed"),
                                        new StableCode("resource.allocation_failed")));
                    }
                }

                /**
                 * Scans the supplied resource and streams its matching records to the sink.
                 *
                 * @param request analysis request specifying the facts to evaluate
                 * @param resource prepared kernel resource to inspect
                 * @param sink destination for streamed analysis records
                 * @return streaming analysis outcome
                 */
                @Override
                public ExtractionOutcome<AnalysisSummary> scan(
                        AnalysisRequest request, KernelResource resource, KernelRecordSink sink) {
                    return KernelScan.scanPreparedBtf(request, resource, sink);
                }
            };

    private static final KernelEvidenceProvider<KernelResource> SYMBOL_PROVIDER =
            new KernelEvidenceProvider<>() {
                /**
                 * Returns the kind represented by this resource provider.
                 *
                 * @return provider kind identifying the implementation
                 */
                @Override
                public ProviderKind kind() {
                    return ProviderKind.SYMBOL;
                }

                /**
                 * Reports whether this provider supports the query for the supplied kernel
                 * resource.
                 *
                 * @param query fact query to evaluate
                 * @param resource prepared kernel resource to inspect
                 * @return whether the provider supports the query and input
                 */
                @Override
                public boolean supports(FactQuery<?> query, KernelResource resource) {
                    return ProviderProjection.supports(kind(), query, resource)
                            && (resource instanceof SymbolText
                                    || resource instanceof ElfSymbolTable
                                    || resource instanceof Arm64Image
                                    || resource instanceof EmbeddedKallsymsTable);
                }

                /**
                 * Extracts typed facts from the supplied prepared kernel resource.
                 *
                 * @param request analysis request specifying the facts to evaluate
                 * @param resource prepared kernel resource to inspect
                 * @return extraction result for the requested facts
                 */
                @Override
                public ExtractionOutcome<ProviderFactReport> extract(
                        AnalysisRequest request, KernelResource resource) {
                    if (request == null)
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("request.invalid")));
                    if (request.queries().stream()
                            .noneMatch(
                                    query ->
                                            query instanceof FactQuery.SymbolLookup
                                                    || query instanceof FactQuery.SymbolNeighbor))
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("provider.no_requested_probes")));
                    if (resource == null
                            || !(resource instanceof SymbolText
                                    || resource instanceof ElfSymbolTable
                                    || resource instanceof Arm64Image
                                    || resource instanceof EmbeddedKallsymsTable))
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("symbol.input_invalid")));
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    PreparedResourcesAccess.CallBorrow borrow;
                    try {
                        borrow = PreparedResourcesAccess.borrow(List.of(resource));
                    } catch (IllegalStateException closed) {
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("input.invalid"),
                                        new StableCode("resource.closed")));
                    } catch (IllegalArgumentException invalid) {
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("symbol.input_invalid")));
                    } catch (OutOfMemoryError allocation) {
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        return new ExtractionOutcome.Failed<>(
                                FailureStage.RESOURCE,
                                new ExtractionFailure(
                                        new StableCode("resource.failed"),
                                        new StableCode("resource.allocation_failed")));
                    }
                    try {
                        return ProviderProjection.direct(
                                request,
                                EngineBridge.extractPreparedSymbols(
                                        AnalysisRequestAdapter.toLegacy(request), resource, borrow),
                                null,
                                resource);
                    } catch (OutOfMemoryError allocation) {
                        if (Thread.currentThread().isInterrupted())
                            return new ExtractionOutcome.Cancelled<>(
                                    CancellationReason.CALLER_REQUEST);
                        return new ExtractionOutcome.Failed<>(
                                FailureStage.RESOURCE,
                                new ExtractionFailure(
                                        new StableCode("resource.failed"),
                                        new StableCode("resource.allocation_failed")));
                    } finally {
                        borrow.close();
                    }
                }
            };

    /** Prevents instantiation of the extractor factory utility class. */
    private KernelExtractors() {}

    /** Pure merge must not resolve prepared readers and their execution dependencies. */
    private static final class PreparedDefaults {
        private static final AnalysisBindings BINDINGS = new AnalysisBindings(
                List.of(
                        new AnalysisBindings.Operation(SYMBOL_PROVIDER, KernelExtractors::symbolViews, true,
                                KernelExtractors::extractPreparedSymbolsBorrowed,
                                ignored -> KernelExtractors::extractPreparedSymbolsBorrowed,
                                (request, image, borrow, emit) -> EngineBridge.extractOwnedSymbols(
                                        AnalysisRequestAdapter.toLegacy(request), image, borrow, emit)),
                        new AnalysisBindings.Operation(BTF_PROVIDER, List::of, false,
                                KernelExtractors::extractPreparedBtfBorrowed, KernelExtractors::repeatedBtfRead)),
                staticData(), EngineBridge::extractPreparedStaticData,
                PreparedDeviceTreeProvider::collectPreparedDeviceTree,
                PhysicalLayoutProvider::collectPreparedPhysicalLayout,
                CodeRuleCoordinator::collect);
    }

    static AnalysisBindings preparedBindings() {
        return PreparedDefaults.BINDINGS;
    }

    private static List<? extends KernelResource> symbolViews(KernelResource resource) {
        if (resource instanceof Arm64Image image) {
            var children = PreparedResourcesAccess.embeddedKallsymsTables(image);
            if (!children.isEmpty()) return children;
        }
        return List.of(resource);
    }

    /**
     * Prepares one caller-selected source, analyzes the requested facts, and closes all resources
     * acquired by this call before returning.
     *
     * @param source kernel source to analyze
     * @param queries fact queries
     * @return combined fact report containing the results for the requested facts
     */
    public static CombinedFactReport extract(KernelSource source, FactQuery<?>... queries) {
        return extract(java.util.Collections.singletonList(source), queries);
    }

    /**
     * Prepares independent caller-selected roots concurrently and returns one blocking result. Each
     * distinct source object needed by the request is prepared once. Unused sources are not
     * opened. This method owns acquired resources until the final report or exception is produced.
     *
     * @param sources kernel sources
     * @param queries fact queries
     * @return combined fact report containing the results across the supplied sources
     */
    public static CombinedFactReport extract(
            List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractConfigured(sources, queries);
    }

    /** Blocks until cleanup with the supplied concurrency limit.
     * Set the limit to one to keep source access on the calling thread.
     * @param sources selected sources
     * @param options concurrency options
     * @param queries requested facts
     * @return terminal report, after cleanup
     */
    public static CombinedFactReport extract(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        return extractConfigured(new CodeRuleSet(List.of()), sources, options, queries);
    }

    /** Starts background extraction without waiting for input I/O.
     * Keep the source available until the task ends.
     * @see #extractAsync(List, ExtractionOptions, FactQuery...)
     * @param source selected source
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public static ExtractionTask extractAsync(KernelSource source, FactQuery<?>... queries) {
        return extractAsync(java.util.Collections.singletonList(source), queries);
    }

    /** Processes independent sources in the background using {@link ExtractionOptions#defaults()}.
     * @see #extractAsync(List, ExtractionOptions, FactQuery...)
     * @param sources source references copied before return, with bytes read in the background
     * @param queries requested facts
     * @return automatically cleaned-up task
     */
    public static ExtractionTask extractAsync(List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractAsync(sources, ExtractionOptions.defaults(), queries);
    }

    /** Starts background extraction with a per-task limit. The task copies source references
     * and queries on submission. Submission does not snapshot bytes; keep their contents stable through cleanup.
     * Keep inputs available until the task ends. After startup, observe execution failures
     * with {@link ExtractionTask#await()}.
     *
     * @throws io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException if arguments are invalid
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException if the submitting thread is interrupted
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException if the coordinator cannot start
     * @param sources selected sources
     * @param options concurrency limit
     * @param queries requested facts
     * @return task with progress, cancellation and blocking result access
     */
    public static ExtractionTask extractAsync(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        return extractAsyncConfigured(new CodeRuleSet(List.of()), sources, options, queries);
    }

    /** Extracts facts from sources using the configured default rules. */
    static CombinedFactReport extractConfigured(
            List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractConfigured(new CodeRuleSet(List.of()), sources, queries);
    }

    /**
     * Creates explicit immutable Code configuration; no input or native library is opened here.
     *
     * @param base base rule set
     * @param additional additional rules
     * @return extractor configured with the supplied code rules
     */
    public static KernelExtractor withCodeRules(CodeRuleSet base, CodeRule... additional) {
        ModelSupport.require(base, "rules");
        ModelSupport.require(additional, "additionalRules");
        ArrayList<CodeRule> rules = new ArrayList<>(base.rules());
        for (CodeRule rule : additional) rules.add(ModelSupport.require(rule, "rule"));
        return new KernelExtractor(new CodeRuleSet(rules));
    }

    /** Extracts facts using the shared synchronous execution lifecycle. */
    static CombinedFactReport extractConfigured(
            CodeRuleSet rules, List<? extends KernelSource> sources, FactQuery<?>... queries) {
        return extractConfigured(rules, sources, ExtractionOptions.defaults(), queries);
    }

    static CombinedFactReport extractConfigured(CodeRuleSet rules, List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        OwnedExtraction invocation = OwnedExtraction.snapshot(sources, options, queries);
        return invocation.execution().runSync(() -> extractOwned(rules, invocation));
    }

    static ExtractionTask extractAsyncConfigured(CodeRuleSet rules, List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        OwnedExtraction invocation = OwnedExtraction.snapshot(sources, options, queries);
        return invocation.execution().start(() -> extractOwned(rules, invocation));
    }

    private static CombinedFactReport extractOwned(CodeRuleSet rules, OwnedExtraction invocation) {
        return invocation.run(rules, preparedBindings(), KernelAnalyzer.class.getClassLoader(),
                EngineBridge::prepareSelected);
    }

    /**
     * Creates an analyzer that borrows prepared inputs for each call.
     *
     * @return a new blocking analyzer for caller-selected prepared resources
     */
    public static KernelAnalyzer analyzer() {
        return new KernelAnalyzer();
    }

    /**
     * Runs a provider call and synchronously delivers its records to the sink. Inspect the returned
     * terminal outcome before treating delivered records as a completed scan.
     *
     * @param request facts and verification policies for this call
     * @param call explicitly selected provider and its input
     * @param sink synchronous record recipient
     * @param <I> provider input type
     * @return terminal scan outcome, with coverage summary only on completion
     */
    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        return KernelScan.scan(request, call, sink);
    }

    /**
     * Scans one caller-selected prepared resource for selected symbol records. Keep its {@link
     * PreparedResources} owner open until this blocking call returns. Records are delivered
     * synchronously; use the terminal outcome to determine whether the scan completed.
     *
     * @param input prepared resource view
     * @param selection symbols and selection rules for this scan
     * @param sink synchronous recipient of symbol records
     * @return terminal scan outcome, with coverage summary only on completion
     */
    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            KernelResource input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanSymbols(input, selection, sink);
    }

    /**
     * Synchronously scans one caller-selected prepared FDT.
     *
     * @param base selected FDT blob; its prepared owner must remain open through return
     * @param sink synchronous recipient of provisional FDT records
     * @return the terminal scan outcome
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(
            FdtBlob base, DeviceTreeRecordSink sink) {
        return EngineBridge.scanPreparedDeviceTree(base, sink);
    }

    /**
     * Synchronously scans a caller-selected base and caller-ordered prepared overlays.
     *
     * @param base selected base FDT; its prepared owner must remain open through return
     * @param overlays non-empty immutable snapshot of overlays in application order
     * @param sink synchronous recipient of provisional FDT records
     * @return the terminal scan outcome
     */
    public static ExtractionOutcome<AnalysisSummary> scanDeviceTree(
            FdtBlob base, List<FdtBlob> overlays, DeviceTreeRecordSink sink) {
        return EngineBridge.scanPreparedDeviceTree(base, overlays, sink);
    }

    /**
     * Provides access to BTF queries and streaming scans.
     *
     * @return the built-in streaming BTF provider for supported prepared resources
     */
    public static KernelStreamingProvider<KernelResource> btf() {
        return BTF_PROVIDER;
    }

    private static AnalysisBindings.BorrowedRead repeatedBtfRead(KernelResource resource) {
        if (!(resource instanceof Arm64Image image)) return KernelExtractors::extractPreparedBtfBorrowed;
        var discovery = new ArtifactResolver.PreparedImageDiscovery(image);
        return (request, view, borrow) -> EngineBridge.extractRepeatedImage(
                AnalysisRequestAdapter.toLegacy(request), view, borrow, discovery);
    }

    /** Extracts BTF provider observations while borrowing the prepared-resource call lease. */
    static ExtractionOutcome<ProviderReport> extractPreparedBtfBorrowed(
            AnalysisRequest request,
            KernelResource resource,
            PreparedResourcesAccess.CallBorrow borrow) {
        return EngineBridge.extractPreparedBtfBorrowed(
                AnalysisRequestAdapter.toLegacy(request), resource, borrow);
    }

    /** Extracts symbol provider observations while borrowing the prepared-resource call lease. */
    static ExtractionOutcome<ProviderReport> extractPreparedSymbolsBorrowed(
            AnalysisRequest request,
            KernelResource resource,
            PreparedResourcesAccess.CallBorrow borrow) {
        return EngineBridge.extractPreparedSymbols(
                AnalysisRequestAdapter.toLegacy(request), resource, borrow);
    }

    /**
     * Extracts provider observations from caller-selected prepared BTF tables in list order. The
     * caller retains ownership of each table and must keep every owning lease open until this
     * blocking call returns.
     *
     * @param request requested facts and verification policies
     * @param tables prepared BTF tables to inspect
     * @return provider report on completion, or a rejected, failed, or cancelled terminal outcome
     */
    public static ExtractionOutcome<ProviderFactReport> extractBtf(
            AnalysisRequest request, List<BtfTable> tables) {
        if (request == null || tables == null)
            return new ExtractionOutcome.Rejected<>(
                    RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(
                            new StableCode("request.invalid"), new StableCode("object.null")));
        try {
            ArrayList<KernelResource> resources = new ArrayList<>(tables.size());
            for (BtfTable table : tables) {
                if (table == null)
                    return new ExtractionOutcome.Rejected<>(
                            RejectionStage.REQUEST_VALIDATION,
                            new ExtractionFailure(
                                    new StableCode("request.invalid"),
                                    new StableCode("object.invalid")));
                resources.add(table);
            }
            return ProviderProjection.direct(
                    request,
                    EngineBridge.extractPreparedBtf(
                            AnalysisRequestAdapter.toLegacy(request), List.copyOf(resources)),
                    null,
                    List.copyOf(resources));
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RESOURCE,
                    new ExtractionFailure(
                            new StableCode("resource.failed"),
                            new StableCode("resource.allocation_failed")));
        }
    }

    /** Package-private migration bridge for the analyzer and old-path regression oracle. */
    static KernelStreamingProvider<BtfInput> legacyBtf() {
        return new KernelStreamingProvider<>() {
            /** Returns the kind represented by this BTF provider. */
            @Override
            public ProviderKind kind() {
                return ProviderKind.BTF;
            }

            /** Reports whether this provider can answer the query from the BTF input. */
            @Override
            public boolean supports(FactQuery<?> query, BtfInput input) {
                return PreparedOperation.supports(kind(), query)
                        && (input instanceof BtfInput.Raw || input instanceof BtfInput.Materials);
            }

            /** Extracts typed facts from the supplied BTF input. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, BtfInput input) {
                try {
                    if (request == null || input == null)
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("btf.input_invalid")));
                    if (input instanceof BtfInput.Raw raw)
                        return ProviderProjection.direct(
                                request,
                                EngineBridge.extractRawBtf(
                                        AnalysisRequestAdapter.toLegacy(request), raw),
                                null,
                                input);
                    if (!(input instanceof BtfInput.Materials materials))
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(
                                        new StableCode("request.invalid"),
                                        new StableCode("btf.input_invalid")));
                    return ProviderProjection.direct(
                            request,
                            EngineBridge.extractBtf(
                                    AnalysisRequestAdapter.toLegacy(request), materials.values()),
                            null,
                            input);
                } catch (OutOfMemoryError allocation) {
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    return new ExtractionOutcome.Failed<>(
                            FailureStage.RESOURCE,
                            new ExtractionFailure(
                                    new StableCode("resource.failed"),
                                    new StableCode("resource.allocation_failed")));
                }
            }

            /** Scans the supplied BTF input and streams records to the sink. */
            @Override
            public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, BtfInput input, KernelRecordSink sink) {
                if (input instanceof BtfInput.Raw raw)
                    return EngineBridge.scanRawBtf(request, raw, sink);
                ProviderCall<BtfInput> call = new ProviderCall<>(this, input);
                if (request == null || sink == null) return RecordScan.rejected("request.invalid");
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                return RecordScan.emitReport(request, call, new RecordProtocolSink(request, sink, false));
            }
        };
    }

    /** Extracts raw BTF observations from the already-open materials. */
    static ExtractionOutcome<ProviderReport> extractBtfObservations(
            AnalysisRequest request, BtfInput.Materials materials) {
        return EngineBridge.extractBtf(
                request == null ? null : AnalysisRequestAdapter.toLegacy(request),
                materials == null ? null : materials.values());
    }

    /**
     * Provides symbol queries over prepared resources.
     *
     * @return the built-in symbol evidence provider for caller-selected prepared resources
     */
    public static KernelEvidenceProvider<KernelResource> symbols() {
        return SYMBOL_PROVIDER;
    }

    /** Package-private legacy input bridge for the analyzer and test oracle. */
    static KernelEvidenceProvider<SymbolInput> legacySymbols() {
        return new KernelEvidenceProvider<>() {
            /** Returns the kind represented by this symbol provider. */
            @Override
            public ProviderKind kind() {
                return ProviderKind.SYMBOL;
            }

            /** Reports whether this provider can answer the query from the symbol input. */
            @Override
            public boolean supports(FactQuery<?> query, SymbolInput input) {
                return PreparedOperation.supports(kind(), query) && input != null;
            }

            /** Extracts typed facts from the supplied symbol input. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                return ProviderProjection.direct(
                        request,
                        EngineBridge.extractSymbols(
                                request == null ? null : AnalysisRequestAdapter.toLegacy(request),
                                input),
                        null,
                        input);
            }
        };
    }

    /**
     * Provides initialized-data queries over explicit inputs.
     *
     * @return the built-in static-data evidence provider for explicit static-data inputs
     */
    public static KernelEvidenceProvider<StaticDataInput> staticData() {
        return new KernelEvidenceProvider<>() {
            /**
             * Returns the kind represented by this static-data provider.
             *
             * @return provider kind identifying the implementation
             */
            @Override
            public ProviderKind kind() {
                return ProviderKind.STATIC_DATA;
            }

            /**
             * Reports whether this provider can answer the query from the static-data input.
             *
             * @param query fact query to evaluate
             * @param input prepared input supplied to the provider
             * @return whether the provider supports the query and input
             */
            @Override
            public boolean supports(FactQuery<?> query, StaticDataInput input) {
                return PreparedOperation.supports(kind(), query) && input != null;
            }

            /**
             * Extracts typed facts from the supplied static-data input.
             *
             * @param request analysis request specifying the facts to evaluate
             * @param input prepared input supplied to the provider
             * @return extraction result for the requested facts
             */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, StaticDataInput input) {
                var outcome =
                        EngineBridge.extractStaticData(
                                request == null ? null : AnalysisRequestAdapter.toLegacy(request),
                                input);
                return input instanceof StaticDataInput.AndroidBootWithFacts withFacts
                        ? ProviderProjection.direct(request, outcome, withFacts.dependencies(), input)
                        : ProviderProjection.direct(request, outcome, null, input);
            }
        };
    }

    /**
     * Direct blocking StaticData extraction from a caller-selected prepared Image. The caller must
     * keep the owning {@link PreparedResources} open until this method returns. {@code
     * dependencies} must contain the Image-scoped layout and TEXT_RELATIVE symbol facts for each
     * requested initialized object, using that object's type, symbol, and verification policy.
     * {@code textImageOffset} is the byte offset of the kernel {@code _text} address in this Image
     * view. This is a byte coordinate in the selected Image, not a runtime virtual address.
     *
     * @param request requested kernel-image initialized-object facts
     * @param image prepared ARM64 image view; its owner must remain open through return
     * @param dependencies caller-supplied layout and text-relative symbol facts used by the query
     * @param textImageOffset byte offset of {@code _text} within {@code image}
     * @return provider report on completion, or a rejected, failed, or cancelled terminal outcome
     */
    public static ExtractionOutcome<ProviderFactReport> extractStaticData(
            AnalysisRequest request,
            Arm64Image image,
            FactReport dependencies,
            UInt64 textImageOffset) {
        if (request == null || image == null || dependencies == null || textImageOffset == null)
            return new ExtractionOutcome.Rejected<>(
                    RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(
                            new StableCode("request.invalid"),
                            new StableCode("request.invalid/object.null")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        try {
            List<FactQuery<?>> supported =
                    request.queries().stream()
                            .filter(
                                    query ->
                                            query instanceof FactQuery.InitializedObject
                                                    && query.scope()
                                                            .equals(FactScope.kernelImage()))
                            .collect(Collectors.toList());
            if (supported.isEmpty()) return staticDataRejected("static.dependency_invalid");
            AnalysisRequest preparedRequest = new AnalysisRequest(supported);
            if (dependencies.attempts().stream()
                    .anyMatch(attempt -> attempt.kind() == ProviderKind.STATIC_DATA))
                return staticDataRejected("static.dependency_invalid");
            if (!dependencies
                    .producer()
                    .equals(
                            io.github.nickji2019.kernelsymbolextractor.internal.identity
                                    .BuildIdentityProvider.INSTANCE
                                    .current(KernelExtractors.class.getClassLoader())))
                return staticDataRejected("static.dependency_invalid");
            if (!PreparedStaticDataReportValidator.validDependencies(preparedRequest, dependencies))
                return staticDataRejected("object.dependencies_required");

            boolean anyReady = false;
            for (FactQuery<?> query : supported) {
                FactQuery.InitializedObject object = (FactQuery.InitializedObject) query;
                FactQuery.StructLayout layout =
                        FactQuery.structLayout(
                                object.scope(), object.typeName(), object.verification());
                FactQuery.SymbolLookup symbol =
                        FactQuery.symbol(
                                object.scope(),
                                object.symbolName(),
                                AddressSpace.TEXT_RELATIVE,
                                object.verification());
                anyReady |=
                        dependencies.result(layout).usable()
                                && dependencies.result(symbol).usable();
            }

            PreparedResourcesAccess.CallBorrow borrow = null;
            if (anyReady) {
                try {
                    borrow = PreparedResourcesAccess.borrow(List.of(image));
                } catch (IllegalStateException closed) {
                    return new ExtractionOutcome.Rejected<>(
                            RejectionStage.INPUT_ACQUISITION,
                            new ExtractionFailure(
                                    new StableCode("input.invalid"),
                                    new StableCode("resource.closed")));
                } catch (IllegalArgumentException invalid) {
                    return new ExtractionOutcome.Rejected<>(
                            RejectionStage.REQUEST_VALIDATION,
                            new ExtractionFailure(
                                    new StableCode("request.invalid"),
                                    new StableCode("static.input_invalid")));
                }
            }
            try {
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                StaticDataInput.AndroidBootWithFacts input =
                        new StaticDataInput.AndroidBootWithFacts(
                                image.origin().root(), textImageOffset, dependencies);
                ExtractionOutcome<ProviderReport> raw =
                        EngineBridge.extractPreparedStaticData(
                                AnalysisRequestAdapter.toLegacy(preparedRequest),
                                preparedRequest,
                                input,
                                image,
                                borrow);
                if (raw instanceof ExtractionOutcome.Completed<ProviderReport> completedRaw
                        && !PreparedStaticDataReportValidator.validPreparedProvider(
                                preparedRequest,
                                completedRaw.report(),
                                dependencies,
                                image,
                                borrow == null ? null : borrow.rootSourceSize(image),
                                textImageOffset))
                    return new ExtractionOutcome.Failed<>(
                            FailureStage.RECONCILIATION,
                            new ExtractionFailure(
                                    new StableCode("projection.failed"),
                                    new StableCode("report.invalid")));
                if (!(raw instanceof ExtractionOutcome.Completed<ProviderReport> completedRaw))
                    return mapPreparedStaticDataOutcome(raw);
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                return projectPreparedStaticDataQuery(
                        request, preparedRequest, completedRaw.report(), dependencies, image);
            } catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RECONCILIATION,
                        new ExtractionFailure(
                                new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            } catch (OutOfMemoryError allocation) {
                if (Thread.currentThread().isInterrupted())
                    return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RESOURCE,
                        new ExtractionFailure(
                                new StableCode("resource.failed"),
                                new StableCode("resource.allocation_failed")));
            } finally {
                if (borrow != null) borrow.close();
            }
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RESOURCE,
                    new ExtractionFailure(
                            new StableCode("resource.failed"),
                            new StableCode("resource.allocation_failed")));
        }
    }

    /** Projects prepared static-data output and dependencies onto the requested query. */
    private static ExtractionOutcome<ProviderFactReport> projectPreparedStaticDataQuery(
            AnalysisRequest request,
            AnalysisRequest preparedRequest,
            ProviderReport prepared,
            FactReport dependencies,
            Arm64Image image) {
        SourceReport rawSource = prepared.sources().get(0);
        ProviderAttempt providerAttempt =
                new ProviderAttempt(
                        prepared.kind(),
                        prepared.terminal(),
                        prepared.reasonCode(),
                        prepared.producer(),
                        prepared.diagnostics());
        SourceAttempt source =
                new SourceAttempt(
                        FactScope.kernelImage(),
                        rawSource.sourceKind(),
                        rawSource.detectedFormat(),
                        rawSource.state(),
                        rawSource.reasonCode(),
                        rawSource.sourceByteCount(),
                        providerAttempt);
        List<SourceAttempt> sources = List.of(source);
        java.util.HashMap<String, ProviderObservation> observations = new java.util.HashMap<>();
        for (ProviderObservation observation : rawSource.observations())
            observations.put(observation.factKey(), observation);
        IdentityHashMap<FactQuery<?>, Integer> handles = new IdentityHashMap<>();
        for (int index = 0; index < preparedRequest.queries().size(); index++)
            handles.put(preparedRequest.queries().get(index), index);
        ArrayList<FactEntry<?>> entries = new ArrayList<>(request.queries().size());
        for (FactQuery<?> query : request.queries()) {
            Integer index = handles.get(query);
            if (index != null) {
                ProviderObservation observation =
                        observations.get(AnalysisRequestAdapter.legacyHandle(index));
                entries.add(
                        projectPreparedQuery(
                                query, observation, source, prepared, dependencies, image));
            } else {
                entries.add(unsupportedPreparedEntry(query));
            }
        }
        try {
            return new ExtractionOutcome.Completed<>(
                    new ProviderFactReport(
                            request,
                            prepared.producer(),
                            ProviderKind.STATIC_DATA,
                            entries,
                            sources,
                            providerAttempt));
        } catch (RuntimeException invalid) {
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RECONCILIATION,
                    new ExtractionFailure(
                            new StableCode("projection.failed"), new StableCode("report.invalid")));
        }
    }

    /** Maps an internal prepared-data outcome to the provider outcome type. */
    private static ExtractionOutcome<ProviderFactReport> mapPreparedStaticDataOutcome(
            ExtractionOutcome<ProviderReport> raw) {
        if (raw instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (raw instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(
                ((ExtractionOutcome.Cancelled<ProviderReport>) raw).reason());
    }

    /** Projects one prepared static-data observation into a typed fact entry. */
    private static <T extends FactValue> FactEntry<T> projectPreparedQuery(
            FactQuery<T> query,
            ProviderObservation observation,
            SourceAttempt source,
            ProviderReport provider,
            FactReport dependencies,
            Arm64Image image) {
        if (observation == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "observation");
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) query;
        FactQuery.StructLayout layout =
                FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        object.scope(),
                        object.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        object.verification());
        List<SupportingFact<?>> supporting =
                List.of(
                        ProviderProjection.supporting(layout, dependencies.result(layout)),
                        ProviderProjection.supporting(symbol, dependencies.result(symbol)));
        ArrayList<io.github.nickji2019.kernelsymbolextractor.api.id.StableCode> diagnostics =
                provider.diagnostics().stream()
                        .map(ExtractionDiagnostic::detailCode)
                        .collect(Collectors.toCollection(ArrayList::new));
        ArrayList<ValueCandidate<T>> candidates = new ArrayList<>();
        FactAttempt.State attemptState;
        io.github.nickji2019.kernelsymbolextractor.api.id.StableCode attemptReason;
        if (observation instanceof ProviderObservation.Candidate candidate) {
            T value = query.valueClass().cast(candidate.value());
            EvidenceLocation location =
                    bindPreparedStaticDataLocation(
                            (EvidenceLocation.InitializedObject) candidate.location(),
                            source,
                            image);
            CandidateEvidence evidence =
                    new CandidateEvidence(
                            query.factKind(),
                            EvidenceMethod.forQuery(ProviderKind.STATIC_DATA, query),
                            source,
                            location,
                            candidate.supports());
            candidates.add(
                    new ValueCandidate<>(
                            value,
                            VerificationLevel.SINGLE_SOURCE,
                            ProviderProjection.policySatisfied(query, List.of(evidence)),
                            List.of(evidence)));
            attemptState = FactAttempt.State.CANDIDATE;
            attemptReason =
                    new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("none");
        } else if (observation instanceof ProviderObservation.Miss miss) {
            attemptState = FactAttempt.State.MISS;
            attemptReason = miss.reason();
        } else if (observation instanceof ProviderObservation.Failed failed) {
            attemptState = FactAttempt.State.FAILED;
            attemptReason = failed.reason();
        } else {
            ProviderObservation.Unavailable unavailable =
                    (ProviderObservation.Unavailable) observation;
            attemptState = FactAttempt.State.UNAVAILABLE;
            attemptReason = unavailable.reason();
        }
        if (isPreparedHardFailure(source.state())) {
            attemptState = FactAttempt.State.FAILED;
            attemptReason = source.reason();
        }
        java.util.Optional<ViewProvenance> provenance =
                image.origin().steps().isEmpty()
                        ? java.util.Optional.empty()
                        : preparedProvenance(source, image);
        FactAttempt.FromSource attempt =
                new FactAttempt.FromSource(query, source, attemptState, attemptReason, provenance);
        FactState state = candidates.isEmpty() ? FactState.NO_CANDIDATE : FactState.VALUE;
        boolean complete =
                state == FactState.VALUE
                        && source.state() == SourceState.READY
                        && provider.terminal() == ProviderTerminalState.COMPLETED;
        if (!diagnostics.isEmpty()) {
            state = FactState.INVALID;
            candidates.clear();
            complete = false;
        }
        if (supporting.stream().anyMatch(item -> item.result().state() == FactState.INVALID)) {
            state = FactState.INVALID;
            candidates.clear();
            complete = false;
        } else if (supporting.stream()
                .anyMatch(item -> item.result().state() == FactState.FAILED)) {
            state = FactState.FAILED;
            candidates.clear();
            complete = false;
        } else if (supporting.stream()
                .anyMatch(item -> item.result().state() == FactState.CONFLICT)) {
            state = FactState.CONFLICT;
            candidates.clear();
            complete = false;
        } else if (isPreparedHardFailure(source.state())) {
            state = FactState.FAILED;
            candidates.clear();
            complete = false;
        } else if (observation instanceof ProviderObservation.Failed) {
            state = FactState.FAILED;
            candidates.clear();
            complete = false;
        }
        return new FactEntry<>(
                query,
                new FactResult<>(
                        state, complete, candidates, List.of(attempt), diagnostics, supporting));
    }

    /** Reports whether a prepared source state represents a hard failure. */
    private static boolean isPreparedHardFailure(SourceState state) {
        return state == SourceState.READ_FAILED
                || state == SourceState.DENIED
                || state == SourceState.SOURCE_CORRUPT
                || state == SourceState.TARGET_MISMATCH
                || state == SourceState.LIMIT_EXCEEDED;
    }

    /**
     * Binds an initialized-object location from prepared data to its image and source coordinates.
     */
    private static EvidenceLocation bindPreparedStaticDataLocation(
            EvidenceLocation.InitializedObject view, SourceAttempt source, Arm64Image image) {
        ResourceOrigin origin = image.origin();
        if (origin.steps().isEmpty()) {
            if (origin.mappings().size() == 1
                    && origin.mappings().get(0) instanceof CoordinateMapping.Exact exact
                    && exact.inputOffset().toBits() == 0L
                    && exact.outputOffset().toBits() == 0L
                    && exact.length().equals(UInt64.fromBits(image.size()))) return view;
            if (origin.mappings().isEmpty()) return view;
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "provenance");
        }
        if (origin.steps().size() != origin.mappings().size())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "provenance");
        List<ArtifactConversionStep> sourceSteps = origin.steps();
        List<CoordinateMapping> mappings = origin.mappings();
        java.util.ArrayList<ViewProvenance.Conversion> conversions =
                new java.util.ArrayList<>(sourceSteps.size());
        for (int index = 0; index < sourceSteps.size(); index++) {
            ArtifactConversionStep step = sourceSteps.get(index);
            conversions.add(
                    new ViewProvenance.Conversion(
                            step.operation(),
                            step.inputOffset(),
                            step.inputLength(),
                            step.outputFormat(),
                            step.outputByteCount(),
                            mappings.get(index)));
        }
        EvidenceLocation leaf =
                ProviderProjection.mapPreparedImageRange(view.imageByteOffset(), view.objectByteSize(), mappings);
        if (leaf == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "provenance");
        ViewProvenance provenance =
                new ViewProvenance.SingleSourcePath(
                        source, source, conversions, ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(view, leaf, provenance, source);
    }

    /** Returns the provenance of a prepared source when its image mapping is available. */
    private static java.util.Optional<ViewProvenance> preparedProvenance(
            SourceAttempt source, Arm64Image image) {
        ResourceOrigin origin = image.origin();
        if (origin.steps().isEmpty()) return java.util.Optional.empty();
        if (origin.steps().size() != origin.mappings().size())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "provenance");
        ArrayList<ViewProvenance.Conversion> conversions = new ArrayList<>(origin.steps().size());
        for (int index = 0; index < origin.steps().size(); index++) {
            ArtifactConversionStep step = origin.steps().get(index);
            conversions.add(
                    new ViewProvenance.Conversion(
                            step.operation(),
                            step.inputOffset(),
                            step.inputLength(),
                            step.outputFormat(),
                            step.outputByteCount(),
                            origin.mappings().get(index)));
        }
        return java.util.Optional.of(
                new ViewProvenance.SingleSourcePath(
                        source, source, conversions, ViewTerminal.completed()));
    }

    /** Records the unchecked cast constraints used by the following generic projection code. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static FactEntry<?> unsupportedPreparedEntry(FactQuery<?> query) {
        FactResult<?> result =
                new FactResult<>(
                        FactState.UNSUPPORTED, false, List.of(), List.of(), List.of(), List.of());
        return new FactEntry(query, result);
    }

    /** Creates a rejected outcome for an unsupported static-data query. */
    private static ExtractionOutcome.Rejected<ProviderFactReport> staticDataRejected(
            String detail) {
        return new ExtractionOutcome.Rejected<>(
                RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    /**
     * Reprojects only supplied observations to the caller's requested fact and verification
     * semantics. This method does not invoke providers or infer observations absent from the input
     * reports.
     *
     * @param request requested facts and verification policies
     * @param reports provider reports to combine, each from the same producer build
     * @return completed combined report, or a rejected, failed, or cancelled terminal outcome
     */
    public static ExtractionOutcome<CombinedFactReport> merge(
            AnalysisRequest request, List<? extends FactReport> reports) {
        try {
            if (request == null || reports == null) return rejected("request.invalid");
            checkMergeInterrupted();
            List<FactReport> snapshot = List.copyOf(reports);
            IdentityHashMap<FactReport, Boolean> seen = new IdentityHashMap<>();
            ExtractorBuildIdentity producer =
                    snapshot.isEmpty()
                            ? io.github.nickji2019.kernelsymbolextractor.internal.identity
                                    .BuildIdentityProvider.INSTANCE
                                    .current(KernelExtractors.class.getClassLoader())
                            : snapshot.get(0).producer();
            for (FactReport report : snapshot) {
                if (seen.put(report, true) != null) return rejected("report.duplicate");
                if (!producer.equals(report.producer())) return rejected("producer.mismatch");
            }
            return new ExtractionOutcome.Completed<>(
                    FactTargetProjection.project(request, producer, snapshot));
        } catch (FactTargetProjection.VerificationUnavailable unavailable) {
            return rejected("merge.verification_unavailable");
        } catch (java.util.concurrent.CancellationException cancelled) {
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (ModelConstructionException | NullPointerException invalid) {
            return rejected("report.invalid");
        } catch (RuntimeException failure) {
            return failed("projection.failed");
        }
    }

    /** Creates a rejected outcome for the combined fact report. */
    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(
                RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    /** Creates a failed outcome for the combined fact report. */
    private static ExtractionOutcome.Failed<CombinedFactReport> failed(String detail) {
        return new ExtractionOutcome.Failed<>(
                FailureStage.RECONCILIATION,
                new ExtractionFailure(
                        new StableCode("reconciliation.failed"), new StableCode(detail)));
    }
}
