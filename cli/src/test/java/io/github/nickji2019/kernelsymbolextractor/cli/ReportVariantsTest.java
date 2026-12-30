/*
 * Checks serialization of report states, candidate conflicts, recovery evidence, and damage.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Tests concrete report variants through the CLI report writer. */
class ReportVariantsTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory;
    static final StableCode NONE = new StableCode("none");
    static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "io.github.nickji2019:kernel-symbol-extractor",
                    "1.0.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Creates an unsigned 64-bit fixture value from a nonnegative long. */
    static UInt64 u(long value) {
        return UInt64.fromBits(value);
    }

    /** Checks that actual report output preserves true, false, and unknown fields. */
    @Test
    void actualSleighReportExportsExistingFieldsTrueFalseAndUnknown() throws Exception {
        var root = new LinkedHashMap<String, Object>();
        root.put("format", "kse.request");
        root.put("revision", 1);
        root.put(
                "sources",
                List.of(
                        Map.of("id", "image", "kind", "arm64_image"),
                        Map.of("id", "symbols", "kind", "system_map")));
        List<Object> queries = new ArrayList<>();
        for (String member : List.of("prio", "pid", "tgid"))
            queries.add(
                    Map.of(
                            "id",
                            member,
                            "kind",
                            "member_offset",
                            "typeName",
                            "task_struct",
                            "memberPath",
                            List.of(member),
                            "providers",
                            List.of("arm64_disassembly")));
        List<CodeRule> rules = new ArrayList<>(example.TaskRules.create().rules());
        for (String function : List.of("remove_waiter", "task_prio", "missing")) {
            queries.add(Map.of("id", function, "kind", "code_predicate", "key", function));
            rules.add(
                    CodeRules.codePredicate(
                            function,
                            CodePatterns.exists(
                                    CodePatterns.scope(function),
                                    CodePatterns.systemRegisterRead(
                                            CodeRoot.SystemRegister.SP_EL0))));
        }
        root.put("queries", queries);
        root.put(
                "codeRules",
                Map.of("rules", ModelNodes.tree(rules, Map.of())));
        var encoded = new ByteArrayOutputStream();
        JsonDocument.write(encoded, root);
        var document = RequestCodec.read(new ByteArrayInputStream(encoded.toByteArray()));
        ByteBuffer image = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 768).putInt(56, 0x644d5241);
        int[] prio = {0xb9408400, 0x51019000, 0xd65f03c0};
        int[] ids = {
            0xd5384108,
            0xb40000a8,
            0xb9461d09,
            0xb9861908,
            0xaa098100,
            0xd65f03c0,
            0x928002a0,
            0xd65f03c0
        };
        for (int i = 0; i < prio.length; i++) image.putInt(256 + i * 4, prio[i]);
        for (int i = 0; i < ids.length; i++) image.putInt(384 + i * 4, ids[i]);
        var symbols =
                ("ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                                + "ffff000000000180 T bpf_get_current_pid_tgid\nffff000000000180 T remove_waiter\n")
                        .getBytes(StandardCharsets.US_ASCII);
        var bound =
                document.bind(
                        Map.of(
                                "image",
                                CodecTest.bytes(directory,image.array()),
                                "symbols",
                                CodecTest.bytes(directory,symbols)));
        var report =
                KernelExtractors.withCodeRules(bound.rules())
                        .extract(
                                List.copyOf(bound.sources().values()),
                                bound.request().queries().toArray(FactQuery<?>[]::new));
        long[] expected = {132, 0x618, 0x61c};
        for (int i = 0; i < 3; i++)
            assertEquals(
                    expected[i],
                    ((FactValue.OffsetValue)
                                    report.result(bound.request().queries().get(i))
                                            .candidates()
                                            .get(0)
                                            .value())
                            .value()
                            .toBits());
        assertEquals(
                new FactValue.FlagValue(true),
                report.result(bound.request().queries().get(3)).candidates().get(0).value());
        assertEquals(
                new FactValue.FlagValue(false),
                report.result(bound.request().queries().get(4)).candidates().get(0).value());
        assertTrue(report.result(bound.request().queries().get(5)).candidates().isEmpty());
        var nodes = export(document, bound, report);
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "value.flag_value".equals(n.get("node"))
                                                && Boolean.FALSE.equals(n.get("value"))));
        var observations =
                nodes.stream().filter(n -> "code_rule_observation".equals(n.get("node"))).toList();
        assertTrue(observations.stream().anyMatch(n -> Boolean.FALSE.equals(n.get("complete"))));
        assertTrue(observations.stream().anyMatch(n -> "match".equals(n.get("terminal"))));
        for (var node : observations) {
            assertEquals(
                    List.of(
                            "complete",
                            "dependencies",
                            "id",
                            "instructions",
                            "mapping",
                            "node",
                            "rule",
                            "semanticProof",
                            "terminal"),
                    List.copyOf(node.keySet()));
        }
        assertTrue(nodes.stream().anyMatch(n -> "code_witness_selection".equals(n.get("node"))));
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "proof.witness".equals(n.get("node"))
                                                && Boolean.FALSE.equals(n.get("predicateValue"))));
    }

    /** Checks that conflicting values and candidates remain reachable in serialized output. */
    @Test
    void conflictingValuesAndCandidatesRemainReachable() throws Exception {
        var document =
                CodecTest.read(
                        "{\"format\":\"kse.request\",\"revision\":1,\"sources\":[{\"id\":\"a\",\"kind\":\"system_map\"},{\"id\":\"b\",\"kind\":\"system_map\"}],\"queries\":[{\"id\":\"s\",\"kind\":\"symbol_lookup\",\"symbolName\":\"_text\",\"addressSpace\":\"static_virtual\"}]}");
        var bound =
                document.bind(
                        Map.of(
                                "a",
                                CodecTest.bytes(directory,
                                        "ffff000000000000 T _text\n"
                                                .getBytes(StandardCharsets.US_ASCII)),
                                "b",
                                CodecTest.bytes(directory,
                                        "ffff000000000010 T _text\n"
                                                .getBytes(StandardCharsets.US_ASCII))));
        var report =
                KernelExtractors.extract(
                        List.copyOf(bound.sources().values()),
                        bound.request().queries().toArray(FactQuery<?>[]::new));
        assertEquals(FactState.CONFLICT, report.result(bound.request().queries().get(0)).state());
        var nodes = export(document, bound, report);
        assertEquals(
                2, nodes.stream().filter(n -> "value.address_value".equals(n.get("node"))).count());
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "fact_result".equals(n.get("node"))
                                                && "conflict".equals(n.get("state"))
                                                && Boolean.FALSE.equals(n.get("usable"))));
    }

    /** Checks recovered candidates and damage are not serialized as ordinary values. */
    @Test
    void recoveredCandidatesAndDamageNeverBecomeOrdinaryValues() throws Exception {
        var document = CodecTest.read(CodecTest.request(CodecTest.MEMBER));
        var bound = document.validate();
        var query = (FactQuery.MemberOffset) bound.request().queries().get(0);
        var provider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        NONE,
                        PRODUCER,
                        List.of());
        var source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.PARTIAL,
                        new StableCode("fixture.partial"),
                        u(64),
                        provider);
        var location = new EvidenceLocation.ArtifactByteRange(u(0), u(64));
        var damage =
                new DamageObservation(
                        new StableCode("fixture.damage"),
                        List.of(),
                        List.of(
                                new DamageRange(
                                        new CheckedInterval(u(32), u(64)),
                                        new EvidenceLocation.ArtifactByteRange(u(32), u(32)))));
        var evidence =
                new RecoveryEvidence(
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        source,
                        location,
                        RecoveryStatus.UNIQUENESS_UNRESOLVED);
        var recovered =
                new RecoveredCandidate<>(
                        query,
                        new FactValue.OffsetValue(u(132), OffsetBase.STRUCT_MEMBER),
                        evidence,
                        damage);
        var result =
                new FactResult<FactValue.OffsetValue>(
                        FactState.PARTIAL,
                        false,
                        List.of(),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.UNAVAILABLE,
                                        new StableCode("fixture.partial"))),
                        List.of(),
                        List.of(),
                        List.of(recovered));
        var report =
                new ProviderFactReport(
                        bound.request(),
                        PRODUCER,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, result)),
                        List.of(source),
                        provider);
        var nodes = export(document, bound, report);
        assertTrue(nodes.stream().anyMatch(n -> "recovered_candidate".equals(n.get("node"))));
        assertTrue(nodes.stream().anyMatch(n -> "damage_observation".equals(n.get("node"))));
        assertTrue(
                nodes.stream()
                        .anyMatch(
                                n ->
                                        "fact_result".equals(n.get("node"))
                                                && "partial".equals(n.get("state"))
                                                && List.of().equals(n.get("candidates"))));
    }

    /** Serializes a report and returns its output entries for assertions. */
    static List<Map<String, Object>> export(
            RequestDocument doc, RequestDocument.Bound bound, FactReport report)
            throws IOException {
        var out = new ByteArrayOutputStream();
        new ReportWriter(bound.sourceIds()).write(out, doc, bound, report, List.of());
        var root =
                JsonDocument.object(
                        JsonDocument.read(new ByteArrayInputStream(out.toByteArray())), "$");
        assertEquals(false, root.get("autoSelect"));
        var nodes =
                JsonDocument.array(root.get("nodes"), "$").stream()
                        .map(v -> JsonDocument.object(v, "$"))
                        .toList();
        Set<String> ids = new HashSet<>();
        for (var node : nodes) assertTrue(ids.add((String) node.get("id")));
        CodecTest.checkReferences(root, ids);
        return nodes;
    }
}
