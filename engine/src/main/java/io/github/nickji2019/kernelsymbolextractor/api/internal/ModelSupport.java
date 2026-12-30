/*
 * Provides shared null, text, and immutable-list validation for API models.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

import java.nio.ByteBuffer;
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

    /** Creates a canonical view without changing the supplied cursor. Internal ownership only. */
    public static ByteBuffer readOnlyBytes(ByteBuffer bytes, int maxBytes) {
        ByteBuffer view = require(bytes, "bytes").slice().asReadOnlyBuffer();
        if (view.remaining() < 1 || view.remaining() > maxBytes)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "bytes");
        return view;
    }

    /** Copies a public chunk input into storage independent of every caller alias. */
    public static ByteBuffer copyBytes(ByteBuffer bytes) {
        return copyBytes(bytes, io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource.MAX_READ_BYTES);
    }

    /** Copies a public byte value; the caller's cursor and byte order remain unchanged. */
    public static ByteBuffer copyBytes(ByteBuffer bytes, int maxBytes) {
        ByteBuffer input = readOnlyBytes(bytes, maxBytes);
        ByteBuffer result = ByteBuffer.allocate(input.remaining());
        result.put(input).flip();
        return result.asReadOnlyBuffer();
    }

    /** Ensures a specialized domain declaration cannot override its source's selected parser. */
    public static void requireSourceKind(
            io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource source,
            io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind kind) {
        if (require(source, "source").kind() != kind)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "source.kind");
    }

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
