package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** This class is executed only with the production JAR, without main/classes or main/resources. */
class PackagedSleighTest {
    static void extractThree() {
        var image = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16,768).putInt(56,0x644d5241);
        int[] prio = {0xb9408400,0x51019000,0xd65f03c0};
        int[] ids = {0xd5384108,0xb40000a8,0xb9461d09,0xb9861908,0xaa098100,0xd65f03c0,0x928002a0,0xd65f03c0};
        for (int i=0;i<prio.length;i++) image.putInt(256+i*4,prio[i]);
        for (int i=0;i<ids.length;i++) image.putInt(384+i*4,ids[i]);
        var symbols = ("ffff000000000000 T _text\nffff000000000100 T task_prio\n" +
                "ffff000000000180 T bpf_get_current_pid_tgid\n").getBytes(StandardCharsets.US_ASCII);
        var queries = List.of(FactQuery.memberOffset("task_struct","prio",ProviderKind.ARM64_DISASSEMBLY),
                FactQuery.memberOffset("task_struct","pid",ProviderKind.ARM64_DISASSEMBLY),
                FactQuery.memberOffset("task_struct","tgid",ProviderKind.ARM64_DISASSEMBLY));
        var report = KernelExtractors.withCodeRules(CodeRules.builtin()).extract(List.of(
                KernelSource.arm64Image(CodeProviderContractTest.bytes(image.array())),
                KernelSource.systemMap(CodeProviderContractTest.bytes(symbols))), queries.toArray(FactQuery[]::new));
        long[] expected = {132,0x618,0x61c};
        for (int i=0;i<queries.size();i++) {
            var result = report.result(queries.get(i));
            assertTrue(result.complete(), result.toString());
            assertEquals(1,result.candidates().size());
            assertEquals(expected[i],result.candidates().get(0).value().value().toBits());
        }
    }
    @Test void packagedServiceAndThreeRules() {
        assertTrue(KernelExtractors.class.getProtectionDomain().getCodeSource().getLocation().getPath().endsWith(".jar"));
        var factories = ServiceLoader.load(Aarch64Decoder.Factory.class).stream().toList();
        assertEquals(1,factories.size());
        assertEquals("io.github.nickji2019.kernelsymbolextractor.internal.sleigh.SleighDecoderFactory",factories.get(0).type().getName());
        extractThree(); extractThree();
    }
    @Test void independentConcurrentContexts() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var tasks = executor.invokeAll(List.<Callable<Void>>of(() -> { extractThree(); return null; }, () -> { extractThree(); return null; }));
            for (var task:tasks) task.get();
        } finally { executor.shutdown(); assertTrue(executor.awaitTermination(10,TimeUnit.SECONDS)); }
    }
}
