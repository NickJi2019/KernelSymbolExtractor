package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfCodeRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfDataRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PublicApiReflectionAbiTest {
    @Test
    void publicRecordConstructorKeepsItsParameterNameMetadata() throws Exception {
        Constructor<AnalysisRequest> constructor = AnalysisRequest.class.getConstructor(java.util.List.class);
        Parameter[] parameters = constructor.getParameters();

        assertArrayEquals(new String[] {"queries"}, java.util.Arrays.stream(parameters)
                .map(Parameter::getName).toArray(String[]::new));
        assertTrue(java.util.Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    @Test
    void rootAnalyzerMethodsAreRemovedAndPreparedNamesRemainStable() throws Exception {
        assertThrows(NoSuchMethodException.class, () -> KernelAnalyzer.class
                .getMethod("analyze", AnalysisRequest.class, KernelInput[].class));
        assertThrows(NoSuchMethodException.class, () -> KernelAnalyzer.class
                .getMethod("analyze", AnalysisRequest.class, java.util.List.class, java.util.List.class));
        Parameter[] parameters = KernelAnalyzer.class
                .getMethod("analyzePrepared", AnalysisRequest.class, java.util.List.class)
                .getParameters();
        assertArrayEquals(new String[] {"request", "resources"},
                Arrays.stream(parameters).map(Parameter::getName).toArray(String[]::new));
        assertTrue(Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    @Test void preparedStaticDataMethodKeepsItsCallerOwnedContractAndNames() throws Exception {
        Parameter[] parameters = KernelExtractors.class.getMethod("extractStaticData", AnalysisRequest.class,
                Arm64Image.class, FactReport.class, UInt64.class).getParameters();
        assertArrayEquals(new String[] { "request", "image", "dependencies", "textImageOffset" },
                Arrays.stream(parameters).map(Parameter::getName).toArray(String[]::new));
        assertTrue(Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    @Test void preparedAnalyzerMethodsKeepStableParameterNames() throws Exception {
        assertArrayEquals(new String[] {"request", "resources"}, Arrays.stream(KernelAnalyzer.class
                .getMethod("analyzePrepared", AnalysisRequest.class, java.util.List.class).getParameters())
                .map(Parameter::getName).toArray(String[]::new));
        assertArrayEquals(new String[] {"request", "resources", "externalCalls"}, Arrays.stream(
                KernelAnalyzer.class.getMethod("analyzePrepared", AnalysisRequest.class,
                        java.util.List.class, java.util.List.class).getParameters())
                .map(Parameter::getName).toArray(String[]::new));
        assertArrayEquals(new String[] {"request", "resources", "textImageOffsets", "externalCalls"}, Arrays.stream(
                KernelAnalyzer.class.getMethod("analyzePrepared", AnalysisRequest.class,
                        java.util.List.class, java.util.Map.class, java.util.List.class).getParameters())
                .map(Parameter::getName).toArray(String[]::new));
        assertArrayEquals(new String[] {"request", "resources", "textImageOffsets", "deviceTreeBindings", "externalCalls"},
                Arrays.stream(KernelAnalyzer.class.getMethod("analyzePrepared", AnalysisRequest.class,
                        java.util.List.class, java.util.Map.class, java.util.Map.class, java.util.List.class)
                        .getParameters()).map(Parameter::getName).toArray(String[]::new));
    }

    @Test void elfSectionResourceViewsHaveOnlyTheFrozenPublicContract() throws Exception {
        assertTrue(java.lang.reflect.Modifier.isPublic(KernelSource.class
                .getMethod("elfVmlinux", ArtifactSource.class).getModifiers()));
        assertEquals(OptionalInt.class, BtfTable.class.getMethod("sectionIndex").getReturnType());
        assertEquals(AddressSpace.class, ElfSymbolTable.class.getMethod("addressSpace").getReturnType());
        assertEquals(UInt64.class, ElfCodeRegion.class.getMethod("sectionVirtualAddress").getReturnType());
        assertEquals(UInt64.class, ElfDataRegion.class.getMethod("sectionVirtualAddress").getReturnType());
        for (Class<?> resource : java.util.List.of(ElfSymbolTable.class, ElfCodeRegion.class,
                ElfDataRegion.class)) {
            assertTrue(java.lang.reflect.Modifier.isFinal(resource.getModifiers()));
            assertEquals(0, resource.getConstructors().length);
            assertEquals(ResourceOrigin.class, resource.getMethod("origin").getReturnType());
            assertEquals(ByteChunk.class, resource.getMethod("readFully", long.class, int.class).getReturnType());
        }
    }
}
