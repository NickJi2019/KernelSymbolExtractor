/*
 * Tests that an artifact-source lease exposes one stable byte sequence across repeated and
 * overlapping reads.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks byte-chunk contents in artifact source contract assertions. */
final class ArtifactSourceContractTest {
    /** Copies the readable bytes from a chunk for stable test comparisons. */
    private static byte[] bytes(ByteBuffer chunk) {
        byte[] result = new byte[chunk.remaining()];
        chunk.asReadOnlyBuffer().get(result);
        return result;
    }

    /** Verifies each lease pins stable bytes across repeated and overlapping reads. */
    @Test
    void eachLeasePinsOneStableByteSequenceAcrossRepeatedAndOverlappingReads() throws IOException {
        AtomicReference<byte[]> current = new AtomicReference<>(new byte[] {1, 2, 3, 4, 5, 6});
        ArtifactSource source =
                () -> {
                    byte[] pinnedVersion = current.get();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the source's declared byte length. */
                        @Override
                        public long size() {
                            return pinnedVersion.length;
                        }

                        /** Reads the requested range from the leased source as a byte chunk. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(pinnedVersion, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /** No cleanup is required for this in-memory fixture. */
                        @Override
                        public void close() {}
                    };
                };

        byte[] firstVersion = {1, 2, 3, 4, 5, 6};
        try (ArtifactSource.ReadLease first = source.openRead()) {
            assertEquals(6L, first.size());
            assertArrayEquals(new byte[] {2, 3, 4, 5}, bytes(first.readFully(1, 4)));
            assertArrayEquals(new byte[] {2, 3, 4, 5}, bytes(first.readFully(1, 4)));
            assertArrayEquals(new byte[] {1, 2, 3}, bytes(first.readFully(0, 3)));
            assertArrayEquals(new byte[] {3, 4, 5, 6}, bytes(first.readFully(2, 4)));

            current.set(new byte[] {9, 8, 7, 6, 5, 4});
            assertArrayEquals(firstVersion, bytes(first.readFully(0, firstVersion.length)));
            try (ArtifactSource.ReadLease second = source.openRead()) {
                assertArrayEquals(new byte[] {9, 8, 7, 6, 5, 4}, bytes(second.readFully(0, 6)));
            }
        }
    }
}
