/*
 * Validates generated Sleigh rules against real decoder output and the public rule runtime.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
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
    private static final FactQuery.MemberOffset PID =
            FactQuery.memberOffset("task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY);
    private static final FactQuery.MemberOffset TGID =
            FactQuery.memberOffset("task_struct", "tgid", ProviderKind.ARM64_DISASSEMBLY);
    private static final String SYMBOLS =
            "ffff000000000000 T _text\nffff000000000100 T task_prio\n";
    private static final String PREDICATE_SYMBOLS = SYMBOLS.replace("task_prio", "remove_waiter");
    private static final FactQuery.CodePredicate READ =
            FactQuery.codePredicate("remove_waiter.reads_sp_el0");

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
        assertFalse(report.result(READ).usable());
        var selected = report.output(READ, true);
        assertTrue(selected.outputUsable(), selected.selection().toString());
        assertEquals(OutputSelection.Reason.CONSISTENT_WITH_GAPS, selected.selection().reason());
        assertTrue(selected.selectedCandidate().orElseThrow().value().value());
        assertEquals(2, selected.selection().valueRoutes());
        assertEquals(3, selected.selection().attemptedRoutes());
        put(bytes, 0x180, NOP, RET);
        report = extract(bytes, symbols, rules, READ);
        assertEquals(FactState.CONFLICT, report.result(READ).state());
        assertFalse(report.output(READ, true).outputUsable());
        put(bytes, 0x180, 0xc8027c23, RET);
        report = extract(bytes, symbols, rules, READ);
        assertFalse(report.output(READ, true).outputUsable());
        assertEquals(
                OutputSelection.Reason.BLOCKED, report.output(READ, true).selection().reason());
    }

    /**
     * Checks incomplete disjunctions and dependency conflicts cannot be promoted to a selected
     * output.
     */
    @Test
    void outputSelectionDoesNotPromoteAnIncompleteAnyOrDependencyConflict() {
        byte[] bytes = image(768, 0xd5384108, RET);
        put(bytes, 0x180, 0xd5384108, RET);
        var rules =
                new CodeRuleSet(
                        List.of(
                                CodeRules.codePredicate(READ.key(), read("remove_waiter")),
                                CodeRules.codePredicate(READ.key(), read("second")),
                                CodeRules.codePredicate(
                                        READ.key(), anyOf(read("second"), read("missing")))));
        String symbols = PREDICATE_SYMBOLS + "ffff000000000180 T second\n";
        var report = extract(bytes, symbols, rules, READ);
        assertFalse(report.output(READ, true).outputUsable());
        assertTrue(
                report.output(READ, true).selection().excludedEvidence().stream()
                        .anyMatch(e -> e.reason().value().equals("selection.proof_not_closed")));
        report =
                extract(
                        bytes,
                        symbols + "ffff000000000180 T remove_waiter\n",
                        predicate(read("remove_waiter")),
                        READ);
        assertEquals(FactState.CONFLICT, report.result(READ).state());
        assertFalse(report.output(READ, true).outputUsable());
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
        flag(predicate(0x14000002, 0xd5384108, RET), false); // unreachable read
        flag(predicate(0x14000000), false); // finite stable state cycle, not an empty domain
        flag(predicate(0xd5384108, 0x14000000), true);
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
     * Checks unknown effects, other registers, truncation, and unbounded loops cannot prove
     * absence.
     */
    @Test
    void unknownDifferentRegisterTruncationAndGrowingLoopDoNotProveAbsence() {
        for (int[] code :
                List.of(
                        new int[] {0xc8027c23, RET},
                        new int[] {0xd538d088, RET},
                        new int[] {0xb9408401, 0x17ffffff})) {
            var result = predicate(code);
            assertFalse(result.complete(), result.toString());
            assertTrue(result.candidates().isEmpty());
        }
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

    /** Checks predicate failure removes an earlier event witness from the result. */
    @Test
    void predicateFailureClearsEarlierEventWitness() {
        FaultInjectingSleighFactory.failAtPc = 0x104;
        var result = predicate(0xd5384108, RET);
        assertEquals(FactState.FAILED, result.state());
        assertTrue(result.candidates().isEmpty());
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
                    if (version == 0) input = KernelSource.arm64Image(source(bytes, true));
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
                        input = KernelSource.androidBoot(source(boot.array(), true));
                    }
                    var report =
                            KernelExtractors.withCodeRules(predicate(read("remove_waiter")))
                                    .extract(
                                            List.of(
                                                    input,
                                                    KernelSource.systemMap(
                                                            source(
                                                                    PREDICATE_SYMBOLS.getBytes(
                                                                            StandardCharsets
                                                                                    .US_ASCII),
                                                                    false))),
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
        FaultInjectingSleighFactory.failAtPc = Long.MIN_VALUE;
        FaultInjectingSleighFactory.fault = FaultInjectingSleighFactory.Fault.NONE;
        FaultInjectingSleighFactory.opens.set(0);
        FaultInjectingSleighFactory.closes.set(0);
        FaultInjectingSleighFactory.lifts.set(0);
    }

    /** Verifies integration tests leave no Java decoder owners alive. */
    @AfterEach
    void owners() {
        FaultInjectingSleighFactory.failAtPc = Long.MIN_VALUE;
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
                public ByteChunk readFully(long offset, int length) {
                    if (code && length == 4 && offset >= 256) reads.merge(offset, 1, Integer::sum);
                    return ByteChunk.copyOf(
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
                                KernelSource.arm64Image(source(image, true)),
                                KernelSource.systemMap(
                                        source(
                                                symbols.getBytes(StandardCharsets.US_ASCII),
                                                false))),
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

    /** Asserts that the offset result equals the expected value. */
    private static void value(FactResult<FactValue.OffsetValue> result, long offset) {
        assertTrue(result.usable(), result.toString());
        assertTrue(result.complete());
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
        var result =
                extract(
                                bytes,
                                SYMBOLS + "ffff000000000200 T unknown\n",
                                new CodeRuleSet(List.of(rule)),
                                PRIO)
                        .result(PRIO);
        assertEquals(1, result.candidates().size());
        assertFalse(result.complete());
        assertFalse(result.usable());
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

    /**
     * Checks a decoder failure clears an earlier witness and prevents later budget branches from
     * being evaluated.
     */
    @Test
    void nativeFailureClearsEarlierWitnessAndStopsBeforeLaterBudgetBranch() {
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
                                returnsAll(scope("failed"), argument(0), expression),
                                returnsAll(scope("loop"), argument(0), expression)));
        var bytes = image(1024, 0xb9408400, 0x51019000);
        put(bytes, 0x200, NOP);
        put(bytes, 0x300, 0xb9408401, 0x17ffffff);
        FaultInjectingSleighFactory.failAtPc = 0x200;
        var result =
                extract(
                                bytes,
                                SYMBOLS + "ffff000000000200 T failed\nffff000000000300 T loop\n",
                                new CodeRuleSet(List.of(rule)),
                                PRIO)
                        .result(PRIO);
        assertEquals(FactState.FAILED, result.state());
        assertTrue(result.candidates().isEmpty());
        assertFalse(result.complete());
        assertEquals(
                "code.decoder_translate_failed",
                observation(result).semanticProof().orElseThrow().reason().value());
        assertEquals(3, FaultInjectingSleighFactory.lifts.get());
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

    /** Checks loops and unknown conditions cannot establish complete return coverage. */
    @Test
    void loopAndUnknownConditionCannotCloseReturnsCoverage() {
        for (int[] words :
                List.of(
                        new int[] {0x14000000},
                        new int[] {0xb9408401, 0x17ffffff},
                        new int[] {0xb9408401, 0xb4000041, RET, RET})) {
            var result = run(words);
            assertFalse(result.complete());
            assertTrue(result.candidates().isEmpty());
        }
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
