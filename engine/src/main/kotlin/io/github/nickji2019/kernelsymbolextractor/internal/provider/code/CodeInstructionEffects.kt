package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord

/**
 * Pure, instruction-local semantics used by the member-relation dataflow.
 * Decoder failures deliberately cannot enter this CodeWordRecord boundary; callers keep handling
 * them as hard failures before projection.
 */
internal object CodeInstructionEffects {
    fun atomicFlagsCurrentSite(record: CodeWordRecord): AtomicFlagsCurrentSite {
        val word = record.encodedWordLeBits()
        val instruction = (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()

        val rawMrs = word and MRS_SP_EL0_MASK == MRS_SP_EL0_CLASS
        val typedMrsDestination = instruction?.takeIf {
            it.mnemonic() == Aarch64Instruction.Mnemonic.MRS && it.operands().size == 2 &&
                (it.operands()[1] as? Aarch64Instruction.SystemRegister)?.name() ==
                Aarch64Instruction.SystemRegisterName.SP_EL0
        }?.operands()?.get(0) as? Aarch64Instruction.Register
        val typedMrs = typedMrsDestination?.let {
            plainGeneral(it) && it.width() == Aarch64Instruction.Width.X64
        } == true
        if (rawMrs || typedMrs) {
            return if (rawMrs && typedMrs && word and 0x1f == typedMrsDestination.number())
                AtomicFlagsCurrentSite.MRS_SP_EL0 else AtomicFlagsCurrentSite.CONTRADICTORY
        }

        val bits = Integer.toUnsignedLong(word)
        val rawLdr = bits and LDR_X_UNSIGNED_CLASS_MASK == LDR_X_UNSIGNED_CLASS
        val typedLdrOperands = instruction?.takeIf {
            it.mnemonic() == Aarch64Instruction.Mnemonic.LDR && it.operands().size == 2
        }?.operands()
        val typedLdrDestination = typedLdrOperands?.get(0) as? Aarch64Instruction.Register
        val typedLdrMemory = typedLdrOperands?.get(1) as? Aarch64Instruction.Memory
        val typedLdr = typedLdrDestination?.let {
            plainValueRegister(it) && it.width() == Aarch64Instruction.Width.X64
        } == true && typedLdrMemory?.let {
            plainBase(it.base()) && it.index().isEmpty &&
                it.addressing() == Aarch64Instruction.Addressing.OFFSET && !it.writeback()
        } == true
        if (rawLdr || typedLdr) {
            val rawDestination = (bits and 0x1fL).toInt()
            val rawBase = (bits ushr 5 and 0x1fL).toInt()
            val rawDisplacement = (bits ushr 10 and 0xfffL) * 8L
            return if (rawLdr && typedLdr &&
                encodedValueRegister(typedLdrDestination, rawDestination,
                    Aarch64Instruction.Width.X64) &&
                encodedBaseMemory(typedLdrMemory, rawBase, rawDisplacement,
                    Aarch64Instruction.Addressing.OFFSET, false))
                AtomicFlagsCurrentSite.X64_LDR else AtomicFlagsCurrentSite.CONTRADICTORY
        }
        return AtomicFlagsCurrentSite.NONE
    }

    @JvmOverloads
    fun effect(record: CodeWordRecord,
        exactTargetWitness: Boolean = false,
        exactNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, exactX64TaskStoreWitness: Boolean = false, exactPiTopWitness: Boolean = false, exactListDeleteWitness: Boolean = false): CodeInstructionEffect = when (val decode = record.decode()) {
        is CodeWordRecord.Decode.Recognized -> recognized(record.textRelativePc().toBits(),
            record.encodedWordLeBits(), decode.instruction(), exactTargetWitness, exactNormalPrioMemory, atomicTaskWitness, exactX64TaskStoreWitness, exactPiTopWitness, exactListDeleteWitness)
        is CodeWordRecord.Decode.Other -> CodeInstructionEffect.Unknown(UnknownEffectReason.OTHER)
        is CodeWordRecord.Decode.Undecoded -> CodeInstructionEffect.Unknown(UnknownEffectReason.UNDECODED)
    }

    /** Function bounds require strict control flow, while specialized solvers own value semantics. */
    fun boundaryEffect(record: CodeWordRecord): CodeInstructionEffect {
        val instruction = (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
        if (instruction?.mnemonic() == Aarch64Instruction.Mnemonic.STR &&
            record.encodedWordLeBits() and 0xffc00000.toInt() in setOf(0xf9000000.toInt(), 0xb9000000.toInt()))
            return CodeInstructionEffect.PreserveGprs
        val strict = genericEffect(record)
        if (strict !is CodeInstructionEffect.Unknown) return strict
        if (strict.reason != UnknownEffectReason.UNSUPPORTED_INSTRUCTION) return strict
        if (instruction == null) return strict
        if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.DMB)
            return dataMemoryBarrier(record.encodedWordLeBits(), instruction)
        // A64's branch/exception/system major class cannot acquire fallthrough merely because
        // the backend supplied a non-control mnemonic. Other major classes cannot write PC;
        // their register/memory effects are still adjudicated by the specialized proof owner.
        if (record.encodedWordLeBits() and 0x1c000000 == 0x14000000) return strict
        return CodeInstructionEffect.PreserveGprs
    }

    /** Strict semantics for structural caller rules. Specialized task paths keep their existing modes. */
    fun genericEffect(record: CodeWordRecord): CodeInstructionEffect {
        val instruction = (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
            ?: return effect(record, true)
        val word = record.encodedWordLeBits()
        val pc = record.textRelativePc().toBits()
        val operands = instruction.operands()
        if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.LDR) return genericLoad(word, instruction)
        if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.SUB)
            return addSubtract(word, instruction)
        if (instruction.mnemonic() in setOf(Aarch64Instruction.Mnemonic.B_COND,
                Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.CBNZ,
                Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.TBNZ,
                Aarch64Instruction.Mnemonic.BR, Aarch64Instruction.Mnemonic.BLR)) {
            val bits = Integer.toUnsignedLong(word)
            if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.BR ||
                instruction.mnemonic() == Aarch64Instruction.Mnemonic.BLR) {
                val register = operands.singleOrNull() as? Aarch64Instruction.Register ?: return shapeUnknown()
                val expected = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.BR) 0xd61f0000L else 0xd63f0000L
                if (bits and 0xfffffc1fL != expected || !plainGeneral(register) ||
                    register.width() != Aarch64Instruction.Width.X64 || register.number() != (word ushr 5 and 31))
                    return encodingUnknown()
                return CodeInstructionEffect.ControlFlow(if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.BR)
                    ControlFlowKind.INDIRECT_BRANCH else ControlFlowKind.INDIRECT_CALL)
            }
            val target = operands.lastOrNull() as? Aarch64Instruction.PcTarget ?: return shapeUnknown()
            val displacement: Long
            when (instruction.mnemonic()) {
                Aarch64Instruction.Mnemonic.B_COND -> {
                    if (operands.size != 1 || bits and 0xff000010L != 0x54000000L) return encodingUnknown()
                    displacement = ((word shl 8) shr 13).toLong() * 4L
                }
                Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.CBNZ -> {
                    val register = operands.firstOrNull() as? Aarch64Instruction.Register ?: return shapeUnknown()
                    val expected = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.CBZ) 0x34000000L else 0x35000000L
                    val width = if (bits ushr 31 == 0L) Aarch64Instruction.Width.W32 else Aarch64Instruction.Width.X64
                    if (operands.size != 2 || bits and 0x7f000000L != expected || !plainGeneral(register) ||
                        register.width() != width || register.number() != word and 31) return encodingUnknown()
                    displacement = ((word shl 8) shr 13).toLong() * 4L
                }
                else -> {
                    val register = operands.firstOrNull() as? Aarch64Instruction.Register ?: return shapeUnknown()
                    val bit = operands.getOrNull(1) as? Aarch64Instruction.Immediate ?: return shapeUnknown()
                    val expected = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.TBZ) 0x36000000L else 0x37000000L
                    val bitNumber = ((bits ushr 31) shl 5) or (bits ushr 19 and 31L)
                    if (operands.size != 3 || bits and 0x7f000000L != expected || !plainGeneral(register) ||
                        register.number() != word and 31 || bit.value() != bitNumber ||
                        register.width() != (if (bitNumber < 32) Aarch64Instruction.Width.W32 else Aarch64Instruction.Width.X64))
                        return encodingUnknown()
                    displacement = ((word shl 13) shr 18).toLong() * 4L
                }
            }
            return exactTarget(pc, displacement, target, ControlFlowKind.CONDITIONAL_BRANCH)
        }
        return recognized(pc, word, instruction, true)
    }

    private fun genericLoad(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        if (instruction.operands().size != 2) return shapeUnknown()
        val destination = instruction.operands()[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = instruction.operands()[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val width = when (word and 0xffc00000.toInt()) {
            0x39400000 -> 1; 0x79400000 -> 2; 0xb9400000.toInt() -> 4; 0xf9400000.toInt() -> 8
            else -> return encodingUnknown()
        }
        if (!plainGeneral(destination) || destination.number() != word and 31 ||
            destination.width() != (if (width == 8) Aarch64Instruction.Width.X64 else Aarch64Instruction.Width.W32) ||
            memory.base().number() != (word ushr 5 and 31) || memory.base().width() != Aarch64Instruction.Width.X64 ||
            memory.base().role() != (if ((word ushr 5 and 31) == 31) Aarch64Instruction.Role.STACK_POINTER else Aarch64Instruction.Role.GENERAL) ||
            !plain(memory.base()) || memory.index().isPresent || memory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
            memory.writeback() || memory.displacement() != (word ushr 10 and 0xfff).toLong() * width) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(destination, memory.base(), memory.displacement(), width, MemoryDirection.READ)
    }

    private fun recognized(pc: Long, word: Int,
        instruction: Aarch64Instruction, exactTargetWitness: Boolean,
        exactNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, exactX64TaskStoreWitness: Boolean = false, exactPiTopWitness: Boolean = false, exactListDeleteWitness: Boolean = false): CodeInstructionEffect {
        if (exactTargetWitness && instruction.mnemonic() !in TARGET_WITNESS_MNEMONICS)
            return unknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION)
        return when (instruction.mnemonic()) {
            Aarch64Instruction.Mnemonic.MOV -> move(word, instruction, exactTargetWitness || exactPiTopWitness || exactListDeleteWitness)
            Aarch64Instruction.Mnemonic.STP -> storePair(word, instruction, exactTargetWitness)
            Aarch64Instruction.Mnemonic.MOVZ,
            Aarch64Instruction.Mnemonic.MOVN,
            Aarch64Instruction.Mnemonic.MOVK -> moveWide(word, instruction)
            Aarch64Instruction.Mnemonic.ADD -> addSubtractImmediate(word, instruction)
            Aarch64Instruction.Mnemonic.SUB -> addSubtract(word, instruction)
            Aarch64Instruction.Mnemonic.CMP -> compare(word, instruction)
            Aarch64Instruction.Mnemonic.ADRP -> adrp(pc, word, instruction)
            Aarch64Instruction.Mnemonic.MRS -> systemRegisterWrite(word, instruction,
                exactTargetWitness)
            Aarch64Instruction.Mnemonic.LDR -> if (exactListDeleteWitness) listDeleteLoad(word, instruction) else if (exactPiTopWitness) piTopMemoryAccess(word, instruction, MemoryDirection.READ) else if (exactTargetWitness)
                targetWitnessLoad(word, instruction) else if (exactNormalPrioMemory) normalPrioLoad(word, instruction) else baseMemoryAccess(instruction)
            Aarch64Instruction.Mnemonic.STLR -> baseMemoryAccess(instruction)
            Aarch64Instruction.Mnemonic.LDAR -> acquireLoad(word, instruction)
            Aarch64Instruction.Mnemonic.LDRSW -> signedWordLoad(word, instruction)
            Aarch64Instruction.Mnemonic.STR -> if (exactListDeleteWitness) listDeleteStore(word, instruction) else if (exactPiTopWitness) piTopMemoryAccess(word, instruction, MemoryDirection.WRITE) else if (exactTargetWitness)
                targetWitnessStore(word, instruction) else if (exactX64TaskStoreWitness) exactX64TaskStore(word, instruction) else store(word, instruction, exactNormalPrioMemory)
            Aarch64Instruction.Mnemonic.B,
            Aarch64Instruction.Mnemonic.B_COND,
            Aarch64Instruction.Mnemonic.CBZ,
            Aarch64Instruction.Mnemonic.CBNZ,
            Aarch64Instruction.Mnemonic.TBZ,
            Aarch64Instruction.Mnemonic.TBNZ,
            Aarch64Instruction.Mnemonic.BR,
            Aarch64Instruction.Mnemonic.BL,
            Aarch64Instruction.Mnemonic.BLR,
            Aarch64Instruction.Mnemonic.RET -> controlFlow(pc, word, instruction,
                exactTargetWitness || exactPiTopWitness)
            Aarch64Instruction.Mnemonic.BRK -> brk(word, instruction)
            Aarch64Instruction.Mnemonic.PACIASP -> fixedPointerAuthentication(
                word, instruction, PACIASP_WORD)
            Aarch64Instruction.Mnemonic.AUTIASP -> fixedPointerAuthentication(
                word, instruction, AUTIASP_WORD)
            Aarch64Instruction.Mnemonic.BTI -> fixedBti(word, instruction)
            Aarch64Instruction.Mnemonic.PRFM -> prefetch(word, instruction)
            Aarch64Instruction.Mnemonic.LDXR -> loadExclusive(word, instruction)
            Aarch64Instruction.Mnemonic.CASA -> if (atomicTaskWitness) compareAndSwapAcquire(word, instruction) else unknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION)
            Aarch64Instruction.Mnemonic.STXR -> storeExclusive(word, instruction)
            Aarch64Instruction.Mnemonic.BICS -> logicalShiftedRegister(
                word, instruction, BICS_X_ZERO_SHIFT_CLASS, Aarch64Instruction.Width.X64, true)
            Aarch64Instruction.Mnemonic.ORR -> orr(word, instruction)
            Aarch64Instruction.Mnemonic.AND -> logicalImmediateAnd(word, instruction)
            Aarch64Instruction.Mnemonic.STLXR -> storeReleaseExclusive(word, instruction)
            Aarch64Instruction.Mnemonic.DMB -> dataMemoryBarrier(word, instruction)
            Aarch64Instruction.Mnemonic.LDP -> loadPair(word, instruction)
            else -> unknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION)
        }
    }

    private fun move(word: Int, instruction: Aarch64Instruction,
        exactTargetWitness: Boolean): CodeInstructionEffect {
        val operands = instruction.operands()
        val source = operands.getOrNull(1) as? Aarch64Instruction.Register
        if (word == MOV_X29_SP_ALIAS_WORD || source?.role() == Aarch64Instruction.Role.STACK_POINTER)
            return stackFrameMove(word, instruction)
        return if (source?.role() == Aarch64Instruction.Role.ZERO)
            zeroSourceMove(word, instruction) else registerCopy(word, instruction,
                exactTargetWitness)
    }

    private fun stackFrameMove(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (word != MOV_X29_SP_ALIAS_WORD || !plainGeneral(destination) ||
            destination.number() != 29 || destination.width() != Aarch64Instruction.Width.X64 ||
            !plain(source) || source.number() != 31 ||
            source.width() != Aarch64Instruction.Width.X64 ||
            source.role() != Aarch64Instruction.Role.STACK_POINTER) return encodingUnknown()
        return CodeInstructionEffect.GprWrites(setOf(29))
    }

    private fun fixedBti(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        if (instruction.operands().isNotEmpty()) return shapeUnknown()
        if (word != BTI_C_WORD) return encodingUnknown()
        return CodeInstructionEffect.PreserveGprs
    }

    private fun storePair(word: Int, instruction: Aarch64Instruction,
        exactTargetWitness: Boolean): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val first = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val second = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[2] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val expectedDisplacement = when (word) {
            STP_X29_X30_SP_PRE16_WORD -> -16L
            STP_X29_X30_SP_PRE32_WORD -> if (exactTargetWitness) -32L else null
            else -> null
        }
        if (expectedDisplacement == null ||
            !encodedValueRegister(first, 29, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(second, 30, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, 31, expectedDisplacement,
                Aarch64Instruction.Addressing.PRE_INDEX, true))
            return encodingUnknown()
        return CodeInstructionEffect.PreserveGprs
    }

    private fun targetWitnessStore(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        return when (word) {
            STR_X30_X18_POST8_WORD -> {
                if (!encodedValueRegister(value, 30, Aarch64Instruction.Width.X64) ||
                    !encodedBaseMemory(memory, 18, 8,
                        Aarch64Instruction.Addressing.POST_INDEX, true)) return encodingUnknown()
                CodeInstructionEffect.GprWrites(setOf(18))
            }
            STR_X19_SP_OFFSET16_WORD -> {
                if (!encodedValueRegister(value, 19, Aarch64Instruction.Width.X64) ||
                    !encodedBaseMemory(memory, 31, 16,
                        Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
                CodeInstructionEffect.PreserveGprs
            }
            else -> encodingUnknown()
        }
    }

    private fun listDeleteLoad(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and 0xffc00000L != 0xf9400000L) return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 8L
        if (rawBase != 0 || !encodedValueRegister(value, rawValue,
                Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, 0, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement, 8,
            MemoryDirection.READ)
    }

    private fun listDeleteStore(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and 0xffc00000L != 0xf9000000L) return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 8L
        if (!encodedValueRegister(value, rawValue, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement, 8,
            MemoryDirection.WRITE)
    }

    private fun targetWitnessLoad(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        return when (word) {
            LDR_X19_SP_OFFSET16_WORD -> {
                if (!encodedValueRegister(destination, 19, Aarch64Instruction.Width.X64) ||
                    !encodedBaseMemory(memory, 31, 16,
                        Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
                CodeInstructionEffect.GprWrites(setOf(19))
            }
            LDR_X30_X18_PRE8_WORD -> {
                if (!encodedValueRegister(destination, 30, Aarch64Instruction.Width.X64) ||
                    !encodedBaseMemory(memory, 18, -8,
                        Aarch64Instruction.Addressing.PRE_INDEX, true)) return encodingUnknown()
                CodeInstructionEffect.GprWrites(setOf(18, 30))
            }
            else -> encodingUnknown()
        }
    }

    private fun zeroSourceMove(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (!plainValueRegister(destination) || destination.width() != Aarch64Instruction.Width.W32 ||
            !plain(source) || source.number() != 31 ||
            source.width() != Aarch64Instruction.Width.W32 ||
            source.role() != Aarch64Instruction.Role.ZERO) return shapeUnknown()
        if (word and MOV_W_ZERO_CLASS_MASK != MOV_W_ZERO_CLASS ||
            !encodedValueRegister(destination, word and 0x1f, Aarch64Instruction.Width.W32))
            return encodingUnknown()
        return CodeInstructionEffect.GprWrites(tracked(destination))
    }

    private fun registerCopy(word: Int,
        instruction: Aarch64Instruction, exactTargetWitness: Boolean,
        exactNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, exactX64TaskStoreWitness: Boolean = false, exactPiTopWitness: Boolean = false): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (!plainGeneral(destination) || !plainGeneral(source) || destination.width() != source.width())
            return shapeUnknown()
        val expectedClass = when (destination.width()) {
            Aarch64Instruction.Width.W32 -> MOV_W_REGISTER_CLASS
            Aarch64Instruction.Width.X64 -> MOV_X_REGISTER_CLASS
        }
        if (exactTargetWitness && (word and MOV_REGISTER_CLASS_MASK != expectedClass ||
            word ushr 16 and 0x1f != source.number() || word and 0x1f != destination.number()))
            return encodingUnknown()
        return CodeInstructionEffect.RegisterCopy(destination, source,
            destination.width() == Aarch64Instruction.Width.W32)
    }

    private fun moveWide(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val immediate = operands[1] as? Aarch64Instruction.MoveWideImmediate ?: return shapeUnknown()
        if (!plainGeneral(destination)) return shapeUnknown()
        val widthBits = if (destination.width() == Aarch64Instruction.Width.W32) 32 else 64
        if (immediate.shift() >= widthBits) return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        val bits = Integer.toUnsignedLong(word)
        if (bits and MOVE_WIDE_CLASS_MASK != MOVE_WIDE_CLASS) return encodingUnknown()
        val rawWidth = if (bits ushr 31 == 0L) Aarch64Instruction.Width.W32
            else Aarch64Instruction.Width.X64
        val rawKind = when ((bits ushr 29 and 0x3L).toInt()) {
            0 -> MoveWideKind.NOT
            2 -> MoveWideKind.ZERO
            3 -> MoveWideKind.KEEP
            else -> return encodingUnknown()
        }
        val rawShift = (bits ushr 21 and 0x3L).toInt() * 16
        val rawImmediate = (bits ushr 5 and 0xffffL).toInt()
        val rawDestination = (bits and 0x1fL).toInt()
        val widthMask = if (widthBits == 32) 0xffffffffL else -1L
        val laneMask = 0xffffL shl immediate.shift()
        val laneValue = (immediate.imm16().toLong() shl immediate.shift()) and laneMask
        val kind = when (instruction.mnemonic()) {
            Aarch64Instruction.Mnemonic.MOVZ -> MoveWideKind.ZERO
            Aarch64Instruction.Mnemonic.MOVN -> MoveWideKind.NOT
            Aarch64Instruction.Mnemonic.MOVK -> MoveWideKind.KEEP
            else -> error("move-wide dispatch")
        }
        if (rawWidth != destination.width() || rawKind != kind ||
            rawShift != immediate.shift() || rawImmediate != immediate.imm16() ||
            !encodedValueRegister(destination, rawDestination, rawWidth)) return encodingUnknown()
        val valueBits = when (kind) {
            MoveWideKind.ZERO -> laneValue and widthMask
            MoveWideKind.NOT -> widthMask xor laneValue
            MoveWideKind.KEEP -> laneValue
        }
        val upperZeroMask = if (widthBits == 32) -0x100000000L else 0L
        val writeMask = if (kind == MoveWideKind.KEEP) laneMask or upperZeroMask else -1L
        return CodeInstructionEffect.MoveWideWrite(destination, kind, valueBits, writeMask,
            immediate.shift())
    }

    private fun addSubtractImmediate(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val immediate = operands[2] as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        if (!plainAddSubtractRegister(destination) || !plainAddSubtractRegister(source) ||
            destination.width() != source.width() || immediate.value() !in 0L..0xfffL)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)

        // ADD/SUB (immediate): sf:31, op:30, S:29, 10001:28..24, bit23:0,
        // sh:22, imm12:21..10, Rn:9..5, Rd:4..0. This effect intentionally accepts
        // only sh=0 because the typed projection carries imm12 but not the shift.
        if (word and ADD_SUB_IMMEDIATE_CLASS_MASK != ADD_SUB_IMMEDIATE_CLASS)
            return encodingUnknown()
        if ((word ushr 23) and 1 != 0) return encodingUnknown()
        if ((word ushr 22) and 1 != 0)
            return unknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION)
        val rawOperation = if ((word ushr 30) and 1 == 0) ArithmeticKind.ADD else ArithmeticKind.SUB
        val typedOperation = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.ADD)
            ArithmeticKind.ADD else ArithmeticKind.SUB
        val rawWidth = if ((word ushr 31) and 1 == 0) Aarch64Instruction.Width.W32
            else Aarch64Instruction.Width.X64
        val rawImmediate = (word ushr 10) and 0xfff
        val rawSource = (word ushr 5) and 0x1f
        val rawDestination = word and 0x1f
        if (rawOperation != typedOperation || rawWidth != destination.width() ||
            rawImmediate.toLong() != immediate.value() ||
            !encodedAddSubtractRegister(destination, rawDestination, rawWidth) ||
            !encodedAddSubtractRegister(source, rawSource, rawWidth)) return encodingUnknown()

        return CodeInstructionEffect.AddSubtractImmediate(destination, source, typedOperation,
            immediate.value(), 0)
    }

    private fun addSubtract(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect =
        if (instruction.operands().getOrNull(2) is Aarch64Instruction.Register)
            subtractShiftedRegister(word, instruction)
        else addSubtractImmediate(word, instruction)

    private fun subtractShiftedRegister(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val left = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val right = operands[2] as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (!plainValueRegister(destination) || !plainValueRegister(left) ||
            !plainValueRegister(right) || destination.width() != Aarch64Instruction.Width.X64 ||
            left.width() != Aarch64Instruction.Width.X64 ||
            right.width() != Aarch64Instruction.Width.X64) return shapeUnknown()
        if (word and SUB_X_SHIFTED_ZERO_CLASS_MASK != SUB_X_SHIFTED_ZERO_CLASS ||
            !encodedValueRegister(destination, word and 0x1f, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(left, word ushr 5 and 0x1f, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(right, word ushr 16 and 0x1f, Aarch64Instruction.Width.X64))
            return encodingUnknown()
        return CodeInstructionEffect.GprWrites(tracked(destination))
    }

    private fun compare(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val left = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val right = operands[1]
        if (!plain(left)) return shapeUnknown()
        return when (right) {
            is Aarch64Instruction.Register -> {
                if (!plainValueRegister(left) || !plainValueRegister(right) ||
                    left.width() != right.width()) return shapeUnknown()
                val expected = if (left.width() == Aarch64Instruction.Width.W32)
                    CMP_W_REGISTER_CLASS else CMP_X_REGISTER_CLASS
                if (word and CMP_REGISTER_CLASS_MASK != expected ||
                    !encodedValueRegister(left, word ushr 5 and 0x1f, left.width()) ||
                    !encodedValueRegister(right, word ushr 16 and 0x1f, left.width()))
                    return encodingUnknown()
                CodeInstructionEffect.PreserveGprs
            }
            is Aarch64Instruction.Immediate -> {
                if (right.value() != 0L || left.role() == Aarch64Instruction.Role.ZERO ||
                    left.width() !in setOf(Aarch64Instruction.Width.W32,
                        Aarch64Instruction.Width.X64))
                    return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
                val expected = if (left.width() == Aarch64Instruction.Width.W32)
                    CMP_W_IMMEDIATE_ZERO_CLASS else CMP_X_IMMEDIATE_ZERO_CLASS
                if (word and CMP_IMMEDIATE_ZERO_MASK != expected ||
                    !encodedAddSubtractRegister(left, word ushr 5 and 0x1f, left.width()))
                    return encodingUnknown()
                CodeInstructionEffect.PreserveGprs
            }
            else -> shapeUnknown()
        }
    }

    private fun adrp(pc: Long, word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val target = operands[1] as? Aarch64Instruction.PcTarget ?: return shapeUnknown()
        if (!plainValueRegister(destination) || destination.width() != Aarch64Instruction.Width.X64)
            return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and ADRP_CLASS_MASK != ADRP_CLASS ||
            !encodedValueRegister(destination, word and 0x1f, Aarch64Instruction.Width.X64))
            return encodingUnknown()
        var immediate = ((bits ushr 29) and 0x3L) or
            ((((bits ushr 5) and 0x7ffffL)) shl 2)
        if (immediate and 0x100000L != 0L) immediate -= 0x200000L
        val base = pc and -0x1000L
        val offset = immediate shl 12
        val rawTarget = base + offset
        if (if (offset >= 0) java.lang.Long.compareUnsigned(rawTarget, base) < 0
            else java.lang.Long.compareUnsigned(rawTarget, base) > 0)
            return unknown(UnknownEffectReason.ADDRESS_OVERFLOW)
        if (target.address().toBits() != rawTarget) return encodingUnknown()
        return CodeInstructionEffect.GprWrites(tracked(destination))
    }

    private fun systemRegisterWrite(word: Int,
        instruction: Aarch64Instruction, exactTargetWitness: Boolean,
        exactNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, exactX64TaskStoreWitness: Boolean = false, exactPiTopWitness: Boolean = false): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.SystemRegister ?: return shapeUnknown()
        if (!plainGeneral(destination) || destination.width() != Aarch64Instruction.Width.X64)
            return shapeUnknown()
        if (exactTargetWitness) {
            if (source.name() != Aarch64Instruction.SystemRegisterName.SP_EL0)
                return unknown(UnknownEffectReason.UNSUPPORTED_INSTRUCTION)
            if (word and MRS_SP_EL0_MASK != MRS_SP_EL0_CLASS ||
                word and 0x1f != destination.number()) return encodingUnknown()
        }
        return CodeInstructionEffect.RegisterWrite(destination, source.name())
    }

    private fun baseMemoryAccess(instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val valueRegister = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        if (!plainValueRegister(valueRegister) || !plainBase(memory.base()) ||
            memory.index().isPresent || memory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
            memory.writeback()) return shapeUnknown()
        val direction = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.LDR)
            MemoryDirection.READ else MemoryDirection.WRITE
        val widthBytes = if (valueRegister.width() == Aarch64Instruction.Width.W32) 4 else 8
        return CodeInstructionEffect.BaseMemoryAccess(valueRegister, memory.base(),
            memory.displacement(), widthBytes, direction)
    }

    private fun acquireLoad(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val effect = baseMemoryAccess(instruction) as? CodeInstructionEffect.BaseMemoryAccess
            ?: return shapeUnknown()
        if (effect.direction != MemoryDirection.WRITE || effect.displacement != 0L)
            return shapeUnknown()
        val expected = if (effect.valueRegister.width() == Aarch64Instruction.Width.W32)
            0x88dffc00L else 0xc8dffc00L
        val bits = Integer.toUnsignedLong(word)
        if (bits and 0xfffffc00L != expected ||
            bits and 0x1fL != effect.valueRegister.number().toLong() ||
            bits ushr 5 and 0x1fL != effect.base.number().toLong()) return encodingUnknown()
        return effect.copy(direction = MemoryDirection.READ)
    }

    private fun signedWordLoad(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        if (!plainValueRegister(destination) || destination.width() != Aarch64Instruction.Width.X64 ||
            !plainBase(memory.base()) || memory.index().isPresent ||
            memory.addressing() != Aarch64Instruction.Addressing.OFFSET || memory.writeback())
            return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and LDRSW_UNSIGNED_CLASS_MASK != LDRSW_UNSIGNED_CLASS) return encodingUnknown()
        val rawDestination = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 4L
        if (!encodedValueRegister(destination, rawDestination, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.SignedWordLoad(destination, memory.base(), rawDisplacement)
    }

    private fun store(word: Int, instruction: Aarch64Instruction,
        exactNormalPrioMemory: Boolean): CodeInstructionEffect {
        val bits = Integer.toUnsignedLong(word)
        val rawNormalPrioStore =
            bits and STR_W_UNSIGNED_CLASS_MASK == STR_W_UNSIGNED_CLASS
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val typedNormalPrioStore = value.width() == Aarch64Instruction.Width.W32 &&
            memory.addressing() == Aarch64Instruction.Addressing.OFFSET && !memory.writeback()
        if (exactNormalPrioMemory && (rawNormalPrioStore || typedNormalPrioStore)) {
            if (!plainValueRegister(value) || value.role() != Aarch64Instruction.Role.GENERAL ||
                value.width() != Aarch64Instruction.Width.W32 ||
                !plainBase(memory.base()) || memory.base().role() != Aarch64Instruction.Role.GENERAL ||
                memory.index().isPresent ||
                memory.addressing() != Aarch64Instruction.Addressing.OFFSET || memory.writeback())
                return shapeUnknown()
            if (!rawNormalPrioStore)
                return encodingUnknown()
            val rawValue = (bits and 0x1fL).toInt()
            val rawBase = (bits ushr 5 and 0x1fL).toInt()
            val rawDisplacement = (bits ushr 10 and 0xfffL) * 4L
            if (rawValue == 31 || rawBase == 31 || !encodedValueRegister(value, rawValue,
                    Aarch64Instruction.Width.W32) ||
                !encodedBaseMemory(memory, rawBase, rawDisplacement,
                    Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
            return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement,
                4, MemoryDirection.WRITE)
        }
        if (memory.addressing() != Aarch64Instruction.Addressing.PRE_INDEX || !memory.writeback())
            return baseMemoryAccess(instruction)
        if (bits and STR_W_PRE_INDEX_CLASS_MASK != STR_W_PRE_INDEX_CLASS)
            return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        var displacement = bits ushr 12 and 0x1ffL
        if (displacement and 0x100L != 0L) displacement -= 0x200L
        if (!encodedValueRegister(value, rawValue, Aarch64Instruction.Width.W32) ||
            !encodedBaseMemory(memory, rawBase, displacement,
                Aarch64Instruction.Addressing.PRE_INDEX, true)) return encodingUnknown()
        if (rawBase != 31 && rawBase == rawValue)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.BaseWriteback(tracked(memory.base()), displacement)
    }

    fun classifyPiBlockedOnStore(record: CodeWordRecord): CodePiBlockedOnStoreClassification {
        val bits = Integer.toUnsignedLong(record.encodedWordLeBits())
        val rawCandidate = bits and STR_X_UNSIGNED_CLASS_MASK == STR_X_UNSIGNED_CLASS &&
            (bits and 0x1fL).toInt() == 1 && (bits ushr 5 and 0x1fL).toInt() == 2
        val instruction = (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
        val operands = instruction?.operands().orEmpty()
        val value = operands.getOrNull(0) as? Aarch64Instruction.Register
        val memory = operands.getOrNull(1) as? Aarch64Instruction.Memory
        val typedCandidate = instruction?.mnemonic() == Aarch64Instruction.Mnemonic.STR &&
            operands.size == 2 && value?.number() == 1 &&
            value.width() == Aarch64Instruction.Width.X64 &&
            value.role() == Aarch64Instruction.Role.GENERAL &&
            memory?.base()?.number() == 2 &&
            memory.base().width() == Aarch64Instruction.Width.X64 &&
            memory.base().role() == Aarch64Instruction.Role.GENERAL &&
            memory.addressing() == Aarch64Instruction.Addressing.OFFSET && !memory.writeback()
        if (!rawCandidate && !typedCandidate) return CodePiBlockedOnStoreClassification.NotTarget
        if (!rawCandidate || !typedCandidate)
            return CodePiBlockedOnStoreClassification.Contradictory
        return when (val effect = piBlockedOnStore(record.encodedWordLeBits(), instruction)) {
            is CodeInstructionEffect.BaseMemoryAccess ->
                CodePiBlockedOnStoreClassification.Exact(effect)
            else -> CodePiBlockedOnStoreClassification.Contradictory
        }
    }

    private fun piBlockedOnStore(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 8L
        if (bits and STR_X_UNSIGNED_CLASS_MASK != STR_X_UNSIGNED_CLASS ||
            rawValue != 1 || rawBase != 2 ||
            !encodedValueRegister(value, rawValue, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement, 8,
            MemoryDirection.WRITE)
    }

    private fun controlFlow(pc: Long, word: Int,
        instruction: Aarch64Instruction, exactTargetWitness: Boolean,
        exactNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, exactX64TaskStoreWitness: Boolean = false, exactPiTopWitness: Boolean = false): CodeInstructionEffect {
        val operands = instruction.operands()
        val kind = when (instruction.mnemonic()) {
            Aarch64Instruction.Mnemonic.B -> if (exactTargetWitness)
                return directBranch(pc, word, operands)
            else if (singleTarget(operands)) ControlFlowKind.DIRECT_BRANCH else null
            Aarch64Instruction.Mnemonic.BL -> return directCall(pc, word, operands)
            Aarch64Instruction.Mnemonic.B_COND ->
                if (singleTarget(operands)) ControlFlowKind.CONDITIONAL_BRANCH else null
            Aarch64Instruction.Mnemonic.CBZ -> if (exactTargetWitness)
                return compareAndBranchZero(pc, word, operands)
            else if (registerTarget(operands)) ControlFlowKind.CONDITIONAL_BRANCH else null
            Aarch64Instruction.Mnemonic.CBNZ ->
                if (registerTarget(operands)) ControlFlowKind.CONDITIONAL_BRANCH else null
            Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.TBNZ ->
                if (testBitTarget(operands)) ControlFlowKind.CONDITIONAL_BRANCH else null
            Aarch64Instruction.Mnemonic.BR ->
                if (singleControlRegister(operands)) ControlFlowKind.INDIRECT_BRANCH else null
            Aarch64Instruction.Mnemonic.BLR ->
                if (singleControlRegister(operands)) ControlFlowKind.INDIRECT_CALL else null
            Aarch64Instruction.Mnemonic.RET -> if (exactTargetWitness)
                return returnX30(word, operands)
            else if (singleControlRegister(operands)) ControlFlowKind.RETURN else null
            else -> null
        }
        return kind?.let { CodeInstructionEffect.ControlFlow(it) } ?: shapeUnknown()
    }

    private fun directBranch(pc: Long, word: Int,
        operands: List<Aarch64Instruction.Operand>): CodeInstructionEffect {
        val target = operands.singleOrNull() as? Aarch64Instruction.PcTarget ?: return shapeUnknown()
        return exactPcRelativeTarget(pc, word, target, B_CLASS_MASK, B_CLASS,
            ControlFlowKind.DIRECT_BRANCH)
    }

    private fun compareAndBranchZero(pc: Long, word: Int,
        operands: List<Aarch64Instruction.Operand>): CodeInstructionEffect {
        if (operands.size != 2) return shapeUnknown()
        val register = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val target = operands[1] as? Aarch64Instruction.PcTarget ?: return shapeUnknown()
        if (!plainGeneral(register) || register.width() != Aarch64Instruction.Width.X64)
            return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and CBZ_X_CLASS_MASK != CBZ_X_CLASS ||
            bits and 0x1fL != register.number().toLong()) return encodingUnknown()
        var immediate = bits ushr 5 and 0x7ffffL
        if (immediate and 0x40000L != 0L) immediate -= 0x80000L
        return exactTarget(pc, immediate * 4L, target, ControlFlowKind.CONDITIONAL_BRANCH)
    }

    private fun returnX30(word: Int,
        operands: List<Aarch64Instruction.Operand>): CodeInstructionEffect {
        val register = operands.singleOrNull() as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (!plainGeneral(register) || register.width() != Aarch64Instruction.Width.X64 ||
            register.number() != 30) return shapeUnknown()
        if (word != RET_X30_WORD) return encodingUnknown()
        return CodeInstructionEffect.ControlFlow(ControlFlowKind.RETURN)
    }

    private fun directCall(pc: Long, word: Int,
        operands: List<Aarch64Instruction.Operand>): CodeInstructionEffect {
        val target = operands.singleOrNull() as? Aarch64Instruction.PcTarget ?: return shapeUnknown()
        return exactPcRelativeTarget(pc, word, target, BL_CLASS_MASK, BL_CLASS,
            ControlFlowKind.DIRECT_CALL)
    }

    private fun exactPcRelativeTarget(pc: Long, word: Int,
        target: Aarch64Instruction.PcTarget, classMask: Long, instructionClass: Long,
        kind: ControlFlowKind): CodeInstructionEffect {
        val bits = Integer.toUnsignedLong(word)
        if (bits and classMask != instructionClass) return encodingUnknown()
        val immediate = ((word and 0x03ff_ffff) shl 6 shr 6).toLong()
        return exactTarget(pc, immediate * 4L, target, kind)
    }

    private fun exactTarget(pc: Long, offset: Long, target: Aarch64Instruction.PcTarget,
        kind: ControlFlowKind): CodeInstructionEffect {
        val rawTarget = pc + offset
        if (if (offset >= 0) java.lang.Long.compareUnsigned(rawTarget, pc) < 0
            else java.lang.Long.compareUnsigned(rawTarget, pc) > 0)
            return unknown(UnknownEffectReason.ADDRESS_OVERFLOW)
        if (target.address().toBits() != rawTarget) return encodingUnknown()
        return CodeInstructionEffect.ControlFlow(kind)
    }

    private fun brk(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val immediate = instruction.operands().singleOrNull()
            as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and BRK_CLASS_MASK != BRK_CLASS ||
            immediate.value() != (bits ushr 5 and 0xffffL)) return encodingUnknown()
        return CodeInstructionEffect.ControlFlow(ControlFlowKind.EXCEPTION)
    }

    private fun fixedPointerAuthentication(word: Int, instruction: Aarch64Instruction,
        expectedWord: Int): CodeInstructionEffect {
        if (instruction.operands().isNotEmpty()) return shapeUnknown()
        if (word != expectedWord) return encodingUnknown()
        return CodeInstructionEffect.GprWrites(setOf(30))
    }

    private fun prefetch(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val operation = operands[0] as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and PRFM_CLASS_MASK != PRFM_CLASS) return encodingUnknown()
        val rawOperation = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 8L
        if (operation.value() != rawOperation.toLong() ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.PreserveGprs
    }

    private fun loadExclusive(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val width = when (bits and LDXR_CLASS_MASK) {
            LDXR_W_CLASS -> Aarch64Instruction.Width.W32
            LDXR_X_CLASS -> Aarch64Instruction.Width.X64
            else -> return encodingUnknown()
        }
        val rawDestination = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        if (!encodedValueRegister(destination, rawDestination, width) ||
            !encodedBaseMemory(memory, rawBase, 0, Aarch64Instruction.Addressing.OFFSET, false))
            return encodingUnknown()
        return CodeInstructionEffect.ExclusiveLoad(destination, memory.base(), width)
    }

    private fun storeExclusive(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val status = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val value = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[2] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val valueWidth = when (bits and STXR_CLASS_MASK) {
            STXR_W_CLASS -> Aarch64Instruction.Width.W32
            STXR_X_CLASS -> Aarch64Instruction.Width.X64
            else -> return encodingUnknown()
        }
        val rawStatus = (bits ushr 16 and 0x1fL).toInt()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        if (!encodedValueRegister(status, rawStatus, Aarch64Instruction.Width.W32) ||
            !encodedValueRegister(value, rawValue, valueWidth) ||
            !encodedBaseMemory(memory, rawBase, 0, Aarch64Instruction.Addressing.OFFSET, false))
            return encodingUnknown()
        if (rawStatus == rawValue || rawStatus == rawBase && rawBase != 31)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.ExclusiveStore(status, value, memory.base(), valueWidth)
    }

    private fun logicalShiftedRegister(word: Int, instruction: Aarch64Instruction,
        expectedClass: Long, width: Aarch64Instruction.Width,
        allowZeroDestination: Boolean): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val left = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val right = operands[2] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and LOGICAL_SHIFTED_ZERO_MASK != expectedClass) return encodingUnknown()
        val rawDestination = (bits and 0x1fL).toInt()
        val rawLeft = (bits ushr 5 and 0x1fL).toInt()
        val rawRight = (bits ushr 16 and 0x1fL).toInt()
        if (!encodedValueRegister(destination, rawDestination, width) ||
            !encodedValueRegister(left, rawLeft, width) ||
            !encodedValueRegister(right, rawRight, width)) return encodingUnknown()
        if (!allowZeroDestination && left.role() == Aarch64Instruction.Role.ZERO)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.GprWrites(tracked(destination))
    }

    private fun logicalImmediateOr(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val immediate = operands[2] as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val rawDestination = (bits and 0x1fL).toInt()
        val rawSource = (bits ushr 5 and 0x1fL).toInt()
        if (bits and ORR_X_IMMEDIATE_ONE_MASK != ORR_X_IMMEDIATE_ONE_CLASS ||
            rawDestination != rawSource || immediate.value() != 1L ||
            !encodedValueRegister(destination, rawDestination, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(source, rawSource, Aarch64Instruction.Width.X64) ||
            destination.role() != Aarch64Instruction.Role.GENERAL ||
            source.role() != Aarch64Instruction.Role.GENERAL) return encodingUnknown()
        return CodeInstructionEffect.LogicalImmediateOr(destination, source, 1L)
    }

    private fun orr(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        if (instruction.operands().getOrNull(2) is Aarch64Instruction.Immediate)
            return logicalImmediateOr(word, instruction)
        val operands = instruction.operands()
        val destination = operands.getOrNull(0) as? Aarch64Instruction.Register
            ?: return shapeUnknown()
        if (destination.width() == Aarch64Instruction.Width.W32)
            return logicalShiftedRegister(word, instruction, ORR_W_ZERO_SHIFT_CLASS,
                Aarch64Instruction.Width.W32, false)
        if (operands.size != 3) return shapeUnknown()
        val left = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val right = operands[2] as? Aarch64Instruction.Register ?: return shapeUnknown()
        if (!plainValueRegister(destination) || !plainValueRegister(left) ||
            destination.width() != Aarch64Instruction.Width.X64 ||
            left.width() != Aarch64Instruction.Width.X64 ||
            right.number() !in 0..31 || right.width() != Aarch64Instruction.Width.X64 ||
            right.role() == Aarch64Instruction.Role.STACK_POINTER ||
            right.extend() != Aarch64Instruction.Extend.none() ||
            right.shift() != Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32))
            return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and ORR_X_LSL32_MASK != ORR_X_LSL32_CLASS) return encodingUnknown()
        val rawDestination = (bits and 0x1fL).toInt()
        val rawLeft = (bits ushr 5 and 0x1fL).toInt()
        val rawRight = (bits ushr 16 and 0x1fL).toInt()
        if (!encodedValueRegister(destination, rawDestination, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(left, rawLeft, Aarch64Instruction.Width.X64) ||
            right.number() != rawRight || right.role() != if (rawRight == 31)
                Aarch64Instruction.Role.ZERO else Aarch64Instruction.Role.GENERAL)
            return encodingUnknown()
        if (left.role() == Aarch64Instruction.Role.ZERO)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.ShiftedOr(destination, left, right, 32)
    }

    private fun logicalImmediateAnd(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val destination = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val source = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val immediate = operands[2] as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and AND_X_MASK32_CLASS_MASK != AND_X_MASK32_CLASS) return encodingUnknown()
        val rawDestination = (bits and 0x1fL).toInt()
        val rawSource = (bits ushr 5 and 0x1fL).toInt()
        if (rawDestination == 31 || rawSource == 31 ||
            !encodedValueRegister(destination, rawDestination, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(source, rawSource, Aarch64Instruction.Width.X64) ||
            immediate.value() != 0xffff_ffffL) return encodingUnknown()
        return CodeInstructionEffect.GprWrites(setOf(rawDestination))
    }

    private fun storeReleaseExclusive(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val status = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val value = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[2] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and STLXR_CLASS_MASK != STLXR_X_CLASS) return encodingUnknown()
        val rawStatus = (bits ushr 16 and 0x1fL).toInt()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        if (!encodedValueRegister(status, rawStatus, Aarch64Instruction.Width.W32) ||
            !encodedValueRegister(value, rawValue, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, 0, Aarch64Instruction.Addressing.OFFSET, false))
            return encodingUnknown()
        if (rawStatus == rawValue || rawStatus == rawBase && rawBase != 31)
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.GprWrites(tracked(status))
    }

    private fun dataMemoryBarrier(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val option = instruction.operands().singleOrNull()
            as? Aarch64Instruction.Immediate ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and DMB_CLASS_MASK != DMB_CLASS ||
            option.value() != (bits ushr 8 and 0xfL)) return encodingUnknown()
        return CodeInstructionEffect.PreserveGprs
    }

    private fun loadPair(word: Int, instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val first = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val second = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[2] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val addressing = when (bits and LDP_CLASS_MASK) {
            LDP_OFFSET_CLASS -> Aarch64Instruction.Addressing.OFFSET
            LDP_POST_INDEX_CLASS -> Aarch64Instruction.Addressing.POST_INDEX
            else -> return encodingUnknown()
        }
        val rawFirst = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawSecond = (bits ushr 10 and 0x1fL).toInt()
        var rawImmediate = bits ushr 15 and 0x7fL
        if (rawImmediate and 0x40L != 0L) rawImmediate -= 0x80L
        val displacement = rawImmediate * 8L
        if (!encodedValueRegister(first, rawFirst, Aarch64Instruction.Width.X64) ||
            !encodedValueRegister(second, rawSecond, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, displacement, addressing,
                addressing == Aarch64Instruction.Addressing.POST_INDEX)) return encodingUnknown()
        if (rawFirst == rawSecond || addressing == Aarch64Instruction.Addressing.POST_INDEX &&
            rawBase != 31 && (rawBase == rawFirst || rawBase == rawSecond))
            return unknown(UnknownEffectReason.INVALID_SEMANTIC_DETAIL)
        return CodeInstructionEffect.PairLoad(tracked(first), tracked(second), tracked(memory.base()),
            if (addressing == Aarch64Instruction.Addressing.POST_INDEX) displacement else null)
    }

    private fun singleTarget(operands: List<Aarch64Instruction.Operand>): Boolean =
        operands.size == 1 && operands[0] is Aarch64Instruction.PcTarget

    private fun registerTarget(operands: List<Aarch64Instruction.Operand>): Boolean =
        operands.size == 2 && (operands[0] as? Aarch64Instruction.Register)?.let(::plainValueRegister) == true &&
            operands[1] is Aarch64Instruction.PcTarget

    private fun testBitTarget(operands: List<Aarch64Instruction.Operand>): Boolean {
        if (operands.size != 3) return false
        val register = operands[0] as? Aarch64Instruction.Register ?: return false
        val bit = operands[1] as? Aarch64Instruction.Immediate ?: return false
        val limit = if (register.width() == Aarch64Instruction.Width.W32) 31L else 63L
        return plainValueRegister(register) && bit.value() in 0L..limit &&
            operands[2] is Aarch64Instruction.PcTarget
    }

    private fun singleControlRegister(operands: List<Aarch64Instruction.Operand>): Boolean =
        operands.size == 1 && (operands[0] as? Aarch64Instruction.Register)?.let {
            plainGeneral(it) && it.width() == Aarch64Instruction.Width.X64
        } == true

    private fun plainGeneral(register: Aarch64Instruction.Register): Boolean =
        register.role() == Aarch64Instruction.Role.GENERAL && plain(register)

    private fun plainValueRegister(register: Aarch64Instruction.Register): Boolean =
        register.role() != Aarch64Instruction.Role.STACK_POINTER && plain(register)

    private fun plainBase(register: Aarch64Instruction.Register): Boolean =
        register.width() == Aarch64Instruction.Width.X64 &&
            register.role() != Aarch64Instruction.Role.ZERO && plain(register)

    private fun plainAddSubtractRegister(register: Aarch64Instruction.Register): Boolean =
        register.role() != Aarch64Instruction.Role.ZERO && plain(register)

    private fun plain(register: Aarch64Instruction.Register): Boolean =
        register.shift() == Aarch64Instruction.Shift.none() &&
            register.extend() == Aarch64Instruction.Extend.none()

    private fun encodedAddSubtractRegister(register: Aarch64Instruction.Register, number: Int,
        width: Aarch64Instruction.Width): Boolean = register.number() == number && register.width() == width &&
        register.role() == if (number == 31) Aarch64Instruction.Role.STACK_POINTER
            else Aarch64Instruction.Role.GENERAL

    private fun encodedValueRegister(register: Aarch64Instruction.Register, number: Int,
        width: Aarch64Instruction.Width): Boolean = register.number() == number &&
        register.width() == width && plain(register) &&
        register.role() == if (number == 31) Aarch64Instruction.Role.ZERO
            else Aarch64Instruction.Role.GENERAL

    private fun encodedBaseMemory(memory: Aarch64Instruction.Memory, number: Int,
        displacement: Long, addressing: Aarch64Instruction.Addressing,
        writeback: Boolean): Boolean = memory.index().isEmpty &&
        memory.displacement() == displacement && memory.addressing() == addressing &&
        memory.writeback() == writeback && memory.base().let { base ->
            base.number() == number && base.width() == Aarch64Instruction.Width.X64 && plain(base) &&
                base.role() == if (number == 31) Aarch64Instruction.Role.STACK_POINTER
                    else Aarch64Instruction.Role.GENERAL
        }

    private fun tracked(register: Aarch64Instruction.Register): Set<Int> =
        if (register.role() == Aarch64Instruction.Role.GENERAL) setOf(register.number()) else emptySet()

    private fun shapeUnknown() = unknown(UnknownEffectReason.OPERAND_SHAPE)
    private fun encodingUnknown() = unknown(UnknownEffectReason.CONTRADICTORY_ENCODING)
    private fun unknown(reason: UnknownEffectReason) = CodeInstructionEffect.Unknown(reason)

    private const val ADD_SUB_IMMEDIATE_CLASS_MASK = 0x3f000000
    private const val ADD_SUB_IMMEDIATE_CLASS = 0x11000000
    private val MOV_REGISTER_CLASS_MASK = 0xffe0ffe0.toInt()
    private const val MOV_W_REGISTER_CLASS = 0x2a0003e0
    private val MOV_X_REGISTER_CLASS = 0xaa0003e0.toInt()
    private const val MOV_W_ZERO_CLASS_MASK = -0x20
    private const val MOV_W_ZERO_CLASS = 0x2a1f03e0
    private const val SUB_X_SHIFTED_ZERO_CLASS_MASK = -0x1f0400
    private const val SUB_X_SHIFTED_ZERO_CLASS = -0x35000000
    private val CMP_REGISTER_CLASS_MASK = 0xffe0fc1f.toInt()
    private const val CMP_W_REGISTER_CLASS = 0x6b00001f
    private const val CMP_X_REGISTER_CLASS = -0x14ffffe1
    private val CMP_IMMEDIATE_ZERO_MASK = 0xfffffc1f.toInt()
    private const val CMP_W_IMMEDIATE_ZERO_CLASS = 0x7100001f
    private const val CMP_X_IMMEDIATE_ZERO_CLASS = -0xeffffe1
    private const val ADRP_CLASS_MASK = 0x9f000000L
    private const val ADRP_CLASS = 0x90000000L
    private const val STR_X_UNSIGNED_CLASS_MASK = 0xffc00000L
    private const val STR_X_UNSIGNED_CLASS = 0xf9000000L
    private const val STR_W_PRE_INDEX_CLASS_MASK = 0xffe00c00L
    private const val STR_W_PRE_INDEX_CLASS = 0xb8000c00L
    private const val BRK_CLASS_MASK = 0xffe0001fL
    private const val BRK_CLASS = 0xd4200000L
    private val PACIASP_WORD = 0xd503233f.toInt()
    private val AUTIASP_WORD = 0xd50323bf.toInt()
    private val BTI_C_WORD = 0xd503245f.toInt()
    private const val PRFM_CLASS_MASK = 0xffc00000L
    private const val PRFM_CLASS = 0xf9800000L
    private const val LDXR_CLASS_MASK = 0xfffffc00L
    private const val LDXR_W_CLASS = 0x885f7c00L
    private const val LDXR_X_CLASS = 0xc85f7c00L
    private const val STXR_CLASS_MASK = 0xffe0fc00L
    private const val STXR_W_CLASS = 0x88007c00L
    private const val STXR_X_CLASS = 0xc8007c00L
    private const val LOGICAL_SHIFTED_ZERO_MASK = 0xffe0fc00L
    private const val BICS_X_ZERO_SHIFT_CLASS = 0xea200000L
    private const val ORR_W_ZERO_SHIFT_CLASS = 0x2a000000L
    private const val ORR_X_IMMEDIATE_ONE_MASK = 0xfffffc00L
    private const val ORR_X_IMMEDIATE_ONE_CLASS = 0xb2400000L
    private const val ORR_X_LSL32_MASK = 0xffe0fc00L
    private const val ORR_X_LSL32_CLASS = 0xaa008000L
    private const val LDR_X_UNSIGNED_CLASS_MASK = 0xffc00000L
    private const val LDRSW_UNSIGNED_CLASS_MASK = 0xffc00000L
    private const val LDRSW_UNSIGNED_CLASS = 0xb9800000L
    private const val MOVE_WIDE_CLASS_MASK = 0x1f800000L
    private const val MOVE_WIDE_CLASS = 0x12800000L
    private const val STLXR_CLASS_MASK = 0xffe0fc00L
    private const val STLXR_X_CLASS = 0xc800fc00L
    private const val DMB_CLASS_MASK = 0xfffff0ffL
    private const val DMB_CLASS = 0xd50330bfL
    private const val LDP_CLASS_MASK = 0xffc00000L
    private const val LDP_OFFSET_CLASS = 0xa9400000L
    private const val LDP_POST_INDEX_CLASS = 0xa8c00000L
    private val STP_X29_X30_SP_PRE16_WORD = 0xa9bf7bfd.toInt()
    private val STP_X29_X30_SP_PRE32_WORD = 0xa9be7bfd.toInt()
    private val STR_X30_X18_POST8_WORD = 0xf800865e.toInt()
    private val STR_X19_SP_OFFSET16_WORD = 0xf9000bf3.toInt()
    private val LDR_X19_SP_OFFSET16_WORD = 0xf9400bf3.toInt()
    private val LDR_X30_X18_PRE8_WORD = 0xf85f8e5e.toInt()
    private val MOV_X29_SP_ALIAS_WORD = 0x910003fd.toInt()
    private const val AND_X_MASK32_CLASS_MASK = 0xfffffc00L
    private const val AND_X_MASK32_CLASS = 0x92407c00L
    private const val MRS_SP_EL0_MASK = -0x20
    private val MRS_SP_EL0_CLASS = 0xd5384100.toInt()
    private const val CBZ_X_CLASS_MASK = 0xff000000L
    private const val CBZ_X_CLASS = 0xb4000000L
    private val RET_X30_WORD = 0xd65f03c0.toInt()
    private const val B_CLASS_MASK = 0xfc000000L
    private const val B_CLASS = 0x14000000L
    private const val BL_CLASS_MASK = 0xfc000000L
    private const val BL_CLASS = 0x94000000L
    private val TARGET_WITNESS_MNEMONICS = setOf(
        Aarch64Instruction.Mnemonic.PACIASP,
        Aarch64Instruction.Mnemonic.AUTIASP,
        Aarch64Instruction.Mnemonic.STP,
        Aarch64Instruction.Mnemonic.LDP,
        Aarch64Instruction.Mnemonic.MOV,
        Aarch64Instruction.Mnemonic.MOVZ,
        Aarch64Instruction.Mnemonic.MOVN,
        Aarch64Instruction.Mnemonic.MOVK,
        Aarch64Instruction.Mnemonic.MRS,
        Aarch64Instruction.Mnemonic.CBZ,
        Aarch64Instruction.Mnemonic.ADD,
        Aarch64Instruction.Mnemonic.AND,
        Aarch64Instruction.Mnemonic.BL,
        Aarch64Instruction.Mnemonic.B,
        Aarch64Instruction.Mnemonic.RET,
        Aarch64Instruction.Mnemonic.BTI,
        Aarch64Instruction.Mnemonic.STR,
        Aarch64Instruction.Mnemonic.LDR,
    )
    private fun normalPrioLoad(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val bits = Integer.toUnsignedLong(word)
        val rawNormalPrioLoad = bits and LDR_W_UNSIGNED_CLASS_MASK == LDR_W_UNSIGNED_CLASS
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val typedNormalPrioLoad = value.width() == Aarch64Instruction.Width.W32 &&
            memory.addressing() == Aarch64Instruction.Addressing.OFFSET && !memory.writeback()
        if (!rawNormalPrioLoad && !typedNormalPrioLoad) return baseMemoryAccess(instruction)
        if (!plainValueRegister(value) || value.role() != Aarch64Instruction.Role.GENERAL ||
            value.width() != Aarch64Instruction.Width.W32 ||
            !plainBase(memory.base()) || memory.base().role() != Aarch64Instruction.Role.GENERAL ||
            memory.index().isPresent ||
            memory.addressing() != Aarch64Instruction.Addressing.OFFSET || memory.writeback())
            return shapeUnknown()
        if (!rawNormalPrioLoad) return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = (bits ushr 10 and 0xfffL) * 4L
        if (rawValue == 31 || rawBase == 31 ||
            !encodedValueRegister(value, rawValue, Aarch64Instruction.Width.W32) ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement,
            4, MemoryDirection.READ)
    }

    private const val STR_W_UNSIGNED_CLASS_MASK = 0xffc00000L

    private const val STR_W_UNSIGNED_CLASS = 0xb9000000L

    private const val LDR_W_UNSIGNED_CLASS_MASK = 0xffc00000L

    private const val LDR_W_UNSIGNED_CLASS = 0xb9400000L


    private fun compareAndSwapAcquire(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 3) return shapeUnknown()
        val compareAndLoad = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val storeValue = operands[1] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[2] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and CASA_CLASS_MASK != CASA_W_ACQUIRE_CLASS) return encodingUnknown()
        val rawCompare = (bits ushr 16 and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawStore = (bits and 0x1fL).toInt()
        if (rawCompare == 31 || rawStore == 31 || rawBase == 31 ||
            !plainGeneral(compareAndLoad) || !plainGeneral(storeValue) ||
            compareAndLoad.width() != Aarch64Instruction.Width.W32 ||
            storeValue.width() != Aarch64Instruction.Width.W32 ||
            !encodedValueRegister(compareAndLoad, rawCompare, Aarch64Instruction.Width.W32) ||
            !encodedValueRegister(storeValue, rawStore, Aarch64Instruction.Width.W32) ||
            !encodedBaseMemory(memory, rawBase, 0,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(compareAndLoad, memory.base(), 0, 4,
            MemoryDirection.READ_WRITE, storeValue)
    }


    private const val CASA_CLASS_MASK = 0xffe0fc00L
    private const val CASA_W_ACQUIRE_CLASS = 0x88e07c00L

    private fun exactX64TaskStore(word: Int,
        instruction: Aarch64Instruction): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        if (bits and STR_X_UNSIGNED_CLASS_MASK != STR_X_UNSIGNED_CLASS) return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val rawDisplacement = Math.multiplyExact(bits ushr 10 and 0xfffL, 8L)
        if (rawBase == 31 ||
            !encodedValueRegister(value, rawValue, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, rawDisplacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), rawDisplacement, 8,
            MemoryDirection.WRITE)
    }



    private fun piTopMemoryAccess(word: Int, instruction: Aarch64Instruction,
        direction: MemoryDirection): CodeInstructionEffect {
        val operands = instruction.operands()
        if (operands.size != 2) return shapeUnknown()
        val value = operands[0] as? Aarch64Instruction.Register ?: return shapeUnknown()
        val memory = operands[1] as? Aarch64Instruction.Memory ?: return shapeUnknown()
        val bits = Integer.toUnsignedLong(word)
        val expectedClass = if (direction == MemoryDirection.READ)
            LDR_X_UNSIGNED_CLASS else STR_X_UNSIGNED_CLASS
        if (bits and X_UNSIGNED_CLASS_MASK != expectedClass) return encodingUnknown()
        val rawValue = (bits and 0x1fL).toInt()
        val rawBase = (bits ushr 5 and 0x1fL).toInt()
        val displacement = (bits ushr 10 and 0xfffL) * 8L
        if (rawValue == 31 ||
            !encodedValueRegister(value, rawValue, Aarch64Instruction.Width.X64) ||
            !encodedBaseMemory(memory, rawBase, displacement,
                Aarch64Instruction.Addressing.OFFSET, false)) return encodingUnknown()
        return CodeInstructionEffect.BaseMemoryAccess(value, memory.base(), displacement, 8,
            direction)
    }


    private const val X_UNSIGNED_CLASS_MASK = 0xffc00000L
    private const val LDR_X_UNSIGNED_CLASS = 0xf9400000L

}

internal sealed interface CodeInstructionEffect {
    data class RegisterWrite(val destination: Aarch64Instruction.Register,
        val systemRegister: Aarch64Instruction.SystemRegisterName) : CodeInstructionEffect
    data class RegisterCopy(val destination: Aarch64Instruction.Register,
        val source: Aarch64Instruction.Register, val zeroExtends: Boolean) : CodeInstructionEffect
    data class MoveWideWrite(val destination: Aarch64Instruction.Register, val kind: MoveWideKind,
        val valueBits: Long, val writeMask: Long, val shift: Int = 0) : CodeInstructionEffect
    data class AddSubtractImmediate(val destination: Aarch64Instruction.Register,
        val source: Aarch64Instruction.Register, val kind: ArithmeticKind,
        val immediate: Long, val recoveredShift: Int) : CodeInstructionEffect
    data class BaseMemoryAccess(val valueRegister: Aarch64Instruction.Register,
        val base: Aarch64Instruction.Register, val displacement: Long, val widthBytes: Int,
        val direction: MemoryDirection, val storeValue: Aarch64Instruction.Register? = null) : CodeInstructionEffect
    data class SignedWordLoad(val destination: Aarch64Instruction.Register,
        val base: Aarch64Instruction.Register, val displacement: Long) : CodeInstructionEffect
    data class ShiftedOr(val destination: Aarch64Instruction.Register,
        val left: Aarch64Instruction.Register, val right: Aarch64Instruction.Register,
        val shift: Int) : CodeInstructionEffect
    data class ExclusiveLoad(val destination: Aarch64Instruction.Register,
        val base: Aarch64Instruction.Register,
        val width: Aarch64Instruction.Width) : CodeInstructionEffect
    data class ExclusiveStore(val status: Aarch64Instruction.Register,
        val value: Aarch64Instruction.Register, val base: Aarch64Instruction.Register,
        val width: Aarch64Instruction.Width) : CodeInstructionEffect
    data class LogicalImmediateOr(val destination: Aarch64Instruction.Register,
        val source: Aarch64Instruction.Register, val immediate: Long) : CodeInstructionEffect
    data object PreserveGprs : CodeInstructionEffect
    data class GprWrites(val destinations: Set<Int>) : CodeInstructionEffect
    data class PairLoad(val firstDestination: Set<Int>, val secondDestination: Set<Int>,
        val base: Set<Int>, val writebackDisplacement: Long?) : CodeInstructionEffect
    data class BaseWriteback(val base: Set<Int>, val displacement: Long) : CodeInstructionEffect
    data class ControlFlow(val kind: ControlFlowKind) : CodeInstructionEffect
    data class Unknown(val reason: UnknownEffectReason) : CodeInstructionEffect
}

internal enum class AtomicFlagsCurrentSite { NONE, MRS_SP_EL0, X64_LDR, CONTRADICTORY }
internal enum class ArithmeticKind { ADD, SUB }
internal enum class MoveWideKind { ZERO, NOT, KEEP }
internal enum class MemoryDirection { READ, WRITE, READ_WRITE }
internal enum class ControlFlowKind {
    DIRECT_BRANCH, CONDITIONAL_BRANCH, INDIRECT_BRANCH, DIRECT_CALL, INDIRECT_CALL, RETURN,
    EXCEPTION,
}
internal enum class UnknownEffectReason {
    OTHER, UNDECODED, UNSUPPORTED_INSTRUCTION, OPERAND_SHAPE, CONTRADICTORY_ENCODING,
    INVALID_SEMANTIC_DETAIL, ADDRESS_OVERFLOW,
}

internal sealed interface CodePiBlockedOnStoreClassification {
    data class Exact(val access: CodeInstructionEffect.BaseMemoryAccess) : CodePiBlockedOnStoreClassification
    data object NotTarget : CodePiBlockedOnStoreClassification
    data object Contradictory : CodePiBlockedOnStoreClassification
}
