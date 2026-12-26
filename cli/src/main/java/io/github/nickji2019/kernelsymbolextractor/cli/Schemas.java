/*
 * Generates the packaged JSON schemas that describe accepted request and report documents.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.toList;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Build-time schema projection of the codec's fixed public-node vocabulary. */
public final class Schemas {
    private static final Map<String, Object> STRING = Map.of("type", "string");
    private static final Map<String, Object> REF =
            object(Map.of("ref", Map.of("type", "string", "pattern", "^n[0-9]+$")), List.of("ref"));
    private static final Map<String, Object> SOURCE =
            object(Map.of("source", STRING), List.of("source"));
    private static final Map<String, Object> NULL = Map.of("type", "null");

    /** Prevents instantiation of the schema-generation utility class. */
    private Schemas() {}

    /** Writes request and report schema resources to the configured destination. */
    public static void main(String[] args) throws Exception {
        Path directory = Paths.get(args[0]);
        Files.createDirectories(directory);
        try (var out = Files.newOutputStream(directory.resolve("request.schema.json"))) {
            JsonDocument.write(out, request());
        }
        try (var out = Files.newOutputStream(directory.resolve("report.schema.json"))) {
            JsonDocument.write(out, report());
        }
    }

    /** Builds the JSON schema for request documents. */
    static Map<String, Object> request() {
        Map<String, Object> defs = new LinkedHashMap<>();
        for (var shape : ModelNodes.TYPES.values()) defs.put(shape.tag(), shape(shape, false));
        List<Object> queries = new ArrayList<>();
        for (var shape : ModelNodes.TYPES.values())
            if (FactQuery.class.isAssignableFrom(shape.type())) {
                Map<String, Object> props = new LinkedHashMap<>();
                List<String> required = new ArrayList<>(List.of("id", "kind"));
                props.put("id", id());
                props.put("kind", Map.of("const", shape.tag().substring(6)));
                for (var field : shape.fields()) {
                    String name = field.getName();
                    Object property;
                    if (name.equals("view")) property = STRING;
                    else if (name.equals("scope") || name.equals("verification"))
                        property = requestTagged(field.getType());
                    else property = type(field.getGenericType(), false);
                    props.put(name, property);
                    if (!optional(field)) required.add(name);
                }
                queries.add(object(props, required));
            }
        List<Object> sources = new ArrayList<>();
        for (SourceKind kind : SourceKind.values()) {
            var props = new LinkedHashMap<String, Object>();
            var required = new ArrayList<>(List.of("id", "kind"));
            props.put("id", id());
            props.put("kind", Map.of("const", ModelNodes.word(kind)));
            if (kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX) {
                props.put("target", type(BtfTarget.class, false));
                required.add("target");
            }
            if (kind == SourceKind.KALLSYMS_TEXT) {
                props.put(
                        "addressSpace",
                        Map.of("enum", List.of("static_virtual", "runtime_virtual")));
                required.add("addressSpace");
            }
            if (kind == SourceKind.ANDROID_BOOT || kind == SourceKind.ARM64_IMAGE)
                props.put("textImageOffset", type(UInt64.class, false));
            sources.add(object(props, required));
        }
        Object child =
                Map.of(
                        "oneOf",
                        List.of(
                                object(
                                        Map.of(
                                                "source",
                                                STRING,
                                                "childIndex",
                                                Map.of(
                                                        "type",
                                                        "integer",
                                                        "minimum",
                                                        0,
                                                        "maximum",
                                                        Integer.MAX_VALUE)),
                                        List.of("source", "childIndex")),
                                object(
                                        Map.of(
                                                "source",
                                                STRING,
                                                "elfOffset",
                                                type(UInt64.class, false),
                                                "elfTotalSize",
                                                type(UInt64.class, false)),
                                        List.of("source", "elfOffset", "elfTotalSize"))));
        Object view =
                Map.of(
                        "oneOf",
                        List.of(
                                object(
                                        Map.of(
                                                "id",
                                                id(),
                                                "kind",
                                                Map.of("const", "base"),
                                                "baseChild",
                                                child),
                                        List.of("id", "kind", "baseChild")),
                                object(
                                        Map.of(
                                                "id",
                                                id(),
                                                "kind",
                                                Map.of("const", "overlay"),
                                                "baseChild",
                                                child,
                                                "overlays",
                                                Map.of(
                                                        "type",
                                                        "array",
                                                        "items",
                                                        child,
                                                        "minItems",
                                                        1)),
                                        List.of("id", "kind", "baseChild", "overlays"))));
        Map<String, Object> root =
                new LinkedHashMap<>(
                        object(
                                Map.of(
                                        "format",
                                        Map.of("const", "kse.request"),
                                        "revision",
                                        Map.of("const", 1),
                                        "sources",
                                        Map.of(
                                                "type",
                                                "array",
                                                "items",
                                                Map.of("oneOf", sources),
                                                "maxItems",
                                                64),
                                        "queries",
                                        Map.of(
                                                "type",
                                                "array",
                                                "items",
                                                Map.of("oneOf", queries),
                                                "maxItems",
                                                1024),
                                        "views",
                                        Map.of("type", "array", "items", view, "maxItems", 1024),
                                        "codeRules",
                                        object(
                                                Map.of(
                                                        "includeBuiltins", Map.of("type", "boolean"),
                                                        "rules",
                                                        Map.of(
                                                                "type",
                                                                "array",
                                                                "items",
                                                                type(CodeRule.class, false),
                                                                "maxItems",
                                                                256)),
                                                List.of())),
                                List.of("format", "revision", "sources", "queries")));
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.put("$id", "urn:kse:request:1");
        root.put("$defs", defs);
        return root;
    }

    /** Builds a schema node for the requested tagged request type. */
    private static Object requestTagged(Class<?> expected) {
        List<Object> alternatives = new ArrayList<>();
        if (expected == FactScope.class)
            alternatives.add(
                    object(Map.of("kind", Map.of("const", "kernel_image")), List.of("kind")));
        for (var shape : ModelNodes.TYPES.values())
            if (expected.isAssignableFrom(shape.type())) {
                Map<String, Object> props = new LinkedHashMap<>();
                List<String> required = new ArrayList<>(List.of("kind"));
                props.put(
                        "kind",
                        Map.of("const", shape.tag().substring(shape.tag().indexOf('.') + 1)));
                for (var field : shape.fields()) {
                    props.put(field.getName(), type(field.getGenericType(), false));
                    required.add(field.getName());
                }
                alternatives.add(object(props, required));
            }
        return Map.of("oneOf", alternatives);
    }

    /** Builds the JSON schema for report documents. */
    static Map<String, Object> report() {
        List<Object> nodes = new ArrayList<>();
        for (var shape : ModelNodes.TYPES.values()) nodes.add(shape(shape, true));
        nodes.add(graphNode("scope.kernel_image", Map.of()));
        nodes.add(
                graphNode(
                        "provider_selection",
                        Map.of("kinds", array(type(ProviderKind.class, true)))));
        nodes.add(
                graphNode(
                        "value.address_value",
                        Map.of(
                                "value",
                                type(UInt64.class, true),
                                "addressSpace",
                                type(AddressSpace.class, true),
                                "sectionName",
                                nullable(STRING))));
        nodes.add(
                graphNode(
                        "fact_report",
                        Map.of(
                                "producer",
                                REF,
                                "request",
                                REF,
                                "attempts",
                                array(REF),
                                "sources",
                                array(REF),
                                "results",
                                array(
                                        object(
                                                Map.of("query", REF, "result", REF),
                                                List.of("query", "result"))))));
        Map<String, Object> root =
                new LinkedHashMap<>(
                        object(
                                Map.of(
                                        "format",
                                        Map.of("const", "kse.report"),
                                        "revision",
                                        Map.of("const", 1),
                                        "terminal",
                                        Map.of("const", "completed"),
                                        "autoSelect",
                                        Map.of("type", "boolean"),
                                        "request",
                                        request(),
                                        "report",
                                        REF,
                                        "preparation",
                                        array(REF),
                                        "outputs",
                                        array(REF),
                                        "nodes",
                                        array(Map.of("oneOf", nodes))),
                                List.of(
                                        "format",
                                        "revision",
                                        "terminal",
                                        "autoSelect",
                                        "request",
                                        "report",
                                        "preparation",
                                        "outputs",
                                        "nodes")));
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        Map<String, Object> failed =
                object(
                        Map.of(
                                "format",
                                Map.of("const", "kse.report"),
                                "revision",
                                Map.of("const", 1),
                                "terminal",
                                Map.of("const", "failed"),
                                "phase",
                                STRING,
                                "reason",
                                STRING,
                                "detail",
                                STRING),
                        List.of("format", "revision", "terminal", "phase", "reason", "detail"));
        return Map.of(
                "$schema",
                "https://json-schema.org/draft/2020-12/schema",
                "oneOf",
                List.of(root, failed));
    }

    /** Builds a schema object from a registered model shape. */
    private static Map<String, Object> shape(ModelNodes.Shape shape, boolean graph) {
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        props.put("node", Map.of("const", shape.tag()));
        required.add("node");
        if (graph) {
            props.put("id", STRING);
            required.add("id");
        }
        for (var field : shape.fields()) {
            Object schema = type(field.getGenericType(), graph);
            if (shape.type() == ExtractorBuildIdentity.class
                            && field.getName().equals("sourceCommit")
                    || shape.type() == SourceAttempt.class
                            && field.getName().equals("sourceByteCount")
                    || shape.type() == ResourceAttempt.class && field.getName().equals("childIndex")
                    || shape.type() == ExtractionDiagnostic.class
                            && Set.of("factKey", "providerKind").contains(field.getName())
                    || shape.type().getSimpleName().equals("DeviceTreeChild")
                            && !field.getName().equals("input")) schema = nullable(schema);
            props.put(field.getName(), schema);
            if (graph || !optional(field)) required.add(field.getName());
        }
        if (graph && shape.type() == FactResult.class) {
            props.put("usable", Map.of("type", "boolean"));
            required.add("usable");
        }
        if (graph && shape.type() == FactAttempt.NoInput.class) {
            props.put("state", Map.of("const", "no_input"));
            required.add("state");
        }
        return object(props, required);
    }

    /** Reports whether a model field may be omitted from JSON. */
    private static boolean optional(ModelNodes.Field field) {
        return field.getType() == Optional.class
                || field.getType() == ProviderSelection.class
                || field.getType() == FactScope.class
                || field.getType() == VerificationPolicy.class
                || field.getType().getSimpleName().equals("SymbolFilter")
                || field.getDeclaringType() == CodeScope.class && field.getName().equals("callees");
    }

    /** Builds the JSON schema for the supplied Java type. */
    private static Object type(Type type, boolean graph) {
        if (type instanceof ParameterizedType p) {
            if (p.getRawType() == Optional.class)
                return nullable(type(p.getActualTypeArguments()[0], graph));
            if (p.getRawType() == List.class || p.getRawType() == Set.class)
                return array(type(p.getActualTypeArguments()[0], graph));
            if (p.getRawType() == Map.class)
                return array(
                        object(
                                Map.of(
                                        "key",
                                        type(p.getActualTypeArguments()[0], graph),
                                        "value",
                                        type(p.getActualTypeArguments()[1], graph)),
                                List.of("key", "value")));
            return graph ? REF : type(p.getRawType(), false);
        }
        if (!(type instanceof Class<?> c)) return REF;
        if (c == String.class || c == char.class || c == Character.class || c == StableCode.class)
            return STRING;
        if (c == byte[].class) return Map.of("type", "string", "contentEncoding", "base64");
        if (c == boolean.class || c == Boolean.class) return Map.of("type", "boolean");
        if (c == int.class || c == Integer.class)
            return Map.of(
                    "type", "integer", "minimum", Integer.MIN_VALUE, "maximum", Integer.MAX_VALUE);
        if (c == long.class || c == Long.class)
            return Map.of("type", "string", "pattern", "^-?(0|[1-9][0-9]*)$", "maxLength", 20);
        if (c == UInt64.class) return Map.of("type", "string", "pattern", "^[0-9]{1,20}$");
        if (c.isEnum())
            return Map.of(
                    "enum",
                    Arrays.stream(c.getEnumConstants())
                            .map(v -> ModelNodes.word((Enum<?>) v))
                            .collect(collectingAndThen(toList(), Collections::unmodifiableList)));
        if (c == ArtifactSource.class) return SOURCE;
        if (graph)
            return c == CodeRoot.class
                    ? Map.of("oneOf", List.of(REF, Map.of("const", "sp_el0")))
                    : REF;
        if (c == OffsetVariable.class) return STRING;
        if (c == ProviderSelection.class)
            return Map.of(
                    "type",
                    "array",
                    "items",
                    type(ProviderKind.class, false),
                    "minItems",
                    1,
                    "uniqueItems",
                    true);
        List<Object> alternatives = new ArrayList<>();
        if (c == FactScope.class)
            alternatives.add(
                    object(Map.of("node", Map.of("const", "scope.kernel_image")), List.of("node")));
        if (c == CodeRoot.class) alternatives.add(Map.of("const", "sp_el0"));
        for (var shape : ModelNodes.TYPES.values())
            if (c.isAssignableFrom(shape.type()))
                alternatives.add(Map.of("$ref", "#/$defs/" + shape.tag()));
        return alternatives.isEmpty() ? Map.of("not", Map.of()) : Map.of("oneOf", alternatives);
    }

    /** Builds a tagged graph-node schema with the supplied properties. */
    private static Map<String, Object> graphNode(String tag, Map<String, Object> properties) {
        var props = new LinkedHashMap<>(properties);
        props.put("id", STRING);
        props.put("node", Map.of("const", tag));
        return object(props, List.copyOf(props.keySet()));
    }

    /** Builds the schema for a graph identifier reference. */
    private static Map<String, Object> id() {
        return Map.of("type", "string", "pattern", "^[A-Za-z][A-Za-z0-9_.-]{0,63}$");
    }

    /** Builds an array schema for values of the supplied item schema. */
    private static Map<String, Object> array(Object items) {
        return Map.of("type", "array", "items", items);
    }

    /** Builds a schema that accepts null alongside the supplied value schema. */
    private static Object nullable(Object value) {
        return Map.of("anyOf", List.of(value, NULL));
    }

    /** Builds an object schema with its properties and required field names. */
    private static Map<String, Object> object(Map<String, ?> properties, List<String> required) {
        return Map.of(
                "type",
                "object",
                "properties",
                properties,
                "required",
                required,
                "additionalProperties",
                false);
    }
}
