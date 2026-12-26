package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

public sealed interface FactValueType permits FactValueType.UnsignedType, FactValueType.SignedType,
        FactValueType.FlagType, FactValueType.TextType, FactValueType.AddressType, FactValueType.OffsetType,
        FactValueType.StructLayoutType, FactValueType.InitializedObjectType,
        FactValueType.SymbolNeighborType, FactValueType.DeviceTreeNodeType,
        FactValueType.DeviceTreePropertyType, FactValueType.DeviceTreeCompatibleType,
        FactValueType.DeviceTreeMemoryType, FactValueType.DeviceTreeReservedMemoryType,
        FactValueType.PhysicalRegionType, FactValueType.PhysicalAddressType {

    record SymbolNeighborType() implements FactValueType {
    }

    record StructLayoutType() implements FactValueType {
    }

    record InitializedObjectType() implements FactValueType {
    }

    record DeviceTreeNodeType() implements FactValueType {
    }

    record DeviceTreePropertyType() implements FactValueType {
    }

    record DeviceTreeCompatibleType() implements FactValueType {
    }

    record DeviceTreeMemoryType() implements FactValueType {
    }

    record DeviceTreeReservedMemoryType() implements FactValueType {
    }

    record PhysicalRegionType() implements FactValueType {
    }

    record PhysicalAddressType() implements FactValueType {
    }

    final class UnsignedType implements FactValueType {
        private static final UnsignedType INSTANCE = new UnsignedType();

        private UnsignedType() {
        }

        public static UnsignedType instance() {
            return INSTANCE;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof UnsignedType;
        }

        @Override
        public int hashCode() {
            return UnsignedType.class.hashCode();
        }
    }

    final class SignedType implements FactValueType {
        private static final SignedType INSTANCE = new SignedType();

        private SignedType() {
        }

        public static SignedType instance() {
            return INSTANCE;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof SignedType;
        }

        @Override
        public int hashCode() {
            return SignedType.class.hashCode();
        }
    }

    final class FlagType implements FactValueType {
        private static final FlagType INSTANCE = new FlagType();

        private FlagType() {
        }

        public static FlagType instance() {
            return INSTANCE;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FlagType;
        }

        @Override
        public int hashCode() {
            return FlagType.class.hashCode();
        }
    }

    final class TextType implements FactValueType {
        private static final TextType INSTANCE = new TextType();

        private TextType() {
        }

        public static TextType instance() {
            return INSTANCE;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof TextType;
        }

        @Override
        public int hashCode() {
            return TextType.class.hashCode();
        }
    }

    record AddressType(AddressSpace addressSpace) implements FactValueType {
        public AddressType(AddressSpace addressSpace) {
            this.addressSpace = ModelSupport.require(addressSpace, "addressSpace");
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof AddressType that && addressSpace == that.addressSpace;
        }
    }

    record OffsetType(OffsetBase offsetBase) implements FactValueType {
        public OffsetType(OffsetBase offsetBase) {
            this.offsetBase = ModelSupport.require(offsetBase, "offsetBase");
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof OffsetType that && offsetBase == that.offsetBase;
        }
    }
}
