/*
 * Defines an input artifact source and its bounded byte-reading contract.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import java.io.IOException;

/** Opens read access to data prepared by the caller.
 * High-level extraction may call source methods on library threads. Keep supporting resources
 * available until the synchronous call returns or the asynchronous task becomes terminal.
 * Submission does not snapshot bytes: a lease pins them when openRead runs.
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
     * A fixed-length view of one fixed logical byte sequence for the entire lease lifetime.
     * Re-reading any range must return the same bytes, and overlapping reads must agree byte for
     * byte with that sequence. A source backed by mutable data must pin a version or otherwise
     * prevent changes from becoming visible through this lease; if it cannot, {@link
     * ArtifactSource#openRead()} must fail rather than return an unstable view. Each fresh lease is
     * stable independently; separate leases need not expose the same version. Every operation must
     * preserve the calling thread's interrupt flag.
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
         * inside the lease and length must be in 1..ByteChunk.MAX_BYTES.
         *
         * @param offset the nonnegative offset within this lease
         * @param length the number of bytes requested
         * @return an owned block with exactly length bytes
         * @throws IOException if the full range cannot be read
         */
        ByteChunk readFully(long offset, int length) throws IOException;

        /**
         * Releases this lease.
         *
         * @throws IOException if the lease could not be released cleanly
         */
        @Override
        void close() throws IOException;
    }
}
