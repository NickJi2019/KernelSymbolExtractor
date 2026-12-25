package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord

/** Walks only reachable words in a caller-bounded function interval. */
internal object CodeControlFlow {
    /** Bounded fixed-point CFG used by the member-relation production path. */
    fun buildFixedPoint(start: Long, end: Long, imageOffset: Long,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {},
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord): CodeFixedControlFlowGraph =
        build(start, end, imageOffset, start, null, ledger, checkpoint, decodeRecord)

    /** Same traversal with strict generic effects and an untruncated semantic issue ledger. */
    fun buildGeneric(start: Long, end: Long, imageOffset: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord): CodeFixedControlFlowGraph =
        build(start, end, imageOffset, start, null, ledger, checkpoint, decodeRecord, true)

    /** Closed-CFG discovery for specialized proofs, without imposing the generic value lattice. */
    fun buildBounds(start: Long, end: Long, imageOffset: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord): CodeFixedControlFlowGraph =
        build(start, end, imageOffset, start, null, ledger, checkpoint, decodeRecord, true, true)

    /** Private target-call mode: retain the target and every entry-reachable incoming edge. */
    fun buildTargetCallPrefix(start: Long, end: Long, imageOffset: Long, entry: Long,
        targetPc: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord): CodeFixedControlFlowGraph =
        build(start, end, imageOffset, entry, targetPc, ledger, checkpoint, decodeRecord)

    private fun build(start: Long, end: Long, imageOffset: Long, entry: Long, targetPc: Long?,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord,
        generic: Boolean = false, boundaryOnly: Boolean = false): CodeFixedControlFlowGraph {
        val nodes = LinkedHashMap<Long, CodeFixedNode>()
        val pending = ArrayDeque<Long>()
        val queued = HashSet<Long>()
        val frontiers = ArrayList<CodeFixedFrontier>()
        val structuralIssues = ArrayList<CodeFixedEligibilityIssue>()
        var incomplete = false
        fun frontier(reason: CodeFixedFrontierReason, pc: Long? = null, word: Int? = null) {
            incomplete = true
            if (targetPc != null || generic) structuralIssues += CodeFixedEligibilityIssue(reason, pc)
            if (frontiers.size < CodeFixedBudgets.DIAGNOSTIC_LIMIT)
                frontiers += CodeFixedFrontier(reason, pc, word)
        }
        fun enqueue(pc: Long) {
            if (queued.add(pc)) pending.addLast(pc)
        }
        fun addUnsigned(left: Long, right: Long): Long? {
            val result = left + right
            return result.takeUnless { java.lang.Long.compareUnsigned(result, left) < 0 }
        }
        fun edge(from: Long, to: Long, kind: CodeFixedEdgeKind,
            word: Int, result: MutableList<CodeFixedEdge>) {
            if (result.any { it.to == to && it.kind == kind }) return
            if (!ledger.takeEdge()) {
                frontier(CodeFixedFrontierReason.EDGE_BUDGET, from, word)
                return
            }
            result += CodeFixedEdge(to, kind)
            if (java.lang.Long.compareUnsigned(to, start) < 0 ||
                java.lang.Long.compareUnsigned(to, end) >= 0) {
                frontier(CodeFixedFrontierReason.SUCCESSOR_OUT_OF_WINDOW, from, word)
            } else enqueue(to)
        }
        enqueue(entry)
        while (pending.isNotEmpty()) {
            checkpoint()
            val pc = pending.removeFirst()
            if (java.lang.Long.compareUnsigned(pc, start) < 0 ||
                java.lang.Long.compareUnsigned(pc, end) >= 0) {
                frontier(CodeFixedFrontierReason.SUCCESSOR_OUT_OF_WINDOW, pc)
                continue
            }
            if (!ledger.takeNode()) {
                frontier(CodeFixedFrontierReason.NODE_BUDGET, pc)
                break
            }
            val pcImageOffset = addUnsigned(imageOffset, pc - start)
            if (pcImageOffset == null) {
                frontier(CodeFixedFrontierReason.ADDRESS_OVERFLOW, pc)
                break
            }
            val record = decodeRecord(pc, pcImageOffset)
            checkpoint()
            if (record.textRelativePc().toBits() != pc || record.imageOffset().toBits() != pcImageOffset) {
                frontier(CodeFixedFrontierReason.RECORD_COORDINATE_MISMATCH, pc,
                    record.encodedWordLeBits())
                break
            }
            val word = record.encodedWordLeBits()
            val successors = ArrayList<CodeFixedEdge>(2)
            when (val decoded = record.decode()) {
                is CodeWordRecord.Decode.Undecoded ->
                    frontier(CodeFixedFrontierReason.UNDECODED, pc, word)
                is CodeWordRecord.Decode.Other -> {
                    frontier(CodeFixedFrontierReason.OTHER, pc, word)
                    if (pc != targetPc) {
                        val next = addUnsigned(pc, 4L)
                        if (next == null) frontier(CodeFixedFrontierReason.ADDRESS_OVERFLOW, pc, word)
                        else edge(pc, next, CodeFixedEdgeKind.UNKNOWN_FALLTHROUGH, word, successors)
                    }
                }
                is CodeWordRecord.Decode.Recognized -> {
                    val instruction = decoded.instruction()
                    val fallthrough = addUnsigned(pc, 4L)
                    val target = instruction.operands()
                        .filterIsInstance<Aarch64Instruction.PcTarget>().singleOrNull()?.address()?.toBits()
                    val exactEffect = if (boundaryOnly) CodeInstructionEffects.boundaryEffect(record)
                        else if (generic) CodeInstructionEffects.genericEffect(record)
                        else CodeInstructionEffects.effect(record, exactTargetWitness = targetPc != null)
                    val controlEffect = exactEffect as? CodeInstructionEffect.ControlFlow
                    if (pc == targetPc) {
                        if (instruction.mnemonic() != Aarch64Instruction.Mnemonic.BL ||
                            controlEffect?.kind != ControlFlowKind.DIRECT_CALL)
                            frontier(CodeFixedFrontierReason.TARGET_NOT_DIRECT_CALL, pc, word)
                    } else if ((targetPc != null || generic) && exactEffect is CodeInstructionEffect.Unknown) {
                        // Target mode admits only effects whose raw class and typed projection
                        // agree. In particular, a raw branch cannot inherit typed fallthrough.
                        frontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, pc, word)
                    } else if (targetPc != null && isControlFlowMnemonic(instruction.mnemonic()) &&
                        instruction.mnemonic() !in TARGET_CERTIFIED_CONTROL) {
                        frontier(CodeFixedFrontierReason.UNVERIFIED_CONTROL, pc, word)
                    } else if (isControlFlowMnemonic(instruction.mnemonic()) && controlEffect == null) {
                        // A typed mnemonic without its required operand shape proves no successor.
                        frontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, pc, word)
                    } else when (instruction.mnemonic()) {
                        Aarch64Instruction.Mnemonic.RET -> Unit
                        Aarch64Instruction.Mnemonic.BR ->
                            frontier(CodeFixedFrontierReason.INDIRECT_BRANCH, pc, word)
                        Aarch64Instruction.Mnemonic.B -> if (target == null)
                            frontier(CodeFixedFrontierReason.DIRECT_TARGET_MISSING, pc, word)
                        else edge(pc, target, CodeFixedEdgeKind.PROVEN, word, successors)
                        Aarch64Instruction.Mnemonic.B_COND, Aarch64Instruction.Mnemonic.CBZ,
                        Aarch64Instruction.Mnemonic.CBNZ, Aarch64Instruction.Mnemonic.TBZ,
                        Aarch64Instruction.Mnemonic.TBNZ -> {
                            if (target == null)
                                frontier(CodeFixedFrontierReason.CONDITIONAL_TARGET_MISSING, pc, word)
                            else edge(pc, target, CodeFixedEdgeKind.PROVEN, word, successors)
                            if (fallthrough == null)
                                frontier(CodeFixedFrontierReason.ADDRESS_OVERFLOW, pc, word)
                            else edge(pc, fallthrough, CodeFixedEdgeKind.PROVEN, word, successors)
                        }
                        Aarch64Instruction.Mnemonic.BL, Aarch64Instruction.Mnemonic.BLR -> {
                            frontier(CodeFixedFrontierReason.MAY_RETURN, pc, word)
                            if (fallthrough == null)
                                frontier(CodeFixedFrontierReason.ADDRESS_OVERFLOW, pc, word)
                            else edge(pc, fallthrough, CodeFixedEdgeKind.MAY_RETURN, word, successors)
                        }
                        Aarch64Instruction.Mnemonic.BRK ->
                            frontier(CodeFixedFrontierReason.EXCEPTION, pc, word)
                        else -> if (fallthrough == null)
                            frontier(CodeFixedFrontierReason.ADDRESS_OVERFLOW, pc, word)
                        else edge(pc, fallthrough, CodeFixedEdgeKind.PROVEN, word, successors)
                    }
                }
            }
            nodes[pc] = CodeFixedNode(record, successors.toList())
        }
        if (targetPc == null && nodes.values.none { node ->
                (CodeInstructionEffects.effect(node.record) as? CodeInstructionEffect.ControlFlow)?.kind ==
                    ControlFlowKind.RETURN
            }) frontier(CodeFixedFrontierReason.RETURN_MISSING, start)
        if (targetPc != null && !nodes.containsKey(targetPc))
            structuralIssues += CodeFixedEligibilityIssue(
                CodeFixedFrontierReason.TARGET_NOT_REACHED, targetPc)
        val targetReachable = if (targetPc == null) emptySet() else nodesReaching(nodes, targetPc)
        val relevantIssues = if (generic) structuralIssues.toList() else if (targetPc == null) emptyList() else structuralIssues.filterNot { issue ->
            if (issue.reason != CodeFixedFrontierReason.MAY_RETURN || issue.pc == null) false
            else nodes[issue.pc]?.successors.orEmpty().none { edge ->
                edge.kind == CodeFixedEdgeKind.MAY_RETURN && targetReachable.contains(edge.to)
            }
        }
        return CodeFixedControlFlowGraph(nodes.toMap(), frontiers.toList(), !incomplete,
            relevantIssues, targetPc)
    }

    private fun nodesReaching(nodes: Map<Long, CodeFixedNode>, targetPc: Long): Set<Long> {
        if (!nodes.containsKey(targetPc)) return emptySet()
        val predecessors = HashMap<Long, MutableSet<Long>>()
        for ((pc, node) in nodes) for (edge in node.successors)
            if (nodes.containsKey(edge.to)) predecessors.getOrPut(edge.to, ::LinkedHashSet).add(pc)
        val reaching = LinkedHashSet<Long>()
        val pending = ArrayDeque<Long>()
        reaching += targetPc
        pending += targetPc
        while (pending.isNotEmpty()) for (predecessor in predecessors[pending.removeFirst()].orEmpty())
            if (reaching.add(predecessor)) pending += predecessor
        return reaching
    }

    private fun isControlFlowMnemonic(mnemonic: Aarch64Instruction.Mnemonic): Boolean = when (mnemonic) {
        Aarch64Instruction.Mnemonic.B, Aarch64Instruction.Mnemonic.B_COND,
        Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.CBNZ,
        Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.TBNZ,
        Aarch64Instruction.Mnemonic.BR, Aarch64Instruction.Mnemonic.BL,
        Aarch64Instruction.Mnemonic.BLR, Aarch64Instruction.Mnemonic.RET,
        Aarch64Instruction.Mnemonic.BRK -> true
        else -> false
    }

    private val TARGET_CERTIFIED_CONTROL = setOf(Aarch64Instruction.Mnemonic.B,
        Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.BL,
        Aarch64Instruction.Mnemonic.RET)
}

internal object CodeFixedBudgets {
    const val NODE_LIMIT = 4_096
    const val EDGE_LIMIT = 8_192
    const val STATE_CHANGE_LIMIT = 16_384
    const val OBSERVATION_LIMIT = 4_096
    const val CENSUS_WORD_LIMIT = NODE_LIMIT
    const val PROVENANCE_LIMIT = 16
    const val DIAGNOSTIC_LIMIT = 32
}

internal class CodeFixedBudgetLedger(
    val nodeLimit: Int = CodeFixedBudgets.NODE_LIMIT,
    val edgeLimit: Int = CodeFixedBudgets.EDGE_LIMIT,
    val stateChangeLimit: Int = CodeFixedBudgets.STATE_CHANGE_LIMIT,
    val observationLimit: Int = CodeFixedBudgets.OBSERVATION_LIMIT,
    val provenanceLimit: Int = CodeFixedBudgets.PROVENANCE_LIMIT,
    val censusWordLimit: Int = CodeFixedBudgets.CENSUS_WORD_LIMIT,
) {
    init {
        require(nodeLimit >= 0 && edgeLimit >= 0 && stateChangeLimit >= 0 &&
            observationLimit >= 0 && censusWordLimit >= 0 && provenanceLimit >= 0)
    }
    var nodes: Int = 0; private set
    var edges: Int = 0; private set
    var stateChanges: Int = 0; private set
    var observations: Int = 0; private set
    var censusWords: Int = 0; private set
    fun takeNode() = take(nodeLimit, nodes) { nodes++ }
    fun takeEdge() = take(edgeLimit, edges) { edges++ }
    fun takeStateChange() = take(stateChangeLimit, stateChanges) { stateChanges++ }
    fun takeObservation() = take(observationLimit, observations) { observations++ }
    fun takeCensusWord() = take(censusWordLimit, censusWords) { censusWords++ }
    private inline fun take(limit: Int, used: Int, increment: () -> Unit): Boolean {
        if (used >= limit) return false
        increment()
        return true
    }
}

internal data class CodeFixedNode(val record: CodeWordRecord, val successors: List<CodeFixedEdge>)
internal data class CodeFixedEdge(val to: Long, val kind: CodeFixedEdgeKind)
internal enum class CodeFixedEdgeKind { PROVEN, MAY_RETURN, UNKNOWN_FALLTHROUGH }
internal data class CodeFixedControlFlowGraph(val nodes: Map<Long, CodeFixedNode>,
    val frontiers: List<CodeFixedFrontier>, val complete: Boolean,
    val structuralIssues: List<CodeFixedEligibilityIssue> = emptyList(),
    val targetStopPc: Long? = null)
internal data class CodeFixedFrontier(val reason: CodeFixedFrontierReason, val pc: Long?, val word: Int?)
internal data class CodeFixedEligibilityIssue(val reason: CodeFixedFrontierReason, val pc: Long?)
internal enum class CodeFixedFrontierReason {
    NODE_BUDGET, EDGE_BUDGET, STATE_BUDGET, OBSERVATION_BUDGET, PROVENANCE_BUDGET,
    UNDECODED, OTHER, UNKNOWN_EFFECT, UNKNOWN_BASE, JOIN_CONFLICT, NARROW_WRITE,
    MAY_RETURN, INDIRECT_BRANCH, DIRECT_TARGET_MISSING, CONDITIONAL_TARGET_MISSING,
    SUCCESSOR_OUT_OF_WINDOW, ADDRESS_OVERFLOW, RECORD_COORDINATE_MISMATCH, RETURN_MISSING,
    EXCEPTION, TARGET_NOT_REACHED, TARGET_NOT_DIRECT_CALL, UNVERIFIED_CONTROL,
    ARITHMETIC_OVERFLOW,
}
