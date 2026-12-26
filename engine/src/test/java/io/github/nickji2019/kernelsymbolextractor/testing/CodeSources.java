/*
 * Provides byte-backed artifact sources for tests.
 */

package io.github.nickji2019.kernelsymbolextractor.testing;

import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import java.nio.ByteBuffer;

/** Holds factories for simple artifact sources. */
public final class CodeSources {
    /** Prevents construction of the code-source fixture utility class. */
    private CodeSources() {}

    /** Creates an artifact source over the supplied byte array. */
    public static ArtifactSource bytes(byte[] data) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the fixture source's byte length. */
                    public long size() {
                        return data.length;
                    }

                    /** Reads the requested range as a byte chunk. */
                    public ByteChunk readFully(long at, int length) {
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(data, Math.toIntExact(at), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    public void close() {}
                };
    }
}
