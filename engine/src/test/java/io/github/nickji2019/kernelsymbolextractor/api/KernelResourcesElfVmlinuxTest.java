/*
 * Tests that ELF and vmlinux inputs expose only the supported section-backed kernel resource
 * views.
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises ELF section discovery, supported resource views, and the public companion API surface.
 */
final class KernelResourcesElfVmlinuxTest {
    private static final long SIZE = 173_513_248L;
    private static final String SHA =
            "7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b";
    // Fixed directly from the pinned llvm-readelf -SW output, not from the prepared views.
    private static final List<SectionOracle> GKI_SECTIONS =
            List.of(
                    section(
                            3,
                            ElfDataRegion.class,
                            ".rodata",
                            0x1050000,
                            0x5cffd4,
                            0xffffffc081040000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            5,
                            ElfDataRegion.class,
                            ".pci_fixup",
                            0x161ffe0,
                            0x2b90,
                            0xffffffc08160ffe0L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            7,
                            ElfDataRegion.class,
                            "__ksymtab",
                            0x1622b70,
                            0x91f8,
                            0xffffffc081612b70L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            8,
                            ElfDataRegion.class,
                            "__ksymtab_gpl",
                            0x162bd68,
                            0xdca4,
                            0xffffffc08161bd68L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            9,
                            ElfDataRegion.class,
                            "__kcrctab",
                            0x1639a0c,
                            0x30a8,
                            0xffffffc081629a0cL,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            10,
                            ElfDataRegion.class,
                            "__kcrctab_gpl",
                            0x163cab4,
                            0x498c,
                            0xffffffc08162cab4L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            11,
                            ElfDataRegion.class,
                            "__ksymtab_strings",
                            0x1641440,
                            0x2cdb8,
                            0xffffffc081631440L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            13,
                            ElfDataRegion.class,
                            "__param",
                            0x166e1f8,
                            0x3bb0,
                            0xffffffc08165e1f8L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            14,
                            ElfDataRegion.class,
                            "__modver",
                            0x1671da8,
                            0x3a8,
                            0xffffffc081661da8L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            15,
                            ElfDataRegion.class,
                            "__ex_table",
                            0x1672150,
                            0x30e4,
                            0xffffffc081662150L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            17,
                            BtfTable.class,
                            ".BTF",
                            0x1675288,
                            0x59945d,
                            0xffffffc081665288L,
                            DetectedFormat.RAW_BTF),
                    section(
                            18,
                            ElfDataRegion.class,
                            ".BTF_ids",
                            0x1c0e6e8,
                            0xa7c,
                            0xffffffc081bfe6e8L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            19,
                            ElfDataRegion.class,
                            ".hyp.rodata",
                            0x1c10000,
                            0x6000,
                            0xffffffc081c00000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            20,
                            ElfDataRegion.class,
                            ".got",
                            0x1c16000,
                            0x68,
                            0xffffffc081c06000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            21,
                            ElfDataRegion.class,
                            ".rodata.hyp_events",
                            0x1c16068,
                            0x288,
                            0xffffffc081c06068L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            26,
                            ElfDataRegion.class,
                            ".altinstructions",
                            0x1c888bc,
                            0x56bc8,
                            0xffffffc081c788bcL,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            27,
                            ElfDataRegion.class,
                            ".eh_frame",
                            0x1cdf488,
                            0x2ea600,
                            0xffffffc081ccf488L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            28,
                            ElfDataRegion.class,
                            ".init.data",
                            0x1fd5000,
                            0x1eee8,
                            0xffffffc081fc5000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            29,
                            ElfDataRegion.class,
                            ".data..percpu",
                            0x1ff4000,
                            0x15828,
                            0xffffffc081fe4000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            30,
                            ElfDataRegion.class,
                            ".hyp.data..percpu",
                            0x200a000,
                            0x4250,
                            0xffffffc081ffa000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            31,
                            ElfDataRegion.class,
                            ".hyp.reloc",
                            0x200e250,
                            0x6d4,
                            0xffffffc081ffe250L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            34,
                            ElfDataRegion.class,
                            ".data",
                            0x2020000,
                            0x1d3f70,
                            0xffffffc082010000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            35,
                            ElfDataRegion.class,
                            "__bug_table",
                            0x21f3f70,
                            0x25c44,
                            0xffffffc0821e3f70L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            36,
                            ElfDataRegion.class,
                            ".hyp.data",
                            0x2219bb8,
                            0x1448,
                            0xffffffc082209bb8L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            37,
                            ElfDataRegion.class,
                            ".mmuoff.data.write",
                            0x221b000,
                            8,
                            0xffffffc08220b000L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            38,
                            ElfDataRegion.class,
                            ".mmuoff.data.read",
                            0x221b800,
                            8,
                            0xffffffc08220b800L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            39,
                            ElfDataRegion.class,
                            ".pecoff_edata_padding",
                            0x221b808,
                            0x1f8,
                            0xffffffc08220b808L,
                            DetectedFormat.ELF_DATA_REGION),
                    section(
                            54,
                            ElfSymbolTable.class,
                            ".symtab",
                            0x977bbc8,
                            0x90e400,
                            0,
                            DetectedFormat.ELF_SYMBOL_TABLE));
    // Literal first eight bytes for every oracle view, captured from the pinned input
    // independently.
    private static final Map<Integer, String> GKI_FIRST_EIGHT =
            Map.ofEntries(
                    Map.entry(3, "696e697463616c6c"),
                    Map.entry(5, "8680ffff00020000"),
                    Map.entry(7, "588f04ff0ea60400"),
                    Map.entry(8, "50c0c1ffdff80100"),
                    Map.entry(9, "4f4b360c7a10c1c7"),
                    Map.entry(10, "6f8c1d23036f4bd9"),
                    Map.entry(11, "5f5f747261636570"),
                    Map.entry(13, "09000481c0ffffff"),
                    Map.entry(14, "1a155681c0ffffff"),
                    Map.entry(15, "183e9bfe183e9bfe"),
                    Map.entry(17, "9feb010018000000"),
                    Map.entry(18, "b527000002000000"),
                    Map.entry(19, "ffffffffffffffff"),
                    Map.entry(20, "34526681c0ffffff"),
                    Map.entry(21, "6879705f656e7465"),
                    Map.entry(26, "98bd39fe28c839fe"),
                    Map.entry(27, "1000000000000000"),
                    Map.entry(28, "0000000000000000"),
                    Map.entry(29, "00080180c0ffffff"),
                    Map.entry(30, "0000000000000000"),
                    Map.entry(31, "f036c0fffc36c0ff"),
                    Map.entry(34, "0000000000000000"),
                    Map.entry(35, "00c8a2ff33393eff"),
                    Map.entry(36, "0000000000000000"),
                    Map.entry(37, "0000000000000000"),
                    Map.entry(38, "ffffffffffffffff"),
                    Map.entry(39, "0000000000000000"),
                    Map.entry(54, "0000000000000000"));

    /** Creates the expected metadata for one prepared ELF section resource. */
    private static SectionOracle section(
            int index,
            Class<? extends KernelResource> type,
            String name,
            long offset,
            long size,
            long address,
            DetectedFormat format) {
        return new SectionOracle(
                index,
                type,
                name,
                offset,
                size,
                address,
                format,
                type == BtfTable.class
                        ? ArtifactConversionOperation.ELF_BTF_SECTION
                        : ArtifactConversionOperation.ELF_SECTION_SLICE);
    }

    /** Returns the section index from an ELF section-backed resource. */
    private static int sectionIndex(KernelResource resource) {
        if (resource instanceof BtfTable value) return value.sectionIndex().orElseThrow();
        if (resource instanceof ElfSymbolTable value) return value.sectionIndex();
        return ((ElfDataRegion) resource).sectionIndex();
    }

    /** Creates a counted file source for verifying ELF resource ownership. */
    private static ArtifactSource fileSource(
            Path path,
            java.util.concurrent.atomic.AtomicInteger opens,
            java.util.concurrent.atomic.AtomicInteger closes) {
        return () -> {
            opens.incrementAndGet();
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            long length = channel.size();
            return new ArtifactSource.ReadLease() {
                /** Reports the length of the ELF fixture file. */
                public long size() {
                    return length;
                }

                /** Reads the requested file window into an owned byte chunk. */
                public ByteBuffer readFully(long offset, int count) throws IOException {
                    if (offset < 0 || count < 1 || offset > length - count)
                        throw new IOException("range");
                    ByteBuffer buffer = ByteBuffer.allocate(count);
                    while (buffer.hasRemaining()) {
                        int read = channel.read(buffer, offset + buffer.position());
                        if (read < 0) throw new IOException("short file");
                    }
                    buffer.flip();
                    return ModelSupport.copyBytes(buffer.asReadOnlyBuffer());
                }

                /** Closes the channel and records the lease close. */
                public void close() throws IOException {
                    try {
                        channel.close();
                    } finally {
                        closes.incrementAndGet();
                    }
                }
            };
        };
    }

    /** Reads an exact window from an ELF fixture file. */
    private static byte[] readFile(Path path, long offset, int count) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(count);
            while (buffer.hasRemaining()) channel.read(buffer, offset + buffer.position());
            return buffer.array();
        }
    }

    /** Copies the readable chunk contents into an array. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    /** Checks the ELF factory and restricts its public resource types to the supported set. */
    @Test
    void elfFactoryAndPermittedResourceTypesAreClosed() {
        ArtifactSource source =
                () -> {
                    throw new AssertionError("must not open");
                };
        KernelSource selected = TestSources.elfVmlinux(source);
        assertEquals(SourceKind.ELF_VMLINUX, selected.kind());
        assertEquals("KernelSource[kind=ELF_VMLINUX]", selected.toString());
        assertTrue(selected.btfTarget().isEmpty());
        assertTrue(selected.addressSpace().isEmpty());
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
        assertEquals(0, ElfSymbolTable.class.getConstructors().length);
        assertEquals(0, ElfDataRegion.class.getConstructors().length);
    }

    /** Checks that the internal symbol companion is absent from generated public Javadoc. */
    @Test
    void internalSymbolCompanionIsAbsentFromPublishedJavadocs() throws Exception {
        String artifact = System.getProperty("kse.main.javadoc.jar");
        assertNotNull(artifact);
        try (java.util.jar.JarFile archive = new java.util.jar.JarFile(artifact)) {
            assertNull(
                    archive.getEntry(
                            "io/github/nickji2019/kernelsymbolextractor/internal/bridge/ElfSymbolTableSupport.html"));
        }
    }

    /**
     * Compares supported views prepared from the pinned GKI image with readelf section metadata.
     */
    @Test
    void realGkiPreparesSupportedViewsAgainstReadelfOracle() throws Exception {
        Path defaultInputDirectory =
                Files.isDirectory(Path.of("build/test-input"))
                        ? Path.of("build/test-input")
                        : Path.of("../build/test-input");
        Path directory =
                Path.of(System.getProperty("kse.test.input.dir", defaultInputDirectory.toString()))
                        .toAbsolutePath()
                        .normalize();
        Path path = directory.resolve("gki-android15-6.6-2024-08-r7-vmlinux");
        assumeTrue(Files.isRegularFile(path), "NOT_RUN: missing fixed GKI ELF fixture " + path);
        long actualSize = Files.size(path);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] block = new byte[1 << 20];
            int count;
            while ((count = input.read(block)) >= 0) if (count > 0) digest.update(block, 0, count);
        }
        String actualSha = HexFormat.of().formatHex(digest.digest());
        String identityDiagnostic =
                "fixture identity mismatch; extraction NOT_RUN at "
                        + path
                        + "; expectedSize="
                        + SIZE
                        + " actualSize="
                        + actualSize
                        + "; expectedSha256="
                        + SHA
                        + " actualSha256="
                        + actualSha
                        + "; pinned readelf oracle does not apply to different bytes";
        assertEquals(SIZE, actualSize, identityDiagnostic);
        assertEquals(SHA, actualSha, identityDiagnostic);

        java.util.concurrent.atomic.AtomicInteger opens =
                new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger closes =
                new java.util.concurrent.atomic.AtomicInteger();
        ArtifactSource source = fileSource(path, opens, closes);
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.elfVmlinux(source)));
        PreparedResources owner = ready.resources();
        try {
            assertEquals(1, owner.attempts().get(0).childIndex() == null ? 1 : 0);
            assertEquals(SourceState.READY, owner.attempts().get(0).state());
            assertSame(source, owner.attempts().get(0).root());
            assertEquals(
                    29, owner.attempts().size()); // root plus 28 independently classified sections
            List<KernelResource> resources = owner.resources();
            assertEquals(28, resources.size());
            assertEquals(1, resources.stream().filter(BtfTable.class::isInstance).count());
            assertEquals(1, resources.stream().filter(ElfSymbolTable.class::isInstance).count());
            assertEquals(26, resources.stream().filter(ElfDataRegion.class::isInstance).count());
            assertEquals(
                    List.of(
                            3, 5, 7, 8, 9, 10, 11, 13, 14, 15, 18, 19, 20, 21, 26, 27, 28, 29, 30,
                            31, 34, 35, 36, 37, 38, 39),
                    resources.stream()
                            .filter(ElfDataRegion.class::isInstance)
                            .map(r -> ((ElfDataRegion) r).sectionIndex())
                            .toList());
            Map<Integer, long[]> fixed =
                    Map.of(
                            3, new long[] {0x1050000L, 0x5cffd4L, 0xffffffc081040000L},
                            17, new long[] {23_548_552L, 5_870_685L, 0},
                            34, new long[] {0x2020000L, 0x1d3f70L, 0xffffffc082010000L},
                            54, new long[] {0x977bbc8L, 0x90e400L, 0});
            assertEquals(List.of(3, 17, 34, 54), fixed.keySet().stream().sorted().toList());
            assertEquals(
                    GKI_SECTIONS.stream().map(SectionOracle::index).toList(),
                    resources.stream().map(KernelResourcesElfVmlinuxTest::sectionIndex).toList());
            assertEquals(
                    GKI_SECTIONS.stream().map(SectionOracle::index).toList(),
                    owner.attempts().stream().skip(1).map(ResourceAttempt::childIndex).toList());
            for (int position = 0; position < GKI_SECTIONS.size(); position++) {
                KernelResource resource = resources.get(position);
                SectionOracle expected = GKI_SECTIONS.get(position);
                assertSame(source, resource.origin().root());
                assertEquals(SourceKind.ELF_VMLINUX, resource.origin().sourceKind());
                assertEquals(DetectedFormat.ELF, resource.origin().format());
                assertEquals(expected.type(), resource.getClass());
                assertEquals(expected.index(), sectionIndex(resource));
                String actualName =
                        resource instanceof ElfSymbolTable value
                                ? value.sectionName()
                                : resource instanceof ElfDataRegion value
                                        ? value.sectionName()
                                        : ".BTF";
                assertEquals(expected.name(), actualName);
                assertEquals(expected.offset(), resource.origin().sourceOffset().toBits());
                assertEquals(expected.size(), resource.origin().sourceLength().toBits());
                if (resource instanceof ElfDataRegion value)
                    assertEquals(expected.address(), value.sectionVirtualAddress().toBits());
                ArtifactConversionStep exactStep = resource.origin().steps().get(0);
                assertEquals(expected.operation(), exactStep.operation());
                assertEquals(UInt64.fromBits(expected.offset()), exactStep.inputOffset());
                assertEquals(UInt64.fromBits(expected.size()), exactStep.inputLength());
                assertEquals(expected.outputFormat(), exactStep.outputFormat());
                assertEquals(UInt64.fromBits(expected.size()), exactStep.outputByteCount());
                assertEquals(
                        expected.size(),
                        resource.size(),
                        "fixed view size for section " + expected.index());
                assertArrayEquals(
                        HexFormat.of().parseHex(GKI_FIRST_EIGHT.get(expected.index())),
                        bytes(resource.readFully(0, 8)),
                        "fixed GKI bytes for section " + expected.index());
                CoordinateMapping.Exact exact =
                        assertInstanceOf(
                                CoordinateMapping.Exact.class, resource.origin().mappings().get(0));
                assertEquals(UInt64.fromBits(expected.offset()), exact.inputOffset());
                assertEquals(UInt64.fromBits(0), exact.outputOffset());
                assertEquals(UInt64.fromBits(expected.size()), exact.length());
                if (resource.size() >= 16) {
                    long[] starts = {0, resource.size() / 2 - 8, resource.size() - 16};
                    for (long start : starts)
                        assertArrayEquals(
                                readFile(path, expected.offset() + start, 16),
                                bytes(resource.readFully(start, 16)),
                                "independent window for section " + expected.index());
                }
            }
            for (KernelResource resource : resources) {
                assertSame(source, resource.origin().root());
                assertEquals(SourceKind.ELF_VMLINUX, resource.origin().sourceKind());
                int index;
                long offset;
                long size;
                long address = 0;
                if (resource instanceof BtfTable btf) {
                    index = btf.sectionIndex().orElseThrow();
                    assertEquals(BtfTarget.AARCH64_LE, btf.target());
                    assertEquals(Endianness.LITTLE, btf.endianness());
                } else if (resource instanceof ElfSymbolTable symbols) {
                    index = symbols.sectionIndex();
                    assertEquals(183, symbols.elfMachine());
                    assertEquals(AddressSpace.STATIC_VIRTUAL, symbols.addressSpace());
                    assertEquals(".symtab", symbols.sectionName());
                } else {
                    ElfDataRegion data = assertInstanceOf(ElfDataRegion.class, resource);
                    index = data.sectionIndex();
                    address = data.sectionVirtualAddress().toBits();
                    assertEquals(183, data.elfMachine());
                }
                long[] expected = fixed.get(index);
                if (expected != null) {
                    offset = expected[0];
                    size = expected[1];
                    assertEquals(
                            offset,
                            resource.origin().sourceOffset().toBits(),
                            "section " + index + " offset");
                    assertEquals(
                            size,
                            resource.origin().sourceLength().toBits(),
                            "section " + index + " size");
                    if (expected[2] != 0)
                        assertEquals(expected[2], address, "section " + index + " address");
                }
                long viewSize = resource.size();
                long[] windows = {0, Math.max(0, viewSize / 2 - 11), Math.max(0, viewSize - 16)};
                for (long relative : windows) {
                    if (viewSize < 16) continue;
                    long rootOffset = resource.origin().sourceOffset().toBits() + relative;
                    assertArrayEquals(
                            readFile(path, rootOffset, 16),
                            bytes(resource.readFully(relative, 16)),
                            resource.getClass().getSimpleName()
                                    + " section "
                                    + index
                                    + " offset "
                                    + relative);
                }
                ArtifactConversionStep step = resource.origin().steps().get(0);
                assertEquals(
                        resource instanceof BtfTable
                                ? ArtifactConversionOperation.ELF_BTF_SECTION
                                : ArtifactConversionOperation.ELF_SECTION_SLICE,
                        step.operation());
                assertEquals(resource.origin().sourceOffset(), step.inputOffset());
                assertEquals(resource.origin().sourceLength(), step.inputLength());
            }
        } finally {
            owner.close();
        }
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    /**
     * Captures the section identity, coordinates, output format, and conversion operation expected
     * from preparation.
     */
    private record SectionOracle(
            int index,
            Class<? extends KernelResource> type,
            String name,
            long offset,
            long size,
            long address,
            DetectedFormat outputFormat,
            ArtifactConversionOperation operation) {}
}
