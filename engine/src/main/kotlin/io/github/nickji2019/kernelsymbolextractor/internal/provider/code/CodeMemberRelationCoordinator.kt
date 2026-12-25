package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationSymbolEvidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolCategory
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolEntry
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader

/** Owns one synchronous decoder and all provisional relation evidence for one query. */
internal object CodeMemberRelationCoordinator {
    private val RECIPE_NOT_IMPLEMENTED = StableCode("code_member_relation.recipe_not_implemented")
    private val SYMBOL_BINDING_PENDING = StableCode("code_member_relation.symbol_binding_pending")
    private val PAIRED_WINDOW_CONFLICT =
        StableCode("code_member_relation.paired_window_conflict")
    private val COMM_BINDING_INVALID =
        StableCode("code_member_relation.comm_binding_invalid")
    private val COMM_SYMBOL_UNRESOLVED =
        StableCode("code_member_relation.comm_symbol_unresolved")
    private val COMM_CALL_SITE_INCOMPLETE =
        StableCode("code_member_relation.comm_call_site_incomplete")

    internal data class Window(val role: String, val name: String, val start: Long,
        val end: Long, val imageOffset: Long)
    private data class SymbolIndex(val textAddress: Long, val functions: List<SymbolEntry>,
        val functionAddresses: LongArray)
    private data class SymbolScan(val state: SourceState, val reason: String,
        val matches: List<SymbolEntry>, val functionAddresses: LongArray,
        val index: SymbolIndex?)
    private data class RoleWindow(val role: String, val window: Window)
    private class AnalysisFailure(val stage: FailureStage, val detail: String) : RuntimeException()

    fun analyze(image: Arm64Image, query: CodeMemberRelationQuery,
        factory: CodeMemberDecoder.Factory, borrow: PreparedResourcesAccess.CallBorrow):
        ExtractionOutcome<CodeMemberRelationReport> {
        val checkpoint = OperationCheckpoint()
        var decoder: CodeMemberDecoder? = null
        var result: ExtractionOutcome<CodeMemberRelationReport>
        try {
            checkpoint.check()
            val prepared = CodeImageAccess.prepare(image)
            val reader = SourceReader.fromPrepared(borrow, image, checkpoint)
            val reportResults = ArrayList<CodeMemberRelationResult>(query.relationIds().size)
            if (query.relationIds().isEmpty()) return ExtractionOutcome.Completed(
                CodeMemberRelationReport(image.origin(), query.textImageOffset(),
                    CodeRelationTerminal.COMPLETE, emptyList()))
            val selectedWindows = query.functionWindows()
            val needsSymbols = query.relationIds().any {
                    CodeMemberRelationRecipes.forId(it) != null
                }
            val needsCommSymbols = CodeMemberRelationId.COMM in query.relationIds()
            val symbolScan = if (needsCommSymbols || (selectedWindows.isEmpty() && needsSymbols) ||
                selectedWindows.any { it.addressCoordinate() == SymbolAddressCoordinate.KERNEL_VIRTUAL } ||
                query.symbolBindings().any {
                    it.addressCoordinate() == SymbolAddressCoordinate.KERNEL_VIRTUAL })
                readSymbolIndex(image, prepared, reader, checkpoint) else null
            val symbolIndex = symbolScan?.index
            val assertedTextAddress = query.symbolBindings().singleOrNull {
                it.relationId() == CodeMemberRelationId.COMM && it.role() == "TEXT_ANCHOR" &&
                    it.symbolName() == "_text" && it.source() == SymbolSource.CALLER_ASSERTION &&
                    it.sameImageAsserted() && it.addressCoordinate() ==
                    SymbolAddressCoordinate.KERNEL_VIRTUAL && !query.sameImageAssertion().isNullOrBlank()
            }?.address()?.toBits()
            selectedWindows.forEach { window ->
                if (resolveWindow("caller_window", window, prepared.effectiveSize,
                        query.textImageOffset().toBits(), symbolIndex?.textAddress
                            ?: assertedTextAddress) == null)
                    return ExtractionOutcome.Rejected(RejectionStage.INPUT_ACQUISITION,
                        ExtractionFailure(StableCode("input.invalid"),
                            StableCode("code_member_relation.window_out_of_range")))
            }
            val openResult = try { factory.open() } catch (_: RuntimeException) {
                throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY, "code_member_relation.decoder_open")
            }
            decoder = when (openResult) {
                is CodeMemberDecoder.OpenResult.Failed -> throw AnalysisFailure(
                    FailureStage.NATIVE_INTEGRITY,
                    "code_member_relation.decoder_${openResult.failure.name.lowercase()}")
                is CodeMemberDecoder.OpenResult.HandoffFailed -> throw AnalysisFailure(
                    if (openResult.cleanupFailed) FailureStage.CLEANUP else FailureStage.RESOURCE,
                    if (openResult.cleanupFailed) "code_member_relation.decoder_handoff_cleanup"
                    else "code_member_relation.decoder_handoff")
                is CodeMemberDecoder.OpenResult.Ready -> openResult.decoder
            }
            var partial = false
            val ledger = CodeFixedBudgetLedger()
            var packedFamilyResults: Map<CodeMemberRelationId, CodeMemberRelationResult>? = null
            var commResult: CodeMemberRelationResult? = null
            var piWaitersResult: CodeMemberRelationResult? = null
            for (id in query.relationIds().sortedBy { it.ordinal }) {
                checkpoint.check()
                if (id == CodeMemberRelationId.PID || id == CodeMemberRelationId.TGID) {
                    if (packedFamilyResults == null) packedFamilyResults = analyzePackedFamily(
                        image.origin(), query, selectedWindows, symbolIndex, prepared, reader,
                        decoder!!, ledger, checkpoint)
                    val relation = packedFamilyResults!!.getValue(id)
                    reportResults += relation
                    if (relation.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE)
                        partial = true
                    continue
                }
                if (id == CodeMemberRelationId.COMM) {
                    if (commResult == null) commResult = analyzeComm(image.origin(), query,
                        selectedWindows, symbolScan, prepared, reader, decoder!!, ledger, checkpoint)
                    reportResults += commResult!!
                    if (commResult!!.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE)
                        partial = true
                    continue
                }
                if (id == CodeMemberRelationId.PI_WAITERS) {
                    if (piWaitersResult == null) piWaitersResult = analyzePiWaiters(image.origin(),
                        query, selectedWindows, prepared, reader, decoder!!, ledger, checkpoint)
                    reportResults += piWaitersResult!!
                    if (piWaitersResult!!.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE)
                        partial = true
                    continue
                }
                val recipe = CodeMemberRelationRecipes.forId(id)
                if (recipe == null) {
                    reportResults += incomplete(id, RECIPE_NOT_IMPLEMENTED)
                    partial = true
                    continue
                }
                if (query.symbolBindings().any { it.relationId() == id }) {
                    reportResults += incomplete(id, SYMBOL_BINDING_PENDING)
                    partial = true
                    continue
                }
                val roleWindows = if (selectedWindows.isEmpty()) {
                    defaultRoleWindows(recipe, symbolIndex, prepared.effectiveSize,
                        query.textImageOffset().toBits())
                } else explicitRoleWindows(recipe, selectedWindows, prepared.effectiveSize,
                    query.textImageOffset().toBits(), symbolIndex?.textAddress)
                if (roleWindows.size != recipe.roles.size) {
                    reportResults += incomplete(id, "code_member_relation.function_role_unresolved")
                    partial = true
                    continue
                }
                val evidence = ArrayList<CodeRoleEvidence>()
                for ((role, window) in roleWindows) {
                    checkpoint.check()
                    val graph = CodeControlFlow.buildFixedPoint(window.start, window.end,
                        window.imageOffset, ledger, checkpoint::check) { pc, imageOffset ->
                            checkpoint.check()
                            val at = prepared.payloadOffset + imageOffset
                            val word = reader.readFully(at, 4).asReadOnlyBuffer()
                                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                .getInt(0)
                            when (val step = decoder!!.decodeOne(word, pc, imageOffset)) {
                                is CodeMemberDecoder.Step.Failed -> throw AnalysisFailure(
                                    FailureStage.NATIVE_INTEGRITY,
                                    "code_member_relation.decoder_${step.failure.name.lowercase()}")
                                is CodeMemberDecoder.Step.Record -> step.record
                            }
                    }
                    val piTopTask = id == CodeMemberRelationId.PI_TOP_TASK
                    val normalPrio = id == CodeMemberRelationId.NORMAL_PRIO
                    val entryX0TaskBase = piTopTask || id == CodeMemberRelationId.SCHED_TASK_GROUP || id == CodeMemberRelationId.PI_LOCK || normalPrio || id == CodeMemberRelationId.PRIO || id == CodeMemberRelationId.REAL_CRED || id == CodeMemberRelationId.TASKS
                    val atomicFlags = if (id == CodeMemberRelationId.ATOMIC_FLAGS)
                        CodeTaskDataflow.analyzeAtomicFlags(graph, window.start, ledger, checkpoint::check) else null
                    val flow = atomicFlags?.dataflow ?: CodeTaskDataflow.analyzeFixedPoint(graph, window.start, ledger,
                        checkpoint::check, entryX0TaskBase, observeAcquireLoads = id == CodeMemberRelationId.REAL_CRED,
                        entryX2TaskBase = id == CodeMemberRelationId.PI_BLOCKED_ON,
                        observePiBlockedOnStore = id == CodeMemberRelationId.PI_BLOCKED_ON, observeNormalPrioMemory = normalPrio, atomicTaskWitness = id == CodeMemberRelationId.PI_LOCK, observeExactX64TaskStores = id == CodeMemberRelationId.SCHED_TASK_GROUP, directEntryX0Only = piTopTask, exactPiTopWitness = piTopTask)
                    val valueUse = if (id == CodeMemberRelationId.PRIO ||
                        id == CodeMemberRelationId.SECCOMP || id == CodeMemberRelationId.REAL_CRED) {
                        val returns = graph.nodes.values.filter { node ->
                            (CodeInstructionEffects.effect(node.record) as?
                                CodeInstructionEffect.ControlFlow)?.kind == ControlFlowKind.RETURN
                        }.map { it.record.textRelativePc().toBits() }.toSet()
                        if (id == CodeMemberRelationId.REAL_CRED) CodeValueUseShadow.analyze(graph, window.start,
                            flow.observations.filter { it.widthBytes == 8 && it.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 },
                            emptySet(), returns, ledger, checkpoint::check)
                        else CodeValueUseShadow.analyze(graph, window.start,
                            flow.observations.filter {
                                it.widthBytes == 4 && it.taskBaseSourceKind ==
                                    (if (id == CodeMemberRelationId.PRIO)
                                        CodeTaskBaseSourceKind.ENTRY_X0
                                    else CodeTaskBaseSourceKind.SP_EL0)
                            }, emptySet(), emptySet(), ledger, checkpoint::check,
                            retW0SinkPcs = returns)
                    } else if (piTopTask) {
                        val stores = flow.observations.filter { it.direction == MemoryDirection.WRITE && it.widthBytes == 8 && it.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0 }.map { it.node.record.textRelativePc().toBits() }.toSet()
                        CodeValueUseShadow.analyzePiTopStores(graph, window.start, stores, ledger, checkpoint::check)
                    } else if (normalPrio) {
                        val stores = flow.observations.filter {
                            it.direction == MemoryDirection.WRITE && it.widthBytes == 4 &&
                                it.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
                        }.map { it.node.record.textRelativePc().toBits() }.toSet()
                        CodeValueUseShadow.analyze(graph, window.start,
                            flow.observations.filter {
                                it.direction == MemoryDirection.READ && it.widthBytes == 4 &&
                                    it.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
                            }, emptySet(), emptySet(), ledger, checkpoint::check,
                            taskStoreW32SinkPcs = stores)
                    } else null
                    val listDeleteWitness = if (id == CodeMemberRelationId.TASKS)
                        CodeValueUseShadow.analyzeListDeleteWitness(graph, window.start,
                            flow.observations.filter {
                                it.widthBytes == 8 &&
                                    it.direction == MemoryDirection.READ &&
                                    it.taskBaseSourceKind == CodeTaskBaseSourceKind.ENTRY_X0
                            }, flow.complete, ledger, checkpoint::check) else null
                    evidence += CodeRoleEvidence(role, flow.observations, graph.nodes,
                        flow.complete, flow.frontiers, valueUse, piBlockedOnIssues = flow.piBlockedOnIssues, listDeleteWitness = listDeleteWitness, atomicFlagsWitness = atomicFlags?.witness)
                }
                checkpoint.check()
                val relation = CodeMemberRelationRecipes.evaluate(recipe, evidence, image.origin(),
                    query.textImageOffset())
                checkpoint.check()
                reportResults += relation
                if (relation.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE) partial = true
            }
            partial = partial || reportResults.any { it.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE }
            val report = CodeMemberRelationReport(image.origin(),
                query.textImageOffset(), if (partial) CodeRelationTerminal.PARTIAL
                else CodeRelationTerminal.COMPLETE, reportResults)
            checkpoint.check()
            result = ExtractionOutcome.Completed(report)
        } catch (stop: OperationStop) {
            result = ExtractionOutcome.Cancelled(stop.reason)
        } catch (failure: CodeImageProblem) {
            result = ExtractionOutcome.Rejected(RejectionStage.INPUT_ACQUISITION,
                ExtractionFailure(StableCode("input.invalid"), StableCode(failure.detail)))
        } catch (failure: AnalysisFailure) {
            result = ExtractionOutcome.Failed(failure.stage,
                ExtractionFailure(StableCode("code_member_relation.failed"), StableCode(failure.detail)))
        } catch (_: Exception) {
            result = ExtractionOutcome.Failed(FailureStage.RESOURCE,
                ExtractionFailure(StableCode("code_member_relation.failed"),
                    StableCode("code_member_relation.read_failed")))
        } finally {
            if (decoder != null) {
                val closed = try { decoder.close() } catch (_: RuntimeException) { null }
                if (closed !is CodeMemberDecoder.CloseResult.Closed)
                    result = ExtractionOutcome.Failed(FailureStage.CLEANUP,
                        ExtractionFailure(StableCode("code_member_relation.failed"),
                            StableCode("code_member_relation.decoder_cleanup")))
            }
        }
        return result
    }

    private data class BoundSymbol(val relative: Long, val imageOffset: Long,
        val evidence: List<CodeRelationSymbolEvidence>)
    private data class CommTarget(val name: String, val coordinate: Pair<Long, Long>,
        val embedded: Pair<Long, Long>?, val asserted: Pair<Long, Long>?)

    private fun analyzePiWaiters(origin: ResourceOrigin, query: CodeMemberRelationQuery,
        selectedWindows: List<CodeFunctionWindow>, prepared: PreparedCodeImage,
        reader: SourceReader, decoder: CodeMemberDecoder, ledger: CodeFixedBudgetLedger,
        checkpoint: OperationCheckpoint): CodeMemberRelationResult {
        val id = CodeMemberRelationId.PI_WAITERS
        val recipe = CodeMemberRelationRecipes.forId(id)!!
        val bindings = query.symbolBindings().filter { it.relationId() == id }
        val binding = bindings.singleOrNull { it.role() == "TARGET" }
        val callerBinding = bindings.singleOrNull { it.role() == "CALLER" }
        if (bindings.any { it.role() != "TARGET" && it.role() != "CALLER" } ||
            bindings.groupBy { it.role() }.any { it.value.size != 1 } || binding == null ||
            binding.symbolName() != "rb_erase" ||
            (binding.source() != SymbolSource.CALLER_ASSERTION && binding.source() != SymbolSource.PROVIDER_EVIDENCE) ||
            binding.source() == SymbolSource.CALLER_ASSERTION &&
                (!binding.sameImageAsserted() || query.sameImageAssertion().isNullOrBlank()) ||
            binding.source() == SymbolSource.PROVIDER_EVIDENCE &&
                (callerBinding?.source() != SymbolSource.PROVIDER_EVIDENCE || callerBinding.symbolName() != "rt_mutex_dequeue_pi"))
            return incomplete(id, "code_member_relation.pi_waiters_target_binding_invalid")
        val mapping = query.textImageOffset().toBits()
        val targetRelative = when (binding.addressCoordinate()) {
            SymbolAddressCoordinate.TEXT_RELATIVE -> binding.address().toBits()
            SymbolAddressCoordinate.IMAGE_OFFSET -> {
                if (java.lang.Long.compareUnsigned(binding.address().toBits(), mapping) < 0)
                    return incomplete(id,
                        "code_member_relation.pi_waiters_target_coordinate_invalid")
                binding.address().toBits() - mapping
            }
            SymbolAddressCoordinate.KERNEL_VIRTUAL -> return incomplete(id,
                "code_member_relation.pi_waiters_target_coordinate_invalid")
        }
        val targetImageOffset = mapping + targetRelative
        if (java.lang.Long.compareUnsigned(targetImageOffset, mapping) < 0)
            return incomplete(id, "code_member_relation.pi_waiters_target_coordinate_invalid")
        if (targetRelative == 0L || targetRelative and 3L != 0L ||
            targetImageOffset and 3L != 0L ||
            java.lang.Long.compareUnsigned(targetImageOffset, prepared.effectiveSize) >= 0)
            return incomplete(id, "code_member_relation.pi_waiters_target_coordinate_invalid")
        val windows = selectedWindows.filter { it.relationId() == id }
        if (windows.size != 1 || windows.single().symbolName() != "rt_mutex_dequeue_pi" ||
            windows.single().addressCoordinate() != SymbolAddressCoordinate.TEXT_RELATIVE)
            return incomplete(id, "code_member_relation.pi_waiters_caller_window_invalid")
        val window = resolveWindow("rt_mutex_dequeue_pi", windows.single(),
            prepared.effectiveSize, mapping)
            ?: return incomplete(id, "code_member_relation.pi_waiters_caller_window_invalid")
        if (callerBinding != null && (callerBinding.source() != SymbolSource.PROVIDER_EVIDENCE ||
                callerBinding.addressCoordinate() != SymbolAddressCoordinate.TEXT_RELATIVE ||
                callerBinding.address().toBits() != window.start))
            return incomplete(id, "code_member_relation.pi_waiters_caller_binding_invalid")
        val words = LinkedHashMap<Long, Int>()
        val calls = ArrayList<Long>()
        var pc = window.start
        while (java.lang.Long.compareUnsigned(pc, window.end) < 0) {
            checkpoint.check()
            if (!ledger.takeCensusWord()) return incomplete(id,
                "code_member_relation.pi_waiters_census_limit")
            val imageOffset = window.imageOffset + (pc - window.start)
            val word = reader.readFully(prepared.payloadOffset + imageOffset, 4).asReadOnlyBuffer()
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(0)
            words[pc] = word
            if (rawBlTarget(word, pc) == targetRelative) calls += pc
            pc += 4
        }
        if (calls.size != 1) return incomplete(id,
            if (calls.isEmpty()) "code_member_relation.pi_waiters_target_call_missing"
            else "code_member_relation.pi_waiters_target_call_ambiguous")
        val callPc = calls.single()
        val witness = CodeTaskDataflow.analyzeTargetCallIncomingState(window.start, window.end,
            window.imageOffset, window.start, callPc, ledger, checkpoint::check,
            CodeTaskBaseSourceKind.ENTRY_X0) { decodePc, imageOffset ->
            val word = words[decodePc] ?: throw AnalysisFailure(FailureStage.RESOURCE,
                "code_member_relation.pi_waiters_census_cache_miss")
            when (val step = decoder.decodeOne(word, decodePc, imageOffset)) {
                is CodeMemberDecoder.Step.Failed -> throw AnalysisFailure(
                    FailureStage.NATIVE_INTEGRITY,
                    "code_member_relation.decoder_${step.failure.name.lowercase()}")
                is CodeMemberDecoder.Step.Record -> step.record
            }
        }
        val typedTarget = witness.targetRecord?.decode()?.let {
            it as? CodeWordRecord.Decode.Recognized
        }?.instruction()?.operands()?.singleOrNull() as? Aarch64Instruction.PcTarget
        if (witness.targetRecord != null &&
            typedTarget?.address()?.toBits() != targetRelative)
            return incomplete(id, "code_member_relation.pi_waiters_typed_target_mismatch")
        fun evidence(role: CodeRelationSymbolEvidence.Role, name: String, relative: Long,
            imageOffset: Long, from: CodeSymbolBinding?) = CodeRelationSymbolEvidence(role, name,
            UInt64.fromBits(relative), UInt64.fromBits(imageOffset),
            if (from?.source() == SymbolSource.PROVIDER_EVIDENCE) SymbolSource.PROVIDER_EVIDENCE else SymbolSource.CALLER_ASSERTION,
            if (from?.source() == SymbolSource.PROVIDER_EVIDENCE) from.backing() else java.util.Optional.empty())
        val symbolEvidence = listOf(
            evidence(CodeRelationSymbolEvidence.Role.CALLER, "rt_mutex_dequeue_pi",
                window.start, window.imageOffset, callerBinding),
            evidence(CodeRelationSymbolEvidence.Role.TARGET, "rb_erase",
                targetRelative, targetImageOffset, binding),
        )
        val role = CodeRoleEvidence("rt_mutex_dequeue_pi", emptyList(), emptyMap(),
            witness.witnessed, emptyList(), piWaitersWitness = CodePiWaitersEvidence(witness,
                symbolEvidence, CodeSemanticConfidence.MEDIUM))
        return CodeMemberRelationRecipes.evaluate(recipe, listOf(role), origin,
            query.textImageOffset())
    }

    private fun analyzeComm(origin: ResourceOrigin, query: CodeMemberRelationQuery,
        selectedWindows: List<CodeFunctionWindow>, scan: SymbolScan?, prepared: PreparedCodeImage,
        reader: SourceReader, decoder: CodeMemberDecoder, ledger: CodeFixedBudgetLedger,
        checkpoint: OperationCheckpoint): CodeMemberRelationResult {
        val id = CodeMemberRelationId.COMM
        val recipe = CodeMemberRelationRecipes.forId(id)!!
        val bindings = query.symbolBindings().filter { it.relationId() == id }
        val supportedTargets = setOf("strscpy_pad", "strncpy")
        if (bindings.any { (it.role() != "TARGET" || it.symbolName() !in supportedTargets) &&
                (it.role() != "TEXT_ANCHOR" || it.symbolName() != "_text") &&
                (it.role() != "CALLER" || it.symbolName() != "bpf_get_current_comm" || it.source() != SymbolSource.PROVIDER_EVIDENCE) })
            return incomplete(id, "code_member_relation.comm_binding_role_invalid")
        if (bindings.groupBy { it.role() }.any { it.value.size > 1 })
            return incomplete(id, "code_member_relation.comm_binding_ambiguous")
        val targetBinding = bindings.singleOrNull { it.role() == "TARGET" }
        val callerBinding = bindings.singleOrNull { it.role() == "CALLER" }
        val targetNames = targetBinding?.let { setOf(it.symbolName()) } ?: supportedTargets
        val assertionText = query.sameImageAssertion()?.takeIf { it.isNotBlank() }
        if (bindings.any { it.source() == SymbolSource.CALLER_ASSERTION &&
                (!it.sameImageAsserted() || assertionText == null) })
            return incomplete(id, "code_member_relation.comm_same_image_assertion_required")

        val parserReady = scan?.state == SourceState.READY
        if (scan == null) return incomplete(id, "code_member_relation.comm_symbol_scan_missing")
        if (!parserReady && scan.state !in setOf(SourceState.SYMBOL_ABSENT,
                SourceState.FORMAT_UNSUPPORTED))
            return incomplete(id, "code_member_relation.comm_symbol_${scan.state.name.lowercase()}")

        fun uniqueEmbedded(name: String): SymbolEntry? {
            val named = scan.matches.filter { it.name == name }
            return named.singleOrNull()?.takeIf { it.category == SymbolCategory.FUNCTION }
        }
        if (parserReady) for (name in listOf("_text", "bpf_get_current_comm") + targetNames) {
            val named = scan.matches.filter { it.name == name }
            if (named.size > 1) return incomplete(id,
                "code_member_relation.comm_${name}_ambiguous")
            if (named.size == 1 && named.single().category != SymbolCategory.FUNCTION)
                return incomplete(id, "code_member_relation.comm_${name}_not_function")
        }
        val embeddedText = if (parserReady) uniqueEmbedded("_text") else null
        val textBinding = bindings.singleOrNull { it.role() == "TEXT_ANCHOR" }
        val textVirtual = embeddedText?.address ?: textBinding?.takeIf {
            it.addressCoordinate() == SymbolAddressCoordinate.KERNEL_VIRTUAL
        }?.address()?.toBits()
        val mapping = query.textImageOffset().toBits()

        fun coordinate(address: Long, coordinate: SymbolAddressCoordinate): Pair<Long, Long>? {
            val relative = when (coordinate) {
                SymbolAddressCoordinate.TEXT_RELATIVE -> address
                SymbolAddressCoordinate.IMAGE_OFFSET -> {
                    if (java.lang.Long.compareUnsigned(address, mapping) < 0) return null
                    address - mapping
                }
                SymbolAddressCoordinate.KERNEL_VIRTUAL -> {
                    val text = textVirtual ?: return null
                    if (java.lang.Long.compareUnsigned(address, text) < 0) return null
                    address - text
                }
            }
            val imageOffset = mapping + relative
            if (java.lang.Long.compareUnsigned(imageOffset, mapping) < 0 ||
                java.lang.Long.compareUnsigned(imageOffset, prepared.effectiveSize) >= 0)
                return null
            return relative to imageOffset
        }
        fun evidence(role: CodeRelationSymbolEvidence.Role, name: String, relative: Long,
            imageOffset: Long, source: SymbolSource,
            backing: java.util.Optional<SupportingFact<FactValue.AddressValue>> = java.util.Optional.empty()) =
            CodeRelationSymbolEvidence(role, name, UInt64.fromBits(relative), UInt64.fromBits(imageOffset), source, backing)
        val embeddedTextCoordinate = embeddedText?.let {
            coordinate(it.address, SymbolAddressCoordinate.KERNEL_VIRTUAL)
        }
        val assertedTextCoordinate = textBinding?.let {
            coordinate(it.address().toBits(), it.addressCoordinate())
        }
        if (embeddedText != null && embeddedTextCoordinate == null)
            return incomplete(id, "code_member_relation.comm_embedded_text_coordinate_invalid")
        if (textBinding != null && (assertedTextCoordinate == null ||
                assertedTextCoordinate.first and 3L != 0L ||
                assertedTextCoordinate.second and 3L != 0L))
            return incomplete(id, "code_member_relation.comm_text_binding_coordinate_invalid")
        if (textBinding?.source() == SymbolSource.EMBEDDED_KALLSYMS &&
            (embeddedTextCoordinate == null || assertedTextCoordinate != embeddedTextCoordinate))
            return incomplete(id, "code_member_relation.comm_false_embedded_source")
        if (embeddedTextCoordinate != null && assertedTextCoordinate != null &&
            embeddedTextCoordinate != assertedTextCoordinate)
            return incomplete(id, "code_member_relation.comm_text_anchor_conflict")

        val explicit = selectedWindows.filter { it.relationId() == id }
        if (explicit.size > 1 || explicit.singleOrNull()?.symbolName() != null &&
            explicit.single().symbolName() != "bpf_get_current_comm")
            return incomplete(id, "code_member_relation.comm_caller_window_ambiguous")
        val embeddedCaller = if (parserReady) uniqueEmbedded("bpf_get_current_comm") else null
        val embeddedTargets = if (parserReady) targetNames.associateWith { uniqueEmbedded(it) }
            .filterValues { it != null }.mapValues { it.value!! } else emptyMap()
        val callerCoordinate = embeddedCaller?.let {
            coordinate(it.address, SymbolAddressCoordinate.KERNEL_VIRTUAL)
        }
        val targetCoordinates = embeddedTargets.mapValues { (_, symbol) ->
            coordinate(symbol.address, SymbolAddressCoordinate.KERNEL_VIRTUAL)
        }
        if (embeddedCaller != null && callerCoordinate == null)
            return incomplete(id, "code_member_relation.comm_embedded_caller_coordinate_invalid")
        if (targetCoordinates.values.any { it == null })
            return incomplete(id, "code_member_relation.comm_embedded_target_coordinate_invalid")
        val window = if (explicit.isNotEmpty()) resolveWindow("bpf_get_current_comm",
            explicit.single(), prepared.effectiveSize, mapping, textVirtual) else
            defaultRoleWindows(recipe, scan.index, prepared.effectiveSize, mapping)
                .singleOrNull()?.window
        if (window == null) return incomplete(id,
            "code_member_relation.comm_caller_window_unresolved")
        if (callerCoordinate != null && callerCoordinate.first != window.start)
            return incomplete(id, "code_member_relation.comm_caller_address_conflict")
        if (callerBinding != null && (callerBinding.addressCoordinate() != SymbolAddressCoordinate.TEXT_RELATIVE ||
                callerBinding.address().toBits() != window.start))
            return incomplete(id, "code_member_relation.comm_caller_binding_coordinate_invalid")
        if (explicit.isNotEmpty() && callerCoordinate == null && assertionText == null && callerBinding == null)
            return incomplete(id, "code_member_relation.comm_same_image_assertion_required")
        if (scan.index != null) {
            val callerVirtual = embeddedCaller?.address ?: try {
                Math.addExact(scan.index.textAddress, window.start)
            } catch (_: ArithmeticException) { return incomplete(id,
                "code_member_relation.comm_caller_address_overflow") }
            val next = nextFunctionAddress(scan.functionAddresses, callerVirtual)
            if (next != null) {
                val endRelative = next - scan.index.textAddress
                if (java.lang.Long.compareUnsigned(window.end, endRelative) > 0)
                    return incomplete(id, "code_member_relation.comm_caller_window_crosses_function")
            }
        }

        val targetName = targetBinding?.symbolName()
        val assertedTarget = targetBinding?.let {
            coordinate(it.address().toBits(), it.addressCoordinate())
        }
        if (targetBinding != null && (assertedTarget == null || assertedTarget.first == 0L ||
                assertedTarget.first and 3L != 0L || assertedTarget.second and 3L != 0L))
            return incomplete(id, "code_member_relation.comm_target_binding_coordinate_invalid")
        if (targetBinding?.source() == SymbolSource.EMBEDDED_KALLSYMS &&
            (targetCoordinates[targetName] == null || assertedTarget != targetCoordinates[targetName]))
            return incomplete(id, "code_member_relation.comm_false_embedded_source")
        if (targetName != null && targetCoordinates[targetName] != null && assertedTarget != null &&
            targetCoordinates[targetName] != assertedTarget)
            return incomplete(id, "code_member_relation.comm_target_address_conflict")
        val targetCandidates = if (targetName != null) {
            val embedded = targetCoordinates[targetName]
            val selected = embedded ?: assertedTarget ?: return incomplete(id,
                "code_member_relation.comm_target_unresolved")
            listOf(CommTarget(targetName, selected, embedded, assertedTarget))
        } else targetCoordinates.mapNotNull { (name, value) ->
            value?.let { CommTarget(name, it, it, null) }
        }
        if (targetCandidates.any { it.coordinate.first == 0L ||
                it.coordinate.first and 3L != 0L } || window.start == 0L ||
                window.start and 3L != 0L)
            return incomplete(id, "code_member_relation.comm_symbol_address_invalid")

        val symbolEvidence = ArrayList<CodeRelationSymbolEvidence>()
        val callerImageOffset = mapping + window.start
        if (callerCoordinate != null) symbolEvidence += evidence(
            CodeRelationSymbolEvidence.Role.CALLER, "bpf_get_current_comm", window.start,
            callerImageOffset, SymbolSource.EMBEDDED_KALLSYMS)
        else if (callerBinding == null) symbolEvidence += evidence(CodeRelationSymbolEvidence.Role.CALLER,
            "bpf_get_current_comm", window.start, callerImageOffset, SymbolSource.CALLER_ASSERTION)
        if (callerBinding != null) symbolEvidence += evidence(CodeRelationSymbolEvidence.Role.CALLER,
            "bpf_get_current_comm", window.start, callerImageOffset, SymbolSource.PROVIDER_EVIDENCE, callerBinding.backing())
        if (embeddedTextCoordinate != null) symbolEvidence += evidence(
            CodeRelationSymbolEvidence.Role.TEXT_ANCHOR, "_text",
            embeddedTextCoordinate.first, embeddedTextCoordinate.second,
            SymbolSource.EMBEDDED_KALLSYMS)
        if (assertedTextCoordinate != null && textBinding?.source() == SymbolSource.CALLER_ASSERTION)
            symbolEvidence += evidence(CodeRelationSymbolEvidence.Role.TEXT_ANCHOR, "_text",
                assertedTextCoordinate.first, assertedTextCoordinate.second,
                SymbolSource.CALLER_ASSERTION)

        val byteLength = window.end - window.start
        if (byteLength <= 0 || byteLength and 3L != 0L)
            return incomplete(id, "code_member_relation.comm_caller_window_invalid")
        val wordCount = byteLength / 4L
        if (wordCount > Int.MAX_VALUE.toLong())
            return incomplete(id, "code_member_relation.comm_census_limit")
        val words = LinkedHashMap<Long, Int>(wordCount.toInt())
        val targetCalls = ArrayList<Pair<CommTarget, Long>>(2)
        var pc = window.start
        while (java.lang.Long.compareUnsigned(pc, window.end) < 0) {
            checkpoint.check()
            if (!ledger.takeCensusWord()) return incomplete(id,
                "code_member_relation.comm_census_limit")
            val imageOffset = window.imageOffset + (pc - window.start)
            val word = reader.readFully(prepared.payloadOffset + imageOffset, 4).asReadOnlyBuffer()
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(0)
            words[pc] = word
            rawBlTarget(word, pc)?.let { rawTarget ->
                targetCandidates.filter { it.coordinate.first == rawTarget }
                    .forEach { targetCalls += it to pc }
            }
            pc += 4
        }
        if (targetCalls.size != 1) return incomplete(id,
            if (targetCalls.isEmpty() && targetCandidates.isEmpty())
                "code_member_relation.comm_target_unresolved"
            else if (targetCalls.isEmpty()) "code_member_relation.comm_target_call_missing"
            else "code_member_relation.comm_target_call_ambiguous")
        val (target, callPc) = targetCalls.single()
        if (target.embedded != null) symbolEvidence += evidence(
            CodeRelationSymbolEvidence.Role.TARGET, target.name,
            target.coordinate.first, target.coordinate.second, SymbolSource.EMBEDDED_KALLSYMS)
        if (target.asserted != null && targetBinding?.source() == SymbolSource.CALLER_ASSERTION)
            symbolEvidence += evidence(CodeRelationSymbolEvidence.Role.TARGET, target.name,
                target.coordinate.first, target.coordinate.second, SymbolSource.CALLER_ASSERTION)
        if (target.asserted != null && targetBinding?.source() == SymbolSource.PROVIDER_EVIDENCE)
            symbolEvidence += evidence(CodeRelationSymbolEvidence.Role.TARGET, target.name,
                target.coordinate.first, target.coordinate.second, SymbolSource.PROVIDER_EVIDENCE, targetBinding.backing())
        val witness = CodeTaskDataflow.analyzeTargetCallIncomingState(window.start, window.end,
            window.imageOffset, window.start, callPc, ledger, checkpoint::check) { decodePc, imageOffset ->
            val word = words[decodePc] ?: throw AnalysisFailure(FailureStage.RESOURCE,
                "code_member_relation.comm_census_cache_miss")
            when (val step = decoder.decodeOne(word, decodePc, imageOffset)) {
                is CodeMemberDecoder.Step.Failed -> throw AnalysisFailure(
                    FailureStage.NATIVE_INTEGRITY,
                    "code_member_relation.decoder_${step.failure.name.lowercase()}")
                is CodeMemberDecoder.Step.Record -> step.record
            }
        }
        val typedCall = witness.targetRecord
        val typedTarget = typedCall?.decode()?.let { it as? CodeWordRecord.Decode.Recognized }
            ?.instruction()?.operands()?.singleOrNull() as? Aarch64Instruction.PcTarget
        if (typedCall != null && (typedCall.textRelativePc().toBits() != callPc ||
            typedTarget?.address()?.toBits() != target.coordinate.first))
            return incomplete(id, "code_member_relation.comm_typed_target_mismatch")
        val confidence = if (callerCoordinate != null && target.embedded != null)
            CodeSemanticConfidence.HIGH else CodeSemanticConfidence.MEDIUM
        val role = CodeRoleEvidence("bpf_get_current_comm", emptyList(), emptyMap(),
            witness.witnessed, emptyList(), commWitness = CodeCommEvidence(witness,
                symbolEvidence, confidence, target.name))
        return CodeMemberRelationRecipes.evaluate(recipe, listOf(role), origin,
            query.textImageOffset())
    }

    private fun rawBlTarget(word: Int, pc: Long): Long? {
        val bits = Integer.toUnsignedLong(word)
        if (bits and 0xfc000000L != 0x94000000L) return null
        var immediate = bits and 0x03ffffffL
        if (immediate and 0x02000000L != 0L) immediate -= 0x04000000L
        return try { Math.addExact(pc, Math.multiplyExact(immediate, 4L)) }
        catch (_: ArithmeticException) { null }
    }

    private fun analyzePackedFamily(origin: ResourceOrigin, query: CodeMemberRelationQuery,
        selectedWindows: List<CodeFunctionWindow>, symbolIndex: SymbolIndex?,
        prepared: PreparedCodeImage, reader: SourceReader, decoder: CodeMemberDecoder,
        ledger: CodeFixedBudgetLedger, checkpoint: OperationCheckpoint):
        Map<CodeMemberRelationId, CodeMemberRelationResult> {
        val requested = listOf(CodeMemberRelationId.PID, CodeMemberRelationId.TGID)
            .filter { it in query.relationIds() }
        val results = LinkedHashMap<CodeMemberRelationId, CodeMemberRelationResult>()
        val qualified = LinkedHashMap<CodeMemberRelationId, Window>()
        for (id in requested) {
            checkpoint.check()
            if (query.symbolBindings().any { it.relationId() == id }) {
                results[id] = incomplete(id, SYMBOL_BINDING_PENDING)
                continue
            }
            val recipe = CodeMemberRelationRecipes.forId(id)!!
            val windows = if (selectedWindows.isEmpty()) defaultRoleWindows(recipe, symbolIndex,
                prepared.effectiveSize, query.textImageOffset().toBits()) else
                explicitRoleWindows(recipe, selectedWindows, prepared.effectiveSize,
                    query.textImageOffset().toBits(), symbolIndex?.textAddress)
            if (windows.size != 1) {
                results[id] = incomplete(id, "code_member_relation.function_role_unresolved")
                continue
            }
            qualified[id] = windows.single().window
        }
        if (qualified.size == 2) {
            val windows = qualified.values.toList()
            if (!sameCanonicalWindow(windows[0], windows[1])) {
                for (id in qualified.keys) results[id] = incomplete(id, PAIRED_WINDOW_CONFLICT)
                return requested.associateWith { results.getValue(it) }
            }
        }
        val window = qualified.values.firstOrNull()
            ?: return requested.associateWith { results.getValue(it) }
        val graph = CodeControlFlow.buildFixedPoint(window.start, window.end,
            window.imageOffset, ledger, checkpoint::check) { pc, imageOffset ->
            checkpoint.check()
            val at = prepared.payloadOffset + imageOffset
            val word = reader.readFully(at, 4).asReadOnlyBuffer()
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(0)
            when (val step = decoder.decodeOne(word, pc, imageOffset)) {
                is CodeMemberDecoder.Step.Failed -> throw AnalysisFailure(
                    FailureStage.NATIVE_INTEGRITY,
                    "code_member_relation.decoder_${step.failure.name.lowercase()}")
                is CodeMemberDecoder.Step.Record -> step.record
            }
        }
        val packed = CodeValueUseShadow.analyzePackedWitness(graph, window.start, ledger,
            checkpoint::check)
        for (id in qualified.keys) {
            val recipe = CodeMemberRelationRecipes.forId(id)!!
            val evidence = CodeRoleEvidence("bpf_get_current_pid_tgid",
                packed.sourceObservations, graph.nodes, packed.taskFlowComplete,
                graph.frontiers, packedWitness = packed)
            results[id] = CodeMemberRelationRecipes.evaluate(recipe, listOf(evidence), origin,
                query.textImageOffset())
        }
        return requested.associateWith { results.getValue(it) }
    }

    private fun sameCanonicalWindow(left: Window, right: Window): Boolean =
        left.name == right.name && left.start == right.start && left.end == right.end &&
            left.imageOffset == right.imageOffset

    private fun readSymbolIndex(image: Arm64Image, prepared: PreparedCodeImage,
        reader: SourceReader, checkpoint: OperationCheckpoint): SymbolScan {
        val embedded = EmbeddedImage(reader, prepared.effectiveSize,
            image.declaredImageSize().toBits(), image.endianness(), prepared.format, image.origin().steps())
        val requiredNames = CodeMemberRelationId.entries.flatMap { id ->
            CodeMemberRelationRecipes.forId(id)?.roles?.flatMap { it.symbolNames }.orEmpty()
        }.toSet() + setOf("_text", "strscpy_pad", "strncpy")
        val matches = ArrayList<SymbolEntry>()
        val functionAddresses = ArrayList<Long>()
        val parsed = EmbeddedKallsymsParser.walkPrepared(image, embedded, SourceKind.ARM64_IMAGE, checkpoint, accept = { entry ->
            if (entry.name in requiredNames) matches += entry
            if (entry.category == SymbolCategory.FUNCTION && entry.address != 0L) {
                if (functionAddresses.size >= 1_000_000) throw IllegalStateException("symbol index limit")
                functionAddresses += entry.address
            }
        })
        if (parsed.state != SourceState.READY) return SymbolScan(parsed.state, parsed.reason,
            matches.toList(), LongArray(0), null)
        val sorted = functionAddresses.distinct().sortedWith { left, right ->
            java.lang.Long.compareUnsigned(left, right)
        }.toLongArray()
        val textMatches = matches.filter { it.name == "_text" && it.category == SymbolCategory.FUNCTION }
        val index = if (textMatches.size == 1)
            SymbolIndex(textMatches.single().address, matches.toList(), sorted) else null
        return SymbolScan(parsed.state, parsed.reason, matches.toList(), sorted, index)
    }

    private fun defaultRoleWindows(recipe: CodeMemberRecipe, index: SymbolIndex?, imageSize: Long,
        mapping: Long): List<RoleWindow> {
        if (index == null || java.lang.Long.compareUnsigned(index.textAddress, 0L) < 0) return emptyList()
        val result = ArrayList<RoleWindow>(recipe.roles.size)
        for (role in recipe.roles) {
            val entries = index.functions.filter { it.name in role.symbolNames &&
                it.category == SymbolCategory.FUNCTION }
            if (entries.size != 1) return emptyList()
            val entry = entries.single()
            if (java.lang.Long.compareUnsigned(entry.address, index.textAddress) < 0) return emptyList()
            val start = entry.address - index.textAddress
            val next = nextFunctionAddress(index.functionAddresses, entry.address)
            if (recipe.id in setOf(CodeMemberRelationId.PRIO, CodeMemberRelationId.PID,
                    CodeMemberRelationId.TGID, CodeMemberRelationId.COMM) && next == null)
                return emptyList()
            val relativeEnd = if (next == null) {
                if (java.lang.Long.compareUnsigned(mapping, imageSize) >= 0) return emptyList()
                imageSize - mapping
            } else {
                if (java.lang.Long.compareUnsigned(next, index.textAddress) < 0) return emptyList()
                next - index.textAddress
            }
            if (java.lang.Long.compareUnsigned(start, relativeEnd) >= 0) return emptyList()
            val declaredWindow = CodeFunctionWindow(recipe.id, entry.name,
                UInt64.fromBits(start), UInt64.fromBits(relativeEnd), SymbolAddressCoordinate.TEXT_RELATIVE)
            val resolved = resolveWindow(role.role, declaredWindow, imageSize, mapping)
                ?: return emptyList()
            result += RoleWindow(role.role, resolved)
        }
        return result
    }

    private fun nextFunctionAddress(sorted: LongArray, address: Long): Long? {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (java.lang.Long.compareUnsigned(sorted[mid], address) <= 0) low = mid + 1
            else high = mid
        }
        return sorted.getOrNull(low)
    }

    private fun explicitRoleWindows(recipe: CodeMemberRecipe, requested: List<CodeFunctionWindow>,
        imageSize: Long, mapping: Long, textAddress: Long?): List<RoleWindow> {
        val relevant = requested.filter { it.relationId() == recipe.id }
        val result = ArrayList<RoleWindow>(recipe.roles.size)
        for (role in recipe.roles) {
            val matches = relevant.filter { it.symbolName() in role.symbolNames }
            if (matches.size != 1) return emptyList()
            val resolved = resolveWindow(role.role, matches.single(), imageSize, mapping, textAddress)
                ?: return emptyList()
            result += RoleWindow(role.role, resolved)
        }
        return result
    }

    internal fun resolveWindow(role: String, window: CodeFunctionWindow,
        imageSize: Long, mapping: Long, textAddress: Long? = null): Window? {
        val start = window.startAddress().toBits()
        val end = window.endAddressExclusive().toBits()
        val relativeStart: Long
        val relativeEnd: Long
        when (window.addressCoordinate()) {
            SymbolAddressCoordinate.TEXT_RELATIVE -> { relativeStart = start; relativeEnd = end }
            SymbolAddressCoordinate.IMAGE_OFFSET -> {
                relativeStart = start - mapping
                relativeEnd = end - mapping
                if (java.lang.Long.compareUnsigned(start, mapping) < 0 ||
                    java.lang.Long.compareUnsigned(end, mapping) < 0) return null
            }
            SymbolAddressCoordinate.KERNEL_VIRTUAL -> {
                val text = textAddress ?: return null
                if (java.lang.Long.compareUnsigned(start, text) < 0 ||
                    java.lang.Long.compareUnsigned(end, text) < 0) return null
                relativeStart = start - text
                relativeEnd = end - text
            }
        }
        val imageStart = mapping + relativeStart
        val imageEnd = mapping + relativeEnd
        if (java.lang.Long.compareUnsigned(imageStart, mapping) < 0 ||
            java.lang.Long.compareUnsigned(imageEnd, mapping) < 0 ||
            java.lang.Long.compareUnsigned(imageEnd, imageSize) > 0 ||
            relativeEnd <= relativeStart) return null
        return Window(role, window.symbolName(), relativeStart, relativeEnd, imageStart)
    }

    private fun incomplete(id: CodeMemberRelationId, detail: String) = incomplete(id,
        if (id != CodeMemberRelationId.COMM) StableCode("code_member_relation.incomplete")
        else when {
            detail.contains("binding") || detail.contains("assertion") ||
                detail.contains("false_embedded") || detail.contains("conflict") ->
                COMM_BINDING_INVALID
            detail.contains("census") || detail.contains("target_call") ||
                detail.contains("typed_target") -> COMM_CALL_SITE_INCOMPLETE
            else -> COMM_SYMBOL_UNRESOLVED
        }, detail)

    private fun incomplete(id: CodeMemberRelationId, code: StableCode, detail: String = code.value()) =
        CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE, emptyList(),
            listOf(CodeRelationDiagnostic(code, detail, null, null, null)), false)

}
