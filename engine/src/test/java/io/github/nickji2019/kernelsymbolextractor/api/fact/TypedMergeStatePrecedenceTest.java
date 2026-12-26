/*
 * Checks precedence among typed merge states while preserving candidate evidence.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises merge precedence among typed fact result states. */
final class TypedMergeStatePrecedenceTest {
    /** Merges the supplied reports for one typed query. */
    private static CombinedFactReport merge(FactQuery<?> query, FactReport... reports) {
        return CombinedFactReport.merge(
                AnalysisRequest.of(query), ObjectReferenceFixtures.PRODUCER, List.of(reports));
    }

    /**
     * Checks failure and invalid states take precedence while candidate evidence remains available.
     */
    @Test
    void failureAndInvalidStateTakePrecedenceWhileRetainingCandidateEvidence() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport value =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        ProviderFactReport otherValue =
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
        ProviderFactReport invalid =
                ObjectReferenceFixtures.emptyReport(
                        query,
                        ProviderKind.STATIC_DATA,
                        FactState.INVALID,
                        ProviderTerminalState.FAILED);

        FactResult<FactValue.OffsetValue> failedValue = merge(query, value, failed).result(query);
        assertEquals(FactState.FAILED, failedValue.state());
        assertFalse(failedValue.complete());
        assertFalse(failedValue.usable());
        assertEquals(1, failedValue.candidates().size());
        assertSame(
                value.sources().get(0), failedValue.candidates().get(0).evidence().get(0).source());

        FactResult<FactValue.OffsetValue> failedConflict =
                merge(query, value, otherValue, failed).result(query);
        assertEquals(FactState.FAILED, failedConflict.state());
        assertEquals(2, failedConflict.candidates().size());
        assertSame(
                otherValue.sources().get(0),
                failedConflict.candidates().get(1).evidence().get(0).source());

        assertEquals(FactState.INVALID, merge(query, value, failed, invalid).result(query).state());
    }

    /** Checks no-provider merge emits only a typed no-input attempt. */
    @Test
    void noProviderCreatesOnlyTypedNoInputAttempt() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        FactResult<FactValue.OffsetValue> result =
                CombinedFactReport.merge(
                                AnalysisRequest.of(query),
                                ObjectReferenceFixtures.PRODUCER,
                                List.of())
                        .result(query);
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(1, result.attempts().size());
        FactAttempt.NoInput noInput =
                assertInstanceOf(FactAttempt.NoInput.class, result.attempts().get(0));
        assertSame(query, noInput.query());
    }
}
