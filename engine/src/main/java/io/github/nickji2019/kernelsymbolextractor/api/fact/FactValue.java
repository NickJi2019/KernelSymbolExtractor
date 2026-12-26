/*
 * Defines typed values that can be reported as extracted facts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory;

import java.util.Arrays;
import java.util.Objects;

/** Validates device-tree paths and names used by fact values. */
public sealed interface FactValue
        permits FactValue.UnsignedValue,
                FactValue.SignedValue,
                FactValue.FlagValue,
                FactValue.TextValue,
                FactValue.AddressValue,
                FactValue.OffsetValue,
                FactValue.StructLayoutValue,
                FactValue.InitializedObjectValue,
                FactValue.SymbolNeighborValue,
                FactValue.DeviceTreeNodeValue,
                FactValue.DeviceTreePropertyValue,
                FactValue.DeviceTreeCompatibleValue,
                FactValue.DeviceTreeMemoryValue,
                FactValue.DeviceTreeReservedMemoryValue,
                FactValue.PhysicalRegionValue,
                FactValue.PhysicalAddressValue {

    /** Validates an absolute device-tree path and rejects malformed components. */
    private static String deviceTreePath(String value, String field) {
        ModelSupport.requireString(value, field);
        if (!value.startsWith("/")
                || value.length() > 1
                        && (value.endsWith("/")
                                || java.util.Arrays.stream(value.substring(1).split("/", -1))
                                        .anyMatch(
                                                part ->
                                                        part.isEmpty()
                                                                || part.equals(".")
                                                                || part.equals(".."))))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        return value;
    }

    /** Validates a device-tree node or property name as one path component. */
    private static String deviceTreeName(String value, String field) {
        ModelSupport.requireString(value, field);
        if (value.isEmpty()
                || value.indexOf('/') >= 0
                || value.indexOf('\0') >= 0
                || value.equals(".")
                || value.equals(".."))
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        return value;
    }

    /** Validates a printable physical-region label within its size limit. */
    private static String requirePhysicalLabel(String value, String field) {
        ModelSupport.require(value, field);
        if (value.isEmpty() || value.length() > 32)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, field);
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character < 0x20 || character > 0x7e)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, field);
        }
        return value;
    }

    /**
     * Pairs a validated region label with its physical address range.
     *
     * @param label region label
     * @param range physical address range
     */
    record PhysicalRegionValue(String label, PhysicalRange range) implements FactValue {
        /** Validates the label and range for a physical-region value. */
        public PhysicalRegionValue {
            label = requirePhysicalLabel(label, "label");
            ModelSupport.require(range, "range");
        }
    }

    /**
     * Carries a 64-bit physical address.
     *
     * @param value represented value
     */
    record PhysicalAddressValue(UInt64 value) implements FactValue {
        /** Requires a non-null unsigned address. */
        public PhysicalAddressValue {
            ModelSupport.require(value, "value");
        }
    }

    /**
     * Carries the absolute path of a device-tree node.
     *
     * @param path device tree path
     */
    record DeviceTreeNodeValue(String path) implements FactValue {
        /** Validates the node path. */
        public DeviceTreeNodeValue {
            path = deviceTreePath(path, "path");
        }
    }

    /**
     * Exact FDT property bytes. Arrays are copied both entering and leaving this value.
     *
     * @param path device tree path
     * @param propertyName device tree property name
     * @param bytes property bytes
     */
    record DeviceTreePropertyValue(String path, String propertyName, byte[] bytes)
            implements FactValue {
        /**
         * Copies the raw bytes for one device-tree property.
         *
         * @param path device tree path
         * @param propertyName device tree property name
         * @param bytes property bytes
         */
        public DeviceTreePropertyValue(String path, String propertyName, byte[] bytes) {
            this.path = deviceTreePath(path, "path");
            this.propertyName = deviceTreeName(propertyName, "propertyName");
            this.bytes = ModelSupport.require(bytes, "bytes").clone();
        }

        /**
         * Returns a defensive copy of the property bytes.
         *
         * @return property bytes
         */
        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        /**
         * Compares property values by path, name, and byte contents.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof DeviceTreePropertyValue that
                            && path.equals(that.path)
                            && propertyName.equals(that.propertyName)
                            && Arrays.equals(bytes, that.bytes);
        }

        /**
         * Hashes property bytes together with their path and name.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return 31 * Objects.hash(path, propertyName) + Arrays.hashCode(bytes);
        }
    }

    /**
     * Carries a device-tree node path and its compatible strings.
     *
     * @param path device tree path
     * @param values represented values
     */
    record DeviceTreeCompatibleValue(String path, java.util.List<String> values)
            implements FactValue {
        /** Validates and copies the path and compatible-string list. */
        public DeviceTreeCompatibleValue {
            path = deviceTreePath(path, "path");
            values = ModelSupport.copyList(values, "values");
            if (values.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "values");
            values.forEach(
                    value -> {
                        ModelSupport.requireString(value, "values");
                        if (value.indexOf('\0') >= 0)
                            throw new ModelConstructionException(
                                    ModelConstructionException.Reason.INVALID_VALUE, "values");
                    });
        }
    }

    /**
     * Describes a device-tree address range by node path, base, and size.
     *
     * @param nodePath device tree node path
     * @param base physical base address
     * @param size physical range size in bytes
     */
    record DeviceTreeRange(String nodePath, UInt64 base, UInt64 size) {
        /** Validates the path and non-null range components. */
        public DeviceTreeRange {
            nodePath = deviceTreePath(nodePath, "nodePath");
            ModelSupport.require(base, "base");
            ModelSupport.require(size, "size");
        }
    }

    /**
     * Carries the memory ranges found in a device-tree view.
     *
     * @param ranges ranges
     */
    record DeviceTreeMemoryValue(java.util.List<DeviceTreeRange> ranges) implements FactValue {
        /** Copies and validates the memory-range list. */
        public DeviceTreeMemoryValue {
            ranges = ModelSupport.copyList(ranges, "ranges");
        }
    }

    /**
     * Carries the reserved-memory ranges found in a device-tree view.
     *
     * @param ranges ranges
     */
    record DeviceTreeReservedMemoryValue(java.util.List<DeviceTreeRange> ranges)
            implements FactValue {
        /** Copies and validates the reserved-range list. */
        public DeviceTreeReservedMemoryValue {
            ranges = ModelSupport.copyList(ranges, "ranges");
        }
    }

    /**
     * Describes the nearest symbol address and aliases at that address.
     *
     * @param address neighboring symbol address
     * @param addressSpace address space
     * @param aliases symbol aliases
     */
    record SymbolNeighborValue(
            UInt64 address, AddressSpace addressSpace, java.util.List<Alias> aliases)
            implements FactValue {
        /** Validates the address space and copies aliases. */
        public SymbolNeighborValue {
            ModelSupport.require(address, "address");
            ModelSupport.require(addressSpace, "addressSpace");
            aliases = ModelSupport.copyList(aliases, "aliases");
            if (aliases.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "aliases");
        }

        /**
         * Describes one symbol alias and any available type and size metadata.
         *
         * @param name symbol name
         * @param category symbol category
         * @param rawType raw symbol type, if present
         * @param size physical range size in bytes
         */
        public record Alias(
                String name,
                SymbolCategory category,
                java.util.Optional<String> rawType,
                java.util.Optional<UInt64> size) {
            /** Validates the alias name, category, and optional metadata. */
            public Alias {
                ModelSupport.requireSymbolText(name, "name");
                ModelSupport.require(category, "category");
                ModelSupport.require(rawType, "rawType");
                ModelSupport.require(size, "size");
            }
        }
    }

    /**
     * Carries a complete structure layout.
     *
     * @param layout layout type
     */
    record StructLayoutValue(LayoutType.StructType layout) implements FactValue {
        /** Requires a non-null struct layout. */
        public StructLayoutValue {
            ModelSupport.require(layout, "layout");
        }

        /**
         * Compares structure layouts by their member and size content.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes the structure layout content.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Carries an initialized symbol's type, text-relative location, and decoded structure.
     *
     * @param symbolName symbol name
     * @param typeName type name
     * @param textRelativeOffset offset relative to the kernel text base
     * @param value represented value
     */
    record InitializedObjectValue(
            String symbolName,
            String typeName,
            UInt64 textRelativeOffset,
            InitializedValue.StructValue value)
            implements FactValue {
        /** Validates the symbol identity, offset, and decoded value. */
        public InitializedObjectValue {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
            ModelSupport.require(textRelativeOffset, "textRelativeOffset");
            ModelSupport.require(value, "value");
            if (!value.typeName().equals(typeName))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "value");
        }

        /**
         * Compares initialized-object values by all recorded fields.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes initialized-object fields consistently with equality.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Carries an unsigned integer fact.
     *
     * @param value represented value
     */
    record UnsignedValue(UInt64 value) implements FactValue {
        /**
         * Requires a non-null 64-bit unsigned value.
         *
         * @param value represented value
         */
        public UnsignedValue(UInt64 value) {
            this.value = ModelSupport.require(value, "value");
        }

        /**
         * Compares unsigned values by their represented bits.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof UnsignedValue that && value.equals(that.value);
        }
    }

    /**
     * Carries a signed integer fact.
     *
     * @param value represented value
     */
    record SignedValue(long value) implements FactValue {
        /**
         * Compares signed values by their numeric value.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof SignedValue that && value == that.value;
        }

        /**
         * Hashes the signed numeric value.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return Long.hashCode(value);
        }
    }

    /**
     * Carries a boolean fact.
     *
     * @param value represented value
     */
    record FlagValue(boolean value) implements FactValue {
        /**
         * Compares boolean values.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof FlagValue that && value == that.value;
        }

        /**
         * Hashes the boolean value.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return Boolean.hashCode(value);
        }
    }

    /**
     * Carries a text fact.
     *
     * @param value represented value
     */
    record TextValue(String value) implements FactValue {
        /**
         * Requires non-null text.
         *
         * @param value represented value
         */
        public TextValue(String value) {
            this.value = ModelSupport.requireString(value, "value");
        }

        /**
         * Compares text values by content.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof TextValue that && value.equals(that.value);
        }
    }

    /** Carries an address together with its address space and optional section identity. */
    final class AddressValue implements FactValue {
        private final UInt64 value;
        private final AddressSpace addressSpace;
        private final java.util.Optional<String> sectionName;

        /**
         * Creates an address in a non-section address space.
         *
         * @param value represented value
         * @param addressSpace section-relative address
         */
        public AddressValue(UInt64 value, AddressSpace addressSpace) {
            this(value, addressSpace, java.util.Optional.empty());
        }

        /**
         * Creates a section-relative address from its validated wrapper.
         *
         * @param address address component
         */
        public AddressValue(SectionRelativeAddress address) {
            this(
                    ModelSupport.require(address, "address").offset(),
                    AddressSpace.SECTION_RELATIVE,
                    java.util.Optional.of(address.sectionName()));
        }

        /** Validates address-space and section metadata for an address value. */
        private AddressValue(
                UInt64 value, AddressSpace addressSpace, java.util.Optional<String> sectionName) {
            this.value = ModelSupport.require(value, "value");
            this.addressSpace = ModelSupport.require(addressSpace, "addressSpace");
            this.sectionName = ModelSupport.require(sectionName, "sectionName");
            if ((addressSpace == AddressSpace.SECTION_RELATIVE) != sectionName.isPresent())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "sectionName");
        }

        /**
         * Returns the raw unsigned address value.
         *
         * @return address space
         */
        public UInt64 value() {
            return value;
        }

        /**
         * Returns the coordinate space in which the address is expressed.
         *
         * @return section name, if available
         */
        public AddressSpace addressSpace() {
            return addressSpace;
        }

        /**
         * Returns the section name when this address is section-relative.
         *
         * @return section-relative address, if available
         */
        public java.util.Optional<String> sectionName() {
            return sectionName;
        }

        /**
         * Returns the section-relative address wrapper when the space is section-relative.
         *
         * @return hash code for this value
         */
        public java.util.Optional<SectionRelativeAddress> sectionRelativeAddress() {
            return sectionName.map(name -> new SectionRelativeAddress(name, value));
        }

        /**
         * Compares address values including their coordinate-space metadata.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof AddressValue that
                            && value.equals(that.value)
                            && addressSpace == that.addressSpace
                            && sectionName.equals(that.sectionName);
        }

        /**
         * Hashes address value and coordinate-space metadata.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return Objects.hash(value, addressSpace, sectionName);
        }
    }

    /**
     * Carries an offset and the coordinate base from which it is measured.
     *
     * @param value represented value
     * @param offsetBase base used for the offset
     */
    record OffsetValue(UInt64 value, OffsetBase offsetBase) implements FactValue {
        /**
         * Requires non-null offset and base values.
         *
         * @param value represented value
         * @param offsetBase base used for the offset
         */
        public OffsetValue(UInt64 value, OffsetBase offsetBase) {
            this.value = ModelSupport.require(value, "value");
            this.offsetBase = ModelSupport.require(offsetBase, "offsetBase");
        }

        /**
         * Compares offsets by both numeric value and base.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof OffsetValue that
                            && value.equals(that.value)
                            && offsetBase == that.offsetBase;
        }
    }
}
