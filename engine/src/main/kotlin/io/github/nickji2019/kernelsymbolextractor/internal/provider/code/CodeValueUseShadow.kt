package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.code.EntryArgument

/** Private, bounded source-token propagation over an already-built fixed CFG. */
internal object CodeValueUseShadow {
    private const val SOURCE_LIMIT = 16
    private const val SINK_LIMIT = 16
    private const val PRODUCER_LIMIT = 16

    fun analyze(graph: CodeFixedControlFlowGraph, entry: Long,
        sources: List<CodeFixedObservation>, blSinkPcs: Set<Long>, retSinkPcs: Set<Long>,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}, retW0SinkPcs: Set<Long> = emptySet(),
        taskStoreW32SinkPcs: Set<Long> = emptySet()): CodeValueUseResult =
        solve(graph, entry, sources, blSinkPcs, retSinkPcs, ledger, checkpoint,
            retW0SinkPcs, false, taskStoreW32SinkPcs).result

    fun analyzePiTopStores(graph: CodeFixedControlFlowGraph, entry: Long, storePcs: Set<Long>,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}): CodeValueUseResult =
        solve(graph, entry, emptyList(), emptySet(), emptySet(), ledger, checkpoint,
            emptySet(), false, entryArguments = setOf(1), storeSinkPcs = storePcs,
            exactPiTopWitness = true).result

    fun analyzePackedWitness(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}): CodePackedReturnResult {
        val taskFlow = CodeTaskDataflow.analyzePackedSources(graph, entry, ledger, checkpoint)
        return analyzePackedReturns(graph, entry, taskFlow, ledger, checkpoint)
    }

    fun analyzeListDeleteWitness(graph: CodeFixedControlFlowGraph, entry: Long,
        sources: List<CodeFixedObservation>, taskFlowComplete: Boolean,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}): CodeListDeleteWitness {
        val frontiers = ArrayList<CodeValueUseFrontier>()
        var valueIncomplete = false
        fun frontier(reason: CodeValueUseFrontierReason, pc: Long? = null,
            graphReason: CodeFixedFrontierReason? = null) {
            valueIncomplete = true
            if (frontiers.size < CodeFixedBudgets.DIAGNOSTIC_LIMIT)
                frontiers += CodeValueUseFrontier(reason, pc, graphReason)
        }
        for (graphFrontier in graph.frontiers) frontier(CodeValueUseFrontierReason.GRAPH_FRONTIER,
            graphFrontier.pc, graphFrontier.reason)
        val directSources = sources.filter { source ->
            val exactLoad = CodeInstructionEffects.effect(source.node.record,
                exactListDeleteWitness = true) as? CodeInstructionEffect.BaseMemoryAccess
            val direct = source.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 &&
                source.taskBaseOriginPc == entry && source.producerPcs == listOf(entry) &&
                (exactLoad == null || exactLoad.direction == MemoryDirection.READ &&
                    exactLoad.widthBytes == 8 && source.displacement == exactLoad.displacement)
            if (!direct) frontier(CodeValueUseFrontierReason.DIRECT_ENTRY_X0_REQUIRED,
                source.node.record.textRelativePc().toBits())
            direct
        }
        val qualifiedSources = qualifySources(graph, directSources, ledger, checkpoint, false,
            frontier = ::frontier, exactListDeleteWitness = true)
        val incoming = HashMap<Long, ShadowState>()
        val queue = java.util.PriorityQueue<Long>(java.lang.Long::compareUnsigned)
        val scheduled = HashSet<Long>()
        val completed = ArrayList<ListDeletePhase.Complete>()
        var stateBudgetAborted = false
        fun schedule(pc: Long, state: ShadowState): Boolean {
            if (!ledger.takeStateChange()) {
                stateBudgetAborted = true
                frontier(CodeValueUseFrontierReason.STATE_BUDGET, pc)
                return false
            }
            incoming[pc] = state
            if (scheduled.add(pc)) queue.add(pc)
            return true
        }
        schedule(entry, ShadowState.entry())
        while (queue.isNotEmpty() && !stateBudgetAborted) {
            checkpoint()
            val pc = queue.remove()
            scheduled.remove(pc)
            val node = graph.nodes[pc] ?: run {
                frontier(CodeValueUseFrontierReason.ENTRY_NOT_IN_GRAPH, pc)
                continue
            }
            val outgoing = transferListDelete(incoming.getValue(pc), node,
                qualifiedSources[pc], ledger, ::frontier)
            (outgoing.listDeletePhase as? ListDeletePhase.Complete)?.let { phase ->
                if (completed.none { it.first.record.imageOffset() ==
                        phase.first.record.imageOffset() && it.second.record.imageOffset() ==
                        phase.second.record.imageOffset() }) completed += phase
            }
            for (edge in node.successors.sortedWith { left, right ->
                    java.lang.Long.compareUnsigned(left.to, right.to)
                }) {
                if (edge.kind != CodeFixedEdgeKind.PROVEN) {
                    frontier(CodeValueUseFrontierReason.PATH_DISCONTINUITY, pc)
                    continue
                }
                if (!graph.nodes.containsKey(edge.to)) {
                    frontier(CodeValueUseFrontierReason.SUCCESSOR_NOT_IN_GRAPH, pc)
                    continue
                }
                val previous = incoming[edge.to]
                val joined = if (previous == null) outgoing else
                    join(previous, outgoing, edge.to, ledger, ::frontier,
                        exactListDeleteWitness = true)
                if (previous != joined && !schedule(edge.to, joined)) break
            }
        }
        val uniqueCompleted = completed.distinctBy { phase -> listOf(
            phase.next.imageOffset, phase.previous.imageOffset,
            phase.first.record.imageOffset().toBits(), phase.second.record.imageOffset().toBits()) }
        val selected = uniqueCompleted.singleOrNull()
        val displacement = selected?.next?.effectiveDisplacement
        val selectedSinks = selected?.let { listOf(it.first, it.second) }.orEmpty()
        val producerPcs = selectedSinks.flatMap {
            it.valueToken.producerPcs + it.baseToken.producerPcs +
                it.record.textRelativePc().toBits()
        }.distinct().sortedWith(java.lang.Long::compareUnsigned)
        val selectedRecords = producerPcs.mapNotNull { graph.nodes[it]?.record }
        val valueComplete = !valueIncomplete && !stateBudgetAborted
        return CodeListDeleteWitness(directSources.toList(), selectedSinks, selectedRecords,
            displacement, frontiers.toList(), graph.complete, taskFlowComplete, valueComplete,
            graph.complete && taskFlowComplete && valueComplete)
    }

    private fun analyzePackedReturns(graph: CodeFixedControlFlowGraph, entry: Long,
        taskFlow: CodeFixedDataflowResult, ledger: CodeFixedBudgetLedger,
        checkpoint: () -> Unit): CodePackedReturnResult {
        val retPcs = reachableReturnPcs(graph, entry, checkpoint)
        val solved = solve(graph, entry, taskFlow.observations, emptySet(), retPcs,
            ledger, checkpoint, emptySet(), true)
        val classified = solved.result.observations.all {
            it.value is CodeValueUseValue.PackedTwoSources ||
                it.value is CodeValueUseValue.KnownConstant
        } && solved.result.observations.size == retPcs.size &&
            solved.result.observations.any { it.value is CodeValueUseValue.PackedTwoSources }
        val valueComplete = solved.valueComplete && classified
        return CodePackedReturnResult(solved.result.observations, taskFlow.observations,
            solved.result.frontiers,
            graph.complete, taskFlow.complete, valueComplete,
            graph.complete && taskFlow.complete && valueComplete)
    }

    private fun solve(graph: CodeFixedControlFlowGraph, entry: Long,
        sources: List<CodeFixedObservation>, blSinkPcs: Set<Long>, retSinkPcs: Set<Long>,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit, retW0SinkPcs: Set<Long>,
        packedMode: Boolean, taskStoreW32SinkPcs: Set<Long> = emptySet(),
        entryArguments: Set<Int> = emptySet(), storeSinkPcs: Set<Long> = emptySet(), exactPiTopWitness: Boolean = false): ValueSolve {
        val frontiers = ArrayList<CodeValueUseFrontier>()
        var valueIncomplete = false
        fun frontier(reason: CodeValueUseFrontierReason, pc: Long? = null,
            graphReason: CodeFixedFrontierReason? = null) {
            if (reason != CodeValueUseFrontierReason.JOIN_CONFLICT &&
                reason != CodeValueUseFrontierReason.GRAPH_FRONTIER) valueIncomplete = true
            if (frontiers.size < CodeFixedBudgets.DIAGNOSTIC_LIMIT)
                frontiers += CodeValueUseFrontier(reason, pc, graphReason)
        }
        for (graphFrontier in graph.frontiers) frontier(CodeValueUseFrontierReason.GRAPH_FRONTIER,
            graphFrontier.pc, graphFrontier.reason)

        val exactNormalPrioMemory = taskStoreW32SinkPcs.isNotEmpty()
        val qualifiedSources = qualifySources(graph, sources, ledger, checkpoint, packedMode,
            exactNormalPrioMemory, ::frontier)
        val sinks = qualifySinks(graph, blSinkPcs, retSinkPcs, retW0SinkPcs,
            taskStoreW32SinkPcs, storeSinkPcs, exactPiTopWitness, checkpoint, ::frontier)
        val incoming = HashMap<Long, ShadowState>()
        val queue = java.util.PriorityQueue<Long>(java.lang.Long::compareUnsigned)
        val scheduled = HashSet<Long>()
        var stateBudgetAborted = false
        fun schedule(pc: Long, state: ShadowState): Boolean {
            if (!ledger.takeStateChange()) {
                stateBudgetAborted = true
                frontier(CodeValueUseFrontierReason.STATE_BUDGET, pc)
                return false
            }
            incoming[pc] = state
            if (scheduled.add(pc)) queue.add(pc)
            return true
        }
        schedule(entry, ShadowState.entry(entryArguments, entry))
        while (queue.isNotEmpty() && !stateBudgetAborted) {
            checkpoint()
            val pc = queue.remove()
            scheduled.remove(pc)
            val node = graph.nodes[pc] ?: run {
                frontier(CodeValueUseFrontierReason.ENTRY_NOT_IN_GRAPH, pc)
                continue
            }
            val outgoing = transfer(incoming.getValue(pc), node, qualifiedSources[pc],
                ledger, packedMode, exactNormalPrioMemory, exactPiTopWitness, ::frontier)
            for (edge in node.successors.sortedWith { left, right ->
                    java.lang.Long.compareUnsigned(left.to, right.to)
                }) {
                if (!graph.nodes.containsKey(edge.to)) {
                    frontier(CodeValueUseFrontierReason.SUCCESSOR_NOT_IN_GRAPH, pc)
                    continue
                }
                val previous = incoming[edge.to]
                val joined = if (previous == null) outgoing else
                    join(previous, outgoing, edge.to, ledger, ::frontier)
                if (previous != joined && !schedule(edge.to, joined)) break
            }
        }

        checkpoint()
        val observations = ArrayList<CodeValueUseSinkObservation>()
        var observationBudgetAborted = false
        for (sink in sinks) {
            checkpoint()
            val value = when {
                !sink.valid -> ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.INVALID_SINK))
                stateBudgetAborted -> ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.STATE_BUDGET))
                incoming[sink.pc] == null -> ShadowValue.Unknown(
                    setOf(CodeValueUseUnknownReason.NOT_REACHABLE))
                else -> incoming.getValue(sink.pc).registers[sink.register]
            }
            val widthChecked = if ((sink.kind == CodeValueUseSinkKind.RET_W0 ||
                sink.kind == CodeValueUseSinkKind.TASK_STORE_W32) &&
                value is ShadowValue.Token && value.token.valueWidth != Aarch64Instruction.Width.W32)
                ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.WRONG_WIDTH)) else value
            val observationAccepted = !observationBudgetAborted && ledger.takeObservation()
            if (!observationAccepted) {
                if (!observationBudgetAborted)
                    frontier(CodeValueUseFrontierReason.OBSERVATION_BUDGET, sink.pc)
                observationBudgetAborted = true
                observations += CodeValueUseSinkObservation(sink.pc, sink.kind,
                    CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.OBSERVATION_BUDGET)))
            } else observations += CodeValueUseSinkObservation(sink.pc, sink.kind,
                widthChecked.project())
            val checkedNoPiTopDonor = exactPiTopWitness &&
                sinks.size == 1 && sink.kind == CodeValueUseSinkKind.STORE_VALUE && sink.valid &&
                observationAccepted && !stateBudgetAborted && incoming[sink.pc] != null &&
                graph.complete && frontiers.isEmpty() && widthChecked is ShadowValue.Unknown &&
                widthChecked.reasons == setOf(CodeValueUseUnknownReason.NOT_REACHABLE)
            if ((sink.kind == CodeValueUseSinkKind.RET_W0 ||
                sink.kind == CodeValueUseSinkKind.TASK_STORE_W32 ||
                sink.kind == CodeValueUseSinkKind.STORE_VALUE || packedMode &&
                sink.kind == CodeValueUseSinkKind.RET_X0) && widthChecked is ShadowValue.Unknown &&
                !checkedNoPiTopDonor)
                valueIncomplete = true
        }
        val result = CodeValueUseResult(observations.toList(), frontiers.toList(),
            graph.complete && !valueIncomplete)
        return ValueSolve(result, !valueIncomplete)
    }

    private fun reachableReturnPcs(graph: CodeFixedControlFlowGraph, entry: Long,
        checkpoint: () -> Unit): Set<Long> {
        val reachable = LinkedHashSet<Long>()
        val queue = java.util.PriorityQueue<Long>(java.lang.Long::compareUnsigned)
        if (graph.nodes.containsKey(entry)) queue.add(entry)
        while (queue.isNotEmpty()) {
            checkpoint()
            val pc = queue.remove()
            if (!reachable.add(pc)) continue
            for (edge in graph.nodes.getValue(pc).successors)
                if (graph.nodes.containsKey(edge.to) && !reachable.contains(edge.to)) queue.add(edge.to)
        }
        return reachable.filterTo(java.util.TreeSet<Long>(Comparator { left: Long, right: Long ->
            java.lang.Long.compareUnsigned(left, right)
        })) { pc ->
            (graph.nodes[pc]?.let { CodeInstructionEffects.effect(it.record) }
                as? CodeInstructionEffect.ControlFlow)?.kind == ControlFlowKind.RETURN
        }
    }

    private fun qualifySources(graph: CodeFixedControlFlowGraph,
        supplied: List<CodeFixedObservation>, ledger: CodeFixedBudgetLedger,
        checkpoint: () -> Unit, packedMode: Boolean, exactNormalPrioMemory: Boolean = false,
        frontier: (CodeValueUseFrontierReason, Long?, CodeFixedFrontierReason?) -> Unit,
        exactListDeleteWitness: Boolean = false): Map<Long, ShadowValue.Token> {
        if (supplied.size > SOURCE_LIMIT) {
            frontier(CodeValueUseFrontierReason.SOURCE_LIMIT, null, null)
            return emptyMap()
        }
        val ordered = supplied.sortedWith { left, right ->
            java.lang.Long.compareUnsigned(left.node.record.imageOffset().toBits(),
                right.node.record.imageOffset().toBits())
        }
        val byPhysicalKey = ordered.groupBy { it.node.record.imageOffset().toBits() }
        val result = HashMap<Long, ShadowValue.Token>()
        for ((_, candidates) in byPhysicalKey) {
            checkpoint()
            val first = candidates.first()
            val pc = first.node.record.textRelativePc().toBits()
            if (candidates.size != 1) {
                val identical = candidates.drop(1).all { sameSourceIdentity(first, it) }
                frontier(if (identical) CodeValueUseFrontierReason.DUPLICATE_SOURCE
                    else CodeValueUseFrontierReason.SOURCE_CONFLICT, pc, null)
                continue
            }
            val graphNode = graph.nodes[pc]
            val graphPhysicalMatches = graph.nodes.values.filter {
                it.record.imageOffset() == first.node.record.imageOffset()
            }
            if (graphPhysicalMatches.size != 1 || graphPhysicalMatches.any {
                    !sameRecordIdentity(first.node.record, it.record)
                }) {
                frontier(CodeValueUseFrontierReason.SOURCE_CONFLICT, pc, null)
                continue
            }
            val destination = sourceDestination(first, graphNode, packedMode,
                exactNormalPrioMemory, exactListDeleteWitness)
            if (destination == null) {
                val reason = if (!exactListDeleteWitness)
                    CodeValueUseFrontierReason.INVALID_SOURCE
                else if (!directEntryX0Source(first, graphNode))
                    CodeValueUseFrontierReason.DIRECT_ENTRY_X0_REQUIRED
                else CodeValueUseFrontierReason.SOURCE_ENCODING_CONFLICT
                frontier(reason, pc, null)
                continue
            }
            if (ledger.provenanceLimit < 1) {
                frontier(CodeValueUseFrontierReason.PRODUCER_BUDGET, pc, null)
                continue
            }
            val token = CodeValueUseToken(first.node.record.imageOffset().toBits(), pc,
                first.taskBaseOriginPc, first.displacement, listOf(pc),
                first.taskBaseSourceKind, destination.width, null, destination.extension)
            result[pc] = ShadowValue.Token(destination.index, token)
        }
        return result
    }

    private fun sameSourceIdentity(left: CodeFixedObservation,
        right: CodeFixedObservation): Boolean = left.node.record.textRelativePc() ==
        right.node.record.textRelativePc() && left.node.record.imageOffset() ==
        right.node.record.imageOffset() && left.node.record.encodedWordLeBits() ==
        right.node.record.encodedWordLeBits() && left.node.record.decode() ==
        right.node.record.decode() && left.taskBaseOriginPc == right.taskBaseOriginPc &&
        left.taskBaseSourceKind == right.taskBaseSourceKind &&
        left.displacement == right.displacement

    private data class SourceDestination(val index: Int, val width: Aarch64Instruction.Width,
        val extension: CodeValueExtension)

    private fun sourceDestination(source: CodeFixedObservation,
        graphNode: CodeFixedNode?, packedMode: Boolean,
        exactNormalPrioMemory: Boolean, exactListDeleteWitness: Boolean = false): SourceDestination? {
        if (graphNode == null || source.widthBytes !in setOf(4, 8) ||
            source.direction != MemoryDirection.READ ||
            !sameRecordIdentity(source.node.record, graphNode.record)) return null
        val effect = CodeInstructionEffects.effect(graphNode.record,
            exactListDeleteWitness = exactListDeleteWitness, exactNormalPrioMemory = exactNormalPrioMemory)
        val mnemonic = (graphNode.record.decode() as? CodeWordRecord.Decode.Recognized)
            ?.instruction()?.mnemonic()
        return when (effect) {
            is CodeInstructionEffect.BaseMemoryAccess -> {
                val destination = generalIndex(effect.valueRegister) ?: return null
                SourceDestination(destination, effect.valueRegister.width(),
                    if (packedMode && effect.widthBytes == 4) CodeValueExtension.ZERO_EXTEND_32
                    else CodeValueExtension.NONE).takeIf {
                    (mnemonic == Aarch64Instruction.Mnemonic.LDR ||
                        !packedMode && mnemonic == Aarch64Instruction.Mnemonic.LDAR && source.widthBytes == 8) &&
                        effect.direction == MemoryDirection.READ &&
                        effect.widthBytes == source.widthBytes &&
                        effect.valueRegister.width() == if (source.widthBytes == 4)
                            Aarch64Instruction.Width.W32 else Aarch64Instruction.Width.X64
                }
            }
            is CodeInstructionEffect.SignedWordLoad -> if (!packedMode) null else {
                val destination = generalIndex(effect.destination) ?: return null
                SourceDestination(destination, Aarch64Instruction.Width.X64,
                    CodeValueExtension.SIGN_EXTEND_32).takeIf {
                    mnemonic == Aarch64Instruction.Mnemonic.LDRSW && source.widthBytes == 4
                }
            }
            else -> null
        }
    }

    private fun directEntryX0Source(source: CodeFixedObservation,
        graphNode: CodeFixedNode?): Boolean {
        if (source.taskBaseSourceKind != CodeTaskBaseSourceKind.ENTRY_X0 || graphNode == null)
            return false
        val instruction = (graphNode.record.decode() as? CodeWordRecord.Decode.Recognized)
            ?.instruction() ?: return false
        val memory = instruction.operands().getOrNull(1) as? Aarch64Instruction.Memory
            ?: return false
        return instruction.mnemonic() == Aarch64Instruction.Mnemonic.LDR &&
            memory.base().number() == 0 &&
            memory.base().width() == Aarch64Instruction.Width.X64 &&
            memory.base().role() == Aarch64Instruction.Role.GENERAL &&
            memory.index().isEmpty && !memory.writeback() &&
            memory.addressing() == Aarch64Instruction.Addressing.OFFSET
    }

    private fun sameRecordIdentity(left: CodeWordRecord, right: CodeWordRecord): Boolean =
        left.textRelativePc() == right.textRelativePc() && left.imageOffset() == right.imageOffset() &&
            left.encodedWordLeBits() == right.encodedWordLeBits() && left.decode() == right.decode()

    private fun qualifySinks(graph: CodeFixedControlFlowGraph, blPcs: Set<Long>, retPcs: Set<Long>,
        retW0Pcs: Set<Long>, taskStoreW32Pcs: Set<Long>, storePcs: Set<Long>, exactPiTopWitness: Boolean,
        checkpoint: () -> Unit,
        frontier: (CodeValueUseFrontierReason, Long?, CodeFixedFrontierReason?) -> Unit): List<ShadowSink> {
        val requested = (blPcs.map { ShadowSink(it, CodeValueUseSinkKind.BL_X1, 1) } +
            retPcs.map { ShadowSink(it, CodeValueUseSinkKind.RET_X0, 0) } +
            retW0Pcs.map { ShadowSink(it, CodeValueUseSinkKind.RET_W0, 0) } +
            storePcs.map { pc ->
                val effect = graph.nodes[pc]?.let {
                    CodeInstructionEffects.effect(it.record, exactPiTopWitness = exactPiTopWitness)
                } as? CodeInstructionEffect.BaseMemoryAccess
                ShadowSink(pc, CodeValueUseSinkKind.STORE_VALUE,
                    effect?.valueRegister?.let(::generalIndex) ?: -1,
                    effect?.direction == MemoryDirection.WRITE)
            } +
            taskStoreW32Pcs.map { pc ->
                val effect = graph.nodes[pc]?.let {
                    CodeInstructionEffects.effect(it.record, exactNormalPrioMemory = true)
                } as? CodeInstructionEffect.BaseMemoryAccess
                val register = effect?.takeIf { it.direction == MemoryDirection.WRITE &&
                    it.widthBytes == 4 }?.valueRegister?.let(::generalIndex)
                ShadowSink(pc, CodeValueUseSinkKind.TASK_STORE_W32, register ?: 0,
                    register != null)
            }).sortedWith { left, right ->
                val pcOrder = java.lang.Long.compareUnsigned(left.pc, right.pc)
                if (pcOrder != 0) pcOrder else left.kind.compareTo(right.kind)
            }
        if (requested.size > SINK_LIMIT)
            frontier(CodeValueUseFrontierReason.SINK_LIMIT, null, null)
        val result = ArrayList<ShadowSink>()
        for (sink in requested.take(SINK_LIMIT)) {
            checkpoint()
            if (sink.kind == CodeValueUseSinkKind.STORE_VALUE) {
                val valid = sink.valid && sink.register in 0..30
                if (!valid) frontier(CodeValueUseFrontierReason.INVALID_SINK, sink.pc, null)
                result += sink.copy(valid = valid)
                continue
            }
            if (sink.kind == CodeValueUseSinkKind.TASK_STORE_W32) {
                if (!sink.valid) frontier(CodeValueUseFrontierReason.INVALID_SINK, sink.pc, null)
                result += sink
                continue
            }
            val expected = if (sink.kind == CodeValueUseSinkKind.BL_X1)
                ControlFlowKind.DIRECT_CALL else ControlFlowKind.RETURN
            val effect = graph.nodes[sink.pc]?.let { CodeInstructionEffects.effect(it.record) }
            if ((effect as? CodeInstructionEffect.ControlFlow)?.kind != expected) {
                frontier(CodeValueUseFrontierReason.INVALID_SINK, sink.pc, null)
                result += sink.copy(valid = false)
            } else result += sink
        }
        return result
    }

    private fun transferListDelete(state: ShadowState, node: CodeFixedNode,
        source: ShadowValue.Token?, ledger: CodeFixedBudgetLedger,
        frontier: (CodeValueUseFrontierReason, Long?, CodeFixedFrontierReason?) -> Unit): ShadowState {
        val transferred = transfer(state, node, source, ledger, false, frontier = frontier,
            exactListDeleteWitness = true)
        val effect = CodeInstructionEffects.effect(node.record, exactListDeleteWitness = true)
        if (effect !is CodeInstructionEffect.BaseMemoryAccess ||
            effect.direction != MemoryDirection.WRITE || effect.widthBytes != 8) return transferred
        val value = generalIndex(effect.valueRegister)?.let { state.registers[it] }
            as? ShadowValue.Token ?: return transferred
        val base = generalIndex(effect.base)?.let { state.registers[it] }
            as? ShadowValue.Token ?: return transferred
        val pc = node.record.textRelativePc().toBits()
        return when (val phase = state.listDeletePhase) {
            ListDeletePhase.None -> {
                val adjacent = try {
                    value.token.effectiveDisplacement ==
                        Math.addExact(base.token.effectiveDisplacement, 8L)
                } catch (_: ArithmeticException) { false }
                if (!adjacent || effect.displacement != 8L ||
                    !sameTaskOrigin(value.token, base.token)) transferred else {
                    if (!ledger.takeObservation()) {
                        frontier(CodeValueUseFrontierReason.OBSERVATION_BUDGET, pc, null)
                        transferred
                    } else transferred.copy(listDeletePhase = ListDeletePhase.First(
                        CodeListDeleteStoreSink(node.record, value.token, base.token,
                            effect.displacement), base.token, value.token))
                }
            }
            is ListDeletePhase.First -> {
                val matches = value.token.sameIdentity(phase.next) &&
                    base.token.sameIdentity(phase.previous) && effect.displacement == 0L &&
                    node.record.imageOffset() != phase.sink.record.imageOffset()
                if (!matches) transferred else {
                    if (!ledger.takeObservation()) {
                        frontier(CodeValueUseFrontierReason.OBSERVATION_BUDGET, pc, null)
                        transferred
                    } else transferred.copy(listDeletePhase = ListDeletePhase.Complete(
                        phase.sink, CodeListDeleteStoreSink(node.record, value.token,
                            base.token, effect.displacement), phase.next, phase.previous))
                }
            }
            is ListDeletePhase.Complete -> transferred
        }
    }

    private fun sameTaskOrigin(left: CodeValueUseToken, right: CodeValueUseToken): Boolean =
        left.taskBaseOriginPc == right.taskBaseOriginPc &&
            left.taskBaseSourceKind == right.taskBaseSourceKind

    private fun transfer(state: ShadowState, node: CodeFixedNode,
        source: ShadowValue.Token?, ledger: CodeFixedBudgetLedger,
        packedMode: Boolean, exactNormalPrioMemory: Boolean = false, exactPiTopWitness: Boolean = false,
        frontier: (CodeValueUseFrontierReason, Long?, CodeFixedFrontierReason?) -> Unit,
        exactListDeleteWitness: Boolean = false): ShadowState {
        val next = state.registers.toMutableList()
        fun kill(register: Int?, reason: CodeValueUseUnknownReason) {
            if (register != null) next[register] = ShadowValue.Unknown(setOf(reason))
        }
        fun withProducer(value: ShadowValue, pc: Long): ShadowValue = when (value) {
            is ShadowValue.Unknown -> value
            is ShadowValue.Token -> {
                val producers = (value.token.producerPcs + pc).toSet().sortedWith(
                    java.lang.Long::compareUnsigned)
                val limit = minOf(PRODUCER_LIMIT, ledger.provenanceLimit)
                if (producers.size > limit) {
                    frontier(CodeValueUseFrontierReason.PRODUCER_BUDGET, pc, null)
                    ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.PRODUCER_BUDGET))
                } else value.copy(token = value.token.copy(producerPcs = producers))
            }
            is ShadowValue.EntryArgument -> {
                val producers = (value.producerPcs + pc).toSet().sortedWith(
                    java.lang.Long::compareUnsigned)
                val limit = minOf(PRODUCER_LIMIT, ledger.provenanceLimit)
                if (producers.size > limit) {
                    frontier(CodeValueUseFrontierReason.PRODUCER_BUDGET, pc, null)
                    ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.PRODUCER_BUDGET))
                } else value.copy(producerPcs = producers)
            }
            is ShadowValue.Packed, is ShadowValue.Constant -> value
        }
        fun unknownAll() {
            val reason = if (!exactListDeleteWitness) CodeValueUseFrontierReason.UNKNOWN_EFFECT
            else when ((node.record.decode() as? CodeWordRecord.Decode.Recognized)
                    ?.instruction()?.mnemonic()) {
                Aarch64Instruction.Mnemonic.LDR ->
                    CodeValueUseFrontierReason.SOURCE_ENCODING_CONFLICT
                Aarch64Instruction.Mnemonic.MOV ->
                    CodeValueUseFrontierReason.MOVE_ENCODING_CONFLICT
                Aarch64Instruction.Mnemonic.STR ->
                    CodeValueUseFrontierReason.SINK_ENCODING_CONFLICT
                else -> CodeValueUseFrontierReason.UNKNOWN_EFFECT
            }
            frontier(reason, node.record.textRelativePc().toBits(), null)
            for (register in next.indices) next[register] = ShadowValue.Unknown(
                setOf(CodeValueUseUnknownReason.UNKNOWN_EFFECT))
        }
        when (val effect = CodeInstructionEffects.effect(node.record,
            exactListDeleteWitness = exactListDeleteWitness, exactNormalPrioMemory = exactNormalPrioMemory, exactPiTopWitness = exactPiTopWitness)) {
            is CodeInstructionEffect.RegisterCopy -> {
                val destination = generalIndex(effect.destination)
                val from = generalIndex(effect.source)
                if (destination != null) {
                    val sourceValue = from?.let { state.registers[it] }
                    next[destination] = when {
                        sourceValue is ShadowValue.Token &&
                            sourceValue.token.valueWidth == effect.destination.width() ->
                            withProducer(sourceValue, node.record.textRelativePc().toBits())
                        sourceValue is ShadowValue.Unknown &&
                            effect.destination.width() == effect.source.width() -> sourceValue
                        sourceValue is ShadowValue.EntryArgument &&
                            effect.destination.width() == Aarch64Instruction.Width.X64 &&
                            effect.source.width() == Aarch64Instruction.Width.X64 ->
                            withProducer(sourceValue, node.record.textRelativePc().toBits())
                        sourceValue is ShadowValue.Unknown &&
                            effect.destination.width() == effect.source.width() -> sourceValue
                        packedMode && sourceValue is ShadowValue.Packed &&
                            effect.destination.width() == Aarch64Instruction.Width.X64 -> sourceValue
                        packedMode && sourceValue is ShadowValue.Constant &&
                            effect.destination.width() == Aarch64Instruction.Width.X64 -> sourceValue
                        else -> ShadowValue.Unknown(
                            setOf(CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE))
                    }
                }
            }
            is CodeInstructionEffect.BaseMemoryAccess -> if (effect.direction == MemoryDirection.READ) {
                val destination = generalIndex(effect.valueRegister)
                if (destination != null) next[destination] = source?.takeIf {
                    it.destination == destination
                }?.copy(destination = destination) ?: ShadowValue.Unknown(
                    setOf(CodeValueUseUnknownReason.LOAD_OVERWRITE))
            }
            is CodeInstructionEffect.SignedWordLoad -> if (packedMode) {
                val destination = generalIndex(effect.destination)
                if (destination != null) next[destination] = source?.takeIf {
                    it.destination == destination &&
                        it.token.extension == CodeValueExtension.SIGN_EXTEND_32
                }?.copy(destination = destination) ?: ShadowValue.Unknown(
                    setOf(CodeValueUseUnknownReason.LOAD_OVERWRITE))
            } else unknownAll()
            is CodeInstructionEffect.ShiftedOr -> if (packedMode) {
                val destination = generalIndex(effect.destination)
                val left = generalIndex(effect.left)?.let { state.registers[it] }
                val right = generalIndex(effect.right)?.let { state.registers[it] }
                if (destination != null) next[destination] = if (left is ShadowValue.Token &&
                    right is ShadowValue.Token && effect.shift == 32 &&
                    left.token.extension == CodeValueExtension.SIGN_EXTEND_32 &&
                    right.token.extension == CodeValueExtension.ZERO_EXTEND_32 &&
                    left.token.imageOffset != right.token.imageOffset &&
                    left.token.textRelativePc != right.token.textRelativePc) {
                    ShadowValue.Packed(CodePackedTwoSources(left.token, right.token,
                        generalIndex(effect.left)!!, generalIndex(effect.right)!!,
                        node.record.textRelativePc().toBits(), effect.shift))
                } else ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.PACKED_INPUT))
            } else unknownAll()
            is CodeInstructionEffect.PairLoad -> {
                for (destination in effect.firstDestination + effect.secondDestination)
                    kill(destination, CodeValueUseUnknownReason.LOAD_OVERWRITE)
                for (base in effect.base) if (effect.writebackDisplacement != null)
                    kill(base, CodeValueUseUnknownReason.WRITEBACK)
            }
            is CodeInstructionEffect.BaseWriteback -> for (base in effect.base)
                kill(base, CodeValueUseUnknownReason.WRITEBACK)
            is CodeInstructionEffect.ControlFlow -> if (effect.kind == ControlFlowKind.DIRECT_CALL ||
                effect.kind == ControlFlowKind.INDIRECT_CALL) {
                for (register in 0..18) kill(register, CodeValueUseUnknownReason.CALL_CLOBBER)
                kill(30, CodeValueUseUnknownReason.CALL_CLOBBER)
            }
            is CodeInstructionEffect.GprWrites -> for (destination in effect.destinations)
                kill(destination, CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            is CodeInstructionEffect.ExclusiveLoad ->
                kill(generalIndex(effect.destination), CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            is CodeInstructionEffect.ExclusiveStore ->
                kill(generalIndex(effect.status), CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            is CodeInstructionEffect.LogicalImmediateOr ->
                kill(generalIndex(effect.destination), CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            is CodeInstructionEffect.RegisterWrite ->
                kill(generalIndex(effect.destination), CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            is CodeInstructionEffect.MoveWideWrite -> {
                val destination = generalIndex(effect.destination)
                if (packedMode && destination != null && effect.kind == MoveWideKind.NOT &&
                    effect.destination.width() == Aarch64Instruction.Width.X64 &&
                    effect.shift == 0 && effect.writeMask == -1L)
                    next[destination] = ShadowValue.Constant(effect.valueBits)
                else kill(destination, CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE)
            }
            is CodeInstructionEffect.AddSubtractImmediate -> {
                val destination = generalIndex(effect.destination)
                val sourceIndex = generalIndex(effect.source)
                if (destination != null) {
                    val sourceValue = sourceIndex?.let { state.registers[it] }
                    next[destination] = if (effect.kind == ArithmeticKind.SUB &&
                        effect.destination.width() == Aarch64Instruction.Width.W32 &&
                        sourceValue is ShadowValue.Token &&
                        sourceValue.token.valueWidth == Aarch64Instruction.Width.W32) {
                        val produced = withProducer(sourceValue,
                            node.record.textRelativePc().toBits())
                        if (produced is ShadowValue.Token) produced.copy(token =
                            produced.token.copy(subtractedImmediate = effect.immediate)) else produced
                    } else ShadowValue.Unknown(
                        setOf(CodeValueUseUnknownReason.NARROW_OR_KNOWN_WRITE))
                }
            }
            CodeInstructionEffect.PreserveGprs -> Unit
            is CodeInstructionEffect.Unknown -> {
                unknownAll()
            }
        }
        return ShadowState(next, state.listDeletePhase)
    }

    private fun join(left: ShadowState, right: ShadowState, pc: Long,
        ledger: CodeFixedBudgetLedger,
        frontier: (CodeValueUseFrontierReason, Long?, CodeFixedFrontierReason?) -> Unit,
        exactListDeleteWitness: Boolean = false): ShadowState {
        val phase = if (left.listDeletePhase == right.listDeletePhase)
            left.listDeletePhase else {
            if (exactListDeleteWitness)
                frontier(CodeValueUseFrontierReason.PATH_JOIN_CONFLICT, pc, null)
            ListDeletePhase.None
        }
        return ShadowState(left.registers.indices.map { index ->
            val a = left.registers[index]
            val b = right.registers[index]
            when {
                a == b -> a
                a is ShadowValue.Unknown && b is ShadowValue.Unknown ->
                    ShadowValue.Unknown(a.reasons + b.reasons)
                a is ShadowValue.Token && b is ShadowValue.Token &&
                    a.token.sameIdentity(b.token) -> {
                    val producers = (a.token.producerPcs + b.token.producerPcs).toSet().sortedWith(
                        java.lang.Long::compareUnsigned)
                    if (producers.size > minOf(PRODUCER_LIMIT, ledger.provenanceLimit)) {
                        frontier(CodeValueUseFrontierReason.PRODUCER_BUDGET, pc, null)
                        ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.PRODUCER_BUDGET))
                    } else a.copy(token = a.token.copy(producerPcs = producers))
                }
                a is ShadowValue.EntryArgument && b is ShadowValue.EntryArgument &&
                    a.argumentRegister == b.argumentRegister -> {
                    val producers = (a.producerPcs + b.producerPcs).toSet().sortedWith(
                        java.lang.Long::compareUnsigned)
                    if (producers.size > minOf(PRODUCER_LIMIT, ledger.provenanceLimit)) {
                        frontier(CodeValueUseFrontierReason.PRODUCER_BUDGET, pc, null)
                        ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.PRODUCER_BUDGET))
                    } else a.copy(producerPcs = producers)
                }
                else -> {
                    frontier(CodeValueUseFrontierReason.JOIN_CONFLICT, pc, null)
                    ShadowValue.Unknown(unknownReasons(a) + unknownReasons(b) +
                        CodeValueUseUnknownReason.JOIN_CONFLICT)
                }
            }
        }, phase)
    }

    private fun unknownReasons(value: ShadowValue): Set<CodeValueUseUnknownReason> =
        (value as? ShadowValue.Unknown)?.reasons.orEmpty()

    private fun generalIndex(register: Aarch64Instruction.Register): Int? = register.number()
        .takeIf { it in 0..30 && register.role() == Aarch64Instruction.Role.GENERAL }
}

private data class ValueSolve(val result: CodeValueUseResult, val valueComplete: Boolean)

internal data class CodeValueUseResult(val observations: List<CodeValueUseSinkObservation>,
    val frontiers: List<CodeValueUseFrontier>, val complete: Boolean)
internal data class CodePackedReturnResult(val observations: List<CodeValueUseSinkObservation>,
    val sourceObservations: List<CodeFixedObservation>, val frontiers: List<CodeValueUseFrontier>,
    val graphComplete: Boolean,
    val taskFlowComplete: Boolean, val valueFlowComplete: Boolean, val complete: Boolean)
internal data class CodeListDeleteWitness(val sourceObservations: List<CodeFixedObservation>,
    val sinks: List<CodeListDeleteStoreSink>, val selectedRecords: List<CodeWordRecord>,
    val candidateDisplacement: Long?, val frontiers: List<CodeValueUseFrontier>,
    val graphComplete: Boolean, val taskFlowComplete: Boolean,
    val valueFlowComplete: Boolean, val complete: Boolean)
internal data class CodeListDeleteStoreSink(val record: CodeWordRecord,
    val valueToken: CodeValueUseToken, val baseToken: CodeValueUseToken,
    val displacement: Long)
internal data class CodeValueUseSinkObservation(val pc: Long, val kind: CodeValueUseSinkKind,
    val value: CodeValueUseValue)
internal enum class CodeValueUseSinkKind { BL_X1, RET_X0, RET_W0, TASK_STORE_W32, STORE_VALUE }
internal sealed interface CodeValueUseValue {
    data class EntryArgument(val argumentRegister: Int, val producerPcs: List<Long>) : CodeValueUseValue
    data class Token(val token: CodeValueUseToken) : CodeValueUseValue
    data class PackedTwoSources(val packed: CodePackedTwoSources) : CodeValueUseValue
    data class KnownConstant(val value: Long) : CodeValueUseValue
    data class Unknown(val reasons: Set<CodeValueUseUnknownReason>) : CodeValueUseValue
}
internal data class CodePackedTwoSources(val unshiftedSigned: CodeValueUseToken,
    val shiftedZeroExtended: CodeValueUseToken, val unshiftedInputRegister: Int,
    val shiftedInputRegister: Int, val orrPc: Long, val shift: Int)
internal data class CodeValueUseToken(val imageOffset: Long, val textRelativePc: Long,
    val taskBaseOriginPc: Long, val effectiveDisplacement: Long, val producerPcs: List<Long>,
    val taskBaseSourceKind: CodeTaskBaseSourceKind = CodeTaskBaseSourceKind.SP_EL0,
    val valueWidth: Aarch64Instruction.Width = Aarch64Instruction.Width.X64,
    val subtractedImmediate: Long? = null,
    val extension: CodeValueExtension = CodeValueExtension.NONE) {
    fun sameIdentity(other: CodeValueUseToken): Boolean = imageOffset == other.imageOffset &&
        textRelativePc == other.textRelativePc && taskBaseOriginPc == other.taskBaseOriginPc &&
        taskBaseSourceKind == other.taskBaseSourceKind &&
        effectiveDisplacement == other.effectiveDisplacement && valueWidth == other.valueWidth &&
        subtractedImmediate == other.subtractedImmediate && extension == other.extension
}
internal enum class CodeValueExtension { NONE, ZERO_EXTEND_32, SIGN_EXTEND_32 }
internal enum class CodeValueUseUnknownReason {
    NOT_REACHABLE, LOAD_OVERWRITE, CALL_CLOBBER, NARROW_OR_KNOWN_WRITE, WRITEBACK,
    UNKNOWN_EFFECT, JOIN_CONFLICT, PRODUCER_BUDGET, STATE_BUDGET, OBSERVATION_BUDGET,
    INVALID_SINK, WRONG_WIDTH, PACKED_INPUT,
}
internal data class CodeValueUseFrontier(val reason: CodeValueUseFrontierReason, val pc: Long?,
    val graphReason: CodeFixedFrontierReason?)
internal enum class CodeValueUseFrontierReason {
    GRAPH_FRONTIER, SOURCE_LIMIT, SINK_LIMIT, INVALID_SOURCE, DUPLICATE_SOURCE, SOURCE_CONFLICT,
    INVALID_SINK, ENTRY_NOT_IN_GRAPH, SUCCESSOR_NOT_IN_GRAPH, UNKNOWN_EFFECT, JOIN_CONFLICT,
    PRODUCER_BUDGET, STATE_BUDGET, OBSERVATION_BUDGET, DIRECT_ENTRY_X0_REQUIRED,
    SOURCE_ENCODING_CONFLICT, MOVE_ENCODING_CONFLICT, SINK_ENCODING_CONFLICT,
    PATH_DISCONTINUITY, PATH_JOIN_CONFLICT,
}

private data class ShadowSink(val pc: Long, val kind: CodeValueUseSinkKind, val register: Int,
    val valid: Boolean = true)
private data class ShadowState(val registers: List<ShadowValue>,
    val listDeletePhase: ListDeletePhase = ListDeletePhase.None) {
    companion object {
        fun entry(arguments: Set<Int> = emptySet(), entryPc: Long = 0) = ShadowState(List(31) {
            if (it in arguments) ShadowValue.EntryArgument(it, listOf(entryPc)) else ShadowValue.Unknown(setOf(CodeValueUseUnknownReason.NOT_REACHABLE))
        })
    }
}
private sealed interface ListDeletePhase {
    data object None : ListDeletePhase
    data class First(val sink: CodeListDeleteStoreSink, val next: CodeValueUseToken,
        val previous: CodeValueUseToken) : ListDeletePhase
    data class Complete(val first: CodeListDeleteStoreSink,
        val second: CodeListDeleteStoreSink, val next: CodeValueUseToken,
        val previous: CodeValueUseToken) : ListDeletePhase
}
private sealed interface ShadowValue {
    data class EntryArgument(val argumentRegister: Int, val producerPcs: List<Long>) : ShadowValue
    data class Unknown(val reasons: Set<CodeValueUseUnknownReason>) : ShadowValue
    data class Token(val destination: Int, val token: CodeValueUseToken) : ShadowValue
    data class Packed(val packed: CodePackedTwoSources) : ShadowValue
    data class Constant(val value: Long) : ShadowValue

    fun project(): CodeValueUseValue = when (this) {
        is Unknown -> CodeValueUseValue.Unknown(reasons)
        is Token -> CodeValueUseValue.Token(token)
        is EntryArgument -> CodeValueUseValue.EntryArgument(argumentRegister, producerPcs)
        is Packed -> CodeValueUseValue.PackedTwoSources(packed)
        is Constant -> CodeValueUseValue.KnownConstant(value)
    }
}
