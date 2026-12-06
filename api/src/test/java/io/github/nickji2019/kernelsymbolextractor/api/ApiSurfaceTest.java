package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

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
                SourceReport.class)) {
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

    @Test void finalFactReportReachableGraphContainsNoOrdinalReferenceOrLegacyAdapter() {
        ApiGraphAssertions.assertNoOrdinalMembers(Set.of(FactReport.class, ProviderFactReport.class,
                CombinedFactReport.class, FactEntry.class, FactResult.class, ValueCandidate.class,
                CandidateEvidence.class, FactAttempt.class, ProviderAttempt.class, SourceAttempt.class,
                ViewProvenance.class, EvidenceLocation.class, SupportObservation.class,
                SupportingFact.class), Set.of(KernelRecord.class));
    }
}
