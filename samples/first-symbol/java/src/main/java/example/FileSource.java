/*
 * Provides a file-backed artifact source for the command-line example.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;

/** Opens one channel per lease. The caller keeps the underlying file unchanged. */
final class FileSource {
    /** Opens the path as a leased random-access artifact source. */
    static ArtifactSource file(Path path) {
        return () -> {
            var channel = java.nio.channels.FileChannel.open(path);
            final long size;
            try {
                size = channel.size();
            } catch (IOException failure) {
                try {
                    channel.close();
                } catch (IOException close) {
                    failure.addSuppressed(close);
                }
                throw failure;
            }
            return new ArtifactSource.ReadLease() {
                /** Returns the opened file length. */
                public long size() {
                    return size;
                }

                /** Reads the requested file range. */
                public ByteChunk readFully(long offset, int length) throws IOException {
                    if (offset < 0
                            || length < 1
                            || length > ByteChunk.MAX_BYTES
                            || offset > size - length) {
                        throw new IOException("Invalid read range");
                    }
                    var buffer = ByteBuffer.allocate(length);
                    while (buffer.hasRemaining()) {
                        if (channel.read(buffer, offset + buffer.position()) <= 0) {
                            throw new IOException("Incomplete file read");
                        }
                    }
                    return ByteChunk.copyOf(buffer.flip().asReadOnlyBuffer());
                }

                /** Closes the file lease. */
                public void close() throws IOException {
                    channel.close();
                }
            };
        };
    }
}
