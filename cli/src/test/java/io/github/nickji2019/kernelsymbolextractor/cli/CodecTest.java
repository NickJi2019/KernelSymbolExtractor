/*
 * Checks request JSON defaults, validation, graph identity, report descriptors, and packaged
 * schema resources.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import example.TaskRules;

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

/** Tests the request codec using valid and malformed JSON documents. */
class CodecTest {
    @Test
    void bindingReusesValidatedValuesButRebuildsEverySourceDependentView() throws Exception {
        String json = """
                {"format":"kse.request","revision":1,
                 "sources":[{"id":"tree","kind":"raw_fdt"}],
                 "views":[{"id":"active","kind":"base","baseChild":{"source":"tree","childIndex":0}}],
                 "queries":[{"id":"symbol","kind":"symbol_lookup","symbolName":"_text","addressSpace":"static_virtual"},
                            {"id":"property","kind":"device_tree_property","view":"active","path":"/","propertyName":"model"}]}
                """;
        var document = read(json);
        var validated = document.validate();
        var first = document.bind(Map.of("tree", Path.of("first")));
        var second = document.bind(Map.of("tree", Path.of("second")));
        assertSame(validated, document.validate());
        assertSame(validated.rules(), first.rules());
        assertSame(first.rules(), second.rules());
        assertSame(validated.request().queries().get(0), first.request().queries().get(0));
        assertSame(first.request().queries().get(0), second.request().queries().get(0));
        var firstTree = (FactQuery.DeviceTreeProperty) first.request().queries().get(1);
        var secondTree = (FactQuery.DeviceTreeProperty) second.request().queries().get(1);
        assertSame(first.views().get("active"), firstTree.view());
        assertSame(second.views().get("active"), secondTree.view());
        assertSame(first.sources().get("tree"), firstTree.view().baseChild().input().source());
        assertSame(second.sources().get("tree"), secondTree.view().baseChild().input().source());
        assertNotSame(validated.sources().get("tree"), first.sources().get("tree"));
        assertNotSame(first.sources().get("tree"), second.sources().get("tree"));
        assertThrows(DocumentException.class, () -> document.bind(Map.of()));
        assertThrows(DocumentException.class, () -> document.bind(Map.of("wrong", Path.of("file"))));

        var syntax = new LinkedHashMap<>(document.syntax());
        syntax.put("codeRules", Map.of("includeBuiltins", false,
                "rules", TaskRules.create().rules().stream().map(rule -> ModelNodes.tree(rule, Map.of())).toList()));
        var output = new ByteArrayOutputStream();
        JsonDocument.write(output, syntax);
        var withRules = RequestCodec.read(new ByteArrayInputStream(output.toByteArray()));
        assertEquals(TaskRules.create(), withRules.validate().rules());
        assertSame(withRules.validate().rules(), withRules.bind(Map.of("tree", Path.of("input"))).rules());
    }

    @org.junit.jupiter.api.io.TempDir Path directory;
    /** Reads a request document from a JSON string. */
    static RequestDocument read(String json) throws IOException {
        return RequestCodec.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    static final String MEMBER =
            "{\"id\":\"prio\",\"kind\":\"member_offset\",\"typeName\":\"task_struct\",\"memberPath\":[\"prio\"]}";

    /** Builds a minimal request JSON string containing the supplied query array. */
    static String request(String queries) {
        return "{\"format\":\"kse.request\",\"revision\":1,\"sources\":[],\"queries\":["
                + queries
                + "]}";
    }

    @Test
    void explicitAddressRelationsRoundTrip() throws Exception {
        var rules = example.AddressTaskRules.create();
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]",
                "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var output = new ByteArrayOutputStream();
        RequestCodec.write(output, doc);
        assertEquals(rules, read(output.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void atomicAccessRoundTripAndArityValidation() throws Exception {
        var d = CodePatterns.offset("lock");
        var relation = CodePatterns.atomicAccess(CodePatterns.scope("attempt"),
                RulePattern.AtomicKind.COMPARE_EXCHANGE,
                CodePatterns.addressOf(CodePatterns.argument(0), d), CodePatterns.u32(0),
                CodePatterns.u32(1));
        var rules = new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var json = request(MEMBER).replace("\"sources\":[]",
                "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8));
        var doc = read(json);
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream();
        RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
        assertThrows(ModelConstructionException.class,
                ()
                        -> CodePatterns.atomicAccess(CodePatterns.scope("attempt"),
                                RulePattern.AtomicKind.COMPARE_EXCHANGE,
                                CodePatterns.addressOf(CodePatterns.argument(0), d),
                                CodePatterns.u32(1)));
    }

    @Test
    void accessSeparationDomainsRoundTripThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("member");
        var c = CodePatterns.capture("pointer", ScalarWidth.U64);
        var scope = CodePatterns.scope("get_task_cred");
        var pointer = CodePatterns.capturedValue(c);
        var relation = CodePatterns.captureValue(scope, c, RulePattern.UseKind.LOAD_RESULT,
                CodePatterns.read64(CodePatterns.addressOf(CodePatterns.argument(0), d)),
                CodePatterns.compare(CodeCondition.Operator.NOT_EQUAL, pointer, CodePatterns.bits64(0)),
                CodePatterns.valueAt(scope, CodePatterns.argument(0), RulePattern.UseKind.LOAD_RESULT, CodePatterns.read32(pointer)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, CodePatterns.withAccessSeparation(List.of(CodePatterns.memoryAccess(CodePatterns.read64(CodePatterns.rootValue(CodePatterns.argument(1))), 8)), CodePatterns.withPrivateMemory(List.of(CodePatterns.privateRegion(18, 0, 16)), relation)))));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void memorySeparationDomainsRoundTripThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("member");
        var c = CodePatterns.capture("pointer", ScalarWidth.U64);
        var scope = CodePatterns.scope("get_task_cred");
        var pointer = CodePatterns.capturedValue(c);
        var relation = CodePatterns.captureValue(scope, c, RulePattern.UseKind.LOAD_RESULT,
                CodePatterns.read64(CodePatterns.addressOf(CodePatterns.argument(0), d)),
                CodePatterns.compare(CodeCondition.Operator.NOT_EQUAL, pointer, CodePatterns.bits64(0)),
                CodePatterns.valueAt(scope, CodePatterns.argument(0), RulePattern.UseKind.LOAD_RESULT, CodePatterns.read32(pointer)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, CodePatterns.withMemorySeparation(List.of(CodePatterns.memorySpan(CodePatterns.argument(0), 0, 8)), CodePatterns.withPrivateMemory(List.of(CodePatterns.privateRegion(18, 0, 16)), relation)))));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void privateMemoryDomainsRoundTripThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("member");
        var c = CodePatterns.capture("pointer", ScalarWidth.U64);
        var scope = CodePatterns.scope("get_task_cred");
        var pointer = CodePatterns.capturedValue(c);
        var relation = CodePatterns.captureValue(scope, c, RulePattern.UseKind.LOAD_RESULT,
                CodePatterns.read64(CodePatterns.addressOf(CodePatterns.argument(0), d)),
                CodePatterns.compare(CodeCondition.Operator.NOT_EQUAL, pointer, CodePatterns.bits64(0)),
                CodePatterns.valueAt(scope, CodePatterns.argument(0), RulePattern.UseKind.LOAD_RESULT, CodePatterns.read32(pointer)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, CodePatterns.withPrivateMemory(List.of(CodePatterns.privateRegion(18, 0, 16)), relation))));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void captureRulesRoundTripThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("member");
        var c = CodePatterns.capture("pointer", ScalarWidth.U64);
        var scope = CodePatterns.scope("get_task_cred");
        var pointer = CodePatterns.capturedValue(c);
        var relation = CodePatterns.captureValue(scope, c, RulePattern.UseKind.LOAD_RESULT,
                CodePatterns.read64(CodePatterns.addressOf(CodePatterns.argument(0), d)),
                CodePatterns.compare(CodeCondition.Operator.NOT_EQUAL, pointer, CodePatterns.bits64(0)),
                CodePatterns.valueAt(scope, CodePatterns.argument(0), RulePattern.UseKind.LOAD_RESULT, CodePatterns.read32(pointer)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void atomicCaptureRulesRoundTripThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("lock");
        var c = CodePatterns.capture("status", ScalarWidth.U32);
        var scope = CodePatterns.scope("lock_attempt");
        var relation = CodePatterns.captureAtomicResult(c,
                CodePatterns.atomicAccess(scope, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                        CodePatterns.addressOf(CodePatterns.argument(0), d), CodePatterns.bits64(1)),
                CodePatterns.compare(CodeCondition.Operator.EQUAL, CodePatterns.capturedValue(c), CodePatterns.u32(0)),
                CodePatterns.returnsAll(scope, CodePatterns.argument(0), CodePatterns.bits64(0)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void firstAtomicDispatchRoundTripsThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("lock");
        var c = CodePatterns.capture("status", ScalarWidth.U32);
        var scope = CodePatterns.scope("lock_attempt");
        var relation = CodePatterns.captureAtomicResult(c,
                CodePatterns.atomicAccess(scope, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                        CodePatterns.addressOf(CodePatterns.argument(0), d), CodePatterns.bits64(1)),
                CodePatterns.compare(CodeCondition.Operator.EQUAL, CodePatterns.capturedValue(c), CodePatterns.u32(0)),
                CodePatterns.returnsAll(scope, CodePatterns.argument(0), CodePatterns.bits64(0)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, CodePatterns.onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD, relation))));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    @Test
    void fetchAddRoundTripsThroughTheSharedModel() throws Exception {
        var d = CodePatterns.offset("lock");
        var c = CodePatterns.capture("status", ScalarWidth.U64);
        var scope = CodePatterns.scope("lock_attempt");
        var relation = CodePatterns.captureAtomicResult(c,
                CodePatterns.atomicAccess(scope, RulePattern.AtomicKind.ADD,
                        CodePatterns.addressOf(CodePatterns.argument(0), d), CodePatterns.bits64(1)),
                CodePatterns.compare(CodeCondition.Operator.EQUAL, CodePatterns.capturedValue(c), CodePatterns.bits64(0)),
                CodePatterns.returnsAll(scope, CodePatterns.argument(0), CodePatterns.bits64(0)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, CodePatterns.onFirstAtomic(RulePattern.AtomicEvent.ADD, relation))));
        var bytes = new ByteArrayOutputStream();
        JsonDocument.write(bytes, Map.of("rules", ModelNodes.tree(rules.rules(), Map.of())));
        var doc = read(request(MEMBER).replace("\"sources\":[]", "\"sources\":[],\"codeRules\":" + bytes.toString(StandardCharsets.UTF_8)));
        assertEquals(rules, doc.validate().rules());
        var out = new ByteArrayOutputStream(); RequestCodec.write(out, doc);
        assertEquals(rules, read(out.toString(StandardCharsets.UTF_8)).validate().rules());
    }

    /** Checks omitted defaults retain the existing Java query behavior. */
    @Test
    void defaultsPreserveTheExistingJavaQuery() throws Exception {
        var bound = read(request(MEMBER)).validate();
        assertEquals(
                FactQuery.memberOffset("task_struct", "prio"), bound.request().queries().get(0));
        assertTrue(bound.rules().rules().isEmpty());
    }

    /** Serializes the sample's explicit rules, without a built-in rule lookup. */
    static String rulesJson() throws IOException {
        var out = new ByteArrayOutputStream();
        JsonDocument.write(out, Map.of("rules", ModelNodes.tree(TaskRules.create().rules(), Map.of())));
        return out.toString(StandardCharsets.UTF_8);
    }

    /** Checks explicit sample rules round-trip and the checked-in CLI sample matches Java. */
    @Test
    void sampleRoundTripPreservesExactlyTheExistingThreeRules() throws Exception {
        RequestDocument doc;
        try (InputStream in = Objects.requireNonNull(getClass().getResourceAsStream("/task-offsets.json"))) {
            doc = RequestCodec.read(in);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RequestCodec.write(out, doc);
        var restored = RequestCodec.read(new ByteArrayInputStream(out.toByteArray())).validate();
        assertEquals(TaskRules.create(), restored.rules());
        assertEquals(3, restored.rules().rules().size());
        assertEquals(doc.validate().request(), restored.request());
    }

    @Test
    void builtinSwitchIncludesAnEmptyCatalogAndPreservesExplicitSamples() throws Exception {
        String empty = request(MEMBER).replace("\"sources\":[]",
                "\"sources\":[],\"codeRules\":{\"includeBuiltins\":true}");
        var doc = read(empty);
        assertTrue(doc.validate().rules().rules().isEmpty());
        var out = new ByteArrayOutputStream();
        RequestCodec.write(out, doc);
        var restored = read(out.toString(StandardCharsets.UTF_8));
        assertTrue(restored.validate().rules().rules().isEmpty());
        assertEquals(false, JsonDocument.object(restored.syntax().get("codeRules"), "$").get("includeBuiltins"));

        String explicit = rulesJson().replace("{\"rules\":", "{\"includeBuiltins\":true,\"rules\":");
        var sample = read(request(MEMBER).replace("\"sources\":[]",
                "\"sources\":[],\"codeRules\":" + explicit));
        assertEquals(TaskRules.create(), sample.validate().rules());
        assertThrows(DocumentException.class, () -> read(empty.replace(
                "\"includeBuiltins\":true", "\"includeBuiltins\":\"true\"")));
    }

    /**
     * Checks an explicitly written predicate decodes to the same expression tree as the Java rule.
     */
    @Test
    void explicitlyWrittenPredicateHasTheSameAstAsJava() throws Exception {
        var doc =
                read(
                        """
                {"format":"kse.request","revision":1,"sources":[],
                 "queries":[{"id":"read","kind":"code_predicate","key":"read.sp_el0"}],
                 "codeRules":{"rules":[{"node":"code_predicate_rule","target":{"node":"predicate_target","key":"read.sp_el0"},
                   "pattern":{"node":"pattern.exists","scope":{"node":"code_scope","function":"remove_waiter"},
                     "event":{"node":"event.system_register_read","register":"sp_el0"}}}]}}
                """);
        assertEquals(
                CodeRules.codePredicate(
                        "read.sp_el0",
                        CodePatterns.exists(
                                CodePatterns.scope("remove_waiter"),
                                CodePatterns.systemRegisterRead(CodeRoot.SystemRegister.SP_EL0))),
                doc.validate().rules().rules().get(0));
    }

    /** Checks all query kinds and sources bind and round-trip without opening input artifacts. */
    @Test
    void allQueryKindsAndSourcesBindAndRoundTripWithoutOpeningInputs() throws Exception {
        List<Object> sources = new ArrayList<>();
        for (SourceKind kind : SourceKind.values()) {
            var source = new LinkedHashMap<String, Object>();
            source.put("id", ModelNodes.word(kind));
            source.put("kind", ModelNodes.word(kind));
            if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX)
                source.put("target", "aarch64_le");
            if (kind == SourceKind.KALLSYMS_TEXT) source.put("addressSpace", "runtime_virtual");
            sources.add(source);
        }
        List<Object> queries = new ArrayList<>();
        for (var shape : ModelNodes.TYPES.values())
            if (FactQuery.class.isAssignableFrom(shape.type())) {
                var query = new LinkedHashMap<String, Object>();
                query.put("id", "q" + queries.size());
                query.put("kind", shape.tag().substring(6));
                for (var field : shape.fields())
                    switch (field.getName()) {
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
                        default -> {}
                    }
                queries.add(query);
            }
        var root =
                Map.of(
                        "format",
                        "kse.request",
                        "revision",
                        1,
                        "sources",
                        sources,
                        "queries",
                        queries,
                        "views",
                        List.of(
                                Map.of(
                                        "id",
                                        "active",
                                        "kind",
                                        "overlay",
                                        "baseChild",
                                        Map.of("source", "raw_fdt", "childIndex", 0),
                                        "overlays",
                                        List.of(Map.of("source", "dtbo", "childIndex", 1)))));
        var out = new ByteArrayOutputStream();
        JsonDocument.write(out, root);
        var doc = RequestCodec.read(new ByteArrayInputStream(out.toByteArray()));
        var bound = doc.validate();
        assertEquals(FactKind.values().length, bound.request().queries().size());
        assertEquals(13, bound.sources().size());
        out.reset();
        RequestCodec.write(out, doc);
        var again = RequestCodec.read(new ByteArrayInputStream(out.toByteArray())).validate();
        assertEquals(bound.queryIds(), again.queryIds());
        assertEquals(
                bound.request().queries().stream().map(FactQuery::factKind).toList(),
                again.request().queries().stream().map(FactQuery::factKind).toList());
        assertTrue(again.sourceIds().size() == 13);
    }

    /** Checks duplicate keys and unknown fields are rejected without echoing their values. */
    @Test
    void duplicateKeysAndUnrecognizedFieldsAreRejectedWithoutEchoingThem() {
        for (String json :
                List.of(
                        request(MEMBER).replace("\"revision\":1", "\"revision\":1,\"revision\":1"),
                        request(MEMBER).replace("\"revision\":1", "\"revision\":2"),
                        request(MEMBER)
                                .replace(
                                        "\"revision\":1",
                                        "\"revision\":1,\"/private/secret\":true"),
                        request(MEMBER.replace("\"typeName\"", "\"badField\"")))) {
            DocumentException error = assertThrows(DocumentException.class, () -> read(json));
            assertFalse(error.getMessage().contains("/private/secret"));
        }
    }

    /** Checks duplicate query identifiers and empty provider lists are rejected. */
    @Test
    void duplicateQueriesAndEmptyProvidersAreRejected() {
        assertThrows(
                DocumentException.class,
                () ->
                        read(
                                request(
                                        MEMBER
                                                + ","
                                                + MEMBER.replace(
                                                        "\"id\":\"prio\"", "\"id\":\"another\""))));
        assertThrows(
                DocumentException.class,
                () -> read(request(MEMBER.replace("\"kind\"", "\"providers\":[],\"kind\""))));
    }

    /** Checks absent and explicit-null required fields are both rejected. */
    @Test
    void absentAndNullRequiredFieldsAreNotDefaults() {
        assertThrows(
                DocumentException.class,
                () -> read(request(MEMBER.replace("\"task_struct\"", "null"))));
        assertThrows(
                DocumentException.class,
                () -> read(request(MEMBER.replace("\"kind\"", "\"scope\":null,\"kind\""))));
    }

    /** Checks numeric bounds and distinctions between JSON numeric types are enforced. */
    @Test
    void numericBoundsAndTypeDistinctionsAreStrict() {
        for (String target : List.of("18446744073709551616", "-1", "1.0"))
            assertThrows(
                    DocumentException.class,
                    () ->
                            read(
                                    request(
                                            "{\"id\":\"x\",\"kind\":\"symbol_neighbor\",\"target\":\""
                                                    + target
                                                    + "\",\"addressSpace\":\"static_virtual\",\"direction\":\"before\"}")));
        assertThrows(
                DocumentException.class,
                () -> read(request(MEMBER).replace("\"revision\":1", "\"revision\":1.0")));
    }

    /** Checks truncated JSON, trailing data, and invalid Unicode are rejected. */
    @Test
    void parserRejectsTruncationTrailingDataAndInvalidUnicode() {
        for (String json : List.of("{", "[1,", request(MEMBER) + "{}", "{\"x\":\"\\uD800\"}"))
            assertThrows(DocumentException.class, () -> read(json));
        assertThrows(
                DocumentException.class,
                () ->
                        JsonDocument.read(
                                new ByteArrayInputStream(new byte[] {(byte) 0xc0, (byte) 0x80})));
    }

    /**
     * Checks byte, depth, string, and collection limits reject the first value beyond each budget.
     */
    @Test
    void byteDepthStringAndCollectionBudgetsRejectTheirNextValue() throws Exception {
        assertThrows(
                DocumentException.class,
                () ->
                        JsonDocument.read(
                                new ByteArrayInputStream(new byte[JsonDocument.MAX_BYTES + 1])));
        assertThrows(
                DocumentException.class,
                () ->
                        JsonDocument.read(
                                new ByteArrayInputStream(
                                        ("[".repeat(65) + "0" + "]".repeat(65))
                                                .getBytes(StandardCharsets.UTF_8))));
        assertEquals(
                "a".repeat(65536),
                JsonDocument.read(
                        new ByteArrayInputStream(
                                ('"' + "a".repeat(65536) + '"').getBytes(StandardCharsets.UTF_8))));
        assertThrows(
                DocumentException.class,
                () ->
                        JsonDocument.read(
                                new ByteArrayInputStream(
                                        ('"' + "a".repeat(65537) + '"')
                                                .getBytes(StandardCharsets.UTF_8))));
        assertThrows(
                DocumentException.class,
                () -> read(request(String.join(",", Collections.nCopies(1025, MEMBER)))));
    }

    /** Checks missing source and view references and unbound output variables are rejected. */
    @Test
    void missingSourceViewAndUnboundOutputVariablesAreRejected() {
        assertThrows(
                DocumentException.class,
                () ->
                        read(
                                request(
                                        "{\"id\":\"x\",\"kind\":\"device_tree_memory\",\"view\":\"missing\"}")));
        var rule =
                Map.of(
                        "node",
                        "member_offset_rule",
                        "target",
                        Map.of(
                                "node",
                                "member_target",
                                "typeName",
                                "task_struct",
                                "memberPath",
                                List.of("prio")),
                        "output",
                        "unbound",
                        "pattern",
                        ModelNodes.tree(TaskRules.create().rules().get(0).pattern(), Map.of()));
        assertThrows(
                DocumentException.class,
                () -> ModelNodes.decode(rule, CodeRule.class, "$.codeRules.rules[0]"));
    }

    /**
     * Checks graph serialization preserves shared identity while keeping distinct equal sources
     * separate.
     */
    @Test
    void graphWriterPreservesSharedIdentityAndDistinctEqualSources() throws Exception {
        var doc =
                read(
                        "{\"format\":\"kse.request\",\"revision\":1,\"sources\":[{\"id\":\"a\",\"kind\":\"system_map\"},{\"id\":\"b\",\"kind\":\"system_map\"}],\"queries\":[{\"id\":\"symbol\",\"kind\":\"symbol_lookup\",\"symbolName\":\"_text\",\"addressSpace\":\"static_virtual\"}]}");
        var bound =
                doc.bind(
                        Map.of(
                                "a",
                                bytes(directory,
                                        "ffffffffffffffff T _text\n"
                                                .getBytes(StandardCharsets.US_ASCII)),
                                "b",
                                bytes(directory,
                                        "ffffffffffffffff T _text\n"
                                                .getBytes(StandardCharsets.US_ASCII))));
        var report =
                KernelExtractors.extract(
                        List.copyOf(bound.sources().values()),
                        bound.request().queries().toArray(FactQuery<?>[]::new));
        var out = new ByteArrayOutputStream();
        new ReportWriter(bound.sourceIds()).write(out, doc, bound, report, List.of());
        var root =
                JsonDocument.object(
                        JsonDocument.read(new ByteArrayInputStream(out.toByteArray())), "$");
        var nodes = JsonDocument.array(root.get("nodes"), "$.nodes");
        assertEquals(
                2,
                nodes.stream()
                        .map(v -> JsonDocument.object(v, "$"))
                        .filter(v -> "source_attempt".equals(v.get("node")))
                        .count());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertEquals(report.attempts().get(0), report.attempts().get(1));
        assertEquals(
                2,
                nodes.stream()
                        .map(v -> JsonDocument.object(v, "$"))
                        .filter(v -> "provider_attempt".equals(v.get("node")))
                        .count());
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("18446744073709551615"));
        Set<String> ids = new HashSet<>();
        for (var node : nodes)
            assertTrue(ids.add((String) JsonDocument.object(node, "$").get("id")));
        checkReferences(root, ids);
        Path generated = Path.of("build/test-documents");
        Files.createDirectories(generated);
        Files.write(generated.resolve("symbol-report.json"), out.toByteArray());
    }

    /** Checks that each serialized graph reference names a declared identifier. */
    static void checkReferences(Object value, Set<String> ids) {
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey("ref")) assertTrue(ids.contains(map.get("ref")));
            map.values().forEach(v -> checkReferences(v, ids));
        } else if (value instanceof List<?> list) list.forEach(v -> checkReferences(v, ids));
    }

    /** Checks each sealed report value and rule has an explicit descriptor. */
    @Test
    void everySealedReportValueAndRuleHasAnExplicitDescriptor() {
        for (Class<?> parent :
                List.of(
                        FactValue.class,
                        FactQuery.class,
                        CodeRule.class,
                        RulePattern.class,
                        CodeExpression.class,
                        FactAttempt.class))
            for (Class<?> child : parent.getPermittedSubclasses())
                assertTrue(
                        ModelNodes.TYPES.containsKey(child)
                                || child == FactValue.AddressValue.class,
                        child.getSimpleName());
        assertTrue(ModelNodes.TYPES.containsKey(CodeCapture.class));
        assertTrue(ModelNodes.TYPES.containsKey(CodeCondition.class));
    }

    /** Checks schema resources are packaged and reject fields outside their declared shapes. */
    @Test
    void schemasArePackagedAndClosed() throws Exception {
        for (String name : List.of("request.schema.json", "report.schema.json"))
            try (var in = getClass().getResourceAsStream("/" + name)) {
                assertNotNull(in);
                var schema = JsonDocument.object(JsonDocument.read(in), "$");
                if (name.equals("request.schema.json"))
                    assertEquals(false, schema.get("additionalProperties"));
                else
                    for (Object branch : JsonDocument.array(schema.get("oneOf"), "$"))
                        assertEquals(
                                false,
                                JsonDocument.object(branch, "$").get("additionalProperties"));
            }
    }

    /** Creates a byte-array artifact source for codec binding tests. */
    static Path bytes(Path directory, byte[] supplied) throws IOException {
        return Files.write(Files.createTempFile(directory, "source-", ".bin"), supplied);
    }
}
