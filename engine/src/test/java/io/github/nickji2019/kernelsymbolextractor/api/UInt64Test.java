/*
 * Checks unsigned 64-bit decimal parsing and boundary behavior.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises parsing and validation of unsigned 64-bit decimal values. */
final class UInt64Test {
    /** Checks accepted unsigned boundary values. */
    @Test
    void coversUnsignedBoundaries() {
        assertEquals("0", UInt64.fromBits(0L).toUnsignedString());
        assertEquals("18446744073709551615", UInt64.fromBits(-1L).toUnsignedString());
        assertEquals(UInt64.fromBits(-1L), UInt64.parse("18446744073709551615"));
        assertTrue(UInt64.fromBits(-1L).compareTo(UInt64.fromBits(Long.MAX_VALUE)) > 0);
        assertEquals(-1L, UInt64.parse("18446744073709551615").toBits());
    }

    /** Checks rejection of non-decimal input and values above the unsigned 64-bit range. */
    @Test
    void rejectsNonDecimalAndOverflow() {
        assertThrows(NumberFormatException.class, () -> UInt64.parse(""));
        assertThrows(NumberFormatException.class, () -> UInt64.parse("+1"));
        assertThrows(NumberFormatException.class, () -> UInt64.parse("１２"));
        assertThrows(NumberFormatException.class, () -> UInt64.parse("18446744073709551616"));
        assertThrows(NumberFormatException.class, () -> UInt64.parse("000000000000000000000"));
        assertThrows(NumberFormatException.class, () -> UInt64.parse(null));
    }
}
