package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

final class FactReportMergeContractTest {
    @Test void directMergeAcceptsOnlyMatchingTypedRequestsAndProducerIdentity() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport report = ObjectReferenceFixtures.valueReport(query, 24, ProviderKind.BTF,
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        CombinedFactReport merged = CombinedFactReport.merge(report.request(), report.producer(),
                List.of(report));
        assertEquals(FactState.VALUE, merged.result(query).state());
        assertThrows(ModelConstructionException.class, () -> CombinedFactReport.merge(
                AnalysisRequest.of(FactQuery.typeSize("other", ObjectReferenceFixtures.ONE)),
                report.producer(), List.of(report)));
        ExtractorBuildIdentity other = new ExtractorBuildIdentity(DistributionKind.LOCAL,
                "test:other", "0.1.0", null, SourceTreeState.UNKNOWN);
        assertThrows(ModelConstructionException.class,
                () -> CombinedFactReport.merge(report.request(), other, List.of(report)));
        assertThrows(ModelConstructionException.class,
                () -> CombinedFactReport.merge(null, report.producer(), List.of(report)));
    }

    @Test void ordinaryMergePreservesAnExistingThreadInterrupt() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        Thread.currentThread().interrupt();
        try {
            CombinedFactReport merged = CombinedFactReport.merge(AnalysisRequest.of(query),
                    ObjectReferenceFixtures.PRODUCER, List.of());
            assertEquals(1, merged.request().queries().size());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void oldProjectionBridgeIsAbsent() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName(
                "io.github.nickji2019.kernelsymbolextractor.api.internal.MergeProjectionBridge"));
    }
}
