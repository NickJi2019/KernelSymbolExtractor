/*
 * Verifies memory-file preparation, reuse, merge policy, and cleanup on Android.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import android.os.MemoryFile;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** ART-only positional reads over a caller-supplied, synthetic in-memory boot image. */
@RunWith(AndroidJUnit4.class)
public final class MemoryFileInstrumentedTest {
    /**
     * Checks that interrupted analysis leaves the prepared memory file available for another call.
     */
    @Test
    public void interruptedAnalysisKeepsPreparedMemoryFileReusable() throws IOException {
        var source = Source.boot(false);
        var query = FactQuery.typeSize("SyntheticExample");
        var request = AnalysisRequest.of(query);
        var analyzer = AndroidKernelExtractors.analyzer();
        var prepared = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ANDROID_BOOT, source, null, null));
        if (!(prepared instanceof PreparationOutcome.Ready ready))
            throw new AssertionError(prepared);
        CombinedFactReport report;
        try (var owner = ready.resources()) {
            assertEquals(1, owner.resources().size());
            assertTrue(owner.resources().get(0) instanceof Arm64Image);
            var resources = owner.resources();
            int before = source.reads.get();
            Thread.currentThread().interrupt();
            try {
                assertTrue(
                        analyzer.analyzePrepared(request, resources)
                                instanceof ExtractionOutcome.Cancelled<?>);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(before, source.reads.get());
            assertEquals(0, source.closes.get());
            var retry = analyzer.analyzePrepared(request, resources);
            if (!(retry instanceof ExtractionOutcome.Completed<CombinedFactReport> done))
                throw new AssertionError(retry);
            report = done.report();
        }
        assertEquals(1, source.opens.get());
        assertEquals(1, source.closes.get());
        var result = report.result(query);
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertFalse(result.usable());
        assertEquals("btf.no_table", result.attempts().get(0).reason().value());
        assertEquals(SourceState.BTF_ABSENT, report.sources().get(0).state());
    }

    /**
     * Checks that merged typed candidates keep their policy after the backing memory file closes.
     */
    @Test
    public void typedCandidatesRetainTheirPolicyWhenMergedAfterClose() throws IOException {
        var table =
                ByteBuffer.allocate(45)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putShort((short) 0xeb9f)
                        .put((byte) 1)
                        .put((byte) 0)
                        .putInt(24)
                        .putInt(0)
                        .putInt(16)
                        .putInt(16)
                        .putInt(5)
                        .putInt(1)
                        .putInt(1 << 24)
                        .putInt(4)
                        .putInt(32)
                        .put(new byte[] {0, 'i', 'n', 't', 0});
        var source = new Source(table.array(), false);
        var one = FactQuery.typeSize("int");
        var two = FactQuery.typeSize("int", new VerificationPolicy.RequireIndependentFamilies(2));
        var request = AnalysisRequest.of(one, two);
        var prepared = KernelResources.prepare(KernelSourceAccess.create(SourceKind.RAW_BTF, source,  BtfTarget.AARCH64_LE, null));
        if (!(prepared instanceof PreparationOutcome.Ready ready))
            throw new AssertionError(prepared);
        CombinedFactReport report;
        try (var owner = ready.resources()) {
            var outcome =
                    AndroidKernelExtractors.analyzer().analyzePrepared(request, owner.resources());
            if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done))
                throw new AssertionError(outcome);
            report = done.report();
        }
        assertEquals(1, source.opens.get());
        assertEquals(1, source.closes.get());
        var merged = CombinedFactReport.merge(request, report.producer(), List.of(report));
        for (var query : List.of(one, two)) {
            var result = merged.result(query);
            assertEquals(report.result(query), result);
            assertEquals(FactState.VALUE, result.state());
            assertTrue(result.complete());
            assertEquals(query == one, result.usable());
            assertEquals(1, result.candidates().size());
            assertEquals(4L, result.candidates().get(0).value().value().toBits());
            assertSame(
                    report.sources().get(0), result.candidates().get(0).evidence().get(0).source());
        }
    }

    /** Checks that a preparation read failure closes the memory file exactly once. */
    @Test
    public void preparationReadFailureClosesMemoryFileOnce() {
        var source = Source.boot(true);
        var outcome = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ANDROID_BOOT, source, null, null));
        if (!(outcome instanceof PreparationOutcome.Failed failed))
            throw new AssertionError(outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.read_failed", failed.failure().code().value());
        assertEquals(1, source.opens.get());
        assertEquals(1, source.reads.get());
        assertEquals(1, source.closes.get());
    }

    /** A controllable artifact source used to inject read failures into memory-file tests. */
    private static final class Source implements ArtifactSource {
        private final byte[] bytes;
        private final AtomicInteger opens = new AtomicInteger();
        private final AtomicInteger reads = new AtomicInteger();
        private final AtomicInteger closes = new AtomicInteger();
        private final boolean failRead;

        /** Creates a source over the supplied bytes with optional failure on read. */
        Source(byte[] bytes, boolean failRead) {
            this.bytes = bytes;
            this.failRead = failRead;
        }

        /** Creates the boot-image fixture source used by the test cases. */
        static Source boot(boolean failRead) {
            var boot = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN);
            boot.put("ANDROID!".getBytes(StandardCharsets.US_ASCII));
            boot.putInt(8, 128).putInt(20, 1584).putInt(40, 4);
            boot.putLong(4096 + 16, 128);
            boot.position(4096 + 56);
            boot.put(new byte[] {'A', 'R', 'M', 'd'});
            return new Source(boot.array(), failRead);
        }

        /**
         * Opens a lease over the fixture and optionally applies its configured failure behavior.
         */
        @Override
        public ReadLease openRead() throws IOException {
            var file = new MemoryFile("synthetic-input", bytes.length);
            try {
                file.writeBytes(bytes, 0, 0, bytes.length);
                opens.incrementAndGet();
                return new ReadLease() {
                    /** Returns the fixture size in bytes. */
                    @Override
                    public long size() {
                        return file.length();
                    }

                    /** Reads the requested byte range or raises the configured read failure. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        reads.incrementAndGet();
                        if (failRead) throw new IOException("fixture read failure");
                        byte[] buffer = new byte[length];
                        if (file.readBytes(buffer, Math.toIntExact(offset), 0, length) != length)
                            throw new IOException("short memory file read");
                        return ModelSupport.copyBytes(ByteBuffer.wrap(buffer).asReadOnlyBuffer());
                    }

                    /** Closes the source and records the close for cleanup assertions. */
                    @Override
                    public void close() {
                        file.close();
                        closes.incrementAndGet();
                    }
                };
            } catch (IOException | RuntimeException | Error failure) {
                file.close();
                throw failure;
            }
        }
    }
}
