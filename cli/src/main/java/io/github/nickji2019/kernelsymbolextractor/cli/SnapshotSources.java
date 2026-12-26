/*
 * Copies CLI inputs into temporary snapshots so analysis sees stable bytes and can close all
 * active leases deterministically.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.api.resource.*;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/**
 * Owns stable disk snapshots and every lease opened against them. No caller path enters the model.
 */
final class SnapshotSources implements AutoCloseable {
    /** Represents a failure while cleaning up captured input snapshots. */
    static final class CleanupFailure extends IOException {
        /** Creates a cleanup failure retaining the underlying I/O cause. */
        CleanupFailure(IOException cause) {
            super("input.cleanup_failed", cause);
        }
    }

    static final long PER_SOURCE = 512L * 1024 * 1024, TOTAL = 1024L * 1024 * 1024;
    private final Path directory;
    private final Map<String, ArtifactSource> sources = new LinkedHashMap<>();
    private final List<Path> files = new ArrayList<>();
    private final Set<Lease> leases = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean closed;

    /** Creates an owner for the temporary snapshot directory. */
    private SnapshotSources(Path directory) {
        this.directory = directory;
    }

    /**
     * Copies each bound input into a private snapshot and returns artifact sources backed by those
     * copies.
     */
    static SnapshotSources capture(Map<String, Path> bindings) throws IOException {
        SnapshotSources owner = new SnapshotSources(Files.createTempDirectory("kse-input-"));
        try {
            long total = 0;
            for (var binding : bindings.entrySet()) {
                checkpoint();
                Path input = binding.getValue();
                if (!Files.isRegularFile(input))
                    throw new IOException("input.regular_file_required");
                Path file = Files.createTempFile(owner.directory, "source-", ".bin");
                owner.files.add(file);
                long size = 0;
                try (var in = FileChannel.open(input, StandardOpenOption.READ);
                        var out = FileChannel.open(file, StandardOpenOption.WRITE)) {
                    ByteBuffer buffer = ByteBuffer.allocate(65536);
                    while (true) {
                        checkpoint();
                        buffer.clear();
                        int read = in.read(buffer);
                        if (read < 0) break;
                        if (read == 0) throw new IOException("input.no_progress");
                        if (read > PER_SOURCE - size || read > TOTAL - total)
                            throw new IOException("input.byte_limit");
                        size += read;
                        total += read;
                        buffer.flip();
                        while (buffer.hasRemaining()) {
                            checkpoint();
                            if (out.write(buffer) == 0) throw new IOException("input.no_progress");
                        }
                    }
                }
                long length = size;
                owner.sources.put(binding.getKey(), () -> owner.open(file, length));
            }
            return owner;
        } catch (Throwable failure) {
            try {
                owner.close();
            } catch (Throwable cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** Returns the artifact sources backed by the captured snapshots. */
    Map<String, ArtifactSource> sources() {
        return Collections.unmodifiableMap(sources);
    }

    /** Opens and tracks a bounded lease on the specified snapshot file. */
    private synchronized Lease open(Path path, long length) throws IOException {
        checkpoint();
        if (closed) throw new IOException("input.closed");
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        Lease lease = new Lease(channel, length);
        leases.add(lease);
        return lease;
    }

    /**
     * Checks for cancellation and throws an interrupted I/O exception when the caller is
     * interrupted.
     */
    static void checkpoint() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("call.cancelled");
    }

    /** Provides a bounded read lease over one captured snapshot file. */
    private final class Lease implements ArtifactSource.ReadLease {
        private final FileChannel channel;
        private final long length;
        private boolean released;

        /** Creates a lease over the channel with the captured file length. */
        Lease(FileChannel channel, long length) {
            this.channel = channel;
            this.length = length;
        }

        /** Returns the fixed snapshot length exposed by this lease. */
        public long size() {
            return length;
        }

        /** Reads the requested snapshot range, checking cancellation and bounds. */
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

        /** Closes the snapshot channel and reports any close failure. */
        public void close() throws IOException {
            synchronized (SnapshotSources.this) {
                if (released) return;
                try {
                    channel.close();
                } finally {
                    released = true;
                    leases.remove(this);
                }
            }
        }
    }

    /** Closes all leases and deletes the snapshot directory, aggregating cleanup failures. */
    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
        for (Lease lease : List.copyOf(leases))
            try {
                lease.close();
            } catch (IOException e) {
                failure = add(failure, e);
            }
        for (Path file : files)
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                failure = add(failure, e);
            }
        try {
            Files.deleteIfExists(directory);
        } catch (IOException e) {
            failure = add(failure, e);
        }
        if (failure != null) throw new CleanupFailure(failure);
    }

    /** Adds a later cleanup error as suppressed on the primary I/O failure. */
    static IOException add(IOException primary, IOException next) {
        if (primary == null) return next;
        primary.addSuppressed(next);
        return primary;
    }
}
