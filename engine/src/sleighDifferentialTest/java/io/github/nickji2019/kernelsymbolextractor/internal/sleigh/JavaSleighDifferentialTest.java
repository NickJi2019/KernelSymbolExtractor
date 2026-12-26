package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class JavaSleighDifferentialTest {
    private static final int[][] WORDS={{0xb9408400,0x51019000,0xd65f03c0},
        {0xd5384108,0xb40000a8,0xb9461d09,0xb9861908,0xaa098100,0xd65f03c0,0x928002a0,0xd65f03c0}};
    @AfterEach void owners() {
        Thread.interrupted(); ComparisonFactory.selected=new SleighDecoderFactory();
        assertEquals(0,NativeBindings.liveNative());
    }
    @BeforeEach void nativeAvailable() { assertNull(SleighLibrary.ensureLoaded()); }
    private static Aarch64Decoder open(Aarch64Decoder.Factory factory) {
        return assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,factory.open()).decoder();
    }
    @Test void existingWindowsHaveIdenticalDetachedSemantics() {
        var nativeDecoder=open(new JniSleighDecoderFactory()); var javaDecoder=open(new SleighDecoderFactory());
        int compared=0;
        try {
            for(int v=0;v<WORDS.length;v++) for(int i=0;i<WORDS[v].length;i++) {
                List<Integer> window=new ArrayList<>(Collections.nCopies(4,0));
                for(int j=0;j<4 && i+j<WORDS[v].length;j++) window.set(j,WORDS[v][i+j]);
                long pc=0x100+v*0x80+i*4;
                var expected=nativeDecoder.liftWindow(window,pc);
                assertInstanceOf(Aarch64Decoder.LiftResult.Lifted.class,expected);
                assertEquals(expected,javaDecoder.liftWindow(window,pc),"pc="+pc);
                assertEquals(expected,javaDecoder.liftWindow(window,pc),"repeat pc="+pc);
                compared++;
            }
            assertEquals(11,compared);
            for(int word:List.of(0xc8027c23,0)) {
                long pc=word==0?0x400:0x300;
                assertEquals(nativeDecoder.liftWindow(List.of(word,0,0,0),pc),javaDecoder.liftWindow(List.of(word,0,0,0),pc));
            }
        } finally { assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class,nativeDecoder.close());assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class,javaDecoder.close()); }
    }
    @Test void inputPoisonAndLedgerBudgetMatchNative() {
        var nativeDecoder=open(new JniSleighDecoderFactory());var javaDecoder=open(new SleighDecoderFactory());
        try {
            assertEquals(nativeDecoder.liftWindow(null,0),javaDecoder.liftWindow(null,0));
            for(int i=0;i<1024;i++) {
                var words=List.of(0xd65f03c0,0,0,0);
                assertEquals(nativeDecoder.liftWindow(words,0x100+i*4L),javaDecoder.liftWindow(words,0x100+i*4L));
            }
            var exhausted=new Aarch64Decoder.LiftResult.Unknown(Aarch64Decoder.SemanticUnknown.BUDGET_EXHAUSTED);
            assertEquals(exhausted,javaDecoder.liftWindow(List.of(0xd65f03c0,0,0,0),0x5000));
            assertEquals(exhausted,nativeDecoder.liftWindow(List.of(0xd65f03c0,0,0,0),0x5000));
            assertEquals(nativeDecoder.liftWindow(List.of(0,0,0,0),0x100),javaDecoder.liftWindow(List.of(0,0,0,0),0x100));
            assertEquals(nativeDecoder.liftWindow(List.of(0xd65f03c0,0,0,0),0x104),javaDecoder.liftWindow(List.of(0xd65f03c0,0,0,0),0x104));
        } finally { nativeDecoder.close();javaDecoder.close(); }
    }
    @Test void openIdentityReadFailureAndCancellationStayDistinct() throws Exception {
        for(byte[] invalid:List.of(new byte[0],new byte[]{1,2,3}))
            assertEquals(new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.VERSION_MISMATCH),new SleighDecoderFactory(()->invalid).open());
        assertEquals(new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.OPEN_FAILED),
            new SleighDecoderFactory(()->{throw new IOException("fixture");}).open());
        var fatal=new InternalError("fixture");
        assertSame(fatal,assertThrows(InternalError.class,()->new SleighDecoderFactory(()->{throw fatal;}).open()));
        Thread.currentThread().interrupt();
        assertThrows(OperationStop.class,()->new SleighDecoderFactory().open());
        assertTrue(Thread.interrupted());
        var decoder=open(new SleighDecoderFactory());
        try {
            Thread.currentThread().interrupt();
            assertThrows(OperationStop.class,()->decoder.liftWindow(List.of(0xd65f03c0,0,0,0),0x100));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { decoder.close();assertTrue(Thread.interrupted()); }
    }
    private static ArtifactSource source(byte[] bytes) {
        return ()->new ArtifactSource.ReadLease() {
            public long size(){return bytes.length;}
            public ByteChunk readFully(long at,int size){return ByteChunk.copyOf(ByteBuffer.wrap(bytes,(int)at,size).slice().asReadOnlyBuffer());}
            public void close(){}
        };
    }
    private static List<KernelSource> sources(int variant) {
        var image=ByteBuffer.allocate(variant==3?268:768).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16,image.capacity()).putInt(56,0x644d5241);
        for(int v=0;v<WORDS.length;v++) for(int i=0;i<WORDS[v].length;i++) {
            int pc=0x100+v*0x80+i*4;
            if(pc+4>image.capacity()) continue;
            int word=WORDS[v][i];
            if(v==0 && i==1 && variant==1) word=0x51018c00;
            if(v==0 && i==1 && variant==2) word=0xc8027c23;
            image.putInt(pc,word);
        }
        String symbols="ffff000000000000 T _text\nffff000000000100 T task_prio\nffff000000000180 T bpf_get_current_pid_tgid\nffff000000000180 T remove_waiter\n";
        return List.of(KernelSource.arm64Image(source(image.array())),KernelSource.systemMap(source(symbols.getBytes(StandardCharsets.US_ASCII))));
    }
    private static CombinedFactReport report(Aarch64Decoder.Factory factory,List<KernelSource> sources) {
        ComparisonFactory.selected=factory;
        var queries=new ArrayList<FactQuery<?>>();
        for(var name:List.of("prio","pid","tgid")) queries.add(FactQuery.memberOffset("task_struct",name,ProviderKind.ARM64_DISASSEMBLY));
        var read=FactQuery.codePredicate("remove_waiter.reads_sp_el0");
        var absent=FactQuery.codePredicate("task_prio.reads_sp_el0");
        queries.add(read);queries.add(absent);
        return KernelExtractors.withCodeRules(CodeRules.builtin(),
                CodeRules.codePredicate(read.key(),exists(scope("remove_waiter"),systemRegisterRead(CodeRoot.SystemRegister.SP_EL0))),
                CodeRules.codePredicate(absent.key(),exists(scope("task_prio"),systemRegisterRead(CodeRoot.SystemRegister.SP_EL0))))
                .extract(sources,queries.toArray(FactQuery<?>[]::new));
    }
    @Test void completeReportsMatchForValuesMissesAndIncompleteCoverage() {
        for(int variant=0;variant<4;variant++) {
            // Reopen the same caller-owned source identities, preserving provenance equality.
            var inputs=sources(variant);
            var expected=report(new JniSleighDecoderFactory(),inputs);
            var actual=report(new SleighDecoderFactory(),inputs);
            assertEquals(expected.request(),actual.request());assertEquals(expected.producer(),actual.producer());
            assertEquals(expected.attempts(),actual.attempts());assertEquals(expected.sources(),actual.sources());
            for(var query:expected.request().queries()) assertEquals(expected.result(query),actual.result(query),"variant="+variant+", query="+query);
        }
    }
}
