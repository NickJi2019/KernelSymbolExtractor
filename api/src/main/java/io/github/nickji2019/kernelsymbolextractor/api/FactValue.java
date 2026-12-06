package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

public sealed interface FactValue permits FactValue.UnsignedValue, FactValue.SignedValue,
        FactValue.FlagValue, FactValue.TextValue, FactValue.AddressValue, FactValue.OffsetValue,
        FactValue.StructLayoutValue, FactValue.InitializedObjectValue,
        FactValue.SymbolNeighborValue {

    record SymbolNeighborValue(UInt64 address, AddressSpace addressSpace,
            java.util.List<Alias> aliases) implements FactValue {
        public record Alias(String name, SymbolCategory category, java.util.Optional<String> rawType,
                java.util.Optional<UInt64> size) {
            public Alias {
                ModelSupport.requireSymbolText(name, "name");
                ModelSupport.require(category, "category");
                ModelSupport.require(rawType, "rawType");
                ModelSupport.require(size, "size");
            }
        }
        public SymbolNeighborValue {
            ModelSupport.require(address, "address");
            ModelSupport.require(addressSpace, "addressSpace");
            aliases = ModelSupport.copyList(aliases, "aliases");
            if (aliases.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "aliases");
        }
    }

    record StructLayoutValue(LayoutType.StructType layout) implements FactValue {
        public StructLayoutValue { ModelSupport.require(layout, "layout"); }
        @Override public boolean equals(Object other) { return SupportStructure.graphEquals(this, other); }
        @Override public int hashCode() { return SupportStructure.graphHash(this, () -> {}); }
    }
    record InitializedObjectValue(String symbolName, String typeName, UInt64 textRelativeOffset,
            InitializedValue.StructValue value) implements FactValue {
        public InitializedObjectValue {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(textRelativeOffset, "textRelativeOffset");
            ModelSupport.require(value, "value");
            if (!value.typeName().equals(typeName)) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "value");
        }
        @Override public boolean equals(Object other) { return SupportStructure.graphEquals(this, other); }
        @Override public int hashCode() { return SupportStructure.graphHash(this, () -> {}); }
    }

    final class UnsignedValue implements FactValue {
        private final UInt64 value;

        public UnsignedValue(UInt64 value) {
            this.value = ModelSupport.require(value, "value");
        }

        public UInt64 value() { return value; }
        @Override public boolean equals(Object other) { return this == other || other instanceof UnsignedValue that && value.equals(that.value); }
        @Override public int hashCode() { return Objects.hash(value); }
    }

    final class SignedValue implements FactValue {
        private final long value;

        public SignedValue(long value) { this.value = value; }
        public long value() { return value; }
        @Override public boolean equals(Object other) { return this == other || other instanceof SignedValue that && value == that.value; }
        @Override public int hashCode() { return Long.hashCode(value); }
    }

    final class FlagValue implements FactValue {
        private final boolean value;

        public FlagValue(boolean value) { this.value = value; }
        public boolean value() { return value; }
        @Override public boolean equals(Object other) { return this == other || other instanceof FlagValue that && value == that.value; }
        @Override public int hashCode() { return Boolean.hashCode(value); }
    }

    final class TextValue implements FactValue {
        private final String value;

        public TextValue(String value) { this.value = ModelSupport.requireString(value, "value"); }
        public String value() { return value; }
        @Override public boolean equals(Object other) { return this == other || other instanceof TextValue that && value.equals(that.value); }
        @Override public int hashCode() { return Objects.hash(value); }
    }

    final class AddressValue implements FactValue {
        private final UInt64 value;
        private final AddressSpace addressSpace;
        private final java.util.Optional<String> sectionName;

        public AddressValue(UInt64 value, AddressSpace addressSpace) {
            this(value, addressSpace, java.util.Optional.empty());
        }

        public AddressValue(SectionRelativeAddress address) {
            this(ModelSupport.require(address, "address").offset(), AddressSpace.SECTION_RELATIVE,
                    java.util.Optional.of(address.sectionName()));
        }

        private AddressValue(UInt64 value, AddressSpace addressSpace, java.util.Optional<String> sectionName) {
            this.value = ModelSupport.require(value, "value");
            this.addressSpace = ModelSupport.require(addressSpace, "addressSpace");
            this.sectionName = ModelSupport.require(sectionName, "sectionName");
            if ((addressSpace == AddressSpace.SECTION_RELATIVE) != sectionName.isPresent())
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "sectionName");
        }

        public UInt64 value() { return value; }
        public AddressSpace addressSpace() { return addressSpace; }
        public java.util.Optional<String> sectionName() { return sectionName; }
        public java.util.Optional<SectionRelativeAddress> sectionRelativeAddress() {
            return sectionName.map(name -> new SectionRelativeAddress(name, value));
        }
        @Override public boolean equals(Object other) { return this == other || other instanceof AddressValue that && value.equals(that.value) && addressSpace == that.addressSpace && sectionName.equals(that.sectionName); }
        @Override public int hashCode() { return Objects.hash(value, addressSpace, sectionName); }
    }

    final class OffsetValue implements FactValue {
        private final UInt64 value;
        private final OffsetBase offsetBase;

        public OffsetValue(UInt64 value, OffsetBase offsetBase) {
            this.value = ModelSupport.require(value, "value");
            this.offsetBase = ModelSupport.require(offsetBase, "offsetBase");
        }

        public UInt64 value() { return value; }
        public OffsetBase offsetBase() { return offsetBase; }
        @Override public boolean equals(Object other) { return this == other || other instanceof OffsetValue that && value.equals(that.value) && offsetBase == that.offsetBase; }
        @Override public int hashCode() { return Objects.hash(value, offsetBase); }
    }
}
