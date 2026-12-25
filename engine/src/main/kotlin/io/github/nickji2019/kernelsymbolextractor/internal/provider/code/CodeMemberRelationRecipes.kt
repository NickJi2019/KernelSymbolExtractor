package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessShape
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeNumericProof
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationSymbolEvidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationVerification
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.code.EntryArgument
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin

internal data class CodeFunctionRole(val id: CodeMemberRelationId, val role: String,
    val symbolNames: Set<String>)

internal data class CodeMemberRecipe(val id: CodeMemberRelationId,
    val memberLabel: String, val confidence: io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence,
    val roles: List<CodeFunctionRole>)

internal data class CodeRoleEvidence(val role: String,
    val observations: List<CodeFixedObservation>, val nodes: Map<Long, CodeFixedNode>,
    val complete: Boolean, val frontiers: List<CodeFixedFrontier>,
    val valueUse: CodeValueUseResult? = null,
    val packedWitness: CodePackedReturnResult? = null,
    val commWitness: CodeCommEvidence? = null,
    val piWaitersWitness: CodePiWaitersEvidence? = null,
    val piBlockedOnIssues: Set<CodePiBlockedOnIssue> = emptySet(),
    val listDeleteWitness: CodeListDeleteWitness? = null,
    val atomicFlagsWitness: CodeAtomicFlagsWitness? = null)

internal data class CodeCommEvidence(val witness: CodeTargetCallWitness,
    val symbolEvidence: List<CodeRelationSymbolEvidence>,
    val confidence: CodeSemanticConfidence,
    val targetSymbol: String)

internal data class CodePiWaitersEvidence(val witness: CodeTargetCallWitness,
    val symbolEvidence: List<CodeRelationSymbolEvidence>,
    val confidence: CodeSemanticConfidence)

/** Recipes describe instruction roles only; numeric byte offsets come from Image dataflow. */
internal object CodeMemberRelationRecipes {
    private data class PackedLayout(val task: Int, val guard: Int, val guardFallthrough: Int,
        val zeroLoad: Int,
        val signedLoad: Int, val packedOr: Int, val packedReturn: Int,
        val constantMove: Int, val constantReturn: Int, val mondrianMarkers: Boolean)

    const val ATOMIC_FLAGS_ACCESS_ROLE = "copy_seccomp.no_new_privs_bit0_test_set"
    const val REAL_CRED_ACCESS_ROLE = "task_real_cred.returned_objective_credential"
    private val REAL_CRED_SELECTED_RAW_TYPED_MISMATCH = StableCode("code_member_relation.real_cred_selected_raw_typed_mismatch")
    const val PID_ACCESS_ROLE = "task_pid.packed_unshifted_signed"
    const val TGID_ACCESS_ROLE = "task_tgid.packed_shifted_zero_extended"
    const val COMM_ACCESS_ROLE = "bpf_get_current_comm.strscpy_pad.x1_address"
    private val INCOMPLETE = StableCode("code_member_relation.incomplete")
    private val PHYSICAL_SITE_CONFLICT = StableCode("code_member_relation.physical_site_conflict")
    private val PHYSICAL_EVIDENCE_NOT_INDEPENDENT =
        StableCode("code_member_relation.physical_evidence_not_independent")
    private val COMM_PREFIX_INCOMPLETE =
        StableCode("code_member_relation.comm_prefix_incomplete")
    private val PI_WAITERS_ADD_UNSHIFTED_REQUIRED =
        StableCode("code_member_relation.pi_waiters_add_unshifted_required")
    private val cred = CodeMemberRecipe(CodeMemberRelationId.CRED, "cred",
        io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence.HIGH,
        listOf(
            CodeFunctionRole(CodeMemberRelationId.CRED, "commit_creds", setOf("commit_creds")),
            CodeFunctionRole(CodeMemberRelationId.CRED, "prepare_creds", setOf("prepare_creds")),
        ))
    private val prio = CodeMemberRecipe(CodeMemberRelationId.PRIO, "prio",
        CodeSemanticConfidence.HIGH,
        listOf(CodeFunctionRole(CodeMemberRelationId.PRIO, "task_prio", setOf("task_prio"))))
    private val seccomp = CodeMemberRecipe(CodeMemberRelationId.SECCOMP, "seccomp",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.SECCOMP,
            "prctl_get_seccomp", setOf("prctl_get_seccomp"))))
    private val pid = CodeMemberRecipe(CodeMemberRelationId.PID, "pid",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.PID,
            "bpf_get_current_pid_tgid", setOf("bpf_get_current_pid_tgid"))))
    private val tgid = CodeMemberRecipe(CodeMemberRelationId.TGID, "tgid",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.TGID,
            "bpf_get_current_pid_tgid", setOf("bpf_get_current_pid_tgid"))))
    private val comm = CodeMemberRecipe(CodeMemberRelationId.COMM, "comm",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.COMM,
            "bpf_get_current_comm", setOf("bpf_get_current_comm"))))
    private val piWaiters = CodeMemberRecipe(CodeMemberRelationId.PI_WAITERS, "pi_waiters",
        CodeSemanticConfidence.MEDIUM, listOf(CodeFunctionRole(CodeMemberRelationId.PI_WAITERS,
            "rt_mutex_dequeue_pi", setOf("rt_mutex_dequeue_pi"))))

    private val realCred = CodeMemberRecipe(CodeMemberRelationId.REAL_CRED, "real_cred",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.REAL_CRED,
            "get_task_cred", setOf("get_task_cred"))))

    private val piBlockedOn = CodeMemberRecipe(CodeMemberRelationId.PI_BLOCKED_ON, "pi_blocked_on",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.PI_BLOCKED_ON,
            "task_blocks_on_rt_mutex", setOf("task_blocks_on_rt_mutex"))))
    const val PI_BLOCKED_ON_ACCESS_ROLE = "task_blocks_on_rt_mutex.store_waiter_to_task_pi_blocked_on"
    private val PI_BLOCKED_ON_RELATION_INCOMPLETE = StableCode("code_member_relation.pi_blocked_on_relation_incomplete")

    private val tasks = CodeMemberRecipe(CodeMemberRelationId.TASKS, "tasks",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.TASKS,
            "__unhash_process", setOf("__unhash_process"))))

    private val atomicFlags = CodeMemberRecipe(CodeMemberRelationId.ATOMIC_FLAGS, "atomic_flags",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.ATOMIC_FLAGS,
            "copy_seccomp", setOf("copy_seccomp"))))

    fun forId(id: CodeMemberRelationId): CodeMemberRecipe? = when (id) {
        CodeMemberRelationId.PI_BLOCKED_ON -> piBlockedOn
        CodeMemberRelationId.PI_TOP_TASK -> piTopTask
        CodeMemberRelationId.SCHED_TASK_GROUP -> schedTaskGroup
        CodeMemberRelationId.PI_LOCK -> piLock
        CodeMemberRelationId.NORMAL_PRIO -> normalPrio
        CodeMemberRelationId.REAL_CRED -> realCred
        CodeMemberRelationId.CRED -> cred
        CodeMemberRelationId.PID -> pid
        CodeMemberRelationId.TGID -> tgid
        CodeMemberRelationId.PRIO -> prio
        CodeMemberRelationId.SECCOMP -> seccomp
        CodeMemberRelationId.COMM -> comm
        CodeMemberRelationId.PI_WAITERS -> piWaiters
        CodeMemberRelationId.ATOMIC_FLAGS -> atomicFlags
        CodeMemberRelationId.TASKS -> tasks
        else -> null
    }

    fun satisfies(recipe: CodeMemberRecipe, role: String, access: CodeFixedObservation): Boolean {
        val instruction = (access.node.record.decode() as? io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord.Decode.Recognized)
            ?.instruction() ?: return false
        val mnemonic = instruction.mnemonic()
        return when (recipe.id) {
            CodeMemberRelationId.PI_TOP_TASK -> role == "rt_mutex_setprio" &&
                access.widthBytes == 8 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 &&
                (mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == MemoryDirection.READ ||
                    mnemonic == Aarch64Instruction.Mnemonic.STR &&
                    access.direction == MemoryDirection.WRITE)

            CodeMemberRelationId.SCHED_TASK_GROUP -> role == "sched_change_group" &&
                mnemonic == Aarch64Instruction.Mnemonic.STR &&
                access.direction == MemoryDirection.WRITE && access.widthBytes == 8 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
            CodeMemberRelationId.PI_LOCK -> role == "rt_mutex_adjust_prio_chain" && mnemonic == Aarch64Instruction.Mnemonic.CASA && access.direction == MemoryDirection.READ_WRITE && access.widthBytes == 4 && access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
            CodeMemberRelationId.NORMAL_PRIO -> role == "rt_mutex_setprio" &&
                access.widthBytes == 4 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 &&
                (mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == MemoryDirection.READ ||
                    mnemonic == Aarch64Instruction.Mnemonic.STR &&
                    access.direction == MemoryDirection.WRITE)
            CodeMemberRelationId.PI_BLOCKED_ON -> role == "task_blocks_on_rt_mutex" &&
                mnemonic == Aarch64Instruction.Mnemonic.STR && access.widthBytes == 8 &&
                access.direction == MemoryDirection.WRITE && access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X2
            CodeMemberRelationId.REAL_CRED -> role == "get_task_cred" &&
                mnemonic == Aarch64Instruction.Mnemonic.LDAR && access.widthBytes == 8 &&
                access.direction == MemoryDirection.READ && access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
            CodeMemberRelationId.CRED -> access.widthBytes == 8 && when (role) {
                "commit_creds" -> mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == MemoryDirection.READ ||
                    mnemonic == Aarch64Instruction.Mnemonic.STLR &&
                    access.direction == MemoryDirection.WRITE
                "prepare_creds" -> mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == MemoryDirection.READ
                else -> false
            }
            CodeMemberRelationId.PRIO -> role == "task_prio" &&
                mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                access.direction == MemoryDirection.READ && access.widthBytes == 4 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
            CodeMemberRelationId.SECCOMP -> role == "prctl_get_seccomp" &&
                mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                access.direction == MemoryDirection.READ && access.widthBytes == 4 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0
            CodeMemberRelationId.PID, CodeMemberRelationId.TGID ->
                role == "bpf_get_current_pid_tgid" && access.widthBytes == 4 &&
                    access.direction == MemoryDirection.READ &&
                    access.taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0
            CodeMemberRelationId.TASKS -> role == "__unhash_process" &&
                mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                access.direction == MemoryDirection.READ && access.widthBytes == 8 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
            CodeMemberRelationId.ATOMIC_FLAGS -> role == "copy_seccomp" &&
                mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                access.direction == MemoryDirection.READ && access.widthBytes == 8 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.SP_EL0
            CodeMemberRelationId.COMM -> false
            CodeMemberRelationId.PI_WAITERS -> false
            else -> false
        }
    }

    fun evaluate(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult =
        when (recipe.id) {
        CodeMemberRelationId.PI_TOP_TASK -> evaluatePiTopTask(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.SCHED_TASK_GROUP -> evaluateSchedTaskGroup(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.PI_LOCK -> evaluatePiLock(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.NORMAL_PRIO -> evaluateNormalPrio(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.PI_BLOCKED_ON -> evaluatePiBlockedOn(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.REAL_CRED -> evaluateRealCred(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.CRED -> evaluateCred(recipe, evidence, origin,
            textImageOffsetEvidence)
        CodeMemberRelationId.PID, CodeMemberRelationId.TGID ->
            evaluatePackedTaskId(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.PRIO -> evaluatePrio(recipe, evidence, origin,
            textImageOffsetEvidence)
        CodeMemberRelationId.SECCOMP -> evaluateSeccomp(recipe, evidence, origin,
            textImageOffsetEvidence)
        CodeMemberRelationId.COMM -> evaluateComm(recipe, evidence, origin,
            textImageOffsetEvidence)
        CodeMemberRelationId.PI_WAITERS -> evaluatePiWaiters(recipe, evidence, origin,
            textImageOffsetEvidence)
        CodeMemberRelationId.ATOMIC_FLAGS -> evaluateAtomicFlags(recipe, evidence, origin, textImageOffsetEvidence)
        CodeMemberRelationId.TASKS -> evaluateTasks(recipe, evidence, origin, textImageOffsetEvidence)
        else -> error("recipe without evaluator: ${recipe.id}")
    }

    private fun evaluatePiBlockedOn(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "task_blocks_on_rt_mutex" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val issueDetail = when {
            CodePiBlockedOnIssue.WAITER_LINEAGE in role.piBlockedOnIssues ->
                "code_member_relation.pi_blocked_on_waiter_lineage_incomplete"
            CodePiBlockedOnIssue.DIRECT_X2_REQUIRED in role.piBlockedOnIssues ->
                "code_member_relation.pi_blocked_on_direct_x2_required"
            CodePiBlockedOnIssue.RAW_TYPED_CONTRADICTORY in role.piBlockedOnIssues ->
                "code_member_relation.pi_blocked_on_raw_typed_contradictory"
            else -> null
        }
        if (issueDetail != null) return incomplete(recipe.id,
            PI_BLOCKED_ON_RELATION_INCOMPLETE, issueDetail)
        if (!role.complete) return incompleteWithFrontiers(recipe.id,
            role.frontiers.map { role.role to it }, primary = CodeRelationDiagnostic(INCOMPLETE,
                "code_member_relation.pi_blocked_on_witness_incomplete", role.role, null, null))
        val matching = role.observations.filter { satisfies(recipe, role.role, it) }
        if (matching.isEmpty()) return CodeMemberRelationResult(recipe.id,
            CodeRelationStatus.NO_MATCH, emptyList(), emptyList(), false)
        val grouped = matching.groupBy { it.displacement }
        if (grouped.values.any { it.size != 1 }) return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.pi_blocked_on_store_not_unique")
        val candidates = grouped.toSortedMap().values.map { accesses ->
            val access = accesses.single()
            val record = access.node.record
            val instruction = recognized(record)
            val proof = CodeNumericProof(true, true, true, true, listOf(
                "task_blocks_on_rt_mutex.entry_x2_task",
                "task_blocks_on_rt_mutex.entry_x1_waiter",
                "task_blocks_on_rt_mutex.store_pi_blocked_on"))
            val observation = CodeAccessObservation(origin, role.role, role.role,
                record.textRelativePc(), record.imageOffset(), listOf(record.encodedWordLeBits()),
                listOf(instruction),
                "ENTRY_X2@${access.taskBaseOriginPc.toString(16)}", access.displacement, 8,
                CodeAccessObservation.Direction.WRITE, PI_BLOCKED_ON_ACCESS_ROLE)
            CodeMemberRelationCandidate(recipe.memberLabel, UInt64.fromBits(access.displacement),
                CodeAccessShape.MEMBER_VALUE, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, listOf(observation))
        }
        val status = if (candidates.size == 1) CodeRelationStatus.MATCH
            else CodeRelationStatus.AMBIGUOUS
        return CodeMemberRelationResult(recipe.id, status, candidates, emptyList(),
            status == CodeRelationStatus.MATCH,
            if (status == CodeRelationStatus.MATCH) java.util.Optional.of(textImageOffsetEvidence) else java.util.Optional.empty())
    }

    private fun evaluateRealCred(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "get_task_cred" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val valueUse = role.valueUse
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.value_flow_missing")
        if (!role.complete || !valueUse.complete)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.real_cred_analysis_incomplete")
        val returns = valueUse.observations.filter { it.kind == CodeValueUseSinkKind.RET_X0 }
        if (returns.size != 1)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.real_cred_return_witness_not_unique")
        val token = returns.singleOrNull()?.value as? CodeValueUseValue.Token
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.real_cred_value_witness_incomplete")
        val access = token.token.let { proven -> role.observations.singleOrNull {
            it.node.record.imageOffset().toBits() == proven.imageOffset &&
                it.node.record.textRelativePc().toBits() == proven.textRelativePc &&
                it.displacement == proven.effectiveDisplacement &&
                satisfies(recipe, role.role, it)
        } }
        if (access == null || token.token.valueWidth != Aarch64Instruction.Width.X64)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.real_cred_value_witness_incomplete")
        val retPc = returns.single().pc
        val chainPcs = (access.producerPcs + token.token.producerPcs + retPc).distinct()
            .sortedWith(java.lang.Long::compareUnsigned)
        val records = chainPcs.mapNotNull(role.nodes::get)
        val structural = records.size == 4 &&
            records[1].record.imageOffset().toBits() == token.token.imageOffset &&
            records.map { recognized(it.record).mnemonic() } == listOf(
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.LDAR,
                Aarch64Instruction.Mnemonic.MOV, Aarch64Instruction.Mnemonic.RET)
        if (!structural) {
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.real_cred_structure_incomplete")
        }
        if (!validRealCredSelectedChain(access, token.token, retPc, records))
            return incomplete(recipe.id, REAL_CRED_SELECTED_RAW_TYPED_MISMATCH)
        val proof = CodeNumericProof(true, true, true, true, listOf(
            "get_task_cred.add_real_cred", "get_task_cred.ldar_real_cred",
            "get_task_cred.return_real_cred"))
        val observation = CodeAccessObservation(origin, "get_task_cred", "get_task_cred",
            access.node.record.textRelativePc(), access.node.record.imageOffset(),
            records.map { it.record.encodedWordLeBits() }, records.map { recognized(it.record) },
            "ENTRY_X0@${access.taskBaseOriginPc.toString(16)}", access.displacement, 8,
            CodeAccessObservation.Direction.READ, REAL_CRED_ACCESS_ROLE)
        val candidate = CodeMemberRelationCandidate("real_cred",
            UInt64.fromBits(access.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
            listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun validRealCredSelectedChain(access: CodeFixedObservation,
        token: CodeValueUseToken, retPc: Long, records: List<CodeFixedNode>): Boolean {
        if (records.size != 4 || access.direction != MemoryDirection.READ ||
            access.widthBytes != 8 || access.taskBaseSourceKind != CodeTaskBaseSourceKind.ENTRY_X0 ||
            token.taskBaseSourceKind != CodeTaskBaseSourceKind.ENTRY_X0 ||
            token.valueWidth != Aarch64Instruction.Width.X64) return false
        val selected = records.map { it.record }
        if (selected[1] != access.node.record ||
            selected[1].textRelativePc().toBits() != token.textRelativePc ||
            selected[1].imageOffset().toBits() != token.imageOffset ||
            access.taskBaseOriginPc != token.taskBaseOriginPc ||
            access.displacement != token.effectiveDisplacement ||
            selected[3].textRelativePc().toBits() != retPc) return false
        val pcs = selected.map { it.textRelativePc().toBits() }
        val imageOffsets = selected.map { it.imageOffset().toBits() }
        if (pcs.zipWithNext().any { (left, right) ->
                java.lang.Long.compareUnsigned(left, right) >= 0
            } || imageOffsets.zipWithNext().any { (left, right) ->
                java.lang.Long.compareUnsigned(left, right) >= 0
            } || selected.indices.any { index ->
                imageOffsets[index] - imageOffsets[0] != pcs[index] - pcs[0]
            }) return false
        val instructions = selected.mapNotNull {
            (it.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
        }
        if (instructions.size != 4 || instructions.indices.any {
                instructions[it].pc().toBits() != pcs[it]
            }) return false
        val add = instructions[0]
        val load = instructions[1]
        val move = instructions[2]
        val ret = instructions[3]
        if (add.mnemonic() != Aarch64Instruction.Mnemonic.ADD || add.operands().size != 3 ||
            load.mnemonic() != Aarch64Instruction.Mnemonic.LDAR || load.operands().size != 2 ||
            move.mnemonic() != Aarch64Instruction.Mnemonic.MOV || move.operands().size != 2 ||
            ret.mnemonic() != Aarch64Instruction.Mnemonic.RET || ret.operands().size != 1)
            return false
        val address = add.operands()[0] as? Aarch64Instruction.Register ?: return false
        val task = add.operands()[1] as? Aarch64Instruction.Register ?: return false
        val displacement = add.operands()[2] as? Aarch64Instruction.Immediate ?: return false
        val loaded = load.operands()[0] as? Aarch64Instruction.Register ?: return false
        val memory = load.operands()[1] as? Aarch64Instruction.Memory ?: return false
        val returned = move.operands()[0] as? Aarch64Instruction.Register ?: return false
        val moveSource = move.operands()[1] as? Aarch64Instruction.Register ?: return false
        val link = ret.operands()[0] as? Aarch64Instruction.Register ?: return false
        if (!plainX64General(address) || !plainX64General(task) || task.number() != 0 ||
            displacement.value() !in 0..0xfff || displacement.value() != access.displacement ||
            !plainX64General(loaded) || !plainX64General(memory.base()) ||
            memory.base().number() != address.number() || memory.index().isPresent ||
            memory.displacement() != 0L || memory.writeback() ||
            memory.addressing() != Aarch64Instruction.Addressing.OFFSET ||
            !plainX64General(returned) || returned.number() != 0 ||
            !plainX64General(moveSource) || moveSource.number() != loaded.number() ||
            !plainX64General(link) || link.number() != 30) return false
        if (access.taskBaseOriginPc != pcs[0] ||
            access.producerPcs.toSet() != setOf(access.taskBaseOriginPc, pcs[0]) ||
            token.producerPcs != listOf(pcs[1], pcs[2])) return false
        val addWord = Integer.toUnsignedLong(selected[0].encodedWordLeBits())
        val loadWord = Integer.toUnsignedLong(selected[1].encodedWordLeBits())
        val moveWord = Integer.toUnsignedLong(selected[2].encodedWordLeBits())
        val retWord = Integer.toUnsignedLong(selected[3].encodedWordLeBits())
        return (addWord and 0xffc00000L) == 0x91000000L &&
            (addWord and 0x1fL) == address.number().toLong() &&
            ((addWord ushr 5) and 0x1fL) == task.number().toLong() &&
            ((addWord ushr 10) and 0xfffL) == displacement.value() &&
            (loadWord and 0xfffffc00L) == 0xc8dffc00L &&
            (loadWord and 0x1fL) == loaded.number().toLong() &&
            ((loadWord ushr 5) and 0x1fL) == memory.base().number().toLong() &&
            (moveWord and 0xffe0ffe0L) == 0xaa0003e0L &&
            (moveWord and 0x1fL) == returned.number().toLong() &&
            ((moveWord ushr 16) and 0x1fL) == moveSource.number().toLong() &&
            retWord == 0xd65f03c0L
    }

    private fun plainX64General(register: Aarch64Instruction.Register): Boolean =
        register.width() == Aarch64Instruction.Width.X64 &&
            register.role() == Aarch64Instruction.Role.GENERAL &&
            register.shift() == Aarch64Instruction.Shift.none() &&
            register.extend() == Aarch64Instruction.Extend.none()

    private fun evaluatePiWaiters(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val pi = evidence.singleOrNull { it.role == "rt_mutex_dequeue_pi" }?.piWaitersWitness
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.pi_waiters_witness_missing")
        val witness = pi.witness
        val chain = witness.chain as? CodeTargetCallProducerChain.EntryDirectAdd
        if (!witness.witnessed || chain == null || witness.displacement == null ||
            witness.displacement < 0 || witness.sourcePc == null ||
            witness.selectedRecords.size != 2)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.pi_waiters_${witness.reason.name.lowercase()}")
        val records = witness.selectedRecords
        val instructions = records.map { recognized(it) }
        if (instructions.map { it.mnemonic() } != listOf(Aarch64Instruction.Mnemonic.ADD,
                Aarch64Instruction.Mnemonic.BL) ||
            records.map { it.textRelativePc().toBits() } !=
                listOf(chain.addPc, records.last().textRelativePc().toBits()) ||
            java.lang.Long.compareUnsigned(chain.addPc,
                records.last().textRelativePc().toBits()) >= 0)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.pi_waiters_selected_chain_mismatch")
        val add = instructions.first()
        val destination = add.operands().getOrNull(0) as? Aarch64Instruction.Register
        val source = add.operands().getOrNull(1) as? Aarch64Instruction.Register
        val immediate = add.operands().getOrNull(2) as? Aarch64Instruction.Immediate
        val rawAdd = Integer.toUnsignedLong(records.first().encodedWordLeBits())
        val rawImmediate = (rawAdd ushr 10) and 0xfffL
        if (add.operands().size != 3 || destination?.number() != 1 ||
            destination.width() != Aarch64Instruction.Width.X64 ||
            destination.role() != Aarch64Instruction.Role.GENERAL ||
            destination.shift().kind() != Aarch64Instruction.ShiftKind.NONE ||
            destination.extend().kind() != Aarch64Instruction.ExtendKind.NONE ||
            source?.number() != 0 || source.width() != Aarch64Instruction.Width.X64 ||
            source.role() != Aarch64Instruction.Role.GENERAL ||
            source.shift().kind() != Aarch64Instruction.ShiftKind.NONE ||
            source.extend().kind() != Aarch64Instruction.ExtendKind.NONE ||
            immediate?.value() != witness.displacement ||
            (rawAdd and 0xffc00000L) != 0x91000000L ||
            (rawAdd and 0x1fL) != 1L || ((rawAdd ushr 5) and 0x1fL) != 0L ||
            rawImmediate != witness.displacement)
            return incomplete(recipe.id, PI_WAITERS_ADD_UNSHIFTED_REQUIRED)
        val sites = listOf("rt_mutex_dequeue_pi.entry_x0",
            "rt_mutex_dequeue_pi.add_pi_waiters", "rt_mutex_dequeue_pi.call_rb_erase")
        val proof = CodeNumericProof(true, true, true, true, sites,
            CodeNumericProof.ProofScope.TARGET_CALL_PREFIX)
        val addRecord = records.first()
        val observation = CodeAccessObservation(origin, "rt_mutex_dequeue_pi",
            "rt_mutex_dequeue_pi", addRecord.textRelativePc(), addRecord.imageOffset(),
            records.map { it.encodedWordLeBits() }, instructions,
            "ENTRY_X0@${witness.sourcePc.toString(16)}", witness.displacement, 0,
            CodeAccessObservation.Direction.ADDRESS,
            "rt_mutex_dequeue_pi.rb_erase.x1_pi_waiters_address")
        val candidate = CodeMemberRelationCandidate("pi_waiters",
            UInt64.fromBits(witness.displacement), CodeAccessShape.MEMBER_ADDRESS, proof,
            pi.confidence, CodeRelationVerification.CODE_INFERRED, listOf(observation),
            pi.symbolEvidence)
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true,
            java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun evaluateAtomicFlags(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "copy_seccomp" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val witness = role.atomicFlagsWitness
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.atomic_flags_witness_missing")
        if (witness.reason == CodeAtomicFlagsWitnessReason.NO_CURRENT_READ_COMPLETE)
            return CodeMemberRelationResult(recipe.id, CodeRelationStatus.NO_MATCH,
                emptyList(), emptyList(), false)
        if (!witness.witnessed || witness.displacement == null || witness.currentRead == null ||
            witness.selectedRecords.size != 9) {
            val detail = if (witness.reason ==
                CodeAtomicFlagsWitnessReason.SELECTED_RAW_TYPED_MISMATCH)
                "code_member_relation.atomic_flags.selected_raw_typed_mismatch"
            else "code_member_relation.atomic_flags_${witness.reason.name.lowercase()}"
            return incomplete(recipe.id, INCOMPLETE, detail)
        }
        val access = witness.currentRead
        if (!satisfies(recipe, role.role, access) ||
            access.displacement != witness.displacement || !role.complete)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.atomic_flags_evidence_mismatch")
        val records = witness.selectedRecords
        val instructions = records.map(::recognized)
        val expected = listOf(Aarch64Instruction.Mnemonic.MRS,
            Aarch64Instruction.Mnemonic.MOV, Aarch64Instruction.Mnemonic.LDR,
            Aarch64Instruction.Mnemonic.TBZ, Aarch64Instruction.Mnemonic.ADD,
            Aarch64Instruction.Mnemonic.LDXR, Aarch64Instruction.Mnemonic.ORR,
            Aarch64Instruction.Mnemonic.STXR, Aarch64Instruction.Mnemonic.CBNZ)
        if (instructions.map { it.mnemonic() } != expected)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.atomic_flags_selected_chain_mismatch")
        val sites = listOf("copy_seccomp.mrs_current", "copy_seccomp.mov_child",
            "copy_seccomp.load_atomic_flags", "copy_seccomp.test_bit0",
            "copy_seccomp.add_child_offset", "copy_seccomp.ldxr",
            "copy_seccomp.orr_bit0", "copy_seccomp.stxr", "copy_seccomp.retry")
        val proof = CodeNumericProof(true, true, true, true, sites)
        val observation = CodeAccessObservation(origin, "copy_seccomp", "copy_seccomp",
            access.node.record.textRelativePc(), access.node.record.imageOffset(),
            records.map { it.encodedWordLeBits() }, instructions,
            "SP_EL0@${access.taskBaseOriginPc.toString(16)}", witness.displacement, 8,
            CodeAccessObservation.Direction.READ, ATOMIC_FLAGS_ACCESS_ROLE)
        val candidate = CodeMemberRelationCandidate(recipe.memberLabel,
            UInt64.fromBits(witness.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
            listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun evaluateTasks(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffset: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "__unhash_process" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val witness = role.listDeleteWitness ?: return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.tasks_witness_missing")
        val displacement = witness.candidateDisplacement
        if (!role.complete || !witness.complete || displacement == null ||
            witness.sourceObservations.size != 2 || witness.sinks.size != 2)
            return incompleteTasks(recipe.id, role, witness)
        val previousDisplacement = try { Math.addExact(displacement, 8L) }
        catch (_: ArithmeticException) { return incompleteTasks(recipe.id, role, witness) }
        val next = witness.sourceObservations.singleOrNull {
            it.displacement == displacement && satisfies(recipe, role.role, it)
        }
        val previous = witness.sourceObservations.singleOrNull {
            it.displacement == previousDisplacement && satisfies(recipe, role.role, it)
        }
        if (next == null || previous == null || next.node.record.imageOffset() ==
            previous.node.record.imageOffset() || next.taskBaseOriginPc != previous.taskBaseOriginPc ||
            next.taskBaseSourceKind != previous.taskBaseSourceKind)
            return incompleteTasks(recipe.id, role, witness)
        val nextPrev = witness.sinks.singleOrNull {
            it.valueToken.effectiveDisplacement == previous.displacement &&
                it.baseToken.effectiveDisplacement == next.displacement && it.displacement == 8L
        }
        val prevNext = witness.sinks.singleOrNull {
            it.valueToken.effectiveDisplacement == next.displacement &&
                it.baseToken.effectiveDisplacement == previous.displacement && it.displacement == 0L
        }
        if (nextPrev == null || prevNext == null || nextPrev.record.imageOffset() ==
            prevNext.record.imageOffset()) return incompleteTasks(recipe.id, role, witness)
        val records = witness.selectedRecords
        if (records.size < 4 || records.map { it.imageOffset().toBits() }.distinct().size !=
            records.size) return incompleteTasks(recipe.id, role, witness)
        val instructions = records.map(::recognized)
        val proof = CodeNumericProof(true, true, true, true, listOf(
            "tasks.next_read", "tasks.prev_read", "tasks.next_prev_write",
            "tasks.prev_next_write"))
        val observation = CodeAccessObservation(origin, "__unhash_process", "__unhash_process",
            next.node.record.textRelativePc(), next.node.record.imageOffset(),
            records.map { it.encodedWordLeBits() }, instructions,
            "ENTRY_X0@${next.taskBaseOriginPc.toString(16)}", displacement, 0,
            CodeAccessObservation.Direction.ADDRESS, "task_tasks.list_del_rcu")
        val candidate = CodeMemberRelationCandidate("tasks", UInt64.fromBits(displacement),
            CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.HIGH,
            CodeRelationVerification.CODE_INFERRED, listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffset))
    }

    private fun incompleteTasks(id: CodeMemberRelationId, role: CodeRoleEvidence,
        witness: CodeListDeleteWitness): CodeMemberRelationResult {
        val diagnostics = ArrayList<CodeRelationDiagnostic>()
        role.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "__unhash_process:${frontierReason(frontier.reason)}",
            "__unhash_process", frontier.pc?.let(UInt64::fromBits), frontier.word) }
        val rawReasons = setOf(CodeValueUseFrontierReason.SOURCE_ENCODING_CONFLICT,
            CodeValueUseFrontierReason.MOVE_ENCODING_CONFLICT,
            CodeValueUseFrontierReason.SINK_ENCODING_CONFLICT)
        val pathReasons = setOf(CodeValueUseFrontierReason.DIRECT_ENTRY_X0_REQUIRED,
            CodeValueUseFrontierReason.PATH_DISCONTINUITY,
            CodeValueUseFrontierReason.PATH_JOIN_CONFLICT)
        witness.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, when (frontier.reason) {
                in rawReasons -> "code_member_relation.tasks_raw_typed_incomplete"
                in pathReasons -> "code_member_relation.tasks_cross_store_path_incomplete"
                else -> "__unhash_process:value_${frontier.reason.name.lowercase()}"
            }, "__unhash_process", frontier.pc?.let(UInt64::fromBits), null) }
        if (diagnostics.isEmpty()) diagnostics += CodeRelationDiagnostic(INCOMPLETE,
            "code_member_relation.tasks_witness_incomplete", "__unhash_process", null, null)
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            emptyList(), diagnostics.take(16), false)
    }

    private fun evaluateComm(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val comm = evidence.singleOrNull { it.role == "bpf_get_current_comm" }?.commWitness
            ?: return incomplete(recipe.id, COMM_PREFIX_INCOMPLETE,
                "code_member_relation.comm_witness_missing")
        val witness = comm.witness
        val chain = witness.chain
        val expectedSize = when (chain) {
            is CodeTargetCallProducerChain.ViaMove -> 4
            is CodeTargetCallProducerChain.DirectAdd -> 3
            is CodeTargetCallProducerChain.EntryDirectAdd -> 0
            null -> 0
        }
        if (chain == null || witness.displacement == null ||
            witness.sourcePc == null || witness.selectedRecords.size != expectedSize) {
            val detail = "code_member_relation.comm_${witness.reason.name.lowercase()}"
            return incomplete(recipe.id, COMM_PREFIX_INCOMPLETE, detail)
        }
        val records = witness.selectedRecords
        val instructions = records.map { recognized(it) }
        val expectedMnemonics = when (chain) {
            is CodeTargetCallProducerChain.ViaMove -> listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.MOV,
                Aarch64Instruction.Mnemonic.BL)
            is CodeTargetCallProducerChain.DirectAdd -> listOf(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.BL)
            is CodeTargetCallProducerChain.EntryDirectAdd -> emptyList()
        }
        if (instructions.map { it.mnemonic() } != expectedMnemonics)
            return incomplete(recipe.id, COMM_PREFIX_INCOMPLETE,
                "code_member_relation.comm_selected_chain_mismatch")
        if (records.map { it.textRelativePc().toBits() } !=
            chain.producerPcs + records.last().textRelativePc().toBits())
            return incomplete(recipe.id, COMM_PREFIX_INCOMPLETE,
                "code_member_relation.comm_selected_chain_mismatch")
        val complete = witness.witnessed
        val sites = mutableListOf(
            "bpf_get_current_comm.mrs_sp_el0", "bpf_get_current_comm.add_comm",
        )
        if (chain is CodeTargetCallProducerChain.ViaMove)
            sites += "bpf_get_current_comm.mov_x1"
        sites += "bpf_get_current_comm.call_${comm.targetSymbol}"
        val proof = CodeNumericProof(true, true, complete, complete, sites,
            CodeNumericProof.ProofScope.TARGET_CALL_PREFIX)
        val add = records[1]
        val observation = CodeAccessObservation(origin, "bpf_get_current_comm",
            "bpf_get_current_comm", add.textRelativePc(), add.imageOffset(),
            records.map { it.encodedWordLeBits() }, instructions,
            "SP_EL0@${witness.sourcePc.toString(16)}", witness.displacement, 0,
            CodeAccessObservation.Direction.ADDRESS,
            "bpf_get_current_comm.${comm.targetSymbol}.x1_address")
        val candidate = CodeMemberRelationCandidate("comm",
            UInt64.fromBits(witness.displacement), CodeAccessShape.MEMBER_ADDRESS, proof,
            if (complete) comm.confidence else CodeSemanticConfidence.LOW,
            CodeRelationVerification.CODE_INFERRED, listOf(observation),
            comm.symbolEvidence)
        if (!complete) return CodeMemberRelationResult(recipe.id,
            CodeRelationStatus.INSUFFICIENT_EVIDENCE, listOf(candidate),
            listOf(CodeRelationDiagnostic(COMM_PREFIX_INCOMPLETE,
                "code_member_relation.comm_${witness.reason.name.lowercase()}",
                "bpf_get_current_comm", records.last().textRelativePc(),
                records.last().encodedWordLeBits())), false)
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true,
            java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun evaluatePackedTaskId(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "bpf_get_current_pid_tgid" }
            ?: return incomplete(recipe.id, INCOMPLETE, "code_member_relation.function_role_unresolved")
        val witness = role.packedWitness
            ?: return incomplete(recipe.id, INCOMPLETE, "code_member_relation.packed_witness_missing")
        if (!witness.complete || !role.complete) return incompletePacked(recipe.id, role, witness)
        val packedReturns = witness.observations.filter {
            it.kind == CodeValueUseSinkKind.RET_X0 &&
                it.value is CodeValueUseValue.PackedTwoSources
        }
        val constantReturns = witness.observations.filter {
            it.kind == CodeValueUseSinkKind.RET_X0 && it.value is CodeValueUseValue.KnownConstant
        }
        if (witness.observations.size != 2 || packedReturns.size != 1 || constantReturns.size != 1)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.packed_unique_returns_required")
        val packed = (packedReturns.single().value as CodeValueUseValue.PackedTwoSources).packed
        val signed = sourceFor(packed.unshiftedSigned, witness.sourceObservations)
        val zero = sourceFor(packed.shiftedZeroExtended, witness.sourceObservations)
        if (signed == null || zero == null || signed.node.record.imageOffset() ==
            zero.node.record.imageOffset() || signed.node.record.textRelativePc() ==
            zero.node.record.textRelativePc()) return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.packed_source_mismatch")

        val nodes = role.nodes.values.sortedWith { left, right -> java.lang.Long.compareUnsigned(
            left.record.textRelativePc().toBits(), right.record.textRelativePc().toBits()) }
        val layout = packedLayout(nodes) ?: return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.packed_structure_mismatch")
        if (nodes[layout.zeroLoad].record.textRelativePc().toBits() !=
                zero.node.record.textRelativePc().toBits() ||
            nodes[layout.signedLoad].record.textRelativePc().toBits() !=
                signed.node.record.textRelativePc().toBits() ||
            nodes[layout.packedOr].record.textRelativePc().toBits() != packed.orrPc ||
            nodes[layout.packedReturn].record.textRelativePc().toBits() !=
                packedReturns.single().pc ||
            nodes[layout.constantReturn].record.textRelativePc().toBits() !=
                constantReturns.single().pc ||
            nodes[layout.guard].successors.map { it.to }.toSet() != setOf(
                nodes[layout.guardFallthrough].record.textRelativePc().toBits(),
                nodes[layout.constantMove].record.textRelativePc().toBits()))
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.packed_structure_mismatch")
        if (!packedRawTypedGrammar(nodes, layout, packed)) return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.packed_raw_typed_mismatch")

        val chain = nodes.map { recognized(it.record) }
        val words = nodes.map { it.record.encodedWordLeBits() }
        fun observation(source: CodeFixedObservation, accessRole: String) = CodeAccessObservation(
            origin, "bpf_get_current_pid_tgid", "bpf_get_current_pid_tgid",
            source.node.record.textRelativePc(), source.node.record.imageOffset(), words, chain,
            "SP_EL0@${source.taskBaseOriginPc.toString(16)}", source.displacement, 4,
            CodeAccessObservation.Direction.READ, accessRole)
        val signedObservation = observation(signed, PID_ACCESS_ROLE)
        val zeroObservation = observation(zero, TGID_ACCESS_ROLE)
        val own = if (recipe.id == CodeMemberRelationId.PID) signed else zero
        val observations = if (recipe.id == CodeMemberRelationId.PID)
            listOf(signedObservation, zeroObservation) else listOf(zeroObservation, signedObservation)
        val proof = CodeNumericProof(true, true, true, true, listOf(
            PID_ACCESS_ROLE, TGID_ACCESS_ROLE, "bpf_get_current_pid_tgid.orr_lsl32",
            "bpf_get_current_pid_tgid.guard_constant"))
        val candidate = CodeMemberRelationCandidate(recipe.memberLabel,
            UInt64.fromBits(own.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, observations)
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true,
            java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun packedLayout(nodes: List<CodeFixedNode>): PackedLayout? {
        val mnemonics = nodes.map { recognized(it.record).mnemonic() }
        val legacy = listOf(Aarch64Instruction.Mnemonic.MRS, Aarch64Instruction.Mnemonic.CBZ,
            Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDRSW,
            Aarch64Instruction.Mnemonic.ORR, Aarch64Instruction.Mnemonic.RET,
            Aarch64Instruction.Mnemonic.MOVN, Aarch64Instruction.Mnemonic.RET)
        if (mnemonics == legacy) return PackedLayout(0, 1, 2, 2, 3, 4, 5, 6, 7, false)
        val mondrian = listOf(Aarch64Instruction.Mnemonic.BTI, Aarch64Instruction.Mnemonic.MRS,
            Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.PACIASP,
            Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDRSW,
            Aarch64Instruction.Mnemonic.AUTIASP, Aarch64Instruction.Mnemonic.ORR,
            Aarch64Instruction.Mnemonic.RET, Aarch64Instruction.Mnemonic.MOVN,
            Aarch64Instruction.Mnemonic.RET)
        return if (mnemonics == mondrian) PackedLayout(1, 2, 3, 4, 5, 7, 8, 9, 10, true)
            else null
    }

    private fun packedRawTypedGrammar(nodes: List<CodeFixedNode>, layout: PackedLayout,
        packed: CodePackedTwoSources): Boolean {
        fun bits(index: Int) = Integer.toUnsignedLong(nodes[index].record.encodedWordLeBits())
        fun register(instruction: Aarch64Instruction, index: Int) =
            instruction.operands().getOrNull(index) as? Aarch64Instruction.Register
        fun memory(instruction: Aarch64Instruction) =
            instruction.operands().getOrNull(1) as? Aarch64Instruction.Memory
        val instructions = nodes.map { recognized(it.record) }

        if (layout.mondrianMarkers) {
            fun exactMarker(index: Int, word: Long, effect: CodeInstructionEffect): Boolean =
                instructions[index].operands().isEmpty() && bits(index) == word &&
                    CodeInstructionEffects.effect(nodes[index].record) == effect
            val writesLinkRegister = CodeInstructionEffect.GprWrites(setOf(30))
            if (!exactMarker(0, 0xd503245fL, CodeInstructionEffect.PreserveGprs) ||
                !exactMarker(3, 0xd503233fL, writesLinkRegister) ||
                !exactMarker(6, 0xd50323bfL, writesLinkRegister) ||
                !provenEdge(nodes, 0, 1) || !provenEdge(nodes, 2, 3) ||
                !provenEdge(nodes, 3, 4) || !provenEdge(nodes, 5, 6) ||
                !provenEdge(nodes, 6, 7)) return false
        }

        val task = register(instructions[layout.task], 0) ?: return false
        val system = instructions[layout.task].operands().getOrNull(1) as?
            Aarch64Instruction.SystemRegister ?: return false
        if (task.width() != Aarch64Instruction.Width.X64 ||
            task.role() != Aarch64Instruction.Role.GENERAL ||
            system.name() != Aarch64Instruction.SystemRegisterName.SP_EL0 ||
            bits(layout.task) != 0xd5384100L.or(task.number().toLong())) return false

        val guard = register(instructions[layout.guard], 0) ?: return false
        val guardTarget = instructions[layout.guard].operands().getOrNull(1) as?
            Aarch64Instruction.PcTarget ?: return false
        val guardBits = bits(layout.guard)
        var guardImmediate = (guardBits ushr 5) and 0x7ffffL
        if (guardImmediate and 0x40000L != 0L) guardImmediate -= 0x80000L
        val rawGuardTarget = try {
            Math.addExact(instructions[layout.guard].pc().toBits(),
                Math.multiplyExact(guardImmediate, 4L))
        } catch (_: ArithmeticException) { return false }
        if (guardBits and 0xff000000L != 0xb4000000L ||
            (guardBits and 0x1fL).toInt() != guard.number() ||
            guard.number() != task.number() || guard.width() != Aarch64Instruction.Width.X64 ||
            guardTarget.address().toBits() != rawGuardTarget ||
            rawGuardTarget != instructions[layout.constantMove].pc().toBits()) return false

        fun exactUnsignedLoad(index: Int, expectedClass: Long,
            width: Aarch64Instruction.Width): Boolean {
            val value = register(instructions[index], 0) ?: return false
            val address = memory(instructions[index]) ?: return false
            val raw = bits(index)
            val displacement = ((raw ushr 10) and 0xfffL) * 4L
            return raw and 0xffc00000L == expectedClass &&
                (raw and 0x1fL).toInt() == value.number() && value.width() == width &&
                ((raw ushr 5) and 0x1fL).toInt() == address.base().number() &&
                address.base().number() == task.number() &&
                address.base().width() == Aarch64Instruction.Width.X64 &&
                address.index().isEmpty && !address.writeback() &&
                address.addressing() == Aarch64Instruction.Addressing.OFFSET &&
                address.displacement() == displacement
        }
        if (!exactUnsignedLoad(layout.zeroLoad, 0xb9400000L, Aarch64Instruction.Width.W32) ||
            !exactUnsignedLoad(layout.signedLoad, 0xb9800000L,
                Aarch64Instruction.Width.X64)) return false

        val shiftedOr = CodeInstructionEffects.effect(nodes[layout.packedOr].record) as?
            CodeInstructionEffect.ShiftedOr ?: return false
        if (shiftedOr.destination.number() != 0 ||
            shiftedOr.destination.width() != Aarch64Instruction.Width.X64 ||
            shiftedOr.left.number() != packed.unshiftedInputRegister ||
            shiftedOr.right.number() != packed.shiftedInputRegister || shiftedOr.shift != 32)
            return false
        val move = CodeInstructionEffects.effect(nodes[layout.constantMove].record) as?
            CodeInstructionEffect.MoveWideWrite ?: return false
        if (move.kind != MoveWideKind.NOT || move.destination.number() != 0 ||
            move.destination.width() != Aarch64Instruction.Width.X64 || move.shift != 0 ||
            move.writeMask != -1L) return false

        for (index in listOf(layout.packedReturn, layout.constantReturn)) {
            val ret = register(instructions[index], 0) ?: return false
            if (bits(index) != 0xd65f03c0L || ret.number() != 30 ||
                ret.width() != Aarch64Instruction.Width.X64 ||
                ret.role() != Aarch64Instruction.Role.GENERAL) return false
        }
        return true
    }

    private fun provenEdge(nodes: List<CodeFixedNode>, from: Int, to: Int): Boolean =
        nodes[from].successors.contains(CodeFixedEdge(
            nodes[to].record.textRelativePc().toBits(), CodeFixedEdgeKind.PROVEN))

    private fun sourceFor(token: CodeValueUseToken,
        observations: List<CodeFixedObservation>): CodeFixedObservation? =
        observations.singleOrNull { source ->
            source.node.record.imageOffset().toBits() == token.imageOffset &&
                source.node.record.textRelativePc().toBits() == token.textRelativePc &&
                source.taskBaseOriginPc == token.taskBaseOriginPc &&
                source.taskBaseSourceKind == token.taskBaseSourceKind &&
                source.displacement == token.effectiveDisplacement && source.widthBytes == 4 &&
                source.direction == MemoryDirection.READ
        }

    private fun incompletePacked(id: CodeMemberRelationId, role: CodeRoleEvidence,
        witness: CodePackedReturnResult): CodeMemberRelationResult {
        val diagnostics = ArrayList<CodeRelationDiagnostic>()
        role.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "bpf_get_current_pid_tgid:${frontierReason(frontier.reason)}",
            "bpf_get_current_pid_tgid", frontier.pc?.let(UInt64::fromBits), frontier.word) }
        witness.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "bpf_get_current_pid_tgid:value_${frontier.reason.name.lowercase()}",
            "bpf_get_current_pid_tgid", frontier.pc?.let(UInt64::fromBits), null) }
        if (diagnostics.isEmpty()) diagnostics += CodeRelationDiagnostic(INCOMPLETE,
            "code_member_relation.packed_witness_incomplete", "bpf_get_current_pid_tgid", null, null)
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            emptyList(), diagnostics.take(16), false)
    }

    private fun evaluatePrio(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "task_prio" }
            ?: return incomplete(recipe.id, INCOMPLETE, "code_member_relation.function_role_unresolved")
        val valueUse = role.valueUse
            ?: return incomplete(recipe.id, INCOMPLETE, "code_member_relation.value_flow_missing")
        val returns = valueUse.observations.filter { it.kind == CodeValueUseSinkKind.RET_W0 }
        if (returns.size != 1) return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.prio_unique_return_required")
        val token = (returns.single().value as? CodeValueUseValue.Token)?.token
        val access = token?.let { proven -> role.observations.singleOrNull {
            it.node.record.imageOffset().toBits() == proven.imageOffset &&
                it.node.record.textRelativePc().toBits() == proven.textRelativePc &&
                it.displacement == proven.effectiveDisplacement &&
                satisfies(recipe, role.role, it)
        } }
        val complete = role.complete && valueUse.complete
        if (token == null || access == null ||
            token.valueWidth != Aarch64Instruction.Width.W32 ||
            token.subtractedImmediate == null) {
            if (complete) return CodeMemberRelationResult(recipe.id, CodeRelationStatus.NO_MATCH,
                emptyList(), emptyList(), false)
            return incompletePrio(recipe.id, role, valueUse)
        }
        val retPc = returns.single().pc
        val chainPcs = (token.producerPcs + retPc).distinct()
            .sortedWith(java.lang.Long::compareUnsigned)
        val records = chainPcs.mapNotNull(role.nodes::get)
        val structural = records.size == 3 &&
            records.first().record.imageOffset().toBits() == token.imageOffset &&
            recognized(records[0].record).mnemonic() == Aarch64Instruction.Mnemonic.LDR &&
            recognized(records[1].record).mnemonic() == Aarch64Instruction.Mnemonic.SUB &&
            recognized(records[2].record).mnemonic() == Aarch64Instruction.Mnemonic.RET
        if (!structural) {
            if (complete) return CodeMemberRelationResult(recipe.id, CodeRelationStatus.NO_MATCH,
                emptyList(), emptyList(), false)
            return incompletePrio(recipe.id, role, valueUse)
        }
        val proof = CodeNumericProof(complete, true, complete, role.complete,
            listOf("task_prio.load_to_return"))
        val observation = CodeAccessObservation(origin, "task_prio", "task_prio",
            access.node.record.textRelativePc(), access.node.record.imageOffset(),
            records.map { it.record.encodedWordLeBits() }, records.map { recognized(it.record) },
            "ENTRY_X0@${access.taskBaseOriginPc.toString(16)}", access.displacement, 4,
            CodeAccessObservation.Direction.READ, "task_prio.return_sub_immediate")
        val candidate = CodeMemberRelationCandidate("prio", UInt64.fromBits(access.displacement),
            CodeAccessShape.MEMBER_VALUE, proof,
            if (complete) CodeSemanticConfidence.HIGH else CodeSemanticConfidence.LOW,
            CodeRelationVerification.CODE_INFERRED, listOf(observation))
        if (!complete) return incompletePrio(recipe.id, role, valueUse, listOf(candidate))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true,
            java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun evaluateSeccomp(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "prctl_get_seccomp" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val valueUse = role.valueUse ?: return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.value_flow_missing")
        val returns = valueUse.observations.filter { it.kind == CodeValueUseSinkKind.RET_W0 }
        if (returns.size != 1) return incompleteSeccomp(recipe.id, role, valueUse,
            "code_member_relation.seccomp_unique_return_required")
        val token = (returns.single().value as? CodeValueUseValue.Token)?.token
        val access = token?.let { proven -> role.observations.singleOrNull {
            it.node.record.imageOffset().toBits() == proven.imageOffset &&
                it.node.record.textRelativePc().toBits() == proven.textRelativePc &&
                it.displacement == proven.effectiveDisplacement &&
                satisfies(recipe, role.role, it)
        } }
        val complete = role.complete && valueUse.complete
        if (!complete || token == null || access == null ||
            token.valueWidth != Aarch64Instruction.Width.W32 ||
            token.subtractedImmediate != null || token.extension != CodeValueExtension.NONE)
            return incompleteSeccomp(recipe.id, role, valueUse,
                "code_member_relation.seccomp_value_flow_incomplete")

        val retPc = returns.single().pc
        val chainPcs = (listOf(access.taskBaseOriginPc) + token.producerPcs + retPc).distinct()
            .sortedWith(java.lang.Long::compareUnsigned)
        val records = chainPcs.mapNotNull(role.nodes::get)
        if (records.size != 3 ||
            recognized(records[0].record).mnemonic() != Aarch64Instruction.Mnemonic.MRS ||
            records[1].record.imageOffset().toBits() != token.imageOffset ||
            recognized(records[1].record).mnemonic() != Aarch64Instruction.Mnemonic.LDR ||
            recognized(records[2].record).mnemonic() != Aarch64Instruction.Mnemonic.RET)
            return incompleteSeccomp(recipe.id, role, valueUse,
                "code_member_relation.seccomp_structure_mismatch")

        val proof = CodeNumericProof(true, true, true, true,
            listOf("prctl_get_seccomp.mode_zero_offset_return"))
        val observation = CodeAccessObservation(origin, "prctl_get_seccomp",
            "prctl_get_seccomp", access.node.record.textRelativePc(),
            access.node.record.imageOffset(), records.map { it.record.encodedWordLeBits() },
            records.map { recognized(it.record) },
            "SP_EL0@${access.taskBaseOriginPc.toString(16)}", access.displacement, 4,
            CodeAccessObservation.Direction.READ,
            "prctl_get_seccomp.mode_at_seccomp_base")
        val candidate = CodeMemberRelationCandidate("seccomp",
            UInt64.fromBits(access.displacement), CodeAccessShape.MEMBER_ADDRESS, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
            listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun incompleteSeccomp(id: CodeMemberRelationId, role: CodeRoleEvidence,
        valueUse: CodeValueUseResult, detail: String): CodeMemberRelationResult {
        val diagnostics = ArrayList<CodeRelationDiagnostic>()
        diagnostics += CodeRelationDiagnostic(INCOMPLETE, detail, "prctl_get_seccomp", null, null)
        role.frontiers.take(7).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "prctl_get_seccomp:${frontierReason(frontier.reason)}",
            "prctl_get_seccomp", frontier.pc?.let(UInt64::fromBits), frontier.word) }
        valueUse.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "prctl_get_seccomp:value_${frontier.reason.name.lowercase()}",
            "prctl_get_seccomp", frontier.pc?.let(UInt64::fromBits), null) }
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            emptyList(), diagnostics.take(16), false)
    }

    private fun incompletePrio(id: CodeMemberRelationId, role: CodeRoleEvidence,
        valueUse: CodeValueUseResult,
        candidates: List<CodeMemberRelationCandidate> = emptyList()): CodeMemberRelationResult {
        val diagnostics = ArrayList<CodeRelationDiagnostic>()
        role.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "task_prio:${frontierReason(frontier.reason)}", "task_prio",
            frontier.pc?.let(UInt64::fromBits), frontier.word) }
        valueUse.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "task_prio:value_${frontier.reason.name.lowercase()}", "task_prio",
            frontier.pc?.let(UInt64::fromBits), null) }
        if (diagnostics.isEmpty()) diagnostics += CodeRelationDiagnostic(INCOMPLETE,
            "code_member_relation.prio_value_flow_incomplete", "task_prio", null, null)
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            candidates, diagnostics.take(16), false)
    }

    private data class Site(val role: String, val access: CodeFixedObservation,
        val nodes: Map<Long, CodeFixedNode>) {
        val key: Long get() = access.node.record.imageOffset().toBits()
    }

    private fun evaluateCred(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val frontiers = evidence.flatMap { role -> role.frontiers.map { role.role to it } }
        val complete = evidence.all { it.complete }

        val conflict = evidence.flatMap { it.nodes.values.map(CodeFixedNode::record) }
            .groupBy { it.imageOffset().toBits() }.values.firstOrNull { sameKey ->
            sameKey.map(::physicalIdentity).distinct().size > 1
        }
        if (conflict != null) return incomplete(recipe.id, PHYSICAL_SITE_CONFLICT)

        val sites = evidence.flatMap { role ->
            role.observations.map { Site(role.role, it, role.nodes) }
        }

        val commitLoads = sites.filter { site ->
            site.role == "commit_creds" && satisfies(recipe, site.role, site.access) &&
                recognized(site.access.node.record).mnemonic() == Aarch64Instruction.Mnemonic.LDR
        }
        val commitStores = sites.filter { site ->
            site.role == "commit_creds" && satisfies(recipe, site.role, site.access) &&
                recognized(site.access.node.record).mnemonic() == Aarch64Instruction.Mnemonic.STLR
        }
        val prepareLoads = sites.filter { site ->
            site.role == "prepare_creds" && satisfies(recipe, site.role, site.access)
        }
        if (commitLoads.isEmpty() || commitStores.isEmpty() || prepareLoads.isEmpty())
            return if (complete) {
                incomplete(recipe.id, INCOMPLETE, "code_member_relation.required_site_missing")
            } else {
                incompleteWithFrontiers(recipe.id, frontiers, primary = CodeRelationDiagnostic(
                    INCOMPLETE, "code_member_relation.required_site_missing", null, null, null))
            }

        val commonOffsets = commitLoads.map { it.access.displacement }.toSet()
            .intersect(commitStores.map { it.access.displacement }.toSet())
            .intersect(prepareLoads.map { it.access.displacement }.toSet())
        if (commonOffsets.isEmpty()) {
            if (complete) return CodeMemberRelationResult(recipe.id,
                CodeRelationStatus.NO_MATCH, emptyList(), emptyList(), false)
            return incompleteWithFrontiers(recipe.id, frontiers, primary = CodeRelationDiagnostic(
                INCOMPLETE, "code_member_relation.no_common_displacement", null, null, null))
        }

        var duplicateOnly = false
        val selections = commonOffsets.sorted().mapNotNull { offset ->
            val loads = distinctSites(commitLoads, offset)
            val stores = distinctSites(commitStores, offset)
            val prepares = distinctSites(prepareLoads, offset)
            val selected = firstIndependent(loads, stores, prepares)
            if (selected == null) {
                duplicateOnly = true
                null
            } else {
                val allForOffset = (commitLoads + commitStores + prepareLoads)
                    .filter { it.access.displacement == offset }
                val hasCrossRoleDuplicate = allForOffset.groupBy { it.key }.values.any { sameKey ->
                    sameKey.map { it.role }.distinct().size > 1
                }
                Triple(offset, selected, if (hasCrossRoleDuplicate) selected else allForOffset)
            }
        }
        if (selections.isEmpty() && duplicateOnly) {
            if (complete) return incomplete(recipe.id, PHYSICAL_EVIDENCE_NOT_INDEPENDENT)
            return incompleteWithFrontiers(recipe.id, frontiers, primary = CodeRelationDiagnostic(
                PHYSICAL_EVIDENCE_NOT_INDEPENDENT, PHYSICAL_EVIDENCE_NOT_INDEPENDENT.value(),
                null, null, null))
        }
        if (!complete) {
            val candidates = selections.map { (offset, selected) ->
                provisionalCandidate(offset, selected, origin)
            }
            return incompleteWithFrontiers(recipe.id, frontiers, candidates)
        }
        val candidates = selections.map { (offset, _, completeSites) ->
            fixedCandidate(offset, completeSites, origin)
        }
        val status = if (candidates.size == 1) CodeRelationStatus.MATCH else CodeRelationStatus.AMBIGUOUS
        return CodeMemberRelationResult(recipe.id, status, candidates, emptyList(),
            status == CodeRelationStatus.MATCH, if (status == CodeRelationStatus.MATCH)
                java.util.Optional.of(textImageOffsetEvidence) else java.util.Optional.empty())
    }

    private fun physicalIdentity(record: CodeWordRecord) = Triple(
        record.textRelativePc(), record.encodedWordLeBits(), record.decode())

    private fun distinctSites(sites: List<Site>, offset: Long): List<Site> = sites.asSequence()
        .filter { it.access.displacement == offset }
        .sortedWith { left, right -> java.lang.Long.compareUnsigned(left.key, right.key) }
        .distinctBy { it.key }
        .take(3)
        .toList()

    private fun firstIndependent(a: List<Site>, b: List<Site>, c: List<Site>): List<Site>? {
        for (first in a) for (second in b) for (third in c) {
            if (first.key != second.key && first.key != third.key && second.key != third.key)
                return listOf(first, second, third)
        }
        return null
    }

    private fun recognized(record: CodeWordRecord): Aarch64Instruction =
        (record.decode() as? CodeWordRecord.Decode.Recognized)?.instruction()
            ?: throw IllegalStateException("non-recognized instruction in dataflow evidence")

    private fun fixedCandidate(offset: Long, sites: List<Site>,
        origin: ResourceOrigin): CodeMemberRelationCandidate {
        return candidate(offset, sites, origin, CodeNumericProof(true, true, true, true,
            listOf("commit_creds.load", "commit_creds.release_publish", "prepare_creds.load")),
            CodeSemanticConfidence.HIGH)
    }

    private fun provisionalCandidate(offset: Long, sites: List<Site>,
        origin: ResourceOrigin): CodeMemberRelationCandidate {
        val corroboratingSites = sites.map { site ->
            when {
                site.role == "commit_creds" &&
                    recognized(site.access.node.record).mnemonic() == Aarch64Instruction.Mnemonic.LDR ->
                    "commit_creds.load"
                site.role == "commit_creds" -> "commit_creds.release_publish"
                else -> "prepare_creds.load"
            }
        }
        return candidate(offset, sites, origin, CodeNumericProof(false, true, false, false,
            corroboratingSites), CodeSemanticConfidence.LOW)
    }

    private fun candidate(offset: Long, sites: List<Site>, origin: ResourceOrigin,
        proof: CodeNumericProof, confidence: CodeSemanticConfidence): CodeMemberRelationCandidate {
        val involved = sites.map { site ->
            val access = site.access
            val pcs = (access.producerPcs + access.node.record.textRelativePc().toBits())
                .distinct().sortedWith(java.lang.Long::compareUnsigned)
            val records = pcs.map { site.nodes.getValue(it).record }
            CodeAccessObservation(origin, site.role, site.role,
                access.node.record.textRelativePc(), access.node.record.imageOffset(),
                records.map { it.encodedWordLeBits() }, records.map(::recognized),
                "SP_EL0@${access.taskBaseOriginPc.toString(16)}", access.displacement,
                access.widthBytes, when (access.direction) {
                    MemoryDirection.READ -> CodeAccessObservation.Direction.READ
                    MemoryDirection.WRITE -> CodeAccessObservation.Direction.WRITE
                    MemoryDirection.READ_WRITE -> CodeAccessObservation.Direction.READ_WRITE
                }, recognized(access.node.record).mnemonic().name)
        }
        return CodeMemberRelationCandidate("cred", UInt64.fromBits(offset),
            CodeAccessShape.MEMBER_ADDRESS, proof, confidence,
            CodeRelationVerification.CODE_INFERRED, involved)
    }

    private fun incomplete(id: CodeMemberRelationId, code: StableCode, detail: String = code.value()) =
        CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE, emptyList(),
            listOf(CodeRelationDiagnostic(code, detail, null, null, null)), false)

    private fun incompleteWithFrontiers(id: CodeMemberRelationId,
        frontiers: List<Pair<String, CodeFixedFrontier>>,
        candidates: List<CodeMemberRelationCandidate> = emptyList(),
        primary: CodeRelationDiagnostic? = null): CodeMemberRelationResult {
        val frontierLimit = if (primary == null) 16 else 15
        val diagnostics = listOfNotNull(primary) + frontiers.take(frontierLimit)
            .map { (role, frontier) ->
            CodeRelationDiagnostic(INCOMPLETE, "$role:${frontierReason(frontier.reason)}", role,
                frontier.pc?.let(UInt64::fromBits), frontier.word)
        }
        val reported = diagnostics.ifEmpty { listOf(CodeRelationDiagnostic(INCOMPLETE,
            "code_member_relation.cfg_or_dataflow_incomplete", null, null, null)) }
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            candidates, reported, false)
    }

    private fun frontierReason(reason: CodeFixedFrontierReason): String = when (reason) {
        CodeFixedFrontierReason.UNDECODED -> "reachable_undecoded"
        CodeFixedFrontierReason.OTHER -> "reachable_other"
        CodeFixedFrontierReason.INDIRECT_BRANCH -> "reachable_indirect_branch"
        CodeFixedFrontierReason.DIRECT_TARGET_MISSING -> "direct_branch_target_missing"
        CodeFixedFrontierReason.CONDITIONAL_TARGET_MISSING -> "conditional_branch_target_missing"
        CodeFixedFrontierReason.SUCCESSOR_OUT_OF_WINDOW -> "successor_out_of_window"
        CodeFixedFrontierReason.RETURN_MISSING -> "reachable_return_missing"
        else -> reason.name.lowercase()
    }
    private fun evaluateNormalPrio(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "rt_mutex_setprio" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val valueUse = role.valueUse ?: return incomplete(recipe.id, INCOMPLETE,
            "code_member_relation.value_flow_missing")
        val triples = valueUse.observations.flatMap { sink ->
            if (sink.kind != CodeValueUseSinkKind.TASK_STORE_W32) return@flatMap emptyList()
            val token = (sink.value as? CodeValueUseValue.Token)?.token
                ?: return@flatMap emptyList()
            val baseline = role.observations.singleOrNull {
                it.direction == MemoryDirection.READ && it.widthBytes == 4 &&
                    it.node.record.textRelativePc().toBits() == token.textRelativePc &&
                    it.node.record.imageOffset().toBits() == token.imageOffset &&
                    it.displacement == token.effectiveDisplacement
            } ?: return@flatMap emptyList()
            val write = role.observations.singleOrNull {
                it.direction == MemoryDirection.WRITE && it.widthBytes == 4 &&
                    it.node.record.textRelativePc().toBits() == sink.pc
            } ?: return@flatMap emptyList()
            role.observations.filter {
                it.direction == MemoryDirection.READ && it.widthBytes == 4 &&
                    it.displacement == write.displacement && it.node.record != baseline.node.record
            }.mapNotNull { peer -> Triple(baseline, peer, write).takeIf {
                baseline.displacement != write.displacement &&
                    baseline.taskBaseOriginPc == peer.taskBaseOriginPc &&
                    peer.taskBaseOriginPc == write.taskBaseOriginPc
            } }
        }.distinctBy { triple -> listOf(triple.first.node.record.imageOffset().toBits(),
            triple.second.node.record.imageOffset().toBits(),
            triple.third.node.record.imageOffset().toBits()) }
        val complete = role.complete && valueUse.complete
        if (triples.size != 1) {
            if (complete && triples.isEmpty()) return CodeMemberRelationResult(recipe.id,
                CodeRelationStatus.NO_MATCH, emptyList(), emptyList(), false)
            return incompleteNormalPrio(recipe.id, role, valueUse,
                if (triples.size > 1) "code_member_relation.normal_prio_ambiguous" else
                    "code_member_relation.normal_prio_value_flow_incomplete")
        }
        val (baseline, peer, write) = triples.single()
        val nodes = role.nodes.values.sortedWith { left, right -> java.lang.Long.compareUnsigned(
            left.record.textRelativePc().toBits(), right.record.textRelativePc().toBits()) }
        val entry = nodes.firstOrNull()?.record?.textRelativePc()?.toBits()
        fun directEntryX0(access: CodeFixedObservation, direction: MemoryDirection): Boolean {
            val effect = CodeInstructionEffects.effect(access.node.record,
                exactNormalPrioMemory = true) as? CodeInstructionEffect.BaseMemoryAccess
                ?: return false
            return entry != null && access.direction == direction && access.widthBytes == 4 &&
                access.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 &&
                access.taskBaseOriginPc == entry && access.producerPcs == listOf(entry) &&
                effect.direction == direction && effect.widthBytes == 4 &&
                effect.base.number() == 0 && effect.base.width() == Aarch64Instruction.Width.X64 &&
                effect.base.role() == Aarch64Instruction.Role.GENERAL &&
                effect.displacement == access.displacement
        }
        val direct = directEntryX0(baseline, MemoryDirection.READ) &&
            directEntryX0(peer, MemoryDirection.READ) &&
            directEntryX0(write, MemoryDirection.WRITE)
        val mnemonics = nodes.map { recognized(it.record).mnemonic() }
        val orderedShape = nodes.size == 6 && mnemonics == listOf(
            Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDR,
            Aarch64Instruction.Mnemonic.CMP, Aarch64Instruction.Mnemonic.B_COND,
            Aarch64Instruction.Mnemonic.STR, Aarch64Instruction.Mnemonic.RET)
        val typedChain = if (!orderedShape) false else {
            val baselineEffect = CodeInstructionEffects.effect(nodes[0].record,
                exactNormalPrioMemory = true) as? CodeInstructionEffect.BaseMemoryAccess
            val peerEffect = CodeInstructionEffects.effect(nodes[1].record,
                exactNormalPrioMemory = true) as? CodeInstructionEffect.BaseMemoryAccess
            val writeEffect = CodeInstructionEffects.effect(nodes[4].record,
                exactNormalPrioMemory = true) as? CodeInstructionEffect.BaseMemoryAccess
            val compare = recognized(nodes[2].record).operands()
            val branch = recognized(nodes[3].record).operands().singleOrNull() as?
                Aarch64Instruction.PcTarget
            val returnLink = recognized(nodes[5].record).operands().singleOrNull() as?
                Aarch64Instruction.Register
            val comparedPeer = compare.getOrNull(0) as? Aarch64Instruction.Register
            val comparedBaseline = compare.getOrNull(1) as? Aarch64Instruction.Register
            baselineEffect != null && peerEffect != null && writeEffect != null &&
                comparedPeer?.number() == peerEffect.valueRegister.number() &&
                comparedPeer.width() == Aarch64Instruction.Width.W32 &&
                comparedBaseline?.number() == baselineEffect.valueRegister.number() &&
                comparedBaseline.width() == Aarch64Instruction.Width.W32 &&
                writeEffect.valueRegister.number() == baselineEffect.valueRegister.number() &&
                branch?.address()?.toBits() == nodes[5].record.textRelativePc().toBits() &&
                returnLink?.number() == 30 && returnLink.width() == Aarch64Instruction.Width.X64
        }
        val structural = direct && orderedShape && typedChain &&
            nodes[0].record == baseline.node.record && nodes[1].record == peer.node.record &&
            nodes[4].record == write.node.record
        if (!complete || !structural) return incompleteNormalPrio(recipe.id, role, valueUse,
            if (!structural) "code_member_relation.normal_prio_structure_incomplete" else
                "code_member_relation.normal_prio_value_flow_incomplete")
        val records = nodes.map { it.record }
        val chain = records.map(::recognized)
        val words = records.map { it.encodedWordLeBits() }
        val taskOrigin = "ENTRY_X0@${baseline.taskBaseOriginPc.toString(16)}"
        fun observation(access: CodeFixedObservation, direction: CodeAccessObservation.Direction,
            accessRole: String) = CodeAccessObservation(origin, "rt_mutex_setprio",
            "rt_mutex_setprio", access.node.record.textRelativePc(),
            access.node.record.imageOffset(), words, chain, taskOrigin, access.displacement, 4,
            direction, accessRole)
        val observations = listOf(
            observation(baseline, CodeAccessObservation.Direction.READ,
                NORMAL_PRIO_BASELINE_ROLE),
            observation(peer, CodeAccessObservation.Direction.READ, NORMAL_PRIO_PEER_READ_ROLE),
            observation(write, CodeAccessObservation.Direction.WRITE, NORMAL_PRIO_PEER_WRITE_ROLE))
        val sites = listOf(NORMAL_PRIO_BASELINE_ROLE, NORMAL_PRIO_PEER_READ_ROLE,
            NORMAL_PRIO_PEER_WRITE_ROLE)
        val proof = CodeNumericProof(true, true, true, true, sites)
        val candidate = CodeMemberRelationCandidate("normal_prio",
            UInt64.fromBits(baseline.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, observations)
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }

    private fun incompleteNormalPrio(id: CodeMemberRelationId, role: CodeRoleEvidence,
        valueUse: CodeValueUseResult, detail: String): CodeMemberRelationResult {
        val diagnostics = ArrayList<CodeRelationDiagnostic>()
        role.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "rt_mutex_setprio:${frontierReason(frontier.reason)}",
            "rt_mutex_setprio", frontier.pc?.let(UInt64::fromBits), frontier.word) }
        valueUse.frontiers.take(8).forEach { frontier -> diagnostics += CodeRelationDiagnostic(
            INCOMPLETE, "rt_mutex_setprio:value_${frontier.reason.name.lowercase()}",
            "rt_mutex_setprio", frontier.pc?.let(UInt64::fromBits), null) }
        if (diagnostics.isEmpty()) diagnostics += CodeRelationDiagnostic(INCOMPLETE, detail,
            "rt_mutex_setprio", null, null)
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            emptyList(), diagnostics.take(16), false)
    }

    const val NORMAL_PRIO_BASELINE_ROLE = "rt_mutex_setprio.normal_baseline_read"

    const val NORMAL_PRIO_PEER_READ_ROLE = "rt_mutex_setprio.effective_prio_read"

    const val NORMAL_PRIO_PEER_WRITE_ROLE = "rt_mutex_setprio.effective_prio_write_from_normal"

    private val normalPrio = CodeMemberRecipe(CodeMemberRelationId.NORMAL_PRIO, "normal_prio",
        CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.NORMAL_PRIO,
            "rt_mutex_setprio", setOf("rt_mutex_setprio"))))


    const val PI_LOCK_ACCESS_ROLE = "rt_mutex_adjust_prio_chain.pi_lock.casa_acquire"
    private val PI_LOCK_INCOMPLETE = StableCode("code_member_relation.pi_lock_incomplete")
    private val PI_LOCK_ADD_SUB_IMMEDIATE_UNSUPPORTED = StableCode("code_member_relation.pi_lock_add_sub_immediate_unsupported")
    private val piLock = CodeMemberRecipe(CodeMemberRelationId.PI_LOCK, "pi_lock", CodeSemanticConfidence.MEDIUM, listOf(CodeFunctionRole(CodeMemberRelationId.PI_LOCK, "rt_mutex_adjust_prio_chain", setOf("rt_mutex_adjust_prio_chain"))))

    private fun evaluatePiLock(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "rt_mutex_adjust_prio_chain" }
            ?: return incomplete(recipe.id, PI_LOCK_INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val unsupportedAddSubtract = role.nodes.values.firstOrNull { node ->
            val word = node.record.encodedWordLeBits()
            (word and 0x1f000000) == 0x11000000 && (word and 0x00c00000) != 0
        }
        if (unsupportedAddSubtract != null)
            return CodeMemberRelationResult(recipe.id,
                CodeRelationStatus.INSUFFICIENT_EVIDENCE, emptyList(),
                listOf(CodeRelationDiagnostic(PI_LOCK_ADD_SUB_IMMEDIATE_UNSUPPORTED,
                    PI_LOCK_ADD_SUB_IMMEDIATE_UNSUPPORTED.value(), role.role,
                    unsupportedAddSubtract.record.textRelativePc(),
                    unsupportedAddSubtract.record.encodedWordLeBits())), false)
        val accesses = role.observations.filter { satisfies(recipe, role.role, it) }
        val offsets = accesses.map { it.displacement }.distinct()
        if (!role.complete || offsets.size != 1 || accesses.isEmpty())
            return incompleteWithFrontiers(recipe.id, role.frontiers.map { role.role to it },
                primary = CodeRelationDiagnostic(PI_LOCK_INCOMPLETE,
                    when {
                        accesses.isEmpty() -> "code_member_relation.pi_lock_atomic_site_missing"
                        offsets.size != 1 -> "code_member_relation.pi_lock_displacement_ambiguous"
                        else -> "code_member_relation.pi_lock_flow_incomplete"
                    }, role.role, null, null))
        val offset = offsets.single()
        val access = accesses.singleOrNull()
            ?: return incomplete(recipe.id, PI_LOCK_INCOMPLETE,
                "code_member_relation.pi_lock_atomic_site_ambiguous")
        val casa = recognized(access.node.record)
        val memory = casa.operands().getOrNull(2) as? Aarch64Instruction.Memory
            ?: return incomplete(recipe.id, PI_LOCK_INCOMPLETE,
                "code_member_relation.pi_lock_structure_mismatch")
        val addNodes = access.producerPcs.mapNotNull(role.nodes::get).filter { node ->
            val effect = CodeInstructionEffects.effect(node.record) as?
                CodeInstructionEffect.AddSubtractImmediate
            effect?.kind == ArithmeticKind.ADD && effect.destination.number() == memory.base().number() &&
                effect.destination.width() == Aarch64Instruction.Width.X64 &&
                effect.destination.role() == Aarch64Instruction.Role.GENERAL &&
                effect.source.number() == 0 && effect.source.width() == Aarch64Instruction.Width.X64 &&
                effect.source.role() == Aarch64Instruction.Role.GENERAL &&
                effect.immediate == offset
        }
        val add = addNodes.singleOrNull()
            ?: return incomplete(recipe.id, PI_LOCK_INCOMPLETE,
                "code_member_relation.pi_lock_add_site_required")
        if (java.lang.Long.compareUnsigned(add.record.textRelativePc().toBits(),
                access.node.record.textRelativePc().toBits()) >= 0)
            return incomplete(recipe.id, PI_LOCK_INCOMPLETE,
                "code_member_relation.pi_lock_structure_mismatch")
        val records = listOf(add.record, access.node.record)
        val proof = CodeNumericProof(true, true, true, true, listOf(
            "rt_mutex_adjust_prio_chain.entry_x0",
            "rt_mutex_adjust_prio_chain.add_pi_lock",
            "rt_mutex_adjust_prio_chain.casa_acquire"))
        val observation = CodeAccessObservation(origin, role.role, role.role,
            access.node.record.textRelativePc(), access.node.record.imageOffset(),
            records.map { it.encodedWordLeBits() }, records.map(::recognized),
            "ENTRY_X0@${access.taskBaseOriginPc.toString(16)}", offset, 4,
            CodeAccessObservation.Direction.READ_WRITE, PI_LOCK_ACCESS_ROLE)
        val candidate = CodeMemberRelationCandidate("pi_lock", UInt64.fromBits(offset),
            CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.MEDIUM,
            CodeRelationVerification.CODE_INFERRED, listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }


    private val schedTaskGroup = CodeMemberRecipe(CodeMemberRelationId.SCHED_TASK_GROUP, "sched_task_group", CodeSemanticConfidence.MEDIUM, listOf(CodeFunctionRole(CodeMemberRelationId.SCHED_TASK_GROUP, "sched_change_group", setOf("sched_change_group"))))

    private fun evaluateSchedTaskGroup(recipe: CodeMemberRecipe,
        evidence: List<CodeRoleEvidence>, origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "sched_change_group" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        if (!role.complete) {
            val adjustedEntryBase = role.frontiers.firstOrNull {
                it.reason == CodeFixedFrontierReason.UNKNOWN_BASE
            }
            return incompleteWithFrontiers(recipe.id,
                role.frontiers.map { role.role to it }, primary = adjustedEntryBase?.let {
                    CodeRelationDiagnostic(INCOMPLETE,
                        "code_member_relation.sched_task_group_entry_x0_unadjusted_required",
                        role.role, it.pc?.let(UInt64::fromBits), it.word)
                })
        }
        val writes = role.observations.filter {
            it.widthBytes == 8 && it.direction == MemoryDirection.WRITE
        }
        if (writes.isEmpty()) return CodeMemberRelationResult(recipe.id,
            CodeRelationStatus.NO_MATCH, emptyList(), emptyList(), false)
        if (writes.size != 1)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.sched_task_group_unique_task_write_required")
        val access = writes.single()
        if (access.taskBaseSourceKind != CodeTaskBaseSourceKind.ENTRY_X0)
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.sched_task_group_entry_x0_required")
        if (access.producerPcs != listOf(access.taskBaseOriginPc))
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.sched_task_group_entry_x0_unadjusted_required")
        if (!satisfies(recipe, role.role, access))
            return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.sched_task_group_exact_store_required")
        val record = access.node.record
        val instruction = recognized(record)
        val observation = CodeAccessObservation(origin, role.role, role.role,
            record.textRelativePc(), record.imageOffset(), listOf(record.encodedWordLeBits()),
            listOf(instruction), "ENTRY_X0@${access.taskBaseOriginPc.toString(16)}",
            access.displacement, 8, CodeAccessObservation.Direction.WRITE,
            "sched_change_group.pointer_store")
        val proof = CodeNumericProof(true, true, true, true,
            listOf("sched_change_group.pointer_store"))
        val candidate = CodeMemberRelationCandidate(recipe.memberLabel,
            UInt64.fromBits(access.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            recipe.confidence, CodeRelationVerification.CODE_INFERRED, listOf(observation))
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }


    const val PI_TOP_READ_ROLE = "rt_mutex_setprio.pi_top_task.read_current"
    const val PI_TOP_COPY_ROLE = "rt_mutex_setprio.pi_top_task.donor_copy"
    const val PI_TOP_WRITE_ROLE = "rt_mutex_setprio.pi_top_task.write_from_pi_task"
    private val PI_TOP_WITNESS_MISMATCH = StableCode("code_member_relation.pi_top_task_witness_mismatch")
    private val piTopTask = CodeMemberRecipe(CodeMemberRelationId.PI_TOP_TASK, "pi_top_task", CodeSemanticConfidence.HIGH, listOf(CodeFunctionRole(CodeMemberRelationId.PI_TOP_TASK, "rt_mutex_setprio", setOf("rt_mutex_setprio"))))

    private fun evaluatePiTopTask(recipe: CodeMemberRecipe, evidence: List<CodeRoleEvidence>,
        origin: ResourceOrigin, textImageOffsetEvidence: UInt64): CodeMemberRelationResult {
        val role = evidence.singleOrNull { it.role == "rt_mutex_setprio" }
            ?: return incomplete(recipe.id, INCOMPLETE,
                "code_member_relation.function_role_unresolved")
        val valueUse = role.valueUse ?: return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        if (!role.complete || !valueUse.complete)
            return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        val reads = role.observations.filter { satisfies(recipe, role.role, it) &&
            it.direction == MemoryDirection.READ }
        val writes = role.observations.filter { satisfies(recipe, role.role, it) &&
            it.direction == MemoryDirection.WRITE }
        val sinks = valueUse.observations.filter { it.kind == CodeValueUseSinkKind.STORE_VALUE }
        if (reads.size > 1 || writes.size > 1 || sinks.size > 1)
            return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        if (reads.size != 1 || writes.size != 1 || sinks.size != 1)
            return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        val sink = sinks.single()
        val read = reads.single()
        val write = writes.single()
        if (read.taskBaseOriginPc != role.nodes.keys.minWithOrNull(java.lang.Long::compareUnsigned) ||
            read.taskBaseOriginPc != write.taskBaseOriginPc ||
            read.producerPcs != listOf(read.taskBaseOriginPc) ||
            write.producerPcs != listOf(write.taskBaseOriginPc) ||
            sink.pc != write.node.record.textRelativePc().toBits())
            return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)

        val ordered = role.nodes.values.sortedWith { left, right -> java.lang.Long.compareUnsigned(
            left.record.textRelativePc().toBits(), right.record.textRelativePc().toBits()) }
        val instructions = ordered.map { recognized(it.record) }
        val loadIndex = ordered.indexOfFirst { it === read.node }
        val storeIndex = ordered.indexOfFirst { it === write.node }
        if (ordered.size < 3 || loadIndex != 0 || storeIndex != ordered.lastIndex - 1 ||
            instructions.last().mnemonic() != Aarch64Instruction.Mnemonic.RET ||
            instructions.subList(1, storeIndex).any {
                it.mnemonic() != Aarch64Instruction.Mnemonic.MOV
            } || ordered.indices.any { index ->
                    val successors = ordered[index].successors
                    if (index == ordered.lastIndex) successors.isNotEmpty() else
                        successors != listOf(CodeFixedEdge(
                            ordered[index + 1].record.textRelativePc().toBits(),
                            CodeFixedEdgeKind.PROVEN))
                }) return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        if (ordered.any { CodeInstructionEffects.effect(it.record,
                exactPiTopWitness = true) is CodeInstructionEffect.Unknown })
            return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)

        val donor = sink.value as? CodeValueUseValue.EntryArgument
        val checkedNoDonor = (sink.value as? CodeValueUseValue.Unknown)?.reasons ==
            setOf(CodeValueUseUnknownReason.NOT_REACHABLE)
        if (donor == null) {
            if (!checkedNoDonor) return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
            return CodeMemberRelationResult(recipe.id, CodeRelationStatus.NO_MATCH,
                emptyList(), emptyList(), false)
        }
        if (donor.argumentRegister != 1 || donor.producerPcs !=
            listOf(read.taskBaseOriginPc) + ordered.subList(1, storeIndex).map {
                it.record.textRelativePc().toBits()
            }) return incomplete(recipe.id, PI_TOP_WITNESS_MISMATCH)
        if (read.displacement != write.displacement)
            return CodeMemberRelationResult(recipe.id, CodeRelationStatus.NO_MATCH,
                emptyList(), emptyList(), false)

        val words = ordered.map { it.record.encodedWordLeBits() }
        fun access(observation: CodeFixedObservation, direction: CodeAccessObservation.Direction,
            accessRole: String) = CodeAccessObservation(origin, "rt_mutex_setprio",
            "rt_mutex_setprio", observation.node.record.textRelativePc(),
            observation.node.record.imageOffset(), words, instructions,
            "ENTRY_X0@${observation.taskBaseOriginPc.toString(16)}",
            observation.displacement, 8, direction, accessRole)
        val observations = listOf(access(read, CodeAccessObservation.Direction.READ,
            PI_TOP_READ_ROLE), access(write, CodeAccessObservation.Direction.WRITE,
            PI_TOP_WRITE_ROLE))
        val proofSites = listOf(PI_TOP_READ_ROLE) +
            List(storeIndex - loadIndex - 1) { PI_TOP_COPY_ROLE } + PI_TOP_WRITE_ROLE
        val proof = CodeNumericProof(true, true, true, true, proofSites)
        val candidate = CodeMemberRelationCandidate("pi_top_task",
            UInt64.fromBits(read.displacement), CodeAccessShape.MEMBER_VALUE, proof,
            CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, observations)
        return CodeMemberRelationResult(recipe.id, CodeRelationStatus.MATCH,
            listOf(candidate), emptyList(), true, java.util.Optional.of(textImageOffsetEvidence))
    }

}
