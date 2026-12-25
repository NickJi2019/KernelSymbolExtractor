package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

/** Host-only checks using in-memory boot containers, without vendor artifacts. */
public final class AndroidBootResourceTest {
    private static final int PAGE = 4096;

    private static byte[] image() {
        var image = ByteBuffer.allocate(257).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, image.capacity());
        image.position(56);
        image.put(new byte[] {'A', 'R', 'M', 'd'});
        for (int i = 64; i < image.capacity(); i++) image.put(i, (byte) (i % 97));
        return image.array();
    }

    private static byte[] gzip(byte[] input) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(out)) { gzip.write(input); }
        return out.toByteArray();
    }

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

    private enum Fault { NONE, OPEN, READ, CLOSE }

    private static final class Input implements ArtifactSource {
        private final byte[] bytes;
        private final Fault fault;
        private final AtomicInteger opens = new AtomicInteger();
        private final AtomicInteger closes = new AtomicInteger();

        Input(byte[] bytes) { this(bytes, Fault.NONE); }

        Input(byte[] bytes, Fault fault) {
            this.bytes = bytes;
            this.fault = fault;
        }

        @Override public ReadLease openRead() throws IOException {
            opens.incrementAndGet();
            if (fault == Fault.OPEN) throw new IOException("fixture open");
            return new ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) throws IOException {
                    assertEquals("read after release", 0, closes.get());
                    if (fault == Fault.READ) throw new IOException("fixture read");
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() throws IOException {
                    closes.incrementAndGet();
                    if (fault == Fault.CLOSE) throw new IOException("fixture close");
                }
            };
        }

        void assertReleased() {
            assertEquals(1, opens.get());
            assertEquals(1, closes.get());
        }
    }

    private static PreparedResources prepare(KernelSource source) {
        var outcome = KernelResources.prepare(source);
        if (outcome instanceof PreparationOutcome.Ready ready) return ready.resources();
        throw new AssertionError(outcome);
    }

    private static KernelSource versions(Input... inputs) {
        var next = new AtomicInteger();
        return KernelSource.androidBoot(() -> inputs[next.getAndIncrement()].openRead());
    }

    private static Arm64Image view(PreparedResources owner, KernelSource source) {
        assertEquals(1, owner.resources().size());
        var image = (Arm64Image) owner.resources().get(0);
        assertSame(source.source(), image.origin().root());
        return image;
    }

    private static void assertContents(Arm64Image image, byte[] expected) throws IOException {
        assertEquals(expected.length, image.size());
        assertEquals(ByteBuffer.wrap(expected), image.readFully(0, expected.length).asReadOnlyBuffer());
        assertEquals(ByteBuffer.wrap(expected, 63, 8), image.readFully(63, 8).asReadOnlyBuffer());
    }

    @Test public void closingOlderRawViewLeavesNewVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.ARM64_IMAGE, true);
    }

    @Test public void closingNewerRawViewLeavesOlderVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.ARM64_IMAGE, false);
    }

    @Test public void closingOlderRawViewLeavesGzipVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.GZIP, true);
    }

    @Test public void closingNewerGzipViewLeavesOlderVersionReadable() throws Exception {
        verifyOverlappingVersions(DetectedFormat.GZIP, false);
    }

    private static void verifyOverlappingVersions(DetectedFormat newerFormat, boolean closeOlderFirst)
            throws Exception {
        byte[] original = image();
        byte[] updated = original.clone();
        updated[64] ^= 0x55;
        var older = new Input(boot(4, original));
        var newer = new Input(boot(4, newerFormat == DetectedFormat.GZIP ? gzip(updated) : updated));
        var source = versions(older, newer);
        ByteChunk retained;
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
        assertEquals(ByteBuffer.wrap(closeOlderFirst ? original : updated, 63, 8), retained.asReadOnlyBuffer());
        older.assertReleased();
        newer.assertReleased();
    }

    @Test public void failedOpenDoesNotInvalidateExistingLease() throws Exception {
        verifyPreparationFailure(Fault.OPEN, "resource.open_failed");
    }

    @Test public void failedReadReleasesOnlyTheFailedLease() throws Exception {
        verifyPreparationFailure(Fault.READ, "resource.read_failed");
    }

    private static void verifyPreparationFailure(Fault fault, String code) throws Exception {
        byte[] expected = image();
        var first = new Input(boot(3, expected));
        var failing = new Input(boot(3, expected), fault);
        var retry = new Input(boot(3, expected));
        var source = versions(first, failing, retry);
        try (var owner = prepare(source)) {
            var active = view(owner, source);
            var outcome = KernelResources.prepare(source);
            if (!(outcome instanceof PreparationOutcome.Failed failure)) throw new AssertionError(outcome);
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

    @Test public void failedCloseIsRecordedOnlyByItsOwner() throws Exception {
        byte[] expected = image();
        var first = new Input(boot(4, expected));
        var failing = new Input(boot(4, expected), Fault.CLOSE);
        var retry = new Input(boot(4, expected));
        var source = versions(first, failing, retry);
        try (var owner = prepare(source)) {
            var active = view(owner, source);
            var other = prepare(source);
            var failure = assertThrows(IOException.class, () -> {
                try (other) { assertContents(view(other, source), expected); }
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

    @Test public void rawV3() throws Exception { verifyBoot(3, false); }
    @Test public void gzipV3() throws Exception { verifyBoot(3, true); }
    @Test public void rawV4() throws Exception { verifyBoot(4, false); }
    @Test public void gzipV4() throws Exception { verifyBoot(4, true); }

    private static void verifyBoot(int version, boolean compressed) throws Exception {
        var expected = image();
        var payload = compressed ? gzip(expected) : expected;
        var input = new Input(boot(version, payload));
        var query = FactQuery.typeSize("SyntheticExample");
        var request = AnalysisRequest.of(query);
        Arm64Image image;
        CombinedFactReport report;
        try (var owner = prepare(KernelSource.androidBoot(input))) {
            assertEquals(1, owner.resources().size());
            image = (Arm64Image) owner.resources().get(0);
            assertEquals(expected.length, image.size());
            byte[] actual = new byte[expected.length];
            image.readFully(0, actual.length).asReadOnlyBuffer().get(actual);
            assertArrayEquals(expected, actual);
            var origin = image.origin();
            assertSame(input, origin.root());
            assertEquals(DetectedFormat.ANDROID_BOOT, origin.format());
            assertEquals(PAGE, origin.sourceOffset().toBits());
            assertEquals(payload.length, origin.sourceLength().toBits());
            assertEquals(compressed ? 2 : 1, origin.mappings().size());
            assertEquals(new CoordinateMapping.Exact(UInt64.fromBits(PAGE), UInt64.fromBits(0),
                    UInt64.fromBits(payload.length)), origin.mappings().get(0));
            if (compressed) {
                assertEquals(new CoordinateMapping.ContainerRangeOnly(UInt64.fromBits(0),
                        UInt64.fromBits(payload.length)), origin.mappings().get(1));
            }
            var outcome = AndroidKernelExtractors.analyzer().analyzePrepared(request, owner.resources());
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
        if (!(retry instanceof ExtractionOutcome.Rejected<?> rejected)) throw new AssertionError(retry);
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        input.assertReleased();
    }

    @Test public void truncatedKernelIsCorrupt() throws IOException {
        var content = image();
        var truncated = Arrays.copyOf(boot(4, content), PAGE + content.length - 1);
        verifyUnavailable(truncated, SourceState.SOURCE_CORRUPT, "input.boot_corrupt");
    }

    @Test public void unsupportedVersionDoesNotExposeThePayload() throws IOException {
        verifyUnavailable(boot(5, image()), SourceState.FORMAT_UNSUPPORTED, "input.format_unsupported");
    }

    private static void verifyUnavailable(byte[] bytes, SourceState state, String code) throws IOException {
        var input = new Input(bytes);
        try (var owner = prepare(KernelSource.androidBoot(input))) {
            assertTrue(owner.resources().isEmpty());
            assertEquals(1, owner.attempts().size());
            var attempt = owner.attempts().get(0);
            assertSame(input, attempt.root());
            assertEquals(state, attempt.state());
            assertEquals(code, attempt.code().value());
        }
        input.assertReleased();
    }
}
