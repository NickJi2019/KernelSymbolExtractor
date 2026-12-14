package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.api.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolEntry

/** Owns one synchronous decoder and all provisional relation evidence for one query. */
internal object CodeMemberRelationCoordinator {
    internal data class Window(val role: String, val name: String, val start: Long,
        val end: Long, val imageOffset: Long)
    private data class SymbolIndex(val textAddress: Long, val functions: List<SymbolEntry>,
        val functionAddresses: LongArray)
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
            val symbolIndex = if ((selectedWindows.isEmpty() && needsSymbols) ||
                selectedWindows.any { it.addressCoordinate() == SymbolAddressCoordinate.KERNEL_VIRTUAL })
                readSymbolIndex(image, prepared, reader, checkpoint) else null
            selectedWindows.forEach { window ->
                if (resolveWindow("caller_window", window, prepared.effectiveSize,
                        query.textImageOffset().toBits(), symbolIndex?.textAddress) == null)
                    return ExtractionOutcome.Rejected(RejectionStage.INPUT_ACQUISITION,
                        ExtractionFailure(StableCode("input.invalid"),
                            StableCode("code_member_relation.window_out_of_range")))
            }
            val openResult = try { factory.open() } catch (_: RuntimeException) {
                throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY, "code_member_relation.decoder_open")
            }
            if (openResult is CodeMemberDecoder.OpenResult.Failed)
                throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY,
                    "code_member_relation.decoder_${openResult.failure.name.lowercase()}")
            decoder = (openResult as CodeMemberDecoder.OpenResult.Ready).decoder
            var partial = false
            for (id in query.relationIds().sortedBy { it.ordinal }) {
                checkpoint.check()
                val recipe = CodeMemberRelationRecipes.forId(id)
                if (recipe == null) {
                    reportResults += incomplete(id, "code_member_relation.recipe_not_implemented")
                    partial = true
                    continue
                }
                if (query.symbolBindings().isNotEmpty()) {
                    reportResults += incomplete(id, "code_member_relation.symbol_binding_pending")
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
                val accesses = ArrayList<Pair<String, CodeMemberAccess>>()
                val flowIssues = ArrayList<Pair<String, CodeControlFlowIssue>>()
                var complete = true
                for ((role, window) in roleWindows) {
                    checkpoint.check()
                    val graph = CodeControlFlow.build(window.start, window.end, window.imageOffset,
                        readWord = { pc ->
                            checkpoint.check()
                            val imageOffset = window.imageOffset + (pc - window.start)
                            val at = prepared.payloadOffset + imageOffset
                            reader.readFully(at, 4).asReadOnlyBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                .getInt(0)
                        }, decode = { word, pc, imageOffset -> decoder!!.decodeOne(word, pc, imageOffset) })
                    graph.decoderFailure?.let { failure ->
                        throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY,
                            "code_member_relation.decoder_${failure.name.lowercase()}")
                    }
                    graph.issues.forEach { flowIssues += role to it }
                    val flow = CodeTaskDataflow.analyze(graph, window.start)
                    if (!graph.complete || !flow.complete) complete = false
                    flow.issues.forEach { issue -> flowIssues += role to CodeControlFlowIssue(
                        issue.node.pc, issue.node.word, issue.reason) }
                    accesses += flow.accesses.map { role to it }
                }
                if (!complete) {
                    reportResults += incompleteWithIssues(id, flowIssues,
                        "code_member_relation.cfg_or_dataflow_incomplete")
                    partial = true
                } else {
                    val commitLoads = accesses.filter { (role, access) ->
                        role == "commit_creds" && CodeMemberRelationRecipes.satisfies(recipe, role, access) &&
                            recognized(access.node).mnemonic() == Aarch64Instruction.Mnemonic.LDR
                    }
                    val commitStores = accesses.filter { (role, access) ->
                        role == "commit_creds" && CodeMemberRelationRecipes.satisfies(recipe, role, access) &&
                            recognized(access.node).mnemonic() == Aarch64Instruction.Mnemonic.STLR
                    }
                    val prepareLoads = accesses.filter { (role, access) ->
                        role == "prepare_creds" && CodeMemberRelationRecipes.satisfies(recipe, role, access)
                    }
                    val offsets = commitLoads.map { it.second.displacement }.toSet()
                        .intersect(commitStores.map { it.second.displacement }.toSet())
                        .intersect(prepareLoads.map { it.second.displacement }.toSet())
                    val hasTaskOrigins = commitLoads.isNotEmpty() && commitStores.isNotEmpty() &&
                        prepareLoads.isNotEmpty()
                    if (!hasTaskOrigins) {
                        reportResults += incomplete(id, "code_member_relation.required_site_missing")
                        partial = true
                    } else if (offsets.isEmpty()) {
                        reportResults += CodeMemberRelationResult(id, CodeRelationStatus.NO_MATCH,
                            emptyList(), emptyList(), false)
                    } else {
                        val candidates = offsets.sorted().map { offset ->
                            val sites = (commitLoads + commitStores + prepareLoads)
                                .filter { it.second.displacement == offset }
                                .map { it.first to it.second }
                            candidate(offset, sites, image.origin())
                        }
                        val status = when (candidates.size) {
                            1 -> CodeRelationStatus.MATCH
                            else -> CodeRelationStatus.AMBIGUOUS
                        }
                        reportResults += CodeMemberRelationResult(id, status, candidates,
                            emptyList(), status == CodeRelationStatus.MATCH)
                    }
                }
            }
            partial = partial || reportResults.any { it.status() == CodeRelationStatus.INSUFFICIENT_EVIDENCE }
            result = ExtractionOutcome.Completed(CodeMemberRelationReport(image.origin(),
                query.textImageOffset(), if (partial) CodeRelationTerminal.PARTIAL
                else CodeRelationTerminal.COMPLETE, reportResults))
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

    private fun readSymbolIndex(image: Arm64Image, prepared: PreparedCodeImage,
        reader: SourceReader, checkpoint: OperationCheckpoint): SymbolIndex? {
        val embedded = EmbeddedImage(reader, prepared.effectiveSize,
            image.declaredImageSize().toBits(), image.endianness(), prepared.format, image.origin().steps())
        val requiredNames = CodeMemberRelationRecipes.forId(CodeMemberRelationId.CRED)
            ?.roles?.flatMap { it.symbolNames }?.toSet().orEmpty() + "_text"
        val matches = ArrayList<SymbolEntry>()
        val functionAddresses = ArrayList<Long>()
        val parsed = EmbeddedKallsymsParser.walk(embedded, SourceKind.ARM64_IMAGE, checkpoint) { entry ->
            if (entry.name in requiredNames) matches += entry
            if (entry.category == SymbolCategory.FUNCTION && entry.address != 0L) {
                if (functionAddresses.size >= 1_000_000) throw IllegalStateException("symbol index limit")
                functionAddresses += entry.address
            }
        }
        if (parsed.state != SourceState.READY) return null
        val sorted = functionAddresses.distinct().sortedWith { left, right ->
            java.lang.Long.compareUnsigned(left, right)
        }.toLongArray()
        val textMatches = matches.filter { it.name == "_text" && it.category == SymbolCategory.FUNCTION }
        if (textMatches.size != 1) return null
        return SymbolIndex(textMatches.single().address, matches, sorted)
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

    private fun recognized(node: CodeInstructionNode): Aarch64Instruction =
        (node.instruction as? CodeInstruction.Recognized)?.value
            ?: throw IllegalStateException("non-recognized instruction in dataflow evidence")

    private fun candidate(offset: Long, sites: List<Pair<String, CodeMemberAccess>>,
        origin: ResourceOrigin): CodeMemberRelationCandidate {
        val involved = sites.map { (role, access) ->
            val nodes = (access.producerNodes + access.node).distinctBy { it.pc }.sortedBy { it.pc }
            val chain = nodes.map(::recognized)
            CodeAccessObservation(origin, role, role,
                UInt64.fromBits(access.node.pc), UInt64.fromBits(access.node.imageOffset),
                nodes.map { it.word }, chain,
                "SP_EL0@${access.taskBaseOrigin.pc.toString(16)}",
                access.displacement, access.widthBytes, when (access.direction) {
                    AccessDirection.READ -> CodeAccessObservation.Direction.READ
                    AccessDirection.WRITE -> CodeAccessObservation.Direction.WRITE
                    AccessDirection.READ_WRITE -> CodeAccessObservation.Direction.READ_WRITE
                }, recognized(access.node).mnemonic().name)
        }
        return CodeMemberRelationCandidate("cred", UInt64.fromBits(offset),
            CodeAccessShape.MEMBER_ADDRESS,
            CodeNumericProof(true, true, true, true,
                listOf("commit_creds.load", "commit_creds.release_publish", "prepare_creds.load")),
            CodeSemanticConfidence.HIGH,
            CodeRelationVerification.CODE_INFERRED, involved)
    }

    private fun incomplete(id: CodeMemberRelationId, detail: String) = CodeMemberRelationResult(id,
        CodeRelationStatus.INSUFFICIENT_EVIDENCE, emptyList(), listOf(CodeRelationDiagnostic(
            StableCode("code_member_relation.incomplete"), detail, null, null, null)), false)

    private fun incompleteWithIssues(id: CodeMemberRelationId,
        issues: List<Pair<String, CodeControlFlowIssue>>, fallback: String): CodeMemberRelationResult {
        val diagnostics = issues.take(16).map { (role, issue) ->
            CodeRelationDiagnostic(StableCode("code_member_relation.incomplete"),
                "$role:${issue.reason}", role, issue.pc?.let(UInt64::fromBits), issue.word)
        }.ifEmpty { listOf(CodeRelationDiagnostic(StableCode("code_member_relation.incomplete"),
            fallback, null, null, null)) }
        return CodeMemberRelationResult(id, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
            emptyList(), diagnostics, false)
    }

}
