package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSite;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeNumericProof;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationSymbolEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationVerification;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ViewProvenance;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfCodeRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfDataRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.EmbeddedKallsymsTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.IomemText;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class ApiSurfaceTest {
    private static final String API = "io.github.nickji2019.kernelsymbolextractor.api.";

    @Test void providerContractIsBlockingAndReturnsTheSingleFinalReportType() {
        assertEquals(Set.of("kind", "supports", "extract"), java.util.Arrays.stream(
                KernelEvidenceProvider.class.getDeclaredMethods()).map(method -> method.getName())
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors().length);
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors()[0].getParameterCount());
        assertTrue(FactReport.class.isSealed());
        assertEquals(Set.of(ProviderFactReport.class, CombinedFactReport.class),
                Set.of(FactReport.class.getPermittedSubclasses()));
    }

    @Test void preparedAnalyzerHasDistinctListErasureSafeBlockingEntrypoints() throws Exception {
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, java.util.Map.class, List.class).getReturnType());
        assertEquals(ExtractionOutcome.class, KernelAnalyzer.class.getMethod("analyzePrepared",
                AnalysisRequest.class, List.class, java.util.Map.class, java.util.Map.class, List.class).getReturnType());
        assertFalse(java.util.Arrays.stream(KernelAnalyzer.class.getMethods()).anyMatch(method ->
                method.getName().equals("analyze")));
    }

    @Test void removedReportTypesAndStringFactLookupStayAbsent() throws NoSuchMethodException {
        for (String name : List.of("RecognitionReport", "CandidateProjection", "CandidateResult",
                "MergedReport", "ProviderCallSummary", "CandidateFactReport", "FactLookup",
                "ExtractionReport", "ProviderExtractionReport", "KernelReport", "ProviderReportQueries",
                "DerivedFactResult", "LegacyKernelEvidenceProvider", "LegacyEvidenceBridge",
                "ProviderFactReportBridge", "FactReportProjection", "MergeProjectionBridge"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(API + name));

        for (var method : FactReport.class.getMethods())
            assertFalse(method.getName().equals("fact") && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == String.class);
        assertEquals(1, FactReport.class.getMethod("result", FactQuery.class).getParameterCount());
    }

    @Test void resultApiHasNoSettersOrAndroidImplementationTypes() {
        for (Class<?> type : List.of(FactReport.class, ProviderFactReport.class, CombinedFactReport.class,
                FactEntry.class, FactResult.class, ValueCandidate.class, CandidateEvidence.class,
                ProviderAttempt.class, SourceAttempt.class, FactAttempt.class, ViewProvenance.class,
                EvidenceLocation.class, SupportingFact.class, KernelRecord.class, ProviderReport.class,
                SourceReport.class, CodeMemberRelationQuery.class, CodeSymbolBinding.class,
                CodeFunctionWindow.class, CodeMemberRelationReport.class, CodeMemberRelationResult.class,
                CodeMemberRelationCandidate.class, CodeNumericProof.class, CodeAccessObservation.class,
                CodeRelationSymbolEvidence.class,
                CodeRelationDiagnostic.class, CodeCallArgumentQuery.class, CodeCallSymbolBinding.class,
                CodeCallFunctionWindow.class, CodeCallArgumentCandidate.class, CodeCallArgumentSite.class,
                CodeCallArgumentReport.class, CodeCallArgumentDiagnostic.class)) {
            for (var field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) assertTrue(Modifier.isFinal(field.getModifiers()),
                        type.getName() + "." + field.getName());
            }
            for (var method : type.getDeclaredMethods()) {
                assertFalse(Modifier.isPublic(method.getModifiers()) && method.getName().startsWith("set"),
                        type.getName() + "." + method.getName());
                String returnType = method.getReturnType().getName();
                assertFalse(returnType.startsWith("android.") || returnType.startsWith("kotlin.")
                        || returnType.toLowerCase(java.util.Locale.ROOT).contains("capstone"), returnType);
            }
        }
    }

    @Test void codeRelationApiTypesAreJavaOnlyAndUseTheFrozenVerificationChannel() {
        assertEquals("CODE_INFERRED", CodeRelationVerification.CODE_INFERRED.name());
        assertEquals(15, CodeMemberRelationId.values().length);
        for (Class<?> type : List.of(CodeMemberRelationQuery.class, CodeSymbolBinding.class,
                CodeFunctionWindow.class, CodeMemberRelationReport.class,
                CodeMemberRelationResult.class, CodeMemberRelationCandidate.class,
                CodeNumericProof.class, CodeAccessObservation.class, CodeRelationSymbolEvidence.class,
                CodeRelationDiagnostic.class)) {
            assertTrue(type.isRecord(), type.getName());
            for (var method : type.getDeclaredMethods()) {
                String returnType = method.getReturnType().getName();
                assertFalse(returnType.startsWith("android.") || returnType.startsWith("kotlin.")
                        || returnType.toLowerCase(java.util.Locale.ROOT).contains("capstone"), returnType);
            }
        }
    }

    @Test void finalFactReportReachableGraphContainsNoOrdinalReferenceOrLegacyAdapter() {
        ApiGraphAssertions.assertNoOrdinalMembers(Set.of(FactReport.class, ProviderFactReport.class,
                CombinedFactReport.class, FactEntry.class, FactResult.class, ValueCandidate.class,
                CandidateEvidence.class, FactAttempt.class, ProviderAttempt.class, SourceAttempt.class,
                ViewProvenance.class, EvidenceLocation.class, SupportObservation.class,
                SupportingFact.class), Set.of(KernelRecord.class));
    }

    @Test void elfViewsAreClosedResourcesAndDoNotExposeCompanionBuilders() {
        assertArrayEquals(new Class<?>[] { Arm64Image.class, BtfTable.class, SymbolText.class,
                ElfSymbolTable.class, ElfCodeRegion.class, ElfDataRegion.class, FdtBlob.class, IomemText.class, EmbeddedKallsymsTable.class },
                KernelResource.class.getPermittedSubclasses());
        for (Class<?> type : List.of(ElfSymbolTable.class, ElfCodeRegion.class, ElfDataRegion.class)) {
            assertTrue(Modifier.isFinal(type.getModifiers()));
            assertEquals(0, type.getConstructors().length);
            assertTrue(java.util.Arrays.stream(type.getDeclaredMethods()).noneMatch(method ->
                    method.getName().equals("addResource") || method.getName().equals("createResource")));
        }
        for (String factory : List.of("elfVmlinux", "rawFdt", "vendorBoot", "dtbo", "elfWithDeviceTrees"))
            assertTrue(java.util.Arrays.stream(KernelSource.class.getMethods()).anyMatch(method ->
                    method.getName().equals(factory) && java.util.Arrays.equals(method.getParameterTypes(),
                            new Class<?>[] { ArtifactSource.class })), factory);
    }

    @Test void directBtfFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("btf");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelStreamingProvider.class, provider.getReturnType());
        assertArrayEquals(new java.lang.reflect.Type[] { KernelResource.class }, generic.getActualTypeArguments());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(method -> method.getName().equals("legacyBtf")));
        assertFalse(java.util.Arrays.stream(KernelScan.class.getMethods())
                .anyMatch(method -> method.getName().equals("scanPreparedBtf")));
        var many = KernelExtractors.class.getMethod("extractBtf", AnalysisRequest.class, List.class);
        var list = (java.lang.reflect.ParameterizedType) many.getGenericParameterTypes()[1];
        assertEquals(BtfTable.class, list.getActualTypeArguments()[0]);
    }

    @Test void directSymbolFacadeUsesPreparedResourceTypeWithoutPublicLegacyFactory() throws Exception {
        var provider = KernelExtractors.class.getMethod("symbols");
        var generic = (java.lang.reflect.ParameterizedType) provider.getGenericReturnType();
        assertEquals(KernelEvidenceProvider.class, provider.getReturnType());
        assertArrayEquals(new java.lang.reflect.Type[] { KernelResource.class }, generic.getActualTypeArguments());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(method -> method.getName().equals("legacySymbols")));
        var scan = KernelExtractors.class.getMethod("scanSymbols", KernelResource.class,
                SymbolSelection.class, KernelRecordSink.class);
        assertEquals(KernelResource.class, scan.getParameterTypes()[0]);
        assertFalse(java.util.Arrays.stream(KernelScan.class.getMethods())
                .anyMatch(method -> method.getName().equals("scanLegacySymbols")));
    }

    @Test void directStaticDataFacadeUsesPreparedImageAndTypedDependencies() throws Exception {
        var method = KernelExtractors.class.getMethod("extractStaticData", AnalysisRequest.class,
                Arm64Image.class, FactReport.class, UInt64.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
        assertArrayEquals(new Class<?>[] { AnalysisRequest.class, Arm64Image.class, FactReport.class,
                UInt64.class }, method.getParameterTypes());
        assertTrue(java.util.Arrays.stream(KernelExtractors.class.getMethods())
                .noneMatch(candidate -> candidate.getName().equals("extractStaticData")
                        && java.util.Arrays.equals(candidate.getParameterTypes(),
                                new Class<?>[] { AnalysisRequest.class, StaticDataInput.class })));
    }

    @Test void publicInstructionVocabularyAppendsTheRequiredControlAtomicAndMoveWideOperations() {
        assertArrayEquals(new String[] { "MRS", "BL", "STP", "SUB", "ADD", "CMP", "ADRP",
                        "LDR", "STR", "STLR", "MOV", "B", "B_COND", "CBZ", "CBNZ",
                        "TBZ", "TBNZ", "BR", "BLR", "RET", "CASA", "STSET", "STCLR",
                        "MOVZ", "MOVN", "MOVK", "PACIASP", "AUTIASP", "BRK", "PRFM",
                        "LDXR", "STXR", "DMB", "LDP", "BICS", "ORR", "STLXR", "LDRSW", "AND",
                        "BTI", "LDAR" },
                java.util.Arrays.stream(Aarch64Instruction.Mnemonic.values())
                        .map(Enum::name).toArray(String[]::new));
    }

    @Test void codeMemberRelationDispatchIsASeparateSameVersionAndroidBridge() throws Exception {
        var method = KernelScan.class.getMethod("analyzeCodeMemberRelationsInternal",
                Arm64Image.class, CodeMemberRelationQuery.class,
                io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.Factory.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
    }

    @Test void deviceTreeFacadeConsumesPreparedFdtAndRemovesOldPublicSignature() throws Exception {
        var single = KernelExtractors.class.getMethod("scanDeviceTree", FdtBlob.class,
                DeviceTreeRecordSink.class);
        assertEquals(ExtractionOutcome.class, single.getReturnType());
        var overlay = KernelExtractors.class.getMethod("scanDeviceTree", FdtBlob.class,
                List.class, DeviceTreeRecordSink.class);
        var generic = (java.lang.reflect.ParameterizedType) overlay.getGenericParameterTypes()[1];
        assertEquals(FdtBlob.class, generic.getActualTypeArguments()[0]);
        assertFalse(java.util.Arrays.stream(KernelExtractors.class.getMethods()).anyMatch(method ->
                method.getName().equals("scanDeviceTree") && method.getParameterCount() == 3 &&
                        method.getParameterTypes()[0] == DeviceTreeView.class));
    }
}
