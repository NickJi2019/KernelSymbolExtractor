/*
 * Checks identity and reference-preservation guarantees in the object-reference reporting API.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises object-reference identity and evidence retention across report merging. */
final class ObjectReferenceApiContractTest {
    private static final String API = "io.github.nickji2019.kernelsymbolextractor.api.";

    /**
     * Checks reference-identity equality for graph nodes and preserves their exact edge objects.
     */
    @Test
    void identityNodesUseReferenceIdentityAndShareExactEdges() {
        ProviderAttempt firstProvider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        ProviderAttempt equalLookingProvider =
                ObjectReferenceFixtures.provider(ProviderKind.BTF, ProviderTerminalState.COMPLETED);
        assertNotSame(firstProvider, equalLookingProvider);
        assertEquals(firstProvider, equalLookingProvider);

        SourceAttempt firstSource =
                ObjectReferenceFixtures.source(
                        firstProvider,
                        FactScope.kernelImage(),
                        SourceState.READY,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        SourceAttempt equalLookingSource =
                ObjectReferenceFixtures.source(
                        equalLookingProvider,
                        FactScope.kernelImage(),
                        SourceState.READY,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        assertNotSame(firstSource, equalLookingSource);
        assertEquals(firstSource, equalLookingSource);
        assertSame(firstProvider, firstSource.providerAttempt());
        assertSame(equalLookingProvider, equalLookingSource.providerAttempt());

        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        FactAttempt.FromSource fromSource =
                new FactAttempt.FromSource(
                        query,
                        firstSource,
                        FactAttempt.State.CANDIDATE,
                        new StableCode("fixture.candidate"));
        FactAttempt.FromProvider fromProvider =
                new FactAttempt.FromProvider(
                        query,
                        firstProvider,
                        FactAttempt.State.MISS,
                        new StableCode("fixture.miss"));
        assertSame(firstSource, fromSource.source());
        assertSame(firstProvider, fromProvider.provider());
        assertEquals(
                fromSource,
                new FactAttempt.FromSource(
                        query,
                        firstSource,
                        FactAttempt.State.CANDIDATE,
                        new StableCode("fixture.candidate")));
    }

    /** Checks that a no-input result has no provider or source references. */
    @Test
    void noInputHasNoProviderOrSourceReference() {
        FactAttempt.NoInput noInput =
                new FactAttempt.NoInput(
                        ObjectReferenceFixtures.QUERY, new StableCode("analysis.no_input"));
        assertEquals(FactAttempt.State.NO_INPUT, noInput.state());
        assertEquals(
                List.of("query", "reason"),
                java.util.Arrays.stream(FactAttempt.NoInput.class.getRecordComponents())
                        .map(RecordComponent::getName)
                        .toList());
        assertEquals(FactQuery.class, FactAttempt.NoInput.class.getRecordComponents()[0].getType());
        assertFalse(
                List.of(FactAttempt.NoInput.class.getMethods()).stream()
                        .anyMatch(
                                method ->
                                        method.getReturnType() == ProviderAttempt.class
                                                || method.getReturnType() == SourceAttempt.class));
    }

    /**
     * Checks that merge and repeated append retain the caller’s node references without rebuilding
     * them.
     */
    @Test
    void mergeAndRepeatedAppendPreserveCallerNodeReferencesWithoutRebasing() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport first =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        ProviderFactReport second =
                ObjectReferenceFixtures.valueReport(
                        query,
                        24,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT);
        ProviderAttempt firstProvider = first.attempts().get(0);
        ProviderAttempt secondProvider = second.attempts().get(0);
        SourceAttempt firstSource = first.sources().get(0);
        SourceAttempt secondSource = second.sources().get(0);

        CombinedFactReport merged =
                CombinedFactReport.merge(first.request(), first.producer(), List.of(first, second));
        assertSame(firstProvider, merged.attempts().get(0));
        assertSame(secondProvider, merged.attempts().get(1));
        assertSame(firstSource, merged.sources().get(0));
        assertSame(secondSource, merged.sources().get(1));
        assertSame(
                firstSource, merged.result(query).candidates().get(0).evidence().get(0).source());
        assertSame(
                secondSource, merged.result(query).candidates().get(0).evidence().get(1).source());

        CombinedFactReport appended = CombinedFactReport.append(merged, first);
        CombinedFactReport appendedAgain = CombinedFactReport.append(appended, second);
        assertSame(firstProvider, appendedAgain.attempts().get(0));
        assertSame(secondProvider, appendedAgain.attempts().get(1));
        assertSame(firstProvider, appendedAgain.attempts().get(2));
        assertSame(secondProvider, appendedAgain.attempts().get(3));
        assertSame(firstSource, appendedAgain.sources().get(0));
        assertSame(secondSource, appendedAgain.sources().get(1));
        assertSame(firstSource, appendedAgain.sources().get(2));
        assertSame(secondSource, appendedAgain.sources().get(3));
        assertSame(
                firstSource,
                appendedAgain.result(query).candidates().get(0).evidence().get(2).source());
        assertSame(
                secondSource,
                appendedAgain.result(query).candidates().get(0).evidence().get(3).source());
    }

    /**
     * Checks that hidden failure state does not discard candidate or conflict evidence from the
     * final report.
     */
    @Test
    void hiddenFailureKeepsCandidateAndConflictEvidenceInFinalReport() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport value =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        ProviderFactReport different =
                ObjectReferenceFixtures.valueReport(
                        query,
                        32,
                        ProviderKind.SYMBOL,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT);
        ProviderFactReport failed =
                ObjectReferenceFixtures.emptyReport(
                        query,
                        ProviderKind.STATIC_DATA,
                        FactState.FAILED,
                        ProviderTerminalState.FAILED);

        FactResult<FactValue.OffsetValue> failedValue =
                CombinedFactReport.merge(value.request(), value.producer(), List.of(value, failed))
                        .result(query);
        assertEquals(FactState.FAILED, failedValue.state());
        assertFalse(failedValue.complete());
        assertFalse(failedValue.usable());
        assertEquals(1, failedValue.candidates().size());
        assertSame(
                value.sources().get(0), failedValue.candidates().get(0).evidence().get(0).source());

        FactResult<FactValue.OffsetValue> failedConflict =
                CombinedFactReport.merge(
                                value.request(),
                                value.producer(),
                                List.of(value, different, failed))
                        .result(query);
        assertEquals(FactState.FAILED, failedConflict.state());
        assertEquals(2, failedConflict.candidates().size());
        assertSame(
                different.sources().get(0),
                failedConflict.candidates().get(1).evidence().get(0).source());
    }

    /**
     * Checks that reachable report types expose no ordinal and removed report types remain absent.
     */
    @Test
    void finalReportReachableTypesHaveNoReportOrdinalsAndDeletedTypesStayAbsent() {
        Set<Class<?>> reportRoots =
                Set.of(
                        FactReport.class,
                        ProviderFactReport.class,
                        CombinedFactReport.class,
                        FactEntry.class,
                        FactResult.class,
                        ValueCandidate.class,
                        CandidateEvidence.class,
                        FactAttempt.class,
                        ProviderAttempt.class,
                        SourceAttempt.class,
                        ViewProvenance.class,
                        EvidenceLocation.class,
                        SupportObservation.class,
                        SupportingFact.class);
        ApiGraphAssertions.assertNoOrdinalMembers(reportRoots, Set.of(KernelRecord.class));

        for (String obsolete :
                List.of(
                        "RecognitionReport",
                        "CandidateProjection",
                        "CandidateResult",
                        "MergedReport",
                        "ProviderCallSummary",
                        "FactLookup",
                        "CandidateFactReport",
                        "ExtractionReport",
                        "ProviderExtractionReport",
                        "KernelReport",
                        "ProviderReportQueries",
                        "DerivedFactResult"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(API + obsolete));
        assertFalse(
                java.util.Arrays.stream(FactReport.class.getMethods())
                        .anyMatch(
                                method ->
                                        method.getName().equals("fact")
                                                && method.getParameterCount() == 1
                                                && method.getParameterTypes()[0] == String.class));
        assertTrue(KernelRecord.SourceRef.class.isRecord());
        assertTrue(KernelRecord.CandidateRef.class.isRecord());
    }
}
