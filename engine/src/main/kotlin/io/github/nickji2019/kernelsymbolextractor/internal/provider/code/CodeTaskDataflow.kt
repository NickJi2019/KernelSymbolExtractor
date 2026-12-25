package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord

/** Finite task-relative lattice used by the member-relation production path. */
internal object CodeTaskDataflow {
    /** Bounded fixed-point analysis used by the member-relation production path. */
    fun analyzeFixedPoint(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}, entryX0TaskBase: Boolean = false,
        observeAcquireLoads: Boolean = false, entryX2TaskBase: Boolean = false,
        observePiBlockedOnStore: Boolean = false, observeNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, observeExactX64TaskStores: Boolean = false, directEntryX0Only: Boolean = false, exactPiTopWitness: Boolean = false): CodeFixedDataflowResult =
        solveFixedPoint(graph, entry, ledger, checkpoint, emptyMap(), entryX0TaskBase, false,
            observeAcquireLoads = observeAcquireLoads, entryX2TaskBase = entryX2TaskBase,
            observePiBlockedOnStore = observePiBlockedOnStore, observeNormalPrioMemory = observeNormalPrioMemory, atomicTaskWitness = atomicTaskWitness, observeExactX64TaskStores = observeExactX64TaskStores, directEntryX0Only = directEntryX0Only, exactPiTopWitness = exactPiTopWitness)
            .trace.dataflow

    /** Bounded opt-in analysis for copy_seccomp's non-LSE atomic bit-0 setter. */
    fun analyzeAtomicFlags(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit): CodeAtomicFlagsAnalysis {
        val solved = solveFixedPoint(graph, entry, ledger, checkpoint, emptyMap(), true, false,
            atomicFlags = true)
        return CodeAtomicFlagsAnalysis(solved.trace.dataflow,
            atomicFlagsWitness(graph, entry, solved, ledger, checkpoint))
    }

    private fun atomicFlagsWitness(graph: CodeFixedControlFlowGraph, entry: Long,
        solved: CodeFixedSolveOutcome, ledger: CodeFixedBudgetLedger,
        checkpoint: () -> Unit): CodeAtomicFlagsWitness {
        fun failed(reason: CodeAtomicFlagsWitnessReason) = CodeAtomicFlagsWitness(reason,
            null, null, emptyList())
        if (!graph.complete || !solved.trace.dataflow.complete || solved.solverIssues.isNotEmpty())
            return failed(CodeAtomicFlagsWitnessReason.INCOMPLETE)
        val currentReads = solved.trace.dataflow.observations.filter {
            it.direction == MemoryDirection.READ && it.widthBytes == 8 &&
                it.taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0
        }
        if (currentReads.isEmpty()) {
            return if (atomicFlagsCurrentReadProvablyAbsent(graph, solved.trace.dataflow))
                failed(CodeAtomicFlagsWitnessReason.NO_CURRENT_READ_COMPLETE)
            else failed(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN)
        }
        if (currentReads.size != 1)
            return failed(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN)
        val current = currentReads.single()
        val displacement = current.displacement
        if (displacement !in 0L..0xfffL)
            return failed(CodeAtomicFlagsWitnessReason.CHILD_ADD_UNSAFE)
        fun instruction(node: CodeFixedNode): Aarch64Instruction? =
            (node.record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
        val ordered = graph.nodes.values.sortedWith { left, right -> java.lang.Long.compareUnsigned(
            left.record.textRelativePc().toBits(), right.record.textRelativePc().toBits()) }
        val mrs = graph.nodes[current.taskBaseOriginPc]
            ?: return failed(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN)
        val currentLoad = current.node
        val loaded = (CodeInstructionEffects.effect(currentLoad.record) as?
            CodeInstructionEffect.BaseMemoryAccess)?.valueRegister
            ?: return failed(CodeAtomicFlagsWitnessReason.CURRENT_READ_UNPROVEN)
        val test = ordered.singleOrNull { node ->
            val typed = instruction(node)
            if (typed?.mnemonic() != Aarch64Instruction.Mnemonic.TBZ || typed.operands().size != 3)
                false
            else {
                val register = typed.operands()[0] as? Aarch64Instruction.Register
                val bit = typed.operands()[1] as? Aarch64Instruction.Immediate
                register?.number() == loaded.number() &&
                    register.width() == Aarch64Instruction.Width.W32 && bit?.value() == 0L &&
                    Integer.toUnsignedLong(node.record.encodedWordLeBits()) and 0xfff8001fL ==
                    0x36000000L.or(register.number().toLong())
            }
        } ?: return failed(CodeAtomicFlagsWitnessReason.BIT_TEST_UNPROVEN)
        val move = ordered.singleOrNull { node ->
            val effect = CodeInstructionEffects.effect(node.record) as?
                CodeInstructionEffect.RegisterCopy
            effect != null && !effect.zeroExtends && effect.destination.width() ==
                Aarch64Instruction.Width.X64 && effect.source.width() ==
                Aarch64Instruction.Width.X64 && generalIndex(effect.source) == 0
        } ?: return failed(CodeAtomicFlagsWitnessReason.CHILD_CHAIN_UNPROVEN)
        val moveEffect = CodeInstructionEffects.effect(move.record) as CodeInstructionEffect.RegisterCopy
        val childRegister = generalIndex(moveEffect.destination)
            ?: return failed(CodeAtomicFlagsWitnessReason.CHILD_CHAIN_UNPROVEN)
        val add = ordered.singleOrNull { node ->
            validAtomicFlagsAdd(node.record, childRegister, displacement)
        } ?: return failed(CodeAtomicFlagsWitnessReason.CHILD_ADD_UNSAFE)
        val addInstruction = instruction(add)!!
        val addDestination = generalIndex(addInstruction.operands()[0] as Aarch64Instruction.Register)!!
        val addIncoming = solved.incoming[add.record.textRelativePc().toBits()]?.registers
            ?.get(childRegister) as? CodeFixedValue.TaskRelative
        if (addIncoming?.sourceKind != CodeTaskBaseSourceKind.ENTRY_X0 ||
            addIncoming.originPc != entry || addIncoming.displacement != 0L ||
            addIncoming.producers != setOf(entry, move.record.textRelativePc().toBits()))
            return failed(CodeAtomicFlagsWitnessReason.CHILD_ARITHMETIC_UNSAFE)
        val loads = ordered.mapNotNull { node ->
            (CodeInstructionEffects.effect(node.record) as? CodeInstructionEffect.ExclusiveLoad)
                ?.let { node to it }
        }.filter { (_, effect) -> effect.width == Aarch64Instruction.Width.X64 &&
            generalIndex(effect.base) == addDestination }
        if (loads.size != 1) return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        val (exclusiveLoad, loadEffect) = loads.single()
        val addressAtLoad = solved.incoming[exclusiveLoad.record.textRelativePc().toBits()]
            ?.registers?.get(addDestination) as? CodeFixedValue.TaskRelative
        val addressKey = addressAtLoad?.takeIf {
            it.sourceKind == CodeTaskBaseSourceKind.ENTRY_X0 && it.originPc == entry &&
                it.displacement == displacement && it.producers == setOf(entry,
                    move.record.textRelativePc().toBits(), add.record.textRelativePc().toBits())
        }?.let { AtomicAddressKey(it.originPc, it.displacement) }
            ?: return failed(CodeAtomicFlagsWitnessReason.CHILD_ARITHMETIC_UNSAFE)
        val valueRegister = generalIndex(loadEffect.destination)
            ?: return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        val logical = ordered.singleOrNull { node ->
            (CodeInstructionEffects.effect(node.record) as?
                CodeInstructionEffect.LogicalImmediateOr)?.let { effect ->
                effect.immediate == 1L && generalIndex(effect.destination) == valueRegister &&
                    generalIndex(effect.source) == valueRegister
            } == true
        } ?: return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        val stores = ordered.mapNotNull { node ->
            (CodeInstructionEffects.effect(node.record) as? CodeInstructionEffect.ExclusiveStore)
                ?.let { node to it }
        }.filter { (_, effect) -> effect.width == Aarch64Instruction.Width.X64 &&
            generalIndex(effect.base) == addDestination && generalIndex(effect.value) == valueRegister }
        if (stores.size != 1) return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        val (store, storeEffect) = stores.single()
        val addressAtStore = solved.incoming[store.record.textRelativePc().toBits()]
            ?.registers?.get(addDestination) as? CodeFixedValue.TaskRelative
        if (addressAtStore?.sourceKind != CodeTaskBaseSourceKind.ENTRY_X0 ||
            addressAtStore.originPc != addressKey.originPc ||
            addressAtStore.displacement != addressKey.displacement ||
            addressAtStore.producers != setOf(entry, move.record.textRelativePc().toBits(),
                add.record.textRelativePc().toBits()))
            return failed(CodeAtomicFlagsWitnessReason.CHILD_ARITHMETIC_UNSAFE)
        val statusRegister = generalIndex(storeEffect.status)
            ?: return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        if (statusRegister == valueRegister || statusRegister == addDestination)
            return failed(CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN)
        val retry = ordered.singleOrNull { node ->
            val typed = instruction(node)
            if (typed?.mnemonic() != Aarch64Instruction.Mnemonic.CBNZ || typed.operands().size != 2)
                false
            else {
                val status = typed.operands()[0] as? Aarch64Instruction.Register
                val target = typed.operands()[1] as? Aarch64Instruction.PcTarget
                status?.number() == statusRegister && status.width() == Aarch64Instruction.Width.W32 &&
                    target?.address()?.toBits() == exclusiveLoad.record.textRelativePc().toBits()
            }
        } ?: return failed(CodeAtomicFlagsWitnessReason.RETRY_UNPROVEN)
        if (!provenEdge(graph, store, retry) ||
            retry.successors.count { it.kind == CodeFixedEdgeKind.PROVEN &&
                it.to == exclusiveLoad.record.textRelativePc().toBits() } != 1)
            return failed(CodeAtomicFlagsWitnessReason.RETRY_UNPROVEN)
        val predecessors = graph.nodes.values.filter { node -> node.successors.any {
            it.kind == CodeFixedEdgeKind.PROVEN &&
                it.to == exclusiveLoad.record.textRelativePc().toBits()
        } }
        if (predecessors.map { it.record.textRelativePc().toBits() }.toSet() != setOf(
                add.record.textRelativePc().toBits(), retry.record.textRelativePc().toBits()) ||
            !provenEdge(graph, add, exclusiveLoad))
            return failed(CodeAtomicFlagsWitnessReason.RETRY_UNPROVEN)
        val scalarReason = solveAtomicScalar(graph, entry, add, exclusiveLoad, logical, store,
            retry, addressKey, valueRegister, statusRegister, ledger, checkpoint)
        if (scalarReason != null) return failed(scalarReason)
        val testTarget = (instruction(test)?.operands()?.get(2) as?
            Aarch64Instruction.PcTarget)?.address()?.toBits()
            ?: return failed(CodeAtomicFlagsWitnessReason.BIT_TEST_UNPROVEN)
        if (!test.successors.contains(CodeFixedEdge(add.record.textRelativePc().toBits(),
                CodeFixedEdgeKind.PROVEN)) || !reachesReturn(graph, testTarget) ||
            retry.successors.none { it.kind == CodeFixedEdgeKind.PROVEN &&
                it.to != exclusiveLoad.record.textRelativePc().toBits() && reachesReturn(graph, it.to) })
            return failed(CodeAtomicFlagsWitnessReason.RETURN_UNPROVEN)
        checkpoint()
        val selected = listOf(mrs, move, currentLoad, test, add, exclusiveLoad, logical, store, retry)
        if (selected.map { it.record.textRelativePc().toBits() }.distinct().size != 9 ||
            selected != selected.sortedWith { left, right -> java.lang.Long.compareUnsigned(
                left.record.textRelativePc().toBits(), right.record.textRelativePc().toBits()) })
            return failed(CodeAtomicFlagsWitnessReason.STRUCTURE_UNPROVEN)
        if (!validAtomicSelectedRecords(selected.map { it.record }, displacement))
            return failed(CodeAtomicFlagsWitnessReason.SELECTED_RAW_TYPED_MISMATCH)
        return CodeAtomicFlagsWitness(CodeAtomicFlagsWitnessReason.WITNESSED, displacement,
            current, selected.map { it.record })
    }

    private fun atomicFlagsCurrentReadProvablyAbsent(graph: CodeFixedControlFlowGraph,
        dataflow: CodeFixedDataflowResult): Boolean {
        val observationsByPc = dataflow.observations.groupBy {
            it.node.record.textRelativePc().toBits()
        }
        for (node in graph.nodes.values) {
            when (CodeInstructionEffects.atomicFlagsCurrentSite(node.record)) {
                AtomicFlagsCurrentSite.NONE, AtomicFlagsCurrentSite.MRS_SP_EL0 -> Unit
                AtomicFlagsCurrentSite.CONTRADICTORY -> return false
                AtomicFlagsCurrentSite.X64_LDR -> {
                    val observations = observationsByPc[node.record.textRelativePc().toBits()]
                        .orEmpty().filter {
                            it.direction == MemoryDirection.READ && it.widthBytes == 8
                        }
                    if (observations.size != 1 ||
                        observations.single().taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0)
                        return false
                }
            }
        }
        return true
    }

    private fun solveAtomicScalar(graph: CodeFixedControlFlowGraph, entry: Long,
        add: CodeFixedNode, load: CodeFixedNode, logical: CodeFixedNode, store: CodeFixedNode,
        retry: CodeFixedNode, address: AtomicAddressKey, valueRegister: Int, statusRegister: Int,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit): CodeAtomicFlagsWitnessReason? {
        val addPc = add.record.textRelativePc().toBits()
        val loadPc = load.record.textRelativePc().toBits()
        val logicalPc = logical.record.textRelativePc().toBits()
        val storePc = store.record.textRelativePc().toBits()
        val retryPc = retry.record.textRelativePc().toBits()
        val loaded = AtomicScalarState.Loaded(address, Aarch64Instruction.Width.X64,
            loadPc, valueRegister)
        val bit0 = AtomicScalarState.Bit0Set(address, Aarch64Instruction.Width.X64,
            loadPc, logicalPc, valueRegister)
        val stored = AtomicScalarState.Stored(address, Aarch64Instruction.Width.X64,
            loadPc, logicalPc, storePc, statusRegister)
        val incoming = HashMap<Long, AtomicScalarState>()
        val queue = java.util.PriorityQueue<Long>(java.lang.Long::compareUnsigned)
        val scheduled = HashSet<Long>()
        var conflict: CodeAtomicFlagsWitnessReason? = null
        fun schedule(pc: Long, state: AtomicScalarState): Boolean {
            if (!ledger.takeStateChange()) {
                conflict = CodeAtomicFlagsWitnessReason.INCOMPLETE
                return false
            }
            incoming[pc] = state
            if (scheduled.add(pc)) queue.add(pc)
            return true
        }
        if (!schedule(entry, AtomicScalarState.Empty)) return conflict
        while (queue.isNotEmpty() && conflict == null) {
            checkpoint()
            val pc = queue.remove()
            scheduled.remove(pc)
            val node = graph.nodes[pc] ?: return CodeAtomicFlagsWitnessReason.STRUCTURE_UNPROVEN
            val state = incoming.getValue(pc)
            val outgoing = when (pc) {
                loadPc -> loaded
                logicalPc -> if (state == loaded) bit0 else {
                    conflict = CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN; state
                }
                storePc -> if (state == bit0) stored else {
                    conflict = CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN; state
                }
                retryPc -> if (state == stored) stored else {
                    conflict = CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN; state
                }
                else -> if (atomicScalarClobbers(state, node)) {
                    conflict = CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN; state
                } else state
            }
            if (conflict != null) break
            for (edge in node.successors.filter { it.kind == CodeFixedEdgeKind.PROVEN }
                .sortedWith { left, right -> java.lang.Long.compareUnsigned(left.to, right.to) }) {
                if (!graph.nodes.containsKey(edge.to))
                    return CodeAtomicFlagsWitnessReason.STRUCTURE_UNPROVEN
                if (edge.to == loadPc) {
                    val allowed = pc == addPc && outgoing == AtomicScalarState.Empty ||
                        pc == retryPc && outgoing == stored
                    if (!allowed) return CodeAtomicFlagsWitnessReason.SCALAR_JOIN_CONFLICT
                    if (incoming[loadPc] == null && !schedule(loadPc, loaded)) return conflict
                    continue
                }
                val previous = incoming[edge.to]
                val target = graph.nodes.getValue(edge.to)
                if (previous != null && previous != outgoing) {
                    if (isExactAtomicTerminalRet(target)) continue
                    return CodeAtomicFlagsWitnessReason.SCALAR_JOIN_CONFLICT
                }
                if (previous == null && !schedule(edge.to, outgoing)) return conflict
            }
        }
        return conflict ?: if (incoming[loadPc] == loaded && incoming[logicalPc] == loaded &&
            incoming[storePc] == bit0 && incoming[retryPc] == stored) null
        else CodeAtomicFlagsWitnessReason.SCALAR_CHAIN_UNPROVEN
    }

    private fun atomicScalarClobbers(state: AtomicScalarState, node: CodeFixedNode): Boolean {
        if (state == AtomicScalarState.Empty) return false
        val tracked = when (state) {
            is AtomicScalarState.Loaded -> setOf(state.valueRegister)
            is AtomicScalarState.Bit0Set -> setOf(state.valueRegister)
            is AtomicScalarState.Stored -> setOf(state.statusRegister)
            AtomicScalarState.Empty -> emptySet()
        }
        val writes = when (val effect = CodeInstructionEffects.effect(node.record)) {
            is CodeInstructionEffect.RegisterWrite -> setOfNotNull(generalIndex(effect.destination))
            is CodeInstructionEffect.RegisterCopy -> setOfNotNull(generalIndex(effect.destination))
            is CodeInstructionEffect.AddSubtractImmediate -> setOfNotNull(generalIndex(effect.destination))
            is CodeInstructionEffect.BaseMemoryAccess -> if (effect.direction == MemoryDirection.READ)
                setOfNotNull(generalIndex(effect.valueRegister)) else emptySet()
            is CodeInstructionEffect.ExclusiveLoad -> setOfNotNull(generalIndex(effect.destination))
            is CodeInstructionEffect.ExclusiveStore -> setOfNotNull(generalIndex(effect.status))
            is CodeInstructionEffect.LogicalImmediateOr -> setOfNotNull(generalIndex(effect.destination))
            is CodeInstructionEffect.GprWrites -> effect.destinations
            is CodeInstructionEffect.ControlFlow, CodeInstructionEffect.PreserveGprs -> emptySet()
            else -> return true
        }
        return writes.any { it in tracked }
    }

    private fun validAtomicFlagsAdd(record: CodeWordRecord, sourceRegister: Int,
        displacement: Long): Boolean {
        val typed = (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
            ?: return false
        if (typed.mnemonic() != Aarch64Instruction.Mnemonic.ADD || typed.operands().size != 3)
            return false
        val destination = typed.operands()[0] as? Aarch64Instruction.Register ?: return false
        val source = typed.operands()[1] as? Aarch64Instruction.Register ?: return false
        val immediate = typed.operands()[2] as? Aarch64Instruction.Immediate ?: return false
        val bits = Integer.toUnsignedLong(record.encodedWordLeBits())
        val rawSource = (bits ushr 5 and 0x1fL).toInt()
        val rawDestination = (bits and 0x1fL).toInt()
        val rawImmediate = bits ushr 10 and 0xfffL
        return bits and 0xffc00000L == 0x91000000L &&
            source.number() == sourceRegister && source.number() == rawSource &&
            destination.number() == rawDestination && source.width() == Aarch64Instruction.Width.X64 &&
            destination.width() == Aarch64Instruction.Width.X64 &&
            source.role() == Aarch64Instruction.Role.GENERAL &&
            destination.role() == Aarch64Instruction.Role.GENERAL &&
            source.shift() == Aarch64Instruction.Shift.none() &&
            source.extend() == Aarch64Instruction.Extend.none() &&
            destination.shift() == Aarch64Instruction.Shift.none() &&
            destination.extend() == Aarch64Instruction.Extend.none() &&
            immediate.value() == rawImmediate && rawImmediate == displacement
    }

    private fun validAtomicSelectedRecords(records: List<CodeWordRecord>, displacement: Long): Boolean {
        if (records.size != 9) return false
        val instructions = records.map {
            (it.decode() as? CodeWordRecord.Decode.Recognized)?.instruction() ?: return false
        }
        if (records.indices.any { records[it].textRelativePc() != instructions[it].pc() })
            return false
        fun register(instruction: Aarch64Instruction, index: Int) =
            instruction.operands().getOrNull(index) as? Aarch64Instruction.Register
        fun memory(instruction: Aarch64Instruction, index: Int) =
            instruction.operands().getOrNull(index) as? Aarch64Instruction.Memory
        fun immediate(instruction: Aarch64Instruction, index: Int) =
            instruction.operands().getOrNull(index) as? Aarch64Instruction.Immediate
        fun target(instruction: Aarch64Instruction, index: Int) =
            instruction.operands().getOrNull(index) as? Aarch64Instruction.PcTarget
        fun plain(register: Aarch64Instruction.Register?, width: Aarch64Instruction.Width) =
            register != null && register.width() == width &&
                register.role() == Aarch64Instruction.Role.GENERAL &&
                register.number() in 0..30 && register.shift() == Aarch64Instruction.Shift.none() &&
                register.extend() == Aarch64Instruction.Extend.none()
        val words = records.map { Integer.toUnsignedLong(it.encodedWordLeBits()) }
        val mrs = instructions[0]; val move = instructions[1]; val load = instructions[2]
        val test = instructions[3]; val add = instructions[4]; val ldxr = instructions[5]
        val orr = instructions[6]; val stxr = instructions[7]; val retry = instructions[8]
        val current = register(mrs, 0); val child = register(move, 0); val entryX0 = register(move, 1)
        val loaded = register(load, 0); val currentMemory = memory(load, 1)
        val tested = register(test, 0); val bit = immediate(test, 1); val testTarget = target(test, 2)
        val address = register(add, 0); val addSource = register(add, 1); val addImmediate = immediate(add, 2)
        val value = register(ldxr, 0); val loadMemory = memory(ldxr, 1)
        val orrDestination = register(orr, 0); val orrSource = register(orr, 1); val one = immediate(orr, 2)
        val status = register(stxr, 0); val stored = register(stxr, 1); val storeMemory = memory(stxr, 2)
        val retryStatus = register(retry, 0); val retryTarget = target(retry, 1)
        if (instructions.map { it.mnemonic() } != listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.MOV, Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.ADD,
                Aarch64Instruction.Mnemonic.LDXR, Aarch64Instruction.Mnemonic.ORR,
                Aarch64Instruction.Mnemonic.STXR, Aarch64Instruction.Mnemonic.CBNZ) ||
            instructions.map { it.operands().size } != listOf(2, 2, 2, 3, 3, 2, 3, 3, 2) ||
            !plain(current, Aarch64Instruction.Width.X64) ||
            mrs.operands().getOrNull(1) !is Aarch64Instruction.SystemRegister ||
            (mrs.operands()[1] as Aarch64Instruction.SystemRegister).name() !=
                Aarch64Instruction.SystemRegisterName.SP_EL0 ||
            !plain(child, Aarch64Instruction.Width.X64) || !plain(entryX0, Aarch64Instruction.Width.X64) ||
            entryX0!!.number() != 0 || !plain(loaded, Aarch64Instruction.Width.X64) ||
            currentMemory?.base()?.number() != current!!.number() || currentMemory.displacement() != displacement ||
            currentMemory.index().isPresent || currentMemory.addressing() != Aarch64Instruction.Addressing.OFFSET || currentMemory.writeback() ||
            !plain(tested, Aarch64Instruction.Width.W32) || tested!!.number() != loaded!!.number() || bit?.value() != 0L ||
            !plain(address, Aarch64Instruction.Width.X64) || !plain(addSource, Aarch64Instruction.Width.X64) ||
            addSource!!.number() != child!!.number() || addImmediate?.value() != displacement ||
            !plain(value, Aarch64Instruction.Width.X64) || loadMemory?.base()?.number() != address!!.number() ||
            loadMemory.displacement() != 0L || loadMemory.index().isPresent || loadMemory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
            loadMemory.writeback() || !plain(orrDestination, Aarch64Instruction.Width.X64) ||
            !plain(orrSource, Aarch64Instruction.Width.X64) || orrDestination!!.number() != value!!.number() ||
            orrSource!!.number() != value.number() || one?.value() != 1L ||
            !plain(status, Aarch64Instruction.Width.W32) || !plain(stored, Aarch64Instruction.Width.X64) ||
            stored!!.number() != value.number() || storeMemory?.base()?.number() != address.number() ||
            storeMemory.displacement() != 0L || storeMemory.index().isPresent || storeMemory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
            storeMemory.writeback() || !plain(retryStatus, Aarch64Instruction.Width.W32) ||
            retryStatus!!.number() != status!!.number() || retryTarget?.address() != ldxr.pc() ||
            testTarget?.address()?.toBits() != retry.pc().toBits() + 4L) return false
        val rawCurrent = (words[0] and 0x1fL).toInt()
        val rawMoveSource = (words[1] ushr 16 and 0x1fL).toInt()
        val rawMoveDestination = (words[1] and 0x1fL).toInt()
        val rawLoadDestination = (words[2] and 0x1fL).toInt()
        val rawLoadBase = (words[2] ushr 5 and 0x1fL).toInt()
        val rawLoadDisplacement = (words[2] ushr 10 and 0xfffL) * 8L
        fun branchTarget(pc: Long, word: Long, bits: Int): Long {
            val encoded = word ushr 5 and ((1L shl bits) - 1)
            val signed = encoded shl (64 - bits) shr (64 - bits)
            return pc + (signed shl 2)
        }
        return words[0] and 0xffffffe0L == 0xd5384100L && rawCurrent == current.number() &&
            words[1] and 0xffe0ffe0L == 0xaa0003e0L && rawMoveSource == entryX0.number() &&
            rawMoveDestination == child.number() && words[2] and 0xffc00000L == 0xf9400000L &&
            rawLoadDestination == loaded.number() && rawLoadBase == current.number() &&
            rawLoadDisplacement == displacement && words[3] and 0xfff80000L == 0x36000000L &&
            (words[3] and 0x1fL).toInt() == tested.number() &&
            branchTarget(test.pc().toBits(), words[3], 14) == testTarget.address().toBits() &&
            validAtomicFlagsAdd(records[4], child.number(), displacement) &&
            words[5] and 0xfffffc00L == 0xc85f7c00L &&
            (words[5] and 0x1fL).toInt() == value.number() &&
            (words[5] ushr 5 and 0x1fL).toInt() == address.number() &&
            words[6] and 0xfffffc00L == 0xb2400000L &&
            (words[6] and 0x1fL).toInt() == value.number() &&
            (words[6] ushr 5 and 0x1fL).toInt() == value.number() &&
            words[7] and 0xffe0fc00L == 0xc8007c00L &&
            (words[7] ushr 16 and 0x1fL).toInt() == status.number() &&
            (words[7] and 0x1fL).toInt() == value.number() &&
            (words[7] ushr 5 and 0x1fL).toInt() == address.number() &&
            words[8] and 0xff000000L == 0x35000000L &&
            (words[8] and 0x1fL).toInt() == status.number() &&
            branchTarget(retry.pc().toBits(), words[8], 19) == retryTarget.address().toBits()
    }

    private fun provenEdge(graph: CodeFixedControlFlowGraph, from: CodeFixedNode,
        to: CodeFixedNode): Boolean = graph.nodes[from.record.textRelativePc().toBits()]?.successors
        ?.contains(CodeFixedEdge(to.record.textRelativePc().toBits(), CodeFixedEdgeKind.PROVEN)) == true

    private fun reachesReturn(graph: CodeFixedControlFlowGraph, start: Long): Boolean {
        val pending = ArrayDeque<Long>()
        val seen = HashSet<Long>()
        pending += start
        while (pending.isNotEmpty()) {
            val pc = pending.removeFirst()
            if (!seen.add(pc)) continue
            val node = graph.nodes[pc] ?: return false
            if ((CodeInstructionEffects.effect(node.record) as?
                    CodeInstructionEffect.ControlFlow)?.kind == ControlFlowKind.RETURN) return true
            node.successors.filter { it.kind == CodeFixedEdgeKind.PROVEN }.forEach { pending += it.to }
        }
        return false
    }

    /** Opt-in source analysis for the private packed-return witness. */
    fun analyzePackedSources(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger,
        checkpoint: () -> Unit): CodeFixedDataflowResult =
        solveFixedPoint(graph, entry, ledger, checkpoint, emptyMap(), false, true).trace.dataflow

    /** Bounded test diagnostic. It observes the same solve without replaying transfers. */
    fun analyzeFixedPointWithTrace(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        watch: Map<Long, Set<Int>>): CodeFixedTraceResult {
        val immutableWatch = validateWatch(watch)
        return solveFixedPoint(graph, entry, ledger, checkpoint, immutableWatch, false, false).trace
    }

    /** Private bounded X1-at-call witness shared by the COMM and PI_WAITERS recipes. */
    fun analyzeTargetCallIncomingState(start: Long, end: Long, imageOffset: Long,
        entry: Long, targetPc: Long, ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {},
        taskBaseSourceKind: CodeTaskBaseSourceKind = CodeTaskBaseSourceKind.SP_EL0,
        decodeRecord: (pc: Long, imageOffset: Long) -> CodeWordRecord): CodeTargetCallWitness {
        val graph = CodeControlFlow.buildTargetCallPrefix(start, end, imageOffset, entry, targetPc,
            ledger, checkpoint, decodeRecord)
        val solved = solveFixedPoint(graph, entry, ledger, checkpoint,
            mapOf(targetPc to setOf(1)), taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0,
            false, exactTargetWitness = true)
        val targetValue = solved.incoming[targetPc]?.registers?.get(1)
        val taskValue = targetValue as? CodeFixedValue.TaskRelative
        val numeric = taskValue?.takeIf { it.sourceKind == taskBaseSourceKind }
        val producerPcs = numeric?.producers.orEmpty()
            .sortedWith(java.lang.Long::compareUnsigned)
        val chain = numeric?.let { producerChain(graph, entry, targetPc, it, taskBaseSourceKind) }
        val selectedRecords = chain?.let { selected ->
            (selected.producerPcs + targetPc)
                .distinct().sortedWith(java.lang.Long::compareUnsigned)
                .mapNotNull { graph.nodes[it]?.record }
                .takeIf { it.size == selected.producerPcs.size + 1 }
        }.orEmpty()
        val targetRecord = graph.nodes[targetPc]?.record?.takeIf {
            solved.outgoing[targetPc] != null
        }
        val reason = when {
            graph.structuralIssues.isNotEmpty() -> CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE
            solved.solverIssues.isNotEmpty() -> CodeTargetCallWitnessReason.SOLVER_INELIGIBLE
            !graph.nodes.containsKey(targetPc) -> CodeTargetCallWitnessReason.TARGET_NOT_REACHED
            solved.outgoing[targetPc] == null -> CodeTargetCallWitnessReason.TARGET_NOT_PROCESSED
            targetValue !is CodeFixedValue.TaskRelative -> CodeTargetCallWitnessReason.X1_UNKNOWN
            targetValue.sourceKind != taskBaseSourceKind ->
                if (taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0)
                    CodeTargetCallWitnessReason.X1_NOT_SP_EL0
                else CodeTargetCallWitnessReason.X1_NOT_ENTRY_X0
            chain == null -> CodeTargetCallWitnessReason.PRODUCER_CHAIN_UNPROVEN
            else -> CodeTargetCallWitnessReason.WITNESSED
        }
        return CodeTargetCallWitness(reason == CodeTargetCallWitnessReason.WITNESSED, reason,
            numeric?.displacement, numeric?.originPc, producerPcs, chain,
            graph.structuralIssues.toList(), solved.solverIssues.toList(), selectedRecords,
            targetRecord)
    }

    private fun solveFixedPoint(graph: CodeFixedControlFlowGraph, entry: Long,
        ledger: CodeFixedBudgetLedger, checkpoint: () -> Unit,
        watch: Map<Long, Set<Int>>, entryX0TaskBase: Boolean,
        packedSources: Boolean, observeAcquireLoads: Boolean = false,
        exactTargetWitness: Boolean = false, entryX2TaskBase: Boolean = false,
        observePiBlockedOnStore: Boolean = false, observeNormalPrioMemory: Boolean = false, atomicTaskWitness: Boolean = false, observeExactX64TaskStores: Boolean = false, directEntryX0Only: Boolean = false, exactPiTopWitness: Boolean = false, atomicFlags: Boolean = false): CodeFixedSolveOutcome {
        val frontiers = ArrayList<CodeFixedFrontier>(graph.frontiers)
        val solverIssues = ArrayList<CodeFixedEligibilityIssue>()
        val piBlockedOnIssues = linkedSetOf<CodePiBlockedOnIssue>()
        var incomplete = !graph.complete
        var stateBudgetAborted = false
        fun frontier(reason: CodeFixedFrontierReason, node: CodeFixedNode? = null) {
            incomplete = true
            solverIssues += CodeFixedEligibilityIssue(reason,
                node?.record?.textRelativePc()?.toBits())
            if (frontiers.size < CodeFixedBudgets.DIAGNOSTIC_LIMIT)
                frontiers += CodeFixedFrontier(reason,
                    node?.record?.textRelativePc()?.toBits(), node?.record?.encodedWordLeBits())
        }
        val incoming = HashMap<Long, CodeFixedState>()
        val queue = java.util.PriorityQueue<Long>(java.lang.Long::compareUnsigned)
        val scheduled = HashSet<Long>()
        fun schedule(pc: Long, state: CodeFixedState): Boolean {
            if (!ledger.takeStateChange()) {
                stateBudgetAborted = true
                frontier(CodeFixedFrontierReason.STATE_BUDGET, graph.nodes[pc])
                return false
            }
            incoming[pc] = state
            if (scheduled.add(pc)) queue.add(pc)
            return true
        }
        if (!schedule(entry, CodeFixedState.entry(entry, entryX0TaskBase, entryX2TaskBase, observePiBlockedOnStore))) {
            val dataflow = CodeFixedDataflowResult(emptyList(), frontiers.toList(), false, piBlockedOnIssues)
            return CodeFixedSolveOutcome(CodeFixedTraceResult(dataflow,
                traceSnapshots(graph, watch, incoming, emptyMap(), stateBudgetAborted)),
                incoming, emptyMap(), solverIssues)
        }
        val watchedOutgoing = HashMap<Long, CodeFixedState>()
        while (queue.isNotEmpty()) {
            checkpoint()
            val pc = queue.remove()
            scheduled.remove(pc)
            val node = graph.nodes[pc] ?: run {
                frontier(CodeFixedFrontierReason.SUCCESSOR_OUT_OF_WINDOW)
                continue
            }
            val graphNamedUnknownEffect = graph.frontiers.any {
                it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT &&
                    it.pc == node.record.textRelativePc().toBits()
            }
            val outgoing = transferFixed(incoming.getValue(pc), node, ledger,
                graphNamedUnknownEffect, packedSources, exactTargetWitness, observeNormalPrioMemory, atomicTaskWitness, observeExactX64TaskStores, exactPiTopWitness, ::frontier)
            if (watch.containsKey(pc)) watchedOutgoing[pc] = outgoing
            for (edge in node.successors.sortedWith { left, right ->
                    java.lang.Long.compareUnsigned(left.to, right.to)
                }) {
                // CFG already owns and names an edge whose target could not become a node.
                if (!graph.nodes.containsKey(edge.to)) continue
                val previous = incoming[edge.to]
                val joined = if (previous == null) outgoing else
                    if (atomicFlags && isExactAtomicTerminalRet(graph.nodes.getValue(edge.to)))
                        joinAtomicTerminal(previous, outgoing)
                    else joinFixed(previous, outgoing, node, ledger, ::frontier)
                if (previous != joined && !schedule(edge.to, joined)) break
            }
        }

        checkpoint()
        val observations = LinkedHashMap<CodeFixedObservationKey, CodeFixedObservation>()
        val orderedNodes = graph.nodes.values.sortedWith { left, right ->
            java.lang.Long.compareUnsigned(left.record.textRelativePc().toBits(),
                right.record.textRelativePc().toBits())
        }
        for (node in orderedNodes) {
            val state = incoming[node.record.textRelativePc().toBits()] ?: continue
            val piAccess = if (!observePiBlockedOnStore) null else
                when (val classification =
                    CodeInstructionEffects.classifyPiBlockedOnStore(node.record)) {
                    is CodePiBlockedOnStoreClassification.Exact -> {
                        val base = state.registers[2] as? CodeFixedValue.TaskRelative
                        when {
                            !state.entryX1Waiter -> {
                                incomplete = true
                                piBlockedOnIssues += CodePiBlockedOnIssue.WAITER_LINEAGE
                                null
                            }
                            base == null || base.sourceKind != CodeTaskBaseSourceKind.ENTRY_X2 ||
                                base.originPc != entry || base.displacement != 0L ||
                                base.producers != setOf(entry) -> {
                                incomplete = true
                                piBlockedOnIssues += CodePiBlockedOnIssue.DIRECT_X2_REQUIRED
                                null
                            }
                            else -> classification.access
                        }
                    }
                    CodePiBlockedOnStoreClassification.Contradictory -> {
                        incomplete = true
                        piBlockedOnIssues += CodePiBlockedOnIssue.RAW_TYPED_CONTRADICTORY
                        null
                    }
                    CodePiBlockedOnStoreClassification.NotTarget -> null
                }
            val effect = piAccess ?: CodeInstructionEffects.effect(node.record, exactTargetWitness, observeNormalPrioMemory, atomicTaskWitness, observeExactX64TaskStores, exactPiTopWitness)
            val access = when (effect) {
                is CodeInstructionEffect.BaseMemoryAccess -> effect.let {
                    MemoryAccess(it.valueRegister, it.base, it.displacement, it.widthBytes,
                        it.direction)
                }
                is CodeInstructionEffect.SignedWordLoad -> effect.takeIf { packedSources }
                    ?.let { MemoryAccess(it.destination, it.base, it.displacement, 4,
                        MemoryDirection.READ) }
                else -> null
            } ?: continue
            val mnemonic = (node.record.decode() as? CodeWordRecord.Decode.Recognized)
                ?.instruction()?.mnemonic()
            // The C shadow enumerates only the accesses consumed by the current CRED recipe.
            if (mnemonic != Aarch64Instruction.Mnemonic.LDR &&
                mnemonic != Aarch64Instruction.Mnemonic.STLR &&
                !(atomicTaskWitness && mnemonic == Aarch64Instruction.Mnemonic.CASA) &&
                !(observeAcquireLoads && mnemonic == Aarch64Instruction.Mnemonic.LDAR) &&
                !(piAccess != null && mnemonic == Aarch64Instruction.Mnemonic.STR) &&
                !(observeNormalPrioMemory && mnemonic == Aarch64Instruction.Mnemonic.STR && access.widthBytes == 4) &&
                !(exactPiTopWitness && mnemonic == Aarch64Instruction.Mnemonic.STR) &&
                !(observeExactX64TaskStores && mnemonic == Aarch64Instruction.Mnemonic.STR && access.direction == MemoryDirection.WRITE && access.widthBytes == 8) &&
                !(packedSources && mnemonic == Aarch64Instruction.Mnemonic.LDRSW)) continue
            val baseIndex = generalIndex(access.base)
            val base = baseIndex?.let { state.registers[it] }
            if (base !is CodeFixedValue.TaskRelative) {
                frontier(CodeFixedFrontierReason.UNKNOWN_BASE, node)
                continue
            }
            if (observeExactX64TaskStores &&
                mnemonic == Aarch64Instruction.Mnemonic.STR &&
                access.direction == MemoryDirection.WRITE && access.widthBytes == 8 &&
                base.sourceKind == CodeTaskBaseSourceKind.ENTRY_X0 &&
                (base.originPc != entry || base.displacement != 0L ||
                    base.producers != setOf(entry))) {
                frontier(CodeFixedFrontierReason.UNKNOWN_BASE, node)
                continue
            }
            if (directEntryX0Only && (baseIndex != 0 ||
                    base.sourceKind != CodeTaskBaseSourceKind.ENTRY_X0 ||
                    base.originPc != entry || base.displacement != 0L ||
                    base.producers != setOf(entry))) {
                frontier(CodeFixedFrontierReason.UNKNOWN_BASE, node)
                continue
            }
            val displacement = try { Math.addExact(base.displacement, access.displacement) }
                catch (_: ArithmeticException) {
                    frontier(CodeFixedFrontierReason.UNKNOWN_BASE, node)
                    continue
                }
            val key = CodeFixedObservationKey(node.record.textRelativePc().toBits(),
                access.direction, access.widthBytes, displacement, base.originPc, base.sourceKind)
            if (!observations.containsKey(key)) {
                if (!ledger.takeObservation()) {
                    frontier(CodeFixedFrontierReason.OBSERVATION_BUDGET, node)
                    break
                }
                observations[key] = CodeFixedObservation(node, displacement, access.widthBytes,
                    access.direction, base.originPc,
                    base.producers.sortedWith(java.lang.Long::compareUnsigned), base.sourceKind)
            }
        }
        val dataflow = CodeFixedDataflowResult(observations.values.toList(), frontiers.toList(),
            !incomplete, piBlockedOnIssues)
        return CodeFixedSolveOutcome(CodeFixedTraceResult(dataflow,
            traceSnapshots(graph, watch, incoming, watchedOutgoing, stateBudgetAborted)),
            incoming, watchedOutgoing, solverIssues)
    }

    private fun producerChain(graph: CodeFixedControlFlowGraph, entry: Long, targetPc: Long,
        value: CodeFixedValue.TaskRelative,
        sourceKind: CodeTaskBaseSourceKind): CodeTargetCallProducerChain? {
        if (sourceKind == CodeTaskBaseSourceKind.ENTRY_X0) {
            val addCandidates = value.producers.mapNotNull { pc ->
                val effect = graph.nodes[pc]?.record?.let {
                    CodeInstructionEffects.effect(it, true)
                } as? CodeInstructionEffect.AddSubtractImmediate
                pc.takeIf { effect?.kind == ArithmeticKind.ADD &&
                    generalIndex(effect.destination) == 1 &&
                    effect.destination.width() == Aarch64Instruction.Width.X64 &&
                    generalIndex(effect.source) == 0 &&
                    effect.source.width() == Aarch64Instruction.Width.X64 &&
                    effect.immediate == value.displacement }
            }
            if (addCandidates.size != 1) return null
            val addPc = addCandidates.single()
            if (value.originPc != entry || value.producers != setOf(entry, addPc) ||
                !dominates(graph, entry, addPc, targetPc)) return null
            return CodeTargetCallProducerChain.EntryDirectAdd(entry, addPc)
        }
        val originNode = graph.nodes[value.originPc] ?: return null
        val originEffect = CodeInstructionEffects.effect(originNode.record, true)
            as? CodeInstructionEffect.RegisterWrite ?: return null
        if (originEffect.systemRegister != Aarch64Instruction.SystemRegisterName.SP_EL0 ||
            originEffect.destination.width() != Aarch64Instruction.Width.X64) return null
        val sourceRegister = generalIndex(originEffect.destination) ?: return null
        val viaMoveAddCandidates = value.producers.mapNotNull { pc ->
            val effect = graph.nodes[pc]?.record?.let { CodeInstructionEffects.effect(it, true) }
                as? CodeInstructionEffect.AddSubtractImmediate
            pc.takeIf { effect?.kind == ArithmeticKind.ADD &&
                generalIndex(effect.destination) == sourceRegister &&
                generalIndex(effect.source) == sourceRegister &&
                effect.immediate == value.displacement }
        }
        val moveCandidates = value.producers.mapNotNull { pc ->
            val effect = graph.nodes[pc]?.record?.let { CodeInstructionEffects.effect(it, true) }
                as? CodeInstructionEffect.RegisterCopy
            pc.takeIf { effect != null && generalIndex(effect.destination) == 1 &&
                generalIndex(effect.source) == sourceRegister && !effect.zeroExtends }
        }
        if (viaMoveAddCandidates.size == 1 && moveCandidates.size == 1) {
            val addPc = viaMoveAddCandidates.single()
            val movePc = moveCandidates.single()
            if (value.producers == setOf(value.originPc, addPc, movePc) &&
                dominates(graph, entry, value.originPc, addPc) &&
                dominates(graph, entry, addPc, movePc) &&
                dominates(graph, entry, movePc, targetPc))
                return CodeTargetCallProducerChain.ViaMove(value.originPc, addPc, movePc)
        }
        val directAddCandidates = value.producers.mapNotNull { pc ->
            val effect = graph.nodes[pc]?.record?.let { CodeInstructionEffects.effect(it, true) }
                as? CodeInstructionEffect.AddSubtractImmediate
            pc.takeIf { effect?.kind == ArithmeticKind.ADD &&
                generalIndex(effect.destination) == 1 &&
                effect.destination.width() == Aarch64Instruction.Width.X64 &&
                generalIndex(effect.source) == sourceRegister &&
                effect.source.width() == Aarch64Instruction.Width.X64 &&
                effect.immediate == value.displacement }
        }
        if (directAddCandidates.size != 1) return null
        val addPc = directAddCandidates.single()
        if (value.producers != setOf(value.originPc, addPc) ||
            !dominates(graph, entry, value.originPc, addPc) ||
            !dominates(graph, entry, addPc, targetPc)) return null
        return CodeTargetCallProducerChain.DirectAdd(value.originPc, addPc)
    }

    private fun dominates(graph: CodeFixedControlFlowGraph, entry: Long,
        dominator: Long, target: Long): Boolean {
        if (dominator == target) return true
        if (entry == dominator) return true
        val seen = HashSet<Long>()
        val pending = ArrayDeque<Long>()
        if (entry != dominator && graph.nodes.containsKey(entry)) {
            seen += entry
            pending += entry
        }
        while (pending.isNotEmpty()) {
            val pc = pending.removeFirst()
            if (pc == target) return false
            for (edge in graph.nodes[pc]?.successors.orEmpty())
                if (edge.to != dominator && graph.nodes.containsKey(edge.to) && seen.add(edge.to))
                    pending += edge.to
        }
        return true
    }

    private fun validateWatch(watch: Map<Long, Set<Int>>): Map<Long, Set<Int>> {
        require(watch.size <= 32) { "watch contains more than 32 PCs" }
        val ordered = LinkedHashMap<Long, Set<Int>>()
        for ((pc, registers) in watch.entries.sortedWith { left, right ->
                java.lang.Long.compareUnsigned(left.key, right.key)
            }) {
            require(pc and 3L == 0L) { "watch PC must be four-byte aligned" }
            require(registers.size <= 4) { "watch contains more than 4 GPRs for one PC" }
            require(registers.all { it in 0..30 }) { "watch GPR must be in 0..30" }
            ordered[pc] = java.util.Collections.unmodifiableSet(registers.toSortedSet())
        }
        return java.util.Collections.unmodifiableMap(ordered)
    }

    private fun traceSnapshots(graph: CodeFixedControlFlowGraph, watch: Map<Long, Set<Int>>,
        incoming: Map<Long, CodeFixedState>, outgoing: Map<Long, CodeFixedState>,
        stateBudgetAborted: Boolean): List<CodeFixedTraceSnapshot> = watch.map { (pc, registers) ->
        val status = when {
            !graph.nodes.containsKey(pc) -> CodeFixedTraceNodeStatus.NOT_IN_CFG
            outgoing.containsKey(pc) -> CodeFixedTraceNodeStatus.PROCESSED
            stateBudgetAborted -> CodeFixedTraceNodeStatus.BUDGET_ABORTED
            else -> CodeFixedTraceNodeStatus.NOT_PROCESSED
        }
        fun project(state: CodeFixedState?): Map<Int, CodeFixedTraceValue> = if (state == null)
            emptyMap() else java.util.Collections.unmodifiableMap(registers.associateWith { register ->
                when (val value = state.registers[register]) {
                    is CodeFixedValue.TaskRelative -> CodeFixedTraceValue.TaskRelative(
                        value.originPc, value.displacement, value.sourceKind)
                    is CodeFixedValue.Unknown -> CodeFixedTraceValue.Unknown(value.reasons
                        .map { CodeFixedTraceUnknownReason.valueOf(it.name) }.toSortedSet().let {
                            java.util.Collections.unmodifiableSet(it)
                        })
                }
            })
        CodeFixedTraceSnapshot(pc, status, project(incoming[pc]), project(outgoing[pc]))
    }.let { java.util.Collections.unmodifiableList(it) }

    private fun transferFixed(state: CodeFixedState, node: CodeFixedNode,
        ledger: CodeFixedBudgetLedger, graphNamedUnknownEffect: Boolean,
        packedSources: Boolean, exactTargetWitness: Boolean, observeNormalPrioMemory: Boolean, atomicTaskWitness: Boolean, observeExactX64TaskStores: Boolean, exactPiTopWitness: Boolean,
        frontier: (CodeFixedFrontierReason, CodeFixedNode?) -> Unit): CodeFixedState {
        val next = state.registers.toMutableList()
        fun unknown(index: Int?, reason: CodeFixedUnknownReason) {
            if (index != null) next[index] = CodeFixedValue.Unknown(setOf(reason))
        }
        fun taskWithProducer(value: CodeFixedValue.TaskRelative, producer: Long): CodeFixedValue {
            val producers = value.producers + producer
            if (producers.size > ledger.provenanceLimit) {
                frontier(CodeFixedFrontierReason.PROVENANCE_BUDGET, node)
                return CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.PROVENANCE_BUDGET))
            }
            return value.copy(producers = producers)
        }
        val effect = CodeInstructionEffects.effect(node.record, exactTargetWitness, observeNormalPrioMemory, atomicTaskWitness, observeExactX64TaskStores, exactPiTopWitness)
        val entryX1Waiter = state.entryX1Waiter && !killsEntryX1Waiter(effect)
        when (effect) {
            is CodeInstructionEffect.RegisterWrite -> {
                val destination = generalIndex(effect.destination)
                if (destination != null && effect.destination.width() == Aarch64Instruction.Width.X64 &&
                    effect.systemRegister == Aarch64Instruction.SystemRegisterName.SP_EL0) {
                    if (ledger.provenanceLimit < 1) {
                        frontier(CodeFixedFrontierReason.PROVENANCE_BUDGET, node)
                        next[destination] = CodeFixedValue.Unknown(
                            setOf(CodeFixedUnknownReason.PROVENANCE_BUDGET))
                    } else next[destination] = CodeFixedValue.TaskRelative(
                        node.record.textRelativePc().toBits(), 0, CodeTaskBaseSourceKind.SP_EL0,
                        setOf(node.record.textRelativePc().toBits()))
                }
                else unknown(destination, CodeFixedUnknownReason.NON_TASK_WRITE)
            }
            is CodeInstructionEffect.RegisterCopy -> {
                val destination = generalIndex(effect.destination)
                val source = generalIndex(effect.source)
                if (destination != null) {
                    next[destination] = if (!effect.zeroExtends && source != null &&
                        effect.destination.width() == Aarch64Instruction.Width.X64)
                        when (val value = state.registers[source]) {
                            is CodeFixedValue.TaskRelative -> taskWithProducer(value,
                                node.record.textRelativePc().toBits())
                            is CodeFixedValue.Unknown -> value
                        }
                    else CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.NARROW_WRITE))
                }
            }
            is CodeInstructionEffect.AddSubtractImmediate -> {
                val destination = generalIndex(effect.destination)
                val source = generalIndex(effect.source)
                if (destination != null) {
                    next[destination] = if (effect.destination.width() != Aarch64Instruction.Width.X64 ||
                        source == null) CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.NARROW_WRITE))
                    else when (val value = state.registers[source]) {
                        is CodeFixedValue.Unknown -> value
                        is CodeFixedValue.TaskRelative -> {
                            val delta = if (effect.kind == ArithmeticKind.ADD) effect.immediate
                                else -effect.immediate
                            val displacement = checkedTaskDisplacement(value.displacement, delta)
                            if (displacement == null) {
                                frontier(CodeFixedFrontierReason.ARITHMETIC_OVERFLOW, node)
                                CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.OVERFLOW))
                            }
                            else when (val produced = taskWithProducer(value,
                                node.record.textRelativePc().toBits())) {
                                is CodeFixedValue.TaskRelative -> produced.copy(displacement = displacement)
                                is CodeFixedValue.Unknown -> produced
                            }
                        }
                    }
                }
            }
            is CodeInstructionEffect.BaseMemoryAccess -> if (effect.direction == MemoryDirection.READ)
                unknown(generalIndex(effect.valueRegister), CodeFixedUnknownReason.LOAD_RESULT)
            is CodeInstructionEffect.SignedWordLoad -> if (packedSources)
                unknown(generalIndex(effect.destination), CodeFixedUnknownReason.LOAD_RESULT)
            else {
                frontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, node)
                for (register in next.indices)
                    next[register] = mergeUnknown(next[register], CodeFixedUnknownReason.UNKNOWN_EFFECT)
            }
            is CodeInstructionEffect.ShiftedOr -> if (packedSources)
                unknown(generalIndex(effect.destination), CodeFixedUnknownReason.NON_TASK_WRITE)
            else {
                frontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, node)
                for (register in next.indices)
                    next[register] = mergeUnknown(next[register], CodeFixedUnknownReason.UNKNOWN_EFFECT)
            }
            CodeInstructionEffect.PreserveGprs -> Unit
            is CodeInstructionEffect.GprWrites -> for (destination in effect.destinations)
                unknown(destination, CodeFixedUnknownReason.NON_TASK_WRITE)
            is CodeInstructionEffect.ExclusiveLoad ->
                unknown(generalIndex(effect.destination), CodeFixedUnknownReason.NON_TASK_WRITE)
            is CodeInstructionEffect.ExclusiveStore ->
                unknown(generalIndex(effect.status), CodeFixedUnknownReason.NON_TASK_WRITE)
            is CodeInstructionEffect.LogicalImmediateOr ->
                unknown(generalIndex(effect.destination), CodeFixedUnknownReason.NON_TASK_WRITE)
            is CodeInstructionEffect.PairLoad -> {
                val baseIndex = effect.base.singleOrNull()
                for (destination in effect.firstDestination + effect.secondDestination)
                    unknown(destination, CodeFixedUnknownReason.LOAD_RESULT)
                if (baseIndex != null && effect.writebackDisplacement != null) {
                    next[baseIndex] = when (val baseValue = state.registers[baseIndex]) {
                        is CodeFixedValue.Unknown -> baseValue
                        is CodeFixedValue.TaskRelative -> {
                            val displacement = checkedTaskDisplacement(baseValue.displacement,
                                effect.writebackDisplacement)
                            if (displacement == null) {
                                frontier(CodeFixedFrontierReason.ARITHMETIC_OVERFLOW, node)
                                CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.OVERFLOW))
                            }
                            else when (val produced = taskWithProducer(baseValue,
                                node.record.textRelativePc().toBits())) {
                                is CodeFixedValue.TaskRelative -> produced.copy(displacement = displacement)
                                is CodeFixedValue.Unknown -> produced
                            }
                        }
                    }
                }
            }
            is CodeInstructionEffect.BaseWriteback -> {
                val baseIndex = effect.base.singleOrNull()
                if (baseIndex != null) {
                    next[baseIndex] = when (val baseValue = state.registers[baseIndex]) {
                        is CodeFixedValue.Unknown -> baseValue
                        is CodeFixedValue.TaskRelative -> {
                            val displacement = checkedTaskDisplacement(baseValue.displacement,
                                effect.displacement)
                            if (displacement == null) {
                                frontier(CodeFixedFrontierReason.ARITHMETIC_OVERFLOW, node)
                                CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.OVERFLOW))
                            }
                            else when (val produced = taskWithProducer(baseValue,
                                node.record.textRelativePc().toBits())) {
                                is CodeFixedValue.TaskRelative -> produced.copy(
                                    displacement = displacement)
                                is CodeFixedValue.Unknown -> produced
                            }
                        }
                    }
                }
            }
            is CodeInstructionEffect.ControlFlow -> if (effect.kind == ControlFlowKind.DIRECT_CALL ||
                effect.kind == ControlFlowKind.INDIRECT_CALL) {
                for (register in 0..18) unknown(register, CodeFixedUnknownReason.CALL_CLOBBER)
                unknown(30, CodeFixedUnknownReason.CALL_CLOBBER)
            }
            is CodeInstructionEffect.MoveWideWrite ->
                unknown(generalIndex(effect.destination), CodeFixedUnknownReason.NON_TASK_WRITE)
            is CodeInstructionEffect.Unknown -> {
                if (effect.reason != UnknownEffectReason.OTHER &&
                    effect.reason != UnknownEffectReason.UNDECODED &&
                    !graphNamedUnknownEffect)
                    frontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, node)
                for (register in next.indices)
                    next[register] = mergeUnknown(next[register], CodeFixedUnknownReason.UNKNOWN_EFFECT)
            }
        }
        return CodeFixedState(next.toList(), entryX1Waiter)
    }

    private fun joinFixed(left: CodeFixedState, right: CodeFixedState, node: CodeFixedNode,
        ledger: CodeFixedBudgetLedger,
        frontier: (CodeFixedFrontierReason, CodeFixedNode?) -> Unit): CodeFixedState {
        val values = left.registers.indices.map { index ->
            val a = left.registers[index]
            val b = right.registers[index]
            when {
                a == b -> a
                a is CodeFixedValue.Unknown && b is CodeFixedValue.Unknown ->
                    CodeFixedValue.Unknown((a.reasons + b.reasons).toSet())
                a is CodeFixedValue.TaskRelative && b is CodeFixedValue.TaskRelative &&
                    a.originPc == b.originPc && a.displacement == b.displacement &&
                    a.sourceKind == b.sourceKind -> {
                    val producers = a.producers + b.producers
                    if (producers.size > ledger.provenanceLimit) {
                        frontier(CodeFixedFrontierReason.PROVENANCE_BUDGET, node)
                        CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.PROVENANCE_BUDGET))
                    } else a.copy(producers = producers)
                }
                else -> {
                    frontier(CodeFixedFrontierReason.JOIN_CONFLICT, node)
                    CodeFixedValue.Unknown(unknownReasons(a) + unknownReasons(b) +
                        CodeFixedUnknownReason.JOIN_CONFLICT)
                }
            }
        }
        return CodeFixedState(values, left.entryX1Waiter && right.entryX1Waiter)
    }

    private fun killsEntryX1Waiter(effect: CodeInstructionEffect): Boolean = when (effect) {
        is CodeInstructionEffect.RegisterWrite -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.RegisterCopy -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.AddSubtractImmediate -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.BaseMemoryAccess -> effect.direction == MemoryDirection.READ &&
            generalIndex(effect.valueRegister) == 1
        is CodeInstructionEffect.SignedWordLoad -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.ShiftedOr -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.GprWrites -> 1 in effect.destinations
        is CodeInstructionEffect.ExclusiveLoad -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.ExclusiveStore -> generalIndex(effect.status) == 1
        is CodeInstructionEffect.LogicalImmediateOr -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.PairLoad ->
            1 in effect.firstDestination || 1 in effect.secondDestination ||
                effect.base.singleOrNull() == 1 && effect.writebackDisplacement != null
        is CodeInstructionEffect.BaseWriteback -> effect.base.singleOrNull() == 1
        is CodeInstructionEffect.ControlFlow -> effect.kind == ControlFlowKind.DIRECT_CALL ||
            effect.kind == ControlFlowKind.INDIRECT_CALL
        is CodeInstructionEffect.MoveWideWrite -> generalIndex(effect.destination) == 1
        is CodeInstructionEffect.Unknown -> true
        CodeInstructionEffect.PreserveGprs -> false
    }

    private fun joinAtomicTerminal(left: CodeFixedState, right: CodeFixedState) =
        CodeFixedState(left.registers.indices.map { index ->
            val a = left.registers[index]
            val b = right.registers[index]
            if (a == b) a else CodeFixedValue.Unknown(unknownReasons(a) + unknownReasons(b) +
                CodeFixedUnknownReason.JOIN_CONFLICT)
        }, left.entryX1Waiter && right.entryX1Waiter)

    private fun isExactAtomicTerminalRet(node: CodeFixedNode): Boolean {
        if (node.successors.isNotEmpty() || node.record.encodedWordLeBits() != 0xd65f03c0.toInt())
            return false
        val instruction = (node.record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
            ?: return false
        val register = instruction.operands().singleOrNull() as? Aarch64Instruction.Register
            ?: return false
        return instruction.mnemonic() == Aarch64Instruction.Mnemonic.RET && register.number() == 30 &&
            register.width() == Aarch64Instruction.Width.X64 &&
            register.role() == Aarch64Instruction.Role.GENERAL
    }

    private fun generalIndex(register: Aarch64Instruction.Register): Int? = register.number()
        .takeIf { it in 0..30 && register.role() == Aarch64Instruction.Role.GENERAL }

    private fun mergeUnknown(value: CodeFixedValue, reason: CodeFixedUnknownReason) =
        CodeFixedValue.Unknown(unknownReasons(value) + reason)

    private fun unknownReasons(value: CodeFixedValue): Set<CodeFixedUnknownReason> =
        (value as? CodeFixedValue.Unknown)?.reasons.orEmpty()

    internal fun checkedTaskDisplacement(displacement: Long, delta: Long): Long? =
        try { Math.addExact(displacement, delta) } catch (_: ArithmeticException) { null }
}

private data class MemoryAccess(val value: Aarch64Instruction.Register,
    val base: Aarch64Instruction.Register, val displacement: Long, val widthBytes: Int,
    val direction: MemoryDirection)

internal data class CodeFixedDataflowResult(val observations: List<CodeFixedObservation>,
    val frontiers: List<CodeFixedFrontier>, val complete: Boolean,
    val piBlockedOnIssues: Set<CodePiBlockedOnIssue> = emptySet())
internal enum class CodePiBlockedOnIssue { WAITER_LINEAGE, DIRECT_X2_REQUIRED, RAW_TYPED_CONTRADICTORY }
internal data class CodeAtomicFlagsAnalysis(val dataflow: CodeFixedDataflowResult,
    val witness: CodeAtomicFlagsWitness)
internal data class CodeAtomicFlagsWitness(val reason: CodeAtomicFlagsWitnessReason,
    val displacement: Long?, val currentRead: CodeFixedObservation?,
    val selectedRecords: List<CodeWordRecord>) {
    val witnessed: Boolean get() = reason == CodeAtomicFlagsWitnessReason.WITNESSED
}
internal enum class CodeAtomicFlagsWitnessReason {
    WITNESSED, NO_CURRENT_READ_COMPLETE, INCOMPLETE, CURRENT_READ_UNPROVEN, BIT_TEST_UNPROVEN,
    CHILD_CHAIN_UNPROVEN, CHILD_ADD_UNSAFE, CHILD_ARITHMETIC_UNSAFE,
    SCALAR_CHAIN_UNPROVEN, SCALAR_JOIN_CONFLICT, RETRY_UNPROVEN, RETURN_UNPROVEN,
    STRUCTURE_UNPROVEN, SELECTED_RAW_TYPED_MISMATCH,
}
internal data class CodeFixedTraceResult(val dataflow: CodeFixedDataflowResult,
    val snapshots: List<CodeFixedTraceSnapshot>)
private data class CodeFixedSolveOutcome(val trace: CodeFixedTraceResult,
    val incoming: Map<Long, CodeFixedState>, val outgoing: Map<Long, CodeFixedState>,
    val solverIssues: List<CodeFixedEligibilityIssue>)
internal data class CodeTargetCallWitness(val witnessed: Boolean,
    val reason: CodeTargetCallWitnessReason, val displacement: Long?, val sourcePc: Long?,
    val producerPcs: List<Long>, val chain: CodeTargetCallProducerChain?,
    val structuralIssues: List<CodeFixedEligibilityIssue>,
    val solverIssues: List<CodeFixedEligibilityIssue>,
    val selectedRecords: List<CodeWordRecord>,
    val targetRecord: CodeWordRecord?)
internal sealed interface CodeTargetCallProducerChain {
    val addPc: Long
    val producerPcs: List<Long>

    data class ViaMove(val mrsPc: Long, override val addPc: Long,
        val movePc: Long) : CodeTargetCallProducerChain {
        override val producerPcs = listOf(mrsPc, addPc, movePc)
    }

    data class DirectAdd(val mrsPc: Long, override val addPc: Long) :
        CodeTargetCallProducerChain {
        override val producerPcs = listOf(mrsPc, addPc)
    }

    data class EntryDirectAdd(val entryPc: Long, override val addPc: Long) :
        CodeTargetCallProducerChain {
        override val producerPcs = listOf(addPc)
    }
}
internal enum class CodeTargetCallWitnessReason {
    WITNESSED, TARGET_NOT_REACHED, TARGET_NOT_PROCESSED, STRUCTURAL_INELIGIBLE,
    SOLVER_INELIGIBLE, X1_UNKNOWN, X1_NOT_SP_EL0, X1_NOT_ENTRY_X0,
    PRODUCER_CHAIN_UNPROVEN,
}
internal data class CodeFixedTraceSnapshot(val pc: Long, val status: CodeFixedTraceNodeStatus,
    val incoming: Map<Int, CodeFixedTraceValue>, val outgoing: Map<Int, CodeFixedTraceValue>)
internal enum class CodeFixedTraceNodeStatus { NOT_IN_CFG, NOT_PROCESSED, BUDGET_ABORTED, PROCESSED }
internal sealed interface CodeFixedTraceValue {
    data class Unknown(val reasons: Set<CodeFixedTraceUnknownReason>) : CodeFixedTraceValue
    data class TaskRelative(val originPc: Long, val displacement: Long,
        val sourceKind: CodeTaskBaseSourceKind = CodeTaskBaseSourceKind.SP_EL0) : CodeFixedTraceValue
}
internal enum class CodeFixedTraceUnknownReason {
    ENTRY, LOAD_RESULT, CALL_CLOBBER, NON_TASK_WRITE, NARROW_WRITE, UNKNOWN_EFFECT,
    JOIN_CONFLICT, PROVENANCE_BUDGET, OVERFLOW,
}
internal data class CodeFixedObservation(val node: CodeFixedNode, val displacement: Long,
    val widthBytes: Int, val direction: MemoryDirection, val taskBaseOriginPc: Long,
    val producerPcs: List<Long>,
    val taskBaseSourceKind: CodeTaskBaseSourceKind = CodeTaskBaseSourceKind.SP_EL0)
private data class CodeFixedObservationKey(val pc: Long, val direction: MemoryDirection,
    val widthBytes: Int, val displacement: Long, val taskBaseOriginPc: Long,
    val taskBaseSourceKind: CodeTaskBaseSourceKind)
private data class CodeFixedState(val registers: List<CodeFixedValue>,
    val entryX1Waiter: Boolean = false) {
    companion object {
        fun entry(entryPc: Long, entryX0TaskBase: Boolean,
            entryX2TaskBase: Boolean, entryX1Waiter: Boolean): CodeFixedState = CodeFixedState(List(31) {
            when {
                entryX0TaskBase && it == 0 -> CodeFixedValue.TaskRelative(entryPc, 0,
                    CodeTaskBaseSourceKind.ENTRY_X0, setOf(entryPc))
                entryX2TaskBase && it == 2 -> CodeFixedValue.TaskRelative(entryPc, 0,
                    CodeTaskBaseSourceKind.ENTRY_X2, setOf(entryPc))
                else -> CodeFixedValue.Unknown(setOf(CodeFixedUnknownReason.ENTRY))
            }
        }, entryX1Waiter)
    }
}
private sealed interface CodeFixedValue {
    data class Unknown(val reasons: Set<CodeFixedUnknownReason>) : CodeFixedValue
    data class TaskRelative(val originPc: Long, val displacement: Long,
        val sourceKind: CodeTaskBaseSourceKind, val producers: Set<Long>) : CodeFixedValue
}
private data class AtomicAddressKey(val originPc: Long, val displacement: Long)
private sealed interface AtomicScalarState {
    data object Empty : AtomicScalarState
    data class Loaded(val address: AtomicAddressKey, val width: Aarch64Instruction.Width,
        val loadPc: Long, val valueRegister: Int) : AtomicScalarState
    data class Bit0Set(val address: AtomicAddressKey, val width: Aarch64Instruction.Width,
        val loadPc: Long, val orrPc: Long, val valueRegister: Int) : AtomicScalarState
    data class Stored(val address: AtomicAddressKey, val width: Aarch64Instruction.Width,
        val loadPc: Long, val orrPc: Long, val storePc: Long,
        val statusRegister: Int) : AtomicScalarState
}
internal enum class CodeTaskBaseSourceKind { SP_EL0, ENTRY_X0, ENTRY_X2 }
private enum class CodeFixedUnknownReason {
    ENTRY, LOAD_RESULT, CALL_CLOBBER, NON_TASK_WRITE, NARROW_WRITE, UNKNOWN_EFFECT,
    JOIN_CONFLICT, PROVENANCE_BUDGET, OVERFLOW,
}
