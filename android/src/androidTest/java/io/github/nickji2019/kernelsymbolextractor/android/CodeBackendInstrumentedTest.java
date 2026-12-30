/*
 * Android instrumentation coverage for production provider loading, prepared memory resources,
 * and raw BTF scans on device.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Runs backend extraction checks with AndroidJUnitRunner so provider and runtime behavior is
 * exercised on Android.
 */
@RunWith(AndroidJUnit4.class)
public final class CodeBackendInstrumentedTest {
    /**
     * An in-memory artifact source used to supply fixture bytes to instrumented extraction tests.
     */
    private static final class Input implements ArtifactSource {
        final byte[] bytes;
        final AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();

        /** Creates a reusable source over the supplied byte array. */
        Input(byte[] bytes) {
            this.bytes = bytes;
        }

        /** Opens a read lease over the fixture bytes. */
        @Override
        public ReadLease openRead() {
            opens.incrementAndGet();
            return new ReadLease() {
                /** Returns the fixture length in bytes. */
                public long size() {
                    return bytes.length;
                }

                /** Returns the requested fixture range as a byte chunk. */
                public ByteBuffer readFully(long at, int length) {
                    return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, Math.toIntExact(at), length)
                                    .slice()
                                    .asReadOnlyBuffer());
                }

                /** Closes the fixture source and releases its lease state. */
                public void close() {
                    closes.incrementAndGet();
                }
            };
        }
    }

    /** Builds an image fixture containing the data required by the backend test. */
    private static Input image() {
        var b = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(16, 768).putInt(56, 0x644d5241);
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
        for (int i = 0; i < prio.length; i++) b.putInt(256 + i * 4, prio[i]);
        for (int i = 0; i < ids.length; i++) b.putInt(384 + i * 4, ids[i]);
        return new Input(b.array());
    }

    /** Builds a symbol-table fixture for provider extraction. */
    private static Input symbols() {
        return new Input(
                ("ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                                + "ffff000000000180 T bpf_get_current_pid_tgid\n")
                        .getBytes(StandardCharsets.US_ASCII));
    }

    /** Returns the member-offset queries used to exercise the configured rules. */
    private static FactQuery.MemberOffset[] queries() {
        return new FactQuery.MemberOffset[] {
            FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY),
            FactQuery.memberOffset("task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY),
            FactQuery.memberOffset("task_struct", "tgid", ProviderKind.ARM64_DISASSEMBLY)
        };
    }

    /** Runs extraction against the image and symbol fixtures and checks the resulting facts. */
    private static void extract() {
        var image = image();
        var symbols = symbols();
        var queries = queries();
        var report =
                KernelExtractors.withCodeRules(CodeRules.builtin())
                        .extract(
                                List.of(
                                        KernelSourceAccess.create(SourceKind.ARM64_IMAGE, image, null, null),
                                        KernelSourceAccess.create(SourceKind.SYSTEM_MAP, symbols, null, AddressSpace.STATIC_VIRTUAL)),
                                queries);
        long[] offsets = {132, 0x618, 0x61c};
        for (int i = 0; i < queries.length; i++) {
            var result = report.result(queries[i]);
            assertTrue(result.toString(), result.usable());
            assertTrue(result.complete());
            assertEquals(1, result.candidates().size());
            assertEquals(offsets[i], result.candidates().get(0).value().value().toBits());
        }
        assertEquals(image.opens.get(), image.closes.get());
        assertEquals(symbols.opens.get(), symbols.closes.get());
    }

    /** Checks that existing rules run repeatedly through the production provider loader. */
    @Test
    public void threeExistingRulesRepeatThroughProductionLoader() {
        extract();
        extract();
    }

    /** Checks that simultaneous analysis contexts remain independent. */
    @Test
    public void independentConcurrentContexts() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var tasks =
                    executor.invokeAll(
                            List.<Callable<Void>>of(
                                    () -> {
                                        extract();
                                        return null;
                                    },
                                    () -> {
                                        extract();
                                        return null;
                                    }));
            for (var task : tasks) task.get();
        } finally {
            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    /** Checks that the default configuration does not invoke code extraction. */
    @Test
    public void defaultConfigurationDoesNotRunCode() {
        var query = queries()[0];
        var result =
                KernelExtractors.extract(KernelSourceAccess.create(SourceKind.ARM64_IMAGE, image(), null, null), query).result(query);
        assertEquals(FactState.UNSUPPORTED, result.state());
    }

    /** Checks that a pre-cancelled call preserves the borrowed resource and permits later reuse. */
    @Test
    public void preCancellationRetainsBorrowAndCanBeReused() throws Exception {
        var image = image();
        var prepared = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ARM64_IMAGE, image, null, null));
        assertTrue(prepared.toString(), prepared instanceof PreparationOutcome.Ready);
        try (var owner = ((PreparationOutcome.Ready) prepared).resources()) {
            var analyzer = KernelExtractors.withCodeRules(CodeRules.builtin()).analyzer();
            var request = AnalysisRequest.of(queries());
            Thread.currentThread().interrupt();
            try {
                assertTrue(
                        analyzer.analyzePrepared(request, owner.resources())
                                instanceof ExtractionOutcome.Cancelled<?>);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(0, image.closes.get());
            assertTrue(
                    analyzer.analyzePrepared(request, owner.resources())
                            instanceof ExtractionOutcome.Completed<?>);
        }
        assertEquals(image.opens.get(), image.closes.get());
    }
}
