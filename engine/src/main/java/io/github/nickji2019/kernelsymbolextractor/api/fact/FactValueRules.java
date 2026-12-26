/*
 * Provides shared type matching and constraint checks for fact values.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;

import java.util.List;

/** Shared, pure type and caller-constraint rules for eager and candidate reconciliation. */
public final class FactValueRules {
    /** Prevents construction of the static validation utility. */
    private FactValueRules() {}

    /**
     * Checks whether a fact value has the shape required by a value type.
     *
     * @param value represented value
     * @param type layout type
     * @return whether the value matches the specified type
     */
    public static boolean matchesType(FactValue value, FactValueType type) {
        if (type instanceof FactValueType.StructLayoutType)
            return value instanceof FactValue.StructLayoutValue;
        if (type instanceof FactValueType.InitializedObjectType)
            return value instanceof FactValue.InitializedObjectValue;
        if (type instanceof FactValueType.SymbolNeighborType)
            return value instanceof FactValue.SymbolNeighborValue;
        if (type instanceof FactValueType.DeviceTreeMemoryType)
            return value instanceof FactValue.DeviceTreeMemoryValue;
        if (type instanceof FactValueType.DeviceTreeReservedMemoryType)
            return value instanceof FactValue.DeviceTreeReservedMemoryValue;
        if (type instanceof FactValueType.DeviceTreeNodeType)
            return value instanceof FactValue.DeviceTreeNodeValue;
        if (type instanceof FactValueType.DeviceTreePropertyType)
            return value instanceof FactValue.DeviceTreePropertyValue;
        if (type instanceof FactValueType.DeviceTreeCompatibleType)
            return value instanceof FactValue.DeviceTreeCompatibleValue;
        if (type instanceof FactValueType.PhysicalRegionType)
            return value instanceof FactValue.PhysicalRegionValue;
        if (type instanceof FactValueType.PhysicalAddressType)
            return value instanceof FactValue.PhysicalAddressValue;
        if (type instanceof FactValueType.UnsignedType)
            return value instanceof FactValue.UnsignedValue;
        if (type instanceof FactValueType.SignedType) return value instanceof FactValue.SignedValue;
        if (type instanceof FactValueType.FlagType) return value instanceof FactValue.FlagValue;
        if (type instanceof FactValueType.TextType) return value instanceof FactValue.TextValue;
        if (type instanceof FactValueType.AddressType address)
            return value instanceof FactValue.AddressValue actual
                    && actual.addressSpace() == address.addressSpace();
        if (type instanceof FactValueType.OffsetType offset)
            return value instanceof FactValue.OffsetValue actual
                    && actual.offsetBase() == offset.offsetBase();
        return false;
    }

    /**
     * Checks whether a value satisfies every supplied constraint.
     *
     * @param value represented value
     * @param constraints constraints
     * @return whether the value satisfies all constraints
     */
    public static boolean satisfies(FactValue value, List<ValueConstraint> constraints) {
        for (ValueConstraint constraint : constraints) {
            boolean valid;
            if (constraint instanceof ValueConstraint.EqualTo equal)
                valid = value.equals(equal.expected());
            else if (constraint instanceof ValueConstraint.NonZero) {
                UInt64 number = unsigned(value);
                valid =
                        number != null && number.toBits() != 0L
                                || value instanceof FactValue.SignedValue signed
                                        && signed.value() != 0L;
            } else if (constraint instanceof ValueConstraint.UnsignedRange range) {
                UInt64 number = unsigned(value);
                valid =
                        number != null
                                && number.compareTo(range.minimumInclusive()) >= 0
                                && number.compareTo(range.maximumInclusive()) <= 0;
            } else if (constraint instanceof ValueConstraint.SignedRange range)
                valid =
                        value instanceof FactValue.SignedValue signed
                                && signed.value() >= range.minimumInclusive()
                                && signed.value() <= range.maximumInclusive();
            else if (constraint instanceof ValueConstraint.MultipleOf multiple) {
                UInt64 number = unsigned(value);
                valid =
                        number != null
                                && multiple.divisor().toBits() != 0L
                                && Long.remainderUnsigned(
                                                number.toBits(), multiple.divisor().toBits())
                                        == 0L;
            } else valid = false;
            if (!valid) return false;
        }
        return true;
    }

    /** Extracts a nonnegative unsigned representation from supported numeric values. */
    private static UInt64 unsigned(FactValue value) {
        if (value instanceof FactValue.UnsignedValue unsigned) return unsigned.value();
        if (value instanceof FactValue.AddressValue address) return address.value();
        if (value instanceof FactValue.OffsetValue offset) return offset.value();
        if (value instanceof FactValue.PhysicalAddressValue address) return address.value();
        return null;
    }
}
