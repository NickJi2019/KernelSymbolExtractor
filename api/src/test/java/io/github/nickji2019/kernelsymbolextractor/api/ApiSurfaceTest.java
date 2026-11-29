package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Modifier;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ApiSurfaceTest {
    @Test void publicContractHasOnlyBlockingEntryPoints() {
        List<String> names = java.util.Arrays.stream(LegacyKernelEvidenceProvider.class.getDeclaredMethods())
                .map(method -> method.getName()).sorted().toList();
        assertEquals(List.of("extract"), names);
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors().length);
        assertEquals(1, ExtractionOutcome.Completed.class.getConstructors()[0].getParameterCount());
    }

    @Test void obsoleteIdentityAndVerifierTypesAreAbsent() {
        String prefix = "io.github.nickji2019.kernelsymbolextractor.api.";
        for (String name : List.of("ReportExpectation", "ReportVerifier", "KernelIdentity",
                "ArtifactIdentity", "SourceCapability", "ResolvedFact", "ProbeRef",
                "ArtifactInput", "ExtractionInput", "BtfPreparation", "BtfPreparationOutcome",
                "BtfPreparationState", "ProviderEvidence", "ProviderOutcome", "ExtractionLimits",
                "RequestSnapshot", "SourceOrigin", "SourceCapabilityState", "UnavailableReason",
                "KernelSymbolExtractor", "KernelExtractionReport", "KernelAnalysisInput",
                "KernelAnalysisRequest", "KernelQuery", "QueryResult", "KernelAnalysisReport",
                "ObjectResolution")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(prefix + name));
        }
        for (String name : List.of("SourceId", "FactId", "RequestSetId", "ProviderId",
                "ArtifactId", "EvidenceId", "RecipeId", "Sha256")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(prefix + "id." + name));
        }
        for (String name : List.of("CodeReport", "CodeWindow", "ProbeSpec$CodeSpEl0Read",
                "RecognitionCall$Code", "EvidenceLocation$CodeWindow",
                "EvidenceLocation$BootCodeWindow", "EvidenceLocation$CodeInstruction")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(prefix + name));
        }
    }

    @Test void resultObjectsDoNotExposeSettersOrPlatformTypes() {
        for (Class<?> type : List.of(MergedReport.class, BtfReport.class, SymbolReport.class,
                CodeScanSummary.class, ProbeLookup.class, DerivedFactResult.class,
                ProviderReport.class, SourceReport.class, BtfMaterial.class, BtfData.class,
                ArtifactConversionStep.class,
                FactResolution.Value.class, ExtractionDiagnostic.class)) {
            for (var field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()))
                    assertTrue(Modifier.isFinal(field.getModifiers()), type.getName());
            }
            for (var method : type.getDeclaredMethods()) {
                assertFalse(Modifier.isPublic(method.getModifiers()) &&
                        method.getName().startsWith("set"), type.getName());
                String name = method.getReturnType().getName();
                assertFalse(name.startsWith("android.") || name.startsWith("kotlin.") ||
                        name.contains("capstone"), name);
            }
        }
    }
}
