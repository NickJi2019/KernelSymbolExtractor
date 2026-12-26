package io.github.nickji2019.kernelsymbolextractor.cli;

import java.io.*;
import java.nio.file.*;

/** Complete-before-visible output; createLink cannot replace a concurrently created destination. */
final class AtomicOutput implements AutoCloseable {
    private final Path target, temporary;
    AtomicOutput(Path target) throws IOException {
        this.target = target;
        if (target != null && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException("output.exists");
        temporary = target == null ? Files.createTempFile("kse-report-", ".json")
                : Files.createTempFile(target.toAbsolutePath().getParent(), ".kse-report-", ".json");
    }
    OutputStream open() throws IOException { return Files.newOutputStream(temporary, StandardOpenOption.TRUNCATE_EXISTING); }
    void publish(OutputStream stdout) throws IOException {
        SnapshotSources.checkpoint();
        if (target == null) {
            try (InputStream input = Files.newInputStream(temporary)) {
                byte[] buffer = new byte[65536]; int count;
                while ((count = input.read(buffer)) >= 0) { SnapshotSources.checkpoint(); stdout.write(buffer, 0, count); }
                stdout.flush();
                if (stdout instanceof PrintStream stream && stream.checkError()) throw new IOException("output.stream_failed");
            }
        } else Files.createLink(target, temporary);
        Files.delete(temporary);
    }
    @Override public void close() throws IOException { Files.deleteIfExists(temporary); }
}
