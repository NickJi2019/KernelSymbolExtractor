/*
 * Tests for FDT resources prepared from raw blobs and Android boot, vendor boot, DTBO, and ELF
 * containers.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises raw and container-backed FDT preparation, coordinates, and read failure behavior. */
final class KernelResourcesFdtTest {
    private static final int FDT_MAGIC = 0xd00dfeed;
    private static final Path A301_IMAGES =
            Path.of(
                    "/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img-complete-2026-12-04/images");
    private static final Path A301_VENDOR = A301_IMAGES.resolve("vendor_boot.img");
    private static final Path A301_DTBO = A301_IMAGES.resolve("dtbo.img");
    private static final Path A301_ELF =
            A301_IMAGES.resolve(
                    "bootloader_X_BOOT_SM8550_LA1_1_U_110_X-FLASH-ALL-25B1_segments/xbl_config.img");

    /** Checks that preparation yields the expected terminal root attempt and source span. */
    private static void assertRootTerminal(
            KernelSource source, SourceState state, String code, long span) throws IOException {
        PreparationOutcome.Ready ready =
                assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(source));
        assertTrue(ready.resources().resources().isEmpty());
        ResourceAttempt attempt = ready.resources().attempts().get(0);
        assertEquals(state, attempt.state());
        assertEquals(code, attempt.code().value());
        assertNull(attempt.childIndex());
        assertEquals(0L, attempt.sourceOffset().toBits());
        assertEquals(span, attempt.sourceLength().toBits());
        ready.resources().close();
    }

    /** Creates an artifact source with the requested read and close fault behavior. */
    private static ArtifactSource faultSource(
            byte[] bytes,
            boolean failRead,
            boolean shortRead,
            boolean interruptRead,
            AtomicInteger closes) {
        return faultSource(bytes, failRead, shortRead, interruptRead, closes, false);
    }

    /** Creates an artifact source with independently configurable read and close faults. */
    private static ArtifactSource faultSource(
            byte[] bytes,
            boolean failRead,
            boolean shortRead,
            boolean interruptRead,
            AtomicInteger closes,
            boolean failClose) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Reports the byte-array length declared by the FDT source. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Returns the requested fixture range or applies the configured read fault. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        if (interruptRead) Thread.currentThread().interrupt();
                        if (failRead) throw new IOException("FDT source read");
                        if (shortRead)
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(new byte[length - 1]).asReadOnlyBuffer());
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /**
                     * Increments the fixture close count and applies any configured close fault.
                     */
                    @Override
                    public void close() throws IOException {
                        closes.incrementAndGet();
                        if (failClose) throw new IOException("FDT close");
                    }
                };
    }

    /** Reports whether a read span intersects any span in the supplied list. */
    private static boolean overlapsAny(List<Span> reads, long offset, long size) {
        return reads.stream()
                .anyMatch(
                        read ->
                                read.offset() < offset + size
                                        && offset < read.offset() + read.size());
    }

    /** Creates a source that records each requested read span. */
    private static ArtifactSource tracedSource(byte[] bytes, List<Span> trace) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Reports the logical size declared by the traced source. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Records the requested span and returns those fixture bytes. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        trace.add(new Span(offset, length));
                        if (offset < 0 || length < 1 || offset > bytes.length - length)
                            throw new IOException("range");
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Checks the terminal ELF root attempt state and code for the supplied bytes. */
    private static void assertElfTerminal(byte[] bytes, SourceState state, String code)
            throws IOException {
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.elfWithDeviceTrees(source(bytes))));
        assertTrue(ready.resources().resources().isEmpty());
        assertEquals(state, ready.resources().attempts().get(0).state());
        assertEquals(code, ready.resources().attempts().get(0).code().value());
        ready.resources().close();
    }

    /** Creates a sparse source that places an FDT tree at a large logical offset. */
    private static ArtifactSource sparseElfSource(byte[] tree, long offset, AtomicInteger closes) {
        byte[] fixture = elf64(tree);
        byte[] header = Arrays.copyOf(fixture, 64);
        byte[] program = Arrays.copyOfRange(fixture, 64, 120);
        ByteBuffer.wrap(program).order(ByteOrder.LITTLE_ENDIAN).putLong(8, offset);
        long size = offset + tree.length;
        return () ->
                new ArtifactSource.ReadLease() {
                    /**
                     * Reports the sparse source logical length, including the embedded tree offset.
                     */
                    @Override
                    public long size() {
                        return size;
                    }

                    /**
                     * Reads a logical range from the sparse fixture, including its embedded tree
                     * bytes.
                     */
                    @Override
                    public ByteBuffer readFully(long at, int length) throws IOException {
                        if (at < 0 || length < 1 || at > size - length)
                            throw new IOException("range");
                        byte[] out = new byte[length];
                        copySparse(header, 0, out, at);
                        copySparse(program, 64, out, at);
                        copySparse(tree, offset, out, at);
                        return ModelSupport.copyBytes(ByteBuffer.wrap(out).asReadOnlyBuffer());
                    }

                    /** Increments the sparse fixture close counter. */
                    @Override
                    public void close() {
                        closes.incrementAndGet();
                    }
                };
    }

    /** Copies the overlapping source window into the requested destination window. */
    private static void copySparse(
            byte[] source, long sourceOffset, byte[] target, long targetOffset) {
        long start = Math.max(sourceOffset, targetOffset);
        long end = Math.min(sourceOffset + source.length, targetOffset + target.length);
        if (start < end)
            System.arraycopy(
                    source,
                    Math.toIntExact(start - sourceOffset),
                    target,
                    Math.toIntExact(start - targetOffset),
                    Math.toIntExact(end - start));
    }

    /**
     * Checks a real container digest, root size, and prepared read spans against frozen
     * expectations.
     */
    private static void verifyRealContainer(
            Path path,
            SourceKind kind,
            String expectedDigest,
            long expectedRootSize,
            List<Span> expected)
            throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.isRegularFile(path), "NOT_RUN: A301 source missing: " + path);
        long actualRootSize = Files.size(path);
        String actualDigest = sha256(path);
        String identity =
                "A301 source identity mismatch; extraction NOT_RUN; path="
                        + path
                        + ", expectedSize="
                        + expectedRootSize
                        + ", actualSize="
                        + actualRootSize
                        + ", expectedSha256="
                        + expectedDigest
                        + ", actualSha256="
                        + actualDigest;
        assertEquals(expectedRootSize, actualRootSize, identity);
        assertEquals(expectedDigest, actualDigest, identity);
        KernelSource root = switch (kind) {
            case VENDOR_BOOT -> KernelSource.vendorBoot(path);
            case DTBO -> KernelSource.dtbo(path);
            case ELF_DEVICE_TREES -> KernelSource.elfWithDeviceTrees(path);
            default -> throw new IllegalArgumentException("kind");
        };
        PreparationOutcome.Ready ready = assertInstanceOf(
                PreparationOutcome.Ready.class, KernelResources.prepare(root));
        try (PreparedResources owner = ready.resources()) {
            ResourceAttempt rootAttempt = owner.attempts().get(0);
            assertSame(root, rootAttempt.root(), "root attempt identity for " + path);
            assertEquals(kind, rootAttempt.sourceKind());
            assertEquals(SourceState.READY, rootAttempt.state());
            assertEquals("resource.ready", rootAttempt.code().value());
            assertEquals(0L, rootAttempt.sourceOffset().toBits());
            assertEquals(actualRootSize, rootAttempt.sourceLength().toBits());
            List<FdtBlob> blobs = owner.resources().stream().map(FdtBlob.class::cast).toList();
            assertEquals(expected.size(), blobs.size(), "FDT child count for " + path);
            assertEquals(
                    expected.size() + 1,
                    owner.attempts().size(),
                    "root and child attempts for " + path);
            for (int i = 0; i < expected.size(); i++) {
                FdtBlob blob = blobs.get(i);
                Span span = expected.get(i);
                ResourceAttempt childAttempt = owner.attempts().get(i + 1);
                assertSame(root, childAttempt.root(), "child attempt root identity " + i);
                assertEquals(kind, childAttempt.sourceKind());
                assertEquals(SourceState.READY, childAttempt.state());
                assertEquals("resource.ready", childAttempt.code().value());
                assertEquals(span.offset(), childAttempt.sourceOffset().toBits());
                assertEquals(span.size(), childAttempt.sourceLength().toBits());
                if (kind == SourceKind.VENDOR_BOOT || kind == SourceKind.DTBO)
                    assertEquals(i, childAttempt.childIndex());
                else assertNull(childAttempt.childIndex());
                long outputSize = readU32(path, span.offset() + 4, ByteOrder.BIG_ENDIAN);
                assertSame(root, blob.origin().root(), "resource root identity " + i);
                assertEquals(
                        span.offset(), blob.origin().sourceOffset().toBits(), "child offset " + i);
                assertEquals(span.size(), blob.origin().sourceLength().toBits(), "input span " + i);
                assertEquals(outputSize, blob.size(), "FDT totalsize " + i);
                assertEquals(kind, blob.origin().sourceKind());
                assertEquals(DetectedFormat.FDT, blob.origin().steps().get(0).outputFormat());
                assertEquals(span.offset(), blob.origin().steps().get(0).inputOffset().toBits());
                assertEquals(span.size(), blob.origin().steps().get(0).inputLength().toBits());
                ArtifactConversionOperation expectedOperation =
                        switch (kind) {
                            case VENDOR_BOOT -> ArtifactConversionOperation.VENDOR_BOOT_DTB_SLICE;
                            case DTBO -> ArtifactConversionOperation.DTBO_ENTRY_SLICE;
                            case ELF_DEVICE_TREES ->
                                    ArtifactConversionOperation.ELF_PT_LOAD_FDT_SLICE;
                            default -> throw new IllegalArgumentException("kind");
                        };
                assertEquals(expectedOperation, blob.origin().steps().get(0).operation());
                assertEquals(outputSize, blob.origin().steps().get(0).outputByteCount().toBits());
                CoordinateMapping.Exact mapping =
                        assertInstanceOf(
                                CoordinateMapping.Exact.class, blob.origin().mappings().get(0));
                assertEquals(span.offset(), mapping.inputOffset().toBits());
                assertEquals(0L, mapping.outputOffset().toBits());
                assertEquals(outputSize, mapping.length().toBits());
                if (kind == SourceKind.VENDOR_BOOT || kind == SourceKind.DTBO)
                    assertEquals(i, blob.childIndex().orElseThrow());
                else assertTrue(blob.childIndex().isEmpty());
                compareWindow(path, span.offset(), blob, 0, 40);
                compareWindow(path, span.offset(), blob, outputSize / 2, 32);
                compareWindow(path, span.offset(), blob, outputSize - 32, 32);
                compareWindow(path, span.offset(), blob, outputSize - 8, 8);
                if (kind == SourceKind.DTBO) {
                    FdtBlob.DtboEntry metadata = blob.dtboEntry().orElseThrow();
                    assertEquals(span.size(), metadata.declaredSize());
                    assertEquals(0L, metadata.id());
                    assertEquals(0L, metadata.revision());
                    assertEquals(List.of(0L, 0L, 0L, 0L), metadata.custom());
                }
            }
        }
    }

    /** Compares bytes from a prepared FDT view with the corresponding file window. */
    private static void compareWindow(
            Path path, long sourceOffset, FdtBlob blob, long relativeOffset, int length)
            throws Exception {
        assertArrayEquals(
                readFile(path, sourceOffset + relativeOffset, length),
                chunkBytes(blob.readFully(relativeOffset, length)),
                "public FDT bytes at " + relativeOffset);
    }

    /** Reads one unsigned 32-bit value from a file using the specified byte order. */
    private static long readU32(Path path, long offset, ByteOrder order) throws IOException {
        return ByteBuffer.wrap(readFile(path, offset, 4)).order(order).getInt() & 0xffff_ffffL;
    }

    /** Reads an exact window from a file. */
    private static byte[] readFile(Path path, long offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer, offset + buffer.position());
                if (read < 0) throw new IOException("unexpected fixture EOF");
            }
        }
        return buffer.array();
    }

    /** Computes the SHA-256 digest of a file as lowercase hexadecimal. */
    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Creates a file-backed source for FDT preparation. */
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            long size = channel.size();
            return new ArtifactSource.ReadLease() {
                /** Reports the backing file length. */
                @Override
                public long size() {
                    return size;
                }

                /** Reads the requested file window into an owned chunk. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    if (offset < 0 || length < 1 || offset > size - length)
                        throw new IOException("range");
                    ByteBuffer buffer = ByteBuffer.allocate(length);
                    while (buffer.hasRemaining()) {
                        int read = channel.read(buffer, offset + buffer.position());
                        if (read < 0) throw new IOException("unexpected fixture EOF");
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(buffer.array()).asReadOnlyBuffer());
                }

                /** Closes the backing file channel. */
                @Override
                public void close() throws IOException {
                    channel.close();
                }
            };
        };
    }

    /** Copies the readable bytes of a chunk into an array. */
    private static byte[] chunkBytes(ByteBuffer chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    /** Reads the complete FDT blob into a byte array. */
    private static byte[] read(FdtBlob blob) throws IOException {
        byte[] out = new byte[Math.toIntExact(blob.size())];
        int offset = 0;
        while (offset < out.length) {
            int length = Math.min(KernelResource.MAX_READ_BYTES, out.length - offset);
            ByteBuffer buffer = blob.readFully(offset, length).asReadOnlyBuffer();
            buffer.get(out, offset, length);
            offset += length;
        }
        return out;
    }

    /** Creates a minimal valid FDT blob for container fixtures. */
    private static byte[] fdt() {
        byte[] bytes = new byte[72];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        b.putInt(0, FDT_MAGIC)
                .putInt(4, bytes.length)
                .putInt(8, 56)
                .putInt(12, 72)
                .putInt(16, 40)
                .putInt(20, 17)
                .putInt(24, 16)
                .putInt(28, 0)
                .putInt(32, 0)
                .putInt(36, 16);
        b.putInt(56, 1).putInt(60, 0).putInt(64, 2).putInt(68, 9);
        return bytes;
    }

    /** Wraps the supplied DTB bytes in a synthetic vendor_boot image. */
    private static byte[] vendorBoot(byte[] dtb) {
        int pageSize = 4096, headerSize = 2112, dtbOffset = 4096;
        byte[] bytes = new byte[dtbOffset + dtb.length];
        System.arraycopy(
                "VNDRBOOT".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, bytes, 0, 8);
        ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, 3)
                .putInt(12, pageSize)
                .putInt(24, 0)
                .putInt(2096, headerSize)
                .putInt(2100, dtb.length);
        System.arraycopy(dtb, 0, bytes, dtbOffset, dtb.length);
        return bytes;
    }

    /** Builds a DTBO table containing an FDT with the requested padding. */
    private static byte[] dtbo(byte[] fdt, int padding) {
        int offset = 64, declared = fdt.length + padding;
        byte[] bytes = new byte[offset + declared];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd7b7ab1e)
                .putInt(4, bytes.length)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 1)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        b.putInt(32, declared)
                .putInt(36, offset)
                .putInt(40, 0x80000001)
                .putInt(44, 0xffffffff)
                .putInt(48, 0)
                .putInt(52, 0x80000000)
                .putInt(56, 0xffffffff)
                .putInt(60, 3);
        System.arraycopy(fdt, 0, bytes, offset, fdt.length);
        return bytes;
    }

    /** Builds a DTBO table with two entries at the supplied offsets. */
    private static byte[] dtboEntries(
            byte[] first, byte[] second, int firstOffset, int secondOffset) {
        int tableEnd = 96;
        int total = Math.max(firstOffset + first.length, secondOffset + second.length);
        byte[] bytes = new byte[total];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd7b7ab1e)
                .putInt(4, total)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 2)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        putDtboEntry(b, 32, first, firstOffset, 1);
        putDtboEntry(b, 64, second, secondOffset, 2);
        if (first.length > 0) System.arraycopy(first, 0, bytes, firstOffset, first.length);
        if (second.length > 0) System.arraycopy(second, 0, bytes, secondOffset, second.length);
        return bytes;
    }

    /** Builds a DTBO image with an empty entry table. */
    private static byte[] emptyDtbo() {
        byte[] bytes = new byte[32];
        ByteBuffer.wrap(bytes)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(0, 0xd7b7ab1e)
                .putInt(4, 32)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 0)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        return bytes;
    }

    /** Writes one DTBO table entry referring to the supplied FDT and metadata identifier. */
    private static void putDtboEntry(ByteBuffer b, int at, byte[] fdt, int offset, int id) {
        b.putInt(at, fdt.length).putInt(at + 4, offset).putInt(at + 8, id).putInt(at + 12, id + 1);
    }

    /** Builds a minimal ELF64 file containing the supplied FDT payload. */
    private static byte[] elf64(byte[] fdt) {
        int phoff = 64, phsize = 56, segmentOffset = 4096;
        byte[] bytes = new byte[segmentOffset + fdt.length];
        bytes[0] = 0x7f;
        bytes[1] = 'E';
        bytes[2] = 'L';
        bytes[3] = 'F';
        bytes[4] = 2;
        bytes[5] = 1;
        bytes[6] = 1;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(16, 2)
                .putInt(20, 1)
                .putLong(32, phoff)
                .putShort(52, (short) 64)
                .putShort(54, (short) phsize)
                .putShort(56, (short) 1);
        b.putInt(phoff, 1)
                .putLong(phoff + 8, segmentOffset)
                .putLong(phoff + 32, fdt.length)
                .putLong(phoff + 40, fdt.length);
        System.arraycopy(fdt, 0, bytes, segmentOffset, fdt.length);
        return bytes;
    }

    /** Builds an ELF32 header with no program headers. */
    private static byte[] elf32NoProgramHeaders() {
        byte[] bytes = new byte[52];
        bytes[0] = 0x7f;
        bytes[1] = 'E';
        bytes[2] = 'L';
        bytes[3] = 'F';
        bytes[4] = 1;
        bytes[5] = 1;
        bytes[6] = 1;
        ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(20, 1)
                .putShort(40, (short) 52)
                .putShort(42, (short) 32)
                .putShort(44, (short) 0);
        return bytes;
    }

    /** Concatenates two byte arrays in order. */
    private static byte[] concat(byte[] left, byte[] right) {
        byte[] result = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }

    /** Creates an artifact source over the supplied fixture bytes. */
    private static ArtifactSource source(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Reports the byte-array length declared by the FDT input. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Copies the requested fixture range into a byte chunk. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws IOException {
                        if (offset < 0 || length < 1 || offset > bytes.length - length)
                            throw new IOException("range");
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /**
     * Checks that raw FDT preparation returns a library-owned view bounded by the header total
     * size.
     */
    @Test
    void rawFactoryReturnsLibraryOwnedHeaderBoundedFdtView() throws Exception {
        byte[] fdt = fdt();
        Counts counts = new Counts(fdt);
        KernelSource source = TestSources.rawFdt(counts.source);
        assertEquals(SourceKind.RAW_FDT, source.kind());
        assertTrue(source.btfTarget().isEmpty());
        assertTrue(source.addressSpace().isEmpty());
        PreparationOutcome.Ready ready =
                assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(source));
        PreparedResources owner = ready.resources();
        FdtBlob view = assertInstanceOf(FdtBlob.class, owner.resources().get(0));
        assertArrayEquals(fdt, read(view));
        assertEquals(OptionalInt.of(0), view.childIndex());
        assertTrue(view.dtboEntry().isEmpty());
        assertSame(source, view.origin().root());
        assertEquals(DetectedFormat.FDT, view.origin().format());
        assertEquals(fdt.length, view.size());
        assertEquals(1, counts.opens.get());
        owner.close();
        assertEquals(1, counts.closes.get());
        assertThrows(IllegalStateException.class, () -> view.readFully(0, 1));
        assertArrayEquals(
                new Class<?>[] {
                    Arm64Image.class,
                    BtfTable.class,
                    SymbolText.class,
                    ElfSymbolTable.class,
                    ElfDataRegion.class,
                    FdtBlob.class,
                    IomemText.class,
                    EmbeddedKallsymsTable.class
                },
                KernelResource.class.getPermittedSubclasses());
        assertEquals(0, FdtBlob.class.getConstructors().length);
    }

    /**
     * Checks shared empty and missing-magic terminal states across FDT root kinds and checks raw
     * source length against totalsize.
     */
    @Test
    void allFdtRootKindsShareEmptyAndMissingMagicTerminalsAndRawAttemptUsesTotalsize()
            throws Exception {
        for (KernelSource emptySource :
                List.of(
                        TestSources.rawFdt(source(new byte[0])),
                        TestSources.vendorBoot(source(new byte[0])),
                        TestSources.dtbo(source(new byte[0])),
                        TestSources.elfWithDeviceTrees(source(new byte[0])))) {
            assertRootTerminal(emptySource, SourceState.EMPTY, "input.empty", 0);
        }
        byte[] unknown = new byte[64];
        for (KernelSource unknownSource :
                List.of(
                        TestSources.rawFdt(source(unknown)),
                        TestSources.vendorBoot(source(unknown)),
                        TestSources.dtbo(source(unknown)),
                        TestSources.elfWithDeviceTrees(source(unknown)))) {
            assertRootTerminal(
                    unknownSource,
                    SourceState.FORMAT_UNSUPPORTED,
                    "input.format_unsupported",
                    unknown.length);
        }

        byte[] tree = fdt();
        byte[] padded = concat(tree, new byte[] {9, 8, 7, 6});
        PreparationOutcome.Ready raw =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(source(padded))));
        assertEquals(tree.length, raw.resources().attempts().get(0).sourceLength().toBits());
        assertEquals(tree.length, raw.resources().resources().get(0).size());
        raw.resources().close();
    }

    /**
     * Checks that malformed raw headers fail at the root while token damage remains a ready
     * resource attempt.
     */
    @Test
    void rawMalformedHeaderIsRootOnlyAndTokenDamageRemainsReady() throws Exception {
        byte[] malformedHeader = fdt();
        ByteBuffer.wrap(malformedHeader).order(ByteOrder.BIG_ENDIAN).putInt(4, 2);
        PreparationOutcome outcome =
                KernelResources.prepare(TestSources.rawFdt(source(malformedHeader)));
        PreparationOutcome.Ready bad =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        outcome,
                        () ->
                                outcome instanceof PreparationOutcome.Failed failure
                                        ? failure.stage() + "/" + failure.failure().code().value()
                                        : outcome.toString());
        assertTrue(bad.resources().resources().isEmpty());
        ResourceAttempt failure = bad.resources().attempts().get(0);
        assertEquals(SourceState.SOURCE_CORRUPT, failure.state());
        assertEquals("fdt.header", failure.code().value());
        assertNull(failure.childIndex());
        assertEquals(malformedHeader.length, failure.sourceLength().toBits());
        bad.resources().close();

        byte[] malformedToken = fdt();
        ByteBuffer.wrap(malformedToken).order(ByteOrder.BIG_ENDIAN).putInt(56, 0xfeed);
        PreparationOutcome.Ready token =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(source(malformedToken))));
        assertEquals(1, token.resources().resources().size());
        token.resources().close();
    }

    /** Checks open and post-ready read-fault mapping and exactly-once close for an FDT owner. */
    @Test
    void fdtOwnerMapsOpenAndPostReadyReadFaultsAndClosesExactlyOnce() throws Exception {
        ArtifactSource openFailure =
                () -> {
                    throw new IOException("open fault");
                };
        PreparationOutcome.Failed open =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.rawFdt(openFailure)));
        assertEquals(FailureStage.RESOURCE, open.stage());
        assertEquals("resource.open_failed", open.failure().code().value());

        AtomicInteger closes = new AtomicInteger();
        byte[] tree = fdt();
        ArtifactSource postReadyReadFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by the FDT owner fault fixture. */
                            @Override
                            public long size() {
                                return tree.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (offset >= 40) throw new IOException("post-ready read fault");
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(tree, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(postReadyReadFailure)));
        FdtBlob blob = assertInstanceOf(FdtBlob.class, ready.resources().resources().get(0));
        IOException read = assertThrows(IOException.class, () -> blob.readFully(56, 4));
        assertEquals("resource.read_failed", read.getMessage());
        ready.resources().close();
        assertEquals(1, closes.get());
        assertThrows(IllegalStateException.class, () -> blob.readFully(56, 4));
        assertEquals(1, closes.get());
    }

    /** Checks priority among source failure, cancellation, and cleanup during preparation. */
    @Test
    void sourceFailureCancellationAndCleanupHavePreparationPriority() {
        AtomicInteger readClose = new AtomicInteger();
        PreparationOutcome.Failed read =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawFdt(
                                        faultSource(fdt(), true, false, false, readClose))));
        assertEquals(FailureStage.RESOURCE, read.stage());
        assertEquals("resource.read_failed", read.failure().code().value());
        assertEquals(1, readClose.get());

        AtomicInteger shortClose = new AtomicInteger();
        PreparationOutcome.Failed shortRead =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawFdt(
                                        faultSource(fdt(), false, true, false, shortClose))));
        assertEquals(FailureStage.COORDINATION, shortRead.stage());
        assertEquals("input.source_contract", shortRead.failure().code().value());
        assertEquals(1, shortClose.get());

        Thread.interrupted();
        AtomicInteger cancelledClose = new AtomicInteger();
        try {
            PreparationOutcome.Cancelled cancelled =
                    assertInstanceOf(
                            PreparationOutcome.Cancelled.class,
                            KernelResources.prepare(
                                    TestSources.rawFdt(
                                            faultSource(
                                                    fdt(), false, false, true, cancelledClose))));
            assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1, cancelledClose.get());
        } finally {
            Thread.interrupted();
        }

        AtomicInteger cleanupClose = new AtomicInteger();
        PreparationOutcome.Failed cleanup =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawFdt(
                                        faultSource(
                                                fdt(), true, false, false, cleanupClose, true))));
        assertEquals(FailureStage.CLEANUP, cleanup.stage());
        assertEquals("resource.cleanup_failed", cleanup.failure().code().value());
        assertEquals(1, cleanupClose.get());
    }

    /** Checks that vendor_boot preserves child order and rejects malformed fixed headers. */
    @Test
    void vendorBootKeepsChildOrderAndRejectsOnlyBadFixedHeader() throws Exception {
        byte[] valid = fdt();
        byte[] malformed = fdt();
        ByteBuffer.wrap(malformed).order(ByteOrder.BIG_ENDIAN).putInt(8, 57);
        byte[] vendor = vendorBoot(concat(malformed, valid));
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.vendorBoot(source(vendor))));
        assertEquals(3, ready.resources().attempts().size());
        assertEquals(1, ready.resources().resources().size());
        assertEquals(
                SourceKind.VENDOR_BOOT, ready.resources().resources().get(0).origin().sourceKind());
        assertEquals(
                DetectedFormat.VENDOR_BOOT, ready.resources().resources().get(0).origin().format());
        assertEquals(
                OptionalInt.of(1), ((FdtBlob) ready.resources().resources().get(0)).childIndex());
        assertArrayEquals(valid, read((FdtBlob) ready.resources().resources().get(0)));
        assertEquals(SourceState.SOURCE_CORRUPT, ready.resources().attempts().get(1).state());
        assertEquals(0, ready.resources().attempts().get(1).childIndex());
        ready.resources().close();

        PreparationOutcome.Ready empty =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.vendorBoot(source(vendorBoot(new byte[0])))));
        assertEquals(SourceState.EMPTY, empty.resources().attempts().get(0).state());
        assertEquals("vendor_boot.no_dtb", empty.resources().attempts().get(0).code().value());
        empty.resources().close();
    }

    /**
     * Checks that container preparation reads only FDT headers and preserves reverse DTBO table
     * order.
     */
    @Test
    void containerPreparationReadsOnlyFdtHeadersAndPreservesReverseDtboTableOrder()
            throws Exception {
        byte[] tokenDamaged = fdt();
        ByteBuffer.wrap(tokenDamaged).order(ByteOrder.BIG_ENDIAN).putInt(56, 0xfeed);
        List<Span> vendorReads = new java.util.ArrayList<>();
        byte[] vendor = vendorBoot(tokenDamaged);
        PreparationOutcome.Ready vendorReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.vendorBoot(tracedSource(vendor, vendorReads))));
        assertEquals(2, vendorReady.resources().attempts().size());
        assertEquals(SourceState.READY, vendorReady.resources().attempts().get(0).state());
        assertEquals(SourceState.READY, vendorReady.resources().attempts().get(1).state());
        assertEquals(1, vendorReady.resources().resources().size());
        assertFalse(
                overlapsAny(vendorReads, 4096 + 56, 4), "vendor preparation must be header-only");
        vendorReady.resources().close();

        int headerSize = 32, entrySize = 32, tableEnd = headerSize + 2 * entrySize;
        int secondOffset = tableEnd + 32, firstOffset = secondOffset + tokenDamaged.length;
        byte[] reverse = dtboEntries(tokenDamaged, tokenDamaged, firstOffset, secondOffset);
        List<Span> dtboReads = new java.util.ArrayList<>();
        PreparationOutcome.Ready dtboReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.dtbo(tracedSource(reverse, dtboReads))));
        assertEquals(
                List.of(0, 1),
                dtboReady.resources().resources().stream()
                        .map(FdtBlob.class::cast)
                        .map(blob -> blob.childIndex().orElseThrow())
                        .toList(),
                dtboReady.resources().attempts().toString());
        assertEquals(
                List.of((long) firstOffset, (long) secondOffset),
                dtboReady.resources().resources().stream()
                        .map(KernelResource::origin)
                        .map(origin -> origin.sourceOffset().toBits())
                        .toList());
        assertFalse(
                overlapsAny(dtboReads, firstOffset + 56L, 4),
                "DTBO preparation must be header-only");
        assertFalse(
                overlapsAny(dtboReads, secondOffset + 56L, 4),
                "DTBO preparation must be header-only");
        dtboReady.resources().close();

        PreparationOutcome.Ready empty =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.dtbo(source(emptyDtbo()))));
        assertTrue(empty.resources().resources().isEmpty());
        assertEquals(SourceState.EMPTY, empty.resources().attempts().get(0).state());
        assertEquals("dtbo.no_entries", empty.resources().attempts().get(0).code().value());
        empty.resources().close();
    }

    /** Checks preservation of unsigned DTBO metadata and the padded source span. */
    @Test
    void dtboPreservesUnsignedMetadataAndPaddedInputSpan() throws Exception {
        byte[] fdt = fdt();
        byte[] dtbo = dtbo(fdt, 7);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.dtbo(source(dtbo))));
        FdtBlob blob = assertInstanceOf(FdtBlob.class, ready.resources().resources().get(0));
        assertEquals(OptionalInt.of(0), blob.childIndex());
        FdtBlob.DtboEntry metadata = blob.dtboEntry().orElseThrow();
        assertEquals(fdt.length + 7, metadata.declaredSize());
        assertEquals(0x80000001L, metadata.id());
        assertEquals(0xffffffffL, metadata.revision());
        assertEquals(List.of(0L, 0x80000000L, 0xffffffffL, 3L), metadata.custom());
        assertEquals(fdt.length, blob.size());
        assertEquals(fdt.length + 7, blob.origin().sourceLength().toBits());
        CoordinateMapping.Exact mapping =
                assertInstanceOf(CoordinateMapping.Exact.class, blob.origin().mappings().get(0));
        assertEquals(64L, mapping.inputOffset().toBits());
        assertEquals(0L, mapping.outputOffset().toBits());
        assertEquals(fdt.length, mapping.length().toBits());
        assertEquals(fdt.length + 7L, blob.origin().steps().get(0).inputLength().toBits());
        assertEquals(fdt.length, blob.origin().steps().get(0).outputByteCount().toBits());
        assertArrayEquals(fdt, read(blob));
        ready.resources().close();
    }

    /** Checks ELF root failure ordering and class-specific header lengths. */
    @Test
    void elfRootTerminalOrderUsesIdentAndClassSpecificHeaderLengths() throws Exception {
        assertElfTerminal(new byte[0], SourceState.EMPTY, "input.empty");
        assertElfTerminal(
                new byte[] {1, 2, 3, 4},
                SourceState.FORMAT_UNSUPPORTED,
                "input.format_unsupported");
        byte[] shortIdent = Arrays.copyOf(new byte[] {0x7f, 'E', 'L', 'F'}, 15);
        assertElfTerminal(shortIdent, SourceState.SOURCE_CORRUPT, "elf_fdt.header");
        byte[] unsupportedIdent = Arrays.copyOf(shortIdent, 16);
        unsupportedIdent[4] = 3;
        assertElfTerminal(unsupportedIdent, SourceState.FORMAT_UNSUPPORTED, "elf_fdt.ident");
        byte[] short32 = Arrays.copyOf(elf32NoProgramHeaders(), 51);
        assertElfTerminal(short32, SourceState.SOURCE_CORRUPT, "elf_fdt.header");
        byte[] badVersion = elf32NoProgramHeaders();
        ByteBuffer.wrap(badVersion).order(ByteOrder.LITTLE_ENDIAN).putInt(20, 2);
        assertElfTerminal(badVersion, SourceState.FORMAT_UNSUPPORTED, "elf_fdt.version");

        byte[] badHeaderSize = elf32NoProgramHeaders();
        ByteBuffer.wrap(badHeaderSize).order(ByteOrder.LITTLE_ENDIAN).putShort(40, (short) 0);
        assertElfTerminal(badHeaderSize, SourceState.SOURCE_CORRUPT, "elf_fdt.header_size");

        byte[] invalidExtendedCount = elf32NoProgramHeaders();
        ByteBuffer.wrap(invalidExtendedCount)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(28, 52)
                .putShort(42, (short) 32)
                .putShort(44, (short) 0xffff);
        assertElfTerminal(
                invalidExtendedCount, SourceState.SOURCE_CORRUPT, "elf_fdt.extended_program_count");

        byte[] invalidRange = elf64(fdt());
        ByteBuffer.wrap(invalidRange).order(ByteOrder.LITTLE_ENDIAN).putLong(32, -1L);
        assertElfTerminal(invalidRange, SourceState.SOURCE_CORRUPT, "elf_fdt.range");
    }

    /** Checks class-specific empty ELF headers and FDT discovery inside PT_LOAD segments. */
    @Test
    void elfPreparationAcceptsClassSpecificEmptyHeaderAndFindsFdtInPtLoad() throws Exception {
        byte[] empty32 = elf32NoProgramHeaders();
        PreparationOutcome.Ready empty =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.elfWithDeviceTrees(source(empty32))));
        assertEquals(SourceState.EMPTY, empty.resources().attempts().get(0).state());
        assertEquals("elf_fdt.no_blob", empty.resources().attempts().get(0).code().value());
        empty.resources().close();

        byte[] tree = fdt();
        byte[] elf = elf64(tree);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.elfWithDeviceTrees(source(elf))));
        assertEquals(
                SourceKind.ELF_DEVICE_TREES,
                ready.resources().resources().get(0).origin().sourceKind());
        FdtBlob view = assertInstanceOf(FdtBlob.class, ready.resources().resources().get(0));
        assertTrue(view.childIndex().isEmpty());
        assertEquals(DetectedFormat.ELF, view.origin().format());
        assertArrayEquals(tree, read(view));
        ready.resources().close();
    }

    /**
     * Checks long-offset reads from a public FDT resource without materializing the root source.
     */
    @Test
    void publicFdtResourceReadsAtLongRootOffsetWithoutMaterializingRoot() throws Exception {
        byte[] tree = fdt();
        long rootOffset = 0x8000_2000L;
        AtomicInteger closes = new AtomicInteger();
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.elfWithDeviceTrees(
                                        sparseElfSource(tree, rootOffset, closes))));
        try (PreparedResources owner = ready.resources()) {
            FdtBlob blob = assertInstanceOf(FdtBlob.class, owner.resources().get(0));
            assertEquals(rootOffset, blob.origin().sourceOffset().toBits());
            assertTrue(rootOffset > Integer.MAX_VALUE);
            assertArrayEquals(tree, read(blob));
        }
        assertEquals(1, closes.get());
    }

    /** Checks A301 vendor_boot child spans against the frozen independent fixture. */
    @Test
    void realA301VendorBootMatchesFrozenIndependentSpans() throws Exception {
        verifyRealContainer(
                A301_VENDOR,
                SourceKind.VENDOR_BOOT,
                "3d36db28b21ad097379b5d90b047a41e959b2f4f6b07a1b93ec7948a469e6b74",
                100663296L,
                List.of(
                        new Span(0xd4f000L, 0x6ab5dL),
                        new Span(0xdb9b5dL, 0x7a4e0L),
                        new Span(0xe3403dL, 0x7ebc6L)));
    }

    /** Checks A301 DTBO spans and metadata against the frozen independent fixture. */
    @Test
    void realA301DtboMatchesFrozenIndependentSpansAndMetadata() throws Exception {
        verifyRealContainer(
                A301_DTBO,
                SourceKind.DTBO,
                "7e4e0bc9199f2a26c52c0c1081b95a2c5e151cc2949cb4d4fd4f055c9a66f77d",
                25165824L,
                List.of(
                        new Span(0x300L, 0x5db54L),
                        new Span(0x5de54L, 0x1dfe3L),
                        new Span(0x7be37L, 0x5dbd8L),
                        new Span(0xd9a0fL, 0x1e087L),
                        new Span(0xf7a96L, 0x5ea58L),
                        new Span(0x1564eeL, 0x1e080L),
                        new Span(0x17456eL, 0x312f4L),
                        new Span(0x1a5862L, 0x1dfe4L),
                        new Span(0x1c3846L, 0x651ebL),
                        new Span(0x228a31L, 0x651cdL),
                        new Span(0x28dbfeL, 0x1e22eL),
                        new Span(0x2abe2cL, 0x5d663L),
                        new Span(0x30948fL, 0x1de1aL),
                        new Span(0x3272a9L, 0x5d5e7L),
                        new Span(0x384890L, 0x1dd7eL),
                        new Span(0x3a260eL, 0x5d75fL),
                        new Span(0x3ffd6dL, 0x1dd86L),
                        new Span(0x41daf3L, 0x5f58eL),
                        new Span(0x47d081L, 0x208b8L),
                        new Span(0x49d939L, 0x5f502L),
                        new Span(0x4fce3bL, 0x2081cL),
                        new Span(0x51d657L, 0x5f64eL),
                        new Span(0x57cca5L, 0x20814L)));
    }

    /** Checks A301 ELF PT_LOAD spans against the frozen independent fixture. */
    @Test
    void realA301ElfMatchesFrozenIndependentPtLoadSpans() throws Exception {
        verifyRealContainer(
                A301_ELF,
                SourceKind.ELF_DEVICE_TREES,
                "79d535f4228e01ff76b38154bbe350da1d89fedcdf05bbe1efe66e19846d0dca",
                184360L,
                List.of(new Span(0xcb20L, 0x343bL), new Span(0xff5cL, 0xdc65L)));
    }

    /** Represents a byte range expected to be read from a container. */
    private record Span(long offset, long size) {}

    /** Tracks source size and read and close counts for the FDT test fixture. */
    private static final class Counts {
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        final ArtifactSource source;

        /** Creates a counted in-memory source around the supplied bytes. */
        Counts(byte[] bytes) {
            source =
                    () -> {
                        opens.incrementAndGet();
                        return new ArtifactSource.ReadLease() {
                            /** Returns the byte-array size declared by the counted source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Counts the read and returns the requested byte range. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (offset < 0 || length < 1 || offset > bytes.length - length)
                                    throw new IOException("range");
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Counts closure of the fixture lease. */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
                    };
        }
    }
}
