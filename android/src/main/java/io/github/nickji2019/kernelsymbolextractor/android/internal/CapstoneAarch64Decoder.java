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
            if (wire == null || wire.length != 83) return new Step.Failed(Failure.DECODE_FAILED);
            if (wire[0] == 1) return new Step.Undecoded();
            if (wire[0] != 0 || wire[1] < 0 || wire[1] >= Mnemonic.values().length ||
                    wire[2] < 0 || wire[2] > 8) return new Step.Failed(Failure.DECODE_FAILED);
            Mnemonic mnemonic = wire[1] == 0 ? Mnemonic.OTHER
                    : Mnemonic.values()[(int) wire[1] - 1];
            List<Operand> operands = new ArrayList<>((int) wire[2]);
            for (int index = 0; index < wire[2]; index++) {
                int start = 3 + index * 10;
                operands.add(toOperand(wire, start, encodedWordLe, pcBits, mnemonic));
            }
            if (mnemonic == Mnemonic.OTHER && !operands.isEmpty())
                return new Step.Failed(Failure.DECODE_FAILED);
            return new Step.Decoded(new Instruction(pcBits, mnemonic, operands));
        } catch (AddressOverflow failure) {
            return new Step.Failed(Failure.ADDRESS_OVERFLOW);
        } catch (RuntimeException | LinkageError | OutOfMemoryError failure) {
            return new Step.Failed(Failure.DECODE_FAILED);
        }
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

    private static final class AddressOverflow extends RuntimeException {}

    private static native long[] nativeOpen(int faultStage);
    private static native long[] nativeDecode(long pointer, int encodedWordLe, long pcBits,
                                              int faultStage);
    private static native int nativeClose(long pointer);
}
