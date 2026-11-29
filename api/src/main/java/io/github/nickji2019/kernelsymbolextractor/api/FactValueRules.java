package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Shared, pure type and caller-constraint rules for eager and candidate reconciliation. */
public final class FactValueRules {
    private FactValueRules() {}

    public static boolean matchesType(FactValue value, FactValueType type) {
        if (type instanceof FactValueType.StructLayoutType) return value instanceof FactValue.StructLayoutValue;
        if (type instanceof FactValueType.InitializedObjectType)
            return value instanceof FactValue.InitializedObjectValue;
        if (type instanceof FactValueType.SymbolNeighborType)
            return value instanceof FactValue.SymbolNeighborValue;
        if (type instanceof FactValueType.UnsignedType) return value instanceof FactValue.UnsignedValue;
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

    public static boolean satisfies(FactValue value, List<ValueConstraint> constraints) {
        for (ValueConstraint constraint : constraints) {
            boolean valid;
            if (constraint instanceof ValueConstraint.EqualTo equal) valid = value.equals(equal.expected());
            else if (constraint instanceof ValueConstraint.NonZero) {
                UInt64 number = unsigned(value);
                valid = number != null && number.toBits() != 0L
                        || value instanceof FactValue.SignedValue signed && signed.value() != 0L;
            } else if (constraint instanceof ValueConstraint.UnsignedRange range) {
                UInt64 number = unsigned(value);
                valid = number != null && number.compareTo(range.minimumInclusive()) >= 0
                        && number.compareTo(range.maximumInclusive()) <= 0;
            } else if (constraint instanceof ValueConstraint.SignedRange range)
                valid = value instanceof FactValue.SignedValue signed
                        && signed.value() >= range.minimumInclusive()
                        && signed.value() <= range.maximumInclusive();
            else if (constraint instanceof ValueConstraint.MultipleOf multiple) {
                UInt64 number = unsigned(value);
                valid = number != null && multiple.divisor().toBits() != 0L
                        && Long.remainderUnsigned(number.toBits(), multiple.divisor().toBits()) == 0L;
            } else valid = false;
            if (!valid) return false;
        }
        return true;
    }

    private static UInt64 unsigned(FactValue value) {
        if (value instanceof FactValue.UnsignedValue unsigned) return unsigned.value();
        if (value instanceof FactValue.AddressValue address) return address.value();
        if (value instanceof FactValue.OffsetValue offset) return offset.value();
        return null;
    }
}
