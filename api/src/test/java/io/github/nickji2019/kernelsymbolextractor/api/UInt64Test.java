package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class UInt64Test {
    @Test
    void coversUnsignedBoundaries() {
        assertEquals("0", UInt64.fromBits(0L).toUnsignedString());
        assertEquals("18446744073709551615", UInt64.fromBits(-1L).toUnsignedString());
        assertEquals(UInt64.fromBits(-1L), UInt64.parse("18446744073709551615"));
        assertTrue(UInt64.fromBits(-1L).compareTo(UInt64.fromBits(Long.MAX_VALUE)) > 0);
        assertEquals(-1L, UInt64.parse("18446744073709551615").toBits());
    }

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
