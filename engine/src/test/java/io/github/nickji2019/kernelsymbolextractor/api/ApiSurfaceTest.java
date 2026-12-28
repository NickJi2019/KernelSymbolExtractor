/*
 * Checks the published engine API surface and its reachable type graph.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Tests public API signatures and type exposure constraints. */
final class ApiSurfaceTest {
    private static final String API = "io.github.nickji2019.kernelsymbolextractor.api.";

    /** Checks that the provider contract is blocking and returns the sole final report type. */
    @Test
    void providerContractIsBlockingAndReturnsTheSingleFinalReportType() {
        assertEquals(
                Set.of("kind", "supports", "extract"),
                java.util.Arrays.stream(KernelEvidenceProvider.class.getDeclaredMethods())
                        .map(method -> method.getName())
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors().length);
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors()[0].getParameterCount());
        assertTrue(FactReport.class.isSealed());
        assertEquals(
                Set.of(ProviderFactReport.class, CombinedFactReport.class),
                Set.of(FactReport.class.getPermittedSubclasses()));
    }

    /** The byte transport boundary consists of JDK inputs and JDK snapshot outputs. */
    @Test
    void byteInputsUseOnlyJdkTypes() throws Exception {
        var factories = new java.util.HashMap<String, java.util.Set<Class<?>>>();
        for (var method : KernelSource.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || !Modifier.isStatic(method.getModifiers())) continue;
            assertEquals(KernelSource.class, method.getReturnType());
            var input = method.getParameterTypes()[0];
            assertTrue(input == java.nio.file.Path.class || input == java.nio.ByteBuffer.class);
            factories.computeIfAbsent(method.getName(), ignored -> new java.util.HashSet<>()).add(input);
        }
        assertFalse(factories.isEmpty());
        for (var inputs : factories.values())
            assertEquals(Set.of(java.nio.file.Path.class, java.nio.ByteBuffer.class), inputs);
        assertThrows(NoSuchMethodException.class, () -> KernelSource.class.getMethod("source"));
        assertEquals(java.nio.ByteBuffer.class, KernelResource.class.getMethod("readFully", long.class, int.class).getReturnType());
    }

    /** Checks prepared analyzer overloads remain distinct after generic erasure. */
    @Test
    void preparedAnalyzerHasDistinctListErasureSafeBlockingEntrypoints() throws Exception {
        assertEquals(
                ExtractionOutcome.class,
                KernelAnalyzer.class
                        .getMethod("analyzePrepared", AnalysisRequest.class, List.class)
                        .getReturnType());
        assertEquals(
                ExtractionOutcome.class,
                KernelAnalyzer.class
                        .getMethod("analyzePrepared", AnalysisRequest.class, List.class, List.class)
                        .getReturnType());
        assertEquals(
                ExtractionOutcome.class,
                KernelAnalyzer.class
                        .getMethod(
                                "analyzePrepared",
                                AnalysisRequest.class,
                                List.class,
                                java.util.Map.class,
                                List.class)
                        .getReturnType());
        assertEquals(
                ExtractionOutcome.class,
                KernelAnalyzer.class
                        .getMethod(
                                "analyzePrepared",
                                AnalysisRequest.class,
                                List.class,
                                java.util.Map.class,
                                java.util.Map.class,
                                List.class)
                        .getReturnType());
        assertFalse(
                java.util.Arrays.stream(KernelAnalyzer.class.getMethods())
                        .anyMatch(method -> method.getName().equals("analyze")));
    }

    /** Checks removed report types and string-based fact lookup stay absent. */
    @Test
    void removedReportTypesAndStringFactLookupStayAbsent() throws NoSuchMethodException {
        for (String name :
                List.of(
                        "RecognitionReport",
                        "CandidateProjection",
                        "CandidateResult",
                        "MergedReport",
                        "ProviderCallSummary",
                        "CandidateFactReport",
                        "FactLookup",
                        "ExtractionReport",
                        "ProviderExtractionReport",
                        "KernelReport",
                        "ProviderReportQueries",
                        "DerivedFactResult",
                        "LegacyKernelEvidenceProvider",
                        "LegacyEvidenceBridge",
                        "ProviderFactReportBridge",
                        "FactReportProjection",
                        "MergeProjectionBridge",
                        "resource.ArtifactSource", "resource.ByteChunk", "btf.BtfData",
                        "btf.BtfInput", "symbol.SymbolInput"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(API + name));

        for (var method : FactReport.class.getMethods())
            assertFalse(
                    method.getName().equals("fact")
                            && method.getParameterCount() == 1
                            && method.getParameterTypes()[0] == String.class);
        assertEquals(1, FactReport.class.getMethod("result", FactQuery.class).getParameterCount());
    }

    /** Checks result types expose no setters or Android implementation types. */
    @Test
    void resultApiHasNoSettersOrAndroidImplementationTypes() {
        for (Class<?> type :
                List.of(
                        FactReport.class,
                        ProviderFactReport.class,
                        CombinedFactReport.class,
                        FactEntry.class,
                        FactResult.class,
                        ValueCandidate.class,
                        CandidateEvidence.class,
                        ProviderAttempt.class,
                        SourceAttempt.class,
                        FactAttempt.class,
                        ViewProvenance.class,
                        EvidenceLocation.class,
                        SupportingFact.class,
                        KernelRecord.class,
                        ProviderReport.class,
                        SourceReport.class)) {
            for (var field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()))
                    assertTrue(
                            Modifier.isFinal(field.getModifiers()),
                            type.getName() + "." + field.getName());
            }
            for (var method : type.getDeclaredMethods()) {
                assertFalse(
                        Modifier.isPublic(method.getModifiers())
                                && method.getName().startsWith("set"),
                        type.getName() + "." + method.getName());
                String returnType = method.getReturnType().getName();
                assertFalse(
                        returnType.startsWith("android.")
                                || returnType.startsWith("kotlin.")
                                || returnType
                                        .toLowerCase(java.util.Locale.ROOT)
                                        .contains("capstone"),
                        returnType);
            }
        }
    }

    /** Checks the final report graph contains no ordinal reference or legacy adapter. */
    @Test
    void finalFactReportReachableGraphContainsNoOrdinalReferenceOrLegacyAdapter() {
        ApiGraphAssertions.assertNoOrdinalMembers(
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
                        SupportingFact.class),
                Set.of(KernelRecord.class));
    }

    /** Checks ELF views are closeable resources without public companion builders. */
    @Test
    void elfViewsAreClosedResourcesAndDoNotExposeCompanionBuilders() {
        assertArrayEquals(
                new Class<?>[] {
                    Arm64Image.class,
                    BtfTable.class,
                    SymbolText.class,
                    ElfSymbolTable.class,
                    ElfDataRegion.class,
                    FdtBlob.class,
                    IomemText.class,
                    EmbeddedKallsymsTable.class
                },
                KernelResource.class.getPermittedSubclasses());
        for (Class<?> type : List.of(ElfSymbolTable.class, ElfDataRegion.class)) {
            assertTrue(Modifier.isFinal(type.getModifiers()));
            assertEquals(0, type.getConstructors().length);
            assertTrue(
                    java.util.Arrays.stream(type.getDeclaredMethods())
                            .noneMatch(
                                    method ->
                                            method.getName().equals("addResource")
                                                    || method.getName().equals("createResource")));
        }
        for (String factory :
                List.of("elfVmlinux", "rawFdt", "vendorBoot", "dtbo", "elfWithDeviceTrees"))
            assertTrue(
                    java.util.Arrays.stream(KernelSource.class.getMethods())
                            .anyMatch(
                                    method ->
                                            method.getName().equals(factory)
                                                    && java.util.Arrays.equals(
                                                            method.getParameterTypes(),
                                                            new Class<?>[] {java.nio.file.Path.class})),
                    factory);
    }

    /** Checks the direct BTF facade accepts prepared resources without a public legacy factory. */
    @Test
    void directBtfFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("btf");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelStreamingProvider.class, provider.getReturnType());
        assertArrayEquals(
                new java.lang.reflect.Type[] {KernelResource.class},
                generic.getActualTypeArguments());
        assertTrue(
                java.util.Arrays.stream(KernelExtractors.class.getMethods())
                        .noneMatch(method -> method.getName().equals("legacyBtf")));
        assertFalse(
                java.util.Arrays.stream(KernelScan.class.getMethods())
                        .anyMatch(method -> method.getName().equals("scanPreparedBtf")));
        var many =
                KernelExtractors.class.getMethod("extractBtf", AnalysisRequest.class, List.class);
        var list = (java.lang.reflect.ParameterizedType) many.getGenericParameterTypes()[1];
        assertEquals(BtfTable.class, list.getActualTypeArguments()[0]);
    }

    /**
     * Checks the direct symbol facade accepts prepared resources without a public legacy factory.
     */
    @Test
    void directSymbolFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("symbols");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelEvidenceProvider.class, provider.getReturnType());
        assertArrayEquals(
                new java.lang.reflect.Type[] {KernelResource.class},
                generic.getActualTypeArguments());
        assertTrue(
                java.util.Arrays.stream(KernelExtractors.class.getMethods())
                        .noneMatch(method -> method.getName().equals("legacySymbols")));
        var scan =
                KernelExtractors.class.getMethod(
                        "scanSymbols",
                        KernelResource.class,
                        SymbolSelection.class,
                        KernelRecordSink.class);
        assertEquals(KernelResource.class, scan.getParameterTypes()[0]);
        assertFalse(
                java.util.Arrays.stream(KernelScan.class.getMethods())
                        .anyMatch(method -> method.getName().equals("scanLegacySymbols")));
    }

    /** Checks the direct static-data facade uses a prepared image and typed dependencies. */
    @Test
    void directStaticDataFacadeUsesPreparedImageAndTypedDependencies() throws Exception {
        var method =
                KernelExtractors.class.getMethod(
                        "extractStaticData",
                        AnalysisRequest.class,
                        Arm64Image.class,
                        FactReport.class,
                        UInt64.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
        assertArrayEquals(
                new Class<?>[] {
                    AnalysisRequest.class, Arm64Image.class, FactReport.class, UInt64.class
                },
                method.getParameterTypes());
        assertTrue(
                java.util.Arrays.stream(KernelExtractors.class.getMethods())
                        .noneMatch(
                                candidate ->
                                        candidate.getName().equals("extractStaticData")
                                                && java.util.Arrays.equals(
                                                        candidate.getParameterTypes(),
                                                        new Class<?>[] {
                                                            AnalysisRequest.class,
                                                            StaticDataInput.class
                                                        })));
    }

    /** Checks the device-tree facade accepts prepared FDT input and omits its old signature. */
    @Test
    void deviceTreeFacadeConsumesPreparedFdtAndRemovesOldPublicSignature() throws Exception {
        var single =
                KernelExtractors.class.getMethod(
                        "scanDeviceTree", FdtBlob.class, DeviceTreeRecordSink.class);
        assertEquals(ExtractionOutcome.class, single.getReturnType());
        var overlay =
                KernelExtractors.class.getMethod(
                        "scanDeviceTree", FdtBlob.class, List.class, DeviceTreeRecordSink.class);
        var generic = (java.lang.reflect.ParameterizedType) overlay.getGenericParameterTypes()[1];
        assertEquals(FdtBlob.class, generic.getActualTypeArguments()[0]);
        assertFalse(
                java.util.Arrays.stream(KernelExtractors.class.getMethods())
                        .anyMatch(
                                method ->
                                        method.getName().equals("scanDeviceTree")
                                                && method.getParameterCount() == 3
                                                && method.getParameterTypes()[0]
                                                        == DeviceTreeView.class));
    }
}
