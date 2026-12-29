/*
 * Contract tests for prepared kernel resources, source ownership, coordinate mapping, read
 * behavior, and failure outcomes.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import com.sun.jdi.VirtualMachine;
import com.sun.jdi.event.MonitorContendedEnterEvent;
import com.sun.jdi.event.VMDisconnectEvent;
import com.sun.jdi.request.EventRequest;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.ObservedJvm;
import io.github.nickji2019.kernelsymbolextractor.PreparedCloseProbe;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults;
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises public and internal contracts for prepared kernel resources and their backing sources.
 */
class KernelResourcesContractTest {
    private static final String FIRST_READER = "first-resource-reader";
    private static final String SECOND_READER = "second-resource-reader";

    /**
     * Creates an independent digest and boundary-byte oracle by decompressing the boot kernel
     * payload directly from the input file.
     */
    private static ByteOracle independentGzipOracle(Path path, long kernelSize) throws Exception {
        OracleAccumulator oracle = new OracleAccumulator();
        try (InputStream file = java.nio.file.Files.newInputStream(path)) {
            file.skipNBytes(4096);
            try (GZIPInputStream gzip =
                    new GZIPInputStream(new BoundedInputStream(file, kernelSize))) {
                byte[] block = new byte[64 * 1024];
                for (int count; (count = gzip.read(block)) >= 0; )
                    if (count > 0) oracle.accept(block, count);
            }
        }
        return oracle.finish();
    }

    /**
     * Builds a digest and boundary-byte oracle by reading the prepared image through its public
     * resource API.
     */
    private static ByteOracle resourceOracle(Arm64Image image) throws Exception {
        OracleAccumulator oracle = new OracleAccumulator();
        long offset = 0;
        while (offset < image.size()) {
            int length = (int) Math.min(KernelResource.MAX_READ_BYTES, image.size() - offset);
            oracle.accept(bytes(image.readFully(offset, length)), length);
            offset += length;
        }
        return oracle.finish();
    }

    /**
     * Creates a file-backed artifact source whose lease reads exact ranges and closes its channel.
     */
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            return new ArtifactSource.ReadLease() {
                /** Reports the byte length of the file attached to this lease. */
                public long size() throws RuntimeException {
                    try {
                        return channel.size();
                    } catch (IOException failure) {
                        throw new RuntimeException(failure);
                    }
                }

                /**
                 * Reads exactly the requested file range into an owned byte chunk, failing on a
                 * short read.
                 */
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    ByteBuffer bytes = ByteBuffer.allocate(length);
                    while (bytes.hasRemaining()) {
                        int count = channel.read(bytes, offset + bytes.position());
                        if (count < 1) throw new IOException("short read");
                    }
                    return ModelSupport.copyBytes(bytes.flip().asReadOnlyBuffer());
                }

                /** Closes the file channel backing this lease. */
                public void close() throws IOException {
                    channel.close();
                }
            };
        };
    }

    /**
     * Checks that a raw boot-kernel view preserves the payload bytes, slice coordinates, format,
     * and exact mapping.
     */
    private static void assertRawBootView(
            Arm64Image image, long kernelSize, DetectedFormat payloadFormat) throws IOException {
        assertTrue(image.size() > 0);
        assertArrayEquals(new byte[] {0x41, 0x52, 0x4d, 0x64}, bytes(image.readFully(56, 4)));
        assertEquals(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                image.origin().steps().get(0).operation());
        assertEquals(SourceKind.ANDROID_BOOT, image.origin().sourceKind());
        assertEquals(DetectedFormat.ANDROID_BOOT, image.origin().format());
        assertEquals(4096, image.origin().sourceOffset().toBits());
        assertEquals(kernelSize, image.origin().sourceLength().toBits());
        ArtifactConversionStep bootSlice = image.origin().steps().get(0);
        assertEquals(4096, bootSlice.inputOffset().toBits());
        assertEquals(kernelSize, bootSlice.inputLength().toBits());
        assertEquals(payloadFormat, bootSlice.outputFormat());
        assertEquals(kernelSize, bootSlice.outputByteCount().toBits());
        CoordinateMapping.Exact bootMapping =
                assertInstanceOf(CoordinateMapping.Exact.class, image.origin().mappings().get(0));
        assertEquals(4096, bootMapping.inputOffset().toBits());
        assertEquals(0, bootMapping.outputOffset().toBits());
        assertEquals(kernelSize, bootMapping.length().toBits());
        assertEquals(1, image.origin().steps().size());
        assertEquals(1, image.origin().mappings().size());
        assertEquals(kernelSize, image.size());
    }

    /**
     * Checks that a gzip boot-kernel view records the boot slice and decompression steps and
     * matches independent content digests.
     */
    private static void assertGzipBootView(Arm64Image image, long kernelSize, ByteOracle expected)
            throws Exception {
        ResourceOrigin origin = image.origin();
        assertEquals(DetectedFormat.ANDROID_BOOT, origin.format());
        assertEquals(4096, origin.sourceOffset().toBits());
        assertEquals(kernelSize, origin.sourceLength().toBits());
        assertEquals(2, origin.steps().size());
        assertEquals(2, origin.mappings().size());
        ArtifactConversionStep slice = origin.steps().get(0);
        assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, slice.operation());
        assertEquals(4096, slice.inputOffset().toBits());
        assertEquals(kernelSize, slice.inputLength().toBits());
        assertEquals(DetectedFormat.GZIP, slice.outputFormat());
        assertEquals(kernelSize, slice.outputByteCount().toBits());
        CoordinateMapping.Exact sliceMapping =
                assertInstanceOf(CoordinateMapping.Exact.class, origin.mappings().get(0));
        assertEquals(4096, sliceMapping.inputOffset().toBits());
        assertEquals(0, sliceMapping.outputOffset().toBits());
        assertEquals(kernelSize, sliceMapping.length().toBits());
        ArtifactConversionStep decompress = origin.steps().get(1);
        assertEquals(ArtifactConversionOperation.GZIP_DECOMPRESS, decompress.operation());
        assertEquals(0, decompress.inputOffset().toBits());
        assertEquals(kernelSize, decompress.inputLength().toBits());
        assertEquals(DetectedFormat.ARM64_IMAGE, decompress.outputFormat());
        assertEquals(expected.size(), decompress.outputByteCount().toBits());
        CoordinateMapping.ContainerRangeOnly decompressMapping =
                assertInstanceOf(
                        CoordinateMapping.ContainerRangeOnly.class, origin.mappings().get(1));
        assertEquals(0, decompressMapping.inputOffset().toBits());
        assertEquals(decompress.inputLength(), decompressMapping.inputLength());
        assertContent(expected, resourceOracle(image));
    }

    /** Compares oracle size, SHA-256 digest, and first and last byte windows. */
    private static void assertContent(ByteOracle expected, ByteOracle actual) {
        assertEquals(expected.size(), actual.size());
        assertArrayEquals(expected.sha256(), actual.sha256());
        assertArrayEquals(expected.first64(), actual.first64());
        assertArrayEquals(expected.last64(), actual.last64());
    }

    /** Creates deterministic varied image bytes with a valid ARM64 image header. */
    private static byte[] variedImage(int size) {
        byte[] data = new byte[size];
        new Random(20261214L).nextBytes(data);
        System.arraycopy(image(64, size), 0, data, 0, 64);
        return data;
    }

    /** Compresses the supplied image bytes into a gzip payload. */
    private static byte[] gzipBytes(byte[] original) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(output)) {
            gzip.write(original);
        }
        return output.toByteArray();
    }

    /**
     * Writes a synthetic Android boot image and checks its prepared image content and source
     * coordinates.
     */
    private static void assertFileBoot(
            Path directory, int version, DetectedFormat format, byte[] payload, byte[] original)
            throws Exception {
        int page = 4096;
        int ramdisk = page + ((payload.length + page - 1) / page) * page;
        var boot = ByteBuffer.allocate(ramdisk + page).order(ByteOrder.LITTLE_ENDIAN);
        boot.put("ANDROID!".getBytes(StandardCharsets.US_ASCII));
        boot.putInt(8, payload.length).putInt(12, 32);
        boot.putInt(20, version == 3 ? 1580 : 1584).putInt(40, version);
        boot.position(page).put(payload);
        Arrays.fill(boot.array(), ramdisk, ramdisk + 32, (byte) 0x55);
        Path path = Files.write(directory.resolve("synthetic.img"), boot.array());
        var expected =
                new ByteOracle(
                        original.length,
                        MessageDigest.getInstance("SHA-256").digest(original),
                        Arrays.copyOf(original, 64),
                        Arrays.copyOfRange(original, original.length - 64, original.length));

        var source = KernelSource.androidBoot(path);
        var ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        Arm64Image view;
        try (var owner = ready.resources()) {
            assertEquals(1, owner.resources().size());
            view = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            assertSame(source, view.origin().root());
            if (format == DetectedFormat.ARM64_IMAGE) {
                assertRawBootView(view, payload.length, format);
                assertContent(expected, resourceOracle(view));
            } else {
                assertContent(expected, independentGzipOracle(path, payload.length));
                assertGzipBootView(view, payload.length, expected);
            }
            int start = KernelResource.MAX_READ_BYTES - 17;
            assertArrayEquals(
                    Arrays.copyOfRange(original, start, start + 41),
                    bytes(view.readFully(start, 41)));
            assertArrayEquals(
                    Arrays.copyOfRange(original, start + 7, start + 22),
                    bytes(view.readFully(start + 7, 15)));
            assertEquals(
                    original[original.length - 1], bytes(view.readFully(view.size() - 1, 1))[0]);
            assertThrows(IllegalArgumentException.class, () -> view.readFully(view.size() - 1, 2));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> view.readFully(0, KernelResource.MAX_READ_BYTES + 1));
        }
        assertThrows(IllegalStateException.class, () -> view.readFully(0, 1));
    }

    /**
     * Waits for the named reader thread to reach the observed monitor event and returns its VM
     * observation result.
     */
    private static Void observeReader(VirtualMachine vm) throws Exception {
        assertTrue(
                vm.canRequestMonitorEvents() && vm.canGetMonitorInfo(),
                "JDI monitor support required");
        var request = vm.eventRequestManager().createMonitorContendedEnterRequest();
        request.setSuspendPolicy(EventRequest.SUSPEND_ALL);
        request.enable();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (true) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            assertTrue(remaining > 0, "reader contention deadline expired");
            var events = vm.eventQueue().remove(remaining);
            assertNotNull(events, "missing reader contention event");
            try {
                for (var event : events) {
                    if (event instanceof VMDisconnectEvent)
                        fail("child exited before reader contention");
                    if (!(event instanceof MonitorContendedEnterEvent entry)
                            || !entry.thread().name().equals(SECOND_READER)
                            || !entry.location()
                                    .declaringType()
                                    .name()
                                    .equals(PreparedResources.class.getName())
                            || !entry.location().method().name().equals("readResource")) continue;
                    // readResource also enters the borrow bookkeeping monitor.
                    var owner = entry.thread().frame(0).thisObject();
                    var reader = owner.getValue(owner.referenceType().fieldByName("reader"));
                    if (!entry.monitor().equals(reader)) continue;
                    var holder = entry.monitor().owningThread();
                    assertNotNull(holder);
                    assertEquals(FIRST_READER, holder.name());
                    request.disable();
                    try (var signal = vm.process().getOutputStream()) {
                        signal.write(1);
                    }
                    return null;
                }
            } finally {
                events.resume();
            }
        }
    }

    /** Exercises two resource readers contending through the prepared-resource read path. */
    private static void runConcurrentReaders() throws Exception {
        byte[] data = image(128, 128);
        var gate = new AtomicReference<ReadGate>();
        AtomicInteger leaseCloses = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Reports the current length of the in-memory source bytes. */
                            public long size() {
                                return data.length;
                            }

                            /** Returns an owned chunk for the requested in-memory source range. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                var current = gate.get();
                                if (current != null) current.enter();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Marks the in-memory lease as closed. */
                            public void close() {
                                leaseCloses.incrementAndGet();
                            }
                        };
        PreparedResources owner =
                ((PreparationOutcome.Ready)
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        Arm64Image image = (Arm64Image) owner.resources().get(0);
        var readers = new ReadGate();
        gate.set(readers);
        AtomicReference<Throwable> readFailure = new AtomicReference<>();
        Thread readerOne =
                new Thread(
                        () -> {
                            try {
                                assertEquals(0x41, bytes(image.readFully(56, 1))[0]);
                            } catch (Throwable failure) {
                                readFailure.compareAndSet(null, failure);
                            }
                        },
                        FIRST_READER);
        Thread readerTwo =
                new Thread(
                        () -> {
                            try {
                                assertEquals(0x52, bytes(image.readFully(57, 1))[0]);
                            } catch (Throwable failure) {
                                readFailure.compareAndSet(null, failure);
                            }
                        },
                        SECOND_READER);
        readerOne.start();
        try {
            assertTrue(readers.entered.await(5, TimeUnit.SECONDS));
            readerTwo.start();
            assertEquals(1, System.in.read(), "parent must confirm reader monitor contention");
            assertEquals(
                    1,
                    readers.calls.get(),
                    "second borrow must wait before entering the untrusted lease");
        } finally {
            readers.release.countDown();
            readerOne.join(5000);
            readerTwo.join(5000);
        }
        assertFalse(readerOne.isAlive());
        assertFalse(readerTwo.isAlive());
        assertNull(readFailure.get());
        assertEquals(2, readers.calls.get());

        var closing = new ReadGate();
        gate.set(closing);
        Thread activeReader =
                new Thread(
                        () -> {
                            try {
                                image.readFully(56, 1);
                            } catch (Throwable failure) {
                                readFailure.compareAndSet(null, failure);
                            }
                        });
        var closerOne = new PreparedCloseProbe(owner);
        var closerTwo = new PreparedCloseProbe(owner);
        activeReader.start();
        try {
            assertTrue(closing.entered.await(5, TimeUnit.SECONDS));
            closerOne.startAndAwaitWait();
            assertThrows(IllegalStateException.class, () -> image.readFully(128, 1));
            closerTwo.startAndAwaitWait();
            closerOne.interrupt();
            assertEquals(0, leaseCloses.get());
        } finally {
            closing.release.countDown();
            activeReader.join(5000);
            try {
                closerOne.awaitCompletion();
            } finally {
                closerTwo.awaitCompletion();
            }
        }
        assertFalse(activeReader.isAlive());
        assertNull(readFailure.get());
        assertEquals(1, leaseCloses.get());
        assertTrue(closerOne.interruptedOnExit());
        assertEquals(1, closing.calls.get());
    }

    /** Creates an artifact source over the provided byte array for resource preparation tests. */
    private static ArtifactSource source(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Reports the backing byte-array length. */
                    public long size() {
                        return bytes.length;
                    }

                    /** Copies the requested range from the fixture bytes into a byte chunk. */
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        if (offset < 0 || length < 0 || offset + length > bytes.length)
                            throw new IOException("range");
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, (int) offset, length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    public void close() {}
                };
    }

    /**
     * Builds a synthetic ARM64 image header whose declared kernel size can be varied independently.
     */
    private static byte[] image(int size, long declaredSize) {
        byte[] bytes = new byte[size];
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        header.putLong(16, declaredSize);
        header.putLong(24, 0);
        header.put(56, (byte) 'A');
        header.put(57, (byte) 'R');
        header.put(58, (byte) 'M');
        header.put(59, (byte) 'd');
        return bytes;
    }

    /** Builds a synthetic image containing a symbol table for prepared symbol-provider tests. */
    private static byte[] embeddedSymbolImage() {
        byte[] bytes = new byte[2048];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(16, 0x1000L);
        buffer.putLong(24, 0L);
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, bytes, 56, 4);
        buffer.putInt(64, 4);
        int cursor = 72;
        for (String name : new String[] {"T_text", "Dinit_task", "T_end", "Dpercpu"}) {
            bytes[cursor++] = (byte) name.length();
            for (int index = 0; index < name.length(); index++)
                bytes[cursor++] = (byte) name.charAt(index);
        }
        int marker = (cursor + 7) & -8;
        buffer.putInt(marker, 0);
        int tokenTable = (marker + 11) & -8;
        cursor = tokenTable;
        int[] offsets = new int[256];
        for (int index = 0; index < offsets.length; index++) {
            offsets[index] = cursor - tokenTable;
            bytes[cursor++] = (byte) (index >= 32 && index <= 126 ? index : 'x');
            bytes[cursor++] = 0;
        }
        int indexTable = (cursor + 7) & -8;
        for (int index = 0; index < offsets.length; index++)
            buffer.putShort(indexTable + index * 2, (short) offsets[index]);
        int addresses = (indexTable + 512 + 7) & -8;
        buffer.putInt(addresses, 0);
        buffer.putInt(addresses + 4, 0x800);
        buffer.putInt(addresses + 8, 0x1000);
        buffer.putInt(addresses + 12, 0x1000);
        buffer.putLong((addresses + 16 + 7) & -8, 0x1000L);
        return bytes;
    }

    /** Copies the readable bytes from a byte chunk into an array. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer view = chunk.asReadOnlyBuffer();
        byte[] bytes = new byte[view.remaining()];
        view.get(bytes);
        return bytes;
    }

    /** Appends one 32-bit integer to the output in little-endian byte order. */
    private static void writeLe32(ByteArrayOutputStream output, int value) {
        for (int i = 0; i < 4; i++) output.write(value >>> (8 * i) & 0xff);
    }

    /** Checks that a prepared System.map source is used for symbol extraction and scanning. */
    @Test
    void preparedSystemMapSymbolExtractAndScanUseTheSelectedResource() throws Exception {
        byte[] bytes =
                "ffffffff81000000 T _text\nffffffff81000100 T start_kernel\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source(bytes))));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            FactQuery.SymbolLookup query = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL);
            assertTrue(KernelExtractors.symbols().supports(query, text));
            assertFalse(KernelExtractors.symbols().supports(null, text));
            assertFalse(
                    KernelExtractors.symbols()
                            .supports(
                                    FactQuery.symbol("_text", AddressSpace.RUNTIME_VIRTUAL), text));
            assertFalse(KernelExtractors.symbols().supports(null, text));
            var extracted = KernelExtractors.symbols().extract(AnalysisRequest.of(query), text);
            assertInstanceOf(ExtractionOutcome.Completed.class, extracted);
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
            assertEquals(1, report.result(query).candidates().size());
            assertEquals(bytes.length, report.sources().get(0).sourceByteCount().toBits());
            assertInstanceOf(
                    EvidenceLocation.ArtifactByteRange.class,
                    report.result(query).candidates().get(0).evidence().get(0).location(),
                    "plain SymbolText keeps its original byte-range coordinate");

            ArrayList<KernelRecord> events = new ArrayList<>();
            var scanned =
                    KernelExtractors.scanSymbols(
                            text,
                            new SymbolSelection.ExactName("start_kernel", SymbolFilter.any()),
                            events::add);
            assertInstanceOf(ExtractionOutcome.Completed.class, scanned);
            assertTrue(
                    events.stream()
                            .anyMatch(
                                    event ->
                                            event instanceof KernelRecord.SymbolMatch match
                                                    && match.record()
                                                            .name()
                                                            .equals("start_kernel")));
        }
    }

    /**
     * Checks that reads from a prepared image retain denied-I/O and source-contract failure
     * outcomes.
     */
    @Test
    void preparedImagePublicReadsPreserveDeniedIoAndSourceContractFailures() throws Exception {
        byte[] bytes = new byte[128];
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, bytes, 56, 4);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(16, bytes.length);
        for (String fault : List.of("access", "security", "io", "short", "null")) {
            AtomicBoolean fail = new AtomicBoolean();
            AtomicInteger closes = new AtomicInteger();
            ArtifactSource source =
                    () ->
                            new ArtifactSource.ReadLease() {
                                /** Reports the declared size of the prepared-image test source. */
                                @Override
                                public long size() {
                                    return bytes.length;
                                }

                                /** Reads the requested byte range from this test fixture. */
                                @Override
                                public ByteBuffer readFully(long offset, int length)
                                        throws IOException {
                                    if (fail.get()) {
                                        if (fault.equals("access"))
                                            throw new java.nio.file.AccessDeniedException("denied");
                                        if (fault.equals("security"))
                                            throw new SecurityException("denied");
                                        if (fault.equals("io")) throw new IOException("read");
                                        if (fault.equals("null")) return null;
                                        return ModelSupport.copyBytes(ByteBuffer.allocate(0));
                                    }
                                    return ModelSupport.copyBytes(
                                            ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                    .slice()
                                                    .asReadOnlyBuffer());
                                }

                                /**
                                 * Closes this test source and records or applies its configured
                                 * close behavior.
                                 */
                                @Override
                                public void close() {
                                    closes.incrementAndGet();
                                }
                            };
            PreparedResources owner =
                    assertInstanceOf(
                                    PreparationOutcome.Ready.class,
                                    KernelResources.prepare(TestSources.arm64Image(source)))
                            .resources();
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            fail.set(true);
            IOException failure = assertThrows(IOException.class, () -> image.readFully(64, 1));
            assertEquals(
                    switch (fault) {
                        case "access", "security" -> "input.denied";
                        case "io" -> "resource.read_failed";
                        default -> "input.source_contract";
                    },
                    failure.getMessage(),
                    fault);
            owner.close();
            assertEquals(1, closes.get(), fault);
        }
    }

    /**
     * Confirms that only library-created resource subtypes are public and that callers cannot
     * construct resource owners.
     */
    @Test
    void apiOnlyExposesExactLibraryCreatedSubtypesAndNoPublicOwnerFactories() {
        assertTrue(KernelResource.class.isSealed());
        assertArrayEquals(
                new Class<?>[] {
                    Arm64Image.class,
                    BtfTable.class,
                    SymbolText.class,
                    ElfSymbolTable.class,
                    ElfDataRegion.class,
                    FdtBlob.class,
                    IomemText.class,
                    EmbeddedKallsymsTable.class
                },
                KernelResource.class.getPermittedSubclasses());
        assertEquals(0, PreparedResources.class.getConstructors().length);
        assertEquals(0, Arm64Image.class.getConstructors().length);
        assertEquals(0, FdtBlob.class.getConstructors().length);
        assertEquals(0, PreparedResources.class.getClasses().length);
    }

    /**
     * Checks that module-only symbol queries remain unsupported when using a prepared kernel image.
     */
    @Test
    void preparedModuleOnlySymbolRequestKeepsTheFixedKernelImageSourceScope() throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source(bytes))));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            FactQuery.SymbolLookup moduleQuery =
                    FactQuery.symbol(
                            FactScope.kernelModule("vendor"),
                            "init_task",
                            AddressSpace.STATIC_VIRTUAL);
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.symbols().extract(AnalysisRequest.of(moduleQuery), text);
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(FactState.UNSUPPORTED, report.result(moduleQuery).state());
            assertTrue(report.result(moduleQuery).attempts().isEmpty());
            assertEquals(FactScope.kernelImage(), report.sources().get(0).scope());
        }
    }

    /**
     * Checks that null symbol requests fail validation before resource validation is considered.
     */
    @Test
    void nullSymbolRequestIsRejectedIndependentlyOfResourceValidation() throws Exception {
        byte[] bytes = "1000 T _text\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source(bytes))));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            ExtractionOutcome.Rejected<ProviderFactReport> rejected =
                    assertInstanceOf(
                            ExtractionOutcome.Rejected.class,
                            KernelExtractors.symbols().extract(null, text));
            assertEquals(RejectionStage.REQUEST_VALIDATION, rejected.stage());
            assertEquals("request.invalid", rejected.failure().code().value());
            assertEquals("request.invalid", rejected.failure().detailCode().value());
        }
    }

    /**
     * Checks that symbol providers reject non-symbol queries before checking cancellation or
     * borrowing the owner.
     */
    @Test
    void symbolProviderRejectsRequestsWithoutSymbolQueriesBeforeCancellationOrBorrow()
            throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Reports the declared size of the symbol-provider source fixture. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads the requested byte range from this test fixture. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test source and records or applies its configured close
                         * behavior.
                         */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        PreparedResources owner = ready.resources();
        SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
        assertEquals(1, opens.get());
        AnalysisRequest noSymbolQuery =
                AnalysisRequest.of(
                        FactQuery.memberOffset(
                                "cred",
                                List.of("usage"),
                                new VerificationPolicy.RequireIndependentFamilies(1)));
        Thread.currentThread().interrupt();
        try {
            ExtractionOutcome.Rejected<ProviderFactReport> rejected =
                    assertInstanceOf(
                            ExtractionOutcome.Rejected.class,
                            KernelExtractors.symbols().extract(noSymbolQuery, text));
            assertEquals("provider.no_requested_probes", rejected.failure().detailCode().value());
            assertEquals(1, opens.get(), "invalid provider request must not reopen the root");
        } finally {
            Thread.interrupted();
        }
        owner.close();
        assertEquals(1, closes.get(), "pre-admission rejection must leave no active borrower");
    }

    /**
     * Checks that mixed image and module symbol queries preserve the module query as unsupported.
     */
    @Test
    void preparedSymbolMixedImageAndModuleQueriesKeepModuleUnsupported() throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source(bytes))));
        try (PreparedResources owner = ready.resources()) {
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            FactQuery.SymbolLookup imageQuery =
                    FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL);
            FactQuery.SymbolLookup moduleQuery =
                    FactQuery.symbol(
                            FactScope.kernelModule("vendor"),
                            "init_task",
                            AddressSpace.STATIC_VIRTUAL);
            assertFalse(KernelExtractors.symbols().supports(moduleQuery, text));
            ExtractionOutcome<ProviderFactReport> outcome =
                    KernelExtractors.symbols()
                            .extract(AnalysisRequest.of(imageQuery, moduleQuery), text);
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) outcome).report();
            assertEquals(FactState.VALUE, report.result(imageQuery).state());
            assertEquals(
                    0x1200L,
                    report.result(imageQuery).candidates().get(0).value().value().toBits());
            assertEquals(FactState.UNSUPPORTED, report.result(moduleQuery).state());
            assertTrue(report.result(moduleQuery).attempts().isEmpty());
            assertEquals(1, report.sources().size());
        }
    }

    /**
     * Checks that prepared symbol extraction and scanning use the image view without reopening the
     * root source.
     */
    @Test
    void preparedImageSymbolExtractAndScanKeepImageViewAndDoNotReopenRoot() throws Exception {
        byte[] bytes = embeddedSymbolImage();
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Reports the declared size of the prepared image source fixture. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads the requested byte range from this test fixture. */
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
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        assertEquals(1, opens.get());
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            FactQuery.SymbolLookup query =
                    FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL);
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.symbols()
                                            .extract(AnalysisRequest.of(query), image))
                            .report();
            assertEquals(1, report.result(query).candidates().size());
            assertEquals(
                    0x1800L, report.result(query).candidates().get(0).value().value().toBits());
            ArrayList<KernelRecord> events = new ArrayList<>();
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    KernelExtractors.scanSymbols(
                            image,
                            new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                            events::add));
            assertEquals(
                    1,
                    events.stream()
                            .filter(
                                    event ->
                                            event instanceof KernelRecord.SymbolMatch match
                                                    && match.record().name().equals("init_task"))
                            .count());
            assertEquals(1, opens.get());
        }
    }

    /**
     * Checks that prepared symbol extraction and scanning preserve denied-read and read-failure
     * outcomes.
     */
    @Test
    void preparedImageSymbolExtractAndScanPreserveDeniedAndReadFailures() throws Exception {
        byte[] bytes = embeddedSymbolImage();
        for (String fault : List.of("access", "security", "io")) {
            AtomicBoolean failReads = new AtomicBoolean();
            AtomicInteger opens = new AtomicInteger();
            AtomicInteger closes = new AtomicInteger();
            ArtifactSource source =
                    () -> {
                        opens.incrementAndGet();
                        return new ArtifactSource.ReadLease() {
                            /**
                             * Reports the declared size of the source configured for read-failure
                             * cases.
                             */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (failReads.get()) {
                                    if (fault.equals("access"))
                                        throw new java.nio.file.AccessDeniedException("denied");
                                    if (fault.equals("security"))
                                        throw new SecurityException("denied");
                                    throw new IOException("late image symbol read fault");
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
                    };
            PreparedResources owner =
                    assertInstanceOf(
                                    PreparationOutcome.Ready.class,
                                    KernelResources.prepare(TestSources.arm64Image(source)))
                            .resources();
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            failReads.set(true);
            FactQuery.SymbolLookup query =
                    FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL);
            ArrayList<KernelRecord> events = new ArrayList<>();
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    KernelExtractors.scanSymbols(
                            image,
                            new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                            events::add));
            KernelRecord.SourceEnd end =
                    events.stream()
                            .filter(KernelRecord.SourceEnd.class::isInstance)
                            .map(KernelRecord.SourceEnd.class::cast)
                            .findFirst()
                            .orElseThrow();
            assertEquals(
                    fault.equals("io") ? SourceState.READ_FAILED : SourceState.DENIED, end.state());
            assertEquals(
                    fault.equals("io") ? "input.read_failed" : "input.denied",
                    end.reason().value());
            assertEquals(DetectedFormat.UNKNOWN, end.format());
            assertNull(end.sourceByteCount());
            assertTrue(end.conversionSteps().isEmpty());
            ExtractionOutcome<ProviderFactReport> extracted =
                    KernelExtractors.symbols().extract(AnalysisRequest.of(query), image);
            if (!(extracted instanceof ExtractionOutcome.Completed<?>)) {
                String detail =
                        extracted instanceof ExtractionOutcome.Failed<?> failed
                                ? failed.failure().detailCode().value()
                                : extracted.toString();
                fail(fault + ": " + detail);
            }
            ProviderFactReport report =
                    ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
            SourceAttempt attempt = report.sources().get(0);
            assertEquals(
                    fault.equals("io") ? SourceState.READ_FAILED : SourceState.DENIED,
                    attempt.state());
            assertEquals(
                    fault.equals("io") ? "input.read_failed" : "input.denied",
                    attempt.reason().value());
            assertEquals(DetectedFormat.ARM64_IMAGE, attempt.detectedFormat());
            assertEquals(UInt64.fromBits(bytes.length), attempt.sourceByteCount());
            owner.close();
            assertEquals(1, opens.get());
            assertEquals(1, closes.get());
        }
    }

    /**
     * Checks that source read faults remain public outcomes and a closed owner rejects calls
     * without emitting events.
     */
    @Test
    void preparedSymbolReadFaultsStayInThePublicSourceOutcomeAndClosedOwnerRejectsWithoutEvents()
            throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicBoolean failReads = new AtomicBoolean();
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Reports the size declared by the prepared-symbol source fixture. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads the requested byte range from this test fixture. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) throws IOException {
                            if (failReads.get()) throw new IOException("late symbol read fault");
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test source and records or applies its configured close
                         * behavior.
                         */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        PreparedResources owner = ready.resources();
        SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
        assertEquals(1, opens.get());
        failReads.set(true);
        FactQuery.SymbolLookup query = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL);
        ExtractionOutcome<ProviderFactReport> extracted =
                KernelExtractors.symbols().extract(AnalysisRequest.of(query), text);
        assertInstanceOf(ExtractionOutcome.Completed.class, extracted);
        ProviderFactReport report =
                ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
        assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
        assertEquals("input.read_failed", report.sources().get(0).reason().value());
        ArrayList<KernelRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> scanned =
                KernelExtractors.scanSymbols(
                        text,
                        new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                        events::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, scanned);
        KernelRecord.SourceEnd readFailure =
                events.stream()
                        .filter(KernelRecord.SourceEnd.class::isInstance)
                        .map(KernelRecord.SourceEnd.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(SourceState.READ_FAILED, readFailure.state());
        assertEquals(DetectedFormat.UNKNOWN, readFailure.format());
        assertNull(readFailure.sourceByteCount());
        assertTrue(readFailure.conversionSteps().isEmpty());
        assertEquals(1, opens.get(), "direct calls must keep using the prepared lease");

        owner.close();
        events.clear();
        ExtractionOutcome<AnalysisSummary> afterClose =
                KernelExtractors.scanSymbols(
                        text,
                        new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                        events::add);
        ExtractionOutcome.Rejected<AnalysisSummary> rejected =
                assertInstanceOf(ExtractionOutcome.Rejected.class, afterClose);
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertTrue(events.isEmpty(), "closed resource rejects before starting the event protocol");
        assertEquals(1, closes.get());
    }

    /**
     * Checks that cancellation or sink failure releases the current scan borrow while preserving
     * the owner.
     */
    @Test
    void preparedSymbolScanCancellationAndSinkFailureReleaseOnlyTheCallBorrow() throws Exception {
        byte[] bytes =
                "1000 T _text\n1200 D init_task\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicBoolean interruptOnRead = new AtomicBoolean();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Reports the size of the source used by cancellation and sink-failure
                             * checks.
                             */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                ByteBuffer chunk =
                                        ModelSupport.copyBytes(
                                                ByteBuffer.wrap(
                                                                bytes,
                                                                Math.toIntExact(offset),
                                                                length)
                                                        .slice()
                                                        .asReadOnlyBuffer());
                                if (interruptOnRead.getAndSet(false))
                                    Thread.currentThread().interrupt();
                                return chunk;
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        PreparedResources owner = ready.resources();
        SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
        interruptOnRead.set(true);
        try {
            ExtractionOutcome<AnalysisSummary> interrupted =
                    KernelExtractors.scanSymbols(
                            text,
                            new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                            event -> {});
            assertInstanceOf(ExtractionOutcome.Cancelled.class, interrupted);
        } finally {
            Thread.interrupted();
        }
        ExtractionOutcome<AnalysisSummary> sinkFailure =
                KernelExtractors.scanSymbols(
                        text,
                        new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                        event -> {
                            if (event instanceof KernelRecord.SymbolMatch)
                                throw new IllegalStateException("sink stop");
                        });
        ExtractionOutcome.Failed<AnalysisSummary> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, sinkFailure);
        assertEquals("scan.sink_failed", failed.failure().detailCode().value());
        assertEquals(1, text.readFully(0, 1).remaining());
        owner.close();
        assertEquals(1, closes.get());
    }

    /**
     * Checks typed resource-fault mapping during symbol scanning and releases the call borrow
     * afterward.
     */
    @Test
    void preparedSymbolScanMapsTypedResourceFaultAndReleasesBorrow() throws Exception {
        byte[] image = embeddedSymbolImage();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(image);
        }
        byte[] compressed = output.toByteArray();
        AtomicBoolean failResourceRead = new AtomicBoolean();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Reports the size of the source used by typed read-fault checks. */
                            @Override
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        ScratchImageFaults scratchFault =
                new ScratchImageFaults() {
                    /**
                     * Applies the configured fault or observation immediately before a fixture
                     * read.
                     */
                    @Override
                    public void beforeRead() {
                        if (failResourceRead.get())
                            throw new InputFailed(new StableCode("scratch.read_failed"));
                    }
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        EngineBridge.prepareResources(
                                TestSources.arm64Image(source), scratchFault));
        PreparedResources owner = ready.resources();
        Arm64Image imageResource = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
        failResourceRead.set(true);
        ExtractionOutcome.Failed<AnalysisSummary> failed =
                assertInstanceOf(
                        ExtractionOutcome.Failed.class,
                        KernelExtractors.scanSymbols(
                                imageResource,
                                new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                                event -> {}));
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.scratch_failed", failed.failure().detailCode().value());
        owner.close();
        assertEquals(1, closes.get(), "the failed call borrow must not retain or close the owner");
    }

    /**
     * Checks that symbol reads and denial scans retain root metadata, while a short read remains a
     * failure.
     */
    @Test
    void preparedSymbolReadAndDenialScanKeepRootMetadataWhileShortReadsRemainFailures()
            throws Exception {
        for (int fault = 0; fault < 3; fault++) {
            byte[] bytes =
                    "1000 T _text\n1200 D init_task\n"
                            .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            AtomicBoolean fail = new AtomicBoolean();
            AtomicInteger opens = new AtomicInteger();
            AtomicInteger closes = new AtomicInteger();
            int selectedFault = fault;
            ArtifactSource source =
                    () -> {
                        opens.incrementAndGet();
                        return new ArtifactSource.ReadLease() {
                            /**
                             * Reports the size declared by the source used for denial and
                             * short-read cases.
                             */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (fail.get()) {
                                    if (selectedFault == 0) throw new IOException("read");
                                    if (selectedFault == 1)
                                        throw new java.nio.file.AccessDeniedException("denied");
                                    return ModelSupport.copyBytes(ByteBuffer.allocate(1));
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
                    };
            PreparationOutcome.Ready ready =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.systemMap(source)));
            PreparedResources owner = ready.resources();
            SymbolText text = assertInstanceOf(SymbolText.class, owner.resources().get(0));
            fail.set(true);
            ArrayList<KernelRecord> events = new ArrayList<>();
            ExtractionOutcome<AnalysisSummary> outcome =
                    KernelExtractors.scanSymbols(
                            text,
                            new SymbolSelection.ExactName("init_task", SymbolFilter.any()),
                            events::add);
            if (selectedFault < 2) {
                assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
                KernelRecord.SourceEnd end =
                        events.stream()
                                .filter(KernelRecord.SourceEnd.class::isInstance)
                                .map(KernelRecord.SourceEnd.class::cast)
                                .findFirst()
                                .orElseThrow();
                assertEquals(
                        selectedFault == 0 ? SourceState.READ_FAILED : SourceState.DENIED,
                        end.state());
                assertEquals(DetectedFormat.UNKNOWN, end.format());
                assertNull(end.sourceByteCount());
                assertTrue(end.conversionSteps().isEmpty());
            } else {
                ExtractionOutcome.Failed<AnalysisSummary> failed =
                        assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
                assertEquals(FailureStage.COORDINATION, failed.stage());
                assertEquals("scan.provider_failed", failed.failure().detailCode().value());
            }
            owner.close();
            assertEquals(1, opens.get(), "prepared scan must not reopen the source");
            assertEquals(1, closes.get());
        }
    }

    /**
     * Checks that preparation assigns stable failure codes to ordinary open, read, and content
     * failures.
     */
    @Test
    void preparationFreezesOrdinaryOpenReadAndContentFailureCodes() throws Exception {
        ArtifactSource openFailure =
                () -> {
                    throw new IOException("open failure");
                };
        PreparationOutcome.Failed open =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.arm64Image(openFailure)));
        assertEquals(FailureStage.RESOURCE, open.stage());
        assertEquals("resource.open_failed", open.failure().code().value());

        ArtifactSource readFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size fixed for the preparation failure fixture. */
                            public long size() {
                                return 128;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                throw new IOException("read failure");
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome.Failed read =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.arm64Image(readFailure)));
        assertEquals(FailureStage.RESOURCE, read.stage());
        assertEquals("resource.read_failed", read.failure().code().value());

        PreparationOutcome.Ready corruptBoot =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source(new byte[64]))));
        try (PreparedResources owner = corruptBoot.resources()) {
            assertTrue(owner.resources().isEmpty());
            assertEquals(SourceState.SOURCE_CORRUPT, owner.attempts().get(0).state());
            assertEquals("input.boot_corrupt", owner.attempts().get(0).code().value());
        }

        byte[] corruptGzip = new byte[64];
        corruptGzip[0] = 0x1f;
        corruptGzip[1] = (byte) 0x8b;
        corruptGzip[2] = 8;
        corruptGzip[3] = (byte) 0xe0;
        PreparationOutcome.Ready corrupt =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source(corruptGzip))));
        try (PreparedResources owner = corrupt.resources()) {
            assertTrue(owner.resources().isEmpty());
            assertEquals(SourceState.SOURCE_CORRUPT, owner.attempts().get(0).state());
            assertEquals("input.compressed_corrupt", owner.attempts().get(0).code().value());
        }

        byte[] unsupportedGzip = new byte[64];
        unsupportedGzip[0] = 0x1f;
        unsupportedGzip[1] = (byte) 0x8b;
        unsupportedGzip[2] = 0;
        PreparationOutcome.Ready unsupported =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source(unsupportedGzip))));
        try (PreparedResources owner = unsupported.resources()) {
            assertTrue(owner.resources().isEmpty());
            assertEquals(SourceState.FORMAT_UNSUPPORTED, owner.attempts().get(0).state());
            assertEquals("input.compression_unsupported", owner.attempts().get(0).code().value());
        }
    }

    /**
     * Checks that interrupted execution maps to cancellation unless resource cleanup itsELF fails.
     */
    @Test
    void interruptedExecutionFailuresBecomeCancelledUnlessCleanupFails() throws Exception {
        byte[] raw = image(128, 128);
        ArtifactSource openInterrupted =
                () -> {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted open");
                };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(openInterrupted)));
        } finally {
            Thread.interrupted();
        }

        ArtifactSource nullLeaseInterrupted =
                () -> {
                    Thread.currentThread().interrupt();
                    return null;
                };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(nullLeaseInterrupted)));
        } finally {
            Thread.interrupted();
        }

        AtomicInteger contractClosed = new AtomicInteger();
        ArtifactSource contractInterrupted =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by interrupted-execution cases. */
                            public long size() {
                                Thread.currentThread().interrupt();
                                return -1;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                throw new AssertionError();
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                contractClosed.incrementAndGet();
                            }
                        };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(contractInterrupted)));
            assertEquals(1, contractClosed.get());
        } finally {
            Thread.interrupted();
        }

        ArtifactSource closeInterruptsAfterReadFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by the cleanup-failure case. */
                            public long size() {
                                return raw.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                throw new IOException("read");
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                Thread.currentThread().interrupt();
                            }
                        };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(
                            TestSources.arm64Image(closeInterruptsAfterReadFailure)));
        } finally {
            Thread.interrupted();
        }

        ArtifactSource shortReadInterrupted =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by the content-failure case. */
                            public long size() {
                                return raw.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                Thread.currentThread().interrupt();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(raw, (int) offset, length - 1)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(shortReadInterrupted)));
        } finally {
            Thread.interrupted();
        }

        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(encoded)) {
            gzip.write(raw);
        }
        byte[] compressed = encoded.toByteArray();
        AtomicInteger scratchRootClosed = new AtomicInteger();
        ArtifactSource scratchInterrupted =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by the cancellation case. */
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                scratchRootClosed.incrementAndGet();
                            }
                        };
        ScratchImageFaults interruptWrite =
                new ScratchImageFaults() {
                    /**
                     * Applies the configured fault or observation immediately before a scratch
                     * append.
                     */
                    @Override
                    public void beforeAppend() {
                        Thread.currentThread().interrupt();
                        throw new InputFailed(new StableCode("scratch.write_failed"));
                    }
                };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    EngineBridge.prepareResources(
                            TestSources.arm64Image(scratchInterrupted), interruptWrite));
            assertEquals(1, scratchRootClosed.get());
        } finally {
            Thread.interrupted();
        }

        ArtifactSource cleanupFault =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by scratch-output preparation cases. */
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() throws IOException {
                                throw new IOException("close failed");
                            }
                        };
        try {
            PreparationOutcome.Failed failed =
                    assertInstanceOf(
                            PreparationOutcome.Failed.class,
                            EngineBridge.prepareResources(
                                    TestSources.arm64Image(cleanupFault), interruptWrite));
            assertEquals(FailureStage.CLEANUP, failed.stage());
            assertEquals("resource.cleanup_failed", failed.failure().code().value());
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Checks that an oversized declared legacy LZ4 block can still produce a typed limit attempt.
     */
    @Test
    void legacyLz4OversizedDeclaredBlockHasConstructibleLimitAttempt() {
        long limit = 8_388_608L + 8_388_608L / 255L + 16L;
        byte[] prefix = new byte[64];
        ByteBuffer.wrap(prefix)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0, 0x184c2102)
                .putInt(4, Math.toIntExact(limit + 1));
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size used by the oversized legacy LZ4 case. */
                            public long size() {
                                return limit + 1 + 8;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                ByteBuffer block = ByteBuffer.allocate(length);
                                if (offset < prefix.length) {
                                    int copyLength = Math.min(length, prefix.length - (int) offset);
                                    block.put(prefix, (int) offset, copyLength);
                                }
                                block.position(length);
                                return ModelSupport.copyBytes(block.flip().asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome outcome = KernelResources.prepare(TestSources.arm64Image(source));
        assertInstanceOf(
                PreparationOutcome.Ready.class,
                outcome,
                outcome instanceof PreparationOutcome.Failed f
                        ? f.stage()
                                + ":"
                                + f.failure().code().value()
                                + ":"
                                + f.failure().detailCode().value()
                        : outcome.toString());
        PreparationOutcome.Ready ready = (PreparationOutcome.Ready) outcome;
        assertTrue(ready.resources().resources().isEmpty());
        assertEquals(SourceState.LIMIT_EXCEEDED, ready.resources().attempts().get(0).state());
        assertEquals("input.compressed_limit", ready.resources().attempts().get(0).code().value());
        try {
            ready.resources().close();
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Checks that raw-image preparation requires a complete header and unsupported boot inputs do
     * not fall back to raw-image parsing.
     */
    @Test
    void rawImageRequiresCompleteHeaderAndUnsupportedBootNeverFallsBackToRaw() {
        for (int size = 60; size < 64; size++) {
            PreparationOutcome.Ready ready =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(
                                    TestSources.arm64Image(source(image(size, 0)))));
            ResourceAttempt attempt = ready.resources().attempts().get(0);
            assertEquals(SourceState.SOURCE_CORRUPT, attempt.state());
            assertEquals("input.kernel_corrupt", attempt.code().value());
            assertTrue(ready.resources().resources().isEmpty());
        }
        byte[] unsupported = new byte[4096 + 128];
        byte[] raw = image(128, 128);
        System.arraycopy(raw, 0, unsupported, 0, raw.length);
        System.arraycopy(
                "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                0,
                unsupported,
                0,
                8);
        ByteBuffer.wrap(unsupported).order(ByteOrder.LITTLE_ENDIAN).putInt(40, 0);
        PreparationOutcome.Ready result =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source(unsupported))));
        assertTrue(result.resources().resources().isEmpty());
        assertEquals(SourceState.FORMAT_UNSUPPORTED, result.resources().attempts().get(0).state());
    }

    /**
     * Checks that pre-interruption prevents opening a source and later interruption releases the
     * acquired lease.
     */
    @Test
    void callerPreinterruptionDoesNotOpenAndInterruptionAfterOpenReleasesLease() {
        AtomicInteger opened = new AtomicInteger(), closed = new AtomicInteger();
        ArtifactSource neverOpen =
                () -> {
                    opened.incrementAndGet();
                    throw new IOException("must not open");
                };
        try {
            Thread.currentThread().interrupt();
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(neverOpen)));
            assertEquals(0, opened.get());
        } finally {
            Thread.interrupted();
        }
        ArtifactSource interruptsAtOpen =
                () -> {
                    opened.incrementAndGet();
                    Thread.currentThread().interrupt();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size of the source opened by the interruption test. */
                        public long size() {
                            return 0;
                        }

                        /** Reads the requested byte range from this test fixture. */
                        public ByteBuffer readFully(long offset, int length) {
                            throw new AssertionError();
                        }

                        /**
                         * Closes this test source and records or applies its configured close
                         * behavior.
                         */
                        public void close() {
                            closed.incrementAndGet();
                        }
                    };
                };
        try {
            assertInstanceOf(
                    PreparationOutcome.Cancelled.class,
                    KernelResources.prepare(TestSources.arm64Image(interruptsAtOpen)));
            assertEquals(1, closed.get());
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks that boot-slice coordinates compose with offsets in the local gzip view. */
    @Test
    void bootGzipCoordinatesComposeFromBootSliceIntoLocalCompressedView() throws Exception {
        byte[] image = image(128, 128);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(image);
        }
        byte[] compressed = out.toByteArray();
        byte[] boot = new byte[4096 + compressed.length];
        ByteBuffer h = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN);
        h.put("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        h.putInt(8, compressed.length);
        h.putInt(20, 1584);
        h.putInt(40, 4);
        System.arraycopy(compressed, 0, boot, 4096, compressed.length);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source(boot))));
        try (PreparedResources owner = ready.resources()) {
            Arm64Image resource = (Arm64Image) owner.resources().get(0);
            assertEquals(2, resource.origin().steps().size());
            assertEquals(2, resource.origin().mappings().size());
            assertEquals(4096, resource.origin().steps().get(0).inputOffset().toBits());
            assertEquals(0, resource.origin().steps().get(1).inputOffset().toBits());
            assertEquals(
                    0,
                    ((CoordinateMapping.ContainerRangeOnly) resource.origin().mappings().get(1))
                            .inputOffset()
                            .toBits());
        }
    }

    /**
     * Checks that reentrant close from a release callback avoids deadlock and still attempts every
     * release.
     */
    @Test
    void reentrantCloseFromReleaseCallbackDoesNotDeadlockOrSkipOtherReleases() throws Exception {
        AtomicReference<PreparedResources> ref = new AtomicReference<>();
        AtomicReference<Throwable> reentry = new AtomicReference<>();
        AtomicInteger released = new AtomicInteger();
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        java.util.List.of(),
                        (offset, length) -> ModelSupport.copyBytes(ByteBuffer.allocate(length)),
                        java.util.List.of(
                                released::incrementAndGet,
                                () -> {
                                    try {
                                        ref.get().close();
                                    } catch (Throwable error) {
                                        reentry.set(error);
                                    }
                                }));
        ref.set(owner);
        Thread closer =
                new Thread(
                        () -> {
                            try {
                                owner.close();
                            } catch (IOException error) {
                                throw new AssertionError(error);
                            }
                        });
        closer.start();
        closer.join(3000);
        assertFalse(closer.isAlive());
        assertInstanceOf(IllegalStateException.class, reentry.get());
        assertEquals(1, released.get());
    }

    /** Checks that an interrupted public read is exposed as the declared IOException. */
    @Test
    void interruptedPublicReadMapsInternalStopToDeclaredIOException() throws Exception {
        byte[] data = image(128, 128);
        AtomicBooleanHolder interruptNextRead = new AtomicBooleanHolder();
        ArtifactSource src =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Returns the source size used by public interrupted-read assertions.
                             */
                            public long size() {
                                return data.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                if (interruptNextRead.value) {
                                    interruptNextRead.value = false;
                                    Thread.currentThread().interrupt();
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparedResources owner =
                ((PreparationOutcome.Ready) KernelResources.prepare(TestSources.arm64Image(src)))
                        .resources();
        interruptNextRead.value = true;
        try {
            Arm64Image resource = (Arm64Image) owner.resources().get(0);
            assertThrows(IOException.class, () -> resource.readFully(0, 1));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            owner.close();
        }
    }

    /**
     * Checks that a raw image retains parsed header facts, supports random reads, and rejects them
     * after owner close.
     */
    @Test
    void rawImageRetainsHeaderFactsAndSupportsRandomReadsUntilOwnerClose() throws Exception {
        byte[] image = image(137, 0);
        AtomicInteger opened = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opened.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the raw image source size declared by the fixture. */
                        public long size() {
                            return image.length;
                        }

                        /** Reads the requested byte range from this test fixture. */
                        public ByteBuffer readFully(long offset, int length) throws IOException {
                            if (offset < 0 || offset + length > image.length)
                                throw new IOException("range");
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(image, (int) offset, length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test source and records or applies its configured close
                         * behavior.
                         */
                        public void close() {
                            closed.incrementAndGet();
                        }
                    };
                };
        PreparationOutcome outcome = KernelResources.prepare(TestSources.arm64Image(source));
        assertInstanceOf(PreparationOutcome.Ready.class, outcome);
        PreparedResources prepared = ((PreparationOutcome.Ready) outcome).resources();
        assertEquals(1, opened.get());
        assertEquals(1, prepared.resources().size());
        Arm64Image resource = assertInstanceOf(Arm64Image.class, prepared.resources().get(0));
        assertEquals(137, resource.size());
        assertEquals(UInt64.fromBits(0), resource.declaredImageSize());
        assertEquals(Endianness.LITTLE, resource.endianness());
        assertArrayEquals(new byte[] {0x41, 0x52, 0x4d, 0x64}, bytes(resource.readFully(56, 4)));
        assertArrayEquals(new byte[] {0, 0, 0}, bytes(resource.readFully(134, 3)));
        assertThrows(IllegalArgumentException.class, () -> resource.readFully(137, 1));
        prepared.close();
        prepared.close();
        assertEquals(1, closed.get());
        assertThrows(IllegalStateException.class, () -> resource.readFully(0, 1));
        assertThrows(IllegalStateException.class, () -> resource.readFully(137, 1));
    }

    /**
     * Checks that the maximum byte-chunk read succeeds and an oversized read does not reach the
     * source.
     */
    @Test
    void maximumByteChunkReadSucceedsAndOversizedReadDoesNotTouchSource() throws Exception {
        byte[] data = image(KernelResource.MAX_READ_BYTES + 17, KernelResource.MAX_READ_BYTES + 17L);
        byte[] boundaryBytes = {11, 22, 33, 44, 55, 66, 77, 88};
        System.arraycopy(boundaryBytes, 0, data, KernelResource.MAX_READ_BYTES - 3, boundaryBytes.length);
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Returns the source size used for maximum and oversized read checks.
                             */
                            public long size() {
                                return data.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                reads.incrementAndGet();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparedResources owner =
                ((PreparationOutcome.Ready)
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        try {
            Arm64Image resource = (Arm64Image) owner.resources().get(0);
            int afterPrepare = reads.get();
            assertEquals(KernelResource.MAX_READ_BYTES, resource.readFully(1, KernelResource.MAX_READ_BYTES).remaining());
            assertEquals(afterPrepare + 1, reads.get());
            assertEquals(17, resource.readFully(KernelResource.MAX_READ_BYTES, 17).remaining());
            assertArrayEquals(
                    boundaryBytes,
                    bytes(resource.readFully(KernelResource.MAX_READ_BYTES - 3L, boundaryBytes.length)));
            int beforeInvalid = reads.get();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> resource.readFully(0, KernelResource.MAX_READ_BYTES + 1));
            assertEquals(beforeInvalid, reads.get());
        } finally {
            owner.close();
        }
    }

    /** Checks exact resource coordinates for an Android boot v4 image. */
    @Test
    void androidBootV4ProducesImageWithExactContainerCoordinates() throws Exception {
        byte[] image = image(137, 0);
        byte[] boot = new byte[4096 + image.length];
        ByteBuffer header = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN);
        header.put(0, (byte) 'A');
        header.put(1, (byte) 'N');
        header.put(2, (byte) 'D');
        header.put(3, (byte) 'R');
        header.put(4, (byte) 'O');
        header.put(5, (byte) 'I');
        header.put(6, (byte) 'D');
        header.put(7, (byte) '!');
        header.putInt(8, image.length);
        header.putInt(20, 1584);
        header.putInt(40, 4);
        System.arraycopy(image, 0, boot, 4096, image.length);
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the synthetic Android boot source. */
                            public long size() {
                                return boot.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(boot, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome outcome = KernelResources.prepare(TestSources.androidBoot(source));
        assertInstanceOf(PreparationOutcome.Ready.class, outcome);
        PreparedResources prepared = ((PreparationOutcome.Ready) outcome).resources();
        Arm64Image resource = assertInstanceOf(Arm64Image.class, prepared.resources().get(0));
        assertEquals(image.length, resource.size());
        assertEquals(
                4096L,
                resource.origin().mappings().get(0) instanceof CoordinateMapping.Exact exact
                        ? exact.inputOffset().toBits()
                        : -1L);
        assertEquals(
                ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                resource.origin().steps().get(0).operation());
        prepared.close();
    }

    /** Checks exact coordinates for an Android boot v3 image with a 1580-byte header. */
    @Test
    void androidBootV3HeaderSize1580ProducesImageWithExactContainerCoordinates() throws Exception {
        byte[] kernel = image(137, 0);
        byte[] boot = new byte[4096 + kernel.length];
        ByteBuffer header = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN);
        header.put("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        header.putInt(8, kernel.length);
        header.putInt(20, 1580);
        header.putInt(40, 3);
        System.arraycopy(kernel, 0, boot, 4096, kernel.length);

        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source(boot))));
        try (PreparedResources owner = ready.resources()) {
            assertEquals(1, owner.resources().size());
            Arm64Image prepared = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            assertEquals(kernel.length, prepared.size());
            assertEquals(DetectedFormat.ANDROID_BOOT, prepared.origin().format());
            assertEquals(4096, prepared.origin().sourceOffset().toBits());
            assertEquals(kernel.length, prepared.origin().sourceLength().toBits());
            assertEquals(1, prepared.origin().steps().size());
            ArtifactConversionStep step = prepared.origin().steps().get(0);
            assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, step.operation());
            assertEquals(4096, step.inputOffset().toBits());
            assertEquals(kernel.length, step.inputLength().toBits());
            assertEquals(DetectedFormat.ARM64_IMAGE, step.outputFormat());
            assertInstanceOf(CoordinateMapping.Exact.class, prepared.origin().mappings().get(0));
            assertArrayEquals(
                    new byte[] {0x41, 0x52, 0x4d, 0x64}, bytes(prepared.readFully(56, 4)));
        }
    }

    /**
     * Checks that uncompressed Android boot reads include the payload offset within the container.
     */
    @Test
    void uncompressedAndroidBootImageReadsUsePayloadContainerOffset() throws Exception {
        byte[] kernel = image(137, 0);
        byte[] boot = new byte[4096 + kernel.length];
        ByteBuffer header = ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN);
        header.put("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        header.putInt(8, kernel.length);
        header.putInt(20, 1580);
        header.putInt(40, 3);
        System.arraycopy(kernel, 0, boot, 4096, kernel.length);
        List<Long> offsets = new ArrayList<>();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the uncompressed boot payload source. */
                            public long size() {
                                return boot.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                offsets.add(offset);
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(boot, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        try (PreparedResources owner = ready.resources()) {
            Arm64Image prepared = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            offsets.clear();
            assertArrayEquals(
                    new byte[] {0x41, 0x52, 0x4d, 0x64}, bytes(prepared.readFully(56, 4)));
            assertEquals(List.of(4152L), offsets);
        }
    }

    /** Checks classification of the configured A301 boot fixture. */
    @Test
    void realA301BootClassifiesWhenFixtureIsConfigured() throws Exception {
        String fixture = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(fixture != null && !fixture.isBlank());
        Path path = Path.of(fixture);
        ArtifactSource source = fileSource(path);
        long kernelSize;
        ByteBuffer bootHeader = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            while (bootHeader.hasRemaining()) {
                if (channel.read(bootHeader, bootHeader.position()) < 1)
                    throw new IOException("short boot header");
            }
            kernelSize = Integer.toUnsignedLong(bootHeader.getInt(8));
            assertTrue(bootHeader.getInt(40) >= 3 && bootHeader.getInt(40) <= 4);
        }
        ByteBuffer payloadPrefix = ByteBuffer.allocate(64);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            while (payloadPrefix.hasRemaining()) {
                if (channel.read(payloadPrefix, 4096L + payloadPrefix.position()) < 1)
                    throw new IOException("short boot kernel prefix");
            }
        }
        payloadPrefix.flip();
        DetectedFormat payloadFormat =
                (payloadPrefix.get(0) & 255) == 0x1f && (payloadPrefix.get(1) & 255) == 0x8b
                        ? DetectedFormat.GZIP
                        : (payloadPrefix.get(0) & 255) == 2
                                        && (payloadPrefix.get(1) & 255) == 0x21
                                        && (payloadPrefix.get(2) & 255) == 0x4c
                                        && (payloadPrefix.get(3) & 255) == 0x18
                                ? DetectedFormat.LZ4_LEGACY
                                : DetectedFormat.ARM64_IMAGE;
        assertEquals(
                DetectedFormat.ARM64_IMAGE, payloadFormat, "A301 fixture kernel payload magic");
        assertArrayEquals(
                new byte[] {0x41, 0x52, 0x4d, 0x64},
                new byte[] {
                    payloadPrefix.get(56),
                    payloadPrefix.get(57),
                    payloadPrefix.get(58),
                    payloadPrefix.get(59)
                });
        PreparationOutcome outcome = KernelResources.prepare(TestSources.androidBoot(source));
        assertInstanceOf(PreparationOutcome.Ready.class, outcome);
        try (PreparedResources prepared = ((PreparationOutcome.Ready) outcome).resources()) {
            assertEquals(2, prepared.resources().size());
            Arm64Image image = assertInstanceOf(Arm64Image.class, prepared.resources().get(0));
            EmbeddedKallsymsTable table =
                    assertInstanceOf(EmbeddedKallsymsTable.class, prepared.resources().get(1));
            assertSame(image, table.image());
            assertEquals(159_332L, table.symbolCount());
            assertRawBootView(image, kernelSize, payloadFormat);
        }
    }

    /**
     * Compares the configured compressed boot fixture with independent gzip bytes and source
     * coordinates.
     */
    @Test
    void realCompressedBootMatchesIndependentGzipBytesAndCoordinatesWhenConfigured()
            throws Exception {
        String fixture = System.getenv("KSE_TEST_COMPRESSED_BOOT_IMAGE");
        assumeTrue(fixture != null && !fixture.isBlank());
        Path path = Path.of(fixture);
        long kernelSize;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            while (header.hasRemaining()) {
                if (channel.read(header, header.position()) < 1)
                    throw new IOException("short boot header");
            }
            kernelSize = Integer.toUnsignedLong(header.getInt(8));
            assertEquals(4, header.getInt(40));
        }
        ByteBuffer magic = ByteBuffer.allocate(3);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            while (magic.hasRemaining()) {
                if (channel.read(magic, 4096L + magic.position()) < 1)
                    throw new IOException("short payload magic");
            }
        }
        assertArrayEquals(new byte[] {0x1f, (byte) 0x8b, 8}, magic.array());
        ByteOracle expected = independentGzipOracle(path, kernelSize);

        ArtifactSource source = fileSource(path);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            assertGzipBootView(image, kernelSize, expected);
        }
    }

    /** Checks that a page-aligned raw boot payload is exposed as its exact file slice. */
    @Test
    void fileBootPageAlignedRawUsesExactSlice(@TempDir Path directory) throws Exception {
        byte[] original = variedImage(KernelResource.MAX_READ_BYTES + 4096);
        assertFileBoot(directory, 3, DetectedFormat.ARM64_IMAGE, original, original);
    }

    /** Checks gzip boot preparation across multiple input and output blocks. */
    @Test
    void fileBootGzipSpansMultipleInputAndOutputBlocks(@TempDir Path directory) throws Exception {
        byte[] original = variedImage(KernelResource.MAX_READ_BYTES + 113);
        byte[] compressed = gzipBytes(original);
        assertTrue(compressed.length > KernelResource.MAX_READ_BYTES);
        assertFileBoot(directory, 4, DetectedFormat.GZIP, compressed, original);
    }

    /** Checks expansion of a short gzip stream across multiple output blocks. */
    @Test
    void fileBootShortGzipExpandsAcrossOutputBlocks(@TempDir Path directory) throws Exception {
        int size = KernelResource.MAX_READ_BYTES + 113;
        byte[] original = image(size, size);
        for (int i = 64; i < size; i++) original[i] = (byte) (i % 31);
        byte[] compressed = gzipBytes(original);
        assertTrue(compressed.length < 4096);
        assertFileBoot(directory, 4, DetectedFormat.GZIP, compressed, original);
    }

    /** Checks that invalid lengths and null read requests do not open the source. */
    @Test
    void invalidReadLengthAndNullRequestDoNotOpenSource() {
        AtomicInteger opened = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opened.incrementAndGet();
                    throw new IOException("unexpected");
                };
        assertInstanceOf(PreparationOutcome.Rejected.class, KernelResources.prepare(null));
        assertEquals(0, opened.get());
        assertInstanceOf(
                PreparationOutcome.Failed.class,
                KernelResources.prepare(TestSources.arm64Image(source)));
        assertEquals(1, opened.get());
    }

    /**
     * Checks that gzip decoding occurs once and the prepared image retains container-only
     * coordinates.
     */
    @Test
    void gzipImageIsDecodedOnceAndKeepsContainerOnlyCoordinates() throws Exception {
        byte[] image = image(137, 137);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(image);
        }
        byte[] compressed = output.toByteArray();
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size of the compressed image source fixture. */
                        public long size() {
                            return compressed.length;
                        }

                        /** Reads the requested byte range from this test fixture. */
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(compressed, (int) offset, length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test source and records or applies its configured close
                         * behavior.
                         */
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        PreparationOutcome outcome = KernelResources.prepare(TestSources.arm64Image(source));
        assertInstanceOf(PreparationOutcome.Ready.class, outcome);
        try (PreparedResources resources = ((PreparationOutcome.Ready) outcome).resources()) {
            assertEquals(1, opens.get());
            assertEquals(0, closes.get());
            Arm64Image prepared = (Arm64Image) resources.resources().get(0);
            assertEquals(image.length, prepared.size());
            assertInstanceOf(
                    CoordinateMapping.ContainerRangeOnly.class,
                    prepared.origin().mappings().get(0));
            assertEquals('A', prepared.readFully(56, 1).asReadOnlyBuffer().get());
        }
        assertEquals(1, closes.get());
    }

    /** Checks random reads from an image prepared from a legacy LZ4 payload. */
    @Test
    void legacyLz4PayloadProducesRandomReadableImage() throws Exception {
        byte[] image = image(137, 137);
        ByteArrayOutputStream block = new ByteArrayOutputStream();
        block.write(0xf0);
        int extra = image.length - 15;
        while (extra >= 255) {
            block.write(255);
            extra -= 255;
        }
        block.write(extra);
        block.write(image);
        byte[] encodedBlock = block.toByteArray();
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        writeLe32(frame, 0x184c2102);
        writeLe32(frame, encodedBlock.length);
        frame.write(encodedBlock);
        writeLe32(frame, 0);
        byte[] compressed = frame.toByteArray();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the compressed legacy LZ4 source size. */
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome outcome = KernelResources.prepare(TestSources.arm64Image(source));
        assertInstanceOf(PreparationOutcome.Ready.class, outcome);
        try (PreparedResources resources = ((PreparationOutcome.Ready) outcome).resources()) {
            Arm64Image prepared = (Arm64Image) resources.resources().get(0);
            assertEquals(image.length, prepared.size());
            assertEquals('d', prepared.readFully(59, 1).asReadOnlyBuffer().get());
            assertInstanceOf(
                    CoordinateMapping.ContainerRangeOnly.class,
                    prepared.origin().mappings().get(0));
        }
    }

    /** Checks that a close probe cannot report completion without an active borrower. */
    @Test
    void closeProbeRejectsImmediateCompletionWithoutAnActiveBorrow() throws Exception {
        var closes = new AtomicInteger();
        try (var owner =
                PreparedResourcesAccess.create(
                        List.of(),
                        (offset, length) -> {
                            throw new AssertionError("unexpected read");
                        },
                        List.of(closes::incrementAndGet))) {
            var probe = new PreparedCloseProbe(owner);
            try {
                var failure = assertThrows(AssertionError.class, probe::startAndAwaitWait);
                assertTrue(failure.getMessage().contains("finished instead of waiting"));
            } finally {
                probe.awaitCompletion();
            }
            assertEquals(1, closes.get());
        }
    }

    /** Checks that close waits for an active borrow and rejects reentrant close. */
    @Test
    void closeWaitsForBorrowAndRejectsReentrantClose() throws Exception {
        byte[] image = image(128, 128);
        CountDownLatch readEntered = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        AtomicBooleanHolder closed = new AtomicBooleanHolder();
        AtomicReference<PreparedResources> ownerRef = new AtomicReference<>();
        AtomicReference<Throwable> reentrantResult = new AtomicReference<>();
        AtomicBooleanHolder triggerReentrant = new AtomicBooleanHolder();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the source held by the active read lease. */
                            public long size() {
                                return image.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (triggerReentrant.value) {
                                    try {
                                        ownerRef.get().close();
                                    } catch (Throwable failure) {
                                        reentrantResult.set(failure);
                                    }
                                    readEntered.countDown();
                                    try {
                                        if (!releaseRead.await(5, TimeUnit.SECONDS))
                                            throw new IOException("test timeout");
                                    } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                        throw new IOException(interrupted);
                                    }
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(image, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                closed.value = true;
                            }
                        };
        PreparedResources owner =
                ((PreparationOutcome.Ready)
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        ownerRef.set(owner);
        triggerReentrant.value = true;
        Arm64Image resource = (Arm64Image) owner.resources().get(0);
        var read = new FutureTask<>(() -> resource.readFully(0, 1));
        Thread reader = new Thread(read);
        var closer = new PreparedCloseProbe(owner);
        reader.start();
        try {
            assertTrue(readEntered.await(5, TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, reentrantResult.get());
            closer.startAndAwaitWait();
            assertFalse(closed.value);
            assertThrows(IllegalStateException.class, () -> resource.readFully(128, 1));
        } finally {
            releaseRead.countDown();
            reader.join(5000);
            closer.awaitCompletion();
        }
        assertFalse(reader.isAlive());
        assertArrayEquals(new byte[] {image[0]}, bytes(read.get()));
        assertTrue(closed.value);
    }

    /**
     * Checks that concurrent close waits for all borrowers and restores the interrupted caller
     * status.
     */
    @Test
    void multipleBorrowersCompleteBeforeConcurrentCloseReturnsAndInterruptIsRestored()
            throws Exception {
        ObservedJvm.run(
                ConcurrentReaders.class,
                KernelResourcesContractTest::observeReader,
                org.junit.jupiter.api.Assertions.class,
                org.junit.platform.commons.JUnitException.class,
                org.opentest4j.AssertionFailedError.class);
    }

    /** Checks that a lease rejects overlapping reads. */
    @Test
    void readGateRejectsOverlappingLeaseReads() throws Exception {
        var gate = new ReadGate();
        var first =
                new FutureTask<Void>(
                        () -> {
                            gate.enter();
                            return null;
                        });
        var thread = new Thread(first);
        thread.start();
        try {
            assertTrue(gate.entered.await(5, TimeUnit.SECONDS));
            var error = assertThrows(AssertionError.class, gate::enter);
            assertEquals("overlapping lease reads", error.getMessage());
        } finally {
            gate.release.countDown();
            thread.join(5000);
        }
        assertFalse(thread.isAlive());
        first.get();
    }

    /** Checks that interrupting one reader leaves another borrow valid and allows a later retry. */
    @Test
    void interruptingOneReadPreservesAnotherBorrowAndAllowsRetry() throws Exception {
        byte[] data = image(128, 128);
        var pauseNextRead = new AtomicBoolean();
        var entered = new CountDownLatch(1);
        var unblock = new CountDownLatch(1);
        var closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size shared by the concurrent-read fixture. */
                            public long size() {
                                return data.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (pauseNextRead.compareAndSet(true, false)) {
                                    entered.countDown();
                                    try {
                                        if (!unblock.await(10, TimeUnit.SECONDS))
                                            throw new AssertionError("read timed out");
                                    } catch (InterruptedException stopped) {
                                        Thread.currentThread().interrupt();
                                        throw new IOException(stopped);
                                    }
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        var ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.arm64Image(source)));
        try (var owner = ready.resources();
                var survivor = PreparedResourcesAccess.borrow(owner.resources())) {
            var view = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
            var read =
                    new FutureTask<>(
                            () -> {
                                IOException error =
                                        assertThrows(
                                                IOException.class, () -> view.readFully(56, 1));
                                assertEquals("resource.read_failed", error.getMessage());
                                return Thread.currentThread().isInterrupted();
                            });
            pauseNextRead.set(true);
            Thread reader = new Thread(read);
            reader.start();
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                reader.interrupt();
                assertTrue(read.get(5, TimeUnit.SECONDS), "interrupted reader lost its flag");
            } finally {
                unblock.countDown();
                reader.join(5000);
            }
            assertFalse(reader.isAlive());
            assertFalse(Thread.currentThread().isInterrupted());
            assertEquals(0, closes.get());
            assertArrayEquals(new byte[] {data[56]}, bytes(survivor.readFully(view, 56, 1)));
            assertArrayEquals(new byte[] {data[57]}, bytes(view.readFully(57, 1)));
        }
        assertEquals(1, closes.get());
    }

    /**
     * Checks that concurrent close callers observe the same failure and the waiting caller retains
     * interruption.
     */
    @Test
    void concurrentCloseSharesFailureAndPreservesSecondCallersInterrupt() throws Exception {
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var closes = new AtomicInteger();
        IOException error = new IOException("lease release failed");
        byte[] data = image(128, 128);
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the declared source size used by concurrent close checks. */
                            public long size() {
                                return data.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(data, Math.toIntExact(offset), length)
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() throws IOException {
                                closes.incrementAndGet();
                                entered.countDown();
                                try {
                                    if (!finish.await(10, TimeUnit.SECONDS))
                                        throw new AssertionError("release timed out");
                                } catch (InterruptedException stopped) {
                                    Thread.currentThread().interrupt();
                                    throw new IOException(stopped);
                                }
                                throw error;
                            }
                        };
        var owner =
                assertInstanceOf(
                                PreparationOutcome.Ready.class,
                                KernelResources.prepare(TestSources.arm64Image(source)))
                        .resources();
        var view = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
        var first = new FutureTask<>(() -> assertThrows(IOException.class, owner::close));
        var second = new PreparedCloseProbe(owner, true);
        Thread closer = new Thread(first);
        closer.start();
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, () -> view.readFully(0, 1));
            assertThrows(
                    IllegalStateException.class,
                    () -> PreparedResourcesAccess.borrow(owner.resources()));
            second.startAndAwaitWait();
        } finally {
            finish.countDown();
            closer.join(5000);
        }
        assertSame(error, assertThrows(IOException.class, second::awaitCompletion));
        assertTrue(second.interruptedOnExit());
        assertFalse(closer.isAlive());
        assertSame(error, first.get());
        assertSame(error, assertThrows(IOException.class, owner::close));
        assertEquals(1, closes.get());
    }

    /** Checks that close attempts all releases and returns the recorded failure on later calls. */
    @Test
    void closeAttemptsEveryReleaseAndRepeatsTheRecordedFailure() {
        AtomicInteger released = new AtomicInteger();
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        java.util.List.of(),
                        (offset, length) ->
                                ModelSupport.copyBytes(
                                        ByteBuffer.wrap(new byte[length]).asReadOnlyBuffer()),
                        java.util.List.of(
                                () -> {
                                    released.incrementAndGet();
                                    throw new IOException("root");
                                },
                                () -> {
                                    released.incrementAndGet();
                                    throw new IOException("scratch");
                                }));
        IOException first = assertThrows(IOException.class, owner::close);
        assertEquals("scratch", first.getMessage());
        assertEquals(1, first.getSuppressed().length);
        assertEquals(2, released.get());
        IOException repeated = assertThrows(IOException.class, owner::close);
        assertSame(first, repeated);
        assertEquals(2, released.get());
    }

    /** Checks that preparation distinguishes short reads, cleanup failures, and cancellation. */
    @Test
    void preparationDistinguishesShortReadCleanupAndCancellation() {
        byte[] raw = image(128, 128);
        ArtifactSource shortRead =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the first preparation-failure source. */
                            public long size() {
                                return raw.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(raw, (int) offset, length - 1)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        PreparationOutcome shortOutcome =
                KernelResources.prepare(TestSources.arm64Image(shortRead));
        PreparationOutcome.Failed shortFailure =
                assertInstanceOf(PreparationOutcome.Failed.class, shortOutcome);
        assertEquals(FailureStage.COORDINATION, shortFailure.stage());
        assertEquals("input.source_contract", shortFailure.failure().code().value());

        ArtifactSource cleanupFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the source that fails during cleanup. */
                            public long size() {
                                return raw.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                throw new IOException("read");
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() throws IOException {
                                throw new IOException("close");
                            }
                        };
        PreparationOutcome.Failed cleanup =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.arm64Image(cleanupFailure)));
        assertEquals(FailureStage.CLEANUP, cleanup.stage());
        assertEquals("resource.cleanup_failed", cleanup.failure().code().value());

        ArtifactSource interrupting =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Returns the size of the source that fails while opening or reading.
                             */
                            public long size() {
                                return raw.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                ByteBuffer result =
                                        ModelSupport.copyBytes(
                                                ByteBuffer.wrap(raw, (int) offset, length)
                                                        .slice()
                                                        .asReadOnlyBuffer());
                                Thread.currentThread().interrupt();
                                return result;
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        try {
            PreparationOutcome.Cancelled cancelled =
                    assertInstanceOf(
                            PreparationOutcome.Cancelled.class,
                            KernelResources.prepare(TestSources.arm64Image(interrupting)));
            assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason());
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks that scratch creation and append faults produce typed preparation failures. */
    @Test
    void scratchCreationAndWriteFaultsReturnTypedPreparationFailures() throws Exception {
        byte[] raw = image(128, 128);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(raw);
        }
        byte[] compressed = output.toByteArray();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Returns the input size declared by the scratch write-failure source.
                             */
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            public void close() {}
                        };
        for (ScratchImageFaults fault :
                java.util.List.of(
                        new ScratchImageFaults() {
                            /**
                             * Applies the configured fault or observation immediately before
                             * scratch creation.
                             */
                            @Override
                            public void beforeCreate() {
                                throw new InputFailed(new StableCode("scratch.create_failed"));
                            }
                        },
                        new ScratchImageFaults() {
                            /**
                             * Applies the configured fault or observation immediately before a
                             * scratch append.
                             */
                            @Override
                            public void beforeAppend() {
                                throw new InputFailed(new StableCode("scratch.write_failed"));
                            }
                        })) {
            PreparationOutcome.Failed failed =
                    assertInstanceOf(
                            PreparationOutcome.Failed.class,
                            EngineBridge.prepareResources(TestSources.arm64Image(source), fault));
            assertEquals(FailureStage.RESOURCE, failed.stage());
            assertEquals("resource.scratch_failed", failed.failure().code().value());
        }
    }

    /**
     * Checks that scratch read failure aborts preparation and scratch deletion failure still closes
     * the root.
     */
    @Test
    void scratchReadFaultFailsPreparationAndDeleteFaultStillClosesRoot() throws Exception {
        byte[] raw = image(128, 128);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(raw);
        }
        byte[] compressed = output.toByteArray();
        java.util.List<String> closeOrder = new java.util.ArrayList<>();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /**
                             * Returns the input size declared by the scratch read-failure source.
                             */
                            public long size() {
                                return compressed.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(compressed, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            public void close() {
                                closeOrder.add("root");
                            }
                        };
        ScratchImageFaults readFault =
                new ScratchImageFaults() {
                    /**
                     * Applies the configured fault or observation immediately before a fixture
                     * read.
                     */
                    @Override
                    public void beforeRead() {
                        throw new InputFailed(new StableCode("scratch.read_failed"));
                    }
                };
        PreparationOutcome.Failed readFailure =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        EngineBridge.prepareResources(TestSources.arm64Image(source), readFault));
        assertEquals("resource.scratch_failed", readFailure.failure().code().value());

        ScratchImageFaults deleteFault =
                new ScratchImageFaults() {
                    /**
                     * Applies the configured fault or observation immediately before scratch
                     * deletion.
                     */
                    @Override
                    public void beforeDelete() {
                        closeOrder.add("scratch");
                        throw new IllegalStateException("injected delete fault");
                    }
                };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        EngineBridge.prepareResources(
                                TestSources.arm64Image(source), deleteFault));
        IOException closeFailure = assertThrows(IOException.class, ready.resources()::close);
        assertEquals("resource.cleanup_failed", closeFailure.getMessage());
        assertEquals(java.util.List.of("root", "scratch", "root"), closeOrder);
    }

    /**
     * Checks that corrupt compressed input combined with scratch deletion failure reports cleanup
     * failure.
     */
    @Test
    void corruptCompressedContentWithScratchDeleteFaultReturnsCleanupFailure() {
        byte[] corruptGzip = new byte[64];
        corruptGzip[0] = 0x1f;
        corruptGzip[1] = (byte) 0x8b;
        corruptGzip[2] = 8;
        corruptGzip[3] = (byte) 0xe0;
        AtomicInteger rootCloses = new AtomicInteger();
        AtomicInteger scratchDeletes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the source size for the corrupt compressed-input case. */
                            @Override
                            public long size() {
                                return corruptGzip.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(
                                                        corruptGzip,
                                                        Math.toIntExact(offset),
                                                        length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                rootCloses.incrementAndGet();
                            }
                        };
        ScratchImageFaults deleteFault =
                new ScratchImageFaults() {
                    /**
                     * Applies the configured fault or observation immediately before scratch
                     * deletion.
                     */
                    @Override
                    public void beforeDelete() {
                        scratchDeletes.incrementAndGet();
                        throw new IllegalStateException("injected scratch delete fault");
                    }
                };

        PreparationOutcome outcome =
                EngineBridge.prepareResources(TestSources.arm64Image(source), deleteFault);

        PreparationOutcome.Failed failed =
                assertInstanceOf(PreparationOutcome.Failed.class, outcome);
        assertEquals(FailureStage.CLEANUP, failed.stage());
        assertEquals("resource.cleanup_failed", failed.failure().code().value());
        assertEquals(1, scratchDeletes.get());
        assertEquals(1, rootCloses.get());
        assertFalse(outcome instanceof PreparationOutcome.Ready);
    }

    /**
     * Stores the independent content summary used to compare decompressed images without retaining
     * their full contents.
     */
    private record ByteOracle(long size, byte[] sha256, byte[] first64, byte[] last64) {}

    /**
     * Accumulates a streaming image size, SHA-256 digest, and leading and trailing byte windows.
     */
    private static final class OracleAccumulator {
        private final MessageDigest digest;
        private final byte[] first = new byte[64];
        private final byte[] tail = new byte[64];
        private long size;
        private int firstSize;

        /** Creates a digest accumulator for a new content stream. */
        OracleAccumulator() throws Exception {
            digest = MessageDigest.getInstance("SHA-256");
        }

        /** Adds the requested prefix of a buffer to the content summary. */
        void accept(byte[] bytes, int count) {
            digest.update(bytes, 0, count);
            for (int index = 0; index < count; index++) {
                if (firstSize < first.length) first[firstSize++] = bytes[index];
                tail[(int) ((size + index) % tail.length)] = bytes[index];
            }
            size += count;
        }

        /** Finishes the stream summary and returns its size, digest, and boundary bytes. */
        ByteOracle finish() {
            byte[] last = new byte[(int) Math.min(size, tail.length)];
            long start = Math.max(0, size - last.length);
            for (int index = 0; index < last.length; index++)
                last[index] = tail[(int) ((start + index) % tail.length)];
            return new ByteOracle(size, digest.digest(), Arrays.copyOf(first, firstSize), last);
        }
    }

    /** Limits reads from a wrapped stream to a fixed number of bytes. */
    private static final class BoundedInputStream extends FilterInputStream {
        private long remaining;

        /** Creates a bounded view over the input stream. */
        BoundedInputStream(InputStream input, long length) {
            super(input);
            remaining = length;
        }

        /** Returns the next byte unless the configured bound has been reached. */
        @Override
        public int read() throws IOException {
            if (remaining == 0) return -1;
            int value = super.read();
            if (value >= 0) remaining--;
            return value;
        }

        /** Reads no more than the remaining bounded bytes into the requested buffer window. */
        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            if (remaining == 0) return -1;
            int count = super.read(bytes, offset, (int) Math.min(length, remaining));
            if (count > 0) remaining -= count;
            return count;
        }
    }

    /**
     * Serializes reads for the concurrency fixture and detects invalid overlapping lease access.
     */
    private static final class ReadGate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        /**
         * Acquires the read gate or reports an interrupted or overlapping read as an I/O failure.
         */
        void enter() throws IOException {
            if (calls.incrementAndGet() > 1) {
                if (release.getCount() != 0) throw new AssertionError("overlapping lease reads");
                return;
            }
            entered.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS))
                    throw new IOException("first read timed out");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
        }
    }

    /** Launches the reader scenario used to observe prepared-resource concurrency behavior. */
    public static final class ConcurrentReaders {
        /** Runs the concurrent-reader scenario when invoked as a standalone test utility. */
        public static void main(String[] args) throws Exception {
            runConcurrentReaders();
        }
    }

    /** Holds a mutable boolean for the test utility without exposing a larger concurrency API. */
    private static final class AtomicBooleanHolder {
        volatile boolean value;
    }
}
