package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.EmbeddedKallsymsTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore;
import java.util.EnumMap;
import java.util.List;

/** Synchronous record delivery for one direct provider call. */
public final class KernelScan {
    private KernelScan() {}

    /**
     * Same-version bridge for explicitly selected BTF container scans.
     * @hidden
     */
    @InternalEngineApi
    public static ExtractionOutcome<AnalysisSummary> scanBtfSourceInternal(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink) {
        return scanBtfSource(request, source, kind, target, sink,
                LayoutTokenStore.Faults.NONE, LayoutTokenStore.Faults.NONE);
    }

    static ExtractionOutcome<AnalysisSummary> scanBtfSourceForTest(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink, LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        return scanBtfSource(request, source, kind, target, sink, providerFaults, validatorFaults);
    }

    private static ExtractionOutcome<AnalysisSummary> scanBtfSource(
            AnalysisRequest request, ArtifactSource source, SourceKind kind,
            BtfTarget target, KernelRecordSink sink, LayoutTokenStore.Faults providerFaults,
            LayoutTokenStore.Faults validatorFaults) {
        if (request == null || source == null || kind == null || target == null || sink == null
                || (kind != SourceKind.SYSFS_BTF_VMLINUX && kind != SourceKind.ANDROID_BOOT
                && kind != SourceKind.ARM64_IMAGE && kind != SourceKind.ELF_VMLINUX))
            return rejected("request.invalid");
        if (request.queries().stream().anyMatch(query -> !(query instanceof FactQuery.MemberOffset)
                && !(query instanceof FactQuery.TypeSize) && !(query instanceof FactQuery.EnumValue)
                && !(query instanceof FactQuery.StructLayout)))
            return rejected("btf.stream_scalar_only");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(request, sink, kind, validatorFaults);
        ExtractionOutcome<AnalysisSummary> result =
                failed(FailureStage.COORDINATION, "scan.provider_failed");
        try {
            ExtractionOutcome<AnalysisSummary> outcome =
                    EngineBridge.scanBtfSourceWithLayoutFaults(request, source, kind, target,
                            checked, providerFaults);
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary> && checked.count() != 0)
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else result = outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            else if (invalid instanceof LayoutTokenStore.Problem problem)
                result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                        problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
            else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
        if (checked.layoutProblem() != null && !cleanupFailure(result)) {
            LayoutTokenStore.Problem problem = checked.layoutProblem();
            result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                    problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
        }
        try { checked.close(); }
        catch (LayoutTokenStore.Problem cleanup) {
            return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
        }
        return result;
    }

    /** Direct scalar scan over an admitted prepared BTF resource. */
    static ExtractionOutcome<AnalysisSummary> scanPreparedBtf(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink) {
        return scanPreparedBtf(request, resource, sink,
                LayoutTokenStore.Faults.NONE, LayoutTokenStore.Faults.NONE);
    }

    static ExtractionOutcome<AnalysisSummary> scanPreparedBtfForTest(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults, LayoutTokenStore.Faults validatorFaults) {
        return scanPreparedBtf(request, resource, sink, providerFaults, validatorFaults);
    }

    private static ExtractionOutcome<AnalysisSummary> scanPreparedBtf(
            AnalysisRequest request, KernelResource resource, KernelRecordSink sink,
            LayoutTokenStore.Faults providerFaults, LayoutTokenStore.Faults validatorFaults) {
        if (request == null || sink == null)
            return rejected("request.invalid");
        if (!(resource instanceof BtfTable) && !(resource instanceof Arm64Image))
            return rejected("btf.input_invalid");
        if (request.queries().stream().anyMatch(query -> !(query instanceof FactQuery.MemberOffset)
                && !(query instanceof FactQuery.TypeSize) && !(query instanceof FactQuery.EnumValue)
                && !(query instanceof FactQuery.StructLayout)))
            return rejected("btf.stream_scalar_only");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(request, sink,
                resource.origin().sourceKind(), validatorFaults);
        ExtractionOutcome<AnalysisSummary> result =
                failed(FailureStage.COORDINATION, "scan.provider_failed");
        PreparedResourcesAccess.CallBorrow borrow;
        try {
            borrow = PreparedResourcesAccess.borrow(List.of(resource));
        } catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(new StableCode("input.invalid"),
                            new StableCode("resource.closed")));
        } catch (RuntimeException invalid) {
            return rejected("btf.input_invalid");
        }
        try {
            result = io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge
                    .scanPreparedBtfWithLayoutFaults(request, resource, borrow, checked, providerFaults);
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
                try { borrow.close(); }
                catch (RuntimeException cleanup) {
                    if (cleanupException == null) cleanupException = cleanup;
                }
            }
            if (cleanupException != null || validatorProblem != null && validatorProblem.cleanup()) {
                result = failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            } else if (validatorProblem != null && !cleanupFailure(result)
                    && !(result instanceof ExtractionOutcome.Cancelled<?>)) {
                result = failed(FailureStage.RESOURCE, "resource.scratch_failed");
            }
        }
        return result;
    }

    /**
     * Direct Code scan over one admitted prepared ARM64 Image resource.
     * @hidden
     */
    @InternalEngineApi
    public static ExtractionOutcome<CodeScanSummary> scanPreparedCode(Arm64Image image,
            UInt64 textImageOffset, CodeRange range, KernelRecordSink sink,
            Aarch64Decoder.Factory factory) {
        if (image == null || textImageOffset == null || range == null || sink == null || factory == null)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"), new StableCode("code.null")));
        if ((textImageOffset.toBits() & 3L) != 0L)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code.mapping_alignment")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(range, textImageOffset, sink);
        PreparedResourcesAccess.CallBorrow borrow;
        try { borrow = PreparedResourcesAccess.borrow(List.of(image)); }
        catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(new StableCode("input.invalid"),
                            new StableCode("resource.closed")));
        } catch (RuntimeException invalid) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code.input_invalid")));
        }
        ExtractionOutcome<CodeScanSummary> result =
                failed(FailureStage.COORDINATION, "scan.provider_failed");
        Error fatal = null;
        try {
            result = EngineBridge.scanPreparedCode(image, textImageOffset, range, factory, checked, borrow);
            if (!(result instanceof ExtractionOutcome.Cancelled<?>) && checked.protocolRejected())
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (!(result instanceof ExtractionOutcome.Cancelled<?>) && checked.downstreamFailed())
                result = failed(FailureStage.COORDINATION, "scan.sink_failed");
            else if (result instanceof ExtractionOutcome.Completed<CodeScanSummary> completed
                    && !checked.valid(completed.report()))
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
            else if (result instanceof ExtractionOutcome.Rejected<CodeScanSummary> && checked.count() != 0)
                result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
        } catch (Error failure) {
            fatal = failure;
            throw failure;
        } catch (RuntimeException invalid) {
            result = Thread.currentThread().isInterrupted()
                    ? new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST)
                    : failed(FailureStage.COORDINATION, "scan.provider_failed");
        } finally {
            RuntimeException protocolCleanup = null;
            RuntimeException borrowCleanup = null;
            try { checked.close(); }
            catch (RuntimeException invalid) { protocolCleanup = invalid; }
            try { borrow.close(); }
            catch (RuntimeException invalid) { borrowCleanup = invalid; }
            RuntimeException cleanup = borrowCleanup != null ? borrowCleanup : protocolCleanup;
            if (cleanup != null) {
                if (fatal != null) fatal.addSuppressed(cleanup);
                else result = borrowCleanup != null
                        ? failed(FailureStage.CLEANUP, "resource.cleanup_failed")
                        : failed(FailureStage.RESOURCE, "resource.scratch_failed");
            }
        }
        return result;
    }

    /**
     * Same-version Android bridge for one caller-bounded call-argument analysis.
     * @hidden
     */
    @InternalEngineApi
    public static ExtractionOutcome<CodeCallArgumentReport> analyzeCodeCallArgumentInternal(
            Arm64Image image, CodeCallArgumentQuery query, Aarch64Decoder.Factory factory) {
        if (image == null || query == null || factory == null)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code_call_argument.null")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        final PreparedResourcesAccess.CallBorrow borrow;
        try { borrow = PreparedResourcesAccess.borrow(List.of(image)); }
        catch (OutOfMemoryError allocation) {
            return failed(FailureStage.RESOURCE, "resource.allocation_failed");
        } catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(new StableCode("input.invalid"), new StableCode("resource.closed")));
        } catch (RuntimeException invalid) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code_call_argument.input_invalid")));
        }
        ExtractionOutcome<CodeCallArgumentReport> result;
        try { result = EngineBridge.analyzeCodeCallArgument(image, query, factory, borrow); }
        catch (RuntimeException failure) {
            result = Thread.currentThread().isInterrupted()
                    ? new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST)
                    : failed(FailureStage.COORDINATION, "code_call_argument.analysis_failed");
        } finally {
            try { borrow.close(); }
            catch (RuntimeException | OutOfMemoryError cleanup) {
                result = failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            }
        }
        return result;
    }

    /**
     * Same-version Android bridge for one bounded relation analysis over a prepared Image.
     * @hidden
     */
    @InternalEngineApi
    public static ExtractionOutcome<CodeMemberRelationReport> analyzeCodeMemberRelationsInternal(
            Arm64Image image, CodeMemberRelationQuery query, Aarch64Decoder.Factory factory) {
        if (image == null || query == null || factory == null)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code_member_relation.null")));
        if ((query.textImageOffset().toBits() & 3L) != 0L)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code_member_relation.mapping_alignment")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        final PreparedResourcesAccess.CallBorrow borrow;
        try { borrow = PreparedResourcesAccess.borrow(List.of(image)); }
        catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(new StableCode("input.invalid"),
                            new StableCode("resource.closed")));
        } catch (RuntimeException invalid) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"),
                            new StableCode("code_member_relation.input_invalid")));
        }
        ExtractionOutcome<CodeMemberRelationReport> result =
                failed(FailureStage.COORDINATION, "code_member_relation.analysis_failed");
        try {
            result = EngineBridge.analyzeCodeMemberRelations(image, query, factory, borrow);
        } catch (RuntimeException failure) {
            result = Thread.currentThread().isInterrupted()
                    ? new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST)
                    : failed(FailureStage.COORDINATION, "code_member_relation.analysis_failed");
        } finally {
            try { borrow.close(); }
            catch (RuntimeException cleanup) {
                result = failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            }
        }
        return result;
    }

    /**
     * Same-version Android bridge; the public consumer entry is AndroidKernelExtractors.scanCode.
     * @hidden
     */
    @InternalEngineApi
    public static ExtractionOutcome<CodeScanSummary> scanCodeInternal(CodeInput input,
            CodeRange range, KernelRecordSink sink, Aarch64Decoder.Factory factory) {
        if (input == null || range == null || sink == null || factory == null)
            return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                    new ExtractionFailure(new StableCode("request.invalid"), new StableCode("code.null")));
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        UInt64 mapping = input instanceof CodeInput.AndroidBoot boot
                ? boot.textImageOffset() : ((CodeInput.Arm64Image) input).textImageOffset();
        RecordProtocolSink checked = new RecordProtocolSink(range, mapping, sink);
        try {
            ExtractionOutcome<CodeScanSummary> outcome =
                    EngineBridge.scanCode(input, range, factory, checked);
            if (outcome instanceof ExtractionOutcome.Completed<CodeScanSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Rejected<CodeScanSummary>
                    && checked.count() != 0)
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return outcome;
        } catch (RuntimeException invalid) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.provider_failed");
        }
    }

    static ExtractionOutcome<AnalysisSummary> scanLegacySymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        if (input == null || selection == null || sink == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked = new RecordProtocolSink(sink);
        try {
            ExtractionOutcome<AnalysisSummary> outcome = EngineBridge.scanSymbols(input, selection, checked);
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

    /** Direct synchronous Symbol scan over one caller-selected prepared resource. */
    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            KernelResource resource, SymbolSelection selection, KernelRecordSink sink) {
        return scanSymbols(resource, selection, sink, null, null);
    }

    static ExtractionOutcome<AnalysisSummary> scanSymbolsForTest(
            KernelResource resource, SymbolSelection selection, KernelRecordSink sink,
            Runnable beforeBorrow) {
        return scanSymbols(resource, selection, sink, beforeBorrow, null);
    }

    @FunctionalInterface
    interface PreparedSymbolScanForTest {
        ExtractionOutcome<AnalysisSummary> scan(KernelResource resource, SymbolSelection selection,
                RecordProtocolSink checked, PreparedResourcesAccess.CallBorrow borrow);
    }

    static ExtractionOutcome<AnalysisSummary> scanSymbolsForTest(
            KernelResource resource, SymbolSelection selection, KernelRecordSink sink,
            PreparedSymbolScanForTest scan) {
        return scanSymbols(resource, selection, sink, null, scan);
    }

    private static ExtractionOutcome<AnalysisSummary> scanSymbols(
            KernelResource resource, SymbolSelection selection, KernelRecordSink sink,
            Runnable beforeBorrow, PreparedSymbolScanForTest testScan) {
        if (selection == null || sink == null) return rejected("request.invalid");
        if (resource == null || !(resource instanceof SymbolText || resource instanceof ElfSymbolTable
                        || resource instanceof Arm64Image || resource instanceof EmbeddedKallsymsTable)) return rejected("symbol.input_invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        RecordProtocolSink checked;
        try {
            checked = new RecordProtocolSink(sink);
            if (beforeBorrow != null) beforeBorrow.run();
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                    new ExtractionFailure(new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        }
        PreparedResourcesAccess.CallBorrow borrow;
        try { borrow = PreparedResourcesAccess.borrow(List.of(resource)); }
        catch (IllegalStateException closed) {
            return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                    new ExtractionFailure(new StableCode("input.invalid"),
                            new StableCode("resource.closed")));
        } catch (IllegalArgumentException invalid) { return rejected("symbol.input_invalid"); }
        catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                    new ExtractionFailure(new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        }
        try {
            ExtractionOutcome<AnalysisSummary> outcome = testScan == null
                    ? EngineBridge.scanPreparedSymbols(resource, selection, checked, borrow)
                    : testScan.scan(resource, selection, checked, borrow);
            if (checked.protocolRejected()) return failed(FailureStage.RECONCILIATION,
                    "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                    && !checked.valid(completed.report()))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary> && checked.count() != 0)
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
            return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                    new ExtractionFailure(new StableCode("scan.failed"),
                            new StableCode("resource.allocation_failed")));
        } finally { borrow.close(); }
    }

    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        if (request == null || call == null || sink == null) return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        if (call.provider() == KernelExtractors.btf() && call.input() instanceof KernelResource resource)
            return KernelExtractors.btf().scan(request, resource, sink);
        RecordProtocolSink checkedSink = new RecordProtocolSink(request, sink,
                call.input() instanceof BtfInput.Raw);
        if (call.provider() instanceof KernelStreamingProvider<?> streaming) {
            @SuppressWarnings("unchecked") KernelStreamingProvider<I> typed = (KernelStreamingProvider<I>) streaming;
            ExtractionOutcome<AnalysisSummary> result;
            try {
                ExtractionOutcome<AnalysisSummary> outcome = typed.scan(request, call.input(), checkedSink);
                if (outcome == null) result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else if (outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed
                        && !checkedSink.valid(completed.report()))
                    result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else if (outcome instanceof ExtractionOutcome.Rejected<AnalysisSummary>
                        && checkedSink.count() != 0)
                    result = failed(FailureStage.RECONCILIATION, "scan.record_contract");
                else result = outcome;
            }
            catch (RuntimeException invalid) {
                if (Thread.currentThread().isInterrupted())
                    result = new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                else if (invalid instanceof LayoutTokenStore.Problem problem)
                    result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                            problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
                else result = failed(FailureStage.COORDINATION, "scan.provider_failed");
            }
            if (checkedSink.layoutProblem() != null && !cleanupFailure(result)) {
                LayoutTokenStore.Problem problem = checkedSink.layoutProblem();
                result = failed(problem.cleanup() ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                        problem.cleanup() ? "resource.cleanup_failed" : "resource.scratch_failed");
            }
            try { checkedSink.close(); }
            catch (LayoutTokenStore.Problem cleanup) {
                return failed(FailureStage.CLEANUP, "resource.cleanup_failed");
            }
            return result;
        }
        ExtractionOutcome<ProviderFactReport> extracted;
        try { extracted = call.extract(request); }
        catch (RuntimeException invalid) { return failed(FailureStage.COORDINATION, "scan.provider_failed"); }
        if (extracted == null) return failed(FailureStage.COORDINATION, "scan.provider_failed");
        if (extracted instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (extracted instanceof ExtractionOutcome.Failed<ProviderFactReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        if (extracted instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled)
            return new ExtractionOutcome.Cancelled<>(cancelled.reason());

        ProviderFactReport report = ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
        if (!request.equals(report.request()) || call.kind() != report.kind())
            return failed(FailureStage.RECONCILIATION, "scan.report_invalid");
        try {
            Emitter emitter = new Emitter(checkedSink, request);
            emitter.send(new KernelRecord.ProviderBegin(0, call.kind()));
            for (SourceAttempt source : report.sources()) emitter.sourceBegin(source);
            emitter.candidates(report);
            for (SourceAttempt source : report.sources()) emitter.sourceEnd(source);
            ProviderAttempt provider = report.attempts().get(0);
            emitter.send(new KernelRecord.ProviderEnd(0, provider.terminal(), provider.reason()));
            emitter.facts(report);
            EnumMap<SourceState, Long> counts = new EnumMap<>(SourceState.class);
            for (SourceAttempt source : report.sources()) counts.merge(source.state(), 1L, Long::sum);
            AnalysisSummary summary = new AnalysisSummary(report.producer(),
                    List.of(new ProviderSummary(provider.kind(), provider.terminal(), provider.reason())),
                    counts, emitter.count, false);
            if (!checkedSink.valid(summary))
                return failed(FailureStage.RECONCILIATION, "scan.record_contract");
            return new ExtractionOutcome.Completed<>(summary);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (Exception sinkFailure) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return failed(FailureStage.COORDINATION, "scan.sink_failed");
        }
    }

    static ExtractionOutcome<AnalysisSummary> scanEagerBtf(
            AnalysisRequest request, BtfInput input, KernelRecordSink sink) {
        KernelEvidenceProvider<BtfInput> eager = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, BtfInput selected) {
                return KernelExtractors.legacyBtf().supports(query, selected);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest requested, BtfInput selected) {
                return KernelExtractors.legacyBtf().extract(requested, selected);
            }
        };
        return scan(request, new ProviderCall<>(eager, input), sink);
    }

    private static final class Emitter {
        private final KernelRecordSink sink;
        private final AnalysisRequest request;
        private final List<FactRequirement> requirements;
        private final java.util.IdentityHashMap<SourceAttempt, Integer> sourceOrdinals = new java.util.IdentityHashMap<>();
        long count;

        Emitter(KernelRecordSink sink, AnalysisRequest request) {
            this.sink = sink;
            this.request = request;
            this.requirements = AnalysisRequestAdapter.toLegacy(request).facts();
        }

        void send(KernelRecord record) throws Exception {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            sink.accept(record);
            count = Math.addExact(count, 1);
        }

        void sourceBegin(SourceAttempt source) throws Exception {
            sourceOrdinals.computeIfAbsent(source, ignored -> sourceOrdinals.size());
            send(new KernelRecord.SourceBegin(new KernelRecord.SourceRef(0,
                    sourceOrdinals.get(source)), source.sourceKind()));
        }

        void sourceEnd(SourceAttempt source) throws Exception {
            send(new KernelRecord.SourceEnd(new KernelRecord.SourceRef(0,
                    sourceOrdinals.get(source)), source.detectedFormat(), source.state(),
                    source.sourceByteCount(), List.of(), source.reason()));
        }

        void candidates(ProviderFactReport report) throws Exception {
            for (int factOrdinal = 0; factOrdinal < request.queries().size(); factOrdinal++) {
                FactQuery<?> query = request.queries().get(factOrdinal);
                FactResult<?> result = report.result(castQuery(query));
                java.util.IdentityHashMap<SourceAttempt, Long> ordinals = new java.util.IdentityHashMap<>();
                for (ValueCandidate<?> candidate : result.candidates()) {
                    for (FactEvidence evidence : candidate.evidence()) {
                        int probeOrdinal = probeOrdinal(query, evidence);
                        if (probeOrdinal < 0) throw new IllegalStateException("unrequested probe");
                        long candidateOrdinal = ordinals.getOrDefault(evidence.source(), 0L);
                        ordinals.put(evidence.source(), Math.addExact(candidateOrdinal, 1L));
                        KernelRecord.CandidateRef ref = new KernelRecord.CandidateRef(
                                new KernelRecord.SourceRef(0, sourceOrdinals.get(evidence.source())),
                                factOrdinal, probeOrdinal, candidateOrdinal);
                        if (candidate.value() instanceof FactValue.StructLayoutValue
                                || candidate.value() instanceof FactValue.InitializedObjectValue)
                            send(new KernelRecord.FactCandidate(query, evidence.method(), ref,
                                    candidate.value(), evidence.location()));
                        else send(new KernelRecord.ScalarCandidate(query, evidence.method(), ref,
                                candidate.value(), evidence.location()));
                    }
                }
            }
        }

        void facts(ProviderFactReport report) throws Exception {
            for (int ordinal = 0; ordinal < request.queries().size(); ordinal++) {
                FactQuery<?> query = request.queries().get(ordinal);
                FactResult<? extends FactValue> result = report.result(query);
                for (StableCode diagnostic : result.diagnostics())
                    send(new KernelRecord.FactInvalidReason(ordinal, query, diagnostic));
                KernelRecord.FactEnd end;
                if (result.state() == FactState.VALUE) {
                    ValueCandidate<?> candidate = result.candidates().get(0);
                    FactEvidence evidence = candidate.evidence().get(0);
                    int probeOrdinal = probeOrdinal(query, evidence);
                    if (probeOrdinal < 0) throw new IllegalStateException("unrequested probe");
                    long candidateOrdinal = candidateOrdinal(result, evidence);
                    end = new KernelRecord.FactEnd.Value(ordinal, query,
                            new KernelRecord.CandidateRef(new KernelRecord.SourceRef(
                                    0, sourceOrdinals.get(evidence.source())), ordinal,
                                    probeOrdinal,
                                    candidateOrdinal), candidate.evidenceLevel(),
                            candidate.policySatisfied());
                } else if (result.state() == FactState.CONFLICT) {
                    end = new KernelRecord.FactEnd.Conflict(ordinal, query);
                } else if (result.state() == FactState.INVALID) {
                    end = new KernelRecord.FactEnd.Invalid(ordinal, query, result.diagnostics().size());
                } else if (result.state() == FactState.FAILED) {
                    end = new KernelRecord.FactEnd.Failed(ordinal, query);
                } else if (result.state() == FactState.UNSUPPORTED) {
                    end = new KernelRecord.FactEnd.Unavailable(ordinal, query);
                } else {
                    end = new KernelRecord.FactEnd.Missing(ordinal, query);
                }
                send(end);
            }
        }

        private int probeOrdinal(FactQuery<?> query, FactEvidence evidence) {
            return evidence.method().supports(query) && requirements.get(request.queries().indexOf(query))
                    .probes().size() == 1 ? 0 : -1;
        }

        private long candidateOrdinal(FactResult<?> result, FactEvidence target) {
            long ordinal = 0;
            for (ValueCandidate<?> candidate : result.candidates()) for (FactEvidence evidence : candidate.evidence()) {
                if (evidence == target) return ordinal;
                if (evidence.source() == target.source()) ordinal = Math.addExact(ordinal, 1L);
            }
            throw new IllegalStateException("candidate evidence missing");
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

        @SuppressWarnings("unchecked")
        private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
            return (FactQuery<T>) query;
        }
    }

    private static ExtractionOutcome.Rejected<AnalysisSummary> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static boolean cleanupFailure(ExtractionOutcome<?> result) {
        return result instanceof ExtractionOutcome.Failed<?> failure
                && failure.stage() == FailureStage.CLEANUP;
    }

    private static <R> ExtractionOutcome.Failed<R> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage,
                new ExtractionFailure(new StableCode("scan.failed"), new StableCode(detail)));
    }
}
