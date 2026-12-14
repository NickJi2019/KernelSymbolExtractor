package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.api.Aarch64Instruction

internal data class CodeInstructionNode(
    val pc: Long,
    val imageOffset: Long,
    val word: Int,
    val instruction: CodeInstruction,
    val successors: List<Long>,
)

internal data class CodeControlFlowIssue(val pc: Long?, val word: Int?, val reason: String)

internal data class CodeControlFlowGraph(
    val nodes: Map<Long, CodeInstructionNode>,
    val complete: Boolean,
    val decoderFailure: CodeMemberDecoder.Failure? = null,
    val issues: List<CodeControlFlowIssue> = emptyList(),
)

/** Walks only reachable words in a caller-bounded function interval. */
internal object CodeControlFlow {
    fun build(start: Long, end: Long, imageOffset: Long,
        readWord: (Long) -> Int, decode: (Int, Long, Long) -> CodeMemberDecoder.Step): CodeControlFlowGraph {
        val nodes = LinkedHashMap<Long, CodeInstructionNode>()
        val pending = ArrayDeque<Long>()
        val queued = HashSet<Long>()
        var complete = true
        var decoderFailure: CodeMemberDecoder.Failure? = null
        val issues = ArrayList<CodeControlFlowIssue>()
        fun issue(pc: Long?, word: Int?, reason: String) {
            if (issues.size < 32) issues.add(CodeControlFlowIssue(pc, word, reason))
        }
        pending.add(start)
        queued.add(start)
        while (pending.isNotEmpty()) {
            val pc = pending.removeFirst()
            if (java.lang.Long.compareUnsigned(pc, start) < 0 ||
                java.lang.Long.compareUnsigned(pc, end) >= 0) {
                complete = false
                issue(pc, null, "branch_target_out_of_window")
                continue
            }
            val word = readWord(pc)
            val pcImageOffset = imageOffset + (pc - start)
            val step = decode(word, pc, pcImageOffset)
            if (step is CodeMemberDecoder.Step.Failed) {
                complete = false
                decoderFailure = step.failure
                break
            }
            if (step is CodeMemberDecoder.Step.Undecoded) {
                complete = false
                issue(pc, word, "reachable_undecoded")
                continue
            }
            if (step is CodeMemberDecoder.Step.Other) {
                complete = false
                issue(pc, word, "reachable_other")
                val next = pc + 4L
                val successors = listOf(next)
                nodes[pc] = CodeInstructionNode(pc, pcImageOffset, word,
                    CodeInstruction.Other, successors)
                if (java.lang.Long.compareUnsigned(next, end) < 0 && queued.add(next)) pending.add(next)
                else if (java.lang.Long.compareUnsigned(next, end) >= 0) {
                    complete = false
                    issue(pc, word, "successor_out_of_window")
                }
                continue
            }
            val instruction = (step as CodeMemberDecoder.Step.Decoded).instruction
            val fallthrough = pc + 4L
            val successors = when (instruction.mnemonic()) {
                Aarch64Instruction.Mnemonic.RET -> emptyList()
                Aarch64Instruction.Mnemonic.BR -> {
                    complete = false
                    issue(pc, word, "reachable_indirect_branch")
                    emptyList()
                }
                Aarch64Instruction.Mnemonic.B -> target(instruction)?.let(::listOf) ?: run {
                    complete = false
                    issue(pc, word, "direct_branch_target_missing")
                    emptyList()
                }
                Aarch64Instruction.Mnemonic.B_COND, Aarch64Instruction.Mnemonic.CBZ,
                Aarch64Instruction.Mnemonic.CBNZ, Aarch64Instruction.Mnemonic.TBZ,
                Aarch64Instruction.Mnemonic.TBNZ -> target(instruction)?.let { listOf(it, fallthrough) }
                    ?: run {
                        complete = false
                        issue(pc, word, "conditional_branch_target_missing")
                        listOf(fallthrough)
                    }
                Aarch64Instruction.Mnemonic.BL, Aarch64Instruction.Mnemonic.BLR -> listOf(fallthrough)
                else -> listOf(fallthrough)
            }
            if (successors.isEmpty() && instruction.mnemonic() != Aarch64Instruction.Mnemonic.RET)
                complete = false
            nodes[pc] = CodeInstructionNode(pc, pcImageOffset, word,
                CodeInstruction.Recognized(instruction), successors)
            for (successor in successors) {
                if (java.lang.Long.compareUnsigned(successor, start) < 0 ||
                    java.lang.Long.compareUnsigned(successor, end) >= 0) {
                    complete = false
                    issue(pc, word, "successor_out_of_window")
                } else if (queued.add(successor)) pending.add(successor)
            }
        }
        if (nodes.values.none { node ->
                (node.instruction as? CodeInstruction.Recognized)?.value?.mnemonic() ==
                    Aarch64Instruction.Mnemonic.RET
            }) {
            complete = false
            issue(start, null, "reachable_return_missing")
        }
        if (hasReachableCycle(start, nodes)) {
            complete = false
            issue(start, null, "reachable_cycle")
        }
        return CodeControlFlowGraph(nodes.toMap(), complete, decoderFailure, issues.toList())
    }

    private fun target(instruction: Aarch64Instruction): Long? =
        instruction.operands().filterIsInstance<Aarch64Instruction.PcTarget>()
            .singleOrNull()?.address()?.toBits()

    private fun hasReachableCycle(start: Long, nodes: Map<Long, CodeInstructionNode>): Boolean {
        val visiting = HashSet<Long>()
        val visited = HashSet<Long>()
        fun visit(pc: Long): Boolean {
            if (!visiting.add(pc)) return true
            if (!visited.add(pc)) { visiting.remove(pc); return false }
            val cycle = nodes[pc]?.successors?.any(::visit) == true
            visiting.remove(pc)
            return cycle
        }
        return visit(start)
    }
}
