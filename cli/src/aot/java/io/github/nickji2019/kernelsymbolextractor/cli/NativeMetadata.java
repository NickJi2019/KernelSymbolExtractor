package io.github.nickji2019.kernelsymbolextractor.cli;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

/** Build-only metadata derived from the existing CLI vocabulary, never a second model registry. */
public final class NativeMetadata {
    public static void main(String[] args) throws Exception {
        Map<String, Object> types = new LinkedHashMap<>();
        for (var shape : ModelNodes.TYPES.values()) {
            types.put(shape.type().getName(), Map.of(
                    "name", shape.type().getName(),
                    "allPublicConstructors", true, "allPublicMethods", true));
            for (var field : shape.fields()) enums(field.getGenericType(), types);
        }
        Path output = Path.of(args[0]);
        Files.createDirectories(output.getParent());
        try (var stream = Files.newOutputStream(output)) {
            JsonDocument.write(stream, List.copyOf(types.values()));
        }
    }

    private static void enums(Type type, Map<String, Object> types) {
        if (type instanceof ParameterizedType generic) {
            for (Type argument : generic.getActualTypeArguments()) enums(argument, types);
        } else if (type instanceof Class<?> cls && cls.isEnum()) {
            types.put(cls.getName(), Map.of("name", cls.getName(), "allPublicMethods", true));
        }
    }
}
