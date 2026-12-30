package io.github.nickji2019.kernelsymbolextractor.cli;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs caller-owned Code rules against Boot without an external symbol map. */
class SonyBootRulesTest {
    private static final String REQUEST = "/sony-510-boot.json";
    private static final Set<String> PARTIAL = Set.of("atomic_flags", "pi_lock", "pi_top_task");

    @TempDir Path dir;

    @Test void sampleBindsWithoutAnImage() throws Exception {
        try (var input = getClass().getResourceAsStream(REQUEST)) {
            var bound = RequestCodec.read(input).validate();
            assertEquals(19, bound.rules().rules().size());
            assertEquals(List.of(
                    "prio", "pid", "tgid", "atomic_flags", "comm", "cred", "normal_prio",
                    "pi_blocked_on", "pi_lock", "pi_top_task", "pi_waiters", "real_cred",
                    "sched_task_group", "seccomp_mode", "tasks", "symbol-_text", "symbol-_stext",
                    "symbol-init_task", "symbol-init_cred", "symbol-task_prio",
                    "symbol-bpf_get_current_pid_tgid", "symbol-linux_banner", "symbol-swapper_pg_dir",
                    "layout-task_struct", "layout-cred"), bound.queryIds());
            assertEquals(Set.of("kernel"), bound.sources().keySet());
        }
    }

    @Test void so54c510UsesEmbeddedSymbolsWithoutBtf() throws Exception {
        checkBoot("KSE_TEST_510_BOOT_IMAGE", Map.ofEntries(
                Map.entry("prio", 132), Map.entry("pid", 1480), Map.entry("tgid", 1484),
                Map.entry("atomic_flags", 1424), Map.entry("comm", 1936), Map.entry("cred", 1920),
                Map.entry("normal_prio", 140), Map.entry("pi_blocked_on", 2200),
                Map.entry("pi_lock", 2156), Map.entry("pi_top_task", 2192), Map.entry("pi_waiters", 2176),
                Map.entry("real_cred", 1912), Map.entry("sched_task_group", 784),
                Map.entry("seccomp_mode", 2120), Map.entry("tasks", 1224)),
                Set.of("layout-task_struct", "layout-cred"));
    }

    /** Offsets from a separate BTF-only run on A301SO 67.2.A.3.178. */
    @Test void a301so515KeepsTheSingleRecipeCandidateUnselected() throws Exception {
        checkBoot("KSE_TEST_BOOT_IMAGE", Map.ofEntries(
                Map.entry("prio", 124), Map.entry("pid", 1496), Map.entry("tgid", 1500),
                Map.entry("atomic_flags", 1432), Map.entry("comm", 1960), Map.entry("cred", 1944),
                Map.entry("normal_prio", 132), Map.entry("pi_blocked_on", 2224),
                Map.entry("pi_lock", 2180), Map.entry("pi_top_task", 2216), Map.entry("pi_waiters", 2200),
                Map.entry("real_cred", 1936), Map.entry("sched_task_group", 1024),
                Map.entry("seccomp_mode", 2144), Map.entry("tasks", 1232)),
                Set.of("pi_blocked_on"));
    }

    private void checkBoot(String variable, Map<String, Integer> expected, Set<String> unavailable)
            throws Exception {
        String image = System.getenv(variable);
        assumeTrue(image != null && !image.isBlank(), variable);
        Path request = dir.resolve("request.json"), report = dir.resolve("report.json");
        try (var input = getClass().getResourceAsStream(REQUEST)) {
            Files.copy(input, request);
        }
        var errors = new ByteArrayOutputStream();
        assertEquals(1, Main.run(CliTest.arguments(request, report, Map.of("kernel", Path.of(image))),
                new ByteArrayOutputStream(), new PrintStream(errors)), errors.toString());
        var result = CliTest.parsed(Files.readAllBytes(report));
        assertEquals("completed", result.get("terminal"));
        var nodes = new HashMap<Object, Map<String, Object>>();
        for (var entry : JsonDocument.array(result.get("nodes"), "$")) {
            var node = JsonDocument.object(entry, "$");
            nodes.put(node.get("id"), node);
        }
        var queries = JsonDocument.array(JsonDocument.object(result.get("request"), "$").get("queries"), "$");
        var outputs = JsonDocument.array(result.get("outputs"), "$");
        assertEquals(25, queries.size());
        assertEquals(queries.size(), outputs.size());
        var fields = new HashSet<String>();
        for (int i = 0; i < outputs.size(); i++) {
            var query = JsonDocument.object(queries.get(i), "$");
            var id = (String) query.get("id");
            var output = nodes.get(ref(outputs.get(i)));
            var raw = nodes.get(ref(output.get("rawResult")));
            boolean usable = !unavailable.contains(id);
            assertEquals(usable, output.get("outputUsable"), id);
            var candidates = JsonDocument.array(raw.get("candidates"), id);
            if (!expected.containsKey(id)) {
                if (!usable) {
                    assertEquals("no_candidate", output.get("state"), id);
                    assertTrue(candidates.isEmpty(), id);
                    var attempts = JsonDocument.array(raw.get("attempts"), id);
                    assertEquals("btf.no_table", nodes.get(ref(attempts.get(0))).get("reason"), id);
                }
                continue;
            }
            fields.add(id);
            assertEquals(List.of("arm64_disassembly"), query.get("providers"), id);
            assertEquals(usable && !PARTIAL.contains(id), raw.get("complete"), id);
            assertEquals(1, candidates.size(), id);
            var candidate = nodes.get(ref(candidates.get(0)));
            assertEquals(expected.get(id).toString(), nodes.get(ref(candidate.get("value"))).get("value"), id);
            assertEquals(usable, candidate.get("policySatisfied"), id);
            assertEquals(usable ? candidates.get(0) : null, output.get("selectedCandidate"), id);
            if (id.equals("real_cred") || id.equals("pi_blocked_on")) {
                var verification = JsonDocument.object(query.get("verification"), id);
                assertEquals("allow_independent_recipes", verification.get("kind"), id);
                assertEquals("code_analysis", verification.get("family"), id);
                assertEquals("2", verification.get("minimum").toString(), id);
                var rules = new HashSet<Object>();
                for (var evidence : JsonDocument.array(candidate.get("evidence"), id)) {
                    var observation = nodes.get(ref(nodes.get(ref(evidence)).get("codeRule")));
                    rules.add(ref(observation.get("rule")));
                }
                assertEquals(usable ? 2 : 1, rules.size(), id);
            }
        }
        assertEquals(expected.keySet(), fields);
    }

    private static Object ref(Object reference) {
        return JsonDocument.object(reference, "$").get("ref");
    }
}
