package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderSelection;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder.*;
import static org.junit.jupiter.api.Assertions.*;

final class DirectBuiltinCodeRuleExecutionTest {
    private static Register x(int number) { return Register.plain(number, Width.X64, Role.GENERAL); }
    private static Register w(int number) { return Register.plain(number, Width.W32, Role.GENERAL); }
    private static FixtureDecoderFactory.Word word(long pc, int raw, Mnemonic mnemonic, Operand... operands) {
        return new FixtureDecoderFactory.Word(raw, new Instruction(pc, mnemonic, List.of(operands)));
    }
    @Test void seccompDefaultBuiltinReturnsModeLoadedFromCurrentTask() {
        var result = legacy(Map.of(
                64L, word(64, 0xd5384108, Mnemonic.MRS, x(8), new SystemRegister(SystemRegisterName.SP_EL0)),
                68L, word(68, 0xb9486100, Mnemonic.LDR, w(0), new Memory(x(8), null, 0x860, Addressing.OFFSET, false)),
                72L, word(72, 0xd65f03c0, Mnemonic.RET, x(30))),
                "ffff000000000040 T prctl_get_seccomp\n", "seccomp");
        assertTrue(result.usable(), result.toString());
        assertEquals(0x860, result.candidates().get(0).value().value().toBits());
        var observation = ((CandidateEvidence) result.candidates().get(0).evidence().get(0)).codeRule().orElseThrow();
        assertEquals(CodeMemberRelationId.SECCOMP, observation.builtinProof().orElseThrow().id());
    }

    @Test void builtinAndCallerReusingPiWaitersProofDoNotCountAsIndependentRecipes() {
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                64L, word(64, 0x9101e001, Mnemonic.ADD, x(1), x(0), new Immediate(120)),
                68L, word(68, 0x94000021, Mnemonic.BL, new PcTarget(200)),
                72L, word(72, 0xd65f03c0, Mnemonic.RET, x(30)));
        byte[] bytes = new byte[256];
        ByteBuffer image = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, bytes.length); image.putInt(56, 0x644d5241);
        words.forEach((pc, value) -> image.putInt(pc.intValue(), value.raw()));
        AtomicInteger sourceCloses = new AtomicInteger(), opens = new AtomicInteger(), closes = new AtomicInteger();
        var sources = List.of(KernelSource.arm64Image(source(bytes, sourceCloses)),
                KernelSource.systemMap(source(("ffff000000000000 T _text\n"
                        + "ffff000000000040 T rt_mutex_dequeue_pi\nffff0000000000c8 T rb_erase\n")
                        .getBytes(StandardCharsets.US_ASCII), sourceCloses)));
        var query = new FactQuery.MemberOffset(FactScope.kernelImage(), "task_struct", List.of("pi_waiters"),
                new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2),
                ProviderSelection.of(ProviderKind.ARM64_DISASSEMBLY));
        var rule = CodeRules.memberOffset("task_struct", "pi_waiters", CodePatterns.callArgumentAddress(
                "rt_mutex_dequeue_pi", CodePatterns.argument(0), "rb_erase", 1));
        FixtureDecoderFactory.CURRENT.set(new FixtureDecoderFactory.Fixture(words, opens, closes));
        try {
            var report = KernelExtractors.withCodeRules(CodeRules.builtin(), rule).extract(sources, query);
            var result = report.result(query);
            assertEquals(1, result.candidates().size()); assertEquals(2, result.candidates().get(0).evidence().size());
            assertEquals(VerificationLevel.SINGLE_SOURCE, result.candidates().get(0).evidenceLevel());
            assertFalse(result.candidates().get(0).policySatisfied()); assertFalse(result.usable());
            var merged = (ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(AnalysisRequest.of(query), List.of(report));
            assertFalse(merged.report().result(query).usable());
            assertEquals(VerificationLevel.SINGLE_SOURCE, merged.report().result(query).candidates().get(0).evidenceLevel());
            assertEquals(2, sourceCloses.get()); assertEquals(opens.get(), closes.get());
        } finally { FixtureDecoderFactory.CURRENT.remove(); }
    }

    @Test void normalPrioDefaultBuiltinUsesDynamicOffsetsAndRejectsContradictoryRawLoad() {
        for (int offset : List.of(0, 128, 0x3ffc)) {
            int peer = offset == 0 ? 4 : 0;
            Map<Long, FixtureDecoderFactory.Word> words = new LinkedHashMap<>(Map.of(
                64L, word(64, 0xb9400008 | (offset / 4 << 10), Mnemonic.LDR, w(8), new Memory(x(0), null, offset, Addressing.OFFSET, false)),
                68L, word(68, 0xb9400009 | (peer / 4 << 10), Mnemonic.LDR, w(9), new Memory(x(0), null, peer, Addressing.OFFSET, false)),
                72L, word(72, 0x6b08013f, Mnemonic.CMP, w(9), w(8)),
                76L, word(76, 0x54000040, Mnemonic.B_COND, new PcTarget(84)),
                80L, word(80, 0xb9000008 | (peer / 4 << 10), Mnemonic.STR, w(8), new Memory(x(0), null, peer, Addressing.OFFSET, false)),
                84L, word(84, 0xd65f03c0, Mnemonic.RET, x(30))));
            var result = legacy(words, "ffff000000000040 T rt_mutex_setprio\n", "normal_prio");
            assertTrue(result.usable(), result.toString());
            assertEquals(offset, result.candidates().get(0).value().value().toBits());
            words.put(64L, word(64, 0xb9400008 | ((offset == 0 ? 4 : 0) / 4 << 10), Mnemonic.LDR, w(8), new Memory(x(0), null, offset, Addressing.OFFSET, false)));
            var rejected = legacy(words, "ffff000000000040 T rt_mutex_setprio\n", "normal_prio");
            assertFalse(rejected.usable()); assertTrue(rejected.candidates().isEmpty()); assertFalse(rejected.complete());
        }
    }
    @Test void piLockDefaultBuiltinProvesDynamicAtomicMemberAddress() {
        for (int offset : List.of(0, 1, 4095)) {
            var words = Map.of(
                64L, word(64, 0x91000008 | (offset << 10), Mnemonic.ADD, x(8), x(0), new Immediate(offset)),
                68L, word(68, 0x88e17d02, Mnemonic.CASA, w(1), w(2), new Memory(x(8), null, 0, Addressing.OFFSET, false)),
                72L, word(72, 0xd65f03c0, Mnemonic.RET, x(30)));
            var result = legacy(words, "ffff000000000040 T rt_mutex_adjust_prio_chain\n", "pi_lock");
            assertTrue(result.usable(), result.toString());
            assertEquals(offset, result.candidates().get(0).value().value().toBits());
        }
    }
    @Test void schedTaskGroupDefaultBuiltinUsesExactWholeFunctionStoreCensus() {
        for (int offset : List.of(0, 8, 0x7ff8)) {
            var words = Map.of(
                64L, word(64, 0xf9000001 | (offset / 8 << 10), Mnemonic.STR, x(1), new Memory(x(0), null, offset, Addressing.OFFSET, false)),
                68L, word(68, 0xd65f03c0, Mnemonic.RET, x(30)));
            var result = legacy(words, "ffff000000000040 T sched_change_group\n", "sched_task_group");
            assertTrue(result.usable(), result.toString());
            assertEquals(offset, result.candidates().get(0).value().value().toBits());
        }
    }
    @Test void piTopTaskDefaultBuiltinProvesEntryArgumentDonorAndNoDonorIsNoMatch() {
        for (int offset : List.of(0, 8, 0x7ff8)) {
            Map<Long, FixtureDecoderFactory.Word> words = new LinkedHashMap<>(Map.of(
                64L, word(64, 0xf9400008 | (offset / 8 << 10), Mnemonic.LDR, x(8), new Memory(x(0), null, offset, Addressing.OFFSET, false)),
                68L, word(68, 0xaa0103e9, Mnemonic.MOV, x(9), x(1)),
                72L, word(72, 0xf9000009 | (offset / 8 << 10), Mnemonic.STR, x(9), new Memory(x(0), null, offset, Addressing.OFFSET, false)),
                76L, word(76, 0xd65f03c0, Mnemonic.RET, x(30))));
            var result = legacy(words, "ffff000000000040 T rt_mutex_setprio\n", "pi_top_task");
            assertTrue(result.usable(), result.toString());
            assertEquals(offset, result.candidates().get(0).value().value().toBits());
            words.put(68L, word(68, 0xaa0203e9, Mnemonic.MOV, x(9), x(2)));
            var noDonor = legacy(words, "ffff000000000040 T rt_mutex_setprio\n", "pi_top_task");
            assertEquals(FactState.NO_CANDIDATE, noDonor.state());
            assertTrue(noDonor.complete()); assertFalse(noDonor.usable()); assertTrue(noDonor.candidates().isEmpty());
        }
    }
    @Test void defaultBuiltinExecutesSpecializedPrioProofAndEmptyRulesDisableIt() {
        var result = call(null, 132);
        assertTrue(result.usable(), result.toString());
        assertEquals(132, result.candidates().get(0).value().value().toBits());
        var evidence = assertInstanceOf(CandidateEvidence.class, result.candidates().get(0).evidence().get(0));
        var rule = evidence.codeRule().orElseThrow();
        assertTrue(rule.builtin());
        assertTrue(rule.builtinProof().orElseThrow().usable());
        assertEquals(CodeMemberRelationId.PRIO, rule.builtinProof().orElseThrow().id());
        assertEquals(List.of(0x100L, 0x104L, 0x108L), rule.instructions().stream()
                .map(record -> record.textRelativePc().toBits()).collect(java.util.stream.Collectors.toList()));
        assertTrue(rule.instructions().stream().allMatch(record -> record.textRelativePc().equals(record.imageOffset())));
        var disabled = call(KernelExtractors.withCodeRules(), 132);
        assertEquals(FactState.UNSUPPORTED, disabled.state());
        assertFalse(disabled.usable());
    }
    @Test void builtinAndCallerDescriptionsKeepIndependentRecipesAndConflicts() {
        var custom = CodeRules.memberOffset("task_struct", "prio", CodePatterns.returnedLoad(
                "prio_field", CodePatterns.argument(0), ScalarWidth.U32));
        for (int customOffset : List.of(132, 136)) {
            var result = call(KernelExtractors.withCodeRules(CodeRules.builtin(), custom), customOffset);
            if (customOffset == 132) {
                assertTrue(result.usable(), result.toString());
                assertEquals(Set.of(true, false), result.candidates().get(0).evidence().stream()
                        .map(item -> ((CandidateEvidence) item).codeRule().orElseThrow().builtin())
                        .collect(java.util.stream.Collectors.toSet()));
            } else { assertEquals(FactState.CONFLICT, result.state()); assertEquals(2, result.candidates().size()); }
        }
        var onlyCaller = call(KernelExtractors.withCodeRules(custom), 132);
        assertTrue(onlyCaller.usable());
        assertTrue(onlyCaller.candidates().get(0).evidence().stream().allMatch(item ->
                !((CandidateEvidence) item).codeRule().orElseThrow().builtin()));
    }
    private static FactResult<FactValue.OffsetValue> call(KernelExtractor configured, int customOffset) {
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                0x100L, word(0x100, 0xb9408408, Mnemonic.LDR, w(8), new Memory(x(0), null, 132, Addressing.OFFSET, false)),
                0x104L, word(0x104, 0x51019100, Mnemonic.SUB, w(0), w(8), new Immediate(100)),
                0x108L, word(0x108, 0xd65f03c0, Mnemonic.RET, x(30)),
                0x140L, word(0x140, 0xb9400000 | (customOffset / 4 << 10), Mnemonic.LDR, w(0),
                        new Memory(x(0), null, customOffset, Addressing.OFFSET, false)),
                0x144L, word(0x144, 0xd65f03c0, Mnemonic.RET, x(30)));
        byte[] image = new byte[512];
        ByteBuffer output = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        output.putLong(16, image.length); output.putInt(56, 0x644d5241);
        words.forEach((pc, value) -> output.putInt(pc.intValue(), value.raw()));
        AtomicInteger sourceCloses = new AtomicInteger(), opens = new AtomicInteger(), closes = new AtomicInteger();
        List<KernelSource> sources = List.of(KernelSource.arm64Image(source(image, sourceCloses)),
                KernelSource.systemMap(source(("ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                        + "ffff000000000140 T prio_field\n").getBytes(StandardCharsets.US_ASCII), sourceCloses)));
        var query = FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
        FixtureDecoderFactory.CURRENT.set(new FixtureDecoderFactory.Fixture(words, opens, closes));
        try {
            var report = configured == null ? KernelExtractors.extract(sources, query) : configured.extract(sources, query);
            assertEquals(2, sourceCloses.get()); assertEquals(opens.get(), closes.get());
            if (report.result(query).state() == FactState.UNSUPPORTED) assertEquals(0, opens.get());
            else assertTrue(opens.get() > 0);
            return report.result(query);
        } finally { FixtureDecoderFactory.CURRENT.remove(); }
    }
    @Test void existingPackedPidAndTgidFormsReachTheirSpecializedProofs() {
        var shifted = new Register(9, Width.X64, Role.GENERAL, new Shift(ShiftKind.LSL, 32), Extend.none());
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                64L, word(64, 0xd5384108, Mnemonic.MRS, x(8), new SystemRegister(SystemRegisterName.SP_EL0)),
                68L, word(68, 0xb40000a8, Mnemonic.CBZ, x(8), new PcTarget(88)),
                72L, word(72, 0xb9461d09, Mnemonic.LDR, w(9), new Memory(x(8), null, 0x61c, Addressing.OFFSET, false)),
                76L, word(76, 0xb9861908, Mnemonic.LDRSW, x(8), new Memory(x(8), null, 0x618, Addressing.OFFSET, false)),
                80L, word(80, 0xaa098100, Mnemonic.ORR, x(0), x(8), shifted),
                84L, word(84, 0xd65f03c0, Mnemonic.RET, x(30)),
                88L, word(88, 0x928002a0, Mnemonic.MOVN, x(0), new MoveWideImmediate(21, 0)),
                92L, word(92, 0xd65f03c0, Mnemonic.RET, x(30)));
        for (String member : List.of("pid", "tgid")) {
            var result = legacy(words, "ffff000000000040 T bpf_get_current_pid_tgid\n", member);
            assertTrue(result.usable(), result.toString());
            assertEquals(member.equals("pid") ? 0x618 : 0x61c, result.candidates().get(0).value().value().toBits());
        }
    }
    @Test void existingCredReleaseStoreProofAndProvisionalCandidateRemainVisible() {
        Map<Long, FixtureDecoderFactory.Word> words = new LinkedHashMap<>(Map.of(
                64L, word(64, 0xd5384114, Mnemonic.MRS, x(20), new SystemRegister(SystemRegisterName.SP_EL0)),
                68L, word(68, 0xf943c288, Mnemonic.LDR, x(8), new Memory(x(20), null, 0x780, Addressing.OFFSET, false)),
                72L, word(72, 0x911e0288, Mnemonic.ADD, x(8), x(20), new Immediate(0x780)),
                76L, word(76, 0xc89ffd15, Mnemonic.STLR, x(21), new Memory(x(8), null, 0, Addressing.OFFSET, false)),
                80L, word(80, 0xd65f03c0, Mnemonic.RET, x(30)),
                84L, word(84, 0xd5384108, Mnemonic.MRS, x(8), new SystemRegister(SystemRegisterName.SP_EL0)),
                88L, word(88, 0xf943c114, Mnemonic.LDR, x(20), new Memory(x(8), null, 0x780, Addressing.OFFSET, false)),
                92L, word(92, 0xd65f03c0, Mnemonic.RET, x(30))));
        String symbols = "ffff000000000040 T commit_creds\nffff000000000054 T prepare_creds\n";
        var complete = legacy(words, symbols, "cred");
        assertTrue(complete.usable(), complete.toString());
        assertEquals(0x780, complete.candidates().get(0).value().value().toBits());
        words.put(80L, word(80, 0x9400001e, Mnemonic.BL, new PcTarget(200)));
        var partial = legacy(words, symbols, "cred");
        assertFalse(partial.complete(), partial.toString());
        assertFalse(partial.usable());
        assertEquals(1, partial.candidates().size(), partial.toString());
        assertEquals(0x780, partial.candidates().get(0).value().value().toBits());
        var proof = ((CandidateEvidence) partial.candidates().get(0).evidence().get(0))
                .codeRule().orElseThrow().builtinProof().orElseThrow();
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, proof.status());
    }
    @Test void migratedRealCredUsesTheOriginalAcquirePointerReturnProof() {
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                64L, word(64, 0x9104800a, Mnemonic.ADD, x(10), x(0), new Immediate(0x120)),
                68L, word(68, 0xc8dffd53, Mnemonic.LDAR, x(19), new Memory(x(10), null, 0, Addressing.OFFSET, false)),
                72L, word(72, 0xaa1303e0, Mnemonic.MOV, x(0), x(19)),
                76L, word(76, 0xd65f03c0, Mnemonic.RET, x(30)));
        var result = legacy(words, "ffff000000000040 T get_task_cred\n", "real_cred");
        assertTrue(result.usable(), result.toString());
        assertEquals(0x120, result.candidates().get(0).value().value().toBits());
        var proof = ((CandidateEvidence) result.candidates().get(0).evidence().get(0))
                .codeRule().orElseThrow().builtinProof().orElseThrow();
        assertEquals(CodeMemberRelationId.REAL_CRED, proof.id()); assertTrue(proof.usable());
        var candidate = proof.candidates().get(0);
        var access = candidate.observations().get(0);
        for (String falseOrigin : List.of("ENTRY_X0@44", "ENTRY_X0@garbage")) {
            var spoofed = new CodeAccessObservation(access.resourceOrigin(), access.functionName(), access.siteRole(),
                    access.textRelativePc(), access.imageOffset(), access.encodedWordsLe(), access.instructionChain(),
                    falseOrigin, access.effectiveDisplacement(), access.accessWidthBytes(), access.direction(), access.accessRole());
            var changed = new CodeMemberRelationCandidate(candidate.memberLabel(), candidate.byteOffset(), candidate.accessShape(),
                    candidate.numericProof(), candidate.semanticConfidence(), candidate.verification(), List.of(spoofed), candidate.symbolEvidence());
            assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(proof.id(), proof.status(),
                    List.of(changed), proof.diagnostics(), true, proof.textImageOffsetEvidence()));
        }
    }
    @Test void migratedPiBlockedOnPreservesDirectWaiterAndTaskArguments() {
        var result = legacy(Map.of(
                64L, word(64, 0xf903c041, Mnemonic.STR, x(1), new Memory(x(2), null, 0x780, Addressing.OFFSET, false)),
                68L, word(68, 0xd65f03c0, Mnemonic.RET, x(30))),
                "ffff000000000040 T task_blocks_on_rt_mutex\n", "pi_blocked_on");
        assertTrue(result.usable(), result.toString());
        assertEquals(0x780, result.candidates().get(0).value().value().toBits());
        var proof = ((CandidateEvidence) result.candidates().get(0).evidence().get(0))
                .codeRule().orElseThrow().builtinProof().orElseThrow();
        assertEquals(CodeMemberRelationId.PI_BLOCKED_ON, proof.id());
        assertEquals("ENTRY_X2@40", proof.candidates().get(0).observations().get(0).taskBaseOrigin());
    }
    @Test void providerBackedCommKeepsActualSymbolDependenciesAndMediumConfidence() {
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                64L, word(64, 0xd5384108, Mnemonic.MRS, x(8), new SystemRegister(SystemRegisterName.SP_EL0)),
                68L, word(68, 0x9100c101, Mnemonic.ADD, x(1), x(8), new Immediate(48)),
                72L, word(72, 0x94000020, Mnemonic.BL, new PcTarget(200)),
                76L, word(76, 0xd65f03c0, Mnemonic.RET, x(30)));
        var result = legacy(words, "ffff000000000040 T bpf_get_current_comm\nffff0000000000c8 T strncpy\n", "comm");
        assertTrue(result.usable(), result.toString()); assertEquals(48, result.candidates().get(0).value().value().toBits());
        assertProviderBindings(result, CodeMemberRelationId.COMM);
    }
    @Test void providerBackedPiWaitersDoesNotInventAnExplicitCallerAssertion() {
        Map<Long, FixtureDecoderFactory.Word> words = Map.of(
                64L, word(64, 0x9101e001, Mnemonic.ADD, x(1), x(0), new Immediate(120)),
                68L, word(68, 0x94000021, Mnemonic.BL, new PcTarget(200)),
                72L, word(72, 0xd65f03c0, Mnemonic.RET, x(30)));
        String caller = "ffff000000000040 T rt_mutex_dequeue_pi\n";
        var result = legacy(words, caller + "ffff0000000000c8 T rb_erase\n", "pi_waiters");
        assertTrue(result.usable(), result.toString()); assertEquals(120, result.candidates().get(0).value().value().toBits());
        assertProviderBindings(result, CodeMemberRelationId.PI_WAITERS);
        var conflicting = legacy(words, caller + "ffff0000000000c8 T rb_erase\nffff0000000000cc T rb_erase\n", "pi_waiters", false);
        assertFalse(conflicting.usable()); assertEquals(FactState.CONFLICT, conflicting.state());
        assertTrue(conflicting.candidates().isEmpty());
    }
    private static void assertProviderBindings(FactResult<FactValue.OffsetValue> result, CodeMemberRelationId id) {
        var observation = ((CandidateEvidence) result.candidates().get(0).evidence().get(0)).codeRule().orElseThrow();
        var proof = observation.builtinProof().orElseThrow(); assertEquals(id, proof.id());
        assertEquals(CodeSemanticConfidence.MEDIUM, proof.candidates().get(0).semanticConfidence());
        for (var evidence : proof.candidates().get(0).symbolEvidence()) {
            assertEquals(SymbolSource.PROVIDER_EVIDENCE, evidence.source());
            var backing = evidence.backing().orElseThrow();
            assertTrue(backing.result().usable());
            assertEquals(evidence.symbolName(), ((FactQuery.SymbolLookup) backing.query()).symbolName());
            assertEquals(evidence.textRelativePc(), backing.result().candidates().get(0).value().value());
            assertTrue(observation.dependencies().contains(backing));
        }
    }
    @Test void migratedTasksProvesAdjacentLoadsAndOrderedCrossStoresByDefault() {
        var result = legacy(Map.of(
                64L, word(64, 0xf9420008, Mnemonic.LDR, x(8), new Memory(x(0), null, 0x400, Addressing.OFFSET, false)),
                68L, word(68, 0xf9420409, Mnemonic.LDR, x(9), new Memory(x(0), null, 0x408, Addressing.OFFSET, false)),
                72L, word(72, 0xf9000509, Mnemonic.STR, x(9), new Memory(x(8), null, 8, Addressing.OFFSET, false)),
                76L, word(76, 0xf9000128, Mnemonic.STR, x(8), new Memory(x(9), null, 0, Addressing.OFFSET, false)),
                80L, word(80, 0xd65f03c0, Mnemonic.RET, x(30))),
                "ffff000000000040 T __unhash_process\n", "tasks");
        assertTrue(result.usable(), result.toString());
        assertEquals(0x400, result.candidates().get(0).value().value().toBits());
        var proof = ((CandidateEvidence) result.candidates().get(0).evidence().get(0))
                .codeRule().orElseThrow().builtinProof().orElseThrow();
        assertEquals(CodeMemberRelationId.TASKS, proof.id());
        assertEquals(4, proof.candidates().get(0).observations().get(0).instructionChain().size());
    }
    @Test void migratedAtomicFlagsProvesCurrentReadChildSetterAndExclusiveRetryByDefault() {
        Map<Long, FixtureDecoderFactory.Word> words = new LinkedHashMap<>();
        words.put(64L, word(64, 0xd5384114, Mnemonic.MRS, x(20), new SystemRegister(SystemRegisterName.SP_EL0)));
        words.put(68L, word(68, 0xaa0003f3, Mnemonic.MOV, x(19), x(0)));
        words.put(72L, word(72, 0xf9402e89, Mnemonic.LDR, x(9), new Memory(x(20), null, 88, Addressing.OFFSET, false)));
        words.put(76L, word(76, 0x360000c9, Mnemonic.TBZ, w(9), new Immediate(0), new PcTarget(100)));
        words.put(80L, word(80, 0x91016269, Mnemonic.ADD, x(9), x(19), new Immediate(88)));
        words.put(84L, word(84, 0xc85f7d2a, Mnemonic.LDXR, x(10), new Memory(x(9), null, 0, Addressing.OFFSET, false)));
        words.put(88L, word(88, 0xb240014a, Mnemonic.ORR, x(10), x(10), new Immediate(1)));
        words.put(92L, word(92, 0xc80b7d2a, Mnemonic.STXR, w(11), x(10), new Memory(x(9), null, 0, Addressing.OFFSET, false)));
        words.put(96L, word(96, 0x35ffffab, Mnemonic.CBNZ, w(11), new PcTarget(84)));
        words.put(100L, word(100, 0xd65f03c0, Mnemonic.RET, x(30)));
        var result = legacy(words, "ffff000000000040 T copy_seccomp\n", "atomic_flags");
        assertTrue(result.usable(), result.toString());
        assertEquals(88, result.candidates().get(0).value().value().toBits());
        var proof = ((CandidateEvidence) result.candidates().get(0).evidence().get(0))
                .codeRule().orElseThrow().builtinProof().orElseThrow();
        assertEquals(CodeMemberRelationId.ATOMIC_FLAGS, proof.id());
        assertEquals(9, proof.candidates().get(0).observations().get(0).instructionChain().size());
    }
    private static FactResult<FactValue.OffsetValue> legacy(Map<Long, FixtureDecoderFactory.Word> words,
            String symbols, String member) { return legacy(words, symbols, member, true); }
    private static FactResult<FactValue.OffsetValue> legacy(Map<Long, FixtureDecoderFactory.Word> words,
            String symbols, String member, boolean requireDecoder) {
        byte[] image = new byte[256];
        ByteBuffer output = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        output.putLong(16, image.length); output.putInt(56, 0x644d5241);
        words.forEach((pc, value) -> output.putInt(pc.intValue(), value.raw()));
        AtomicInteger sourceCloses = new AtomicInteger(), opens = new AtomicInteger(), closes = new AtomicInteger();
        List<KernelSource> sources = List.of(KernelSource.arm64Image(source(image, sourceCloses)),
                KernelSource.systemMap(source(("ffff000000000000 T _text\n" + symbols)
                        .getBytes(StandardCharsets.US_ASCII), sourceCloses)));
        var query = FactQuery.memberOffset("task_struct", member, ProviderKind.ARM64_DISASSEMBLY);
        FixtureDecoderFactory.CURRENT.set(new FixtureDecoderFactory.Fixture(words, opens, closes));
        try {
            var report = KernelExtractors.extract(sources, query);
            assertEquals(2, sourceCloses.get());
            if (requireDecoder) assertTrue(opens.get() > 0); else assertEquals(0, opens.get());
            assertEquals(opens.get(), closes.get());
            return report.result(query);
        } finally { FixtureDecoderFactory.CURRENT.remove(); }
    }
    private static ArtifactSource source(byte[] bytes, AtomicInteger closes) {
        return () -> new ArtifactSource.ReadLease() {
            public long size() { return bytes.length; }
            public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer());
            }
            public void close() { closes.incrementAndGet(); }
        };
    }
}
