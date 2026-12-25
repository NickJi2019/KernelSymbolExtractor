package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class Aarch64DecoderContractTest {
    @Test void sameProjectVectorCorpusThroughFakeFactory() throws Exception {
        Aarch64Decoder.Factory factory = FakeDecoder::open;
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                factory.open()).decoder();
        List<String> lines = Files.readAllLines(Path.of("../docs/testing/k5d-aarch64-vectors.tsv"));
        int count = 0;
        for (String line : lines) {
            if (line.startsWith("#") || line.isBlank()) continue;
            String[] fields = line.split("\t", -1);
            int word = (int) Long.parseUnsignedLong(fields[0], 16);
            long pc = Long.parseUnsignedLong(fields[1], 16);
            Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
            if (fields[2].equals("UNDECODED")) {
                assertInstanceOf(Aarch64Decoder.Step.Undecoded.class, step);
            } else {
                Aarch64Decoder.Instruction instruction = assertInstanceOf(
                        Aarch64Decoder.Step.Decoded.class, step).instruction();
                assertEquals(pc, instruction.pcBits());
                assertEquals(Aarch64Decoder.Mnemonic.valueOf(fields[2]), instruction.mnemonic());
            }
            count++;
        }
        assertEquals(39, count);
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertEquals(Aarch64Decoder.Failure.CLOSED,
                assertInstanceOf(Aarch64Decoder.Step.Failed.class,
                        decoder.decodeOne(0xd503201f, 0x1000)).failure());
    }

    @Test void typedDtoCopiesOperandsAndPreservesRoles() {
        List<Aarch64Decoder.Operand> mutable = new ArrayList<>();
        mutable.add(Aarch64Decoder.Register.plain(31, Aarch64Decoder.Width.X64,
                Aarch64Decoder.Role.STACK_POINTER));
        Aarch64Decoder.Instruction instruction = new Aarch64Decoder.Instruction(0x1000,
                Aarch64Decoder.Mnemonic.SUB, mutable);
        mutable.clear();
        assertEquals(1, instruction.operands().size());
        assertThrows(UnsupportedOperationException.class, () -> instruction.operands().clear());
        assertThrows(IllegalArgumentException.class, () -> Aarch64Decoder.Register.plain(31,
                Aarch64Decoder.Width.X64, Aarch64Decoder.Role.GENERAL));
        assertThrows(IllegalArgumentException.class, () -> new Aarch64Decoder.Memory(
                Aarch64Decoder.Register.plain(31, Aarch64Decoder.Width.X64,
                        Aarch64Decoder.Role.STACK_POINTER), null, 0,
                Aarch64Decoder.Addressing.POST_INDEX, false));
        assertThrows(IllegalArgumentException.class, () -> new Aarch64Decoder.Instruction(
                0x1000, Aarch64Decoder.Mnemonic.OTHER, List.of(new Aarch64Decoder.Immediate(1))));
    }

    @Test void selectedControlAndAtomicMnemonicsProjectToPublicDto() {
        for (Aarch64Decoder.Mnemonic mnemonic : List.of(Aarch64Decoder.Mnemonic.B,
                Aarch64Decoder.Mnemonic.B_COND, Aarch64Decoder.Mnemonic.CBZ,
                Aarch64Decoder.Mnemonic.CBNZ, Aarch64Decoder.Mnemonic.TBZ,
                Aarch64Decoder.Mnemonic.TBNZ, Aarch64Decoder.Mnemonic.BR,
                Aarch64Decoder.Mnemonic.BLR, Aarch64Decoder.Mnemonic.RET,
                Aarch64Decoder.Mnemonic.CASA, Aarch64Decoder.Mnemonic.STSET,
                Aarch64Decoder.Mnemonic.STCLR, Aarch64Decoder.Mnemonic.PACIASP,
                Aarch64Decoder.Mnemonic.AUTIASP, Aarch64Decoder.Mnemonic.BRK,
                Aarch64Decoder.Mnemonic.PRFM, Aarch64Decoder.Mnemonic.LDXR,
                Aarch64Decoder.Mnemonic.STXR, Aarch64Decoder.Mnemonic.DMB,
                Aarch64Decoder.Mnemonic.LDP, Aarch64Decoder.Mnemonic.BICS,
                Aarch64Decoder.Mnemonic.ORR, Aarch64Decoder.Mnemonic.STLXR,
                Aarch64Decoder.Mnemonic.AND, Aarch64Decoder.Mnemonic.LDAR)) {
            CodeWordRecord.Decode.Recognized hit = assertInstanceOf(
                    CodeWordRecord.Decode.Recognized.class, CodeDecoderProjection.project(
                            0, 0x1000, 0, new Aarch64Decoder.Step.Decoded(
                                    new Aarch64Decoder.Instruction(0x1000, mnemonic, List.of())))
                            .decode());
            Aarch64Instruction projected = hit.instruction();
            assertEquals(mnemonic.name(), projected.mnemonic().name());
        }
    }

    private static final class FakeDecoder implements Aarch64Decoder {
        private final Thread owner = Thread.currentThread();
        private boolean closed;

        static Aarch64Decoder.OpenResult open() {
            return new Aarch64Decoder.OpenResult.Ready(new FakeDecoder());
        }

        @Override public Step decodeOne(int word, long pc) {
            if (Thread.currentThread() != owner) return new Step.Failed(Failure.THREAD_VIOLATION);
            if (closed) return new Step.Failed(Failure.CLOSED);
            if ((pc & 3) != 0) return new Step.Failed(Failure.INVALID_PC);
            if (word == -1) return new Step.Undecoded();
            Aarch64Decoder.Mnemonic mnemonic = switch (word) {
                case 0xd5384100 -> Mnemonic.MRS;
                case 0x94000002 -> Mnemonic.BL;
                case 0xa9be7bfd -> Mnemonic.STP;
                case 0xd10103ff -> Mnemonic.SUB;
                case 0x910083e0, 0x91048c00, 0x8b021020, 0x8b224820, 0x8b820c20 -> Mnemonic.ADD;
                case 0xf100041f -> Mnemonic.CMP;
                case 0x90000000 -> Mnemonic.ADRP;
                case 0xf9400420, 0xb94007e0, 0xf8408420 -> Mnemonic.LDR;
                case 0xf9000420, 0xf81f8c20 -> Mnemonic.STR;
                case 0xc89ffc20 -> Mnemonic.STLR;
                case 0xaa0103e0, 0x2a1f03e0 -> Mnemonic.MOV;
                case 0xd503233f -> Mnemonic.PACIASP;
                case 0xd50323bf -> Mnemonic.AUTIASP;
                case 0xd43fffe0 -> Mnemonic.BRK;
                case 0xf9800800 -> Mnemonic.PRFM;
                case 0xc85f7c20 -> Mnemonic.LDXR;
                case 0xc8027c83 -> Mnemonic.STXR;
                case 0xd5033bbf -> Mnemonic.DMB;
                case 0xa9400440, 0xa8c10440 -> Mnemonic.LDP;
                case 0xea29011f -> Mnemonic.BICS;
                case 0x2a080128 -> Mnemonic.ORR;
                case 0xc80afe68 -> Mnemonic.STLXR;
                case 0x92407c22 -> Mnemonic.AND;
                case 0xc8dffd53, 0x88dfffe3, 0xc8dffc3f, 0x88dfffff -> Mnemonic.LDAR;
                default -> Mnemonic.OTHER;
            };
            return new Step.Decoded(new Instruction(pc, mnemonic, List.of()));
        }

        @Override public CloseResult close() {
            if (Thread.currentThread() != owner) return new CloseResult.Failed(Failure.THREAD_VIOLATION);
            closed = true;
            return new CloseResult.Closed();
        }
    }
}
