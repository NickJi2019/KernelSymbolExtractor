package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import java.util.List;
import java.util.Objects;

/** Same-version Android adapter boundary. This is not a consumer API. */
@InternalEngineApi
public interface Aarch64Decoder {
    Step decodeOne(int encodedWordLe, long pcBits);
    CloseResult close();

    @FunctionalInterface
    interface Factory {
        OpenResult open();
    }

    enum Failure {
        NATIVE_UNAVAILABLE, VERSION_MISMATCH, OPEN_FAILED, OPTION_FAILED,
        ALLOCATION_FAILED, INVALID_PC, ADDRESS_OVERFLOW, DECODE_FAILED,
        THREAD_VIOLATION, CLOSED, CLEANUP_FAILED
    }

    sealed interface OpenResult permits OpenResult.Ready, OpenResult.Failed {
        record Ready(Aarch64Decoder decoder) implements OpenResult {
            public Ready { Objects.requireNonNull(decoder); }
        }
        record Failed(Failure failure) implements OpenResult {
            public Failed { Objects.requireNonNull(failure); }
        }
    }

    sealed interface Step permits Step.Decoded, Step.Undecoded, Step.Failed {
        record Decoded(Instruction instruction) implements Step {
            public Decoded { Objects.requireNonNull(instruction); }
        }
        record Undecoded() implements Step {}
        record Failed(Failure failure) implements Step {
            public Failed { Objects.requireNonNull(failure); }
        }
    }

    sealed interface CloseResult permits CloseResult.Closed, CloseResult.Failed {
        record Closed() implements CloseResult {}
        record Failed(Failure failure) implements CloseResult {
            public Failed { Objects.requireNonNull(failure); }
        }
    }

    enum Mnemonic {
        MRS, BL, STP, SUB, ADD, CMP, ADRP, LDR, STR, STLR, MOV,
        B, B_COND, CBZ, CBNZ, TBZ, TBNZ, BR, BLR, RET, CASA, STSET, STCLR, OTHER, MOVZ, MOVN, MOVK,
        PACIASP, AUTIASP, BRK, PRFM, LDXR, STXR, DMB, LDP, BICS, ORR, STLXR, LDRSW, AND, BTI,
        LDAR
    }
    enum Width { W32, X64 }
    enum Role { GENERAL, STACK_POINTER, ZERO }
    enum ShiftKind { NONE, LSL, LSR, ASR, ROR }
    enum ExtendKind { NONE, UXTB, UXTH, UXTW, UXTX, SXTB, SXTH, SXTW, SXTX }
    enum Addressing { OFFSET, PRE_INDEX, POST_INDEX }
    enum SystemRegisterName { SP_EL0, OTHER }

    record Shift(ShiftKind kind, int amount) {
        public Shift {
            Objects.requireNonNull(kind);
            if (amount < 0 || amount > 63 || (kind == ShiftKind.NONE && amount != 0))
                throw new IllegalArgumentException("shift");
        }
        public static Shift none() { return new Shift(ShiftKind.NONE, 0); }
    }

    record Extend(ExtendKind kind, int amount) {
        public Extend {
            Objects.requireNonNull(kind);
            if (amount < 0 || amount > 63 || (kind == ExtendKind.NONE && amount != 0))
                throw new IllegalArgumentException("extend");
        }
        public static Extend none() { return new Extend(ExtendKind.NONE, 0); }
    }

    sealed interface Operand permits Register, Immediate, PcTarget, Memory, SystemRegister, MoveWideImmediate {}

    record Register(int number, Width width, Role role, Shift shift, Extend extend) implements Operand {
        public Register {
            Objects.requireNonNull(width);
            Objects.requireNonNull(role);
            Objects.requireNonNull(shift);
            Objects.requireNonNull(extend);
            if (number < 0 || number > 31 || (role == Role.GENERAL && number == 31) ||
                    (role != Role.GENERAL && number != 31) ||
                    (shift.kind() != ShiftKind.NONE && extend.kind() != ExtendKind.NONE))
                throw new IllegalArgumentException("register");
        }
        public static Register plain(int number, Width width, Role role) {
            return new Register(number, width, role, Shift.none(), Extend.none());
        }
    }

    record Immediate(long value) implements Operand {}
    record MoveWideImmediate(int imm16, int shift) implements Operand {
        public MoveWideImmediate {
            if (imm16 < 0 || imm16 > 65535 || shift < 0 || shift > 48 || (shift & 15) != 0)
                throw new IllegalArgumentException("moveWideImmediate");
        }
    }
    record PcTarget(long addressBits) implements Operand {}
    record Memory(Register base, Register index, long displacement, Addressing addressing,
                  boolean writeback) implements Operand {
        public Memory {
            Objects.requireNonNull(base);
            Objects.requireNonNull(addressing);
            if ((addressing == Addressing.OFFSET) == writeback)
                throw new IllegalArgumentException("writeback");
        }
    }
    record SystemRegister(SystemRegisterName name) implements Operand {
        public SystemRegister { Objects.requireNonNull(name); }
    }

    record Instruction(long pcBits, Mnemonic mnemonic, List<Operand> operands) {
        public Instruction {
            Objects.requireNonNull(mnemonic);
            operands = List.copyOf(operands);
            if ((pcBits & 3L) != 0 || (mnemonic == Mnemonic.OTHER && !operands.isEmpty()))
                throw new IllegalArgumentException("instruction");
        }
        public int byteLength() { return 4; }
    }
}
