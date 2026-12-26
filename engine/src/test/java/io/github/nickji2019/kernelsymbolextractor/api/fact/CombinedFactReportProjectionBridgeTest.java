/*
 * Checks the legacy projection bridge behavior and exact caller-key validation for combined
 * reports.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises exact-key projection and validation for combined fact reports. */
final class CombinedFactReportProjectionBridgeTest {
    /**
     * Checks projection of exactly the caller’s keys while retaining the validated identity
     * closure.
     */
    @Test
    void projectsOnlyExactCallerKeysAndKeepsValidatedIdentityClosure() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport direct =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> results =
                new LinkedHashMap<>();
        results.put(query, direct.result(query));

        CombinedFactReport projected =
                CombinedFactReportProjectionBridge.project(
                        direct.request(),
                        direct.producer(),
                        results,
                        direct.attempts(),
                        direct.sources());
        assertEquals(direct.request(), projected.request());
        assertEquals(FactState.VALUE, projected.result(query).state());
        assertSame(
                direct.result(query).candidates().get(0).evidence().get(0).source(),
                projected.result(query).candidates().get(0).evidence().get(0).source());
        assertSame(direct.attempts().get(0), projected.attempts().get(0));
    }

    /** Checks rejection of missing, extra, and reordered caller keys. */
    @Test
    void rejectsMissingExtraOrReorderedCallerKeys() {
        FactQuery.TypeSize first = ObjectReferenceFixtures.QUERY;
        FactQuery.TypeSize second = FactQuery.typeSize("other", ObjectReferenceFixtures.ONE);
        ProviderFactReport direct =
                ObjectReferenceFixtures.valueReport(
                        first, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        AnalysisRequest target = AnalysisRequest.of(first, second);
        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> missing =
                new LinkedHashMap<>();
        missing.put(first, direct.result(first));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        CombinedFactReportProjectionBridge.project(
                                target,
                                direct.producer(),
                                missing,
                                direct.attempts(),
                                direct.sources()));

        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> extra = new LinkedHashMap<>();
        extra.put(first, direct.result(first));
        extra.put(
                second,
                new FactResult<>(FactState.NO_CANDIDATE, false, List.of(), List.of(), List.of()));
        extra.put(
                FactQuery.typeSize("third", ObjectReferenceFixtures.ONE),
                new FactResult<>(FactState.NO_CANDIDATE, false, List.of(), List.of(), List.of()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        CombinedFactReportProjectionBridge.project(
                                target,
                                direct.producer(),
                                extra,
                                direct.attempts(),
                                direct.sources()));

        LinkedHashMap<FactQuery<?>, FactResult<? extends FactValue>> reordered =
                new LinkedHashMap<>();
        reordered.put(
                second,
                new FactResult<>(FactState.NO_CANDIDATE, false, List.of(), List.of(), List.of()));
        reordered.put(first, direct.result(first));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        CombinedFactReportProjectionBridge.project(
                                target,
                                direct.producer(),
                                reordered,
                                direct.attempts(),
                                direct.sources()));
    }

    /**
     * Verifies that ordinary merge still requires exact requests and combined report has no bridge
     * method.
     */
    @Test
    void ordinaryMergeStillRequiresExactRequestsAndCombinedReportHasNoBridgeMethod() {
        FactQuery.TypeSize query = ObjectReferenceFixtures.QUERY;
        ProviderFactReport direct =
                ObjectReferenceFixtures.valueReport(
                        query, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        assertThrows(
                ModelConstructionException.class,
                () ->
                        CombinedFactReport.merge(
                                AnalysisRequest.of(
                                        FactQuery.typeSize("other", ObjectReferenceFixtures.ONE)),
                                direct.producer(),
                                List.of(direct)));
        assertTrue(
                java.util.Arrays.stream(CombinedFactReport.class.getDeclaredMethods())
                        .noneMatch(
                                method ->
                                        method.getName().equals("project")
                                                || method.getName()
                                                        .toLowerCase(java.util.Locale.ROOT)
                                                        .contains("bridge")));
        assertTrue(CombinedFactReportProjectionBridge.class.getName().contains("ProjectionBridge"));
    }
}
