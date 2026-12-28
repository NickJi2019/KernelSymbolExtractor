/*
 * Tests deterministic selection of candidate values from weighted evidence.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence;
import io.github.nickji2019.kernelsymbolextractor.api.internal.OutputSelector;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;

/** Algorithm fixtures are structured observations, not declarations of a real kernel layout. */
class OutputSelectionTest {
    static final StableCode NONE = new StableCode("none");
    static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "io.github.nickji2019:kernel-symbol-extractor",
                    "1.0.0",
                    null,
                    SourceTreeState.UNKNOWN);
    final FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "prio");
    final KernelSource root = TestSources.borrow(
            () -> {
                throw new java.io.IOException("fixture.metadata_only");
            });
    final CodeAddressMapping mapping =
            new CodeAddressMapping.LinuxImage(
                    new ResourceOrigin(
                            root,
                            SourceKind.ARM64_IMAGE,
                            DetectedFormat.ARM64_IMAGE,
                            u(0),
                            u(16384),
                            List.of(),
                            List.of()),
                    u(16384));

    /** Wraps a nonnegative test number as an unsigned value. */
    static UInt64 u(long n) {
        return UInt64.fromBits(n);
    }

    /** Groups a candidate value, its evidence, and the attempt that produced it. */
    record Vote(FactValue.OffsetValue value, CandidateEvidence evidence, FactAttempt attempt) {}

    /** Creates a vote from a test site and value. */
    Vote vote(int site, int value) {
        return vote(site, value, "caller" + site);
    }

    /** Creates a labeled vote from a test site and value. */
    Vote vote(int site, int value, String label) {
        var variable = offset("prio");
        var scope = scope("caller" + site);
        var rule =
                new MemberOffsetRule(
                        new MemberTarget("task_struct", List.of("prio")),
                        returnsAll(scope, argument(0), subtract(load32(variable), u32(100))),
                        Optional.of(label),
                        variable);
        long pc = 256L + 16L * site;
        var proof =
                new CodeSemanticProof(
                        CodeSemanticProof.Status.SATISFIED,
                        NONE,
                        Optional.of(u(value)),
                        List.of(u(pc + 8)),
                        true,
                        List.of(
                                new CodeSemanticProof.Witness(
                                        Map.of(variable, u(value)),
                                        List.of(u(pc), u(pc + 4), u(pc + 8)),
                                        Map.of(variable, List.of(u(pc))))),
                        List.of(
                                new CodeSemanticProof.Obligation(
                                        scope,
                                        "Returns",
                                        CodeSemanticProof.Status.SATISFIED,
                                        true,
                                        NONE)));
        var observation =
                new CodeRuleObservation(
                        rule,
                        CodeRuleObservation.Terminal.MATCH,
                        true,
                        List.of(
                                new CodeWordRecord(u(pc), u(pc), 0xb9400000 | (value / 4 << 10)),
                                new CodeWordRecord(u(pc + 4), u(pc + 4), 0x51019000),
                                new CodeWordRecord(u(pc + 8), u(pc + 8), 0xd65f03c0)),
                        List.of(),
                        Optional.of(mapping),
                        Optional.of(proof));
        var provider =
                new ProviderAttempt(
                        ProviderKind.ARM64_DISASSEMBLY,
                        ProviderTerminalState.COMPLETED,
                        NONE,
                        PRODUCER,
                        List.of());
        var source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.ARM64_IMAGE,
                        DetectedFormat.ARM64_IMAGE,
                        SourceState.READY,
                        NONE,
                        u(16384),
                        provider);
        var evidence =
                new CandidateEvidence(
                        FactKind.MEMBER_OFFSET,
                        EvidenceMethod.forQuery(provider.kind(), query),
                        source,
                        new EvidenceLocation.Derived("code.member_offset"),
                        List.of(),
                        Optional.of(observation),
                        Optional.of(new CodeWitnessSelection(List.of(0))));
        return new Vote(
                new FactValue.OffsetValue(u(value), OffsetBase.STRUCT_MEMBER),
                evidence,
                new FactAttempt.FromSource(
                        query,
                        source,
                        FactAttempt.State.CANDIDATE,
                        NONE,
                        Optional.empty(),
                        Optional.of(observation)));
    }

    /** Creates a vote backed by BTF evidence. */
    Vote btf(int value) {
        var provider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        NONE,
                        PRODUCER,
                        List.of());
        var source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        NONE,
                        u(64),
                        provider);
        return new Vote(
                new FactValue.OffsetValue(u(value), OffsetBase.STRUCT_MEMBER),
                new CandidateEvidence(
                        FactKind.MEMBER_OFFSET,
                        EvidenceMethod.forQuery(provider.kind(), query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(u(0), u(16)),
                        List.of()),
                new FactAttempt.FromSource(query, source, FactAttempt.State.CANDIDATE, NONE));
    }

    /** Creates an unavailable or unknown attempt gap for a test site. */
    FactAttempt gap(int site, boolean unknown) {
        var original = vote(site, 132);
        var observation = original.evidence.codeRule().orElseThrow();
        var proof =
                new CodeSemanticProof(
                        unknown
                                ? CodeSemanticProof.Status.UNKNOWN
                                : CodeSemanticProof.Status.REFUTED,
                        new StableCode(unknown ? "code.coverage_open" : "code.no_match"),
                        Optional.empty(),
                        List.of(),
                        !unknown,
                        List.of(),
                        List.of(
                                new CodeSemanticProof.Obligation(
                                        scope("caller" + site),
                                        "Returns",
                                        unknown
                                                ? CodeSemanticProof.Status.UNKNOWN
                                                : CodeSemanticProof.Status.REFUTED,
                                        !unknown,
                                        new StableCode(
                                                unknown
                                                        ? "code.coverage_open"
                                                        : "code.no_match"))));
        var missed =
                new CodeRuleObservation(
                        observation.rule(),
                        unknown
                                ? CodeRuleObservation.Terminal.INCOMPLETE
                                : CodeRuleObservation.Terminal.NO_MATCH,
                        !unknown,
                        observation.instructions(),
                        List.of(),
                        observation.mapping(),
                        Optional.of(proof));
        return new FactAttempt.FromSource(
                query,
                original.evidence.source(),
                unknown ? FactAttempt.State.UNAVAILABLE : FactAttempt.State.MISS,
                proof.reason(),
                Optional.empty(),
                Optional.of(missed));
    }

    /** Builds a fact result with the supplied votes, completeness, extra attempts, and policy. */
    FactResult<FactValue.OffsetValue> result(
            List<Vote> votes, boolean complete, List<FactAttempt> more, VerificationPolicy policy) {
        FactQuery.MemberOffset q = FactQuery.memberOffset("task_struct", "prio", policy);
        var grouped = new LinkedHashMap<FactValue.OffsetValue, List<FactEvidence>>();
        var attempts = new ArrayList<FactAttempt>();
        for (Vote vote : votes) {
            grouped.computeIfAbsent(vote.value, ignored -> new ArrayList<>()).add(vote.evidence);
            attempts.add(vote.attempt);
        }
        attempts.addAll(more);
        List<ValueCandidate<FactValue.OffsetValue>> candidates = new ArrayList<>();
        grouped.forEach(
                (value, evidence) ->
                        candidates.add(
                                new ValueCandidate<>(
                                        value,
                                        EvidenceIndependence.level(evidence),
                                        EvidenceIndependence.satisfies(q, evidence),
                                        evidence)));
        return new FactResult<>(
                candidates.size() > 1
                        ? FactState.CONFLICT
                        : candidates.isEmpty() ? FactState.NO_CANDIDATE : FactState.VALUE,
                complete,
                candidates,
                attempts,
                List.of());
    }

    /** Selects output from votes and optional gaps under the default selection rules. */
    FactOutput<FactValue.OffsetValue> select(
            List<Vote> votes, boolean complete, FactAttempt... gaps) {
        return OutputSelector.select(
                query, result(votes, complete, List.of(gaps), query.verification()), true);
    }

    /** Finds the score assigned to a value in a fact output. */
    static OutputSelection.Score score(FactOutput<?> output, long value) {
        return output.selection().scores().stream()
                .filter(
                        s ->
                                ((FactValue.OffsetValue) s.candidate().value()).value().toBits()
                                        == value)
                .findFirst()
                .orElseThrow();
    }

    /** Checks that selection disabled by default preserves raw conflicts and candidate identity. */
    @Test
    void defaultOffPreservesRawConflictAndCandidateIdentity() {
        var raw =
                result(
                        List.of(vote(0, 132), vote(1, 132), vote(2, 132), vote(3, 136)),
                        true,
                        List.of(),
                        query.verification());
        var off = OutputSelector.select(query, raw, false);
        assertSame(raw, off.rawResult());
        assertFalse(off.outputUsable());
        assertEquals(FactOutputState.CONFLICT, off.state());
        var on = OutputSelector.select(query, raw, true);
        assertSame(raw, on.rawResult());
        assertSame(raw.candidates().get(0), on.selectedCandidate().orElseThrow());
        assertEquals(FactState.CONFLICT, raw.state());
        assertFalse(raw.usable());
        assertEquals(FactOutputState.CONFLICT_WITH_USABLE_VALUE, on.state());
    }

    /** Checks that matching values and evidence gaps do not count as opposition. */
    @Test
    void matchingValuesAndGapsAreNotOpposition() {
        var output =
                select(List.of(vote(0, 132), vote(1, 132)), false, gap(2, false), gap(3, false));
        assertTrue(output.outputUsable());
        assertEquals(FactOutputState.VALUE, output.state());
        assertFalse(output.rawResult().complete());
        assertEquals(OutputSelection.Reason.CONSISTENT_WITH_GAPS, output.selection().reason());
        assertEquals(2, output.selection().valueRoutes());
        assertEquals(4, output.selection().attemptedRoutes());
        assertEquals(
                new OutputSelection.Agreement("1", "1"),
                score(output, 132).agreement().orElseThrow());
        assertFalse(select(List.of(vote(0, 132)), false, gap(2, false)).outputUsable());
    }

    /** Checks that both quorum and lead are required to resolve a conflict. */
    @Test
    void conflictQuorumAndLeadAreBothRequired() {
        assertFalse(
                select(List.of(vote(0, 132), vote(1, 132), vote(2, 136)), true, gap(3, false))
                        .outputUsable());
        var output =
                select(
                        List.of(vote(0, 132), vote(1, 132), vote(2, 132), vote(3, 136)),
                        true,
                        gap(4, false));
        assertTrue(output.outputUsable());
        assertEquals(
                new OutputSelection.Agreement("3", "4"),
                score(output, 132).agreement().orElseThrow());
        assertEquals(3, score(output, 132).supportGroups());
        assertEquals(1, score(output, 132).opposingGroups());
    }

    /** Checks that abstentions do not break a tie or alter agreement. */
    @Test
    void ninetyEightAbstentionsDoNotBreakATieOrChangeAgreement() {
        List<FactAttempt> gaps = new ArrayList<>();
        for (int i = 2; i < 100; i++) gaps.add(gap(i, false));
        var output =
                select(List.of(vote(0, 132), vote(1, 136)), true, gaps.toArray(FactAttempt[]::new));
        assertFalse(output.outputUsable());
        assertEquals(OutputSelection.Reason.TIED, output.selection().reason());
        assertEquals(
                new OutputSelection.Agreement("1", "2"),
                score(output, 132).agreement().orElseThrow());
        assertEquals(100, output.selection().attemptedRoutes());
    }

    /** Checks that duplicate helpers and changed labels add neither votes nor coverage. */
    @Test
    void sameHelperAndChangedLabelsNeverAddVotesOrCoverage() {
        List<Vote> votes = new ArrayList<>();
        for (int i = 0; i < 9; i++) votes.add(vote(0, 132, "label" + i));
        votes.add(vote(1, 136));
        var output = select(votes, true);
        assertFalse(output.outputUsable());
        assertEquals(1, score(output, 132).supportGroups());
        assertEquals(2, output.selection().attemptedRoutes());
    }

    /** Checks equal family weighting and revalidation of the selection policy. */
    @Test
    void familiesHaveEqualTotalWeightAndPolicyIsRechecked() {
        List<Vote> votes = new ArrayList<>();
        for (int i = 0; i < 20; i++) votes.add(vote(i, 132));
        votes.add(btf(136));
        var output = select(votes, true);
        assertFalse(output.outputUsable());
        assertEquals(
                new OutputSelection.Agreement("1", "2"),
                score(output, 132).agreement().orElseThrow());
        output = select(List.of(vote(0, 132), vote(1, 132), vote(2, 136), btf(132)), true);
        assertTrue(output.outputUsable());
        assertEquals(
                new OutputSelection.Agreement("5", "6"),
                score(output, 132).agreement().orElseThrow());
        var policy = new VerificationPolicy.RequireIndependentFamilies(2);
        var q = FactQuery.memberOffset("task_struct", "prio", policy);
        assertFalse(
                OutputSelector.select(
                                q,
                                result(
                                        List.of(
                                                vote(0, 132),
                                                vote(1, 132),
                                                vote(2, 132),
                                                vote(3, 136)),
                                        true,
                                        List.of(),
                                        policy),
                                true)
                        .outputUsable());
    }

    /** Checks that mixed evidence groups retain disagreement without endorsing either value. */
    @Test
    void mixedGroupsRetainDisagreementWithoutSupportingEitherValue() {
        var output =
                select(
                        List.of(
                                vote(0, 132),
                                vote(1, 132),
                                vote(2, 132),
                                vote(3, 132),
                                vote(3, 136)),
                        true);
        assertTrue(output.outputUsable());
        assertEquals(3, score(output, 132).supportGroups());
        assertEquals(1, score(output, 132).mixedGroups());
        assertEquals(
                new OutputSelection.Agreement("3", "4"),
                score(output, 132).agreement().orElseThrow());
    }

    /** Checks that an open analysis blocks selection without becoming an opposing vote. */
    @Test
    void openAnalysisBlocksSelectionAndIsNotAnOpposingVote() {
        var output = select(List.of(vote(0, 132), vote(1, 132)), false, gap(2, true));
        assertFalse(output.outputUsable());
        assertEquals(OutputSelection.Reason.BLOCKED, output.selection().reason());
        assertEquals(0, score(output, 132).opposingGroups());
        assertFalse(output.selection().blockers().isEmpty());
    }

    /** Checks that empty inputs produce neither a value nor agreement. */
    @Test
    void emptyInputsDoNotInventAValueOrAnAgreement() {
        var output = select(List.of(), true, gap(0, false), gap(1, false));
        assertFalse(output.outputUsable());
        assertTrue(output.selection().scores().isEmpty());
        assertTrue(output.selectedCandidate().isEmpty());
    }

    /** Checks that a source failure remains visible beside a not-applicable provider summary. */
    @Test
    void sourceFailureCannotBeHiddenByANotApplicableProviderSummary() {
        var provider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.NOT_APPLICABLE,
                        NONE,
                        PRODUCER,
                        List.of());
        var source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READ_FAILED,
                        new StableCode("input.read_failed"),
                        null,
                        provider);
        var attempt =
                new FactAttempt.FromSource(
                        query, source, FactAttempt.State.UNAVAILABLE, source.reason());
        var output = select(List.of(vote(0, 132), vote(1, 132)), false, attempt);
        assertFalse(output.outputUsable());
        assertTrue(
                output.selection().routes().stream()
                        .anyMatch(r -> r.kind() == OutputSelection.RouteKind.HARD_FAILURE));
    }

    /** Checks that input order does not affect the selected value or score. */
    @Test
    void inputOrderDoesNotChangeTheSelectedValueOrScore() {
        List<Vote> votes =
                new ArrayList<>(List.of(vote(0, 132), vote(1, 132), vote(2, 132), vote(3, 136)));
        var expected = select(votes, true);
        for (int i = 0; i < 12; i++) {
            Collections.shuffle(votes, new Random(i));
            var actual = select(votes, true);
            assertEquals(
                    expected.selectedCandidate().orElseThrow().value(),
                    actual.selectedCandidate().orElseThrow().value());
            assertEquals(score(expected, 132).agreement(), score(actual, 132).agreement());
        }
    }
}
