package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class CodeMemberRelationModelTest {
    @Test void addressObservationAndProofScopeKeepOldConstructorsWhileEnforcingNewSemantics()
            throws Exception {
        assertEquals(CodeNumericProof.class, CodeNumericProof.class.getConstructor(boolean.class,
                boolean.class, boolean.class, boolean.class, List.class).getDeclaringClass());
        assertEquals(CodeMemberRelationCandidate.class,
                CodeMemberRelationCandidate.class.getConstructor(String.class, UInt64.class,
                        CodeAccessShape.class, CodeNumericProof.class,
                        CodeSemanticConfidence.class, CodeRelationVerification.class,
                        List.class).getDeclaringClass());
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        Aarch64Instruction instruction = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.ADD, List.of(register(8,
                Aarch64Instruction.Width.X64), register(8, Aarch64Instruction.Width.X64),
                new Aarch64Instruction.Immediate(0x830)));
        assertDoesNotThrow(() -> new CodeAccessObservation(origin, "caller", "caller",
                UInt64.fromBits(64), UInt64.fromBits(64), List.of(0x9120c108),
                List.of(instruction), "SP_EL0@40", 0x830, 0,
                CodeAccessObservation.Direction.ADDRESS, "caller.target.x1_address"));
        assertThrows(ModelConstructionException.class, () -> new CodeAccessObservation(origin,
                "caller", "caller", UInt64.fromBits(64), UInt64.fromBits(64),
                List.of(0x9120c108), List.of(instruction), "SP_EL0@40", 0x830, 4,
                CodeAccessObservation.Direction.ADDRESS, "caller.target.x1_address"));
        assertThrows(ModelConstructionException.class, () -> new CodeAccessObservation(origin,
                "caller", "caller", UInt64.fromBits(64), UInt64.fromBits(64),
                List.of(0x9120c108), List.of(instruction), "SP_EL0@40", 0x830, 0,
                CodeAccessObservation.Direction.READ, "caller.target.x1_address"));
        CodeNumericProof old = new CodeNumericProof(true, true, true, true, List.of("site"));
        assertEquals(CodeNumericProof.ProofScope.BOUNDED_FUNCTION, old.scope());
        assertEquals(CodeNumericProof.ProofScope.TARGET_CALL_PREFIX,
                new CodeNumericProof(true, true, true, true, List.of("site"),
                        CodeNumericProof.ProofScope.TARGET_CALL_PREFIX).scope());
        CodeMemberRelationCandidate oldCandidate = new CodeMemberRelationCandidate("field",
                UInt64.fromBits(1), CodeAccessShape.MEMBER_VALUE, old,
                CodeSemanticConfidence.LOW, CodeRelationVerification.CODE_INFERRED, List.of());
        assertEquals(List.of(), oldCandidate.symbolEvidence());
        CodeRelationSymbolEvidence callerEmbedded = new CodeRelationSymbolEvidence(
                CodeRelationSymbolEvidence.Role.CALLER, "caller", UInt64.fromBits(64),
                UInt64.fromBits(1_064), SymbolSource.EMBEDDED_KALLSYMS);
        CodeRelationSymbolEvidence callerAssertion = new CodeRelationSymbolEvidence(
                CodeRelationSymbolEvidence.Role.CALLER, "caller", UInt64.fromBits(68),
                UInt64.fromBits(1_068), SymbolSource.CALLER_ASSERTION);
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationCandidate(
                "field", UInt64.fromBits(1), CodeAccessShape.MEMBER_VALUE, old,
                CodeSemanticConfidence.LOW, CodeRelationVerification.CODE_INFERRED, List.of(),
                List.of(callerEmbedded, callerAssertion)));
    }

    @Test void queryDefensivelyCopiesRequestedRelationsAndBindingLists() {
        ArrayList<CodeSymbolBinding> bindings = new ArrayList<>();
        ArrayList<CodeFunctionWindow> windows = new ArrayList<>();
        var ids = EnumSet.of(CodeMemberRelationId.REAL_CRED, CodeMemberRelationId.CRED);
        CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0), ids,
                bindings, windows, "descriptive assertion");
        ids.clear();
        bindings.clear();
        windows.clear();
        assertEquals(2, query.relationIds().size());
        assertEquals(List.of(), query.symbolBindings());
        assertEquals(List.of(), query.functionWindows());
        assertThrows(UnsupportedOperationException.class,
                () -> query.relationIds().clear());
    }

    @Test void queryAndCoordinatesRejectMisalignmentAndNullContracts() {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(2), EnumSet.of(CodeMemberRelationId.PID), List.of(), List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(0), null, List.of(), List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.PID),
                java.util.Arrays.asList((CodeSymbolBinding) null),
                List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeFunctionWindow(
                CodeMemberRelationId.PID, "do_exit", UInt64.fromBits(4), UInt64.fromBits(4),
                SymbolAddressCoordinate.TEXT_RELATIVE));
    }

    @Test void resultCannotClaimUsabilityWithoutExactlyOneMatch() {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                List.of(), List.of(), true));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.MATCH, List.of(), List.of(), true));
        CodeMemberRelationCandidate unproved = new CodeMemberRelationCandidate("pid",
                UInt64.fromBits(1), CodeAccessShape.MEMBER_VALUE,
                new CodeNumericProof(false, true, true, true, List.of("do_exit")),
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, List.of());
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.MATCH, List.of(unproved), List.of(), true));
    }

    @Test void usablePrioAndPiWaitersRejectMissingQueryAnchor() {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(CodeMemberRelationId.PRIO,
                CodeRelationStatus.MATCH, List.of(prioCandidate()), List.of(), true));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(CodeMemberRelationId.PI_WAITERS,
                CodeRelationStatus.MATCH, List.of(piWaitersCandidate(
                        0x40L, 0x440L, 0x480L, 0x80L)), List.of(), true));
    }

    @Test void reportRejectsUsableRelationAcrossQueryAnchorAndOrigin() {
        CodeMemberRelationCandidate candidate = piWaitersCandidate(
                0x40L, 0x440L, 0x480L, 0x80L);
        CodeMemberRelationResult result = usablePiWaiters(candidate);
        ArtifactSource otherSource = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin otherOrigin = new ResourceOrigin(otherSource, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        ResourceOrigin origin = candidate.observations().get(0).resourceOrigin();
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationReport(origin,
                UInt64.fromBits(0x800L), CodeRelationTerminal.COMPLETE, List.of(result)));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationReport(otherOrigin,
                UInt64.fromBits(0x400L), CodeRelationTerminal.COMPLETE, List.of(result)));
    }

    @Test void sharedMappingChecksSelectedSiteChainSymbolsAndUnsignedBoundaries() {
        CodeMemberRelationCandidate prio = prioCandidate();
        assertDoesNotThrow(() -> usableResult(CodeMemberRelationId.PRIO, prio, 1_000L));

        CodeAccessObservation original = prio.observations().get(0);
        CodeAccessObservation wrongSelectedSite = new CodeAccessObservation(
                original.resourceOrigin(), original.functionName(), original.siteRole(),
                original.textRelativePc(), UInt64.fromBits(1_068), original.encodedWordsLe(),
                original.instructionChain(), original.taskBaseOrigin(),
                original.effectiveDisplacement(), original.accessWidthBytes(),
                original.direction(), original.accessRole());
        assertSharedMappingInvalid(withObservations(prio, List.of(wrongSelectedSite)), 1_000L);

        long highAnchor = 0x8000000000000000L;
        assertDoesNotThrow(() -> usableResult(CodeMemberRelationId.PRIO,
                remapPrio(prio, highAnchor, original.instructionChain()), highAnchor));
        long nearMaxAnchor = 0xffffffffffffffb4L;
        assertDoesNotThrow(() -> usableResult(CodeMemberRelationId.PRIO,
                remapPrio(prio, nearMaxAnchor, original.instructionChain()), nearMaxAnchor));
        long overflowingChainAnchor = 0xffffffffffffffbcL;
        assertSharedMappingInvalid(remapPrio(prio, overflowingChainAnchor,
                original.instructionChain()), overflowingChainAnchor);

        CodeMemberRelationCandidate pi = piWaitersCandidate(0x40L, 0x440L,
                0x480L, 0x80L);
        CodeRelationSymbolEvidence target = pi.symbolEvidence().get(1);
        CodeRelationSymbolEvidence wrongTarget = new CodeRelationSymbolEvidence(target.role(),
                target.symbolName(), target.textRelativePc(),
                UInt64.fromBits(target.imageOffset().toBits() + 4L), target.source());
        CodeMemberRelationCandidate wrongSymbol = new CodeMemberRelationCandidate(
                pi.memberLabel(), pi.byteOffset(), pi.accessShape(), pi.numericProof(),
                pi.semanticConfidence(), pi.verification(), pi.observations(),
                List.of(pi.symbolEvidence().get(0), wrongTarget));
        assertSharedMappingInvalid(wrongSymbol, 0x400L);
    }

    @Test void reportChecksEveryUsableObservationOriginWithoutUsingSourceLengthAsImageSize() {
        CodeMemberRelationCandidate prio = prioCandidate();
        CodeAccessObservation original = prio.observations().get(0);
        ArtifactSource otherSource = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin otherOrigin = new ResourceOrigin(otherSource, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        CodeAccessObservation other = new CodeAccessObservation(otherOrigin,
                original.functionName(), original.siteRole(), original.textRelativePc(),
                original.imageOffset(), original.encodedWordsLe(), original.instructionChain(),
                original.taskBaseOrigin(), original.effectiveDisplacement(),
                original.accessWidthBytes(), original.direction(), original.accessRole());
        CodeMemberRelationCandidate multi = new CodeMemberRelationCandidate("cred",
                prio.byteOffset(), prio.accessShape(), prio.numericProof(),
                prio.semanticConfidence(), prio.verification(), List.of(original, other));
        CodeMemberRelationResult result = usableResult(CodeMemberRelationId.CRED, multi, 1_000L);
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationReport(
                original.resourceOrigin(), UInt64.fromBits(1_000),
                CodeRelationTerminal.COMPLETE, List.of(result)));
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.CRED,
                CodeRelationStatus.INSUFFICIENT_EVIDENCE, List.of(), List.of(), false));
    }

    @Test void usablePiWaitersRejectsUnsignedCoordinateWraparound() {
        long callerPc = 0x40L;
        long mapping = 0xffffffffffffff80L;
        CodeMemberRelationCandidate forged = piWaitersCandidate(callerPc,
                mapping + callerPc, mapping + 0x80L, 0x80L);
        assertInvalidUsablePiWaiters(forged);
    }

    @Test void usablePiWaitersSeparatesCallerEntryFromSelectedAddSite() {
        CodeMemberRelationCandidate prefixed = piWaitersCandidate(0x40L, 0x440L,
                0x44L, 0x444L, 0x480L, 0x80L, 1L);
        assertDoesNotThrow(() -> usablePiWaiters(prefixed));

        assertInvalidUsablePiWaiters(piWaitersCandidate(0x48L, 0x448L,
                0x44L, 0x444L, 0x480L, 0x80L, 1L));
        assertInvalidUsablePiWaiters(withPiWaitersTaskBaseOrigin(prefixed, "ENTRY_X0@44"));
        assertInvalidUsablePiWaiters(piWaitersCandidate(0x40L, 0x440L,
                0x44L, 0x448L, 0x480L, 0x80L, 1L));
    }

    @Test void usablePiWaitersRejectsBlAndTargetSymbolBindingMismatches() {
        CodeMemberRelationCandidate valid = piWaitersCandidate(0x40L, 0x440L, 0x480L, 0x80L);
        assertDoesNotThrow(() -> usablePiWaiters(valid));
        CodeAccessObservation access = valid.observations().get(0);
        Aarch64Instruction wrongTargetCall = new Aarch64Instruction(UInt64.fromBits(0x44L),
                Aarch64Instruction.Mnemonic.BL,
                List.of(new Aarch64Instruction.PcTarget(UInt64.fromBits(0x84L))));
        assertInvalidUsablePiWaiters(withPiWaitersInstructions(valid,
                List.of(access.instructionChain().get(0), wrongTargetCall)));
        CodeRelationSymbolEvidence wrongTargetEvidence = new CodeRelationSymbolEvidence(
                CodeRelationSymbolEvidence.Role.TARGET, "rb_erase", UInt64.fromBits(0x84L),
                UInt64.fromBits(0x484L), SymbolSource.CALLER_ASSERTION);
        assertInvalidUsablePiWaiters(new CodeMemberRelationCandidate(valid.memberLabel(),
                valid.byteOffset(), valid.accessShape(), valid.numericProof(),
                valid.semanticConfidence(), valid.verification(), valid.observations(), List.of(
                valid.symbolEvidence().get(0), wrongTargetEvidence)));
    }

    @Test void usablePiWaitersChecksUnsignedMappingBoundariesAndImmediateRange() {
        for (CodeMemberRelationCandidate valid : List.of(
                piWaitersCandidate(0x8000000000000040L, 0x8000000000000140L,
                        0x8000000000000180L, 0x8000000000000080L, 4095L),
                piWaitersCandidate(0L, 0xffffffffffffff7cL,
                        0xfffffffffffffffcL, 0x80L, 0L)))
            assertDoesNotThrow(() -> usablePiWaiters(valid));
        assertInvalidUsablePiWaiters(piWaitersCandidate(0x80L, 0x40L, 0x80L, 0xc0L, 1L));
        assertInvalidUsablePiWaiters(piWaitersCandidate(0L,
                0xffffffffffffff80L, 0x4L, 0x84L, 1L));
        for (long displacement : List.of(0L, 1L, 4095L)) {
            CodeMemberRelationCandidate boundary = piWaitersCandidate(0x40L, 0x440L,
                    0x480L, 0x80L, displacement);
            assertDoesNotThrow(() -> usablePiWaiters(boundary));
        }
        assertInvalidUsablePiWaiters(piWaitersCandidate(0x40L, 0x440L,
                0x480L, 0x80L, 4096L));
    }

    @Test void usablePiWaitersChecksBlTargetAcrossSignedAndUnsignedBoundaries() {
        for (CodeMemberRelationCandidate valid : List.of(
                piWaitersCandidate(0x7fffffffffffffbcL, 0x7fffffffffffffbcL,
                        0x8000000000000000L, 0x8000000000000000L, 1L),
                piWaitersCandidate(0x800000000000003cL, 0x800000000000003cL,
                        0x7fffffffffffffc0L, 0x7fffffffffffffc0L, 1L)))
            assertDoesNotThrow(() -> usablePiWaiters(valid));
        assertInvalidUsablePiWaiters(piWaitersCandidate(0xffffffffffffffbcL,
                0xffffffffffffffbcL, 0L, 0L, 1L));
        assertInvalidUsablePiWaiters(piWaitersCandidate(0x3cL, 0x3cL,
                0xffffffffffffffc0L, 0xffffffffffffffc0L, 1L));
    }

    @Test void usablePiWaitersRejectsCallerEvidenceAndProofTampering() {
        CodeMemberRelationCandidate valid = piWaitersCandidate(0x40L, 0x440L,
                0x480L, 0x80L, 1L);
        CodeRelationSymbolEvidence caller = valid.symbolEvidence().get(0);
        CodeRelationSymbolEvidence target = valid.symbolEvidence().get(1);
        for (CodeRelationSymbolEvidence forgedCaller : List.of(
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.CALLER,
                        "other_caller", caller.textRelativePc(), caller.imageOffset(),
                        SymbolSource.CALLER_ASSERTION),
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.CALLER,
                        caller.symbolName(), caller.textRelativePc(), caller.imageOffset(),
                        SymbolSource.EMBEDDED_KALLSYMS)))
            assertInvalidUsablePiWaiters(new CodeMemberRelationCandidate(valid.memberLabel(),
                    valid.byteOffset(), valid.accessShape(), valid.numericProof(),
                    valid.semanticConfidence(), valid.verification(), valid.observations(),
                    List.of(forgedCaller, target)));
        assertInvalidUsablePiWaiters(withPiWaitersProof(valid,
                new CodeNumericProof(false, true, true, true,
                        valid.numericProof().corroboratingSites(),
                        CodeNumericProof.ProofScope.TARGET_CALL_PREFIX)));
        for (List<String> sites : List.of(
                List.of("rt_mutex_dequeue_pi.entry_x0", "rt_mutex_dequeue_pi.call_rb_erase"),
                List.of("rt_mutex_dequeue_pi.entry_x0", "rt_mutex_dequeue_pi.add_pi_waiters",
                        "rt_mutex_dequeue_pi.call_rb_erase", "rt_mutex_dequeue_pi.unapproved"),
                List.of("rt_mutex_dequeue_pi.add_pi_waiters", "rt_mutex_dequeue_pi.entry_x0",
                        "rt_mutex_dequeue_pi.call_rb_erase")))
            assertInvalidUsablePiWaiters(withPiWaitersProof(valid,
                    new CodeNumericProof(true, true, true, true, sites,
                            CodeNumericProof.ProofScope.TARGET_CALL_PREFIX)));
    }

    @Test void usableCommAcceptsBothTargetsAndBothApprovedProducerShapes() {
        for (String target : List.of("strscpy_pad", "strncpy")) {
            CodeMemberRelationCandidate viaMove = commCandidate(target, true);
            CodeMemberRelationCandidate directAdd = commCandidate(target, false);
            assertDoesNotThrow(() -> usableComm(viaMove));
            assertDoesNotThrow(() -> usableComm(directAdd));

            CodeAccessObservation access = directAdd.observations().get(0);
            CodeAccessObservation wrongRole = new CodeAccessObservation(access.resourceOrigin(),
                    access.functionName(), access.siteRole(), access.textRelativePc(),
                    access.imageOffset(), access.encodedWordsLe(), access.instructionChain(),
                    access.taskBaseOrigin(), access.effectiveDisplacement(), 0,
                    CodeAccessObservation.Direction.ADDRESS,
                    "bpf_get_current_comm." + (target.equals("strncpy")
                            ? "strscpy_pad" : "strncpy") + ".x1_address");
            CodeMemberRelationCandidate wrongRoleCandidate = new CodeMemberRelationCandidate(
                    "comm", directAdd.byteOffset(), CodeAccessShape.MEMBER_ADDRESS,
                    directAdd.numericProof(), directAdd.semanticConfidence(),
                    CodeRelationVerification.CODE_INFERRED, List.of(wrongRole),
                    directAdd.symbolEvidence());
            assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                    CodeMemberRelationId.COMM, CodeRelationStatus.MATCH,
                    List.of(wrongRoleCandidate), List.of(), true,
                    Optional.of(UInt64.fromBits(1_000))));

            CodeNumericProof wrongCall = new CodeNumericProof(true, true, true, true,
                    List.of("bpf_get_current_comm.mrs_sp_el0",
                            "bpf_get_current_comm.add_comm",
                            "bpf_get_current_comm.call_" + (target.equals("strncpy")
                                    ? "strscpy_pad" : "strncpy")),
                    CodeNumericProof.ProofScope.TARGET_CALL_PREFIX);
            CodeMemberRelationCandidate wrongProofCandidate = new CodeMemberRelationCandidate(
                    "comm", directAdd.byteOffset(), CodeAccessShape.MEMBER_ADDRESS, wrongCall,
                    directAdd.semanticConfidence(), CodeRelationVerification.CODE_INFERRED,
                    directAdd.observations(), directAdd.symbolEvidence());
            assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                    CodeMemberRelationId.COMM, CodeRelationStatus.MATCH,
                    List.of(wrongProofCandidate), List.of(), true,
                    Optional.of(UInt64.fromBits(1_000))));

            ArrayList<String> extraSites = new ArrayList<>(
                    directAdd.numericProof().corroboratingSites());
            extraSites.add("bpf_get_current_comm.unapproved");
            assertInvalidUsableComm(withCommProof(directAdd, extraSites));
            ArrayList<String> duplicateSites = new ArrayList<>(
                    directAdd.numericProof().corroboratingSites());
            duplicateSites.add("bpf_get_current_comm.call_" + target);
            assertInvalidUsableComm(withCommProof(directAdd, duplicateSites));
            ArrayList<String> reorderedSites = new ArrayList<>(
                    directAdd.numericProof().corroboratingSites());
            java.util.Collections.swap(reorderedSites, 0, 1);
            assertInvalidUsableComm(withCommProof(directAdd, reorderedSites));
        }
    }

    @Test void usableCommDoesNotTreatOriginSourceLengthAsPreparedImageBound() {
        CodeMemberRelationCandidate candidate = withCommSourceLength(
                commCandidate("strncpy", false), 1L);
        assertDoesNotThrow(() -> usableComm(candidate));

        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation wrongMapping = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), UInt64.fromBits(1_072),
                old.encodedWordsLe(), old.instructionChain(), old.taskBaseOrigin(),
                old.effectiveDisplacement(), old.accessWidthBytes(), old.direction(),
                old.accessRole());
        CodeMemberRelationCandidate forged = new CodeMemberRelationCandidate(
                candidate.memberLabel(), candidate.byteOffset(), candidate.accessShape(),
                candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(wrongMapping), candidate.symbolEvidence());
        ModelConstructionException failure = assertThrows(ModelConstructionException.class,
                () -> usableComm(forged));
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
        assertEquals("usableRelationTextImageOffsetEvidence", failure.fieldName());
    }

    @Test void usableCommRejectsSpecialOrModifiedTaskAddAndMoveRegisters() {
        CodeMemberRelationCandidate direct = commCandidate("strncpy", false);
        List<Aarch64Instruction> directChain = direct.observations().get(0).instructionChain();
        Aarch64Instruction.Register x1 = register(1, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register zero = new Aarch64Instruction.Register(31,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO,
                Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none());
        Aarch64Instruction.Register stack = new Aarch64Instruction.Register(31,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.STACK_POINTER,
                Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none());
        Aarch64Instruction.Register shiftedX8 = new Aarch64Instruction.Register(8,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
                new Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1),
                Aarch64Instruction.Extend.none());
        assertInvalidUsableComm(withCommInstructions(direct, List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.MRS,
                        List.of(zero, new Aarch64Instruction.SystemRegister(
                                Aarch64Instruction.SystemRegisterName.SP_EL0))),
                directChain.get(1), directChain.get(2))));
        assertInvalidUsableComm(withCommInstructions(direct, List.of(directChain.get(0),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x1, stack, new Aarch64Instruction.Immediate(0x790))),
                directChain.get(2))));
        assertInvalidUsableComm(withCommInstructions(direct, List.of(directChain.get(0),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x1, shiftedX8, new Aarch64Instruction.Immediate(0x790))),
                directChain.get(2))));

        CodeMemberRelationCandidate via = commCandidate("strncpy", true);
        List<Aarch64Instruction> viaChain = via.observations().get(0).instructionChain();
        Aarch64Instruction.Register extendedX8 = new Aarch64Instruction.Register(8,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
                Aarch64Instruction.Shift.none(),
                new Aarch64Instruction.Extend(Aarch64Instruction.ExtendKind.UXTX, 0));
        Aarch64Instruction.Register shiftedX1 = new Aarch64Instruction.Register(1,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL,
                new Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 1),
                Aarch64Instruction.Extend.none());
        assertInvalidUsableComm(withCommInstructions(via, List.of(viaChain.get(0),
                viaChain.get(1), new Aarch64Instruction(UInt64.fromBits(72),
                        Aarch64Instruction.Mnemonic.MOV, List.of(x1, extendedX8)),
                viaChain.get(3))));
        assertInvalidUsableComm(withCommInstructions(via, List.of(viaChain.get(0),
                viaChain.get(1), new Aarch64Instruction(UInt64.fromBits(72),
                        Aarch64Instruction.Mnemonic.MOV, List.of(shiftedX1, x8)),
                viaChain.get(3))));
        assertInvalidUsableComm(withCommInstructions(via, List.of(viaChain.get(0),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x1, x8, new Aarch64Instruction.Immediate(0x790))),
                viaChain.get(2), viaChain.get(3))));
        assertInvalidUsableComm(withCommInstructions(via, List.of(viaChain.get(0),
                viaChain.get(1), new Aarch64Instruction(UInt64.fromBits(72),
                        Aarch64Instruction.Mnemonic.MOV, List.of(x1,
                                register(9, Aarch64Instruction.Width.X64))),
                viaChain.get(3))));

        assertInvalidUsableComm(withCommWords(direct,
                List.of((int) 0xd5384108L, (int) 0x915e4101L, (int) 0x9400000eL)));
        assertInvalidUsableComm(withCommWords(direct,
                List.of((int) 0xd5384108L, (int) 0x919e4101L, (int) 0x9400000eL)));
        assertInvalidUsableComm(withCommWords(direct,
                List.of((int) 0xd5384108L, (int) 0x911e4121L, (int) 0x9400000eL)));
        assertInvalidUsableComm(withCommWords(via,
                List.of((int) 0xd5384108L, (int) 0x911e4101L,
                        (int) 0xaa0803e1L, (int) 0x9400000dL)));
    }

    @Test void usablePrioRequiresTheTypedLoadSubtractReturnStructure() {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w0 = register(0, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register w8 = register(8, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x30 = register(30, Aarch64Instruction.Width.X64);
        Aarch64Instruction load = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.LDR, List.of(w8, new Aarch64Instruction.Memory(
                x0, Optional.empty(), 0x84, Aarch64Instruction.Addressing.OFFSET, false)));
        Aarch64Instruction subtract = new Aarch64Instruction(UInt64.fromBits(68),
                Aarch64Instruction.Mnemonic.SUB,
                List.of(w0, w8, new Aarch64Instruction.Immediate(100)));
        Aarch64Instruction ret = new Aarch64Instruction(UInt64.fromBits(72),
                Aarch64Instruction.Mnemonic.RET, List.of(x30));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true,
                List.of("task_prio.load_to_return"));
        CodeAccessObservation valid = new CodeAccessObservation(origin, "task_prio", "task_prio",
                UInt64.fromBits(64), UInt64.fromBits(1_064),
                List.of(0xb9408408, 0x51019100, 0xd65f03c0),
                List.of(load, subtract, ret), "ENTRY_X0@40", 0x84, 4,
                CodeAccessObservation.Direction.READ, "task_prio.return_sub_immediate");
        CodeMemberRelationCandidate validCandidate = new CodeMemberRelationCandidate("prio",
                UInt64.fromBits(0x84), CodeAccessShape.MEMBER_VALUE, proof,
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, List.of(valid));
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.PRIO,
                CodeRelationStatus.MATCH, List.of(validCandidate), List.of(), true,
                Optional.of(UInt64.fromBits(1_000))));

        CodeAccessObservation wrongRole = new CodeAccessObservation(origin, "task_prio", "task_prio",
                UInt64.fromBits(64), UInt64.fromBits(1_064),
                valid.encodedWordsLe(), valid.instructionChain(), "ENTRY_X0@40", 0x84, 4,
                CodeAccessObservation.Direction.READ, "task_prio.load_only");
        CodeMemberRelationCandidate invalidCandidate = new CodeMemberRelationCandidate("prio",
                UInt64.fromBits(0x84), CodeAccessShape.MEMBER_VALUE, proof,
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
                List.of(wrongRole));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PRIO, CodeRelationStatus.MATCH,
                List.of(invalidCandidate), List.of(), true,
                Optional.of(UInt64.fromBits(1_000))));

        Aarch64Instruction wrongSourceSubtract = new Aarch64Instruction(UInt64.fromBits(68),
                Aarch64Instruction.Mnemonic.SUB, List.of(w0,
                register(7, Aarch64Instruction.Width.W32),
                new Aarch64Instruction.Immediate(100)));
        CodeAccessObservation brokenChain = new CodeAccessObservation(origin, "task_prio", "task_prio",
                UInt64.fromBits(64), UInt64.fromBits(1_064), valid.encodedWordsLe(),
                List.of(load, wrongSourceSubtract, ret), "ENTRY_X0@40", 0x84, 4,
                CodeAccessObservation.Direction.READ, "task_prio.return_sub_immediate");
        CodeMemberRelationCandidate brokenCandidate = new CodeMemberRelationCandidate("prio",
                UInt64.fromBits(0x84), CodeAccessShape.MEMBER_VALUE, proof,
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
                List.of(brokenChain));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PRIO, CodeRelationStatus.MATCH,
                List.of(brokenCandidate), List.of(), true,
                Optional.of(UInt64.fromBits(1_000))));

        for (int invalidSubtract : List.of(0x51419100, 0x51819100, 0x51019101,
                0x51019120, 0x11019100)) {
            CodeAccessObservation rawMismatch = new CodeAccessObservation(origin, "task_prio",
                    "task_prio", UInt64.fromBits(64), UInt64.fromBits(1_064),
                    List.of(0xb9408408, invalidSubtract, 0xd65f03c0),
                    List.of(load, subtract, ret), "ENTRY_X0@40", 0x84, 4,
                    CodeAccessObservation.Direction.READ, "task_prio.return_sub_immediate");
            CodeMemberRelationCandidate rawMismatchCandidate = new CodeMemberRelationCandidate(
                    "prio", UInt64.fromBits(0x84), CodeAccessShape.MEMBER_VALUE, proof,
                    CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
                    List.of(rawMismatch));
            assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                    CodeMemberRelationId.PRIO, CodeRelationStatus.MATCH,
                    List.of(rawMismatchCandidate), List.of(), true,
                    Optional.of(UInt64.fromBits(1_000))));
        }
    }

    @Test void usableSeccompRejectsForgedRawRoleWidthDirectionProofAndPc() {
        CodeMemberRelationCandidate valid = seccompCandidate(
                List.of((int) 0xd5384108L, (int) 0xb9486100L, (int) 0xd65f03c0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return"));
        assertDoesNotThrow(() -> usableSeccomp(valid, UInt64.fromBits(1_000)));

        assertInvalidUsableSeccomp(seccompCandidate(
                List.of((int) 0xd5384109L, (int) 0xb9486100L, (int) 0xd65f03c0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(
                List.of((int) 0xd5384108L, (int) 0xb9486500L, (int) 0xd65f03c0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(
                List.of((int) 0xd5384108L, (int) 0xb9486100L, (int) 0xd65f03e0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(valid.observations().get(0).encodedWordsLe(),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_only", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(valid.observations().get(0).encodedWordsLe(),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 8,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(valid.observations().get(0).encodedWordsLe(),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 0,
                CodeAccessObservation.Direction.ADDRESS,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
        assertInvalidUsableSeccomp(seccompCandidate(valid.observations().get(0).encodedWordsLe(),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ, List.of("prctl_get_seccomp.load_only")));
        assertInvalidUsableSeccomp(seccompCandidate(valid.observations().get(0).encodedWordsLe(),
                seccompInstructions(64, 64, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return")));
    }

    @Test void usableSeccompRejectsImageOffsetMismatchBeforeReport() {
        CodeMemberRelationCandidate valid = seccompCandidate(
                List.of((int) 0xd5384108L, (int) 0xb9486100L, (int) 0xd65f03c0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return"));
        CodeAccessObservation access = valid.observations().get(0);
        CodeAccessObservation misplaced = new CodeAccessObservation(access.resourceOrigin(),
                access.functionName(), access.siteRole(), access.textRelativePc(),
                UInt64.fromBits(1_072), access.encodedWordsLe(), access.instructionChain(),
                access.taskBaseOrigin(), access.effectiveDisplacement(), access.accessWidthBytes(),
                access.direction(), access.accessRole());
        CodeMemberRelationCandidate misplacedCandidate = new CodeMemberRelationCandidate(
                valid.memberLabel(), valid.byteOffset(), valid.accessShape(), valid.numericProof(),
                valid.semanticConfidence(), valid.verification(), List.of(misplaced),
                valid.symbolEvidence());

        assertThrows(ModelConstructionException.class, () -> {
            CodeMemberRelationResult result = usableSeccomp(
                    misplacedCandidate, UInt64.fromBits(1_000));
            new CodeMemberRelationReport(access.resourceOrigin(), UInt64.fromBits(1_000),
                    CodeRelationTerminal.COMPLETE, List.of(result));
        });
    }

    @Test void usableSeccompRequiresAnchorAndReportRejectsCrossCallSplicing() {
        assertDoesNotThrow(() -> CodeMemberRelationResult.class.getConstructor(
                CodeMemberRelationId.class, CodeRelationStatus.class, List.class,
                List.class, boolean.class));
        CodeMemberRelationCandidate valid = seccompCandidate(
                List.of((int) 0xd5384108L, (int) 0xb9486100L, (int) 0xd65f03c0L),
                seccompInstructions(64, 68, 72), "prctl_get_seccomp.mode_at_seccomp_base", 4,
                CodeAccessObservation.Direction.READ,
                List.of("prctl_get_seccomp.mode_zero_offset_return"));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.SECCOMP, CodeRelationStatus.MATCH,
                List.of(valid), List.of(), true));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.SECCOMP, CodeRelationStatus.MATCH,
                List.of(valid), List.of(), true, null));

        CodeMemberRelationResult result = usableSeccomp(valid, UInt64.fromBits(1_000));
        ResourceOrigin origin = valid.observations().get(0).resourceOrigin();
        assertDoesNotThrow(() -> new CodeMemberRelationReport(origin, UInt64.fromBits(1_000),
                CodeRelationTerminal.COMPLETE, List.of(result)));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationReport(
                origin, UInt64.fromBits(1_004), CodeRelationTerminal.COMPLETE, List.of(result)));
        ArtifactSource otherSource = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin otherOrigin = new ResourceOrigin(otherSource, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4_096),
                List.of(), List.of());
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationReport(
                otherOrigin, UInt64.fromBits(1_000), CodeRelationTerminal.COMPLETE,
                List.of(result)));

        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.SECCOMP,
                CodeRelationStatus.INSUFFICIENT_EVIDENCE, List.of(), List.of(), false));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.SECCOMP, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                List.of(), List.of(), false, Optional.of(UInt64.fromBits(1_000))));
    }

    @Test void usableSeccompMappingUsesUnsignedNoWrapInstructionBoundaries() {
        List<Integer> words = List.of(
                (int) 0xd5384108L, (int) 0xb9486100L, (int) 0xd65f03c0L);
        assertDoesNotThrow(() -> usableSeccomp(seccompCandidateAt(words,
                seccompInstructions(0, 4, 8), 4, 4), UInt64.fromBits(0)));

        long highAnchor = 0x8000000000000000L;
        assertDoesNotThrow(() -> usableSeccomp(seccompCandidateAt(words,
                seccompInstructions(64, 68, 72), 68, highAnchor + 68),
                UInt64.fromBits(highAnchor)));

        long nearMaxMrs = 0xfffffffffffffff4L;
        long nearMaxLoad = 0xfffffffffffffff8L;
        long nearMaxRet = 0xfffffffffffffffcL;
        assertDoesNotThrow(() -> usableSeccomp(seccompCandidateAt(words,
                seccompInstructions(nearMaxMrs, nearMaxLoad, nearMaxRet),
                nearMaxLoad, nearMaxLoad), UInt64.fromBits(0)));
        assertThrows(ModelConstructionException.class, () -> usableSeccomp(seccompCandidateAt(
                words, seccompInstructions(nearMaxMrs, nearMaxLoad, nearMaxRet),
                nearMaxLoad, nearMaxLoad + 4), UInt64.fromBits(4)));

        assertThrows(ModelConstructionException.class, () -> usableSeccomp(seccompCandidateAt(
                words, seccompInstructions(68, 72, 76), 72, 1_072),
                UInt64.fromBits(1_004)));

        long wrappingAnchor = 0xffffffffffffffc0L;
        assertThrows(ModelConstructionException.class, () -> usableSeccomp(seccompCandidateAt(
                words, seccompInstructions(64, 68, 72), 68, 4),
                UInt64.fromBits(wrappingAnchor)));
    }

    private static List<Aarch64Instruction> seccompInstructions(long mrsPc, long loadPc,
            long retPc) {
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w0 = register(0, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x30 = register(30, Aarch64Instruction.Width.X64);
        return List.of(
                new Aarch64Instruction(UInt64.fromBits(mrsPc),
                        Aarch64Instruction.Mnemonic.MRS, List.of(x8,
                        new Aarch64Instruction.SystemRegister(
                                Aarch64Instruction.SystemRegisterName.SP_EL0))),
                new Aarch64Instruction(UInt64.fromBits(loadPc),
                        Aarch64Instruction.Mnemonic.LDR, List.of(w0,
                        new Aarch64Instruction.Memory(x8, Optional.empty(), 0x860,
                                Aarch64Instruction.Addressing.OFFSET, false))),
                new Aarch64Instruction(UInt64.fromBits(retPc),
                        Aarch64Instruction.Mnemonic.RET, List.of(x30)));
    }

    private static CodeMemberRelationCandidate seccompCandidate(List<Integer> words,
            List<Aarch64Instruction> instructions, String accessRole, int width,
            CodeAccessObservation.Direction direction, List<String> proofSites) {
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin,
                "prctl_get_seccomp", "prctl_get_seccomp", UInt64.fromBits(68),
                UInt64.fromBits(1068), words, instructions, "SP_EL0@40", 0x860, width,
                direction, accessRole);
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, proofSites);
        return new CodeMemberRelationCandidate("seccomp", UInt64.fromBits(0x860),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, List.of(access));
    }

    private static CodeMemberRelationCandidate seccompCandidateAt(List<Integer> words,
            List<Aarch64Instruction> instructions, long accessPc, long imageOffset) {
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin,
                "prctl_get_seccomp", "prctl_get_seccomp", UInt64.fromBits(accessPc),
                UInt64.fromBits(imageOffset), words, instructions,
                "SP_EL0@" + Long.toUnsignedString(instructions.get(0).pc().toBits(), 16),
                0x860, 4, CodeAccessObservation.Direction.READ,
                "prctl_get_seccomp.mode_at_seccomp_base");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true,
                List.of("prctl_get_seccomp.mode_zero_offset_return"));
        return new CodeMemberRelationCandidate("seccomp", UInt64.fromBits(0x860),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, List.of(access));
    }

    private static CodeMemberRelationResult usableSeccomp(
            CodeMemberRelationCandidate candidate, UInt64 textImageOffsetEvidence) {
        return new CodeMemberRelationResult(CodeMemberRelationId.SECCOMP,
                CodeRelationStatus.MATCH, List.of(candidate), List.of(), true,
                Optional.of(textImageOffsetEvidence));
    }

    private static void assertInvalidUsableSeccomp(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class,
                () -> usableSeccomp(candidate, UInt64.fromBits(1_000)));
    }


    @Test void usableTasksRequiresExactOrderedRawTypedDeletionTopology() {
        CodeMemberRelationCandidate valid = tasksCandidate(0x400);
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.TASKS,
                CodeRelationStatus.MATCH, List.of(valid), List.of(), true, Optional.of(UInt64.fromBits(1_000))));

        CodeAccessObservation access = valid.observations().get(0);
        ArrayList<Integer> forgedWords = new ArrayList<>(access.encodedWordsLe());
        forgedWords.set(3, (int) 0xf9000129L);
        assertInvalidUsableTasks(withTasksAccess(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), forgedWords,
                access.instructionChain(), access.taskBaseOrigin(),
                access.effectiveDisplacement(), access.accessWidthBytes(), access.direction(),
                access.accessRole())));

        List<Aarch64Instruction> chain = access.instructionChain();
        Aarch64Instruction.Register x9 = register(9, Aarch64Instruction.Width.X64);
        Aarch64Instruction wrongSecondStore = new Aarch64Instruction(UInt64.fromBits(76),
                Aarch64Instruction.Mnemonic.STR, List.of(x9,
                new Aarch64Instruction.Memory(x9, Optional.empty(), 0,
                        Aarch64Instruction.Addressing.OFFSET, false)));
        assertInvalidUsableTasks(withTasksAccess(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                List.of(chain.get(0), chain.get(1), chain.get(2), wrongSecondStore),
                access.taskBaseOrigin(), access.effectiveDisplacement(), 0,
                CodeAccessObservation.Direction.ADDRESS, access.accessRole())));

        Aarch64Instruction forgedSecondPc = new Aarch64Instruction(UInt64.fromBits(72),
                chain.get(1).mnemonic(), chain.get(1).operands());
        assertInvalidUsableTasks(withTasksAccess(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                List.of(chain.get(0), forgedSecondPc, chain.get(2), chain.get(3)),
                access.taskBaseOrigin(), access.effectiveDisplacement(), 0,
                CodeAccessObservation.Direction.ADDRESS, access.accessRole())));

        ArrayList<String> forgedSites = new ArrayList<>(
                valid.numericProof().corroboratingSites());
        forgedSites.remove(3);
        CodeMemberRelationCandidate wrongProof = new CodeMemberRelationCandidate(
                valid.memberLabel(), valid.byteOffset(), valid.accessShape(),
                new CodeNumericProof(true, true, true, true, forgedSites),
                valid.semanticConfidence(), valid.verification(), valid.observations());
        assertInvalidUsableTasks(wrongProof);
    }

    @Test void usableTasksRejectsCheckedPreviousDisplacementOverflow() {
        assertInvalidUsableTasks(tasksCandidate(Long.MAX_VALUE));
    }


    private static CodeMemberRelationCandidate tasksCandidate(long displacement) {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x9 = register(9, Aarch64Instruction.Width.X64);
        long previous = displacement == Long.MAX_VALUE ? Long.MIN_VALUE + 7 : displacement + 8;
        List<Aarch64Instruction> instructions = List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.LDR,
                        List.of(x8, new Aarch64Instruction.Memory(x0, Optional.empty(), displacement,
                                Aarch64Instruction.Addressing.OFFSET, false))),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.LDR,
                        List.of(x9, new Aarch64Instruction.Memory(x0, Optional.empty(), previous,
                                Aarch64Instruction.Addressing.OFFSET, false))),
                new Aarch64Instruction(UInt64.fromBits(72), Aarch64Instruction.Mnemonic.STR,
                        List.of(x9, new Aarch64Instruction.Memory(x8, Optional.empty(), 8,
                                Aarch64Instruction.Addressing.OFFSET, false))),
                new Aarch64Instruction(UInt64.fromBits(76), Aarch64Instruction.Mnemonic.STR,
                        List.of(x8, new Aarch64Instruction.Memory(x9, Optional.empty(), 0,
                                Aarch64Instruction.Addressing.OFFSET, false))));
        List<Integer> words = displacement == 0x400
                ? List.of((int) 0xf9420008L, (int) 0xf9420409L,
                        (int) 0xf9000509L, (int) 0xf9000128L)
                : List.of((int) 0xf9400008L, (int) 0xf9400409L,
                        (int) 0xf9000509L, (int) 0xf9000128L);
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin, "__unhash_process",
                "__unhash_process", UInt64.fromBits(64), UInt64.fromBits(1_064), words,
                instructions, "ENTRY_X0@40", displacement, 0,
                CodeAccessObservation.Direction.ADDRESS, "task_tasks.list_del_rcu");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, List.of(
                "tasks.next_read", "tasks.prev_read", "tasks.next_prev_write",
                "tasks.prev_next_write"));
        return new CodeMemberRelationCandidate("tasks", UInt64.fromBits(displacement),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, List.of(access));
    }

    private static CodeMemberRelationCandidate withTasksAccess(
            CodeMemberRelationCandidate candidate, CodeAccessObservation access) {
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(access));
    }

    private static void assertInvalidUsableTasks(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.TASKS, CodeRelationStatus.MATCH,
                List.of(candidate), List.of(), true, Optional.of(UInt64.fromBits(1_000))));
    }


    @Test void usableAtomicFlagsRequiresExactNineSiteEvidenceAndOwnsItsLists() {
        CodeMemberRelationCandidate valid = atomicFlagsCandidate();
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.ATOMIC_FLAGS,
                CodeRelationStatus.MATCH, List.of(valid), List.of(), true, Optional.of(UInt64.fromBits(0))));
        assertThrows(UnsupportedOperationException.class, () -> valid.observations().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> valid.observations().get(0).encodedWordsLe().clear());

        CodeAccessObservation access = valid.observations().get(0);
        for (int site = 0; site < 9; site++) {
            ArrayList<Integer> forgedWords = new ArrayList<>(access.encodedWordsLe());
            forgedWords.set(site, forgedWords.get(site) ^ 1);
            CodeAccessObservation forged = new CodeAccessObservation(access.resourceOrigin(),
                    access.functionName(), access.siteRole(), access.textRelativePc(),
                    access.imageOffset(), forgedWords, access.instructionChain(),
                    access.taskBaseOrigin(), access.effectiveDisplacement(),
                    access.accessWidthBytes(), access.direction(), access.accessRole());
            CodeMemberRelationCandidate forgedCandidate = new CodeMemberRelationCandidate(
                    valid.memberLabel(), valid.byteOffset(), valid.accessShape(),
                    valid.numericProof(), valid.semanticConfidence(), valid.verification(),
                    List.of(forged));
            assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                    CodeMemberRelationId.ATOMIC_FLAGS, CodeRelationStatus.MATCH,
                    List.of(forgedCandidate), List.of(), true, Optional.of(UInt64.fromBits(0))), "site=" + site);
        }
    }


    private static CodeMemberRelationCandidate atomicFlagsCandidate() {
        long displacement = 88;
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x9 = register(9, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w9 = register(9, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x10 = register(10, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w11 = register(11, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x19 = register(19, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x20 = register(20, Aarch64Instruction.Width.X64);
        List<Aarch64Instruction> chain = List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.MRS,
                        List.of(x20, new Aarch64Instruction.SystemRegister(
                                Aarch64Instruction.SystemRegisterName.SP_EL0))),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.MOV,
                        List.of(x19, x0)),
                new Aarch64Instruction(UInt64.fromBits(72), Aarch64Instruction.Mnemonic.LDR,
                        List.of(x9, memory(x20, displacement))),
                new Aarch64Instruction(UInt64.fromBits(76), Aarch64Instruction.Mnemonic.TBZ,
                        List.of(w9, new Aarch64Instruction.Immediate(0),
                                new Aarch64Instruction.PcTarget(UInt64.fromBits(100)))),
                new Aarch64Instruction(UInt64.fromBits(80), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x9, x19, new Aarch64Instruction.Immediate(displacement))),
                new Aarch64Instruction(UInt64.fromBits(84), Aarch64Instruction.Mnemonic.LDXR,
                        List.of(x10, memory(x9, 0))),
                new Aarch64Instruction(UInt64.fromBits(88), Aarch64Instruction.Mnemonic.ORR,
                        List.of(x10, x10, new Aarch64Instruction.Immediate(1))),
                new Aarch64Instruction(UInt64.fromBits(92), Aarch64Instruction.Mnemonic.STXR,
                        List.of(w11, x10, memory(x9, 0))),
                new Aarch64Instruction(UInt64.fromBits(96), Aarch64Instruction.Mnemonic.CBNZ,
                        List.of(w11, new Aarch64Instruction.PcTarget(UInt64.fromBits(84)))));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(160),
                List.of(), List.of());
        CodeAccessObservation observation = new CodeAccessObservation(origin, "copy_seccomp",
                "copy_seccomp", UInt64.fromBits(72), UInt64.fromBits(72),
                List.of(0xd5384114, 0xaa0003f3, 0xf9402e89, 0x360000c9, 0x91016269,
                        0xc85f7d2a, 0xb240014a, 0xc80b7d2a, 0x35ffffab),
                chain, "SP_EL0@40", displacement, 8, CodeAccessObservation.Direction.READ,
                "copy_seccomp.no_new_privs_bit0_test_set");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, List.of(
                "copy_seccomp.mrs_current", "copy_seccomp.mov_child",
                "copy_seccomp.load_atomic_flags", "copy_seccomp.test_bit0",
                "copy_seccomp.add_child_offset", "copy_seccomp.ldxr",
                "copy_seccomp.orr_bit0", "copy_seccomp.stxr", "copy_seccomp.retry"));
        return new CodeMemberRelationCandidate("atomic_flags", UInt64.fromBits(displacement),
                CodeAccessShape.MEMBER_VALUE, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, List.of(observation));
    }

    private static Aarch64Instruction.Memory memory(Aarch64Instruction.Register base,
            long displacement) {
        return new Aarch64Instruction.Memory(base, Optional.empty(), displacement,
                Aarch64Instruction.Addressing.OFFSET, false);
    }


    private static Aarch64Instruction.Register register(int number,
            Aarch64Instruction.Width width) {
        return new Aarch64Instruction.Register(number, width, Aarch64Instruction.Role.GENERAL,
                Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none());
    }

    private static CodeMemberRelationCandidate prioCandidate() {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w0 = register(0, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register w8 = register(8, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x30 = register(30, Aarch64Instruction.Width.X64);
        List<Aarch64Instruction> instructions = List.of(
                new Aarch64Instruction(UInt64.fromBits(64),
                        Aarch64Instruction.Mnemonic.LDR, List.of(w8,
                        new Aarch64Instruction.Memory(x0, Optional.empty(), 0x84,
                                Aarch64Instruction.Addressing.OFFSET, false))),
                new Aarch64Instruction(UInt64.fromBits(68),
                        Aarch64Instruction.Mnemonic.SUB,
                        List.of(w0, w8, new Aarch64Instruction.Immediate(100))),
                new Aarch64Instruction(UInt64.fromBits(72),
                        Aarch64Instruction.Mnemonic.RET, List.of(x30)));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        CodeAccessObservation observation = new CodeAccessObservation(origin,
                "task_prio", "task_prio", UInt64.fromBits(64), UInt64.fromBits(1_064),
                List.of(0xb9408408, 0x51019100, 0xd65f03c0), instructions,
                "ENTRY_X0@40", 0x84, 4, CodeAccessObservation.Direction.READ,
                "task_prio.return_sub_immediate");
        return new CodeMemberRelationCandidate("prio", UInt64.fromBits(0x84),
                CodeAccessShape.MEMBER_VALUE,
                new CodeNumericProof(true, true, true, true,
                        List.of("task_prio.load_to_return")),
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED,
                List.of(observation));
    }

    private static CodeMemberRelationCandidate remapPrio(CodeMemberRelationCandidate candidate,
            long anchor, List<Aarch64Instruction> chain) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(),
                UInt64.fromBits(anchor + old.textRelativePc().toBits()), old.encodedWordsLe(),
                chain, old.taskBaseOrigin(), old.effectiveDisplacement(),
                old.accessWidthBytes(), old.direction(), old.accessRole());
        return withObservations(candidate, List.of(replacement));
    }

    private static CodeMemberRelationCandidate withObservations(
            CodeMemberRelationCandidate candidate, List<CodeAccessObservation> observations) {
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), observations, candidate.symbolEvidence());
    }

    private static CodeMemberRelationResult usableResult(CodeMemberRelationId id,
            CodeMemberRelationCandidate candidate, long anchor) {
        return new CodeMemberRelationResult(id, CodeRelationStatus.MATCH, List.of(candidate),
                List.of(), true, Optional.of(UInt64.fromBits(anchor)));
    }

    private static void assertSharedMappingInvalid(CodeMemberRelationCandidate candidate,
            long anchor) {
        ModelConstructionException failure = assertThrows(ModelConstructionException.class,
                () -> usableResult(candidate.memberLabel().equals("pi_waiters")
                        ? CodeMemberRelationId.PI_WAITERS : CodeMemberRelationId.PRIO,
                        candidate, anchor));
        assertEquals(ModelConstructionException.Reason.INVALID_VALUE, failure.reason());
        assertEquals("usableRelationTextImageOffsetEvidence", failure.fieldName());
    }

    private static CodeMemberRelationCandidate piWaitersCandidate(long callerPc,
            long callerImageOffset, long targetImageOffset, long targetPc) {
        return piWaitersCandidate(callerPc, callerImageOffset, targetImageOffset, targetPc, 1L);
    }

    private static CodeMemberRelationCandidate piWaitersCandidate(long callerPc,
            long callerImageOffset, long targetImageOffset, long targetPc, long displacement) {
        return piWaitersCandidate(callerPc, callerImageOffset, callerPc, callerImageOffset,
                targetImageOffset, targetPc, displacement);
    }

    private static CodeMemberRelationCandidate piWaitersCandidate(long callerPc,
            long callerImageOffset, long addPc, long addImageOffset,
            long targetImageOffset, long targetPc, long displacement) {
        Aarch64Instruction add = new Aarch64Instruction(UInt64.fromBits(addPc),
                Aarch64Instruction.Mnemonic.ADD, List.of(
                register(1, Aarch64Instruction.Width.X64),
                register(0, Aarch64Instruction.Width.X64),
                new Aarch64Instruction.Immediate(displacement)));
        Aarch64Instruction call = new Aarch64Instruction(UInt64.fromBits(addPc + 4),
                Aarch64Instruction.Mnemonic.BL,
                List.of(new Aarch64Instruction.PcTarget(UInt64.fromBits(targetPc))));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(1),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin,
                "rt_mutex_dequeue_pi", "rt_mutex_dequeue_pi", UInt64.fromBits(addPc),
                UInt64.fromBits(addImageOffset), List.of(
                        (int) (0x91000001L | ((displacement & 0xfffL) << 10)),
                        (int) (0x94000000L
                                | (((targetPc - (addPc + 4L)) / 4L) & 0x03ffffffL))),
                List.of(add, call), "ENTRY_X0@" + Long.toUnsignedString(callerPc, 16),
                displacement, 0, CodeAccessObservation.Direction.ADDRESS,
                "rt_mutex_dequeue_pi.rb_erase.x1_pi_waiters_address");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, List.of(
                "rt_mutex_dequeue_pi.entry_x0", "rt_mutex_dequeue_pi.add_pi_waiters",
                "rt_mutex_dequeue_pi.call_rb_erase"),
                CodeNumericProof.ProofScope.TARGET_CALL_PREFIX);
        return new CodeMemberRelationCandidate("pi_waiters", UInt64.fromBits(displacement),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.MEDIUM,
                CodeRelationVerification.CODE_INFERRED, List.of(access), List.of(
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.CALLER,
                        "rt_mutex_dequeue_pi", UInt64.fromBits(callerPc),
                        UInt64.fromBits(callerImageOffset), SymbolSource.CALLER_ASSERTION),
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.TARGET,
                        "rb_erase", UInt64.fromBits(targetPc),
                        UInt64.fromBits(targetImageOffset), SymbolSource.CALLER_ASSERTION)));
    }

    private static void assertInvalidUsablePiWaiters(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> usablePiWaiters(candidate));
    }

    private static CodeMemberRelationResult usablePiWaiters(
            CodeMemberRelationCandidate candidate) {
        CodeRelationSymbolEvidence caller = candidate.symbolEvidence().stream()
                .filter(evidence -> evidence.role() == CodeRelationSymbolEvidence.Role.CALLER)
                .findFirst().orElseThrow();
        long anchor = caller.imageOffset().toBits() - caller.textRelativePc().toBits();
        return new CodeMemberRelationResult(CodeMemberRelationId.PI_WAITERS,
                CodeRelationStatus.MATCH, List.of(candidate), List.of(), true,
                Optional.of(UInt64.fromBits(anchor)));
    }

    private static CodeMemberRelationCandidate withPiWaitersProof(
            CodeMemberRelationCandidate candidate, CodeNumericProof proof) {
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), proof, candidate.semanticConfidence(),
                candidate.verification(), candidate.observations(), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate withPiWaitersInstructions(
            CodeMemberRelationCandidate candidate, List<Aarch64Instruction> instructions) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(),
                old.encodedWordsLe(), instructions, old.taskBaseOrigin(),
                old.effectiveDisplacement(), old.accessWidthBytes(), old.direction(),
                old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate withPiWaitersTaskBaseOrigin(
            CodeMemberRelationCandidate candidate, String taskBaseOrigin) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(),
                old.encodedWordsLe(), old.instructionChain(), taskBaseOrigin,
                old.effectiveDisplacement(), old.accessWidthBytes(), old.direction(),
                old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate commCandidate(String targetName, boolean viaMove) {
        Aarch64Instruction.Register x1 = register(1, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction mrs = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.MRS, List.of(x8,
                new Aarch64Instruction.SystemRegister(
                        Aarch64Instruction.SystemRegisterName.SP_EL0)));
        Aarch64Instruction add = new Aarch64Instruction(UInt64.fromBits(68),
                Aarch64Instruction.Mnemonic.ADD, List.of(viaMove ? x8 : x1, x8,
                new Aarch64Instruction.Immediate(0x790)));
        Aarch64Instruction move = new Aarch64Instruction(UInt64.fromBits(72),
                Aarch64Instruction.Mnemonic.MOV, List.of(x1, x8));
        long callPc = viaMove ? 76 : 72;
        Aarch64Instruction call = new Aarch64Instruction(UInt64.fromBits(callPc),
                Aarch64Instruction.Mnemonic.BL,
                List.of(new Aarch64Instruction.PcTarget(UInt64.fromBits(128))));
        List<Aarch64Instruction> instructions = viaMove
                ? List.of(mrs, add, move, call) : List.of(mrs, add, call);
        List<Integer> words = viaMove
                ? List.of((int) 0xd5384108L, (int) 0x911e4108L,
                        (int) 0xaa0803e1L, (int) 0x9400000dL)
                : List.of((int) 0xd5384108L, (int) 0x911e4101L,
                        (int) 0x9400000eL);
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin,
                "bpf_get_current_comm", "bpf_get_current_comm", UInt64.fromBits(68),
                UInt64.fromBits(1_068), words, instructions, "SP_EL0@40", 0x790, 0,
                CodeAccessObservation.Direction.ADDRESS,
                "bpf_get_current_comm." + targetName + ".x1_address");
        ArrayList<String> sites = new ArrayList<>(List.of(
                "bpf_get_current_comm.mrs_sp_el0", "bpf_get_current_comm.add_comm"));
        if (viaMove) sites.add("bpf_get_current_comm.mov_x1");
        sites.add("bpf_get_current_comm.call_" + targetName);
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, sites,
                CodeNumericProof.ProofScope.TARGET_CALL_PREFIX);
        return new CodeMemberRelationCandidate("comm", UInt64.fromBits(0x790),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.MEDIUM,
                CodeRelationVerification.CODE_INFERRED, List.of(access), List.of(
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.CALLER,
                        "bpf_get_current_comm", UInt64.fromBits(64), UInt64.fromBits(1_064),
                        SymbolSource.CALLER_ASSERTION),
                new CodeRelationSymbolEvidence(CodeRelationSymbolEvidence.Role.TARGET,
                        targetName, UInt64.fromBits(128), UInt64.fromBits(1_128),
                        SymbolSource.CALLER_ASSERTION)));
    }

    private static CodeMemberRelationCandidate withCommProof(CodeMemberRelationCandidate candidate,
            List<String> sites) {
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, sites,
                CodeNumericProof.ProofScope.TARGET_CALL_PREFIX);
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), proof, candidate.semanticConfidence(),
                candidate.verification(), candidate.observations(), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate withCommSourceLength(
            CodeMemberRelationCandidate candidate, long sourceLength) {
        CodeAccessObservation old = candidate.observations().get(0);
        ResourceOrigin oldOrigin = old.resourceOrigin();
        ResourceOrigin replacementOrigin = new ResourceOrigin(oldOrigin.root(),
                oldOrigin.sourceKind(), oldOrigin.format(), oldOrigin.sourceOffset(),
                UInt64.fromBits(sourceLength), oldOrigin.steps(), oldOrigin.mappings());
        CodeAccessObservation replacement = new CodeAccessObservation(replacementOrigin,
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(),
                old.encodedWordsLe(), old.instructionChain(), old.taskBaseOrigin(),
                old.effectiveDisplacement(), old.accessWidthBytes(), old.direction(),
                old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate withCommInstructions(
            CodeMemberRelationCandidate candidate, List<Aarch64Instruction> instructions) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(),
                old.encodedWordsLe(), instructions, old.taskBaseOrigin(),
                old.effectiveDisplacement(), old.accessWidthBytes(), old.direction(),
                old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement), candidate.symbolEvidence());
    }

    private static CodeMemberRelationCandidate withCommWords(
            CodeMemberRelationCandidate candidate, List<Integer> words) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(), words,
                old.instructionChain(), old.taskBaseOrigin(), old.effectiveDisplacement(),
                old.accessWidthBytes(), old.direction(), old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement), candidate.symbolEvidence());
    }

    private static void assertInvalidUsableComm(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> usableComm(candidate));
    }

    private static CodeMemberRelationResult usableComm(CodeMemberRelationCandidate candidate) {
        return new CodeMemberRelationResult(CodeMemberRelationId.COMM,
                CodeRelationStatus.MATCH, List.of(candidate), List.of(), true,
                Optional.of(UInt64.fromBits(1_000)));
    }
    @Test void usableNormalPrioIndependentlyRejectsForgedLdrWordsAndProof() {
        List<Integer> validWords = List.of((int) 0xb9408008L, (int) 0xb9408409L,
                0x6b08013f, 0x54000040, (int) 0xb9008408L, (int) 0xd65f03c0L);
        CodeMemberRelationCandidate valid = normalPrioCandidate(validWords,
                normalPrioProofSites());
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.NORMAL_PRIO,
                CodeRelationStatus.MATCH, List.of(valid), List.of(), true, Optional.of(UInt64.fromBits(1000))));

        for (List<Integer> forged : List.of(
                replaceWord(validWords, 0, (int) 0xb9407c08L),
                replaceWord(validWords, 0, (int) 0xb9008008L),
                replaceWord(validWords, 1, (int) 0xb940840aL),
                replaceWord(validWords, 1, (int) 0xb9408429L))) {
            assertInvalidUsableNormalPrio(normalPrioCandidate(forged,
                    normalPrioProofSites()));
        }
        assertInvalidUsableNormalPrio(normalPrioCandidate(validWords, List.of(
                "rt_mutex_setprio.effective_prio_read",
                "rt_mutex_setprio.normal_baseline_read",
                "rt_mutex_setprio.effective_prio_write_from_normal")));
        ArrayList<String> extra = new ArrayList<>(normalPrioProofSites());
        extra.add("rt_mutex_setprio.unapproved");
        assertInvalidUsableNormalPrio(normalPrioCandidate(validWords, extra));

        CodeAccessObservation baseline = valid.observations().get(0);
        CodeAccessObservation peer = valid.observations().get(1);
        CodeAccessObservation write = valid.observations().get(2);
        CodeAccessObservation wrongOrigin = withTaskBaseOrigin(baseline, "ENTRY_X0@44");
        assertInvalidUsableNormalPrio(withNormalObservations(valid,
                List.of(wrongOrigin, peer, write)));
        assertInvalidUsableNormalPrio(withNormalObservations(valid, List.of(
                withTaskBaseOrigin(baseline, "ENTRY_X0@44"),
                withTaskBaseOrigin(peer, "ENTRY_X0@44"),
                withTaskBaseOrigin(write, "ENTRY_X0@44"))));
        CodeAccessObservation wrongPeerDirection = new CodeAccessObservation(
                peer.resourceOrigin(), peer.functionName(), peer.siteRole(), peer.textRelativePc(),
                peer.imageOffset(), peer.encodedWordsLe(), peer.instructionChain(),
                peer.taskBaseOrigin(), peer.effectiveDisplacement(), peer.accessWidthBytes(),
                CodeAccessObservation.Direction.WRITE, peer.accessRole());
        assertInvalidUsableNormalPrio(withNormalObservations(valid,
                List.of(baseline, wrongPeerDirection, write)));
        CodeAccessObservation wrongWriteDisplacement = new CodeAccessObservation(
                write.resourceOrigin(), write.functionName(), write.siteRole(),
                write.textRelativePc(), write.imageOffset(), write.encodedWordsLe(),
                write.instructionChain(), write.taskBaseOrigin(), 0x80,
                write.accessWidthBytes(), write.direction(), write.accessRole());
        assertInvalidUsableNormalPrio(withNormalObservations(valid,
                List.of(baseline, peer, wrongWriteDisplacement)));
    }

    private static List<String> normalPrioProofSites() {
        return List.of("rt_mutex_setprio.normal_baseline_read",
                "rt_mutex_setprio.effective_prio_read",
                "rt_mutex_setprio.effective_prio_write_from_normal");
    }

    private static List<Integer> replaceWord(List<Integer> words, int index, int replacement) {
        ArrayList<Integer> result = new ArrayList<>(words);
        result.set(index, replacement);
        return List.copyOf(result);
    }

    private static CodeMemberRelationCandidate normalPrioCandidate(List<Integer> words,
            List<String> proofSites) {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w8 = register(8, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register w9 = register(9, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register x30 = register(30, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Memory baselineMemory = new Aarch64Instruction.Memory(x0,
                Optional.empty(), 0x80, Aarch64Instruction.Addressing.OFFSET, false);
        Aarch64Instruction.Memory peerMemory = new Aarch64Instruction.Memory(x0,
                Optional.empty(), 0x84, Aarch64Instruction.Addressing.OFFSET, false);
        List<Aarch64Instruction> chain = List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.LDR,
                        List.of(w8, baselineMemory)),
                new Aarch64Instruction(UInt64.fromBits(68), Aarch64Instruction.Mnemonic.LDR,
                        List.of(w9, peerMemory)),
                new Aarch64Instruction(UInt64.fromBits(72), Aarch64Instruction.Mnemonic.CMP,
                        List.of(w9, w8)),
                new Aarch64Instruction(UInt64.fromBits(76), Aarch64Instruction.Mnemonic.B_COND,
                        List.of(new Aarch64Instruction.PcTarget(UInt64.fromBits(84)))),
                new Aarch64Instruction(UInt64.fromBits(80), Aarch64Instruction.Mnemonic.STR,
                        List.of(w8, peerMemory)),
                new Aarch64Instruction(UInt64.fromBits(84), Aarch64Instruction.Mnemonic.RET,
                        List.of(x30)));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation baseline = new CodeAccessObservation(origin, "rt_mutex_setprio",
                "rt_mutex_setprio", UInt64.fromBits(64), UInt64.fromBits(1_064), words, chain,
                "ENTRY_X0@40", 0x80, 4, CodeAccessObservation.Direction.READ,
                normalPrioProofSites().get(0));
        CodeAccessObservation peer = new CodeAccessObservation(origin, "rt_mutex_setprio",
                "rt_mutex_setprio", UInt64.fromBits(68), UInt64.fromBits(1_068), words, chain,
                "ENTRY_X0@40", 0x84, 4, CodeAccessObservation.Direction.READ,
                normalPrioProofSites().get(1));
        CodeAccessObservation write = new CodeAccessObservation(origin, "rt_mutex_setprio",
                "rt_mutex_setprio", UInt64.fromBits(80), UInt64.fromBits(1_080), words, chain,
                "ENTRY_X0@40", 0x84, 4, CodeAccessObservation.Direction.WRITE,
                normalPrioProofSites().get(2));
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, proofSites);
        return new CodeMemberRelationCandidate("normal_prio", UInt64.fromBits(0x80),
                CodeAccessShape.MEMBER_VALUE, proof, CodeSemanticConfidence.HIGH,
                CodeRelationVerification.CODE_INFERRED, List.of(baseline, peer, write));
    }

    private static void assertInvalidUsableNormalPrio(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.NORMAL_PRIO, CodeRelationStatus.MATCH,
                List.of(candidate), List.of(), true, Optional.of(UInt64.fromBits(1000))));
    }

    private static CodeMemberRelationCandidate withNormalObservations(
            CodeMemberRelationCandidate candidate, List<CodeAccessObservation> observations) {
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), observations, candidate.symbolEvidence());
    }

    private static CodeAccessObservation withTaskBaseOrigin(CodeAccessObservation observation,
            String taskBaseOrigin) {
        return new CodeAccessObservation(observation.resourceOrigin(),
                observation.functionName(), observation.siteRole(), observation.textRelativePc(),
                observation.imageOffset(), observation.encodedWordsLe(),
                observation.instructionChain(), taskBaseOrigin,
                observation.effectiveDisplacement(), observation.accessWidthBytes(),
                observation.direction(), observation.accessRole());
    }


    @Test void usablePiLockRejectsForgedRawTypedSourceAndProofChains() {
        CodeMemberRelationCandidate valid = piLockCandidate();
        assertDoesNotThrow(() -> new CodeMemberRelationResult(CodeMemberRelationId.PI_LOCK,
                CodeRelationStatus.MATCH, List.of(valid), List.of(), true, Optional.of(UInt64.fromBits(1000))));
        CodeAccessObservation access = valid.observations().get(0);
        List<Aarch64Instruction> chain = access.instructionChain();
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x1 = register(1, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x9 = register(9, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w1 = register(1, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register w2 = register(2, Aarch64Instruction.Width.W32);

        assertInvalidUsablePiLock(withPiLockAccess(valid,
                List.of((int) 0x914a8008L, (int) 0x88e17d02L), chain,
                access.taskBaseOrigin()));
        assertInvalidUsablePiLock(withPiLockAccess(valid,
                List.of((int) 0x910a8008L, (int) 0x88e37d02L), chain,
                access.taskBaseOrigin()));
        assertInvalidUsablePiLock(withPiLockAccess(valid, access.encodedWordsLe(), List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x8, x1, new Aarch64Instruction.Immediate(0x2a0))),
                chain.get(1)), access.taskBaseOrigin()));
        assertInvalidUsablePiLock(withPiLockAccess(valid, access.encodedWordsLe(), List.of(
                chain.get(0), new Aarch64Instruction(UInt64.fromBits(68),
                        Aarch64Instruction.Mnemonic.CASA, List.of(w1, w2,
                        new Aarch64Instruction.Memory(x9, Optional.empty(), 0,
                                Aarch64Instruction.Addressing.OFFSET, false)))),
                access.taskBaseOrigin()));
        assertInvalidUsablePiLock(withPiLockAccess(valid, access.encodedWordsLe(), List.of(
                new Aarch64Instruction(UInt64.fromBits(64), Aarch64Instruction.Mnemonic.ADD,
                        List.of(x8, x0, new Aarch64Instruction.Immediate(0x2a0))),
                chain.get(1)), "ENTRY_X0@44"));

        ArrayList<String> extra = new ArrayList<>(valid.numericProof().corroboratingSites());
        extra.add("rt_mutex_adjust_prio_chain.unapproved");
        assertInvalidUsablePiLock(withPiLockProof(valid, extra));
        ArrayList<String> reordered = new ArrayList<>(valid.numericProof().corroboratingSites());
        java.util.Collections.swap(reordered, 0, 1);
        assertInvalidUsablePiLock(withPiLockProof(valid, reordered));
    }

    private static CodeMemberRelationCandidate piLockCandidate() {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x8 = register(8, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register w1 = register(1, Aarch64Instruction.Width.W32);
        Aarch64Instruction.Register w2 = register(2, Aarch64Instruction.Width.W32);
        Aarch64Instruction add = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.ADD,
                List.of(x8, x0, new Aarch64Instruction.Immediate(0x2a0)));
        Aarch64Instruction casa = new Aarch64Instruction(UInt64.fromBits(68),
                Aarch64Instruction.Mnemonic.CASA, List.of(w1, w2,
                new Aarch64Instruction.Memory(x8, Optional.empty(), 0,
                        Aarch64Instruction.Addressing.OFFSET, false)));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin,
                "rt_mutex_adjust_prio_chain", "rt_mutex_adjust_prio_chain",
                UInt64.fromBits(68), UInt64.fromBits(1_068),
                List.of((int) 0x910a8008L, (int) 0x88e17d02L), List.of(add, casa),
                "ENTRY_X0@40", 0x2a0, 4, CodeAccessObservation.Direction.READ_WRITE,
                "rt_mutex_adjust_prio_chain.pi_lock.casa_acquire");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, List.of(
                "rt_mutex_adjust_prio_chain.entry_x0",
                "rt_mutex_adjust_prio_chain.add_pi_lock",
                "rt_mutex_adjust_prio_chain.casa_acquire"));
        return new CodeMemberRelationCandidate("pi_lock", UInt64.fromBits(0x2a0),
                CodeAccessShape.MEMBER_ADDRESS, proof, CodeSemanticConfidence.MEDIUM,
                CodeRelationVerification.CODE_INFERRED, List.of(access));
    }

    private static CodeMemberRelationCandidate withPiLockAccess(
            CodeMemberRelationCandidate candidate, List<Integer> words,
            List<Aarch64Instruction> instructions, String taskBaseOrigin) {
        CodeAccessObservation old = candidate.observations().get(0);
        CodeAccessObservation replacement = new CodeAccessObservation(old.resourceOrigin(),
                old.functionName(), old.siteRole(), old.textRelativePc(), old.imageOffset(), words,
                instructions, taskBaseOrigin, old.effectiveDisplacement(),
                old.accessWidthBytes(), old.direction(), old.accessRole());
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(replacement));
    }

    private static CodeMemberRelationCandidate withPiLockProof(
            CodeMemberRelationCandidate candidate, List<String> sites) {
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true, sites);
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), proof, candidate.semanticConfidence(),
                candidate.verification(), candidate.observations());
    }

    private static void assertInvalidUsablePiLock(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PI_LOCK, CodeRelationStatus.MATCH,
                List.of(candidate), List.of(), true, Optional.of(UInt64.fromBits(1000))));
    }


    @Test void usableSchedTaskGroupRejectsEveryForgedPublicProofFacet() {
        CodeMemberRelationCandidate valid = schedTaskGroupCandidate();
        assertDoesNotThrow(() -> usableSchedTaskGroup(valid));

        assertInvalidUsableSched(new CodeMemberRelationCandidate(valid.memberLabel(),
                valid.byteOffset(), valid.accessShape(), valid.numericProof(),
                CodeSemanticConfidence.HIGH, valid.verification(), valid.observations()));

        CodeAccessObservation access = valid.observations().get(0);
        assertInvalidUsableSched(withSchedObservation(valid, new CodeAccessObservation(
                access.resourceOrigin(), "other_function", access.siteRole(),
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                access.instructionChain(), access.taskBaseOrigin(), access.effectiveDisplacement(),
                access.accessWidthBytes(), access.direction(), access.accessRole())));
        assertInvalidUsableSched(withSchedObservation(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), "other_site",
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                access.instructionChain(), access.taskBaseOrigin(), access.effectiveDisplacement(),
                access.accessWidthBytes(), access.direction(), access.accessRole())));

        assertInvalidUsableSched(new CodeMemberRelationCandidate(valid.memberLabel(),
                UInt64.fromBits(0x128), valid.accessShape(), valid.numericProof(),
                valid.semanticConfidence(), valid.verification(), valid.observations()));
        assertInvalidUsableSched(withSchedObservation(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                access.instructionChain(), access.taskBaseOrigin(), 0x128,
                access.accessWidthBytes(), access.direction(), access.accessRole())));

        assertInvalidUsableSched(withSchedObservation(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), List.of((int) 0xf9009401L),
                access.instructionChain(), access.taskBaseOrigin(), access.effectiveDisplacement(),
                access.accessWidthBytes(), access.direction(), access.accessRole())));
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x1 = register(1, Aarch64Instruction.Width.X64);
        Aarch64Instruction typedMismatch = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.STR, List.of(x1, new Aarch64Instruction.Memory(
                        x0, Optional.empty(), 0x128, Aarch64Instruction.Addressing.OFFSET, false)));
        assertInvalidUsableSched(withSchedObservation(valid, new CodeAccessObservation(
                access.resourceOrigin(), access.functionName(), access.siteRole(),
                access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(),
                List.of(typedMismatch), access.taskBaseOrigin(), access.effectiveDisplacement(),
                access.accessWidthBytes(), access.direction(), access.accessRole())));

        for (CodeNumericProof proof : List.of(
                new CodeNumericProof(false, true, true, true,
                        List.of("sched_change_group.pointer_store")),
                new CodeNumericProof(true, false, true, true,
                        List.of("sched_change_group.pointer_store")),
                new CodeNumericProof(true, true, false, true,
                        List.of("sched_change_group.pointer_store")),
                new CodeNumericProof(true, true, true, false,
                        List.of("sched_change_group.pointer_store")),
                new CodeNumericProof(true, true, true, true,
                        List.of("sched_change_group.pointer_store"),
                        CodeNumericProof.ProofScope.TARGET_CALL_PREFIX),
                new CodeNumericProof(true, true, true, true, List.of()),
                new CodeNumericProof(true, true, true, true, List.of(
                        "sched_change_group.pointer_store", "unexpected_site")))) {
            assertInvalidUsableSched(new CodeMemberRelationCandidate(valid.memberLabel(),
                    valid.byteOffset(), valid.accessShape(), proof, valid.semanticConfidence(),
                    valid.verification(), valid.observations()));
        }
    }

    private static CodeMemberRelationCandidate schedTaskGroupCandidate() {
        Aarch64Instruction.Register x0 = register(0, Aarch64Instruction.Width.X64);
        Aarch64Instruction.Register x1 = register(1, Aarch64Instruction.Width.X64);
        Aarch64Instruction store = new Aarch64Instruction(UInt64.fromBits(64),
                Aarch64Instruction.Mnemonic.STR, List.of(x1, new Aarch64Instruction.Memory(
                        x0, Optional.empty(), 0x120, Aarch64Instruction.Addressing.OFFSET, false)));
        ArtifactSource source = () -> { throw new java.io.IOException("not opened"); };
        ResourceOrigin origin = new ResourceOrigin(source, SourceKind.ARM64_IMAGE,
                DetectedFormat.ARM64_IMAGE, UInt64.fromBits(0), UInt64.fromBits(4096),
                List.of(), List.of());
        CodeAccessObservation access = new CodeAccessObservation(origin, "sched_change_group",
                "sched_change_group", UInt64.fromBits(64), UInt64.fromBits(1_064),
                List.of((int) 0xf9009001L), List.of(store), "ENTRY_X0@40", 0x120, 8,
                CodeAccessObservation.Direction.WRITE, "sched_change_group.pointer_store");
        CodeNumericProof proof = new CodeNumericProof(true, true, true, true,
                List.of("sched_change_group.pointer_store"));
        return new CodeMemberRelationCandidate("sched_task_group", UInt64.fromBits(0x120),
                CodeAccessShape.MEMBER_VALUE, proof, CodeSemanticConfidence.MEDIUM,
                CodeRelationVerification.CODE_INFERRED, List.of(access));
    }

    private static CodeMemberRelationCandidate withSchedObservation(
            CodeMemberRelationCandidate candidate, CodeAccessObservation observation) {
        return new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(),
                candidate.accessShape(), candidate.numericProof(), candidate.semanticConfidence(),
                candidate.verification(), List.of(observation), candidate.symbolEvidence());
    }

    private static void usableSchedTaskGroup(CodeMemberRelationCandidate candidate) {
        new CodeMemberRelationResult(CodeMemberRelationId.SCHED_TASK_GROUP,
                CodeRelationStatus.MATCH, List.of(candidate), List.of(), true, Optional.of(UInt64.fromBits(1000)));
    }

    private static void assertInvalidUsableSched(CodeMemberRelationCandidate candidate) {
        assertThrows(ModelConstructionException.class, () -> usableSchedTaskGroup(candidate));
    }


}
