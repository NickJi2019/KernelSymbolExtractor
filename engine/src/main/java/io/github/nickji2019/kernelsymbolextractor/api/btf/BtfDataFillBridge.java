/*
 * Defines the narrow bridge used to fill owned BTF data from bounded byte chunks.
 */

package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;

import java.nio.ByteBuffer;

/**
 * Copies a bounded BTF table directly into its final owned buffer.
 *
 * <p>This bridge exists for the engine's synchronous conversion path. Callers must provide stable,
 * exact chunks in increasing positional order. The callback never receives the destination buffer;
 * a failed callback does not produce a partial {@link BtfData}.
 *
 * @hidden
 */
public final class BtfDataFillBridge {
    /** Prevents construction of the static BTF fill bridge. */
    private BtfDataFillBridge() {}

    /**
     * Fills one final owned table buffer from bounded read-only chunks.
     *
     * @param length complete table length, from 1 through {@link BtfData#MAX_BYTES}
     * @param reader synchronous source of exact chunks, each no larger than {@link
     *     ByteChunk#MAX_BYTES}
     * @return immutable table backed by the filled buffer
     * @throws ModelConstructionException for a null reader or invalid length
     * @throws RuntimeException if the reader fails or returns an invalid chunk
     */
    public static BtfData copyFrom(int length, ChunkReader reader) {
        ChunkReader source = ModelSupport.require(reader, "reader");
        if (length < 1) {
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "length");
        }
        ByteBuffer owned = ByteBuffer.allocate(length);
        long offset = 0;
        while (owned.hasRemaining()) {
            int requested = Math.min(ByteChunk.MAX_BYTES, owned.remaining());
            ByteChunk chunk = ModelSupport.require(source.readFully(offset, requested), "chunk");
            if (chunk.size() != requested) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "chunk");
            }
            owned.put(chunk.asReadOnlyBuffer());
            offset = Math.addExact(offset, requested);
        }
        owned.flip();
        return BtfData.fromOwnedBuffer(owned);
    }

    /**
     * Supplies one exact, read-only chunk from the requested table range.
     *
     * @hidden
     */
    @FunctionalInterface
    public interface ChunkReader {
        /**
         * Reads exactly the requested byte range or reports the unavailable or invalid range.
         *
         * @param offset byte offset
         * @param length byte count
         * @return byte chunk containing the requested source range
         */
        ByteChunk readFully(long offset, int length);
    }
}
