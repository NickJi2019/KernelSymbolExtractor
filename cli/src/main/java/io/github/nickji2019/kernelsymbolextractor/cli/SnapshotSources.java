/*
 * Copies CLI inputs into temporary snapshots so analysis sees stable bytes and can close all
 * active leases deterministically.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/**
 * Owns stable private disk snapshots. Prepared owners must close before these files are deleted.
 */
final class SnapshotSources implements AutoCloseable {
    /** Represents a failure while cleaning up captured input snapshots. */
    static final class CleanupFailure extends IOException {
        /** Creates a cleanup failure retaining the underlying I/O cause. */
        CleanupFailure(IOException cause) {
            super("input.cleanup_failed", cause);
        }
    }

    private static final long TRANSFER_CHUNK_BYTES = 8L * 1024 * 1024;
    private final Path directory;
    private final Map<String, Path> sources = new LinkedHashMap<>();
    private final List<Path> files = new ArrayList<>();
    private boolean closed;

    /** Creates an owner for the temporary snapshot directory. */
    private SnapshotSources(Path directory) {
        this.directory = directory;
    }

    /**
     * Copies each bound input into a private snapshot owned until this scope closes.
     */
    static SnapshotSources capture(Map<String, Path> bindings) throws IOException {
        SnapshotSources owner = new SnapshotSources(Files.createTempDirectory("kse-input-"));
        try {
            for (var binding : bindings.entrySet()) {
                checkpoint();
                Path input = binding.getValue();
                if (!Files.isRegularFile(input))
                    throw new IOException("input.regular_file_required");
                Path file = Files.createTempFile(owner.directory, "source-", ".bin");
                owner.files.add(file);
                try (var in = FileChannel.open(input, StandardOpenOption.READ);
                        var out = FileChannel.open(file, StandardOpenOption.WRITE)) {
                    copy(in, out);
                }
                owner.sources.put(binding.getKey(), file);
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

    /** Copies through EOF; a short or zero transfer is not itself an EOF indication. */
    static void copy(FileChannel in, FileChannel out) throws IOException {
        long position = 0;
        ByteBuffer buffer = null;
        while (true) {
            checkpoint();
            long transferred = in.transferTo(position, TRANSFER_CHUNK_BYTES, out);
            if (transferred > 0) {
                position = advance(position, transferred);
                continue;
            }
            checkpoint();
            // Some providers cannot transfer directly, and virtual regular files may report size 0.
            if (buffer == null) buffer = ByteBuffer.allocate(65536);
            buffer.clear();
            int read = in.read(buffer, position);
            if (read < 0) return;
            if (read == 0) throw new IOException("input.no_progress");
            buffer.flip();
            while (buffer.hasRemaining()) {
                checkpoint();
                if (out.write(buffer) == 0) throw new IOException("input.no_progress");
            }
            position = advance(position, read);
        }
    }

    private static long advance(long position, long count) throws IOException {
        try {
            return Math.addExact(position, count);
        } catch (ArithmeticException overflow) {
            throw new IOException("input.invalid_range", overflow);
        }
    }

    /** Returns the private snapshot paths keyed by the declared source identifiers. */
    Map<String, Path> sources() {
        return Collections.unmodifiableMap(sources);
    }

    /**
     * Checks for cancellation and throws an interrupted I/O exception when the caller is
     * interrupted.
     */
    static void checkpoint() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("call.cancelled");
    }

    /** Deletes private files and the snapshot directory, aggregating cleanup failures. */
    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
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
