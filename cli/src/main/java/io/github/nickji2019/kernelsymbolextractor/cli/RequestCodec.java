/*
 * Decodes request JSON, resolves declared source and view references, and writes normalized
 * request documents.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import java.nio.file.Path;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*;

import java.io.*;
import java.util.*;

import static io.github.nickji2019.kernelsymbolextractor.cli.JsonDocument.*;

/** Groups the request JSON codec operations. */
final class RequestCodec {
    /** Reads and validates a request document from JSON input. */
    static RequestDocument read(InputStream input) throws IOException {
        Map<String, Object> root = object(JsonDocument.read(input), "$");
        fields(root, "$", "format", "revision", "sources", "views", "codeRules", "queries");
        if (!"kse.request".equals(root.get("format"))
                || !Integer.valueOf(1).equals(root.get("revision")))
            throw bad("request.revision", "$");
        List<?> inputs = array(root.get("sources"), "$.sources");
        if (inputs.size() > 64) throw bad("request.source_limit", "$.sources");
        List<RequestDocument.Source> sources = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            String at = "$.sources[" + i + "]";
            var source = object(inputs.get(i), at);
            fields(source, at, "id", "kind", "target", "addressSpace", "textImageOffset");
            String id = id(source.get("id"), at + ".id");
            if (!ids.add(id)) throw bad("request.duplicate_id", at);
            SourceKind kind =
                    (SourceKind)
                            ModelNodes.decode(source.get("kind"), SourceKind.class, at + ".kind");
            boolean btf = kind == SourceKind.RAW_BTF || kind == SourceKind.SYSFS_BTF_VMLINUX;
            BtfTarget target =
                    btf
                            ? (BtfTarget)
                                    ModelNodes.decode(
                                            source.get("target"), BtfTarget.class, at + ".target")
                            : null;
            if (!btf && source.containsKey("target"))
                throw bad("request.inapplicable_field", at + ".target");
            AddressSpace space =
                    kind == SourceKind.KALLSYMS_TEXT
                            ? (AddressSpace)
                                    ModelNodes.decode(
                                            source.get("addressSpace"),
                                            AddressSpace.class,
                                            at + ".addressSpace")
                            : null;
            if (kind != SourceKind.KALLSYMS_TEXT && source.containsKey("addressSpace"))
                throw bad("request.inapplicable_field", at + ".addressSpace");
            UInt64 offset = null;
            if (source.containsKey("textImageOffset")) {
                if (kind != SourceKind.ANDROID_BOOT && kind != SourceKind.ARM64_IMAGE)
                    throw bad("request.inapplicable_field", at + ".textImageOffset");
                offset =
                        (UInt64)
                                ModelNodes.decode(
                                        source.get("textImageOffset"),
                                        UInt64.class,
                                        at + ".textImageOffset");
            }
            sources.add(new RequestDocument.Source(id, kind, target, space, offset));
        }
        try {
            return new RequestDocument(root, sources);
        } catch (ModelConstructionException failure) {
            throw bad("request.model_invalid", "$");
        }
    }

    /** Binds declared source identifiers to artifact sources and resolves the request graph. */
    static RequestDocument.Bound bind(
            RequestDocument document, Map<String, Path> paths, RequestDocument.Bound validated) {
        Map<String, KernelSource> sources = new LinkedHashMap<>();
        Map<String, RequestDocument.Source> declarations = new LinkedHashMap<>();
        for (var source : document.sources()) {
            sources.put(
                    source.id(), source.route(Objects.requireNonNull(paths.get(source.id()))));
            declarations.put(source.id(), source);
        }
        Map<String, KernelInput> treeInputs = new LinkedHashMap<>();
        Map<String, DeviceTreeView> views = new LinkedHashMap<>();
        List<?> suppliedViews =
                array(document.syntax().getOrDefault("views", List.of()), "$.views");
        if (suppliedViews.size() > 1024) throw bad("request.view_limit", "$.views");
        for (int i = 0; i < suppliedViews.size(); i++) {
            String at = "$.views[" + i + "]";
            var view = object(suppliedViews.get(i), at);
            String id = id(view.get("id"), at + ".id");
            String kind = string(view.get("kind"), at + ".kind");
            DeviceTreeChild base =
                    child(
                            view.get("baseChild"),
                            at + ".baseChild",
                            declarations,
                            sources,
                            treeInputs);
            DeviceTreeView value;
            if (kind.equals("base")) {
                fields(view, at, "id", "kind", "baseChild");
                value = DeviceTreeView.base(base);
            } else if (kind.equals("overlay")) {
                fields(view, at, "id", "kind", "baseChild", "overlays");
                List<DeviceTreeChild> children = new ArrayList<>();
                List<?> list = array(view.get("overlays"), at + ".overlays");
                for (int j = 0; j < list.size(); j++)
                    children.add(
                            child(
                                    list.get(j),
                                    at + ".overlays[" + j + "]",
                                    declarations,
                                    sources,
                                    treeInputs));
                value = DeviceTreeView.overlay(base, children);
            } else throw bad("request.view_kind", at);
            if (views.put(id, value) != null) throw bad("request.duplicate_id", at);
        }
        CodeRuleSet rules = validated == null ? decodeRules(document) : validated.rules();
        List<?> queryNodes = array(document.syntax().get("queries"), "$.queries");
        if (queryNodes.size() > 1024) throw bad("request.query_limit", "$.queries");
        List<String> ids = new ArrayList<>();
        List<FactQuery<?>> queries = new ArrayList<>();
        for (int i = 0; i < queryNodes.size(); i++) {
            String at = "$.queries[" + i + "]";
            var node = object(queryNodes.get(i), at);
            // Only device-tree queries capture source identity and need to be rebound.
            if (validated != null && !node.containsKey("view")) {
                ids.add(validated.queryIds().get(i));
                queries.add(validated.request().queries().get(i));
                continue;
            }
            var fields = new LinkedHashMap<>(node);
            if (fields.containsKey("node")) throw bad("request.unknown_field", at);
            String id = id(fields.remove("id"), at + ".id");
            if (ids.contains(id)) throw bad("request.duplicate_id", at + ".id");
            fields.put("node", "query." + string(fields.remove("kind"), at + ".kind"));
            if (fields.containsKey("scope"))
                fields.put("scope", tagged(fields.get("scope"), "scope", at + ".scope"));
            if (fields.containsKey("verification"))
                fields.put(
                        "verification",
                        tagged(fields.get("verification"), "verification", at + ".verification"));
            if (fields.containsKey("view")) {
                DeviceTreeView view = views.get(string(fields.get("view"), at + ".view"));
                if (view == null) throw bad("request.view_reference", at + ".view");
                fields.put("view", view);
            }
            FactQuery<?> query = (FactQuery<?>) ModelNodes.decode(fields, FactQuery.class, at);
            if (queries.contains(query)) throw bad("request.duplicate_query", at);
            ids.add(id);
            queries.add(query);
        }
        var result =
                new RequestDocument.Bound(
                        new AnalysisRequest(queries),
                        rules,
                        ids,
                        sources,
                        views);
        result.sourceIds();
        return result;
    }

    /** Decodes source-independent code rules once during document validation. */
    private static CodeRuleSet decodeRules(RequestDocument document) {
        List<CodeRule> rules = new ArrayList<>();
        if (document.syntax().containsKey("codeRules")) {
            var code = object(document.syntax().get("codeRules"), "$.codeRules");
            fields(code, "$.codeRules", "includeBuiltins", "rules");
            boolean includeBuiltins = (boolean) ModelNodes.decode(
                    code.getOrDefault("includeBuiltins", false), boolean.class,
                    "$.codeRules.includeBuiltins");
            if (includeBuiltins) rules.addAll(CodeRules.builtin().rules());
            List<?> list = array(code.getOrDefault("rules", List.of()), "$.codeRules.rules");
            if (list.size() > 256) throw bad("request.rule_limit", "$.codeRules.rules");
            for (int i = 0; i < list.size(); i++)
                rules.add(
                        (CodeRule)
                                ModelNodes.decode(
                                        list.get(i),
                                        CodeRule.class,
                                        "$.codeRules.rules[" + i + "]"));
        }
        return new CodeRuleSet(rules);
    }

    /** Decodes a tagged value using the given prefix and error location. */
    private static Map<String, Object> tagged(Object value, String prefix, String at) {
        var fields = new LinkedHashMap<>(object(value, at));
        if (fields.containsKey("node")) throw bad("request.unknown_field", at);
        fields.put("node", prefix + "." + string(fields.remove("kind"), at + ".kind"));
        return fields;
    }

    /** Resolves one device-tree child against declared sources, artifacts, and kernel inputs. */
    private static DeviceTreeChild child(
            Object node,
            String at,
            Map<String, RequestDocument.Source> declarations,
            Map<String, KernelSource> artifacts,
            Map<String, KernelInput> inputs) {
        var fields = object(node, at);
        String id = string(fields.get("source"), at + ".source");
        var declaration = declarations.get(id);
        if (declaration == null) throw bad("request.source_reference", at + ".source");
        KernelInput input =
                inputs.computeIfAbsent(id, ignored -> declaration.treeInput(artifacts.get(id)));
        if (input instanceof KernelInput.ElfWithDeviceTrees) {
            fields(fields, at, "source", "elfOffset", "elfTotalSize");
            return DeviceTreeChild.elfOffset(
                    input,
                    (UInt64)
                            ModelNodes.decode(
                                    fields.get("elfOffset"), UInt64.class, at + ".elfOffset"),
                    (UInt64)
                            ModelNodes.decode(
                                    fields.get("elfTotalSize"),
                                    UInt64.class,
                                    at + ".elfTotalSize"));
        }
        fields(fields, at, "source", "childIndex");
        return DeviceTreeChild.index(
                input,
                (int) ModelNodes.decode(fields.get("childIndex"), int.class, at + ".childIndex"));
    }

    /** Returns the normalized JSON representation of the document and its resolved bindings. */
    static Map<String, Object> normalized(RequestDocument document, RequestDocument.Bound bound) {
        var result = new LinkedHashMap<>(document.syntax());
        var sourceIds = bound.sourceIds();
        result.put(
                "codeRules",
                Map.of(
                        "includeBuiltins", false,
                        "rules",
                        ModelNodes.tree(bound.rules().rules(), sourceIds)));
        List<Object> queries = new ArrayList<>();
        for (int i = 0; i < bound.request().queries().size(); i++) {
            FactQuery<?> query = bound.request().queries().get(i);
            var fields =
                    new LinkedHashMap<>(object(ModelNodes.tree(query, sourceIds), "$.queries"));
            fields.put("id", bound.queryIds().get(i));
            fields.put("kind", ((String) fields.remove("node")).substring("query.".length()));
            for (String key : List.of("scope", "verification"))
                if (fields.containsKey(key)) {
                    var field = new LinkedHashMap<>(object(fields.get(key), "$.queries"));
                    field.put(
                            "kind",
                            ((String) field.remove("node"))
                                    .substring(key.equals("scope") ? 6 : 13));
                    fields.put(key, field);
                }
            if (fields.containsKey("view")) {
                Object view = ModelNodes.fields(query).get("view");
                fields.put(
                        "view",
                        bound.views().entrySet().stream()
                                .filter(e -> e.getValue() == view)
                                .map(Map.Entry::getKey)
                                .findFirst()
                                .orElseThrow());
            }
            queries.add(Collections.unmodifiableMap(fields));
        }
        result.put("queries", List.copyOf(queries));
        return Collections.unmodifiableMap(result);
    }

    /** Writes the request document as JSON. */
    static void write(OutputStream out, RequestDocument document) throws IOException {
        JsonDocument.write(out, normalized(document, document.validate()));
    }
}
