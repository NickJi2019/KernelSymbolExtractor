package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.EngineFactReportFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class KernelScanTest {
    private static final StableCode TEST = new StableCode("source.test");
    private static final FactQuery.MemberOffset QUERY = FactQuery.memberOffset("cred",
            List.of("usage"), new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD = new EvidenceMethod(ProviderKind.BTF,
            EvidenceFamily.TYPE_INFO, new StableCode("btf.member_offset"),
            java.util.Set.of(FactKind.MEMBER_OFFSET));

    private static AnalysisRequest request() {
        return AnalysisRequest.of(QUERY);
    }

    private static ProviderCall<String> call() {
        return new ProviderCall<>(new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return QUERY.equals(query) && "test".equals(input);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                        KernelScanTest.class.getClassLoader());
                ProviderFactReport report = EngineFactReportFixtures.report(request, producer,
                        ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                        query -> QUERY.equals(query)
                                ? new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER)
                                : null);
                return new ExtractionOutcome.Completed<>(report);
            }
        }, "test");
    }

    @Test void emitsCandidateBeforeSourceTerminalAndFactTerminal() {
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scan(request(), call(), records::add);
        AnalysisSummary summary = ((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report();
        assertInstanceOf(KernelRecord.ProviderBegin.class, records.get(0));
        assertInstanceOf(KernelRecord.SourceBegin.class, records.get(1));
        assertInstanceOf(KernelRecord.ScalarCandidate.class, records.get(2));
        assertInstanceOf(KernelRecord.SourceEnd.class, records.get(3));
        assertInstanceOf(KernelRecord.ProviderEnd.class, records.get(4));
        assertInstanceOf(KernelRecord.FactEnd.Value.class, records.get(5));
        assertEquals(records.size(), summary.emittedRecordCount());
    }

    @Test void sinkExceptionReturnsFailureWithoutSummary() {
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scan(request(), call(), record -> {
            throw new IllegalStateException("sink failed");
        });
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        ExtractionOutcome.Failed<AnalysisSummary> failed =
                (ExtractionOutcome.Failed<AnalysisSummary>) outcome;
        assertEquals(FailureStage.COORDINATION, failed.stage());
        assertEquals("scan.sink_failed", failed.failure().detailCode().value());
    }

    @Test void genericProtocolFailureKeepsLegacyProviderOutcome() throws Exception {
        KernelStreamingProvider<String> invalidProtocol = new KernelStreamingProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) { return true; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                throw new AssertionError("streaming path expected");
            }
            @Override public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, String input, KernelRecordSink sink) {
                try { sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, TEST)); }
                catch (Exception ignored) {
                    return new ExtractionOutcome.Failed<>(FailureStage.COORDINATION,
                            new ExtractionFailure(new StableCode("scan.failed"),
                                    new StableCode("scan.sink_failed")));
                }
                throw new AssertionError("invalid protocol record was accepted");
            }
        };
        ExtractionOutcome.Failed<AnalysisSummary> protocolFailure = assertInstanceOf(
                ExtractionOutcome.Failed.class, KernelExtractors.scan(request(),
                        new ProviderCall<>(invalidProtocol, "input"), record -> { }));
        assertEquals(FailureStage.COORDINATION, protocolFailure.stage());
        assertEquals("scan.sink_failed", protocolFailure.failure().detailCode().value());

        IllegalStateException sinkException = new IllegalStateException("caller sink failure");
        RecordProtocolSink protocol = new RecordProtocolSink(record -> { throw sinkException; });
        assertSame(sinkException, assertThrows(IllegalStateException.class,
                () -> protocol.accept(new KernelRecord.ProviderBegin(0, ProviderKind.SYMBOL))));
        assertFalse(protocol.protocolRejected());
        assertTrue(protocol.downstreamFailed());
    }

    @Test void preparedSymbolScanOwnsProtocolAndSinkFailureClassification() throws Exception {
        byte[] bytes = "1000 T _text\n1200 D init_task\n"
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(java.nio.ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() {}
        };
        PreparationOutcome.Ready ready = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.systemMap(source)));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            SymbolSelection selection = new SymbolSelection.ExactName("init_task", SymbolFilter.any());

            ExtractionOutcome.Failed<AnalysisSummary> malformed = assertInstanceOf(ExtractionOutcome.Failed.class,
                    KernelScan.scanSymbolsForTest(text, selection, record -> {},
                            (resource, chosen, checked, borrow) -> {
                                try {
                                    checked.accept(new KernelRecord.ProviderEnd(0,
                                            ProviderTerminalState.COMPLETED, TEST));
                                } catch (Exception rejected) {
                                    return new ExtractionOutcome.Failed<>(FailureStage.COORDINATION,
                                            new ExtractionFailure(new StableCode("scan.failed"),
                                                    new StableCode("scan.provider_failed")));
                                }
                                throw new AssertionError("validator accepted out-of-order record");
                            }));
            assertEquals(FailureStage.RECONCILIATION, malformed.stage());
            assertEquals("scan.record_contract", malformed.failure().detailCode().value());

            ExtractionOutcome.Failed<AnalysisSummary> mismatchedSummary = assertInstanceOf(
                    ExtractionOutcome.Failed.class, KernelScan.scanSymbolsForTest(text, selection, record -> {},
                            (resource, chosen, checked, borrow) -> new ExtractionOutcome.Completed<>(
                                    new AnalysisSummary(BuildIdentityProvider.INSTANCE.current(
                                            KernelScanTest.class.getClassLoader()), List.of(), Map.of(), 0L, false))));
            assertEquals(FailureStage.RECONCILIATION, mismatchedSummary.stage());
            assertEquals("scan.record_contract", mismatchedSummary.failure().detailCode().value());

            IllegalStateException callerFailure = new IllegalStateException("sink failed");
            ExtractionOutcome.Failed<AnalysisSummary> sinkFailed = assertInstanceOf(
                    ExtractionOutcome.Failed.class, KernelScan.scanSymbolsForTest(text, selection,
                            record -> { throw callerFailure; },
                            (resource, chosen, checked, borrow) -> {
                                try { checked.accept(new KernelRecord.ProviderBegin(0, ProviderKind.SYMBOL)); }
                                catch (Exception failure) { throw new IllegalStateException(failure); }
                                throw new AssertionError("caller sink did not fail");
                            }));
            assertEquals(FailureStage.COORDINATION, sinkFailed.stage());
            assertEquals("scan.sink_failed", sinkFailed.failure().detailCode().value());
        }
    }

    @Test void preparedSymbolAllocationFailureBeforeBorrowDoesNotAcquireOwner() throws Exception {
        byte[] bytes = "1000 T _text\n1200 D init_task\n"
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        java.util.concurrent.atomic.AtomicInteger opens = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger closes = new java.util.concurrent.atomic.AtomicInteger();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(java.nio.ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        PreparationOutcome.Ready ready = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.systemMap(source)));
        PreparedResources owner = ready.resources();
        SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
        ExtractionOutcome.Failed<AnalysisSummary> failed = assertInstanceOf(ExtractionOutcome.Failed.class,
                KernelScan.scanSymbolsForTest(text,
                        new SymbolSelection.ExactName("init_task", SymbolFilter.any()), record -> { },
                        () -> { throw new OutOfMemoryError("before owner admission"); }));
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value());
        owner.close();
        assertEquals(1, opens.get());
        assertEquals(1, closes.get(), "failure before admission must leave no borrower token");
    }

    @Test void streamingFailureInvalidatesEarlierTentativeCandidate() {
        KernelStreamingProvider<String> provider = new KernelStreamingProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return QUERY.equals(query) && "input".equals(input);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                throw new AssertionError("streaming path must not call extract");
            }
            @Override public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, String input, KernelRecordSink sink) {
                try {
                    KernelRecord.SourceRef source = new KernelRecord.SourceRef(0, 0);
                    KernelRecord.CandidateRef ref = new KernelRecord.CandidateRef(source, 0, 0, 0);
                    sink.accept(new KernelRecord.ProviderBegin(0, kind()));
                    sink.accept(new KernelRecord.SourceBegin(source, SourceKind.RAW_BTF));
                    sink.accept(new KernelRecord.FactCandidate(QUERY, METHOD, ref,
                            new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
                            new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(12))));
                    sink.accept(new KernelRecord.SourceProbeState(QUERY, METHOD, source, 0, 0,
                            KernelRecord.SourceProbeState.State.FAILED, new StableCode("btf.malformed")));
                    sink.accept(new KernelRecord.SourceEnd(source, DetectedFormat.RAW_BTF,
                            SourceState.BTF_CORRUPT, UInt64.fromBits(64), List.of(), TEST));
                    sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.FAILED, TEST));
                    sink.accept(new KernelRecord.FactEnd.Failed(0, QUERY));
                    return new ExtractionOutcome.Completed<>(new AnalysisSummary(
                            BuildIdentityProvider.INSTANCE.current(KernelScanTest.class.getClassLoader()),
                            List.of(new ProviderSummary(kind(), ProviderTerminalState.FAILED, TEST)),
                            Map.of(SourceState.BTF_CORRUPT, 1L), 7L, false));
                } catch (Exception error) {
                    return new ExtractionOutcome.Failed<>(FailureStage.COORDINATION,
                            new ExtractionFailure(new StableCode("scan.failed"),
                                    new StableCode("scan.sink_failed")));
                }
            }
        };
        ArrayList<KernelRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scan(request(),
                new ProviderCall<>(provider, "input"), events::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertInstanceOf(KernelRecord.FactCandidate.class, events.get(2));
        KernelRecord.SourceEnd sourceEnd = (KernelRecord.SourceEnd) events.get(4);
        assertEquals(SourceState.BTF_CORRUPT, sourceEnd.state());
        assertInstanceOf(KernelRecord.FactEnd.Failed.class, events.get(6));
        assertTrue(events.stream().noneMatch(event -> event instanceof KernelRecord.FactEnd.Value));
    }

    @Test void corruptSourceCannotBeReportedAsFinalValue() {
        KernelStreamingProvider<String> invalid = new KernelStreamingProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, String input) {
                return QUERY.equals(query) && "input".equals(input);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                throw new AssertionError();
            }
            @Override public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, String input, KernelRecordSink sink) {
                KernelRecord.SourceRef source = new KernelRecord.SourceRef(0, 0);
                try {
                    sink.accept(new KernelRecord.ProviderBegin(0, kind()));
                    sink.accept(new KernelRecord.SourceBegin(source, SourceKind.RAW_BTF));
                    sink.accept(new KernelRecord.FactCandidate(QUERY, METHOD,
                            new KernelRecord.CandidateRef(source, 0, 0, 0),
                            new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.STRUCT_MEMBER),
                            new EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(8), UInt64.fromBits(12))));
                    sink.accept(new KernelRecord.SourceEnd(source, DetectedFormat.RAW_BTF,
                            SourceState.BTF_CORRUPT, UInt64.fromBits(64), List.of(), TEST));
                    sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.FAILED, TEST));
                    sink.accept(new KernelRecord.FactEnd.Value(0, QUERY,
                            new KernelRecord.CandidateRef(source, 0, 0, 0),
                            VerificationLevel.SINGLE_SOURCE, false));
                } catch (Exception ignored) {
                    // A broken provider cannot convert the rejected record into success.
                }
                return new ExtractionOutcome.Completed<>(new AnalysisSummary(
                        BuildIdentityProvider.INSTANCE.current(KernelScanTest.class.getClassLoader()),
                        List.of(new ProviderSummary(kind(), ProviderTerminalState.FAILED, TEST)),
                        Map.of(SourceState.BTF_CORRUPT, 1L), 6L, false));
            }
        };
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scan(request(),
                new ProviderCall<>(invalid, "input"), record -> {});
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
    }
}
