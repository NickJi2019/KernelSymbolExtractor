package io.github.nickji2019.kernelsymbolextractor.android;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class CodeBackendInstrumentedTest {
    private static final class Input implements ArtifactSource {
        final byte[] bytes;
        final AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();
        Input(byte[] bytes) { this.bytes = bytes; }
        @Override public ReadLease openRead() {
            opens.incrementAndGet();
            return new ReadLease() {
                public long size() { return bytes.length; }
                public ByteChunk readFully(long at,int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes,Math.toIntExact(at),length).slice().asReadOnlyBuffer());
                }
                public void close() { closes.incrementAndGet(); }
            };
        }
    }
    private static Input image() {
        var b = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(16,768).putInt(56,0x644d5241);
        int[] prio = {0xb9408400,0x51019000,0xd65f03c0};
        int[] ids = {0xd5384108,0xb40000a8,0xb9461d09,0xb9861908,0xaa098100,0xd65f03c0,0x928002a0,0xd65f03c0};
        for (int i=0;i<prio.length;i++) b.putInt(256+i*4,prio[i]);
        for (int i=0;i<ids.length;i++) b.putInt(384+i*4,ids[i]);
        return new Input(b.array());
    }
    private static Input symbols() {
        return new Input(("ffff000000000000 T _text\nffff000000000100 T task_prio\n" +
                "ffff000000000180 T bpf_get_current_pid_tgid\n").getBytes(StandardCharsets.US_ASCII));
    }
    private static FactQuery.MemberOffset[] queries() {
        return new FactQuery.MemberOffset[]{FactQuery.memberOffset("task_struct","prio",ProviderKind.ARM64_DISASSEMBLY),
                FactQuery.memberOffset("task_struct","pid",ProviderKind.ARM64_DISASSEMBLY),
                FactQuery.memberOffset("task_struct","tgid",ProviderKind.ARM64_DISASSEMBLY)};
    }
    private static void extract() {
        var image = image(); var symbols = symbols(); var queries = queries();
        var report = KernelExtractors.withCodeRules(CodeRules.builtin()).extract(List.of(
                KernelSource.arm64Image(image),KernelSource.systemMap(symbols)),queries);
        long[] offsets = {132,0x618,0x61c};
        for (int i=0;i<queries.length;i++) {
            var result=report.result(queries[i]);
            assertTrue(result.toString(),result.usable()); assertTrue(result.complete());
            assertEquals(1,result.candidates().size());
            assertEquals(offsets[i],result.candidates().get(0).value().value().toBits());
        }
        assertEquals(image.opens.get(),image.closes.get());
        assertEquals(symbols.opens.get(),symbols.closes.get());
    }
    @Test public void threeExistingRulesRepeatThroughProductionLoader() { extract(); extract(); }
    @Test public void independentConcurrentContexts() throws Exception {
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            var tasks=executor.invokeAll(List.<Callable<Void>>of(()->{extract();return null;},()->{extract();return null;}));
            for(var task:tasks) task.get();
        } finally { executor.shutdown(); assertTrue(executor.awaitTermination(10,TimeUnit.SECONDS)); }
    }
    @Test public void defaultConfigurationDoesNotRunCode() {
        var query=queries()[0];
        var result=KernelExtractors.extract(KernelSource.arm64Image(image()),query).result(query);
        assertEquals(FactState.UNSUPPORTED,result.state());
    }
    @Test public void preCancellationRetainsBorrowAndCanBeReused() throws Exception {
        var image=image();
        var prepared=KernelResources.prepare(KernelSource.arm64Image(image));
        assertTrue(prepared.toString(),prepared instanceof PreparationOutcome.Ready);
        try(var owner=((PreparationOutcome.Ready)prepared).resources()) {
            var analyzer=KernelExtractors.withCodeRules(CodeRules.builtin()).analyzer();
            var request=AnalysisRequest.of(queries());
            Thread.currentThread().interrupt();
            try {
                assertTrue(analyzer.analyzePrepared(request,owner.resources()) instanceof ExtractionOutcome.Cancelled<?>);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
            assertEquals(0,image.closes.get());
            assertTrue(analyzer.analyzePrepared(request,owner.resources()) instanceof ExtractionOutcome.Completed<?>);
        }
        assertEquals(image.opens.get(),image.closes.get());
    }
}
