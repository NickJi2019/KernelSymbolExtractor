/*
 * Models the recursively decoded contents of an initialized object.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.List;

/** Static bytes interpreted only under their BTF layout. */
public sealed interface InitializedValue
        permits InitializedValue.IntegerValue,
                InitializedValue.PointerValue,
                InitializedValue.ArrayValue,
                InitializedValue.StructValue {
    /**
     * Carries integer bits, their declared width, and signedness.
     *
     * @param bits integer bit pattern
     * @param widthBits integer width in bits
     * @param signed whether the integer is signed
     */
    record IntegerValue(UInt64 bits, int widthBits, boolean signed) implements InitializedValue {
        /** Validates the bit width and stores the integer representation. */
        public IntegerValue {
            ModelSupport.require(bits, "bits");
            if (widthBits != 8 && widthBits != 16 && widthBits != 32 && widthBits != 64)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "widthBits");
            if (widthBits < 64 && (bits.toBits() >>> widthBits) != 0)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "bits");
        }
    }

    /**
     * Carries pointer bits and the pointer address space.
     *
     * @param bits integer bit pattern
     * @param space address space
     */
    record PointerValue(UInt64 bits, AddressSpace space) implements InitializedValue {
        /** Requires non-null bits and address space. */
        public PointerValue {
            ModelSupport.require(bits, "bits");
            if (space != AddressSpace.STATIC_VIRTUAL)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "space");
        }
    }

    /**
     * Carries an array's element type and decoded elements.
     *
     * @param elementType array element type
     * @param elements array elements
     */
    record ArrayValue(LayoutType elementType, List<InitializedValue> elements)
            implements InitializedValue {
        /** Copies elements and validates their compatibility with the declared element type. */
        public ArrayValue {
            ModelSupport.require(elementType, "elementType");
            elements = ModelSupport.copyList(elements, "elements");
            for (InitializedValue element : elements) {
                if (elementType instanceof LayoutType.IntegerType integer
                        && (!(element instanceof IntegerValue value)
                                || value.widthBits() != integer.widthBits()
                                || value.signed() != integer.signed()))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "elements");
                if (elementType instanceof LayoutType.PointerType
                        && !(element instanceof PointerValue))
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "elements");
            }
        }

        /**
         * Compares decoded arrays by element type and contents.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes array type and decoded contents.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Carries a struct's type name, byte size, and per-member read results.
     *
     * @param typeName type name
     * @param byteSize structure size in bytes
     * @param members structure member results
     */
    record StructValue(String typeName, UInt64 byteSize, List<MemberResult> members)
            implements InitializedValue {
        /** Validates and copies the struct metadata and member results. */
        public StructValue {
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(byteSize, "byteSize");
            members = ModelSupport.copyList(members, "members");
        }

        /**
         * Compares decoded structs by type, size, and members.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes struct type, size, and member results.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }
}
