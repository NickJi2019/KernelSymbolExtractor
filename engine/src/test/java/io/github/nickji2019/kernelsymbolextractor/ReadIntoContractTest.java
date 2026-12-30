package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.internal.input.JdkSources;
import io.github.nickji2019.kernelsymbolextractor.internal.session.*;
import java.io.IOException;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadIntoContractTest {
    @Test void heapDirectAndReadOnlyWindowsFillAcrossChunksWithoutChangingSourceState() throws Exception {
        int length = KernelResource.MAX_READ_BYTES + 7;
        byte[] expected = new byte[length];
        new Random(19).nextBytes(expected);
        for (boolean direct : List.of(false, true)) {
            ByteBuffer input = direct ? ByteBuffer.allocateDirect(length + 6) : ByteBuffer.allocate(length + 6);
            input.position(3).put(expected).limit(length + 3).position(3).mark();
            input.order(ByteOrder.LITTLE_ENDIAN);
            for (boolean readOnly : List.of(false, true)) {
                ByteBuffer selected = readOnly ? input.asReadOnlyBuffer() : input;
                try (var lease = JdkSources.from(selected).openRead()) {
                    ByteBuffer destination = ByteBuffer.allocate(length + 4);
                    destination.position(2).limit(length + 2).mark();
                    lease.readInto(0, destination);
                    assertEquals(length + 2, destination.position());
                    assertEquals(length + 2, destination.limit());
                    assertEquals(2, destination.reset().position());
                    assertArrayEquals(expected, Arrays.copyOfRange(destination.array(), 2, length + 2));
                    assertEquals(3, selected.position());
                    assertEquals(length + 3, selected.limit());
                    assertThrows(ReadOnlyBufferException.class,
                            () -> lease.readInto(0, ByteBuffer.allocate(1).asReadOnlyBuffer()));
                    assertThrows(IllegalArgumentException.class,
                            () -> lease.readInto(length, ByteBuffer.allocate(1)));
                    assertThrows(IllegalArgumentException.class,
                            () -> lease.readInto(Long.MAX_VALUE, ByteBuffer.allocate(1)));
                }
            }
            assertEquals(3, input.reset().position());
            assertEquals(ByteOrder.LITTLE_ENDIAN, input.order());
        }
    }

    @Test void readerFailureLeavesOnlyCompletedChunksAdvancedAndPreservesErrorKinds() {
        int chunk = KernelResource.MAX_READ_BYTES;
        for (String fault : List.of("io", "short", "cancel", "runtime")) {
            AtomicInteger calls = new AtomicInteger();
            var lease = new ArtifactSource.ReadLease() {
                @Override public long size() { return chunk + 8L; }
                @Override public ByteBuffer readFully(long offset, int count) { throw new AssertionError("unexpected allocation path"); }
                @Override public void readInto(long offset, ByteBuffer target) throws IOException {
                    calls.incrementAndGet();
                    if (offset == 0) { target.position(target.limit()); return; }
                    target.put((byte) 77);
                    switch (fault) {
                        case "io" -> throw new IOException("read failed");
                        case "runtime" -> throw new IllegalStateException("bad source");
                        case "cancel" -> { target.position(target.limit()); Thread.currentThread().interrupt(); }
                    }
                }
                @Override public void close() {}
            };
            SourceReader reader = SourceReader.Companion.fromLease(lease, new OperationCheckpoint());
            ByteBuffer target = ByteBuffer.allocate(chunk + 12);
            target.position(2).limit(chunk + 10).mark();
            Class<? extends RuntimeException> kind = switch (fault) {
                case "io" -> OptionalReadFailed.class;
                case "cancel" -> OperationStop.class;
                default -> InputFailed.class;
            };
            try {
                assertThrows(kind, () -> reader.readInto(0, target));
                assertEquals(2, calls.get());
                assertEquals(chunk + 2, target.position());
                assertEquals(chunk + 10, target.limit());
                assertEquals((byte) 77, target.get(chunk + 2));
                assertEquals(2, target.reset().position());
                assertEquals(fault.equals("cancel"), Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
        }
    }

    @Test void preparedFillKeepsContractFailuresAndReleasesItsBorrow() throws Exception {
        AtomicInteger mode = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        var root = KernelSource.arm64Image(ByteBuffer.allocate(16));
        var origin = new ResourceOrigin(root, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
                UInt64.fromBits(0), UInt64.fromBits(16), List.of(), List.of());
        PreparedResources owner = PreparedResourcesAccess.create(List.of(), 16,
                (offset, count) -> { throw new AssertionError("unexpected read result"); },
                (offset, target) -> {
                    if (mode.get() == 1) { target.put((byte) 9); return; }
                    while (target.hasRemaining()) target.put((byte) 42);
                }, List.of(closes::incrementAndGet));
        Arm64Image image = PreparedResourcesAccess.addArm64Image(owner, origin, 16,
                UInt64.fromBits(16), Endianness.LITTLE, 0);
        try (owner; var borrow = PreparedResourcesAccess.borrow(List.of(image))) {
            SourceReader reader = SourceReader.Companion.fromPrepared(borrow, image, new OperationCheckpoint());
            ByteBuffer target = ByteBuffer.allocate(8);
            reader.readInto(0, target);
            assertEquals(8, target.position());
            assertArrayEquals(new byte[] {42,42,42,42,42,42,42,42}, target.array());
            mode.set(1);
            target.clear();
            assertThrows(InputFailed.class, () -> reader.readInto(0, target));
            assertEquals(0, target.position());
            assertEquals((byte) 9, target.get(0));
            Thread.currentThread().interrupt();
            try { assertThrows(OperationStop.class, () -> reader.readInto(0, target)); }
            finally { Thread.interrupted(); }
        }
        assertEquals(1, closes.get());
        assertThrows(IllegalStateException.class, () -> image.readFully(0, 1));
    }
}
