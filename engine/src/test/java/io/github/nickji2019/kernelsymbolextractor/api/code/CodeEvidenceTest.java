/*
 * Checks that code-rule observations, witness selections, and candidates retain valid evidence
 * relationships.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import static io.github.nickji2019.kernelsymbolextractor.testing.CodeSources.bytes;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises validation and retention of code-rule observation evidence. */
class CodeEvidenceTest {
    private static final StableCode NONE = new StableCode("none");
    private static final FactQuery.MemberOffset Q =
            FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
    private final ExtractorBuildIdentity producer =
            BuildIdentityProvider.INSTANCE.current(getClass().getClassLoader());
    private final MemberOffsetRule rule = (MemberOffsetRule) TaskRules.create().rules().get(0);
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

    /** Creates a code-rule observation with the requested completeness state. */
    private CodeRuleObservation observation(boolean complete) {
        var origin =
                new ResourceOrigin(
                        bytes(new byte[512]),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        u(0),
                        u(512),
                        List.of(),
                        List.of());
        var witnesses =
                List.of(
                        new CodeSemanticProof.Witness(
                                Map.of(rule.output(), u(132)),
                                List.of(u(256)),
                                Map.of(rule.output(), List.of(u(256)))),
                        new CodeSemanticProof.Witness(
                                Map.of(rule.output(), u(132)),
                                List.of(u(260)),
                                Map.of(rule.output(), List.of(u(260)))));
        var proof =
                new CodeSemanticProof(
                        CodeSemanticProof.Status.SATISFIED,
                        NONE,
                        Optional.of(u(132)),
                        List.of(),
                        complete,
                        witnesses,
                        List.of());
        return new CodeRuleObservation(
                rule,
                CodeRuleObservation.Terminal.MATCH,
                complete,
                List.of(
                        new CodeWordRecord(u(256), u(256), 0xb9408400),
                        new CodeWordRecord(u(260), u(260), 0xb9408400)),
                List.of(),
                Optional.of(new CodeAddressMapping.LinuxImage(origin, u(512))),
                Optional.of(proof));
    }

    /** Creates candidate evidence selecting the requested observation witnesses. */
    private CandidateEvidence evidence(CodeRuleObservation obs, List<Integer> selection) {
        return new CandidateEvidence(
                FactKind.MEMBER_OFFSET,
                EvidenceMethod.forQuery(provider.kind(), Q),
                source,
                new EvidenceLocation.Derived("code.member_offset"),
                List.of(),
                Optional.of(obs),
                Optional.of(new CodeWitnessSelection(selection)));
    }

    /**
     * Creates a typed offset result whose candidate carries the selected observation evidence and
     * optional attempt.
     */
    private FactResult<FactValue.OffsetValue> result(
            CodeRuleObservation obs, List<Integer> selection, long value, boolean includeAttempt) {
        var candidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(u(value), OffsetBase.STRUCT_MEMBER),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(evidence(obs, selection)));
        List<FactAttempt> attempts =
                includeAttempt
                        ? List.of(
                                new FactAttempt.FromSource(
                                        Q,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        NONE,
                                        Optional.empty(),
                                        Optional.of(obs)))
                        : List.of();
        return new FactResult<>(
                FactState.VALUE, obs.complete(), List.of(candidate), attempts, List.of());
    }

    /**
     * Checks that a code candidate selects every witness for its own value and includes an attempt.
     */
    @Test
    void candidateMustSelectAllWitnessesForItsOwnValueAndHaveAttempt() {
        var obs = observation(true);
        assertDoesNotThrow(() -> new FactEntry<>(Q, result(obs, List.of(0, 1), 132, true)));
        var failure =
                assertThrows(
                        ModelConstructionException.class,
                        () -> new FactEntry<>(Q, result(obs, List.of(0), 132, true)));
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
        assertEquals("codeSelection", failure.fieldName());
        assertThrows(
                ModelConstructionException.class,
                () -> new FactEntry<>(Q, result(obs, List.of(0, 1), 136, true)));
        assertThrows(
                ModelConstructionException.class,
                () -> new FactEntry<>(Q, result(obs, List.of(0, 1), 132, false)));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactEntry<>(
                                FactQuery.memberOffset(
                                        "task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY),
                                result(obs, List.of(0, 1), 132, true)));
    }

    /**
     * Checks that the evidence graph retains its original source and every reachable dependency.
     */
    @Test
    void graphRequiresTheOriginalSourceAndReachableDependencies() {
        var obs = observation(true);
        var valid = result(obs, List.of(0, 1), 132, true);
        var other =
                new SourceAttempt(
                        Q.scope(),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        SourceState.READY,
                        NONE,
                        u(512),
                        provider);
        var attempt =
                new FactAttempt.FromSource(
                        Q,
                        other,
                        FactAttempt.State.CANDIDATE,
                        NONE,
                        Optional.empty(),
                        Optional.of(obs));
        var mismatch =
                new FactResult<>(
                        FactState.VALUE, true, valid.candidates(), List.of(attempt), List.of());
        assertEquals(
                "codeSelection",
                assertThrows(ModelConstructionException.class, () -> new FactEntry<>(Q, mismatch))
                        .fieldName());

        var dependency = new SupportingFact<>(Q, valid);
        var dependent =
                new CodeRuleObservation(
                        obs.rule(),
                        obs.terminal(),
                        true,
                        obs.instructions(),
                        List.of(dependency),
                        obs.mapping(),
                        obs.semanticProof());
        assertEquals(
                "codeAttempt",
                assertThrows(
                                ModelConstructionException.class,
                                () ->
                                        new FactEntry<>(
                                                Q, result(dependent, List.of(0, 1), 132, true)))
                        .fieldName());
    }

    /** Checks rejection of empty, duplicate, unsorted, and out-of-range witness selections. */
    @Test
    void emptyDuplicateUnsortedAndOutOfRangeSelectionsAreRejected() {
        for (var indexes :
                List.of(
                        List.<Integer>of(),
                        List.of(0, 0),
                        List.of(1, 0),
                        List.of(-1),
                        List.of(128)))
            assertThrows(ModelConstructionException.class, () -> new CodeWitnessSelection(indexes));
        var failure =
                assertThrows(
                        ModelConstructionException.class,
                        () -> evidence(observation(true), List.of(2)));
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
        assertEquals("codeEvidence", failure.fieldName());
    }

    /**
     * Checks that the legacy constructor cannot forge code evidence and failed observations cannot
     * carry witnesses.
     */
    @Test
    void oldConstructorCannotForgeCodeAndFailedObservationCannotCarryWitness() {
        var obs = observation(false);
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CandidateEvidence(
                                FactKind.MEMBER_OFFSET,
                                EvidenceMethod.forQuery(provider.kind(), Q),
                                source,
                                new EvidenceLocation.Derived("code.member_offset"),
                                List.of()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeRuleObservation(
                                rule,
                                CodeRuleObservation.Terminal.FAILED,
                                false,
                                obs.instructions(),
                                obs.dependencies(),
                                obs.mapping(),
                                obs.semanticProof()));
    }

    /** Checks that each proof site appears in both the mapping and instruction ledger. */
    @Test
    void proofSitesMustExistInMappingAndInstructionLedger() {
        var obs = observation(true);
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeRuleObservation(
                                rule,
                                obs.terminal(),
                                true,
                                obs.instructions().subList(0, 1),
                                List.of(),
                                obs.mapping(),
                                obs.semanticProof()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new CodeSemanticProof.Witness(
                                Map.of(rule.output(), u(132)),
                                List.of(u(256)),
                                Map.of(rule.output(), List.of(u(260)))));
    }

    /**
     * Checks that narrowing a mixed report to code retains the incomplete witness and its
     * selection.
     */
    @Test
    void narrowingMixedReportToCodePreservesIncompleteWitnessAndSelection() {
        var mixed = FactQuery.memberOffset("task_struct", "prio");
        var obs = observation(false);
        var partial = result(obs, List.of(0, 1), 132, true);
        var codeAttempt =
                new FactAttempt.FromSource(
                        mixed,
                        source,
                        FactAttempt.State.CANDIDATE,
                        NONE,
                        Optional.empty(),
                        Optional.of(obs));
        var btf =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        NONE,
                        producer,
                        List.of());
        var btfSource =
                new SourceAttempt(
                        mixed.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        NONE,
                        u(128),
                        btf);
        var btfEvidence =
                new CandidateEvidence(
                        FactKind.MEMBER_OFFSET,
                        EvidenceMethod.forQuery(ProviderKind.BTF, mixed),
                        btfSource,
                        new EvidenceLocation.Derived("test.btf"),
                        List.of());
        var codeResult =
                new FactResult<>(
                        FactState.VALUE,
                        false,
                        partial.candidates(),
                        List.of(codeAttempt),
                        List.of());
        var btfCandidate =
                new ValueCandidate<>(
                        partial.candidates().get(0).value(),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(btfEvidence));
        var btfResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(btfCandidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        mixed, btfSource, FactAttempt.State.CANDIDATE, NONE)),
                        List.of());
        var request = AnalysisRequest.of(mixed);
        var codeReport =
                new ProviderFactReport(
                        request,
                        producer,
                        provider.kind(),
                        List.of(new FactEntry<>(mixed, codeResult)),
                        List.of(source),
                        provider);
        var btfReport =
                new ProviderFactReport(
                        request,
                        producer,
                        btf.kind(),
                        List.of(new FactEntry<>(mixed, btfResult)),
                        List.of(btfSource),
                        btf);
        var report = CombinedFactReport.merge(request, producer, List.of(codeReport, btfReport));
        var projected =
                assertInstanceOf(
                        ExtractionOutcome.Completed.class,
                        KernelExtractors.merge(AnalysisRequest.of(Q), List.of(report)));
        var result = ((CombinedFactReport) projected.report()).result(Q);
        assertFalse(result.complete());
        assertEquals(1, result.candidates().size());
        var retained = (CandidateEvidence) result.candidates().get(0).evidence().get(0);
        assertSame(obs, retained.codeRule().orElseThrow());
        assertEquals(List.of(0, 1), retained.codeSelection().orElseThrow().witnessIndexes());
    }
}
