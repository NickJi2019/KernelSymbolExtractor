package io.github.nickji2019.kernelsymbolextractor.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Debug;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanCoordinator;
import io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanMetrics;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class RawBtfScanInstrumentedTest {
    private static final VerificationPolicy POLICY =
            new VerificationPolicy.RequireIndependentFamilies(1);

    private static final class Measurements {
        long heapHighWater;
        long nativeHighWater;
        int maxRead;
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        void sample() {
            Runtime runtime = Runtime.getRuntime();
            heapHighWater = Math.max(heapHighWater,
                    runtime.totalMemory() - runtime.freeMemory());
            nativeHighWater = Math.max(nativeHighWater, Debug.getNativeHeapAllocatedSize());
        }
        void read(int length) {
            maxRead = Math.max(maxRead, length);
            sample();
        }
    }

    @Test public void smallAndRealBtfHaveReadyFacts() {
        Measurements small = new Measurements();
        scan(virtualBtf(1, 5, small), "int", small, true);
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        Measurements real = new Measurements();
        scan(fileSource(live, real), "task_struct", real, true);
    }

    @Test public void realSysfsBtfStreamsLayoutAndScalarOnArm64Art() {
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.StructLayout("layout", "task_struct", POLICY),
                new FactQuery.TypeSize("size", "task_struct", POLICY)));
        Measurements metrics = new Measurements();
        final long[] members = {0};
        final long[] candidates = {0};
        final long[] values = {0};
        final long[] scratchHighWater = {0};
        ExtractionOutcome<AnalysisSummary> outcome = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, fileSource(live, metrics), BtfTarget.AARCH64_LE, record -> {
                    metrics.sample();
                    if (record instanceof KernelRecord.LayoutMember) members[0]++;
                    if (record instanceof KernelRecord.LayoutCandidateEnd) {
                        candidates[0]++;
                        File[] dirs = new File(System.getProperty("java.io.tmpdir"))
                                .listFiles(file -> file.getName().startsWith("kse-layout-"));
                        long currentScratch = 0;
                        if (dirs != null) for (File dir : dirs) {
                            currentScratch += new File(dir, "tokens").length();
                        }
                        scratchHighWater[0] = Math.max(scratchHighWater[0], currentScratch);
                    }
                    if (record instanceof KernelRecord.FactEnd.Value) values[0]++;
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertTrue(members[0] > 0);
        assertTrue(candidates[0] > 0);
        assertEquals(2, values[0]);
        assertEquals(1, metrics.opens.get());
        assertEquals(1, metrics.closes.get());
        assertTrue(metrics.maxRead <= ByteChunk.MAX_BYTES);
        assertTrue(scratchHighWater[0] > 0);
        System.out.println("KSE_E2B_ANDROID members=" + members[0]
                + " heap_high_water=" + metrics.heapHighWater
                + " native_high_water=" + metrics.nativeHighWater
                + " scratch_high_water=" + scratchHighWater[0]
                + " max_source_read=" + metrics.maxRead);
    }

    @Test public void validInputsOverOldParserLimitsCompleteOnArm64Art() {
        Measurements longStrings = new Measurements();
        scan(virtualBtf(1, 129 * 1024 * 1024, longStrings), "absent", longStrings, false);
        Measurements manyTypes = new Measurements();
        scan(virtualBtf(1_000_001, 5, manyTypes), "absent", manyTypes, false);
        assertInternalCacheBound(1, 129 * 1024 * 1024);
        assertInternalCacheBound(1_000_001, 5);
    }

    @Test public void explicitSysfsAndGzipImageRoutesCompleteOnArm64Art() throws Exception {
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", "task_struct", POLICY)));
        Measurements real = new Measurements();
        final SourceState[] state = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> sysfs = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, fileSource(live, real), BtfTarget.AARCH64_LE, record -> {
                    real.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                });
        assertTrue(sysfs instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertEquals(1, real.opens.get());
        assertEquals(1, real.closes.get());

        byte[] btf = new byte[45];
        ByteBuffer.wrap(btf).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 0xeb9f).put((byte) 1).put((byte) 0)
                .putInt(24).putInt(0).putInt(16).putInt(16).putInt(5)
                .putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        btf[41] = 'i'; btf[42] = 'n'; btf[43] = 't';
        byte[] image = new byte[128 + btf.length];
        ByteBuffer.wrap(image).put(56, (byte) 'A').put(57, (byte) 'R')
                .put(58, (byte) 'M').put(59, (byte) 'd');
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(encoded)) { zip.write(image); }
        byte[] gzip = encoded.toByteArray();
        Measurements compressed = new Measurements();
        AnalysisRequest small = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", "int", POLICY)));
        final SourceState[] compressedState = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromArm64Image(
                small, () -> {
                    compressed.opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        @Override public long size() { return gzip.length; }
                        @Override public ByteChunk readFully(long offset, int length) {
                            compressed.read(length);
                            return ByteChunk.copyOf(ByteBuffer.wrap(gzip, (int) offset, length)
                                    .asReadOnlyBuffer());
                        }
                        @Override public void close() { compressed.closes.incrementAndGet(); }
                    };
                }, BtfTarget.AARCH64_LE, record -> {
                    compressed.sample();
                    if (record instanceof KernelRecord.SourceEnd end) compressedState[0] = end.state();
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, compressedState[0]);
        assertEquals(1, compressed.opens.get());
        assertEquals(1, compressed.closes.get());
        assertTrue(compressed.maxRead > 0 && compressed.maxRead <= ByteChunk.MAX_BYTES);
        System.out.println("KSE_E2A_AVD heap_high_water=" + compressed.heapHighWater
                + " native_high_water=" + compressed.nativeHighWater
                + " max_read=" + compressed.maxRead);
    }

    @Test public void gzipImageBeyondOld128MiBLimitCompletesOnArm64Art() throws Exception {
        byte[] btf = new byte[45];
        try (ArtifactSource.ReadLease fixture = virtualBtf(1, 5, new Measurements()).openRead()) {
            fixture.readFully(0, btf.length).asReadOnlyBuffer().get(btf);
        }
        byte[] image = new byte[128 + btf.length];
        image[56] = 'A'; image[57] = 'R'; image[58] = 'M'; image[59] = 'd';
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(encoded)) {
            zip.write(image);
            byte[] zeros = new byte[65_536];
            for (int i = 0; i < 2_048; i++) zip.write(zeros);
        }
        byte[] gzip = encoded.toByteArray();
        Measurements measure = new Measurements();
        final KernelRecord.SourceEnd[] sourceEnd = new KernelRecord.SourceEnd[1];
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", "int", POLICY)));
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromArm64Image(
                request, () -> {
                    measure.opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        @Override public long size() { return gzip.length; }
                        @Override public ByteChunk readFully(long offset, int length) {
                            measure.read(length);
                            return ByteChunk.copyOf(ByteBuffer.wrap(gzip, (int) offset, length)
                                    .asReadOnlyBuffer());
                        }
                        @Override public void close() { measure.closes.incrementAndGet(); }
                    };
                }, BtfTarget.AARCH64_LE, record -> {
                    measure.sample();
                    if (record instanceof KernelRecord.SourceEnd end) sourceEnd[0] = end;
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, sourceEnd[0].state());
        assertTrue(sourceEnd[0].conversionSteps().get(0).outputByteCount().toBits()
                > 134_217_728L);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        System.out.println("KSE_E2A_AVD_LARGE heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
    }

    @Test public void sysfsBtfBeyondOld128MiBMaterialLimitCompletesOnArm64Art() {
        Measurements measure = new Measurements();
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", "absent", POLICY)));
        final SourceState[] state = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, virtualBtf(1, 129 * 1024 * 1024, measure),
                BtfTarget.AARCH64_LE, record -> {
                    measure.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        System.out.println("KSE_E2A_AVD_LARGE_BTF heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
    }

    private static void assertInternalCacheBound(int typeCount, int stringBytes) {
        Measurements measure = new Measurements();
        BtfScanMetrics metrics = new BtfScanMetrics();
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", "absent", POLICY)));
        ExtractionOutcome<AnalysisSummary> result = BtfScanCoordinator.INSTANCE.scan(request,
                new BtfInput.Raw(virtualBtf(typeCount, stringBytes, measure), BtfTarget.AARCH64_LE),
                record -> measure.sample(), metrics);
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(metrics.getMaxCachedBytes() > 0
                && metrics.getMaxCachedBytes() <= ByteChunk.MAX_BYTES);
        assertEquals(3, metrics.getCompleteTypePasses());
        System.out.println("KSE_E1_AVD_INTERNAL cached_bytes=" + metrics.getMaxCachedBytes()
                + " checkpoint_pages=" + metrics.getMaxCheckpointPages()
                + " type_passes=" + metrics.getCompleteTypePasses());
    }

    private static void scan(ArtifactSource source, String typeName, Measurements measure,
            boolean expectValue) {
        AnalysisRequest request = new AnalysisRequest(List.of(
                new FactQuery.TypeSize("size", typeName, POLICY)));
        final KernelRecord.FactEnd[] fact = new KernelRecord.FactEnd[1];
        final SourceState[] state = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> result = KernelExtractors.scan(request,
                new ProviderCall<>(KernelExtractors.btf(),
                        new BtfInput.Raw(source, BtfTarget.AARCH64_LE)), record -> {
                    measure.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                    if (record instanceof KernelRecord.FactEnd end) fact[0] = end;
                });
        measure.sample();
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertTrue(expectValue ? fact[0] instanceof KernelRecord.FactEnd.Value
                : fact[0] instanceof KernelRecord.FactEnd.Missing);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        assertTrue(measure.heapHighWater > 0);
        assertTrue(measure.nativeHighWater > 0);
        System.out.println("KSE_E1_AVD heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
    }

    private static ArtifactSource fileSource(File path, Measurements measure) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path, "r");
            measure.opens.incrementAndGet();
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    measure.read(length);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException {
                    measure.closes.incrementAndGet();
                    file.close();
                }
            };
        };
    }

    private static ArtifactSource virtualBtf(int typeCount, int stringBytes, Measurements measure) {
        long typeLength = (long) typeCount * 16;
        long size = 24 + typeLength + stringBytes;
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        header.putInt(24).putInt(0).putInt((int) typeLength)
                .putInt((int) typeLength).putInt(stringBytes);
        byte[] type = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1).putInt(1 << 24).putInt(4).putInt(32).array();
        byte[] string = new byte[] { 'i', 'n', 't', 0 };
        return () -> {
            measure.opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) {
                    byte[] bytes = new byte[length];
                    for (int index = 0; index < length; index++) {
                        long at = offset + index;
                        if (at < 24) bytes[index] = header.array()[(int) at];
                        else if (at < 24 + typeLength) bytes[index] = type[(int) ((at - 24) % 16)];
                        else if (at >= 25 + typeLength && at <= 28 + typeLength)
                            bytes[index] = string[(int) (at - 25 - typeLength)];
                    }
                    measure.read(length);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() { measure.closes.incrementAndGet(); }
            };
        };
    }
}
