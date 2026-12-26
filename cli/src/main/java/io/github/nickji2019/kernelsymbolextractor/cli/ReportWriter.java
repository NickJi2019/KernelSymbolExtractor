/*
 * Serializes completed CLI analyses as a normalized report document with identity references for
 * shared model objects.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.toList;

import com.fasterxml.jackson.core.JsonGenerator;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.OffsetVariable;

import java.io.*;
import java.util.*;

/** One-way execution snapshot. Identity references do not claim cross-document identity. */
final class ReportWriter {
    private final IdentityHashMap<Object, String> ids = new IdentityHashMap<>();
    private final List<Object> pending = new ArrayList<>();
    private final Map<ArtifactSource, String> sources;

    /** Creates a writer that maps artifact identities to declared request source identifiers. */
    ReportWriter(Map<ArtifactSource, String> sources) {
        this.sources = Collections.unmodifiableMap(new IdentityHashMap<>(sources));
    }

    /** Writes the completed report and returns whether every selected output is usable. */
    boolean write(
            OutputStream output,
            RequestDocument document,
            RequestDocument.Bound bound,
            FactReport report,
            List<ResourceAttempt> preparation)
            throws IOException {
        return write(output, document, bound, report, preparation, false);
    }

    /**
     * Writes the report with optional automatic selection and returns whether every selected output
     * is usable.
     */
    boolean write(
            OutputStream output,
            RequestDocument document,
            RequestDocument.Bound bound,
            FactReport report,
            List<ResourceAttempt> preparation,
            boolean autoSelect)
            throws IOException {
        List<FactOutput<?>> outputs = new ArrayList<>();
        for (FactQuery<?> query : report.request().queries())
            outputs.add(report.output(query, autoSelect));
        try (JsonGenerator g = JsonDocument.FACTORY.createGenerator(output)) {
            g.writeStartObject();
            g.writeStringField("format", "kse.report");
            g.writeNumberField("revision", 1);
            g.writeStringField("terminal", "completed");
            g.writeBooleanField("autoSelect", autoSelect);
            g.writeFieldName("request");
            JsonDocument.write(g, RequestCodec.normalized(document, bound));
            g.writeFieldName("report");
            JsonDocument.write(g, reference(report));
            g.writeFieldName("preparation");
            JsonDocument.write(g, reference(preparation));
            g.writeFieldName("outputs");
            JsonDocument.write(g, reference(outputs));
            g.writeArrayFieldStart("nodes");
            for (int i = 0; i < pending.size(); i++) {
                Object value = pending.get(i);
                var fields = new LinkedHashMap<String, Object>();
                fields.put("id", ids.get(value));
                if (value instanceof FactReport facts) {
                    fields.put("node", "fact_report");
                    fields.put("producer", reference(facts.producer()));
                    fields.put("request", reference(facts.request()));
                    fields.put("attempts", reference(facts.attempts()));
                    fields.put("sources", reference(facts.sources()));
                    List<Object> entries = new ArrayList<>();
                    for (FactQuery<?> query : facts.request().queries())
                        entries.add(
                                Map.of(
                                        "query",
                                        reference(query),
                                        "result",
                                        reference(facts.result(query))));
                    fields.put("results", entries);
                } else
                    ModelNodes.fields(value)
                            .forEach((key, field) -> fields.put(key, reference(field)));
                JsonDocument.write(g, fields);
            }
            g.writeEndArray();
            g.writeEndObject();
        }
        return outputs.stream().allMatch(FactOutput::outputUsable);
    }

    /** Returns a scalar, source binding, collection, or graph reference for the supplied value. */
    Object reference(Object value) {
        Object scalar = ModelNodes.scalar(value);
        if (scalar != ModelNodes.NOT_SCALAR) return scalar;
        if (value instanceof Optional<?> optional) return reference(optional.orElse(null));
        if (value instanceof ArtifactSource source) {
            String id = sources.get(source);
            if (id == null) throw new IllegalStateException("document.unbound_source");
            return Map.of("source", id);
        }
        if (value instanceof Collection<?> collection) {
            List<?> ordered =
                    collection instanceof Set<?>
                            ? collection.stream()
                                    .sorted(
                                            Comparator.comparing(
                                                    v -> String.valueOf(ModelNodes.scalar(v))))
                                    .collect(
                                            collectingAndThen(
                                                    toList(), Collections::unmodifiableList))
                            : List.copyOf(collection);
            return ordered.stream()
                    .map(this::reference)
                    .collect(collectingAndThen(toList(), Collections::unmodifiableList));
        }
        if (value instanceof Map<?, ?> map) {
            List<? extends Map.Entry<?, ?>> entries =
                    map.entrySet().stream()
                            .sorted(Comparator.comparing(e -> ((OffsetVariable) e.getKey()).name()))
                            .collect(collectingAndThen(toList(), Collections::unmodifiableList));
            return entries.stream()
                    .map(
                            e ->
                                    Map.of(
                                            "key",
                                            reference(e.getKey()),
                                            "value",
                                            reference(e.getValue())))
                    .collect(collectingAndThen(toList(), Collections::unmodifiableList));
        }
        String id = ids.get(value);
        if (id == null) {
            id = "n" + ids.size();
            ids.put(value, id);
            pending.add(value);
        }
        return Map.of("ref", id);
    }
}
