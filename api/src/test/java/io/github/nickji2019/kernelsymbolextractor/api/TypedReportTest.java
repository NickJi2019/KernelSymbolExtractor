package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import org.junit.jupiter.api.Test;

final class TypedReportTest {
    private final ExtractorBuildIdentity producer = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);
    private final ProbeSpec.BtfMemberOffset member = new ProbeSpec.BtfMemberOffset("task_struct", List.of("pid"));
    private final EvidenceLocation location = new EvidenceLocation.ArtifactByteRange(
            UInt64.fromBits(8), UInt64.fromBits(4));

    private ExtractionRequestSet request(ProbeSpec probe, String key) {
        FactValueType type = probe instanceof ProbeSpec.SymbolAddress
                ? new FactValueType.AddressType(AddressSpace.TEXT_RELATIVE)
                : new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER);
        return new ExtractionRequestSet(List.of(new FactRequirement(key, type, true,
                List.of(probe), List.of(), new VerificationPolicy.RequireIndependentFamilies(1))));
    }
    private SourceReport source(SourceState state, ProviderObservation... observations) {
        return new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, state,
                UInt64.fromBits(64), new StableCode("test.source"), List.of(), List.of(observations));
    }
    private ProviderReport run(ProviderKind kind, SourceReport... sources) {
        return new ProviderReport(kind, ProviderTerminalState.COMPLETED, new StableCode("test.provider"),
                producer, List.of(), List.of(sources));
    }

    @Test void typedBtfGetterKeepsValueAndUnavailableSourceTogether() {
        ExtractionRequestSet request = request(member, "pid");
        BtfReport report = new BtfReport(request, producer, run(ProviderKind.BTF,
                source(SourceState.READY, new ProviderObservation.Candidate("pid", member,
                        new FactValue.OffsetValue(UInt64.fromBits(1496), OffsetBase.STRUCT_MEMBER),
                        location, List.of())),
                source(SourceState.READ_FAILED, new ProviderObservation.Unavailable("pid", member,
                        new StableCode("input.read_failed")))));
        MemberOffsetResults memberOffsets = report;
        ProbeLookup<FactValue.OffsetValue> result = memberOffsets.memberOffset("task_struct", List.of("pid"));
        assertEquals(UInt64.fromBits(1496),
                ((ProbeLookup.Value<FactValue.OffsetValue>) result.candidateResolution()).value().value());
        assertEquals(2, result.sources().size());
        assertInstanceOf(SourceProbeResult.Candidates.class, result.sources().get(0));
        assertInstanceOf(SourceProbeResult.Unavailable.class, result.sources().get(1));
        assertEquals(SourceState.READ_FAILED, result.sources().get(1).state());
        assertInstanceOf(ProbeLookup.NotRequested.class,
                report.typeSize("cred").candidateResolution());
    }

    @Test void multipleCandidatesInOneSourceRemainConflict() {
        ProbeSpec.SymbolAddress probe = new ProbeSpec.SymbolAddress("init_task", AddressSpace.TEXT_RELATIVE);
        ExtractionRequestSet request = request(probe, "init_task");
        FactValue.AddressValue four = new FactValue.AddressValue(UInt64.fromBits(4), AddressSpace.TEXT_RELATIVE);
        FactValue.AddressValue eight = new FactValue.AddressValue(UInt64.fromBits(8), AddressSpace.TEXT_RELATIVE);
        SymbolReport report = new SymbolReport(request, producer, run(ProviderKind.SYMBOL,
                source(SourceState.READY,
                        new ProviderObservation.Candidate("init_task", probe, four, location, List.of()),
                        new ProviderObservation.Candidate("init_task", probe, eight, location, List.of()))));
        ProbeLookup<FactValue.AddressValue> result = report.addressOf("init_task", AddressSpace.TEXT_RELATIVE);
        assertEquals(List.of(four, eight),
                ((ProbeLookup.Conflict<FactValue.AddressValue>) result.candidateResolution()).values());
        assertEquals(2, ((SourceProbeResult.Candidates<FactValue.AddressValue>)
                result.sources().get(0)).values().size());
    }

    @Test void hardFailureRejectsReadySourceCandidateAtConstruction() {
        ExtractionRequestSet request = request(member, "pid");
        ProviderReport run = new ProviderReport(ProviderKind.BTF,
                ProviderTerminalState.FAILED, new StableCode("btf.malformed"), producer,
                List.of(), List.of(
                    source(SourceState.READY, new ProviderObservation.Candidate("pid", member,
                        new FactValue.OffsetValue(UInt64.fromBits(1496), OffsetBase.STRUCT_MEMBER),
                        location, List.of())),
                    source(SourceState.BTF_CORRUPT, new ProviderObservation.Failed("pid", member,
                        new StableCode("btf.malformed")))));
        assertThrows(ModelConstructionException.class, () -> new BtfReport(request, producer, run));
    }

    @Test void providerKindAndProducerMustMatchItsReport() {
        ExtractionRequestSet request = request(member, "pid");
        ProviderReport symbol = run(ProviderKind.SYMBOL, source(SourceState.READY,
                new ProviderObservation.Miss("pid", member, new StableCode("missing"))));
        assertThrows(ModelConstructionException.class,
                () -> new BtfReport(request, producer, symbol));
        ExtractorBuildIdentity other = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:other", "0.1.0", null, SourceTreeState.UNKNOWN);
        assertThrows(ModelConstructionException.class,
                () -> new BtfReport(request, other, run(ProviderKind.BTF,
                        source(SourceState.READY, new ProviderObservation.Miss("pid", member,
                                new StableCode("missing"))))));
    }

    @Test void nonReadyCandidateIsRejectedAtConstruction() {
        ExtractionRequestSet request = request(member, "pid");
        assertThrows(ModelConstructionException.class, () -> new BtfReport(request, producer,
                run(ProviderKind.BTF, source(SourceState.READ_FAILED,
                    new ProviderObservation.Candidate("pid", member,
                        new FactValue.OffsetValue(UInt64.fromBits(1496), OffsetBase.STRUCT_MEMBER),
                        location, List.of())))));
    }

    @Test void repeatedProbeWithDifferentEvidenceLocationIsRejectedAtConstruction() {
        FactRequirement first = request(member, "first").facts().get(0);
        FactRequirement second = request(member, "second").facts().get(0);
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(first, second));
        FactValue.OffsetValue value = new FactValue.OffsetValue(UInt64.fromBits(1496),
                OffsetBase.STRUCT_MEMBER);
        EvidenceLocation other = new EvidenceLocation.ArtifactByteRange(
                UInt64.fromBits(16), UInt64.fromBits(4));
        assertThrows(ModelConstructionException.class, () -> new BtfReport(request, producer,
                run(ProviderKind.BTF, source(SourceState.READY,
                        new ProviderObservation.Candidate("first", member, value, location, List.of()),
                        new ProviderObservation.Candidate("second", member, value, other, List.of())))));
    }

    @Test void candidateViewUsesFactKeyAndCachesOneImmutableResultPerReport() throws Exception {
        FactRequirement allowed = new FactRequirement("allowed",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(member), List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        FactRequirement blocked = new FactRequirement("blocked",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(member), List.of(ValueConstraint.NonZero.instance()),
                new VerificationPolicy.RequireIndependentFamilies(1));
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(allowed, blocked));
        FactValue.OffsetValue zero = new FactValue.OffsetValue(UInt64.fromBits(0),
                OffsetBase.STRUCT_MEMBER);
        BtfReport report = new BtfReport(request, producer, run(ProviderKind.BTF,
                source(SourceState.READY,
                    new ProviderObservation.Candidate("allowed", member, zero, location, List.of()),
                    new ProviderObservation.Candidate("blocked", member, zero, location, List.of()))));
        CandidateResult<FactValue> value = (CandidateResult<FactValue>) report.fact("allowed");
        assertEquals(FactState.VALUE, value.state());
        assertEquals(zero, value.candidates().get(0).value());
        assertEquals(VerificationLevel.SINGLE_SOURCE, value.candidates().get(0).confidence());
        assertEquals(FactState.INVALID, ((CandidateResult<?>) report.fact("blocked")).state());
        assertInstanceOf(FactLookup.NotRequested.class, report.fact("missing"));
        assertSame(value, report.fact("allowed"));
        Object[] concurrent = new Object[12];
        Thread[] threads = new Thread[concurrent.length];
        for (int index = 0; index < threads.length; index++) {
            final int at = index;
            threads[index] = new Thread(() -> concurrent[at] = report.fact("allowed"));
            threads[index].start();
        }
        for (Thread thread : threads) thread.join();
        for (Object found : concurrent) assertSame(value, found);
        assertEquals(report, new BtfReport(request, producer, report.provider()));
        assertEquals(report.hashCode(), new BtfReport(request, producer, report.provider()).hashCode());
    }

    @Test void derivedFactHasExplicitUnsupportedCandidateView() {
        ProbeSpec.BtfTypeSize size = new ProbeSpec.BtfTypeSize("cred");
        FactRequirement base = new FactRequirement("base", new FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                true, List.of(size), List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        FactRequirement derived = new FactRequirement("derived",
                new FactValueType.OffsetType(OffsetBase.TYPE_SIZE), true,
                List.of(size, new ProbeSpec.DerivedExpression(new CheckedExpression.Reference("base"))),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(base, derived));
        FactValue.OffsetValue sizeValue = new FactValue.OffsetValue(UInt64.fromBits(176), OffsetBase.TYPE_SIZE);
        BtfReport report = new BtfReport(request, producer, run(ProviderKind.BTF,
                source(SourceState.READY,
                    new ProviderObservation.Candidate("base", size, sizeValue, location, List.of()),
                    new ProviderObservation.Candidate("derived", size, sizeValue, location, List.of()))));
        CandidateResult<FactValue> result = (CandidateResult<FactValue>) report.fact("derived");
        assertEquals(FactState.UNSUPPORTED, result.state());
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        assertEquals(List.of(new StableCode("candidate.derived_projection_unavailable")),
                result.diagnostics());
    }

    @Test void providerCandidateBudgetAcceptsBoundaryAndRejectsNextObservation() {
        ExtractionRequestSet request = request(member, "pid");
        List<ProviderObservation> observations = new java.util.ArrayList<>();
        for (int index = 0; index < 256; index++)
            observations.add(new ProviderObservation.Candidate("pid", member,
                    new FactValue.OffsetValue(UInt64.fromBits(index), OffsetBase.STRUCT_MEMBER),
                    location, List.of()));
        SourceReport source = new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), new StableCode("source.ready"),
                List.of(), observations);
        BtfReport accepted = new BtfReport(request, producer, run(ProviderKind.BTF, source));
        assertEquals(256, ((CandidateResult<?>) accepted.fact("pid")).candidates().size());
        observations.add(new ProviderObservation.Candidate("pid", member,
                new FactValue.OffsetValue(UInt64.fromBits(256), OffsetBase.STRUCT_MEMBER),
                location, List.of()));
        SourceReport excess = new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), new StableCode("source.ready"),
                List.of(), observations);
        assertThrows(ModelConstructionException.class,
                () -> new BtfReport(request, producer, run(ProviderKind.BTF, excess)));
    }

    @Test void notRequestedCannotCarrySourceOutcomes() {
        assertThrows(ModelConstructionException.class, () -> new ProbeLookup<>(
                new ProbeLookup.NotRequested<FactValue.OffsetValue>(),
                List.of(new SourceProbeResult.Unavailable<FactValue.OffsetValue>(
                        SourceState.READ_FAILED, new StableCode("input.read_failed")))));
    }
}
