package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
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
        assertEquals(FailureStage.COORDINATION, ((ExtractionOutcome.Failed<AnalysisSummary>) outcome).stage());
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
