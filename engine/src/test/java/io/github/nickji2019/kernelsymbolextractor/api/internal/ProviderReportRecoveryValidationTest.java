/*
 * Tests recovery-candidate validation against request scope, values, locations, and damage.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks provider report validation for partial recovery candidates. */
final class ProviderReportRecoveryValidationTest {
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
    private static final ProbeSpec.BtfEnumValue PROBE =
            new ProbeSpec.BtfEnumValue("enumy", "value");

    /** Creates the extraction request used by recovery validation cases. */
    private static ExtractionRequestSet request() {
        FactRequirement fact =
                new FactRequirement(
                        "fact.enum",
                        FactValueType.SignedType.instance(),
                        true,
                        List.of(PROBE),
                        List.of(),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        return new ExtractionRequestSet(List.of(fact));
    }

    /** Builds a provider report containing one recovery candidate and source-level damage. */
    private static ProviderReport report(
            ProviderObservation.RecoveryCandidate recovery, DamageObservation sourceDamage) {
        return new ProviderReport(
                ProviderKind.BTF,
                ProviderTerminalState.COMPLETED,
                new StableCode("provider.completed"),
                PRODUCER,
                List.of(),
                List.of(source(List.of(recovery), sourceDamage)));
    }

    /** Creates a source report from observations and optional damage. */
    private static SourceReport source(
            List<ProviderObservation> observations, DamageObservation damage) {
        return new SourceReport(
                SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF,
                SourceState.PARTIAL,
                UInt64.fromBits(100),
                new StableCode("btf.partial"),
                List.of(),
                observations,
                List.of(damage));
    }

    /** Builds a recovery candidate with its probe, value, evidence, and damage. */
    private static ProviderObservation.RecoveryCandidate recovery(
            ProbeSpec probe, FactValue value, EvidenceLocation location, DamageObservation damage) {
        return new ProviderObservation.RecoveryCandidate(
                "fact.enum", probe, value, location, RecoveryStatus.UNIQUENESS_UNRESOLVED, damage);
    }

    /** Builds a recovery candidate with an explicit recovery status. */
    private static ProviderObservation.RecoveryCandidate recovery(
            ProbeSpec probe,
            FactValue value,
            EvidenceLocation location,
            RecoveryStatus status,
            DamageObservation damage) {
        return new ProviderObservation.RecoveryCandidate(
                "fact.enum", probe, value, location, status, damage);
    }

    /** Creates a signed fact value for recovery fixtures. */
    private static FactValue.SignedValue signed(long value) {
        return new FactValue.SignedValue(value);
    }

    /** Creates an artifact range location with the given start and length. */
    private static EvidenceLocation location(long offset, long length) {
        return new EvidenceLocation.ArtifactByteRange(
                UInt64.fromBits(offset), UInt64.fromBits(length));
    }

    /** Creates a damage observation spanning the supplied half-open range. */
    private static DamageObservation damage(long start, long end) {
        return new DamageObservation(
                new StableCode("btf.unknown_suffix"),
                List.of(),
                List.of(
                        new DamageRange(
                                new CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                                location(start, end - start))));
    }

    /** Creates a checked damage observation for the supplied half-open range. */
    private static DamageObservation checkedDamage(long start, long end) {
        return new DamageObservation(
                new StableCode("btf.malformed_string"),
                List.of(
                        new DamageRange(
                                new CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                                location(start, end - start))),
                List.of());
    }

    /** Verifies partial recovery requires compatible damage binding, value, and record bounds. */
    @Test
    void partialRecoveryRequiresBoundDamageCompatibleValueAndInRangeRecord() {
        ExtractionRequestSet request = request();
        ProviderReport valid =
                report(recovery(PROBE, signed(7), location(24, 8), damage(80, 90)), damage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(request, valid));
        ProviderReport checkedDamageOnly =
                report(
                        recovery(
                                PROBE,
                                signed(7),
                                location(24, 8),
                                RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE,
                                checkedDamage(80, 90)),
                        checkedDamage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(request, checkedDamageOnly));

        assertFalse(
                ProviderReportContractValidator.valid(
                        request,
                        report(
                                recovery(PROBE, signed(7), location(24, 8), damage(70, 75)),
                                damage(80, 90))));
        assertFalse(
                ProviderReportContractValidator.valid(
                        request,
                        report(
                                recovery(PROBE, signed(7), location(120, 8), damage(80, 90)),
                                damage(80, 90))));
        assertFalse(
                ProviderReportContractValidator.valid(
                        request,
                        report(
                                recovery(
                                        PROBE,
                                        new FactValue.OffsetValue(
                                                UInt64.fromBits(7), OffsetBase.TYPE_SIZE),
                                        location(24, 8),
                                        damage(80, 90)),
                                damage(80, 90))));
    }

    /**
     * Verifies partial damage is scoped to its submitted probe and recovery candidates match the
     * request.
     */
    @Test
    void partialDamageIsScopedBySubmittedProbeAndRecoveryMustMatchTheRequest() {
        ExtractionRequestSet enumRequest = request();
        ProviderReport enumReport =
                report(recovery(PROBE, signed(7), location(24, 8), damage(80, 90)), damage(80, 90));
        assertTrue(ProviderReportContractValidator.valid(enumRequest, enumReport));

        ProbeSpec.MemberOffset memberProbe = new ProbeSpec.MemberOffset("enumy", List.of("value"));
        FactRequirement memberFact =
                new FactRequirement(
                        "fact.member",
                        new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                        true,
                        List.of(memberProbe),
                        List.of(),
                        new VerificationPolicy.RequireIndependentFamilies(1));
        ProviderObservation.Miss miss =
                new ProviderObservation.Miss(
                        "fact.member", memberProbe, new StableCode("btf.not_found"));
        SourceReport source = source(List.of(miss), damage(80, 90));
        ProviderReport memberReport =
                new ProviderReport(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("provider.completed"),
                        PRODUCER,
                        List.of(),
                        List.of(source));
        assertTrue(
                ProviderReportContractValidator.valid(
                        new ExtractionRequestSet(List.of(memberFact)), memberReport));
        ProviderReport wrongRecoveryProbe =
                report(recovery(PROBE, signed(7), location(24, 8), damage(80, 90)), damage(80, 90));
        assertFalse(
                ProviderReportContractValidator.valid(
                        new ExtractionRequestSet(List.of(memberFact)), wrongRecoveryProbe));
    }
}
