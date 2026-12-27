/*
 * Checks the built CLI distribution can execute the existing rules in an isolated Java 17
 * environment.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Tests the copied command-line distribution outside the source repository. */
class DistributionTest {
    @TempDir Path work;

    /**
     * Checks the copied distribution runs the existing rules under Java 17 without repository
     * files.
     */
    @Test
    void copiedDistributionRunsExistingRulesOutsideRepository() throws Exception {
        String nativeBinary = System.getProperty("kse.cli.native");
        Path copied = work.resolve("application");
        if (nativeBinary == null) {
            Path installed = Path.of(System.getProperty("kse.cli.distribution"));
            try (var paths = Files.walk(installed)) {
                for (Path path : paths.toList()) {
                    Path destination = copied.resolve(installed.relativize(path));
                    if (Files.isDirectory(path)) Files.createDirectories(destination);
                    else Files.copy(path, destination, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        } else {
            Files.createDirectories(copied);
            Files.copy(Path.of(nativeBinary), copied.resolve(Path.of(nativeBinary).getFileName()),
                    StandardCopyOption.COPY_ATTRIBUTES);
        }
        Path request = work.resolve("request.json"),
                image = work.resolve("image"),
                symbols = work.resolve("symbols"),
                report = work.resolve("report.json");
        Files.write(image, CliTest.image());
        Files.writeString(
                symbols,
                "ffff000000000000 T _text\nffff000000000100 T task_prio\nffff000000000180 T bpf_get_current_pid_tgid\n");
        Files.writeString(
                request,
                """
                {"format":"kse.request","revision":1,"sources":[{"id":"image","kind":"arm64_image"},{"id":"symbols","kind":"system_map"}],
                 "codeRules":SAMPLE_RULES,"queries":[
                  {"id":"prio","kind":"member_offset","typeName":"task_struct","memberPath":["prio"],"providers":["arm64_disassembly"]},
                  {"id":"pid","kind":"member_offset","typeName":"task_struct","memberPath":["pid"],"providers":["arm64_disassembly"]},
                  {"id":"tgid","kind":"member_offset","typeName":"task_struct","memberPath":["tgid"],"providers":["arm64_disassembly"]}]}
                """.replace("SAMPLE_RULES", CodecTest.rulesJson()));
        Path executable = nativeBinary == null ? copied.resolve("bin/kse")
                : copied.resolve(Path.of(nativeBinary).getFileName());
        var command = new ArrayList<>(List.of(executable.toString()));
        command.addAll(
                List.of(
                        CliTest.arguments(
                                request, report, Map.of("image", image, "symbols", symbols))));
        ProcessBuilder builder =
                new ProcessBuilder(command)
                        .directory(work.toFile())
                        .redirectOutput(work.resolve("stdout").toFile())
                        .redirectError(work.resolve("stderr").toFile());
        if (nativeBinary == null)
            builder.environment().put("JAVA_HOME", System.getProperty("kse.cli.javaHome"));
        else builder.environment().remove("JAVA_HOME");
        Process process = builder.start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), Files.readString(work.resolve("stderr")));
            assertEquals(0, Files.size(work.resolve("stdout")));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            }
        }
        var root = CliTest.parsed(Files.readAllBytes(report));
        assertEquals("completed", root.get("terminal"));
        var nodes =
                JsonDocument.array(root.get("nodes"), "$").stream()
                        .map(v -> JsonDocument.object(v, "$"))
                        .toList();
        Set<String> values = new HashSet<>();
        nodes.stream()
                .filter(
                        n ->
                                "value.offset_value".equals(n.get("node"))
                                        && "struct_member".equals(n.get("offsetBase")))
                .forEach(n -> values.add((String) n.get("value")));
        assertEquals(Set.of("132", "1560", "1564"), values);
        if (nativeBinary == null) assertTrue(Files.isRegularFile(copied.resolve("LICENSE")));
    }
}
