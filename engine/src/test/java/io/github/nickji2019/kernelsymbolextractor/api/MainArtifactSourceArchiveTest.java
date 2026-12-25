package io.github.nickji2019.kernelsymbolextractor.api;

import java.io.File;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MainArtifactSourceArchiveTest {
    @Test
    void sourcesArchiveContainsApiAndKotlinEngineSources() throws Exception {
        File archive = new File(System.getProperty("kse.main.sources.jar"));
        try (ZipFile zip = new ZipFile(archive)) {
            List<String> entries = zip.stream().map(entry -> entry.getName()).toList();

            assertExactlyOnce(entries, "io/github/nickji2019/kernelsymbolextractor/api/fact/AnalysisRequest.java");
            assertExactlyOnce(entries, "io/github/nickji2019/kernelsymbolextractor/internal/identity/BuildIdentityProvider.kt");
            assertExactlyOnce(entries, "io/github/nickji2019/kernelsymbolextractor/KernelExtractors.java");
        }
    }

    @Test
    void javadocArchiveContainsPublicApiAndEngineFacadePages() throws Exception {
        File archive = new File(System.getProperty("kse.main.javadoc.jar"));
        try (ZipFile zip = new ZipFile(archive)) {
            List<String> entries = zip.stream().map(entry -> entry.getName()).toList();

            assertExactlyOnce(entries, "io/github/nickji2019/kernelsymbolextractor/api/fact/AnalysisRequest.html");
            assertExactlyOnce(entries, "io/github/nickji2019/kernelsymbolextractor/KernelExtractors.html");
        }
    }

    private static void assertExactlyOnce(List<String> entries, String expected) {
        assertTrue(entries.stream().filter(expected::equals).count() == 1,
                () -> "Expected exactly one archive entry for " + expected);
    }
}
