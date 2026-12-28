/*
 * Tests Android extractor adapters, engine integration, and the blocking facade.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import org.junit.Test;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Exercises the Android kernel extractor entry points and adapters. */
public final class AndroidKernelExtractorsTest {
    /** Creates a byte-backed artifact source for test input. */
    private static ArtifactSource source(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the supplied byte-array length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Copies the requested range into a byte chunk. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        return ModelSupport.copyBytes(
                                java.nio.ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Checks that the Android consumer can prepare an image resource from raw input. */
    @Test
    public void androidConsumerCanPrepareRawImageResource() throws Exception {
        byte[] image = new byte[128];
        ByteBuffer header = ByteBuffer.wrap(image).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        header.putLong(16, 128L);
        header.putLong(24, 0L);
        header.put(56, (byte) 'A');
        header.put(57, (byte) 'R');
        header.put(58, (byte) 'M');
        header.put(59, (byte) 'd');
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the fixture length for the raw-image test source. */
                            @Override
                            public long size() {
                                return image.length;
                            }

                            /** Reads the requested raw-image range. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(image, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparationOutcome outcome = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ARM64_IMAGE, source, null, null));
        assertTrue(String.valueOf(outcome), outcome instanceof PreparationOutcome.Ready);
        try (PreparedResources resources = ((PreparationOutcome.Ready) outcome).resources()) {
            assertTrue(resources.resources().get(0) instanceof Arm64Image);
            assertEquals(
                    'A', resources.resources().get(0).readFully(56, 4).asReadOnlyBuffer().get(0));
        }
    }

    /** Checks that the Android facade scans a prepared device tree synchronously. */
    @Test
    public void androidFacadeSynchronouslyScansPreparedDeviceTree() throws Exception {
        ByteBuffer image = ByteBuffer.allocate(72).order(java.nio.ByteOrder.BIG_ENDIAN);
        image.putInt(0xd00dfeed)
                .putInt(72)
                .putInt(56)
                .putInt(72)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(0)
                .putInt(16)
                .putLong(0)
                .putLong(0)
                .putInt(1)
                .putInt(0)
                .putInt(2)
                .putInt(9);
        byte[] bytes = image.array();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the device-tree fixture length. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads a range from the device-tree fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparationOutcome outcome = KernelResources.prepare(KernelSourceAccess.create(SourceKind.RAW_FDT, source, null, null));
        assertTrue(String.valueOf(outcome), outcome instanceof PreparationOutcome.Ready);
        try (PreparedResources resources = ((PreparationOutcome.Ready) outcome).resources()) {
            FdtBlob blob = (FdtBlob) resources.resources().get(0);
            java.util.List<DeviceTreeRecord> records = new java.util.ArrayList<>();
            ExtractionOutcome<AnalysisSummary> scan =
                    AndroidKernelExtractors.scanDeviceTree(blob, records::add);
            assertTrue(String.valueOf(scan), scan instanceof ExtractionOutcome.Completed<?>);
            assertEquals(1, records.size());
            assertEquals("/", ((DeviceTreeRecord.Node) records.get(0)).path());
            assertEquals(
                    1,
                    ((ExtractionOutcome.Completed<AnalysisSummary>) scan)
                            .report()
                            .emittedRecordCount());
        }
    }

    /** Checks that the Android provider adapter declares support for typed queries. */
    @Test
    public void androidProviderAdapterDeclaresTypedQuerySupport() throws Exception {
        FactQuery.MemberOffset query = FactQuery.memberOffset("foo", "bar");
        byte[] btf =
                java.nio.ByteBuffer.allocate(25)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        .putShort((short) 0xeb9f)
                        .put((byte) 1)
                        .put((byte) 0)
                        .putInt(24)
                        .putInt(0)
                        .putInt(0)
                        .putInt(0)
                        .putInt(1)
                        .put((byte) 0)
                        .array();
        PreparationOutcome prepared =
                KernelResources.prepare(KernelSourceAccess.create(SourceKind.RAW_BTF, source(btf),  BtfTarget.AARCH64_LE, null));
        assertTrue(prepared instanceof PreparationOutcome.Ready);
        PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources();
        AndroidBtfProvider provider = new AndroidBtfProvider();
        try {
            assertEquals(ProviderKind.BTF, provider.kind());
            assertTrue(provider.supports(query, owner.resources().get(0)));
            assertFalse(provider.supports(query, null));
        } finally {
            owner.close();
        }
    }

    /** Checks that the engine symbol stream accepts inputs beyond former text-size limits. */
    @Test
    public void engineSymbolStreamAcceptsMoreThanOldTextLimits() throws Exception {
        byte[] first = "1000 T target\n".getBytes(StandardCharsets.US_ASCII);
        byte[] row = ("1000 T filler" + "x".repeat(57) + "\n").getBytes(StandardCharsets.US_ASCII);
        long size = first.length + 1_000_001L * row.length;
        assertTrue(size > 64L * 1024 * 1024);
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the symbol fixture length. */
                            @Override
                            public long size() {
                                return size;
                            }

                            /** Reads a range from the symbol fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                byte[] bytes = new byte[length];
                                for (int i = 0; i < length; i++) {
                                    long at = offset + i;
                                    bytes[i] =
                                            at < first.length
                                                    ? first[(int) at]
                                                    : row[(int) ((at - first.length) % row.length)];
                                }
                                return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                            }

                            /** Closes the symbol fixture source. */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        AtomicInteger matches = new AtomicInteger();
        AtomicReference<KernelRecord.SourceEnd> end = new AtomicReference<>();
        PreparationOutcome preparation = KernelResources.prepare(KernelSourceAccess.create(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL));
        assertTrue(String.valueOf(preparation), preparation instanceof PreparationOutcome.Ready);
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            KernelResource resource = owner.resources().get(0);
            ExtractionOutcome<AnalysisSummary> outcome =
                    KernelExtractors.scanSymbols(
                            resource,
                            new SymbolSelection.ExactName("target", SymbolFilter.any()),
                            record -> {
                                if (record instanceof KernelRecord.SymbolMatch)
                                    matches.incrementAndGet();
                                if (record instanceof KernelRecord.SourceEnd sourceEnd)
                                    end.set(sourceEnd);
                            });
            assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
            assertEquals(1, matches.get());
            assertEquals(SourceState.READY, end.get().state());
        }
        assertEquals(1, closes.get());
    }

    /** Checks typed BTF and symbol facts from the real A301SO boot input. */
    @Test
    public void realA301soBootProducesTypedBtfAndSymbolFacts() throws Exception {
        String image = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(image != null && Files.isRegularFile(Path.of(image)));
        ArtifactSource boot =
                () -> {
                    RandomAccessFile file = new RandomAccessFile(image, "r");
                    return new ArtifactSource.ReadLease() {
                        /** Returns the boot fixture size. */
                        @Override
                        public long size() {
                            try {
                                return file.length();
                            } catch (java.io.IOException error) {
                                throw new IllegalStateException(error);
                            }
                        }

                        /** Reads the requested boot fixture range. */
                        @Override
                        public ByteBuffer readFully(long offset, int length)
                                throws java.io.IOException {
                            byte[] bytes = new byte[length];
                            file.seek(offset);
                            file.readFully(bytes);
                            return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                        }

                        /** Closes the boot fixture source. */
                        @Override
                        public void close() throws java.io.IOException {
                            file.close();
                        }
                    };
                };
        FactQuery.TypeSize size = FactQuery.typeSize("cred");
        FactQuery.SymbolLookup address = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE);
        AnalysisRequest request = AnalysisRequest.of(size, address);
        PreparationOutcome preparation = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ANDROID_BOOT, boot, null, null));
        assertTrue(String.valueOf(preparation), preparation instanceof PreparationOutcome.Ready);
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            List<KernelResource> resources = owner.resources();
            var offsets =
                    resources.stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .collect(
                                    java.util.stream.Collectors.toMap(
                                            preparedImage -> preparedImage,
                                            preparedImage -> UInt64.fromBits(0)));
            ExtractionOutcome<CombinedFactReport> outcome =
                    AndroidKernelExtractors.analyzer()
                            .analyzePrepared(request, resources, offsets, List.of());
            assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
            FactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
            assertTrue(report.result(size).toString(), report.result(size).usable());
            assertTrue(report.result(address).toString(), report.result(address).usable());
            assertEquals(
                    UInt64.fromBits(176), report.result(size).candidates().get(0).value().value());
        }
    }

    /** Checks that the analyzer entry point is the synchronous Android facade. */
    @Test
    public void analyzerEntryIsTheBlockingAndroidFacade() throws Exception {
        var method = AndroidKernelExtractors.class.getMethod("analyzer");
        assertEquals(
                io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer.class,
                method.getReturnType());
        assertTrue(java.lang.reflect.Modifier.isPublic(method.getModifiers()));
        assertTrue(java.lang.reflect.Modifier.isStatic(method.getModifiers()));
        assertEquals(0, method.getParameterCount());
    }
}
