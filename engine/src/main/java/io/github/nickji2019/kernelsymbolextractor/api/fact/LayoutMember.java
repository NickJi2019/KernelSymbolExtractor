package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One BTF member in declaration order.
 */
public record LayoutMember(String name, UInt64 byteOffset, int bitWidth, LayoutType type) {
    public LayoutMember {
        ModelSupport.requireString(name, "name");
        ModelSupport.require(byteOffset, "byteOffset");
        ModelSupport.require(type, "type");
        if (bitWidth < 0 || bitWidth > 255) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "bitWidth");
    }

    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {
        });
    }
}
