package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ObjectDependencyContractTest {
    private static final VerificationPolicy POLICY =
            new VerificationPolicy.RequireIndependentFamilies(1);

    @Test void factoryExposesOrderedCompanionFacts() {
        var before = new FactQuery.TypeSize("cred.size", "cred", POLICY);
        var object = new FactQuery.InitializedObject("cred.initialized", "init_cred", "cred", POLICY);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(before, object));
        assertEquals(List.of("cred.size", "cred.initialized.layout", "cred.initialized.symbol",
                "cred.initialized"), request.queries().stream().map(FactQuery::key).toList());
        assertEquals("cred", ((FactQuery.StructLayout) request.queries().get(1)).typeName());
        assertEquals(AddressSpace.TEXT_RELATIVE,
                ((FactQuery.SymbolLookup) request.queries().get(2)).addressSpace());
    }

    @Test void generatedKeyCollisionAndLengthAreRejected() {
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred", POLICY);
        assertThrows(ModelConstructionException.class, () -> AnalysisRequest.withObjectDependencies(
                List.of(new FactQuery.TypeSize("object.layout", "cred", POLICY), object)));
        String key = "a".repeat(125);
        var longKey = new FactQuery.InitializedObject(key, "init_cred", "cred", POLICY);
        assertThrows(ModelConstructionException.class,
                () -> AnalysisRequest.withObjectDependencies(List.of(longKey)));
    }

    @Test void notOpenedSourceCannotClaimReadBytesOrFormat() {
        StableCode reason = new StableCode("static.not_opened");
        assertDoesNotThrow(() -> new SourceReport(SourceKind.ANDROID_BOOT,
                DetectedFormat.UNKNOWN, SourceState.NOT_OPENED, null, reason, List.of(), List.of()));
        assertThrows(ModelConstructionException.class, () -> new SourceReport(SourceKind.ANDROID_BOOT,
                DetectedFormat.ANDROID_BOOT, SourceState.NOT_OPENED, null, reason, List.of(), List.of()));
        assertThrows(ModelConstructionException.class, () -> new SourceReport(SourceKind.ANDROID_BOOT,
                DetectedFormat.UNKNOWN, SourceState.NOT_OPENED, UInt64.fromBits(1), reason,
                List.of(), List.of()));
    }

    @Test void oldSupportConstructorHasNoDependencyLink() {
        var support = new SupportObservation(new ProbeSpec.BtfTypeSize("cred"),
                new FactValue.OffsetValue(UInt64.fromBits(176), OffsetBase.TYPE_SIZE),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(1), UInt64.fromBits(4)),
                EvidenceFamily.TYPE_INFO, List.of());
        assertTrue(support.dependencyLink().isEmpty());
    }
}
