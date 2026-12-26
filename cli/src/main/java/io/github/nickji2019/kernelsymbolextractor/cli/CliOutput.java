/*
 * Owns a newly created output file stream while borrowing standard output when the destination is
 * stdout.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import java.io.*;
import java.nio.file.*;

/** Owns a newly created file stream, or borrows the caller's stdout. */
final class CliOutput implements AutoCloseable {
    private final OutputStream stream;
    private final boolean owned;

    /**
     * Opens a new output file without replacing an existing path, or borrows stdout when the target
     * is null.
     */
    CliOutput(Path target, OutputStream stdout) throws IOException {
        owned = target != null;
        stream =
                owned
                        ? Files.newOutputStream(
                                target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                        : stdout;
    }

    /** Returns the stream used for report serialization. */
    OutputStream stream() {
        return stream;
    }

    /** Closes the owned file stream or flushes and checks the borrowed stdout stream. */
    @Override
    public void close() throws IOException {
        if (owned) stream.close();
        else {
            stream.flush();
            if (stream instanceof PrintStream print && print.checkError())
                throw new IOException("output.stream_failed");
        }
    }
}
