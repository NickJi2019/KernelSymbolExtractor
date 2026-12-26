package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Owns stable disk snapshots and every lease opened against them. No caller path enters the model. */
final class SnapshotSources implements AutoCloseable {
    static final class CleanupFailure extends IOException {
        CleanupFailure(IOException cause) { super("input.cleanup_failed", cause); }
    }
    static final long PER_SOURCE = 512L * 1024 * 1024, TOTAL = 1024L * 1024 * 1024;
    private final Path directory;
    private final Map<String, ArtifactSource> sources = new LinkedHashMap<>();
    private final List<Path> files = new ArrayList<>();
    private final Set<Lease> leases = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean closed;
    private SnapshotSources(Path directory) { this.directory = directory; }
    static SnapshotSources capture(Map<String, Path> bindings) throws IOException {
        SnapshotSources owner = new SnapshotSources(Files.createTempDirectory("kse-input-"));
        try {
            long total = 0;
            for (var binding : bindings.entrySet()) {
                checkpoint();
                Path input = binding.getValue();
                if (!Files.isRegularFile(input)) throw new IOException("input.regular_file_required");
                Path file = Files.createTempFile(owner.directory, "source-", ".bin"); owner.files.add(file);
                long size = 0;
                try (var in = FileChannel.open(input, StandardOpenOption.READ);
                     var out = FileChannel.open(file, StandardOpenOption.WRITE)) {
                    ByteBuffer buffer = ByteBuffer.allocate(65536);
                    while (true) {
                        checkpoint(); buffer.clear(); int read = in.read(buffer);
                        if (read < 0) break;
                        if (read == 0) throw new IOException("input.no_progress");
                        if (read > PER_SOURCE - size || read > TOTAL - total) throw new IOException("input.byte_limit");
                        size += read; total += read; buffer.flip();
                        while (buffer.hasRemaining()) { checkpoint(); if (out.write(buffer) == 0) throw new IOException("input.no_progress"); }
                    }
                }
                long length = size;
                owner.sources.put(binding.getKey(), () -> owner.open(file, length));
            }
            return owner;
        } catch (Throwable failure) {
            try { owner.close(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
    Map<String, ArtifactSource> sources() { return Collections.unmodifiableMap(sources); }
    private synchronized Lease open(Path path, long length) throws IOException {
        checkpoint(); if (closed) throw new IOException("input.closed");
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        Lease lease = new Lease(channel, length); leases.add(lease); return lease;
    }
    static void checkpoint() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("call.cancelled");
    }
    private final class Lease implements ArtifactSource.ReadLease {
        private final FileChannel channel;
        private final long length;
        private boolean released;
        Lease(FileChannel channel, long length) { this.channel = channel; this.length = length; }
        public long size() { return length; }
        public ByteChunk readFully(long offset, int count) throws IOException {
            checkpoint();
            if (count < 1 || count > ByteChunk.MAX_BYTES || offset < 0 || offset > length - count)
                throw new IOException("input.range");
            ByteBuffer buffer = ByteBuffer.allocate(count);
            while (buffer.hasRemaining()) {
                checkpoint();
                int read = channel.read(buffer, offset + buffer.position());
                if (read <= 0) throw new IOException("input.short_read");
            }
            return ByteChunk.copyOf(buffer.flip().asReadOnlyBuffer());
        }
        public void close() throws IOException {
            synchronized (SnapshotSources.this) {
                if (released) return;
                try { channel.close(); } finally { released = true; leases.remove(this); }
            }
        }
    }
    @Override public synchronized void close() throws IOException {
        if (closed) return; closed = true;
        IOException failure = null;
        for (Lease lease : List.copyOf(leases)) try { lease.close(); } catch (IOException e) { failure = add(failure, e); }
        for (Path file : files) try { Files.deleteIfExists(file); } catch (IOException e) { failure = add(failure, e); }
        try { Files.deleteIfExists(directory); } catch (IOException e) { failure = add(failure, e); }
        if (failure != null) throw new CleanupFailure(failure);
    }
    static IOException add(IOException primary, IOException next) { if (primary == null) return next; primary.addSuppressed(next); return primary; }
}
