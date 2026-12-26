package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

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

class SleighRulesIntegrationTest {
    private static final int RET=0xd65f03c0, NOP=0xd503201f;
    private static final FactQuery.MemberOffset PRIO=FactQuery.memberOffset("task_struct","prio",ProviderKind.ARM64_DISASSEMBLY);
    private static final FactQuery.MemberOffset PID=FactQuery.memberOffset("task_struct","pid",ProviderKind.ARM64_DISASSEMBLY);
    private static final FactQuery.MemberOffset TGID=FactQuery.memberOffset("task_struct","tgid",ProviderKind.ARM64_DISASSEMBLY);
    private static final String SYMBOLS="ffff000000000000 T _text\nffff000000000100 T task_prio\n";
    private final AtomicInteger opens=new AtomicInteger(),closes=new AtomicInteger();
    private final Map<Long,Integer> reads=new HashMap<>();
    private boolean closedBeforeNative;
    @BeforeEach void reset() {
        FaultInjectingSleighFactory.failAtPc=Long.MIN_VALUE;
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.NONE;
        FaultInjectingSleighFactory.opens.set(0);FaultInjectingSleighFactory.closes.set(0);FaultInjectingSleighFactory.lifts.set(0);
    }
    @AfterEach void owners() {
        FaultInjectingSleighFactory.failAtPc=Long.MIN_VALUE;
        Thread.interrupted();FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.NONE;
        assertEquals(opens.get(),closes.get());assertFalse(closedBeforeNative);
        assertEquals(0,FaultInjectingSleighFactory.liveNative());
        assertEquals(FaultInjectingSleighFactory.opens.get(),FaultInjectingSleighFactory.closes.get());
    }
    private ArtifactSource source(byte[] bytes,boolean code) {
        return ()->{ opens.incrementAndGet();return new ArtifactSource.ReadLease() {
            public long size() { return bytes.length; }
            public ByteChunk readFully(long offset,int length) {
                if(code && length==4 && offset>=256) reads.merge(offset,1,Integer::sum);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes,Math.toIntExact(offset),length).slice().asReadOnlyBuffer());
            }
            public void close() { closedBeforeNative|=FaultInjectingSleighFactory.liveNative()!=0;closes.incrementAndGet(); }
        };};
    }
    private static byte[] image(int size,int... words) {
        var b=ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(16,size).putInt(56,0x644d5241);
        for(int i=0;i<words.length;i++) b.putInt(256+4*i,words[i]);return b.array();
    }
    private static void put(byte[] image,int pc,int...words) {
        var b=ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        for(int word:words) { b.putInt(pc,word);pc+=4; }
    }
    private CombinedFactReport extract(byte[] image,String symbols,CodeRuleSet rules,FactQuery<?>...queries) {
        return KernelExtractors.withCodeRules(rules).extract(List.of(KernelSource.arm64Image(source(image,true)),
                KernelSource.systemMap(source(symbols.getBytes(StandardCharsets.US_ASCII),false))),queries);
    }
    private FactResult<FactValue.OffsetValue> run(int...words) {
        return extract(image(512,words),SYMBOLS,CodeRules.builtin(),PRIO).result(PRIO);
    }
    private static CodeRuleObservation observation(FactResult<?> result) {
        return result.attempts().stream().filter(FactAttempt.FromSource.class::isInstance)
                .map(FactAttempt.FromSource.class::cast).flatMap(a->a.codeRule().stream()).findFirst().orElseThrow();
    }
    private static void value(FactResult<FactValue.OffsetValue> result,long offset) {
        assertTrue(result.usable(),result.toString());assertTrue(result.complete());
        assertEquals(offset,result.candidates().get(0).value().value().toBits());
        var obs=observation(result);assertEquals(CodeSemanticProof.Status.SATISFIED,obs.semanticProof().orElseThrow().status());
        assertTrue(obs.instructions().stream().allMatch(obs.mapping().orElseThrow()::maps));
        var evidence=(CandidateEvidence)result.candidates().get(0).evidence().get(0);
        assertFalse(evidence.codeSelection().orElseThrow().witnessIndexes().isEmpty());
    }
    @Test void originalFivePrioVectorsUsePublicConfiguredEntry() {
        value(run(0xb9408408,0x51019100,RET),132);
        value(run(0xb9408808,0x51019100,RET),136);
        value(run(0xb940840d,NOP,0x510191a0,NOP,RET),132);
        assertTrue(run(0xb9408408,0x51019120,RET).candidates().isEmpty());
        assertTrue(run(0xb9408428,0x51019100,RET).candidates().isEmpty());
    }
    @Test void packedPidTgidShareReadsAndLiftButKeepOutputSelections() {
        var report=extract(image(512,0xd5384108,0xb40000a8,0xb9461d09,0xb9861908,0xaa098100,RET,0x928002a0,RET),
                SYMBOLS.replace("task_prio","bpf_get_current_pid_tgid"),CodeRules.builtin(),PID,TGID);
        value(report.result(PID),0x618);value(report.result(TGID),0x61c);
        assertEquals(1,FaultInjectingSleighFactory.opens.get());assertEquals(8,FaultInjectingSleighFactory.lifts.get());
        assertTrue(reads.values().stream().allMatch(count->count==1),reads.toString());
    }
    @Test void packedMarkerVariantRemainsTheExistingRule() {
        var report=extract(image(512,0xd503245f,0xd5384108,0xb40000e8,0xd503233f,0xb945cd09,0xb985c908,
                0xd50323bf,0xaa098100,RET,0x928002a0,RET),SYMBOLS.replace("task_prio","bpf_get_current_pid_tgid"),CodeRules.builtin(),PID,TGID);
        value(report.result(PID),0x5c8);value(report.result(TGID),0x5cc);
    }
    @Test void wrongBiasAndConstantReturnAreClosedMisses() {
        for(int[] words:List.of(new int[]{0xb9408400,0x51018c00,RET},new int[]{0x52800000,RET})) {
            var result=run(words);assertTrue(result.complete(),result.toString());assertTrue(result.candidates().isEmpty());
        }
    }
    @Test void unknownEffectAndMissingWindowRemainIncomplete() {
        var unknown=run(0xb9408400,0xc8027c23,0x51019000,RET);
        assertFalse(unknown.complete());assertTrue(unknown.candidates().isEmpty());
        var eof=extract(image(268,0xb9408400,0x51019000,RET),SYMBOLS,CodeRules.builtin(),PRIO).result(PRIO);
        assertFalse(eof.complete());assertTrue(eof.candidates().isEmpty());
    }
    @Test void missingFunctionIsAClosedMiss() {
        var result=extract(image(512,RET),SYMBOLS.replace("task_prio","other"),CodeRules.builtin(),PRIO).result(PRIO);
        assertTrue(result.complete(),result.toString());assertTrue(result.candidates().isEmpty());assertEquals(0,FaultInjectingSleighFactory.opens.get());
    }
    @Test void localPrefixDoesNotRequireReturn() {
        var x=offset("prio");var rule=CodeRules.memberOffset("task_struct","prio",x,
                valueAt(scope("task_prio"),argument(0),RulePattern.UseKind.SUBTRACT_RESULT,subtract(load32(x),u32(100))));
        value(extract(image(512,0xb9408400,0x51019000,0xc8027c23),SYMBOLS,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO),132);
    }
    private static CodeRuleSet callers() {
        var x=offset("prio");var expression=subtract(load32(x),u32(100));
        return new CodeRuleSet(List.of(
                CodeRules.memberOffset("task_struct","prio",x,returnsAll(scope("task_prio"),argument(0),expression)),
                CodeRules.memberOffset("task_struct","prio",x,callArgument(scope("caller","task_prio"),argument(0),"sink",0,expression)),
                CodeRules.memberOffset("task_struct","prio",x,valueAt(scope("inline"),argument(1),RulePattern.UseKind.SUBTRACT_RESULT,expression))));
    }
    private static final String CALLER_SYMBOLS="ffff000000000000 T _text\nffff000000000100 T caller\nffff000000000180 T task_prio\nffff000000000200 T sink\nffff000000000240 T inline\n";
    private static byte[] callerImage(int inlineWord) {
        var bytes=image(768,0xa9bf7bfd,0x910003fd,0x9400001e,0x9400003d);
        put(bytes,0x180,0xb9408400,0x51019000,RET);put(bytes,0x240,inlineWord,0x51019000);return bytes;
    }
    @Test void sameHelperDoesNotVoteTwiceButIndependentInlineDoes() {
        var q=FactQuery.memberOffset("task_struct","prio",new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS,2));
        var rules=callers();var bytes=callerImage(0xb9408420);
        var duplicate=extract(bytes,CALLER_SYMBOLS,new CodeRuleSet(rules.rules().subList(0,2)),q).result(q);
        assertTrue(duplicate.complete(),duplicate.toString());assertEquals(1,duplicate.candidates().size());assertFalse(duplicate.usable());
        var report=extract(bytes,CALLER_SYMBOLS,rules,q);value(report.result(q),132);
        var merged=CombinedFactReport.merge(report.request(),report.producer(),List.of(report,report));
        value(merged.result(q),132);assertEquals(report.result(q).candidates().get(0).evidenceLevel(),merged.result(q).candidates().get(0).evidenceLevel());
    }
    @Test void independentDifferentOffsetIsConflict() {
        var result=extract(callerImage(0xb9408820),CALLER_SYMBOLS,callers(),PRIO).result(PRIO);
        assertEquals(FactState.CONFLICT,result.state());assertEquals(2,result.candidates().size());assertFalse(result.usable());
    }
    @Test void anyPreservesWitnessWithoutHidingUnknownBranch() {
        var x=offset("prio");var expression=subtract(load32(x),u32(100));
        var rule=CodeRules.memberOffset("task_struct","prio",x,anyOf(
                valueAt(scope("task_prio"),argument(0),RulePattern.UseKind.SUBTRACT_RESULT,expression),
                returnsAll(scope("unknown"),argument(0),expression)));
        var bytes=image(768,0xb9408400,0x51019000);put(bytes,0x200,0xc8027c23);
        var result=extract(bytes,SYMBOLS+"ffff000000000200 T unknown\n",new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertEquals(1,result.candidates().size());assertFalse(result.complete());assertFalse(result.usable());
    }
    @Test void calleeReturnRequiresSavedContinuationAndStack() {
        var x=offset("prio");var rule=CodeRules.memberOffset("task_struct","prio",x,
                returnsAll(scope("caller","task_prio"),argument(0),subtract(load32(x),u32(100))));
        var bytes=callerImage(0xb9408420);put(bytes,0x10c,0xa8c17bfd,RET);
        value(extract(bytes,CALLER_SYMBOLS,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO),132);
        put(bytes,0x10c,RET);
        var bad=extract(bytes,CALLER_SYMBOLS,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertFalse(bad.complete());assertTrue(bad.candidates().isEmpty());
    }
    @Test void globalAndPointerRootsUseSamePrioExpression() {
        var x=offset("prio");var expression=subtract(load32(x),u32(100));
        var direct=CodeRules.memberOffset("task_struct","prio",x,returnsAll(scope("task_prio"),globalAddress("task"),expression));
        String symbols=SYMBOLS+"ffff000000000300 D task\n";
        value(extract(image(1024,0x90000008,0x910c0108,0xb9408500,0x51019000,RET),symbols,new CodeRuleSet(List.of(direct)),PRIO).result(PRIO),132);
        var pointer=CodeRules.memberOffset("task_struct","prio",x,returnsAll(scope("task_prio"),pointerLoad(globalAddress("task"),0),expression));
        value(extract(image(1024,0x90000008,0x910c0108,0xf9400108,0xb9408500,0x51019000,RET),symbols,new CodeRuleSet(List.of(pointer)),PRIO).result(PRIO),132);
    }
    @Test void nativeOpenAndTranslateFailuresAreFailedFacts() {
        for(var fault:List.of(FaultInjectingSleighFactory.Fault.OPEN,FaultInjectingSleighFactory.Fault.TRANSLATE)) {
            FaultInjectingSleighFactory.fault=fault;var result=run(0xb9408400,0x51019000,RET);
            assertEquals(FactState.FAILED,result.state());assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
        }
    }
    @Test void cancellationAndCleanupReachPublicTerminalWithoutLeaking() {
        Thread.currentThread().interrupt();assertThrows(KernelExtractionCancelledException.class,()->run(0xb9408400,0x51019000,RET));
        assertTrue(Thread.interrupted());assertEquals(0,opens.get());
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.INTERRUPT;
        assertThrows(KernelExtractionCancelledException.class,()->run(0xb9408400,0x51019000,RET));assertTrue(Thread.interrupted());
        FaultInjectingSleighFactory.fault=FaultInjectingSleighFactory.Fault.CLOSE;
        var failure=assertThrows(KernelExtractionException.class,()->run(0xb9408400,0x51019000,RET));
        assertEquals(KernelExtractionPhase.CLEANUP,failure.phase());
    }
    @Test void nativeFailureClearsEarlierWitnessAndStopsBeforeLaterBudgetBranch() {
        var x=offset("prio");var expression=subtract(load32(x),u32(100));
        var rule=CodeRules.memberOffset("task_struct","prio",x,anyOf(
                valueAt(scope("task_prio"),argument(0),RulePattern.UseKind.SUBTRACT_RESULT,expression),
                returnsAll(scope("failed"),argument(0),expression),
                returnsAll(scope("loop"),argument(0),expression)));
        var bytes=image(1024,0xb9408400,0x51019000);put(bytes,0x200,NOP);put(bytes,0x300,0xb9408401,0x17ffffff);
        FaultInjectingSleighFactory.failAtPc=0x200;
        var result=extract(bytes,SYMBOLS+"ffff000000000200 T failed\nffff000000000300 T loop\n",new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertEquals(FactState.FAILED,result.state());assertTrue(result.candidates().isEmpty());assertFalse(result.complete());
        assertEquals("code.decoder_translate_failed",observation(result).semanticProof().orElseThrow().reason().value());
        assertEquals(3,FaultInjectingSleighFactory.lifts.get());
    }
    @Test void stackMustBeAllocatedPrivateAndWideEnough() {
        // STR x30 at an unallocated SP; then a write crossing the upper frame boundary.
        for(int[] prefix:List.of(new int[]{0xf90003fe},new int[]{0xd10043ff,0xf800c3fe})) {
            int[] code=Arrays.copyOf(prefix,prefix.length+3);
            code[prefix.length]=0xb9408400;code[prefix.length+1]=0x51019000;code[prefix.length+2]=RET;
            var result=run(code);assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
        }
        var x=offset("prio");var rule=CodeRules.memberOffset("task_struct","prio",x,
                returnsAll(scope("caller","task_prio"),argument(0),subtract(load32(x),u32(100))));
        var bytes=callerImage(0xb9408420);put(bytes,0x10c,0xa8c17bfd,RET);
        put(bytes,0x180,0xf94003e1,0xb9408400,0x51019000,RET); // callee reads parent frame
        var result=extract(bytes,CALLER_SYMBOLS,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
        put(bytes,0x100,0x910003e1,0x9400001f); // SP escapes in x1 at a call
        result=extract(bytes,CALLER_SYMBOLS,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
    }
    @Test void loopAndUnknownConditionCannotCloseReturnsCoverage() {
        for(int[] words:List.of(new int[]{0x14000000},new int[]{0xb9408401,0x17ffffff},new int[]{0xb9408401,0xb4000041,RET,RET})) {
            var result=run(words);assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
        }
    }
    @Test void twoLevelsOfRealCallsUseSameRuleRuntime() {
        var x=offset("prio");var rule=CodeRules.memberOffset("task_struct","prio",x,
                returnsAll(scope("caller","middle","task_prio"),argument(0),subtract(load32(x),u32(100))));
        var bytes=image(1024,0xa9bf7bfd,0x910003fd,0x9400001e,0xa8c17bfd,RET);
        put(bytes,0x180,0xa9bf7bfd,0x910003fd,0x9400001e,0xa8c17bfd,RET);
        put(bytes,0x200,0xb9408400,0x51019000,RET);
        String symbols="ffff000000000000 T _text\nffff000000000100 T caller\nffff000000000180 T middle\nffff000000000200 T task_prio\n";
        value(extract(bytes,symbols,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO),132);
        put(bytes,0x200,0x94000000); // recursive call is outside the accepted domain
        var bad=extract(bytes,symbols,new CodeRuleSet(List.of(rule)),PRIO).result(PRIO);
        assertFalse(bad.complete());assertTrue(bad.candidates().isEmpty());
    }
    @Test void packedWidthsShiftGuardsAndDistinctOffsetsAreSemanticConditions() {
        int[] valid={0xd5384108,0xb40000a8,0xb9461d09,0xb9861908,0xaa098100,RET,0x928002a0,RET};
        for(int[] mutation:List.of(new int[]{2,0xb9461909},new int[]{3,0xb9461908},new int[]{4,0xaa097d00},new int[]{6,0x92800280})) {
            int[] words=valid.clone();words[mutation[0]]=mutation[1];
            var result=extract(image(512,words),SYMBOLS.replace("task_prio","bpf_get_current_pid_tgid"),CodeRules.builtin(),PID).result(PID);
            assertTrue(result.complete(),result.toString());assertTrue(result.candidates().isEmpty());
        }
    }
    @Test void repeatedPointerReadsCannotSupplyOnePackedObject() {
        var pid=offset("pid");var tgid=offset("tgid");
        var expression=bitOr(signExtend64(load32(pid)),shiftLeft(zeroExtend64(load32(tgid)),32));
        var rule=CodeRules.memberOffset("task_struct","pid",pid,allOf(returnsAll(scope("task_prio"),pointerLoad(globalAddress("task"),0),expression),differentOffsets(pid,tgid)));
        String symbols=SYMBOLS+"ffff000000000300 D task\n";
        value(extract(image(1024,0x9000000a,0x910c014a,0xf9400148,0xb9461d09,0xb9861908,0xaa098100,RET),symbols,new CodeRuleSet(List.of(rule)),PID).result(PID),0x618);
        var bad=extract(image(1024,0x9000000a,0x910c014a,0xf9400148,0xb9461d09,0xf9400148,0xb9861908,0xaa098100,RET),symbols,new CodeRuleSet(List.of(rule)),PID).result(PID);
        assertTrue(bad.complete());assertTrue(bad.candidates().isEmpty());
    }
    @Test void conflictingFunctionSymbolsPropagateConflict() {
        var result=extract(image(512,0xb9408400,0x51019000,RET),SYMBOLS+"ffff000000000180 T task_prio\n",CodeRules.builtin(),PRIO).result(PRIO);
        assertEquals(FactState.CONFLICT,result.state());assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
    }
    @Test void partialStackOverwriteCannotRestoreContinuation() {
        var result=run(0xa9bf7bfd,0x910003fd,0xb9000fff,0xb9408400,0x51019000,0xa8c17bfd,RET);
        assertFalse(result.complete());assertTrue(result.candidates().isEmpty());
    }
}
