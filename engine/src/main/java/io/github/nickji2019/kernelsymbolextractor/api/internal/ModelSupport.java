/*
 * Provides shared null, text, and immutable-list validation for API models.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Same-version construction validation shared by API packages.
 *
 * @hidden
 */
public final class ModelSupport {
    /** Prevents construction of the static model utility. */
    private ModelSupport() {}

    /** Requires a non-null value and returns it unchanged. */
    public static <T> T require(T value, String fieldName) {
        if (value == null) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, fieldName);
        }
        return value;
    }

    /** Requires a non-null, nonblank string and returns it unchanged. */
    public static String requireString(String value, String fieldName) {
        return require(value, fieldName);
    }

    /** Validates symbol text, allowing the characters supported by symbol names. */
    public static String requireSymbolText(String value, String fieldName) {
        require(value, fieldName);
        if (value.isEmpty())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isISOControl(current))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            if (Character.isHighSurrogate(current)) {
                if (++index >= value.length() || !Character.isLowSurrogate(value.charAt(index)))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            } else if (Character.isLowSurrogate(current))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        }
        return value;
    }

    /** Validates a fact key against the accepted stable-key syntax. */
    public static String requireFactKey(String value, String fieldName) {
        require(value, fieldName);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (++index >= value.length() || !Character.isLowSurrogate(value.charAt(index))) {
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, fieldName);
                }
            } else if (Character.isLowSurrogate(current)) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, fieldName);
            }
        }
        int bytes = value.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 1 || bytes > 128) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, fieldName);
        }
        return value;
    }

    /** Copies a list after requiring the list and its elements to be non-null. */
    public static <T> List<T> copyList(List<? extends T> value, String fieldName) {
        return copyList(value, fieldName, null);
    }

    /** Copies a list while checking a merge cancellation checkpoint during traversal. */
    static <T> List<T> copyList(
            List<? extends T> value, String fieldName, MergeCheckpoint checkpoint) {
        require(value, fieldName);
        int size = value.size();
        ArrayList<T> copy = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            if (checkpoint != null) checkpoint.check();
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
