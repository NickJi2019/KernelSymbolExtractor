package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.api.Aarch64Instruction

internal data class CodeMemberAccess(
    val node: CodeInstructionNode,
    val displacement: Long,
    val widthBytes: Int,
    val direction: AccessDirection,
    val taskBaseOrigin: CodeInstructionNode,
    val producerNodes: List<CodeInstructionNode>,
)

internal enum class AccessDirection { READ, WRITE, READ_WRITE }

internal data class CodeDataflowIssue(val node: CodeInstructionNode, val reason: String)
internal data class CodeDataflowResult(val complete: Boolean, val accesses: List<CodeMemberAccess>,
    val issues: List<CodeDataflowIssue> = emptyList())

/** Finite register lattice: a task-relative constant is retained only when all paths agree. */
internal object CodeTaskDataflow {
    private data class TaskAddress(
        val displacement: Long,
        val origin: CodeInstructionNode,
        val producerNodes: Set<CodeInstructionNode>,
    )

    fun analyze(graph: CodeControlFlowGraph, entry: Long): CodeDataflowResult {
        if (!graph.complete) return CodeDataflowResult(false, emptyList())
        val incoming = HashMap<Long, Map<Int, TaskAddress>>()
        val queue = ArrayDeque<Long>()
        incoming[entry] = emptyMap()
        queue.add(entry)
        var complete = true
        val issues = ArrayList<CodeDataflowIssue>()
        while (queue.isNotEmpty()) {
            val pc = queue.removeFirst()
            val node = graph.nodes[pc]
            if (node == null) { complete = false; continue }
            val outgoing = transfer(incoming.getValue(pc), node)
            for (next in node.successors) {
                val previous = incoming[next]
                val joined = if (previous == null) outgoing else join(previous, outgoing)
                if (previous != joined) {
                    incoming[next] = joined
                    queue.add(next)
                }
            }
        }
        val accesses = LinkedHashMap<Pair<Long, Long>, CodeMemberAccess>()
        for ((pc, state) in incoming) {
            val node = graph.nodes[pc] ?: continue
            val instruction = (node.instruction as? CodeInstruction.Recognized)?.value ?: continue
            val memories = instruction.operands().filterIsInstance<Aarch64Instruction.Memory>()
            if (memories.isEmpty()) continue
            val memory = memories.singleOrNull() ?: run {
                if (memories.any { state.containsKey(it.base().number()) }) {
                    complete = false
                    issues += CodeDataflowIssue(node, "multiple_task_based_memory_operands")
                }
                continue
            }
            val base = state[memory.base().number()] ?: continue
            if (memory.index().isPresent || memory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
                memory.writeback()) {
                complete = false
                issues += CodeDataflowIssue(node, "task_based_memory_not_constant_displacement")
                continue
            }
            val effective = checkedAdd(base.displacement, memory.displacement())
            if (effective == null) { complete = false; continue }
            val width = accessWidth(instruction)
            val direction = direction(instruction.mnemonic())
            if (width == null || direction == null) complete = false
            else accesses[pc to effective] = CodeMemberAccess(node, effective, width, direction,
                base.origin, base.producerNodes.sortedBy { it.pc })
        }
        return CodeDataflowResult(complete, accesses.values.toList(), issues.take(32))
    }

    private fun transfer(state: Map<Int, TaskAddress>, node: CodeInstructionNode): Map<Int, TaskAddress> {
        val instruction = (node.instruction as? CodeInstruction.Recognized)?.value ?: return state
        val next = state.toMutableMap()
        val operands = instruction.operands()
        if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.BL ||
            instruction.mnemonic() == Aarch64Instruction.Mnemonic.BLR) {
            for (register in 0..18) next.remove(register)
            next.remove(30)
            return next.toMap()
        }
        when (instruction.mnemonic()) {
            Aarch64Instruction.Mnemonic.STR, Aarch64Instruction.Mnemonic.STLR,
            Aarch64Instruction.Mnemonic.STP, Aarch64Instruction.Mnemonic.CMP,
            Aarch64Instruction.Mnemonic.B, Aarch64Instruction.Mnemonic.B_COND,
            Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.CBNZ,
            Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.TBNZ,
            Aarch64Instruction.Mnemonic.BR, Aarch64Instruction.Mnemonic.RET,
            Aarch64Instruction.Mnemonic.STSET, Aarch64Instruction.Mnemonic.STCLR -> return state
            else -> Unit
        }
        val dest = operands.firstOrNull() as? Aarch64Instruction.Register ?: return state
        val value = when (instruction.mnemonic()) {
            Aarch64Instruction.Mnemonic.MOV -> (operands.getOrNull(1) as? Aarch64Instruction.Register)
                ?.takeIf { it.width() == dest.width() && dest.width() == Aarch64Instruction.Width.X64 }
                ?.let { state[it.number()]?.withProducer(node) }
            Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.SUB -> {
                val source = operands.getOrNull(1) as? Aarch64Instruction.Register
                val immediate = operands.getOrNull(2) as? Aarch64Instruction.Immediate
                if (source == null || immediate == null || source.width() != dest.width() ||
                    dest.width() != Aarch64Instruction.Width.X64) null
                else state[source.number()]?.let {
                    val delta = if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.ADD)
                        immediate.value() else -immediate.value()
                    checkedAdd(it.displacement, delta)?.let { displacement ->
                        it.copy(displacement = displacement, producerNodes = it.producerNodes + node)
                    }
                }
            }
            Aarch64Instruction.Mnemonic.MRS -> if (operands.getOrNull(1) is Aarch64Instruction.SystemRegister &&
                (operands[1] as Aarch64Instruction.SystemRegister).name() ==
                    Aarch64Instruction.SystemRegisterName.SP_EL0) TaskAddress(0L, node, setOf(node)) else null
            else -> null
        }
        next.remove(dest.number())
        if (value != null) next[dest.number()] = value
        return next.toMap()
    }

    private fun TaskAddress.withProducer(node: CodeInstructionNode) = copy(
        producerNodes = producerNodes + node)

    private fun join(left: Map<Int, TaskAddress>, right: Map<Int, TaskAddress>): Map<Int, TaskAddress> {
        val joined = HashMap<Int, TaskAddress>()
        for ((register, leftValue) in left) {
            val rightValue = right[register] ?: continue
            if (leftValue.displacement == rightValue.displacement &&
                leftValue.origin.pc == rightValue.origin.pc) {
                joined[register] = leftValue.copy(
                    producerNodes = leftValue.producerNodes + rightValue.producerNodes)
            }
        }
        return joined
    }

    private fun accessWidth(instruction: Aarch64Instruction): Int? {
        val register = instruction.operands().filterIsInstance<Aarch64Instruction.Register>().firstOrNull()
        return when (register?.width()) {
            Aarch64Instruction.Width.W32 -> 4
            Aarch64Instruction.Width.X64 -> 8
            null -> null
        }
    }

    private fun direction(mnemonic: Aarch64Instruction.Mnemonic): AccessDirection? = when (mnemonic) {
        Aarch64Instruction.Mnemonic.LDR -> AccessDirection.READ
        Aarch64Instruction.Mnemonic.STR, Aarch64Instruction.Mnemonic.STLR -> AccessDirection.WRITE
        Aarch64Instruction.Mnemonic.CASA, Aarch64Instruction.Mnemonic.STSET,
        Aarch64Instruction.Mnemonic.STCLR -> AccessDirection.READ_WRITE
        else -> null
    }

    private fun checkedAdd(left: Long, right: Long): Long? {
        val result = left + right
        return if (right >= 0L && java.lang.Long.compareUnsigned(result, left) < 0 ||
            right < 0L && java.lang.Long.compareUnsigned(result, left) > 0) null else result
    }
}
