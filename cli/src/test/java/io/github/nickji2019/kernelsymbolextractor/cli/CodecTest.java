package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CodecTest {
    static RequestDocument read(String json) throws IOException {
        return RequestCodec.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
    static final String MEMBER = "{\"id\":\"prio\",\"kind\":\"member_offset\",\"typeName\":\"task_struct\",\"memberPath\":[\"prio\"]}";
    static String request(String queries) { return "{\"format\":\"kse.request\",\"revision\":1,\"sources\":[],\"queries\":[" + queries + "]}"; }
    @Test void defaultsPreserveTheExistingJavaQuery() throws Exception {
        var bound = read(request(MEMBER)).validate();
        assertEquals(FactQuery.memberOffset("task_struct", "prio"), bound.request().queries().get(0));
        assertTrue(bound.rules().rules().isEmpty());
    }
    @Test void builtinRoundTripFreezesExactlyTheExistingThreeRules() throws Exception {
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":{\"includeBuiltins\":true}"));
        ByteArrayOutputStream out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        var restored = RequestCodec.read(new ByteArrayInputStream(out.toByteArray())).validate();
        assertEquals(CodeRules.builtin(), restored.rules()); assertEquals(3, restored.rules().rules().size());
        assertEquals(doc.validate().request(), restored.request());
    }
    @Test void explicitlyWrittenPredicateHasTheSameAstAsJava() throws Exception {
        var doc = read("""
                {"format":"kse.request","revision":1,"sources":[],
                 "queries":[{"id":"read","kind":"code_predicate","key":"read.sp_el0"}],
                 "codeRules":{"rules":[{"node":"code_predicate_rule","target":{"node":"predicate_target","key":"read.sp_el0"},
                   "pattern":{"node":"pattern.exists","scope":{"node":"code_scope","function":"remove_waiter"},
                     "event":{"node":"event.system_register_read","register":"sp_el0"}}}]}}
                """);
        assertEquals(CodeRules.codePredicate("read.sp_el0", CodePatterns.exists(CodePatterns.scope("remove_waiter"),
                CodePatterns.systemRegisterRead(CodeRoot.SystemRegister.SP_EL0))), doc.validate().rules().rules().get(0));
    }
    @Test void allQueryKindsAndSourcesBindAndRoundTripWithoutOpeningInputs() throws Exception {
        List<Object> sources = new ArrayList<>();
        for (SourceKind kind : SourceKind.values()) {
            var source = new LinkedHashMap<String, Object>();
            source.put("id", ModelNodes.word(kind)); source.put("kind", ModelNodes.word(kind));
            if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX) source.put("target", "aarch64_le");
            if (kind == SourceKind.KALLSYMS_TEXT) source.put("addressSpace", "runtime_virtual");
            sources.add(source);
        }
        List<Object> queries = new ArrayList<>();
        for (var shape : ModelNodes.TYPES.values()) if (FactQuery.class.isAssignableFrom(shape.type())) {
            var query = new LinkedHashMap<String, Object>();
            query.put("id", "q" + queries.size()); query.put("kind", shape.tag().substring(6));
            for (var field : shape.fields()) switch (field.getName()) {
                case "typeName" -> query.put("typeName", "task_struct");
                case "memberName" -> query.put("memberName", "prio");
                case "memberPath" -> query.put("memberPath", List.of("prio"));
                case "symbolName" -> query.put("symbolName", "_text");
                case "addressSpace" -> query.put("addressSpace", "static_virtual");
                case "target" -> query.put("target", "18446744073709551615");
                case "direction" -> query.put("direction", "before");
                case "key" -> query.put("key", "reads.sp_el0");
                case "view" -> query.put("view", "active");
                case "path" -> query.put("path", "/");
                case "propertyName" -> query.put("propertyName", "compatible");
                case "label" -> query.put("label", "Kernel code");
                default -> { }
            }
            queries.add(query);
        }
        var root = Map.of("format", "kse.request", "revision", 1, "sources", sources, "queries", queries,
                "views", List.of(Map.of("id", "active", "kind", "overlay", "baseChild", Map.of("source", "raw_fdt", "childIndex", 0),
                        "overlays", List.of(Map.of("source", "dtbo", "childIndex", 1)))));
        var out = new ByteArrayOutputStream(); JsonDocument.write(out, root);
        var doc = RequestCodec.read(new ByteArrayInputStream(out.toByteArray()));
        var bound = doc.validate(); assertEquals(FactKind.values().length, bound.request().queries().size());
        assertEquals(13, bound.sources().size());
        out.reset(); RequestCodec.write(out, doc);
        var again = RequestCodec.read(new ByteArrayInputStream(out.toByteArray())).validate();
        assertEquals(bound.queryIds(), again.queryIds());
        assertEquals(bound.request().queries().stream().map(FactQuery::factKind).toList(), again.request().queries().stream().map(FactQuery::factKind).toList());
        assertTrue(again.sourceIds().size() == 13);
    }
    @Test void duplicateKeysAndUnrecognizedFieldsAreRejectedWithoutEchoingThem() {
        for (String json : List.of(request(MEMBER).replace("\"revision\":1", "\"revision\":1,\"revision\":1"),
                request(MEMBER).replace("\"revision\":1", "\"revision\":2"),
                request(MEMBER).replace("\"revision\":1", "\"revision\":1,\"/private/secret\":true"),
                request(MEMBER.replace("\"typeName\"", "\"badField\"")))) {
            DocumentException error = assertThrows(DocumentException.class, () -> read(json));
            assertFalse(error.getMessage().contains("/private/secret"));
        }
    }
    @Test void duplicateQueriesAndEmptyProvidersAreRejected() {
        assertThrows(DocumentException.class, () -> read(request(MEMBER + "," + MEMBER.replace("\"id\":\"prio\"", "\"id\":\"another\""))));
        assertThrows(DocumentException.class, () -> read(request(MEMBER.replace("\"kind\"", "\"providers\":[],\"kind\""))));
    }
    @Test void absentAndNullRequiredFieldsAreNotDefaults() {
        assertThrows(DocumentException.class, () -> read(request(MEMBER.replace("\"task_struct\"", "null"))));
        assertThrows(DocumentException.class, () -> read(request(MEMBER.replace("\"kind\"", "\"scope\":null,\"kind\""))));
    }
    @Test void numericBoundsAndTypeDistinctionsAreStrict() {
        for (String target : List.of("18446744073709551616", "-1", "1.0"))
            assertThrows(DocumentException.class, () -> read(request("{\"id\":\"x\",\"kind\":\"symbol_neighbor\",\"target\":\"" + target + "\",\"addressSpace\":\"static_virtual\",\"direction\":\"before\"}")));
        assertThrows(DocumentException.class, () -> read(request(MEMBER).replace("\"revision\":1", "\"revision\":1.0")));
    }
    @Test void parserRejectsTruncationTrailingDataAndInvalidUnicode() {
        for (String json : List.of("{", "[1,", request(MEMBER) + "{}", "{\"x\":\"\\uD800\"}"))
            assertThrows(DocumentException.class, () -> read(json));
        assertThrows(DocumentException.class, () -> JsonDocument.read(new ByteArrayInputStream(new byte[]{(byte) 0xc0, (byte) 0x80})));
    }
    @Test void byteDepthStringAndCollectionBudgetsRejectTheirNextValue() throws Exception {
        assertThrows(DocumentException.class, () -> JsonDocument.read(new ByteArrayInputStream(new byte[JsonDocument.MAX_BYTES + 1])));
        assertThrows(DocumentException.class, () -> JsonDocument.read(new ByteArrayInputStream(("[".repeat(65) + "0" + "]".repeat(65)).getBytes(StandardCharsets.UTF_8))));
        assertEquals("a".repeat(65536), JsonDocument.read(new ByteArrayInputStream(('"' + "a".repeat(65536) + '"').getBytes(StandardCharsets.UTF_8))));
        assertThrows(DocumentException.class, () -> JsonDocument.read(new ByteArrayInputStream(('"' + "a".repeat(65537) + '"').getBytes(StandardCharsets.UTF_8))));
        assertThrows(DocumentException.class, () -> read(request(String.join(",", Collections.nCopies(1025, MEMBER)))));
    }
    @Test void missingSourceViewAndUnboundOutputVariablesAreRejected() {
        assertThrows(DocumentException.class, () -> read(request("{\"id\":\"x\",\"kind\":\"device_tree_memory\",\"view\":\"missing\"}")));
        var rule = Map.of("node", "member_offset_rule", "target", Map.of("node", "member_target", "typeName", "task_struct", "memberPath", List.of("prio")),
                "output", "unbound", "pattern", ModelNodes.tree(CodeRules.builtin().rules().get(0).pattern(), Map.of()));
        assertThrows(DocumentException.class, () -> ModelNodes.decode(rule, CodeRule.class, "$.codeRules.rules[0]"));
    }
    @Test void graphWriterPreservesSharedIdentityAndDistinctEqualSources() throws Exception {
        var doc = read("{\"format\":\"kse.request\",\"revision\":1,\"sources\":[{\"id\":\"a\",\"kind\":\"system_map\"},{\"id\":\"b\",\"kind\":\"system_map\"}],\"queries\":[{\"id\":\"symbol\",\"kind\":\"symbol_lookup\",\"symbolName\":\"_text\",\"addressSpace\":\"static_virtual\"}]}");
        var bound = doc.bind(Map.of("a", bytes("ffffffffffffffff T _text\n".getBytes(StandardCharsets.US_ASCII)), "b", bytes("ffffffffffffffff T _text\n".getBytes(StandardCharsets.US_ASCII))));
        var report = KernelExtractors.extract(List.copyOf(bound.sources().values()), bound.request().queries().toArray(FactQuery<?>[]::new));
        var out = new ByteArrayOutputStream(); new ReportWriter(bound.sourceIds()).write(out, doc, bound, report, List.of());
        var root = JsonDocument.object(JsonDocument.read(new ByteArrayInputStream(out.toByteArray())), "$");
        var nodes = JsonDocument.array(root.get("nodes"), "$.nodes");
        assertEquals(2, nodes.stream().map(v -> JsonDocument.object(v, "$" )).filter(v -> "source_attempt".equals(v.get("node"))).count());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertEquals(report.attempts().get(0), report.attempts().get(1));
        assertEquals(2, nodes.stream().map(v -> JsonDocument.object(v, "$" )).filter(v -> "provider_attempt".equals(v.get("node"))).count());
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("18446744073709551615"));
        Set<String> ids = new HashSet<>();
        for (var node : nodes) assertTrue(ids.add((String) JsonDocument.object(node, "$").get("id")));
        checkReferences(root, ids);
        Path generated = Path.of("build/test-documents"); Files.createDirectories(generated);
        Files.write(generated.resolve("symbol-report.json"), out.toByteArray());
    }
    static void checkReferences(Object value, Set<String> ids) {
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey("ref")) assertTrue(ids.contains(map.get("ref")));
            map.values().forEach(v -> checkReferences(v, ids));
        } else if (value instanceof List<?> list) list.forEach(v -> checkReferences(v, ids));
    }
    @Test void everySealedReportValueAndRuleHasAnExplicitDescriptor() {
        for (Class<?> parent : List.of(FactValue.class, FactQuery.class, CodeRule.class, RulePattern.class, CodeExpression.class, FactAttempt.class))
            for (Class<?> child : parent.getPermittedSubclasses())
                assertTrue(ModelNodes.TYPES.containsKey(child) || child == FactValue.AddressValue.class, child.getSimpleName());
        assertEquals(150, ModelNodes.TYPES.size());
    }
    @Test void schemasArePackagedAndClosed() throws Exception {
        for (String name : List.of("request.schema.json", "report.schema.json")) try (var in = getClass().getResourceAsStream("/" + name)) {
            assertNotNull(in); var schema = JsonDocument.object(JsonDocument.read(in), "$");
            if (name.equals("request.schema.json")) assertEquals(false, schema.get("additionalProperties"));
            else for (Object branch : JsonDocument.array(schema.get("oneOf"), "$"))
                assertEquals(false, JsonDocument.object(branch, "$").get("additionalProperties"));
        }
    }
    static ArtifactSource bytes(byte[] supplied) {
        byte[] data = supplied.clone();
        return new ArtifactSource() {
            public ReadLease openRead() { return new ReadLease() {
                public long size() { return data.length; }
                public ByteChunk readFully(long offset, int length) { return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length).slice().asReadOnlyBuffer()); }
                public void close() { }
            }; }
        };
    }
}
