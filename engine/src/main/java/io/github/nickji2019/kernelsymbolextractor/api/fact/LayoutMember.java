/*
 * Describes one member's name, offset, and layout type within a structure.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * One BTF member in declaration order.
 *
 * @param name member name
 * @param byteOffset member offset in bytes
 * @param bitWidth member width in bits
 * @param type layout type
 */
public record LayoutMember(String name, UInt64 byteOffset, int bitWidth, LayoutType type) {
    /** Validates the member name, offset, and type. */
    public LayoutMember {
        ModelSupport.requireString(name, "name");
        ModelSupport.require(byteOffset, "byteOffset");
        ModelSupport.require(type, "type");
        if (bitWidth < 0 || bitWidth > 255)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "bitWidth");
    }

    /**
     * Compares member descriptors by their fields.
     *
     * @param other object to compare
     * @return whether this value is equal to the specified object
     */
    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    /**
     * Hashes member descriptor fields.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {});
    }
}
