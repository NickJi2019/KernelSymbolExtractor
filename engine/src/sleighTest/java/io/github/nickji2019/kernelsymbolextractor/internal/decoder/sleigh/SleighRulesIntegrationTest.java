/*
 * Validates generated Sleigh rules against real decoder output and the public rule runtime.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;

/** Checks integration of Sleigh-produced instruction semantics with code-rule execution. */
class SleighRulesIntegrationTest {
    private static final int RET = 0xd65f03c0, NOP = 0xd503201f;
    private static final FactQuery.MemberOffset PRIO =
            FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
    private static final FactQuery.MemberOffset PRIO_TWO_SITES = new FactQuery.MemberOffset(
            PRIO.scope(), "task_struct", List.of("prio"),
            new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2), PRIO.providers());
    private static final FactQuery.MemberOffset PID =
            FactQuery.memberOffset("task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY);
    private static final FactQuery.MemberOffset TGID =
            FactQuery.memberOffset("task_struct", "tgid", ProviderKind.ARM64_DISASSEMBLY);
    private static final String SYMBOLS =
            "ffff000000000000 T _text\nffff000000000100 T task_prio\n";
    private static final String PREDICATE_SYMBOLS = SYMBOLS.replace("task_prio", "remove_waiter");
    private static final FactQuery.CodePredicate READ =
            FactQuery.codePredicate("remove_waiter.reads_sp_el0");

    private CodeRuleSet firstMemberRead() {
        var d = offset("member");
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
    }

    @Test
    void inferenceLocalSupportDoesNotRequireReturnCoverage() {
        var report = extract(image(512, 0x34000081, NOP, 0xb9403008, RET, 0xc8027c23, RET),
                SYMBOLS, firstMemberRead(), PRIO);
        var result = report.result(PRIO);
        assertTrue(result.usable());
        assertFalse(result.complete());
        assertEquals(48, result.candidates().get(0).value().value().toBits());
        assertTrue(report.output(PRIO).outputUsable());
        assertTrue(report.output(PRIO, true).outputUsable());
        assertTrue(observation(result).semanticProof().orElseThrow().returnSites().isEmpty());
        assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(o -> o.kind().equals("LocalSupport")));
    }

    @Test
    void inferenceIndependentSitesSatisfyPolicyAndRepeatedSiteDoesNot() {
        var query = new FactQuery.MemberOffset(PRIO.scope(), "task_struct", List.of("prio"),
                new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2), PRIO.providers());
        // Two distinct physical loads; both use the same root and offset.
        var two = extract(image(512, 0x34000061, 0xb9403008, RET, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), query).result(query);
        assertTrue(two.usable(), two.toString());
        assertEquals(2, two.candidates().get(0).evidence().size());
        // Two control histories converge on the very same load: one support group.
        var one = extract(image(512, 0x34000041, NOP, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), query).result(query);
        assertFalse(one.usable());
        assertEquals(1, one.candidates().size());
        assertFalse(one.candidates().get(0).policySatisfied());
    }

    @Test
    void inferenceTargetMayBeInsideAnExplicitlyInterpretedCallee() {
        var d = offset("member");
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        var bytes = image(768, 0x94000020, RET);
        put(bytes, 0x180, 0xb9403008, RET);
        var result = extract(bytes, SYMBOLS + "ffff000000000180 T helper\n",
                new CodeRuleSet(List.of(rule)), PRIO).result(PRIO);
        assertTrue(result.usable());
        assertEquals(48, result.candidates().get(0).value().value().toBits());
    }

    @Test
    void inferenceSharedPointerReadDoesNotBecomeTwoIndependentOffsets() {
        var d = offset("member"); var inner = offset("inner");
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(add(read64(addressOf(argument(0), d)), offsetValue(inner)))));
        var query = new FactQuery.MemberOffset(PRIO.scope(), "task_struct", List.of("prio"),
                new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2), PRIO.providers());
        // Both terminal loads depend on the single LDR X8,[X0,#48].
        var result = extract(image(512, 0xf9401808, 0x34000061, 0xb9403109, RET, 0xb9403109, RET),
                SYMBOLS, new CodeRuleSet(List.of(rule)), query).result(query);
        assertEquals(1, result.candidates().size());
        assertFalse(result.candidates().get(0).policySatisfied());
        assertFalse(result.usable());
    }

    @Test
    void inferenceUnrelatedUnknownSourceDoesNotInvalidateLocalSupport() {
        var d = offset("member");
        var other = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("other"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        var bytes = image(768, 0xb9403008, RET);
        put(bytes, 0x180, 0xd53be048, RET); // unsupported unrelated source
        var rules = new ArrayList<CodeRule>(firstMemberRead().rules()); rules.add(other);
        var report = extract(bytes, SYMBOLS + "ffff000000000180 T other\n", new CodeRuleSet(rules), PRIO);
        assertTrue(report.result(PRIO).usable());
        assertFalse(report.result(PRIO).complete());
        assertTrue(report.output(PRIO, true).outputUsable());
        assertTrue(report.output(PRIO, true).selection().blockers().isEmpty());
        var merged = CombinedFactReport.merge(AnalysisRequest.of(PRIO), report.producer(), List.of(report));
        assertTrue(merged.result(PRIO).usable());
        assertFalse(merged.result(PRIO).complete());
    }

    @Test
    void inferenceKeepsObservedConflictsAndDefaultDoesNotChoose() {
        var d = offset("member");
        var second = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("other"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        var bytes = image(768, 0xb9403008, RET);
        put(bytes, 0x180, 0xb9403408, RET);
        var rules = new ArrayList<CodeRule>(firstMemberRead().rules()); rules.add(second);
        var report = extract(bytes, SYMBOLS + "ffff000000000180 T other\n", new CodeRuleSet(rules), PRIO);
        assertEquals(FactState.CONFLICT, report.result(PRIO).state());
        assertEquals(2, report.result(PRIO).candidates().size());
        assertFalse(report.output(PRIO).outputUsable());
    }

    @Test
    void inferenceAnyCanFinishButAllStillJoinsBindings() {
        var d = offset("member");
        var first = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var other = valueAt(scope("other"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var bytes = image(768, 0xb9403008, RET);
        put(bytes, 0x180, 0xb9403408, RET);
        String symbols = SYMBOLS + "ffff000000000180 T other\n";
        var any = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, anyOf(first, other))));
        assertTrue(extract(bytes, symbols, any, PRIO).result(PRIO).usable());
        var all = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, allOf(first, other))));
        assertTrue(extract(bytes, symbols, all, PRIO).result(PRIO).candidates().isEmpty());
    }

    @Test
    void inferenceNoMatchWithUnsearchedCoverageIsNotAbsence() {
        var result = extract(image(512, 0xb9403028, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertTrue(result.candidates().isEmpty());
        assertFalse(result.complete());
        assertFalse(result.usable());
    }

    @Test
    void compatibleForwardRegionsPreserveReturnAndBranchEvidence() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), zeroExtend64(load32(d))))));
        // CBZ W1 skips a NOP, then both paths return the same member load.
        var result = extract(image(512, 0x34000041, NOP, 0xb9403000, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        value(result, 48);
        assertTrue(result.complete());
        assertTrue(observation(result).semanticProof().orElseThrow().witnesses().stream()
                .anyMatch(w -> w.physicalSites().contains(UInt64.fromBits(0x104))));
        // A live base difference must remain separate: returnsAll cannot invent one offset.
        var different = extract(image(512, 0x34000041, 0x91004000, 0xb9403000, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(different.candidates().isEmpty());
    }



    @Test
    void forwardRegionWithTerminatedArmReleasesSurvivorAndKeepsUnknown() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), zeroExtend64(load32(d))))));
        // Unknown store address terminates only the fallthrough arm; the join must drain.
        var result = extract(image(512, 0x34000061, 0xd5384609, 0xf9000120, 0xb9403000, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(result.complete());
    }

    @Test
    void mergedForwardHistoryDoesNotProveTerminationOfAConditionalLoop() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), zeroExtend64(load32(d))))));
        // The diamond rejoins, then the same W1 selects a backedge or a real return.
        var result = extract(image(512, 0x34000041, NOP, 0x35ffffc1, 0xb9403000, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    @Test
    void opaquePriorityAccessPreservesIndependentValuesFlagsAndStack() {
        for (int[] prefix : List.of(new int[]{0xd5384609}, new int[]{0xd5184600},
                new int[]{0xd538461f, 0xd518461f})) {
            int[] words = Arrays.copyOf(prefix, prefix.length + 2);
            words[prefix.length] = 0xb9403008;
            words[prefix.length + 1] = RET;
            value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        }
        // MRS/MSR do not change NZCV. Reading and writing XZR must not access SP.
        value(extract(image(512, 0xeb00001f, 0xd5384609, 0xd5184609,
                0x54000040, RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO)
                .result(PRIO), 48);
        value(extract(image(512, 0xd10043ff, 0xf90003e0, 0xd538461f, 0xd518461f,
                0xf94003e1, 0x910043ff, 0xb9403028, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void opaquePriorityReadCannotProveAnAddressOrWriteBackValue() {
        var address = extract(image(512, 0xd5384600, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(address.complete());
        assertTrue(address.candidates().isEmpty());
        // A full-width write must not turn a later PMR read into the same constant.
        var readBack = extract(image(512, 0xd2800029, 0xd5184609, 0xd538460a,
                0xf100055f, 0x54000041, RET, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(readBack.complete());
        assertTrue(readBack.candidates().isEmpty());
        assertEquals("code.path_unproven", observation(readBack).semanticProof().orElseThrow()
                .reason().value());
        // The neighbouring system register is not covered by the PMR allowlist.
        var other = extract(image(512, 0xd5384629, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(other.complete());
        assertTrue(other.candidates().isEmpty());
    }

    @Test
    void unknownScalarOperandsKeepStoreAndAtomicMatchingOpen() {
        var d = offset("member");
        var target = addressOf(argument(0), d);
        var stored = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                store(scope("task_prio"), target, bits64(1)))));
        var storeResult = extract(image(512, 0xd5384609, 0xf9001809, RET),
                SYMBOLS, stored, PRIO).result(PRIO);
        assertFalse(storeResult.complete());
        assertTrue(storeResult.candidates().isEmpty());
        assertEquals("code.event_value_unproven", observation(storeResult).semanticProof()
                .orElseThrow().reason().value());
        var atomic = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                atomicAccess(scope("task_prio"), RulePattern.AtomicKind.COMPARE_EXCHANGE,
                        target, bits64(0), bits64(1)))));
        var atomicResult = extract(image(512, 0xd5384609, 0x9100c00a, 0xd2800008,
                0xc8a87d49, RET), SYMBOLS, atomic, PRIO).result(PRIO);
        assertFalse(atomicResult.complete());
        assertTrue(atomicResult.candidates().isEmpty());
        assertEquals("code.atomic_input_unproven", observation(atomicResult).semanticProof()
                .orElseThrow().reason().value());
    }

    @Test
    void unknownForwardScalarArmJoinsWithoutChoosingACondition() {
        value(extract(image(512, 0xd5384609, 0xb5000069, 0x52800c08, 0xd5184608,
                0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        value(extract(image(512, 0xd5384609, 0xb5000049, 0xaa0003e0,
                0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        // A changed address cannot be recovered by choosing the branch that kept arg0.
        var changed = extract(image(512, 0xd5384609, 0xb5000049, 0xaa0103e0,
                0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(changed.complete());
        assertTrue(changed.candidates().isEmpty());
        for (int length : new int[]{32, 33}) {
            int[] words = new int[length + 4];
            Arrays.fill(words, NOP);
            words[0] = 0xd5384609;
            words[1] = 0xb5000009 | ((length + 1) << 5);
            words[length + 2] = 0xb9403008;
            words[length + 3] = RET;
            var result = extract(image(768, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            if (length == 32) value(result, 48);
            else { assertFalse(result.complete()); assertTrue(result.candidates().isEmpty()); }
        }
    }

    @Test
    void unknownScalarArmFollowsAcyclicDirectTrampoline() {
        var bytes = image(768, 0xd5384609, 0xb5000069, 0x1400001e, NOP,
                0xb9403008, RET);
        put(bytes, 0x180, 0xd503249f, 0x52801408, 0x17ffffe2); // BTI J; MOV; B 0x110
        value(extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        for (int effect : new int[]{0xaa0103e0, 0xf9001800, 0x94000001,
                0x14000000, 0xb5000009, 0xd10043ff, 0xb9403008}) {
            put(bytes, 0x184, effect);
            var result = extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete(), Integer.toHexString(effect));
            assertTrue(result.candidates().isEmpty(), Integer.toHexString(effect));
        }
    }

    @Test
    void unknownForwardArmCannotSkipEventsControlOrReturnState() {
        for (int effect : new int[]{0xb9403008, 0xf9001800, 0x94000002,
                0xd4210000, 0x14000000, 0xd10043ff, 0xd503205f, 0xc85f7c08}) {
            var result = extract(image(512, 0xd5384609, 0xb5000049, effect,
                    0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete(), Integer.toHexString(effect));
            assertTrue(result.candidates().isEmpty(), Integer.toHexString(effect));
        }
        var rules = new CodeRuleSet(List.of(CodeRules.codePredicate(READ.key(), read("remove_waiter"))));
        var observed = extract(image(512, 0xd5384609, 0xb5000049, 0xd5384108, RET),
                PREDICATE_SYMBOLS, rules, READ).result(READ);
        assertFalse(observed.complete());
        assertTrue(observed.candidates().isEmpty());
        var d = offset("member");
        var returned = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), zeroExtend64(load32(d))))));
        var link = extract(image(512, 0xb9403000, 0xd5384609, 0xb5000049, 0xaa0103fe, RET),
                SYMBOLS, returned, PRIO).result(PRIO);
        assertFalse(link.complete());
        assertTrue(link.candidates().isEmpty());
    }

    @Test
    void scheduleCaptureFollowsThunkAndDoesNotAssumeWorkerCallsReturn() {
        var query = FactQuery.memberOffset("task_struct", "pi_blocked_on", ProviderKind.ARM64_DISASSEMBLY);
        var rules = example.AddressTaskRules.piBlockedSchedule();
        var symbols = SYMBOLS.replace("task_prio", "schedule.cfi_jt");
        // BTI/B thunk, current->state, flags mask and PI pointer check; no body symbol.
        int[] words = {0xd503245f, 0x14000002, 0xd4210000, 0xd5384113,
                0xf9401a68, 0xb40000e8, 0xb9404668, 0x721c051f, 0x54000081,
                0xf9402a68, 0xb4000048, RET, 0x94000004};
        value(extract(image(512, words), symbols, rules, query).result(query), 80);
        // Invert the flags branch: the admitted domain now calls an unknown helper.
        words[8] = 0x54000080;
        var unknown = extract(image(512, words), symbols, rules, query).result(query);
        assertFalse(unknown.complete());
        assertTrue(unknown.candidates().isEmpty());
        // Replacing the actual read with zero cannot fabricate a captured event/domain.
        words[8] = 0x54000081;
        words[4] = 0xaa1f03e8;
        var empty = extract(image(512, words), symbols, rules, query).result(query);
        assertFalse(empty.complete());
        assertTrue(empty.candidates().isEmpty());
    }

    @Test
    void rcpcLoadsKeepWidthsStackAddressingAndDiscardedDestinationDistinct() {
        var d = offset("member");
        var narrow = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), zeroExtend64(load32(d))))));
        value(extract(image(512, 0x92800008, 0x9100c001, 0xb8bfc028, 0xaa0803e0, RET),
                SYMBOLS, narrow, PRIO).result(PRIO), 48);
        var wide = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), load64(d)))));
        value(extract(image(512, 0x9100c001, 0xf8bfc020, RET),
                SYMBOLS, wide, PRIO).result(PRIO), 48);
        // Rt=31 discards the load, without writing SP. Rn=31 addresses the owned stack.
        value(extract(image(512, 0x9100c001, 0xb8bfc03f, 0xb9403000, RET),
                SYMBOLS, narrow, PRIO).result(PRIO), 48);
        value(extract(image(512, 0xd10043ff, 0xf90003e0, 0xf8bfc3e1, 0x910043ff,
                0xb9403020, RET), SYMBOLS, narrow, PRIO).result(PRIO), 48);
    }

    @Test
    void taskGroupArraySampleKeepsTaskRootIndexAndPointerStride() {
        var query = FactQuery.memberOffset("task_struct", "sched_task_group",
                ProviderKind.ARM64_DISASSEMBLY);
        var symbols = SYMBOLS.replace("task_prio", "task_change_group_fair");
        var rules = example.AddressTaskRules.taskGroupArray();
        // Synthetic layout differs from Sony. Both acquire load encodings feed the same
        // captured 32-bit CPU index; this does not claim equal synchronization strength.
        for (int acquire : new int[] {0x88dffd0a, 0xb8bfc10a}) {
            int[] words = {0x91006008, acquire, 0xf9402409, 0xf9400928, 0xf86a5908, RET};
            value(extract(image(512, words), symbols, rules, query).result(query), 72);
            words[2] = 0xf9402449; // group loaded from arg2, not from the task arg0
            assertTrue(extract(image(512, words), symbols, rules, query)
                    .result(query).candidates().isEmpty());
            words[2] = 0xf9402409;
            words[4] = 0xf86a4908; // byte-indexed, not an array of 64-bit pointers
            assertTrue(extract(image(512, words), symbols, rules, query)
                    .result(query).candidates().isEmpty());
        }
    }

    @Test
    void threadIdRegistersAreDistinctStateAndExplicitWritesChangeReads() {
        checkBranchToMember(new int[]{0xd538d081, 0xd538d082, 0xeb02003f, 0x54000041,
                RET, 0xb9403008, RET}, false, "same thread ID register");
        // EL1 and EL2 are separate software-managed values in the legal-access instruction view.
        value(extract(image(512, 0xd538d081, 0xd53cd042, 0xeb02003f, 0x54000041,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        value(extract(image(512, 0xd538d081, 0xd518d083, 0xd538d082, 0xeb02003f,
                0x54000041, RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void perCpuBaseIsNotTheTaskArgument() {
        var result = extract(image(512, 0xd538d081, 0xb9403028, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        localReadCoverage(result);
        assertTrue(result.candidates().isEmpty());
    }

    @Test
    void admittedCalleeSystemRegisterWritesRemainAfterReturn() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "set_context"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        byte[] bytes = image(768, 0xa9bf7bfd, 0xd2800021, 0x9400001e, 0xa8c17bfd,
                0xd538d081, 0xf100043f, 0x54000041, RET, 0xb9403008, RET);
        put(bytes, 0x180, 0xd518d081, RET); // Writes caller-supplied constant 1 into TPIDR_EL1.
        String symbols = SYMBOLS + "ffff000000000180 T set_context\n";
        var result = extract(bytes, symbols, rules, PRIO).result(PRIO);
        localReadCoverage(result);
        assertTrue(result.candidates().isEmpty());
        put(bytes, 0x180, 0xd518d082, RET); // Writes a different, unconstrained input.
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
    }

    @Test
    void yieldPreservesActualRegisterValuesAndFlags() {
        var result = extract(image(512, 0xaa0003e1, 0xeb00001f, 0xd503203f,
                0x54000040, RET, 0xb9403028, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        value(result, 48);
        assertTrue(observation(result).instructions().stream()
                .anyMatch(word -> word.encodedWordLe() == 0xd503203f));
    }

    @Test
    void yieldNeitherPrimesNorConsumesTheLocalEvent() {
        value(extract(image(512, 0xd50320bf, 0xd503203f, 0xd503205f, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        for (int[] words : List.of(new int[]{0xd503203f, 0xd503205f, 0xb9403008, RET},
                new int[]{0xd50320bf, 0xd503205f, 0xd503203f, 0xd503205f, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertEquals("code.wait_resume_unproven", observation(result).semanticProof().orElseThrow().reason().value());
        }
    }

    @Test
    void yieldDoesNotProveLoopTerminationOrMakeOtherHintsSupported() {
        var loop = extract(image(512, 0xd503203f, 0x17ffffff), SYMBOLS,
                TaskRules.create(), PRIO).result(PRIO);
        assertFalse(loop.complete());
        assertTrue(loop.candidates().isEmpty());
        assertEquals("code.loop_unproven", observation(loop).semanticProof().orElseThrow().reason().value());
        var wait = extract(image(512, 0xd503207f, 0xb9403008, RET), // WFI is not YIELD.
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(wait.complete());
        assertTrue(wait.candidates().isEmpty());
    }

    @Test
    void loadsAcrossYieldRemainSeparateMemoryObservations() {
        value(extract(image(512, 0xf9400028, 0xd503203f, 0xf9400029, 0xeb09011f,
                0x54000041, RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void localEventPrimesExactlyOneWaitWithoutAssumingExternalWakeup() {
        value(extract(image(512, 0xd50320bf, 0xd503205f, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        for (int[] words : List.of(new int[]{0xd503205f, 0xb9403008, RET},
                new int[]{0xd50320bf, 0xd503205f, 0xd503205f, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertEquals("code.wait_resume_unproven",
                    observation(result).semanticProof().orElseThrow().reason().value());
        }
    }

    @Test
    void eventStateSurvivesBranchJoinAndActualCalleeExecution() {
        // Both routes overwrite the branch operand before joining, but only one sent an event.
        var joined = extract(image(512, 0xb4000041, 0xd50320bf, 0xaa1f03e1, 0xd503205f,
                0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(joined.complete());
        assertFalse(joined.candidates().isEmpty());
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "prime"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        byte[] bytes = image(768, 0xa9bf7bfd, 0x9400001f, 0xa8c17bfd, 0xd503205f, 0xb9403008, RET);
        put(bytes, 0x180, 0xd50320bf, RET);
        String symbols = SYMBOLS + "ffff000000000180 T prime\n";
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
        put(bytes, 0x180, 0xd50320bf, 0xd503205f, RET); // Callee consumes its event.
        var consumed = extract(bytes, symbols, rules, PRIO).result(PRIO);
        assertFalse(consumed.complete());
        assertTrue(consumed.candidates().isEmpty());
    }

    @Test
    void memoryBarrierPreservesScalarFlowWithoutMakingSeparateReadsIdentical() {
        value(extract(image(512, 0xd5033abf, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        var d = offset("member");
        var captured = read32(addressOf(argument(0), d));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), bitOr(zeroExtend64(captured),
                        shiftLeft(zeroExtend64(captured), 32))))));
        var result = extract(image(512, 0xb9403008, 0xd5033abf, 0xb9403009, 0xaa098100, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    @Test
    void symbolicOrdersRejectContradictionsAndRespectFiniteValueDomains() {
        int[][] programs = {
            // a <s b followed by a >=s b.
            {0xeb02003f, 0x5400006a, 0xeb02003f, 0x5400004a, RET, 0xb9403008, RET},
            // a <s b <s c and c <=s a.
            {0xeb02003f, 0x540000aa, 0xeb03005f, 0x5400006a, 0xeb01007f, 0x5400004d,
                RET, 0xb9403008, RET},
            // a == b == c and a != c.
            {0xeb02003f, 0x540000a1, 0xeb03005f, 0x54000061, 0xeb03003f, 0x54000041,
                RET, 0xb9403008, RET},
            // a <=u 1, b >=u 2, a >=u b.
            {0xf100043f, 0x540000a8, 0xf100085f, 0x54000063, 0xeb02003f, 0x54000042,
                RET, 0xb9403008, RET},
            // Three distinct integers cannot all fit in {0,1}.
            {0xf100043f, 0x54000168, 0xf100045f, 0x54000128, 0xf100047f, 0x540000e8,
                0xeb02003f, 0x540000a0, 0xeb03005f, 0x54000060, 0xeb03003f, 0x54000041,
                RET, 0xb9403008, RET}
        };
        for (int[] program : programs) {
            checkBranchToMember(program, false, Arrays.toString(program));
        }
    }

    @Test
    void symbolicSignedAndUnsignedOrdersShareBitPatternsButNotOrdering() {
        // a <u b and a >=s b is feasible across the sign boundary.
        value(extract(image(512, 0xeb02003f, 0x54000062, 0xeb02003f, 0x5400004a,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        // A negative a and nonnegative b cannot satisfy a <u b.
        checkBranchToMember(new int[]{0xf100003f, 0x540000aa, 0xf100005f, 0x5400006b,
                0xeb02003f, 0x54000043, RET, 0xb9403008, RET}, false, "signed and unsigned order");
    }

    @Test
    void symbolicCapturedReadAndContiguousSliceOrdersHaveWitnessesButDisjointMaskRemainsUnknown() {
        value(extract(image(512, 0xb9401061, 0xb9401082, 0x6b02003f, 0x5400004b,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        value(extract(image(512, 0x92400021, 0xeb02003f, 0x5400004b,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        var result = extract(image(512, 0xd28000a4, 0x8a040021, 0xeb02003f, 0x5400004b,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    private CodeRuleSet capturedPointerRule(CodeCondition.Operator operator) {
        var d = offset("member");
        var c = capture("pointer", ScalarWidth.U64);
        var relation = captureValue(scope("task_prio"), c, RulePattern.UseKind.LOAD_RESULT,
                read64(addressOf(argument(0), d)), compare(operator, capturedValue(c), bits64(0)),
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(capturedValue(c))));
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
    }

    @Test
    void capturesRejectFreeReferencesWrongScopesAndNewConditionReads() {
        var d = offset("member"); var c = capture("pointer", ScalarWidth.U64);
        var sc = scope("task_prio");
        var expected = read64(addressOf(argument(0), d));
        var child = valueAt(sc, argument(0), RulePattern.UseKind.LOAD_RESULT, read32(capturedValue(c)));
        var condition = compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(c), bits64(0));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d, child));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d,
                captureValue(sc, c, RulePattern.UseKind.LOAD_RESULT, expected, condition,
                        valueAt(scope("other"), argument(0), RulePattern.UseKind.LOAD_RESULT, read32(capturedValue(c))))));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d,
                captureValue(sc, c, RulePattern.UseKind.LOAD_RESULT, expected,
                        compare(CodeCondition.Operator.NOT_EQUAL, read64(capturedValue(c)), bits64(0)), child)));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d,
                captureValue(sc, c, RulePattern.UseKind.LOAD_RESULT, expected, condition,
                        captureValue(sc, c, RulePattern.UseKind.LOAD_RESULT, expected, condition, child))));
        assertThrows(ModelConstructionException.class, () -> captureValue(sc, c,
                RulePattern.UseKind.LOAD_RESULT, read32(addressOf(argument(0), d)), condition, child));
    }

    @Test
    void nestedCapturesCarryOffsetsAndSeparateValueIdentities() {
        var d = offset("member"); var a = capture("outer", ScalarWidth.U64); var b = capture("inner", ScalarWidth.U64);
        var sc = scope("task_prio");
        var inner = captureValue(sc, b, RulePattern.UseKind.LOAD_RESULT, read64(capturedValue(a)),
                compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(b), bits64(0)),
                valueAt(sc, argument(0), RulePattern.UseKind.LOAD_RESULT, read32(capturedValue(b))));
        var outer = captureValue(sc, a, RulePattern.UseKind.LOAD_RESULT, read64(addressOf(argument(0), d)),
                compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(a), bits64(0)), inner);
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, outer)));
        value(extract(image(512, 0x9100c009, 0xc8dffd28, 0xc8dffd09, 0x88dffd2a, RET),
                SYMBOLS, rules, PRIO).result(PRIO), 48);
    }

    @Test
    void captureFinishesTheInstructionBeforeMatchingAReturn() {
        var d = offset("member"); var c = capture("word", ScalarWidth.U32);
        var sc = scope("task_prio");
        var relation = captureValue(sc, c, RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)), compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(c), u32(0)),
                returnsAll(sc, argument(0), zeroExtend64(capturedValue(c))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        // The LDR also clears the destination's upper 32 bits before MOV X0,X8.
        value(extract(image(512, 0x92800008, 0xb9403008, 0xaa0803e0, RET), SYMBOLS, rules, PRIO).result(PRIO), 48);
        var loop = extract(image(512, 0xb9403008, 0x14000000), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(loop.complete());
        assertTrue(loop.candidates().isEmpty());
    }

    @Test
    void unknownPrefixStillBlocksCaptureAndBranchesKeepTheirOwnOffsets() {
        var rules = capturedPointerRule(CodeCondition.Operator.NOT_EQUAL);
        var stopped = extract(image(512, 0xd4210000, 0x9100c009, 0xc8dffd28, 0x88dffd09, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(stopped.complete());
        assertFalse(stopped.usable());
        assertTrue(stopped.candidates().isEmpty());
        var blocked = observation(stopped).semanticProof().orElseThrow();
        assertEquals(CodeSemanticProof.Status.UNKNOWN, blocked.status());
        assertEquals("code.trap_resume_unproven", blocked.reason().value());

        // Require both sites so the first capture cannot end the search before the join.
        var report = extract(image(512, 0xb4000081, 0xf9401808, 0x14000003, NOP,
                0xf9402008, 0x88dffd09, RET), SYMBOLS, rules, PRIO_TWO_SITES);
        var result = report.result(PRIO_TWO_SITES);
        assertTrue(result.complete());
        assertEquals(FactState.CONFLICT, result.state());
        assertFalse(result.usable());
        assertFalse(report.output(PRIO_TWO_SITES, true).outputUsable());
        assertEquals(2, result.candidates().size());
        assertEquals(Set.of(48L, 64L), result.candidates().stream()
                .map(c -> c.value().value().toBits()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void capturedPointerConditionContinuesTheActualNonzeroPath() {
        int[] words = {0x9100c009, 0xc8dffd28, 0xb4000068, 0x88dffd09, RET, 0xd4210000};
        var result = extract(image(512, words), SYMBOLS,
                capturedPointerRule(CodeCondition.Operator.NOT_EQUAL), PRIO).result(PRIO);
        value(result, 48);
        assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(o -> o.kind().equals("ConditionDomain") && o.domainClosed()));
        var nullDomain = extract(image(512, words), SYMBOLS,
                capturedPointerRule(CodeCondition.Operator.EQUAL), PRIO).result(PRIO);
        assertFalse(nullDomain.complete());
        assertTrue(nullDomain.candidates().isEmpty());
    }

    @Test
    void capturedPointerDoesNotMakeALaterReadTheSameValue() {
        // Capture a pointer, then reload the same address before the nested read.
        var result = extract(image(512, 0x9100c009, 0xc8dffd28, 0xc8dffd28,
                0x88dffd09, RET), SYMBOLS, capturedPointerRule(CodeCondition.Operator.NOT_EQUAL), PRIO)
                .result(PRIO);
        assertTrue(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    @Test
    void contradictoryCapturedDomainDoesNotBecomeClosedAbsence() {
        var d = offset("member"); var c = capture("pointer", ScalarWidth.U64);
        var relation = captureValue(scope("task_prio"), c, RulePattern.UseKind.LOAD_RESULT,
                read64(addressOf(argument(0), d)), compare(CodeCondition.Operator.NOT_EQUAL,
                        capturedValue(c), capturedValue(c)),
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT, read32(capturedValue(c))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var result = extract(image(512, 0x9100c009, 0xc8dffd28, 0x88dffd09, RET), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        assertEquals("code.condition_domain_unproven", observation(result).semanticProof().orElseThrow().reason().value());
    }

    @Test
    void nonzeroTaskGuardDoesNotAssumeItsLoadedPointerIsNonzero() {
        var d = offset("member");
        var relation = guarded(argument(0), RulePattern.Guard.ROOT_NONZERO,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(read64(addressOf(argument(0), d)))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var bytes = image(512, 0x9100c009, 0xc8dffd28, 0xb4000068, 0x88dffd09, RET, 0xd4210000);
        var report = extract(bytes, SYMBOLS, rules, PRIO);
        var result = report.result(PRIO);
        value(result, 48);
        assertFalse(result.complete());
        assertEquals(OutputSelection.Reason.ORIGINAL_USABLE, report.output(PRIO, true).selection().reason());
        var match = observation(result);
        assertEquals("code.evidence_sufficient", match.semanticProof().orElseThrow().reason().value());
        assertTrue(match.instructions().stream().noneMatch(i -> i.textRelativePc().toBits() == 0x114));

        // The same local load cannot supply two independent sites.
        var strict = extract(bytes, SYMBOLS, rules, PRIO_TWO_SITES);
        var one = strict.result(PRIO_TWO_SITES);
        assertFalse(one.complete());
        assertFalse(one.usable());
        assertEquals(1, one.candidates().size());
        assertEquals(48, one.candidates().get(0).value().value().toBits());
        assertFalse(strict.output(PRIO_TWO_SITES, true).outputUsable());
        assertEquals(OutputSelection.Reason.INSUFFICIENT_EVIDENCE,
                strict.output(PRIO_TWO_SITES, true).selection().reason());
    }

    @Test
    void nonzeroTaskGuardExcludesNullRootButNotNullLoadedPointerOnReturn() {
        var d = offset("member");
        var relation = guarded(argument(0), RulePattern.Guard.ROOT_NONZERO,
                returnsAll(scope("task_prio"), argument(0), read32(read64(addressOf(argument(0), d)))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        // Return the load in W0. CBZ X8 can still reach BRK through a null loaded pointer.
        var bytes = image(512, 0x9100c009, 0xc8dffd28, 0xb4000068, 0x88dffd00, RET, 0xd4210000);
        var report = extract(bytes, SYMBOLS, rules, PRIO);
        var result = report.result(PRIO);
        assertFalse(result.complete());
        assertFalse(result.usable());
        assertTrue(result.candidates().isEmpty());
        assertFalse(report.output(PRIO, true).outputUsable());
        assertEquals("code.trap_resume_unproven",
                observation(result).semanticProof().orElseThrow().reason().value());
        assertTrue(observation(result).instructions().stream().anyMatch(i -> i.textRelativePc().toBits() == 0x114));

        put(bytes, 0x108, 0xb4000060); // CBZ X0 tests the guarded argument itself.
        var root = extract(bytes, SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(root.complete());
        value(root, 48);
        assertTrue(observation(root).instructions().stream().noneMatch(i -> i.textRelativePc().toBits() == 0x114));
    }

    @Test
    void reversedZeroComparisonKeepsEntryGuardCorrelation() {
        for (var guard : List.of(RulePattern.Guard.ROOT_ZERO, RulePattern.Guard.ROOT_NONZERO)) {
            // Sony PI shape: MOV X9,XZR; CMP X9,X1; B.EQ event.
            int[] words = {0xaa1f03e9, 0xeb01013f, 0x54000040, RET, 0xb9403008, RET};
            checkGuardedBranch(words, guard, guard == RulePattern.Guard.ROOT_ZERO);
            words[2] = 0x54000041;
            checkGuardedBranch(words, guard, guard == RulePattern.Guard.ROOT_NONZERO);
        }
    }

    private void checkGuardedBranch(int[] words, RulePattern.Guard guard, boolean expected) {
        var d = offset("member");
        var relation = guarded(argument(1), guard,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        var result = extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO);
        if (expected) {
            value(result, 48);
            return;
        }
        checkLocalMiss(result, guard.name());
        int[] marker = words.clone();
        assertEquals(0xb9403008, marker[marker.length - 2]);
        marker[marker.length - 2] = 0xd5384108;
        var event = guarded(argument(1), guard, read("remove_waiter"));
        var reachable = extract(image(512, marker), PREDICATE_SYMBOLS, predicate(event), READ).result(READ);
        assertTrue(reachable.complete());
        flag(reachable, false);
    }

    @Test
    void booleanMasksKeepBothOperandsAndBranchPolarities() {
        for (boolean wide : new boolean[]{false, true})
            for (boolean swapped : new boolean[]{false, true})
                for (long bitSource : new long[]{0, 1, 2, -1, Long.MIN_VALUE})
                    for (long operand : new long[]{0, 1, -1, Long.MIN_VALUE, 0x100000000L}) {
                        int[] words = new int[18];
                        putConstant(words, 0, 4, bitSource);
                        putConstant(words, 4, 5, operand);
                        words[8] = 0xeb04003f; // constrain all source bits
                        words[9] = 0x54000101;
                        words[10] = 0xeb05005f;
                        words[11] = 0x540000c1;
                        words[12] = wide ? 0x93400029 : 0x13000029;
                        words[13] = swapped ? (wide ? 0x8a090048 : 0x0a090048)
                                : (wide ? 0x8a020128 : 0x0a020128);
                        words[15] = RET;
                        words[16] = 0xb9403008;
                        words[17] = RET;
                        boolean nonzero = (bitSource & 1) != 0 && (wide ? operand != 0 : (int) operand != 0);
                        for (boolean truth : new boolean[]{false, true}) {
                            words[14] = (wide ? 0xb4000048 : 0x34000048) | (truth ? 0x01000000 : 0);
                            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                            localReadCoverage(result);
                            if (nonzero == truth) value(result, 48);
                            else assertTrue(result.candidates().isEmpty());
                        }
                    }
    }

    @Test
    void selectedValuesKeepTheirGuardAndUnselectedArmSeparate() {
        for (boolean wide : new boolean[]{false, true})
            for (long condition : new long[]{0, 1})
                for (long yes : new long[]{0, 7, 0x100000000L})
                    for (long no : new long[]{0, -1, 0x100000000L}) {
                        int[] words = new int[24];
                        putConstant(words, 0, 4, condition);
                        putConstant(words, 4, 5, yes);
                        putConstant(words, 8, 6, no);
                        words[12] = 0xeb04003f; words[13] = 0x54000141;
                        words[14] = 0xeb05005f; words[15] = 0x54000101;
                        words[16] = 0xeb06007f; words[17] = 0x540000c1;
                        words[18] = 0xf100003f;
                        words[19] = wide ? 0x9a830048 : 0x1a830048;
                        words[21] = RET; words[22] = 0xb9403008; words[23] = RET;
                        long selected = condition == 0 ? yes : no;
                        for (boolean truth : new boolean[]{false, true}) {
                            words[20] = (wide ? 0xb4000048 : 0x34000048) | (truth ? 0x01000000 : 0);
                            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                            localReadCoverage(result);
                            if ((wide ? selected != 0 : (int) selected != 0) == truth) value(result, 48);
                            else assertTrue(result.candidates().isEmpty());
                        }
                    }
    }

    @Test
    void alignedMasksCompareWithScalarsWithoutAssumingAlignmentOrWrappingBounds() {
        long[][] pairs = {{0, 0}, {3, 0}, {5, 4}, {7, 7}, {-1, -4}, {-1, -1},
                {0, -4}, {Long.MIN_VALUE, Long.MIN_VALUE}, {0xffffffffL, 0x100000000L},
                {0x80000000L, 0x80000000L}};
        for (int mode : new int[]{0, 1, 2}) {
            boolean wide = mode == 0, compareWide = mode != 1;
            for (long mask : new long[]{-1, -2, -4, -256, wide ? Long.MIN_VALUE : 0x80000000L, 0})
                for (long[] pair : pairs) for (boolean reverse : new boolean[]{false, true})
                    for (boolean equal : new boolean[]{false, true}) {
                        long a = wide ? pair[0] : pair[0] & 0xffffffffL;
                        long b = compareWide ? pair[1] : pair[1] & 0xffffffffL;
                        int[] words = new int[24];
                        putConstant(words, 0, 4, a); putConstant(words, 4, 5, b);
                        putConstant(words, 8, 6, mask);
                        words[12] = wide ? 0xf94000e1 : 0xb94000e1;
                        words[13] = compareWide ? 0xf94004e2 : 0xb94008e2;
                        words[14] = 0xeb04003f; words[15] = 0x54000101;
                        words[16] = 0xeb05005f; words[17] = 0x540000c1;
                        words[18] = wide ? 0x8a060028 : 0x0a060028;
                        words[19] = reverse ? (compareWide ? 0xeb08005f : 0x6b08005f)
                                : (compareWide ? 0xeb02011f : 0x6b02011f);
                        words[20] = equal ? 0x54000040 : 0x54000041;
                        words[21] = RET; words[22] = 0xb9403008; words[23] = RET;
                        long actual = a & mask;
                        if (!wide) actual &= 0xffffffffL;
                        String context = "mode=" + mode + " mask=" + mask + " a=" + a + " b=" + b
                                + " reverse=" + reverse + " equal=" + equal;
                        checkBranchToMember(words, (actual == b) == equal, context);
                    }
        }
    }

    @Test
    void alignedMasksRetainFreshReadsAndUseAcyclicWitnesses() {
        for (boolean fresh : new boolean[]{false, true}) {
            var result = extract(image(512, 0xf94000e1, 0xf1000c3f, 0x540000e1,
                    0x927ef428, fresh ? 0xf94000e2 : 0xaa0103e2, 0xeb02011f,
                    0x54000040, RET, 0xb9403008, RET),
                    SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            localReadCoverage(result);
            if (fresh) value(result, 48); else assertTrue(result.candidates().isEmpty());
        }
        for (int[] words : List.of(
                new int[]{0xd28000a6, 0x8a060028, 0xeb02011f, 0x54000040, RET, 0xb9403008, RET},
                new int[]{0x927ef428, 0x927ef449, 0xeb09011f, 0x54000040, RET, 0xb9403008, RET},
                new int[]{0x8b020028, 0x927ef508, 0xeb03011f, 0x54000040, RET, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            // Zero operands witness equality; distinct free operands also witness the other arm.
            // These formerly unsupported correlations now admit acyclic scalar substitutions.
            value(result, 48);
        }
    }

    private void checkBranchToMember(int[] words, boolean expected, String context) {
        checkBranchToMember(words, words.length - 2, expected, context);
    }

    /** Keep the original member query and independently check the reachability of a missed load. */
    private void checkBranchToMember(int[] words, int target, boolean expected, String context) {
        assertEquals(0xb9403008, words[target], context);
        assertEquals(RET, words[target + 1], context);
        int size = words.length > 64 ? 1024 : 512;
        var result = extract(image(size, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        if (expected) {
            value(result, 48);
            var pc = UInt64.fromBits(0x100L + 4L * target);
            var proof = observation(result).semanticProof().orElseThrow();
            assertTrue(proof.witnesses().stream().anyMatch(w ->
                    w.offsetBindingSites().values().stream().anyMatch(sites -> sites.contains(pc))), context);
            return;
        }

        checkLocalMiss(result, context);
        var marker = words.clone();
        marker[target] = 0xd5384108; // MRS X8, SP_EL0 at the same PC, immediately before RET.
        var reachability = extract(image(size, marker), PREDICATE_SYMBOLS,
                predicate(read("remove_waiter")), READ).result(READ);
        assertTrue(reachability.complete(), context);
        flag(reachability, false);
    }

    private static void checkLocalMiss(FactResult<?> result, String context) {
        assertFalse(result.complete(), context);
        assertFalse(result.usable(), context);
        assertTrue(result.candidates().isEmpty(), context);
        var proof = observation(result).semanticProof().orElseThrow();
        assertEquals(CodeSemanticProof.Status.UNKNOWN, proof.status(), context);
        assertFalse(proof.coverageClosed(), context);
        assertTrue(proof.witnesses().isEmpty(), context);
        assertEquals("code.search_not_exhausted", proof.reason().value(), context);
    }

    @Test
    void rotatedModularValuesKeepExactRangesAcrossWidthsAndWraparound() {
        long[][] cases = {{0, 0, 0}, {8, 0, 2}, {7, 5, 2}, {-1, 5, Long.MIN_VALUE},
                {Long.MIN_VALUE, 0, Long.MAX_VALUE}, {Long.MAX_VALUE, 5, 5},
                {0x80000000L, 5, 0x7fffffffL}, {25203608, 25203600, 2},
                {25203600, 25203600, 1}, {0x5555555555555555L, 5, 0xaaaaaaaaaaaaaaaaL}};
        for (boolean wide : new boolean[]{false, true})
            for (int shift : new int[]{0, 1, 3, wide ? 63 : 31})
                for (int index = 0; index < cases.length; index++)
                    for (int kind : new int[]{0, 1, 2, 3, 10, 11}) {
                        long[] c = cases[index]; boolean reflected = index == 2 || index == 3;
                        int[] words = new int[22];
                        putConstant(words, 0, 4, wide ? c[0] : c[0] & 0xffffffffL);
                        putConstant(words, 4, 3, c[1]); putConstant(words, 8, 5, c[2]);
                        words[12] = wide ? 0xf94000e1 : 0xb94000e1;
                        words[13] = 0xeb04003f; words[14] = 0x540000e1;
                        words[15] = reflected ? (wide ? 0xcb010062 : 0x4b010062)
                                : (wide ? 0xcb030022 : 0x4b030022);
                        words[16] = (wide ? 0x93c20048 : 0x13820048) | shift << 10;
                        words[17] = wide ? 0xeb05011f : 0x6b05011f;
                        words[18] = 0x54000040 | kind; words[19] = RET;
                        words[20] = 0xb9403008; words[21] = RET;
                        long difference = reflected ? c[1] - c[0] : c[0] - c[1];
                        long rotated = wide ? Long.rotateRight(difference, shift)
                                : Integer.toUnsignedLong(Integer.rotateRight((int) difference, shift));
                        long bound = wide ? c[2] : c[2] & 0xffffffffL;
                        int signedOrder = wide ? Long.compare(rotated, bound)
                                : Integer.compare((int) rotated, (int) bound);
                        boolean expected = switch (kind) {
                            case 0 -> rotated == bound;
                            case 1 -> rotated != bound;
                            case 2 -> Long.compareUnsigned(rotated, bound) >= 0;
                            case 3 -> Long.compareUnsigned(rotated, bound) < 0;
                            case 10 -> signedOrder >= 0;
                            default -> signedOrder < 0;
                        };
                        String context = "wide=" + wide + " shift=" + shift + " case=" + index + " kind=" + kind;
                        checkBranchToMember(words, expected, context);
                    }
    }

    @Test
    void rotatedZeroTestsAlsoHandleZeroExtendedWordResults() {
        for (boolean wide : new boolean[]{false, true}) for (long input : new long[]{0, 1, -1, Long.MIN_VALUE, 0x100000000L})
            for (boolean nonzero : new boolean[]{false, true}) {
                int[] words = new int[11]; putConstant(words, 0, 4, wide ? input : input & 0xffffffffL);
                words[4] = wide ? 0xf94000e2 : 0xb94000e2;
                words[5] = 0xeb04005f; words[6] = 0x54000081;
                words[7] = wide ? 0x93c20c48 : 0x13820c48;
                // Test X8 even after ROR W8 to retain its zero-extension boundary.
                words[8] = nonzero ? 0xb4000048 : 0xb5000048;
                words[9] = 0xb9403008; words[10] = RET;
                checkBranchToMember(words, (wide ? input != 0 : (int) input != 0) == nonzero,
                        "wide=" + wide + " input=" + input + " nonzero=" + nonzero);
            }
    }

    @Test
    void rotationRecognitionCannotMergeFreshReadsOrNoncomplementaryShifts() {
        for (boolean fresh : new boolean[]{false, true}) {
            var result = extract(image(512, 0xf94000e1, fresh ? 0xf94000e2 : 0xaa0103e2,
                    0xd343fc28, fresh ? 0xd3430849 : 0xd3440c49, 0xaa080128,
                    0xf100091f, 0x54000043, RET, 0xb9403008, RET),
                    SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
        // Swapping OR inputs does not change the rotation of the same captured read.
        value(extract(image(512, 0xf94000e1, 0xaa0103e2, 0xd343fc28, 0xd3430849,
                0xaa080128, 0xf100091f, 0x54000043, RET, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void selectComparisonsKeepGuardsArmsWidthsAndOperandOrder() {
        long[][] pairs = {{0, 7}, {7, 0}, {-1, 1}, {Long.MIN_VALUE, Long.MAX_VALUE},
                {0x80000000L, 0x7fffffffL}};
        for (boolean wide : new boolean[]{false, true}) for (long guard : new long[]{0, 1})
            for (long[] pair : pairs) for (int other : new int[]{0, 1, 2})
                for (int kind : new int[]{0, 1, 2, 3, 8, 9, 10, 11, 12, 13}) {
                    int[] words = new int[29];
                    long a = wide ? pair[0] : pair[0] & 0xffffffffL;
                    long b = wide ? pair[1] : pair[1] & 0xffffffffL;
                    putConstant(words, 0, 4, guard); putConstant(words, 4, 5, a); putConstant(words, 8, 6, b);
                    words[12] = wide ? 0xf94000e1 : 0xb94000e1;
                    words[13] = wide ? 0xf94004e2 : 0xb94008e2;
                    words[14] = wide ? 0xf94008e3 : 0xb94010e3;
                    words[15] = 0xeb04003f; words[16] = 0x54000181;
                    words[17] = 0xeb05005f; words[18] = 0x54000141;
                    words[19] = 0xeb06007f; words[20] = 0x54000101;
                    words[21] = 0xf100003f;
                    words[22] = wide ? 0x9a830048 : 0x1a830048;
                    words[23] = switch (other) {
                        case 0 -> wide ? 0xaa0203e9 : 0x2a0203e9;
                        case 1 -> wide ? 0x9a820069 : 0x1a820069;
                        default -> wide ? 0xd2800069 : 0x52800069;
                    };
                    // Alternate operand order as well as comparison polarity.
                    boolean reverse = (kind & 1) != 0;
                    words[24] = reverse ? (wide ? 0xeb08013f : 0x6b08013f)
                            : (wide ? 0xeb09011f : 0x6b09011f);
                    words[25] = 0x54000040 | kind; words[26] = RET;
                    words[27] = 0xb9403008; words[28] = RET;
                    long left = guard == 0 ? a : b;
                    long right = other == 0 ? a : other == 1 ? (guard == 0 ? b : a) : 3;
                    if (reverse) { long swap = left; left = right; right = swap; }
                    int unsignedOrder = Long.compareUnsigned(left, right);
                    int signedOrder = wide ? Long.compare(left, right) : Integer.compare((int) left, (int) right);
                    boolean expected = switch (kind) {
                        case 0 -> left == right;
                        case 1 -> left != right;
                        case 2 -> unsignedOrder >= 0;
                        case 3 -> unsignedOrder < 0;
                        case 8 -> unsignedOrder > 0;
                        case 9 -> unsignedOrder <= 0;
                        case 10 -> signedOrder >= 0;
                        case 11 -> signedOrder < 0;
                        case 12 -> signedOrder > 0;
                        default -> signedOrder <= 0;
                    };
                    String context = "wide=" + wide + " guard=" + guard + " a=" + a + " b=" + b
                            + " other=" + other + " condition=" + kind;
                    checkBranchToMember(words, expected, context);
                }
    }

    @Test
    void selectComparisonsKeepSharedGuardsAndFreshReadsDistinct() {
        for (boolean fresh : new boolean[]{false, true}) {
            checkBranchToMember(new int[]{0xd28000e2, 0xd2800063, 0xf94000e1, 0xf100003f,
                    0x9a830048, fresh ? 0xf94000e1 : NOP, 0xf100003f, 0x9a820069,
                    0xeb09011f, 0x54000040, RET, 0xb9403008, RET}, fresh, "select fresh=" + fresh);
        }
        for (int[] words : List.of(
                new int[]{0x9a830048, 0xf100151f, 0x5400004b, RET, 0xb9403008, RET},
                new int[]{0xd5384602, 0xf100003f, 0x9a830048, 0xf100151f,
                        0x5400004b, RET, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test
    void zeroExtendedBooleanComparisonsRetainTheirTruthTables() {
        for (boolean wide : new boolean[]{false, true})
            for (long a : new long[]{0, 1, 2, 3, 4, 0xffffffffL})
                for (long b : new long[]{0, 1, 7})
                    for (int kind : new int[]{0, 1, 2, 3, 8, 9, 10, 11, 12, 13}) {
                        int[] words = new int[26];
                        putConstant(words, 0, 4, a); putConstant(words, 4, 5, b);
                        words[8] = 0xb9400061; words[9] = 0xb9400862;
                        words[10] = 0xeb04003f; words[11] = 0x540001c1;
                        words[12] = 0xeb05005f; words[13] = 0x54000181;
                        words[14] = 0x5100042a; words[15] = 0x7100095f;
                        words[16] = 0x1a9f87eb; // CSET w11, LS: (u32)(a-1) <= 2
                        words[17] = 0x7100005f; words[18] = 0x1a9f17e8; // b == 0
                        words[19] = wide ? 0xeb08017f : 0x6b08017f;
                        words[20] = 0x54000080 | kind;
                        words[21] = RET; words[22] = NOP; words[23] = NOP;
                        words[24] = 0xb9403008; words[25] = RET;
                        int left = Integer.compareUnsigned((int) a - 1, 2) <= 0 ? 1 : 0;
                        int right = b == 0 ? 1 : 0;
                        boolean expected = switch (kind) {
                            case 0 -> left == right;
                            case 1 -> left != right;
                            case 2, 10 -> left >= right;
                            case 3, 11 -> left < right;
                            case 8, 12 -> left > right;
                            default -> left <= right;
                        };
                        String context = "wide=" + wide + " a=" + a + " b=" + b + " condition=" + kind;
                        checkBranchToMember(words, expected, context);
                    }
    }

    @Test
    void zeroExtendedBooleansCanBeComparedWithZeroAndOne() {
        for (boolean wide : new boolean[]{false, true}) for (long input : new long[]{0, 2})
            for (int bound : new int[]{0, 1}) for (int kind : new int[]{0, 1, 2, 3, 10, 11}) {
                int[] words = new int[15];
                putConstant(words, 0, 4, input);
                words[4] = 0xb9400061; words[5] = 0xeb04003f; words[6] = 0x54000101;
                words[7] = 0x7100003f; words[8] = 0x1a9f17e8;
                words[9] = (wide ? 0xf100011f : 0x7100011f) | bound << 10;
                words[10] = 0x54000060 | kind; words[11] = RET; words[12] = NOP;
                words[13] = 0xb9403008; words[14] = RET;
                int bool = input == 0 ? 1 : 0;
                boolean expected = switch (kind) {
                    case 0 -> bool == bound;
                    case 1 -> bool != bound;
                    case 2, 10 -> bool >= bound;
                    default -> bool < bound;
                };
                checkBranchToMember(words, expected, "input=" + input + " bound=" + bound + " kind=" + kind);
            }
    }

    @Test
    void complementaryBooleanResultsShareTheOriginalReadUnlessReloaded() {
        for (boolean fresh : new boolean[]{false, true}) {
            int[] words = {0xb9400061, 0x7100003f, 0x1a9f17eb,
                    fresh ? 0xb9400061 : NOP, 0x7100003f, 0x1a9f07e8,
                    0x6b08017f, 0x54000040, RET, 0xb9403008, RET};
            checkBranchToMember(words, fresh, "complementary fresh=" + fresh);
        }
    }

    @Test
    void booleanComparisonCannotInventValuesForUnknownConditionsOrArbitraryBytes() {
        for (int[] words : List.of(
                new int[]{0xb9400061, 0xb9400862, 0x4a02002a, 0x71001d5f, 0x1a9f17eb,
                        0x7100005f, 0x1a9f17e8, 0x6b08017f, 0x54000040, RET, 0xb9403008, RET},
                new int[]{0x3940006b, 0x7100005f, 0x1a9f17e8,
                        0x6b08017f, 0x54000040, RET, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test
    void knownBitsSurviveOrAndTruncationWithoutChangingSourceValues() {
        for (boolean wide : new boolean[]{false, true})
            for (boolean one : new boolean[]{false, true})
                for (boolean reversed : new boolean[]{false, true})
                    for (long mask : new long[]{1, 128, 0x80000000L, 1L << 40, Long.MIN_VALUE}) {
                        if (!wide && (mask & 0xffffffffL) == 0) continue;
                        int[] words = new int[16];
                        Arrays.fill(words, NOP);
                        words[0] = 0xf9400061;
                        putConstant(words, 1, 4, one ? mask : ~mask);
                        putConstant(words, 5, 5, mask);
                        words[9] = (one ? 0xaa000000 : 0x8a000000)
                                | (reversed ? (1 << 16) | (4 << 5) : (4 << 16) | (1 << 5)) | 2;
                        words[10] = (wide ? 0x8a050042 : 0x0a050042);
                        words[11] = (wide ? 0xb4000002 : 0x34000002) | (one ? 0x1000000 : 0) | (2 << 5);
                        words[12] = RET;
                        words[13] = 0xb9403008;
                        words[14] = RET;
                        var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                        value(result, 48);
                    }
    }

    @Test
    void knownBitsDoNotLeakDiscardedHighBitsOrConstrainFreshReads() {
        // The forced bit40 is discarded by W-register truncation; bit7 remains unknown.
        int[] words = new int[17];
        Arrays.fill(words, NOP);
        words[0] = 0xf9400061;
        putConstant(words, 1, 4, 1L << 40);
        putConstant(words, 5, 5, 128);
        words[9] = 0xaa040022;
        words[10] = 0x0a050042;
        words[11] = 0x35000042;
        words[12] = RET;
        words[13] = 0xb9403008;
        words[14] = RET;
        var unresolved = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(unresolved.complete());
        assertTrue(unresolved.candidates().isEmpty());
        // A subsequent load is independent of a forced nonzero result derived from the first.
        words[10] = 0xf9400062;
        words[11] = 0xb4000042;
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void repeatedPureConditionsDoNotConsumeFreshConditionSlots() {
        for (boolean contradiction : new boolean[]{false, true}) {
            int[] words = new int[86];
            Arrays.fill(words, NOP);
            words[0] = 0xf9400061; // capture one shared read
            for (int i = 0; i < 40; i++) {
                int cmp = 1 + i * 2, branch = cmp + 1;
                words[cmp] = 0x71001c3f; // CMP w1,#7 at distinct sites
                words[branch] = 0x54000001 | ((85 - branch) << 5); // B.NE exit
            }
            words[81] = contradiction ? 0x7100203f : 0x71001c3f;
            words[82] = 0x54000061; // B.NE exit
            words[83] = 0xb9403008;
            words[84] = RET;
            words[85] = RET;
            checkBranchToMember(words, 83, !contradiction, "contradiction=" + contradiction);
        }
    }

    @Test
    void conditionReusePreservesFreshReadsAndWidthDifferences() {
        for (int mode = 0; mode < 3; mode++) {
            int[] words = {0xf9400061, 0x71001c3f, 0x540000e1,
                    mode == 0 ? 0xf9400061 : NOP,
                    mode == 1 ? 0xf1001c3f : mode == 2 ? 0x7100203f : 0x71001c3f,
                    0x54000080, 0xb9403008, RET, RET, RET};
            // First w1==7; a fresh value, high bits, or another constant may differ later.
            value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        }
    }

    @Test
    void commonTranslationsPreserveCapturedEqualityAndFreshReads() {
        for (boolean wide : new boolean[]{false, true})
            for (boolean subtract : new boolean[]{false, true})
                for (boolean fresh : new boolean[]{false, true}) {
                    int arithmetic = (wide ? 0x91000000 : 0x11000000) | (subtract ? 0x40000000 : 0);
                    int[] words = {wide ? 0xf9400061 : 0xb9400061,
                            fresh ? (wide ? 0xf9400062 : 0xb9400062) : (wide ? 0xaa0103e2 : 0x2a0103e2),
                            arithmetic | 0x10021, arithmetic | 0x10042,
                            wide ? 0xeb02003f : 0x6b02003f, 0x54000041, RET, 0xb9403008, RET};
                    checkBranchToMember(words, fresh, "wide=" + wide + " subtract=" + subtract + " fresh=" + fresh);
                }
    }

    @Test
    void translatedEqualityRetainsCorrelationAndWrapBoundaries() {
        for (boolean wide : new boolean[]{false, true}) {
            for (boolean fresh : new boolean[]{false, true}) {
                int[] words = {wide ? 0xf9400061 : 0xb9400061,
                        wide ? 0xf9400462 : 0xb9400862, 0xaa0103e4, 0xaa0203e5,
                        wide ? 0x91000421 : 0x11000421, wide ? 0x91000442 : 0x11000442,
                        wide ? 0xeb02003f : 0x6b02003f, 0x540000c1,
                        fresh ? (wide ? 0xf9400465 : 0xb9400865) : NOP,
                        wide ? 0xeb05009f : 0x6b05009f, 0x54000041, RET, 0xb9403008, RET};
                checkBranchToMember(words, fresh, "wide=" + wide + " fresh=" + fresh);
            }
            for (long[] pair : new long[][]{{-1, -1}, {-1, 0}, {Long.MAX_VALUE, Long.MIN_VALUE}, {0, -1}}) {
                long a = wide ? pair[0] : pair[0] & 0xffffffffL;
                long b = wide ? pair[1] : pair[1] & 0xffffffffL;
                int[] words = new int[23];
                Arrays.fill(words, NOP);
                putConstant(words, 0, 4, a); putConstant(words, 4, 5, b);
                words[8] = wide ? 0xf9400061 : 0xb9400061;
                words[9] = wide ? 0xf9400462 : 0xb9400862;
                words[10] = 0xeb04003f; words[11] = 0x54000161;
                words[12] = 0xeb05005f; words[13] = 0x54000121;
                words[14] = wide ? 0x91000421 : 0x11000421;
                words[15] = wide ? 0x91000442 : 0x11000442;
                words[16] = wide ? 0xeb02003f : 0x6b02003f;
                words[17] = 0x54000040; words[18] = RET;
                words[19] = 0xb9403008; words[20] = RET; words[22] = RET;
                checkBranchToMember(words, 19, a == b, "a=" + a + " b=" + b);
            }
        }
    }

    @Test
    void translationCancellationDoesNotAssumeOrderOrIgnoreWidthsAndOffsets() {
        for (int mode = 0; mode < 4; mode++) {
            int[] words = {0xf9400061, 0xf9400462,
                    mode == 2 ? 0x11000421 : 0x91000421,
                    mode == 3 ? 0x91000842 : 0x91000442,
                    0xeb02003f, mode == 0 ? 0x54000043 : mode == 1 ? 0x5400004b : 0x54000041,
                    RET, 0xb9403008, RET};
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete(), "mode=" + mode);
            assertTrue(result.candidates().isEmpty(), "mode=" + mode);
        }
    }

    @Test
    void modularDifferenceSignMatchesConcreteOverflowAndBothPolarities() {
        long[] inputs = {0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE,
                0x7fffffffL, 0x80000000L, 0xffffffffL, 0x100000000L};
        for (boolean wide : new boolean[]{false, true})
            for (long a : inputs) for (long b : inputs)
                for (boolean negative : new boolean[]{false, true}) {
                    int[] words = new int[22];
                    putConstant(words, 0, 4, wide ? a : a & 0xffffffffL);
                    putConstant(words, 4, 5, wide ? b : b & 0xffffffffL);
                    words[8] = wide ? 0xf9400061 : 0xb9400061;
                    words[9] = wide ? 0xf9400462 : 0xb9400862;
                    words[10] = 0xeb04003f; words[11] = 0x54000141;
                    words[12] = 0xeb05005f; words[13] = 0x54000101;
                    words[14] = wide ? 0xcb020028 : 0x4b020028;
                    words[15] = wide ? 0xf100011f : 0x7100011f;
                    words[16] = negative ? 0x5400008b : 0x5400008a;
                    words[17] = RET; words[18] = NOP; words[19] = NOP;
                    words[20] = 0xb9403008; words[21] = RET;
                    boolean actualNegative = wide ? a - b < 0 : (int) (a - b) < 0;
                    String context = "wide=" + wide + " a=" + a + " b=" + b + " negative=" + negative;
                    checkBranchToMember(words, actualNegative == negative, context);
                }
    }

    @Test
    void differenceSignRetainsEqualityButDoesNotMergeFreshSameAddressReads() {
        for (boolean wide : new boolean[]{false, true}) for (boolean fresh : new boolean[]{false, true}) {
            int[] words = {wide ? 0xf9400061 : 0xb9400061,
                    wide ? 0xf9400062 : 0xb9400062,
                    0xeb02003f, 0x540000e1,
                    fresh ? (wide ? 0xf9400062 : 0xb9400062) : NOP,
                    wide ? 0xcb020028 : 0x4b020028,
                    wide ? 0xf100011f : 0x7100011f,
                    0x5400004b, RET, 0xb9403008, RET};
            checkBranchToMember(words, fresh, "wide=" + wide + " fresh=" + fresh);
        }
    }

    @Test
    void constantXorConditionsAgreeWithConcreteModularValues() {
        long[][] cases = {{0, 1}, {1, 0}, {256, 256}, {-1, -1},
                {0x5555555555555555L, Long.MIN_VALUE}, {0x100, 0x101}};
        for (boolean wide : new boolean[]{false, true})
            for (long input : new long[]{0, 1, 255, 256, -1, Long.MIN_VALUE, 0x100000000L})
                for (long[] c : cases) for (int kind : new int[]{0, 1, 2, 3}) {
                    int[] words = new int[20];
                    putConstant(words, 0, 4, input);
                    putConstant(words, 4, 3, c[0]);
                    putConstant(words, 8, 5, c[1]);
                    words[12] = 0xeb04003f; words[13] = 0x540000c1;
                    words[14] = wide ? 0xca030022 : 0x4a030022;
                    words[15] = wide ? 0xeb05005f : 0x6b05005f;
                    words[16] = 0x54000040 | kind; // EQ, NE, HS, LO
                    words[17] = RET; words[18] = 0xb9403008; words[19] = RET;
                    long actual = wide ? input ^ c[0] : (input ^ c[0]) & 0xffffffffL;
                    long bound = wide ? c[1] : c[1] & 0xffffffffL;
                    boolean expected = switch (kind) {
                        case 0 -> actual == bound;
                        case 1 -> actual != bound;
                        case 2 -> Long.compareUnsigned(actual, bound) >= 0;
                        default -> Long.compareUnsigned(actual, bound) < 0;
                    };
                    var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                    localReadCoverage(result);
                    if (expected) value(result, 48); else assertTrue(result.candidates().isEmpty());
                }
    }

    @Test
    void discontiguousMasksKeepEverySelectedBitAndBothZeroPolarities() {
        for (boolean wide : new boolean[]{false, true})
            for (long mask : new long[]{0, 0xffffffffefffff80L, 0x8000000100000001L, 0x5555555555555555L})
                for (long input : new long[]{0, 1, 128, 256, 1L << 28, Long.MIN_VALUE, -1})
                    for (boolean nonzero : new boolean[]{false, true}) {
                        int[] words = new int[15];
                        putConstant(words, 0, 4, input); putConstant(words, 4, 3, mask);
                        words[8] = 0xeb04003f; words[9] = 0x540000a1;
                        words[10] = wide ? 0x8a030022 : 0x0a030022;
                        words[11] = (wide ? 0xb4000042 : 0x34000042) | (nonzero ? 0x01000000 : 0);
                        words[12] = RET; words[13] = 0xb9403008; words[14] = RET;
                        boolean expected = (wide ? (input & mask) != 0 : (int) (input & mask) != 0) == nonzero;
                        checkBranchToMember(words, expected,
                                "wide=" + wide + " mask=" + mask + " input=" + input + " nonzero=" + nonzero);
                    }
    }

    @Test
    void xorConstraintsRetainReadIdentityAndCannotInventAnImpossibleWitness() {
        // The first and second loads from [X3] are independent observations.
        value(extract(image(512, 0xb9400061, 0x7104003f, 0x540000c1, 0xb9400061,
                0x52180022, 0x35000042, RET, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        // Reusing the first observation makes the later nonzero test impossible.
        checkBranchToMember(new int[]{0xb9400061, 0x7104003f, 0x540000c1, NOP,
                0x52180022, 0x35000042, RET, 0xb9403008, RET}, false, "same XOR operand");
        // Previously an unsupported XOR relation; now prove this expression is always zero.
        checkBranchToMember(new int[]{0x92400022, 0xd2400042, 0x93400029, 0x8a020128,
                0xb5000048, RET, 0xb9403008, RET}, false, "contradictory low bit");
        // A comparison on a two-variable XOR is not covered by constant preimage inversion.
        var unknown = extract(image(512, 0xca030022, 0xf100045f, 0x54000043,
                RET, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(unknown.complete()); assertTrue(unknown.candidates().isEmpty());
    }

    @Test
    void arbitraryNegationNarrowMasksAndUnknownSelectionsStayUnproven() {
        for (int[] words : List.of(
                new int[]{0xcb0103e9, 0x8a020128, 0xb5000048, RET, 0xb9403008, RET},
                // A W mask does not fill X9's high half with ones.
                new int[]{0x13000029, 0x8a020128, 0xb5000048, RET, 0xb9403008, RET},
                new int[]{0x93400029, 0xd5384602, 0x8a020128, 0xb5000048, RET, 0xb9403008, RET},
                new int[]{0xd5384602, 0xf100003f, 0x9a830048, 0xb5000048, RET, 0xb9403008, RET})) {
            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete(), Arrays.toString(words));
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test
    void unsignedDivisionPreservesHighBitsAndZeroDivisorBehavior() {
        long[][] cases = {{7, 3}, {-1, 2}, {Long.MIN_VALUE, -1}, {-1, Long.MIN_VALUE},
                {0x80000001L, 2}, {7, 0}, {0, 0}, {0, 3}, {-1, 1}};
        for (boolean wide : new boolean[]{false, true}) for (long[] pair : cases) {
            int[] words = new int[11];
            putConstant(words, 0, 1, pair[0]); putConstant(words, 4, 3, pair[1]);
            words[8] = wide ? 0x9ac30822 : 0x1ac30822;
            words[9] = wide ? 0xf9001802 : 0xb9003002; words[10] = RET;
            long a = wide ? pair[0] : pair[0] & 0xffffffffL;
            long b = wide ? pair[1] : pair[1] & 0xffffffffL;
            long quotient = b == 0 ? 0 : Long.divideUnsigned(a, b);
            var d = offset("member");
            var expected = wide ? bits64(quotient) : u32(quotient);
            var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                    store(scope("task_prio"), addressOf(argument(0), d), expected))));
            value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), 48);
        }
    }

    @Test
    void unsignedDivisionZeroRegistersAreNotTheStackPointer() {
        for (int word : new int[]{0x1adf0822, 0x1ac30be2, 0x1adf0be2, 0x9adf0822, 0x9ac30be2, 0x9adf0be2}) {
            var d = offset("member");
            var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                    store(scope("task_prio"), addressOf(argument(0), d), bits64(0)))));
            value(extract(image(512, word, 0xf9001802, RET), SYMBOLS, rules, PRIO).result(PRIO), 48);
        }
        for (int word : new int[]{0x1ac3083f, 0x9ac3083f, 0x1adf0bff, 0x9adf0bff})
            value(extract(image(512, word, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void unsignedDivisionByOneKeepsTheActualLoadedValue() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), load32(d)))));
        value(extract(image(512, 0xb9403001, 0x52800023, 0x1ac30820, RET), SYMBOLS, rules, PRIO).result(PRIO), 48);
    }

    @Test
    void constantMultiplicationWrapsAtTheInstructionWidth() {
        for (boolean wide : new boolean[]{false, true})
            for (long a : new long[]{0, 7, -1, Long.MIN_VALUE, 0x80000001L})
                for (long b : new long[]{0, 1, -1, 3, Long.MIN_VALUE}) {
                    int[] words = new int[11];
                    putConstant(words, 0, 1, a);
                    putConstant(words, 4, 3, b);
                    words[8] = wide ? 0x9b037c22 : 0x1b037c22; // MUL X/W2, X/W1, X/W3
                    words[9] = wide ? 0xf9001802 : 0xb9003002;
                    words[10] = RET;
                    var d = offset("member");
                    var expected = wide ? bits64(a * b) : u32((a * b) & 0xffffffffL);
                    var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                            store(scope("task_prio"), addressOf(argument(0), d), expected))));
                    value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), 48);
                }
    }

    @Test
    void simplifiedMultiplicationAndSbfxRespectConstrainedInputs() {
        for (boolean wide : new boolean[]{false, true})
            for (long input : new long[]{0, 1, 2, -1, Long.MIN_VALUE, 0x80000001L})
                for (long factor : new long[]{0, 1, -1, 2, wide ? Long.MIN_VALUE : 0x80000000L}) {
                    for (boolean mask : new boolean[]{false, true}) {
                        long expected = mask ? -(input & 1) : input * factor;
                        int[] words = new int[19];
                        putConstant(words, 0, 4, input);
                        putConstant(words, 4, 3, factor);
                        putConstant(words, 8, 5, expected);
                        words[12] = 0xeb04003f; // constrain the full source, then test W/X arithmetic
                        words[13] = 0x540000a1; // exclude inputs outside the exact domain
                        words[14] = mask ? (wide ? 0x93400022 : 0x13000022)
                                : (wide ? 0x9b037c22 : 0x1b037c22);
                        words[15] = wide ? 0xeb05005f : 0x6b05005f;
                        words[16] = 0x54000041; // B.NE done
                        words[17] = 0xb9403008;
                        words[18] = RET;
                        String context = "wide=" + wide + " input=" + input
                                + " factor=" + factor + " mask=" + mask;
                        checkBranchToMember(words, true, context);
                        words[16] = 0x54000040; // the opposite result must be impossible
                        checkBranchToMember(words, false, context);
                    }
                }
    }

    @Test
    void multiplicationCannotInventAnUnknownOperandOrNonlinearWitness() {
        var d = offset("member");
        var zeroStore = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                store(scope("task_prio"), addressOf(argument(0), d), bits64(0)))));
        // PMR supplies UNKNOWN, but UNKNOWN * 0 has an exact zero value.
        value(extract(image(512, 0xd5384609, 0xd2800003, 0x9b037d22, 0xf9001802, RET),
                SYMBOLS, zeroStore, PRIO).result(PRIO), 48);
        for (int factor : new int[]{1, 2, 3}) {
            var result = extract(image(512, 0xd5384609, 0xd2800003 | factor << 5,
                    0x9b037d22, 0xf9001802, RET), SYMBOLS, zeroStore, PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
        // Neither root*3 nor root*root may become an unconstrained fresh symbolic value.
        for (int factor : new int[]{0xd2800063, 0xaa0103e3}) {
            var result = extract(image(512, factor, 0x9b037c22, 0xb4000042, RET,
                    0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
        // The historical B.NE case has a feasible zero fallthrough. Its impossible taken arm
        // formerly exhausted the periodic budget before that valid witness could complete.
        for (boolean matchZero : new boolean[]{false, true}) {
            checkBranchToMember(new int[]{0x7100003f, 0x540000a1, 0x13000022,
                    0x7100005f, matchZero ? 0x54000041 : 0x54000040, 0xb9403008, RET}, matchZero, "matchZero=" + matchZero);
        }
    }

    @Test
    void widenedConstantProductsKeepUnsignedOrderAndExactRounding() {
        for (long input : new long[]{0, 1, 2, 0x7fffffffL, 0xffffffffL})
            for (long factor : new long[]{2, 3, 1000, 0xffffffffL}) {
                long product = input * factor;
                for (long other : new long[]{0, product - 1, product, product + 1, -1})
                    for (int kind = 0; kind < 4; kind++)
                        for (boolean constantRight : new boolean[]{false, true})
                            for (boolean expectedBranch : new boolean[]{false, true}) {
                                boolean comparison = switch (kind) {
                                    case 0 -> product == other;
                                    case 1 -> product != other;
                                    case 2 -> Long.compareUnsigned(product, other) < 0;
                                    default -> Long.compareUnsigned(product, other) <= 0;
                                };
                                int reject = new int[]{1, 0, 2, 8}[kind];
                                int[] words = new int[23];
                                words[0] = 0xb94000e1; // LDR W1,[X7].
                                words[1] = 0xf94004e2; // LDR X2,[X7,#8], a distinct scalar.
                                putConstant(words, 2, 4, input);
                                putConstant(words, 6, 5, other);
                                putConstant(words, 10, 3, factor);
                                words[14] = 0xeb04003f;
                                words[15] = 0x540000e1;
                                words[16] = 0xeb05005f;
                                words[17] = 0x540000a1;
                                words[18] = 0x9ba37c26; // UMULL X6,W1,W3.
                                words[19] = constantRight ? 0xeb0500df : 0xeb0200df;
                                words[20] = 0x54000040 | (expectedBranch ? reject : reject ^ 1);
                                words[21] = 0xb9403008;
                                words[22] = RET;
                                var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                                String context = "input=" + input + " factor=" + factor + " other=" + other
                                        + " kind=" + kind + " constant=" + constantRight + " truth=" + expectedBranch;
                                localReadCoverage(result);
                                if (comparison == expectedBranch) value(result, 48);
                                else assertTrue(result.candidates().isEmpty(), context);
                            }
            }
    }

    @Test
    void scaledRelationsCombinePeriodicDomainsWithoutMergingFreshReads() {
        int[] words = {0xb94000e1, 0xb94004e2, 0xd2800063, 0xd28000a4,
                0x7200003f, 0x54000100, 0x7200005f, 0x540000c0,
                0x9ba37c26, 0x9ba47c47, 0xeb0700df, 0x54000041, 0xb9403008, RET};
        checkBranchToMember(words, true, "odd x and y permit (5,3)");
        words[1] = 0xb94000e2;
        checkBranchToMember(words, true, "fresh reads at the same address permit (5,3)");
        words[1] = 0x2a0103e2;
        checkBranchToMember(words, false, "3*x = 5*x requires zero, excluded by odd x");
        words[1] = 0xb94000e2;
        words[7] = 0x540000c1;
        checkBranchToMember(words, false, "3*odd cannot equal 5*even");

        words[5] = 0x54000101;
        checkBranchToMember(words, true, "even x and y permit (10,6)");
        words[7] = 0x540000c0;
        checkBranchToMember(words, false, "3*even cannot equal 5*odd");
    }

    @Test
    void scaledParityRequiresOddFactorsEqualityAndBothLowBits() {
        // Odd x, even y. Each control changes one premise of the parity contradiction.
        int[] words = {0xb94000e1, 0xb94000e2, 0xd2800063, 0xd28000a4,
                0x7200003f, 0x54000100, 0x7200005f, 0x540000c1,
                0x9ba37c26, 0x9ba47c47, 0xeb0700df, 0x54000041, 0xb9403008, RET};
        words[2] = 0xd2800043;
        checkBranchToMember(words, true, "2*x = 5*y permits (5,2)");
        words[2] = 0xd2800063;
        words[7] = NOP;
        checkBranchToMember(words, true, "unconstrained y permits (5,3)");
        words[7] = 0x540000c1;
        words[11] = 0x54000042; // B.HS skips the target.
        checkBranchToMember(words, true, "3*x < 5*y permits (1,2)");
        words[11] = 0x54000040; // B.EQ skips the target.
        checkBranchToMember(words, true, "3*x != 5*y permits (1,2)");
    }

    @Test
    void scaledUnsignedBranchesDiscardContradictoryAlternativesBeforePropagation() {
        for (int factor : new int[] {3, 1000, 65535})
            for (int branch : new int[] {8, 9})
                for (boolean reverse : new boolean[] {false, true}) {
                    int[] words = {0xb94000e1, 0xf94004e2, 0xd2800003 | factor << 5,
                            0x9ba37c26, reverse ? 0xeb06005f : 0xeb0200df,
                            0x54000040 | branch, 0xb9403008, RET};
                    // Both sides of B.HI/B.LS have witnesses; contradictory flag alternatives do not.
                    var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                    value(result, 48);
                }
    }

    @Test
    void proportionalScaledBoundsPreserveStrictnessAndReadIdentity() {
        int[] words = {0xb94000e1, 0xb94004e2, 0xd2800063, 0xd28000a4,
                0x9ba37c26, 0x9ba47c47, 0xeb0700df, 0x54000128,
                0xd28000c3, 0xd2800144, 0xd503201f,
                0x9ba37c26, 0x9ba47c47, 0xeb0600ff, 0x54000042, 0xb9403008, RET};
        // 3*x <= 5*y and 10*y < 6*x cannot both hold.
        checkBranchToMember(words, false, "proportional scaled bounds");
        words[14] = 0x54000048; // Inclusive reverse bound permits equality.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[14] = 0x54000042;
        words[10] = 0xb94000e1; // Reloading the same address is a fresh independent value.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[10] = 0xd503201f;
        words[8] = 0xd28000e3; // 10*y < 7*x is not an opposite proportional bound.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void isolatedBitSlicesCompareWithScalarsAtSignedAndUnsignedBoundaries() {
        for (int mask : new int[] {1, 2047})
            for (boolean shifted : new boolean[] {false, true})
                for (int x : new int[] {0, 1, mask, mask + 1, -1, Integer.MIN_VALUE})
                    for (int y : new int[] {0, 1, mask})
                        for (int branch : new int[] {0, 1, 3, 2, 11, 10}) {
                            int[] words = {0xb94000e1, 0xb94004e2, shifted ? 0x53057c42 : 0xd503201f,
                                    0xd2800003 | mask << 5, 0x0a030044,
                                    0, 0, 0, 0, 0, 0, 0, 0,
                                    0x6b05003f, 0x540000c1, 0x6b06009f, 0x54000081,
                                    0x6b04003f, 0x54000040 | branch, 0xb9403008, RET};
                            putConstant(words, 5, 5, Integer.toUnsignedLong(x));
                            putConstant(words, 9, 6, y);
                            boolean taken = switch (branch) {
                                case 0 -> x == y;
                                case 1 -> x != y;
                                case 3 -> Integer.compareUnsigned(x, y) < 0;
                                case 2 -> Integer.compareUnsigned(x, y) >= 0;
                                case 11 -> x < y;
                                default -> x >= y;
                            };
                            var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
                            localReadCoverage(result);
                            if (!taken) value(result, 48);
                            else assertTrue(result.candidates().isEmpty());
                        }
    }

    @Test
    void projectionRelationsPreserveSharedReadsAndRejectUnmodelledFullValueLinks() {
        int[] words = {0xb94000e1, 0xb94004e2, 0xd280ffe3, 0x0a030044,
                0x6b04003f, 0x540000c8, 0xd503201f, 0x0a030045,
                0x6b05003f, 0x54000049, 0xb9403008, RET};
        // x <= slice(y) followed by x > the same slice(y) is impossible.
        checkBranchToMember(words, false, "same projection");
        words[6] = 0xb94004e2; // A fresh read from the same address permits different slices.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[6] = 0xd503201f;
        words[7] = 0x2a0203e5; // The complete source value cannot become an independent variable.
        var mixed = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(mixed.complete());
        assertTrue(mixed.candidates().isEmpty());
        assertEquals("code.path_unproven", observation(mixed).semanticProof().orElseThrow().reason().value());
        words[6] = 0x53017c42; // Two overlapping projections of the same source need a joint model.
        words[7] = 0x0a030045;
        var overlapping = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(overlapping.complete());
        assertTrue(overlapping.candidates().isEmpty());
        words[4] = 0x7120005f; // Constrain the full source to 2048 before comparing its low bits.
        words[5] = 0x540000c1;
        words[6] = 0xd503201f;
        words[8] = 0x6b04003f;
        words[9] = 0x54000041;
        var fullDomain = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(fullDomain.complete());
        assertTrue(fullDomain.candidates().isEmpty());
    }

    private static void putConstant(int[] words, int start, int register, long bits) {
        for (int half = 0; half < 4; half++)
            words[start + half] = (half == 0 ? 0xd2800000 : 0xf2800000)
                    | half << 21 | (int) ((bits >>> (half * 16)) & 0xffff) << 5 | register;
    }

    @Test
    void reflectedSubtractionAgreesWithConcreteWordAndDoublewordArithmetic() {
        long[] inputs = java.util.stream.LongStream.concat(java.util.stream.LongStream.range(0, 16),
                java.util.stream.LongStream.of(-1, Long.MIN_VALUE, Long.MAX_VALUE,
                        0x1_00000000L, 0x7fffffffL, 0x80000000L, 0xffffffffL)).toArray();
        for (boolean wide : new boolean[] {false, true})
            for (boolean signed : new boolean[] {false, true})
                for (long c : new long[] {0, 5})
                    for (long input : inputs) {
                        int[] words = new int[19];
                        long[] constants = {input, c, 7};
                        int[] registers = {4, 3, 5};
                        for (int k = 0; k < constants.length; k++)
                            for (int half = 0; half < 4; half++)
                                words[k * 4 + half] = (half == 0 ? 0xd2800000 : 0xf2800000)
                                        | half << 21 | (int) ((constants[k] >>> (half * 16)) & 0xffff) << 5
                                        | registers[k];
                        words[12] = wide ? 0xeb04003f : 0x6b04003f; // constrain captured input
                        words[13] = 0x540000a1; // B.NE done
                        words[14] = wide ? 0xcb010062 : 0x4b010062; // c-input
                        words[15] = wide ? 0xeb05005f : 0x6b05005f;
                        words[16] = signed ? 0x5400004a : 0x54000042; // B.GE / B.HS done
                        words[17] = 0xb9403008;
                        words[18] = RET;
                        String context = "wide=" + wide + " signed=" + signed + " c=" + c + " input=" + input;
                        long difference = c - input;
                        boolean expected = wide ? (signed ? difference < 7 : Long.compareUnsigned(difference, 7) < 0)
                                : (signed ? (int) difference < 7 : Integer.compareUnsigned((int) difference, 7) < 0);
                        checkBranchToMember(words, expected, context);
                    }
    }

    @Test
    void constantComparisonDomainsExcludeImpossibleUnsignedAndSignedEdges() {
        // x <u 0; x >u UINT64_MAX; x <s INT64_MIN; x <s 1 then x >=s 2.
        int[][] programs = {
            {0xf100003f, 0x54000043, RET, 0xb9403008, RET},
            {0x92800002, 0xeb02003f, 0x54000048, RET, 0xb9403008, RET},
            {0xd2f00002, 0xeb02003f, 0x5400004b, RET, 0xb9403008, RET},
            {0xf100043f, 0x5400006a, 0xf100083f, 0x5400004a, RET, 0xb9403008, RET},
            // x >u 1 followed by x <=u 1.
            {0xf100043f, 0x54000069, 0xf100043f, 0x54000049, RET, 0xb9403008, RET}
        };
        for (int[] program : programs) {
            var result = extract(image(512, program), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            localReadCoverage(result);
            assertTrue(result.candidates().isEmpty(), Arrays.toString(program));
        }
    }

    @Test
    void constantComparisonsKeepWitnessesAndSeparateFreshReads() {
        int[][] programs = {
            {0xf100043f, 0x54000048, RET, 0xb9403008, RET}, // x >u 1
            // A second read from the same address may differ from the first.
            {0xf9400861, 0xf100043f, 0x54000089, 0xf9400861, 0xf100043f, 0x54000049,
                RET, 0xb9403008, RET},
            // x + 1 == 0 and x >u 1 is feasible at UINT64_MAX.
            {0x91000422, 0xb5000062, 0xf100043f, 0x54000048, RET, 0xb9403008, RET}
        };
        for (int[] program : programs)
            value(extract(image(512, program), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void zeroExtendedReadsRespectTheirOriginalWidthInComparisons() {
        value(extract(image(512, 0xb9401061, 0x7100043f, 0x54000048, RET, 0xb9403008, RET),
                      SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        // A zero-extended 32-bit read cannot be greater than UINT32_MAX in an X comparison.
        checkBranchToMember(new int[]{0xb9401061, 0xb2407fe2, 0xeb02003f, 0x54000048,
                                     RET, 0xb9403008, RET}, false, "zero extended word");
    }

    @Test
    void signBitTestsStayCorrelatedWithEqualCapturedPriorities() {
        int[] words = {0xb9400029, 0xb940004a, 0x6b0a013f, 0x54000081,
                0x36f80069, 0x37f8004a, 0xb9403008, RET};
        checkBranchToMember(words, false, "sign of equal reads");
        words[5] = 0x36f8004a; // Equal captured values may both have bit31 set.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void halfwordExclusiveReadRetainsItsRangeThroughAWordReadAndMask() {
        int[] words = {0x485f7c29, 0x12003d29, 0x7140413f, 0x54000042,
                RET, 0xb9403008, RET};
        checkBranchToMember(words, false, "zero-extended halfword cannot reach 65536");
        words[2] = 0x7100053f; // It can be >= 1.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void signedByteExtendedToXRemainsKnownWhenReadThroughW() {
        flag(predicate(0x39800029, 0x6b09013f, 0x54000041, RET, 0xd5384108, RET), false);
        flag(predicate(0x39800029, 0x6b09013f, 0x54000040, RET, 0xd5384108, RET), true);
    }

    @Test
    void entryZeroGuardIsIntersectedWithLaterUnsignedRange() {
        checkGuardedBranch(new int[]{0xf100043f, 0x54000048, RET, 0xb9403008, RET},
                RulePattern.Guard.ROOT_ZERO, false);
    }

    @Test
    void lowMaskRemainsCorrelatedWithTheFullCapturedValue() {
        // x & 1 != 0 followed by x == 0 cannot be accepted by forgetting the first condition.
        checkBranchToMember(new int[]{0x92400022, 0xb4000062, 0xf100003f, 0x54000040,
                                     RET, 0xb9403008, RET}, false, "low mask versus full value");
    }

    @Test
    void sparseMaskRemainsCorrelatedWithItsFullSourceValue() {
        // x & 5 != 0 followed by x == 0 is impossible, even though the mask has a gap.
        checkBranchToMember(new int[]{0xd28000a3, 0x8a030022, 0xb4000062, 0xf100003f,
                0x54000040, RET, 0xb9403008, RET}, false, "sparse mask versus full value");
    }

    @Test
    void contiguousMaskConditionsAgreeWithEnumeratedCapturedValues() {
        for (int maskInstruction : new int[]{0x721c0d1f, 0x72181d1f}) {
            int mask = maskInstruction == 0x721c0d1f ? 0xf0 : 0xff00;
            int[] inputs = java.util.stream.IntStream.concat(java.util.stream.IntStream.range(0, 32),
                    java.util.stream.IntStream.of(127, 255, 256, 257, 511, 512, 1023, 4095)).toArray();
            for (int input : inputs) {
                // Only the path whose captured load equals input reaches the mask test.
                int[] words = {0xb9400028, 0x7100011f | (input << 10),
                        0x54000081, maskInstruction, 0x54000040, 0xb9403008, RET};
                checkBranchToMember(words, (input & mask) != 0, "input=" + input + " mask=" + mask);
            }
        }
    }

    @Test
    void wordTruncationDoesNotConstrainUnobservedUpperBitsToZero() {
        value(extract(image(512, 0x7100003f, 0x54000081, 0xf100003f,
                0x54000040, 0xb9403008, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        checkBranchToMember(new int[]{0x7100003f, 0x54000080, 0xf100003f,
                0x54000041, 0xb9403008, RET}, false, "word versus full-width zero");
        // Low word == 1 and high word == 1 permit 2^32+1, which differs from full-width 1.
        value(extract(image(512, 0x7100043f, 0x540000e1, 0xd360fc29, 0xf100053f,
                0x54000081, 0xf100043f, 0x54000040, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void overlappingAndShiftedSlicesRemainConstraintsOnOneScalar() {
        int[] words = {0xb9400028, 0x7103fd1f, 0x540000e8, 0x721c0d1f, 0x540000a1,
                0x53041d09, 0x7100053f, 0x54000041, 0xb9403008, RET};
        // High nibble is zero but the same nibble, extracted with UBFX, must equal one.
        checkBranchToMember(words, false, "overlapping slices");
        words[6] = 0x7100013f; // Extracted nibble == 0 is consistent.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        value(extract(image(512, 0xb9400028, 0x7108011f, 0x540000c1, 0x12181d0a,
                0x53087d4a, 0x7100095f, 0x54000041, 0xb9403008, RET),
                SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void overlappingZeroSlicesCloseAfterOneWholePeriod() {
        int[] words = {0x372800c1, 0x373000a1, 0xf27b043f,
                0x54000041, RET, 0xb9403008, RET};
        checkBranchToMember(words, false, "overlapping zero slices");
    }

    @Test
    void slicePeriodStartsAtTheLowerBoundAndIncludesEveryConstraint() {
        for (long lower : new long[]{0, 1, 3, 5, 15, 17, 31, 33, -40})
            for (int length : new int[]{0, 1, 2, 3, 4, 15, 16, 31, 32, 35})
                for (int lowBits = 0; lowBits < 4; lowBits++) {
                    int[] words = new int[22];
                    putConstant(words, 0, 4, lower); putConstant(words, 4, 5, lower + length);
                    words[8] = 0xf9400068;
                    words[9] = 0xeb04011f; words[10] = 0x54000163;
                    words[11] = 0xeb05011f; words[12] = 0x54000128;
                    words[13] = 0x92400509; words[14] = 0xf100013f | lowBits << 10;
                    words[15] = 0x540000c1;
                    words[16] = 0xf27c011f; words[17] = 0x54000061;
                    words[18] = RET; words[19] = NOP; words[20] = 0xb9403008; words[21] = RET;
                    boolean expected = false;
                    for (int i = 0; i <= length; i++)
                        expected |= ((lower + i) & 3) == lowBits && ((lower + i) & 16) != 0;
                    String context = "lower=" + lower + " length=" + length + " lowBits=" + lowBits;
                    checkBranchToMember(words, expected, context);
                }
    }

    @Test
    void periodicDomainsPropagateThroughEqualityAndOrder() {
        int[] words = {0xb9400028, 0xb9400049, 0x71003d1f, 0x54000148, 0x71003d3f,
                0x54000108, 0x7200011f, 0x540000c0, 0x7200013f, 0x54000081,
                0x6b09011f, 0x54000041, 0xb9403008, RET};
        // Two values in [0,15], one odd and one even, cannot be equal.
        checkBranchToMember(words, false, "opposite parity");
        words[11] = 0x54000042; // Odd < even has a witness (1,2).
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[11] = 0x54000041;
        words[9] = 0x54000080; // Both odd, so equality has witness (1,1).
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void equalFullWidthValuesSharePeriodicConstraintsWithoutMergingReads() {
        int[] words = {0xb9400028, 0xb9400049, NOP, NOP, NOP, NOP,
                0x7200011f, 0x540000c0, 0x7200013f, 0x54000081, 0x6b09011f,
                0x54000041, 0xb9403008, RET};
        checkBranchToMember(words, false, "equal words with opposite parity");
        words[9] = 0x54000080; // Both odd have a common witness.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[9] = 0x54000081;
        words[1] = 0xb9400029; // Same address, fresh read into w9: odd and even can differ.
        words[11] = 0x54000040; // Reject equality; take the unequal witness.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[11] = 0x54000042; // A one-way unsigned order does not imply equality.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[0] = 0xf9400028;
        words[1] = 0xf9400049;
        words[6] = 0xf240011f;
        words[8] = 0xf240013f;
        words[10] = 0xeb09011f;
        words[11] = 0x54000041;
        checkBranchToMember(words, false, "equal doublewords with opposite parity");
        words[9] = 0x54000080;
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
    }

    @Test
    void periodicDomainsPreserveSignedVersusUnsignedOrder() {
        int[] words = {0xb9400028, 0xb9400049, 0x7100011f, 0x5400010a, 0x7100013f,
                0x540000cb, 0x7200011f, 0x54000080, 0x6b09011f, 0x5400004a, 0xb9403008, RET};
        // A negative odd word is signed-less than a nonnegative word.
        value(extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 48);
        words[9] = 0x54000042; // The same pair cannot be unsigned-less.
        checkBranchToMember(words, false, "signed and unsigned order");
    }

    @Test
    void compoundFlagsCannotInventAnImpossibleHighBranch() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        // A value is never unsigned-higher than itself.
        for (var words : List.of(
                new int[]{0xeb01003f, 0x54000068, RET, NOP, 0xb9405008, RET},
                new int[]{0xeb01003f, 0x54000069, 0xb9405008, RET, RET})) {
            var result = extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO);
            checkLocalMiss(result, Arrays.toString(words));
            int target = words.length == 6 ? 4 : 2;
            assertEquals(0xb9405008, words[target]);
            words[target] = 0xd5384108;
            var reachable = predicate(words);
            assertTrue(reachable.complete());
            flag(reachable, false);
        }
        // Distinct captured operands now have a relational proof, including NOT(AND).
        value(extract(image(512, 0xeb02003f, 0x54000069, 0xb9405008, RET, RET),
                SYMBOLS, rules, PRIO).result(PRIO), 80);
    }

    @Test
    void overwrittenRegisterKeysPreserveReadModifyWriteAndPartialDefinitions() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read64(addressOf(argument(0), d))))));
        // Branch chooses x8=65536 or 0. A complete overwrite must forget both old values.
        int[] program = {0xb4000061, 0xd2a00028, 0x14000002, 0xd2800008,
                0xd2800408, 0x8b080008, 0xf9400100, RET};
        value(extract(image(512, program), SYMBOLS, rules, PRIO).result(PRIO), 32);
        // ADD reads the old value before writing; MOVK retains the unmodified high half.
        for (int instruction : new int[]{0x91008108, 0xf2800608}) {
            program[4] = instruction;
            var result = extract(image(512, program), SYMBOLS, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
            assertTrue(result.complete());
            assertEquals(2, result.candidates().size());
            assertFalse(result.usable());
            long low = instruction == 0x91008108 ? 32 : 48;
            assertEquals(Set.of(low, low + 65536), result.candidates().stream()
                    .map(candidate -> candidate.value().value().toBits())
                    .collect(java.util.stream.Collectors.toSet()));
            assertEquals(FactState.CONFLICT, result.state());
        }
    }

    @Test
    void returnCaseGuardsRemainObservableAfterTheArgumentRegisterIsOverwritten() {
        byte[] bytes = image(512, 0xb4000060, 0x52800000, 0x14000002, 0x52800000, RET);
        for (int zeroCase : new int[]{0, 1}) {
            var relation = returnsAll(scope("remove_waiter"), argument(0),
                    caseOf(RulePattern.Guard.ROOT_ZERO, u32(zeroCase)),
                    caseOf(RulePattern.Guard.ROOT_NONZERO, u32(1 - zeroCase)));
            // Both branches return zero, so each two-case contract has one counterexample.
            flag(extract(bytes, PREDICATE_SYMBOLS, predicate(relation), READ).result(READ), false);
        }
    }

    @Test
    void constraintsThroughDeadValuesPreserveBothFeasibleOffsetsAtAJoin() {
        // a < b; b is either 1 or 2. b is overwritten at the join, but b's constraints
        // still restrict a. Forgetting b=1/b=2 would incorrectly merge the two domains.
        int[] words = {0xf9400061, 0xf9400082, 0xeb02003f, 0x54000182,
                0xf100045f, 0x54000060, 0xf100085f, 0x54000101,
                0xd2800002, 0xeb0500bf, 0xb5000061, 0xb9402008,
                RET, 0xb9403008, RET, RET};
        // Require independent support so the first local match cannot end this search.
        var result = extract(image(512, words), SYMBOLS, firstMemberRead(), PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        localReadCoverage(result);
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(Set.of(32L, 48L), result.candidates().stream()
                .map(candidate -> candidate.value().value().toBits())
                .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void retryLoopKeepsCandidateAndDoesNotExhaustLaterRuleBudget() {
        var d = offset("field");
        var first = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        var second = CodeRules.memberOffset("task_struct", "pid", d,
                returnsAll(scope("pid_reader"), argument(0), read32(addressOf(argument(0), d))));
        byte[] bytes = image(
                768, 0x9100c008, 0x52800029, 0x885ffd0a, 0x880b7d09, 0x35ffffcb, 0xb940500c, RET);
        put(bytes, 0x200, 0xb9403000, RET);
        String symbols = SYMBOLS + "ffff000000000200 T pid_reader\n";
        var rules = new CodeRuleSet(List.of(first, second));
        var report = extract(bytes, symbols, rules, PRIO, PID);
        var result = report.result(PRIO);
        value(result, 80);
        value(report.result(PID), 48);
        var early = observation(result).semanticProof().orElseThrow();
        assertFalse(result.complete());
        assertEquals("code.evidence_sufficient", early.reason().value());
        assertTrue(early.obligations().stream().noneMatch(o -> o.kind().equals("StateInvariant")));

        // Revisit the same retry loop without stopping at the first successful load.
        var checked = extract(bytes, symbols, rules, PRIO_TWO_SITES, PID);
        value(checked.result(PID), 48);
        var retry = checked.result(PRIO_TWO_SITES);
        assertTrue(retry.complete());
        assertFalse(retry.usable());
        assertEquals(1, retry.candidates().size());
        assertEquals(80, retry.candidates().get(0).value().value().toBits());
        assertTrue(observation(retry).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(o -> o.kind().equals("StateInvariant") && o.domainClosed()
                        && o.status() == CodeSemanticProof.Status.SATISFIED));
    }

    @Test
    void exclusiveResultIncludesFailureAndRequiresMatchingMonitor() {
        var zero = returnsAll(scope("remove_waiter"), argument(0), u32(0));
        var bytes = image(512, 0x9100c008, 0x52800029, 0x885ffd0a, 0x88007d09, RET);
        var result = extract(bytes, PREDICATE_SYMBOLS, predicate(zero), READ).result(READ);
        flag(result, false); // STXR may return 1; "always succeeded" is refuted.
        put(bytes, 0x108, NOP); // No corresponding exclusive read.
        result = extract(bytes, PREDICATE_SYMBOLS, predicate(zero), READ).result(READ);
        assertFalse(result.complete());
        assertEquals("code.exclusive_monitor_unproven",
                observation(result).semanticProof().orElseThrow().reason().value());
        put(bytes, 0x108, 0xc85ffd0a); // 64-bit load cannot justify a 32-bit store pair.
        assertFalse(
                extract(bytes, PREDICATE_SYMBOLS, predicate(zero), READ).result(READ).complete());
        var interveningStore =
                image(512, 0x9100c008, 0x52800029, 0x885ffd0a, 0xb9000029, 0x88007d09, RET);
        assertFalse(extract(interveningStore, PREDICATE_SYMBOLS, predicate(zero), READ)
                        .result(READ)
                        .complete());
    }

    @Test
    void compareExchangeReturnsOldValueAndContinuesToFreshRead() {
        var d = offset("pointer");
        var readAfter = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var rules = new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "prio", d, readAfter)));
        // CAS w10,w9,[x8]; old value is returned in w10, but x0 retains the object root.
        value(extract(image(512, 0x9100c008, 0x52800029, 0x2a1f03ea, 0x88ea7d09, 0xb940500b, RET),
                      SYMBOLS, rules, PRIO)
                        .result(PRIO),
                80);
        var old = CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0), read32(addressOf(argument(0), d))));
        value(extract(image(512, 0x9100c008, 0x52800029, 0x2a1f03ea, 0x88ea7d09, 0x2a0a03e0, RET),
                      SYMBOLS, new CodeRuleSet(List.of(old)), PRIO)
                        .result(PRIO),
                48);
        var captured = read32(addressOf(argument(0), d));
        var sameRead = CodeRules.memberOffset("task_struct", "prio", d,
                returnsAll(scope("task_prio"), argument(0),
                        bitOr(zeroExtend64(captured), shiftLeft(zeroExtend64(captured), 32))));
        // CAS old value and the following ordinary read are separate memory observations.
        assertTrue(extract(image(512, 0x9100c008, 0x52800029, 0x2a1f03ea, 0x88ea7d09, 0xb9400109,
                                   0xaa098140, RET),
                SYMBOLS, new CodeRuleSet(List.of(sameRead)), PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void budgetKeepsEarlierEventCandidateWithoutClaimingCoverage() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        // One branch observes the field; the other keeps growing a symbolic address.
        var result = extract(image(512, 0xb4000061, 0xb9403008, RET, 0x91000442, 0x17ffffff),
                SYMBOLS, rules, PRIO)
                             .result(PRIO);
        assertFalse(result.complete());
        assertFalse(result.candidates().isEmpty());
    }

    @Test
    void expensiveSourceCannotStarveExistingPidTgidRulesInEitherRequestOrder() {
        var rules = new ArrayList<CodeRule>(firstMemberRead().rules());
        rules.addAll(TaskRules.create().rules().subList(1, 3));
        byte[] bytes = image(1024, 0xb4000061, 0xb9403008, RET, 0x91000442, 0x17ffffff);
        put(bytes, 0x200, 0xd5384108, 0xb40000a8, 0xb9461d09, 0xb9861908,
                0xaa098100, RET, 0x928002a0, RET);
        String symbols = SYMBOLS + "ffff000000000200 T bpf_get_current_pid_tgid\n";
        for (var order : List.of(new FactQuery<?>[]{PRIO, PID, TGID},
                                 new FactQuery<?>[]{TGID, PID, PRIO})) {
            var report = extract(bytes, symbols, new CodeRuleSet(rules), order);
            value(report.result(PID), 0x618);
            value(report.result(TGID), 0x61c);
            var expensive = report.result(PRIO);
            value(expensive, 48);
            assertFalse(expensive.complete());
            var hit = observation(expensive);
            assertEquals(List.of(0x100L, 0x104L),
                    hit.instructions().stream().map(i -> i.textRelativePc().toBits()).toList());
            assertEquals("code.evidence_sufficient", hit.semanticProof().orElseThrow().reason().value());
            assertTrue(hit.semanticProof().orElseThrow().obligations().stream()
                    .noneMatch(o -> o.kind().equals("EvaluationStop")));
        }
    }

    /** A real witness and a finite alternate path longer than the diagnostic lift limit. */
    private static byte[] longAlternative(int otherExit) {
        var bytes = image(8192, 0xb40000a1, 0xb40000c2, 0xb9403000, 0x51019000, RET, otherExit, RET);
        int[] path = new int[1050];
        Arrays.fill(path, NOP);
        path[path.length - 1] = RET;
        put(bytes, 0x11c, path);
        return bytes;
    }

    private static CodeRule subtractionWitness() {
        var d = offset("member");
        return CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.SUBTRACT_RESULT,
                        subtract(load32(d), u32(100))));
    }

    @Test
    void longAlternativePreservesPidTgidAndTheEarlierWitnessInEitherOrder() {
        var rules = new ArrayList<CodeRule>();
        rules.add(subtractionWitness());
        rules.addAll(TaskRules.create().rules().subList(1, 3));
        var bytes = longAlternative(RET);
        put(bytes, 0x1800, 0xd5384108, 0xb40000a8, 0xb9461d09, 0xb9861908,
                0xaa098100, RET, 0x928002a0, RET);
        String symbols = SYMBOLS + "ffff000000001800 T bpf_get_current_pid_tgid\n";
        for (var order : List.of(new FactQuery<?>[]{PRIO_TWO_SITES, PID, TGID},
                                 new FactQuery<?>[]{TGID, PID, PRIO_TWO_SITES})) {
            var report = extract(bytes, symbols, new CodeRuleSet(rules), order);
            value(report.result(PID), 0x618);
            value(report.result(TGID), 0x61c);
            var result = report.result(PRIO_TWO_SITES);
            assertFalse(result.usable());
            assertEquals(1, result.candidates().size());
            assertEquals(48, result.candidates().get(0).value().value().toBits());
            var proof = observation(result).semanticProof().orElseThrow();
            assertEquals(CodeSemanticProof.Status.SATISFIED, proof.status());
            assertEquals(1, proof.witnesses().size());
            if (Boolean.getBoolean("kse.debug.semanticLimits")) {
                assertFalse(result.complete());
                assertEquals("code.budget_exhausted", proof.reason().value());
            } else {
                assertTrue(result.complete());
                assertTrue(proof.coverageClosed());
            }
            checkLongAlternativeStop(proof);
        }
    }

    private static void checkLongAlternativeStop(CodeSemanticProof proof) {
        var stops = proof.obligations().stream().filter(o -> o.kind().equals("EvaluationStop")).toList();
        if (Boolean.getBoolean("kse.debug.semanticLimits")) {
            assertEquals(1, stops.size());
            assertEquals("code.budget_exhausted", stops.get(0).reason().value());
            assertEquals(CodeSemanticProof.Status.UNKNOWN, stops.get(0).status());
            assertFalse(stops.get(0).domainClosed());
        } else {
            assertTrue(stops.isEmpty());
        }
    }

    @Test
    void laterSourceOfSameQueryCompletesWhileEarlierSourceUsesBudget() {
        var d = offset("member");
        var fast = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("fast"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        byte[] bytes = image(1024, 0xb4000061, 0xb9403008, RET, 0x91000442, 0x17ffffff);
        put(bytes, 0x200, 0xb9403008, RET);
        var slow = firstMemberRead().rules().get(0);
        for (var order : List.of(List.of(slow, fast), List.of(fast, slow))) {
            var result = extract(bytes, SYMBOLS + "ffff000000000200 T fast\n",
                    new CodeRuleSet(order), PRIO).result(PRIO);
            var observations = result.attempts().stream()
                    .filter(FactAttempt.FromSource.class::isInstance)
                    .map(FactAttempt.FromSource.class::cast)
                    .flatMap(a -> a.codeRule().stream()).toList();
            assertEquals(2, observations.size());
            assertEquals(order.get(0), observations.get(0).rule());
            assertEquals(order.get(1), observations.get(1).rule());
            var fastProof = observations.get(order.indexOf(fast)).semanticProof().orElseThrow();
            assertTrue(fastProof.coverageClosed());
            assertEquals(48, fastProof.byteOffset().orElseThrow().toBits());
            assertFalse(observations.get(order.indexOf(slow))
                    .semanticProof().orElseThrow().coverageClosed());
        }
    }

    @Test
    void cartesianJoinKeepsCompleteLocalTuplesAndLetsOtherQueriesFinish() {
        var d = offset("member");
        var leaf = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var slow = CodeRules.memberOffset("task_struct", "prio", d, allOf(leaf, leaf));
        var fast = CodeRules.memberOffset("task_struct", "pid", d,
                returnsAll(scope("fast"), argument(0), read32(addressOf(argument(0), d))));
        byte[] bytes = image(8192);
        // The two 70-way leaves need only one compatible pair for the default policy.
        List<Integer> choices = new ArrayList<>();
        memberChoiceTree(choices, 0, 70);
        put(bytes, 0x100, choices.stream().mapToInt(Integer::intValue).toArray());
        int[] delayed = new int[700];
        Arrays.fill(delayed, NOP);
        delayed[698] = 0xb9403000;
        delayed[699] = RET;
        put(bytes, 0x800, delayed);
        var report = extract(bytes, SYMBOLS + "ffff000000000800 T fast\n",
                new CodeRuleSet(List.of(slow, fast)), PRIO, PID);
        value(report.result(PID), 48);
        var local = report.result(PRIO);
        var proof = observation(local).semanticProof().orElseThrow();
        assertFalse(proof.coverageClosed());
        assertEquals("code.evidence_sufficient", proof.reason().value());
        assertEquals(1, proof.witnesses().size());
        // Both identical leaves must bind the same tree load. Do not prescribe traversal order.
        var witness = proof.witnesses().get(0);
        var sites = witness.offsetBindingSites().get(d);
        assertEquals(1, sites.size());
        int index = Math.toIntExact((sites.get(0).toBits() - 0x100) / 4);
        int load = choices.get(index);
        assertEquals(0xb9400008, load & ~(0xfff << 10));
        long expected = ((load >>> 10) & 0xfff) * 4L;
        assertEquals(expected, witness.offsetBindings().get(d).toBits());
        value(local, expected);
    }

    @Test
    void cartesianJoinRequiresBothLeavesToFinishWithCompatibleOffsets() {
        var d = offset("member");
        var left = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var right = returnsAll(scope("fast"), argument(0), read32(addressOf(argument(0), d)));
        var rules = new CodeRuleSet(List.of(
                CodeRules.memberOffset("task_struct", "prio", d, allOf(left, right)),
                CodeRules.memberOffset("task_struct", "pid", d, right)));
        String symbols = SYMBOLS + "ffff000000000800 T fast\n";
        var bytes = image(8192);
        List<Integer> choices = new ArrayList<>();
        memberChoiceTree(choices, 0, 70);
        put(bytes, 0x100, choices.stream().mapToInt(Integer::intValue).toArray());

        // Both leaves finish, but offset 304 is outside the tree's range of 0..276.
        put(bytes, 0x800, 0xb9413000, RET);
        var mismatch = extract(bytes, symbols, rules, PRIO, PID);
        value(mismatch.result(PID), 304);
        var rejected = mismatch.result(PRIO);
        assertTrue(rejected.complete());
        assertTrue(rejected.candidates().isEmpty());
        var refuted = observation(rejected).semanticProof().orElseThrow();
        assertEquals(CodeSemanticProof.Status.REFUTED, refuted.status());
        assertTrue(refuted.witnesses().isEmpty());
        assertEquals(2, refuted.obligations().stream().filter(o ->
                o.status() == CodeSemanticProof.Status.SATISFIED && o.domainClosed()).count());

        // The left leaf finishes before the diagnostic lift limit interrupts the right leaf.
        int[] delayed = new int[1050];
        Arrays.fill(delayed, NOP);
        delayed[1048] = 0xb9403000;
        delayed[1049] = RET;
        put(bytes, 0x800, delayed);
        var report = extract(bytes, symbols, rules, PRIO, PID);
        var result = report.result(PRIO);
        var proof = observation(result).semanticProof().orElseThrow();
        assertTrue(proof.obligations().stream().anyMatch(o -> o.kind().equals("ValueAt")
                && o.status() == CodeSemanticProof.Status.SATISFIED && o.domainClosed()));
        if (Boolean.getBoolean("kse.debug.semanticLimits")) {
            assertFalse(result.complete());
            assertFalse(result.usable());
            assertTrue(result.candidates().isEmpty());
            assertFalse(proof.coverageClosed());
            assertTrue(proof.witnesses().isEmpty());
            assertEquals(CodeSemanticProof.Status.UNKNOWN, proof.status());
            assertEquals("code.budget_exhausted", proof.reason().value());
            assertTrue(proof.obligations().stream().anyMatch(o -> o.kind().equals("Returns")
                    && o.status() == CodeSemanticProof.Status.UNKNOWN && !o.domainClosed()));
        } else {
            value(report.result(PID), 48);
            value(result, 48);
            assertTrue(result.complete());
            assertTrue(proof.coverageClosed());
            assertEquals(1, proof.witnesses().size());
            var sites = proof.witnesses().get(0).offsetBindingSites().get(d);
            assertEquals(2, sites.size());
            assertTrue(sites.stream().anyMatch(pc -> pc.toBits() < 0x800));
            assertTrue(sites.contains(UInt64.fromBits(0x800 + 1048 * 4)));
        }
    }

    /** CMP/B.HS tree selects one of the offsets using the unconstrained x1 argument. */
    private static void memberChoiceTree(List<Integer> words, int first, int end) {
        if (end - first == 1) {
            words.add(0xb9400008 | (first << 10));
            words.add(RET);
            return;
        }
        int middle = (first + end) / 2;
        words.add(0xf100003f | (middle << 10)); // CMP x1, #middle
        int branch = words.size();
        words.add(0);
        memberChoiceTree(words, first, middle);
        words.set(branch, 0x54000002 | ((words.size() - branch) << 5));
        memberChoiceTree(words, middle, end);
    }

    @Test
    void interleavedSourcesStillShareOneLiftCeiling() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(
                CodeRules.memberOffset("task_struct", "prio", d,
                        returnsAll(scope("task_prio"), argument(0), read32(addressOf(argument(0), d)))),
                CodeRules.memberOffset("task_struct", "pid", d,
                        returnsAll(scope("fast"), argument(0), read32(addressOf(argument(0), d))))));
        byte[] bytes = image(8192);
        int[] words = new int[700];
        Arrays.fill(words, NOP);
        words[698] = 0xb9403000;
        words[699] = RET;
        put(bytes, 0x100, words);
        put(bytes, 0x1000, words);
        String symbols = SYMBOLS + "ffff000000001000 T fast\n";
        value(extract(bytes, symbols, rules, PID).result(PID), 48);
        int previousLifts = FaultInjectingSleighFactory.lifts.get();
        var combined = extract(bytes, symbols, rules, PRIO, PID);
        boolean diagnostic = Boolean.getBoolean("kse.debug.semanticLimits");
        int visited = 0;
        for (var query : List.of(PRIO, PID)) {
            var result = combined.result(query);
            var obs = observation(result);
            visited += obs.instructions().size();
            if (diagnostic) {
                assertFalse(result.complete());
                assertTrue(result.candidates().isEmpty());
                assertTrue(obs.instructions().size() >= 500);
                assertEquals("code.budget_exhausted", obs.semanticProof().orElseThrow().reason().value());
            } else {
                value(result, 48);
                assertTrue(result.complete());
                assertEquals(words.length, obs.instructions().size());
            }
        }
        assertEquals(diagnostic ? 1024 : 2 * words.length, visited);
        assertEquals(visited, FaultInjectingSleighFactory.lifts.get() - previousLifts);
    }

    @Test
    void laterBudgetStopRemainsVisibleAfterEarlierUnknown() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        // A field witness, an unresolved trap, then a growing-address loop.
        var result = extract(image(512, 0xb4000081, 0xb40000a2, 0xb9403008, RET,
                        0xd4210000, RET, 0x91000442, 0x17ffffff),
                SYMBOLS, rules, PRIO).result(PRIO);
        value(result, 48);
        assertFalse(result.complete());
        var early = observation(result);
        assertEquals(List.of(0x100L, 0x104L, 0x108L),
                early.instructions().stream().map(i -> i.textRelativePc().toBits()).toList());
        var sufficient = early.semanticProof().orElseThrow();
        assertEquals("code.evidence_sufficient", sufficient.reason().value());
        assertTrue(sufficient.obligations().stream().noneMatch(o ->
                o.kind().equals("ExecutionCoverage") || o.kind().equals("EvaluationStop")));

        // This search visits BRK before taking the long alternative. Keep both causes distinct.
        var checked = extract(longAlternative(0xd4210000), SYMBOLS,
                new CodeRuleSet(List.of(subtractionWitness())), PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertFalse(checked.complete());
        assertFalse(checked.usable());
        assertEquals(1, checked.candidates().size());
        assertEquals(48, checked.candidates().get(0).value().value().toBits());
        var obs = observation(checked);
        assertTrue(obs.instructions().stream().anyMatch(i -> i.textRelativePc().toBits() == 0x114));
        var proof = obs.semanticProof().orElseThrow();
        assertEquals("code.trap_resume_unproven", proof.reason().value());
        assertTrue(proof.obligations().stream().anyMatch(o -> o.kind().equals("ExecutionCoverage")
                && o.reason().value().equals("code.trap_resume_unproven")
                && o.status() == CodeSemanticProof.Status.UNKNOWN && !o.domainClosed()));
        checkLongAlternativeStop(proof);
    }

    @Test
    void booleanControlAndSignedSelectDoNotHideLaterPointerComparison() {
        var d = offset("donor");
        var relation = compareAt(scope("task_prio"),
                compare(CodeCondition.Operator.EQUAL, read64(addressOf(argument(0), d)),
                        rootValue(argument(1))));
        var rules = new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        // CBZ donor; signed CSEL GT uses NOT ZR AND (NG == OV); then compare captured pointer.
        int[] words = {0xb4000081, 0xb9400028, 0x7101911f, 0x1a88c108, 0xf9401808, 0xeb01011f, RET};
        value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), 48);
        words[5] = 0xeb02011f; // compare with arg2, not the donor
        assertTrue(extract(image(512, words), SYMBOLS, rules, PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void tbzAndTbnzPreserveOneBitConditionInsteadOfUnknownBooleanEquality() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        for (int branch : new int[] {0x36000061, 0x37000061}) {
            // Both bit outcomes reach the same field load through distinct prefixes.
            value(extract(image(512, branch, NOP, 0x14000001, 0xb9403008, RET), SYMBOLS, rules,
                          PRIO)
                            .result(PRIO),
                    48);
        }
    }

    @Test
    void exclusiveReadKeepsIdentityAcrossInterruptStateAndPrefetch() {
        var d = offset("lock");
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT,
                        read32(addressOf(argument(0), d))));
        // MRS DAIF; AND w9,w9,#0x80; CBZ; MSR DAIFSet; address; PRFM; LDAXR.
        int[] words = {0xd53b4229, 0x12190129, 0x34000049, 0xd50342df, 0x9100c008, 0xf9800111,
                0x885ffd0a, RET};
        value(extract(image(512, words), SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO)
                        .result(PRIO),
                48);
        words[6] = 0xb940010a; // ordinary LDR is not an exclusive access
        assertTrue(extract(image(512, words), SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void atomicInputsAreNotOrdinaryStoresOrSuccessfulLockAcquisition() {
        var d = offset("atomic");
        var address = addressOf(argument(0), d);
        // add x8,x0,#48; mov w9,#1; ldaxr w10,[x8]; stxr w11,w9,[x8]
        int[] words = {0x9100c008, 0x52800029, 0x885ffd0a, 0x880b7d09, RET};
        var attempt = atomicAccess(
                scope("task_prio"), RulePattern.AtomicKind.EXCLUSIVE_STORE, address, u32(1));
        value(extract(image(512, words), SYMBOLS,
                      new CodeRuleSet(
                              List.of(CodeRules.memberOffset("task_struct", "prio", d, attempt))),
                      PRIO)
                        .result(PRIO),
                48);
        var store = store(scope("task_prio"), address, u32(1));
        var result = extract(image(512, words), SYMBOLS,
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, store))),
                PRIO)
                             .result(PRIO);
        assertTrue(result.complete());
        assertTrue(result.candidates()
                        .isEmpty()); // Neither success nor failure is an ordinary STORE event.

        for (var kind : List.of(RulePattern.AtomicKind.SET, RulePattern.AtomicKind.CLEAR,
                     RulePattern.AtomicKind.COMPARE_EXCHANGE)) {
            var operands = kind == RulePattern.AtomicKind.COMPARE_EXCHANGE
                    ? new CodeExpression[] {u32(0), u32(1)}
                    : new CodeExpression[] {u32(1)};
            var atomic = atomicAccess(scope("task_prio"), kind, address, operands);
            int word = kind == RulePattern.AtomicKind.SET  ? 0xb829311f
                    : kind == RulePattern.AtomicKind.CLEAR ? 0xb829111f
                                                           : 0x88ea7d09;
            value(extract(image(512, 0x9100c008, 0x52800029, 0x2a1f03ea, word, RET), SYMBOLS,
                          new CodeRuleSet(List.of(
                                  CodeRules.memberOffset("task_struct", "prio", d, atomic))),
                          PRIO)
                            .result(PRIO),
                    48);
        }
    }

    @Test
    void capturedExclusiveReadKeepsMonitorAndBothStoreOutcomes() {
        var lock = offset("lock");
        var after = offset("after");
        var word = capture("initial_lock_word", ScalarWidth.U32);
        var sc = scope("task_prio");
        var relation = captureValue(sc, word, RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT,
                read32(addressOf(argument(0), lock)),
                compare(CodeCondition.Operator.EQUAL, capturedValue(word), u32(0)),
                valueAt(sc, argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), after))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", after, relation)));
        // The zero initial value does not guarantee STXR success: both result branches survive.
        int[] words = {0x9100c008, 0x52800029, 0x885ffd0a, NOP, 0x880b7d09,
                0x3500006b, 0xb9404008, RET, 0xb9405008, RET};
        var result = extract(image(512, words), SYMBOLS, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertTrue(result.complete());
        assertEquals(2, result.candidates().size());
        assertFalse(result.usable());
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(Set.of(64L, 80L), result.candidates().stream()
                .map(c -> c.value().value().toBits()).collect(java.util.stream.Collectors.toSet()));
        // A plain store invalidates the modeled monitor; capture cannot restore it.
        words[3] = 0xb9000109;
        var invalidated = extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(invalidated.complete());
        assertTrue(invalidated.candidates().isEmpty());
    }

    @Test
    void firstAtomicDispatchExcludesUnenteredCaptureButRetainsEmptySelectedDomain() {
        var original = atomicStatusRules(2).rules().get(0);
        var member = (MemberOffsetRule) original;
        var selected = onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD, member.pattern());
        var rejected = onFirstAtomic(RulePattern.AtomicEvent.COMPARE_EXCHANGE, member.pattern());
        int[] words = {0x9100c008, 0x52800029, 0xc85f7d0a, 0xc80b7d09, RET};
        var excluded = extract(image(512, words), SYMBOLS,
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", member.output(), rejected))), PRIO).result(PRIO);
        assertTrue(excluded.complete()); assertTrue(excluded.candidates().isEmpty());
        var empty = extract(image(512, words), SYMBOLS,
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", member.output(), selected))), PRIO).result(PRIO);
        assertFalse(empty.complete()); assertTrue(empty.candidates().isEmpty());
    }

    @Test
    void firstAtomicDispatchKeepsExclusiveEventAndMonitorForItsChild() {
        var d = offset("lock"); var c = capture("initial", ScalarWidth.U64); var sc = scope("task_prio");
        var child = captureValue(sc, c, RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT,
                read64(addressOf(argument(0), d)),
                compare(CodeCondition.Operator.EQUAL, capturedValue(c), bits64(0)),
                atomicAccess(sc, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                        addressOf(argument(0), d), bits64(1)));
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD, child));
        value(extract(image(512, 0x9100c008, 0x52800029, 0xc85ffd0a, 0xc80b7d09, RET),
                SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO), 48);
    }

    @Test
    void firstAtomicDispatchDoesNotSkipEarlierAtomicOrUnknownPrefix() {
        var d = offset("lock"); var sc = scope("task_prio");
        var child = atomicAccess(sc, RulePattern.AtomicKind.COMPARE_EXCHANGE,
                addressOf(argument(0), d), u32(0), u32(1));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                onFirstAtomic(RulePattern.AtomicEvent.COMPARE_EXCHANGE, child))));
        // Exclusive read precedes CAS: do not search ahead to the matching CAS.
        var excluded = extract(image(512, 0x9100c00a, 0x52800008, 0x52800029,
                0xc85ffd4b, 0x88a87d49, RET), SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(excluded.complete()); assertTrue(excluded.candidates().isEmpty());
        var noEvent = extract(image(512, RET), SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(noEvent.complete()); assertTrue(noEvent.candidates().isEmpty());
        var unknown = extract(image(512, 0xd503205f, 0x9100c00a, 0x52800008,
                0x52800029, 0x88a87d49, RET), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(unknown.complete()); assertTrue(unknown.candidates().isEmpty());
    }

    @Test
    void firstAtomicDispatchPreservesCasResultIdentity() {
        var d = offset("lock"); var old = capture("old", ScalarWidth.U32); var sc = scope("task_prio");
        var child = captureAtomicResult(old,
                atomicAccess(sc, RulePattern.AtomicKind.COMPARE_EXCHANGE,
                        addressOf(argument(0), d), u32(0), u32(1)),
                compare(CodeCondition.Operator.EQUAL, capturedValue(old), u32(5)),
                returnsAll(sc, argument(0), zeroExtend64(capturedValue(old))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                onFirstAtomic(RulePattern.AtomicEvent.COMPARE_EXCHANGE, child))));
        value(extract(image(512, 0x9100c00a, 0x52800008, 0x52800029, 0x88a87d49,
                0xaa0803e0, RET), SYMBOLS, rules, PRIO).result(PRIO), 48);
        var reloaded = extract(image(512, 0x9100c00a, 0x52800008, 0x52800029,
                0x88a87d49, 0xb9400148, 0xaa0803e0, RET), SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(reloaded.candidates().isEmpty());
    }

    @Test
    void firstAtomicDispatchSelectsPerPathAndKeepsOuterCaptures() {
        var sc = scope("task_prio"); var d = offset("lock");
        var llsc = onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD,
                valueAt(sc, argument(0), RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT,
                        read64(addressOf(argument(0), d))));
        var lse = onFirstAtomic(RulePattern.AtomicEvent.COMPARE_EXCHANGE,
                atomicAccess(sc, RulePattern.AtomicKind.COMPARE_EXCHANGE,
                        addressOf(argument(0), d), u32(0), u32(1)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                new RulePattern.Any(List.of(llsc, lse)))));
        var both = extract(image(512, 0xb4000081, 0x9100c008, 0xc85f7d09, RET,
                0x9101000a, 0x52800008, 0x52800029, 0x88a87d49, RET), SYMBOLS, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertTrue(both.complete());
        assertEquals(2, both.candidates().size());
        assertFalse(both.usable());
        assertEquals(FactState.CONFLICT, both.state());
        assertEquals(Set.of(48L, 64L), both.candidates().stream()
                .map(c -> c.value().value().toBits()).collect(java.util.stream.Collectors.toSet()));
        var pointer = capture("pointer", ScalarWidth.U64); var slot = offset("slot");
        var outer = captureValue(sc, pointer, RulePattern.UseKind.LOAD_RESULT,
                read64(addressOf(argument(0), slot)),
                compare(CodeCondition.Operator.NOT_EQUAL, capturedValue(pointer), bits64(0)),
                onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD,
                        valueAt(sc, argument(0), RulePattern.UseKind.EXCLUSIVE_LOAD_RESULT,
                                read64(new CodeExpression.Add(capturedValue(pointer), new CodeExpression.OffsetValue(d))))));
        value(extract(image(512, 0xf9400c0b, 0x9100c168, 0xc85f7d09, RET), SYMBOLS,
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, outer))), PRIO).result(PRIO), 48);
    }

    @Test
    void firstAtomicDispatchCannotRepairAnInvalidExclusiveMonitor() {
        var member = (MemberOffsetRule) atomicStatusRules(0).rules().get(0);
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", member.output(),
                onFirstAtomic(RulePattern.AtomicEvent.EXCLUSIVE_LOAD, member.pattern()))));
        int[] words = {0x9100c008, 0x52800029, 0xc85f7d0a, NOP, 0xc80b7d09,
                0x3500006b, 0xb9404008, RET, 0xb9405008, RET};
        value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), 64);
        words[3] = 0xb9000109;
        var invalidated = extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(invalidated.complete()); assertTrue(invalidated.candidates().isEmpty());
    }

    @Test
    void fetchAddCapturesOldValueForEveryWordWidthAndOrdering() {
        var sc = scope("task_prio"); var d = offset("counter");
        for (var width : List.of(ScalarWidth.U32, ScalarWidth.U64)) {
            var old = capture("old", width);
            var amount = new CodeExpression.Constant(width, width == ScalarWidth.U32 ? 0xffffffffL : -1L);
            var oldValue = capturedValue(old);
            var returned = width == ScalarWidth.U64 ? oldValue : zeroExtend64(oldValue);
            var child = captureAtomicResult(old,
                    atomicAccess(sc, RulePattern.AtomicKind.ADD, addressOf(argument(0), d), amount),
                    compare(CodeCondition.Operator.EQUAL, oldValue, new CodeExpression.Constant(width, 5)),
                    returnsAll(sc, argument(0), returned));
            var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                    onFirstAtomic(RulePattern.AtomicEvent.ADD, child))));
            for (int order = 0; order < 4; order++) {
                int word = 0x38200000 | (width == ScalarWidth.U64 ? 3 : 2) << 30
                        | order << 22 | 9 << 16 | 10 << 5 | 8;
                value(extract(image(512, 0x9100c00a, 0x92800009, word, 0xaa0803e0, RET),
                        SYMBOLS, rules, PRIO).result(PRIO), 48);
                var reloaded = extract(image(512, 0x9100c00a, 0x92800009, word,
                        width == ScalarWidth.U64 ? 0xf9400148 : 0xb9400148,
                        0xaa0803e0, RET), SYMBOLS, rules, PRIO).result(PRIO);
                assertTrue(reloaded.candidates().isEmpty());
            }
        }
    }

    @Test
    void fetchAddInputMismatchAndDiscardedResultDoNotInventValues() {
        var sc = scope("task_prio"); var d = offset("counter");
        var add = atomicAccess(sc, RulePattern.AtomicKind.ADD, addressOf(argument(0), d), u32(1));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, add)));
        value(extract(image(512, 0x9100c00a, 0x52800029, 0xb829015f, RET),
                SYMBOLS, rules, PRIO).result(PRIO), 48); // STADD drops the result, preserves address
        var mismatch = extract(image(512, 0x9100c00a, 0x52800049, 0xb829015f, RET),
                SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(mismatch.complete()); assertTrue(mismatch.candidates().isEmpty());
        var otherKind = extract(image(512, 0x9100c00a, 0x52800029, 0xb829315f, RET),
                SYMBOLS, rules, PRIO).result(PRIO); // STSET is not ADD
        assertTrue(otherKind.complete()); assertTrue(otherKind.candidates().isEmpty());
    }

    @Test
    void coverageReasonsRemainVisibleBesideAValidWitness() {
        var d = offset("member");
        var relation = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.SUBTRACT_RESULT,
                subtract(load32(d), u32(100)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        for (int second : new int[]{0xd503205f, 0xd4210000}) {
            var local = extract(image(512, 0xb4000081, 0xb4000082, 0xb9404000, RET,
                    0xd4210000, second), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            value(local, 64);
            assertFalse(local.complete());
            var hit = observation(local);
            assertEquals(List.of(0x100L, 0x104L, 0x108L),
                    hit.instructions().stream().map(i -> i.textRelativePc().toBits()).toList());
            var early = hit.semanticProof().orElseThrow();
            assertEquals("code.evidence_sufficient", early.reason().value());
            assertTrue(early.obligations().stream().noneMatch(o -> o.kind().equals("ExecutionCoverage")));

            // A second support site is required. Observe both alternative paths beside the SUB witness.
            var result = extract(image(512, 0xb40000a1, 0xb40000a2, 0xb9404000, 0x51019000,
                    RET, 0xd4210000, second), SYMBOLS, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
            assertFalse(result.complete());
            assertFalse(result.usable());
            assertEquals(1, result.candidates().size());
            assertEquals(64L, result.candidates().get(0).value().value().toBits());
            var observed = observation(result);
            assertTrue(observed.instructions().stream().map(i -> i.textRelativePc().toBits())
                    .toList().containsAll(List.of(0x114L, 0x118L)));
            var proof = observed.semanticProof().orElseThrow();
            assertEquals(CodeSemanticProof.Status.SATISFIED, proof.status());
            assertEquals(1, proof.witnesses().size());
            var coverage = proof.obligations().stream()
                    .filter(o -> o.kind().equals("ExecutionCoverage")).toList();
            var trap = new StableCode("code.trap_resume_unproven");
            var expected = second == 0xd4210000 ? Set.of(trap)
                    : Set.of(trap, new StableCode("code.wait_resume_unproven"));
            assertEquals(expected.size(), coverage.size());
            assertEquals(expected, coverage.stream().map(CodeSemanticProof.Obligation::reason)
                    .collect(java.util.stream.Collectors.toSet()));
            assertTrue(coverage.stream().allMatch(o -> o.status() == CodeSemanticProof.Status.UNKNOWN
                    && !o.domainClosed()));
        }
    }

    private CodeRuleSet atomicStatusRules(int selected) {
        var lock = offset("lock"); var after = offset("after");
        var status = capture("status", ScalarWidth.U32); var sc = scope("task_prio");
        var atomic = atomicAccess(sc, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                addressOf(argument(0), lock), bits64(1));
        var relation = captureAtomicResult(status, atomic,
                compare(CodeCondition.Operator.EQUAL, capturedValue(status), u32(selected)),
                valueAt(sc, argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), after))));
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", after, relation)));
    }

    @Test
    void atomicCaptureSelectsActualSuccessAndFailureWithoutCrossBranchState() {
        // A 64-bit exclusive store still returns a 32-bit status.
        int[] words = {0x9100c008, 0x52800029, 0xc85f7d0a, NOP, 0xc80b7d09,
                0x3500006b, 0xb9404008, RET, 0xb9405008, RET};
        value(extract(image(512, words), SYMBOLS, atomicStatusRules(0), PRIO).result(PRIO), 64);
        value(extract(image(512, words), SYMBOLS, atomicStatusRules(1), PRIO).result(PRIO), 80);
        var empty = extract(image(512, words), SYMBOLS, atomicStatusRules(2), PRIO).result(PRIO);
        assertFalse(empty.complete()); assertTrue(empty.candidates().isEmpty());
        // A condition cannot create a result when the monitor is no longer known.
        words[3] = 0xb9000109;
        var unknown = extract(image(512, words), SYMBOLS, atomicStatusRules(0), PRIO).result(PRIO);
        assertFalse(unknown.complete()); assertTrue(unknown.candidates().isEmpty());
    }

    @Test
    void atomicCaptureMatchesInputsBeforeObservingTheResult() {
        int[] words = {0x9100c008, 0x52800049, 0xc85f7d0a, 0xc80b7d09,
                0xb9404008, RET}; // write 2, while the declared input is 1
        var mismatch = extract(image(512, words), SYMBOLS, atomicStatusRules(0), PRIO).result(PRIO);
        assertFalse(mismatch.complete()); assertTrue(mismatch.candidates().isEmpty());
    }

    @Test
    void atomicCapturePreservesCasOldValueAndFreshReloadIdentity() {
        var lock = offset("lock"); var old = capture("old", ScalarWidth.U32); var sc = scope("task_prio");
        var relation = captureAtomicResult(old,
                atomicAccess(sc, RulePattern.AtomicKind.COMPARE_EXCHANGE,
                        addressOf(argument(0), lock), u32(0), u32(1)),
                compare(CodeCondition.Operator.EQUAL, capturedValue(old), u32(5)),
                returnsAll(sc, argument(0), zeroExtend64(capturedValue(old))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", lock, relation)));
        // CAS returns the old value (constrained to 5), not its proposed update 1.
        int[] words = {0x9100c00a, 0x52800008, 0x52800029, 0x88a87d49, NOP, 0xaa0803e0, RET};
        value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), 48);
        words[4] = 0xb9400148;
        var fresh = extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO);
        assertTrue(fresh.candidates().isEmpty());
        for (var kind : List.of(RulePattern.AtomicKind.SET, RulePattern.AtomicKind.CLEAR)) {
            var update = captureAtomicResult(old,
                    atomicAccess(sc, kind, addressOf(argument(0), lock), u32(1)),
                    compare(CodeCondition.Operator.EQUAL, capturedValue(old), u32(5)),
                    returnsAll(sc, argument(0), zeroExtend64(capturedValue(old))));
            words[3] = kind == RulePattern.AtomicKind.SET ? 0xb8293148 : 0xb8291148;
            words[4] = NOP;
            value(extract(image(512, words), SYMBOLS,
                    new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", lock, update))), PRIO).result(PRIO), 48);
        }
    }

    @Test
    void atomicCaptureValidatesWidthScopeAndConditionReferences() {
        var sc = scope("task_prio"); var d = offset("lock");
        var atomic = atomicAccess(sc, RulePattern.AtomicKind.EXCLUSIVE_STORE,
                addressOf(argument(0), d), bits64(1));
        var wide = capture("status", ScalarWidth.U64);
        assertThrows(ModelConstructionException.class, () -> captureAtomicResult(wide, atomic,
                compare(CodeCondition.Operator.EQUAL, capturedValue(wide), bits64(0)),
                returnsAll(sc, argument(0), bits64(0))));
        var status = capture("status", ScalarWidth.U32);
        var wrongScope = captureAtomicResult(status, atomic,
                compare(CodeCondition.Operator.EQUAL, capturedValue(status), u32(0)),
                returnsAll(scope("elsewhere"), argument(0), bits64(0)));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d, wrongScope));
        var freshCondition = captureAtomicResult(status, atomic,
                compare(CodeCondition.Operator.EQUAL, read32(addressOf(argument(0), d)), u32(0)),
                returnsAll(sc, argument(0), bits64(0)));
        assertThrows(ModelConstructionException.class, () -> CodeRules.memberOffset("task_struct", "prio", d, freshCondition));
    }

    @Test
    void exclusiveBitUpdatePreservesAddressMaskAndWidth() {
        var d = offset("flags");
        var address = addressOf(argument(0), d);
        var write = bitOr(read64(address), bits64(2));
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                atomicAccess(scope("task_prio"), RulePattern.AtomicKind.EXCLUSIVE_STORE, address,
                        write));
        int[] words = {0x9100c008, 0xc85f7d09, 0xb27f0129, 0xc80a7d09, RET};
        value(extract(image(512, words), SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO)
                        .result(PRIO),
                48);
        var clear = CodeRules.memberOffset("task_struct", "prio", d,
                atomicAccess(scope("task_prio"), RulePattern.AtomicKind.EXCLUSIVE_STORE, address,
                        bitAnd(read64(address), bits64(~2L))));
        value(extract(image(512, 0x9100c008, 0x52800049, 0xc85f7d0a, 0x8a29014a, 0xc80b7d0a, RET),
                      SYMBOLS, new CodeRuleSet(List.of(clear)), PRIO)
                        .result(PRIO),
                48);
        words[2] = 0xb27e0129; // wrong bit: mask 4 instead of mask 2
        assertTrue(extract(image(512, words), SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void pointerCheckClosesBeforeTrapButDereferenceKeepsRecoveryUnknown() {
        var d = offset("pointer");
        var pointer = read64(addressOf(argument(0), d));
        var check = compareAt(
                scope("task_prio"), compare(CodeCondition.Operator.EQUAL, pointer, bits64(0)));
        var dereference = valueAt(
                scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT, read32(pointer));
        for (int displacement : new int[] {48, 80}) {
            int load = 0xf9400008 | ((displacement / 8) << 10);
            byte[] bytes = image(512, load, 0xb4000068, 0xb9400109, RET, 0xd4210000);
            var shortRules = new CodeRuleSet(
                    List.of(CodeRules.memberOffset("task_struct", "prio", d, check)));
            value(extract(bytes, SYMBOLS, shortRules, PRIO).result(PRIO), displacement);
            var longRules = new CodeRuleSet(
                    List.of(CodeRules.memberOffset("task_struct", "prio", d, dereference)));
            var result = extract(bytes, SYMBOLS, longRules, PRIO).result(PRIO);
            assertFalse(result.complete());
            assertFalse(result.candidates().isEmpty());
            localReadCoverage(result);
            value(result, displacement);
            assertTrue(observation(result).instructions().stream()
                    .noneMatch(word -> word.textRelativePc().toBits() == 0x110));
        }
    }

    @Test
    void callArgumentsShareOneEventAndKeepDestinationIdentity() {
        var d = offset("member");
        var relation =
                callArguments(scope("task_prio"), "copy", callInput(0, rootValue(argument(0))),
                        callInput(1, addressOf(CodeRoot.SystemRegister.SP_EL0, d)),
                        callInput(2, bitAnd(rootValue(argument(1)), bits64(0xffffffffL))));
        var rules = new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        String symbols = SYMBOLS + "ffff000000000200 T copy\n";
        int[] words = {0xaa0103f3, 0xd5384108, 0x91012101, 0x92407e62, 0x9400003c, RET};
        value(extract(image(768, words), symbols, rules, PRIO).result(PRIO), 72);
        // Replace saved length with the original destination: source address still matches.
        words[0] = 0xaa0003f3;
        assertTrue(extract(image(768, words), symbols, rules, PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void indirectCallsMatchOnlyProvenTargetsAndKeepCalleeAdmission() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                callArgument(scope("task_prio"), argument(0), "copy", 1, addressOf(argument(0), d)))));
        var symbols = SYMBOLS + "ffff000000000200 T copy\n";
        int[] words = {0x9100c001, 0xd2804009, 0xd63f0120, RET}; // x1=x0+48; x9=0x200; BLR x9.
        value(extract(image(768, words), symbols, rules, PRIO).result(PRIO), 48);
        for (int target : new int[]{NOP, 0xd2804029, 0xd2804089}) {
            words[1] = target; // Unknown, unaligned, or a known but unadmitted different target.
            var result = extract(image(768, words), symbols, rules, PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertEquals(target == 0xd2804089 ? "code.call_unproven" : "code.call_target_unproven",
                    observation(result).semanticProof().orElseThrow().reason().value());
        }
        var bytes = image(768, 0xa9bf7bfd, 0xd2803009, 0xd63f0120, 0xa8c17bfd, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var helperSymbols = PREDICATE_SYMBOLS + "ffff000000000180 T helper\n";
        flag(extract(bytes, helperSymbols, predicate(exists(scope("remove_waiter", "helper"),
                systemRegisterRead(CodeRoot.SystemRegister.SP_EL0))), READ).result(READ), true);
        var excluded = extract(bytes, helperSymbols, predicate(read("remove_waiter")), READ).result(READ);
        assertFalse(excluded.complete());
        assertTrue(excluded.candidates().isEmpty());
    }

    @Test
    void nestedUnknownPointerOffsetsBindAndRepeatedReadsStayDistinct() {
        var outer = offset("outer");
        var inner = offset("inner");
        var pointer = read64(addressOf(argument(0), outer));
        var read = read32(add(pointer, offsetValue(inner)));
        var rule = CodeRules.memberOffset("task_struct", "prio", outer,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT, read));
        value(extract(image(512, 0xf9401808, 0xb9402109, RET), SYMBOLS,
                      new CodeRuleSet(List.of(rule)), PRIO)
                        .result(PRIO),
                48);
        var repeated = bitOr(zeroExtend64(read), shiftLeft(zeroExtend64(read), 32));
        var combined = CodeRules.memberOffset("task_struct", "prio", outer,
                returnsAll(scope("task_prio"), argument(0), repeated));
        // Two fresh reads of the pointer and member cannot impersonate one captured read.
        var report =
                extract(image(512, 0xf9401808, 0xb9402109, 0xf9401808, 0xb9402108, 0xaa098100, RET),
                        SYMBOLS, new CodeRuleSet(List.of(combined)), PRIO);
        assertTrue(report.result(PRIO).candidates().isEmpty());
    }

    @Test
    void bitTestUsesDeclaredMaskAndWidth() {
        var d = offset("member");
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.BIT_AND_RESULT,
                        bitAnd(read64(addressOf(argument(0), d)), bits64(1))));
        var rules = new CodeRuleSet(List.of(rule));
        value(extract(image(512, 0xf9401808, 0x92400109, RET), SYMBOLS, rules, PRIO).result(PRIO),
                48);
        assertTrue(extract(image(512, 0xf9401808, 0x927f0109, RET), SYMBOLS, rules, PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void explicitAddressSelectAndStoreBindWithoutTargetConstants() {
        var d = offset("member");
        var v = read32(addressOf(CodeRoot.SystemRegister.SP_EL0, d));
        var pattern = store(scope("task_prio"), rootValue(argument(0)),
                select(compare(CodeCondition.Operator.SIGNED_LESS, v, u32(100)), v, u32(100)));
        var rules =
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, pattern)));
        for (int displacement : new int[] {52, 140}) {
            int[] words = {0xd5384115, 0x52800c89,
                    0xb9400000 | ((displacement / 4) << 10) | (21 << 5) | 8, 0x7101911f, 0x1a89b108,
                    0xb9000008, RET};
            value(extract(image(512, words), SYMBOLS, rules, PRIO).result(PRIO), displacement);
            words[4] = 0x1a89a108; // GE selects the opposite arm: not signed min.
            assertTrue(extract(image(512, words), SYMBOLS, rules, PRIO)
                            .result(PRIO)
                            .candidates()
                            .isEmpty());
        }
        var bad = store(scope("task_prio"), rootValue(argument(1)),
                select(compare(CodeCondition.Operator.SIGNED_LESS, v, u32(100)), v, u32(100)));
        assertTrue(extract(image(512, 0xd5384115, 0x52800c89, 0xb94036a8, 0x7101911f, 0x1a89b108,
                                   0xb9000008, RET),
                SYMBOLS,
                new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, bad))),
                PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void globalSentinelComparisonSharesAnUnknownDisplacement() {
        var d = offset("member");
        var global = rootValue(globalAddress("head"));
        var relation = compareAt(scope("task_prio"),
                compare(CodeCondition.Operator.EQUAL,
                        subtract(read64(add(global, offsetValue(d))), offsetValue(d)), global));
        var rules = new CodeRuleSet(
                List.of(CodeRules.memberOffset("task_struct", "prio", d, relation)));
        String symbols = SYMBOLS + "ffff000000000300 D head\n";
        int[] words = {0x90000015, 0x910c02b5, 0x910122a8, 0xc8dffd16, 0xd10122c8, 0xeb15011f, RET};
        value(extract(image(1024, words), symbols, rules, PRIO).result(PRIO), 72);
        var missing = extract(image(1024, words), SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(missing.complete());
        assertEquals(CodeSemanticProof.Status.UNKNOWN,
                observation(missing).semanticProof().orElseThrow().status());
        var unaligned = extract(image(1024, words),
                symbols.replace("000000000000 T _text", "000000000004 T _text"), rules, PRIO)
                                .result(PRIO);
        assertFalse(unaligned.complete());
        words[4] = 0xd10142c8; // inverse subtract differs from the member address
        assertTrue(extract(image(1024, words), symbols, rules, PRIO)
                        .result(PRIO)
                        .candidates()
                        .isEmpty());
    }

    @Test
    void explicitAddressAtCallRequiresDeclaredEntryGuard() {
        var d = offset("member");
        var call = callArgument(scope("task_prio"), CodeRoot.SystemRegister.SP_EL0, "copy", 1,
                addressOf(CodeRoot.SystemRegister.SP_EL0, d));
        var rule = CodeRules.memberOffset("task_struct", "prio", d,
                guarded(CodeRoot.SystemRegister.SP_EL0, RulePattern.Guard.ROOT_NONZERO, call));
        // CBZ takes a different call; the selected nonzero domain must exclude it.
        var bytes = image(768, 0xd5384108, 0xb4000068, 0x91012101, 0x9400003d, 0x9400005c, RET);
        String symbols = SYMBOLS + "ffff000000000200 T copy\nffff000000000280 T other\n";
        value(extract(bytes, symbols, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO), 72);
        var unguarded = CodeRules.memberOffset("task_struct", "prio", d, call);
        assertFalse(extract(bytes, symbols, new CodeRuleSet(List.of(unguarded)), PRIO)
                        .result(PRIO)
                        .complete());
    }

    /**
     * Checks output selection counts independent existing callers and preserves disagreement in raw
     * results.
     */
    @Test
    void outputSelectionUsesIndependentExistingPrioCallersAndKeepsRawConflict() {
        byte[] bytes = image(1024);
        StringBuilder symbols = new StringBuilder("ffff000000000000 T _text\n");
        List<CodeRule> rules = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int pc = 256 + 64 * i, value = i == 3 ? 136 : 132;
            put(bytes, pc, 0xb9400000 | (value / 4 << 10), 0x51019000, RET);
            symbols.append(String.format("ffff00000000%04x T caller%d%n", pc, i));
            var o = offset("prio");
            rules.add(
                    CodeRules.memberOffset(
                            "task_struct",
                            "prio",
                            o,
                            returnsAll(
                                    scope("caller" + i),
                                    argument(0),
                                    subtract(load32(o), u32(100)))));
        }
        var report = extract(bytes, symbols.toString(), new CodeRuleSet(rules), PRIO);
        assertEquals(FactState.CONFLICT, report.result(PRIO).state());
        assertFalse(report.output(PRIO).outputUsable());
        assertEquals(report.output(PRIO), report.output(PRIO, false));
        var output = report.output(PRIO, true);
        assertTrue(output.outputUsable());
        assertEquals(FactOutputState.CONFLICT_WITH_USABLE_VALUE, output.state());
        assertEquals(132, output.selectedCandidate().orElseThrow().value().value().toBits());
        assertSame(report.result(PRIO), output.rawResult());
        assertFalse(output.rawResult().usable());
        assertEquals(4, output.selection().groups().size());
    }

    /** Checks predicate scopes distinguish missing evidence, false results, and still-open code. */
    @Test
    void outputSelectionDistinguishesMissingPredicateScopesFromFalseAndOpenCode() {
        byte[] bytes = image(768, 0xd5384108, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        String symbols = PREDICATE_SYMBOLS + "ffff000000000180 T second\n";
        var rules =
                new CodeRuleSet(
                        List.of(
                                CodeRules.codePredicate(READ.key(), read("remove_waiter")),
                                CodeRules.codePredicate(READ.key(), read("second")),
                                CodeRules.codePredicate(READ.key(), read("missing"))));
        var report = extract(bytes, symbols, rules, READ);
        assertTrue(report.result(READ).usable());
        assertFalse(report.result(READ).complete());
        assertTrue(report.output(READ).outputUsable());
        var selected = report.output(READ, true);
        assertTrue(selected.outputUsable(), selected.selection().toString());
        assertEquals(OutputSelection.Reason.ORIGINAL_USABLE, selected.selection().reason());
        assertTrue(selected.selectedCandidate().orElseThrow().value().value());
        assertEquals(2, selected.selection().valueRoutes());
        assertEquals(3, selected.selection().attemptedRoutes());
        put(bytes, 0x180, NOP, RET);
        report = extract(bytes, symbols, rules, READ);
        assertEquals(FactState.CONFLICT, report.result(READ).state());
        assertFalse(report.output(READ, true).outputUsable());
        put(bytes, 0x180, 0xc8027c23, RET);
        report = extract(bytes, symbols, rules, READ);
        assertTrue(report.result(READ).usable());
        assertFalse(report.result(READ).complete());
        assertTrue(report.output(READ).outputUsable());
        assertEquals(OutputSelection.Reason.ORIGINAL_USABLE, report.output(READ, true).selection().reason());
        assertTrue(report.result(READ).candidates().get(0).value().value());
        assertTrue(report.result(READ).attempts().stream()
                .filter(FactAttempt.FromSource.class::isInstance)
                .map(FactAttempt.FromSource.class::cast).flatMap(a -> a.codeRule().stream())
                .anyMatch(o -> o.terminal() == CodeRuleObservation.Terminal.INCOMPLETE));
        // An actually encountered failure is not an unexplored or unsupported route.
        FaultInjectingSleighFactory.failAtPc = 0x180;
        report = extract(bytes, symbols, rules, READ);
        assertEquals(FactState.FAILED, report.result(READ).state());
        assertFalse(report.output(READ).outputUsable());
        assertFalse(report.output(READ, true).outputUsable());
        assertEquals(OutputSelection.Reason.BLOCKED, report.output(READ, true).selection().reason());
    }

    @Test
    void outputSelectionAcceptsLocallySupportedAnyButBlocksDependencyConflict() {
        byte[] bytes = image(768, 0xd5384108, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var any = CodeRules.codePredicate(READ.key(), anyOf(read("second"), read("missing")));
        var rules = new CodeRuleSet(List.of(
                CodeRules.codePredicate(READ.key(), read("remove_waiter")),
                CodeRules.codePredicate(READ.key(), read("second")), any));
        String symbols = PREDICATE_SYMBOLS + "ffff000000000180 T second\n";
        var report = extract(bytes, symbols, rules, READ);
        var selected = report.output(READ, true);
        assertFalse(report.result(READ).complete());
        assertTrue(report.result(READ).usable());
        assertTrue(report.output(READ).outputUsable());
        assertTrue(selected.outputUsable());
        assertTrue(selected.selectedCandidate().orElseThrow().value().value());
        assertEquals(OutputSelection.Reason.ORIGINAL_USABLE, selected.selection().reason());
        assertTrue(selected.selection().excludedEvidence().isEmpty());

        // Isolate Any so neither standalone read can supply its witness.
        var onlyAny = new CodeRuleSet(List.of(any));
        var positive = extract(bytes, symbols, onlyAny, READ).result(READ);
        flag(positive, true);
        assertFalse(positive.complete());
        var proof = observation(positive).semanticProof().orElseThrow();
        assertFalse(proof.coverageClosed());
        assertEquals(1, proof.witnesses().size());
        assertEquals(List.of(UInt64.fromBits(0x180)), proof.witnesses().get(0).physicalSites());
        assertTrue(proof.obligations().stream().anyMatch(o -> o.kind().equals("LocalSupport")
                && o.domainClosed() && o.status() == CodeSemanticProof.Status.SATISFIED));

        var conflict = extract(bytes, symbols + "ffff000000000180 T remove_waiter\n",
                predicate(read("remove_waiter")), READ);
        assertEquals(FactState.CONFLICT, conflict.result(READ).state());
        assertFalse(conflict.result(READ).usable());
        assertFalse(conflict.output(READ).outputUsable());
        var blocked = conflict.output(READ, true);
        assertFalse(blocked.outputUsable());
        assertEquals(OutputSelection.Reason.BLOCKED, blocked.selection().reason());
        assertTrue(blocked.selection().blockers().contains(new StableCode("selection.dependency_conflict")));

        // An unresolved exclusive store and a missing alternative yield no positive or negative fact.
        put(bytes, 0x180, 0xc8027c23, RET);
        var open = extract(bytes, symbols, onlyAny, READ);
        var unknown = open.result(READ);
        assertFalse(unknown.complete());
        assertFalse(unknown.usable());
        assertTrue(unknown.candidates().isEmpty());
        assertEquals(CodeSemanticProof.Status.UNKNOWN, observation(unknown).semanticProof().orElseThrow().status());
        assertFalse(open.output(READ, true).outputUsable());
        assertEquals(OutputSelection.Reason.BLOCKED, open.output(READ, true).selection().reason());
        assertTrue(open.output(READ, true).selection().blockers().contains(new StableCode("selection.open_route")));
    }

    /** Builds a register-read pattern for the named function. */
    private static RulePattern read(String function) {
        return exists(scope(function), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
    }

    /** Builds a predicate rule set from the supplied register relation. */
    private static CodeRuleSet predicate(RulePattern relation) {
        return new CodeRuleSet(List.of(CodeRules.codePredicate(READ.key(), relation)));
    }

    /** Runs the predicate over an instruction sequence and returns its flag result. */
    private FactResult<FactValue.FlagValue> predicate(int... words) {
        return extract(image(512, words), PREDICATE_SYMBOLS, predicate(read("remove_waiter")), READ)
                .result(READ);
    }

    /** Asserts that a predicate result has the expected Boolean value. */
    private static void flag(FactResult<FactValue.FlagValue> result, boolean expected) {
        assertTrue(result.usable(), result.toString());
        assertEquals(expected, result.candidates().get(0).value().value());
        var obs = observation(result);
        var proof = obs.semanticProof().orElseThrow();
        assertEquals(CodeRuleObservation.Terminal.MATCH, obs.terminal());
        assertEquals(
                expected ? CodeSemanticProof.Status.SATISFIED : CodeSemanticProof.Status.REFUTED,
                proof.status());
        assertTrue(proof.byteOffset().isEmpty());
        assertTrue(
                proof.witnesses().stream()
                        .allMatch(w -> w.predicateValue().equals(Optional.of(expected))));
        if (!expected)
            assertTrue(
                    proof.witnesses()
                            .get(0)
                            .physicalSites()
                            .containsAll(
                                    obs.instructions().stream()
                                            .map(CodeWordRecord::textRelativePc)
                                            .toList()));
    }

    /** Checks a real system-register read and closed absence use the same runtime path. */
    @Test
    void actualSystemRegisterReadAndClosedAbsenceUseSameRuntime() {
        flag(predicate(0xd5384108, RET), true);
        flag(predicate(NOP, RET), false);
        flag(predicate(0xd538d088, RET), false); // Known TPIDR_EL1 read is not SP_EL0.
        flag(predicate(0x14000002, 0xd5384108, RET), false); // unreachable read
        flag(predicate(0x14000000), false); // finite stable state cycle, not an empty domain
        flag(predicate(0xd5384108, 0x14000000), true);
    }

    @Test
    void laterOverwriteInvariantClosesButLiveRecurrenceRemainsCancellable() {
        // Both arms reach complete overwrites of X8/X9 before the loop backedge.
        // Those overwrites are only discovered after the first entry key is stored.
        flag(predicate(0xf9400069, 0xb5000069, 0xaa0903e8, 0x14000002,
                0xd2800028, 0xaa1f03e8, 0xaa1f03e9, 0x17fffff9), false);
        // On one arm X8 survives and grows. With production quotas disabled, failure to
        // find an invariant does not promise a finite UNKNOWN result. Interrupt at the
        // backedge after the recurrence has been evaluated, rather than adding a work cap.
        FaultInjectingSleighFactory.interruptAtPc = 0x11c;
        assertThrows(KernelExtractionCancelledException.class, () ->
                predicate(0xf9400069, 0xb5000069, NOP, 0x14000002,
                        0xd2800028, 0x91000508, 0xaa1f03e9, 0x17fffff9));
        assertTrue(Thread.currentThread().isInterrupted());
        assertEquals(0, FaultInjectingSleighFactory.liveOwners());
    }

    @Test
    void completeStateInvariantCoversEventsWithoutProvingLoopTermination() {
        // Every iteration makes an independent observation, but no iteration reads SP_EL0.
        var result = predicate(0xb9408401, 0x17ffffff);
        flag(result, false);
        assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(obligation -> obligation.kind().equals("StateInvariant")
                        && obligation.domainClosed()));
        // Growing pointer addresses have no such invariant.
        checkGrowingPredicate(0x104, 0xf9400021, 0x17ffffff);
        // Old, independent observations do not constrain the next observation.
        flag(predicate(0xf9400069, 0xb5ffffe9, RET), false);
        // Comparison with a still-live input keeps the historical constraints connected.
        checkGrowingPredicate(0x108, 0xf9400069, 0xeb01013f, 0x54ffffc8, RET);
    }

    private void checkGrowingPredicate(long backedge, int... words) {
        // Only the diagnostic JVM bounds growth. The default contract guarantees cancellation.
        if (Boolean.getBoolean("kse.debug.semanticLimits")) {
            var result = predicate(words);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            return;
        }

        FaultInjectingSleighFactory.interruptAtPc = backedge;
        try {
            assertThrows(KernelExtractionCancelledException.class, () -> predicate(words));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, FaultInjectingSleighFactory.liveOwners());
            assertEquals(FaultInjectingSleighFactory.opens.get(), FaultInjectingSleighFactory.closes.get());
            assertEquals(opens.get(), closes.get());
        } finally {
            FaultInjectingSleighFactory.interruptAtPc = Long.MIN_VALUE;
            Thread.interrupted(); // The next input must start without a pending interrupt.
        }
    }

    /** Checks a missing or conflicting scope never counts as a false predicate result. */
    @Test
    void predicateMissingOrConflictingScopeIsNeverFalse() {
        var missing =
                extract(image(512, RET), SYMBOLS, predicate(read("remove_waiter")), READ)
                        .result(READ);
        assertFalse(missing.complete());
        assertTrue(missing.candidates().isEmpty());
        var conflict =
                extract(
                                image(512, RET),
                                PREDICATE_SYMBOLS + "ffff000000000180 T remove_waiter\n",
                                predicate(read("remove_waiter")),
                                READ)
                        .result(READ);
        assertEquals(FactState.CONFLICT, conflict.state());
        assertTrue(conflict.candidates().isEmpty());
    }

    /**
     * Checks unknown effects, truncation, and unbounded loops cannot prove
     * absence.
     */
    @Test
    void unknownEffectsTruncationAndGrowingLoopDoNotProveAbsence() {
        for (int[] code :
                List.of(
                        new int[] {0xc8027c23, RET},
                        new int[] {0xd53be048, RET})) { // CNTVCT_EL0 remains unsupported.
            var result = predicate(code);
            assertFalse(result.complete(), result.toString());
            assertTrue(result.candidates().isEmpty());
        }
        checkGrowingPredicate(0x104, 0xf9400021, 0x17ffffff);
        var truncated =
                extract(image(260, NOP), PREDICATE_SYMBOLS, predicate(read("remove_waiter")), READ)
                        .result(READ);
        assertFalse(truncated.complete());
        assertTrue(truncated.candidates().isEmpty());
        var positive = predicate(0xd5384108, 0xc8027c23);
        assertFalse(positive.complete());
        assertEquals(true, positive.candidates().get(0).value().value());
    }

    /** Checks predicate relations combine positive tuples without joining false tuples. */
    @Test
    void predicateRelationsUnionPositiveTuplesAndDoNotJoinFalseTuples() {
        var bytes = image(768, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        put(bytes, 0x200, 0xc8027c23);
        var symbols = PREDICATE_SYMBOLS + "ffff000000000180 T reads\nffff000000000200 T unknown\n";
        flag(
                extract(
                                bytes,
                                symbols,
                                predicate(anyOf(read("remove_waiter"), read("reads"))),
                                READ)
                        .result(READ),
                true);
        flag(
                extract(
                                bytes,
                                symbols,
                                predicate(allOf(read("remove_waiter"), read("reads"))),
                                READ)
                        .result(READ),
                false);
        var unknown =
                extract(
                                bytes,
                                symbols,
                                predicate(anyOf(read("remove_waiter"), read("unknown"))),
                                READ)
                        .result(READ);
        assertFalse(unknown.complete());
        assertTrue(unknown.candidates().isEmpty());
        var partial =
                extract(bytes, symbols, predicate(anyOf(read("reads"), read("unknown"))), READ)
                        .result(READ);
        assertFalse(partial.complete());
        assertEquals(true, partial.candidates().get(0).value().value());
    }

    /** Checks predicates can project an existing priority relation and handle constant returns. */
    @Test
    void predicateProjectsExistingPrioRelationAndConstantReturns() {
        var prio = (MemberOffsetRule) TaskRules.create().rules().get(0);
        var result =
                extract(
                                image(512, 0xb9408400, 0x51019000, RET),
                                SYMBOLS,
                                predicate(prio.pattern()),
                                READ)
                        .result(READ);
        flag(result, true);
        assertFalse(
                observation(result)
                        .semanticProof()
                        .orElseThrow()
                        .witnesses()
                        .get(0)
                        .offsetBindings()
                        .isEmpty());
        var constant = returnsAll(scope("remove_waiter"), argument(0), u32(0));
        flag(
                extract(image(512, 0x52800000, RET), PREDICATE_SYMBOLS, predicate(constant), READ)
                        .result(READ),
                true);
        flag(
                extract(image(512, 0x14000000), PREDICATE_SYMBOLS, predicate(constant), READ)
                        .result(READ),
                false);
    }

    /** Checks contradictory true and false rules remain conflicts after a pure merge. */
    @Test
    void predicateTrueAndFalseRulesRemainConflictAndSurvivePureMerge() {
        var bytes = image(768, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var rules =
                new CodeRuleSet(
                        List.of(
                                CodeRules.codePredicate(READ.key(), read("remove_waiter")),
                                CodeRules.codePredicate(READ.key(), read("reads"))));
        var report = extract(bytes, PREDICATE_SYMBOLS + "ffff000000000180 T reads\n", rules, READ);
        var result = report.result(READ);
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(2, result.candidates().size());
        var merged =
                CombinedFactReport.merge(
                        report.request(), report.producer(), List.of(report, report));
        assertEquals(FactState.CONFLICT, merged.result(READ).state());
        assertEquals(2, merged.result(READ).candidates().size());
        var other = FactQuery.codePredicate("other.key");
        assertNotEquals(READ, other);
    }

    /** A required decoder failure is fatal; an unvisited suffix is outside the local relation. */
    @Test
    void predicateFailureOnRequiredPathFailsButUnvisitedSuffixDoesNot() {
        FaultInjectingSleighFactory.failAtPc = 0x100;
        var failed = predicate(0xd5384108, RET);
        assertEquals(FactState.FAILED, failed.state());
        assertTrue(failed.candidates().isEmpty());
        FaultInjectingSleighFactory.failAtPc = 0x104;
        var local = predicate(0xd5384108, RET);
        flag(local, true);
        assertFalse(local.complete());
        assertTrue(observation(local).instructions().stream()
                .noneMatch(word -> word.textRelativePc().toBits() == 0x104));
    }

    /**
     * Checks aliases of one call site do not vote twice while distinct sites remain independent
     * witnesses.
     */
    @Test
    void predicateAliasesDoNotVoteTwiceButSeparateSitesDo() {
        var q =
                FactQuery.codePredicate(
                        READ.key(),
                        new VerificationPolicy.AllowIndependentRecipes(
                                EvidenceFamily.CODE_ANALYSIS, 2));
        var bytes = image(768, 0xd5384108, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var symbols = PREDICATE_SYMBOLS + "ffff000000000100 T alias\nffff000000000180 T other\n";
        var rules =
                new ArrayList<CodeRule>(
                        List.of(
                                CodeRules.codePredicate(READ.key(), read("remove_waiter")),
                                CodeRules.codePredicate(READ.key(), read("alias"))));
        var duplicate = extract(bytes, symbols, new CodeRuleSet(rules), q).result(q);
        assertTrue(duplicate.complete());
        assertFalse(duplicate.usable());
        rules.add(CodeRules.codePredicate(READ.key(), read("other")));
        flag(extract(bytes, symbols, new CodeRuleSet(rules), q).result(q), true);
    }

    /**
     * Checks predicates may inspect admitted callees but do not assume behavior for unknown calls.
     */
    @Test
    void predicateReadsAdmittedCalleeButDoesNotAssumeUnknownCalls() {
        var bytes = image(768, 0xa9bf7bfd, 0x910003fd, 0x9400001e, 0xa8c17bfd, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var symbols = PREDICATE_SYMBOLS + "ffff000000000180 T helper\n";
        var admitted =
                exists(
                        scope("remove_waiter", "helper"),
                        systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
        flag(extract(bytes, symbols, predicate(admitted), READ).result(READ), true);
        var excluded = extract(bytes, symbols, predicate(read("remove_waiter")), READ).result(READ);
        assertFalse(excluded.complete());
        assertTrue(excluded.candidates().isEmpty());
    }

    /**
     * Packages raw image bytes using the requested compression mode for decoder preparation tests.
     */
    private static byte[] packedImage(byte[] raw, int compression) throws java.io.IOException {
        if (compression == 0) return raw;
        var buffer = new java.io.ByteArrayOutputStream();
        if (compression == 1) {
            try (var gzip = new java.util.zip.GZIPOutputStream(buffer)) {
                gzip.write(raw);
            }
        } else {
            var literal = new java.io.ByteArrayOutputStream();
            literal.write(0xf0);
            int remaining = raw.length - 15;
            while (remaining >= 255) {
                literal.write(255);
                remaining -= 255;
            }
            literal.write(remaining);
            literal.write(raw);
            buffer.write(new byte[] {2, 0x21, 0x4c, 0x18});
            buffer.write(
                    ByteBuffer.allocate(4)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .putInt(literal.size())
                            .array());
            literal.writeTo(buffer);
            buffer.write(new byte[4]);
        }
        return buffer.toByteArray();
    }

    /** Checks the same predicate across raw, boot, gzip, and legacy LZ4 input preparation paths. */
    @Test
    void samePredicateTraversesRawBootGzipAndLegacyLz4Preparation() throws Exception {
        for (boolean expected : List.of(false, true))
            for (int version : new int[] {0, 3, 4})
                for (int compression = 0; compression < 3; compression++) {
                    byte[] bytes =
                            packedImage(image(512, expected ? 0xd5384108 : NOP, RET), compression);
                    KernelSource input;
                    if (version == 0) input = KernelSourceAccess.create(SourceKind.ARM64_IMAGE, source(bytes, true), null, null);
                    else {
                        var boot =
                                ByteBuffer.allocate(4096 + bytes.length)
                                        .order(ByteOrder.LITTLE_ENDIAN);
                        boot.put("ANDROID!".getBytes(StandardCharsets.US_ASCII));
                        boot.putInt(8, bytes.length)
                                .putInt(20, version == 3 ? 1580 : 1584)
                                .putInt(40, version);
                        boot.position(4096);
                        boot.put(bytes);
                        input = KernelSourceAccess.create(SourceKind.ANDROID_BOOT, source(boot.array(), true), null, null);
                    }
                    var report =
                            KernelExtractors.withCodeRules(predicate(read("remove_waiter")))
                                    .extract(
                                            List.of(
                                                    input,
                                                    KernelSourceAccess.create(SourceKind.SYSTEM_MAP,
                                                            source(
                                                                    PREDICATE_SYMBOLS.getBytes(
                                                                            StandardCharsets
                                                                                    .US_ASCII),
                                                                    false), null, AddressSpace.STATIC_VIRTUAL)),
                                            READ);
                    flag(report.result(READ), expected);
                }
    }

    private final AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();
    private final Map<Long, Integer> reads = new HashMap<>();
    private boolean closedBeforeNative;

    /** Resets decoder owner and fault state before each integration test. */
    @BeforeEach
    void reset() {
        FaultInjectingSleighFactory.observeLift = null;
        FaultInjectingSleighFactory.failAtPc = Long.MIN_VALUE;
        FaultInjectingSleighFactory.interruptAtPc = Long.MIN_VALUE;
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        FaultInjectingSleighFactory.opens.set(0);
        FaultInjectingSleighFactory.closes.set(0);
        FaultInjectingSleighFactory.lifts.set(0);
    }

    /** Verifies integration tests leave no Java decoder owners alive. */
    @AfterEach
    void owners() {
        FaultInjectingSleighFactory.observeLift = null;
        FaultInjectingSleighFactory.failAtPc = Long.MIN_VALUE;
        FaultInjectingSleighFactory.interruptAtPc = Long.MIN_VALUE;
        Thread.interrupted();
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        assertEquals(opens.get(), closes.get());
        assertFalse(closedBeforeNative);
        assertEquals(0, FaultInjectingSleighFactory.liveOwners());
        assertEquals(
                FaultInjectingSleighFactory.opens.get(), FaultInjectingSleighFactory.closes.get());
    }

    /** Creates a byte-backed artifact source and optionally exposes it as executable code. */
    private ArtifactSource source(byte[] bytes, boolean code) {
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                /** Returns the byte-backed source length. */
                public long size() {
                    return bytes.length;
                }

                /** Returns the requested bytes from the test artifact source. */
                public ByteBuffer readFully(long offset, int length) {
                    if (code && length == 4 && offset >= 256) reads.merge(offset, 1, Integer::sum);
                    return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                    .slice()
                                    .asReadOnlyBuffer());
                }

                /** Closes the byte-backed source. */
                public void close() {
                    closedBeforeNative |= FaultInjectingSleighFactory.liveOwners() != 0;
                    closes.incrementAndGet();
                }
            };
        };
    }

    /** Creates a zero-filled instruction image and writes the supplied words at its start. */
    private static byte[] image(int size, int... words) {
        var b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(16, size).putInt(56, 0x644d5241);
        for (int i = 0; i < words.length; i++) b.putInt(256 + 4 * i, words[i]);
        return b.array();
    }

    /** Writes instruction words into the image at the requested program counter. */
    private static void put(byte[] image, int pc, int... words) {
        var b = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        for (int word : words) {
            b.putInt(pc, word);
            pc += 4;
        }
    }

    /** Runs the public combined analyzer with the supplied image, symbols, rules, and queries. */
    private CombinedFactReport extract(
            byte[] image, String symbols, CodeRuleSet rules, FactQuery<?>... queries) {
        return KernelExtractors.withCodeRules(rules)
                .extract(
                        List.of(
                                KernelSourceAccess.create(SourceKind.ARM64_IMAGE, source(image, true), null, null),
                                KernelSourceAccess.create(SourceKind.SYSTEM_MAP,
                                        source(
                                                symbols.getBytes(StandardCharsets.US_ASCII),
                                                false), null, AddressSpace.STATIC_VIRTUAL)),
                        queries);
    }

    /** Evaluates the configured predicate on a sequence of instruction words. */
    private FactResult<FactValue.OffsetValue> run(int... words) {
        return extract(image(512, words), SYMBOLS, TaskRules.create(), PRIO).result(PRIO);
    }

    /** Extracts the code-rule observation from a fact result for assertions. */
    private static CodeRuleObservation observation(FactResult<?> result) {
        return result.attempts().stream()
                .filter(FactAttempt.FromSource.class::isInstance)
                .map(FactAttempt.FromSource.class::cast)
                .flatMap(a -> a.codeRule().stream())
                .findFirst()
                .orElseThrow();
    }

    /** A local read does not inspect suffixes after its last relevant target. */
    private static void localReadCoverage(FactResult<?> result) {
        assertFalse(result.complete());
        var proof = observation(result).semanticProof().orElseThrow();
        assertFalse(proof.coverageClosed());
        assertTrue(proof.obligations().stream().anyMatch(o ->
                o.reason().value().equals("code.search_not_exhausted")
                        || o.reason().value().equals("code.evidence_sufficient")), proof.toString());
        if (result.candidates().isEmpty()) {
            assertFalse(result.usable());
            assertEquals(CodeSemanticProof.Status.UNKNOWN, proof.status());
        }
    }

    /** Asserts that the offset result equals the expected value. */
    private static void value(FactResult<FactValue.OffsetValue> result, long offset) {
        assertTrue(result.usable(), result.toString());
        if (!result.complete()) {
            var proof = observation(result).semanticProof().orElseThrow();
            assertFalse(proof.coverageClosed());
            assertTrue(proof.obligations().stream().anyMatch(o -> o.kind().equals("LocalSupport")
                    && o.domainClosed() && o.status() == CodeSemanticProof.Status.SATISFIED));
        }
        assertEquals(1, result.candidates().size());
        assertEquals(offset, result.candidates().get(0).value().value().toBits());
        var obs = observation(result);
        assertEquals(
                CodeSemanticProof.Status.SATISFIED, obs.semanticProof().orElseThrow().status());
        assertTrue(obs.instructions().stream().allMatch(obs.mapping().orElseThrow()::maps));
        var evidence = (CandidateEvidence) result.candidates().get(0).evidence().get(0);
        assertFalse(evidence.codeSelection().orElseThrow().witnessIndexes().isEmpty());
    }

    /**
     * Checks the five original priority instruction vectors through the public configured entry
     * point.
     */
    @Test
    void originalFivePrioVectorsUsePublicConfiguredEntry() {
        value(run(0xb9408408, 0x51019100, RET), 132);
        value(run(0xb9408808, 0x51019100, RET), 136);
        value(run(0xb940840d, NOP, 0x510191a0, NOP, RET), 132);
        assertTrue(run(0xb9408408, 0x51019120, RET).candidates().isEmpty());
        assertTrue(run(0xb9408428, 0x51019100, RET).candidates().isEmpty());
    }

    /**
     * Checks packed PID/TGID extraction shares reads and lifting while preserving output
     * selections.
     */
    @Test
    void packedPidTgidShareReadsAndLiftButKeepOutputSelections() {
        var report =
                extract(
                        image(
                                512,
                                0xd5384108,
                                0xb40000a8,
                                0xb9461d09,
                                0xb9861908,
                                0xaa098100,
                                RET,
                                0x928002a0,
                                RET),
                        SYMBOLS.replace("task_prio", "bpf_get_current_pid_tgid"),
                        TaskRules.create(),
                        PID,
                        TGID);
        value(report.result(PID), 0x618);
        value(report.result(TGID), 0x61c);
        assertEquals(1, FaultInjectingSleighFactory.opens.get());
        assertEquals(8, FaultInjectingSleighFactory.lifts.get());
        assertTrue(reads.values().stream().allMatch(count -> count == 1), reads.toString());
    }

    /** Checks the existing packed marker variant continues to match its established rule. */
    @Test
    void packedMarkerVariantRemainsTheExistingRule() {
        var report =
                extract(
                        image(
                                512,
                                0xd503245f,
                                0xd5384108,
                                0xb40000e8,
                                0xd503233f,
                                0xb945cd09,
                                0xb985c908,
                                0xd50323bf,
                                0xaa098100,
                                RET,
                                0x928002a0,
                                RET),
                        SYMBOLS.replace("task_prio", "bpf_get_current_pid_tgid"),
                        TaskRules.create(),
                        PID,
                        TGID);
        value(report.result(PID), 0x5c8);
        value(report.result(TGID), 0x5cc);
    }

    /** Checks incorrect bias and constant return paths are closed misses. */
    @Test
    void wrongBiasAndConstantReturnAreClosedMisses() {
        for (int[] words :
                List.of(new int[] {0xb9408400, 0x51018c00, RET}, new int[] {0x52800000, RET})) {
            var result = run(words);
            assertTrue(result.complete(), result.toString());
            assertTrue(result.candidates().isEmpty());
        }
    }

    /** Checks an unknown instruction effect or absent window leaves the result incomplete. */
    @Test
    void unknownEffectAndMissingWindowRemainIncomplete() {
        var unknown = run(0xb9408400, 0xc8027c23, 0x51019000, RET);
        assertFalse(unknown.complete());
        assertTrue(unknown.candidates().isEmpty());
        var eof =
                extract(image(268, 0xb9408400, 0x51019000, RET), SYMBOLS, TaskRules.create(), PRIO)
                        .result(PRIO);
        assertFalse(eof.complete());
        assertTrue(eof.candidates().isEmpty());
    }

    /** Checks a missing function is reported as a closed miss. */
    @Test
    void missingFunctionIsAClosedMiss() {
        var result =
                extract(
                                image(512, RET),
                                SYMBOLS.replace("task_prio", "other"),
                                TaskRules.create(),
                                PRIO)
                        .result(PRIO);
        assertTrue(result.complete(), result.toString());
        assertTrue(result.candidates().isEmpty());
        assertEquals(0, FaultInjectingSleighFactory.opens.get());
    }

    /**
     * Checks a local instruction prefix can produce a match without requiring a return instruction.
     */
    @Test
    void localPrefixDoesNotRequireReturn() {
        var x = offset("prio");
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        valueAt(
                                scope("task_prio"),
                                argument(0),
                                RulePattern.UseKind.SUBTRACT_RESULT,
                                subtract(load32(x), u32(100))));
        value(
                extract(
                                image(512, 0xb9408400, 0x51019000, 0xc8027c23),
                                SYMBOLS,
                                new CodeRuleSet(List.of(rule)),
                                PRIO)
                        .result(PRIO),
                132);
    }

    /** Creates caller rules for testing interprocedural witnesses. */
    private static CodeRuleSet callers() {
        var x = offset("prio");
        var expression = subtract(load32(x), u32(100));
        return new CodeRuleSet(
                List.of(
                        CodeRules.memberOffset(
                                "task_struct",
                                "prio",
                                x,
                                returnsAll(scope("task_prio"), argument(0), expression)),
                        CodeRules.memberOffset(
                                "task_struct",
                                "prio",
                                x,
                                callArgument(
                                        scope("caller", "task_prio"),
                                        argument(0),
                                        "sink",
                                        0,
                                        expression)),
                        CodeRules.memberOffset(
                                "task_struct",
                                "prio",
                                x,
                                valueAt(
                                        scope("inline"),
                                        argument(1),
                                        RulePattern.UseKind.SUBTRACT_RESULT,
                                        expression))));
    }

    private static final String CALLER_SYMBOLS =
            "ffff000000000000 T _text\nffff000000000100 T caller\nffff000000000180 T task_prio\nffff000000000200 T sink\nffff000000000240 T inline\n";

    /** Builds an image containing the supplied inline caller instruction. */
    private static byte[] callerImage(int inlineWord) {
        var bytes = image(768, 0xa9bf7bfd, 0x910003fd, 0x9400001e, 0x9400003d);
        put(bytes, 0x180, 0xb9408400, 0x51019000, RET);
        put(bytes, 0x240, inlineWord, 0x51019000);
        return bytes;
    }

    /**
     * Checks repeated execution of one helper does not double-count a witness, while independent
     * inline callers do.
     */
    @Test
    void sameHelperDoesNotVoteTwiceButIndependentInlineDoes() {
        var q =
                FactQuery.memberOffset(
                        "task_struct",
                        "prio",
                        new VerificationPolicy.AllowIndependentRecipes(
                                EvidenceFamily.CODE_ANALYSIS, 2));
        var rules = callers();
        var bytes = callerImage(0xb9408420);
        var duplicate =
                extract(bytes, CALLER_SYMBOLS, new CodeRuleSet(rules.rules().subList(0, 2)), q)
                        .result(q);
        assertTrue(duplicate.complete(), duplicate.toString());
        assertEquals(1, duplicate.candidates().size());
        assertFalse(duplicate.usable());
        var report = extract(bytes, CALLER_SYMBOLS, rules, q);
        value(report.result(q), 132);
        var merged =
                CombinedFactReport.merge(
                        report.request(), report.producer(), List.of(report, report));
        value(merged.result(q), 132);
        assertEquals(
                report.result(q).candidates().get(0).evidenceLevel(),
                merged.result(q).candidates().get(0).evidenceLevel());
    }

    /** Checks independent callers returning different offsets produce a conflict. */
    @Test
    void independentDifferentOffsetIsConflict() {
        var result = extract(callerImage(0xb9408820), CALLER_SYMBOLS, callers(), PRIO).result(PRIO);
        assertEquals(FactState.CONFLICT, result.state());
        assertEquals(2, result.candidates().size());
        assertFalse(result.usable());
    }

    /** Checks disjunction preserves a known witness without hiding an unknown branch. */
    @Test
    void anyPreservesWitnessWithoutHidingUnknownBranch() {
        var x = offset("prio");
        var expression = subtract(load32(x), u32(100));
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        anyOf(
                                valueAt(
                                        scope("task_prio"),
                                        argument(0),
                                        RulePattern.UseKind.SUBTRACT_RESULT,
                                        expression),
                                returnsAll(scope("unknown"), argument(0), expression)));
        var bytes = image(768, 0xb9408400, 0x51019000);
        put(bytes, 0x200, 0xc8027c23);
        String symbols = SYMBOLS + "ffff000000000200 T unknown\n";
        var rules = new CodeRuleSet(List.of(rule));
        var result = extract(bytes, symbols, rules, PRIO).result(PRIO);
        value(result, 132);
        assertFalse(result.complete());
        var proof = observation(result).semanticProof().orElseThrow();
        assertEquals(1, proof.witnesses().size());
        assertEquals(List.of(UInt64.fromBits(0x100)), proof.witnesses().get(0).offsetBindingSites().get(x));
        for (String kind : List.of("ExecutionCoverage", "Returns")) {
            assertTrue(proof.obligations().stream().anyMatch(o -> o.scope().equals(scope("unknown"))
                    && o.kind().equals(kind) && !o.domainClosed()
                    && o.status() == CodeSemanticProof.Status.UNKNOWN
                    && o.reason().value().equals("code.exclusive_monitor_unproven")));
        }
        var strict = extract(bytes, symbols, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertFalse(strict.complete());
        assertFalse(strict.usable());
        assertEquals(1, strict.candidates().size());
        assertEquals(132, strict.candidates().get(0).value().value().toBits());
        assertFalse(strict.candidates().get(0).policySatisfied());
    }

    /** Checks a callee return is accepted only with saved continuation and stack evidence. */
    @Test
    void calleeReturnRequiresSavedContinuationAndStack() {
        var x = offset("prio");
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        returnsAll(
                                scope("caller", "task_prio"),
                                argument(0),
                                subtract(load32(x), u32(100))));
        var bytes = callerImage(0xb9408420);
        put(bytes, 0x10c, 0xa8c17bfd, RET);
        value(
                extract(bytes, CALLER_SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO),
                132);
        put(bytes, 0x10c, RET);
        var bad = extract(bytes, CALLER_SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO);
        assertFalse(bad.complete());
        assertTrue(bad.candidates().isEmpty());
    }

    @Test
    void interpretedCalleeRetainsActualVolatileAndPlatformRegisters() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        String symbols = SYMBOLS + "ffff000000000200 T helper\n";
        for (int register : new int[]{1, 18}) {
            byte[] bytes = image(1024, 0xa9bf7bfd, 0xaa0003e0 | register, 0x9400003e,
                    0xa8c17bfd, 0xb9403008 | (register << 5), RET);
            put(bytes, 0x200, NOP, RET);
            value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
            // The helper actually overwrites the register with arg2: never restore its old value.
            put(bytes, 0x200, 0xaa0203e0 | register, RET);
            var changed = extract(bytes, symbols, rules, PRIO).result(PRIO);
            localReadCoverage(changed);
            assertTrue(changed.candidates().isEmpty());
        }
    }

    @Test
    void interpretedCalleeCanProduceAResultOutsideX0WithoutAssumingUnknownCalls() {
        var d = offset("member");
        var pattern = valueAt(scope("task_prio", "helper"), argument(0),
                RulePattern.UseKind.LOAD_RESULT, read32(addressOf(argument(0), d)));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, pattern)));
        byte[] bytes = image(1024, 0xa9bf7bfd, 0x9400003f, 0xa8c17bfd, 0xb9400028, RET);
        String symbols = SYMBOLS + "ffff000000000200 T helper\n";
        put(bytes, 0x200, 0x9100c001, RET); // ADD x1,x0,#48
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
        put(bytes, 0x200, 0x9100e001, RET); // ADD x1,x0,#56
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 56);
        var unknown = extract(bytes, symbols, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(unknown.complete());
        assertTrue(unknown.candidates().isEmpty());
        assertEquals("code.call_unproven", observation(unknown).semanticProof().orElseThrow().reason().value());
    }

    @Test
    void interpretedCalleePreservesOrChangesNzcvAccordingToItsInstructions() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        // EQ observes the actual flags after the call, not an ABI-level unknown.
        byte[] bytes = image(1024, 0xa9bf7bfd, 0xeb00001f, 0x9400003e, 0xa8c17bfd,
                0x54000040, RET, 0xb9403008, RET);
        String symbols = SYMBOLS + "ffff000000000200 T helper\n";
        put(bytes, 0x200, NOP, RET);
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
        put(bytes, 0x200, 0xd2800022, 0xf100005f, RET); // x2=1; CMP x2,#0, so Z=0.
        var changed = extract(bytes, symbols, rules, PRIO).result(PRIO);
        checkLocalMiss(changed, "callee clears Z");
        // Keep the BL, helper and restored registers when checking the unreachable caller PC.
        var marker = bytes.clone();
        put(marker, 0x118, 0xd5384108);
        var event = exists(scope("task_prio", "helper"), systemRegisterRead(CodeRoot.SystemRegister.SP_EL0));
        var reachable = extract(marker, symbols, predicate(event), READ).result(READ);
        assertTrue(reachable.complete());
        flag(reachable, false);
        put(bytes, 0x200, 0xeb00001f, RET); // CMP x0,x0, so Z=1.
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
    }

    @Test
    void returnedRegisterValuesStayCorrelatedWithTheirCalleePaths() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        // Nonzero arg2 uses returned address-8; zero arg2 uses returned address unchanged.
        byte[] bytes = image(1024, 0xa9bf7bfd, 0x9400003f, 0xa8c17bfd,
                0xb4000062, 0xb85f8028, RET, 0xb9400028, RET);
        String symbols = SYMBOLS + "ffff000000000200 T helper\n";
        put(bytes, 0x200, 0xb4000062, 0x9100e001, RET, 0x9100c001, RET);
        value(extract(bytes, symbols, rules, PRIO).result(PRIO), 48);
        put(bytes, 0x20c, 0x91010001); // Zero branch now produces root+64.
        var different = extract(bytes, symbols, rules, PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertTrue(different.complete());
        assertEquals(2, different.candidates().size());
        assertFalse(different.usable());
        assertEquals(FactState.CONFLICT, different.state());
        assertEquals(Set.of(48L, 64L), different.candidates().stream()
                .map(c -> c.value().value().toBits()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void x18SaveRestoreDoesNotInventPrivateShadowStackMemory() {
        var d = offset("member");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                        read32(addressOf(argument(0), d))))));
        byte[] bytes = image(1024, 0xa9bf7bfd, 0x9400003f, 0xa8c17bfd, 0xb9403008, RET);
        put(bytes, 0x200, 0xf800865e, 0xf85f8e5e, RET);
        var result = extract(bytes, SYMBOLS + "ffff000000000200 T helper\n", rules, PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        assertEquals("code.return_continuation_unproven",
                observation(result).semanticProof().orElseThrow().reason().value());
    }

    private static CodeRuleSet privateMemoryPrio(CodePrivateRegion... regions) {
        var d = offset("member");
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                withPrivateMemory(List.of(regions),
                        valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                                read32(addressOf(argument(0), d)))))));
    }

    private static byte[] privateMemoryImage(int... helper) {
        byte[] bytes = image(1024, 0xa9bf7bfd, 0x9400003f, 0xa8c17bfd, 0xb9403008, RET);
        put(bytes, 0x200, helper);
        return bytes;
    }

    @Test
    void declaredPrivateMemoryRestoresInterpretedCalleeContinuationAcrossRegisters() {
        for (int register : new int[]{17, 18}) {
            int save = 0xf8008400 | (register << 5) | 30;
            int restore = 0xf85f8c00 | (register << 5) | 30;
            var result = extract(privateMemoryImage(save, restore, RET),
                    SYMBOLS + "ffff000000000200 T helper\n",
                    privateMemoryPrio(privateRegion(register, 0, 16)), PRIO).result(PRIO);
            value(result, 48);
            assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                    .anyMatch(o -> o.reason().value().equals("code.declared_region_access_checked")));
        }
    }

    @Test
    void declaredPrivateMemoryKeepsDistinctRegionsWithEqualOffsetsSeparate() {
        var result = extract(privateMemoryImage(0xf800865e, 0xf900023f, 0xf85f8e5e, RET),
                SYMBOLS + "ffff000000000200 T helper\n",
                privateMemoryPrio(privateRegion(18, 0, 16), privateRegion(17, 0, 16)), PRIO).result(PRIO);
        value(result, 48);
    }

    @Test
    void declaredPrivateMemoryRejectsOverlapAliasEscapeAndOutOfBounds() {
        int[][] helpers = {
                {0xf800865e, 0xb81f825f, 0xf85f8e5e, RET}, // partial overwrite
                {0xf800865e, 0xf900001f, 0xf85f8e5e, RET}, // potentially aliasing store
                {0xf800865e, 0xf9000012, 0xf85f8e5e, RET}, // region address escape
                {0xf85f8e5e, RET}, // read outside lower bound
                {0xf800865e, 0xf800865e, 0xf800865e, RET}, // write past upper bound
                {0xf940025e, RET}, // no initial contents supplied
                {0xf800865e, 0xb8210002, 0xf85f8e5e, RET}, // potentially aliasing atomic write
                {0xf800865e, 0xb8210242, 0xf85f8e5e, RET}, // unsupported private atomic write
                {0xf800865e, 0xaa1203e0, 0x94000004, RET} // address escape through call argument
        };
        String[] reasons = {"code.return_continuation_unproven", "code.return_continuation_unproven",
                "code.private_memory_escape_unproven", "code.private_memory_bounds_unproven",
                "code.private_memory_bounds_unproven", "code.return_continuation_unproven",
                "code.return_continuation_unproven", "code.private_memory_atomic_unproven",
                "code.private_memory_escape_unproven"};
        for (int i = 0; i < helpers.length; i++) {
            var result = extract(privateMemoryImage(helpers[i]),
                    SYMBOLS + "ffff000000000200 T helper\n",
                    privateMemoryPrio(privateRegion(18, 0, 16)), PRIO).result(PRIO);
            assertFalse(result.complete(), "case " + i);
            assertTrue(result.candidates().isEmpty(), "case " + i);
            assertEquals(reasons[i], observation(result).semanticProof().orElseThrow().reason().value(), "case " + i);
        }
    }

    @Test
    void privateMemorySeparationCannotAdmitAnEqualBaseWitness() {
        // Equality of these same-offset nonempty regions contradicts the declared separation.
        var result = extract(privateMemoryImage(0xeb11025f, 0x54000081,
                        0xf800865e, 0xf85f8e5e, RET, 0xd4200000),
                SYMBOLS + "ffff000000000200 T helper\n",
                privateMemoryPrio(privateRegion(18, 0, 16), privateRegion(17, 0, 16)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        assertEquals("code.private_memory_condition_unproven",
                observation(result).semanticProof().orElseThrow().reason().value());
    }

    @Test
    void privateMemoryDeclarationsRejectInvalidExtentsDuplicatesAndNestedDomains() {
        var region = privateRegion(18, 0, 16);
        var d = offset("member");
        var child = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        assertThrows(ModelConstructionException.class, () -> privateRegion(30, 0, 16));
        assertThrows(ModelConstructionException.class, () -> privateRegion(18, Long.MAX_VALUE, 16));
        assertThrows(ModelConstructionException.class, () -> privateRegion(18, 0, 0));
        assertThrows(ModelConstructionException.class, () -> withPrivateMemory(List.of(region, region), child));
        assertThrows(ModelConstructionException.class, () -> withPrivateMemory(List.of(region),
                withPrivateMemory(List.of(region), child)));
    }

    private static CodeRuleSet separatedAccessPrio(CodeMemoryAccess... accesses) {
        var d = offset("member");
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                withAccessSeparation(List.of(accesses), withPrivateMemory(List.of(privateRegion(18, 0, 16)),
                        valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                                read32(addressOf(argument(0), d))))))));
    }

    @Test
    void accessSeparationPreservesContinuationAcrossReadDerivedWrites() {
        byte[] bytes = privateMemoryImage(0xf800865e, 0xf9400029, 0xf900013f, 0xf85f8e5e, RET);
        var symbols = SYMBOLS + "ffff000000000200 T helper\n";
        var missing = extract(bytes, symbols, privateMemoryPrio(privateRegion(18, 0, 16)), PRIO).result(PRIO);
        assertFalse(missing.complete());
        assertTrue(missing.candidates().isEmpty());
        var result = extract(bytes, symbols,
                separatedAccessPrio(memoryAccess(read64(rootValue(argument(1))), 8)), PRIO).result(PRIO);
        value(result, 48);
        assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(o -> o.reason().value().equals("code.declared_access_separation_applied")));
        assertFalse(observation(result).semanticProof().orElseThrow().obligations().stream()
                .anyMatch(o -> o.reason().value().equals("code.declared_separation_applied")));
    }

    @Test
    void accessSeparationRequiresExactWidthAndAddress() {
        for (var access : List.of(memoryAccess(read64(rootValue(argument(1))), 4),
                memoryAccess(read64(rootValue(argument(1))), 16),
                memoryAccess(read64(rootValue(argument(2))), 8))) {
            var result = extract(privateMemoryImage(0xf800865e, 0xf9400029, 0xf900013f, 0xf85f8e5e, RET),
                    SYMBOLS + "ffff000000000200 T helper\n", separatedAccessPrio(access), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test
    void accessSeparationKeepsRepeatedLoadsFreshAndRejectsPrivateEscapes() {
        var result = extract(privateMemoryImage(0xf800865e, 0xb83f0022, 0xb9400023, 0x6b03005f,
                        0x54000060, 0xf85f8e5e, RET, 0xd4200000),
                SYMBOLS + "ffff000000000200 T helper\n",
                separatedAccessPrio(memoryAccess(rootValue(argument(1)), 4)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().stream().anyMatch(c -> c.value().value().toBits() == 48));
        var escaped = extract(privateMemoryImage(0xf800865e, 0xf8323002, 0xf85f8e5e, RET),
                SYMBOLS + "ffff000000000200 T helper\n",
                separatedAccessPrio(memoryAccess(rootValue(argument(0)), 8)), PRIO).result(PRIO);
        assertFalse(escaped.complete());
        assertTrue(escaped.candidates().isEmpty());
        assertEquals("code.private_memory_escape_unproven", observation(escaped).semanticProof().orElseThrow().reason().value());
    }

    @Test
    void accessSeparationRejectsBindingsAndPrivateRootDeclarations() {
        assertThrows(ModelConstructionException.class, () -> memoryAccess(u32(0), 4));
        assertThrows(ModelConstructionException.class, () -> memoryAccess(bits64(0), 0));
        assertThrows(ModelConstructionException.class, () -> memoryAccess(addressOf(argument(0), offset("x")), 4));
        assertThrows(ModelConstructionException.class, () -> memoryAccess(capturedValue(capture("p", ScalarWidth.U64)), 4));
        assertThrows(ModelConstructionException.class, () -> separatedAccessPrio(memoryAccess(rootValue(argument(18)), 8)));
    }

    private static CodeRuleSet separatedMemoryPrio(CodeMemorySpan... spans) {
        var d = offset("member");
        return new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d,
                withMemorySeparation(List.of(spans), withPrivateMemory(List.of(privateRegion(18, 0, 16)),
                        valueAt(scope("task_prio", "helper"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                                read32(addressOf(argument(0), d))))))));
    }

    @Test
    void memorySeparationPreservesPrivateSlotsAcrossCoveredOrdinaryAndAtomicWrites() {
        for (int write : new int[]{0xf900001f, 0xb8210002}) {
            var result = extract(privateMemoryImage(0xf800865e, write, 0xf85f8e5e, RET),
                    SYMBOLS + "ffff000000000200 T helper\n",
                    separatedMemoryPrio(memorySpan(argument(0), 0, 8)), PRIO).result(PRIO);
            value(result, 48);
            assertTrue(observation(result).semanticProof().orElseThrow().obligations().stream()
                    .anyMatch(o -> o.reason().value().equals("code.declared_separation_applied")));
        }
    }

    @Test
    void memorySeparationRequiresFullWidthAndMatchingRoot() {
        for (CodeMemorySpan span : List.of(memorySpan(argument(0), 0, 7),
                memorySpan(argument(0), 1, 8), memorySpan(argument(1), 0, 8))) {
            var result = extract(privateMemoryImage(0xf800865e, 0xf900001f, 0xf85f8e5e, RET),
                    SYMBOLS + "ffff000000000200 T helper\n", separatedMemoryPrio(span), PRIO).result(PRIO);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
            assertEquals("code.return_continuation_unproven", observation(result).semanticProof().orElseThrow().reason().value());
        }
    }

    @Test
    void memorySeparationSupportsSystemAndMappedGlobalSpans() {
        var system = extract(privateMemoryImage(0xf800865e, 0xd5384109, 0xb900453f, 0xf85f8e5e, RET),
                SYMBOLS + "ffff000000000200 T helper\n",
                separatedMemoryPrio(memorySpan(CodeRoot.SystemRegister.SP_EL0, 68, 4)), PRIO).result(PRIO);
        value(system, 48);
        byte[] bytes = privateMemoryImage(0xf800865e, 0x90000009, 0x910c0129, 0xf900013f, 0xf85f8e5e, RET);
        var rules = separatedMemoryPrio(memorySpan(globalAddress("shared"), 0, 8));
        value(extract(bytes, SYMBOLS + "ffff000000000200 T helper\nffff000000000300 D shared\n",
                rules, PRIO).result(PRIO), 48);
        var missing = extract(bytes, SYMBOLS + "ffff000000000200 T helper\n", rules, PRIO).result(PRIO);
        assertTrue(missing.candidates().isEmpty());
        assertFalse(missing.usable());
    }

    @Test
    void memorySeparationDoesNotCacheSharedAtomicReads() {
        var result = extract(privateMemoryImage(0xf800865e, 0xb83f0022, 0xb9400023, 0x6b03005f,
                        0x54000060, 0xf85f8e5e, RET, 0xd4200000),
                SYMBOLS + "ffff000000000200 T helper\n",
                separatedMemoryPrio(memorySpan(argument(1), 0, 4)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().stream().anyMatch(c -> c.value().value().toBits() == 48));
    }

    @Test
    void memorySeparationDoesNotPermitPrivateAddressEscapeThroughAtomicUpdate() {
        var result = extract(privateMemoryImage(0xf800865e, 0xf8323002, 0xf85f8e5e, RET),
                SYMBOLS + "ffff000000000200 T helper\n",
                separatedMemoryPrio(memorySpan(argument(0), 0, 8)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        assertEquals("code.private_memory_escape_unproven", observation(result).semanticProof().orElseThrow().reason().value());
    }

    @Test
    void memorySeparationSupportsDisjointSpansOfTheSameEntryObject() {
        var d = offset("member");
        var pattern = withMemorySeparation(List.of(memorySpan(argument(0), 32, 8), memorySpan(argument(0), 48, 4)),
                withPrivateMemory(List.of(privateRegion(0, 0, 16)),
                        returnsAll(scope("task_prio"), argument(0), load32(d))));
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", d, pattern)));
        value(extract(image(512, 0xf900001e, 0xf900101f, 0xf940001e, 0xb9403000, RET),
                SYMBOLS, rules, PRIO).result(PRIO), 48);
    }

    @Test
    void memorySeparationRejectsOverlappingDomainsAndReadDefinedRoots() {
        var d = offset("member");
        var child = valueAt(scope("task_prio"), argument(0), RulePattern.UseKind.LOAD_RESULT,
                read32(addressOf(argument(0), d)));
        var owned = withPrivateMemory(List.of(privateRegion(0, 0, 16)), child);
        assertThrows(ModelConstructionException.class, () -> withMemorySeparation(
                List.of(memorySpan(argument(0), 8, 16)), owned));
        assertDoesNotThrow(() -> withMemorySeparation(List.of(memorySpan(argument(0), 16, 8)), owned));
        assertThrows(ModelConstructionException.class, () -> withMemorySeparation(
                List.of(memorySpan(argument(1), 0, 8)), child));
        assertThrows(ModelConstructionException.class, () -> memorySpan(pointerLoad(argument(0), 0), 0, 8));
    }

    /** Checks global and pointer roots evaluate the same priority expression. */
    @Test
    void globalAndPointerRootsUseSamePrioExpression() {
        var x = offset("prio");
        var expression = subtract(load32(x), u32(100));
        var direct =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        returnsAll(scope("task_prio"), globalAddress("task"), expression));
        String symbols = SYMBOLS + "ffff000000000300 D task\n";
        value(
                extract(
                                image(1024, 0x90000008, 0x910c0108, 0xb9408500, 0x51019000, RET),
                                symbols,
                                new CodeRuleSet(List.of(direct)),
                                PRIO)
                        .result(PRIO),
                132);
        var pointer =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        returnsAll(
                                scope("task_prio"),
                                pointerLoad(globalAddress("task"), 0),
                                expression));
        value(
                extract(
                                image(
                                        1024,
                                        0x90000008,
                                        0x910c0108,
                                        0xf9400108,
                                        0xb9408500,
                                        0x51019000,
                                        RET),
                                symbols,
                                new CodeRuleSet(List.of(pointer)),
                                PRIO)
                        .result(PRIO),
                132);
    }

    /** Checks Java decoder open and translation failures produce failed facts. */
    @Test
    void nativeOpenAndTranslateFailuresAreFailedFacts() {
        for (var fault :
                List.of(
                        FaultInjectingSleighFactory.Fault.OPEN,
                        FaultInjectingSleighFactory.Fault.TRANSLATE)) {
            FaultInjectingSleighFactory.fault = fault;
            var result = run(0xb9408400, 0x51019000, RET);
            assertEquals(FactState.FAILED, result.state());
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    /**
     * Checks cancellation and cleanup failures reach the public terminal result without leaking
     * decoder owners.
     */
    @Test
    void cancellationAndCleanupReachPublicTerminalWithoutLeaking() {
        Thread.currentThread().interrupt();
        assertThrows(
                KernelExtractionCancelledException.class, () -> run(0xb9408400, 0x51019000, RET));
        assertTrue(Thread.interrupted());
        assertEquals(0, opens.get());
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.INTERRUPT;
        assertThrows(
                KernelExtractionCancelledException.class, () -> run(0xb9408400, 0x51019000, RET));
        assertTrue(Thread.interrupted());
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.CLOSE;
        var failure =
                assertThrows(
                        KernelExtractionException.class, () -> run(0xb9408400, 0x51019000, RET));
        assertEquals(KernelExtractionPhase.CLEANUP, failure.phase());
    }

    @Test
    void nativeFailureBeforeWitnessStopsImmediately() {
        var pcs = new ArrayList<Long>();
        FaultInjectingSleighFactory.observeLift = pcs::add;
        FaultInjectingSleighFactory.failAtPc = 0x200;
        assertTranslationFailure(runFailureBranches(PRIO, false));
        assertEquals(2, FaultInjectingSleighFactory.lifts.get());
        assertEquals(List.of(0x100L, 0x200L), pcs);
    }

    @Test
    void nativeFailureFixtureProducesWitnessBeforeFaultWithSingleSitePolicy() {
        var pcs = new ArrayList<Long>();
        FaultInjectingSleighFactory.observeLift = pcs::add;
        FaultInjectingSleighFactory.failAtPc = 0x200;
        var result = runFailureBranches(PRIO, true);
        value(result, 132);
        assertTrue(observation(result).semanticProof().orElseThrow().witnesses().stream()
                .anyMatch(w -> w.physicalSites().contains(UInt64.fromBits(0x104))));
        assertEquals(List.of(0x100L, 0x104L), pcs);
    }

    @Test
    void nativeFailureClearsEarlierWitnessAndStopsBeforeLaterBudgetBranch() {
        var pcs = new ArrayList<Long>();
        FaultInjectingSleighFactory.observeLift = pcs::add;
        FaultInjectingSleighFactory.failAtPc = 0x200;
        // Keep searching after the first witness so the decoder actually reaches the fault.
        assertTranslationFailure(runFailureBranches(PRIO_TWO_SITES, true));
        assertEquals(3, FaultInjectingSleighFactory.lifts.get());
        assertEquals(List.of(0x100L, 0x104L, 0x200L), pcs);
    }

    private FactResult<FactValue.OffsetValue> runFailureBranches(
            FactQuery.MemberOffset query, boolean delayFailure) {
        var x = offset("prio");
        var expression = subtract(load32(x), u32(100));
        var witness = valueAt(scope("task_prio"), argument(0),
                RulePattern.UseKind.SUBTRACT_RESULT, expression);
        var failure = returnsAll(scope("failed"), argument(0), expression);
        var loop = returnsAll(scope("loop"), argument(0), expression);
        // The missing scope consumes one turn without a lift, letting SUB follow LDR.
        var branches = delayFailure
                ? anyOf(witness, anyOf(returnsAll(scope("absent"), argument(0), expression), failure, loop))
                : anyOf(witness, failure, loop);
        var rule = CodeRules.memberOffset("task_struct", "prio", x, branches);
        var bytes = image(1024, 0xb9408400, 0x51019000);
        put(bytes, 0x200, NOP);
        put(bytes, 0x300, 0xb9408401, 0x17ffffff);
        return extract(bytes, SYMBOLS + "ffff000000000200 T failed\nffff000000000300 T loop\n",
                new CodeRuleSet(List.of(rule)), query).result(query);
    }

    private static void assertTranslationFailure(FactResult<FactValue.OffsetValue> result) {
        assertEquals(FactState.FAILED, result.state());
        assertTrue(result.candidates().isEmpty());
        assertFalse(result.complete());
        var proof = observation(result).semanticProof().orElseThrow();
        assertEquals("code.decoder_translate_failed", proof.reason().value());
        assertTrue(proof.witnesses().isEmpty());
    }

    /** Checks return analysis requires allocated private stack space of sufficient width. */
    @Test
    void stackMustBeAllocatedPrivateAndWideEnough() {
        // STR x30 at an unallocated SP; then a write crossing the upper frame boundary.
        for (int[] prefix : List.of(new int[] {0xf90003fe}, new int[] {0xd10043ff, 0xf800c3fe})) {
            int[] code = Arrays.copyOf(prefix, prefix.length + 3);
            code[prefix.length] = 0xb9408400;
            code[prefix.length + 1] = 0x51019000;
            code[prefix.length + 2] = RET;
            var result = run(code);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
        var x = offset("prio");
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        returnsAll(
                                scope("caller", "task_prio"),
                                argument(0),
                                subtract(load32(x), u32(100))));
        var bytes = callerImage(0xb9408420);
        put(bytes, 0x10c, 0xa8c17bfd, RET);
        put(bytes, 0x180, 0xf94003e1, 0xb9408400, 0x51019000, RET); // callee reads parent frame
        var result =
                extract(bytes, CALLER_SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        put(bytes, 0x100, 0x910003e1, 0x9400001f); // SP escapes in x1 at a call
        result = extract(bytes, CALLER_SYMBOLS, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    /** An interpreted helper may fill live caller storage, including through a nested helper. */
    @Test
    void interpretedCalleeBorrowsCallerStack() {
        var x = offset("prio");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                returnsAll(scope("caller", "task_prio", "sink"), argument(0),
                        subtract(load32(x), u32(100))))));
        var bytes = image(768, 0xa9be7bfd, 0x910003fd, 0x910043e1, 0x9400001d,
                0xb94013e0, 0x51019000, 0xa8c27bfd, RET);
        put(bytes, 0x180, 0xb9408402, 0xb9000022, RET);
        value(extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO), 132);
        // Passing one-past is harmless when the interpreted helper adjusts before dereferencing.
        put(bytes, 0x108, 0x910083e1);
        put(bytes, 0x180, 0xd1004021, 0xb9408402, 0xb9000022, RET);
        value(extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO), 132);
        put(bytes, 0x108, 0x910043e1);
        // The middle frame forwards x1; only its own 16 bytes are reclaimed on return.
        put(bytes, 0x180, 0xa9bf7bfd, 0x910003fd, 0x9400001e, 0xa8c17bfd, RET);
        put(bytes, 0x200, 0xb9408402, 0xb9000022, RET);
        value(extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO), 132);
    }

    /** Borrowing cannot authorize out-of-range writes, unknown calls or escaping buffers. */
    @Test
    void borrowedStackBoundsAndEscapesRemainUnknown() {
        var x = offset("prio");
        for (int mode = 0; mode < 4; mode++) {
            var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                    returnsAll(mode == 0 ? scope("caller") : scope("caller", "task_prio"),
                            argument(0), subtract(load32(x), u32(100))))));
            var bytes = image(768, 0xa9be7bfd, 0x910003fd, 0x910043e1, 0x9400001d,
                    0xb94013e0, 0x51019000, 0xa8c27bfd, RET);
            put(bytes, 0x180, 0xb9408402, 0xb9000022, RET);
            if (mode == 1) put(bytes, 0x108, 0x910083e1); // one-past pointer, actual store invalid
            if (mode == 2) put(bytes, 0x184, 0xf9000001); // STR x1,[x0]: external escape
            if (mode == 3) put(bytes, 0x108, 0x91007be1); // +30: four-byte write crosses end
            var result = extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO);
            assertFalse(result.complete(), "mode=" + mode);
            assertTrue(result.candidates().isEmpty(), "mode=" + mode);
        }
    }

    /** A callee-local pointer does not retain access after its frame has returned. */
    @Test
    void returnedCalleeStackIsNotLiveCallerStorage() {
        var x = offset("prio");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                returnsAll(scope("caller", "task_prio"), argument(0),
                        subtract(load32(x), u32(100))))));
        var bytes = image(768, 0xa9be7bfd, 0x910003fd, 0x910043e1, 0x9400001d,
                0xb9400020, 0x51019000, 0xa8c27bfd, RET);
        put(bytes, 0x180, 0xd10043ff, 0xb9408402, 0xb90003e2, 0x910003e1,
                0x910043ff, RET);
        var result = extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    /** Input endpoints occur before executing a callee, even with another stack argument. */
    @Test
    void callInputEndpointPrecedesStackEscapeCheck() {
        var x = offset("prio");
        var rules = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                callArgument(scope("caller"), argument(0), "sink", 0, load32(x)))));
        var bytes = image(768, 0x910003e1, 0xb9408400, 0x9400003e);
        value(extract(bytes, CALLER_SYMBOLS, rules, PRIO).result(PRIO), 132);
    }

    /** Root exit pruning must retain differing returned values and real callee scratch effects. */
    @Test
    void rootReturnProjectionPreservesValuesAndCalleeEffects() {
        var x = offset("prio");
        var direct = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                returnsAll(scope("task_prio"), argument(0), subtract(load32(x), u32(100))))));
        var bytes = image(768, 0xb4000062, 0xb9408400, 0x14000002, 0xb9408800,
                0x51019000, RET);
        assertFalse(extract(bytes, SYMBOLS, direct, PRIO).result(PRIO).usable());
        put(bytes, 0x10c, 0xb9408400);
        value(extract(bytes, SYMBOLS, direct, PRIO).result(PRIO), 132);
        var called = new CodeRuleSet(List.of(CodeRules.memberOffset("task_struct", "prio", x,
                returnsAll(scope("caller", "task_prio"), argument(0),
                        subtract(load32(x), u32(100))))));
        bytes = image(768, 0xa9bf7bfd, 0x910003fd, 0x9400001e,
                0xb9408540, 0x51019000, 0xa8c17bfd, RET); // caller reads from callee's x10
        put(bytes, 0x180, 0xb4000062, 0xaa0003ea, 0x14000002, 0xaa0103ea, RET);
        assertFalse(extract(bytes, CALLER_SYMBOLS, called, PRIO).result(PRIO).usable());
        put(bytes, 0x18c, 0xaa0003ea);
        value(extract(bytes, CALLER_SYMBOLS, called, PRIO).result(PRIO), 132);
    }

    /** The same RET site may terminate one state and dispatch another to real machine code. */
    @Test
    void rootReturnProjectionDoesNotNarrowOtherContextsAtTheSamePc() {
        var bytes = image(768, 0xaa1e03e9, 0xb4000062, 0xaa0003ea, 0xd2803009,
                0xd65f0120); // RET x9: original continuation or constant0x180
        put(bytes, 0x180, 0xb9408548, RET);
        value(extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO), 132);
        var strict = extract(bytes, SYMBOLS, firstMemberRead(), PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertFalse(strict.usable());
        assertEquals(1, strict.candidates().size());
        assertEquals(132, strict.candidates().get(0).value().value().toBits());
        assertFalse(strict.candidates().get(0).policySatisfied());
        var proof = observation(strict).semanticProof().orElseThrow();
        assertEquals(1, proof.witnesses().size());
        assertEquals(List.of(UInt64.fromBits(0x180)),
                proof.witnesses().get(0).offsetBindingSites().get(offset("member")));
    }

    @Test
    void rewrittenLinkFollowsDynamicChainWithoutCountingReturnsAsReads() {
        var bytes = image(768, 0xd280301e, NOP, RET); // x30 = 0x180
        put(bytes, 0x180, 0xd2804009, 0xd65f0120); // RET x9 to 0x200
        put(bytes, 0x200, 0xb9408408, RET);
        var result = extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        value(result, 132);
        var proof = observation(result).semanticProof().orElseThrow();
        assertEquals(1, proof.witnesses().size());
        var witness = proof.witnesses().get(0);
        assertEquals(List.of(UInt64.fromBits(0x100), UInt64.fromBits(0x104), UInt64.fromBits(0x108),
                UInt64.fromBits(0x180), UInt64.fromBits(0x184), UInt64.fromBits(0x200)), witness.physicalSites());
        assertEquals(List.of(UInt64.fromBits(0x200)), witness.offsetBindingSites().get(offset("member")));
    }

    @Test
    void ordinaryReturnPrunesUnrelatedSuffixAndInvalidDispatchStaysUnknown() {
        var bytes = image(768, NOP, RET, 0xb9408408, RET);
        var miss = extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        checkLocalMiss(miss, "unchanged x30");
        assertTrue(observation(miss).instructions().isEmpty());
        for (int move : new int[]{0xd2803029, 0xd2806009}) { // unaligned 0x181 or end 0x300
            put(bytes, 0x100, move, 0xd65f0120);
            var result = extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
            assertTrue(result.candidates().isEmpty());
            assertFalse(result.usable());
            assertFalse(result.complete());
            var proof = observation(result).semanticProof().orElseThrow();
            assertEquals(CodeSemanticProof.Status.UNKNOWN, proof.status());
            assertEquals("code.return_continuation_unproven", proof.reason().value());
            assertTrue(proof.witnesses().isEmpty());
        }
    }

    @Test
    void terminalSuffixKeepsRuleVisibleReadsAndExcludedCallInputs() {
        // Both states reach the same physical read; one visit cannot satisfy two-site policy.
        var result = extract(image(512, 0xb4000061, 0x9100c00a, 0x14000002,
                0x9100d00a, 0xb9400148, RET), SYMBOLS, firstMemberRead(), PRIO_TWO_SITES).result(PRIO_TWO_SITES);
        assertTrue(result.complete());
        assertTrue(observation(result).semanticProof().orElseThrow().returnSites().isEmpty());
        assertEquals(FactState.CONFLICT, result.state());
        assertFalse(result.usable());
        assertEquals(Set.of(48L, 52L), result.candidates().stream()
                .map(c -> c.value().value().toBits()).collect(java.util.stream.Collectors.toSet()));

        var escaped = extract(image(768, 0xb4000061, 0x910003e0, 0x14000002,
                0xd2800000, 0x9400003c, RET), SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(escaped.complete());
        var reasons = observation(escaped).semanticProof().orElseThrow().obligations().stream()
                .map(CodeSemanticProof.Obligation::reason).collect(java.util.stream.Collectors.toSet());
        assertTrue(reasons.contains(new StableCode("code.stack_escape_unproven")));
        assertTrue(reasons.contains(new StableCode("code.call_unproven")));
    }



    /** A sibling's many condition combinations must not consume every chance to reach new code. */
    @Test
    void lessReachedWorkFindsDeepEventWithoutClosingUnknownSibling() {
        var bytes = image(4096, 0xb400180f); // CBZ x15,0x400
        int pc = 0x104;
        for (int register = 2; register < 14; register++) {
            put(bytes, pc, 0xb9400020 | ((register - 2) << 10) | register,
                    0x34000040 | register, NOP);
            pc += 12;
        }
        put(bytes, pc, 0x94000000 | ((0x900 - pc) / 4), RET); // unresolved callee keeps sibling open
        for (pc = 0x400; pc < 0x720; pc += 4) put(bytes, pc, NOP);
        put(bytes, 0x720, 0xb9403008, RET);
        var result = extract(bytes, SYMBOLS, firstMemberRead(), PRIO).result(PRIO);
        assertFalse(result.complete());
        assertFalse(result.candidates().isEmpty());
        assertEquals(48, result.candidates().get(0).value().value().toBits());
    }

    /** Checks loops and unknown conditions cannot establish complete return coverage. */
    @Test
    void loopAndUnknownConditionCannotCloseReturnsCoverage() {
        for (int[] words : List.of(new int[] {0x14000000}, new int[] {0xb9408401, 0x17ffffff},
                     new int[] {0x54000040, RET, RET})) {
            var result = run(words);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
    }

    @Test
    void knownScalarBranchCanCloseWithNoMatchingReturn() {
        var result = run(0xb9408401, 0xb4000041, RET, RET);
        assertTrue(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    /** Checks two nested real calls execute through the same rule runtime. */
    @Test
    void twoLevelsOfRealCallsUseSameRuleRuntime() {
        var x = offset("prio");
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "prio",
                        x,
                        returnsAll(
                                scope("caller", "middle", "task_prio"),
                                argument(0),
                                subtract(load32(x), u32(100))));
        var bytes = image(1024, 0xa9bf7bfd, 0x910003fd, 0x9400001e, 0xa8c17bfd, RET);
        put(bytes, 0x180, 0xa9bf7bfd, 0x910003fd, 0x9400001e, 0xa8c17bfd, RET);
        put(bytes, 0x200, 0xb9408400, 0x51019000, RET);
        String symbols =
                "ffff000000000000 T _text\nffff000000000100 T caller\nffff000000000180 T middle\nffff000000000200 T task_prio\n";
        value(extract(bytes, symbols, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO), 132);
        put(bytes, 0x200, 0x94000000); // recursive call is outside the accepted domain
        var bad = extract(bytes, symbols, new CodeRuleSet(List.of(rule)), PRIO).result(PRIO);
        assertFalse(bad.complete());
        assertTrue(bad.candidates().isEmpty());
    }

    /** Checks packed widths, shift guards, and distinct offsets affect semantic matching. */
    @Test
    void packedWidthsShiftGuardsAndDistinctOffsetsAreSemanticConditions() {
        int[] valid = {
            0xd5384108, 0xb40000a8, 0xb9461d09, 0xb9861908, 0xaa098100, RET, 0x928002a0, RET
        };
        for (int[] mutation :
                List.of(
                        new int[] {2, 0xb9461909},
                        new int[] {3, 0xb9461908},
                        new int[] {4, 0xaa097d00},
                        new int[] {6, 0x92800280})) {
            int[] words = valid.clone();
            words[mutation[0]] = mutation[1];
            var result =
                    extract(
                                    image(512, words),
                                    SYMBOLS.replace("task_prio", "bpf_get_current_pid_tgid"),
                                    TaskRules.create(),
                                    PID)
                            .result(PID);
            assertTrue(result.complete(), result.toString());
            assertTrue(result.candidates().isEmpty());
        }
    }

    /** Checks repeated pointer reads cannot be combined to fabricate one packed object. */
    @Test
    void repeatedPointerReadsCannotSupplyOnePackedObject() {
        var pid = offset("pid");
        var tgid = offset("tgid");
        var expression =
                bitOr(signExtend64(load32(pid)), shiftLeft(zeroExtend64(load32(tgid)), 32));
        var rule =
                CodeRules.memberOffset(
                        "task_struct",
                        "pid",
                        pid,
                        allOf(
                                returnsAll(
                                        scope("task_prio"),
                                        pointerLoad(globalAddress("task"), 0),
                                        expression),
                                differentOffsets(pid, tgid)));
        String symbols = SYMBOLS + "ffff000000000300 D task\n";
        value(
                extract(
                                image(
                                        1024,
                                        0x9000000a,
                                        0x910c014a,
                                        0xf9400148,
                                        0xb9461d09,
                                        0xb9861908,
                                        0xaa098100,
                                        RET),
                                symbols,
                                new CodeRuleSet(List.of(rule)),
                                PID)
                        .result(PID),
                0x618);
        var bad =
                extract(
                                image(
                                        1024,
                                        0x9000000a,
                                        0x910c014a,
                                        0xf9400148,
                                        0xb9461d09,
                                        0xf9400148,
                                        0xb9861908,
                                        0xaa098100,
                                        RET),
                                symbols,
                                new CodeRuleSet(List.of(rule)),
                                PID)
                        .result(PID);
        assertTrue(bad.complete());
        assertTrue(bad.candidates().isEmpty());
    }

    /** Checks conflicting function symbols propagate as a conflict. */
    @Test
    void conflictingFunctionSymbolsPropagateConflict() {
        var result =
                extract(
                                image(512, 0xb9408400, 0x51019000, RET),
                                SYMBOLS + "ffff000000000180 T task_prio\n",
                                TaskRules.create(),
                                PRIO)
                        .result(PRIO);
        assertEquals(FactState.CONFLICT, result.state());
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }

    /** Checks a partial stack overwrite cannot restore a saved continuation. */
    @Test
    void partialStackOverwriteCannotRestoreContinuation() {
        var result =
                run(0xa9bf7bfd, 0x910003fd, 0xb9000fff, 0xb9408400, 0x51019000, 0xa8c17bfd, RET);
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
    }
}
