package io.github.nickji2019.kernelsymbolextractor.internal.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.RecoveryEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.RecoveredCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.DamageRange;
import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval;
import io.github.nickji2019.kernelsymbolextractor.api.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import org.junit.jupiter.api.Test;

final class FactDependencyGraphRecoveryTest {
    @Test void partialReasonDoesNotBecomeInvalidDuringEitherMergePath() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt provider = new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.completed"), producer, List.of());
        FactResult<FactValue.OffsetValue> partial = new FactResult<>(FactState.PARTIAL, false,
                List.of(), List.of(), List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport report = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, partial)), List.of(), provider);

        CombinedFactReport direct = CombinedFactReport.merge(request, producer, List.of(report));
        FactDependencyGraph graph = new FactDependencyGraph(request, request, request.queries(),
                List.of(), List.of());
        graph.recordExternal(report);

        assertEquals(FactState.PARTIAL, direct.result(query).state());
        assertEquals(FactState.PARTIAL, graph.merge().result(query).state());
        assertEquals(List.of("btf.unknown_suffix"), graph.merge().result(query).diagnostics().stream()
                .map(StableCode::value).toList());
    }

    @Test void authoritativeReadyValueIgnoresPartialSiblingReasonAndCompleteness() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt completeProvider = new ProviderAttempt(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED, new StableCode("fixture.completed"), producer, List.of());
        ProviderAttempt partialProvider = new ProviderAttempt(ProviderKind.BTF,
                ProviderTerminalState.COMPLETED, new StableCode("fixture.completed"), producer, List.of());
        SourceAttempt readySource = new SourceAttempt(query.scope(), SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, SourceState.READY, new StableCode("provider.completed"),
                UInt64.fromBits(64), completeProvider);
        FactValue.OffsetValue value = new FactValue.OffsetValue(UInt64.fromBits(24), OffsetBase.TYPE_SIZE);
        CandidateEvidence evidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), readySource,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4)), List.of());
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(value,
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        ProviderFactReport ready = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, new FactResult<>(FactState.VALUE, true,
                        List.of(candidate), List.of(), List.of()))), List.of(readySource), completeProvider);
        FactResult<FactValue.OffsetValue> partialResult = new FactResult<>(FactState.PARTIAL, false,
                List.of(), List.of(), List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport partial = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, partialResult)), List.of(), partialProvider);

        CombinedFactReport direct = CombinedFactReport.merge(request, producer, List.of(ready, partial));
        FactDependencyGraph graph = new FactDependencyGraph(request, request, request.queries(), List.of(), List.of());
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

    @Test void damagedPromotionsNeverJoinAuthoritativeValuesAndUnknownKeepsPartial() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:kse", "0.1.0", null, SourceTreeState.UNKNOWN);
        ProviderAttempt readyProvider = provider(producer);
        SourceAttempt readySource = new SourceAttempt(query.scope(), SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, SourceState.READY, new StableCode("provider.completed"),
                UInt64.fromBits(64), readyProvider);
        FactValue.OffsetValue valueA = offset(24);
        CandidateEvidence readyEvidence = new CandidateEvidence(FactKind.TYPE_SIZE,
                EvidenceMethod.forQuery(ProviderKind.BTF, query), readySource, location(), List.of());
        ValueCandidate<FactValue.OffsetValue> readyCandidate = new ValueCandidate<>(valueA,
                VerificationLevel.SINGLE_SOURCE, true, List.of(readyEvidence));
        ProviderFactReport ready = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, new FactResult<>(FactState.VALUE, true,
                        List.of(readyCandidate), List.of(), List.of()))), List.of(readySource), readyProvider);
        ProviderFactReport recoveredA = promotedRecoveryReport(query, producer, 24);
        ProviderFactReport recoveredB = promotedRecoveryReport(query, producer, 32);
        ProviderAttempt unknownProvider = provider(producer);
        FactResult<FactValue.OffsetValue> unknownResult = new FactResult<>(FactState.PARTIAL, false,
                List.of(), List.of(), List.of(new StableCode("btf.unknown_suffix")));
        ProviderFactReport unknown = new ProviderFactReport(request, producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, unknownResult)), List.of(), unknownProvider);

        for (ProviderFactReport promotion : List.of(recoveredA, recoveredB)) {
            CombinedFactReport merged = CombinedFactReport.merge(request, producer,
                    List.of(ready, promotion, unknown));
            FactResult<FactValue.OffsetValue> result = merged.result(query);
            assertEquals(FactState.VALUE, result.state());
            assertTrue(result.complete());
            assertTrue(result.diagnostics().isEmpty());
            assertEquals(List.of(valueA), result.candidates().stream().map(ValueCandidate::value).toList());
            assertEquals(promotion.result(query).recoveredCandidates(),
                    result.recoveredCandidates());
            FactDependencyGraph graph = new FactDependencyGraph(request, request,
                    request.queries(), List.of(), List.of());
            graph.recordExternal(ready);
            graph.recordExternal(promotion);
            graph.recordExternal(unknown);
            FactResult<?> graphResult = graph.merge().result(query);
            assertEquals(FactState.VALUE, graphResult.state());
            assertTrue(graphResult.complete());
            assertTrue(graphResult.diagnostics().isEmpty());
            assertEquals(1, graphResult.candidates().size());
        }

        CombinedFactReport noReady = CombinedFactReport.merge(request, producer,
                List.of(recoveredA, recoveredB, unknown));
        assertEquals(FactState.PARTIAL, noReady.result(query).state());
        assertTrue(noReady.result(query).candidates().isEmpty());
        assertEquals(2, noReady.result(query).recoveredCandidates().size());
    }

    private static ProviderFactReport promotedRecoveryReport(FactQuery.TypeSize query,
            ExtractorBuildIdentity producer, long bits) {
        ProviderAttempt provider = provider(producer);
        SourceAttempt source = new SourceAttempt(query.scope(), SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, SourceState.PARTIAL, new StableCode("btf.partial"),
                UInt64.fromBits(64), provider);
        RecoveryEvidence evidence = new RecoveryEvidence(EvidenceMethod.forQuery(ProviderKind.BTF, query),
                source, location(), RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE);
        FactValue.OffsetValue value = offset(bits);
        ValueCandidate<FactValue.OffsetValue> candidate = new ValueCandidate<>(value,
                VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        DamageObservation damage = new DamageObservation(new StableCode("btf.unknown_suffix"), List.of(),
                List.of(new DamageRange(new CheckedInterval(UInt64.fromBits(48), UInt64.fromBits(64)),
                        new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(48), UInt64.fromBits(16)))));
        RecoveredCandidate<FactValue.OffsetValue> recovered = new RecoveredCandidate<>(query, value,
                evidence, damage);
        FactResult<FactValue.OffsetValue> result = new FactResult<>(FactState.VALUE, true,
                List.of(candidate), List.of(), List.of(), List.of(), List.of(recovered));
        return new ProviderFactReport(AnalysisRequest.of(query), producer, ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)), List.of(source), provider);
    }

    private static ProviderAttempt provider(ExtractorBuildIdentity producer) {
        return new ProviderAttempt(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("fixture.completed"), producer, List.of());
    }

    private static FactValue.OffsetValue offset(long bits) {
        return new FactValue.OffsetValue(UInt64.fromBits(bits), OffsetBase.TYPE_SIZE);
    }

    private static EvidenceLocation location() {
        return new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(8), UInt64.fromBits(4));
    }
}
