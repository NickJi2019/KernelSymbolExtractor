/*
 * Checks reflection-visible public API names, parameter metadata, and resource method contracts.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises reflection-visible API names and metadata that form part of the published ABI. */
final class PublicApiReflectionAbiTest {
    /** Checks that a public record constructor retains parameter-name metadata for reflection. */
    @Test
    void publicRecordConstructorKeepsItsParameterNameMetadata() throws Exception {
        Constructor<AnalysisRequest> constructor =
                AnalysisRequest.class.getConstructor(java.util.List.class);
        Parameter[] parameters = constructor.getParameters();

        assertArrayEquals(
                new String[] {"queries"},
                java.util.Arrays.stream(parameters).map(Parameter::getName).toArray(String[]::new));
        assertTrue(java.util.Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    /**
     * Checks removal of root analyzer methods while prepared analyzer method names remain stable.
     */
    @Test
    void rootAnalyzerMethodsAreRemovedAndPreparedNamesRemainStable() throws Exception {
        assertThrows(
                NoSuchMethodException.class,
                () ->
                        KernelAnalyzer.class.getMethod(
                                "analyze", AnalysisRequest.class, KernelInput[].class));
        assertThrows(
                NoSuchMethodException.class,
                () ->
                        KernelAnalyzer.class.getMethod(
                                "analyze",
                                AnalysisRequest.class,
                                java.util.List.class,
                                java.util.List.class));
        Parameter[] parameters =
                KernelAnalyzer.class
                        .getMethod("analyzePrepared", AnalysisRequest.class, java.util.List.class)
                        .getParameters();
        assertArrayEquals(
                new String[] {"request", "resources"},
                Arrays.stream(parameters).map(Parameter::getName).toArray(String[]::new));
        assertTrue(Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    /** Checks the caller-owned contract and parameter names of the prepared static-data method. */
    @Test
    void preparedStaticDataMethodKeepsItsCallerOwnedContractAndNames() throws Exception {
        Parameter[] parameters =
                KernelExtractors.class
                        .getMethod(
                                "extractStaticData",
                                AnalysisRequest.class,
                                Arm64Image.class,
                                FactReport.class,
                                UInt64.class)
                        .getParameters();
        assertArrayEquals(
                new String[] {"request", "image", "dependencies", "textImageOffset"},
                Arrays.stream(parameters).map(Parameter::getName).toArray(String[]::new));
        assertTrue(Arrays.stream(parameters).allMatch(Parameter::isNamePresent));
    }

    /** Checks stable parameter names on prepared analyzer methods. */
    @Test
    void preparedAnalyzerMethodsKeepStableParameterNames() throws Exception {
        assertArrayEquals(
                new String[] {"request", "resources"},
                Arrays.stream(
                                KernelAnalyzer.class
                                        .getMethod(
                                                "analyzePrepared",
                                                AnalysisRequest.class,
                                                java.util.List.class)
                                        .getParameters())
                        .map(Parameter::getName)
                        .toArray(String[]::new));
        assertArrayEquals(
                new String[] {"request", "resources", "externalCalls"},
                Arrays.stream(
                                KernelAnalyzer.class
                                        .getMethod(
                                                "analyzePrepared",
                                                AnalysisRequest.class,
                                                java.util.List.class,
                                                java.util.List.class)
                                        .getParameters())
                        .map(Parameter::getName)
                        .toArray(String[]::new));
        assertArrayEquals(
                new String[] {"request", "resources", "textImageOffsets", "externalCalls"},
                Arrays.stream(
                                KernelAnalyzer.class
                                        .getMethod(
                                                "analyzePrepared",
                                                AnalysisRequest.class,
                                                java.util.List.class,
                                                java.util.Map.class,
                                                java.util.List.class)
                                        .getParameters())
                        .map(Parameter::getName)
                        .toArray(String[]::new));
        assertArrayEquals(
                new String[] {
                    "request",
                    "resources",
                    "textImageOffsets",
                    "deviceTreeBindings",
                    "externalCalls"
                },
                Arrays.stream(
                                KernelAnalyzer.class
                                        .getMethod(
                                                "analyzePrepared",
                                                AnalysisRequest.class,
                                                java.util.List.class,
                                                java.util.Map.class,
                                                java.util.Map.class,
                                                java.util.List.class)
                                        .getParameters())
                        .map(Parameter::getName)
                        .toArray(String[]::new));
    }

    /** Checks that ELF section resource views expose only the frozen public method contract. */
    @Test
    void elfSectionResourceViewsHaveOnlyTheFrozenPublicContract() throws Exception {
        assertTrue(
                java.lang.reflect.Modifier.isPublic(
                        KernelSource.class
                                .getMethod("elfVmlinux", java.nio.file.Path.class)
                                .getModifiers()));
        assertEquals(OptionalInt.class, BtfTable.class.getMethod("sectionIndex").getReturnType());
        assertEquals(
                AddressSpace.class, ElfSymbolTable.class.getMethod("addressSpace").getReturnType());
        assertEquals(
                UInt64.class,
                ElfDataRegion.class.getMethod("sectionVirtualAddress").getReturnType());
        for (Class<?> resource : java.util.List.of(ElfSymbolTable.class, ElfDataRegion.class)) {
            assertTrue(java.lang.reflect.Modifier.isFinal(resource.getModifiers()));
            assertEquals(0, resource.getConstructors().length);
            assertEquals(ResourceOrigin.class, resource.getMethod("origin").getReturnType());
            assertEquals(
                    ByteBuffer.class,
                    resource.getMethod("readFully", long.class, int.class).getReturnType());
        }
    }
}
