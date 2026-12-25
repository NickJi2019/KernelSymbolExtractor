package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Immutable terminal result for one requested relation. Every usable result carries the query's
 * {@code textImageOffset} in {@code textImageOffsetEvidence}; the model checks that all public
 * observation, instruction-chain, and symbol-evidence coordinates share that unsigned,
 * non-wrapping mapping. The five-argument constructor is retained for nonusable results and is
 * rejected for {@code usable=true} because it has no mapping anchor.
 * Passing these public coordinate and relation-specific raw or typed checks validates only the
 * supplied immutable DTO. A manually constructed usable result does not thereby prove that its
 * encoded words were read from an Image or that its CFG or value chain is complete; those claims
 * require the library's bounded production analysis.
 *
 * @param id requested relation identity
 * @param status terminal status for this relation
 * @param candidates immutable candidate evidence
 * @param diagnostics immutable typed diagnostics
 * @param usable whether the sole matching candidate passed all public gates
 * @param textImageOffsetEvidence query mapping anchor, required exactly when usable
 */
public record CodeMemberRelationResult(CodeMemberRelationId id, CodeRelationStatus status,
        List<CodeMemberRelationCandidate> candidates, List<CodeRelationDiagnostic> diagnostics,
        boolean usable, Optional<UInt64> textImageOffsetEvidence) {
    public CodeMemberRelationResult(CodeMemberRelationId id, CodeRelationStatus status,
            List<CodeMemberRelationCandidate> candidates,
            List<CodeRelationDiagnostic> diagnostics, boolean usable) {
        this(id, status, candidates, diagnostics, usable, Optional.empty());
    }

    public CodeMemberRelationResult {
        ModelSupport.require(id, "id");
        ModelSupport.require(status, "status");
        candidates = ModelSupport.copyList(candidates, "candidates");
        diagnostics = ModelSupport.copyList(diagnostics, "diagnostics");
        ModelSupport.require(textImageOffsetEvidence, "textImageOffsetEvidence");
        if (!usable && textImageOffsetEvidence.isPresent())
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "textImageOffsetEvidence");
        if (usable) {
            if (status != CodeRelationStatus.MATCH || candidates.size() != 1)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelation");
            CodeMemberRelationCandidate candidate = candidates.get(0);
            if (textImageOffsetEvidence.isEmpty()
                    || !validVisibleCoordinates(candidate, textImageOffsetEvidence.get()))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelationTextImageOffsetEvidence");
            CodeNumericProof proof = candidate.numericProof();
            if (!proof.taskBaseProven() || !proof.displacementConsistent() ||
                    !proof.rangeComplete() || !proof.cfgComplete() ||
                    proof.corroboratingSites().isEmpty() || candidate.observations().isEmpty())
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelationProof");
            if (id != CodeMemberRelationId.COMM && id != CodeMemberRelationId.PI_WAITERS
                    && proof.scope() != CodeNumericProof.ProofScope.BOUNDED_FUNCTION)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableRelationProofScope");
            if (id == CodeMemberRelationId.PI_BLOCKED_ON && !validPiBlockedOnCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usablePiBlockedOnRelationProof");
            if (id == CodeMemberRelationId.REAL_CRED && !validRealCredCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usableRealCredRelationProof");
            if (id == CodeMemberRelationId.PI_TOP_TASK && !validPiTopTaskCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usablePiTopTaskRelationProof");
            if (id == CodeMemberRelationId.SCHED_TASK_GROUP && !validSchedTaskGroupCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usableSchedTaskGroupRelationProof");
            if (id == CodeMemberRelationId.PI_LOCK && !validPiLockCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usablePiLockRelationProof");
            if (id == CodeMemberRelationId.NORMAL_PRIO && !validNormalPrioCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usableNormalPrioRelationProof");
            if (id == CodeMemberRelationId.ATOMIC_FLAGS && !validAtomicFlagsCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usableAtomicFlagsRelationProof");
            if (id == CodeMemberRelationId.TASKS && !validTasksCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "usableTasksRelationProof");
            if (id == CodeMemberRelationId.PRIO && !validPrioCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usablePrioRelationProof");
            if (id == CodeMemberRelationId.SECCOMP
                    && (textImageOffsetEvidence.isEmpty()
                        || !validSeccompCandidate(candidate, textImageOffsetEvidence.get())))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableSeccompRelationProof");
            if ((id == CodeMemberRelationId.PID || id == CodeMemberRelationId.TGID)
                    && !validPackedTaskIdCandidate(id, candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usablePackedTaskIdRelationProof");
            if (id == CodeMemberRelationId.COMM && !validCommCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usableCommRelationProof");
            if (id == CodeMemberRelationId.PI_WAITERS && !validPiWaitersCandidate(candidate))
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "usablePiWaitersRelationProof");
        }
    }

    private static boolean validVisibleCoordinates(CodeMemberRelationCandidate candidate,
            UInt64 textImageOffsetEvidence) {
        long anchor = textImageOffsetEvidence.toBits();
        for (CodeAccessObservation observation : candidate.observations()) {
            Long mappedObservation = mappedInstructionStart(
                    anchor, observation.textRelativePc().toBits());
            if (mappedObservation == null
                    || mappedObservation.longValue() != observation.imageOffset().toBits())
                return false;
            for (Aarch64Instruction instruction : observation.instructionChain())
                if (mappedInstructionStart(anchor, instruction.pc().toBits()) == null)
                    return false;
        }
        for (CodeRelationSymbolEvidence evidence : candidate.symbolEvidence()) {
            Long mapped = mappedCoordinate(anchor, evidence.textRelativePc().toBits());
            if (mapped == null || mapped.longValue() != evidence.imageOffset().toBits())
                return false;
        }
        return true;
    }

    private static Long mappedCoordinate(long anchor, long textRelativePc) {
        long mapped = anchor + textRelativePc;
        return Long.compareUnsigned(mapped, anchor) < 0 ? null : mapped;
    }

    private static boolean validPiBlockedOnCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("pi_blocked_on")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || !candidate.symbolEvidence().isEmpty()
                || candidate.observations().size() != 1
                || !candidate.numericProof().corroboratingSites().equals(List.of(
                    "task_blocks_on_rt_mutex.entry_x2_task",
                    "task_blocks_on_rt_mutex.entry_x1_waiter",
                    "task_blocks_on_rt_mutex.store_pi_blocked_on"))) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (!access.functionName().equals("task_blocks_on_rt_mutex")
                || !access.siteRole().equals("task_blocks_on_rt_mutex")
                || !access.accessRole().equals(
                    "task_blocks_on_rt_mutex.store_waiter_to_task_pi_blocked_on")
                || access.direction() != CodeAccessObservation.Direction.WRITE
                || access.accessWidthBytes() != 8
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || access.encodedWordsLe().size() != 1
                || access.instructionChain().size() != 1) return false;
        Aarch64Instruction instruction = access.instructionChain().get(0);
        if (instruction.mnemonic() != Aarch64Instruction.Mnemonic.STR
                || !instruction.pc().equals(access.textRelativePc())
                || instruction.operands().size() != 2
                || !(instruction.operands().get(0) instanceof Aarch64Instruction.Register waiter)
                || !(instruction.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                || !plainX64General(waiter) || waiter.number() != 1
                || !plainX64General(memory.base()) || memory.base().number() != 2
                || memory.index().isPresent()
                || memory.displacement() != candidate.byteOffset().toBits()
                || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || memory.writeback()) return false;
        long word = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        if ((word & 0xffc00000L) != 0xf9000000L
                || (word & 0x1fL) != 1L
                || ((word >>> 5) & 0x1fL) != 2L
                || (((word >>> 10) & 0xfffL) * 8L) != candidate.byteOffset().toBits())
            return false;
        String prefix = "ENTRY_X2@";
        if (!access.taskBaseOrigin().startsWith(prefix)) return false;
        try {
            long entry = Long.parseUnsignedLong(access.taskBaseOrigin().substring(prefix.length()), 16);
            return Long.compareUnsigned(entry, access.textRelativePc().toBits()) <= 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private static boolean validRealCredCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("real_cred")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 1
                || !candidate.numericProof().corroboratingSites().equals(List.of(
                    "get_task_cred.add_real_cred", "get_task_cred.ldar_real_cred",
                    "get_task_cred.return_real_cred"))) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.READ
                || access.accessWidthBytes() != 8
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("get_task_cred")
                || !access.siteRole().equals("get_task_cred")
                || !access.accessRole().equals("task_real_cred.returned_objective_credential")
                || access.instructionChain().size() != 4
                || access.encodedWordsLe().size() != 4) return false;
        List<Aarch64Instruction> chain = access.instructionChain();
        Aarch64Instruction add = chain.get(0);
        if (!access.taskBaseOrigin().equals("ENTRY_X0@" + Long.toUnsignedString(add.pc().toBits(), 16))) return false;
        Aarch64Instruction load = chain.get(1);
        Aarch64Instruction move = chain.get(2);
        Aarch64Instruction ret = chain.get(3);
        if (add.mnemonic() != Aarch64Instruction.Mnemonic.ADD
                || load.mnemonic() != Aarch64Instruction.Mnemonic.LDAR
                || move.mnemonic() != Aarch64Instruction.Mnemonic.MOV
                || ret.mnemonic() != Aarch64Instruction.Mnemonic.RET
                || !load.pc().equals(access.textRelativePc())) return false;
        for (int index = 1; index < chain.size(); index++)
            if (Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        if (add.operands().size() != 3 || load.operands().size() != 2
                || move.operands().size() != 2 || ret.operands().size() != 1
                || !(add.operands().get(0) instanceof Aarch64Instruction.Register address)
                || !(add.operands().get(1) instanceof Aarch64Instruction.Register task)
                || !(add.operands().get(2) instanceof Aarch64Instruction.Immediate displacement)
                || !plainX64General(address) || !plainX64General(task) || task.number() != 0
                || displacement.value() != candidate.byteOffset().toBits()
                || !(load.operands().get(0) instanceof Aarch64Instruction.Register loaded)
                || !(load.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                || !plainX64General(loaded) || !plainX64General(memory.base())
                || memory.base().number() != address.number() || memory.index().isPresent()
                || memory.displacement() != 0 || memory.writeback()
                || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || !(move.operands().get(0) instanceof Aarch64Instruction.Register returned)
                || !(move.operands().get(1) instanceof Aarch64Instruction.Register moveSource)
                || !plainX64General(returned) || returned.number() != 0
                || !plainX64General(moveSource) || moveSource.number() != loaded.number()
                || !(ret.operands().get(0) instanceof Aarch64Instruction.Register link)
                || !plainX64General(link) || link.number() != 30) return false;
        long addWord = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        long loadWord = Integer.toUnsignedLong(access.encodedWordsLe().get(1));
        long moveWord = Integer.toUnsignedLong(access.encodedWordsLe().get(2));
        long retWord = Integer.toUnsignedLong(access.encodedWordsLe().get(3));
        return (addWord & 0xffc00000L) == 0x91000000L
                && (addWord & 0x1fL) == address.number()
                && ((addWord >>> 5) & 0x1fL) == task.number()
                && ((addWord >>> 10) & 0xfffL) == displacement.value()
                && (loadWord & 0xfffffc00L) == 0xc8dffc00L
                && (loadWord & 0x1fL) == loaded.number()
                && ((loadWord >>> 5) & 0x1fL) == memory.base().number()
                && (moveWord & 0xffe0ffe0L) == 0xaa0003e0L
                && (moveWord & 0x1fL) == returned.number()
                && ((moveWord >>> 16) & 0x1fL) == moveSource.number()
                && retWord == 0xd65f03c0L;
    }

    private static boolean validPiWaitersCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("pi_waiters")
                || candidate.accessShape() != CodeAccessShape.MEMBER_ADDRESS
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.semanticConfidence() == CodeSemanticConfidence.LOW
                || candidate.numericProof().scope()
                    != CodeNumericProof.ProofScope.TARGET_CALL_PREFIX
                || !candidate.numericProof().corroboratingSites().equals(List.of(
                    "rt_mutex_dequeue_pi.entry_x0",
                    "rt_mutex_dequeue_pi.add_pi_waiters",
                    "rt_mutex_dequeue_pi.call_rb_erase"))
                || candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (!access.functionName().equals("rt_mutex_dequeue_pi")
                || !access.siteRole().equals("rt_mutex_dequeue_pi")
                || !access.accessRole().equals(
                    "rt_mutex_dequeue_pi.rb_erase.x1_pi_waiters_address")
                || access.direction() != CodeAccessObservation.Direction.ADDRESS
                || access.accessWidthBytes() != 0
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || access.instructionChain().size() != 2
                || access.encodedWordsLe().size() != 2) return false;
        Aarch64Instruction add = access.instructionChain().get(0);
        Aarch64Instruction call = access.instructionChain().get(1);
        if (add.mnemonic() != Aarch64Instruction.Mnemonic.ADD
                || call.mnemonic() != Aarch64Instruction.Mnemonic.BL
                || !add.pc().equals(access.textRelativePc())
                || Long.compareUnsigned(add.pc().toBits(), call.pc().toBits()) >= 0
                || add.operands().size() != 3 || call.operands().size() != 1
                || !(add.operands().get(0) instanceof Aarch64Instruction.Register destination)
                || !(add.operands().get(1) instanceof Aarch64Instruction.Register source)
                || !(add.operands().get(2) instanceof Aarch64Instruction.Immediate immediate)
                || !plainX64General(destination) || destination.number() != 1
                || !plainX64General(source) || source.number() != 0
                || immediate.value() != candidate.byteOffset().toBits()
                || !(call.operands().get(0) instanceof Aarch64Instruction.PcTarget target))
            return false;
        long rawAdd = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        if ((rawAdd & 0xffc00000L) != 0x91000000L
                || (rawAdd & 0x1fL) != 1L
                || ((rawAdd >>> 5) & 0x1fL) != 0L) return false;
        long rawImmediate = (rawAdd >>> 10) & 0xfffL;
        if (rawImmediate != candidate.byteOffset().toBits()) return false;
        List<CodeRelationSymbolEvidence> callers = candidate.symbolEvidence().stream()
                .filter(e -> e.role() == CodeRelationSymbolEvidence.Role.CALLER)
                .collect(Collectors.toList());
        List<CodeRelationSymbolEvidence> targets = candidate.symbolEvidence().stream()
                .filter(e -> e.role() == CodeRelationSymbolEvidence.Role.TARGET)
                .collect(Collectors.toList());
        if (candidate.symbolEvidence().size() != 2 || callers.size() != 1 || targets.size() != 1
                || !callers.get(0).symbolName().equals("rt_mutex_dequeue_pi")
                || !targets.get(0).symbolName().equals("rb_erase")
                || (callers.get(0).source() != SymbolSource.CALLER_ASSERTION
                    && callers.get(0).source() != SymbolSource.PROVIDER_EVIDENCE)
                || (targets.get(0).source() != SymbolSource.CALLER_ASSERTION
                    && targets.get(0).source() != SymbolSource.PROVIDER_EVIDENCE)
                || !targets.get(0).textRelativePc().equals(target.address())) return false;
        long callerPc = callers.get(0).textRelativePc().toBits();
        if (!access.taskBaseOrigin().equals("ENTRY_X0@" +
                    Long.toUnsignedString(callerPc, 16))
                || Long.compareUnsigned(callerPc, add.pc().toBits()) > 0
                || Long.compareUnsigned(add.pc().toBits(), call.pc().toBits()) >= 0) return false;
        long callerImageOffset = callers.get(0).imageOffset().toBits();
        if (Long.compareUnsigned(callerImageOffset, callerPc) < 0) return false;
        long mapping = callerImageOffset - callerPc;
        if (!matchesUnsignedMapping(mapping, access.textRelativePc().toBits(),
                    access.imageOffset().toBits())
                || !matchesUnsignedMapping(mapping, targets.get(0).textRelativePc().toBits(),
                    targets.get(0).imageOffset().toBits())) return false;
        long rawCall = Integer.toUnsignedLong(access.encodedWordsLe().get(1));
        if ((rawCall & 0xfc000000L) != 0x94000000L) return false;
        long branchImmediate = rawCall & 0x03ffffffL;
        if ((branchImmediate & 0x02000000L) != 0L) branchImmediate -= 0x04000000L;
        try {
            long delta = Math.multiplyExact(branchImmediate, 4L);
            long callPc = call.pc().toBits();
            long sum = callPc + delta;
            if ((delta >= 0 && Long.compareUnsigned(sum, callPc) < 0)
                    || (delta < 0 && Long.compareUnsigned(sum, callPc) > 0)) return false;
            return sum == target.address().toBits();
        } catch (ArithmeticException failure) {
            return false;
        }
    }

    private static boolean matchesUnsignedMapping(long mapping, long textRelativePc,
            long imageOffset) {
        long sum = mapping + textRelativePc;
        return Long.compareUnsigned(sum, mapping) >= 0 && sum == imageOffset;
    }

    private static boolean validCommCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("comm")
                || candidate.accessShape() != CodeAccessShape.MEMBER_ADDRESS
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.numericProof().scope()
                    != CodeNumericProof.ProofScope.TARGET_CALL_PREFIX
                || candidate.semanticConfidence() == CodeSemanticConfidence.LOW
                || candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.ADDRESS
                || access.accessWidthBytes() != 0
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("bpf_get_current_comm")
                || !access.siteRole().equals("bpf_get_current_comm")
                || access.instructionChain().size() < 3
                || access.instructionChain().size() > 4
                || access.encodedWordsLe().size() != access.instructionChain().size()) return false;
        List<Aarch64Instruction> chain = access.instructionChain();
        boolean viaMove = chain.size() == 4;
        Aarch64Instruction mrs = chain.get(0);
        Aarch64Instruction add = chain.get(1);
        Aarch64Instruction move = viaMove ? chain.get(2) : null;
        Aarch64Instruction call = chain.get(chain.size() - 1);
        if (mrs.mnemonic() != Aarch64Instruction.Mnemonic.MRS
                || add.mnemonic() != Aarch64Instruction.Mnemonic.ADD
                || (viaMove && move.mnemonic() != Aarch64Instruction.Mnemonic.MOV)
                || call.mnemonic() != Aarch64Instruction.Mnemonic.BL
                || !add.pc().equals(access.textRelativePc())) return false;
        for (int index = 1; index < chain.size(); index++)
            if (Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        if (mrs.operands().size() != 2 || add.operands().size() != 3
                || (viaMove && move.operands().size() != 2) || call.operands().size() != 1
                || !(mrs.operands().get(0) instanceof Aarch64Instruction.Register task)
                || !plainX64General(task)
                || !(mrs.operands().get(1) instanceof Aarch64Instruction.SystemRegister system)
                || system.name() != Aarch64Instruction.SystemRegisterName.SP_EL0
                || !(add.operands().get(0) instanceof Aarch64Instruction.Register addDestination)
                || !(add.operands().get(1) instanceof Aarch64Instruction.Register addSource)
                || !(add.operands().get(2) instanceof Aarch64Instruction.Immediate displacement)
                || !plainX64General(addDestination) || !plainX64General(addSource)
                || addSource.number() != task.number()
                || (viaMove ? addDestination.number() != task.number()
                    : addDestination.number() != 1)
                || displacement.value() != candidate.byteOffset().toBits()
                || !(call.operands().get(0) instanceof Aarch64Instruction.PcTarget target)
                || !access.taskBaseOrigin().equals("SP_EL0@" +
                    Long.toUnsignedString(mrs.pc().toBits(), 16))) return false;
        if (viaMove && (!(move.operands().get(0) instanceof Aarch64Instruction.Register x1)
                || x1.number() != 1 || !plainX64General(x1)
                || !(move.operands().get(1) instanceof Aarch64Instruction.Register moveSource)
                || moveSource.number() != addDestination.number()
                || !plainX64General(moveSource))) return false;
        if (!validUnshiftedAddSubtractImmediate(access.encodedWordsLe().get(1),
                0x91000000L, addDestination.number(), addSource.number(),
                displacement.value())) return false;
        List<CodeRelationSymbolEvidence> callers = candidate.symbolEvidence().stream()
                .filter(e -> e.role() == CodeRelationSymbolEvidence.Role.CALLER)
                .collect(Collectors.toList());
        List<CodeRelationSymbolEvidence> targets = candidate.symbolEvidence().stream()
                .filter(e -> e.role() == CodeRelationSymbolEvidence.Role.TARGET)
                .collect(Collectors.toList());
        if (callers.isEmpty() || targets.isEmpty()
                || callers.stream().anyMatch(e -> !e.symbolName().equals("bpf_get_current_comm"))
                || targets.stream().anyMatch(e -> !e.symbolName().equals("strscpy_pad")
                    && !e.symbolName().equals("strncpy"))
                || candidate.symbolEvidence().stream().anyMatch(e ->
                    e.role() == CodeRelationSymbolEvidence.Role.TEXT_ANCHOR
                        && !e.symbolName().equals("_text"))
                || callers.stream().map(CodeRelationSymbolEvidence::textRelativePc).distinct().count() != 1
                || targets.stream().map(CodeRelationSymbolEvidence::symbolName).distinct().count() != 1
                || targets.stream().map(CodeRelationSymbolEvidence::textRelativePc).distinct().count() != 1
                || !targets.get(0).textRelativePc().equals(target.address())) return false;
        String targetName = targets.get(0).symbolName();
        if (!access.accessRole().equals(
                "bpf_get_current_comm." + targetName + ".x1_address")) return false;
        boolean embeddedCaller = callers.stream().anyMatch(e ->
                e.source() == SymbolSource.EMBEDDED_KALLSYMS);
        boolean embeddedTarget = targets.stream().anyMatch(e ->
                e.source() == SymbolSource.EMBEDDED_KALLSYMS);
        if ((embeddedCaller && embeddedTarget)
                != (candidate.semanticConfidence() == CodeSemanticConfidence.HIGH)) return false;
        long mapping = callers.get(0).imageOffset().toBits()
                - callers.get(0).textRelativePc().toBits();
        if (candidate.symbolEvidence().stream().anyMatch(e ->
                e.imageOffset().toBits() - e.textRelativePc().toBits() != mapping)) return false;
        long expectedAccessOffset = mapping + access.textRelativePc().toBits();
        if (Long.compareUnsigned(expectedAccessOffset, mapping) < 0
                || expectedAccessOffset != access.imageOffset().toBits()) return false;
        long rawCall = Integer.toUnsignedLong(
                access.encodedWordsLe().get(access.encodedWordsLe().size() - 1));
        if ((rawCall & 0xfc000000L) != 0x94000000L) return false;
        long immediate = rawCall & 0x03ffffffL;
        if ((immediate & 0x02000000L) != 0L) immediate -= 0x04000000L;
        long rawTarget;
        try {
            rawTarget = Math.addExact(call.pc().toBits(), Math.multiplyExact(immediate, 4L));
        } catch (ArithmeticException failure) {
            return false;
        }
        if (rawTarget != target.address().toBits()) return false;
        boolean hasMoveSite = candidate.numericProof().corroboratingSites()
                .contains("bpf_get_current_comm.mov_x1");
        String callSite = "bpf_get_current_comm.call_" + targetName;
        List<String> expectedSites = viaMove
                ? List.of("bpf_get_current_comm.mrs_sp_el0",
                    "bpf_get_current_comm.add_comm", "bpf_get_current_comm.mov_x1", callSite)
                : List.of("bpf_get_current_comm.mrs_sp_el0",
                    "bpf_get_current_comm.add_comm", callSite);
        return hasMoveSite == viaMove
                && candidate.numericProof().corroboratingSites().equals(expectedSites);
    }

    private static boolean plainX64General(Aarch64Instruction.Register register) {
        return register.number() >= 0 && register.number() <= 30
                && register.width() == Aarch64Instruction.Width.X64
                && register.role() == Aarch64Instruction.Role.GENERAL
                && register.shift().kind() == Aarch64Instruction.ShiftKind.NONE
                && register.shift().amount() == 0
                && register.extend().kind() == Aarch64Instruction.ExtendKind.NONE
                && register.extend().amount() == 0;
    }

    private static boolean validPackedTaskIdCandidate(CodeMemberRelationId id,
            CodeMemberRelationCandidate candidate) {
        String ownRole = id == CodeMemberRelationId.PID
                ? "task_pid.packed_unshifted_signed"
                : "task_tgid.packed_shifted_zero_extended";
        String peerRole = id == CodeMemberRelationId.PID
                ? "task_tgid.packed_shifted_zero_extended"
                : "task_pid.packed_unshifted_signed";
        String label = id == CodeMemberRelationId.PID ? "pid" : "tgid";
        if (!candidate.memberLabel().equals(label)
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 2) return false;
        CodeAccessObservation own = candidate.observations().get(0);
        CodeAccessObservation peer = candidate.observations().get(1);
        if (!validPackedRead(own, ownRole) || !validPackedRead(peer, peerRole)
                || own.effectiveDisplacement() != candidate.byteOffset().toBits()
                || own.textRelativePc().equals(peer.textRelativePc())
                || own.imageOffset().equals(peer.imageOffset())
                || !own.resourceOrigin().equals(peer.resourceOrigin())
                || !own.functionName().equals(peer.functionName())
                || !own.siteRole().equals(peer.siteRole())
                || !own.taskBaseOrigin().equals(peer.taskBaseOrigin())
                || !own.instructionChain().equals(peer.instructionChain())
                || !own.encodedWordsLe().equals(peer.encodedWordsLe())) return false;
        List<Aarch64Instruction> chain = own.instructionChain();
        if (chain.size() != own.encodedWordsLe().size()) return false;
        boolean mondrian = chain.size() == 11;
        Aarch64Instruction.Mnemonic[] expected = mondrian
                ? new Aarch64Instruction.Mnemonic[] {
                    Aarch64Instruction.Mnemonic.BTI, Aarch64Instruction.Mnemonic.MRS,
                    Aarch64Instruction.Mnemonic.CBZ, Aarch64Instruction.Mnemonic.PACIASP,
                    Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDRSW,
                    Aarch64Instruction.Mnemonic.AUTIASP, Aarch64Instruction.Mnemonic.ORR,
                    Aarch64Instruction.Mnemonic.RET, Aarch64Instruction.Mnemonic.MOVN,
                    Aarch64Instruction.Mnemonic.RET }
                : new Aarch64Instruction.Mnemonic[] {
                    Aarch64Instruction.Mnemonic.MRS, Aarch64Instruction.Mnemonic.CBZ,
                    Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDRSW,
                    Aarch64Instruction.Mnemonic.ORR, Aarch64Instruction.Mnemonic.RET,
                    Aarch64Instruction.Mnemonic.MOVN, Aarch64Instruction.Mnemonic.RET };
        if (chain.size() != expected.length) return false;
        for (int index = 0; index < chain.size(); index++) {
            if (chain.get(index).mnemonic() != expected[index]) return false;
            if (index != 0 && Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        }
        int taskIndex = mondrian ? 1 : 0;
        int guardIndex = mondrian ? 2 : 1;
        int zeroLoadIndex = mondrian ? 4 : 2;
        int signedLoadIndex = mondrian ? 5 : 3;
        int packedOrIndex = mondrian ? 7 : 4;
        int packedReturnIndex = mondrian ? 8 : 5;
        int constantMoveIndex = mondrian ? 9 : 6;
        int constantReturnIndex = mondrian ? 10 : 7;
        if (mondrian && (!validMarker(chain, own.encodedWordsLe(), 0, 0xd503245f)
                || !validMarker(chain, own.encodedWordsLe(), 3, 0xd503233f)
                || !validMarker(chain, own.encodedWordsLe(), 6, 0xd50323bf))) return false;
        if (chain.get(taskIndex).operands().size() != 2
                || chain.get(guardIndex).operands().size() != 2
                || chain.get(zeroLoadIndex).operands().size() != 2
                || chain.get(signedLoadIndex).operands().size() != 2
                || chain.get(packedOrIndex).operands().size() != 3
                || chain.get(packedReturnIndex).operands().size() != 1
                || chain.get(constantMoveIndex).operands().size() != 2
                || chain.get(constantReturnIndex).operands().size() != 1)
            return false;
        if (!(chain.get(taskIndex).operands().get(0) instanceof Aarch64Instruction.Register task)
                || task.width() != Aarch64Instruction.Width.X64
                || !(chain.get(taskIndex).operands().get(1) instanceof Aarch64Instruction.SystemRegister system)
                || system.name() != Aarch64Instruction.SystemRegisterName.SP_EL0
                || !(chain.get(guardIndex).operands().get(0) instanceof Aarch64Instruction.Register guardTask)
                || guardTask.number() != task.number()
                || guardTask.width() != Aarch64Instruction.Width.X64
                || !(chain.get(guardIndex).operands().get(1) instanceof Aarch64Instruction.PcTarget guardTarget)
                || !guardTarget.address().equals(chain.get(constantMoveIndex).pc())
                || !own.taskBaseOrigin().equals("SP_EL0@" +
                        Long.toUnsignedString(chain.get(taskIndex).pc().toBits(), 16))) return false;
        if (!(chain.get(zeroLoadIndex).operands().get(0) instanceof Aarch64Instruction.Register zeroValue)
                || zeroValue.width() != Aarch64Instruction.Width.W32
                || !(chain.get(zeroLoadIndex).operands().get(1) instanceof Aarch64Instruction.Memory zeroMemory)
                || zeroMemory.base().number() != task.number()
                || zeroMemory.index().isPresent() || zeroMemory.writeback()
                || zeroMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || !(chain.get(signedLoadIndex).operands().get(0) instanceof Aarch64Instruction.Register signedValue)
                || signedValue.width() != Aarch64Instruction.Width.X64
                || !(chain.get(signedLoadIndex).operands().get(1) instanceof Aarch64Instruction.Memory signedMemory)
                || signedMemory.base().number() != task.number()
                || signedMemory.index().isPresent() || signedMemory.writeback()
                || signedMemory.addressing() != Aarch64Instruction.Addressing.OFFSET) return false;
        CodeAccessObservation pid = own.accessRole().equals(
                "task_pid.packed_unshifted_signed") ? own : peer;
        CodeAccessObservation tgid = own.accessRole().equals(
                "task_tgid.packed_shifted_zero_extended") ? own : peer;
        if (!pid.textRelativePc().equals(chain.get(signedLoadIndex).pc())
                || pid.effectiveDisplacement() != signedMemory.displacement()
                || !tgid.textRelativePc().equals(chain.get(zeroLoadIndex).pc())
                || tgid.effectiveDisplacement() != zeroMemory.displacement()) return false;
        if (!(chain.get(packedOrIndex).operands().get(0) instanceof Aarch64Instruction.Register packedResult)
                || packedResult.number() != 0 || packedResult.width() != Aarch64Instruction.Width.X64
                || !(chain.get(packedOrIndex).operands().get(1) instanceof Aarch64Instruction.Register signedInput)
                || signedInput.number() != signedValue.number()
                || !(chain.get(packedOrIndex).operands().get(2) instanceof Aarch64Instruction.Register shiftedInput)
                || shiftedInput.number() != zeroValue.number()
                || shiftedInput.width() != Aarch64Instruction.Width.X64
                || shiftedInput.shift().kind() != Aarch64Instruction.ShiftKind.LSL
                || shiftedInput.shift().amount() != 32) return false;
        if (!(chain.get(packedReturnIndex).operands().get(0) instanceof Aarch64Instruction.Register packedRet)
                || packedRet.number() != 30 || packedRet.width() != Aarch64Instruction.Width.X64
                || !(chain.get(constantReturnIndex).operands().get(0) instanceof Aarch64Instruction.Register guardRet)
                || guardRet.number() != 30 || guardRet.width() != Aarch64Instruction.Width.X64)
            return false;
        if (!(chain.get(constantMoveIndex).operands().get(0) instanceof Aarch64Instruction.Register constantResult)
                || constantResult.number() != 0 || constantResult.width() != Aarch64Instruction.Width.X64
                || !(chain.get(constantMoveIndex).operands().get(1) instanceof Aarch64Instruction.MoveWideImmediate constant)
                || constant.shift() != 0) return false;
        List<String> sites = candidate.numericProof().corroboratingSites();
        return sites.contains("task_pid.packed_unshifted_signed")
                && sites.contains("task_tgid.packed_shifted_zero_extended")
                && sites.contains("bpf_get_current_pid_tgid.orr_lsl32")
                && sites.contains("bpf_get_current_pid_tgid.guard_constant");
    }

    private static boolean validMarker(List<Aarch64Instruction> chain, List<Integer> words,
            int index, int expectedWord) {
        return chain.get(index).operands().isEmpty() && words.get(index) == expectedWord;
    }

    private static boolean validPackedRead(CodeAccessObservation access, String role) {
        return access.direction() == CodeAccessObservation.Direction.READ
                && access.accessWidthBytes() == 4
                && access.accessRole().equals(role)
                && access.functionName().equals("bpf_get_current_pid_tgid")
                && access.siteRole().equals("bpf_get_current_pid_tgid")
                && access.taskBaseOrigin().startsWith("SP_EL0@");
    }

    private static boolean validAtomicFlagsCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("atomic_flags")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (!access.functionName().equals("copy_seccomp")
                || !access.siteRole().equals("copy_seccomp")
                || access.direction() != CodeAccessObservation.Direction.READ
                || access.accessWidthBytes() != 8
                || !access.accessRole().equals("copy_seccomp.no_new_privs_bit0_test_set")
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || Long.compareUnsigned(candidate.byteOffset().toBits(), 0xfffL) > 0
                || access.instructionChain().size() != 9
                || access.encodedWordsLe().size() != 9) return false;
        List<Aarch64Instruction> chain = access.instructionChain();
        Aarch64Instruction.Mnemonic[] expected = {
            Aarch64Instruction.Mnemonic.MRS, Aarch64Instruction.Mnemonic.MOV,
            Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.TBZ,
            Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.LDXR,
            Aarch64Instruction.Mnemonic.ORR, Aarch64Instruction.Mnemonic.STXR,
            Aarch64Instruction.Mnemonic.CBNZ };
        for (int index = 0; index < expected.length; index++) {
            if (chain.get(index).mnemonic() != expected[index]) return false;
            if (index > 0 && Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        }
        Aarch64Instruction mrs = chain.get(0);
        Aarch64Instruction move = chain.get(1);
        Aarch64Instruction load = chain.get(2);
        Aarch64Instruction test = chain.get(3);
        Aarch64Instruction add = chain.get(4);
        Aarch64Instruction ldxr = chain.get(5);
        Aarch64Instruction orr = chain.get(6);
        Aarch64Instruction stxr = chain.get(7);
        Aarch64Instruction retry = chain.get(8);
        if (!access.textRelativePc().equals(load.pc())
                || !access.taskBaseOrigin().equals("SP_EL0@"
                    + Long.toUnsignedString(mrs.pc().toBits(), 16))) return false;
        if (mrs.operands().size() != 2 || move.operands().size() != 2
                || load.operands().size() != 2 || test.operands().size() != 3
                || add.operands().size() != 3 || ldxr.operands().size() != 2
                || orr.operands().size() != 3 || stxr.operands().size() != 3
                || retry.operands().size() != 2) return false;
        if (!(mrs.operands().get(0) instanceof Aarch64Instruction.Register current)
                || !plainX64General(current)
                || !(mrs.operands().get(1) instanceof Aarch64Instruction.SystemRegister system)
                || system.name() != Aarch64Instruction.SystemRegisterName.SP_EL0
                || !(move.operands().get(0) instanceof Aarch64Instruction.Register child)
                || !plainX64General(child)
                || !(move.operands().get(1) instanceof Aarch64Instruction.Register entryX0)
                || !plainX64General(entryX0) || entryX0.number() != 0
                || !(load.operands().get(0) instanceof Aarch64Instruction.Register loaded)
                || !plainX64General(loaded)
                || !(load.operands().get(1) instanceof Aarch64Instruction.Memory currentMemory)
                || !plainX64General(currentMemory.base())
                || currentMemory.base().number() != current.number()
                || currentMemory.displacement() != candidate.byteOffset().toBits()
                || currentMemory.index().isPresent()
                || currentMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || currentMemory.writeback()
                || !(test.operands().get(0) instanceof Aarch64Instruction.Register tested)
                || !plainW32General(tested)
                || tested.number() != loaded.number()
                || !(test.operands().get(1) instanceof Aarch64Instruction.Immediate bit)
                || bit.value() != 0L
                || !(test.operands().get(2) instanceof Aarch64Instruction.PcTarget testTarget)
                || testTarget.address().toBits() != retryPcPlusFour(chain.get(8))) return false;
        if (!(add.operands().get(0) instanceof Aarch64Instruction.Register address)
                || !plainX64General(address)
                || !(add.operands().get(1) instanceof Aarch64Instruction.Register addSource)
                || !plainX64General(addSource) || addSource.number() != child.number()
                || !(add.operands().get(2) instanceof Aarch64Instruction.Immediate immediate))
            return false;
        long rawAdd = Integer.toUnsignedLong(access.encodedWordsLe().get(4));
        long rawImmediate = (rawAdd >>> 10) & 0xfffL;
        int rawSource = (int) ((rawAdd >>> 5) & 0x1fL);
        int rawDestination = (int) (rawAdd & 0x1fL);
        if ((rawAdd & 0xffc00000L) != 0x91000000L
                || rawSource != addSource.number() || rawDestination != address.number()
                || rawImmediate != immediate.value()
                || rawImmediate != candidate.byteOffset().toBits()) return false;
        if (!(ldxr.operands().get(0) instanceof Aarch64Instruction.Register value)
                || !plainX64General(value)
                || !(ldxr.operands().get(1) instanceof Aarch64Instruction.Memory ldxrMemory)
                || !plainX64General(ldxrMemory.base())
                || ldxrMemory.base().number() != address.number()
                || ldxrMemory.displacement() != 0L
                || ldxrMemory.index().isPresent()
                || ldxrMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || ldxrMemory.writeback()
                || !(orr.operands().get(0) instanceof Aarch64Instruction.Register orrDestination)
                || !(orr.operands().get(1) instanceof Aarch64Instruction.Register orrSource)
                || !plainX64General(orrDestination) || !plainX64General(orrSource)
                || orrDestination.number() != value.number()
                || orrSource.number() != value.number()
                || !(orr.operands().get(2) instanceof Aarch64Instruction.Immediate one)
                || one.value() != 1L
                || !(stxr.operands().get(0) instanceof Aarch64Instruction.Register status)
                || !plainW32General(status)
                || !(stxr.operands().get(1) instanceof Aarch64Instruction.Register stored)
                || !plainX64General(stored) || stored.number() != value.number()
                || !(stxr.operands().get(2) instanceof Aarch64Instruction.Memory stxrMemory)
                || !plainX64General(stxrMemory.base())
                || stxrMemory.base().number() != address.number()
                || stxrMemory.displacement() != 0L
                || stxrMemory.index().isPresent()
                || stxrMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || stxrMemory.writeback()
                || !(retry.operands().get(0) instanceof Aarch64Instruction.Register retryStatus)
                || !plainW32General(retryStatus)
                || retryStatus.number() != status.number()
                || !(retry.operands().get(1) instanceof Aarch64Instruction.PcTarget retryTarget)
                || !retryTarget.address().equals(ldxr.pc())) return false;
        if (!validAtomicRawChain(access.encodedWordsLe(), chain, current, child, entryX0,
                loaded, tested, testTarget, address, addSource, immediate, value,
                orrDestination, orrSource, status, stored, retryStatus, retryTarget,
                candidate.byteOffset().toBits())) return false;
        List<String> expectedSites = List.of("copy_seccomp.mrs_current",
                "copy_seccomp.mov_child", "copy_seccomp.load_atomic_flags",
                "copy_seccomp.test_bit0", "copy_seccomp.add_child_offset",
                "copy_seccomp.ldxr", "copy_seccomp.orr_bit0", "copy_seccomp.stxr",
                "copy_seccomp.retry");
        return candidate.numericProof().corroboratingSites().equals(expectedSites);
    }

    private static long retryPcPlusFour(Aarch64Instruction retry) {
        return retry.pc().toBits() + 4L;
    }

    private static boolean validAtomicRawChain(List<Integer> rawWords,
            List<Aarch64Instruction> chain, Aarch64Instruction.Register current,
            Aarch64Instruction.Register child, Aarch64Instruction.Register entryX0,
            Aarch64Instruction.Register loaded, Aarch64Instruction.Register tested,
            Aarch64Instruction.PcTarget testTarget, Aarch64Instruction.Register address,
            Aarch64Instruction.Register addSource, Aarch64Instruction.Immediate addImmediate,
            Aarch64Instruction.Register value, Aarch64Instruction.Register orrDestination,
            Aarch64Instruction.Register orrSource, Aarch64Instruction.Register status,
            Aarch64Instruction.Register stored, Aarch64Instruction.Register retryStatus,
            Aarch64Instruction.PcTarget retryTarget, long displacement) {
        long[] words = rawWords.stream().mapToLong(Integer::toUnsignedLong).toArray();
        long rawLoadDisplacement = ((words[2] >>> 10) & 0xfffL) * 8L;
        long rawAddImmediate = (words[4] >>> 10) & 0xfffL;
        return (words[0] & 0xffffffe0L) == 0xd5384100L
                && reg(words[0], 0) == current.number()
                && (words[1] & 0xffe0ffe0L) == 0xaa0003e0L
                && reg(words[1], 16) == entryX0.number() && reg(words[1], 0) == child.number()
                && (words[2] & 0xffc00000L) == 0xf9400000L
                && reg(words[2], 0) == loaded.number() && reg(words[2], 5) == current.number()
                && rawLoadDisplacement == displacement
                && (words[3] & 0xfff80000L) == 0x36000000L
                && reg(words[3], 0) == tested.number()
                && branchTarget(chain.get(3).pc().toBits(), words[3], 14)
                    == testTarget.address().toBits()
                && (words[4] & 0xffc00000L) == 0x91000000L
                && reg(words[4], 5) == addSource.number()
                && reg(words[4], 0) == address.number()
                && rawAddImmediate == addImmediate.value() && rawAddImmediate == displacement
                && (words[5] & 0xfffffc00L) == 0xc85f7c00L
                && reg(words[5], 0) == value.number() && reg(words[5], 5) == address.number()
                && (words[6] & 0xfffffc00L) == 0xb2400000L
                && reg(words[6], 0) == orrDestination.number()
                && reg(words[6], 5) == orrSource.number()
                && (words[7] & 0xffe0fc00L) == 0xc8007c00L
                && reg(words[7], 16) == status.number() && reg(words[7], 0) == stored.number()
                && reg(words[7], 5) == address.number()
                && (words[8] & 0xff000000L) == 0x35000000L
                && reg(words[8], 0) == retryStatus.number()
                && branchTarget(chain.get(8).pc().toBits(), words[8], 19)
                    == retryTarget.address().toBits();
    }

    private static int reg(long word, int shift) {
        return (int) ((word >>> shift) & 0x1fL);
    }

    private static long branchTarget(long pc, long word, int bits) {
        long encoded = (word >>> 5) & ((1L << bits) - 1L);
        long signed = encoded << (64 - bits) >> (64 - bits);
        return pc + (signed << 2);
    }

    private static boolean validTasksCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("tasks")
                || candidate.accessShape() != CodeAccessShape.MEMBER_ADDRESS
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 1
                || !candidate.numericProof().corroboratingSites().equals(List.of(
                    "tasks.next_read", "tasks.prev_read", "tasks.next_prev_write",
                    "tasks.prev_next_write"))) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        List<Aarch64Instruction> chain = access.instructionChain();
        List<Integer> words = access.encodedWordsLe();
        if (access.direction() != CodeAccessObservation.Direction.ADDRESS
                || access.accessWidthBytes() != 0
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("__unhash_process")
                || !access.siteRole().equals("__unhash_process")
                || !access.accessRole().equals("task_tasks.list_del_rcu")
                || !access.taskBaseOrigin().startsWith("ENTRY_X0@")
                || chain.size() < 4 || chain.size() != words.size()) return false;
        for (int index = 1; index < chain.size(); index++)
            if (Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        long nextDisplacement = candidate.byteOffset().toBits();
        long previousDisplacement;
        try {
            previousDisplacement = Math.addExact(nextDisplacement, 8L);
        } catch (ArithmeticException failure) {
            return false;
        }
        int[] tokenByRegister = new int[31];
        int nextLoads = 0;
        int previousLoads = 0;
        int nextPrevStores = 0;
        int prevNextStores = 0;
        int storePhase = 0;
        for (int index = 0; index < chain.size(); index++) {
            Aarch64Instruction instruction = chain.get(index);
            long raw = Integer.toUnsignedLong(words.get(index));
            if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.LDR) {
                if ((raw & 0xffc00000L) != 0xf9400000L
                        || instruction.operands().size() != 2
                        || !(instruction.operands().get(0) instanceof Aarch64Instruction.Register value)
                        || !(instruction.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                        || !plainX64General(value) || !plainX64General(memory.base())
                        || memory.base().number() != 0 || memory.index().isPresent()
                        || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                        || memory.writeback()) return false;
                long displacement = ((raw >>> 10) & 0xfffL) * 8L;
                if ((raw & 0x1fL) != value.number()
                        || ((raw >>> 5) & 0x1fL) != memory.base().number()
                        || displacement != memory.displacement()) return false;
                if (displacement == nextDisplacement) {
                    tokenByRegister[value.number()] = 1;
                    nextLoads++;
                } else if (displacement == previousDisplacement) {
                    tokenByRegister[value.number()] = 2;
                    previousLoads++;
                } else return false;
            } else if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.MOV) {
                if ((raw & 0xffe0ffe0L) != 0xaa0003e0L
                        || instruction.operands().size() != 2
                        || !(instruction.operands().get(0) instanceof Aarch64Instruction.Register destination)
                        || !(instruction.operands().get(1) instanceof Aarch64Instruction.Register source)
                        || !plainX64General(destination) || !plainX64General(source)
                        || (raw & 0x1fL) != destination.number()
                        || ((raw >>> 16) & 0x1fL) != source.number()) return false;
                tokenByRegister[destination.number()] = tokenByRegister[source.number()];
            } else if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.STR) {
                if ((raw & 0xffc00000L) != 0xf9000000L
                        || instruction.operands().size() != 2
                        || !(instruction.operands().get(0) instanceof Aarch64Instruction.Register value)
                        || !(instruction.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                        || !plainX64General(value) || !plainX64General(memory.base())
                        || memory.index().isPresent()
                        || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                        || memory.writeback()) return false;
                long displacement = ((raw >>> 10) & 0xfffL) * 8L;
                if ((raw & 0x1fL) != value.number()
                        || ((raw >>> 5) & 0x1fL) != memory.base().number()
                        || displacement != memory.displacement()) return false;
                int valueToken = tokenByRegister[value.number()];
                int baseToken = tokenByRegister[memory.base().number()];
                if (storePhase == 0 && valueToken == 2 && baseToken == 1 && displacement == 8L) {
                    nextPrevStores++;
                    storePhase = 1;
                } else if (storePhase == 1 && valueToken == 1 && baseToken == 2
                        && displacement == 0L) {
                    prevNextStores++;
                    storePhase = 2;
                } else return false;
            } else return false;
        }
        return nextLoads == 1 && previousLoads == 1 && nextPrevStores == 1
                && prevNextStores == 1 && storePhase == 2
                && access.textRelativePc().equals(chain.get(0).pc());
    }

    private static boolean validPrioCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("prio") ||
                candidate.accessShape() != CodeAccessShape.MEMBER_VALUE ||
                candidate.semanticConfidence() != CodeSemanticConfidence.HIGH ||
                candidate.verification() != CodeRelationVerification.CODE_INFERRED ||
                candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.READ ||
                access.accessWidthBytes() != 4 ||
                access.effectiveDisplacement() != candidate.byteOffset().toBits() ||
                !access.accessRole().equals("task_prio.return_sub_immediate") ||
                !access.taskBaseOrigin().startsWith("ENTRY_X0@") ||
                access.instructionChain().size() != 3 || access.encodedWordsLe().size() != 3)
            return false;
        Aarch64Instruction load = access.instructionChain().get(0);
        Aarch64Instruction subtract = access.instructionChain().get(1);
        Aarch64Instruction ret = access.instructionChain().get(2);
        if (load.mnemonic() != Aarch64Instruction.Mnemonic.LDR ||
                subtract.mnemonic() != Aarch64Instruction.Mnemonic.SUB ||
                ret.mnemonic() != Aarch64Instruction.Mnemonic.RET ||
                load.pc().toBits() != access.textRelativePc().toBits() ||
                Long.compareUnsigned(load.pc().toBits(), subtract.pc().toBits()) >= 0 ||
                Long.compareUnsigned(subtract.pc().toBits(), ret.pc().toBits()) >= 0)
            return false;
        if (load.operands().size() != 2 || subtract.operands().size() != 3 ||
                !(load.operands().get(0) instanceof Aarch64Instruction.Register loaded) ||
                loaded.width() != Aarch64Instruction.Width.W32 ||
                !(subtract.operands().get(0) instanceof Aarch64Instruction.Register destination) ||
                !(subtract.operands().get(1) instanceof Aarch64Instruction.Register source) ||
                !(subtract.operands().get(2) instanceof Aarch64Instruction.Immediate immediate) ||
                !plainW32General(destination) || !plainW32General(source) ||
                destination.number() != 0 || source.number() != loaded.number() ||
                !validUnshiftedAddSubtractImmediate(access.encodedWordsLe().get(1),
                        0x51000000L, destination.number(), source.number(), immediate.value()))
            return false;
        return candidate.numericProof().corroboratingSites().contains("task_prio.load_to_return");
    }

    private static boolean validSeccompCandidate(CodeMemberRelationCandidate candidate,
            UInt64 textImageOffsetEvidence) {
        if (!candidate.memberLabel().equals("seccomp")
                || candidate.accessShape() != CodeAccessShape.MEMBER_ADDRESS
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || !candidate.numericProof().corroboratingSites().equals(
                    List.of("prctl_get_seccomp.mode_zero_offset_return"))
                || candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.READ
                || access.accessWidthBytes() != 4
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("prctl_get_seccomp")
                || !access.siteRole().equals("prctl_get_seccomp")
                || !access.accessRole().equals("prctl_get_seccomp.mode_at_seccomp_base")
                || access.instructionChain().size() != 3
                || access.encodedWordsLe().size() != 3) return false;
        Aarch64Instruction mrs = access.instructionChain().get(0);
        Aarch64Instruction load = access.instructionChain().get(1);
        Aarch64Instruction ret = access.instructionChain().get(2);
        if (mrs.mnemonic() != Aarch64Instruction.Mnemonic.MRS
                || load.mnemonic() != Aarch64Instruction.Mnemonic.LDR
                || ret.mnemonic() != Aarch64Instruction.Mnemonic.RET
                || !load.pc().equals(access.textRelativePc())
                || Long.compareUnsigned(mrs.pc().toBits(), load.pc().toBits()) >= 0
                || Long.compareUnsigned(load.pc().toBits(), ret.pc().toBits()) >= 0
                || mrs.operands().size() != 2 || load.operands().size() != 2
                || ret.operands().size() != 1
                || !(mrs.operands().get(0) instanceof Aarch64Instruction.Register task)
                || !plainX64General(task)
                || !(mrs.operands().get(1) instanceof Aarch64Instruction.SystemRegister system)
                || system.name() != Aarch64Instruction.SystemRegisterName.SP_EL0
                || !(load.operands().get(0) instanceof Aarch64Instruction.Register result)
                || !plainW32General(result) || result.number() != 0
                || !(load.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                || !plainX64General(memory.base())
                || memory.base().number() != task.number() || memory.index().isPresent()
                || memory.displacement() != candidate.byteOffset().toBits()
                || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || memory.writeback()
                || !(ret.operands().get(0) instanceof Aarch64Instruction.Register link)
                || !plainX64General(link) || link.number() != 30
                || !access.taskBaseOrigin().equals("SP_EL0@" +
                    Long.toUnsignedString(mrs.pc().toBits(), 16))) return false;
        long anchor = textImageOffsetEvidence.toBits();
        Long mappedMrs = mappedInstructionStart(anchor, mrs.pc().toBits());
        Long mappedLoad = mappedInstructionStart(anchor, load.pc().toBits());
        Long mappedRet = mappedInstructionStart(anchor, ret.pc().toBits());
        if (mappedMrs == null || mappedLoad == null || mappedRet == null
                || mappedLoad.longValue() != access.imageOffset().toBits()) return false;
        long rawMrs = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        long rawLoad = Integer.toUnsignedLong(access.encodedWordsLe().get(1));
        long rawRet = Integer.toUnsignedLong(access.encodedWordsLe().get(2));
        long displacement = candidate.byteOffset().toBits();
        return rawMrs == (0xd5384100L | task.number())
                && (rawLoad & 0xffc00000L) == 0xb9400000L
                && (rawLoad & 31L) == result.number()
                && ((rawLoad >>> 5) & 31L) == task.number()
                && displacement >= 0 && (displacement & 3L) == 0
                && displacement <= 0x3ffcL
                && ((rawLoad >>> 10) & 0xfffL) * 4L == displacement
                && rawRet == (0xd65f0000L | ((long) link.number() << 5));
    }

    private static Long mappedInstructionStart(long anchor, long textRelativePc) {
        Long coordinate = mappedCoordinate(anchor, textRelativePc);
        if (coordinate == null) return null;
        long mapped = coordinate;
        long lastByte = mapped + 3L;
        if (Long.compareUnsigned(lastByte, mapped) < 0) return null;
        return mapped;
    }

    private static boolean plainW32General(Aarch64Instruction.Register register) {
        return register.number() >= 0 && register.number() <= 30
                && register.width() == Aarch64Instruction.Width.W32
                && register.role() == Aarch64Instruction.Role.GENERAL
                && register.shift().kind() == Aarch64Instruction.ShiftKind.NONE
                && register.shift().amount() == 0
                && register.extend().kind() == Aarch64Instruction.ExtendKind.NONE
                && register.extend().amount() == 0;
    }

    private static boolean validUnshiftedAddSubtractImmediate(int word, long expectedClass,
            int destination, int source, long immediate) {
        long raw = Integer.toUnsignedLong(word);
        return immediate >= 0 && immediate <= 0xfffL
                && (raw & 0xffc00000L) == expectedClass
                && ((raw >>> 10) & 0xfffL) == immediate
                && ((raw >>> 5) & 0x1fL) == source
                && (raw & 0x1fL) == destination;
    }
    private static boolean validNormalPrioCandidate(CodeMemberRelationCandidate candidate) {
        List<String> roles = List.of("rt_mutex_setprio.normal_baseline_read",
                "rt_mutex_setprio.effective_prio_read",
                "rt_mutex_setprio.effective_prio_write_from_normal");
        if (!candidate.memberLabel().equals("normal_prio")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 3
                || !candidate.numericProof().corroboratingSites().equals(roles)) return false;
        CodeAccessObservation baseline = candidate.observations().get(0);
        CodeAccessObservation peer = candidate.observations().get(1);
        CodeAccessObservation write = candidate.observations().get(2);
        List<Aarch64Instruction> chain = baseline.instructionChain();
        String expectedTaskBaseOrigin = "ENTRY_X0@" +
                Long.toUnsignedString(chain.get(0).pc().toBits(), 16);
        if (!baseline.accessRole().equals(roles.get(0))
                || !peer.accessRole().equals(roles.get(1))
                || !write.accessRole().equals(roles.get(2))
                || baseline.direction() != CodeAccessObservation.Direction.READ
                || peer.direction() != CodeAccessObservation.Direction.READ
                || write.direction() != CodeAccessObservation.Direction.WRITE
                || baseline.accessWidthBytes() != 4 || peer.accessWidthBytes() != 4
                || write.accessWidthBytes() != 4
                || baseline.effectiveDisplacement() != candidate.byteOffset().toBits()
                || baseline.effectiveDisplacement() == peer.effectiveDisplacement()
                || peer.effectiveDisplacement() != write.effectiveDisplacement()
                || !baseline.functionName().equals("rt_mutex_setprio")
                || !baseline.siteRole().equals("rt_mutex_setprio")
                || !peer.functionName().equals("rt_mutex_setprio")
                || !peer.siteRole().equals("rt_mutex_setprio")
                || !write.functionName().equals("rt_mutex_setprio")
                || !write.siteRole().equals("rt_mutex_setprio")
                || !baseline.taskBaseOrigin().equals(expectedTaskBaseOrigin)
                || !peer.taskBaseOrigin().equals(expectedTaskBaseOrigin)
                || !write.taskBaseOrigin().equals(expectedTaskBaseOrigin)
                || !baseline.instructionChain().equals(peer.instructionChain())
                || !baseline.instructionChain().equals(write.instructionChain())
                || !baseline.encodedWordsLe().equals(peer.encodedWordsLe())
                || !baseline.encodedWordsLe().equals(write.encodedWordsLe())) return false;
        List<Integer> words = baseline.encodedWordsLe();
        Aarch64Instruction.Mnemonic[] expected = {
                Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.CMP, Aarch64Instruction.Mnemonic.B_COND,
                Aarch64Instruction.Mnemonic.STR, Aarch64Instruction.Mnemonic.RET };
        if (chain.size() != expected.length || words.size() != expected.length) return false;
        for (int index = 0; index < expected.length; index++) {
            if (chain.get(index).mnemonic() != expected[index]
                    || index > 0 && Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                        chain.get(index).pc().toBits()) >= 0) return false;
        }
        if (!chain.get(0).pc().equals(baseline.textRelativePc())
                || !chain.get(1).pc().equals(peer.textRelativePc())
                || !chain.get(4).pc().equals(write.textRelativePc())
                || chain.get(0).operands().size() != 2
                || chain.get(1).operands().size() != 2
                || chain.get(2).operands().size() != 2
                || chain.get(3).operands().size() != 1
                || chain.get(4).operands().size() != 2
                || chain.get(5).operands().size() != 1
                || !(chain.get(0).operands().get(0) instanceof Aarch64Instruction.Register source)
                || !(chain.get(0).operands().get(1) instanceof Aarch64Instruction.Memory sourceMemory)
                || !(chain.get(1).operands().get(0) instanceof Aarch64Instruction.Register peerValue)
                || !(chain.get(1).operands().get(1) instanceof Aarch64Instruction.Memory peerMemory)
                || !(chain.get(2).operands().get(0) instanceof Aarch64Instruction.Register comparedPeer)
                || !(chain.get(2).operands().get(1) instanceof Aarch64Instruction.Register comparedBaseline)
                || !(chain.get(3).operands().get(0) instanceof Aarch64Instruction.PcTarget branchTarget)
                || !(chain.get(4).operands().get(0) instanceof Aarch64Instruction.Register stored)
                || !(chain.get(4).operands().get(1) instanceof Aarch64Instruction.Memory storeMemory)
                || !(chain.get(5).operands().get(0) instanceof Aarch64Instruction.Register returnLink)
                || !plainW32General(source) || !plainW32General(peerValue)
                || !plainW32General(comparedPeer) || !plainW32General(comparedBaseline)
                || !plainW32General(stored) || source.number() != stored.number()
                || comparedPeer.number() != peerValue.number()
                || comparedBaseline.number() != source.number()
                || !branchTarget.address().equals(chain.get(5).pc())
                || !plainX64General(returnLink) || returnLink.number() != 30
                || !plainX64General(sourceMemory.base()) || sourceMemory.base().number() != 0
                || !plainX64General(peerMemory.base()) || peerMemory.base().number() != 0
                || !plainX64General(storeMemory.base()) || storeMemory.base().number() != 0
                || sourceMemory.index().isPresent() || peerMemory.index().isPresent()
                || storeMemory.index().isPresent()
                || sourceMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || peerMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || storeMemory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || sourceMemory.writeback() || peerMemory.writeback() || storeMemory.writeback()
                || sourceMemory.displacement() != baseline.effectiveDisplacement()
                || peerMemory.displacement() != peer.effectiveDisplacement()
                || storeMemory.displacement() != write.effectiveDisplacement()) return false;
        long rawBaseline = Integer.toUnsignedLong(words.get(0));
        long rawPeer = Integer.toUnsignedLong(words.get(1));
        if (!validNormalPrioLoad(rawBaseline, source, sourceMemory,
                    baseline.effectiveDisplacement())
                || !validNormalPrioLoad(rawPeer, peerValue, peerMemory,
                    peer.effectiveDisplacement())) return false;
        long rawStore = Integer.toUnsignedLong(words.get(4));
        if ((rawStore & 0xffc00000L) != 0xb9000000L) return false;
        int rawValue = (int) (rawStore & 0x1fL);
        int rawBase = (int) ((rawStore >>> 5) & 0x1fL);
        long rawDisplacement = ((rawStore >>> 10) & 0xfffL) * 4L;
        return rawValue == stored.number() && rawValue != 31
                && rawBase == storeMemory.base().number()
                && rawDisplacement == storeMemory.displacement()
                && rawDisplacement == write.effectiveDisplacement();
    }

    private static boolean validNormalPrioLoad(long word,
            Aarch64Instruction.Register value, Aarch64Instruction.Memory memory,
            long effectiveDisplacement) {
        if ((word & 0xffc00000L) != 0xb9400000L) return false;
        int rawValue = (int) (word & 0x1fL);
        int rawBase = (int) ((word >>> 5) & 0x1fL);
        long rawDisplacement = ((word >>> 10) & 0xfffL) * 4L;
        return rawValue != 31 && rawBase != 31
                && rawValue == value.number()
                && rawBase == memory.base().number()
                && rawDisplacement == memory.displacement()
                && rawDisplacement == effectiveDisplacement;
    }


    private static boolean validPiLockCandidate(CodeMemberRelationCandidate candidate) {
        List<String> expectedSites = List.of("rt_mutex_adjust_prio_chain.entry_x0",
                "rt_mutex_adjust_prio_chain.add_pi_lock",
                "rt_mutex_adjust_prio_chain.casa_acquire");
        if (!candidate.memberLabel().equals("pi_lock")
                || candidate.accessShape() != CodeAccessShape.MEMBER_ADDRESS
                || candidate.semanticConfidence() == CodeSemanticConfidence.LOW
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.numericProof().scope() != CodeNumericProof.ProofScope.BOUNDED_FUNCTION
                || !candidate.numericProof().corroboratingSites().equals(expectedSites)
                || candidate.observations().size() != 1) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.READ_WRITE
                || access.accessWidthBytes() != 4
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("rt_mutex_adjust_prio_chain")
                || !access.siteRole().equals("rt_mutex_adjust_prio_chain")
                || !access.accessRole().equals(
                    "rt_mutex_adjust_prio_chain.pi_lock.casa_acquire")
                || access.instructionChain().size() != 2
                || access.encodedWordsLe().size() != 2) return false;
        Aarch64Instruction add = access.instructionChain().get(0);
        Aarch64Instruction casa = access.instructionChain().get(1);
        if (add.mnemonic() != Aarch64Instruction.Mnemonic.ADD
                || casa.mnemonic() != Aarch64Instruction.Mnemonic.CASA
                || !casa.pc().equals(access.textRelativePc())
                || Long.compareUnsigned(add.pc().toBits(), casa.pc().toBits()) >= 0
                || !access.taskBaseOrigin().equals("ENTRY_X0@" +
                    Long.toUnsignedString(add.pc().toBits(), 16))
                || add.operands().size() != 3 || casa.operands().size() != 3
                || !(add.operands().get(0) instanceof Aarch64Instruction.Register addDestination)
                || !(add.operands().get(1) instanceof Aarch64Instruction.Register addSource)
                || !(add.operands().get(2) instanceof Aarch64Instruction.Immediate immediate)
                || !(casa.operands().get(0) instanceof Aarch64Instruction.Register compareAndLoad)
                || !(casa.operands().get(1) instanceof Aarch64Instruction.Register storeValue)
                || !(casa.operands().get(2) instanceof Aarch64Instruction.Memory memory)
                || !plainX64General(addDestination) || !plainX64General(addSource)
                || addSource.number() != 0 || !plainW32General(compareAndLoad)
                || !plainW32General(storeValue) || !plainX64General(memory.base())
                || memory.base().number() != addDestination.number()
                || memory.index().isPresent() || memory.displacement() != 0
                || memory.addressing() != Aarch64Instruction.Addressing.OFFSET
                || memory.writeback()) return false;
        long rawAdd = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        long rawCasa = Integer.toUnsignedLong(access.encodedWordsLe().get(1));
        if ((rawAdd & 0x3f000000L) != 0x11000000L || (rawAdd >>> 31) != 1
                || ((rawAdd >>> 30) & 1L) != 0 || ((rawAdd >>> 29) & 1L) != 0
                || (rawAdd & 0x00c00000L) != 0
                || (rawAdd & 31L) != addDestination.number()
                || ((rawAdd >>> 5) & 31L) != addSource.number()) return false;
        long rawImmediate = (rawAdd >>> 10) & 0xfffL;
        if (immediate.value() != rawImmediate
                || rawImmediate != candidate.byteOffset().toBits()) return false;
        return (rawCasa & 0xffe0fc00L) == 0x88e07c00L
                && ((rawCasa >>> 16) & 31L) == compareAndLoad.number()
                && ((rawCasa >>> 5) & 31L) == memory.base().number()
                && (rawCasa & 31L) == storeValue.number();
    }


    private static boolean validSchedTaskGroupCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("sched_task_group")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.MEDIUM
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 1
                || !candidate.numericProof().corroboratingSites().equals(
                    List.of("sched_change_group.pointer_store"))) return false;
        CodeAccessObservation access = candidate.observations().get(0);
        if (access.direction() != CodeAccessObservation.Direction.WRITE
                || access.accessWidthBytes() != 8
                || access.effectiveDisplacement() != candidate.byteOffset().toBits()
                || !access.functionName().equals("sched_change_group")
                || !access.siteRole().equals("sched_change_group")
                || !access.accessRole().equals("sched_change_group.pointer_store")
                || !access.taskBaseOrigin().startsWith("ENTRY_X0@")
                || access.instructionChain().size() != 1
                || access.encodedWordsLe().size() != 1) return false;
        Aarch64Instruction store = access.instructionChain().get(0);
        if (store.mnemonic() != Aarch64Instruction.Mnemonic.STR
                || !store.pc().equals(access.textRelativePc())
                || store.operands().size() != 2
                || !(store.operands().get(0) instanceof Aarch64Instruction.Register value)
                || !(store.operands().get(1) instanceof Aarch64Instruction.Memory memory))
            return false;
        long raw = Integer.toUnsignedLong(access.encodedWordsLe().get(0));
        if ((raw & 0xffc00000L) != 0xf9000000L) return false;
        int rawValue = (int)(raw & 0x1fL);
        int rawBase = (int)((raw >>> 5) & 0x1fL);
        long rawDisplacement;
        try {
            rawDisplacement = Math.multiplyExact((raw >>> 10) & 0xfffL, 8L);
        } catch (ArithmeticException failure) {
            return false;
        }
        boolean valueMatches = value.number() == rawValue
                && value.width() == Aarch64Instruction.Width.X64
                && value.role() == (rawValue == 31
                    ? Aarch64Instruction.Role.ZERO : Aarch64Instruction.Role.GENERAL)
                && value.shift().kind() == Aarch64Instruction.ShiftKind.NONE
                && value.shift().amount() == 0
                && value.extend().kind() == Aarch64Instruction.ExtendKind.NONE
                && value.extend().amount() == 0;
        return rawBase == 0 && valueMatches && plainX64General(memory.base())
                && memory.base().number() == rawBase
                && memory.index().isEmpty()
                && memory.displacement() == rawDisplacement
                && memory.addressing() == Aarch64Instruction.Addressing.OFFSET
                && !memory.writeback()
                && rawDisplacement == candidate.byteOffset().toBits();
    }


    private static boolean validPiTopTaskCandidate(CodeMemberRelationCandidate candidate) {
        if (!candidate.memberLabel().equals("pi_top_task")
                || candidate.accessShape() != CodeAccessShape.MEMBER_VALUE
                || candidate.semanticConfidence() != CodeSemanticConfidence.HIGH
                || candidate.verification() != CodeRelationVerification.CODE_INFERRED
                || candidate.observations().size() != 2) return false;
        CodeAccessObservation read = candidate.observations().get(0);
        CodeAccessObservation write = candidate.observations().get(1);
        if (!validPiTopAccess(read, CodeAccessObservation.Direction.READ,
                    "rt_mutex_setprio.pi_top_task.read_current")
                || !validPiTopAccess(write, CodeAccessObservation.Direction.WRITE,
                    "rt_mutex_setprio.pi_top_task.write_from_pi_task")
                || read.effectiveDisplacement() != candidate.byteOffset().toBits()
                || write.effectiveDisplacement() != candidate.byteOffset().toBits()
                || read.textRelativePc().equals(write.textRelativePc())
                || read.imageOffset().equals(write.imageOffset())
                || !read.resourceOrigin().equals(write.resourceOrigin())
                || !read.functionName().equals(write.functionName())
                || !read.siteRole().equals(write.siteRole())
                || !read.taskBaseOrigin().equals(write.taskBaseOrigin())
                || !read.instructionChain().equals(write.instructionChain())
                || !read.encodedWordsLe().equals(write.encodedWordsLe())) return false;
        List<Aarch64Instruction> chain = read.instructionChain();
        List<Integer> words = read.encodedWordsLe();
        if (chain.size() != words.size() || chain.size() < 3
                || chain.get(0).mnemonic() != Aarch64Instruction.Mnemonic.LDR
                || chain.get(chain.size() - 2).mnemonic() != Aarch64Instruction.Mnemonic.STR
                || chain.get(chain.size() - 1).mnemonic() != Aarch64Instruction.Mnemonic.RET
                || !chain.get(0).pc().equals(read.textRelativePc())
                || !chain.get(chain.size() - 2).pc().equals(write.textRelativePc())
                || !read.taskBaseOrigin().equals("ENTRY_X0@" +
                    Long.toUnsignedString(chain.get(0).pc().toBits(), 16))) return false;
        for (int index = 1; index < chain.size(); index++)
            if (Long.compareUnsigned(chain.get(index - 1).pc().toBits(),
                    chain.get(index).pc().toBits()) >= 0) return false;
        int storeIndex = chain.size() - 2;
        Aarch64Instruction ret = chain.get(chain.size() - 1);
        if (Integer.toUnsignedLong(words.get(words.size() - 1)) != 0xd65f03c0L
                || ret.operands().size() != 1
                || !(ret.operands().get(0) instanceof Aarch64Instruction.Register link)
                || !plainX64General(link) || link.number() != 30) return false;
        RawMemory load = rawPiTopMemory(words.get(0), true);
        RawMemory store = rawPiTopMemory(words.get(storeIndex), false);
        if (load == null || store == null || load.base != 0 || store.base != 0
                || load.displacement != candidate.byteOffset().toBits()
                || store.displacement != candidate.byteOffset().toBits()
                || !typedPiTopMemory(chain.get(0), load, true)
                || !typedPiTopMemory(chain.get(storeIndex), store, false)) return false;
        int donorRegister = 1;
        for (int index = 1; index < storeIndex; index++) {
            Aarch64Instruction move = chain.get(index);
            long raw = Integer.toUnsignedLong(words.get(index));
            if (move.mnemonic() != Aarch64Instruction.Mnemonic.MOV
                    || (raw & 0xffe0ffe0L) != 0xaa0003e0L
                    || move.operands().size() != 2
                    || !(move.operands().get(0) instanceof Aarch64Instruction.Register destination)
                    || !(move.operands().get(1) instanceof Aarch64Instruction.Register source)
                    || !plainX64General(destination) || !plainX64General(source)
                    || source.number() != donorRegister
                    || source.number() != (int) ((raw >>> 16) & 31L)
                    || destination.number() != (int) (raw & 31L)) return false;
            donorRegister = destination.number();
        }
        if (store.value != donorRegister) return false;
        List<String> expectedSites = new java.util.ArrayList<>();
        expectedSites.add("rt_mutex_setprio.pi_top_task.read_current");
        for (int index = 1; index < storeIndex; index++)
            expectedSites.add("rt_mutex_setprio.pi_top_task.donor_copy");
        expectedSites.add("rt_mutex_setprio.pi_top_task.write_from_pi_task");
        return candidate.numericProof().corroboratingSites().equals(expectedSites);
    }


    private static boolean validPiTopAccess(CodeAccessObservation access,
            CodeAccessObservation.Direction direction, String role) {
        return access.direction() == direction && access.accessWidthBytes() == 8
                && access.accessRole().equals(role)
                && access.functionName().equals("rt_mutex_setprio")
                && access.siteRole().equals("rt_mutex_setprio")
                && access.taskBaseOrigin().startsWith("ENTRY_X0@");
    }


    private static RawMemory rawPiTopMemory(int encodedWord, boolean read) {
        long raw = Integer.toUnsignedLong(encodedWord);
        long expected = read ? 0xf9400000L : 0xf9000000L;
        if ((raw & 0xffc00000L) != expected) return null;
        return new RawMemory((int) (raw & 31L), (int) ((raw >>> 5) & 31L),
                ((raw >>> 10) & 0xfffL) * 8L);
    }


    private static boolean typedPiTopMemory(Aarch64Instruction instruction, RawMemory raw,
            boolean read) {
        if (instruction.mnemonic() != (read ? Aarch64Instruction.Mnemonic.LDR
                : Aarch64Instruction.Mnemonic.STR) || instruction.operands().size() != 2
                || !(instruction.operands().get(0) instanceof Aarch64Instruction.Register value)
                || !(instruction.operands().get(1) instanceof Aarch64Instruction.Memory memory)
                || !plainX64General(value) || !plainX64General(memory.base())
                || memory.index().isPresent() || memory.writeback()
                || memory.addressing() != Aarch64Instruction.Addressing.OFFSET) return false;
        return value.number() == raw.value && memory.base().number() == raw.base
                && memory.displacement() == raw.displacement;
    }


    private record RawMemory(int value, int base, long displacement) {}
}
