package io.github.nickji2019.kernelsymbolextractor.internal.input;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** JDK adapters with a shared exact-range and interruption contract. */
public final class JdkSources {
    private JdkSources() {}

    private static void checkpoint() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("call.cancelled");
    }

    private static void range(long size, long offset, int count) {
        if (offset < 0 || count < 1 || offset > size || count > size - offset)
            throw new IllegalArgumentException("read range");
    }

    public static ArtifactSource from(ByteBuffer bytes) {
        ByteBuffer window = ModelSupport.require(bytes, "bytes").slice().asReadOnlyBuffer();
        return () -> new ArtifactSource.ReadLease() {
            private boolean closed;
            private void check() throws IOException {
                checkpoint();
                if (closed) throw new IOException("resource.closed");
            }
            @Override public long size() { return window.remaining(); }
            @Override public ByteBuffer readFully(long offset, int length) throws IOException {
                check();
                range(size(), offset, length);
                if (length > KernelResource.MAX_READ_BYTES) throw new IllegalArgumentException("read range");
                ByteBuffer part = window.duplicate();
                part.position((int) offset).limit((int) offset + length);
                return part.slice().asReadOnlyBuffer();
            }
            @Override public void readInto(long offset, ByteBuffer destination) throws IOException {
                check();
                range(size(), offset, destination.remaining());
                ByteBuffer part = window.duplicate();
                part.position((int) offset);
                while (destination.hasRemaining()) {
                    check();
                    int length = Math.min(destination.remaining(), KernelResource.MAX_READ_BYTES);
                    part.limit(part.position() + length);
                    destination.put(part);
                }
                checkpoint();
            }
            @Override public void close() { closed = true; }
        };
    }

    public static ArtifactSource from(Path path) {
        ModelSupport.require(path, "path");
        return () -> {
            checkpoint();
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            final long size;
            try {
                size = channel.size();
                checkpoint();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteBuffer readFully(long offset, int length) throws IOException {
                    range(size, offset, length);
                    if (length > KernelResource.MAX_READ_BYTES) throw new IllegalArgumentException("read range");
                    ByteBuffer result = ByteBuffer.allocate(length);
                    readInto(offset, result);
                    return result.flip().asReadOnlyBuffer();
                }
                @Override public void readInto(long offset, ByteBuffer destination) throws IOException {
                    range(size, offset, destination.remaining());
                    int initial = destination.position();
                    while (destination.hasRemaining()) {
                        checkpoint();
                        int n = channel.read(destination, offset + destination.position() - initial);
                        if (n <= 0) throw new IOException(n < 0 ? "resource.unexpected_eof" : "resource.read_no_progress");
                    }
                    checkpoint();
                }
                @Override public void close() throws IOException { channel.close(); }
            };
            } catch (Throwable failure) {
                try { channel.close(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        };
    }
}
