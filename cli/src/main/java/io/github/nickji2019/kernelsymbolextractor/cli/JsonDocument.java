/*
 * Reads and writes the bounded JSON value model shared by CLI request and report documents.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.json.JsonReadFeature;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Bounded JSON syntax only; all domain validation remains in the existing typed model. */
final class JsonDocument {
    static final int MAX_BYTES = 8 * 1024 * 1024, MAX_DEPTH = 64, MAX_STRING = 65536;
    static final JsonFactory FACTORY =
            JsonFactory.builder()
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(MAX_DEPTH)
                                    .maxStringLength(MAX_STRING)
                                    .maxNameLength(256)
                                    .maxNumberLength(20)
                                    .build())
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .disable(StreamReadFeature.AUTO_CLOSE_SOURCE)
                    .disable(StreamWriteFeature.AUTO_CLOSE_TARGET)
                    .disable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
                    .build();

    /** Prevents instantiation of the JSON document utility class. */
    private JsonDocument() {}

    /** Parses one JSON value from the input stream under the document limits. */
    static Object read(InputStream input) throws IOException {
        ByteArrayOutputStream bounded = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (bounded.size() <= MAX_BYTES) {
            int count =
                    input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - bounded.size()));
            if (count < 0) break;
            if (count == 0) throw new IOException("request.no_progress");
            bounded.write(buffer, 0, count);
        }
        byte[] bytes = bounded.toByteArray();
        if (bytes.length > MAX_BYTES) throw bad("request.byte_limit", "$");
        // Reject non-UTF-8 and malformed encodings before the JSON parser's encoding
        // auto-detection.
        String text;
        try {
            text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes))
                            .toString();
        } catch (CharacterCodingException failure) {
            throw bad("request.utf8", "$");
        }
        try (JsonParser parser = FACTORY.createParser(text)) {
            if (parser.nextToken() == null) throw bad("request.empty", "$");
            Object result = readValue(parser, 0);
            if (parser.nextToken() != null) throw bad("request.trailing_data", "$");
            return result;
        } catch (JsonProcessingException failure) {
            throw bad("request.json", "$");
        }
    }

    /** Reads the next JSON value while enforcing the nesting-depth bound. */
    private static Object readValue(JsonParser p, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw bad("request.depth_limit", "$");
        return switch (p.currentToken()) {
            case START_OBJECT -> {
                LinkedHashMap<String, Object> fields = new LinkedHashMap<>();
                while (p.nextToken() != JsonToken.END_OBJECT) {
                    if (p.currentToken() != JsonToken.FIELD_NAME) throw bad("request.json", "$");
                    String name = p.currentName();
                    p.nextToken();
                    fields.put(name, readValue(p, depth + 1));
                }
                yield Collections.unmodifiableMap(fields);
            }
            case START_ARRAY -> {
                List<Object> values = new ArrayList<>();
                while (p.nextToken() != JsonToken.END_ARRAY) values.add(readValue(p, depth + 1));
                yield Collections.unmodifiableList(values);
            }
            case VALUE_STRING -> {
                String value = p.getText();
                if (value.length() > MAX_STRING
                        || value.getBytes(StandardCharsets.UTF_8).length > MAX_STRING)
                    throw bad("request.string_limit", "$");
                for (int i = 0; i < value.length(); i++) {
                    char c = value.charAt(i);
                    if (Character.isHighSurrogate(c)) {
                        if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i)))
                            throw bad("request.utf8", "$");
                    } else if (Character.isLowSurrogate(c)) throw bad("request.utf8", "$");
                }
                yield value;
            }
            case VALUE_NUMBER_INT -> p.getIntValue();
            case VALUE_TRUE -> true;
            case VALUE_FALSE -> false;
            case VALUE_NULL -> null;
            default -> throw bad("request.json_type", "$");
        };
    }

    /** Writes the supplied JSON value to the output stream. */
    static void write(OutputStream out, Object value) throws IOException {
        try (JsonGenerator generator = FACTORY.createGenerator(out)) {
            write(generator, value);
        }
    }

    /** Writes the supplied JSON value using the existing generator. */
    static void write(JsonGenerator g, Object value) throws IOException {
        if (value == null) g.writeNull();
        else if (value instanceof String v) g.writeString(v);
        else if (value instanceof Boolean v) g.writeBoolean(v);
        else if (value instanceof Integer v) g.writeNumber(v);
        else if (value instanceof Map<?, ?> map) {
            g.writeStartObject();
            // Object key order is not semantic. Immutable maps may randomize iteration
            // between JVM processes; keep serialized request/report bytes reproducible.
            for (String key : map.keySet().stream().map(String.class::cast).sorted().toList()) {
                g.writeFieldName(key);
                write(g, map.get(key));
            }
            g.writeEndObject();
        } else if (value instanceof List<?> list) {
            g.writeStartArray();
            for (Object item : list) write(g, item);
            g.writeEndArray();
        } else throw new IllegalStateException("document.unsupported_json_value");
    }

    /** Requires a JSON object at the given document location. */
    static Map<String, Object> object(Object value, String at) {
        if (!(value instanceof Map<?, ?>)) throw bad("request.object", at);
        @SuppressWarnings("unchecked")
        var fields = (Map<String, Object>) value;
        return fields;
    }

    /** Requires a JSON array at the given document location. */
    static List<?> array(Object value, String at) {
        if (!(value instanceof List<?> list)) throw bad("request.array", at);
        return list;
    }

    /** Requires a string at the given document location. */
    static String string(Object value, String at) {
        if (!(value instanceof String text)) throw bad("request.string", at);
        return text;
    }

    /** Rejects object members outside the explicitly allowed field names. */
    static void fields(Map<String, Object> object, String at, String... allowed) {
        if (!Set.of(allowed).containsAll(object.keySet())) throw bad("request.unknown_field", at);
    }

    /** Requires and validates an identifier string at the given location. */
    static String id(Object value, String at) {
        String id = string(value, at);
        if (!id.matches("[A-Za-z][A-Za-z0-9_.-]{0,63}")) throw bad("request.id", at);
        return id;
    }

    /** Creates a document exception for the specified stable code and location. */
    static DocumentException bad(String code, String at) {
        return new DocumentException(code, at);
    }
}
