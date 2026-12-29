package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * IDE profiling entry for the Sony 5.15 fixture used by the paired performance runs.
 * Set KSE_BTF_PROFILE_INPUT to its boot.img and profile either test with the IDE's JUnit runner.
 * Preparation and cleanup are included; this class does not start a profiler or force GC.
 */
final class BtfProfilingTest {
    @TempDir Path output;
    private PreparedResources owner;
    private Arm64Image image;

    @BeforeEach
    void prepareImage() {
        String input = System.getenv("KSE_BTF_PROFILE_INPUT");
        assumeTrue(input != null && !input.isBlank(), "Set KSE_BTF_PROFILE_INPUT to the Sony 5.15 boot image");
        assertTrue(Files.isRegularFile(Path.of(input)), "Configured image must be a regular file");
        var ready = assertInstanceOf(PreparationOutcome.Ready.class,
                KernelResources.prepare(KernelSource.androidBoot(Path.of(input))));
        owner = ready.resources();
        image = owner.resources().stream().filter(Arm64Image.class::isInstance)
                .map(Arm64Image.class::cast).findFirst().orElseThrow();
    }

    @AfterEach
    void closeImage() throws IOException {
        if (owner != null) owner.close();
    }

    @Test
    void extractPreparedBtf() throws IOException {
        var request = BtfProfileMain.request();
        var outcome = KernelExtractors.btf().extract(request, image);
        var completed = assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        var facts = assertInstanceOf(ProviderFactReport.class, completed.report());
        assertEquals(17, request.queries().size());
        try (var writer = Files.newBufferedWriter(output.resolve("report.txt"))) {
            writer.write("producer=" + facts.producer() + "\n");
            writer.write("attempts=" + facts.attempts() + "\n");
            writer.write("sources=" + facts.sources() + "\n");
            for (var query : request.queries()) {
                var result = facts.result(query);
                assertEquals(FactState.VALUE, result.state());
                assertTrue(result.complete());
                writer.write("query=" + query + "\nresult=" + result + "\n");
            }
        }
    }

    @Test
    void scanPreparedBtf() throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        var records = output.resolve("records.txt");
        long[] count = {0};
        try (var stream = new DigestOutputStream(Files.newOutputStream(records), digest);
             var writer = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
            var outcome = KernelExtractors.btf().scan(BtfProfileMain.request(), image, record -> {
                try {
                    writer.write(record.toString());
                    writer.write('\n');
                    count[0]++;
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
            assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        }
        assertEquals(1874, count[0]);
        assertEquals(330528, Files.size(records));
        // Captured by the earlier paired run, not generated from this invocation.
        assertEquals("57969225424743a34e6f1918f75a489a85848784a7f706dcc6543bf922b7fa3f",
                HexFormat.of().formatHex(digest.digest()));
    }
}
