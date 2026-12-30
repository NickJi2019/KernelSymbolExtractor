/*
 * Checks predicate witness selection and the evidence required to establish true or false code
 * predicates.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import static io.github.nickji2019.kernelsymbolextractor.testing.CodeSources.bytes;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.QuerySemantics;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;

/** Exercises evidence requirements for code predicates and their witness selections. */
class CodePredicateEvidenceTest {
    private static final StableCode NONE = new StableCode("none");
    private static final FactQuery.CodePredicate Q = FactQuery.codePredicate("reads.sp_el0");
    private final ExtractorBuildIdentity producer =
            BuildIdentityProvider.INSTANCE.current(getClass().getClassLoader());
    private final CodePredicateRule rule =
            CodeRules.codePredicate(
                    Q.key(),
                    exists(
                            scope("remove_waiter"),
                            systemRegisterRead(CodeRoot.SystemRegister.SP_EL0)));
    private final ProviderAttempt provider =
            new ProviderAttempt(
                    ProviderKind.ARM64_DISASSEMBLY,
                    ProviderTerminalState.COMPLETED,
                    NONE,
                    producer,
                    List.of());
    private final SourceAttempt source =
            new SourceAttempt(
                    Q.scope(),
                    SourceKind.ARM64_IMAGE,
                    DetectedFormat.ARM64_IMAGE,
                    SourceState.READY,
                    NONE,
                    u(512),
                    provider);

    /** Creates an unsigned value from the supplied integer. */
    private static UInt64 u(long n) {
        return UInt64.fromBits(n);
    }

    /** Creates a code-rule observation carrying the requested predicate value. */
    private CodeRuleObservation observation(boolean value) {
        var origin =
                new ResourceOrigin(
                        TestSources.borrow(bytes(new byte[512])),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        u(0),
                        u(512),
                        List.of(),
                        List.of());
        var witnesses =
                value
                        ? List.of(witness(true, List.of(u(256))), witness(true, List.of(u(260))))
                        : List.of(witness(false, List.of(u(256), u(260))));
        var status = value ? CodeSemanticProof.Status.SATISFIED : CodeSemanticProof.Status.REFUTED;
        var proof =
                new CodeSemanticProof(
                        status,
                        NONE,
                        Optional.empty(),
                        List.of(u(260)),
                        true,
                        witnesses,
                        List.of(
                                new CodeSemanticProof.Obligation(
                                        scope("remove_waiter"), "Exists", status, true, NONE)));
        return new CodeRuleObservation(
                rule,
                CodeRuleObservation.Terminal.MATCH,
                true,
                List.of(
                        new CodeWordRecord(u(256), u(256), value ? 0xd5384108 : 0xd503201f),
                        new CodeWordRecord(u(260), u(260), 0xd65f03c0)),
                List.of(),
                Optional.of(new CodeAddressMapping.LinuxImage(origin, u(512))),
                Optional.of(proof));
    }

    /** Creates a semantic witness for the requested value and instruction sites. */
    private static CodeSemanticProof.Witness witness(boolean value, List<UInt64> sites) {
        return new CodeSemanticProof.Witness(Map.of(), sites, Map.of(), Optional.of(value));
    }

    /** Creates a flag result with the selected predicate witnesses and optional source attempt. */
    private FactResult<FactValue.FlagValue> result(
            CodeRuleObservation obs, boolean value, List<Integer> selection, boolean withAttempt) {
        var evidence =
                new CandidateEvidence(
                        FactKind.CODE_PREDICATE,
                        EvidenceMethod.forQuery(provider.kind(), Q),
                        source,
                        new EvidenceLocation.Derived("code.predicate"),
                        List.of(),
                        Optional.of(obs),
                        Optional.of(new CodeWitnessSelection(selection)));
        var candidate =
                new ValueCandidate<>(
                        new FactValue.FlagValue(value),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(evidence));
        return new FactResult<>(
                FactState.VALUE,
                obs.complete(),
                List.of(candidate),
                withAttempt
                        ? List.of(
                                new FactAttempt.FromSource(
                                        Q,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        NONE,
                                        Optional.empty(),
                                        Optional.of(obs)))
                        : List.of(),
                List.of());
    }

    /** Verifies that a selected support group agrees with the boolean and query. */
    @Test
    void selectionMayGroupWitnessesOfTheBooleanAndMatchesTheQuery() {
        var obs = observation(true);
        assertDoesNotThrow(() -> new FactEntry<>(Q, result(obs, true, List.of(0, 1), true)));
        assertDoesNotThrow(() -> new FactEntry<>(Q, result(obs, true, List.of(0), true)));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactEntry<>(Q, result(obs, false, List.of(0, 1), true)));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactEntry<>(Q, result(obs, true, List.of(0, 1), false)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactEntry<>(
                                FactQuery.codePredicate("another"),
                                result(obs, true, List.of(0, 1), true)));
        assertFalse(QuerySemantics.sameFact(Q, FactQuery.codePredicate("another")));
        assertTrue(
                QuerySemantics.sameFact(
                        Q,
                        FactQuery.codePredicate(
                                Q.key(), new VerificationPolicy.RequireIndependentFamilies(2))));
    }

    /** Verifies that false candidate is preserved by provider report and pure merge. */
    @Test
    void falseCandidateIsPreservedByProviderReportAndPureMerge() {
        var obs = observation(false);
        var result = result(obs, false, List.of(0), true);
        var request = AnalysisRequest.of(Q);
        var report =
                new ProviderFactReport(
                        request,
                        producer,
                        provider.kind(),
                        List.of(new FactEntry<>(Q, result)),
                        List.of(source),
                        provider);
        var merged = CombinedFactReport.merge(request, producer, List.of(report, report));
        assertTrue(merged.result(Q).usable());
        assertFalse(merged.result(Q).candidates().get(0).value().value());
        var projected =
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        KernelExtractors.merge(request, List.of(merged)));
        assertFalse(
                ((CombinedFactReport) projected.report())
                        .result(Q)
                        .candidates()
                        .get(0)
                        .value()
                        .value());
    }

    /** Verifies that absence requires closed nonempty full domain support. */
    @Test
    void absenceRequiresClosedNonemptyFullDomainSupport() {
        assertThrows(ModelConstructionException.class, () -> witness(false, List.of()));
        var obs = observation(false);
        var proof = obs.semanticProof().orElseThrow();
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeSemanticProof(
                                proof.status(),
                                NONE,
                                Optional.empty(),
                                List.of(),
                                false,
                                proof.witnesses(),
                                proof.obligations()));
        var shortProof =
                new CodeSemanticProof(
                        proof.status(),
                        NONE,
                        Optional.empty(),
                        proof.returnSites(),
                        true,
                        List.of(witness(false, List.of(u(256)))),
                        proof.obligations());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeRuleObservation(
                                rule,
                                obs.terminal(),
                                true,
                                obs.instructions(),
                                List.of(),
                                obs.mapping(),
                                Optional.of(shortProof)));
        var noDomain =
                new CodeSemanticProof(
                        proof.status(),
                        NONE,
                        Optional.empty(),
                        proof.returnSites(),
                        true,
                        proof.witnesses(),
                        List.of());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeRuleObservation(
                                rule,
                                obs.terminal(),
                                true,
                                obs.instructions(),
                                List.of(),
                                obs.mapping(),
                                Optional.of(noDomain)));
    }

    /** Verifies that member and predicate proof kinds cannot be mixed. */
    @Test
    void memberAndPredicateProofKindsCannotBeMixed() {
        assertThrows(
                ModelConstructionException.class,
                () -> new CodeSemanticProof.Witness(Map.of(), List.of(u(256)), Map.of()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeSemanticProof.Witness(
                                Map.of(offset("x"), u(4)),
                                List.of(u(256)),
                                Map.of(offset("x"), List.of(u(256))),
                                Optional.of(false)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeSemanticProof(
                                CodeSemanticProof.Status.SATISFIED,
                                NONE,
                                Optional.empty(),
                                List.of(),
                                true,
                                List.of(
                                        witness(true, List.of(u(256))),
                                        witness(false, List.of(u(260)))),
                                List.of()));
        var obs = observation(true);
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CandidateEvidence(
                                FactKind.MEMBER_OFFSET,
                                EvidenceMethod.forQuery(provider.kind(), Q),
                                source,
                                new EvidenceLocation.Derived("code.predicate"),
                                List.of(),
                                Optional.of(obs),
                                Optional.of(new CodeWitnessSelection(List.of(0, 1)))));
    }
}
