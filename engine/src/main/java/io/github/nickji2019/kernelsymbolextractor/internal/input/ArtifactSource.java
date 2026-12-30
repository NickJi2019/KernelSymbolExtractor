/*
 * Defines an input artifact source and its bounded byte-reading contract.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.input;

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;

import java.nio.ByteBuffer;

import java.io.IOException;

/** Opens read access to data prepared by the caller.
 * High-level extraction may call source methods on library threads. Keep supporting resources
 * available until the synchronous call returns or the asynchronous task becomes terminal.
 * Neither submission nor opening a lease snapshots the bytes. The input owner must keep contents
 * stable while readers use them; a file lease captures only its handle and length.
 * Distinct source objects sharing unsafe external state must be isolated by the caller, or used
 * with concurrency one. The same source object is serialized within a high-level task;
 * separate tasks require caller coordination.
 */
public interface ArtifactSource {
    /**
     * Opens a fresh, independently closeable lease. The source releases any resources it acquired
     * if this method fails before returning the lease. Implementations must bound the time their
     * operations wait for I/O and preserve the calling thread's interrupt flag when interrupted.
     *
     * @return the read lease for this call
     * @throws IOException if read access or a stable lease cannot be opened
     */
    ReadLease openRead() throws IOException;

    /**
     * A fixed-length borrowed view. Memory and file contents must remain unchanged while a
     * consumer uses the lease. A file lease captures the open handle and length, not a snapshot.
     * Internal read results may alias this storage and must not escape its lifetime. Every
     * operation preserves the calling thread's interrupt flag.
     */
    interface ReadLease extends AutoCloseable {
        /**
         * Reports the source length for the lifetime of this lease.
         *
         * @return the fixed number of readable bytes
         */
        long size();

        /**
         * Reads exactly length bytes at the requested position. Offsets and lengths must stay
         * inside the lease and length must be in 1..KernelResource.MAX_READ_BYTES.
         *
         * @param offset the nonnegative offset within this lease
         * @param length the number of bytes requested
         * @return a read-only borrowed window with exactly length bytes
         * @throws IOException if the full range cannot be read
         */
        ByteBuffer readFully(long offset, int length) throws IOException;

        /** Fills exactly the destination window. */
        default void readInto(long offset, ByteBuffer destination) throws IOException {
            while (destination.hasRemaining()) {
                int count = Math.min(destination.remaining(), KernelResource.MAX_READ_BYTES);
                ByteBuffer block = readFully(offset, count);
                if (block == null || block.remaining() != count) throw new IllegalStateException("input.source_contract");
                destination.put(block.duplicate());
                offset = Math.addExact(offset, count);
            }
        }

        /**
         * Releases this lease.
         *
         * @throws IOException if the lease could not be released cleanly
         */
        @Override
        void close() throws IOException;
    }
}
