/*
 * Tests that direct artifact sources preserve their declared facts, coordinates, byte windows,
 * and failure mapping.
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
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises direct resource factories and reads over synthetic and pinned real artifact sources.
 */
final class KernelResourcesDirectSourcesTest {
    /**
     * Runs a prepared symbol-text read that fails with the selected I/O behavior and checks
     * interruption and lease cleanup.
     */
    private static void assertPostReadyReadFailure(
            String message, boolean interrupted, ReadBehavior behavior) throws Exception {
        Thread.interrupted();
        byte[] bytes = ascii("0 T name\n");
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the fixture symbol text length. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /**
                             * Applies the selected read behavior to the requested slice of fixture
                             * symbol text.
                             */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                int ordinal = reads.getAndIncrement();
                                return behavior.read(
                                        ordinal,
                                        java.util.Arrays.copyOfRange(
                                                bytes,
                                                Math.toIntExact(offset),
                                                Math.toIntExact(offset) + length),
                                        length);
                            }

                            /** Increments the fixture close counter when its lease is released. */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.systemMap(source)));
        SymbolText resource =
                assertInstanceOf(SymbolText.class, ready.resources().resources().get(0));
        try {
            IOException failure = assertThrows(IOException.class, () -> resource.readFully(0, 3));
            assertEquals(message, failure.getMessage());
            assertEquals(interrupted, Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            ready.resources().close();
        }
        assertEquals(1, closes.get());
    }

    /**
     * Returns the pinned artifact fixtures with their hashes, source coordinates, kinds, and
     * factories.
     */
    private static List<Fixture> fixedFixtures() {
        return List.of(
                new Fixture(
                        "gki-android15-6.6-2024-08-r7-vmlinux",
                        173_513_248L,
                        "7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b",
                        23_548_552L,
                        5_870_685L,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        null,
                        source -> TestSources.rawBtf(source, BtfTarget.AARCH64_LE)),
                new Fixture(
                        "pixel5-live-vmlinux.btf",
                        5_731_074L,
                        "757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022",
                        0,
                        5_731_074L,
                        SourceKind.SYSFS_BTF_VMLINUX,
                        DetectedFormat.RAW_BTF,
                        null,
                        source -> TestSources.sysfsBtf(source, BtfTarget.AARCH64_LE)),
                new Fixture(
                        "aosp-gki66-12996908/System.map",
                        4_682_565L,
                        "4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10",
                        0,
                        4_682_565L,
                        SourceKind.SYSTEM_MAP,
                        DetectedFormat.SYMBOL_TEXT,
                        AddressSpace.STATIC_VIRTUAL,
                        TestSources::systemMap),
                new Fixture(
                        "issue-301-kallsyms.txt",
                        19_297_830L,
                        "f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837",
                        0,
                        19_297_830L,
                        SourceKind.KALLSYMS_TEXT,
                        DetectedFormat.SYMBOL_TEXT,
                        AddressSpace.RUNTIME_VIRTUAL,
                        source -> TestSources.kallsymsText(source, AddressSpace.RUNTIME_VIRTUAL)),
                new Fixture(
                        "pixel5-proc-kallsyms.txt",
                        9_299_349L,
                        "31848417b865f8cea0569294205ec49d8496724d59e08d04632f0c5792d00616",
                        0,
                        9_299_349L,
                        SourceKind.PROC_KALLSYMS,
                        DetectedFormat.SYMBOL_TEXT,
                        AddressSpace.RUNTIME_VIRTUAL,
                        TestSources::procKallsyms));
    }

    /**
     * Validates the pinned fixture identity, prepared resource metadata, sampled bytes, and single
     * open and close.
     */
    private static void verifyFixedFixture(String relativePath) throws Exception {
        Fixture fixture =
                fixedFixtures().stream()
                        .filter(item -> item.relativePath().equals(relativePath))
                        .findFirst()
                        .orElseThrow();
        Path defaultInputDirectory =
                Files.isDirectory(Path.of("build/test-input"))
                        ? Path.of("build/test-input")
                        : Path.of("../build/test-input");
        Path directory =
                Path.of(System.getProperty("kse.test.input.dir", defaultInputDirectory.toString()))
                        .toAbsolutePath()
                        .normalize();
        Path path = directory.resolve(fixture.relativePath());
        assumeTrue(Files.isRegularFile(path), "NOT_RUN: missing fixed A2a fixture " + path);
        long actualSize = Files.size(path);
        String actualSha256 = sha256(path);
        String identityDiagnostic =
                "NOT_RUN: A2a fixture oracle not executed because identity differs; path="
                        + path
                        + ", expectedSize="
                        + fixture.fileSize()
                        + ", actualSize="
                        + actualSize
                        + ", expectedSha256="
                        + fixture.sha256()
                        + ", actualSha256="
                        + actualSha256;
        assertAll(
                identityDiagnostic,
                () -> assertEquals(fixture.fileSize(), actualSize, identityDiagnostic),
                () -> assertEquals(fixture.sha256(), actualSha256, identityDiagnostic));
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                fileSource(path, fixture.sliceOffset(), fixture.sourceSize(), opens, closes);
        PreparationOutcome outcome = KernelResources.prepare(fixture.factory().apply(source));
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        outcome,
                        fixture.relativePath() + " outcome");
        assertEquals(1, opens.get(), fixture.relativePath() + " opens");
        assertEquals(1, ready.resources().attempts().size());
        assertSame(source, ready.resources().attempts().get(0).root());
        assertEquals(fixture.kind(), ready.resources().attempts().get(0).sourceKind());
        assertEquals(SourceState.READY, ready.resources().attempts().get(0).state());
        KernelResource resource = ready.resources().resources().get(0);
        assertEquals(
                fixture.sourceSize(), resource.size(), fixture.relativePath() + " resource size");
        assertSame(source, resource.origin().root());
        assertEquals(fixture.kind(), resource.origin().sourceKind());
        assertEquals(fixture.format(), resource.origin().format());
        assertEquals(UInt64.fromBits(0), resource.origin().sourceOffset());
        assertEquals(UInt64.fromBits(fixture.sourceSize()), resource.origin().sourceLength());
        assertTrue(resource.origin().steps().isEmpty());
        assertEquals(
                List.of(
                        new CoordinateMapping.Exact(
                                UInt64.fromBits(0),
                                UInt64.fromBits(0),
                                UInt64.fromBits(fixture.sourceSize()))),
                resource.origin().mappings());
        if (resource instanceof BtfTable table) {
            assertEquals(BtfTarget.AARCH64_LE, table.target());
            assertEquals(Endianness.LITTLE, table.endianness());
        } else {
            assertEquals(fixture.addressSpace(), ((SymbolText) resource).addressSpace());
        }
        for (long offset : windows(fixture.sourceSize()))
            assertArrayEquals(
                    readFile(path, fixture.sliceOffset() + offset, 32),
                    bytes(resource.readFully(offset, 32)),
                    fixture.relativePath() + " window " + offset);
        ready.resources().close();
        assertEquals(1, closes.get(), fixture.relativePath() + " closes");
        assertThrows(IllegalStateException.class, () -> resource.readFully(0, 1));
    }

    /**
     * Creates a BTF byte array with the requested endian marker, table offsets, lengths, and
     * trailing bytes.
     */
    private static byte[] btf(
            boolean bigEndian,
            int headerLength,
            int typeOffset,
            int typeLength,
            int stringOffset,
            int stringLength,
            int tailBytes) {
        ByteBuffer buffer =
                ByteBuffer.allocate(
                                headerLength
                                        + Math.max(
                                                typeOffset + typeLength,
                                                stringOffset + stringLength)
                                        + tailBytes)
                        .order(
                                bigEndian
                                        ? java.nio.ByteOrder.BIG_ENDIAN
                                        : java.nio.ByteOrder.LITTLE_ENDIAN);
        buffer.put(0, (byte) (bigEndian ? 0xeb : 0x9f));
        buffer.put(1, (byte) (bigEndian ? 0x9f : 0xeb));
        buffer.put(2, (byte) 1);
        buffer.put(3, (byte) 0);
        buffer.putInt(4, headerLength);
        buffer.putInt(8, typeOffset);
        buffer.putInt(12, typeLength);
        buffer.putInt(16, stringOffset);
        buffer.putInt(20, stringLength);
        if (stringLength > 0) {
            buffer.put(headerLength + stringOffset, (byte) 0);
            buffer.put(headerLength + stringOffset + stringLength - 1, (byte) 0);
        }
        return buffer.array();
    }

    /**
     * Prepares the supplied direct source and checks the resulting root attempt state, code,
     * length, and close count.
     */
    private static void assertAttempt(
            byte[] bytes,
            Function<ArtifactSource, KernelSource> factory,
            SourceState state,
            String code,
            long length)
            throws IOException {
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource counted = countedSource(bytes, new AtomicInteger(), closes);
        KernelSource direct = factory.apply(counted);
        PreparationOutcome.Ready ready =
                assertInstanceOf(PreparationOutcome.Ready.class, KernelResources.prepare(direct));
        assertTrue(ready.resources().resources().isEmpty());
        ResourceAttempt attempt = ready.resources().attempts().get(0);
        assertSame(direct, attempt.root());
        assertEquals(state, attempt.state());
        assertEquals(code, attempt.code().value());
        assertEquals(UInt64.fromBits(length), attempt.sourceLength());
        ready.resources().close();
        assertEquals(1, closes.get());
    }

    /** Creates a byte-array source that counts opens and closes for ownership assertions. */
    private static ArtifactSource countedSource(
            byte[] bytes, AtomicInteger opens, AtomicInteger closes) {
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                /** Returns the fixture array length as the source size. */
                @Override
                public long size() {
                    return bytes.length;
                }

                /** Copies the requested byte range into an owned chunk. */
                @Override
                public ByteBuffer readFully(long offset, int length) {
                    return ModelSupport.copyBytes(
                            ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                    .slice()
                                    .asReadOnlyBuffer());
                }

                /** Increments the fixture close counter when the lease closes. */
                @Override
                public void close() {
                    closes.incrementAndGet();
                }
            };
        };
    }

    /** Creates a file-backed source exposing the requested slice and recording opens and closes. */
    private static ArtifactSource fileSource(
            Path path,
            long sliceOffset,
            long sourceSize,
            AtomicInteger opens,
            AtomicInteger closes) {
        return () -> {
            opens.incrementAndGet();
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            return new ArtifactSource.ReadLease() {
                /** Returns the declared slice length as the source size. */
                @Override
                public long size() {
                    return sourceSize;
                }

                /**
                 * Reads an exact range at the configured file slice offset and fails if the fixture
                 * ends early.
                 */
                @Override
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    ByteBuffer buffer = ByteBuffer.allocate(length);
                    long at = sliceOffset + offset;
                    while (buffer.hasRemaining()) {
                        int count = channel.read(buffer, at + buffer.position());
                        if (count <= 0) throw new IOException("unexpected fixture EOF");
                    }
                    buffer.flip();
                    return ModelSupport.copyBytes(buffer.asReadOnlyBuffer());
                }

                /** Records the close and closes the file channel. */
                @Override
                public void close() throws IOException {
                    closes.incrementAndGet();
                    channel.close();
                }
            };
        };
    }

    /** Computes the complete file SHA-256 digest as lowercase hexadecimal. */
    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(1024 * 1024);
            while (channel.read(buffer) >= 0) {
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Selects the beginning, middle, and ending offsets used for fixture byte comparisons. */
    private static long[] windows(long size) {
        return new long[] {0, size / 2 - 16, size - 32};
    }

    /** Reads an exact byte window from the fixture file. */
    private static byte[] readFile(Path path, long offset, int length) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(length);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer, offset + buffer.position());
                if (count <= 0) throw new IOException("unexpected fixture EOF");
            }
            return buffer.array();
        }
    }

    /** Copies the remaining bytes in the chunk view into a new array. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] value = new byte[buffer.remaining()];
        buffer.get(value);
        return value;
    }

    /** Encodes fixture text as US-ASCII bytes. */
    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Checks that source factories freeze declarations and reject invalid parameter combinations
     * without opening the source.
     */
    @Test
    void sourceFactoriesFreezeDeclarationsAndRejectInvalidCombinationsWithoutOpening() {
        ArtifactSource source =
                () -> {
                    throw new AssertionError("factory must not open");
                };
        KernelSource raw = TestSources.rawBtf(source, BtfTarget.AARCH64_LE);
        KernelSource sysfs = TestSources.sysfsBtf(source, BtfTarget.AARCH64_BE);
        KernelSource systemMap = TestSources.systemMap(source);
        KernelSource saved = TestSources.kallsymsText(source, AddressSpace.RUNTIME_VIRTUAL);
        KernelSource proc = TestSources.procKallsyms(source);
        KernelSource image = TestSources.arm64Image(source);
        KernelSource boot = TestSources.androidBoot(source);

        assertEquals(SourceKind.RAW_BTF, raw.kind());
        assertEquals(Optional.of(BtfTarget.AARCH64_LE), raw.btfTarget());
        assertTrue(raw.addressSpace().isEmpty());
        assertEquals(SourceKind.SYSFS_BTF_VMLINUX, sysfs.kind());
        assertEquals(Optional.of(BtfTarget.AARCH64_BE), sysfs.btfTarget());
        assertEquals(Optional.of(AddressSpace.STATIC_VIRTUAL), systemMap.addressSpace());
        assertEquals(Optional.of(AddressSpace.RUNTIME_VIRTUAL), saved.addressSpace());
        assertEquals(Optional.of(AddressSpace.RUNTIME_VIRTUAL), proc.addressSpace());
        assertTrue(image.btfTarget().isEmpty());
        assertTrue(image.addressSpace().isEmpty());
        assertTrue(boot.btfTarget().isEmpty());
        assertTrue(boot.addressSpace().isEmpty());
        assertThrows(ModelConstructionException.class, () -> KernelSource.rawBtf(ByteBuffer.allocate(1), null));
        assertThrows(ModelConstructionException.class, () -> KernelSource.sysfsBtf(ByteBuffer.allocate(1), null));
        assertThrows(
                ModelConstructionException.class,
                () -> KernelSource.kallsymsText(ByteBuffer.allocate(1), AddressSpace.IMAGE_RELATIVE));
        assertThrows(
                ModelConstructionException.class,
                () -> KernelSource.kallsymsText(ByteBuffer.allocate(1), AddressSpace.PHYSICAL));
        assertThrows(
                ModelConstructionException.class,
                () -> KernelSource.rawBtf((ByteBuffer) null, BtfTarget.AARCH64_LE));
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
        assertEquals(0, BtfTable.class.getConstructors().length);
        assertEquals(0, SymbolText.class.getConstructors().length);
        assertEquals(0, ElfSymbolTable.class.getConstructors().length);
        assertEquals(0, ElfDataRegion.class.getConstructors().length);
    }

    /** Checks exact owners and coordinates for synthetic direct resources. */
    @Test
    void syntheticDirectResourcesHaveExactOwnerAndCoordinates() throws Exception {
        byte[] btf = btf(false, 24, 0, 0, 0, 1, 4);
        AtomicInteger btfOpens = new AtomicInteger();
        AtomicInteger btfCloses = new AtomicInteger();
        ArtifactSource btfSource = countedSource(btf, btfOpens, btfCloses);
        KernelSource btfRoute = TestSources.rawBtf(btfSource, BtfTarget.AARCH64_LE);
        PreparationOutcome.Ready btfReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                btfRoute));
        PreparedResources btfOwner = btfReady.resources();
        BtfTable table = assertInstanceOf(BtfTable.class, btfOwner.resources().get(0));
        assertEquals(Endianness.LITTLE, table.endianness());
        assertEquals(BtfTarget.AARCH64_LE, table.target());
        assertTrue(table.sectionIndex().isEmpty());
        assertEquals(25, table.size());
        assertSame(btfRoute, table.origin().root());
        assertEquals(DetectedFormat.RAW_BTF, table.origin().format());
        assertEquals(
                List.of(
                        new CoordinateMapping.Exact(
                                UInt64.fromBits(0),
                                UInt64.fromBits(0),
                                UInt64.fromBits(table.size()))),
                table.origin().mappings());
        assertSame(btfRoute, btfOwner.attempts().get(0).root());
        assertEquals(UInt64.fromBits(table.size()), btfOwner.attempts().get(0).sourceLength());
        assertArrayEquals(java.util.Arrays.copyOf(btf, 25), bytes(table.readFully(0, 25)));
        btfOwner.close();
        assertEquals(1, btfOpens.get());
        assertEquals(1, btfCloses.get());
        assertThrows(IllegalStateException.class, () -> table.readFully(0, 1));

        byte[] text = "ffffffffffffffff T _text\n".getBytes(StandardCharsets.US_ASCII);
        AtomicInteger textOpens = new AtomicInteger();
        AtomicInteger textCloses = new AtomicInteger();
        ArtifactSource textSource = countedSource(text, textOpens, textCloses);
        KernelSource textRoute = TestSources.kallsymsText(textSource, AddressSpace.STATIC_VIRTUAL);
        PreparationOutcome.Ready textReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                textRoute));
        PreparedResources textOwner = textReady.resources();
        SymbolText symbols = assertInstanceOf(SymbolText.class, textOwner.resources().get(0));
        assertEquals(AddressSpace.STATIC_VIRTUAL, symbols.addressSpace());
        assertEquals(DetectedFormat.SYMBOL_TEXT, symbols.origin().format());
        assertEquals(text.length, symbols.size());
        assertSame(textRoute, symbols.origin().root());
        assertEquals(
                List.of(
                        new CoordinateMapping.Exact(
                                UInt64.fromBits(0),
                                UInt64.fromBits(0),
                                UInt64.fromBits(text.length))),
                symbols.origin().mappings());
        assertArrayEquals(text, bytes(symbols.readFully(0, text.length)));
        textOwner.close();
        assertEquals(1, textOpens.get());
        assertEquals(1, textCloses.get());
        assertThrows(IllegalStateException.class, () -> symbols.readFully(0, 1));
    }

    /** Checks mapping of direct-resource read failures and preservation of the caller interrupt. */
    @Test
    void directResourceReadsMapSourceFailuresAndPreserveCancellationInterrupt() throws Exception {
        assertPostReadyReadFailure(
                "resource.read_failed",
                false,
                new ReadBehavior() {
                    /** Returns the requested fixture window unchanged. */
                    @Override
                    public ByteBuffer read(int ordinal, byte[] bytes, int length)
                            throws IOException {
                        if (ordinal == 1) throw new IOException("late source read");
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, 0, length).slice().asReadOnlyBuffer());
                    }
                });
        assertPostReadyReadFailure(
                "input.source_contract",
                false,
                new ReadBehavior() {
                    /** Throws the configured I/O failure for this read ordinal. */
                    @Override
                    public ByteBuffer read(int ordinal, byte[] bytes, int length) {
                        if (ordinal == 1)
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(new byte[length - 1]).asReadOnlyBuffer());
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, 0, length).slice().asReadOnlyBuffer());
                    }
                });
        assertPostReadyReadFailure(
                "input.source_contract",
                false,
                new ReadBehavior() {
                    /** Returns a short chunk to exercise exact-length validation. */
                    @Override
                    public ByteBuffer read(int ordinal, byte[] bytes, int length) {
                        if (ordinal == 1) return null;
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, 0, length).slice().asReadOnlyBuffer());
                    }
                });
        assertPostReadyReadFailure(
                "resource.read_failed",
                true,
                new ReadBehavior() {
                    /**
                     * Interrupts the current thread and returns the fixture bytes to exercise
                     * cancellation mapping.
                     */
                    @Override
                    public ByteBuffer read(int ordinal, byte[] bytes, int length) {
                        if (ordinal == 1) Thread.currentThread().interrupt();
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, 0, length).slice().asReadOnlyBuffer());
                    }
                });
    }

    /**
     * Exercises BTF table behavior when a read fails after preparation has already returned a ready
     * resource.
     */
    @Test
    void btfTablePostReadyReadFailureUsesDeclaredIOException() throws Exception {
        byte[] bytes = btf(false, 24, 0, 0, 0, 1, 4);
        AtomicBoolean failReads = new AtomicBoolean();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the declared size of the BTF test source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                if (failReads.get()) throw new IOException("post-ready BTF read");
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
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
                        KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE)));
        BtfTable table = assertInstanceOf(BtfTable.class, ready.resources().resources().get(0));
        failReads.set(true);
        IOException failure = assertThrows(IOException.class, () -> table.readFully(0, 1));
        assertEquals("resource.read_failed", failure.getMessage());
        ready.resources().close();
        assertEquals(1, closes.get());
    }

    /**
     * Checks that content errors remain attached to ready attempts and execution errors close
     * before returning an outcome.
     */
    @Test
    void contentFailuresRemainReadyAttemptsAndExecutionFailuresCloseBeforeOutcome()
            throws Exception {
        assertAttempt(
                new byte[0],
                source -> TestSources.rawBtf(source, BtfTarget.AARCH64_LE),
                SourceState.EMPTY,
                "input.empty",
                0);
        assertAttempt(
                new byte[] {1, 2, 3},
                source -> TestSources.rawBtf(source, BtfTarget.AARCH64_LE),
                SourceState.FORMAT_UNSUPPORTED,
                "input.format_unsupported",
                3);
        assertAttempt(
                btf(false, 24, 0, 0, 0, 1, 0),
                source -> TestSources.rawBtf(source, BtfTarget.AARCH64_BE),
                SourceState.TARGET_MISMATCH,
                "btf.target_mismatch",
                25);
        assertAttempt(
                ascii("\n \t\n"),
                TestSources::systemMap,
                SourceState.SYMBOL_ABSENT,
                "symbol.no_table",
                4);
        assertAttempt(
                ascii("bad\n0 T later\n"),
                TestSources::systemMap,
                SourceState.SOURCE_CORRUPT,
                "symbol.text_malformed",
                14);

        AtomicInteger readCloses = new AtomicInteger();
        ArtifactSource readFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the declared size of the first content-failure fixture. */
                            @Override
                            public long size() {
                                return 32;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) throws IOException {
                                throw new IOException("read");
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                readCloses.incrementAndGet();
                            }
                        };
        PreparationOutcome.Failed read =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.systemMap(readFailure)));
        assertEquals(FailureStage.RESOURCE, read.stage());
        assertEquals("resource.read_failed", read.failure().code().value());
        assertEquals(1, readCloses.get());

        AtomicInteger shortCloses = new AtomicInteger();
        ArtifactSource shortRead =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the fixture whose execution read fails. */
                            @Override
                            public long size() {
                                return 32;
                            }

                            /** Reads the requested byte range from this test fixture. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(new byte[length - 1]).asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test source and records or applies its configured close
                             * behavior.
                             */
                            @Override
                            public void close() {
                                shortCloses.incrementAndGet();
                            }
                        };
        PreparationOutcome.Failed contract =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.systemMap(shortRead)));
        assertEquals(FailureStage.COORDINATION, contract.stage());
        assertEquals("input.source_contract", contract.failure().code().value());
        assertEquals(1, shortCloses.get());

        PreparationOutcome.Failed open =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.procKallsyms(
                                        () -> {
                                            throw new IOException("open");
                                        })));
        assertEquals(FailureStage.RESOURCE, open.stage());
        assertEquals("resource.open_failed", open.failure().code().value());
    }

    /** Checks the pinned GKI BTF fixture fingerprint and selected byte windows. */
    @Test
    void realGkiBtfKeepsItsFingerprintAndByteWindows() throws Exception {
        verifyFixedFixture("gki-android15-6.6-2024-08-r7-vmlinux");
    }

    /** Checks the pinned Pixel sysfs BTF fixture fingerprint and selected byte windows. */
    @Test
    void realPixelSysfsBtfKeepsItsFingerprintAndByteWindows() throws Exception {
        verifyFixedFixture("pixel5-live-vmlinux.btf");
    }

    /** Checks the pinned AOSP System.map fingerprint and selected byte windows. */
    @Test
    void realAospSystemMapKeepsItsFingerprintAndByteWindows() throws Exception {
        verifyFixedFixture("aosp-gki66-12996908/System.map");
    }

    /** Checks the pinned issue 301 kallsyms fingerprint and selected byte windows. */
    @Test
    void realIssue301KallsymsKeepsItsFingerprintAndByteWindows() throws Exception {
        verifyFixedFixture("issue-301-kallsyms.txt");
    }

    /** Checks the pinned Pixel proc kallsyms fingerprint and selected byte windows. */
    @Test
    void realPixelProcKallsymsKeepsItsFingerprintAndByteWindows() throws Exception {
        verifyFixedFixture("pixel5-proc-kallsyms.txt");
    }

    /** Supplies a per-read transformation for the direct-source failure cases. */
    private interface ReadBehavior {
        /** Returns the supplied bytes for the selected read ordinal. */
        ByteBuffer read(int ordinal, byte[] bytes, int length) throws IOException;
    }

    /**
     * Describes a pinned source fixture, its identity, declared range, resource metadata, and
     * source factory.
     */
    private record Fixture(
            String relativePath,
            long fileSize,
            String sha256,
            long sliceOffset,
            long sourceSize,
            SourceKind kind,
            DetectedFormat format,
            AddressSpace addressSpace,
            Function<ArtifactSource, KernelSource> factory) {}
}
