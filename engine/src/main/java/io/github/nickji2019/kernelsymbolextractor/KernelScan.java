/*
 * Provides synchronous record delivery for direct BTF, symbol, and provider scans, adapting their
 * outcomes to the checked record protocol.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore;

import java.util.List;

import static io.github.nickji2019.kernelsymbolextractor.RecordScan.*;

/** Synchronous record delivery for one direct provider call. */
public final class KernelScan {
    /** Prevents construction of this static utility class. */
    private KernelScan() {}

    /**
     * Same-version bridge for explicitly selected BTF container scans.
     *
     * @hidden
     * @param request analysis request specifying the facts to evaluate
     * @param source source input
     * @param kind source kind
     * @param target rule target
     * @param sink destination for streamed analysis records
     * @return BTF source scan outcome
     */
    @InternalEngineApi
    public static ExtractionOutcome<AnalysisSummary> scanBtfSourceInternal(
            AnalysisRequest request,
            KernelSource source,
            SourceKind kind,
            BtfTarget target,
            KernelRecordSink sink) {
        return scanBtfSource(
                request,
                source,
                kind,
                target,
                sink,
                LayoutTokenStore.Faults.NONE,
                LayoutTokenStore.Faults.NONE);
    }

    /**
     * Exercises a direct BTF artifact-source scan with injectable provider and validator faults for
     * contract tests.
     */
    static ExtractionOutcome<AnalysisSummary> scanBtfSourceForTest(
            AnalysisRequest request,
            KernelSource source,
            SourceKind kind,
            BtfTarget target,
            KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        return scanBtfSource(request, source, kind, target, sink, providerFaults, validatorFaults);
    }

    /**
     * Scans a BTF artifact source, validating the emitted record sequence and translating provider,
     * resource, and cleanup failures into an extraction outcome.
     */
    private static ExtractionOutcome<AnalysisSummary> scanBtfSource(
            AnalysisRequest request,
            KernelSource source,
            SourceKind kind,
            BtfTarget target,
            KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        if (request == null
                || source == null
                || kind == null
                || target == null
                || sink == null
                || (kind != SourceKind.SYSFS_BTF_VMLINUX
                        && kind != SourceKind.ANDROID_BOOT
                        && kind != SourceKind.ARM64_IMAGE
                        && kind != SourceKind.ELF_VMLINUX)) return rejected("request.invalid");
        if (request.queries().stream()
                .anyMatch(
                        query ->
                                !(query instanceof FactQuery.MemberOffset)
                                        && !(query instanceof FactQuery.TypeSize)
                                        && !(query instanceof FactQuery.EnumValue)
                                        && !(query instanceof FactQuery.StructLayout)))
            return rejected("btf.stream_scalar_only");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(request, sink, kind, validatorFaults);
        ExtractionOutcome<AnalysisSummary> result =
                failed(FailureStage.COORDINATION, "scan.provider_failed");
        try {
            ExtractionOutcome<AnalysisSummary> outcome =
                    EngineBridge.scanBtfSourceWithLayoutFaults(
                            request, source, kind, target, checked, providerFaults);
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary>
                    && checked.count() != 0)
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else result = outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            else if (invalid instanceof LayoutTokenStore.Problem problem)
                result =
                        failed(
                                problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                                problem.cleanup()
                                        ? "resource.cleanup_failed"
                                        : "resource.scratch_failed");
            else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
        if (checked.layoutProblem() != null && !cleanupFailure(result)) {
            LayoutTokenStore.Problem problem = checked.layoutProblem();
            result =
                    failed(
                            problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                            problem.cleanup()
                                    ? "resource.cleanup_failed"
                                    : "resource.scratch_failed");
        }
        try {
            checked.close();
        } catch (LayoutTokenStore.Problem cleanup) {
            return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
        }
        return result;
    }

    /** Direct scalar scan over an admitted prepared BTF resource. */
    static ExtractionOutcome<AnalysisSummary> scanPreparedBtf(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink) {
        return scanPreparedBtf(
                request,
                resource,
                sink,
                LayoutTokenStore.Faults.NONE,
                LayoutTokenStore.Faults.NONE);
    }

    /**
     * Exercises scanning an already prepared BTF resource with injectable provider and validator
     * faults for contract tests.
     */
    static ExtractionOutcome<AnalysisSummary> scanPreparedBtfForTest(
            AnalysisRequest request,
            KernelResource resource,
            KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        return scanPreparedBtf(request, resource, sink, providerFaults, validatorFaults);
    }

    /**
     * Scans an admitted BTF table or ARM64 image resource while holding a borrow, then validates
     * records and closes validation and resource state.
     */
    private static ExtractionOutcome<AnalysisSummary> scanPreparedBtf(
            AnalysisRequest request,
            KernelResource resource,
            KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        if (request == null || sink == null) return rejected("request.invalid");
        if (!(resource instanceof BtfTable) && !(resource instanceof Arm64Image))
            return rejected("btf.input_invalid");
        if (request.queries().stream()
                .anyMatch(
                        query ->
                                !(query instanceof FactQuery.MemberOffset)
                                        && !(query instanceof FactQuery.TypeSize)
                                        && !(query instanceof FactQuery.EnumValue)
                                        && !(query instanceof FactQuery.StructLayout)))
            return rejected("btf.stream_scalar_only");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked =
                new RecordProtocolSink(
                        request, sink, resource.origin().sourceKind(), validatorFaults);
        ExtractionOutcome<AnalysisSummary> result =
                failed(FailureStage.COORDINATION, "scan.provider_failed");
        PreparedResourcesAccess.CallBorrow borrow;
        try {
            borrow = PreparedResourcesAccess.borrow(List.of(resource));
        } catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(
                    RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(
                            new StableCode("input.invalid"), new StableCode("resource.closed")));
        } catch (RuntimeException invalid) {
            return rejected("btf.input_invalid");
        }
        try {
            result =
                    io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
                            .scanPreparedBtfWithLayoutFaults(
                                    request, resource, borrow, checked, providerFaults);
            if (result instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (result instanceof ExtractionOutcome.Rejected<AnalysisSummary>
                    && checked.count() != 0)
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
        } finally {
            LayoutTokenStore.Problem validatorProblem = checked.layoutProblem();
            RuntimeException cleanupException = null;
            try {
                checked.close();
            } catch (RuntimeException cleanup) {
                cleanupException = cleanup;
            } finally {
                try {
                    borrow.close();
                } catch (RuntimeException cleanup) {
                    if (cleanupException == null) cleanupException = cleanup;
                }
            }
            if (cleanupException != null
                    || validatorProblem != null && validatorProblem.cleanup()) {
                result = failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            } else if (validatorProblem != null
                    && !cleanupFailure(result)
                    && !(result instanceof ExtractionOutcome.Cancelled<?>)) {
                result = failed(FailureStage.RESOURCE, "resource.scratch_failed");
            }
        }
        return result;
    }

    /** Scans a legacy symbol input and forwards its records through protocol validation. */
    static ExtractionOutcome<AnalysisSummary> scanLegacySymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        if (input == null || selection == null || sink == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(sink);
        try {
            ExtractionOutcome<AnalysisSummary> outcome =
                    EngineBridge.scanSymbols(input, selection, checked);
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
    }

    /**
     * Direct synchronous Symbol scan over one caller-selected prepared resource.
     *
     * @param resource prepared kernel resource to inspect
     * @param selection selection criteria
     * @param sink destination for streamed analysis records
     * @return symbol scan outcome
     */
    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            KernelResource resource, SymbolSelection selection, KernelRecordSink sink) {
        return scanSymbols(resource, selection, sink, null, null);
    }

    /** Exercises prepared symbol scanning with a hook immediately before resource borrowing. */
    static ExtractionOutcome<AnalysisSummary> scanSymbolsForTest(
            KernelResource resource,
            SymbolSelection selection,
            KernelRecordSink sink,
            Runnable beforeBorrow) {
        return scanSymbols(resource, selection, sink, beforeBorrow, null);
    }

    /** Exercises prepared symbol scanning through a test-supplied scan implementation. */
    static ExtractionOutcome<AnalysisSummary> scanSymbolsForTest(
            KernelResource resource,
            SymbolSelection selection,
            KernelRecordSink sink,
            PreparedSymbolScanForTest scan) {
        return scanSymbols(resource, selection, sink, null, scan);
    }

    /**
     * Validates the prepared symbol input, borrows it for the scan, and reconciles provider records
     * with the resulting outcome.
     */
    private static ExtractionOutcome<AnalysisSummary> scanSymbols(
            KernelResource resource,
            SymbolSelection selection,
            KernelRecordSink sink,
            Runnable beforeBorrow,
            PreparedSymbolScanForTest testScan) {
        if (selection == null || sink == null) return rejected("request.invalid");
        if (resource == null
                || !(resource instanceof SymbolText
                        || resource instanceof ElfSymbolTable
                        || resource instanceof Arm64Image
                        || resource instanceof EmbeddedKallsymsTable))
            return rejected("symbol.input_invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked;
        try {
            checked = new RecordProtocolSink(sink);
            if (beforeBorrow != null) beforeBorrow.run();
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RESOURCE,
                    new ExtractionFailure(
                            new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        }
        PreparedResourcesAccess.CallBorrow borrow;
        try {
            borrow = PreparedResourcesAccess.borrow(List.of(resource));
        } catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(
                    RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(
                            new StableCode("input.invalid"), new StableCode("resource.closed")));
        } catch (IllegalArgumentException invalid) {
            return rejected("symbol.input_invalid");
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RESOURCE,
                    new ExtractionFailure(
                            new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        }
        try {
            ExtractionOutcome<AnalysisSummary> outcome =
                    testScan == null
                            ? EngineBridge.scanPreparedSymbols(resource, selection, checked, borrow)
                            : testScan.scan(resource, selection, checked, borrow);
            if (checked.protocolRejected())
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary>
                    && checked.count() != 0)
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            if (checked.protocolRejected())
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (checked.downstreamFailed())
                return failed(FailureStage.COORDINATION, "scan.sink_failed");
            return failed(FailureStage.COORDINATION, "scan.provider_failed");
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(
                    FailureStage.RESOURCE,
                    new ExtractionFailure(
                            new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        } finally {
            borrow.close();
        }
    }

    /**
     * Scans through a provider call, forwarding streaming records directly or emitting a checked
     * record sequence from an eager report.
     *
     * @param <I> input type accepted by the provider call
     * @param request analysis request specifying the facts to evaluate
     * @param call provider call
     * @param sink destination for streamed analysis records
     * @return streaming analysis outcome
     */
    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        return RecordScan.scan(request, call, sink);
    }

    /**
     * Test seam for scanning a borrowed prepared symbol resource through the checked record sink.
     */
    @FunctionalInterface
    interface PreparedSymbolScanForTest {
        /**
         * Runs the prepared symbol scan with its already acquired resource borrow and
         * protocol-checked sink.
         */
        ExtractionOutcome<AnalysisSummary> scan(
                KernelResource resource,
                SymbolSelection selection,
                RecordProtocolSink checked,
                PreparedResourcesAccess.CallBorrow borrow);
    }

}
