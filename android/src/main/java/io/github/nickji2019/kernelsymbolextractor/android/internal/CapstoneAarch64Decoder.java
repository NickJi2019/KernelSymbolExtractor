package io.github.nickji2019.kernelsymbolextractor.android.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import java.util.ArrayList;
import java.util.List;

/** Android-only implementation of the internal, same-version decoder boundary. */
final class CapstoneAarch64Decoder implements Aarch64Decoder {
    private static final boolean LIBRARY_LOADED;
    static {
        boolean loaded;
        try {
            System.loadLibrary("kernel_symbol_extractor_decoder");
            loaded = true;
        } catch (LinkageError | SecurityException failure) {
            loaded = false;
        }
        LIBRARY_LOADED = loaded;
    }

    private final Thread owner;
    private long nativePointer;

    private CapstoneAarch64Decoder(long nativePointer) {
        owner = Thread.currentThread();
        this.nativePointer = nativePointer;
    }

    static OpenResult open() {
        return openForTest(0);
    }

    // Fault stages exercise native partial-open cleanup; production always passes zero.
    static OpenResult openForTest(int faultStage) {
        if (!LIBRARY_LOADED) return new OpenResult.Failed(Failure.NATIVE_UNAVAILABLE);
        try {
            long[] opened = nativeOpen(faultStage);
            if (opened == null || opened.length != 2) return new OpenResult.Failed(Failure.ALLOCATION_FAILED);
            if (opened[0] == 0 && opened[1] != 0) {
                try {
                    return new OpenResult.Ready(new CapstoneAarch64Decoder(opened[1]));
                } catch (OutOfMemoryError failure) {
                    nativeClose(opened[1]);
                    return new OpenResult.Failed(Failure.ALLOCATION_FAILED);
                }
            }
            return new OpenResult.Failed(switch ((int) opened[0]) {
                case -1 -> Failure.VERSION_MISMATCH;
                case -2 -> Failure.OPEN_FAILED;
                case -3 -> Failure.OPTION_FAILED;
                case -4 -> Failure.ALLOCATION_FAILED;
                default -> Failure.OPEN_FAILED;
            });
        } catch (LinkageError failure) {
            return new OpenResult.Failed(Failure.NATIVE_UNAVAILABLE);
        } catch (OutOfMemoryError failure) {
            return new OpenResult.Failed(Failure.ALLOCATION_FAILED);
        }
    }

    @Override public Step decodeOne(int encodedWordLe, long pcBits) {
        return decodeWithFault(encodedWordLe, pcBits, 0);
    }

    // The test path injects a JNI exception without transferring handle ownership.
    Step decodeForTest(int encodedWordLe, long pcBits, int faultStage) {
        return decodeWithFault(encodedWordLe, pcBits, faultStage);
    }

    private Step decodeWithFault(int encodedWordLe, long pcBits, int faultStage) {
        if (Thread.currentThread() != owner) return new Step.Failed(Failure.THREAD_VIOLATION);
        if (nativePointer == 0) return new Step.Failed(Failure.CLOSED);
        if ((pcBits & 3L) != 0) return new Step.Failed(Failure.INVALID_PC);
        if (Thread.currentThread().isInterrupted()) return new Step.Failed(Failure.DECODE_FAILED);
        try {
            long[] wire = nativeDecode(nativePointer, encodedWordLe, pcBits, faultStage);
            return decodeWire(wire, encodedWordLe, pcBits);
        } catch (AddressOverflow failure) {
            return new Step.Failed(Failure.ADDRESS_OVERFLOW);
        } catch (RuntimeException | LinkageError | OutOfMemoryError failure) {
            return new Step.Failed(Failure.DECODE_FAILED);
        }
    }

    // Package-private to let JVM tests exercise malformed JNI payloads without loading the DSO.
    static Step decodeWire(long[] wire, int encodedWordLe, long pcBits) {
        if (wire == null || wire.length != 83) return new Step.Failed(Failure.DECODE_FAILED);
        if (wire[0] == 1) return new Step.Undecoded();
        if (wire[0] != 0 || wire[1] < 0 || wire[1] > 26 || wire[2] < 0 || wire[2] > 8)
            return new Step.Failed(Failure.DECODE_FAILED);
        try {
            Mnemonic mnemonic = mnemonic((int) wire[1]);
            if (!validShape(mnemonic, wire, (int) wire[2]) ||
                    wire[1] >= 24 && !validMoveWide(wire, encodedWordLe, (int) wire[1]))
                return new Step.Failed(Failure.DECODE_FAILED);
            List<Operand> operands = new ArrayList<>((int) wire[2]);
            for (int index = 0; index < wire[2]; index++)
                operands.add(toOperand(wire, 3 + index * 10, encodedWordLe, pcBits, mnemonic));
            return new Step.Decoded(new Instruction(pcBits, mnemonic, operands));
        } catch (AddressOverflow failure) {
            return new Step.Failed(Failure.ADDRESS_OVERFLOW);
        } catch (RuntimeException | LinkageError | OutOfMemoryError failure) {
            return new Step.Failed(Failure.DECODE_FAILED);
        }
    }

    private static boolean validMoveWide(long[] wire, int word, int wireId) {
        if (wire[2] != 2) return false;
        long bits = Integer.toUnsignedLong(word);
        if ((bits & 0x1f800000L) != 0x12800000L) return false;
        int sf = (int) ((bits >>> 31) & 1L);
        int opc = (int) ((bits >>> 29) & 3L);
        int hw = (int) ((bits >>> 21) & 3L);
        int expectedId = opc == 2 ? 24 : opc == 0 ? 25 : opc == 3 ? 26 : 0;
        if (expectedId != wireId || sf == 0 && hw >= 2) return false;
        long encodedRd = (bits & 31L) | (sf == 1 ? 32L : 0L) | ((bits & 31L) == 31 ? 128L : 0L);
        int first = 3;
        int second = 13;
        return wire[first] == 1 && wire[first + 1] == encodedRd && wire[first + 2] == 0 &&
                wire[first + 3] == 0 && wire[first + 4] == 0 && wire[second] == 6 &&
                wire[second + 1] == ((bits >>> 5) & 0xffffL) && wire[second + 2] == hw * 16L &&
                wire[second + 3] == 0 && wire[second + 4] == 0 && wire[second + 5] == 0 &&
                wire[second + 6] == 0 && wire[second + 7] == 0 && wire[second + 8] == 0 &&
                wire[second + 9] == 0;
    }

    private static boolean validShape(Mnemonic mnemonic, long[] wire, int count) {
        if (mnemonic == Mnemonic.MOVZ || mnemonic == Mnemonic.MOVN || mnemonic == Mnemonic.MOVK)
            return count == 2 && wire[3] == 1 && wire[13] == 6;
        int[] expected = switch (mnemonic) {
            case B, B_COND -> new int[]{3};
            case CBZ, CBNZ -> new int[]{1, 3};
            case TBZ, TBNZ -> new int[]{1, 2, 3};
            case BR, BLR, RET -> new int[]{1};
            case CASA -> new int[]{1, 1, 4};
            case STSET, STCLR -> new int[]{1, 4};
            default -> null;
        };
        if (expected == null) return true;
        if (count != expected.length) return false;
        for (int index = 0; index < expected.length; index++)
            if (wire[3 + index * 10] != expected[index]) return false;
        return true;
    }

    @Override public CloseResult close() {
        if (Thread.currentThread() != owner) return new CloseResult.Failed(Failure.THREAD_VIOLATION);
        if (nativePointer == 0) return new CloseResult.Closed();
        long pointer = nativePointer;
        nativePointer = 0;
        try {
            return nativeClose(pointer) == 0 ? new CloseResult.Closed()
                    : new CloseResult.Failed(Failure.CLEANUP_FAILED);
        } catch (LinkageError failure) {
            return new CloseResult.Failed(Failure.CLEANUP_FAILED);
        }
    }

    private static Operand toOperand(long[] wire, int start, int word, long pc, Mnemonic mnemonic) {
        return switch ((int) wire[start]) {
            case 1 -> register(wire[start + 1], wire[start + 2], wire[start + 3], wire[start + 4]);
            case 2 -> new Immediate(wire[start + 1]);
            case 3 -> new PcTarget(target(word, pc, mnemonic));
            case 4 -> {
                Register base = register(wire[start + 1], 0, 0, 0);
                Register index = wire[start + 2] < 0 ? null : register(
                        wire[start + 2], wire[start + 6], wire[start + 7], wire[start + 8]);
                int addressing = Math.toIntExact(wire[start + 4]);
                if (addressing < 0 || addressing >= Addressing.values().length)
                    throw new IllegalArgumentException("addressing");
                yield new Memory(base, index, wire[start + 3], Addressing.values()[addressing],
                        wire[start + 5] == 1);
            }
            case 5 -> new SystemRegister(wire[start + 1] == 1
                    ? SystemRegisterName.SP_EL0 : SystemRegisterName.OTHER);
            case 6 -> new MoveWideImmediate(Math.toIntExact(wire[start + 1]),
                    Math.toIntExact(wire[start + 2]));
            default -> throw new IllegalArgumentException("operand");
        };
    }

    private static Register register(long encoded, long shiftKind, long shiftAmount,
                                     long extendKind) {
        if (encoded < 0 || encoded > 191 || shiftKind < 0 || shiftKind >= ShiftKind.values().length ||
                extendKind < 0 || extendKind >= ExtendKind.values().length)
            throw new IllegalArgumentException("register");
        int bits = (int) encoded;
        Role role = (bits & 128) != 0 ? Role.ZERO : (bits & 64) != 0 ? Role.STACK_POINTER
                : Role.GENERAL;
        return new Register(bits & 31, (bits & 32) != 0 ? Width.X64 : Width.W32, role,
                new Shift(ShiftKind.values()[(int) shiftKind], extendKind == 0
                        ? Math.toIntExact(shiftAmount) : 0),
                new Extend(ExtendKind.values()[(int) extendKind], extendKind != 0
                        ? Math.toIntExact(shiftAmount) : 0));
    }

    private static long target(int word, long pc, Mnemonic mnemonic) {
        long base;
        long offset;
        if (mnemonic == Mnemonic.BL) {
            base = pc;
            offset = (word << 6 >> 6) * 4L;
        } else if (mnemonic == Mnemonic.B) {
            base = pc;
            offset = signExtend(word & 0x03ff_ffff, 26) * 4L;
        } else if (mnemonic == Mnemonic.B_COND) {
            base = pc;
            offset = signExtend((word >>> 5) & 0x7ffff, 19) * 4L;
        } else if (mnemonic == Mnemonic.CBZ || mnemonic == Mnemonic.CBNZ) {
            base = pc;
            offset = signExtend((word >>> 5) & 0x7ffff, 19) * 4L;
        } else if (mnemonic == Mnemonic.TBZ || mnemonic == Mnemonic.TBNZ) {
            base = pc;
            offset = signExtend((word >>> 5) & 0x3fff, 14) * 4L;
        } else if (mnemonic == Mnemonic.ADRP) {
            base = pc & ~4095L;
            int imm21 = ((word >>> 5) & 0x7ffff) << 2 | ((word >>> 29) & 3);
            offset = ((long) (imm21 << 11 >> 11)) << 12;
        } else {
            throw new IllegalArgumentException("pc target");
        }
        long result = base + offset;
        if (offset >= 0 ? Long.compareUnsigned(result, base) < 0
                : Long.compareUnsigned(result, base) > 0) throw new AddressOverflow();
        return result;
    }

    private static Mnemonic mnemonic(int wireId) {
        return switch (wireId) {
            case 0 -> Mnemonic.OTHER;
            case 1 -> Mnemonic.MRS;
            case 2 -> Mnemonic.BL;
            case 3 -> Mnemonic.STP;
            case 4 -> Mnemonic.SUB;
            case 5 -> Mnemonic.ADD;
            case 6 -> Mnemonic.CMP;
            case 7 -> Mnemonic.ADRP;
            case 8 -> Mnemonic.LDR;
            case 9 -> Mnemonic.STR;
            case 10 -> Mnemonic.STLR;
            case 11 -> Mnemonic.MOV;
            case 12 -> Mnemonic.B;
            case 13 -> Mnemonic.B_COND;
            case 14 -> Mnemonic.CBZ;
            case 15 -> Mnemonic.CBNZ;
            case 16 -> Mnemonic.TBZ;
            case 17 -> Mnemonic.TBNZ;
            case 18 -> Mnemonic.BR;
            case 19 -> Mnemonic.BLR;
            case 20 -> Mnemonic.RET;
            case 21 -> Mnemonic.CASA;
            case 22 -> Mnemonic.STSET;
            case 23 -> Mnemonic.STCLR;
            case 24 -> Mnemonic.MOVZ;
            case 25 -> Mnemonic.MOVN;
            case 26 -> Mnemonic.MOVK;
            default -> throw new IllegalArgumentException("mnemonic");
        };
    }

    private static long signExtend(int value, int bits) {
        int shift = Integer.SIZE - bits;
        return (long) (value << shift) >> shift;
    }

    private static final class AddressOverflow extends RuntimeException {}

    private static native long[] nativeOpen(int faultStage);
    private static native long[] nativeDecode(long pointer, int encodedWordLe, long pcBits,
                                              int faultStage);
    private static native int nativeClose(long pointer);
}
