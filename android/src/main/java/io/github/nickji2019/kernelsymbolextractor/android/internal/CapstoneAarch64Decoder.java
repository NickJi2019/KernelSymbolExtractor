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
        if (wire[0] != 0 || wire[1] < 0 || wire[1] > 41 || wire[2] < 0 || wire[2] > 8)
            return new Step.Failed(Failure.DECODE_FAILED);
        try {
            long rawBits = Integer.toUnsignedLong(encodedWordLe);
            if ((rawBits & 0xfc00_0000L) == 0x9400_0000L && wire[1] != 2)
                return new Step.Failed(Failure.DECODE_FAILED);
            if (rawBits == 0xd503245fL && wire[1] != 40)
                return new Step.Failed(Failure.DECODE_FAILED);
            long ldarClass = rawBits & 0xffff_fc00L;
            if ((ldarClass == 0x88df_fc00L || ldarClass == 0xc8df_fc00L) && wire[1] != 41)
                return new Step.Failed(Failure.DECODE_FAILED);
            Mnemonic mnemonic = mnemonic((int) wire[1]);
            if (mnemonic == Mnemonic.BL && !validBlDetail(wire, encodedWordLe, pcBits) ||
                    !validShape(mnemonic, wire, (int) wire[2]) ||
                    (wire[1] >= 24 && wire[1] <= 26 &&
                            !validMoveWide(wire, encodedWordLe, (int) wire[1])) ||
                    (wire[1] >= 27 && !validG1(wire, encodedWordLe, (int) wire[1])))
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

    private static boolean validBlDetail(long[] wire, int word, long pc) {
        long bits = Integer.toUnsignedLong(word);
        return (bits & 0xfc00_0000L) == 0x9400_0000L && wire[2] == 1 && wire[3] == 3 &&
                wire[4] == target(word, pc, Mnemonic.BL) && allZero(wire, 5, wire.length);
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

    private static boolean validG1(long[] wire, int word, int wireId) {
        long bits = Integer.toUnsignedLong(word);
        return switch (wireId) {
            case 27 -> bits == 0xd503233fL && wire[2] == 0 && allZero(wire, 3, wire.length);
            case 28 -> bits == 0xd50323bfL && wire[2] == 0 && allZero(wire, 3, wire.length);
            case 29 -> (bits & 0xffe0001fL) == 0xd4200000L && wire[2] == 1 &&
                    immediate(wire, 3, (bits >>> 5) & 0xffffL) && allZero(wire, 13, wire.length);
            case 30 -> (bits & 0xffc00000L) == 0xf9800000L && wire[2] == 2 &&
                    immediate(wire, 3, bits & 31L) && memory(wire, 13,
                            xBase((int) ((bits >>> 5) & 31L)), -1,
                            ((bits >>> 10) & 0xfffL) * 8L, 0, false) &&
                    allZero(wire, 23, wire.length);
            case 31 -> validLdxr(wire, bits);
            case 32 -> validStxr(wire, bits);
            case 33 -> (bits & 0xfffff0ffL) == 0xd50330bfL && wire[2] == 1 &&
                    immediate(wire, 3, (bits >>> 8) & 15L) && allZero(wire, 13, wire.length);
            case 34 -> validLdp(wire, bits);
            case 35 -> logicalShifted(wire, bits, 0xea200000L, true);
            case 36 -> logicalShifted(wire, bits, 0x2a000000L, false);
            case 37 -> (bits & 0xffe0fc00L) == 0xc800fc00L && wire[2] == 3 &&
                    register(wire, 3, wValue((int) ((bits >>> 16) & 31L))) &&
                    register(wire, 13, xValue((int) (bits & 31L))) &&
                    memory(wire, 23, xBase((int) ((bits >>> 5) & 31L)), -1,
                            0, 0, false) && allZero(wire, 33, wire.length);
            case 38 -> (bits & 0xffc00000L) == 0xb9800000L && wire[2] == 2 &&
                    register(wire, 3, xValue((int) (bits & 31L))) &&
                    memory(wire, 13, xBase((int) ((bits >>> 5) & 31L)), -1,
                            ((bits >>> 10) & 0xfffL) * 4L, 0, false) &&
                    allZero(wire, 23, wire.length);
            case 39 -> (bits & 0xfffffc00L) == 0x92407c00L &&
                    (bits & 31L) != 31L && ((bits >>> 5) & 31L) != 31L && wire[2] == 3 &&
                    register(wire, 3, xValue((int) (bits & 31L))) &&
                    register(wire, 13, xValue((int) ((bits >>> 5) & 31L))) &&
                    immediate(wire, 23, 0xffff_ffffL) && allZero(wire, 33, wire.length);
            case 40 -> bits == 0xd503245fL && wire[2] == 0 && allZero(wire, 3, wire.length);
            case 41 -> validLdar(wire, bits);
            default -> false;
        };
    }

    private static boolean validLdar(long[] wire, long bits) {
        long instructionClass = bits & 0xffff_fc00L;
        boolean w32 = instructionClass == 0x88df_fc00L;
        if (!w32 && instructionClass != 0xc8df_fc00L) return false;
        int destination = (int) (bits & 31L);
        return wire[2] == 2 && register(wire, 3,
                w32 ? wValue(destination) : xValue(destination)) &&
                memory(wire, 13, xBase((int) ((bits >>> 5) & 31L)), -1,
                        0, 0, false) && allZero(wire, 23, wire.length);
    }

    private static boolean validLdxr(long[] wire, long bits) {
        long instructionClass = bits & 0xfffffc00L;
        boolean w32 = instructionClass == 0x885f7c00L;
        if (!w32 && instructionClass != 0xc85f7c00L) return false;
        int destination = (int) (bits & 31L);
        return wire[2] == 2 && register(wire, 3,
                w32 ? wValue(destination) : xValue(destination)) &&
                memory(wire, 13, xBase((int) ((bits >>> 5) & 31L)), -1,
                        0, 0, false) && allZero(wire, 23, wire.length);
    }

    private static boolean validStxr(long[] wire, long bits) {
        long instructionClass = bits & 0xffe0fc00L;
        boolean w32 = instructionClass == 0x88007c00L;
        if (!w32 && instructionClass != 0xc8007c00L) return false;
        int value = (int) (bits & 31L);
        return wire[2] == 3 &&
                register(wire, 3, wValue((int) ((bits >>> 16) & 31L))) &&
                register(wire, 13, w32 ? wValue(value) : xValue(value)) &&
                memory(wire, 23, xBase((int) ((bits >>> 5) & 31L)), -1,
                        0, 0, false) && allZero(wire, 33, wire.length);
    }

    private static boolean logicalShifted(long[] wire, long bits, long expectedClass,
            boolean x64) {
        boolean shiftedXOrr = !x64 && (bits & 0xffe0fc00L) == 0xaa008000L;
        if ((bits & 0xffe0fc00L) != (shiftedXOrr ? 0xaa008000L : expectedClass) ||
                wire[2] != 3) return false;
        int destination = (int) (bits & 31L);
        int left = (int) ((bits >>> 5) & 31L);
        int right = (int) ((bits >>> 16) & 31L);
        if (!x64 && left == 31) return false;
        boolean useXRegisters = x64 || shiftedXOrr;
        return register(wire, 3, useXRegisters ? xValue(destination) : wValue(destination)) &&
                register(wire, 13, useXRegisters ? xValue(left) : wValue(left)) &&
                (shiftedXOrr ? shiftedRegister(wire, 23, xValue(right), 1, 32) :
                        register(wire, 23, useXRegisters ? xValue(right) : wValue(right))) &&
                allZero(wire, 33, wire.length);
    }

    private static boolean validLdp(long[] wire, long bits) {
        boolean offset = (bits & 0xffc00000L) == 0xa9400000L;
        boolean postIndex = (bits & 0xffc00000L) == 0xa8c00000L;
        if ((!offset && !postIndex) || wire[2] != 3) return false;
        long imm7 = (bits >>> 15) & 0x7fL;
        if ((imm7 & 0x40L) != 0) imm7 -= 0x80L;
        return register(wire, 3, xValue((int) (bits & 31L))) &&
                register(wire, 13, xValue((int) ((bits >>> 10) & 31L))) &&
                memory(wire, 23, xBase((int) ((bits >>> 5) & 31L)), -1,
                        imm7 * 8L, postIndex ? 2 : 0, postIndex) &&
                allZero(wire, 33, wire.length);
    }

    private static boolean register(long[] wire, int start, long encoded) {
        return wire[start] == 1 && wire[start + 1] == encoded &&
                allZero(wire, start + 2, start + 10);
    }

    private static boolean shiftedRegister(long[] wire, int start, long encoded, int shift,
            int amount) {
        return wire[start] == 1 && wire[start + 1] == encoded &&
                wire[start + 2] == shift && wire[start + 3] == amount &&
                allZero(wire, start + 4, start + 10);
    }

    private static boolean immediate(long[] wire, int start, long value) {
        return wire[start] == 2 && wire[start + 1] == value &&
                allZero(wire, start + 2, start + 10);
    }

    private static boolean memory(long[] wire, int start, long base, long index,
            long displacement, int addressing, boolean writeback) {
        return wire[start] == 4 && wire[start + 1] == base && wire[start + 2] == index &&
                wire[start + 3] == displacement && wire[start + 4] == addressing &&
                wire[start + 5] == (writeback ? 1 : 0) &&
                allZero(wire, start + 6, start + 10);
    }

    private static boolean allZero(long[] wire, int start, int end) {
        for (int index = start; index < end; index++) if (wire[index] != 0) return false;
        return true;
    }

    private static long xValue(int number) { return number | 32L | (number == 31 ? 128L : 0L); }
    private static long wValue(int number) { return number | (number == 31 ? 128L : 0L); }
    private static long xBase(int number) { return number | 32L | (number == 31 ? 64L : 0L); }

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
            case PACIASP, AUTIASP, BTI -> new int[]{};
            case BRK, DMB -> new int[]{2};
            case PRFM -> new int[]{2, 4};
            case LDXR -> new int[]{1, 4};
            case STXR -> new int[]{1, 1, 4};
            case LDP -> new int[]{1, 1, 4};
            case BICS, ORR -> new int[]{1, 1, 1};
            case STLXR -> new int[]{1, 1, 4};
            case LDRSW -> new int[]{1, 4};
            case AND -> new int[]{1, 1, 2};
            case LDAR -> new int[]{1, 4};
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
            case 27 -> Mnemonic.PACIASP;
            case 28 -> Mnemonic.AUTIASP;
            case 29 -> Mnemonic.BRK;
            case 30 -> Mnemonic.PRFM;
            case 31 -> Mnemonic.LDXR;
            case 32 -> Mnemonic.STXR;
            case 33 -> Mnemonic.DMB;
            case 34 -> Mnemonic.LDP;
            case 35 -> Mnemonic.BICS;
            case 36 -> Mnemonic.ORR;
            case 37 -> Mnemonic.STLXR;
            case 38 -> Mnemonic.LDRSW;
            case 39 -> Mnemonic.AND;
            case 40 -> Mnemonic.BTI;
            case 41 -> Mnemonic.LDAR;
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
