package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.api.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection
import java.util.Optional
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class CodeInstructionEffectsTest {
    @Test fun addAndSubAcceptOnlyUnshiftedImmediateEncoding() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x1 = register(1, Aarch64Instruction.Width.X64)
        val add = instruction(Aarch64Instruction.Mnemonic.ADD, x0, x1,
            Aarch64Instruction.Immediate(0x123))
        assertEquals(CodeInstructionEffect.AddSubtractImmediate(x0, x1, ArithmeticKind.ADD,
            0x123, 0), effect(0x91048c20.toInt(), add))
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION,
            effect(0x91448c20.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x91848c20.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x91c48c20.toInt(), add))

        val w3 = register(3, Aarch64Instruction.Width.W32)
        val w4 = register(4, Aarch64Instruction.Width.W32)
        val sub = instruction(Aarch64Instruction.Mnemonic.SUB, w3, w4,
            Aarch64Instruction.Immediate(2))
        assertEquals(CodeInstructionEffect.AddSubtractImmediate(w3, w4, ArithmeticKind.SUB,
            2, 0), effect(0x51000883, sub))
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION, effect(0x51400883, sub))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x51800883, sub))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x51c00883, sub))
    }

    @Test fun decoderProjectionKeepsImm12ButCannotAuthorizeRawShiftOrAnotherClass() {
        val addInstruction = decoderInstruction(Aarch64Decoder.Mnemonic.ADD,
            decoderRegister(0, Aarch64Decoder.Width.X64),
            decoderRegister(1, Aarch64Decoder.Width.X64), Aarch64Decoder.Immediate(0x123))
        val addPlain = project(0x91048c20.toInt(), Aarch64Decoder.Step.Decoded(addInstruction))
        val addShifted = project(0x91448c20.toInt(), Aarch64Decoder.Step.Decoded(addInstruction))
        val addOtherClass = project(0x91848c20.toInt(), Aarch64Decoder.Step.Decoded(addInstruction))
        assertProjectedImmediateEquals(addPlain, addShifted)
        assertProjectedImmediateEquals(addPlain, addOtherClass)
        val addPlainEffect = projectedArithmetic(addPlain)
        assertEquals(0x123L, addPlainEffect.immediate)
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION,
            CodeInstructionEffects.effect(addShifted))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            CodeInstructionEffects.effect(addOtherClass))

        val subInstruction = decoderInstruction(Aarch64Decoder.Mnemonic.SUB,
            decoderRegister(3, Aarch64Decoder.Width.W32),
            decoderRegister(4, Aarch64Decoder.Width.W32), Aarch64Decoder.Immediate(2))
        val subPlain = project(0x51000883, Aarch64Decoder.Step.Decoded(subInstruction))
        val subShifted = project(0x51400883, Aarch64Decoder.Step.Decoded(subInstruction))
        val subOtherClass = project(0x51800883, Aarch64Decoder.Step.Decoded(subInstruction))
        assertProjectedImmediateEquals(subPlain, subShifted)
        assertProjectedImmediateEquals(subPlain, subOtherClass)
        val subPlainEffect = projectedArithmetic(subPlain)
        assertEquals(2L, subPlainEffect.immediate)
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION,
            CodeInstructionEffects.effect(subShifted))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            CodeInstructionEffects.effect(subOtherClass))
    }

    @Test fun addSubRequiresExactShapeAndRawTypedAgreement() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x1 = register(1, Aarch64Instruction.Width.X64)
        val add = instruction(Aarch64Instruction.Mnemonic.ADD, x0, x1,
            Aarch64Instruction.Immediate(0x123))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xd1048c20.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x91048c40.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x91048c21.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x11048c20, add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x91048820.toInt(), add))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xaa0103e0.toInt(), add))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE, effect(0x91048c20.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ADD, x0, x1)))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL, effect(0x91048c20.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ADD, x0, x1,
                Aarch64Instruction.Immediate(-1))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL, effect(0x91000020.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ADD, x0, x1,
                Aarch64Instruction.Immediate(0x1000))))
        assertEquals(CodeInstructionEffect.AddSubtractImmediate(x0, x1, ArithmeticKind.ADD,
            0, 0), effect(0x91000020.toInt(), instruction(Aarch64Instruction.Mnemonic.ADD,
            x0, x1, Aarch64Instruction.Immediate(0))))
    }

    @Test fun addSubHandlesStackRegisterAndFiniteImmediateBoundaryWithoutTreatingZeroAsStack() {
        val sp = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.STACK_POINTER)
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val maximum = instruction(Aarch64Instruction.Mnemonic.ADD, sp, x0,
            Aarch64Instruction.Immediate(0xfff))
        assertEquals(CodeInstructionEffect.AddSubtractImmediate(sp, x0, ArithmeticKind.ADD,
            0xfff, 0), effect(0x913ffc1f.toInt(), maximum))

        val zero = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL, effect(0x913ffc1f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ADD, zero, x0,
                Aarch64Instruction.Immediate(0xfff))))
    }

    @Test fun moveWideProducesFiniteLaneWritesAndRejectsIllegalW32Lane() {
        val x1 = register(1, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.MoveWideWrite(x1, MoveWideKind.ZERO, 0x1234, -1L),
            effect(0xd2824681.toInt(), instruction(Aarch64Instruction.Mnemonic.MOVZ, x1,
                Aarch64Instruction.MoveWideImmediate(0x1234, 0))))
        assertEquals(CodeInstructionEffect.MoveWideWrite(x1, MoveWideKind.KEEP,
            0xabcd000000000000uL.toLong(), 0xffff000000000000uL.toLong(), 48),
            effect(0xf2f579a1.toInt(), instruction(Aarch64Instruction.Mnemonic.MOVK, x1,
                Aarch64Instruction.MoveWideImmediate(0xabcd, 48))))

        val w0 = register(0, Aarch64Instruction.Width.W32)
        assertEquals(CodeInstructionEffect.MoveWideWrite(w0, MoveWideKind.NOT,
            0xffffffffL, -1L), effect(0x12800000, instruction(Aarch64Instruction.Mnemonic.MOVN,
                w0, Aarch64Instruction.MoveWideImmediate(0, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(0x12c00000, instruction(Aarch64Instruction.Mnemonic.MOVN, w0,
                Aarch64Instruction.MoveWideImmediate(0, 32))))
    }

    @Test fun registerCopyRequiresPlainSameWidthGeneralRegisters() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x1 = register(1, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.RegisterCopy(x0, x1, false),
            effect(0xaa0103e0.toInt(), instruction(Aarch64Instruction.Mnemonic.MOV, x0, x1)))

        val w1 = register(1, Aarch64Instruction.Width.W32)
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0x2a0103e0, instruction(Aarch64Instruction.Mnemonic.MOV, x0, w1)))
        val shifted = register(1, Aarch64Instruction.Width.X64,
            shift = Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0xaa0103e0.toInt(), instruction(Aarch64Instruction.Mnemonic.MOV, x0, shifted)))
    }

    @Test fun baseRelativeLoadsAndStoresStayFiniteAndRejectIndexedOrWritebackForms() {
        val w2 = register(2, Aarch64Instruction.Width.W32)
        val x3 = register(3, Aarch64Instruction.Width.X64)
        val loadMemory = memory(x3, 8)
        assertEquals(CodeInstructionEffect.BaseMemoryAccess(w2, x3, 8, 4, MemoryDirection.READ),
            effect(0xb9400862.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, w2, loadMemory)))

        val x4 = register(4, Aarch64Instruction.Width.X64)
        val sp = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.STACK_POINTER)
        assertEquals(CodeInstructionEffect.BaseMemoryAccess(x4, sp, 16, 8,
            MemoryDirection.WRITE), effect(0xf9000be4.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STR, x4, memory(sp, 16))))

        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0xb9400862.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, w2,
                Aarch64Instruction.Memory(x3, Optional.of(register(5,
                    Aarch64Instruction.Width.X64)), 8, Aarch64Instruction.Addressing.OFFSET, false))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0xb8408c62.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, w2,
                Aarch64Instruction.Memory(x3, Optional.empty(), 8,
                    Aarch64Instruction.Addressing.PRE_INDEX, true))))
    }

    @Test fun cmpAliasesPreserveGprsOnlyWhenRawAndTypedFormsAgree() {
        val w1 = register(1, Aarch64Instruction.Width.W32)
        val w2 = register(2, Aarch64Instruction.Width.W32)
        val x3 = register(3, Aarch64Instruction.Width.X64)
        val x4 = register(4, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.PreserveGprs,
            effect(cmpRegisterWord(false, 1, 2),
                instruction(Aarch64Instruction.Mnemonic.CMP, w1, w2)))
        assertEquals(CodeInstructionEffect.PreserveGprs,
            effect(cmpRegisterWord(true, 3, 4),
                instruction(Aarch64Instruction.Mnemonic.CMP, x3, x4)))
        assertEquals(CodeInstructionEffect.PreserveGprs,
            effect(cmpImmediateZeroWord(false, 1),
                instruction(Aarch64Instruction.Mnemonic.CMP, w1,
                    Aarch64Instruction.Immediate(0))))
        assertEquals(CodeInstructionEffect.PreserveGprs,
            effect(cmpImmediateZeroWord(true, 3),
                instruction(Aarch64Instruction.Mnemonic.CMP, x3,
                    Aarch64Instruction.Immediate(0))))

        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(cmpRegisterWord(true, 3, 4) and 0xffffffe0.toInt() or 5,
                instruction(Aarch64Instruction.Mnemonic.CMP, x3, x4)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(cmpRegisterWord(true, 3, 4) or (1 shl 10),
                instruction(Aarch64Instruction.Mnemonic.CMP, x3, x4)))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(cmpRegisterWord(true, 3, 4),
                instruction(Aarch64Instruction.Mnemonic.CMP, x3, w2)))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(cmpRegisterWord(true, 3, 4), instruction(Aarch64Instruction.Mnemonic.CMP,
                x3, register(4, Aarch64Instruction.Width.X64,
                    shift = Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1)))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(cmpImmediateZeroWord(true, 3), instruction(Aarch64Instruction.Mnemonic.CMP,
                x3, Aarch64Instruction.Immediate(1))))
    }

    @Test fun adrpKillsOnlyItsVerifiedDestinationAndRejectsTargetOrWidthContradictions() {
        val x5 = register(5, Aarch64Instruction.Width.X64)
        val positiveTarget = 0x3000L
        assertEquals(CodeInstructionEffect.GprWrites(setOf(5)),
            effect(adrpWord(0x100, 5, positiveTarget), instruction(Aarch64Instruction.Mnemonic.ADRP,
                x5, Aarch64Instruction.PcTarget(UInt64.fromBits(positiveTarget)))))
        val negativePc = 0x5000L
        val negativeTarget = 0x3000L
        assertEquals(CodeInstructionEffect.GprWrites(setOf(5)),
            effectAt(negativePc, adrpWord(negativePc, 5, negativeTarget), instructionAt(negativePc,
                Aarch64Instruction.Mnemonic.ADRP, x5,
                Aarch64Instruction.PcTarget(UInt64.fromBits(negativeTarget)))))

        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(adrpWord(0x100, 6, positiveTarget), instruction(Aarch64Instruction.Mnemonic.ADRP,
                x5, Aarch64Instruction.PcTarget(UInt64.fromBits(positiveTarget)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(adrpWord(0x100, 5, positiveTarget), instruction(Aarch64Instruction.Mnemonic.ADRP,
                x5, Aarch64Instruction.PcTarget(UInt64.fromBits(positiveTarget + 0x1000)))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(adrpWord(0x100, 5, positiveTarget), instruction(Aarch64Instruction.Mnemonic.ADRP,
                register(5, Aarch64Instruction.Width.W32),
                Aarch64Instruction.PcTarget(UInt64.fromBits(positiveTarget)))))

        val overflowPc = -0x1000L
        assertUnknown(UnknownEffectReason.ADDRESS_OVERFLOW,
            effectAt(overflowPc, adrpWord(overflowPc, 5, 0), instructionAt(overflowPc,
                Aarch64Instruction.Mnemonic.ADRP, x5,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0)))))
    }

    @Test fun zeroSourceWMovKillsOnlyItsVerifiedDestination() {
        val w7 = register(7, Aarch64Instruction.Width.W32)
        val wzr = register(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO)
        assertEquals(CodeInstructionEffect.GprWrites(setOf(7)),
            effect(movWZeroWord(7), instruction(Aarch64Instruction.Mnemonic.MOV, w7, wzr)))
        assertEquals(CodeInstructionEffect.GprWrites(emptySet()),
            effect(movWZeroWord(31), instruction(Aarch64Instruction.Mnemonic.MOV, wzr, wzr)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(movWZeroWord(8), instruction(Aarch64Instruction.Mnemonic.MOV, w7, wzr)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(movWZeroWord(7) xor (1 shl 16),
                instruction(Aarch64Instruction.Mnemonic.MOV, w7, wzr)))
        val xzr = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0xaa1f03e7.toInt(), instruction(Aarch64Instruction.Mnemonic.MOV,
                register(7, Aarch64Instruction.Width.X64), xzr)))
        val shiftedZero = register(31, Aarch64Instruction.Width.W32,
            Aarch64Instruction.Role.ZERO,
            Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(movWZeroWord(7), instruction(Aarch64Instruction.Mnemonic.MOV, w7, shiftedZero)))
    }

    @Test fun preIndexWStoreProducesOnlyAValidatedBaseWriteback() {
        val wzr = register(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO)
        val x20 = register(20, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.BaseWriteback(setOf(20), 168),
            effect(strWPreIndexWord(31, 20, 168), instruction(Aarch64Instruction.Mnemonic.STR,
                wzr, memory(x20, 168, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertEquals(CodeInstructionEffect.BaseWriteback(setOf(20), -256),
            effect(strWPreIndexWord(31, 20, -256), instruction(Aarch64Instruction.Mnemonic.STR,
                wzr, memory(x20, -256, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        val sp = register(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        assertEquals(CodeInstructionEffect.BaseWriteback(emptySet(), 1),
            effect(strWPreIndexWord(31, 31, 1), instruction(Aarch64Instruction.Mnemonic.STR,
                wzr, memory(sp, 1, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        val w20 = register(20, Aarch64Instruction.Width.W32)
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(strWPreIndexWord(20, 20, 8), instruction(Aarch64Instruction.Mnemonic.STR,
                w20, memory(x20, 8, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(strWPreIndexWord(31, 20, 168), instruction(Aarch64Instruction.Mnemonic.STR,
                wzr, memory(x20, 167, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(strWPreIndexWord(31, 20, 168) xor (1 shl 30),
                instruction(Aarch64Instruction.Mnemonic.STR, wzr,
                    memory(x20, 168, Aarch64Instruction.Addressing.PRE_INDEX, true))))
    }

    @Test fun zeroShiftXSubRegisterKillsOnlyItsVerifiedDestination() {
        val x8 = register(8, Aarch64Instruction.Width.X64)
        val x9 = register(9, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.GprWrites(setOf(8)),
            effect(subXRegisterWord(8, 8, 9), instruction(Aarch64Instruction.Mnemonic.SUB,
                x8, x8, x9)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(subXRegisterWord(7, 8, 9), instruction(Aarch64Instruction.Mnemonic.SUB,
                x8, x8, x9)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(subXRegisterWord(8, 8, 9) or (1 shl 10),
                instruction(Aarch64Instruction.Mnemonic.SUB, x8, x8, x9)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(subXRegisterWord(8, 8, 9) or (1 shl 22),
                instruction(Aarch64Instruction.Mnemonic.SUB, x8, x8, x9)))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0x4b090108, instruction(Aarch64Instruction.Mnemonic.SUB,
                register(8, Aarch64Instruction.Width.W32),
                register(8, Aarch64Instruction.Width.W32),
                register(9, Aarch64Instruction.Width.W32))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(subXRegisterWord(8, 8, 9), instruction(Aarch64Instruction.Mnemonic.SUB,
                x8, x8, register(9, Aarch64Instruction.Width.X64,
                    shift = Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1)))))
    }

    @Test fun controlFlowClassifiesOnlyTheNecessaryTypedShapes() {
        val target = Aarch64Instruction.PcTarget(UInt64.fromBits(0x108))
        val x30 = register(30, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.DIRECT_BRANCH),
            effect(0x14000002, instruction(Aarch64Instruction.Mnemonic.B, target)))
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.DIRECT_CALL),
            effect(0x94000002.toInt(), instruction(Aarch64Instruction.Mnemonic.BL, target)))
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.RETURN),
            effect(0xd65f03c0.toInt(), instruction(Aarch64Instruction.Mnemonic.RET, x30)))
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.EXCEPTION),
            effect(0xd43fffe0.toInt(), instruction(Aarch64Instruction.Mnemonic.BRK,
                Aarch64Instruction.Immediate(0xffff))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0x14000002, instruction(Aarch64Instruction.Mnemonic.B, x30)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xd4200000.toInt(), instruction(Aarch64Instruction.Mnemonic.BRK,
                Aarch64Instruction.Immediate(1))))
    }

    @Test fun systemRegisterOtherAndUndecodedKeepTheirDistinctFiniteOutcomes() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.RegisterWrite(x0,
            Aarch64Instruction.SystemRegisterName.SP_EL0), effect(0xd5384100.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MRS, x0,
                Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xeb01001f.toInt(), instruction(Aarch64Instruction.Mnemonic.CMP, x0, x0)))
        val other = project(0, Aarch64Decoder.Step.Decoded(
            decoderInstruction(Aarch64Decoder.Mnemonic.OTHER)))
        assertInstanceOf(CodeWordRecord.Decode.Other::class.java, other.decode())
        assertUnknown(UnknownEffectReason.OTHER, CodeInstructionEffects.effect(other))
        val undecoded = project(0, Aarch64Decoder.Step.Undecoded())
        assertInstanceOf(CodeWordRecord.Decode.Undecoded::class.java, undecoded.decode())
        assertUnknown(UnknownEffectReason.UNDECODED, CodeInstructionEffects.effect(undecoded))
    }

    @Test fun g1PointerAuthenticationPrefetchAndBarrierHaveExactLocalEffects() {
        assertEquals(CodeInstructionEffect.GprWrites(setOf(30)), effect(0xd503233f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.PACIASP)))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(30)), effect(0xd50323bf.toInt(),
            instruction(Aarch64Instruction.Mnemonic.AUTIASP)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xd503237f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.PACIASP)))

        val x0 = register(0, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.PreserveGprs, effect(0xf9800800.toInt(),
            instruction(Aarch64Instruction.Mnemonic.PRFM, Aarch64Instruction.Immediate(0),
                memory(x0, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xf9800800.toInt(),
            instruction(Aarch64Instruction.Mnemonic.PRFM, Aarch64Instruction.Immediate(1),
                memory(x0, 16))))
        assertEquals(CodeInstructionEffect.PreserveGprs, effect(0xd5033bbf.toInt(),
            instruction(Aarch64Instruction.Mnemonic.DMB, Aarch64Instruction.Immediate(11))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xd5033bbf.toInt(),
            instruction(Aarch64Instruction.Mnemonic.DMB, Aarch64Instruction.Immediate(10))))
    }

    @Test fun g10bBtiCPreservesGprsOnlyForExactRawZeroOperandTypedForm() {
        val bti = instruction(Aarch64Instruction.Mnemonic.BTI)
        assertEquals(CodeInstructionEffect.PreserveGprs, effect(0xd503245f.toInt(), bti))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xd503249f.toInt(), bti))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xd50324df.toInt(), bti))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xd503201f.toInt(), bti))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            effect(0xd503245f.toInt(), instruction(Aarch64Instruction.Mnemonic.BTI,
                Aarch64Instruction.Immediate(0))))
    }

    @Test fun g1ExclusiveFormsKillOnlyTheirProvenDestinationAndKeepAliasesConservative() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x1 = register(1, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.ExclusiveLoad(x0, x1, Aarch64Instruction.Width.X64), effect(0xc85f7c20.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDXR, x0, memory(x1, 0))))
        assertEquals(CodeInstructionEffect.ExclusiveLoad(x1, x1, Aarch64Instruction.Width.X64), effect(0xc85f7c21.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDXR, x1, memory(x1, 0))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xc85f7c20.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDXR, x1, memory(x1, 0))))
        val xzr = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        assertEquals(CodeInstructionEffect.ExclusiveLoad(xzr, x1, Aarch64Instruction.Width.X64), effect(0xc85f7c3f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDXR, xzr, memory(x1, 0))))

        val w2 = register(2, Aarch64Instruction.Width.W32)
        val x3 = register(3, Aarch64Instruction.Width.X64)
        val x4 = register(4, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.ExclusiveStore(w2, x3, x4, Aarch64Instruction.Width.X64), effect(0xc8027c83.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STXR, w2, x3, memory(x4, 0))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xc8027c83.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STXR,
                register(3, Aarch64Instruction.Width.W32), x3, memory(x4, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(stxrWord(2, 2, 4), instruction(Aarch64Instruction.Mnemonic.STXR,
                w2, register(2, Aarch64Instruction.Width.X64), memory(x4, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(stxrWord(2, 3, 2), instruction(Aarch64Instruction.Mnemonic.STXR,
                w2, x3, memory(register(2, Aarch64Instruction.Width.X64), 0))))
        val wzr = register(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO)
        val sp = register(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(stxrWord(31, 31, 4), instruction(Aarch64Instruction.Mnemonic.STXR,
                wzr, xzr, memory(x4, 0))))
        assertEquals(CodeInstructionEffect.ExclusiveStore(wzr, x3, sp, Aarch64Instruction.Width.X64), effect(stxrWord(31, 3, 31),
            instruction(Aarch64Instruction.Mnemonic.STXR, wzr, x3, memory(sp, 0))))
    }

    @Test fun g5dLogicalAndExclusiveFormsKillOnlyProvenDestinations() {
        val xzr = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        val x8 = register(8, Aarch64Instruction.Width.X64)
        val x9 = register(9, Aarch64Instruction.Width.X64)
        val w8 = register(8, Aarch64Instruction.Width.W32)
        val w9 = register(9, Aarch64Instruction.Width.W32)
        val w10 = register(10, Aarch64Instruction.Width.W32)
        val x19 = register(19, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.GprWrites(emptySet()), effect(0xea29011f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.BICS, xzr, x8, x9)))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(8)), effect(0x2a080128,
            instruction(Aarch64Instruction.Mnemonic.ORR, w8, w9, w8)))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL, effect(0x2a0803e8,
            instruction(Aarch64Instruction.Mnemonic.ORR, w8,
                register(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO), w8)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xea29051f.toInt(),
            instruction(Aarch64Instruction.Mnemonic.BICS, xzr, x8, x9)))

        assertEquals(CodeInstructionEffect.ExclusiveLoad(w9, x8, Aarch64Instruction.Width.W32), effect(0x885f7d09.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDXR, w9, memory(x8, 0))))
        assertEquals(CodeInstructionEffect.ExclusiveStore(w10, w9, x8, Aarch64Instruction.Width.W32), effect(0x880a7d09.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STXR, w10, w9, memory(x8, 0))))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(10)), effect(0xc80afe68.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STLXR, w10, x8, memory(x19, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(stlxrWord(8, 8, 19), instruction(Aarch64Instruction.Mnemonic.STLXR,
                w8, x8, memory(x19, 0))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0x880afe68.toInt(), instruction(Aarch64Instruction.Mnemonic.STLXR,
                w10, x8, memory(x19, 0))))
    }

    @Test fun g8bTypedFormsRequireExactRawSignedLoadShiftedOrAndMovn() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x8 = register(8, Aarch64Instruction.Width.X64)
        val x9Lsl32 = register(9, Aarch64Instruction.Width.X64,
            shift = Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32))
        assertEquals(CodeInstructionEffect.ShiftedOr(x0, x8, x9Lsl32, 32),
            effect(0xaa098100.toInt(),
                instruction(Aarch64Instruction.Mnemonic.ORR, x0, x8, x9Lsl32)))
        assertEquals(CodeInstructionEffect.SignedWordLoad(x8, x8, 1560),
            effect(0xb9861908.toInt(),
                instruction(Aarch64Instruction.Mnemonic.LDRSW, x8, memory(x8, 1560))))
        assertEquals(CodeInstructionEffect.MoveWideWrite(x0, MoveWideKind.NOT, -22, -1, 0),
            effect(0x928002a0.toInt(), instruction(Aarch64Instruction.Mnemonic.MOVN, x0,
                Aarch64Instruction.MoveWideImmediate(21, 0))))

        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(0xaa097d00.toInt(),
                instruction(Aarch64Instruction.Mnemonic.ORR, x0, x8, x9Lsl32)))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE, effect(0xaa098100.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ORR, x0, x8,
                register(9, Aarch64Instruction.Width.X64, shift =
                    Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 31)))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE, effect(0xaa098500.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ORR, x0, x8,
                register(9, Aarch64Instruction.Width.X64, shift =
                    Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 33)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xaa098100.toInt(),
            instruction(Aarch64Instruction.Mnemonic.ORR, x0,
                register(9, Aarch64Instruction.Width.X64),
                register(8, Aarch64Instruction.Width.X64, shift =
                    Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xb9861908.toInt(),
            instruction(Aarch64Instruction.Mnemonic.LDRSW, x8, memory(x8, 1556))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x928002c0.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MOVN, x0,
                Aarch64Instruction.MoveWideImmediate(21, 0))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xd28002a0.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MOVN, x0,
                Aarch64Instruction.MoveWideImmediate(21, 0))))
    }

    @Test fun g1LoadPairSeparatesOffsetAndPostIndexAndRejectsOverlaps() {
        val x0 = register(0, Aarch64Instruction.Width.X64)
        val x1 = register(1, Aarch64Instruction.Width.X64)
        val x2 = register(2, Aarch64Instruction.Width.X64)
        assertEquals(CodeInstructionEffect.PairLoad(setOf(0), setOf(1), setOf(2), null),
            effect(ldpWord(false, 0, 1, 2, 0), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(x2, 0))))
        assertEquals(CodeInstructionEffect.PairLoad(setOf(0), setOf(1), setOf(2), -16),
            effect(ldpWord(true, 0, 1, 2, -16), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(x2, -16, Aarch64Instruction.Addressing.POST_INDEX, true))))
        assertEquals(CodeInstructionEffect.PairLoad(setOf(0), setOf(1), emptySet(), 16),
            effect(ldpWord(true, 0, 1, 31, 16), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(register(31, Aarch64Instruction.Width.X64,
                    Aarch64Instruction.Role.STACK_POINTER), 16,
                    Aarch64Instruction.Addressing.POST_INDEX, true))))
        val xzr = register(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        assertEquals(CodeInstructionEffect.PairLoad(emptySet(), setOf(1), emptySet(), 16),
            effect(ldpWord(true, 31, 1, 31, 16), instruction(Aarch64Instruction.Mnemonic.LDP,
                xzr, x1, memory(register(31, Aarch64Instruction.Width.X64,
                    Aarch64Instruction.Role.STACK_POINTER), 16,
                    Aarch64Instruction.Addressing.POST_INDEX, true))))
        assertEquals(CodeInstructionEffect.PairLoad(setOf(0), setOf(1), setOf(0), null),
            effect(ldpWord(false, 0, 1, 0, 0), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(x0, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(ldpWord(false, 0, 0, 2, 0), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x0, memory(x2, 0))))
        assertUnknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL,
            effect(ldpWord(true, 0, 1, 0, 16), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(x0, 16, Aarch64Instruction.Addressing.POST_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effect(ldpWord(true, 0, 1, 2, 16), instruction(Aarch64Instruction.Mnemonic.LDP,
                x0, x1, memory(x2, 8, Aarch64Instruction.Addressing.POST_INDEX, true))))
    }

    @Test fun g9aPrefixEffectsRequireExactRawAndTypedAgreement() {
        val x1 = register(1, Aarch64Instruction.Width.X64)
        val x2 = register(2, Aarch64Instruction.Width.X64)
        val x29 = register(29, Aarch64Instruction.Width.X64)
        val x30 = register(30, Aarch64Instruction.Width.X64)
        val sp = register(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)

        assertEquals(CodeInstructionEffect.PreserveGprs, effect(0xa9bf7bfd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STP, x29, x30,
                memory(sp, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xa9be7bfd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STP, x29, x30,
                memory(sp, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xa9bf7bfd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STP, x29, x30,
                memory(x2, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xa9bf7bfd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.STP, x29, x30, memory(sp, -16))))

        assertEquals(CodeInstructionEffect.GprWrites(setOf(29)), effect(0x910003fd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MOV, x29, sp)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0xaa1f03fd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MOV, x29, sp)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x910003fd.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MOV, x29, x1)))

        assertEquals(CodeInstructionEffect.GprWrites(setOf(2)), effect(0x92407c22.toInt(),
            instruction(Aarch64Instruction.Mnemonic.AND, x2, x1,
                Aarch64Instruction.Immediate(0xffff_ffffL))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x92403c22.toInt(),
            instruction(Aarch64Instruction.Mnemonic.AND, x2, x1,
                Aarch64Instruction.Immediate(0xffff_ffffL))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING, effect(0x92407c42.toInt(),
            instruction(Aarch64Instruction.Mnemonic.AND, x2, x1,
                Aarch64Instruction.Immediate(0xffff_ffffL))))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE, effect(0x92407c22.toInt(),
            instruction(Aarch64Instruction.Mnemonic.AND, x2, x1)))
    }

    @Test fun g9aDirectCallEffectChecksSignedRawTargetAndOverflow() {
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.DIRECT_CALL),
            effectAt(0x1000, 0x94000002.toInt(), instructionAt(0x1000,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x1008)))))
        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.DIRECT_CALL),
            effectAt(0x1000, 0x97ffffff.toInt(), instructionAt(0x1000,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x0ffc)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effectAt(0x1000, 0x94000002.toInt(), instructionAt(0x1000,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x100c)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            effectAt(0x1000, 0x14000002, instructionAt(0x1000,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x1008)))))
        assertUnknown(UnknownEffectReason.ADDRESS_OVERFLOW,
            effectAt(-4L, 0x94000002.toInt(), instructionAt(-4L,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(4)))))
    }

    @Test fun g9bWitnessFormsRequireExactRawAndTypedIdentity() {
        val x1 = register(1, Aarch64Instruction.Width.X64)
        val x8 = register(8, Aarch64Instruction.Width.X64)
        val x30 = register(30, Aarch64Instruction.Width.X64)
        val spEl0 = Aarch64Instruction.SystemRegister(
            Aarch64Instruction.SystemRegisterName.SP_EL0)
        assertEquals(CodeInstructionEffect.RegisterWrite(x8,
            Aarch64Instruction.SystemRegisterName.SP_EL0), targetEffect(0xd5384108.toInt(),
            instruction(Aarch64Instruction.Mnemonic.MRS, x8, spEl0)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xd5384109.toInt(), instruction(Aarch64Instruction.Mnemonic.MRS, x8, spEl0)))

        assertEquals(CodeInstructionEffect.RegisterCopy(x1, x8, false),
            targetEffect(0xaa0803e1.toInt(), instruction(Aarch64Instruction.Mnemonic.MOV, x1, x8)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xaa0903e1.toInt(), instruction(Aarch64Instruction.Mnemonic.MOV, x1, x8)))

        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.CONDITIONAL_BRANCH),
            targetEffectAt(0x100, 0xb4000048.toInt(), instructionAt(0x100,
                Aarch64Instruction.Mnemonic.CBZ, x8,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x108)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffectAt(0x100, 0xb4000049.toInt(), instructionAt(0x100,
                Aarch64Instruction.Mnemonic.CBZ, x8,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x108)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffectAt(0x100, 0xb4000048.toInt(), instructionAt(0x100,
                Aarch64Instruction.Mnemonic.CBZ, x8,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x10c)))))

        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.DIRECT_BRANCH),
            targetEffectAt(0x100, 0x17ffffff, instructionAt(0x100,
                Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0xfc)))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffectAt(0x100, 0x14000001, instructionAt(0x100,
                Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x108)))))

        assertEquals(CodeInstructionEffect.ControlFlow(ControlFlowKind.RETURN),
            targetEffect(0xd65f03c0.toInt(), instruction(Aarch64Instruction.Mnemonic.RET, x30)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xd65f0000.toInt(), instruction(Aarch64Instruction.Mnemonic.RET, x30)))
        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            targetEffect(0xd65f03c0.toInt(), instruction(Aarch64Instruction.Mnemonic.RET, x8)))

        val x0 = register(0, Aarch64Instruction.Width.X64)
        val memory = memory(x8, 0)
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION,
            targetEffect(0x14000001,
                instruction(Aarch64Instruction.Mnemonic.STLR, x0, memory)))
        for (fixedTargetMnemonic in listOf(Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.STR))
            assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
                targetEffect(0x14000001, instruction(fixedTargetMnemonic, x0, memory)))
        assertUnknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION,
            targetEffect(0xd5384100.toInt(), instruction(Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(
                    Aarch64Instruction.SystemRegisterName.OTHER))))
    }

    @Test fun g11bTargetMemoryFormsRequireFixedRawAndTypedIdentity() {
        val x18 = register(18, Aarch64Instruction.Width.X64)
        val x19 = register(19, Aarch64Instruction.Width.X64)
        val x29 = register(29, Aarch64Instruction.Width.X64)
        val x30 = register(30, Aarch64Instruction.Width.X64)
        val w19 = register(19, Aarch64Instruction.Width.W32)
        val sp = register(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        val xzr = register(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.ZERO)

        assertEquals(CodeInstructionEffect.PreserveGprs,
            targetEffect(0xd503245f.toInt(), instruction(Aarch64Instruction.Mnemonic.BTI)))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(18)),
            targetEffect(0xf800865e.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x30,
                memory(x18, 8, Aarch64Instruction.Addressing.POST_INDEX, true))))
        assertEquals(CodeInstructionEffect.PreserveGprs,
            targetEffect(0xa9be7bfd.toInt(), instruction(Aarch64Instruction.Mnemonic.STP,
                x29, x30, memory(sp, -32, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertEquals(CodeInstructionEffect.PreserveGprs,
            targetEffect(0xf9000bf3.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x19,
                memory(sp, 16))))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(19)),
            targetEffect(0xf9400bf3.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x19,
                memory(sp, 16))))
        assertEquals(CodeInstructionEffect.GprWrites(setOf(18, 30)),
            targetEffect(0xf85f8e5e.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x30,
                memory(x18, -8, Aarch64Instruction.Addressing.PRE_INDEX, true))))

        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xd503249f.toInt(), instruction(Aarch64Instruction.Mnemonic.BTI)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf800865f.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x30,
                memory(x18, 8, Aarch64Instruction.Addressing.POST_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xa9bf7bfd.toInt(), instruction(Aarch64Instruction.Mnemonic.STP,
                x29, x30, memory(sp, -32, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9000ff3.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x19,
                memory(sp, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9400ff3.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x19,
                memory(sp, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf85f8e5f.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x30,
                memory(x18, -8, Aarch64Instruction.Addressing.PRE_INDEX, true))))

        assertUnknown(UnknownEffectReason.OPERAND_SHAPE,
            targetEffect(0xf800865e.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x30)))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf800865e.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x30,
                memory(x18, 8, Aarch64Instruction.Addressing.OFFSET, false))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9000bf3.toInt(), instruction(Aarch64Instruction.Mnemonic.STR, x19,
                memory(sp, 16, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9400bf3.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x19,
                memory(xzr, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9400bf3.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, w19,
                memory(sp, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf85f8e5e.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR, x19,
                memory(x18, -8, Aarch64Instruction.Addressing.PRE_INDEX, true))))

        assertEquals(CodeInstructionEffect.PreserveGprs,
            targetEffect(0xa9bf7bfd.toInt(), instruction(Aarch64Instruction.Mnemonic.STP,
                x29, x30, memory(sp, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))))
        assertEquals(CodeInstructionEffect.BaseMemoryAccess(x19, sp, 16, 8,
            MemoryDirection.READ), effect(0xf9400bf3.toInt(),
                instruction(Aarch64Instruction.Mnemonic.LDR, x19, memory(sp, 16))))
        assertUnknown(UnknownEffectReason.CONTRADICTORY_ENCODING,
            targetEffect(0xf9400102.toInt(), instruction(Aarch64Instruction.Mnemonic.LDR,
                register(2, Aarch64Instruction.Width.X64), memory(x18, 0))))
    }

    private fun effect(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect =
        CodeInstructionEffects.effect(record(word, CodeWordRecord.Decode.Recognized(instruction)))

    private fun effectAt(pc: Long, word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect = CodeInstructionEffects.effect(
        CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(pc), word,
            CodeWordRecord.Decode.Recognized(instruction)))

    private fun targetEffect(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect = CodeInstructionEffects.effect(
        record(word, CodeWordRecord.Decode.Recognized(instruction)), exactTargetWitness = true)

    private fun targetEffectAt(pc: Long, word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect = CodeInstructionEffects.effect(
        CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(pc), word,
            CodeWordRecord.Decode.Recognized(instruction)), exactTargetWitness = true)

    private fun project(word: Int, step: Aarch64Decoder.Step): CodeWordRecord =
        CodeDecoderProjection.project(word, 0x100, 0x200, step)

    private fun projectedArithmetic(record: CodeWordRecord): CodeInstructionEffect.AddSubtractImmediate =
        assertInstanceOf(CodeInstructionEffect.AddSubtractImmediate::class.java,
            CodeInstructionEffects.effect(record))

    private fun assertProjectedImmediateEquals(left: CodeWordRecord, right: CodeWordRecord) {
        val leftInstruction = assertInstanceOf(CodeWordRecord.Decode.Recognized::class.java,
            left.decode()).instruction()
        val rightInstruction = assertInstanceOf(CodeWordRecord.Decode.Recognized::class.java,
            right.decode()).instruction()
        assertEquals(leftInstruction.operands().filterIsInstance<Aarch64Instruction.Immediate>().single(),
            rightInstruction.operands().filterIsInstance<Aarch64Instruction.Immediate>().single())
    }

    private fun record(word: Int, decode: CodeWordRecord.Decode) = CodeWordRecord(
        UInt64.fromBits(0x100), UInt64.fromBits(0x200), word, decode)

    private fun instruction(mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand) = Aarch64Instruction(
        UInt64.fromBits(0x100), mnemonic, operands.toList())

    private fun instructionAt(pc: Long, mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand) = Aarch64Instruction(
        UInt64.fromBits(pc), mnemonic, operands.toList())

    private fun decoderInstruction(mnemonic: Aarch64Decoder.Mnemonic,
        vararg operands: Aarch64Decoder.Operand) = Aarch64Decoder.Instruction(
        0x100, mnemonic, operands.toList())

    private fun decoderRegister(number: Int, width: Aarch64Decoder.Width) =
        Aarch64Decoder.Register.plain(number, width, Aarch64Decoder.Role.GENERAL)

    private fun register(number: Int, width: Aarch64Instruction.Width,
        role: Aarch64Instruction.Role = Aarch64Instruction.Role.GENERAL,
        shift: Aarch64Instruction.Shift = Aarch64Instruction.Shift.none()) =
        Aarch64Instruction.Register(number, width, role, shift, Aarch64Instruction.Extend.none())

    private fun memory(base: Aarch64Instruction.Register, displacement: Long,
        addressing: Aarch64Instruction.Addressing = Aarch64Instruction.Addressing.OFFSET,
        writeback: Boolean = false) =
        Aarch64Instruction.Memory(base, Optional.empty(), displacement,
            addressing, writeback)

    private fun stxrWord(status: Int, value: Int, base: Int): Int =
        (0xc8007c00L or (status.toLong() shl 16) or (base.toLong() shl 5) or value.toLong()).toInt()

    private fun stlxrWord(status: Int, value: Int, base: Int): Int =
        (0xc800fc00L or (status.toLong() shl 16) or (base.toLong() shl 5) or value.toLong()).toInt()

    private fun ldpWord(postIndex: Boolean, first: Int, second: Int, base: Int,
        displacement: Int): Int {
        require(displacement % 8 == 0 && displacement / 8 in -64..63)
        val imm7 = displacement / 8 and 0x7f
        val kind = if (postIndex) 0xa8c00000L else 0xa9400000L
        return (kind or (imm7.toLong() shl 15) or (second.toLong() shl 10) or
            (base.toLong() shl 5) or first.toLong()).toInt()
    }

    private fun cmpRegisterWord(x64: Boolean, left: Int, right: Int): Int =
        ((if (x64) 0xeb00001fL else 0x6b00001fL) or
            (right.toLong() shl 16) or (left.toLong() shl 5)).toInt()

    private fun cmpImmediateZeroWord(x64: Boolean, left: Int): Int =
        ((if (x64) 0xf100001fL else 0x7100001fL) or (left.toLong() shl 5)).toInt()

    private fun adrpWord(pc: Long, destination: Int, target: Long): Int {
        val delta = ((target and -0x1000L) - (pc and -0x1000L)) shr 12
        require(delta in -0x100000L..0xfffffL)
        val imm21 = delta and 0x1fffffL
        return (0x90000000L or ((imm21 and 3L) shl 29) or
            ((imm21 ushr 2) shl 5) or destination.toLong()).toInt()
    }

    private fun movWZeroWord(destination: Int): Int = 0x2a1f03e0 or destination

    private fun strWPreIndexWord(value: Int, base: Int, displacement: Int): Int {
        require(displacement in -256..255)
        return (0xb8000c00L or ((displacement and 0x1ff).toLong() shl 12) or
            (base.toLong() shl 5) or value.toLong()).toInt()
    }

    private fun subXRegisterWord(destination: Int, left: Int, right: Int): Int =
        (0xcb000000L or (right.toLong() shl 16) or (left.toLong() shl 5) or
            destination.toLong()).toInt()

    private fun assertUnknown(reason: UnknownEffectReason, effect: CodeInstructionEffect) {
        val unknown = assertInstanceOf(CodeInstructionEffect.Unknown::class.java, effect)
        assertEquals(reason, unknown.reason)
    }
}
