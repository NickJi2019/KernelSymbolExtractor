package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReportProjectionBridge;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveredCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class KernelExtractorsTargetMergeTest {
    private static final FactQuery.TypeSize BTF = FactQuery.typeSize("cred", ProviderKind.BTF);
    private static final FactQuery.TypeSize CODE = FactQuery.typeSize("cred", ProviderKind.ARM64_DISASSEMBLY);

    @Test void emptyAndIncompatibleEvidenceHaveExplicitIncompleteNoInput() {
        for (List<FactReport> reports : List.of(List.<FactReport>of(), List.<FactReport>of(value(BTF, 8)))) {
            var result = completed(CODE, reports).result(CODE);
            assertEquals(FactState.NO_CANDIDATE, result.state());
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertTrue(result.attempts().stream().anyMatch(attempt -> attempt instanceof FactAttempt.NoInput
                    && attempt.reason().value().equals("merge.no_compatible_evidence")));
        }
    }

    @Test void targetSelectionFiltersValuesAndExcludedFailures() {
        var failed = ObjectReferenceFixtures.emptyReport(CODE, ProviderKind.ARM64_DISASSEMBLY,
                FactState.FAILED, ProviderTerminalState.FAILED);
        var reports = List.<FactReport>of(value(BTF, 8), value(CODE, 16), failed);
        var btf = completed(BTF, reports).result(BTF);
        assertTrue(btf.usable());
        assertEquals(8, btf.candidates().get(0).value().value().toBits());
        assertTrue(btf.candidates().get(0).evidence().stream().allMatch(e -> e.providerKind() == ProviderKind.BTF));
        var code = completed(CODE, List.of(value(BTF, 8), value(CODE, 16))).result(CODE);
        assertTrue(code.usable());
        assertEquals(16, code.candidates().get(0).value().value().toBits());
    }

    @Test void allowedProvidersAggregateEqualValuesAndRetainConflict() {
        var target = FactQuery.typeSize("cred");
        var same = completed(target, List.of(value(BTF, 8), value(CODE, 8))).result(target);
        assertTrue(same.usable());
        assertEquals(1, same.candidates().size());
        assertEquals(2, same.candidates().get(0).evidence().size());
        var conflict = completed(target, List.of(value(BTF, 8), value(CODE, 16))).result(target);
        assertEquals(FactState.CONFLICT, conflict.state());
        assertEquals(2, conflict.candidates().size());
        assertFalse(conflict.usable());
    }

    @Test void targetVerificationIsRecomputedFromEvidenceRatherThanOldSatisfiedFlag() {
        var strict = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var one = completed(strict, List.of(value(BTF, 8))).result(strict);
        assertEquals(FactState.VALUE, one.state());
        assertTrue(one.complete());
        assertFalse(one.candidates().get(0).policySatisfied());
        assertFalse(one.usable());
        assertTrue(completed(strict, List.of(value(BTF, 8), value(CODE, 8))).result(strict).usable());
    }

    @Test void changedVerificationUsesAvailableRawSupportingEvidence() {
        var original = value(BTF, 8);
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var own = original.result(BTF);
        var withDependency = new FactResult<>(own.state(), own.complete(), own.candidates(), own.attempts(),
                own.diagnostics(), List.of(new SupportingFact<>(dependency, value(dependency, 4).result(dependency))));
        var report = new ProviderFactReport(original.request(), original.producer(), ProviderKind.BTF,
                List.of(new FactEntry<>(BTF, withDependency)), original.sources(), original.attempts().get(0));
        var strict = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var result = completed(strict, List.of(report)).result(strict);
        assertEquals(FactState.VALUE, result.state());
        assertFalse(result.usable());
        assertFalse(result.candidates().get(0).policySatisfied());
        assertTrue(result.supportingFacts().get(0).result().usable());
    }

    @Test void unavailableDependencyVerificationRejectsTheWholeProjection() {
        var original = value(BTF, 8);
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var dependencyResult = new FactResult<FactValue.OffsetValue>(FactState.NO_CANDIDATE,
                true, List.of(), List.of(), List.of());
        var own = original.result(BTF);
        var withDependency = new FactResult<>(own.state(), own.complete(), own.candidates(),
                own.attempts(), own.diagnostics(), List.of(new SupportingFact<>(dependency, dependencyResult)));
        var report = new ProviderFactReport(original.request(), original.producer(), ProviderKind.BTF,
                List.of(new FactEntry<>(BTF, withDependency)), original.sources(), original.attempts().get(0));
        var strict = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(2));
        var outcome = KernelExtractors.merge(AnalysisRequest.of(strict, FactQuery.typeSize("unrelated")),
                List.of(report));
        var rejected = assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals(RejectionStage.REQUEST_VALIDATION, rejected.stage());
        assertEquals("merge.verification_unavailable", rejected.failure().detailCode().value());
    }

    @Test void partialProjectionRetainsDamageDiagnosticsAndRecoveryWithoutOrdinaryCandidates() {
        var attempt = ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        var source = new SourceAttempt(BTF.scope(), SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                SourceState.PARTIAL, new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("fixture.partial"),
                UInt64.fromBits(64), attempt);
        var reason = new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("fixture.btf_damage");
        var recovery = new RecoveredCandidate<>(BTF,
                new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                new RecoveryEvidence(ObjectReferenceFixtures.method(ProviderKind.BTF, FactKind.TYPE_SIZE),
                        source, ObjectReferenceFixtures.LOCATION, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE),
                new DamageObservation(reason, List.of(), List.of()));
        var partial = new FactResult<FactValue.OffsetValue>(FactState.PARTIAL, false, List.of(),
                List.of(), List.of(reason), List.of(), List.of(recovery));
        var report = new ProviderFactReport(AnalysisRequest.of(BTF), ObjectReferenceFixtures.PRODUCER,
                ProviderKind.BTF, List.of(new FactEntry<>(BTF, partial)), List.of(source), attempt);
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

    @Test void exactEmptyFailedAndInvalidResultsKeepTheirTerminalStates() {
        for (FactState state : List.of(FactState.FAILED, FactState.INVALID)) {
            var attempt = ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.FAILED);
            var report = new ProviderFactReport(AnalysisRequest.of(BTF), ObjectReferenceFixtures.PRODUCER,
                    ProviderKind.BTF, List.of(new FactEntry<>(BTF,
                            new FactResult<>(state, false, List.of(), List.of(), List.of()))), List.of(), attempt);
            var result = completed(BTF, List.of(report)).result(BTF);
            assertEquals(state, result.state());
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test void sameParentValueDoesNotHideConflictingSupportingFacts() {
        var dependency = FactQuery.typeSize("dependency", ProviderKind.BTF);
        var reports = new java.util.ArrayList<FactReport>();
        for (int size : List.of(4, 16)) {
            var parent = value(BTF, 8);
            var child = value(dependency, size);
            var own = parent.result(BTF);
            var result = new FactResult<>(own.state(), own.complete(), own.candidates(), own.attempts(),
                    own.diagnostics(), List.of(new SupportingFact<>(dependency, child.result(dependency))));
            reports.add(new ProviderFactReport(parent.request(), parent.producer(), ProviderKind.BTF,
                    List.of(new FactEntry<>(BTF, result)), parent.sources(), parent.attempts().get(0)));
        }
        var result = completed(BTF, reports).result(BTF);
        assertEquals(FactState.CONFLICT, result.state());
        assertFalse(result.usable());
        assertTrue(result.supportingFacts().stream().anyMatch(fact ->
                fact.query().equals(dependency) && fact.result().state() == FactState.CONFLICT));
    }

    @Test void excludingCodeFailureCannotEraseUnattributedBtfDiagnostics() {
        var query = FactQuery.typeSize("cred");
        var own = value(query, 8);
        var code = ObjectReferenceFixtures.provider(ProviderKind.ARM64_DISASSEMBLY, ProviderTerminalState.FAILED);
        var reason = new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("fixture.btf_invalid");
        var attempts = new java.util.ArrayList<>(own.result(query).attempts());
        attempts.add(new FactAttempt.FromProvider(query, code, FactAttempt.State.FAILED, code.reason()));
        var invalid = new FactResult<>(FactState.INVALID, false, own.result(query).candidates(), attempts,
                List.of(reason));
        var report = CombinedFactReportProjectionBridge.project(AnalysisRequest.of(query), own.producer(),
                java.util.Map.of(query, invalid), List.of(), List.of());
        var result = completed(BTF, List.of(report)).result(BTF);
        assertEquals(FactState.INVALID, result.state()); assertFalse(result.complete()); assertFalse(result.usable());
        assertTrue(result.diagnostics().contains(reason));
        assertEquals(1, result.candidates().size());
        assertTrue(result.attempts().stream().noneMatch(attempt -> attempt instanceof FactAttempt.FromProvider from
                && from.provider().kind() == ProviderKind.ARM64_DISASSEMBLY));
    }

    @Test void providerOnlyCodeObservationClosesOverItsActualDependencyLedger() {
        var query = FactQuery.memberOffset("task_struct", "fixture", ProviderKind.ARM64_DISASSEMBLY);
        var dependency = value(BTF, 8);
        var code = ObjectReferenceFixtures.provider(ProviderKind.ARM64_DISASSEMBLY, ProviderTerminalState.COMPLETED);
        var rule = CodeRules.memberOffset("task_struct", "fixture", CodePatterns.returnedLoad(
                "fixture", CodePatterns.argument(0), ScalarWidth.U32));
        var observation = new CodeRuleObservation(rule, CodeRuleObservation.Terminal.NO_MATCH, true,
                List.of(), List.of(new SupportingFact<>(BTF, dependency.result(BTF))));
        var attempt = new FactAttempt.FromProvider(query, code, FactAttempt.State.MISS, code.reason(),
                java.util.Optional.of(observation));
        var result = new FactResult<FactValue.OffsetValue>(FactState.NO_CANDIDATE, true, List.of(),
                List.of(attempt), List.of());
        var report = CombinedFactReportProjectionBridge.project(AnalysisRequest.of(query), dependency.producer(),
                java.util.Map.of(query, result), List.of(), List.of());
        assertTrue(report.sources().containsAll(dependency.sources()));
        assertTrue(report.attempts().containsAll(dependency.attempts()));
        var outcome = (ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(AnalysisRequest.of(query), List.of(report));
        assertTrue(outcome.report().sources().containsAll(dependency.sources()));
    }

    private static ProviderFactReport value(FactQuery.TypeSize query, long value) {
        boolean btf = query.providers().allows(ProviderKind.BTF);
        return ObjectReferenceFixtures.valueReport(query, value,
                btf ? ProviderKind.BTF : ProviderKind.ARM64_DISASSEMBLY,
                btf ? SourceKind.RAW_BTF : SourceKind.ARM64_IMAGE,
                btf ? DetectedFormat.RAW_BTF : DetectedFormat.ARM64_IMAGE);
    }
    private static CombinedFactReport completed(FactQuery.TypeSize target, List<? extends FactReport> reports) {
        var outcome = KernelExtractors.merge(AnalysisRequest.of(target), reports);
        return assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report() instanceof CombinedFactReport report
                ? report : fail("expected CombinedFactReport");
    }
}
