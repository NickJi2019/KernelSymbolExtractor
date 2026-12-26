/*
 * Checks object-fact dependency links, default scope, and source provenance contracts.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises dependency links, query identity, and source-state provenance for object facts. */
final class ObjectDependencyContractTest {
    private static final VerificationPolicy POLICY =
            new VerificationPolicy.RequireIndependentFamilies(1);

    /**
     * Checks that queries without an explicit scope target the kernel image and that query equality
     * follows semantic fields.
     */
    @Test
    void noScopeFactoriesDefaultToKernelImageAndQueryIdentityIsSemantic() {
        FactQuery.TypeSize image = FactQuery.typeSize("cred", POLICY);
        FactQuery.TypeSize sameImage = FactQuery.typeSize(FactScope.kernelImage(), "cred", POLICY);
        FactQuery.TypeSize module =
                FactQuery.typeSize(FactScope.kernelModule("vendor_a"), "cred", POLICY);
        assertEquals(image, sameImage);
        assertEquals(FactScope.kernelImage(), image.scope());
        assertNotEquals(image, module);
        assertEquals(List.of(image, module), AnalysisRequest.of(image, module).queries());
    }

    /**
     * Checks rejection of duplicate semantic queries and retention of module section coordinates.
     */
    @Test
    void duplicateSemanticQueriesAreRejectedAndModuleCoordinatesRetainSection() {
        FactQuery.TypeSize size = FactQuery.typeSize("cred", POLICY);
        assertThrows(ModelConstructionException.class, () -> AnalysisRequest.of(size, size));
        var query =
                FactQuery.sectionSymbol(
                        FactScope.kernelModule("vendor_a"),
                        "init_task",
                        ".text",
                        SymbolFilter.any(),
                        POLICY);
        var coordinate = new SectionRelativeAddress(".text", UInt64.fromBits(0x120));
        var value = new FactValue.AddressValue(coordinate);
        assertEquals(AddressSpace.SECTION_RELATIVE, query.addressSpace());
        assertEquals(java.util.Optional.of(".text"), query.sectionName());
        assertEquals(coordinate, value.sectionRelativeAddress().orElseThrow());
        assertThrows(
                ModelConstructionException.class,
                () -> FactQuery.symbol("init_task", AddressSpace.SECTION_RELATIVE));
    }

    /** Checks that an unopened source cannot report bytes read or claim a detected format. */
    @Test
    void notOpenedSourceCannotClaimReadBytesOrFormat() {
        StableCode reason = new StableCode("static.not_opened");
        assertDoesNotThrow(
                () ->
                        new SourceReport(
                                SourceKind.ANDROID_BOOT,
                                DetectedFormat.UNKNOWN,
                                SourceState.NOT_OPENED,
                                null,
                                reason,
                                List.of(),
                                List.of()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new SourceReport(
                                SourceKind.ANDROID_BOOT,
                                DetectedFormat.ANDROID_BOOT,
                                SourceState.NOT_OPENED,
                                null,
                                reason,
                                List.of(),
                                List.of()));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new SourceReport(
                                SourceKind.ANDROID_BOOT,
                                DetectedFormat.UNKNOWN,
                                SourceState.NOT_OPENED,
                                UInt64.fromBits(1),
                                reason,
                                List.of(),
                                List.of()));
    }

    /** Checks that typed supporting facts do not create an explicit dependency link implicitly. */
    @Test
    void typedSupportWithoutExplicitLinkHasNoDependencyLink() {
        FactQuery.TypeSize query = FactQuery.typeSize("cred", POLICY);
        EvidenceMethod method =
                new EvidenceMethod(
                        ProviderKind.BTF,
                        EvidenceFamily.TYPE_INFO,
                        new StableCode("btf.type_size"),
                        java.util.Set.of(FactKind.TYPE_SIZE));
        var support =
                new SupportObservation(
                        query,
                        new FactValue.OffsetValue(UInt64.fromBits(176), OffsetBase.TYPE_SIZE),
                        method,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(1), UInt64.fromBits(4)),
                        List.of());
        assertTrue(support.dependencyLink().isEmpty());
    }
}
