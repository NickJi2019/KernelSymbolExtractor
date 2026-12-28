/*
 * Provides configured extraction, provider adapters, and projection from provider reports to
 * typed facts.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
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
import io.github.nickji2019.kernelsymbolextractor.internal.reconcile.FactTargetProjection;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionResourceScope;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;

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
            new KernelStreamingProvider<>() {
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
                    return KernelExtractors.supports(kind(), query)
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
                        return direct(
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
                    return KernelExtractors.supports(kind(), query, resource)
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
                        return direct(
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
     * distinct source object is prepared once; ownership of its acquired resources remains with
     * this method until the final report or exception is produced.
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
        Invocation invocation = invocation(sources, options, queries);
        return invocation.execution.runSync(() -> extractOwned(rules, invocation));
    }

    static ExtractionTask extractAsyncConfigured(CodeRuleSet rules, List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        Invocation invocation = invocation(sources, options, queries);
        return invocation.execution.start(() -> extractOwned(rules, invocation));
    }

    private record Invocation(ExtractionExecution execution, List<FactQuery<?>> queries) {}

    private static Invocation invocation(List<? extends KernelSource> sources,
            ExtractionOptions options, FactQuery<?>... queries) {
        ModelSupport.require(options, "options");
        if (sources == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "sources");
        if (queries == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "queries");
        if (sources.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "sources");
        if (queries.length == 0)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
        ArrayList<KernelSource> rootSnapshot = new ArrayList<>(sources.size());
        for (Object source : sources) {
            if (!(source instanceof KernelSource typed))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_ELEMENT, "source");
            rootSnapshot.add(typed);
        }
        ArrayList<FactQuery<?>> querySnapshot = new ArrayList<>(queries.length);
        for (Object query : queries) {
            if (!(query instanceof FactQuery<?> typed))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_ELEMENT, "query");
            if (!querySnapshot.contains(typed)) querySnapshot.add(typed);
        }
        if (querySnapshot.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "queries");
        if (Thread.currentThread().isInterrupted())
            throw new KernelExtractionCancelledException(
                    KernelExtractionPhase.PREPARATION, CancellationReason.CALLER_REQUEST);

        return new Invocation(new ExtractionExecution(rootSnapshot, options), List.copyOf(querySnapshot));
    }

    private static RuntimeException preparationFailure(PreparationOutcome prepared) {
        if (prepared instanceof PreparationOutcome.Rejected rejected)
            return new KernelExtractionException(KernelExtractionPhase.PREPARATION,
                    KernelExtractionTerminalKind.REJECTED, rejected.failure().code().value(),
                    rejected.failure().detailCode().value(), rejected.stage().name(), null);
        if (prepared instanceof PreparationOutcome.Failed failed)
            return new KernelExtractionException(failed.stage() == FailureStage.CLEANUP
                    ? KernelExtractionPhase.CLEANUP : KernelExtractionPhase.PREPARATION,
                    KernelExtractionTerminalKind.FAILED, failed.failure().code().value(),
                    failed.failure().detailCode().value(), failed.stage().name(), null);
        return new KernelExtractionCancelledException(KernelExtractionPhase.PREPARATION,
                ((PreparationOutcome.Cancelled) prepared).reason());
    }

    private static CombinedFactReport extractOwned(CodeRuleSet rules, Invocation invocation) {
        ExtractionExecution execution = invocation.execution;
        List<KernelSource> rootSnapshot = execution.roots();
        List<FactQuery<?>> querySnapshot = invocation.queries;
        CombinedFactReport report = null;
        RuntimeException terminal = null;
        ExtractionResourceScope scope = new ExtractionResourceScope();
        try {
          try {
            AnalysisRequest request = new AnalysisRequest(querySnapshot);
            ArrayList<KernelResource> resources = new ArrayList<>();
            ArrayList<ResourceAttempt> emptyRootAttempts = new ArrayList<>();
            PreparationOutcome[] preparedSlots = new PreparationOutcome[rootSnapshot.size()];
            List<Integer> rootIndices = new ArrayList<>();
            for (int i = 0; i < rootSnapshot.size(); i++) rootIndices.add(i);
            try {
                execution.map(rootIndices, i -> KernelSourceAccess.identity(rootSnapshot.get(i)), i -> {
                    execution.preparing(i);
                    PreparationOutcome prepared = KernelResources.prepare(rootSnapshot.get(i));
                    preparedSlots[i] = prepared;
                    if (prepared instanceof PreparationOutcome.Ready ready) {
                        execution.prepared(i, ready.resources());
                    } else {
                        throw preparationFailure(prepared);
                    }
                    return prepared;
                });
            } finally {
                // map has joined all producers, including those interrupted after producing Ready.
                Throwable registrationFailure = null;
                for (PreparationOutcome prepared : preparedSlots) {
                    if (prepared instanceof PreparationOutcome.Ready ready) {
                        try { scope.own(ready.resources()); }
                        catch (RuntimeException | Error failure) {
                            // own closes a rejected owner; continue transferring every remaining slot.
                            if (registrationFailure == null) registrationFailure = failure;
                            else if (failure != registrationFailure) registrationFailure.addSuppressed(failure);
                        }
                    }
                }
                if (registrationFailure instanceof Error fatal) throw fatal;
                if (registrationFailure instanceof RuntimeException failed) throw failed;
            }
            for (PreparationOutcome prepared : preparedSlots) {
                PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources();
                resources.addAll(owner.resources());
                if (owner.resources().isEmpty()) emptyRootAttempts.addAll(owner.attempts());
            }
            if (terminal == null) {
                ExtractionOutcome<CombinedFactReport> analyzed =
                        new KernelAnalyzer(rules)
                                .analyzePrepared(
                                        request,
                                        resources,
                                        java.util.Map.of(),
                                        java.util.Map.of(),
                                        List.of(),
                                        emptyRootAttempts, execution);
                if (analyzed instanceof ExtractionOutcome.Completed<CombinedFactReport> completed) {
                    report = completed.report();
                    execution.merged();
                } else if (analyzed
                        instanceof ExtractionOutcome.Rejected<CombinedFactReport> rejected) {
                    terminal =
                            new KernelExtractionException(
                                    KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.REJECTED,
                                    rejected.failure().code().value(),
                                    rejected.failure().detailCode().value(),
                                    rejected.stage().name(),
                                    null);
                } else if (analyzed
                        instanceof ExtractionOutcome.Failed<CombinedFactReport> failed) {
                    terminal =
                            new KernelExtractionException(
                                    failed.stage() == FailureStage.CLEANUP
                                            ? KernelExtractionPhase.CLEANUP
                                            : KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.FAILED,
                                    failed.failure().code().value(),
                                    failed.failure().detailCode().value(),
                                    failed.stage().name(),
                                    null);
                } else if (analyzed
                        instanceof ExtractionOutcome.Cancelled<CombinedFactReport> cancelled) {
                    terminal =
                            new KernelExtractionCancelledException(
                                    KernelExtractionPhase.ANALYSIS, cancelled.reason());
                }
            }
          } finally {
            execution.beginCleaning();
            scope.close();
          }
        } catch (Error fatal) {
            for (Throwable cleanup : scope.closeFailures())
                if (cleanup != fatal) fatal.addSuppressed(cleanup);
            throw fatal;
        } catch (RuntimeException failure) {
            terminal =
                    failure instanceof KernelExtractionException
                                    || failure instanceof KernelExtractionCancelledException
                            ? failure
                            : new KernelExtractionException(
                                    KernelExtractionPhase.ANALYSIS,
                                    KernelExtractionTerminalKind.FAILED,
                                    "analysis.failed",
                                    "analysis.unexpected_failure",
                                    FailureStage.COORDINATION.name(),
                                    failure);
        }
        // Resource cleanup has completed before either report or hard terminal is exposed.
        // Scope cleanup records all owner failures so cleanup retains the library's established
        // cleanup-priority behavior instead of JLS body-exception priority.
        if (!scope.closeFailures().isEmpty()) {
            Throwable first = scope.closeFailures().get(0);
            KernelExtractionException cleanup =
                    new KernelExtractionException(
                            KernelExtractionPhase.CLEANUP,
                            KernelExtractionTerminalKind.FAILED,
                            "cleanup.failed",
                            "resource.cleanup_failed",
                            FailureStage.CLEANUP.name(),
                            first);
            for (int index = 1; index < scope.closeFailures().size(); index++)
                cleanup.addSuppressed(scope.closeFailures().get(index));
            if (terminal != null) cleanup.addSuppressed(terminal);
            throw cleanup;
        }
        if (terminal != null) throw terminal;
        return report;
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
            return direct(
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
                return KernelExtractors.supports(kind(), query)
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
                        return direct(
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
                    return direct(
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
                return KernelScan.scanEagerBtf(request, input, sink);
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
                return KernelExtractors.supports(kind(), query) && input != null;
            }

            /** Extracts typed facts from the supplied symbol input. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                return direct(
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
                return KernelExtractors.supports(kind(), query) && input != null;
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
                        ? direct(request, outcome, withFacts.dependencies(), input)
                        : direct(request, outcome, null, input);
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
                        supporting(layout, dependencies.result(layout)),
                        supporting(symbol, dependencies.result(symbol)));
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
                            policySatisfied(query, List.of(evidence)),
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
                mapPreparedImageRange(view.imageByteOffset(), view.objectByteSize(), mappings);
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

    /**
     * Maps an image byte range through coordinate mappings, returning no location when it cannot be
     * represented.
     */
    private static EvidenceLocation mapPreparedImageRange(
            UInt64 imageOffset, UInt64 length, List<CoordinateMapping> mappings) {
        java.math.BigInteger offset = new java.math.BigInteger(imageOffset.toUnsignedString());
        java.math.BigInteger size = new java.math.BigInteger(length.toUnsignedString());
        for (int index = mappings.size() - 1; index >= 0; index--) {
            CoordinateMapping mapping = mappings.get(index);
            if (mapping instanceof CoordinateMapping.Exact exact) {
                java.math.BigInteger output =
                        new java.math.BigInteger(exact.outputOffset().toUnsignedString());
                java.math.BigInteger limit =
                        output.add(new java.math.BigInteger(exact.length().toUnsignedString()));
                if (offset.compareTo(output) < 0 || offset.add(size).compareTo(limit) > 0)
                    return null;
                offset =
                        new java.math.BigInteger(exact.inputOffset().toUnsignedString())
                                .add(offset.subtract(output));
            } else if (mapping instanceof CoordinateMapping.ContainerRangeOnly container) {
                offset = new java.math.BigInteger(container.inputOffset().toUnsignedString());
                size = new java.math.BigInteger(container.inputLength().toUnsignedString());
            }
            if (offset.add(size).bitLength() > 64) return null;
        }
        return new EvidenceLocation.ArtifactByteRange(
                UInt64.fromBits(offset.longValue()), UInt64.fromBits(size.longValue()));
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

    /** Reports whether a provider kind supports the requested fact query. */
    private static boolean supports(ProviderKind kind, FactQuery<?> query) {
        if (query == null || !query.providers().allows(kind)) return false;
        return switch (kind) {
            case ARM64_DISASSEMBLY ->
                    false; // Code observations are collected by the configured coordinator.
            case BTF ->
                    query.factKind() == FactKind.MEMBER_OFFSET
                            || query.factKind() == FactKind.TYPE_SIZE
                            || query.factKind() == FactKind.STRUCT_LAYOUT
                            || query.factKind() == FactKind.ENUM_VALUE;
            case SYMBOL ->
                    query.factKind() == FactKind.SYMBOL_LOOKUP
                            || query.factKind() == FactKind.SYMBOL_NEIGHBOR;
            case STATIC_DATA -> query.factKind() == FactKind.INITIALIZED_OBJECT;
            case DEVICE_TREE ->
                    query.factKind() == FactKind.DEVICE_TREE_NODE
                            || query.factKind() == FactKind.DEVICE_TREE_PROPERTY
                            || query.factKind() == FactKind.DEVICE_TREE_COMPATIBLE
                            || query.factKind() == FactKind.DEVICE_TREE_MEMORY
                            || query.factKind() == FactKind.DEVICE_TREE_RESERVED_MEMORY;
            case PHYSICAL_LAYOUT ->
                    query.factKind() == FactKind.PHYSICAL_REGION
                            || query.factKind() == FactKind.KERNEL_PHYSICAL_LOAD
                            || query.factKind() == FactKind.KERNEL_PHYSICAL_OFFSET;
        };
    }

    /** Reports whether a provider kind supports this query for the concrete input type. */
    private static boolean supports(ProviderKind kind, FactQuery<?> query, Object input) {
        if (!supports(kind, query)) return false;
        if (kind != ProviderKind.SYMBOL) return input != null;
        AddressSpace requested =
                query instanceof FactQuery.SymbolLookup lookup
                        ? lookup.addressSpace()
                        : query instanceof FactQuery.SymbolNeighbor neighbor
                                ? neighbor.addressSpace()
                                : null;
        if (requested == null || input == null) return false;
        if (input instanceof SymbolInput.SystemMap)
            return requested == AddressSpace.STATIC_VIRTUAL
                    || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.ProcKallsyms)
            return requested == AddressSpace.RUNTIME_VIRTUAL
                    || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.KallsymsText text)
            return requested == text.declaredSpace() || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof KernelResource resource) {
            if (!query.scope().equals(FactScope.kernelImage())) return false;
            AddressSpace nativeSpace =
                    resource instanceof SymbolText text
                            ? text.addressSpace()
                            : AddressSpace.STATIC_VIRTUAL;
            return requested == nativeSpace || requested == AddressSpace.TEXT_RELATIVE;
        }
        return requested == AddressSpace.STATIC_VIRTUAL || requested == AddressSpace.TEXT_RELATIVE;
    }

    /** Assembles an observation batch from a provider report and its dependency report. */
    private static ObservationBatch assemble(
            AnalysisRequest request, ProviderReport report, FactReport dependencies, Object input) {
        if (request == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "request");
        ProviderAttempt providerAttempt =
                new ProviderAttempt(
                        report.kind(),
                        report.terminal(),
                        report.reasonCode(),
                        report.producer(),
                        report.diagnostics());
        java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw =
                new java.util.IdentityHashMap<>();
        java.util.IdentityHashMap<SourceReport, KernelResource> resourceByRaw =
                new java.util.IdentityHashMap<>();
        java.util.ArrayList<SourceAttempt> sources = new java.util.ArrayList<>();
        List<KernelResource> resourceInputs = resourceInputs(input);
        for (int rawIndex = 0; rawIndex < report.sources().size(); rawIndex++) {
            SourceReport raw = report.sources().get(rawIndex);
            if (rawIndex < resourceInputs.size())
                resourceByRaw.put(raw, resourceInputs.get(rawIndex));
            java.util.LinkedHashSet<FactScope> scopes = new java.util.LinkedHashSet<>();
            for (FactQuery<?> query : request.queries())
                if (supports(report.kind(), query, input)) scopes.add(query.scope());
            if (scopes.isEmpty()
                    && !request.queries().isEmpty()
                    && !(input instanceof KernelResource && report.kind() == ProviderKind.SYMBOL))
                scopes.add(request.queries().get(0).scope());
            else if (scopes.isEmpty() && !request.queries().isEmpty())
                scopes.add(FactScope.kernelImage());
            java.util.LinkedHashMap<FactScope, SourceAttempt> scoped =
                    new java.util.LinkedHashMap<>();
            for (FactScope scope : scopes) {
                SourceAttempt source =
                        new SourceAttempt(
                                scope,
                                raw.sourceKind(),
                                raw.detectedFormat(),
                                raw.state(),
                                raw.reasonCode(),
                                raw.sourceByteCount(),
                                providerAttempt);
                scoped.put(scope, source);
                sources.add(source);
            }
            byRaw.put(raw, scoped);
        }
        java.util.ArrayList<FactEntry<?>> entries = new java.util.ArrayList<>();
        for (int index = 0; index < request.queries().size(); index++)
            entries.add(
                    projectQuery(
                            request.queries().get(index),
                            AnalysisRequestAdapter.legacyHandle(index),
                            report,
                            providerAttempt,
                            byRaw,
                            resourceByRaw,
                            dependencies,
                            input));
        return new ObservationBatch(
                request,
                report.producer(),
                report.kind(),
                entries,
                List.of(providerAttempt),
                sources);
    }

    /** Returns the kernel resources represented by a provider input. */
    private static List<KernelResource> resourceInputs(Object input) {
        if (input instanceof KernelResource resource) return List.of(resource);
        if (input instanceof List<?> list
                && list.stream().allMatch(KernelResource.class::isInstance)) {
            java.util.ArrayList<KernelResource> resources = new java.util.ArrayList<>(list.size());
            for (Object value : list) resources.add((KernelResource) value);
            return List.copyOf(resources);
        }
        return List.of();
    }

    /**
     * Projects one analyzer observation into a typed fact entry, binding its evidence and
     * provenance.
     */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactEntry<T> projectQuery(
            FactQuery<?> untyped,
            String factKey,
            ProviderReport report,
            ProviderAttempt providerAttempt,
            java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw,
            java.util.IdentityHashMap<SourceReport, KernelResource> resourceByRaw,
            FactReport dependencies,
            Object input) {
        FactQuery<T> query = (FactQuery<T>) untyped;
        if (!query.providers().allows(report.kind()))
            return new FactEntry<>(
                    query,
                    new FactResult<>(
                            FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
        var request = AnalysisRequestAdapter.toLegacy(AnalysisRequest.of(query));
        ProbeSpec probe = request.facts().get(0).probes().get(0);
        boolean applicable =
                supports(report.kind(), query, input)
                        && ProviderProbeCatalog.accepts(report.kind(), probe)
                        && report.sources().stream()
                                .noneMatch(source -> source.state() == SourceState.REDACTED);
        java.util.LinkedHashMap<T, java.util.List<FactEvidence>> groups =
                new java.util.LinkedHashMap<>();
        java.util.ArrayList<RecoveredCandidate<T>> recovered = new java.util.ArrayList<>();
        boolean partialEvidence = false;
        java.util.ArrayList<FactAttempt> attempts = new java.util.ArrayList<>();
        java.util.LinkedHashSet<io.github.nickji2019.kernelsymbolextractor.api.id.StableCode>
                diagnostics = new java.util.LinkedHashSet<>();
        report.diagnostics().stream()
                .map(ExtractionDiagnostic::detailCode)
                .forEach(diagnostics::add);
        boolean complete = applicable && report.terminal() == ProviderTerminalState.COMPLETED;
        boolean failed = applicable && report.terminal() == ProviderTerminalState.FAILED;
        if (applicable) {
            for (SourceReport raw : report.sources()) {
                SourceAttempt source = byRaw.get(raw).get(query.scope());
                List<ProviderObservation> matched =
                        raw.observations().stream()
                                .filter(
                                        item ->
                                                item.factKey().equals(factKey)
                                                        && item.probe().equals(probe))
                                .collect(Collectors.toList());
                FactAttempt.State state;
                io.github.nickji2019.kernelsymbolextractor.api.id.StableCode reason =
                        raw.reasonCode();
                if (!matched.isEmpty()
                        && matched.stream()
                                .allMatch(
                                        item ->
                                                item instanceof ProviderObservation.Candidate
                                                        || item
                                                                instanceof
                                                                ProviderObservation
                                                                        .RecoveryCandidate)) {
                    state = FactAttempt.State.CANDIDATE;
                    reason =
                            new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                    "none");
                    for (ProviderObservation observation : matched) {
                        FactValue candidateValue;
                        EvidenceLocation candidateLocation;
                        List<SupportObservation> supports;
                        RecoveryStatus recoveryStatus = null;
                        DamageObservation recoveryDamage = null;
                        if (observation instanceof ProviderObservation.Candidate candidate) {
                            candidateValue = candidate.value();
                            candidateLocation = candidate.location();
                            supports = candidate.supports();
                        } else {
                            ProviderObservation.RecoveryCandidate candidate =
                                    (ProviderObservation.RecoveryCandidate) observation;
                            candidateValue = candidate.value();
                            candidateLocation = candidate.location();
                            supports = List.of();
                            recoveryStatus = candidate.status();
                            recoveryDamage = candidate.damage();
                        }
                        if (query.valueClass().isInstance(candidateValue)) {
                            T value = query.valueClass().cast(candidateValue);
                            List<SupportObservation> boundSupports =
                                    bindSupports(supports, raw, source, resourceByRaw.get(raw));
                            EvidenceLocation location =
                                    bindLocation(
                                            candidateLocation, raw, source, resourceByRaw.get(raw));
                            if (recoveryStatus == null) {
                                groups.computeIfAbsent(
                                                value, ignored -> new java.util.ArrayList<>())
                                        .add(
                                                new CandidateEvidence(
                                                        query.factKind(),
                                                        EvidenceMethod.forQuery(
                                                                report.kind(), query),
                                                        source,
                                                        location,
                                                        boundSupports));
                            } else {
                                RecoveryEvidence evidence =
                                        new RecoveryEvidence(
                                                EvidenceMethod.forQuery(ProviderKind.BTF, query),
                                                source,
                                                location,
                                                recoveryStatus);
                                recovered.add(
                                        new RecoveredCandidate<>(
                                                query,
                                                value,
                                                evidence,
                                                bindDamage(
                                                        recoveryDamage,
                                                        raw,
                                                        source,
                                                        resourceByRaw.get(raw))));
                                if (recoveryStatus == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE)
                                    groups.computeIfAbsent(
                                                    value, ignored -> new java.util.ArrayList<>())
                                            .add(evidence);
                                else partialEvidence = true;
                            }
                        } else
                            diagnostics.add(
                                    new io.github.nickji2019.kernelsymbolextractor.api.id
                                            .StableCode("fact.type_mismatch"));
                    }
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Miss miss) {
                    state = FactAttempt.State.MISS;
                    reason = miss.reason();
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Unavailable unavailable) {
                    state = FactAttempt.State.UNAVAILABLE;
                    reason = unavailable.reason();
                    complete = false;
                    partialEvidence |=
                            raw.state() == SourceState.PARTIAL
                                    || raw.state() == SourceState.BTF_CORRUPT
                                            && !raw.damageObservations().isEmpty();
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Failed failure) {
                    state = FactAttempt.State.FAILED;
                    reason = failure.reason();
                    complete = false;
                    failed = true;
                } else {
                    state =
                            raw.state() == SourceState.READY
                                    ? FactAttempt.State.FAILED
                                    : FactAttempt.State.UNAVAILABLE;
                    partialEvidence |=
                            raw.state() == SourceState.PARTIAL
                                    || raw.state() == SourceState.BTF_CORRUPT
                                            && !raw.damageObservations().isEmpty();
                    complete = false;
                    failed |= state == FactAttempt.State.FAILED;
                }
                attempts.add(new FactAttempt.FromSource(query, source, state, reason));
            }
            if (report.sources().isEmpty() && failed)
                attempts.add(
                        new FactAttempt.FromProvider(
                                query,
                                providerAttempt,
                                FactAttempt.State.FAILED,
                                report.reasonCode()));
        }
        boolean authoritative =
                groups.values().stream()
                        .flatMap(List::stream)
                        .anyMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY);
        if (authoritative) {
            groups.values()
                    .forEach(
                            evidence ->
                                    evidence.removeIf(
                                            item ->
                                                    !(item instanceof CandidateEvidence)
                                                            || item.source().state()
                                                                    != SourceState.READY));
            groups.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        } else if (partialEvidence) groups.clear();
        boolean promotedRecovery =
                groups.values().stream()
                        .flatMap(List::stream)
                        .anyMatch(RecoveryEvidence.class::isInstance);
        java.util.ArrayList<ValueCandidate<T>> candidates = new java.util.ArrayList<>();
        for (var group : groups.entrySet()) {
            List<FactEvidence> evidence = List.copyOf(group.getValue());
            candidates.add(
                    new ValueCandidate<>(
                            group.getKey(),
                            evidenceLevel(evidence),
                            policySatisfied(query, evidence),
                            evidence));
        }
        boolean isolatedBtfFailure =
                authoritative
                        && report.kind() == ProviderKind.BTF
                        && report.terminal() == ProviderTerminalState.COMPLETED;
        FactState state =
                !diagnostics.isEmpty()
                        ? FactState.INVALID
                        : failed && !isolatedBtfFailure
                                ? FactState.FAILED
                                : partialEvidence && !authoritative
                                        ? FactState.PARTIAL
                                        : candidates.size() > 1
                                                ? FactState.CONFLICT
                                                : candidates.size() == 1
                                                        ? FactState.VALUE
                                                        : !applicable
                                                                ? FactState.UNSUPPORTED
                                                                : FactState.NO_CANDIDATE;
        List<SupportingFact<?>> supporting = List.of();
        if (query instanceof FactQuery.InitializedObject object && dependencies != null) {
            FactQuery.StructLayout layout =
                    FactQuery.structLayout(
                            object.scope(), object.typeName(), object.verification());
            FactQuery.SymbolLookup symbol =
                    FactQuery.symbol(
                            object.scope(),
                            object.symbolName(),
                            AddressSpace.TEXT_RELATIVE,
                            object.verification());
            supporting =
                    List.of(
                            supporting(layout, dependencies.result(layout)),
                            supporting(symbol, dependencies.result(symbol)));
            if (supporting.stream().anyMatch(item -> item.result().state() == FactState.INVALID))
                state = FactState.INVALID;
            else if (supporting.stream()
                    .anyMatch(item -> item.result().state() == FactState.FAILED))
                state = FactState.FAILED;
            else if (supporting.stream()
                    .anyMatch(item -> item.result().state() == FactState.CONFLICT)) {
                state = FactState.CONFLICT;
                candidates.clear();
            }
            if (state == FactState.INVALID
                    || state == FactState.FAILED
                    || state == FactState.CONFLICT) complete = false;
        }
        return new FactEntry<>(
                query,
                new FactResult<>(
                        state,
                        (authoritative || promotedRecovery || complete)
                                && state != FactState.INVALID
                                && state != FactState.FAILED
                                && state != FactState.PARTIAL,
                        candidates,
                        attempts,
                        List.copyOf(diagnostics),
                        supporting,
                        recovered));
    }

    /** Binds a damage observation to its source attempt and resource coordinates. */
    private static DamageObservation bindDamage(
            DamageObservation damage,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        return new DamageObservation(
                damage.reason(),
                bindDamageRanges(damage.checkedRanges(), raw, source, resource),
                bindDamageRanges(damage.unknownRanges(), raw, source, resource));
    }

    /** Binds each damage range to the source and resource coordinates. */
    private static List<DamageRange> bindDamageRanges(
            List<DamageRange> ranges,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        return ranges.stream()
                .map(
                        range ->
                                new DamageRange(
                                        range.logicalRange(),
                                        bindLocation(
                                                range.sourceLocation(), raw, source, resource)))
                .collect(Collectors.toList());
    }

    /** Maps a provider location to the corresponding public source location. */
    private static EvidenceLocation bindLocation(
            EvidenceLocation location,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        if (!(location instanceof EvidenceLocation.ArtifactByteRange viewRange)) return location;
        if (resource instanceof SymbolText) return location;
        if ((raw.sourceKind() == SourceKind.ARM64_IMAGE
                        || raw.sourceKind() == SourceKind.ANDROID_BOOT)
                && raw.conversionSteps().stream()
                        .anyMatch(
                                step ->
                                        step.operation()
                                                == ArtifactConversionOperation.IMAGE_BTF_SLICE))
            return bindImageBtfLocation(viewRange, raw, source);
        java.util.ArrayList<ViewProvenance.Conversion> steps = new java.util.ArrayList<>();
        EvidenceLocation leafLocation = viewRange;
        if (resource != null) {
            ResourceOrigin origin = resource.origin();
            List<ArtifactConversionStep> conversions = origin.steps();
            List<CoordinateMapping> mappings = origin.mappings();
            if (resource instanceof ElfSymbolTable
                    && !mappings.isEmpty()
                    && mappings.get(0) instanceof CoordinateMapping.Exact exact) {
                java.math.BigInteger rootOffset =
                        new java.math.BigInteger(exact.inputOffset().toUnsignedString())
                                .add(
                                        new java.math.BigInteger(
                                                viewRange.offset().toUnsignedString()));
                if (rootOffset.bitLength() > 64)
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "location");
                leafLocation =
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(rootOffset.longValue()), viewRange.length());
            }
            for (int index = 0; index < conversions.size(); index++) {
                ArtifactConversionStep step = conversions.get(index);
                CoordinateMapping mapping = mappings.get(index);
                steps.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                step.inputLength(),
                                step.outputFormat(),
                                step.outputByteCount(),
                                mapping));
            }
            if (raw.conversionSteps().size() > conversions.size()) {
                for (int index = conversions.size();
                        index < raw.conversionSteps().size();
                        index++) {
                    ArtifactConversionStep step = raw.conversionSteps().get(index);
                    CoordinateMapping mapping =
                            new CoordinateMapping.Exact(
                                    step.inputOffset(), UInt64.fromBits(0), step.outputByteCount());
                    steps.add(
                            new ViewProvenance.Conversion(
                                    step.operation(),
                                    step.inputOffset(),
                                    step.inputLength(),
                                    step.outputFormat(),
                                    step.outputByteCount(),
                                    mapping));
                }
            }
        } else if (!raw.conversionSteps().isEmpty()) {
            for (ArtifactConversionStep step : raw.conversionSteps()) {
                CoordinateMapping mapping;
                if (step.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS
                        || step.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS) {
                    mapping =
                            new CoordinateMapping.ContainerRangeOnly(
                                    step.inputOffset(), step.inputLength());
                } else {
                    mapping =
                            new CoordinateMapping.Exact(
                                    step.inputOffset(), UInt64.fromBits(0), step.inputLength());
                }
                steps.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                step.inputLength(),
                                step.outputFormat(),
                                step.outputByteCount(),
                                mapping));
            }
        } else return location;
        ViewProvenance provenance =
                new ViewProvenance.SingleSourcePath(
                        source, source, steps, ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(location, leafLocation, provenance, source);
    }

    /** Binds an image BTF record range to its artifact and view provenance. */
    private static EvidenceLocation bindImageBtfLocation(
            EvidenceLocation.ArtifactByteRange recordRange,
            SourceReport raw,
            SourceAttempt source) {
        List<ArtifactConversionStep> sourceSteps = raw.conversionSteps();
        if (sourceSteps.isEmpty()) throw invalidBtfLocation();
        int tableStepIndex = -1;
        for (int index = 0; index < sourceSteps.size(); index++)
            if (sourceSteps.get(index).operation() == ArtifactConversionOperation.IMAGE_BTF_SLICE)
                tableStepIndex = index;
        if (tableStepIndex < 0 || tableStepIndex != sourceSteps.size() - 1)
            throw invalidBtfLocation();
        ArtifactConversionStep tableStep = sourceSteps.get(tableStepIndex);
        java.math.BigInteger recordOffset =
                new java.math.BigInteger(recordRange.offset().toUnsignedString());
        java.math.BigInteger recordLength =
                new java.math.BigInteger(recordRange.length().toUnsignedString());
        java.math.BigInteger tableLength =
                new java.math.BigInteger(tableStep.outputByteCount().toUnsignedString());
        if (recordLength.signum() == 0 || recordOffset.add(recordLength).compareTo(tableLength) > 0)
            throw invalidBtfLocation();

        ArrayList<CoordinateMapping> mappings = new ArrayList<>(sourceSteps.size());
        ArrayList<ViewProvenance.Conversion> conversions = new ArrayList<>(sourceSteps.size());
        for (ArtifactConversionStep step : sourceSteps) {
            CoordinateMapping mapping;
            if (step.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS
                    || step.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS) {
                mapping =
                        new CoordinateMapping.ContainerRangeOnly(
                                step.inputOffset(), step.inputLength());
            } else {
                mapping =
                        new CoordinateMapping.Exact(
                                step.inputOffset(), UInt64.fromBits(0), step.inputLength());
            }
            mappings.add(mapping);
            conversions.add(
                    new ViewProvenance.Conversion(
                            step.operation(),
                            step.inputOffset(),
                            step.inputLength(),
                            step.outputFormat(),
                            step.outputByteCount(),
                            mapping));
        }
        EvidenceLocation mapped =
                mapPreparedImageRange(recordRange.offset(), recordRange.length(), mappings);
        if (!(mapped instanceof EvidenceLocation.ArtifactByteRange leaf))
            throw invalidBtfLocation();
        UInt64 rootBytes = source.sourceByteCount();
        if (rootBytes == null
                || new java.math.BigInteger(leaf.offset().toUnsignedString())
                                .add(new java.math.BigInteger(leaf.length().toUnsignedString()))
                                .compareTo(new java.math.BigInteger(rootBytes.toUnsignedString()))
                        > 0) throw invalidBtfLocation();
        ViewProvenance provenance =
                new ViewProvenance.SingleSourcePath(
                        source, source, conversions, ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(recordRange, leaf, provenance, source);
    }

    /** Creates the model-construction failure used for an invalid BTF location. */
    private static ModelConstructionException invalidBtfLocation() {
        return new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "location");
    }

    /** Binds supporting observations to the source attempt and resource. */
    private static List<SupportObservation> bindSupports(
            List<SupportObservation> supports,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        java.util.ArrayList<SupportObservation> result = new java.util.ArrayList<>(supports.size());
        for (SupportObservation item : supports) {
            java.util.Optional<SourceAttempt> bound =
                    item.source().isPresent() ? item.source() : java.util.Optional.of(source);
            EvidenceLocation location =
                    source.providerAttempt().kind() == ProviderKind.SYMBOL
                            ? bindLocation(item.location(), raw, source, resource)
                            : item.location();
            result.add(
                    new SupportObservation(
                            item.query(),
                            item.value(),
                            item.method(),
                            location,
                            bound,
                            bindSupports(item.supports(), raw, source, resource),
                            item.dependencyLink()));
        }
        return List.copyOf(result);
    }

    /** Wraps a supporting fact query and result in the typed report model. */
    @SuppressWarnings("unchecked")
    private static SupportingFact<?> supporting(FactQuery<?> query, FactResult<?> result) {
        return new SupportingFact<>((FactQuery<FactValue>) query, (FactResult<FactValue>) result);
    }

    /** Derives the verification level represented by the supplied evidence. */
    private static VerificationLevel evidenceLevel(List<? extends FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(
                evidence);
    }

    /** Checks whether evidence meets the verification policy declared by the query. */
    static boolean policySatisfied(FactQuery<?> query, List<? extends FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence
                .satisfies(query, evidence);
    }

    /** Maps a provider outcome directly to the typed provider-fact outcome. */
    private static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome) {
        return direct(request, outcome, null, null);
    }

    /** Projects an analyzer report outcome into typed provider facts. */
    static ExtractionOutcome<ProviderFactReport> projectAnalyzerReport(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        return direct(request, outcome, dependencies, input);
    }

    /** Projects an analyzer report outcome into its intermediate observation batch. */
    static ExtractionOutcome<ObservationBatch> projectAnalyzerObservations(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try {
                return new ExtractionOutcome.Completed<>(
                        assemble(request, completed.report(), dependencies, input));
            } catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RECONCILIATION,
                        new ExtractionFailure(
                                new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(
                ((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
    }

    /** Projects a provider outcome using the supplied dependencies and input context. */
    private static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try {
                ObservationBatch batch = assemble(request, completed.report(), dependencies, input);
                ProviderAttempt attempt = batch.attempts().get(0);
                return new ExtractionOutcome.Completed<>(
                        new ProviderFactReport(
                                request,
                                batch.producer(),
                                batch.kind(),
                                batch.entries(),
                                batch.sources(),
                                attempt));
            } catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RECONCILIATION,
                        new ExtractionFailure(
                                new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(
                ((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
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
