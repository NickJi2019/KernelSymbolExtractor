package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.code.OffsetPattern
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeFunctionBounds
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodePatternEvaluation
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader

/** Generic entry-argument lattice, independent of task_struct and specialized builtin proofs. */
internal object CodePatternRuntime {
    private sealed interface Value {
        data class Base(val displacement: Long) : Value
        data class Loaded(val displacement: Long, val width: Int, val loadPc: Long) : Value
        data object Other : Value
        data object Unknown : Value
    }
    private data class State(val registers: List<Set<Value>>)
    private class DecoderStop(val detail: String) : RuntimeException()

    fun discoverBounds(resource: KernelResource, borrow: PreparedResourcesAccess.CallBorrow,
        startPc: Long, startByte: Long, endPc: Long, decoder: Aarch64Decoder): CodeFunctionBounds {
        val checkpoint = OperationCheckpoint()
        val reader = SourceReader.fromPrepared(borrow, resource, checkpoint)
        val graph = try { CodeControlFlow.buildBounds(startPc, endPc, startByte,
            CodeFixedBudgetLedger(), checkpoint::check) { pc, byte ->
                val word = reader.readFully(byte, 4).asReadOnlyBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                val step = decoder.decodeOne(word, pc)
                if (step is Aarch64Decoder.Step.Failed) throw DecoderStop("code.decoder_${step.failure().name.lowercase()}")
                CodeDecoderProjection.project(word, pc, byte, step)
            }
        } catch (failure: DecoderStop) { return CodeFunctionBounds(false, startPc, failure.detail, emptyList()) }
        val issue = graph.structuralIssues.firstOrNull { item -> item.reason != CodeFixedFrontierReason.MAY_RETURN ||
            graph.nodes[item.pc]?.record?.let { CodeInstructionEffects.genericEffect(it) as? CodeInstructionEffect.ControlFlow }
                ?.kind != ControlFlowKind.DIRECT_CALL }
        val records = graph.nodes.keys.sortedWith(java.lang.Long::compareUnsigned).map { graph.nodes.getValue(it).record }
        if (issue != null) return CodeFunctionBounds(false, startPc, "code.${issue.reason.name.lowercase()}", records)
        if (records.none { (CodeInstructionEffects.genericEffect(it) as? CodeInstructionEffect.ControlFlow)?.kind == ControlFlowKind.RETURN })
            return CodeFunctionBounds(false, startPc, "code.normal_return_missing", records)
        val last = records.lastOrNull()?.textRelativePc()?.toBits() ?: startPc
        return CodeFunctionBounds(true, last + 4, "none", records)
    }

    fun evaluate(resource: KernelResource, borrow: PreparedResourcesAccess.CallBorrow,
        startPc: Long, startByte: Long, endPc: Long, pattern: OffsetPattern,
        calleePc: Long?, decoder: Aarch64Decoder): CodePatternEvaluation {
        val checkpoint = OperationCheckpoint()
        val reader = SourceReader.fromPrepared(borrow, resource, checkpoint)
        val ledger = CodeFixedBudgetLedger()
        if (pattern.base().index() > 7 || pattern is OffsetPattern.CallArgumentAddress && pattern.calleeArgument() > 7)
            return CodePatternEvaluation(emptyList(), false, false, "code.argument_location_unproven", emptyList())
        val graph = try { CodeControlFlow.buildGeneric(startPc, endPc, startByte, ledger, checkpoint::check) { pc, byte ->
            val word = reader.readFully(byte, 4).asReadOnlyBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN).int
            val step = decoder.decodeOne(word, pc)
            if (step is Aarch64Decoder.Step.Failed) throw DecoderStop("code.decoder_${step.failure().name.lowercase()}")
            CodeDecoderProjection.project(word, pc, byte, step)
        } } catch (failure: DecoderStop) {
            return CodePatternEvaluation(emptyList(), false, false, failure.detail, emptyList())
        }
        val reasons = linkedSetOf<String>()
        // A known direct call may return or terminate. Exploring its fallthrough with ABI clobber
        // overapproximates possible later sites without assuming that the callee must return.
        for (frontier in graph.structuralIssues) if (frontier.reason != CodeFixedFrontierReason.MAY_RETURN ||
            graph.nodes[frontier.pc]?.record?.let { record ->
                ((record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()?.mnemonic()) != Aarch64Instruction.Mnemonic.BL
            } != false) reasons += "code.${frontier.reason.name.lowercase()}"
        val entry = State(List(31) { register -> if (register == pattern.base().index())
            setOf(Value.Base(0)) else setOf(Value.Unknown) })
        val incoming = linkedMapOf(startPc to entry)
        val pending = java.util.TreeSet<Long>(java.lang.Long::compareUnsigned).apply { add(startPc) }
        val returns = linkedMapOf<Long, Set<Value>>()
        val calls = linkedMapOf<Long, Set<Value>>()
        val selected = linkedSetOf<Long>()
        fun unknown() = setOf<Value>(Value.Unknown)
        fun plain(register: Aarch64Instruction.Register) = register.role() == Aarch64Instruction.Role.GENERAL &&
            register.shift().kind() == Aarch64Instruction.ShiftKind.NONE && register.extend().kind() == Aarch64Instruction.ExtendKind.NONE
        while (pending.isNotEmpty()) {
            checkpoint.check()
            val pc = pending.pollFirst()
            val node = graph.nodes[pc] ?: continue
            val before = incoming.getValue(pc)
            val registers = before.registers.toMutableList()
            fun read(register: Aarch64Instruction.Register): Set<Value> =
                if (plain(register)) registers[register.number()] else if (register.role() == Aarch64Instruction.Role.ZERO)
                    setOf(Value.Other) else unknown()
            fun write(register: Aarch64Instruction.Register, values: Set<Value>) {
                if (register.role() == Aarch64Instruction.Role.GENERAL) registers[register.number()] = values
            }
            val instruction = (node.record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
            val effect = CodeInstructionEffects.genericEffect(node.record)
            // BaseMemoryAccess in the legacy task solver intentionally has a wider typed contract.
            // The generic direct-read pattern accepts only independently checked raw encodings.
            if (instruction?.mnemonic() == Aarch64Instruction.Mnemonic.LDR) {
                val access = effect as? CodeInstructionEffect.BaseMemoryAccess
                if (access == null || access.direction != MemoryDirection.READ) { reasons += "code.load_raw_typed_mismatch"; registers.indices.forEach { registers[it] = unknown() } }
                else {
                    val destination = access.valueRegister
                    val width = access.widthBytes
                    write(destination, read(access.base).mapTo(linkedSetOf()) { value ->
                        if (value is Value.Base) try {
                            val offset = Math.addExact(value.displacement, access.displacement)
                            if (offset < 0) Value.Other else Value.Loaded(offset, width, pc)
                        } catch (_: ArithmeticException) { reasons += "code.offset_overflow"; Value.Unknown }
                        else if (value == Value.Other) Value.Other else Value.Unknown
                    })
                }
            } else when (effect) {
                is CodeInstructionEffect.RegisterCopy -> write(effect.destination, read(effect.source).mapTo(linkedSetOf()) { value ->
                    when {
                        effect.destination.width() == Aarch64Instruction.Width.X64 -> value
                        value is Value.Loaded && value.width <= 4 -> value
                        value == Value.Other -> value
                        else -> Value.Unknown
                    }
                })
                is CodeInstructionEffect.AddSubtractImmediate -> write(effect.destination,
                    read(effect.source).mapTo(linkedSetOf()) { value ->
                        if (value is Value.Base && effect.destination.width() == Aarch64Instruction.Width.X64 &&
                            effect.source.width() == Aarch64Instruction.Width.X64) try {
                            val delta = if (effect.kind == ArithmeticKind.ADD) effect.immediate else -effect.immediate
                            Value.Base(Math.addExact(value.displacement, delta))
                        } catch (_: ArithmeticException) { reasons += "code.offset_overflow"; Value.Unknown }
                        else if (value == Value.Other) Value.Other else Value.Unknown
                    })
                is CodeInstructionEffect.MoveWideWrite -> write(effect.destination, setOf(Value.Other))
                is CodeInstructionEffect.GprWrites -> effect.destinations.forEach { registers[it] = unknown() }
                is CodeInstructionEffect.PairLoad -> (effect.firstDestination + effect.secondDestination + effect.base)
                    .forEach { registers[it] = unknown() }
                is CodeInstructionEffect.BaseWriteback -> effect.base.forEach { registers[it] = unknown() }
                is CodeInstructionEffect.RegisterWrite -> write(effect.destination, unknown())
                is CodeInstructionEffect.ControlFlow -> when (effect.kind) {
                    ControlFlowKind.RETURN -> { returns[pc] = before.registers[0]; selected += pc }
                    ControlFlowKind.DIRECT_CALL -> {
                        val target = instruction?.operands()?.filterIsInstance<Aarch64Instruction.PcTarget>()?.singleOrNull()?.address()?.toBits()
                        if (target == null) reasons += "code.call_target_unproven"
                        if (pattern is OffsetPattern.CallArgumentAddress && target == calleePc) {
                            calls[pc] = before.registers[pattern.calleeArgument()]; selected += pc
                        }
                        for (register in 0..18) registers[register] = unknown()
                        registers[30] = unknown()
                    }
                    ControlFlowKind.INDIRECT_CALL -> { reasons += "code.indirect_call"; for (register in 0..18) registers[register] = unknown(); registers[30] = unknown() }
                    ControlFlowKind.INDIRECT_BRANCH, ControlFlowKind.EXCEPTION -> reasons += "code.unresolved_control"
                    else -> Unit
                }
                CodeInstructionEffect.PreserveGprs -> Unit
                else -> { reasons += "code.unknown_effect"; registers.indices.forEach { registers[it] = unknown() } }
            }
            val outgoing = State(registers)
            for (edge in node.successors) {
                if (!graph.nodes.containsKey(edge.to)) continue
                val old = incoming[edge.to]
                val merged = if (old == null) outgoing else State(old.registers.indices.map { register ->
                    val previous = old.registers[register]
                    val next = outgoing.registers[register]
                    if (previous == next || Value.Unknown in previous) previous
                    else if (java.lang.Long.compareUnsigned(edge.to, pc) <= 0) {
                        // A changing affine value on a backward edge is widened once. This handles
                        // loops without a numeric candidate cutoff or an unbounded offset set.
                        reasons += "code.loop_value_unproven"; unknown()
                    } else if (Value.Unknown in next) unknown() else previous + next
                })
                if (old != merged) {
                    if (!ledger.takeStateChange()) { reasons += "code.state_budget"; pending.clear(); break }
                    incoming[edge.to] = merged; pending += edge.to
                }
            }
        }
        val offsets = linkedSetOf<Long>()
        var mismatch = false
        if (pattern is OffsetPattern.ReturnedLoad) {
            if (returns.isEmpty()) mismatch = true
            for (values in returns.values) for (value in values) when {
                value is Value.Loaded && value.width == pattern.width().byteCount() -> { offsets += value.displacement; selected += value.loadPc }
                value == Value.Unknown -> reasons += "code.return_value_unproven"
                else -> mismatch = true
            }
            if (mismatch || reasons.isNotEmpty()) offsets.clear()
        } else {
            for (values in calls.values) for (value in values) when {
                value is Value.Base && value.displacement >= 0 -> offsets += value.displacement
                value == Value.Unknown -> reasons += "code.call_argument_unproven"
                else -> Unit
            }
        }
        val records = graph.nodes.keys.sortedWith(java.lang.Long::compareUnsigned).map { graph.nodes.getValue(it).record }
        return CodePatternEvaluation(offsets.sorted().map(UInt64::fromBits), reasons.isEmpty(), mismatch,
            reasons.firstOrNull() ?: if (offsets.isEmpty()) "code.no_match" else "none", records)
    }

}
