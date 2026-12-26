/*
 * Represents the full unsigned 64-bit integer range using Java long bit patterns.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** An immutable unsigned 64-bit value represented without a Kotlin runtime type. */
public final class UInt64 implements Comparable<UInt64> {
    private final long bits;

    /** Stores the unsigned value as its unmodified 64-bit representation. */
    private UInt64(long bits) {
        this.bits = bits;
    }

    /**
     * Creates an unsigned value from the supplied 64-bit bit pattern.
     *
     * @param bits bit pattern
     * @return unsigned 64-bit value with the supplied bit pattern
     */
    public static UInt64 fromBits(long bits) {
        return new UInt64(bits);
    }

    /**
     * Parses a decimal string in the range zero through 2^64 minus one.
     *
     * @param unsignedDecimal unsigned decimal text
     * @return unsigned 64-bit value parsed from decimal text
     */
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

    /**
     * Returns the raw 64-bit representation, which may be negative as a signed Java long.
     *
     * @return raw 64-bit representation of the unsigned value
     */
    public long toBits() {
        return bits;
    }

    /**
     * Returns the value as an unsigned decimal string.
     *
     * @return unsigned base-10 representation
     */
    public String toUnsignedString() {
        return Long.toUnsignedString(bits);
    }

    /**
     * Compares two values using unsigned 64-bit ordering.
     *
     * @param other object to compare with this value
     * @return ordering relative to the other unsigned value
     */
    @Override
    public int compareTo(UInt64 other) {
        ModelSupport.require(other, "other");
        return Long.compareUnsigned(bits, other.bits);
    }

    /**
     * Compares unsigned values by their bit patterns.
     *
     * @param other object to compare with this value
     * @return whether the objects are equal
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof UInt64 that && bits == that.bits;
    }

    /**
     * Returns a hash code consistent with bit-pattern equality.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return Long.hashCode(bits);
    }

    /**
     * Returns the unsigned decimal representation.
     *
     * @return unsigned decimal representation
     */
    @Override
    public String toString() {
        return toUnsignedString();
    }
}
