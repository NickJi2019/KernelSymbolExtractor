package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class RecognitionReportContractTest {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);
    private static final ProbeSpec.BtfTypeSize PROBE = new ProbeSpec.BtfTypeSize("cred");
    private static final FactValue.OffsetValue VALUE = new FactValue.OffsetValue(
            UInt64.fromBits(176), OffsetBase.TYPE_SIZE);

    private static ExtractionRequestSet request() {
        return new ExtractionRequestSet(List.of(new FactRequirement("cred.size",
                new FactValueType.OffsetType(OffsetBase.TYPE_SIZE), true, List.of(PROBE), List.of(),
                new VerificationPolicy.RequireIndependentFamilies(1))));
    }

    private static ProviderAttempt.Completed run() {
        ProviderObservation.Candidate observation = new ProviderObservation.Candidate("cred.size", PROBE,
                VALUE, new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                List.of());
        SourceReport source = new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), new StableCode("test.ready"), List.of(),
                List.of(observation));
        return new ProviderAttempt.Completed(0, new ProviderReport(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED, new StableCode("test.ready"), PRODUCER,
                List.of(), List.of(source)));
    }

    private static CandidateResult<FactValue> result(List<ValueCandidate<FactValue>> candidates,
            boolean complete, FactState state) {
        return new CandidateResult<>(state, complete, candidates,
                List.of(new FactAttempt(0, 0, 0, FactAttempt.State.CANDIDATE, new StableCode("none"))),
                List.of());
    }

    private static ValueCandidate<FactValue> candidate(VerificationLevel level) {
        return new ValueCandidate<>(VALUE, level, true, List.of(new CandidateEvidence(0, 0, 0,
                ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, PROBE,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)),
                List.of())));
    }

    private static RecognitionReport report(CandidateResult<FactValue> fact) {
        ProviderAttempt.Completed run = run();
        return new RecognitionReport(request(), PRODUCER, Map.of("cred.size", fact), List.of(run),
                List.of(new SourceAttempt(0, 0, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                        SourceState.READY, new StableCode("test.ready"))));
    }

    @Test void originalReportIsRetainedAndForgedProjectionIsRejected() {
        RecognitionReport valid = report(result(List.of(candidate(VerificationLevel.SINGLE_SOURCE)),
                true, FactState.VALUE));
        assertEquals(1, valid.providers().size());
        assertTrue(((CandidateResult<?>) valid.fact("cred.size")).usable());
        assertInstanceOf(FactLookup.NotRequested.class, valid.fact("other"));
        assertThrows(ModelConstructionException.class, () -> report(result(
                List.of(candidate(VerificationLevel.CROSS_METHOD)), true, FactState.VALUE)));
        assertThrows(ModelConstructionException.class, () -> report(result(
                List.of(candidate(VerificationLevel.SINGLE_SOURCE)), false, FactState.VALUE)));
        assertThrows(ModelConstructionException.class, () -> report(result(List.of(), true,
                FactState.NO_CANDIDATE)));
    }
}
