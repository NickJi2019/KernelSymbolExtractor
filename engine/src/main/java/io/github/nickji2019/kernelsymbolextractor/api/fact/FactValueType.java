/*
 * Defines the expected shape of each supported fact-value category.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Identifies the concrete fact-value category and any address or offset parameters. */
public sealed interface FactValueType
        permits FactValueType.UnsignedType,
                FactValueType.SignedType,
                FactValueType.FlagType,
                FactValueType.TextType,
                FactValueType.AddressType,
                FactValueType.OffsetType,
                FactValueType.StructLayoutType,
                FactValueType.InitializedObjectType,
                FactValueType.SymbolNeighborType,
                FactValueType.DeviceTreeNodeType,
                FactValueType.DeviceTreePropertyType,
                FactValueType.DeviceTreeCompatibleType,
                FactValueType.DeviceTreeMemoryType,
                FactValueType.DeviceTreeReservedMemoryType,
                FactValueType.PhysicalRegionType,
                FactValueType.PhysicalAddressType {

    /** Identifies symbol-neighbor fact values. */
    record SymbolNeighborType() implements FactValueType {}

    /** Identifies structure-layout fact values. */
    record StructLayoutType() implements FactValueType {}

    /** Identifies initialized-object fact values. */
    record InitializedObjectType() implements FactValueType {}

    /** Identifies device-tree node fact values. */
    record DeviceTreeNodeType() implements FactValueType {}

    /** Identifies device-tree property fact values. */
    record DeviceTreePropertyType() implements FactValueType {}

    /** Identifies device-tree compatible-string fact values. */
    record DeviceTreeCompatibleType() implements FactValueType {}

    /** Identifies device-tree memory fact values. */
    record DeviceTreeMemoryType() implements FactValueType {}

    /** Identifies device-tree reserved-memory fact values. */
    record DeviceTreeReservedMemoryType() implements FactValueType {}

    /** Identifies physical-region fact values. */
    record PhysicalRegionType() implements FactValueType {}

    /** Identifies physical-address fact values. */
    record PhysicalAddressType() implements FactValueType {}

    /** Identifies unsigned integer fact values. */
    final class UnsignedType implements FactValueType {
        private static final UnsignedType INSTANCE = new UnsignedType();

        /** Constructs the singleton unsigned type descriptor. */
        private UnsignedType() {}

        /**
         * Returns the singleton unsigned type descriptor.
         *
         * @return singleton value type
         */
        public static UnsignedType instance() {
            return INSTANCE;
        }

        /**
         * Treats all unsigned type descriptors as equal.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof UnsignedType;
        }

        /**
         * Returns the stable hash for the unsigned type descriptor.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return UnsignedType.class.hashCode();
        }
    }

    /** Identifies signed integer fact values. */
    final class SignedType implements FactValueType {
        private static final SignedType INSTANCE = new SignedType();

        /** Constructs the singleton signed type descriptor. */
        private SignedType() {}

        /**
         * Returns the singleton signed type descriptor.
         *
         * @return singleton value type
         */
        public static SignedType instance() {
            return INSTANCE;
        }

        /**
         * Treats all signed type descriptors as equal.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof SignedType;
        }

        /**
         * Returns the stable hash for the signed type descriptor.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SignedType.class.hashCode();
        }
    }

    /** Identifies boolean fact values. */
    final class FlagType implements FactValueType {
        private static final FlagType INSTANCE = new FlagType();

        /** Constructs the singleton flag type descriptor. */
        private FlagType() {}

        /**
         * Returns the singleton flag type descriptor.
         *
         * @return singleton value type
         */
        public static FlagType instance() {
            return INSTANCE;
        }

        /**
         * Treats all flag type descriptors as equal.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof FlagType;
        }

        /**
         * Returns the stable hash for the flag type descriptor.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return FlagType.class.hashCode();
        }
    }

    /** Identifies text fact values. */
    final class TextType implements FactValueType {
        private static final TextType INSTANCE = new TextType();

        /** Constructs the singleton text type descriptor. */
        private TextType() {}

        /**
         * Returns the singleton text type descriptor.
         *
         * @return singleton value type
         */
        public static TextType instance() {
            return INSTANCE;
        }

        /**
         * Treats all text type descriptors as equal.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof TextType;
        }

        /**
         * Returns the stable hash for the text type descriptor.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return TextType.class.hashCode();
        }
    }

    /**
     * Identifies address values expressed in a specific address space.
     *
     * @param addressSpace address space
     */
    record AddressType(AddressSpace addressSpace) implements FactValueType {
        /**
         * Requires a non-null address space.
         *
         * @param addressSpace address space
         */
        public AddressType(AddressSpace addressSpace) {
            this.addressSpace = ModelSupport.require(addressSpace, "addressSpace");
        }

        /**
         * Compares address type descriptors by address space.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof AddressType that && addressSpace == that.addressSpace;
        }
    }

    /**
     * Identifies offsets measured from a specific base.
     *
     * @param offsetBase base used for the offset
     */
    record OffsetType(OffsetBase offsetBase) implements FactValueType {
        /**
         * Requires a non-null offset base.
         *
         * @param offsetBase base used for the offset
         */
        public OffsetType(OffsetBase offsetBase) {
            this.offsetBase = ModelSupport.require(offsetBase, "offsetBase");
        }

        /**
         * Compares offset type descriptors by offset base.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof OffsetType that && offsetBase == that.offsetBase;
        }
    }
}
