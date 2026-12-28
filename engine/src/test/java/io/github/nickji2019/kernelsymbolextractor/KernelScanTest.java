/*
 * Exercises streaming kernel scans and verifies record ordering, failure classification, and
 * tentative candidate handling.
 */

package io.github.nickji2019.kernelsymbolextractor;

import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tests the streaming scan facade and its record protocol behavior. */
final class KernelScanTest {
    private static final StableCode TEST = new StableCode("source.test");
    private static final FactQuery.MemberOffset QUERY =
            FactQuery.memberOffset(
                    "cred", List.of("usage"), new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD =
            new EvidenceMethod(
                    ProviderKind.BTF,
                    EvidenceFamily.TYPE_INFO,
                    new StableCode("btf.member_offset"),
                    java.util.Set.of(FactKind.MEMBER_OFFSET));

    /** Creates a request for the test fact used by the scan scenarios. */
    private static AnalysisRequest request() {
        return AnalysisRequest.of(QUERY);
    }

    /** Builds the provider call used to exercise scan orchestration. */
    private static ProviderCall<String> call() {
        return new ProviderCall<>(
                new KernelEvidenceProvider<>() {
                    /** Identifies the synthetic provider used in this scenario. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Accepts the test query for the synthetic string input. */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return QUERY.equals(query) && "test".equals(input);
                    }

                    /** Returns the synthetic fact report for the requested query. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        ExtractorBuildIdentity producer =
                                BuildIdentityProvider.INSTANCE.current(
                                        KernelScanTest.class.getClassLoader());
                        ProviderFactReport report =
                                EngineFactReportFixtures.report(
                                        request,
                                        producer,
                                        ProviderKind.BTF,
                                        SourceKind.RAW_BTF,
                                        DetectedFormat.RAW_BTF,
                                        query ->
                                                QUERY.equals(query)
                                                        ? new FactValue.OffsetValue(
                                                                UInt64.fromBits(4),
                                                                OffsetBase.STRUCT_MEMBER)
                                                        : null);
                        return new ExtractionOutcome.Completed<>(report);
                    }
                },
                "test");
    }

    /** Verifies that a candidate is emitted before its source and fact terminal records. */
    @Test
    void emitsCandidateBeforeSourceTerminalAndFactTerminal() {
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scan(request(), call(), records::add);
        AnalysisSummary summary = ((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report();
        assertInstanceOf(KernelRecord.ProviderBegin.class, records.get(0));
        assertInstanceOf(KernelRecord.SourceBegin.class, records.get(1));
        assertInstanceOf(KernelRecord.ScalarCandidate.class, records.get(2));
        assertInstanceOf(KernelRecord.SourceEnd.class, records.get(3));
        assertInstanceOf(KernelRecord.ProviderEnd.class, records.get(4));
        assertInstanceOf(KernelRecord.FactEnd.Value.class, records.get(5));
        assertEquals(records.size(), summary.emittedRecordCount());
    }

    /** Verifies that a sink exception produces a failed outcome without a summary. */
    @Test
    void sinkExceptionReturnsFailureWithoutSummary() {
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scan(
                        request(),
                        call(),
                        record -> {
                            throw new IllegalStateException("sink failed");
                        });
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        ExtractionOutcome.Failed<AnalysisSummary> failed =
                (ExtractionOutcome.Failed<AnalysisSummary>) outcome;
        assertEquals(FailureStage.COORDINATION, failed.stage());
        assertEquals("scan.sink_failed", failed.failure().detailCode().value());
    }

    /**
     * Checks that a generic protocol failure retains the legacy provider outcome classification.
     */
    @Test
    void genericProtocolFailureKeepsLegacyProviderOutcome() throws Exception {
        KernelStreamingProvider<String> invalidProtocol =
                new KernelStreamingProvider<>() {
                    /** Identifies the deliberately failing provider. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Reports support for the test query so the provider is invoked. */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return true;
                    }

                    /** Returns a provider report used to exercise protocol failure handling. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        throw new AssertionError("streaming path expected");
                    }

                    /** Runs the custom scan path that emits the protocol failure. */
                    @Override
                    public ExtractionOutcome<AnalysisSummary> scan(
                            AnalysisRequest request, String input, KernelRecordSink sink) {
                        try {
                            sink.accept(
                                    new KernelRecord.ProviderEnd(
                                            0, ProviderTerminalState.COMPLETED, TEST));
                        } catch (Exception ignored) {
                            return new ExtractionOutcome.Failed<>(
                                    FailureStage.COORDINATION,
                                    new ExtractionFailure(
                                            new StableCode("scan.failed"),
                                            new StableCode("scan.sink_failed")));
                        }
                        throw new AssertionError("invalid protocol record was accepted");
                    }
                };
        ExtractionOutcome.Failed<AnalysisSummary> protocolFailure =
                assertInstanceOf(
                        ExtractionOutcome.Failed.class,
                        KernelExtractors.scan(
                                request(),
                                new ProviderCall<>(invalidProtocol, "input"),
                                record -> {}));
        assertEquals(FailureStage.COORDINATION, protocolFailure.stage());
        assertEquals("scan.sink_failed", protocolFailure.failure().detailCode().value());

        IllegalStateException sinkException = new IllegalStateException("caller sink failure");
        RecordProtocolSink protocol =
                new RecordProtocolSink(
                        record -> {
                            throw sinkException;
                        });
        assertSame(
                sinkException,
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                protocol.accept(
                                        new KernelRecord.ProviderBegin(0, ProviderKind.SYMBOL))));
        assertFalse(protocol.protocolRejected());
        assertTrue(protocol.downstreamFailed());
    }

    /** Checks protocol ownership and sink failure classification for a prepared symbol scan. */
    @Test
    void preparedSymbolScanOwnsProtocolAndSinkFailureClassification() throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the byte length of the synthetic source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested byte range from the synthetic source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        java.nio.ByteBuffer.wrap(
                                                        bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            SymbolSelection selection =
                    new SymbolSelection.ExactName("init_task", SymbolFilter.any());

            ExtractionOutcome.Failed<AnalysisSummary> malformed =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class,
                            KernelScan.scanSymbolsForTest(
                                    text,
                                    selection,
                                    record -> {},
                                    (resource, chosen, checked, borrow) -> {
                                        try {
                                            checked.accept(
                                                    new KernelRecord.ProviderEnd(
                                                            0,
                                                            ProviderTerminalState.COMPLETED,
                                                            TEST));
                                        } catch (Exception rejected) {
                                            return new ExtractionOutcome.Failed<>(
                                                    FailureStage.COORDINATION,
                                                    new ExtractionFailure(
                                                            new StableCode("scan.failed"),
                                                            new StableCode(
                                                                    "scan.provider_failed")));
                                        }
                                        throw new AssertionError(
                                                "validator accepted out-of-order record");
                                    }));
            assertEquals(FailureStage.RECONCILIATION, malformed.stage());
            assertEquals("scan.record_contract", malformed.failure().detailCode().value());

            ExtractionOutcome.Failed<AnalysisSummary> mismatchedSummary =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class,
                            KernelScan.scanSymbolsForTest(
                                    text,
                                    selection,
                                    record -> {},
                                    (resource, chosen, checked, borrow) ->
                                            new ExtractionOutcome.Completed<>(
                                                    new AnalysisSummary(
                                                            BuildIdentityProvider.INSTANCE.current(
                                                                    KernelScanTest.class
                                                                            .getClassLoader()),
                                                            List.of(),
                                                            Map.of(),
                                                            0L,
                                                            false))));
            assertEquals(FailureStage.RECONCILIATION, mismatchedSummary.stage());
            assertEquals("scan.record_contract", mismatchedSummary.failure().detailCode().value());

            IllegalStateException callerFailure = new IllegalStateException("sink failed");
            ExtractionOutcome.Failed<AnalysisSummary> sinkFailed =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class,
                            KernelScan.scanSymbolsForTest(
                                    text,
                                    selection,
                                    record -> {
                                        throw callerFailure;
                                    },
                                    (resource, chosen, checked, borrow) -> {
                                        try {
                                            checked.accept(
                                                    new KernelRecord.ProviderBegin(
                                                            0, ProviderKind.SYMBOL));
                                        } catch (Exception failure) {
                                            throw new IllegalStateException(failure);
                                        }
                                        throw new AssertionError("caller sink did not fail");
                                    }));
            assertEquals(FailureStage.COORDINATION, sinkFailed.stage());
            assertEquals("scan.sink_failed", sinkFailed.failure().detailCode().value());
        }
    }

    /** Verifies allocation failure before borrowing leaves the prepared owner unacquired. */
    @Test
    void preparedSymbolAllocationFailureBeforeBorrowDoesNotAcquireOwner() throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        java.util.concurrent.atomic.AtomicInteger opens =
                new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger closes =
                new java.util.concurrent.atomic.AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the synthetic source length without opening it. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads bytes while tracking whether the source was borrowed. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    java.nio.ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /** Closes the source and records ownership activity. */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        PreparedResources owner = ready.resources();
        SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
        ExtractionOutcome.Failed<AnalysisSummary> failed =
                assertInstanceOf(
                        ExtractionOutcome.Failed.class,
                        KernelScan.scanSymbolsForTest(
                                text,
                                new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                                record -> {},
                                () -> {
                                    throw new OutOfMemoryError("before owner admission");
                                }));
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value());
        owner.close();
        assertEquals(1, opens.get());
        assertEquals(1, closes.get(), "failure before admission must leave no borrower token");
    }

    /** Verifies a later streaming failure invalidates an earlier tentative candidate. */
    @Test
    void streamingFailureInvalidatesEarlierTentativeCandidate() {
        KernelStreamingProvider<String> provider =
                new KernelStreamingProvider<>() {
                    /** Identifies the provider that emits a tentative candidate before failing. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Supports the test query for the streaming failure case. */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return QUERY.equals(query) && "input".equals(input);
                    }

                    /** Produces the candidate report used by the scan test. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        throw new AssertionError("streaming path must not call extract");
                    }

                    /** Streams a candidate followed by a failure terminal to test invalidation. */
                    @Override
                    public ExtractionOutcome<AnalysisSummary> scan(
                            AnalysisRequest request, String input, KernelRecordSink sink) {
                        try {
                            KernelRecord.SourceRef source = new KernelRecord.SourceRef(0, 0);
                            KernelRecord.CandidateRef ref =
                                    new KernelRecord.CandidateRef(source, 0, 0, 0);
                            sink.accept(new KernelRecord.ProviderBegin(0, kind()));
                            sink.accept(new KernelRecord.SourceBegin(source, SourceKind.RAW_BTF));
                            sink.accept(
                                    new KernelRecord.FactCandidate(
                                            QUERY,
                                            METHOD,
                                            ref,
                                            new FactValue.OffsetValue(
                                                    UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
                                            new EvidenceLocation.ArtifactByteRange(
                                                    UInt64.fromBits(8), UInt64.fromBits(12))));
                            sink.accept(
                                    new KernelRecord.SourceProbeState(
                                            QUERY,
                                            METHOD,
                                            source,
                                            0,
                                            0,
                                            KernelRecord.SourceProbeState.State.FAILED,
                                            new StableCode("btf.malformed")));
                            sink.accept(
                                    new KernelRecord.SourceEnd(
                                            source,
                                            DetectedFormat.RAW_BTF,
                                            SourceState.BTF_CORRUPT,
                                            UInt64.fromBits(64),
                                            List.of(),
                                            TEST));
                            sink.accept(
                                    new KernelRecord.ProviderEnd(
                                            0, ProviderTerminalState.FAILED, TEST));
                            sink.accept(new KernelRecord.FactEnd.Failed(0, QUERY));
                            return new ExtractionOutcome.Completed<>(
                                    new AnalysisSummary(
                                            BuildIdentityProvider.INSTANCE.current(
                                                    KernelScanTest.class.getClassLoader()),
                                            List.of(
                                                    new ProviderSummary(
                                                            kind(),
                                                            ProviderTerminalState.FAILED,
                                                            TEST)),
                                            Map.of(SourceState.BTF_CORRUPT, 1L),
                                            7L,
                                            false));
                        } catch (Exception error) {
                            return new ExtractionOutcome.Failed<>(
                                    FailureStage.COORDINATION,
                                    new ExtractionFailure(
                                            new StableCode("scan.failed"),
                                            new StableCode("scan.sink_failed")));
                        }
                    }
                };
        ArrayList<KernelRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scan(
                        request(), new ProviderCall<>(provider, "input"), events::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertInstanceOf(KernelRecord.FactCandidate.class, events.get(2));
        KernelRecord.SourceEnd sourceEnd = (KernelRecord.SourceEnd) events.get(4);
        assertEquals(SourceState.BTF_CORRUPT, sourceEnd.state());
        assertInstanceOf(KernelRecord.FactEnd.Failed.class, events.get(6));
        assertTrue(events.stream().noneMatch(event -> event instanceof KernelRecord.FactEnd.Value));
    }

    /** Verifies corrupt source data cannot be represented as a final value. */
    @Test
    void corruptSourceCannotBeReportedAsFinalValue() {
        KernelStreamingProvider<String> invalid =
                new KernelStreamingProvider<>() {
                    /** Identifies the provider used for corrupt-source handling. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /** Accepts the query for the corrupt input fixture. */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return QUERY.equals(query) && "input".equals(input);
                    }

                    /** Returns a report for the corrupt-source scenario. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        throw new AssertionError();
                    }

                    /** Scans the corrupt source and reports its terminal failure. */
                    @Override
                    public ExtractionOutcome<AnalysisSummary> scan(
                            AnalysisRequest request, String input, KernelRecordSink sink) {
                        KernelRecord.SourceRef source = new KernelRecord.SourceRef(0, 0);
                        try {
                            sink.accept(new KernelRecord.ProviderBegin(0, kind()));
                            sink.accept(new KernelRecord.SourceBegin(source, SourceKind.RAW_BTF));
                            sink.accept(
                                    new KernelRecord.FactCandidate(
                                            QUERY,
                                            METHOD,
                                            new KernelRecord.CandidateRef(source, 0, 0, 0),
                                            new FactValue.OffsetValue(
                                                    UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
                                            new EvidenceLocation.ArtifactByteRange(
                                                    UInt64.fromBits(8), UInt64.fromBits(12))));
                            sink.accept(
                                    new KernelRecord.SourceEnd(
                                            source,
                                            DetectedFormat.RAW_BTF,
                                            SourceState.BTF_CORRUPT,
                                            UInt64.fromBits(64),
                                            List.of(),
                                            TEST));
                            sink.accept(
                                    new KernelRecord.ProviderEnd(
                                            0, ProviderTerminalState.FAILED, TEST));
                            sink.accept(
                                    new KernelRecord.FactEnd.Value(
                                            0,
                                            QUERY,
                                            new KernelRecord.CandidateRef(source, 0, 0, 0),
                                            VerificationLevel.SINGLE_SOURCE,
                                            false));
                        } catch (Exception ignored) {
                            // A broken provider cannot convert the rejected record into success.
                        }
                        return new ExtractionOutcome.Completed<>(
                                new AnalysisSummary(
                                        BuildIdentityProvider.INSTANCE.current(
                                                KernelScanTest.class.getClassLoader()),
                                        List.of(
                                                new ProviderSummary(
                                                        kind(),
                                                        ProviderTerminalState.FAILED,
                                                        TEST)),
                                        Map.of(SourceState.BTF_CORRUPT, 1L),
                                        6L,
                                        false));
                    }
                };
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scan(
                        request(), new ProviderCall<>(invalid, "input"), record -> {});
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
    }
}
