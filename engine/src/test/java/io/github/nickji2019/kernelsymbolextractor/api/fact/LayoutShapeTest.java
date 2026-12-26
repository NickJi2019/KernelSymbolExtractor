/*
 * Checks preservation of unsigned BTF layout fields and rejection of values outside their
 * representable ranges.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Exercises unsigned BTF layout field boundaries and validation. */
final class LayoutShapeTest {
    /**
     * Checks preservation of unsigned BTF layout values and rejection beyond their representable
     * range.
     */
    @Test
    void preservesUnsignedBtfFieldsAndRejectsOutOfRangeValues() {
        assertEquals(
                0xffff_ffffL,
                new LayoutShape.Array(UInt64.fromBits(0xffff_ffffL)).count().toBits());
        assertThrows(
                ModelConstructionException.class,
                () -> new LayoutShape.Array(UInt64.fromBits(0x1_0000_0000L)));
        assertThrows(
                ModelConstructionException.class,
                () -> new LayoutShape.Struct("", UInt64.fromBits(0), 65536));
        assertThrows(ModelConstructionException.class, () -> new LayoutShape.Integer(24, false));
        KernelRecord.CandidateRef ref =
                new KernelRecord.CandidateRef(new KernelRecord.SourceRef(0, 0), 0, 0, 0);
        KernelRecord.LayoutMember member =
                new KernelRecord.LayoutMember(ref, "", UInt64.fromBits(7), 255);
        assertEquals(7, member.bitOffset().toBits());
        assertThrows(
                ModelConstructionException.class,
                () -> new KernelRecord.LayoutMember(ref, "x", UInt64.fromBits(0x1_0000_0000L), 1));
        assertThrows(
                ModelConstructionException.class,
                () -> new KernelRecord.LayoutMember(ref, "x", UInt64.fromBits(0), 256));
    }
}
