package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;
import java.util.Optional;

/** Platform-independent fields that the bundled AArch64 decoder can prove. */
public record Aarch64Instruction(UInt64 pc, Mnemonic mnemonic, List<Operand> operands) {
    public Aarch64Instruction {
        ModelSupport.require(pc, "pc");
        ModelSupport.require(mnemonic, "mnemonic");
        operands = ModelSupport.copyList(operands, "operands");
        if ((pc.toBits() & 3) != 0)
            throw invalid("pc");
    }

    public enum Mnemonic {
        MRS, BL, STP, SUB, ADD, CMP, ADRP, LDR, STR, STLR, MOV,
        B, B_COND, CBZ, CBNZ, TBZ, TBNZ, BR, BLR, RET, CASA, STSET, STCLR, MOVZ, MOVN, MOVK,
        PACIASP, AUTIASP, BRK, PRFM, LDXR, STXR, DMB, LDP, BICS, ORR, STLXR, LDRSW, AND, BTI,
        LDAR
    }
    public enum Width { W32, X64 }
    public enum Role { GENERAL, STACK_POINTER, ZERO }
    public enum ShiftKind { NONE, LSL, LSR, ASR, ROR }
    public enum ExtendKind { NONE, UXTB, UXTH, UXTW, UXTX, SXTB, SXTH, SXTW, SXTX }
    public enum Addressing { OFFSET, PRE_INDEX, POST_INDEX }
    public enum SystemRegisterName { SP_EL0, OTHER }

    public record Shift(ShiftKind kind, int amount) {
        public Shift {
            ModelSupport.require(kind, "kind");
            if (amount < 0 || amount > 63 || (kind == ShiftKind.NONE && amount != 0))
                throw invalid("shift");
        }
        public static Shift none() { return new Shift(ShiftKind.NONE, 0); }
    }

    public record Extend(ExtendKind kind, int amount) {
        public Extend {
            ModelSupport.require(kind, "kind");
            if (amount < 0 || amount > 63 || (kind == ExtendKind.NONE && amount != 0))
                throw invalid("extend");
        }
        public static Extend none() { return new Extend(ExtendKind.NONE, 0); }
    }

    public sealed interface Operand permits Register, Immediate, PcTarget, Memory, SystemRegister, MoveWideImmediate {}

    public record Register(int number, Width width, Role role, Shift shift, Extend extend)
            implements Operand {
        public Register {
            ModelSupport.require(width, "width");
            ModelSupport.require(role, "role");
            ModelSupport.require(shift, "shift");
            ModelSupport.require(extend, "extend");
            if (number < 0 || number > 31 || (role == Role.GENERAL && number == 31)
                    || (role != Role.GENERAL && number != 31)
                    || (shift.kind() != ShiftKind.NONE && extend.kind() != ExtendKind.NONE))
                throw invalid("register");
        }
    }

    public record Immediate(long value) implements Operand {}
    public record MoveWideImmediate(int imm16, int shift) implements Operand {
        public MoveWideImmediate {
            if (imm16 < 0 || imm16 > 65535 || shift < 0 || shift > 48 || (shift & 15) != 0)
                throw invalid("moveWideImmediate");
        }
    }
    public record PcTarget(UInt64 address) implements Operand {
        public PcTarget { ModelSupport.require(address, "address"); }
    }
    public record Memory(Register base, Optional<Register> index, long displacement,
            Addressing addressing, boolean writeback) implements Operand {
        public Memory {
            ModelSupport.require(base, "base");
            ModelSupport.require(index, "index");
            ModelSupport.require(addressing, "addressing");
            if ((addressing == Addressing.OFFSET) == writeback)
                throw invalid("writeback");
        }
    }
    public record SystemRegister(SystemRegisterName name) implements Operand {
        public SystemRegister { ModelSupport.require(name, "name"); }
    }

    private static ModelConstructionException invalid(String field) {
        return new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
