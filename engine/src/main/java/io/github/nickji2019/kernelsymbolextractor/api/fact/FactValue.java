package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SectionRelativeAddress;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory;
import java.util.Objects;

public sealed interface FactValue permits FactValue.UnsignedValue, FactValue.SignedValue,
        FactValue.FlagValue, FactValue.TextValue, FactValue.AddressValue, FactValue.OffsetValue,
        FactValue.StructLayoutValue, FactValue.InitializedObjectValue,
        FactValue.SymbolNeighborValue, FactValue.DeviceTreeNodeValue,
        FactValue.DeviceTreePropertyValue, FactValue.DeviceTreeCompatibleValue,
        FactValue.DeviceTreeMemoryValue, FactValue.DeviceTreeReservedMemoryValue,
        FactValue.PhysicalRegionValue, FactValue.PhysicalAddressValue {

    record PhysicalRegionValue(String label, PhysicalRange range) implements FactValue {
        public PhysicalRegionValue {
            label = requirePhysicalLabel(label, "label");
            ModelSupport.require(range, "range");
        }
    }

    record PhysicalAddressValue(UInt64 value) implements FactValue {
        public PhysicalAddressValue { ModelSupport.require(value, "value"); }
    }

    record DeviceTreeNodeValue(String path) implements FactValue {
        public DeviceTreeNodeValue { path = deviceTreePath(path, "path"); }
    }

    /** Exact FDT property bytes. Arrays are copied both entering and leaving this value. */
    final class DeviceTreePropertyValue implements FactValue {
        private final String path;
        private final String propertyName;
        private final byte[] bytes;

        public DeviceTreePropertyValue(String path, String propertyName, byte[] bytes) {
            this.path = deviceTreePath(path, "path");
            this.propertyName = deviceTreeName(propertyName, "propertyName");
            this.bytes = ModelSupport.require(bytes, "bytes").clone();
        }

        public String path() { return path; }
        public String propertyName() { return propertyName; }
        public byte[] bytes() { return bytes.clone(); }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof DeviceTreePropertyValue that
                    && path.equals(that.path) && propertyName.equals(that.propertyName)
                    && java.util.Arrays.equals(bytes, that.bytes);
        }
        @Override public int hashCode() {
            return 31 * Objects.hash(path, propertyName) + java.util.Arrays.hashCode(bytes);
        }
    }

    record DeviceTreeCompatibleValue(String path, java.util.List<String> values) implements FactValue {
        public DeviceTreeCompatibleValue {
            path = deviceTreePath(path, "path");
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "values");
            values.forEach(value -> {
                ModelSupport.requireString(value, "values");
                if (value.indexOf('\0') >= 0) throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "values");
            });
        }
    }

    record DeviceTreeRange(String nodePath, UInt64 base, UInt64 size) {
        public DeviceTreeRange {
            nodePath = deviceTreePath(nodePath, "nodePath");
            ModelSupport.require(base, "base"); ModelSupport.require(size, "size");
        }
    }

    record DeviceTreeMemoryValue(java.util.List<DeviceTreeRange> ranges) implements FactValue {
        public DeviceTreeMemoryValue { ranges = ModelSupport.copyList(ranges, "ranges"); }
    }

    record DeviceTreeReservedMemoryValue(java.util.List<DeviceTreeRange> ranges) implements FactValue {
        public DeviceTreeReservedMemoryValue { ranges = ModelSupport.copyList(ranges, "ranges"); }
    }

    private static String deviceTreePath(String value, String field) {
        ModelSupport.requireString(value, field);
        if (!value.startsWith("/") || value.length() > 1 && (value.endsWith("/")
                || java.util.Arrays.stream(value.substring(1).split("/", -1))
                        .anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        return value;
    }

    private static String deviceTreeName(String value, String field) {
        ModelSupport.requireString(value, field);
        if (value.isEmpty() || value.indexOf('/') >= 0 || value.indexOf('\0') >= 0
                || value.equals(".") || value.equals(".."))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        return value;
    }

    private static String requirePhysicalLabel(String value, String field) {
        ModelSupport.require(value, field);
        if (value.isEmpty() || value.length() > 32)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character < 0x20 || character > 0x7e)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
        }
        return value;
    }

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
