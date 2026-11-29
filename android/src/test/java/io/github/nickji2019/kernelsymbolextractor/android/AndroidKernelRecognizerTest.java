package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class AndroidKernelRecognizerTest {
    private static ExtractionRequestSet request() {
        ProbeSpec.SymbolAddress probe = new ProbeSpec.SymbolAddress("init_task", AddressSpace.STATIC_VIRTUAL);
        return new ExtractionRequestSet(List.of(new FactRequirement("init_task",
                new FactValueType.AddressType(AddressSpace.STATIC_VIRTUAL), true, List.of(probe),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1))));
    }

    private static ArtifactSource source(String contents, AtomicInteger opens) {
        byte[] data = contents.getBytes(StandardCharsets.US_ASCII);
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return data.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                            .asReadOnlyBuffer());
                }
                @Override public void close() {}
            };
        };
    }

    private static RecognitionReport completed(ExtractionOutcome<RecognitionReport> outcome) {
        assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
        return ((ExtractionOutcome.Completed<RecognitionReport>) outcome).report();
    }

    @Test public void engineSymbolStreamAcceptsMoreThanOldTextLimits() {
        byte[] first = "1000 T target\n".getBytes(StandardCharsets.US_ASCII);
        byte[] row = ("1000 T filler" + "x".repeat(57) + "\n")
                .getBytes(StandardCharsets.US_ASCII);
        long size = first.length + 1_000_001L * row.length;
        assertTrue(size > 64L * 1024 * 1024);
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return size; }
            @Override public ByteChunk readFully(long offset, int length) {
                byte[] bytes = new byte[length];
                for (int i = 0; i < length; i++) {
                    long at = offset + i;
                    bytes[i] = at < first.length ? first[(int) at]
                            : row[(int) ((at - first.length) % row.length)];
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        AtomicInteger matches = new AtomicInteger();
        AtomicReference<KernelRecord.SourceEnd> end = new AtomicReference<>();
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(
                new SymbolInput.SystemMap(source),
                new SymbolSelection.ExactName("target", SymbolFilter.any()), record -> {
                    if (record instanceof KernelRecord.SymbolMatch) matches.incrementAndGet();
                    if (record instanceof KernelRecord.SourceEnd sourceEnd) end.set(sourceEnd);
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, matches.get());
        assertEquals(SourceState.READY, end.get().state());
        assertEquals(1, closes.get());
    }

    @Test public void equalValuesMergeEvidenceAndConflictsRemainSeparate() {
        AtomicInteger opens = new AtomicInteger();
        String one = "0000000000001000 T _text\n0000000000001200 D init_task\n";
        String two = "0000000000001000 T _text\n0000000000001300 D init_task\n";
        RecognitionCall first = RecognitionCall.symbols(new SymbolInput.SystemMap(source(one, opens)));
        RecognitionCall same = RecognitionCall.symbols(new SymbolInput.SystemMap(source(one, opens)));
        RecognitionCall other = RecognitionCall.symbols(new SymbolInput.SystemMap(source(two, opens)));
        CandidateResult<FactValue> equal = (CandidateResult<FactValue>) completed(
                AndroidKernelRecognizer.recognize(request(), List.of(first, same))).fact("init_task");
        assertEquals(equal.attempts().toString(), FactState.VALUE, equal.state());
        assertTrue(equal.usable());
        assertEquals(1, equal.candidates().size());
        assertEquals(2, equal.candidates().get(0).evidence().size());
        assertEquals(VerificationLevel.SINGLE_SOURCE, equal.candidates().get(0).confidence());
        CandidateResult<FactValue> conflict = (CandidateResult<FactValue>) completed(
                AndroidKernelRecognizer.recognize(request(), List.of(first, other))).fact("init_task");
        assertEquals(FactState.CONFLICT, conflict.state());
        assertEquals(2, conflict.candidates().size());
        assertFalse(conflict.usable());
        assertEquals(4, opens.get());
    }

    @Test public void unsupportedProbeRejectsBeforeOpeningSource() {
        AtomicInteger opens = new AtomicInteger();
        ExtractionRequestSet unsupported = new ExtractionRequestSet(List.of(new FactRequirement(
                "layout", new FactValueType.StructLayoutType(), true,
                List.of(new ProbeSpec.BtfStructLayout("cred")), List.of(),
                new VerificationPolicy.RequireIndependentFamilies(1))));
        ExtractionOutcome<RecognitionReport> outcome = AndroidKernelRecognizer.recognize(unsupported,
                List.of(RecognitionCall.symbols(new SymbolInput.SystemMap(source("", opens)))));
        assertTrue(outcome instanceof ExtractionOutcome.Rejected<?>);
        assertEquals(0, opens.get());
    }

    @Test public void missingInputIsIncompleteAndNeverUsable() {
        CandidateResult<FactValue> fact = (CandidateResult<FactValue>) completed(
                AndroidKernelRecognizer.recognize(request(), List.of())).fact("init_task");
        assertEquals(FactState.UNSUPPORTED, fact.state());
        assertFalse(fact.complete());
        assertFalse(fact.usable());
    }

    @Test public void realA301soBootProducesBtfAndSymbolCandidates() {
        String image = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(image != null && Files.isRegularFile(Path.of(image)));
        ArtifactSource boot = () -> {
            RandomAccessFile file = new RandomAccessFile(image, "r");
            return new ArtifactSource.ReadLease() {
                @Override public long size() {
                    try { return file.length(); }
                    catch (java.io.IOException error) { throw new IllegalStateException(error); }
                }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
        BtfConversionOutcome converted = AndroidBtfConversions.fromAndroidBoot(boot, BtfTarget.AARCH64_LE);
        assertTrue(converted instanceof BtfConversionOutcome.Completed);
        BtfMaterial btf = ((BtfConversionOutcome.Completed) converted).material();
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(
                new FactRequirement("cred.size", new FactValueType.OffsetType(OffsetBase.TYPE_SIZE),
                        true, List.of(new ProbeSpec.BtfTypeSize("cred")), List.of(),
                        new VerificationPolicy.RequireIndependentFamilies(1)),
                new FactRequirement("init_cred", new FactValueType.AddressType(AddressSpace.TEXT_RELATIVE),
                        true, List.of(new ProbeSpec.SymbolAddress("init_cred", AddressSpace.TEXT_RELATIVE)),
                        List.of(), new VerificationPolicy.RequireIndependentFamilies(1))));
        resetHostHeapPeak();
        long heapBeforeRecognition = hostHeapBytes(false);
        RecognitionReport report = completed(AndroidKernelRecognizer.recognize(request, List.of(
                RecognitionCall.btf(List.of(btf)),
                RecognitionCall.symbols(new SymbolInput.AndroidBoot(boot)))));
        CandidateResult<FactValue> size = (CandidateResult<FactValue>) report.fact("cred.size");
        CandidateResult<FactValue> address = (CandidateResult<FactValue>) report.fact("init_cred");
        assertTrue(size.toString(), size.usable());
        assertTrue(address.toString(), address.usable());
        assertEquals(UInt64.fromBits(176), ((FactValue.OffsetValue) size.candidates().get(0).value()).value());
        assertEquals(2, report.providers().size());
        ExtractionOutcome<BtfReport> btfOnly = new AndroidBtfProvider().extract(request, List.of(btf));
        assertTrue(btfOnly instanceof ExtractionOutcome.Completed<?>);
        CandidateResult<FactValue> singleSize = (CandidateResult<FactValue>)
                ((ExtractionOutcome.Completed<BtfReport>) btfOnly).report().fact("cred.size");
        ExtractionOutcome<SymbolReport> symbolOnly = new AndroidSymbolProvider().extract(request,
                new SymbolInput.AndroidBoot(boot));
        assertTrue(symbolOnly instanceof ExtractionOutcome.Completed<?>);
        CandidateResult<FactValue> singleAddress = (CandidateResult<FactValue>)
                ((ExtractionOutcome.Completed<SymbolReport>) symbolOnly).report().fact("init_cred");
        assertEquals(size.candidates().get(0).value(), singleSize.candidates().get(0).value());
        assertEquals(address.candidates().get(0).value(), singleAddress.candidates().get(0).value());
        assertEquals(size.candidates().get(0).confidence(), singleSize.candidates().get(0).confidence());
        assertEquals(address.candidates().get(0).confidence(), singleAddress.candidates().get(0).confidence());
        assertSame(singleSize, ((ExtractionOutcome.Completed<BtfReport>) btfOnly).report().fact("cred.size"));
        long peakHeapBytes = hostHeapBytes(true);
        System.out.println("A301SO candidate recognition heap before=" + heapBeforeRecognition
                + ", peak=" + peakHeapBytes
                + ", independent task groups=2");
    }

    private static List<?> hostHeapPools() {
        try {
            Class<?> management = Class.forName("java.lang.management.ManagementFactory");
            return (List<?>) management.getMethod("getMemoryPoolMXBeans").invoke(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void resetHostHeapPeak() {
        try {
            Class<?> pool = Class.forName("java.lang.management.MemoryPoolMXBean");
            for (Object item : hostHeapPools()) if (pool.getMethod("getType").invoke(item).toString()
                    .equals("Heap memory")) pool.getMethod("resetPeakUsage").invoke(item);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static long hostHeapBytes(boolean peak) {
        try {
            Class<?> pool = Class.forName("java.lang.management.MemoryPoolMXBean");
            Class<?> usage = Class.forName("java.lang.management.MemoryUsage");
            long sum = 0;
            for (Object item : hostHeapPools()) if (pool.getMethod("getType").invoke(item).toString()
                    .equals("Heap memory")) {
                Object snapshot = pool.getMethod(peak ? "getPeakUsage" : "getUsage").invoke(item);
                sum += (Long) usage.getMethod("getUsed").invoke(snapshot);
            }
            return sum;
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    @Test public void cleanupFailureStopsWholeRecognition() {
        byte[] data = "0000000000001000 T _text\n0000000000001200 D init_task\n"
                .getBytes(StandardCharsets.US_ASCII);
        ArtifactSource badClose = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return data.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                        .asReadOnlyBuffer());
            }
            @Override public void close() throws java.io.IOException { throw new java.io.IOException("close"); }
        };
        ExtractionOutcome<RecognitionReport> outcome = AndroidKernelRecognizer.recognize(request(),
                List.of(RecognitionCall.symbols(new SymbolInput.SystemMap(badClose))));
        assertTrue(outcome instanceof ExtractionOutcome.Failed<?>);
        assertEquals(FailureStage.CLEANUP, ((ExtractionOutcome.Failed<?>) outcome).stage());
    }

    @Test public void sameSourceObjectIsNeverOpenedByTwoTasksTogether() {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        String text = "0000000000001000 T _text\n0000000000001200 D init_task\n";
        byte[] data = text.getBytes(StandardCharsets.US_ASCII);
        ArtifactSource shared = () -> {
            int now = active.incrementAndGet();
            maximum.accumulateAndGet(now, Math::max);
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return data.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                            .asReadOnlyBuffer());
                }
                @Override public void close() { active.decrementAndGet(); }
            };
        };
        RecognitionReport report = completed(AndroidKernelRecognizer.recognize(request(), List.of(
                RecognitionCall.symbols(new SymbolInput.SystemMap(shared)),
                RecognitionCall.symbols(new SymbolInput.SystemMap(shared)))));
        assertEquals(1, maximum.get());
        assertEquals(0, active.get());
        assertEquals(2, report.providers().size());
    }

    @Test public void callerInterruptionCancelsAndJoinsWorker() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        ArtifactSource blocking = () -> {
            entered.countDown();
            try {
                new CountDownLatch(1).await();
                throw new AssertionError("wait unexpectedly ended");
            } catch (InterruptedException cancelled) {
                stopped.countDown();
                Thread.currentThread().interrupt();
                throw new java.io.IOException("cancelled", cancelled);
            }
        };
        AtomicReference<ExtractionOutcome<RecognitionReport>> outcome = new AtomicReference<>();
        AtomicReference<Boolean> flag = new AtomicReference<>();
        Thread caller = new Thread(() -> {
            outcome.set(AndroidKernelRecognizer.recognize(request(), List.of(
                    RecognitionCall.symbols(new SymbolInput.SystemMap(blocking)))));
            flag.set(Thread.currentThread().isInterrupted());
        });
        caller.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        caller.interrupt();
        caller.join(5000);
        assertFalse(caller.isAlive());
        assertEquals(0, stopped.getCount());
        assertTrue(outcome.get() instanceof ExtractionOutcome.Cancelled<?>);
        assertTrue(flag.get());
    }

    @Test public void distinctSourcesEnterProvidersInParallel() {
        assumeTrue(Runtime.getRuntime().availableProcessors() >= 2);
        CountDownLatch bothEntered = new CountDownLatch(2);
        byte[] data = "0000000000001000 T _text\n0000000000001200 D init_task\n"
                .getBytes(StandardCharsets.US_ASCII);
        java.util.function.Supplier<ArtifactSource> parallelSource = () -> () -> {
            bothEntered.countDown();
            try {
                if (!bothEntered.await(5, TimeUnit.SECONDS))
                    throw new java.io.IOException("providers did not run concurrently");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException("interrupted", interrupted);
            }
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return data.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                            .asReadOnlyBuffer());
                }
                @Override public void close() {}
            };
        };
        RecognitionReport report = completed(AndroidKernelRecognizer.recognize(request(), List.of(
                RecognitionCall.symbols(new SymbolInput.SystemMap(parallelSource.get())),
                RecognitionCall.symbols(new SymbolInput.SystemMap(parallelSource.get())))));
        assertEquals(0, bothEntered.getCount());
        assertEquals(2, ((CandidateResult<?>) report.fact("init_task"))
                .candidates().get(0).evidence().size());
    }
}
