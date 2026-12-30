/*
 * Tests ownership and format handling for Android boot-derived resources.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.*;

/** Host-only checks using in-memory boot containers, without vendor artifacts. */
public final class AndroidBootResourceTest {
    private static final int PAGE = 4096;

    /** Builds the arm64 image bytes used as a boot payload fixture. */
    private static byte[] image() {
        var image = ByteBuffer.allocate(257).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, image.capacity());
        image.position(56);
        image.put(new byte[] {'A', 'R', 'M', 'd'});
        for (int i = 64; i < image.capacity(); i++) image.put(i, (byte) (i % 97));
        return image.array();
    }

    /** Compresses the supplied bytes into a gzip fixture. */
    private static byte[] gzip(byte[] input) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(out)) {
            gzip.write(input);
        }
        return out.toByteArray();
    }

    /** Builds an Android boot container with the requested version and payload. */
    private static byte[] boot(int version, byte[] payload) {
        var boot = ByteBuffer.allocate(3 * PAGE).order(ByteOrder.LITTLE_ENDIAN);
        boot.put("ANDROID!".getBytes(StandardCharsets.US_ASCII));
        boot.putInt(8, payload.length).putInt(12, 32);
        boot.putInt(20, version == 3 ? 1580 : 1584).putInt(40, version);
        boot.position(PAGE);
        boot.put(payload);
        // Keep the next page distinct to detect accidental inclusion of the ramdisk.
        Arrays.fill(boot.array(), 2 * PAGE, 2 * PAGE + 32, (byte) 0x55);
        return boot.array();
    }

    /** Prepares the supplied source and returns its prepared resources for assertions. */
    private static PreparedResources prepare(KernelSource source) {
        var outcome = KernelResources.prepare(source);
        if (outcome instanceof PreparationOutcome.Ready ready) return ready.resources();
        throw new AssertionError(outcome);
    }

    /** Creates a kernel source from the ordered input alternatives. */
    private static KernelSource versions(Input... inputs) {
        var next = new AtomicInteger();
        return KernelSourceAccess.create(SourceKind.ANDROID_BOOT, () -> inputs[next.getAndIncrement()].openRead(), null, null);
    }

    /** Returns the image view for the matching source from prepared resources. */
    private static Arm64Image view(PreparedResources owner, KernelSource source) {
        assertEquals(1, owner.resources().size());
        var image = (Arm64Image) owner.resources().get(0);
        assertSame(source, image.origin().root());
        return image;
    }

    /** Checks that reading the image view returns the expected payload bytes. */
    private static void assertContents(Arm64Image image, byte[] expected) throws IOException {
        assertEquals(expected.length, image.size());
        assertEquals(
                ByteBuffer.wrap(expected), image.readFully(0, expected.length).asReadOnlyBuffer());
        assertEquals(ByteBuffer.wrap(expected, 63, 8), image.readFully(63, 8).asReadOnlyBuffer());
    }

    /**
     * Checks that overlapping versions retain independent readability regardless of close order.
     */
    private static void verifyOverlappingVersions(
            DetectedFormat newerFormat, boolean closeOlderFirst) throws Exception {
        byte[] original = image();
        byte[] updated = original.clone();
        updated[64] ^= 0x55;
        var older = new Input(boot(4, original));
        var newer =
                new Input(boot(4, newerFormat == DetectedFormat.GZIP ? gzip(updated) : updated));
        var source = versions(older, newer);
        ByteBuffer retained;
        try (var first = prepare(source)) {
            var a = view(first, source);
            assertContents(a, original);
            try (var second = prepare(source)) {
                var b = view(second, source);
                assertEquals(DetectedFormat.ARM64_IMAGE, a.origin().steps().get(0).outputFormat());
                assertEquals(newerFormat, b.origin().steps().get(0).outputFormat());
                assertContents(b, updated);
                assertContents(a, original);
                var closed = closeOlderFirst ? a : b;
                retained = closed.readFully(63, 8);
                var closing = closeOlderFirst ? first : second;
                closing.close();
                assertThrows(IllegalStateException.class, () -> closed.readFully(0, 1));
                if (closeOlderFirst) assertContents(b, updated);
                else assertContents(a, original);
            }
        }
        assertEquals(
                ByteBuffer.wrap(closeOlderFirst ? original : updated, 63, 8),
                retained.asReadOnlyBuffer());
        older.assertReleased();
        newer.assertReleased();
    }

    /** Checks that the specified preparation fault produces the expected failure code. */
    private static void verifyPreparationFailure(Fault fault, String code) throws Exception {
        byte[] expected = image();
        var first = new Input(boot(3, expected));
        var failing = new Input(boot(3, expected), fault);
        var retry = new Input(boot(3, expected));
        var source = versions(first, failing, retry);
        try (var owner = prepare(source)) {
            var active = view(owner, source);
            var outcome = KernelResources.prepare(source);
            if (!(outcome instanceof PreparationOutcome.Failed failure))
                throw new AssertionError(outcome);
            assertEquals(FailureStage.RESOURCE, failure.stage());
            assertEquals(code, failure.failure().detailCode().value());
            assertEquals(1, failing.opens.get());
            assertEquals(fault == Fault.OPEN ? 0 : 1, failing.closes.get());
            assertContents(active, expected);
            try (var recovered = prepare(source)) {
                assertContents(view(recovered, source), expected);
            }
            retry.assertReleased();
            assertContents(active, expected);
        }
        first.assertReleased();
    }

    /**
     * Checks preparation and payload exposure for the requested boot version and compression mode.
     */
    private static void verifyBoot(int version, boolean compressed) throws Exception {
        var expected = image();
        var payload = compressed ? gzip(expected) : expected;
        var input = new Input(boot(version, payload));
        var query = FactQuery.typeSize("SyntheticExample");
        var request = AnalysisRequest.of(query);
        Arm64Image image;
        CombinedFactReport report;
        var source = KernelSourceAccess.create(SourceKind.ANDROID_BOOT, input, null, null);
        try (var owner = prepare(source)) {
            assertEquals(1, owner.resources().size());
            image = (Arm64Image) owner.resources().get(0);
            assertEquals(expected.length, image.size());
            byte[] actual = new byte[expected.length];
            image.readFully(0, actual.length).asReadOnlyBuffer().get(actual);
            assertArrayEquals(expected, actual);
            var origin = image.origin();
            assertSame(source, origin.root());
            assertEquals(DetectedFormat.ANDROID_BOOT, origin.format());
            assertEquals(PAGE, origin.sourceOffset().toBits());
            assertEquals(payload.length, origin.sourceLength().toBits());
            assertEquals(compressed ? 2 : 1, origin.mappings().size());
            assertEquals(
                    new CoordinateMapping.Exact(
                            UInt64.fromBits(PAGE),
                            UInt64.fromBits(0),
                            UInt64.fromBits(payload.length)),
                    origin.mappings().get(0));
            if (compressed) {
                assertEquals(
                        new CoordinateMapping.ContainerRangeOnly(
                                UInt64.fromBits(0), UInt64.fromBits(payload.length)),
                        origin.mappings().get(1));
            }
            var outcome =
                    AndroidKernelExtractors.analyzer().analyzePrepared(request, owner.resources());
            if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done))
                throw new AssertionError(outcome);
            report = done.report();
        }
        var result = report.result(query);
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertFalse(result.complete());
        assertFalse(result.usable());
        assertTrue(result.candidates().isEmpty());
        assertEquals(1, result.attempts().size());
        var attempt = (FactAttempt.FromSource) result.attempts().get(0);
        assertEquals(FactAttempt.State.UNAVAILABLE, attempt.state());
        assertEquals("btf.no_table", attempt.reason().value());
        assertEquals(SourceState.BTF_ABSENT, attempt.source().state());
        assertSame(attempt.source(), report.sources().get(0));
        assertThrows(IllegalStateException.class, () -> image.readFully(0, 1));
        var retry = AndroidKernelExtractors.analyzer().analyzePrepared(request, List.of(image));
        if (!(retry instanceof ExtractionOutcome.Rejected<?> rejected))
            throw new AssertionError(retry);
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        input.assertReleased();
    }

    /** Checks that unavailable input bytes produce the specified source state and code. */
    private static void verifyUnavailable(byte[] bytes, SourceState state, String code)
            throws IOException {
        var input = new Input(bytes);
        var source = KernelSourceAccess.create(SourceKind.ANDROID_BOOT, input, null, null);
        try (var owner = prepare(source)) {
            assertTrue(owner.resources().isEmpty());
            assertEquals(1, owner.attempts().size());
            var attempt = owner.attempts().get(0);
            assertSame(source, attempt.root());
            assertEquals(state, attempt.state());
            assertEquals(code, attempt.code().value());
        }
        input.assertReleased();
    }

    /** Checks that closing an older raw view leaves the newer version readable. */
    @Test
    public void closingOlderRawViewLeavesNewVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.ARM64_IMAGE, true);
    }

    /** Checks that closing a newer raw view leaves the older version readable. */
    @Test
    public void closingNewerRawViewLeavesOlderVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.ARM64_IMAGE, false);
    }

    /** Checks that closing an older raw view leaves the gzip-backed version readable. */
    @Test
    public void closingOlderRawViewLeavesGzipVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.GZIP, true);
    }

    /** Checks that closing a newer gzip-backed view leaves the older version readable. */
    @Test
    public void closingNewerGzipViewLeavesOlderVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.GZIP, false);
    }

    /** Checks that a failed lease open does not invalidate an already-open lease. */
    @Test
    public void failedOpenDoesNotInvalidateExistingLease() throws Exception {
        verifyPreparationFailure(Fault.OPEN, "resource.open_failed");
    }

    /** Checks that a read failure releases only the lease on which it occurred. */
    @Test
    public void failedReadReleasesOnlyTheFailedLease() throws Exception {
        verifyPreparationFailure(Fault.READ, "resource.read_failed");
    }

    /** Checks that a close failure is attributed to its owning view only. */
    @Test
    public void failedCloseIsRecordedOnlyByItsOwner() throws Exception {
        byte[] expected = image();
        var first = new Input(boot(4, expected));
        var failing = new Input(boot(4, expected), Fault.CLOSE);
        var retry = new Input(boot(4, expected));
        var source = versions(first, failing, retry);
        try (var owner = prepare(source)) {
            var active = view(owner, source);
            var other = prepare(source);
            var failure =
                    assertThrows(
                            IOException.class,
                            () -> {
                                try (other) {
                                    assertContents(view(other, source), expected);
                                }
                            });
            assertEquals("fixture close", failure.getMessage());
            assertSame(failure, assertThrows(IOException.class, other::close));
            failing.assertReleased();
            try (var recovered = prepare(source)) {
                assertContents(view(recovered, source), expected);
            }
            retry.assertReleased();
            assertContents(active, expected);
        }
        first.assertReleased();
    }

    /** Checks extraction from an uncompressed version 3 boot image. */
    @Test
    public void rawV3() throws Exception {
        verifyBoot(3, false);
    }

    /** Checks extraction from a gzip-compressed version 3 boot image. */
    @Test
    public void gzipV3() throws Exception {
        verifyBoot(3, true);
    }

    /** Checks extraction from an uncompressed version 4 boot image. */
    @Test
    public void rawV4() throws Exception {
        verifyBoot(4, false);
    }

    /** Checks extraction from a gzip-compressed version 4 boot image. */
    @Test
    public void gzipV4() throws Exception {
        verifyBoot(4, true);
    }

    /** Checks that a truncated kernel payload is classified as corrupt. */
    @Test
    public void truncatedKernelIsCorrupt() throws IOException {
        var content = image();
        var truncated = Arrays.copyOf(boot(4, content), PAGE + content.length - 1);
        verifyUnavailable(truncated, SourceState.SOURCE_CORRUPT, "input.boot_corrupt");
    }

    /** Checks that unsupported boot versions do not expose payload bytes as an image. */
    @Test
    public void unsupportedVersionDoesNotExposeThePayload() throws IOException {
        verifyUnavailable(
                boot(5, image()), SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported");
    }

    /** Enumerates the injected boot-source failures used by ownership tests. */
    private enum Fault {
        NONE,
        OPEN,
        READ,
        CLOSE
    }

    /** An instrumented artifact source that can fail at selected lease operations. */
    private static final class Input implements ArtifactSource {
        private final byte[] bytes;
        private final Fault fault;
        private final AtomicInteger opens = new AtomicInteger();
        private final AtomicInteger closes = new AtomicInteger();

        /** Creates a fault-free source over the supplied bytes. */
        Input(byte[] bytes) {
            this(bytes, Fault.NONE);
        }

        /** Creates a source configured to fail at the selected operation. */
        Input(byte[] bytes, Fault fault) {
            this.bytes = bytes;
            this.fault = fault;
        }

        /** Opens a lease unless the configured fault requires the open to fail. */
        @Override
        public ReadLease openRead() throws IOException {
            opens.incrementAndGet();
            if (fault == Fault.OPEN) throw new IOException("fixture open");
            return new ReadLease() {
                /** Returns the byte length of the fixture. */
                @Override
                public long size() {
                    return bytes.length;
                }

                /** Reads a range unless the configured fault requires the read to fail. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    assertEquals("read after release", 0, closes.get());
                    if (fault == Fault.READ) throw new IOException("fixture read");
                    return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                    .slice()
                                    .asReadOnlyBuffer());
                }

                /** Closes the source or raises its configured close failure. */
                @Override
                public void close() throws IOException {
                    closes.incrementAndGet();
                    if (fault == Fault.CLOSE) throw new IOException("fixture close");
                }
            };
        }

        /** Checks that the expected lease and source resources have been released. */
        void assertReleased() {
            assertEquals(1, opens.get());
            assertEquals(1, closes.get());
        }
    }
}
