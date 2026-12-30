/*
 * Tests dependency-graph recovery merging when partial and authoritative results interact.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks whether recovery state is promoted or preserved across fact-graph merge paths. */
final class FactDependencyGraphRecoveryTest {
    /** Builds a report with a promoted recovery value for the requested query and producer. */
    private static ProviderFactReport promotedRecoveryReport(
            FactQuery.TypeSize query, ExtractorBuildIdentity producer, long bits) {
        ProviderAttempt provider = provider(producer);
        SourceAttempt source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.PARTIAL,
                        new StableCode("btf.partial"),
                        UInt64.fromBits(64),
                        provider);
        RecoveryEvidence evidence =
                new RecoveryEvidence(
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        source,
                        location(),
                        RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE);
        FactValue.OffsetValue value = offset(bits);
        ValueCandidate<FactValue.OffsetValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        DamageObservation damage =
                new DamageObservation(
                        new StableCode("btf.unknown_suffix"),
                        List.of(),
                        List.of(
                                new DamageRange(
                                        new CheckedInterval(
                                                UInt64.fromBits(48), UInt64.fromBits(64)),
                                        new EvidenceLocation.ArtifactByteRange(
                                                UInt64.fromBits(48), UInt64.fromBits(16)))));
        RecoveredCandidate<FactValue.OffsetValue> recovered =
                new RecoveredCandidate<>(query, value, evidence, damage);
        FactResult<FactValue.OffsetValue> result =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(recovered));
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                producer,
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                List.of(source),
                provider);
    }

    /** Creates a provider attempt carrying the specified extractor build identity. */
    private static ProviderAttempt provider(ExtractorBuildIdentity producer) {
        return new ProviderAttempt(
                ProviderKind.BTF,
                ProviderTerminalState.COMPLETED,
                new StableCode("fixture.completed"),
                producer,
                List.of());
    }

    /** Creates an offset fact value from a bit offset. */
    private static FactValue.OffsetValue offset(long bits) {
        return new FactValue.OffsetValue(UInt64.fromBits(bits), OffsetBase.TYPE_SIZE);
    }

    /** Creates the evidence location used by recovery graph fixtures. */
    private static EvidenceLocation location() {
        return new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4));
    }

    /** Verifies partial reasons remain partial through both merge paths. */
    @Test
    void partialReasonDoesNotBecomeInvalidDuringEitherMergePath() {
        FactQuery.TypeSize query =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer =
                new ExtractorBuildIdentity(
                        DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt provider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.completed"),
                        producer,
                        List.of());
        FactResult<FactValue.OffsetValue> partial =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport report =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, partial)),
                        List.of(),
                        provider);

        CombinedFactReport direct = CombinedFactReport.merge(request, producer, List.of(report));
        FactDependencyGraph graph =
                new FactDependencyGraph(request, request, request.queries(), List.of(), List.of());
        graph.recordExternal(report);

        ClassLoader noFallback = new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                throw new AssertionError("unexpected identity lookup: " + name);
            }
        };
        assertEquals(producer, graph.merge(noFallback).producer());
        assertEquals(producer, graph.mergePlanned(noFallback).producer());
        assertEquals(FactState.PARTIAL, direct.result(query).state());
        assertEquals(FactState.PARTIAL, graph.merge().result(query).state());
        assertEquals(
                List.of("btf.unknown_suffix"),
                graph.merge().result(query).diagnostics().stream().map(StableCode::value).toList());
    }

    /**
     * Verifies an authoritative ready value ignores partial sibling reason and completeness state.
     */
    @Test
    void authoritativeReadyValueIgnoresPartialSiblingReasonAndCompleteness() {
        FactQuery.TypeSize query =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer =
                new ExtractorBuildIdentity(
                        DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt completeProvider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.completed"),
                        producer,
                        List.of());
        ProviderAttempt partialProvider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.completed"),
                        producer,
                        List.of());
        SourceAttempt readySource =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("provider.completed"),
                        UInt64.fromBits(64),
                        completeProvider);
        FactValue.OffsetValue value =
                new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE);
        CandidateEvidence evidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        readySource,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(8), UInt64.fromBits(4)),
                        List.of());
        ValueCandidate<FactValue.OffsetValue> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        ProviderFactReport ready =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(
                                new FactEntry<>(
                                        query,
                                        new FactResult<>(
                                                FactState.VALUE,
                                                true,
                                                List.of(candidate),
                                                List.of(),
                                                List.of()))),
                        List.of(readySource),
                        completeProvider);
        FactResult<FactValue.OffsetValue> partialResult =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport partial =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, partialResult)),
                        List.of(),
                        partialProvider);

        CombinedFactReport direct =
                CombinedFactReport.merge(request, producer, List.of(ready, partial));
        FactDependencyGraph graph =
                new FactDependencyGraph(request, request, request.queries(), List.of(), List.of());
        graph.recordExternal(ready);
        graph.recordExternal(partial);
        var dependencyResult = graph.merge().result(query);

        assertEquals(FactState.VALUE, direct.result(query).state());
        assertTrue(direct.result(query).complete());
        assertTrue(direct.result(query).diagnostics().isEmpty());
        assertEquals(FactState.VALUE, dependencyResult.state());
        assertTrue(dependencyResult.complete());
        assertTrue(dependencyResult.diagnostics().isEmpty());
    }

    /**
     * Verifies damaged promoted values never join authoritative values and unknown results retain
     * partial state.
     */
    @Test
    void damagedPromotionsNeverJoinAuthoritativeValuesAndUnknownKeepsPartial() {
        FactQuery.TypeSize query =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer =
                new ExtractorBuildIdentity(
                        DistributionKind.LOCAL, "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt readyProvider = provider(producer);
        SourceAttempt readySource =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("provider.completed"),
                        UInt64.fromBits(64),
                        readyProvider);
        FactValue.OffsetValue valueA = offset(24);
        CandidateEvidence readyEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        readySource,
                        location(),
                        List.of());
        ValueCandidate<FactValue.OffsetValue> readyCandidate =
                new ValueCandidate<>(
                        valueA, VerificationLevel.SINGLE_SOURCE, true, List.of(readyEvidence));
        ProviderFactReport ready =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(
                                new FactEntry<>(
                                        query,
                                        new FactResult<>(
                                                FactState.VALUE,
                                                true,
                                                List.of(readyCandidate),
                                                List.of(),
                                                List.of()))),
                        List.of(readySource),
                        readyProvider);
        ProviderFactReport recoveredA = promotedRecoveryReport(query, producer, 24);
        ProviderFactReport recoveredB = promotedRecoveryReport(query, producer, 32);
        ProviderAttempt unknownProvider = provider(producer);
        FactResult<FactValue.OffsetValue> unknownResult =
                new FactResult<>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(),
                        List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport unknown =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, unknownResult)),
                        List.of(),
                        unknownProvider);

        for (ProviderFactReport promotion : List.of(recoveredA, recoveredB)) {
            CombinedFactReport merged =
                    CombinedFactReport.merge(request, producer, List.of(ready, promotion, unknown));
            FactResult<FactValue.OffsetValue> result = merged.result(query);
            assertEquals(FactState.VALUE, result.state());
            assertTrue(result.complete());
            assertTrue(result.diagnostics().isEmpty());
            assertEquals(
                    List.of(valueA),
                    result.candidates().stream().map(ValueCandidate::value).toList());
            assertEquals(
                    promotion.result(query).recoveredCandidates(), result.recoveredCandidates());
            FactDependencyGraph graph =
                    new FactDependencyGraph(
                            request, request, request.queries(), List.of(), List.of());
            graph.recordExternal(ready);
            graph.recordExternal(promotion);
            graph.recordExternal(unknown);
            FactResult<?> graphResult = graph.merge().result(query);
            assertEquals(FactState.VALUE, graphResult.state());
            assertTrue(graphResult.complete());
            assertTrue(graphResult.diagnostics().isEmpty());
            assertEquals(1, graphResult.candidates().size());
        }

        CombinedFactReport noReady =
                CombinedFactReport.merge(
                        request, producer, List.of(recoveredA, recoveredB, unknown));
        assertEquals(FactState.PARTIAL, noReady.result(query).state());
        assertTrue(noReady.result(query).candidates().isEmpty());
        assertEquals(2, noReady.result(query).recoveredCandidates().size());
    }
}
