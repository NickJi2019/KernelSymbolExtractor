package io.github.nickji2019.kernelsymbolextractor.cli;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SnapshotSourcesTest {
    @TempDir Path directory;

    @Test void shortAndZeroTransfersStillCopyEveryByte() throws Exception {
        byte[] bytes = new byte[200003];
        new Random(17).nextBytes(bytes);
        Path output = directory.resolve("output");
        try (var source = new FragmentedSource(bytes);
                var target = FileChannel.open(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            SnapshotSources.copy(source, target);
            assertTrue(source.transfers > 2);
            assertTrue(source.reads > 0);
        }
        assertArrayEquals(bytes, Files.readAllBytes(output));
    }

    @Test void zeroReadIsAFailureAndInterruptedTransferPreservesCancellation() throws Exception {
        try (var source = new FragmentedSource(new byte[] {1});
                var target = FileChannel.open(directory.resolve("output"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            source.stalled = true;
            assertEquals("input.no_progress", assertThrows(IOException.class,
                    () -> SnapshotSources.copy(source, target)).getMessage());
            source.stalled = false;
            source.interrupt = true;
            int reads = source.reads;
            try {
                assertThrows(InterruptedIOException.class, () -> SnapshotSources.copy(source, target));
                assertTrue(Thread.currentThread().isInterrupted());
                assertEquals(reads, source.reads);
            } finally { Thread.interrupted(); }
        }
    }

    @Test void emptyFilesAndInputsBeyondBothFormerQuotasRemainComplete() throws Exception {
        Path empty = Files.createFile(directory.resolve("empty"));
        Path large = directory.resolve("large");
        long last = 512L * 1024 * 1024;
        try (var file = FileChannel.open(large, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            file.write(ByteBuffer.wrap(new byte[] {17}), 0);
            file.write(ByteBuffer.wrap(new byte[] {42}), last);
        }
        Map<String, Path> inputs = new LinkedHashMap<>();
        inputs.put("empty", empty);
        inputs.put("first", large);
        inputs.put("second", large);
        List<Path> snapshots;
        try (var owner = SnapshotSources.capture(inputs)) {
            snapshots = List.copyOf(owner.sources().values());
            assertEquals(0, Files.size(owner.sources().get("empty")));
            assertNotEquals(owner.sources().get("first"), owner.sources().get("second"));
            for (String id : List.of("first", "second")) {
                assertEquals(last + 1, Files.size(owner.sources().get(id)));
                assertEquals(-1, Files.mismatch(large, owner.sources().get(id)));
            }
        }
        for (Path snapshot : snapshots) assertFalse(Files.exists(snapshot));
    }

    @Test void acquisitionFailureAndCancellationRemoveAllPrivateSnapshots() throws Exception {
        Path good = Files.write(directory.resolve("good"), new byte[] {1, 2, 3});
        Set<Path> before = snapshotDirectories();
        Map<String, Path> inputs = new LinkedHashMap<>();
        inputs.put("good", good);
        inputs.put("missing", directory.resolve("missing"));
        assertThrows(IOException.class, () -> SnapshotSources.capture(inputs));
        assertEquals(before, snapshotDirectories());
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> SnapshotSources.capture(Map.of("good", good)));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
        assertEquals(before, snapshotDirectories());
    }

    private static Set<Path> snapshotDirectories() throws IOException {
        try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return new HashSet<>(files.filter(p -> p.getFileName().toString().startsWith("kse-input-")).toList());
        }
    }

    /** A size-zero provider with deterministic short/zero transfers and I/O failure controls. */
    private static final class FragmentedSource extends FileChannel {
        final byte[] bytes;
        int transfers, reads;
        boolean stalled, interrupt;
        FragmentedSource(byte[] bytes) { this.bytes = bytes; }
        @Override public long transferTo(long position, long count, WritableByteChannel target) throws IOException {
            transfers++;
            if (interrupt) { Thread.currentThread().interrupt(); return 0; }
            if (stalled || transfers % 2 == 1 || position >= bytes.length) return 0;
            int size = (int) Math.min(13, bytes.length - position);
            return target.write(ByteBuffer.wrap(bytes, (int) position, size));
        }
        @Override public int read(ByteBuffer target, long position) {
            reads++;
            if (stalled) return 0;
            if (position >= bytes.length) return -1;
            int size = (int) Math.min(target.remaining(), bytes.length - position);
            target.put(bytes, (int) position, size);
            return size;
        }
        @Override public long size() { return 0; }
        @Override protected void implCloseChannel() {}
        @Override public int read(ByteBuffer b) { throw new UnsupportedOperationException(); }
        @Override public long read(ByteBuffer[] b, int o, int n) { throw new UnsupportedOperationException(); }
        @Override public int write(ByteBuffer b) { throw new UnsupportedOperationException(); }
        @Override public int write(ByteBuffer b, long p) { throw new UnsupportedOperationException(); }
        @Override public long write(ByteBuffer[] b, int o, int n) { throw new UnsupportedOperationException(); }
        @Override public long position() { throw new UnsupportedOperationException(); }
        @Override public FileChannel position(long p) { throw new UnsupportedOperationException(); }
        @Override public FileChannel truncate(long n) { throw new UnsupportedOperationException(); }
        @Override public void force(boolean m) { throw new UnsupportedOperationException(); }
        @Override public long transferFrom(ReadableByteChannel s, long p, long n) { throw new UnsupportedOperationException(); }
        @Override public MappedByteBuffer map(MapMode m, long p, long n) { throw new UnsupportedOperationException(); }
        @Override public FileLock lock(long p, long n, boolean s) { throw new UnsupportedOperationException(); }
        @Override public FileLock tryLock(long p, long n, boolean s) { throw new UnsupportedOperationException(); }
    }
}
