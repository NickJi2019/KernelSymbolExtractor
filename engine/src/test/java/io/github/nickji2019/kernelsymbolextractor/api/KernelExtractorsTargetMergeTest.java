/*
 * Checks target fact merging, filtering, and verification against reports.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Tests merging provider reports into target fact results. */
final class KernelExtractorsTargetMergeTest {
    private static final FactQuery.TypeSize BTF = FactQuery.typeSize("cred", ProviderKind.BTF);
    private static final FactQuery.TypeSize SYMBOL =
            FactQuery.typeSize("cred", ProviderKind.SYMBOL);

    /** Builds a provider report containing one type-size value. */
    private static ProviderFactReport value(FactQuery.TypeSize query, long value) {
        boolean btf = query.providers().allows(ProviderKind.BTF);
        return ObjectReferenceFixtures.valueReport(
                query,
                value,
                btf ? ProviderKind.BTF : ProviderKind.SYMBOL,
                btf ? SourceKind.RAW_BTF : SourceKind.ARM64_IMAGE,
                btf ? DetectedFormat.RAW_BTF : DetectedFormat.ARM64_IMAGE);
    }

    /** Builds a completed combined report for a target and its supporting reports. */
    private static CombinedFactReport completed(
            FactQuery.TypeSize target, List<? extends FactReport> reports) {
        var outcome = KernelExtractors.merge(AnalysisRequest.of(target), reports);
        return assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report()
                        instanceof CombinedFactReport report
                ? report
                : fail("expected CombinedFactReport");
    }

    /** Checks empty and incompatible evidence yields explicit incomplete no-input state. */
    @Test
    void emptyAndIncompatibleEvidenceHaveExplicitIncompleteNoInput() {
        for (List<FactReport> reports :
                List.of(List.<FactReport>of(), List.<FactReport>of(value(BTF, 8)))) {
            var result = completed(SYMBOL, reports).result(SYMBOL);
            assertEquals(FactState.NO_CANDIDATE, result.state());
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertTrue(
                    result.attempts().stream()
                            .anyMatch(
                                    attempt ->
                                            attempt instanceof FactAttempt.NoInput
                                                    && attempt.reason()
                                                            .value()
                                                            .equals(
                                                                    "merge.no_compatible_evidence")));
        }
    }

    /** Checks target selection filters values and failures from excluded providers. */
    @Test
    void targetSelectionFiltersValuesAndExcludedFailures() {
        var failed =
                ObjectReferenceFixtures.emptyReport(
                        SYMBOL,
                        ProviderKind.SYMBOL,
                        FactState.FAILED,
                        ProviderTerminalState.FAILED);
        var reports = List.<FactReport>of(value(BTF, 8), value(SYMBOL, 16), failed);
        var btf = completed(BTF, reports).result(BTF);
        assertTrue(btf.usable());
        assertEquals(8, btf.candidates().get(0).value().value().toBits());
        assertTrue(
                btf.candidates().get(0).evidence().stream()
                        .allMatch(e -> e.providerKind() == ProviderKind.BTF));
        var symbol = completed(SYMBOL, List.of(value(BTF, 8), value(SYMBOL, 16))).result(SYMBOL);
        assertTrue(symbol.usable());
        assertEquals(16, symbol.candidates().get(0).value().value().toBits());
    }

    /** Checks allowed providers aggregate equal values while preserving conflicts. */
    @Test
    void allowedProvidersAggregateEqualValuesAndRetainConflict() {
        var target = FactQuery.typeSize("cred");
        var same = completed(target, List.of(value(BTF, 8), value(SYMBOL, 8))).result(target);
        assertTrue(same.usable());
        assertEquals(1, same.candidates().size());
        assertEquals(2, same.candidates().get(0).evidence().size());
        var conflict = completed(target, List.of(value(BTF, 8), value(SYMBOL, 16))).result(target);
        assertEquals(FactState.CONFLICT, conflict.state());
        assertEquals(2, conflict.candidates().size());
        assertFalse(conflict.usable());
    }

    /**
     * Checks target verification is recomputed from evidence rather than a prior satisfied flag.
     */
    @Test
    void targetVerificationIsRecomputedFromEvidenceRatherThanOldSatisfiedFlag() {
        var strict =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var one = completed(strict, List.of(value(BTF, 8))).result(strict);
        assertEquals(FactState.VALUE, one.state());
        assertTrue(one.complete());
        assertFalse(one.candidates().get(0).policySatisfied());
        assertFalse(one.usable());
        assertTrue(
                completed(strict, List.of(value(BTF, 8), value(SYMBOL, 8)))
                        .result(strict)
                        .usable());
    }

    /** Checks changed verification uses available raw supporting evidence. */
    @Test
    void changedVerificationUsesAvailableRawSupportingEvidence() {
        var original = value(BTF, 8);
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var own = original.result(BTF);
        var withDependency =
                new FactResult<>(
                        own.state(),
                        own.complete(),
                        own.candidates(),
                        own.attempts(),
                        own.diagnostics(),
                        List.of(
                                new SupportingFact<>(
                                        dependency, value(dependency, 4).result(dependency))));
        var report =
                new ProviderFactReport(
                        original.request(),
                        original.producer(),
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(BTF, withDependency)),
                        original.sources(),
                        original.attempts().get(0));
        var strict =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var result = completed(strict, List.of(report)).result(strict);
        assertEquals(FactState.VALUE, result.state());
        assertFalse(result.usable());
        assertFalse(result.candidates().get(0).policySatisfied());
        assertTrue(result.supportingFacts().get(0).result().usable());
    }

    /** Checks unavailable dependency verification rejects the full projection. */
    @Test
    void unavailableDependencyVerificationRejectsTheWholeProjection() {
        var original = value(BTF, 8);
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var dependencyResult =
                new FactResult<FactValue.OffsetValue>(
                        FactState.NO_CANDIDATE, true, List.of(), List.of(), List.of());
        var own = original.result(BTF);
        var withDependency =
                new FactResult<>(
                        own.state(),
                        own.complete(),
                        own.candidates(),
                        own.attempts(),
                        own.diagnostics(),
                        List.of(new SupportingFact<>(dependency, dependencyResult)));
        var report =
                new ProviderFactReport(
                        original.request(),
                        original.producer(),
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(BTF, withDependency)),
                        original.sources(),
                        original.attempts().get(0));
        var strict =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var outcome =
                KernelExtractors.merge(
                        AnalysisRequest.of(strict, FactQuery.typeSize("unrelated")),
                        List.of(report));
        var rejected = assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals(RejectionStage.REQUEST_VALIDATION, rejected.stage());
        assertEquals("merge.verification_unavailable", rejected.failure().detailCode().value());
    }

    /** Checks partial projection retains damage diagnostics and recovery information. */
    @Test
    void partialProjectionRetainsDamageDiagnosticsAndRecoveryWithoutOrdinaryCandidates() {
        var attempt =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        var source =
                new SourceAttempt(
                        BTF.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.PARTIAL,
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "fixture.partial"),
                        UInt64.fromBits(64),
                        attempt);
        var reason =
                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                        "fixture.btf_damage");
        var recovery =
                new RecoveredCandidate<>(
                        BTF,
                        new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                        new RecoveryEvidence(
                                ObjectReferenceFixtures.method(
                                        ProviderKind.BTF, FactKind.TYPE_SIZE),
                                source,
                                ObjectReferenceFixtures.LOCATION,
                                RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE),
                        new DamageObservation(reason, List.of(), List.of()));
        var partial =
                new FactResult<FactValue.OffsetValue>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(reason),
                        List.of(),
                        List.of(recovery));
        var report =
                new ProviderFactReport(
                        AnalysisRequest.of(BTF),
                        ObjectReferenceFixtures.PRODUCER,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(BTF, partial)),
                        List.of(source),
                        attempt);
        var result = completed(BTF, List.of(report)).result(BTF);
        assertEquals(FactState.PARTIAL, result.state());
        assertFalse(result.complete());
        assertFalse(result.usable());
        assertTrue(result.candidates().isEmpty());
        assertEquals(List.of(reason), result.diagnostics());
        assertEquals(1, result.recoveredCandidates().size());
        assertEquals(recovery.value(), result.recoveredCandidates().get(0).value());
        assertEquals(recovery.damage(), result.recoveredCandidates().get(0).damage());
    }

    /** Checks empty, failed, and invalid results retain their exact terminal states. */
    @Test
    void exactEmptyFailedAndInvalidResultsKeepTheirTerminalStates() {
        for (FactState state : List.of(FactState.FAILED, FactState.INVALID)) {
            var attempt =
                    ObjectReferenceFixtures.provider(
                            ProviderKind.BTF, ProviderTerminalState.FAILED);
            var report =
                    new ProviderFactReport(
                            AnalysisRequest.of(BTF),
                            ObjectReferenceFixtures.PRODUCER,
                            ProviderKind.BTF,
                            List.of(
                                    new FactEntry<>(
                                            BTF,
                                            new FactResult<>(
                                                    state, false, List.of(), List.of(),
                                                    List.of()))),
                            List.of(),
                            attempt);
            var result = completed(BTF, List.of(report)).result(BTF);
            assertEquals(state, result.state());
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    /** Checks equal parent values do not conceal conflicting supporting facts. */
    @Test
    void sameParentValueDoesNotHideConflictingSupportingFacts() {
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var reports = new java.util.ArrayList<FactReport>();
        for (int size : List.of(4, 16)) {
            var parent = value(BTF, 8);
            var child = value(dependency, size);
            var own = parent.result(BTF);
            var result =
                    new FactResult<>(
                            own.state(),
                            own.complete(),
                            own.candidates(),
                            own.attempts(),
                            own.diagnostics(),
                            List.of(new SupportingFact<>(dependency, child.result(dependency))));
            reports.add(
                    new ProviderFactReport(
                            parent.request(),
                            parent.producer(),
                            ProviderKind.BTF,
                            List.of(new FactEntry<>(BTF, result)),
                            parent.sources(),
                            parent.attempts().get(0)));
        }
        var result = completed(BTF, reports).result(BTF);
        assertEquals(FactState.CONFLICT, result.state());
        assertFalse(result.usable());
        assertTrue(
                result.supportingFacts().stream()
                        .anyMatch(
                                fact ->
                                        fact.query().equals(dependency)
                                                && fact.result().state() == FactState.CONFLICT));
    }

    /** Checks excluded symbol failures do not erase unattributed BTF diagnostics. */
    @Test
    void excludingSymbolFailureCannotEraseUnattributedBtfDiagnostics() {
        var query = FactQuery.typeSize("cred");
        var own = value(query, 8);
        var symbol =
                ObjectReferenceFixtures.provider(ProviderKind.SYMBOL, ProviderTerminalState.FAILED);
        var reason =
                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                        "fixture.btf_invalid");
        var attempts = new java.util.ArrayList<>(own.result(query).attempts());
        attempts.add(
                new FactAttempt.FromProvider(
                        query, symbol, FactAttempt.State.FAILED, symbol.reason()));
        var invalid =
                new FactResult<>(
                        FactState.INVALID,
                        false,
                        own.result(query).candidates(),
                        attempts,
                        List.of(reason));
        var report =
                CombinedFactReportProjectionBridge.project(
                        AnalysisRequest.of(query),
                        own.producer(),
                        java.util.Map.of(query, invalid),
                        List.of(),
                        List.of());
        var result = completed(BTF, List.of(report)).result(BTF);
        assertEquals(FactState.INVALID, result.state());
        assertFalse(result.complete());
        assertFalse(result.usable());
        assertTrue(result.diagnostics().contains(reason));
        assertEquals(1, result.candidates().size());
        assertTrue(
                result.attempts().stream()
                        .noneMatch(
                                attempt ->
                                        attempt instanceof FactAttempt.FromProvider from
                                                && from.provider().kind() == ProviderKind.SYMBOL));
    }
}
