/*
 * Tests packaged Sleigh services, rules, runtime contents, and concurrent contexts.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.TestSources;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import static io.github.nickji2019.kernelsymbolextractor.testing.CodeSources.bytes;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.Aarch64Decoder;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** This class is executed only with the production JAR, without main/classes or main/resources. */
class PackagedSleighTest {
    /** Extracts three Sleigh rules for package-level assertions. */
    static void extractThree() {
        var image = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 768).putInt(56, 0x644d5241);
        int[] prio = {0xb9408400, 0x51019000, 0xd65f03c0};
        int[] ids = {
            0xd5384108,
            0xb40000a8,
            0xb9461d09,
            0xb9861908,
            0xaa098100,
            0xd65f03c0,
            0x928002a0,
            0xd65f03c0
        };
        for (int i = 0; i < prio.length; i++) image.putInt(256 + i * 4, prio[i]);
        for (int i = 0; i < ids.length; i++) image.putInt(384 + i * 4, ids[i]);
        var symbols =
                ("ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                                + "ffff000000000180 T bpf_get_current_pid_tgid\nffff000000000180 T remove_waiter\n")
                        .getBytes(StandardCharsets.US_ASCII);
        var queries =
                List.of(
                        FactQuery.memberOffset(
                                "task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY),
                        FactQuery.memberOffset(
                                "task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY),
                        FactQuery.memberOffset(
                                "task_struct", "tgid", ProviderKind.ARM64_DISASSEMBLY));
        var read = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
        var absent = FactQuery.codePredicate("task_prio.reads_sp_el0");
        var report =
                KernelExtractors.withCodeRules(
                                TaskRules.create(),
                                CodeRules.codePredicate(
                                        read.key(),
                                        exists(
                                                scope("remove_waiter"),
                                                systemRegisterRead(
                                                        CodeRoot.SystemRegister.SP_EL0))),
                                CodeRules.codePredicate(
                                        absent.key(),
                                        exists(
                                                scope("task_prio"),
                                                systemRegisterRead(
                                                        CodeRoot.SystemRegister.SP_EL0))))
                        .extract(
                                List.of(
                                        TestSources.arm64Image(bytes(image.array())),
                                        TestSources.systemMap(bytes(symbols))),
                                queries.get(0),
                                queries.get(1),
                                queries.get(2),
                                read,
                                absent);
        assertTrue(report.result(read).usable());
        assertTrue(report.result(read).candidates().get(0).value().value());
        assertTrue(report.result(absent).usable());
        assertFalse(report.result(absent).candidates().get(0).value().value());
        long[] expected = {132, 0x618, 0x61c};
        for (int i = 0; i < queries.size(); i++) {
            var result = report.result(queries.get(i));
            assertTrue(result.complete(), result.toString());
            assertEquals(1, result.candidates().size());
            assertEquals(expected[i], result.candidates().get(0).value().value().toBits());
        }
    }

    /** Verifies packaged service discovery and extraction of three rules. */
    @Test
    void packagedServiceAndThreeRules() {
        assertTrue(
                KernelExtractors.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .getPath()
                        .endsWith(".jar"));
        var factories = ServiceLoader.load(Aarch64Decoder.Factory.class).stream().toList();
        assertEquals(1, factories.size());
        assertEquals(
                "io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.SleighDecoderFactory",
                factories.get(0).type().getName());
        extractThree();
        extractThree();
    }

    /** Verifies the runtime is embedded and native or unrelocated classes are absent. */
    @Test
    void runtimeIsEmbeddedAndNativeAndUnrelocatedClassesAreAbsent() throws Exception {
        var artifact = KernelExtractors.class.getProtectionDomain().getCodeSource().getLocation();
        assertEquals(
                artifact,
                Class.forName(
                                "io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.RawSleighRuntime")
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation());
        for (String absent :
                List.of(
                        "io.github.nickji2019.kernelsymbolextractor.internal.sleigh.NativeBindings",
                        "ghidra.app.plugin.processors.sleigh.SleighLanguage",
                        "com.google.common.collect.ImmutableList"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(absent));
        try (var zip = new java.util.zip.ZipFile(new java.io.File(artifact.toURI()))) {
            assertTrue(
                    zip.stream()
                            .noneMatch(
                                    e ->
                                            e.getName().endsWith(".so")
                                                    || e.getName().endsWith(".dylib")
                                                    || e.getName().endsWith(".dll")));
            assertNotNull(
                    zip.getEntry("META-INF/kernel-symbol-extractor/sleigh/legal/ghidra/LICENSE"));
            assertNotNull(
                    zip.getEntry("META-INF/kernel-symbol-extractor/sleigh/legal/ghidra/NOTICE"));
        }
    }

    /** Verifies independent Sleigh contexts can execute concurrently. */
    @Test
    void independentConcurrentContexts() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var tasks =
                    executor.invokeAll(
                            List.<Callable<Void>>of(
                                    () -> {
                                        extractThree();
                                        return null;
                                    },
                                    () -> {
                                        extractThree();
                                        return null;
                                    }));
            for (var task : tasks) task.get();
        } finally {
            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }
}
