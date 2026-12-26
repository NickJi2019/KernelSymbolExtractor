package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class TypedReportTest {
    @Test
    void providerAndCombinedReportsExposeTypedResultsAndDirectEvidenceReferences() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport btf = ObjectReferenceFixtures.valueReport(query, 24, ProviderKind.BTF,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        ProviderFactReport symbols = ObjectReferenceFixtures.valueReport(query, 24, ProviderKind.SYMBOL,
                SourceKind.SYSTEM_MAP, DetectedFormat.SYMBOL_TEXT);

        FactResult<FactValue.OffsetValue> direct = btf.result(query);
        assertTrue(direct.usable());
        assertSame(btf.sources().get(0), direct.candidates().get(0).evidence().get(0).source());
        assertSame(btf.attempts().get(0), btf.sources().get(0).providerAttempt());
        assertThrows(ModelConstructionException.class,
                () -> btf.result(FactQuery.typeSize("other", ObjectReferenceFixtures.ONE)));

        CombinedFactReport combined = CombinedFactReport.merge(btf.request(), btf.producer(),
                List.of(btf, symbols));
        FactResult<FactValue.OffsetValue> result = combined.result(query);
        assertEquals(FactState.VALUE, result.state());
        assertTrue(result.usable());
        assertEquals(VerificationLevel.CROSS_METHOD, result.candidates().get(0).evidenceLevel());
        assertSame(btf.sources().get(0), result.candidates().get(0).evidence().get(0).source());
        assertSame(symbols.sources().get(0), result.candidates().get(0).evidence().get(1).source());
        assertEquals(List.of(btf.attempts().get(0), symbols.attempts().get(0)), combined.attempts());
    }

    @Test
    void noApplicableProviderProducesNoInputWithoutInventingCallIdentity() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        CombinedFactReport merged = CombinedFactReport.merge(AnalysisRequest.of(query),
                ObjectReferenceFixtures.PRODUCER, List.of());
        FactResult<FactValue.OffsetValue> result = merged.result(query);
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(1, result.attempts().size());
        assertInstanceOf(FactAttempt.NoInput.class, result.attempts().get(0));
        assertTrue(merged.attempts().isEmpty());
        assertTrue(merged.sources().isEmpty());
    }

    @Test
    void reportAndResultCollectionsAreImmutableAndQueryEqualityUsesTypedSemantics() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport report = ObjectReferenceFixtures.valueReport(query, 24, ProviderKind.BTF,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        FactResult<FactValue.OffsetValue> result = report.result(query);
        assertThrows(UnsupportedOperationException.class, () -> report.sources().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.candidates().clear());
        assertEquals(result, report.result(FactQuery.typeSize("cred", ObjectReferenceFixtures.ONE)));
        assertNotEquals(query, FactQuery.typeSize(FactScope.kernelModule("vendor"), "cred",
                ObjectReferenceFixtures.ONE));
    }
}
