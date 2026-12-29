/*
 * Checks raw BTF record protocol validation rules.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** Tests validation of raw BTF candidate and terminal records. */
final class RawBtfRecordProtocolTest {
    private static final StableCode REASON = new StableCode("source.test");
    private static final KernelRecord.SourceRef SOURCE = new KernelRecord.SourceRef(0, 0);
    private static final FactQuery.TypeSize QUERY =
            FactQuery.typeSize("foo", new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD =
            new EvidenceMethod(
                    ProviderKind.BTF,
                    EvidenceFamily.TYPE_INFO,
                    new StableCode("btf.type_size"),
                    java.util.Set.of(FactKind.TYPE_SIZE));
    private static final AnalysisRequest REQUEST = AnalysisRequest.of(QUERY);

    /** Creates a record protocol sink for raw BTF test records. */
    private static RecordProtocolSink sink() {
        return new RecordProtocolSink(REQUEST, ignored -> {}, true);
    }

    /** Creates a candidate reference for the supplied ordinal. */
    private static KernelRecord.CandidateRef candidate(long ordinal) {
        return new KernelRecord.CandidateRef(SOURCE, 0, 0, ordinal);
    }

    /** Creates a scalar candidate record with the supplied size. */
    private static KernelRecord.ScalarCandidate value(long ordinal, long size) {
        return new KernelRecord.ScalarCandidate(
                QUERY,
                METHOD,
                candidate(ordinal),
                new FactValue.OffsetValue(UInt64.fromBits(size), OffsetBase.TYPE_SIZE),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(12)));
    }

    /** Begins the raw BTF candidate sequence. */
    private static void begin(RecordProtocolSink sink) throws Exception {
        sink.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        sink.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
    }

    /** Marks the raw BTF source ready for candidate records. */
    private static void ready(RecordProtocolSink sink) throws Exception {
        sink.accept(
                new KernelRecord.SourceEnd(
                        SOURCE,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        UInt64.fromBits(64),
                        List.of(),
                        REASON));
    }

    @Test
    void rejectsRecoveryWinnerWhenOrdinaryEvidenceExists() throws Exception {
        var damage = new DamageObservation(REASON, List.of(), List.of());
        try (var protocol = sink()) {
            begin(protocol);
            var first = value(0, 4);
            protocol.accept(new KernelRecord.RecoveryCandidate(
                    QUERY, METHOD, candidate(0), first.value(), first.location(),
                    RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE, damage));
            protocol.accept(new KernelRecord.SourceEnd(
                    SOURCE, DetectedFormat.RAW_BTF, SourceState.PARTIAL, UInt64.fromBits(64),
                    List.of(), REASON, List.of(damage)));
            var ordinary = new KernelRecord.SourceRef(0, 1);
            protocol.accept(new KernelRecord.SourceBegin(ordinary, SourceKind.RAW_BTF));
            protocol.accept(new KernelRecord.ScalarCandidate(
                    QUERY, METHOD, new KernelRecord.CandidateRef(ordinary, 0, 0, 0),
                    first.value(), first.location()));
            protocol.accept(new KernelRecord.SourceEnd(
                    ordinary, DetectedFormat.RAW_BTF, SourceState.READY,
                    UInt64.fromBits(64), List.of(), REASON));
            protocol.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
            assertThrows(IllegalStateException.class, () -> protocol.accept(
                    new KernelRecord.FactEnd.Value(
                            0, QUERY, candidate(0), VerificationLevel.SINGLE_SOURCE, true)));
        }
    }

    /** Checks rejection of incorrect winner, level, policy, and terminal records. */
    @Test
    void rejectsWrongWinnerLevelPolicyAndTerminal() throws Exception {
        for (int fault = 0; fault < 4; fault++) {
            RecordProtocolSink checked = sink();
            begin(checked);
            checked.accept(value(0, 4));
            checked.accept(value(1, 4));
            ready(checked);
            if (fault == 3) {
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                checked.accept(
                                        new KernelRecord.ProviderEnd(
                                                0, ProviderTerminalState.FAILED, REASON)));
                continue;
            }
            checked.accept(
                    new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
            KernelRecord.FactEnd.Value forged =
                    switch (fault) {
                        case 0 ->
                                new KernelRecord.FactEnd.Value(
                                        0,
                                        QUERY,
                                        candidate(1),
                                        VerificationLevel.SINGLE_SOURCE,
                                        true);
                        case 1 ->
                                new KernelRecord.FactEnd.Value(
                                        0,
                                        QUERY,
                                        candidate(0),
                                        VerificationLevel.CROSS_METHOD,
                                        true);
                        default ->
                                new KernelRecord.FactEnd.Value(
                                        0,
                                        QUERY,
                                        candidate(0),
                                        VerificationLevel.SINGLE_SOURCE,
                                        false);
                    };
            assertThrows(IllegalStateException.class, () -> checked.accept(forged));
        }
    }

    /** Checks rejection of candidates after a failed probe and duplicate fact terminals. */
    @Test
    void rejectsCandidateAfterFailedProbeAndDuplicateFactTerminal() throws Exception {
        RecordProtocolSink failed = sink();
        begin(failed);
        failed.accept(value(0, 4));
        failed.accept(
                new KernelRecord.SourceProbeState(
                        QUERY,
                        METHOD,
                        SOURCE,
                        0,
                        0,
                        KernelRecord.SourceProbeState.State.FAILED,
                        REASON));
        assertThrows(IllegalStateException.class, () -> failed.accept(value(1, 4)));

        RecordProtocolSink duplicate = sink();
        begin(duplicate);
        duplicate.accept(value(0, 4));
        ready(duplicate);
        duplicate.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
        duplicate.accept(
                new KernelRecord.FactEnd.Value(
                        0, QUERY, candidate(0), VerificationLevel.SINGLE_SOURCE, true));
        assertThrows(
                IllegalStateException.class,
                () ->
                        duplicate.accept(
                                new KernelRecord.FactEnd.Value(
                                        0,
                                        QUERY,
                                        candidate(0),
                                        VerificationLevel.SINGLE_SOURCE,
                                        true)));
    }

    /** Checks that evidence methods match the semantics of their queries. */
    @Test
    void rejectsEvidenceMethodThatDoesNotMatchQuerySemantics() throws Exception {
        RecordProtocolSink checked = sink();
        begin(checked);
        EvidenceMethod wrong =
                new EvidenceMethod(
                        ProviderKind.BTF,
                        EvidenceFamily.TYPE_INFO,
                        new StableCode("btf.member_offset"),
                        java.util.Set.of(FactKind.TYPE_SIZE));
        assertThrows(
                IllegalStateException.class,
                () ->
                        checked.accept(
                                new KernelRecord.ScalarCandidate(
                                        QUERY,
                                        wrong,
                                        candidate(0),
                                        new FactValue.OffsetValue(
                                                UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                                        new EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(24), UInt64.fromBits(12)))));
    }
}
