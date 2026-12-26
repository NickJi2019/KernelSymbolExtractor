/*
 * Stores streamed layout tokens in a bounded temporary backing store.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf;

import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutShape;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

/** Per-call disk comparison of complete layout token sequences; no tree is retained. */
public final class LayoutTokenStore implements AutoCloseable {
    private final long[] starts;
    private final long[] lengths;
    private final boolean[] baselines;
    private final Faults faults;
    private Path directory;
    private Path file;
    private FileChannel channel;
    private long end;
    private long activeStart;
    private long cursor;
    private int active = -1;
    private boolean different;
    private boolean closed;

    /** Creates token storage sized for the expected number of fact groups. */
    public LayoutTokenStore(int facts) {
        this(facts, Faults.NONE);
    }

    /** Creates token storage with injectable creation, read, write and cleanup fault hooks. */
    public LayoutTokenStore(int facts, Faults faults) {
        if (facts < 0 || faults == null) throw new IllegalArgumentException();
        this.starts = new long[facts];
        this.lengths = new long[facts];
        this.baselines = new boolean[facts];
        this.faults = faults;
    }

    /** Encodes a kernel record into the compact representation stored by this class. */
    private static byte[] encode(KernelRecord record) {
        try {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(payload);
            int tag;
            if (record instanceof KernelRecord.LayoutTypeBegin begin) {
                LayoutShape shape = begin.shape();
                if (shape instanceof LayoutShape.Struct struct) {
                    tag = 1;
                    string(data, struct.name());
                    data.writeLong(struct.byteSize().toBits());
                    data.writeInt(struct.memberCount());
                } else if (shape instanceof LayoutShape.Array array) {
                    tag = 2;
                    data.writeLong(array.count().toBits());
                } else if (shape instanceof LayoutShape.Integer integer) {
                    tag = 3;
                    data.writeInt(integer.widthBits());
                    data.writeBoolean(integer.signed());
                } else if (shape instanceof LayoutShape.Pointer) {
                    tag = 4;
                } else if (shape instanceof LayoutShape.Unsupported unsupported) {
                    tag = 5;
                    string(data, unsupported.reason().value());
                } else throw new IllegalStateException("layout shape");
            } else if (record instanceof KernelRecord.LayoutMember member) {
                tag = 6;
                string(data, member.name());
                data.writeLong(member.bitOffset().toBits());
                data.writeInt(member.bitWidth());
            } else if (record instanceof KernelRecord.LayoutTypeEnd) {
                tag = 7;
            } else throw new IllegalArgumentException("not a layout token");
            byte[] body = payload.toByteArray();
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(frame);
            out.writeByte(tag);
            out.writeLong(body.length);
            out.write(body);
            return frame.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Writes a length-prefixed UTF-8 string to the token stream. */
    private static void string(DataOutputStream out, String value) throws IOException {
        out.writeLong(value.length());
        for (int i = 0; i < value.length(); i++) out.writeChar(value.charAt(i));
    }

    /** Begins token recording for one fact ordinal. */
    public void begin(int factOrdinal) {
        if (closed || active != -1 || factOrdinal < 0 || factOrdinal >= starts.length)
            throw new IllegalStateException("layout candidate state");
        ensureOpen();
        active = factOrdinal;
        activeStart = end;
        cursor = 0;
        different = false;
    }

    /** Appends a kernel record token to the active fact group. */
    public void token(KernelRecord record) {
        if (closed || active < 0) throw new IllegalStateException("layout candidate state");
        byte[] bytes = encode(record);
        try {
            if (!baselines[active]) {
                faults.beforeWrite();
                write(bytes, end);
                end = Math.addExact(end, bytes.length);
            } else if (!different) {
                if (cursor > lengths[active] || bytes.length > lengths[active] - cursor) {
                    different = true;
                } else {
                    faults.beforeRead();
                    byte[] actual = new byte[bytes.length];
                    read(actual, Math.addExact(starts[active], cursor));
                    if (!java.util.Arrays.equals(bytes, actual)) different = true;
                }
            }
            cursor = Math.addExact(cursor, bytes.length);
        } catch (IOException | ArithmeticException problem) {
            throw new Problem(false, problem);
        }
    }

    /** Returns true when this complete candidate equals the first complete candidate. */
    public boolean end() {
        if (active < 0 || closed) throw new IllegalStateException("layout candidate state");
        boolean same;
        if (!baselines[active]) {
            starts[active] = activeStart;
            lengths[active] = cursor;
            baselines[active] = true;
            same = true;
        } else {
            same = !different && cursor == lengths[active];
        }
        active = -1;
        return same;
    }

    /** Aborts the active token group and resets its recording state. */
    public void abort() {
        if (active < 0 || closed) throw new IllegalStateException("layout candidate state");
        active = -1;
    }

    /** Checks that the token store is open for the requested operation. */
    private void ensureOpen() {
        if (channel != null) return;
        try {
            faults.beforeCreate();
            directory =
                    Files.createTempDirectory(
                            "kse-layout-",
                            PosixFilePermissions.asFileAttribute(
                                    PosixFilePermissions.fromString("rwx------")));
            file = directory.resolve("tokens");
            channel =
                    FileChannel.open(
                            file,
                            StandardOpenOption.CREATE_NEW,
                            StandardOpenOption.READ,
                            StandardOpenOption.WRITE,
                            LinkOption.NOFOLLOW_LINKS);
        } catch (IOException problem) {
            try {
                close();
            } catch (Problem cleanup) {
                cleanup.addSuppressed(problem);
                throw cleanup;
            }
            throw new Problem(false, problem);
        }
    }

    /** Writes bytes at an absolute offset in the temporary backing store. */
    private void write(byte[] bytes, long at) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            int count = channel.write(buffer, Math.addExact(at, buffer.position()));
            if (count <= 0) throw new IOException("short layout scratch write");
        }
    }

    /** Reads bytes at an absolute offset from the temporary backing store. */
    private void read(byte[] bytes, long at) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        if (Math.addExact(at, bytes.length) > channel.size())
            throw new IOException("short layout scratch file");
        while (buffer.hasRemaining()) {
            int count = channel.read(buffer, Math.addExact(at, buffer.position()));
            if (count <= 0) throw new IOException("short layout scratch read");
        }
    }

    /** Closes the token store and attempts to delete its temporary backing storage. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Throwable problem = null;
        try {
            if (channel != null) channel.close();
        } catch (Throwable error) {
            problem = error;
        }
        try {
            faults.beforeDelete();
        } catch (Throwable error) {
            if (problem == null) problem = error;
            else problem.addSuppressed(error);
        }
        try {
            if (file != null) Files.deleteIfExists(file);
        } catch (Throwable error) {
            if (problem == null) problem = error;
            else problem.addSuppressed(error);
        }
        try {
            if (directory != null) Files.deleteIfExists(directory);
        } catch (Throwable error) {
            if (problem == null) problem = error;
            else problem.addSuppressed(error);
        }
        if (problem != null) throw new Problem(true, problem);
    }

    /** Provides injectable fault points for token-store I/O operations. */
    public interface Faults {
        Faults NONE = new Faults() {};

        /** Runs before temporary token storage is created. */
        default void beforeCreate() throws IOException {}

        /** Runs before bytes are written to token storage. */
        default void beforeWrite() throws IOException {}

        /** Runs before bytes are read from token storage. */
        default void beforeRead() throws IOException {}

        /** Runs before temporary token storage is deleted. */
        default void beforeDelete() throws IOException {}
    }

    /** Reports a token-store operation failure and whether cleanup caused it. */
    public static final class Problem extends RuntimeException {
        private final boolean cleanup;

        /** Creates a token-store problem with cleanup status and its underlying cause. */
        public Problem(boolean cleanup, Throwable cause) {
            super(cause);
            this.cleanup = cleanup;
        }

        /** Returns whether this problem arose while cleaning up token storage. */
        public boolean cleanup() {
            return cleanup;
        }
    }
}
