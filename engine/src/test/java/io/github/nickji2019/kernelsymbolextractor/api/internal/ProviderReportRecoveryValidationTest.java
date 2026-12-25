package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageRange;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProviderReportRecoveryValidationTest {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
    private static final ProbeSpec.BtfEnumValue PROBE = new ProbeSpec.BtfEnumValue("enumy", "value");

    @Test void partialRecoveryRequiresBoundDamageCompatibleValueAndInRangeRecord() {
        ExtractionRequestSet request = request();
        ProviderReport valid = report(recovery(PROBE, signed(7), location(24, 8), damage(80, 90)),
                damage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(request, valid));
        ProviderReport checkedDamageOnly = report(recovery(PROBE, signed(7), location(24, 8),
                RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE, checkedDamage(80, 90)),
                checkedDamage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(request, checkedDamageOnly));

        assertFalse(ProviderReportContractValidator.valid(request,
                report(recovery(PROBE, signed(7), location(24, 8), damage(70, 75)), damage(80, 90))));
        assertFalse(ProviderReportContractValidator.valid(request,
                report(recovery(PROBE, signed(7), location(120, 8), damage(80, 90)), damage(80, 90))));
        assertFalse(ProviderReportContractValidator.valid(request,
                report(recovery(PROBE, new FactValue.OffsetValue(UInt64.fromBits(7), OffsetBase.TYPE_SIZE),
                        location(24, 8), damage(80, 90)), damage(80, 90))));
    }

    @Test void partialDamageIsScopedBySubmittedProbeAndRecoveryMustMatchTheRequest() {
        ExtractionRequestSet enumRequest = request();
        ProviderReport enumReport = report(recovery(PROBE, signed(7), location(24, 8), damage(80, 90)),
                damage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(enumRequest, enumReport));

        ProbeSpec.MemberOffset memberProbe = new ProbeSpec.MemberOffset("enumy", List.of("value"));
        FactRequirement memberFact = new FactRequirement("fact.member",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true, List.of(memberProbe), List.of(),
                new VerificationPolicy.RequireIndependentFamilies(1));
        ProviderObservation.Miss miss = new ProviderObservation.Miss("fact.member", memberProbe,
                new StableCode("btf.not_found"));
        SourceReport source = source(List.of(miss), damage(80, 90));
        ProviderReport memberReport = new ProviderReport(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("provider.completed"), PRODUCER, List.of(), List.of(source));
        assertTrue(ProviderReportContractValidator.valid(
                new ExtractionRequestSet(List.of(memberFact)), memberReport));
        ProviderReport wrongRecoveryProbe = report(recovery(PROBE, signed(7), location(24, 8),
                damage(80, 90)), damage(80, 90));
        assertFalse(ProviderReportContractValidator.valid(
                new ExtractionRequestSet(List.of(memberFact)), wrongRecoveryProbe));
    }

    private static ExtractionRequestSet request() {
        FactRequirement fact = new FactRequirement("fact.enum", FactValueType.SignedType.instance(), true,
                List.of(PROBE), List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        return new ExtractionRequestSet(List.of(fact));
    }

    private static ProviderReport report(ProviderObservation.RecoveryCandidate recovery,
            DamageObservation sourceDamage) {
        return new ProviderReport(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("provider.completed"), PRODUCER, List.of(),
                List.of(source(List.of(recovery), sourceDamage)));
    }

    private static SourceReport source(List<ProviderObservation> observations, DamageObservation damage) {
        return new SourceReport(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, SourceState.PARTIAL,
                UInt64.fromBits(100), new StableCode("btf.partial"), List.of(), observations, List.of(damage));
    }

    private static ProviderObservation.RecoveryCandidate recovery(ProbeSpec probe, FactValue value,
            EvidenceLocation location, DamageObservation damage) {
        return new ProviderObservation.RecoveryCandidate("fact.enum", probe, value, location,
                RecoveryStatus.UNIQUENESS_UNRESOLVED, damage);
    }
    private static ProviderObservation.RecoveryCandidate recovery(ProbeSpec probe, FactValue value,
            EvidenceLocation location, RecoveryStatus status, DamageObservation damage) {
        return new ProviderObservation.RecoveryCandidate("fact.enum", probe, value, location, status, damage);
    }

    private static FactValue.SignedValue signed(long value) { return new FactValue.SignedValue(value); }
    private static EvidenceLocation location(long offset, long length) {
        return new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(offset), UInt64.fromBits(length));
    }
    private static DamageObservation damage(long start, long end) {
        return new DamageObservation(new StableCode("btf.unknown_suffix"), List.of(), List.of(
                new DamageRange(new CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                        location(start, end - start))));
    }
    private static DamageObservation checkedDamage(long start, long end) {
        return new DamageObservation(new StableCode("btf.malformed_string"), List.of(
                new DamageRange(new CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                        location(start, end - start))), List.of());
    }
}
