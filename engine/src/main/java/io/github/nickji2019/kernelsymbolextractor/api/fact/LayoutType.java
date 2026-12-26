/*
 * Describes the recursive type information used in structure layouts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** BTF-declared member shape, with unsupported shapes retained explicitly. */
public sealed interface LayoutType
        permits LayoutType.IntegerType,
                LayoutType.PointerType,
                LayoutType.ArrayType,
                LayoutType.StructType,
                LayoutType.UnsupportedType {
    /**
     * Describes integer width and signedness in a layout.
     *
     * @param widthBits integer width in bits
     * @param signed whether the integer is signed
     */
    record IntegerType(int widthBits, boolean signed) implements LayoutType {
        /** Requires a positive integer width. */
        public IntegerType {
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "widthBits");
        }
    }

    /** Describes pointer type information in a layout. */
    record PointerType() implements LayoutType {}

    /**
     * Describes an array type by element type and element count.
     *
     * @param elementType array element type
     * @param count element count
     */
    record ArrayType(LayoutType elementType, int count) implements LayoutType {
        /** Validates the element type and nonnegative count. */
        public ArrayType {
            ModelSupport.require(elementType, "elementType");
            if (count < 0)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "count");
        }

        /**
         * Compares array types by element type and count.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes array element type and count.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Describes a structure by name, byte size, and ordered members.
     *
     * @param name structure name
     * @param byteSize structure size in bytes
     * @param members structure member results
     */
    record StructType(String name, UInt64 byteSize, List<LayoutMember> members)
            implements LayoutType {
        /** Validates and copies the structure metadata and member list. */
        public StructType {
            ModelSupport.requireString(name, "name");
            ModelSupport.require(byteSize, "byteSize");
            members = ModelSupport.copyList(members, "members");
        }

        /**
         * Compares structure types by their declared layout.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes structure type and member layout.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Describes a type whose layout is unsupported, retaining the explanation.
     *
     * @param reason reason code
     */
    record UnsupportedType(String reason) implements LayoutType {
        /** Requires a nonblank unsupported-type reason. */
        public UnsupportedType {
            ModelSupport.requireString(reason, "reason");
        }
    }
}
