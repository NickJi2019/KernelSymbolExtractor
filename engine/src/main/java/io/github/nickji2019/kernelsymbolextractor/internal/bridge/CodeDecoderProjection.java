package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import java.util.ArrayList;
import java.util.Optional;

/** Exact same-version translation from decoder DTOs into public Java values. */
@InternalEngineApi
public final class CodeDecoderProjection {
    private CodeDecoderProjection() {}

    public static CodeWordRecord project(int word, long pc, long imageOffset,
            Aarch64Decoder.Step step) {
        CodeWordRecord.Decode decoded;
        if (step instanceof Aarch64Decoder.Step.Decoded result) {
            Aarch64Decoder.Instruction instruction = result.instruction();
            if (instruction.pcBits() != pc || instruction.byteLength() != 4)
                throw new IllegalArgumentException("decoder PC");
            decoded = instruction.mnemonic() == Aarch64Decoder.Mnemonic.OTHER
                    ? new CodeWordRecord.Decode.Other()
                    : new CodeWordRecord.Decode.Recognized(instruction(instruction));
        } else if (step instanceof Aarch64Decoder.Step.Undecoded) {
            decoded = new CodeWordRecord.Decode.Undecoded();
        } else throw new IllegalArgumentException("decoder failure");
        return new CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(imageOffset), word, decoded);
    }

    private static Aarch64Instruction instruction(Aarch64Decoder.Instruction source) {
        ArrayList<Aarch64Instruction.Operand> operands = new ArrayList<>();
        for (Aarch64Decoder.Operand operand : source.operands()) operands.add(operand(operand));
        return new Aarch64Instruction(UInt64.fromBits(source.pcBits()),
                Aarch64Instruction.Mnemonic.valueOf(source.mnemonic().name()), operands);
    }

    private static Aarch64Instruction.Operand operand(Aarch64Decoder.Operand source) {
        if (source instanceof Aarch64Decoder.Register register) return register(register);
        if (source instanceof Aarch64Decoder.Immediate immediate)
            return new Aarch64Instruction.Immediate(immediate.value());
        if (source instanceof Aarch64Decoder.MoveWideImmediate immediate)
            return new Aarch64Instruction.MoveWideImmediate(immediate.imm16(), immediate.shift());
        if (source instanceof Aarch64Decoder.PcTarget target)
            return new Aarch64Instruction.PcTarget(UInt64.fromBits(target.addressBits()));
        if (source instanceof Aarch64Decoder.Memory memory)
            return new Aarch64Instruction.Memory(register(memory.base()),
                    Optional.ofNullable(memory.index()).map(CodeDecoderProjection::register),
                    memory.displacement(),
                    Aarch64Instruction.Addressing.valueOf(memory.addressing().name()),
                    memory.writeback());
        if (source instanceof Aarch64Decoder.SystemRegister system)
            return new Aarch64Instruction.SystemRegister(
                    Aarch64Instruction.SystemRegisterName.valueOf(system.name().name()));
        throw new IllegalArgumentException("decoder operand");
    }

    private static Aarch64Instruction.Register register(Aarch64Decoder.Register source) {
        return new Aarch64Instruction.Register(source.number(),
                Aarch64Instruction.Width.valueOf(source.width().name()),
                Aarch64Instruction.Role.valueOf(source.role().name()),
                new Aarch64Instruction.Shift(
                        Aarch64Instruction.ShiftKind.valueOf(source.shift().kind().name()),
                        source.shift().amount()),
                new Aarch64Instruction.Extend(
                        Aarch64Instruction.ExtendKind.valueOf(source.extend().kind().name()),
                        source.extend().amount()));
    }
}
