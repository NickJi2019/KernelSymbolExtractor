/*
 * Checks that fact scope and provenance remain distinct through support evidence.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises fact-scope provenance and nested support evidence. */
final class FactScopeProvenanceContractTest {
    /** Checks that equal fact names in different scopes remain separate. */
    @Test
    void sameFactNameInDifferentScopesIsNotMerged() {
        FactQuery.TypeSize image = FactQuery.typeSize("cred", ObjectReferenceFixtures.ONE);
        FactQuery.TypeSize module =
                FactQuery.typeSize(
                        FactScope.kernelModule("vendor_a"), "cred", ObjectReferenceFixtures.ONE);
        assertNotEquals(image, module);
        assertEquals(FactScope.kernelImage(), image.scope());
        assertEquals(FactScope.kernelModule("vendor_a"), module.scope());

        ProviderFactReport imageReport =
                ObjectReferenceFixtures.valueReport(
                        image, 24, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        ProviderFactReport moduleReport =
                ObjectReferenceFixtures.valueReport(
                        module, 8, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        assertEquals(24L, imageReport.result(image).candidates().get(0).value().value().toBits());
        assertEquals(8L, moduleReport.result(module).candidates().get(0).value().value().toBits());
        assertThrows(ModelConstructionException.class, () -> imageReport.result(module));
    }

    /** Checks support facts retain their typed queries and nested result objects by reference. */
    @Test
    void supportFactsCarryTypedQueriesAndNestedResultsByReference() {
        FactQuery.TypeSize dependencyQuery =
                FactQuery.typeSize("cred", ObjectReferenceFixtures.ONE);
        ProviderFactReport dependencyReport =
                ObjectReferenceFixtures.valueReport(
                        dependencyQuery,
                        176,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF);
        FactResult<FactValue.OffsetValue> dependency = dependencyReport.result(dependencyQuery);
        FactQuery.InitializedObject query =
                FactQuery.initializedObject("init_cred", "cred", ObjectReferenceFixtures.ONE);
        FactResult<FactValue.InitializedObjectValue> result =
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        false,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new SupportingFact<>(dependencyQuery, dependency)));

        assertEquals(dependencyQuery, result.supportingFacts().get(0).query());
        assertSame(dependency, result.supportingFacts().get(0).result());
        assertSame(
                dependencyReport.sources().get(0),
                result.supportingFacts()
                        .get(0)
                        .result()
                        .candidates()
                        .get(0)
                        .evidence()
                        .get(0)
                        .source());
        assertEquals(FactScope.kernelImage(), query.scope());
        assertThrows(UnsupportedOperationException.class, () -> result.supportingFacts().clear());
    }
}
