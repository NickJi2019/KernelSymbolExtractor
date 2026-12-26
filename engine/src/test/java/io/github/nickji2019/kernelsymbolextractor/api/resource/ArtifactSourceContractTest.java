package io.github.nickji2019.kernelsymbolextractor.api.resource;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ArtifactSourceContractTest {
    private static byte[] bytes(ByteChunk chunk) {
        byte[] result = new byte[chunk.size()];
        chunk.asReadOnlyBuffer().get(result);
        return result;
    }

    @Test
    void eachLeasePinsOneStableByteSequenceAcrossRepeatedAndOverlappingReads()
            throws IOException {
        AtomicReference<byte[]> current = new AtomicReference<>(new byte[]{1, 2, 3, 4, 5, 6});
        ArtifactSource source = () -> {
            byte[] pinnedVersion = current.get();
            return new ArtifactSource.ReadLease() {
                @Override
                public long size() {
                    return pinnedVersion.length;
                }

                @Override
                public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(pinnedVersion,
                            Math.toIntExact(offset), length).slice().asReadOnlyBuffer());
                }

                @Override
                public void close() {
                }
            };
        };

        byte[] firstVersion = {1, 2, 3, 4, 5, 6};
        try (ArtifactSource.ReadLease first = source.openRead()) {
            assertEquals(6L, first.size());
            assertArrayEquals(new byte[]{2, 3, 4, 5}, bytes(first.readFully(1, 4)));
            assertArrayEquals(new byte[]{2, 3, 4, 5}, bytes(first.readFully(1, 4)));
            assertArrayEquals(new byte[]{1, 2, 3}, bytes(first.readFully(0, 3)));
            assertArrayEquals(new byte[]{3, 4, 5, 6}, bytes(first.readFully(2, 4)));

            current.set(new byte[]{9, 8, 7, 6, 5, 4});
            assertArrayEquals(firstVersion, bytes(first.readFully(0, firstVersion.length)));
            try (ArtifactSource.ReadLease second = source.openRead()) {
                assertArrayEquals(new byte[]{9, 8, 7, 6, 5, 4},
                        bytes(second.readFully(0, 6)));
            }
        }
    }
}
