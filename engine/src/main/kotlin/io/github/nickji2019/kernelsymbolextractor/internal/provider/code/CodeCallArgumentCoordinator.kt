package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentCandidate
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentDiagnostic
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentEffect
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentGrade
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentRegister
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSite
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSiteState
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentTerminal
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.nio.ByteOrder

/** Caller-bounded local argument analysis. This does not infer CFG reachability. */
internal object CodeCallArgumentCoordinator {
    private data class Window(val start: Long, val end: Long, val imageStart: Long)
    private data class AnalysisFailure(val stage: FailureStage, val reason: String) : RuntimeException()

    fun analyze(image: Arm64Image, query: CodeCallArgumentQuery, factory: Aarch64Decoder.Factory,
        borrow: PreparedResourcesAccess.CallBorrow): ExtractionOutcome<CodeCallArgumentReport> {
        val checkpoint = OperationCheckpoint()
        var decoder: Aarch64Decoder? = null
        var result: ExtractionOutcome<CodeCallArgumentReport> = failed(FailureStage.COORDINATION, "analysis_failed")
        try {
            checkpoint.check()
            val prepared = CodeImageAccess.prepare(image)
            val mapping = query.textImageOffset().toBits()
            if (mapping < 0L || java.lang.Long.compareUnsigned(mapping, prepared.effectiveSize) > 0)
                return rejected("mapping_out_of_range")
            val available = prepared.effectiveSize - mapping
            val symbols = query.symbolBindings().associateBy { it.role() }
            val text = symbols["TEXT"] ?: return rejected("text_binding")
            val caller = symbols["CALLER"] ?: return rejected("caller_binding")
            val target = symbols["TARGET"] ?: return rejected("target_binding")
            if (text.role() != "TEXT" || text.symbolName() != "_text" ||
                text.addressCoordinate() != SymbolAddressCoordinate.KERNEL_VIRTUAL ||
                caller.role() != "CALLER" || caller.symbolName() != query.callerSymbol() ||
                target.role() != "TARGET" || target.symbolName() != query.targetSymbol() ||
                listOf(text, caller, target).any { !it.sameImageAsserted() } ||
                query.sameImageAssertion().isBlank()) return rejected("same_image_assertion")
            if (query.callerSymbol() == query.targetSymbol() || query.callerSymbol() == "_text" ||
                query.targetSymbol() == "_text" || query.symbolBindings().any {
                    (it.address().toBits() and 3L) != 0L
                } || query.symbolBindings().groupBy { it.symbolName() }.values.any { it.size != 1 })
                return rejected("symbol_conflict_or_alignment")
            val textVa = text.address().toBits()
            val callerRelative = coordinate(caller.address().toBits(), caller.addressCoordinate(), textVa, mapping)
                ?: return rejected("caller_mapping")
            val targetRelative = coordinate(target.address().toBits(), target.addressCoordinate(), textVa, mapping)
                ?: return rejected("target_mapping")
            val windowModel = query.functionWindows().singleOrNull { it.symbolName() == query.callerSymbol() }
                ?: return rejected("caller_window")
            val start = coordinate(windowModel.startAddress().toBits(), windowModel.addressCoordinate(), textVa, mapping)
                ?: return rejected("window_mapping")
            val end = coordinate(windowModel.endAddressExclusive().toBits(), windowModel.addressCoordinate(), textVa, mapping)
                ?: return rejected("window_mapping")
            if ((start and 3L) != 0L || (end and 3L) != 0L ||
                java.lang.Long.compareUnsigned(start, end) >= 0 || start < 0L || end < 0L ||
                java.lang.Long.compareUnsigned(end, available) > 0)
                return rejected("window_out_of_range")
            if (callerRelative != start || targetRelative < 0L ||
                java.lang.Long.compareUnsigned(targetRelative, available) >= 0)
                return rejected("symbol_out_of_range")
            val reader = SourceReader.fromPrepared(borrow, image, checkpoint)
            val open = try { factory.open() } catch (_: RuntimeException) {
                throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY, "decoder_open")
            }
            if (open is Aarch64Decoder.OpenResult.Failed)
                throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY, "decoder_${open.failure().name.lowercase()}")
            decoder = (open as Aarch64Decoder.OpenResult.Ready).decoder()
            val decoded = HashMap<Long, Aarch64Decoder.Instruction>()
            var censusComplete = true
            var cursor = start
            while (java.lang.Long.compareUnsigned(cursor, end) < 0) {
                checkpoint.check()
                val offset = mapping + cursor
                val bytes = reader.readPreparedResource(prepared.payloadOffset + offset, 4)
                val word = bytes.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN).getInt(0)
                val step = decoder.decodeOne(word, cursor)
                checkpoint.check()
                when (step) {
                    is Aarch64Decoder.Step.Failed -> throw AnalysisFailure(FailureStage.NATIVE_INTEGRITY,
                        "decoder_${step.failure().name.lowercase()}")
                    is Aarch64Decoder.Step.Undecoded -> censusComplete = false
                    is Aarch64Decoder.Step.Decoded -> {
                        val insn = step.instruction()
                        decoded[cursor] = insn
                        if (insn.mnemonic() == Aarch64Decoder.Mnemonic.OTHER) censusComplete = false
                    }
                }
                cursor += 4L
            }
            val sites = ArrayList<CodeCallArgumentSite>()
            for ((pc, insn) in decoded.toSortedMap(java.lang.Long::compareUnsigned)) {
                checkpoint.check()
                if (insn.mnemonic() != Aarch64Decoder.Mnemonic.BL) continue
                val branchTarget = insn.operands().filterIsInstance<Aarch64Decoder.PcTarget>().singleOrNull()?.addressBits()
                    ?: continue
                if (branchTarget != targetRelative) continue
                val (candidate, frontier) = trace(decoded, start, pc, query.argumentRegister())
                val candidates = candidate?.let { listOf(it) } ?: emptyList()
                val frontiers = listOfNotNull(frontier?.let { CodeCallArgumentDiagnostic(it, UInt64.fromBits(pc), it) })
                sites += CodeCallArgumentSite(query.callerSymbol(), query.targetSymbol(), UInt64.fromBits(pc),
                    UInt64.fromBits(branchTarget), query.argumentRegister(), CodeCallArgumentSiteState.UNRESOLVED,
                    candidates, frontiers + CodeCallArgumentDiagnostic("all_paths_unproved", UInt64.fromBits(pc), "local-only proof"))
            }
            val terminal = if (censusComplete) CodeCallArgumentTerminal.COMPLETE else CodeCallArgumentTerminal.PARTIAL
            val diagnostics = if (censusComplete) emptyList() else listOf(
                CodeCallArgumentDiagnostic("site_census_incomplete", null, "unknown instruction effects in caller window"))
            result = ExtractionOutcome.Completed(CodeCallArgumentReport(image.origin(), UInt64.fromBits(mapping),
                if (sites.isEmpty() && censusComplete) CodeCallArgumentTerminal.COMPLETE else CodeCallArgumentTerminal.PARTIAL,
                sites, diagnostics))
        } catch (stop: OperationStop) {
            result = ExtractionOutcome.Cancelled(stop.reason)
        } catch (failure: CodeImageProblem) {
            result = ExtractionOutcome.Rejected(RejectionStage.INPUT_ACQUISITION,
                ExtractionFailure(StableCode("input.invalid"), StableCode(failure.detail)))
        } catch (failure: AnalysisFailure) {
            result = failed(failure.stage, failure.reason)
        } catch (_: OutOfMemoryError) {
            result = failed(FailureStage.RESOURCE, "resource.allocation_failed")
        } catch (_: Exception) {
            result = if (Thread.currentThread().isInterrupted) ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
                else failed(FailureStage.RESOURCE, "read_failed")
        } finally {
            decoder?.let { d ->
                val close = try { d.close() } catch (_: RuntimeException) { null }
                    catch (_: OutOfMemoryError) { null }
                if (close !is Aarch64Decoder.CloseResult.Closed) result = failed(FailureStage.CLEANUP, "decoder_cleanup")
            }
        }
        return result
    }

    private fun coordinate(value: Long, kind: SymbolAddressCoordinate, text: Long, mapping: Long): Long? = when (kind) {
        SymbolAddressCoordinate.KERNEL_VIRTUAL -> if (java.lang.Long.compareUnsigned(value, text) < 0) null else value - text
        SymbolAddressCoordinate.TEXT_RELATIVE -> value
        SymbolAddressCoordinate.IMAGE_OFFSET -> if (java.lang.Long.compareUnsigned(value, mapping) < 0) null else value - mapping
    }

    private fun trace(decoded: Map<Long, Aarch64Decoder.Instruction>, start: Long, callPc: Long,
        requested: CodeCallArgumentRegister): Pair<CodeCallArgumentCandidate?, String?> {
        var reg = when (requested) {
            CodeCallArgumentRegister.X0 -> 0
            CodeCallArgumentRegister.X1 -> 1
            CodeCallArgumentRegister.X2 -> 2
            CodeCallArgumentRegister.X3 -> 3
            CodeCallArgumentRegister.X4 -> 4
            CodeCallArgumentRegister.X5 -> 5
            CodeCallArgumentRegister.X6 -> 6
            CodeCallArgumentRegister.X7 -> 7
        }
        var knownMask = 0L
        var value = 0L
        val producers = ArrayList<UInt64>()
        val effects = ArrayList<CodeCallArgumentEffect>()
        var pc = callPc - 4L
        while (java.lang.Long.compareUnsigned(pc, start) >= 0) {
            val insn = decoded[pc] ?: return null to "decode_gap"
            if (insn.mnemonic() == Aarch64Decoder.Mnemonic.OTHER) return null to "unknown_instruction_effect"
            if (insn.mnemonic() == Aarch64Decoder.Mnemonic.BRK) return null to "control_flow_frontier"
            if (insn.mnemonic() in setOf(Aarch64Decoder.Mnemonic.PACIASP,
                    Aarch64Decoder.Mnemonic.AUTIASP, Aarch64Decoder.Mnemonic.PRFM,
                    Aarch64Decoder.Mnemonic.LDXR, Aarch64Decoder.Mnemonic.STXR,
                    Aarch64Decoder.Mnemonic.DMB, Aarch64Decoder.Mnemonic.LDP,
                    Aarch64Decoder.Mnemonic.BICS, Aarch64Decoder.Mnemonic.ORR,
                    Aarch64Decoder.Mnemonic.STLXR))
                return null to "unknown_instruction_effect"
            if (insn.operands().filterIsInstance<Aarch64Decoder.Memory>().any { memory ->
                    memory.writeback() && (memory.base().number() == reg || memory.index()?.number() == reg)
                }) return null to "writeback_alias_unmodeled"
            if (insn.mnemonic() in setOf(Aarch64Decoder.Mnemonic.BL, Aarch64Decoder.Mnemonic.BLR,
                    Aarch64Decoder.Mnemonic.B, Aarch64Decoder.Mnemonic.B_COND, Aarch64Decoder.Mnemonic.CBZ,
                    Aarch64Decoder.Mnemonic.CBNZ, Aarch64Decoder.Mnemonic.TBZ, Aarch64Decoder.Mnemonic.TBNZ,
                    Aarch64Decoder.Mnemonic.BR, Aarch64Decoder.Mnemonic.RET)) return null to "control_flow_frontier"
            val operands = insn.operands()
            val dest = operands.firstOrNull() as? Aarch64Decoder.Register
            val written = dest?.number() == reg
            if (written && dest?.role() != Aarch64Decoder.Role.GENERAL) return null to "zero_or_stack_register"
            if (written) {
                val widthMask = if (dest.width() == Aarch64Decoder.Width.W32) 0xffffffffL else -1L
                when (insn.mnemonic()) {
                    Aarch64Decoder.Mnemonic.MOVZ, Aarch64Decoder.Mnemonic.MOVN, Aarch64Decoder.Mnemonic.MOVK -> {
                        val imm = operands.getOrNull(1) as? Aarch64Decoder.MoveWideImmediate
                            ?: return null to "move_wide_detail_missing"
                        if (imm.shift() >= if (dest.width() == Aarch64Decoder.Width.W32) 32 else 64)
                            return null to "move_wide_lane_invalid"
                        val laneMask = 0xffffL shl imm.shift()
                        val instructionValue = when (insn.mnemonic()) {
                            Aarch64Decoder.Mnemonic.MOVZ -> (imm.imm16().toLong() shl imm.shift()) and widthMask
                            Aarch64Decoder.Mnemonic.MOVN -> widthMask xor ((imm.imm16().toLong() shl imm.shift()) and laneMask)
                            Aarch64Decoder.Mnemonic.MOVK -> (imm.imm16().toLong() shl imm.shift()) and laneMask
                            else -> 0L
                        }
                        val upperZeroMask = if (dest.width() == Aarch64Decoder.Width.W32) -0x100000000L else 0L
                        val writeMask = if (insn.mnemonic() == Aarch64Decoder.Mnemonic.MOVK)
                            laneMask or upperZeroMask else -1L
                        val unresolved = writeMask and knownMask.inv()
                        value = (value and unresolved.inv()) or (instructionValue and unresolved)
                        knownMask = knownMask or writeMask
                        producers.add(UInt64.fromBits(pc)); effects.add(CodeCallArgumentEffect.valueOf(insn.mnemonic().name))
                    }
                    Aarch64Decoder.Mnemonic.MOV -> {
                        val src = operands.getOrNull(1) as? Aarch64Decoder.Register ?: return null to "move_source_unknown"
                        if (src.role() != Aarch64Decoder.Role.GENERAL || src.width() != dest.width() ||
                            src.shift().kind() != Aarch64Decoder.ShiftKind.NONE || src.shift().amount() != 0 ||
                            src.extend().kind() != Aarch64Decoder.ExtendKind.NONE || src.extend().amount() != 0 ||
                            dest.shift().kind() != Aarch64Decoder.ShiftKind.NONE || dest.shift().amount() != 0 ||
                            dest.extend().kind() != Aarch64Decoder.ExtendKind.NONE || dest.extend().amount() != 0)
                            return null to "move_alias_unknown"
                        val sourceReg = src.number()
                        var found = false
                        var scan = pc - 4L
                        while (java.lang.Long.compareUnsigned(scan, start) >= 0) {
                            val prev = decoded[scan] ?: break
                            if ((prev.operands().firstOrNull() as? Aarch64Decoder.Register)?.number() == sourceReg) { found = true; break }
                            scan -= 4L
                        }
                        if (!found) return null to "move_source_unproven"
                        reg = sourceReg
                        producers.add(UInt64.fromBits(pc))
                        effects.add(CodeCallArgumentEffect.MOV_REGISTER)
                        if (dest.width() == Aarch64Decoder.Width.W32)
                            knownMask = knownMask or -0x100000000L
                    }
                    Aarch64Decoder.Mnemonic.ADD, Aarch64Decoder.Mnemonic.SUB -> return null to "arithmetic_effect_unmodeled"
                    else -> return null to "unknown_write_effect"
                }
                if (knownMask == -1L) {
                    return CodeCallArgumentCandidate(UInt64.fromBits(value), CodeCallArgumentGrade.SITE_LOCAL_CONSTANT,
                        producers.sortedWith { a, b -> a.compareTo(b) }, effects.asReversed()) to null
                }
            }
            pc -= 4L
        }
        return null to "constant_definition_not_found"
    }

    private fun rejected(reason: String): ExtractionOutcome<CodeCallArgumentReport> =
        ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode("code_call_argument.$reason")))
    private fun failed(stage: FailureStage, reason: String): ExtractionOutcome<CodeCallArgumentReport> =
        ExtractionOutcome.Failed(stage, ExtractionFailure(StableCode("code_call_argument.failed"),
            StableCode("code_call_argument.$reason")))
}
