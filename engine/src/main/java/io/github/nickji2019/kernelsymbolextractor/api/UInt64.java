package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * An immutable unsigned 64-bit value represented without a Kotlin runtime type.
 */
public final class UInt64 implements Comparable<UInt64> {
    private final long bits;

    private UInt64(long bits) {
        this.bits = bits;
    }

    public static UInt64 fromBits(long bits) {
        return new UInt64(bits);
    }

    public static UInt64 parse(String unsignedDecimal) {
        if (unsignedDecimal == null) {
            throw new NumberFormatException("null");
        }
        int length = unsignedDecimal.length();
        if (length < 1 || length > 20) {
            throw new NumberFormatException("Unsigned decimal must contain 1 to 20 ASCII digits");
        }
        for (int index = 0; index < length; index++) {
            char character = unsignedDecimal.charAt(index);
            if (character < '0' || character > '9') {
                throw new NumberFormatException("Unsigned decimal contains a non-ASCII digit");
            }
        }
        return new UInt64(Long.parseUnsignedLong(unsignedDecimal));
    }

    public long toBits() {
        return bits;
    }

    public String toUnsignedString() {
        return Long.toUnsignedString(bits);
    }

    @Override
    public int compareTo(UInt64 other) {
        ModelSupport.require(other, "other");
        return Long.compareUnsigned(bits, other.bits);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof UInt64 that && bits == that.bits;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(bits);
    }

    @Override
    public String toString() {
        return toUnsignedString();
    }
}
