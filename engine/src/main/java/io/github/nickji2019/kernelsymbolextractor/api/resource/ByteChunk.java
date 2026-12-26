/*
 * Provides immutable bytes returned from a bounded resource read.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.nio.ByteBuffer;

/** An immutable block of data from a bounded positional read. */
public final class ByteChunk {
    /** The maximum number of bytes permitted in one byte chunk. */
    public static final int MAX_BYTES = 1_048_576;

    private final ByteBuffer bytes;

    /** Copies the supplied bytes into an immutable chunk. */
    private ByteChunk(ByteBuffer bytes) {
        this.bytes = bytes;
    }

    /**
     * Copies the remaining bytes of a read-only view without altering its position or limit. The
     * caller keeps this window stable during the copy.
     *
     * @param readOnlyWindow the source window
     * @return an immutable block with its own storage
     * @throws IllegalArgumentException if the window is writable or the size is out of bounds
     */
    public static ByteChunk copyOf(ByteBuffer readOnlyWindow) {
        ByteBuffer input = ModelSupport.require(readOnlyWindow, "readOnlyWindow").duplicate();
        if (!input.isReadOnly()) {
            throw new IllegalArgumentException("readOnlyWindow must be read-only");
        }
        int length = input.remaining();
        if (length < 1 || length > MAX_BYTES) {
            throw new IllegalArgumentException("readOnlyWindow length is outside the block limit");
        }

        ByteBuffer copy = ByteBuffer.allocate(length);
        copy.put(input);
        copy.flip();
        return new ByteChunk(copy.asReadOnlyBuffer());
    }

    /**
     * Reports how much data this chunk exposes.
     *
     * @return the number of bytes in the block
     */
    public int size() {
        return bytes.remaining();
    }

    /**
     * Opens a separate cursor over the same immutable bytes.
     *
     * @return a read-only view with its own position and limit
     */
    public ByteBuffer asReadOnlyBuffer() {
        return bytes.asReadOnlyBuffer();
    }

    /**
     * Compares chunks by their byte contents.
     *
     * @param other object to compare with this byte chunk
     * @return whether the supplied object is equal to this byte chunk
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof ByteChunk that && bytes.equals(that.bytes);
    }

    /**
     * Returns a hash code consistent with byte-content equality.
     *
     * @return hash code for this byte chunk
     */
    @Override
    public int hashCode() {
        return bytes.hashCode();
    }
}
