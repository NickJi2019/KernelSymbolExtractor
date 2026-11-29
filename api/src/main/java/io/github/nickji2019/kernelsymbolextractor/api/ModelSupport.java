package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;

final class ModelSupport {
    static final int PUBLIC_LIST_HARD_MAX = 1_048_576;

    private ModelSupport() {}

    static <T> T require(T value, String fieldName) {
        if (value == null) {
            throw new ModelConstructionException(ModelConstructionException.Reason.NULL_FIELD, fieldName);
        }
        return value;
    }

    static String requireString(String value, String fieldName) {
        return require(value, fieldName);
    }

    static String requireSymbolText(String value, String fieldName) {
        require(value, fieldName);
        if (value.isEmpty()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isISOControl(current)) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            if (Character.isHighSurrogate(current)) {
                if (++index >= value.length() || !Character.isLowSurrogate(value.charAt(index)))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            } else if (Character.isLowSurrogate(current))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        }
        return value;
    }

    static String requireFactKey(String value, String fieldName) {
        require(value, fieldName);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (++index >= value.length() || !Character.isLowSurrogate(value.charAt(index))) {
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, fieldName);
                }
            } else if (Character.isLowSurrogate(current)) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            }
        }
        int bytes = value.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 1 || bytes > 128) {
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        }
        return value;
    }

    static <T> List<T> copyList(List<? extends T> value, String fieldName) {
        require(value, fieldName);
        int size = value.size();
        if (size > PUBLIC_LIST_HARD_MAX) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.COLLECTION_HARD_LIMIT, fieldName);
        }
        ArrayList<T> copy = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            T element = value.get(index);
            if (element == null) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.NULL_ELEMENT, fieldName);
            }
            copy.add(element);
        }
        return List.copyOf(copy);
    }
}
