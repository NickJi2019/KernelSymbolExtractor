package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class RawBtfRecordProtocolTest {
    private static final StableCode REASON = new StableCode("source.test");
    private static final KernelRecord.SourceRef SOURCE = new KernelRecord.SourceRef(0, 0);
    private static final FactQuery.TypeSize QUERY = FactQuery.typeSize("foo",
            new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD = new EvidenceMethod(ProviderKind.BTF,
            EvidenceFamily.TYPE_INFO, new StableCode("btf.type_size"), java.util.Set.of(FactKind.TYPE_SIZE));
    private static final AnalysisRequest REQUEST = AnalysisRequest.of(QUERY);

    private static RecordProtocolSink sink() {
        return new RecordProtocolSink(REQUEST, ignored -> {}, true);
    }

    private static KernelRecord.CandidateRef candidate(long ordinal) {
        return new KernelRecord.CandidateRef(SOURCE, 0, 0, ordinal);
    }

    private static KernelRecord.ScalarCandidate value(long ordinal, long size) {
        return new KernelRecord.ScalarCandidate(QUERY, METHOD, candidate(ordinal),
                new FactValue.OffsetValue(UInt64.fromBits(size), OffsetBase.TYPE_SIZE),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(12)));
    }

    private static void begin(RecordProtocolSink sink) throws Exception {
        sink.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        sink.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
    }

    private static void ready(RecordProtocolSink sink) throws Exception {
        sink.accept(new KernelRecord.SourceEnd(SOURCE, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), List.of(), REASON));
    }

    @Test void rejectsWrongWinnerLevelPolicyAndTerminal() throws Exception {
        for (int fault = 0; fault < 4; fault++) {
            RecordProtocolSink checked = sink();
            begin(checked);
            checked.accept(value(0, 4));
            checked.accept(value(1, 4));
            ready(checked);
            if (fault == 3) {
                assertThrows(IllegalStateException.class, () -> checked.accept(
                        new KernelRecord.ProviderEnd(0, ProviderTerminalState.FAILED, REASON)));
                continue;
            }
            checked.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
            KernelRecord.FactEnd.Value forged = switch (fault) {
                case 0 -> new KernelRecord.FactEnd.Value(0, QUERY, candidate(1),
                        VerificationLevel.SINGLE_SOURCE, true);
                case 1 -> new KernelRecord.FactEnd.Value(0, QUERY, candidate(0),
                        VerificationLevel.CROSS_METHOD, true);
                default -> new KernelRecord.FactEnd.Value(0, QUERY, candidate(0),
                        VerificationLevel.SINGLE_SOURCE, false);
            };
            assertThrows(IllegalStateException.class, () -> checked.accept(forged));
        }
    }

    @Test void rejectsCandidateAfterFailedProbeAndDuplicateFactTerminal() throws Exception {
        RecordProtocolSink failed = sink();
        begin(failed);
        failed.accept(value(0, 4));
        failed.accept(new KernelRecord.SourceProbeState(QUERY, METHOD, SOURCE, 0, 0,
                KernelRecord.SourceProbeState.State.FAILED, REASON));
        assertThrows(IllegalStateException.class, () -> failed.accept(value(1, 4)));

        RecordProtocolSink duplicate = sink();
        begin(duplicate);
        duplicate.accept(value(0, 4));
        ready(duplicate);
        duplicate.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
        duplicate.accept(new KernelRecord.FactEnd.Value(0, QUERY, candidate(0),
                VerificationLevel.SINGLE_SOURCE, true));
        assertThrows(IllegalStateException.class, () -> duplicate.accept(
                new KernelRecord.FactEnd.Value(0, QUERY, candidate(0),
                        VerificationLevel.SINGLE_SOURCE, true)));
    }

    @Test void rejectsEvidenceMethodThatDoesNotMatchQuerySemantics() throws Exception {
        RecordProtocolSink checked = sink();
        begin(checked);
        EvidenceMethod wrong = new EvidenceMethod(ProviderKind.BTF, EvidenceFamily.TYPE_INFO,
                new StableCode("btf.member_offset"), java.util.Set.of(FactKind.TYPE_SIZE));
        assertThrows(IllegalStateException.class, () -> checked.accept(
                new KernelRecord.ScalarCandidate(QUERY, wrong, candidate(0),
                        new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                        new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(12)))));
    }
}
