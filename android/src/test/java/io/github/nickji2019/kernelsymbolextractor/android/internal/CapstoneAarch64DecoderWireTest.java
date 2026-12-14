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
        assertDecoded(moveWide(25, movnW0, 0, 0, 0), movnW0, Aarch64Decoder.Mnemonic.MOVN);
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
        int reservedWShift = 0x52c00001;
        assertFailed(moveWide(24, reservedWShift, 1, (reservedWShift >>> 5) & 0xffff,
                ((reservedWShift >>> 21) & 3) * 16), reservedWShift);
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
        Aarch64Decoder.Step step = CapstoneAarch64Decoder.decodeWire(wire, word, 0x1000);
        assertTrue(step.toString(), step instanceof Aarch64Decoder.Step.Decoded);
        assertEquals(expected, ((Aarch64Decoder.Step.Decoded) step).instruction().mnemonic());
    }

    private static void assertFailed(long[] wire, int word) {
        Aarch64Decoder.Step step = CapstoneAarch64Decoder.decodeWire(wire, word, 0x1000);
        assertTrue(step.toString(), step instanceof Aarch64Decoder.Step.Failed);
        assertEquals(Aarch64Decoder.Failure.DECODE_FAILED,
                ((Aarch64Decoder.Step.Failed) step).failure());
    }
}
