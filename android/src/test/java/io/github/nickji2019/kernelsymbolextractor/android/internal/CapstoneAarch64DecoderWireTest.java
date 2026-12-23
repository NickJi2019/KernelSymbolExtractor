package io.github.nickji2019.kernelsymbolextractor.android.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import org.junit.Test;

public final class CapstoneAarch64DecoderWireTest {
    @Test public void newMnemonicLayoutsRequireExactCountKindAndOrder() {
        assertDecoded(wire(12, 3), 0x14000002, Aarch64Decoder.Mnemonic.B);
        assertDecoded(wire(13, 3), 0x54000040, Aarch64Decoder.Mnemonic.B_COND);
        assertDecoded(wire(14, 1, 3), 0xb4000040, Aarch64Decoder.Mnemonic.CBZ);
        assertDecoded(wire(15, 1, 3), 0xb5000040, Aarch64Decoder.Mnemonic.CBNZ);
        assertDecoded(wire(16, 1, 2, 3), 0x36080040, Aarch64Decoder.Mnemonic.TBZ);
        assertDecoded(wire(17, 1, 2, 3), 0x37080040, Aarch64Decoder.Mnemonic.TBNZ);
        assertDecoded(wire(18, 1), 0xd61f0200, Aarch64Decoder.Mnemonic.BR);
        assertDecoded(wire(19, 1), 0xd63f0200, Aarch64Decoder.Mnemonic.BLR);
        assertDecoded(wire(20, 1), 0xd65f03c0, Aarch64Decoder.Mnemonic.RET);
        assertDecoded(wire(21, 1, 1, 4), 0x88e87f02, Aarch64Decoder.Mnemonic.CASA);
        assertDecoded(wire(22, 1, 4), 0xf829311f, Aarch64Decoder.Mnemonic.STSET);
        assertDecoded(wire(23, 1, 4), 0xf829111f, Aarch64Decoder.Mnemonic.STCLR);

        assertFailed(wire(14, 1), 0xb4000040); // missing target
        assertFailed(wire(16, 1, 3, 2), 0x36080040); // immediate and target reversed
        assertFailed(wire(18, 3), 0xd61f0200); // branch register replaced by target
        assertFailed(wire(21, 1, 4, 1), 0x88e87f02); // CASA memory/source order
        assertFailed(wire(22, 4, 1), 0xf829311f); // atomic mask/base order
        assertFailed(wire(23, 1, 4, 1), 0xf829111f); // extra operand
    }

    @Test public void moveWideWireRequiresEncodingAliasAndExactTypedFields() {
        int movzX1 = 0xd2824681;
        long[] movz = moveWide(24, movzX1, 33, 0x1234, 0);
        assertDecoded(movz, movzX1, Aarch64Decoder.Mnemonic.MOVZ);
        int movnW0 = 0x12800000;
        long[] movn = moveWide(25, movnW0, 0, 0, 0);
        assertDecoded(movn, movnW0, Aarch64Decoder.Mnemonic.MOVN);
        int movkX1Lsl48 = 0xf2e00001 | (0xabcd << 5);
        assertDecoded(moveWide(26, movkX1Lsl48, 33, 0xabcd, 48), movkX1Lsl48,
                Aarch64Decoder.Mnemonic.MOVK);

        long[] wrongImmediate = moveWide(24, movzX1, 33, 0x1235, 0);
        assertFailed(wrongImmediate, movzX1);
        long[] wrongDestination = moveWide(24, movzX1, 32, 0x1234, 0);
        assertFailed(wrongDestination, movzX1);
        long[] wrongLane = moveWide(26, movkX1Lsl48, 33, 0xabcd, 32);
        assertFailed(wrongLane, movkX1Lsl48);
        long[] wrongKind = moveWide(24, movzX1, 33, 0x1234, 0);
        wrongKind[13] = 2;
        assertFailed(wrongKind, movzX1);
        long[] trailingField = moveWide(24, movzX1, 33, 0x1234, 0);
        trailingField[21] = 1;
        assertFailed(trailingField, movzX1);
        long[] movnWrongDestination = moveWide(25, movnW0, 1, 0, 0);
        assertFailed(movnWrongDestination, movnW0);
        long[] movnWrongImmediate = moveWide(25, movnW0, 0, 1, 0);
        assertFailed(movnWrongImmediate, movnW0);
        long[] movnWrongLane = moveWide(25, movnW0, 0, 0, 16);
        assertFailed(movnWrongLane, movnW0);
        int reservedWShift = 0x52c00001;
        assertFailed(moveWide(24, reservedWShift, 1, (reservedWShift >>> 5) & 0xffff,
                ((reservedWShift >>> 21) & 3) * 16), reservedWShift);
        int reservedMovnWShift = 0x12c00001;
        assertFailed(moveWide(25, reservedMovnWShift, 1, 0, 32), reservedMovnWShift);
    }

    @Test public void g1WireRequiresExactRawShapeOrderAndFields() {
        assertDecoded(g1(27), 0xd503233f, Aarch64Decoder.Mnemonic.PACIASP);
        assertDecoded(g1(28), 0xd50323bf, Aarch64Decoder.Mnemonic.AUTIASP);
        assertDecoded(g1(29, immediate(0xffff)), 0xd43fffe0, Aarch64Decoder.Mnemonic.BRK);
        assertDecoded(g1(30, immediate(0), memory(32, -1, 16, 0, false)), 0xf9800800,
                Aarch64Decoder.Mnemonic.PRFM);
        assertDecoded(g1(31, register(32), memory(33, -1, 0, 0, false)), 0xc85f7c20,
                Aarch64Decoder.Mnemonic.LDXR);
        assertDecoded(g1(32, register(2), register(35), memory(36, -1, 0, 0, false)),
                0xc8027c83, Aarch64Decoder.Mnemonic.STXR);
        assertDecoded(g1(31, register(9), memory(40, -1, 0, 0, false)), 0x885f7d09,
                Aarch64Decoder.Mnemonic.LDXR);
        assertDecoded(g1(32, register(10), register(9), memory(40, -1, 0, 0, false)),
                0x880a7d09, Aarch64Decoder.Mnemonic.STXR);
        assertDecoded(g1(33, immediate(11)), 0xd5033bbf, Aarch64Decoder.Mnemonic.DMB);
        assertDecoded(g1(34, register(32), register(33), memory(34, -1, 0, 0, false)),
                0xa9400440, Aarch64Decoder.Mnemonic.LDP);
        assertDecoded(g1(34, register(32), register(33), memory(34, -1, 16, 2, true)),
                0xa8c10440, Aarch64Decoder.Mnemonic.LDP);
        assertDecoded(g1(35, register(191), register(40), register(41)), 0xea29011f,
                Aarch64Decoder.Mnemonic.BICS);
        assertDecoded(g1(36, register(8), register(9), register(8)), 0x2a080128,
                Aarch64Decoder.Mnemonic.ORR);
        assertDecoded(g1(36, register(32), register(40), shiftedRegister(41, 1, 32)),
                0xaa098100, Aarch64Decoder.Mnemonic.ORR);
        assertDecoded(g1(37, register(10), register(40), memory(51, -1, 0, 0, false)),
                0xc80afe68, Aarch64Decoder.Mnemonic.STLXR);
        assertDecoded(g1(38, register(40), memory(40, -1, 1560, 0, false)), 0xb9861908,
                Aarch64Decoder.Mnemonic.LDRSW);

        assertFailed(g1(27), 0xd503237f); // PACIBSP cannot borrow PACIASP's wire ID.
        assertFailed(g1(29, immediate(1)), 0xd4200000); // BRK immediate contradicts raw bits.
        assertFailed(g1(30, immediate(0), memory(32, -1, 8, 0, false)), 0xf9800800);
        assertFailed(g1(31, register(33), memory(33, -1, 0, 0, false)), 0xc85f7c20);
        assertFailed(g1(32, register(2), register(36), memory(36, -1, 0, 0, false)),
                0xc8027c83);
        assertFailed(g1(33, immediate(10)), 0xd5033bbf);
        assertFailed(g1(34, register(32), register(33), memory(34, -1, 16, 1, true)),
                0xa8c10440);
        assertFailed(g1(34, register(32), register(33), memory(34, -1, 16, 1, true)),
                0xa9c10440); // pre-index is outside G1.
        assertFailed(g1(31, register(41), memory(40, -1, 0, 0, false)), 0x885f7d09);
        assertFailed(g1(32, register(10), register(41), memory(40, -1, 0, 0, false)),
                0x880a7d09);
        assertFailed(g1(35, register(191), register(40), register(41)), 0xea29051f);
        assertFailed(g1(36, register(8), register(159), register(8)), 0x2a0803e8);
        assertFailed(g1(36, register(32), register(40), shiftedRegister(41, 1, 31)),
                0xaa097d00);
        assertFailed(g1(36, register(32), register(40), shiftedRegister(41, 1, 33)),
                0xaa098500);
        assertFailed(g1(36, register(32), register(40), shiftedRegister(41, 1, 32)),
                0xaa097d00);
        assertFailed(g1(36, register(32), register(191), shiftedRegister(41, 1, 32)),
                0xaa0983e0);
        assertFailed(g1(37, register(10), register(8), memory(51, -1, 0, 0, false)),
                0x880afe68); // W-value STLXR is outside G5d.
        assertFailed(g1(38, register(8), memory(40, -1, 1560, 0, false)), 0xb9861908);
        assertFailed(g1(38, register(40), memory(40, -1, 1556, 0, false)), 0xb9861908);
    }

    @Test public void g9aAndAndBlRequireExactRawDetailParity() {
        int andX2X1Mask32 = 0x92407c22;
        assertDecoded(g1(39, register(34), register(33), immediate(0xffff_ffffL)),
                andX2X1Mask32, Aarch64Decoder.Mnemonic.AND);
        assertFailed(g1(39, register(34), register(33), immediate(0xffff_fffeL)),
                andX2X1Mask32);
        assertFailed(g1(39, register(35), register(33), immediate(0xffff_ffffL)),
                andX2X1Mask32);
        assertFailed(g1(39, register(34), register(33), immediate(0xffff_ffffL)),
                0x92403c22); // valid AND immediate, unsupported mask
        assertFailed(g1(39, register(2), register(1), immediate(0xffff_ffffL)),
                0x12407c22); // W32 form is outside the narrow contract

        assertDecodedAt(g1(2, pcTarget(0x1008)), 0x94000002, 0x1000,
                Aarch64Decoder.Mnemonic.BL);
        assertDecodedAt(g1(2, pcTarget(0x0ffc)), 0x97ffffff, 0x1000,
                Aarch64Decoder.Mnemonic.BL);
        assertFailed(g1(2, pcTarget(0x100c)), 0x94000002);
        assertFailed(g1(2, pcTarget(0x1008)), 0x14000002);
        assertFailed(g1(0), 0x94000002); // raw BL cannot be downgraded to Other.
        assertFailed(g1(12, pcTarget(0x1008)), 0x94000002); // nor mapped as another ID.
        assertFailureAt(g1(2, pcTarget(4)), 0x94000002, -4L,
                Aarch64Decoder.Failure.ADDRESS_OVERFLOW);
    }

    @Test public void g10bBtiCRequiresExactRawZeroOperandWire() {
        assertDecoded(g1(40), 0xd503245f, Aarch64Decoder.Mnemonic.BTI);

        assertFailed(g1(40), 0xd503249f); // BTI j
        assertFailed(g1(40), 0xd50324df); // BTI jc
        assertFailed(g1(40), 0xd503201f); // ordinary HINT/NOP
        assertFailed(g1(0), 0xd503245f); // exact BTI c cannot be downgraded to Other
        assertFailed(g1(39), 0xd503245f); // forged pre-existing wire ID
        assertFailed(g1(40, immediate(0)), 0xd503245f);
        long[] nonZeroTail = g1(40);
        nonZeroTail[82] = 1;
        assertFailed(nonZeroTail, 0xd503245f);
    }

    @Test public void g12bLdarRequiresExactRawWidthRegistersMemoryAndTail() {
        assertDecoded(g1(41, register(51), memory(42, -1, 0, 0, false)), 0xc8dffd53,
                Aarch64Decoder.Mnemonic.LDAR); // LDAR X19, [X10]
        assertDecoded(g1(41, register(3), memory(127, -1, 0, 0, false)), 0x88dfffe3,
                Aarch64Decoder.Mnemonic.LDAR); // LDAR W3, [SP]
        assertDecoded(g1(41, register(191), memory(33, -1, 0, 0, false)), 0xc8dffc3f,
                Aarch64Decoder.Mnemonic.LDAR); // LDAR XZR, [X1]
        assertDecoded(g1(41, register(159), memory(127, -1, 0, 0, false)), 0x88dfffff,
                Aarch64Decoder.Mnemonic.LDAR); // LDAR WZR, [SP]

        assertFailed(g1(41, register(19), memory(42, -1, 0, 0, false)), 0xc8dffd53);
        assertFailed(g1(41, register(51), memory(43, -1, 0, 0, false)), 0xc8dffd53);
        assertFailed(g1(41, register(51), memory(42, -1, 8, 0, false)), 0xc8dffd53);
        assertFailed(g1(41, register(51), memory(42, -1, 0, 2, true)), 0xc8dffd53);
        assertFailed(g1(41, register(51), memory(42, 33, 0, 0, false)), 0xc8dffd53);
        long[] nonZeroRegisterTail = g1(41, register(51), memory(42, -1, 0, 0, false));
        nonZeroRegisterTail[5] = 1;
        assertFailed(nonZeroRegisterTail, 0xc8dffd53);
        long[] nonZeroWireTail = g1(41, register(51), memory(42, -1, 0, 0, false));
        nonZeroWireTail[82] = 1;
        assertFailed(nonZeroWireTail, 0xc8dffd53);

        assertFailed(g1(0), 0xc8dffd53); // raw LDAR cannot be downgraded to Other.
        assertFailed(g1(31, register(51), memory(42, -1, 0, 0, false)), 0xc8dffd53);
        assertFailed(g1(42, register(51), memory(42, -1, 0, 0, false)), 0xc8dffd53);
        assertFailed(g1(41, register(0), memory(33, -1, 0, 0, false)), 0x08dffc20);
        assertFailed(g1(41, register(0), memory(33, -1, 0, 0, false)), 0x48dffc20);
        assertFailed(g1(41, register(0), memory(33, -1, 0, 0, false)), 0x885ffc20);
    }

    private static long[] g1(int id, long[]... operands) {
        long[] wire = new long[83];
        wire[1] = id;
        wire[2] = operands.length;
        for (int index = 0; index < operands.length; index++)
            System.arraycopy(operands[index], 0, wire, 3 + index * 10, 10);
        return wire;
    }

    private static long[] register(long encoded) {
        long[] operand = new long[10];
        operand[0] = 1;
        operand[1] = encoded;
        return operand;
    }

    private static long[] shiftedRegister(long encoded, int shift, int amount) {
        long[] operand = register(encoded);
        operand[2] = shift;
        operand[3] = amount;
        return operand;
    }

    private static long[] immediate(long value) {
        long[] operand = new long[10];
        operand[0] = 2;
        operand[1] = value;
        return operand;
    }

    private static long[] pcTarget(long value) {
        long[] operand = new long[10];
        operand[0] = 3;
        operand[1] = value;
        return operand;
    }

    private static long[] memory(long base, long index, long displacement, int addressing,
            boolean writeback) {
        long[] operand = new long[10];
        operand[0] = 4;
        operand[1] = base;
        operand[2] = index;
        operand[3] = displacement;
        operand[4] = addressing;
        operand[5] = writeback ? 1 : 0;
        return operand;
    }

    private static long[] moveWide(int id, int word, long encodedRegister, int imm16, int shift) {
        long[] wire = new long[83];
        wire[1] = id;
        wire[2] = 2;
        wire[3] = 1;
        wire[4] = encodedRegister;
        wire[13] = 6;
        wire[14] = imm16;
        wire[15] = shift;
        return wire;
    }

    private static long[] wire(int id, int... tags) {
        long[] wire = new long[83];
        wire[1] = id;
        wire[2] = tags.length;
        for (int index = 0; index < tags.length; index++) wire[3 + index * 10] = tags[index];
        return wire;
    }

    private static void assertDecoded(long[] wire, int word, Aarch64Decoder.Mnemonic expected) {
        assertDecodedAt(wire, word, 0x1000, expected);
    }

    private static void assertDecodedAt(long[] wire, int word, long pc,
            Aarch64Decoder.Mnemonic expected) {
        Aarch64Decoder.Step step = CapstoneAarch64Decoder.decodeWire(wire, word, pc);
        assertTrue(step.toString(), step instanceof Aarch64Decoder.Step.Decoded);
        assertEquals(expected, ((Aarch64Decoder.Step.Decoded) step).instruction().mnemonic());
    }

    private static void assertFailed(long[] wire, int word) {
        assertFailureAt(wire, word, 0x1000, Aarch64Decoder.Failure.DECODE_FAILED);
    }

    private static void assertFailureAt(long[] wire, int word, long pc,
            Aarch64Decoder.Failure expected) {
        Aarch64Decoder.Step step = CapstoneAarch64Decoder.decodeWire(wire, word, pc);
        assertTrue(step.toString(), step instanceof Aarch64Decoder.Step.Failed);
        assertEquals(expected, ((Aarch64Decoder.Step.Failed) step).failure());
    }
}
