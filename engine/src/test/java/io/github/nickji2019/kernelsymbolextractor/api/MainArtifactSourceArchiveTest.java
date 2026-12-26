/*
 * Verifies that published archives include the intended Java and Kotlin source and API
 * documentation files.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies that the source archive contains the public API and Kotlin engine sources. */
final class MainArtifactSourceArchiveTest {
    /** Checks that the expected archive entry occurs once and only once. */
    private static void assertExactlyOnce(List<String> entries, String expected) {
        assertEquals(
                1,
                entries.stream().filter(expected::equals).count(),
                () -> "Expected exactly one archive entry for " + expected);
    }

    /** Checks that the published sources archive contains the API and engine source files. */
    @Test
    void sourcesArchiveContainsApiAndKotlinEngineSources() throws Exception {
        File archive = new File(System.getProperty("kse.main.sources.jar"));
        try (ZipFile zip = new ZipFile(archive)) {
            List<String> entries = zip.stream().map(entry -> entry.getName()).toList();

            assertExactlyOnce(
                    entries,
                    "io/github/nickji2019/kernelsymbolextractor/api/fact/AnalysisRequest.java");
            assertExactlyOnce(
                    entries,
                    "io/github/nickji2019/kernelsymbolextractor/internal/identity/BuildIdentityProvider.kt");
            assertExactlyOnce(
                    entries, "io/github/nickji2019/kernelsymbolextractor/KernelExtractors.java");
        }
    }

    /**
     * Checks that the Javadoc archive includes public API pages and engine facade documentation.
     */
    @Test
    void javadocArchiveContainsPublicApiAndEngineFacadePages() throws Exception {
        File archive = new File(System.getProperty("kse.main.javadoc.jar"));
        try (ZipFile zip = new ZipFile(archive)) {
            List<String> entries = zip.stream().map(entry -> entry.getName()).toList();

            assertExactlyOnce(
                    entries,
                    "io/github/nickji2019/kernelsymbolextractor/api/fact/AnalysisRequest.html");
            assertExactlyOnce(
                    entries, "io/github/nickji2019/kernelsymbolextractor/KernelExtractors.html");
        }
    }
}
