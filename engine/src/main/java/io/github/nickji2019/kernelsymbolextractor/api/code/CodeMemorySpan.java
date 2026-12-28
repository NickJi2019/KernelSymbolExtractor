package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A finite byte range relative to an entry value or mapped global address.
 * Describing a span does not declare ownership, initial contents or immutable memory.
 *
 * @param root entry argument, entry system register or mapped global address
 * @param byteOffset signed displacement from the root
 * @param byteSize length from 1 through 16384 bytes
 * @since 1.1.0
 */
public record CodeMemorySpan(CodeRoot root, long byteOffset, int byteSize) {
    /** Validates the declared range or access; does not infer memory ownership. */
    public CodeMemorySpan {
        ModelSupport.require(root, "root");
        if (root instanceof CodeRoot.PointerLoad || byteSize < 1 || byteSize > 16384
                || byteOffset > Long.MAX_VALUE - byteSize)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memorySpan");
    }
}
