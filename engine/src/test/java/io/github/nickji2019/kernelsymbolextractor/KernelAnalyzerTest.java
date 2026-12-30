/*
 * Tests the public kernel analyzer across raw and prepared inputs, provider evidence, device-tree
 * scanning, resource failures, and provenance projection.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises end-to-end analyzer behavior using synthetic, malformed, and selected real kernel
 * artifacts.
 */
final class KernelAnalyzerTest {
    /** Encodes text as a NUL-terminated byte sequence for FDT properties. */
    private static byte[] nulText(String value) {
        return (value + "\0").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Encodes one cell value in big-endian byte order. */
    private static byte[] beCell(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array();
    }

    /** Copies the readable bytes from a bounded byte chunk into an array. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer view = chunk.asReadOnlyBuffer();
        byte[] result = new byte[view.remaining()];
        view.get(result);
        return result;
    }

    /** Returns a concise diagnostic string for a provider outcome. */
    private static String outcomeDetail(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return failed.stage()
                    + "/"
                    + failed.failure().code().value()
                    + "/"
                    + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return rejected.stage()
                    + "/"
                    + rejected.failure().code().value()
                    + "/"
                    + rejected.failure().detailCode().value();
        return String.valueOf(outcome);
    }

    /** Creates an immutable fixture node with the supplied properties and children. */
    private static FdtNodeSpec fdtNode(
            String name, Map<String, byte[]> properties, FdtNodeSpec... children) {
        return new FdtNodeSpec(name, properties, List.of(children));
    }

    /** Serializes a fixture node tree into a complete FDT image. */
    private static byte[] fdtImage(FdtNodeSpec root) {
        LinkedHashMap<String, Integer> offsets = new LinkedHashMap<>();
        java.util.function.Consumer<FdtNodeSpec> names =
                new java.util.function.Consumer<>() {
                    /**
                     * Emits the current fixture node and its descendants into the structure
                     * section.
                     */
                    @Override
                    public void accept(FdtNodeSpec node) {
                        node.properties().keySet().forEach(name -> offsets.putIfAbsent(name, 0));
                        node.children().forEach(this);
                    }
                };
        names.accept(root);
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        for (String name : new ArrayList<>(offsets.keySet())) {
            offsets.put(name, strings.size());
            strings.writeBytes((name + "\0").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream structure = new ByteArrayOutputStream();
        java.util.function.IntConsumer word =
                value ->
                        structure.writeBytes(
                                ByteBuffer.allocate(4)
                                        .order(ByteOrder.BIG_ENDIAN)
                                        .putInt(value)
                                        .array());
        java.util.function.Consumer<FdtNodeSpec> emit =
                new java.util.function.Consumer<>() {
                    /** Pads the property area to the alignment required by FDT encoding. */
                    private void align() {
                        while (structure.size() % 4 != 0) structure.write(0);
                    }

                    /**
                     * Emits a device-tree node and its properties into the binary structure stream.
                     */
                    @Override
                    public void accept(FdtNodeSpec node) {
                        word.accept(1);
                        structure.writeBytes(
                                node.name().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        structure.write(0);
                        align();
                        node.properties()
                                .forEach(
                                        (name, bytes) -> {
                                            word.accept(3);
                                            word.accept(bytes.length);
                                            word.accept(offsets.get(name));
                                            structure.writeBytes(bytes);
                                            align();
                                        });
                        node.children().forEach(this);
                        word.accept(2);
                    }
                };
        emit.accept(root);
        word.accept(9);
        int structOffset = 56, stringsOffset = structOffset + structure.size();
        int total = stringsOffset + strings.size();
        return ByteBuffer.allocate(total)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(0xd00dfeed)
                .putInt(total)
                .putInt(structOffset)
                .putInt(stringsOffset)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(strings.size())
                .putInt(structure.size())
                .putLong(0)
                .putLong(0)
                .put(structure.toByteArray())
                .put(strings.toByteArray())
                .array();
    }

    /** Builds an overlay fixture that targets the requested node and property. */
    private static byte[] overlayFixture(String targetPath, String propertyName, String value) {
        return fdtImage(
                fdtNode(
                        "",
                        Map.of(),
                        fdtNode(
                                "fragment@0",
                                Map.of("target-path", nulText(targetPath)),
                                fdtNode("__overlay__", Map.of(propertyName, nulText(value))))));
    }

    /** Builds a raw FDT fixture with the analyzer test's baseline structure. */
    private static byte[] rawFdtFixture() {
        return rawFdtFixture(false);
    }

    /** Builds a raw FDT fixture and optionally includes compatible-property data. */
    private static byte[] rawFdtFixture(boolean malformedCompatible) {
        byte[] compatible =
                (malformedCompatible ? "vendor,board" : "vendor,board\0vendor,soc\0")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] model = "device-tree-model\0".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] strings = "compatible\0model\0".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ByteBuffer structure = ByteBuffer.allocate(128).order(ByteOrder.BIG_ENDIAN);
        structure.putInt(1).putInt(0);
        structure.putInt(3).putInt(compatible.length).putInt(0).put(compatible);
        while (structure.position() % 4 != 0) structure.put((byte) 0);
        structure.putInt(1).put("soc\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        while (structure.position() % 4 != 0) structure.put((byte) 0);
        structure.putInt(3).putInt(model.length).putInt("compatible\0".length()).put(model);
        while (structure.position() % 4 != 0) structure.put((byte) 0);
        structure.putInt(2).putInt(2).putInt(9);
        int structSize = structure.position();
        int structOffset = 56;
        int stringsOffset = structOffset + structSize;
        ByteBuffer image =
                ByteBuffer.allocate(stringsOffset + strings.length).order(ByteOrder.BIG_ENDIAN);
        image.putInt(0xd00dfeed)
                .putInt(image.capacity())
                .putInt(structOffset)
                .putInt(stringsOffset)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(strings.length)
                .putInt(structSize);
        image.position(structOffset).put(structure.array(), 0, structSize).put(strings);
        return image.array();
    }

    /** Wraps bytes in an artifact source for analyzer input tests. */
    private static ArtifactSource byteSource(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the byte source length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads a byte range from the fixture source. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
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

    /** Builds an Android vendor_boot image with the supplied first and second payloads. */
    private static byte[] vendorBootFixture(byte[] first, byte[] second) {
        int page = 4096, header = 2112, ramdisk = 1, dtbOffset = 8192;
        byte[] result = new byte[dtbOffset + first.length + second.length];
        System.arraycopy(
                "VNDRBOOT".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, result, 0, 8);
        ByteBuffer out = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(8, 3)
                .putInt(12, page)
                .putInt(24, ramdisk)
                .putInt(2096, header)
                .putInt(2100, first.length + second.length);
        System.arraycopy(first, 0, result, dtbOffset, first.length);
        System.arraycopy(second, 0, result, dtbOffset + first.length, second.length);
        return result;
    }

    /** Builds a DTBO container containing the supplied FDT image. */
    private static byte[] dtboFixture(byte[] fdt) {
        int payload = 64;
        byte[] result = new byte[payload + fdt.length];
        ByteBuffer out = ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN);
        out.putInt(0, 0xd7b7ab1e)
                .putInt(4, result.length)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 1)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        out.putInt(32, fdt.length).putInt(36, payload).putInt(40, 7).putInt(44, 2);
        System.arraycopy(fdt, 0, result, payload, fdt.length);
        return result;
    }

    /** Builds an ELF fixture that exposes the FDT image in a selected section. */
    private static byte[] elfFdtFixture(byte[] fdt) {
        int payload = 4096;
        byte[] result = new byte[payload + fdt.length];
        result[0] = 0x7f;
        result[1] = 'E';
        result[2] = 'L';
        result[3] = 'F';
        result[4] = 2;
        result[5] = 1;
        result[6] = 1;
        ByteBuffer out = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort(16, (short) 2)
                .putShort(18, (short) 183)
                .putInt(20, 1)
                .putLong(32, 64)
                .putShort(52, (short) 64)
                .putShort(54, (short) 56)
                .putShort(56, (short) 1);
        out.putInt(64, 1)
                .putInt(68, 5)
                .putLong(72, payload)
                .putLong(80, 0)
                .putLong(88, 0)
                .putLong(96, fdt.length)
                .putLong(104, fdt.length)
                .putLong(112, 4096);
        System.arraycopy(fdt, 0, result, payload, fdt.length);
        return result;
    }

    /** Creates a source that fails when the analyzer reads it. */
    private static ArtifactSource readFailureSource() {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the failing source's declared size. */
                    @Override
                    public long size() {
                        return 64;
                    }

                    /** Throws the configured read failure for the requested source range. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                        throw new java.io.IOException("fixture read failure");
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Creates a source reporting an FDT property larger than the supported output capacity. */
    private static ArtifactSource oversizedFdtSource() {
        long propertySize = 0x80000000L;
        long structureOffset = 56;
        long structureSize = 8 + 12 + propertySize + 8;
        long stringsOffset = structureOffset + structureSize;
        byte[] strings = "large\0".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        long total = stringsOffset + strings.length;
        byte[] header =
                ByteBuffer.allocate(40)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0xd00dfeed)
                        .putInt((int) total)
                        .putInt((int) structureOffset)
                        .putInt((int) stringsOffset)
                        .putInt(40)
                        .putInt(17)
                        .putInt(16)
                        .putInt(0)
                        .putInt(strings.length)
                        .putInt((int) structureSize)
                        .array();
        byte[] structurePrefix =
                ByteBuffer.allocate(20)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(1)
                        .putInt(0)
                        .putInt(3)
                        .putInt((int) propertySize)
                        .putInt(0)
                        .array();
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the oversized fixture's declared source size. */
                    @Override
                    public long size() {
                        return total;
                    }

                    /**
                     * Reads a range from the oversized source, preserving its synthetic sparse
                     * contents.
                     */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        byte[] data = new byte[length];
                        copyRange(header, 0, data, offset);
                        copyRange(structurePrefix, structureOffset, data, offset);
                        copyRange(strings, stringsOffset, data, offset);
                        return ModelSupport.copyBytes(ByteBuffer.wrap(data).asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Copies a byte range between arrays using long coordinates and clipping to their overlap. */
    private static void copyRange(
            byte[] source, long sourceOffset, byte[] destination, long destinationOffset) {
        long start = Math.max(sourceOffset, destinationOffset);
        long end = Math.min(sourceOffset + source.length, destinationOffset + destination.length);
        if (start < end)
            System.arraycopy(
                    source,
                    Math.toIntExact(start - sourceOffset),
                    destination,
                    Math.toIntExact(start - destinationOffset),
                    Math.toIntExact(end - start));
    }

    /** Builds an analysis request for the supplied initialized objects. */
    private static AnalysisRequest objectRequest(FactQuery.InitializedObject... objects) {
        java.util.LinkedHashSet<FactQuery<?>> queries = new java.util.LinkedHashSet<>();
        for (FactQuery.InitializedObject object : objects) {
            queries.add(layoutQuery(object));
            queries.add(symbolQuery(object));
            queries.add(object);
        }
        return new AnalysisRequest(new ArrayList<>(queries));
    }

    /** Creates a structure-layout query for one initialized object. */
    private static FactQuery.StructLayout layoutQuery(FactQuery.InitializedObject object) {
        return FactQuery.structLayout(object.scope(), object.typeName(), object.verification());
    }

    /** Creates a symbol-lookup query for one initialized object. */
    private static FactQuery.SymbolLookup symbolQuery(FactQuery.InitializedObject object) {
        return FactQuery.symbol(
                object.scope(),
                object.symbolName(),
                AddressSpace.TEXT_RELATIVE,
                object.verification());
    }

    /** Asserts the physical occurrences and coordinate metadata attached to BTF evidence. */
    private static void assertBtfOccurrenceEvidence(
            KernelInput input,
            List<Long> expectedLeafOffsets,
            Integer containerLength,
            long firstTableOffset) {
        FactQuery.MemberOffset query = FactQuery.memberOffset("sample", "field");
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(request, input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        FactResult<FactValue.OffsetValue> result = report.result(query);
        assertEquals(FactState.VALUE, result.state(), String.valueOf(input));
        assertEquals(1, result.candidates().size());
        List<FactEvidence> evidence = result.candidates().get(0).evidence();
        assertEquals(2, evidence.size());
        assertNotSame(evidence.get(0).source(), evidence.get(1).source());
        List<Long> leafOffsets =
                evidence.stream()
                        .map(
                                item -> {
                                    EvidenceLocation.ViewAndLeaf location =
                                            assertInstanceOf(
                                                    EvidenceLocation.ViewAndLeaf.class,
                                                    item.location());
                                    EvidenceLocation.ArtifactByteRange record =
                                            assertInstanceOf(
                                                    EvidenceLocation.ArtifactByteRange.class,
                                                    location.viewLocation());
                                    assertTrue(
                                            record.offset().toBits() + record.length().toBits()
                                                    <= 82L);
                                    EvidenceLocation.ArtifactByteRange leaf =
                                            assertInstanceOf(
                                                    EvidenceLocation.ArtifactByteRange.class,
                                                    location.leafLocation());
                                    assertTrue(
                                            leaf.offset().toBits() + leaf.length().toBits()
                                                    <= item.source().sourceByteCount().toBits());
                                    ViewProvenance.SingleSourcePath path =
                                            assertInstanceOf(
                                                    ViewProvenance.SingleSourcePath.class,
                                                    location.provenance());
                                    List<ViewProvenance.Conversion> tableSlices =
                                            path.steps().stream()
                                                    .filter(
                                                            step ->
                                                                    step.operation()
                                                                            == ArtifactConversionOperation
                                                                                    .IMAGE_BTF_SLICE)
                                                    .toList();
                                    assertEquals(1, tableSlices.size());
                                    assertTrue(
                                            tableSlices.get(0).inputOffset().toBits()
                                                            == firstTableOffset
                                                    || tableSlices.get(0).inputOffset().toBits()
                                                            == firstTableOffset + 82L);
                                    if (containerLength != null) {
                                        assertEquals(
                                                containerLength.longValue(),
                                                leaf.length().toBits());
                                        assertTrue(
                                                path.steps().stream()
                                                        .anyMatch(
                                                                step ->
                                                                        step.mapping()
                                                                                instanceof
                                                                                CoordinateMapping
                                                                                        .ContainerRangeOnly));
                                    } else {
                                        assertEquals(record.length(), leaf.length());
                                        assertTrue(
                                                path.steps().stream()
                                                        .allMatch(
                                                                step ->
                                                                        step.mapping()
                                                                                instanceof
                                                                                CoordinateMapping
                                                                                        .Exact));
                                    }
                                    return leaf.offset().toBits();
                                })
                        .sorted(Long::compareUnsigned)
                        .toList();
        assertEquals(expectedLeafOffsets, leafOffsets);
    }

    /** Builds an ARM BTF image by appending the supplied type and string tables. */
    private static byte[] btfArmImage(byte[] tables) {
        byte[] image = new byte[256 + tables.length];
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.length);
        System.arraycopy(tables, 0, image, 256, tables.length);
        return image;
    }

    /** Wraps a kernel payload in an Android boot image fixture. */
    private static byte[] androidBoot(byte[] kernelPayload) {
        byte[] boot = new byte[4096 + kernelPayload.length];
        System.arraycopy(
                "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, kernelPayload.length)
                .putInt(20, 1580)
                .putInt(40, 4);
        System.arraycopy(kernelPayload, 0, boot, 4096, kernelPayload.length);
        return boot;
    }

    /** Compresses the supplied bytes with gzip for boot-image tests. */
    private static byte[] gzipBytes(byte[] bytes) throws Exception {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(bytes);
        }
        return compressed.toByteArray();
    }

    /** Returns the lowercase SHA-256 digest of the supplied bytes. */
    private static String sha256Hex(byte[] bytes) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder result = new StringBuilder(digest.length * 2);
        for (byte value : digest) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    /** Re-merges a combined report to verify merge stability and retained evidence. */
    private static CombinedFactReport remerge(CombinedFactReport report) {
        return CombinedFactReport.merge(report.request(), report.producer(), List.of(report));
    }

    /** Creates prepared resources containing a sparse FDT fixture. */
    private static PreparedResources sparsePreparedFdt() {
        long valueLength = 0x8000_0020L;
        long valueOffset = 76;
        long stringsOffset = 56 + 28 + valueLength;
        long tailOffset = valueOffset + valueLength;
        long totalSize = stringsOffset + 8;
        byte[] prefix = new byte[76];
        ByteBuffer header = ByteBuffer.wrap(prefix).order(ByteOrder.BIG_ENDIAN);
        header.putInt(0, 0xd00dfeed)
                .putInt(4, (int) totalSize)
                .putInt(8, 56)
                .putInt(12, (int) stringsOffset)
                .putInt(16, 40)
                .putInt(20, 17)
                .putInt(24, 16)
                .putInt(28, 0)
                .putInt(32, 6)
                .putInt(36, (int) (28 + valueLength));
        header.putInt(56, 1)
                .put(60, (byte) 0)
                .putInt(64, 3)
                .putInt(68, (int) valueLength)
                .putInt(72, 0);
        byte[] strings = "model\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] tail =
                ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(2).putInt(9).array();
        KernelSource root = TestSources.rawFdt(byteSource(prefix));
        ResourceAttempt attempt =
                new ResourceAttempt(
                        root,
                        SourceKind.RAW_FDT,
                        SourceState.READY,
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("sparse"),
                        UInt64.fromBits(0),
                        UInt64.fromBits(totalSize),
                        null);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(attempt),
                        totalSize,
                        (offset, length) -> {
                            byte[] block = new byte[length];
                            copyOverlap(prefix, 0, offset, block);
                            copyOverlap(strings, stringsOffset, offset, block);
                            copyOverlap(tail, tailOffset, offset, block);
                            return ModelSupport.copyBytes(ByteBuffer.wrap(block).asReadOnlyBuffer());
                        },
                        List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        root,
                        SourceKind.RAW_FDT,
                        DetectedFormat.FDT,
                        UInt64.fromBits(0),
                        UInt64.fromBits(totalSize),
                        List.of(),
                        List.of());
        PreparedResourcesAccess.addFdtBlob(owner, origin, totalSize, 0, 0, null);
        return owner;
    }

    /** Copies only the overlap between source and requested ranges into the target buffer. */
    private static void copyOverlap(
            byte[] source, long sourceOffset, long requestedOffset, byte[] target) {
        long start = Math.max(sourceOffset, requestedOffset);
        long end = Math.min(sourceOffset + source.length, requestedOffset + target.length);
        if (start < end)
            System.arraycopy(
                    source,
                    (int) (start - sourceOffset),
                    target,
                    (int) (start - requestedOffset),
                    (int) (end - start));
    }

    /** Finds a named property chunk at the requested device-tree path. */
    private static DeviceTreeRecord.PropertyChunk propertyChunk(
            List<DeviceTreeRecord> records, String path, String name) {
        return records.stream()
                .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                .map(DeviceTreeRecord.PropertyChunk.class::cast)
                .filter(item -> item.path().equals(path) && item.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    /** Decodes a property chunk as text for fixture assertions. */
    private static String chunkText(DeviceTreeRecord.PropertyChunk chunk) {
        return new String(bytes(chunk.bytes()), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Builds an overlay fixture with the requested property value and target path. */
    private static byte[] overlayFixture(String value, String targetPath) {
        return fdtImage(
                fdtNode(
                        "",
                        Map.of(),
                        fdtNode(
                                "fragment@0",
                                Map.of("target-path", nulText(targetPath)),
                                fdtNode("__overlay__", Map.of("model", nulText(value))))));
    }

    /** Creates prepared resources whose reads fail with the requested typed fault. */
    private static PreparedResources faultyPrepared(
            PreparedResourcesAccess.ReadFaultKind kind, byte[] bytes) {
        KernelSource root = TestSources.rawFdt(byteSource(bytes));
        ResourceAttempt attempt =
                new ResourceAttempt(
                        root,
                        SourceKind.RAW_FDT,
                        SourceState.READY,
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "prepared"),
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        null);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(attempt),
                        bytes.length,
                        (offset, length) -> {
                            throw new java.io.UncheckedIOException(
                                    new PreparedResourcesAccess.ReadFault(
                                            kind, new java.io.IOException("fault")));
                        },
                        List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        root,
                        SourceKind.RAW_FDT,
                        DetectedFormat.FDT,
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        List.of(),
                        List.of());
        PreparedResourcesAccess.addFdtBlob(owner, origin, bytes.length, 0, 0, null);
        return owner;
    }

    /** Creates prepared resources whose read result violates the non-null source contract. */
    private static PreparedResources nullReadPrepared(byte[] bytes) {
        KernelSource root = TestSources.rawFdt(byteSource(bytes));
        ResourceAttempt attempt =
                new ResourceAttempt(
                        root,
                        SourceKind.RAW_FDT,
                        SourceState.READY,
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "prepared"),
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        null);
        PreparedResources owner =
                PreparedResourcesAccess.create(
                        List.of(attempt), bytes.length, (offset, length) -> null, List.of());
        ResourceOrigin origin =
                new ResourceOrigin(
                        root,
                        SourceKind.RAW_FDT,
                        DetectedFormat.FDT,
                        UInt64.fromBits(0),
                        UInt64.fromBits(bytes.length),
                        List.of(),
                        List.of());
        PreparedResourcesAccess.addFdtBlob(owner, origin, bytes.length, 0, 0, null);
        return owner;
    }

    /** Asserts that a parsed FDT root retains the expected source coordinate. */
    private static void assertPreparedRootOffset(FdtBlob blob, long rootStart) {
        ArrayList<DeviceTreeRecord> records = new ArrayList<>();
        var outcome = KernelExtractors.scanDeviceTree(blob, records::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        DeviceTreeRecord.Node root =
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                rootStart + root.location().leafViewOffset().toBits(),
                root.location().rootOffset().toBits());
        assertSame(blob.origin().root(), root.location().leaf().input().source());
    }

    /** Prepares one artifact source under the specified source kind. */
    private static PreparedResources prepared(SourceKind kind, byte[] bytes) {
        return prepared(kind, byteSource(bytes));
    }

    /** Prepares the specified artifact source under the requested source kind. */
    private static PreparedResources prepared(SourceKind kind, ArtifactSource artifact) {
        KernelSource source =
                switch (kind) {
                    case RAW_FDT -> TestSources.rawFdt(artifact);
                    case VENDOR_BOOT -> TestSources.vendorBoot(artifact);
                    case DTBO -> TestSources.dtbo(artifact);
                    case ELF_DEVICE_TREES -> TestSources.elfWithDeviceTrees(artifact);
                    default -> throw new IllegalArgumentException("unsupported test source");
                };
        return ((PreparationOutcome.Ready) KernelResources.prepare(source)).resources();
    }

    private static PreparedResources prepared(KernelSource source) {
        return ((PreparationOutcome.Ready) KernelResources.prepare(source)).resources();
    }

    /** Returns the sole FDT blob from prepared resources, asserting fixture shape. */
    private static FdtBlob onlyFdt(PreparedResources resources) {
        return resources.resources().stream()
                .filter(FdtBlob.class::isInstance)
                .map(FdtBlob.class::cast)
                .findFirst()
                .orElseThrow();
    }

    /** Creates a source that tracks close order and per-root close counts. */
    private static ArtifactSource countedSource(
            byte[] bytes, int sourceIndex, AtomicInteger[] closeCounts, List<Integer> closeOrder) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the counted source length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads the requested range from the counted source. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Records closure of this source in the supplied counters and order list. */
                    @Override
                    public void close() {
                        closeCounts[sourceIndex].incrementAndGet();
                        closeOrder.add(sourceIndex);
                    }
                };
    }

    /** Independent test token walk: returns the original BEGIN_NODE token byte offset. */
    private static long nodeBeginToken(byte[] fdt, String selectedPath) {
        ByteBuffer bytes = ByteBuffer.wrap(fdt).order(ByteOrder.BIG_ENDIAN);
        long position = Integer.toUnsignedLong(bytes.getInt(8));
        long end = position + Integer.toUnsignedLong(bytes.getInt(36));
        ArrayList<String> names = new ArrayList<>();
        while (position < end) {
            long tokenOffset = position;
            int token = bytes.getInt(Math.toIntExact(position));
            position += 4;
            if (token == 1) {
                int start = Math.toIntExact(position);
                int nul = start;
                while (bytes.get(nul) != 0) nul++;
                String name =
                        new String(
                                fdt, start, nul - start, java.nio.charset.StandardCharsets.UTF_8);
                if (names.isEmpty()) names.add("");
                else names.add(name);
                String path =
                        names.size() == 1
                                ? "/"
                                : "/" + String.join("/", names.subList(1, names.size()));
                if (path.equals(selectedPath)) return tokenOffset;
                position = (nul + 4L) & ~3L;
            } else if (token == 2) {
                names.remove(names.size() - 1);
            } else if (token == 3) {
                long length = Integer.toUnsignedLong(bytes.getInt(Math.toIntExact(position)));
                position += 8;
                position = (position + length + 3L) & ~3L;
            } else if (token == 4) {
                continue;
            } else if (token == 9) {
                break;
            } else throw new AssertionError("unexpected FDT token: " + token);
        }
        throw new AssertionError("node not found: " + selectedPath);
    }

    /** Creates an artifact source that counts reads of its contents. */
    private static ArtifactSource countingSource(byte[] content, AtomicInteger reads) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the counted source length. */
                    @Override
                    public long size() {
                        return content.length;
                    }

                    /** Reads bytes and increments the shared read counter. */
                    @Override
                    public ByteBuffer readFully(long offset, int length) {
                        reads.incrementAndGet();
                        return ModelSupport.copyBytes(
                                ByteBuffer.wrap(content, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** No cleanup is required for this in-memory fixture. */
                    @Override
                    public void close() {}
                };
    }

    /** Creates an evidence method for the requested family and recipe. */
    private static EvidenceMethod sizeMethod(EvidenceFamily family, String recipe) {
        return new EvidenceMethod(
                ProviderKind.BTF,
                family,
                new StableCode(recipe),
                java.util.Set.of(FactKind.TYPE_SIZE));
    }

    /** Returns the analyzer verification input cases used by parameterized assertions. */
    private static List<Arguments> verificationCases() {
        var a = sizeMethod(EvidenceFamily.TYPE_INFO, "fixture.a");
        var b = sizeMethod(EvidenceFamily.TYPE_INFO, "fixture.b");
        var c = sizeMethod(EvidenceFamily.TYPE_INFO, "fixture.c");
        var symbol = sizeMethod(EvidenceFamily.SYMBOL_TABLE, "fixture.a");
        var otherSymbol = sizeMethod(EvidenceFamily.SYMBOL_TABLE, "fixture.b");
        var metadata = sizeMethod(EvidenceFamily.IMAGE_METADATA, "fixture.a");
        var data = sizeMethod(EvidenceFamily.IMAGE_DATA, "fixture.a");
        var runtime = sizeMethod(EvidenceFamily.RUNTIME_OBSERVATION, "fixture.a");
        var one = new VerificationPolicy.RequireIndependentFamilies(1);
        var two = new VerificationPolicy.RequireIndependentFamilies(2);
        var five = new VerificationPolicy.RequireIndependentFamilies(5);
        var recipes = new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.TYPE_INFO, 2);
        var three = new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.TYPE_INFO, 3);
        return List.of(
                Arguments.of("one family", one, List.of(a), VerificationLevel.SINGLE_SOURCE, true),
                Arguments.of("one short", two, List.of(a), VerificationLevel.SINGLE_SOURCE, false),
                Arguments.of(
                        "same method on two sources",
                        two,
                        List.of(a, a),
                        VerificationLevel.SINGLE_SOURCE,
                        false),
                Arguments.of(
                        "two recipes, one family",
                        two,
                        List.of(a, b),
                        VerificationLevel.SAME_METHOD,
                        false),
                Arguments.of(
                        "two independent families",
                        two,
                        List.of(a, otherSymbol),
                        VerificationLevel.CROSS_METHOD,
                        true),
                Arguments.of(
                        "same code across families",
                        two,
                        List.of(a, symbol),
                        VerificationLevel.CROSS_METHOD,
                        true),
                Arguments.of(
                        "four of five",
                        five,
                        List.of(a, symbol, metadata, data),
                        VerificationLevel.CROSS_METHOD,
                        false),
                Arguments.of(
                        "five of five",
                        five,
                        List.of(a, symbol, metadata, data, runtime),
                        VerificationLevel.CROSS_METHOD,
                        true),
                Arguments.of(
                        "repeated recipe",
                        recipes,
                        List.of(a, a),
                        VerificationLevel.SINGLE_SOURCE,
                        false),
                Arguments.of(
                        "two recipes", recipes, List.of(a, b), VerificationLevel.SAME_METHOD, true),
                Arguments.of(
                        "wrong family only",
                        recipes,
                        List.of(symbol, otherSymbol),
                        VerificationLevel.SAME_METHOD,
                        false),
                Arguments.of(
                        "foreign recipe cannot help",
                        recipes,
                        List.of(a, otherSymbol),
                        VerificationLevel.CROSS_METHOD,
                        false),
                Arguments.of(
                        "mixed with two matching",
                        recipes,
                        List.of(b, symbol, a),
                        VerificationLevel.CROSS_METHOD,
                        true),
                Arguments.of(
                        "duplicate cannot be third",
                        three,
                        List.of(a, b, a),
                        VerificationLevel.SAME_METHOD,
                        false),
                Arguments.of(
                        "three recipes",
                        three,
                        List.of(a, b, c),
                        VerificationLevel.SAME_METHOD,
                        true),
                Arguments.of(
                        "maximum recipe minimum",
                        new VerificationPolicy.AllowIndependentRecipes(
                                EvidenceFamily.TYPE_INFO, Integer.MAX_VALUE),
                        List.of(a, b),
                        VerificationLevel.SAME_METHOD,
                        false));
    }

    /**
     * Creates a provider for a structure-layout query with the supplied producer identity and size.
     */
    private static KernelEvidenceProvider<String> layoutProvider(
            FactQuery.StructLayout query, ExtractorBuildIdentity producer, UInt64 byteSize) {
        return new KernelEvidenceProvider<>() {
            /** Returns the fixture provider kind. */
            @Override
            public ProviderKind kind() {
                return ProviderKind.BTF;
            }

            /** Reports whether this fixture provider accepts the candidate query and input. */
            @Override
            public boolean supports(FactQuery<?> candidate, String input) {
                return query.equals(candidate);
            }

            /** Returns the fixture provider outcome for the requested analysis. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, String input) {
                return new ExtractionOutcome.Completed<>(
                        EngineFactReportFixtures.report(
                                request,
                                producer,
                                ProviderKind.BTF,
                                SourceKind.RAW_BTF,
                                DetectedFormat.RAW_BTF,
                                candidate ->
                                        candidate.equals(query)
                                                ? new FactValue.StructLayoutValue(
                                                        new LayoutType.StructType(
                                                                "cred", byteSize, List.of()))
                                                : null));
            }
        };
    }

    /** Wraps a type-size query and report in a provider call. */
    private static ProviderCall<String> providerCall(
            FactQuery.TypeSize query, ProviderFactReport report) {
        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /** Returns the fixture provider kind. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether the fixture provider supports the candidate query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return query.equals(candidate);
                    }

                    /** Returns this fixture provider's outcome for the analysis request. */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest ignored, String input) {
                        return new ExtractionOutcome.Completed<>(report);
                    }
                };
        return new ProviderCall<>(provider, "fixture");
    }

    /**
     * Builds type-size evidence with the supplied methods, verification level, and satisfaction
     * state.
     */
    private static ProviderFactReport typeSizeReport(
            ExtractorBuildIdentity producer,
            FactQuery.TypeSize query,
            List<EvidenceMethod> methods,
            VerificationLevel level,
            boolean satisfied) {
        var attempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var evidence = new ArrayList<FactEvidence>();
        for (var method : methods) {
            var source =
                    new SourceAttempt(
                            query.scope(),
                            SourceKind.RAW_BTF,
                            DetectedFormat.RAW_BTF,
                            SourceState.READY,
                            new StableCode("fixture.source_ready"),
                            UInt64.fromBits(64),
                            attempt);
            evidence.add(
                    new CandidateEvidence(
                            FactKind.TYPE_SIZE,
                            method,
                            source,
                            new EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(16), UInt64.fromBits(4)),
                            List.of()));
        }
        var value = new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE);
        var candidate = new ValueCandidate<>(value, level, satisfied, evidence);
        var result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        return new ProviderFactReport(
                AnalysisRequest.of(query),
                producer,
                ProviderKind.BTF,
                List.of(new FactEntry<>(query, result)),
                evidence.stream().map(FactEvidence::source).toList(),
                attempt);
    }

    /** Opens a file-backed source for analyzer tests. */
    private static ArtifactSource fileSource(Path path) {
        return fileSource(path, null, null);
    }

    /** Opens a file-backed source and tracks its open and close counts. */
    private static ArtifactSource fileSource(Path path, AtomicInteger opens, AtomicInteger closes) {
        return () -> {
            if (opens != null) opens.incrementAndGet();
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                /** Returns the file source length. */
                @Override
                public long size() {
                    return size;
                }

                /** Reads the requested file range. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }

                /** Closes the file-backed source. */
                @Override
                public void close() throws java.io.IOException {
                    try {
                        file.close();
                    } finally {
                        if (closes != null) closes.incrementAndGet();
                    }
                }
            };
        };
    }

    /**
     * Asserts that two fact results agree in semantic content while reporting the supplied
     * assertion context.
     */
    private static void assertFactSemanticsEqual(
            FactResult<?> expected, FactResult<?> actual, String message) {
        assertEquals(expected.state(), actual.state(), message + " state");
        assertEquals(expected.complete(), actual.complete(), message + " completeness");
        assertEquals(expected.diagnostics(), actual.diagnostics(), message + " diagnostics");
        assertEquals(
                expected.candidates().stream().map(ValueCandidate::value).toList(),
                actual.candidates().stream().map(ValueCandidate::value).toList(),
                message + " values");
        assertEquals(
                expected.candidates().stream()
                        .map(
                                candidate ->
                                        List.of(
                                                candidate.evidenceLevel(),
                                                candidate.policySatisfied(),
                                                candidate.evidence().stream()
                                                        .map(
                                                                evidence ->
                                                                        List.of(
                                                                                ((CandidateEvidence)
                                                                                                evidence)
                                                                                        .factKind(),
                                                                                evidence.method(),
                                                                                sourceSemantics(
                                                                                        evidence
                                                                                                .source()),
                                                                                locationSemantics(
                                                                                        evidence
                                                                                                .location()),
                                                                                evidence
                                                                                        .supports()
                                                                                        .stream()
                                                                                        .map(
                                                                                                KernelAnalyzerTest
                                                                                                        ::supportSemantics)
                                                                                        .toList()))
                                                        .toList()))
                        .toList(),
                actual.candidates().stream()
                        .map(
                                candidate ->
                                        List.of(
                                                candidate.evidenceLevel(),
                                                candidate.policySatisfied(),
                                                candidate.evidence().stream()
                                                        .map(
                                                                evidence ->
                                                                        List.of(
                                                                                ((CandidateEvidence)
                                                                                                evidence)
                                                                                        .factKind(),
                                                                                evidence.method(),
                                                                                sourceSemantics(
                                                                                        evidence
                                                                                                .source()),
                                                                                locationSemantics(
                                                                                        evidence
                                                                                                .location()),
                                                                                evidence
                                                                                        .supports()
                                                                                        .stream()
                                                                                        .map(
                                                                                                KernelAnalyzerTest
                                                                                                        ::supportSemantics)
                                                                                        .toList()))
                                                        .toList()))
                        .toList(),
                message + " evidence semantics");
        assertEquals(
                expected.attempts().stream().map(KernelAnalyzerTest::attemptSemantics).toList(),
                actual.attempts().stream().map(KernelAnalyzerTest::attemptSemantics).toList(),
                message + " attempts");
    }

    /** Projects the stable semantic fields of an attempt for equality assertions. */
    private static Object attemptSemantics(FactAttempt attempt) {
        if (attempt instanceof FactAttempt.FromSource source)
            return List.of(
                    "source",
                    source.query(),
                    source.state(),
                    source.reason(),
                    sourceSemantics(source.source()),
                    source.viewProvenance().map(KernelAnalyzerTest::provenanceSemantics));
        if (attempt instanceof FactAttempt.FromProvider provider)
            return List.of(
                    "provider",
                    provider.query(),
                    provider.state(),
                    provider.reason(),
                    provider.provider().kind(),
                    provider.provider().terminal(),
                    provider.provider().reason());
        return List.of("no-input", attempt.query(), attempt.state(), attempt.reason());
    }

    /** Projects the stable semantic fields of a support observation for equality assertions. */
    private static Object supportSemantics(SupportObservation support) {
        return List.of(
                support.query(),
                support.value(),
                support.method(),
                locationSemantics(support.location()),
                support.source().map(KernelAnalyzerTest::sourceSemantics),
                support.supports().stream().map(KernelAnalyzerTest::supportSemantics).toList(),
                support.dependencyLink().map(DependencyLink::query));
    }

    /**
     * Projects source-attempt identity, metadata, and terminal semantics for equality assertions.
     */
    private static List<Object> sourceSemantics(SourceAttempt source) {
        ProviderAttempt provider = source.providerAttempt();
        return List.of(
                source.scope(),
                source.sourceKind(),
                source.detectedFormat(),
                source.state(),
                source.reason(),
                java.util.Optional.ofNullable(source.sourceByteCount()),
                provider.kind(),
                provider.terminal(),
                provider.reason());
    }

    /** Projects the location fields used when comparing evidence locations. */
    private static Object locationSemantics(EvidenceLocation location) {
        if (location instanceof EvidenceLocation.ArtifactByteRange range)
            return List.of("range", range.offset(), range.length());
        if (location instanceof EvidenceLocation.FunctionOffset function)
            return List.of(
                    "function",
                    function.symbolName(),
                    function.functionStart(),
                    function.addressSpace(),
                    function.instructionOffset(),
                    function.byteLength());
        if (location instanceof EvidenceLocation.LiveRecord record)
            return List.of("record", record.recordIndex());
        if (location instanceof EvidenceLocation.Derived derived)
            return List.of("derived", derived.key());
        if (location instanceof EvidenceLocation.InitializedObject object)
            return List.of(
                    "object",
                    object.symbolName(),
                    object.typeName(),
                    object.symbolTextOffset(),
                    object.textImageOffset(),
                    object.imageByteOffset(),
                    object.effectiveImageByteCount(),
                    object.objectByteSize());
        EvidenceLocation.ViewAndLeaf view = (EvidenceLocation.ViewAndLeaf) location;
        return List.of(
                "view-leaf",
                locationSemantics(view.viewLocation()),
                locationSemantics(view.leafLocation()),
                provenanceSemantics(view.provenance()),
                sourceSemantics(view.source()));
    }

    /** Projects provenance root, leaf, and transformation data for semantic comparison. */
    private static Object provenanceSemantics(ViewProvenance provenance) {
        if (provenance instanceof ViewProvenance.SingleSourcePath path)
            return List.of(
                    "single",
                    sourceSemantics(path.root()),
                    sourceSemantics(path.source()),
                    path.steps().stream().map(KernelAnalyzerTest::conversionSemantics).toList(),
                    terminalSemantics(path.terminal()));
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) provenance;
        return List.of(
                "composite",
                composite.operation(),
                composite.contributions().stream()
                        .map(
                                contribution ->
                                        List.of(
                                                contribution.role(),
                                                provenanceSemantics(contribution.inputProvenance()),
                                                contribution
                                                        .source()
                                                        .map(KernelAnalyzerTest::sourceSemantics)))
                        .toList(),
                terminalSemantics(composite.terminal()));
    }

    /** Projects the source and transformation details of one provenance conversion step. */
    private static List<Object> conversionSemantics(ViewProvenance.Conversion step) {
        Object mapping =
                step.mapping() instanceof CoordinateMapping.Exact exact
                        ? List.of(
                                "exact", exact.inputOffset(), exact.outputOffset(), exact.length())
                        : List.of(
                                "container",
                                ((CoordinateMapping.ContainerRangeOnly) step.mapping())
                                        .inputOffset(),
                                ((CoordinateMapping.ContainerRangeOnly) step.mapping())
                                        .inputLength());
        return List.of(
                step.operation(),
                step.inputOffset(),
                step.inputLength(),
                step.outputFormat(),
                step.outputByteCount(),
                mapping);
    }

    /** Projects the observable fields of a view terminal for semantic comparison. */
    private static Object terminalSemantics(ViewTerminal terminal) {
        return terminal instanceof ViewTerminal.Completed
                ? List.of("completed")
                : List.of("failed", ((ViewTerminal.Failed) terminal).reason());
    }

    /** Creates the baseline analysis request used by analyzer tests. */
    private static AnalysisRequest request() {
        return AnalysisRequest.of(memberQuery());
    }

    /** Creates the baseline member-offset query. */
    private static FactQuery.MemberOffset memberQuery() {
        return FactQuery.memberOffset(
                "cred", List.of("usage"), new VerificationPolicy.RequireIndependentFamilies(1));
    }

    /**
     * Creates a provider fixture with the supplied query, kind, source kind, and detected format.
     */
    private static KernelEvidenceProvider<String> typedProvider(
            FactQuery.TypeSize query,
            ProviderKind kind,
            SourceKind sourceKind,
            DetectedFormat format) {
        ExtractorBuildIdentity producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        FactValue.OffsetValue value =
                new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE);
        ProviderFactReport report =
                EngineFactReportFixtures.report(
                        AnalysisRequest.of(query),
                        producer,
                        kind,
                        sourceKind,
                        format,
                        candidateQuery -> candidateQuery.equals(query) ? value : null);
        return new KernelEvidenceProvider<>() {
            /** Returns the configured provider kind. */
            @Override
            public ProviderKind kind() {
                return kind;
            }

            /** Reports whether the typed fixture provider supports the candidate query. */
            @Override
            public boolean supports(FactQuery<?> candidateQuery, String input) {
                return query.equals(candidateQuery);
            }

            /** Returns the typed fixture provider's outcome for the requested analysis. */
            @Override
            public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest requested, String input) {
                return new ExtractionOutcome.Completed<>(report);
            }
        };
    }

    /** Builds the compact BTF fixture used to test type and member queries. */
    private static byte[] tinyBtf() {
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer output =
                ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        output.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        output.putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        output.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        output.putInt(5).putInt((4 << 24) | 1).putInt(16);
        output.putInt(9).putInt(1).putInt(32);
        output.put(strings);
        return output.array();
    }

    /** Checks that input analyzer projects only caller queries. */
    @Test
    void inputAnalyzerProjectsOnlyCallerQueries() {
        FactQuery.TypeSize query =
                FactQuery.typeSize(
                        "task_struct", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var outcome = PreparedAnalyzerTestSupport.analyze(request, List.of(), List.of());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertEquals(request, report.request());
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
    }

    /** Checks that equal image BTF occurrences keep physical evidence in typed projection. */
    @Test
    void equalImageBtfOccurrencesKeepPhysicalEvidenceInTypedProjection() throws Exception {
        String fixtureDir = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR");
        Assumptions.assumeTrue(fixtureDir != null, "external BTF multi fixture directory required");
        byte[] tables = Files.readAllBytes(Path.of(fixtureDir, "two-complete-same-value.img"));
        assertEquals(164, tables.length);
        assertEquals(
                "a08c9da616d9f9b3a3aefc1fa5b096cbf9c3318b1a039d8ddc95745677d59f7b",
                sha256Hex(tables));
        byte[] image = new byte[256 + tables.length];
        System.arraycopy(
                "ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.length);
        System.arraycopy(tables, 0, image, 256, tables.length);
        byte[] boot = new byte[4096 + image.length];
        System.arraycopy(
                "ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, image.length)
                .putInt(20, 1580)
                .putInt(40, 4);
        System.arraycopy(image, 0, boot, 4096, image.length);

        FactQuery.MemberOffset query = FactQuery.memberOffset("sample", "field");
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        TestSources.inputAndroidBoot(
                                byteSource(boot), BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        FactResult<FactValue.OffsetValue> result = report.result(query);
        assertEquals(FactState.VALUE, result.state());
        assertEquals(1, result.candidates().size());
        List<FactEvidence> evidence = result.candidates().get(0).evidence();
        assertEquals(2, evidence.size());
        assertNotSame(evidence.get(0).source(), evidence.get(1).source());
        List<Long> recordOffsets =
                evidence.stream()
                        .map(
                                item -> {
                                    EvidenceLocation location = item.location();
                                    EvidenceLocation.ViewAndLeaf viewAndLeaf =
                                            assertInstanceOf(
                                                    EvidenceLocation.ViewAndLeaf.class, location);
                                    EvidenceLocation.ArtifactByteRange recordRange =
                                            assertInstanceOf(
                                                    EvidenceLocation.ArtifactByteRange.class,
                                                    viewAndLeaf.viewLocation());
                                    assertTrue(
                                            recordRange.offset().toBits()
                                                            + recordRange.length().toBits()
                                                    <= 82L);
                                    return recordRange.offset().toBits();
                                })
                        .sorted(Long::compareUnsigned)
                        .toList();
        assertEquals(List.of(52L, 52L), recordOffsets);
        List<Long> rootOffsets =
                evidence.stream()
                        .map(
                                item -> {
                                    EvidenceLocation.ViewAndLeaf location =
                                            assertInstanceOf(
                                                    EvidenceLocation.ViewAndLeaf.class,
                                                    item.location());
                                    EvidenceLocation.ArtifactByteRange rootRange =
                                            assertInstanceOf(
                                                    EvidenceLocation.ArtifactByteRange.class,
                                                    location.leafLocation());
                                    assertTrue(
                                            rootRange.offset().toBits()
                                                            + rootRange.length().toBits()
                                                    <= boot.length);
                                    return rootRange.offset().toBits();
                                })
                        .sorted(Long::compareUnsigned)
                        .toList();
        assertEquals(List.of(4404L, 4486L), rootOffsets);
        List<Long> tableOffsets =
                evidence.stream()
                        .flatMap(
                                item -> {
                                    EvidenceLocation.ViewAndLeaf location =
                                            assertInstanceOf(
                                                    EvidenceLocation.ViewAndLeaf.class,
                                                    item.location());
                                    ViewProvenance.SingleSourcePath path =
                                            assertInstanceOf(
                                                    ViewProvenance.SingleSourcePath.class,
                                                    location.provenance());
                                    return path.steps().stream()
                                            .filter(
                                                    step ->
                                                            step.operation()
                                                                    == ArtifactConversionOperation
                                                                            .IMAGE_BTF_SLICE)
                                            .map(step -> step.inputOffset().toBits());
                                })
                        .sorted(Long::compareUnsigned)
                        .toList();
        assertEquals(List.of(256L, 338L), tableOffsets);
    }

    /** Checks that complete image occurrence evidence maps raw and compressed coordinate frames. */
    @Test
    void completeImageOccurrenceEvidenceMapsRawAndCompressedCoordinateFrames() throws Exception {
        String fixtureDir = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR");
        Assumptions.assumeTrue(fixtureDir != null, "external BTF multi fixture directory required");
        byte[] tables = Files.readAllBytes(Path.of(fixtureDir, "two-complete-same-value.img"));
        byte[] image = btfArmImage(tables);
        byte[] compressedImage = gzipBytes(image);

        assertBtfOccurrenceEvidence(
                TestSources.inputArm64Image(byteSource(image), BtfTarget.AARCH64_LE),
                List.of(308L, 390L),
                null,
                256L);
        assertBtfOccurrenceEvidence(
                TestSources.inputArm64Image(byteSource(compressedImage), BtfTarget.AARCH64_LE),
                List.of(0L, 0L),
                compressedImage.length,
                256L);
        assertBtfOccurrenceEvidence(
                TestSources.inputAndroidBoot(
                        byteSource(androidBoot(image)), BtfTarget.AARCH64_LE, UInt64.fromBits(0)),
                List.of(4404L, 4486L),
                null,
                256L);
        byte[] compressedBoot = androidBoot(gzipBytes(image));
        assertBtfOccurrenceEvidence(
                TestSources.inputAndroidBoot(
                        byteSource(compressedBoot), BtfTarget.AARCH64_LE, UInt64.fromBits(0)),
                List.of(4096L, 4096L),
                compressedBoot.length - 4096,
                256L);
    }

    /** Checks that different complete image occurrences stay conflict in analyzer projection. */
    @Test
    void differentCompleteImageOccurrencesStayConflictInAnalyzerProjection() throws Exception {
        String fixtureDir = System.getenv("KSE_BTF_MULTI_FIXTURE_DIR");
        Assumptions.assumeTrue(fixtureDir != null, "external BTF multi fixture directory required");
        byte[] tables =
                Files.readAllBytes(Path.of(fixtureDir, "two-complete-different-values.img"));
        assertEquals(164, tables.length);
        assertEquals(
                "1b58962ba5e59d11f982b09ffcd10e1e03ad61f2d66522ddcca078a84a37d001",
                sha256Hex(tables));
        byte[] image = btfArmImage(tables);
        FactQuery.MemberOffset query = FactQuery.memberOffset("sample", "field");
        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(query),
                        TestSources.inputAndroidBoot(
                                byteSource(androidBoot(image)),
                                BtfTarget.AARCH64_LE,
                                UInt64.fromBits(0)));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        FactResult<FactValue.OffsetValue> result = report.result(query);
        assertEquals(FactState.CONFLICT, result.state());
        List<Long> values =
                result.candidates().stream()
                        .map(candidate -> candidate.value().value().toBits())
                        .sorted()
                        .toList();
        assertEquals(List.of(4L, 8L), values);
        List<FactEvidence> evidence =
                result.candidates().stream()
                        .flatMap(candidate -> candidate.evidence().stream())
                        .toList();
        assertEquals(2, evidence.size());
        assertNotSame(evidence.get(0).source(), evidence.get(1).source());
        List<Long> tableOffsets =
                evidence.stream()
                        .map(
                                candidate -> {
                                    EvidenceLocation.ViewAndLeaf location =
                                            assertInstanceOf(
                                                    EvidenceLocation.ViewAndLeaf.class,
                                                    candidate.location());
                                    ViewProvenance.SingleSourcePath path =
                                            assertInstanceOf(
                                                    ViewProvenance.SingleSourcePath.class,
                                                    location.provenance());
                                    return path.steps().stream()
                                            .filter(
                                                    step ->
                                                            step.operation()
                                                                    == ArtifactConversionOperation
                                                                            .IMAGE_BTF_SLICE)
                                            .findFirst()
                                            .orElseThrow()
                                            .inputOffset()
                                            .toBits();
                                })
                        .sorted(Long::compareUnsigned)
                        .toList();
        assertEquals(List.of(256L, 338L), tableOffsets);
    }

    /**
     * Checks that raw FDT analyzer projects exact node property and compatible with source
     * locations.
     */
    @Test
    void rawFdtAnalyzerProjectsExactNodePropertyAndCompatibleWithSourceLocations() {
        byte[] bytes = rawFdtFixture();
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(bytes));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeNode node = FactQuery.deviceTreeNode(view, "/soc");
        FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(view, "/soc", "model");
        FactQuery.DeviceTreeCompatible compatible = FactQuery.deviceTreeCompatible(view, "/");
        FactQuery.DeviceTreeProperty absent = FactQuery.deviceTreeProperty(view, "/soc", "missing");
        AnalysisRequest request = AnalysisRequest.of(node, property, compatible, absent);

        var outcome = PreparedAnalyzerTestSupport.analyze(request, input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () ->
                                                outcome
                                                                instanceof
                                                                ExtractionOutcome.Failed<?> failed
                                                        ? failed.stage()
                                                                + ":"
                                                                + failed.failure().code().value()
                                                                + ":"
                                                                + failed.failure()
                                                                        .detailCode()
                                                                        .value()
                                                        : outcome.toString()))
                        .report();
        assertEquals(FactState.VALUE, report.result(node).state());
        assertEquals("/soc", report.result(node).candidates().get(0).value().path());
        assertEquals(FactState.VALUE, report.result(property).state());
        FactValue.DeviceTreePropertyValue propertyValue =
                report.result(property).candidates().get(0).value();
        assertEquals(
                "device-tree-model\0",
                new String(propertyValue.bytes(), java.nio.charset.StandardCharsets.UTF_8));
        byte[] escaped = propertyValue.bytes();
        escaped[0] = 0;
        assertEquals((byte) 'd', propertyValue.bytes()[0]);
        assertEquals(FactState.VALUE, report.result(compatible).state());
        assertEquals(
                List.of("vendor,board", "vendor,soc"),
                report.result(compatible).candidates().get(0).value().values());
        assertEquals(FactState.NO_CANDIDATE, report.result(absent).state());
        var merged = remerge(report);
        assertEquals(report.result(node), merged.result(node));
        assertEquals(report.result(property), merged.result(property));
        assertEquals(report.result(compatible), merged.result(compatible));
        assertEquals(FactState.NO_CANDIDATE, merged.result(absent).state());
        assertFalse(merged.result(absent).usable());
        assertTrue(
                report.sources().stream()
                        .allMatch(
                                source ->
                                        source.sourceKind() == SourceKind.RAW_FDT
                                                && source.detectedFormat() == DetectedFormat.FDT));
        EvidenceLocation.ViewAndLeaf location =
                (EvidenceLocation.ViewAndLeaf)
                        report.result(property).candidates().get(0).evidence().get(0).location();
        EvidenceLocation.ArtifactByteRange viewRange =
                (EvidenceLocation.ArtifactByteRange) location.viewLocation();
        EvidenceLocation.ArtifactByteRange leafRange =
                (EvidenceLocation.ArtifactByteRange) location.leafLocation();
        assertTrue(viewRange.offset().toUnsignedString().compareTo("0") > 0);
        assertEquals(viewRange, leafRange);
        EvidenceLocation.ViewAndLeaf nodeLocation =
                (EvidenceLocation.ViewAndLeaf)
                        report.result(node).candidates().get(0).evidence().get(0).location();
        EvidenceLocation.ArtifactByteRange nodeRange =
                (EvidenceLocation.ArtifactByteRange) nodeLocation.leafLocation();
        assertEquals("4", nodeRange.length().toUnsignedString());
        assertEquals("100", nodeRange.offset().toUnsignedString());
        assertSame(
                report.result(property).candidates().get(0).evidence().get(0).source(),
                report.result(compatible).candidates().get(0).evidence().get(0).source());
    }

    /** Checks that raw device tree scan streams tentative events and counts accepted records. */
    @Test
    void rawDeviceTreeScanStreamsTentativeEventsAndCountsAcceptedRecords() {
        byte[] bytes = rawFdtFixture();
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(bytes));
        DeviceTreeChild child = DeviceTreeChild.index(input, 0);
        ArrayList<DeviceTreeRecord> records = new ArrayList<>();
        var outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(child), List.of(input), records::add);
        AnalysisSummary summary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertEquals(
                List.of("/", "/soc"),
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .map(DeviceTreeRecord.Node::path)
                        .toList());
        DeviceTreeRecord.Node root =
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(56, root.location().leafViewOffset().toBits());
        assertEquals(56, root.location().rootOffset().toBits());
        assertEquals("device_tree.direct", root.location().recipeCode().value());
        assertEquals(records.size(), summary.emittedRecordCount());
        assertEquals(Map.of(SourceState.READY, 1L), summary.sourceCounts());
        assertEquals(ProviderKind.DEVICE_TREE, summary.providers().get(0).kind());

        AtomicInteger accepted = new AtomicInteger();
        var failed =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(child),
                        List.of(input),
                        record -> {
                            if (accepted.incrementAndGet() == 2)
                                throw new java.io.IOException("stop scan");
                        });
        assertInstanceOf(ExtractionOutcome.Failed.class, failed);
        assertEquals(2, accepted.get()); // Prior calls stay tentative; no summary can commit them.
    }

    /** Checks that prepared device tree scan uses bounded blobs and caller ordered overlays. */
    @Test
    void preparedDeviceTreeScanUsesBoundedBlobsAndCallerOrderedOverlays() throws Exception {
        byte[] baseBytes = rawFdtFixture();
        byte[] firstBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of("model", nulText("first"))))));
        byte[] secondBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of("model", nulText("second"))))));
        try (PreparedResources baseOwner = prepared(SourceKind.RAW_FDT, baseBytes);
                PreparedResources firstOwner = prepared(SourceKind.RAW_FDT, firstBytes);
                PreparedResources secondOwner = prepared(SourceKind.RAW_FDT, secondBytes)) {
            FdtBlob base = onlyFdt(baseOwner),
                    first = onlyFdt(firstOwner),
                    second = onlyFdt(secondOwner);
            var nullList = KernelExtractors.scanDeviceTree(base, null, record -> fail());
            ExtractionOutcome.Rejected<?> nullRejected =
                    assertInstanceOf(ExtractionOutcome.Rejected.class, nullList);
            assertEquals("request.invalid", nullRejected.failure().detailCode().value());
            var empty = KernelExtractors.scanDeviceTree(base, List.of(), record -> fail());
            ExtractionOutcome.Rejected<?> emptyRejected =
                    assertInstanceOf(ExtractionOutcome.Rejected.class, empty);
            assertEquals("device_tree.overlay.empty", emptyRejected.failure().detailCode().value());
            var duplicate = KernelExtractors.scanDeviceTree(base, List.of(base), record -> fail());
            ExtractionOutcome.Rejected<?> duplicateRejected =
                    assertInstanceOf(ExtractionOutcome.Rejected.class, duplicate);
            assertEquals(
                    "device_tree.overlay.duplicate_selection",
                    duplicateRejected.failure().detailCode().value());
            ArrayList<DeviceTreeRecord> records = new ArrayList<>();
            var outcome =
                    KernelExtractors.scanDeviceTree(base, List.of(first, second), records::add);
            if (outcome instanceof ExtractionOutcome.Failed<?> failed)
                fail(
                        failed.stage()
                                + "/"
                                + failed.failure().code().value()
                                + "/"
                                + failed.failure().detailCode().value());
            AnalysisSummary summary =
                    ((ExtractionOutcome.Completed<AnalysisSummary>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            outcome.toString()))
                            .report();
            DeviceTreeRecord.PropertyBegin model =
                    records.stream()
                            .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                            .map(DeviceTreeRecord.PropertyBegin.class::cast)
                            .filter(
                                    item ->
                                            item.path().equals("/soc")
                                                    && item.name().equals("model"))
                            .findFirst()
                            .orElseThrow();
            assertSame(second.origin().root(), model.location().leaf().input().source());
            assertEquals("device_tree.overlay.overlay", model.location().recipeCode().value());
            assertEquals(3L, summary.sourceCounts().get(SourceState.READY));
            assertEquals(records.size(), summary.emittedRecordCount());
            assertTrue(
                    records.stream()
                            .anyMatch(
                                    item ->
                                            item instanceof DeviceTreeRecord.PropertyChunk chunk
                                                    && chunk.path().equals("/soc")
                                                    && chunk.name().equals("model")
                                                    && new String(
                                                                    bytes(chunk.bytes()),
                                                                    java.nio.charset
                                                                            .StandardCharsets.UTF_8)
                                                            .equals("second\0")));
        }
    }

    /** Checks that prepared device tree scan retains container selector and root coordinates. */
    @Test
    void preparedDeviceTreeScanRetainsContainerSelectorAndRootCoordinates() throws Exception {
        byte[] tree = rawFdtFixture();
        try (PreparedResources vendor =
                        prepared(SourceKind.VENDOR_BOOT, vendorBootFixture(tree, tree));
                PreparedResources dtbo = prepared(SourceKind.DTBO, dtboFixture(tree));
                PreparedResources elf =
                        prepared(SourceKind.ELF_DEVICE_TREES, elfFdtFixture(tree))) {
            assertPreparedRootOffset(onlyFdt(vendor), 8192);
            FdtBlob dtboBlob = onlyFdt(dtbo);
            assertEquals(0, dtboBlob.childIndex().orElseThrow());
            assertPreparedRootOffset(dtboBlob, 64);
            FdtBlob elfBlob = onlyFdt(elf);
            assertPreparedRootOffset(elfBlob, 4096);
            assertNull(elfBlob.childIndex().isPresent() ? elfBlob.childIndex().getAsInt() : null);
        }
    }

    /**
     * Checks that prepared device tree admission rejects closed owner before reading or emitting.
     */
    @Test
    void preparedDeviceTreeAdmissionRejectsClosedOwnerBeforeReadingOrEmitting() throws Exception {
        byte[] tree = rawFdtFixture();
        PreparedResources owner = prepared(SourceKind.RAW_FDT, tree);
        FdtBlob blob = onlyFdt(owner);
        owner.close();
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();
        var outcome = KernelExtractors.scanDeviceTree(blob, events::add);
        ExtractionOutcome.Rejected<?> rejected =
                assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals(RejectionStage.INPUT_ACQUISITION, rejected.stage());
        assertEquals("resource.closed", rejected.failure().detailCode().value());
        assertTrue(events.isEmpty());
    }

    /** Checks that prepared device tree read faults keep their typed terminals. */
    @Test
    void preparedDeviceTreeReadFaultsKeepTheirTypedTerminals() {
        for (Object[] item :
                new Object[][] {
                    {
                        PreparedResourcesAccess.ReadFaultKind.READ,
                        FailureStage.COORDINATION,
                        "input.read_failed"
                    },
                    {
                        PreparedResourcesAccess.ReadFaultKind.DENIED,
                        FailureStage.COORDINATION,
                        "input.denied"
                    },
                    {
                        PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT,
                        FailureStage.COORDINATION,
                        "input.source_contract"
                    },
                    {
                        PreparedResourcesAccess.ReadFaultKind.RESOURCE,
                        FailureStage.RESOURCE,
                        "resource.scratch_failed"
                    }
                }) {
            PreparedResourcesAccess.ReadFaultKind kind =
                    (PreparedResourcesAccess.ReadFaultKind) item[0];
            FailureStage expectedStage = (FailureStage) item[1];
            String expectedCode = (String) item[2];
            byte[] tree = rawFdtFixture();
            PreparedResources owner = faultyPrepared(kind, tree);
            ArrayList<DeviceTreeRecord> events = new ArrayList<>();
            ExtractionOutcome.Failed<?> failed =
                    assertInstanceOf(
                            ExtractionOutcome.Failed.class,
                            KernelExtractors.scanDeviceTree(onlyFdt(owner), events::add));
            assertEquals(expectedStage, failed.stage());
            assertEquals(expectedCode, failed.failure().detailCode().value());
            assertTrue(events.isEmpty());
            assertDoesNotThrow(owner::close);
        }
        byte[] tree = rawFdtFixture();
        PreparedResources nullReadOwner = nullReadPrepared(tree);
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();
        ExtractionOutcome.Failed<?> shortRead =
                assertInstanceOf(
                        ExtractionOutcome.Failed.class,
                        KernelExtractors.scanDeviceTree(onlyFdt(nullReadOwner), events::add));
        assertEquals("input.source_contract", shortRead.failure().detailCode().value());
        assertTrue(events.isEmpty());
        assertDoesNotThrow(nullReadOwner::close);
    }

    /**
     * Checks that prepared device tree borrows one owner for multiple children and counts leaves
     * separately.
     */
    @Test
    void preparedDeviceTreeBorrowsOneOwnerForMultipleChildrenAndCountsLeavesSeparately()
            throws Exception {
        byte[] baseTree = rawFdtFixture();
        byte[] overlayTree = overlayFixture("shared-root", "/soc");
        byte[] vendorBytes = vendorBootFixture(baseTree, overlayTree);
        KernelSource sharedRoot = TestSources.vendorBoot(byteSource(vendorBytes));
        try (PreparedResources firstOwner = prepared(sharedRoot);
                PreparedResources secondOwner = prepared(sharedRoot)) {
            List<FdtBlob> firstBlobs =
                    firstOwner.resources().stream()
                            .filter(FdtBlob.class::isInstance)
                            .map(FdtBlob.class::cast)
                            .toList();
            List<FdtBlob> secondBlobs =
                    secondOwner.resources().stream()
                            .filter(FdtBlob.class::isInstance)
                            .map(FdtBlob.class::cast)
                            .toList();
            FdtBlob base = firstBlobs.get(0),
                    first = firstBlobs.get(1),
                    second = secondBlobs.get(1);
            assertNotSame(first, second);
            assertSame(first.origin().root(), second.origin().root());
            assertEquals(first.origin().sourceOffset(), second.origin().sourceOffset());
            ArrayList<DeviceTreeRecord> events = new ArrayList<>();
            var outcome =
                    KernelExtractors.scanDeviceTree(base, List.of(first, second), events::add);
            AnalysisSummary summary =
                    ((ExtractionOutcome.Completed<AnalysisSummary>)
                                    assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                            .report();
            assertEquals(4L, summary.sourceCounts().get(SourceState.READY));
            DeviceTreeRecord.PropertyBegin model =
                    events.stream()
                            .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                            .map(DeviceTreeRecord.PropertyBegin.class::cast)
                            .filter(
                                    item ->
                                            item.path().equals("/soc")
                                                    && item.name().equals("model"))
                            .findFirst()
                            .orElseThrow();
            assertSame(sharedRoot, model.location().leaf().input().source());
            assertEquals(1, model.location().leaf().childIndex());
        }
    }

    /**
     * Checks that prepared device tree overlay order changes winner and late failure emits nothing.
     */
    @Test
    void preparedDeviceTreeOverlayOrderChangesWinnerAndLateFailureEmitsNothing() throws Exception {
        byte[] baseTree = rawFdtFixture();
        try (PreparedResources baseOwner = prepared(SourceKind.RAW_FDT, baseTree);
                PreparedResources firstOwner =
                        prepared(SourceKind.RAW_FDT, overlayFixture("first", "/soc"));
                PreparedResources secondOwner =
                        prepared(SourceKind.RAW_FDT, overlayFixture("second", "/soc"));
                PreparedResources badOwner =
                        prepared(SourceKind.RAW_FDT, overlayFixture("bad", "/missing"))) {
            FdtBlob base = onlyFdt(baseOwner),
                    first = onlyFdt(firstOwner),
                    second = onlyFdt(secondOwner);
            ArrayList<DeviceTreeRecord> forward = new ArrayList<>(), reverse = new ArrayList<>();
            var a = KernelExtractors.scanDeviceTree(base, List.of(first, second), forward::add);
            var b = KernelExtractors.scanDeviceTree(base, List.of(second, first), reverse::add);
            assertInstanceOf(ExtractionOutcome.Completed.class, a);
            assertInstanceOf(ExtractionOutcome.Completed.class, b);
            assertEquals("second\0", chunkText(propertyChunk(forward, "/soc", "model")));
            assertEquals("first\0", chunkText(propertyChunk(reverse, "/soc", "model")));
            ArrayList<DeviceTreeRecord> failedEvents = new ArrayList<>();
            var failed =
                    KernelExtractors.scanDeviceTree(
                            base,
                            List.of(
                                    first,
                                    badOwner.resources().stream()
                                            .filter(FdtBlob.class::isInstance)
                                            .map(FdtBlob.class::cast)
                                            .findFirst()
                                            .orElseThrow()),
                            failedEvents::add);
            ExtractionOutcome.Failed<?> failure =
                    assertInstanceOf(ExtractionOutcome.Failed.class, failed);
            assertEquals(
                    "device_tree.overlay.target_path_missing",
                    failure.failure().detailCode().value());
            assertTrue(failedEvents.isEmpty());
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    KernelExtractors.scanDeviceTree(first, record -> {}));
        }
    }

    /**
     * Checks that prepared device tree owner close waits for active scan and sink cannot close
     * reentrantly.
     */
    @Test
    void preparedDeviceTreeOwnerCloseWaitsForActiveScanAndSinkCannotCloseReentrantly()
            throws Exception {
        byte[] tree = rawFdtFixture();
        java.util.concurrent.CountDownLatch readEntered =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch allowRead = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean blockReads =
                new java.util.concurrent.atomic.AtomicBoolean();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return tree.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length)
                                    throws java.io.IOException {
                                if (blockReads.get()) {
                                    readEntered.countDown();
                                    try {
                                        allowRead.await();
                                    } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                        throw new java.io.IOException(interrupted);
                                    }
                                }
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(tree, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparedResources owner = prepared(SourceKind.RAW_FDT, source);
        FdtBlob blob = onlyFdt(owner);
        blockReads.set(true);
        java.util.concurrent.atomic.AtomicReference<ExtractionOutcome<AnalysisSummary>> outcome =
                new java.util.concurrent.atomic.AtomicReference<>();
        var closer = new PreparedCloseProbe(owner);
        Thread scanner =
                new Thread(() -> outcome.set(KernelExtractors.scanDeviceTree(blob, record -> {})));
        scanner.start();
        try {
            assertTrue(readEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            closer.startAndAwaitWait();
        } finally {
            allowRead.countDown();
            scanner.join(5000);
            closer.awaitCompletion();
        }
        assertFalse(scanner.isAlive());
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome.get());

        PreparedResources reentrantOwner = prepared(SourceKind.RAW_FDT, tree);
        FdtBlob reentrantBlob = onlyFdt(reentrantOwner);
        java.util.concurrent.atomic.AtomicReference<Throwable> closeResult =
                new java.util.concurrent.atomic.AtomicReference<>();
        var reentrantOutcome =
                KernelExtractors.scanDeviceTree(
                        reentrantBlob,
                        record -> {
                            try {
                                reentrantOwner.close();
                            } catch (Throwable failure) {
                                closeResult.set(failure);
                            }
                        });
        assertInstanceOf(ExtractionOutcome.Completed.class, reentrantOutcome);
        assertInstanceOf(IllegalStateException.class, closeResult.get());
        reentrantOwner.close();
    }

    /** Checks that prepared device tree final interrupt after last event cancels the call. */
    @Test
    void preparedDeviceTreeFinalInterruptAfterLastEventCancelsTheCall() throws Exception {
        byte[] oneNode = fdtImage(fdtNode("", Map.of()));
        try (PreparedResources owner = prepared(SourceKind.RAW_FDT, oneNode)) {
            AtomicInteger delivered = new AtomicInteger();
            var outcome =
                    KernelExtractors.scanDeviceTree(
                            onlyFdt(owner),
                            record -> {
                                delivered.incrementAndGet();
                                Thread.currentThread().interrupt();
                            });
            assertInstanceOf(ExtractionOutcome.Cancelled.class, outcome);
            assertEquals(1, delivered.get());
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Checks that prepared device tree streams sparse property beyond int and overlay
     * materialization rejects capacity.
     */
    @Test
    void preparedDeviceTreeStreamsSparsePropertyBeyondIntAndOverlayMaterializationRejectsCapacity()
            throws Exception {
        PreparedResources sparseOwner = sparsePreparedFdt();
        FdtBlob sparse = onlyFdt(sparseOwner);
        AtomicInteger chunks = new AtomicInteger();
        ArrayList<Long> offsets = new ArrayList<>();
        var streamed =
                KernelExtractors.scanDeviceTree(
                        sparse,
                        record -> {
                            if (record instanceof DeviceTreeRecord.PropertyChunk chunk) {
                                offsets.add(chunk.propertyOffset().toBits());
                                if (chunks.incrementAndGet() == 2)
                                    throw new java.io.IOException("controlled stop");
                            }
                        });
        ExtractionOutcome.Failed<?> streamFailure =
                assertInstanceOf(ExtractionOutcome.Failed.class, streamed);
        assertEquals("device_tree.sink_failed", streamFailure.failure().detailCode().value());
        assertEquals(2, chunks.get());
        assertEquals(List.of(0L, (long) KernelResource.MAX_READ_BYTES), offsets);

        try (PreparedResources baseOwner = prepared(SourceKind.RAW_FDT, rawFdtFixture())) {
            ArrayList<DeviceTreeRecord> events = new ArrayList<>();
            var composite =
                    KernelExtractors.scanDeviceTree(
                            onlyFdt(baseOwner), List.of(sparse), events::add);
            ExtractionOutcome.Failed<?> capacity =
                    assertInstanceOf(ExtractionOutcome.Failed.class, composite);
            assertEquals(FailureStage.RESOURCE, capacity.stage());
            assertEquals("resource.output_capacity", capacity.failure().detailCode().value());
            assertTrue(events.isEmpty());
        } finally {
            sparseOwner.close();
        }
    }

    /**
     * Checks that raw scan late unknown token fails after tentative events and closes lease once.
     */
    @Test
    void rawScanLateUnknownTokenFailsAfterTentativeEventsAndClosesLeaseOnce() {
        byte[] bytes =
                fdtImage(fdtNode("", Map.of(), fdtNode("first", Map.of("model", nulText("ok")))));
        ByteBuffer image = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        int structOffset = image.getInt(8);
        int structSize = image.getInt(36);
        // The final structure token is FDT_END. Replace it with an unknown token after
        // the root, child, and property records have already been emitted.
        image.putInt(structOffset + structSize - 4, 10);
        AtomicInteger closes = new AtomicInteger();
        KernelInput.RawFdt input =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return bytes.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        bytes,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() {
                                                closes.incrementAndGet();
                                            }
                                        });
        ArrayList<DeviceTreeRecord> tentative = new ArrayList<>();
        var outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                        List.of(input),
                        tentative::add);
        ExtractionOutcome.Failed<?> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.COORDINATION, failed.stage());
        assertEquals("fdt.token", failed.failure().detailCode().value());
        assertTrue(tentative.stream().anyMatch(DeviceTreeRecord.Node.class::isInstance));
        assertTrue(tentative.stream().anyMatch(DeviceTreeRecord.PropertyBegin.class::isInstance));
        assertEquals(1, closes.get());
    }

    /** Checks that raw scan allocation failure is typed and closes lease exactly once. */
    @Test
    void rawScanAllocationFailureIsTypedAndClosesLeaseExactlyOnce() {
        AtomicInteger closes = new AtomicInteger();
        byte[] bytes = rawFdtFixture();
        KernelInput.RawFdt input =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return bytes.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        bytes,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() {
                                                closes.incrementAndGet();
                                            }
                                        });
        ArrayList<DeviceTreeRecord> tentative = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome;
        boolean injectionConsumed;
        try {
            outcome =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                            List.of(input),
                            record -> {
                                tentative.add(record);
                                if (tentative.size() == 1)
                                    ByteBufferAllocationAgent.failNextAllocation();
                            });
        } finally {
            injectionConsumed = ByteBufferAllocationAgent.clearFailure();
        }

        assertTrue(injectionConsumed, "the selected ByteBuffer allocation fault must fire");
        ExtractionOutcome.Failed<?> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.memory_exhausted", failed.failure().detailCode().value());
        assertTrue(tentative.stream().anyMatch(DeviceTreeRecord.Node.class::isInstance));
        assertFalse(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, closes.get());
    }

    /**
     * Checks that selected vendor boot child allocation failure is typed and closes lease exactly
     * once.
     */
    @Test
    void selectedVendorBootChildAllocationFailureIsTypedAndClosesLeaseExactlyOnce() {
        AtomicInteger closes = new AtomicInteger();
        byte[] tree = rawFdtFixture();
        ArtifactSource vendorSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            private final byte[] bytes = vendorBootFixture(tree, tree);

                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot) TestSources.inputVendorBoot(vendorSource);
        ArrayList<DeviceTreeRecord> tentative = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome;
        boolean injectionConsumed;
        try {
            outcome =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(vendor, 1)),
                            List.of(vendor),
                            record -> {
                                tentative.add(record);
                                if (tentative.size() == 1)
                                    ByteBufferAllocationAgent.failNextAllocation();
                            });
        } finally {
            injectionConsumed = ByteBufferAllocationAgent.clearFailure();
        }

        assertTrue(injectionConsumed, "the selected-child streaming allocation fault must fire");
        ExtractionOutcome.Failed<?> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.memory_exhausted", failed.failure().detailCode().value());
        assertTrue(tentative.stream().anyMatch(DeviceTreeRecord.Node.class::isInstance));
        assertFalse(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, closes.get());
    }

    /**
     * Checks that composite scan allocation failure with cleanup failure prefers cleanup and closes
     * in reverse.
     */
    @Test
    void compositeScanAllocationFailureWithCleanupFailurePrefersCleanupAndClosesInReverse() {
        ArrayList<String> closeOrder = new ArrayList<>();
        byte[] tree = rawFdtFixture();
        ArtifactSource vendorSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            private final byte[] bytes = vendorBootFixture(tree, tree);

                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() throws java.io.IOException {
                                closeOrder.add("vendor");
                                if (ByteBufferAllocationAgent.failureWasConsumed()) {
                                    throw new java.io.IOException(
                                            "controlled vendor lease close failure after injected OOME");
                                }
                            }
                        };
        ArtifactSource overlaySource =
                () ->
                        new ArtifactSource.ReadLease() {
                            private final byte[] bytes =
                                    overlayFixture("/soc", "model", "injected");

                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closeOrder.add("overlay");
                            }
                        };
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot) TestSources.inputVendorBoot(vendorSource);
        KernelInput.RawFdt overlay = (KernelInput.RawFdt) TestSources.inputRawFdt(overlaySource);
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(vendor, 1),
                        List.of(DeviceTreeChild.index(overlay, 0)));
        ArrayList<DeviceTreeRecord> tentative = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome;
        boolean injectionConsumed;
        try {
            outcome =
                    LegacyDeviceTreeScanTestAccess.scan(
                            view,
                            List.of(vendor, overlay),
                            record -> {
                                tentative.add(record);
                                if (tentative.size() == 1)
                                    ByteBufferAllocationAgent.failNextAllocation();
                            });
        } finally {
            injectionConsumed = ByteBufferAllocationAgent.clearFailure();
        }

        assertTrue(
                injectionConsumed, "cleanup failure is enabled only after the injected OOME fires");
        ExtractionOutcome.Failed<?> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.CLEANUP, failed.stage());
        assertEquals("resource.cleanup_failed", failed.failure().detailCode().value());
        assertTrue(tentative.stream().anyMatch(DeviceTreeRecord.Node.class::isInstance));
        assertFalse(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(List.of("overlay", "vendor"), closeOrder);
    }

    /** Checks that raw scan splits large property and reg tuple into owned continuous windows. */
    @Test
    void rawScanSplitsLargePropertyAndRegTupleIntoOwnedContinuousWindows() {
        int addressCells = (KernelResource.MAX_READ_BYTES / 4) + 1;
        byte[] rawReg = new byte[addressCells * 4];
        FdtNodeSpec tree =
                fdtNode(
                        "",
                        Map.of("#address-cells", beCell(addressCells), "#size-cells", beCell(0)),
                        fdtNode("device", Map.of("reg", rawReg)));
        KernelInput.RawFdt input =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdtImage(tree)));
        ArrayList<DeviceTreeRecord> records = new ArrayList<>();
        var outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                        List.of(input),
                        records::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        List<DeviceTreeRecord.PropertyChunk> propertyChunks =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                        .map(DeviceTreeRecord.PropertyChunk.class::cast)
                        .filter(
                                record ->
                                        record.path().equals("/device")
                                                && record.name().equals("reg"))
                        .toList();
        assertEquals(
                List.of((long) KernelResource.MAX_READ_BYTES, 4L),
                propertyChunks.stream().map(record -> (long) record.bytes().remaining()).toList());
        assertEquals(
                List.of(0L, (long) KernelResource.MAX_READ_BYTES),
                propertyChunks.stream().map(record -> record.propertyOffset().toBits()).toList());
        List<DeviceTreeRecord.RegTupleChunk> tupleChunks =
                records.stream()
                        .filter(DeviceTreeRecord.RegTupleChunk.class::isInstance)
                        .map(DeviceTreeRecord.RegTupleChunk.class::cast)
                        .toList();
        assertEquals(
                List.of((long) KernelResource.MAX_READ_BYTES, 4L),
                tupleChunks.stream().map(record -> (long) record.bytes().remaining()).toList());
        assertEquals(
                List.of(0L, (long) KernelResource.MAX_READ_BYTES),
                tupleChunks.stream().map(record -> record.tupleOffset().toBits()).toList());
        DeviceTreeRecord.RegTupleBegin tuple =
                records.stream()
                        .filter(DeviceTreeRecord.RegTupleBegin.class::isInstance)
                        .map(DeviceTreeRecord.RegTupleBegin.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(addressCells, tuple.addressCells());
        assertEquals(0, tuple.sizeCells());
        assertEquals(rawReg.length, tuple.byteLength().toBits());
    }

    /**
     * Checks that raw scan emits positive stride tuples for zero address and over wide address
     * cells.
     */
    @Test
    void rawScanEmitsPositiveStrideTuplesForZeroAddressAndOverWideAddressCells() {
        for (int[] shape : List.of(new int[] {0, 2}, new int[] {3, 0})) {
            int addressCells = shape[0];
            int sizeCells = shape[1];
            byte[] reg = new byte[(addressCells + sizeCells) * 4];
            for (int index = 0; index < reg.length; index++) reg[index] = (byte) (index + 1);
            byte[] fdt =
                    fdtImage(
                            fdtNode(
                                    "",
                                    Map.of(
                                            "#address-cells",
                                            beCell(addressCells),
                                            "#size-cells",
                                            beCell(sizeCells)),
                                    fdtNode(
                                            "memory@0",
                                            Map.of("device_type", nulText("memory"), "reg", reg))));
            KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdt));
            DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
            ArrayList<DeviceTreeRecord> records = new ArrayList<>();
            assertInstanceOf(
                    ExtractionOutcome.Completed.class,
                    LegacyDeviceTreeScanTestAccess.scan(view, List.of(input), records::add));
            DeviceTreeRecord.PropertyChunk raw =
                    records.stream()
                            .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                            .map(DeviceTreeRecord.PropertyChunk.class::cast)
                            .filter(
                                    record ->
                                            record.path().equals("/memory@0")
                                                    && record.name().equals("reg"))
                            .findFirst()
                            .orElseThrow();
            assertArrayEquals(reg, bytes(raw.bytes()));
            DeviceTreeRecord.RegTupleBegin tuple =
                    records.stream()
                            .filter(DeviceTreeRecord.RegTupleBegin.class::isInstance)
                            .map(DeviceTreeRecord.RegTupleBegin.class::cast)
                            .findFirst()
                            .orElseThrow();
            assertEquals(addressCells, tuple.addressCells());
            assertEquals(sizeCells, tuple.sizeCells());
            assertEquals(reg.length, tuple.byteLength().toBits());
            assertTrue(
                    records.stream()
                            .noneMatch(DeviceTreeRecord.RegTupleUnavailable.class::isInstance));

            FactQuery.DeviceTreeProperty rawQuery =
                    FactQuery.deviceTreeProperty(view, "/memory@0", "reg");
            FactQuery.DeviceTreeMemory structured = FactQuery.deviceTreeMemory(view);
            var analyzed =
                    PreparedAnalyzerTestSupport.analyze(
                            AnalysisRequest.of(rawQuery, structured), input);
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            analyzed,
                                            () -> analyzed.toString()))
                            .report();
            assertEquals(FactState.VALUE, report.result(rawQuery).state());
            FactValue.DeviceTreePropertyValue rawValue =
                    report.result(rawQuery).candidates().get(0).value();
            assertArrayEquals(reg, rawValue.bytes());
            assertEquals(FactState.UNSUPPORTED, report.result(structured).state());
        }
    }

    /** Checks that raw scan keeps read and emission windows bounded at two property sizes. */
    @Test
    void rawScanKeepsReadAndEmissionWindowsBoundedAtTwoPropertySizes() {
        for (int windows : List.of(1, 2)) {
            int byteLength = Math.multiplyExact(windows, KernelResource.MAX_READ_BYTES) + 4;
            int addressCells = byteLength / 4;
            byte[] fdt =
                    fdtImage(
                            fdtNode(
                                    "",
                                    Map.of(
                                            "#address-cells",
                                            beCell(addressCells),
                                            "#size-cells",
                                            beCell(0)),
                                    fdtNode("device", Map.of("reg", new byte[byteLength]))));
            AtomicInteger maxRead = new AtomicInteger();
            KernelInput.RawFdt input =
                    (KernelInput.RawFdt)
                            TestSources.inputRawFdt(
                                    () ->
                                            new ArtifactSource.ReadLease() {
                                                /**
                                                 * Returns the size declared by this test artifact
                                                 * source.
                                                 */
                                                @Override
                                                public long size() {
                                                    return fdt.length;
                                                }

                                                /**
                                                 * Reads the requested bounded range from this test
                                                 * artifact source.
                                                 */
                                                @Override
                                                public ByteBuffer readFully(
                                                        long offset, int length) {
                                                    maxRead.accumulateAndGet(length, Math::max);
                                                    return ModelSupport.copyBytes(
                                                            ByteBuffer.wrap(
                                                                            fdt,
                                                                            Math.toIntExact(offset),
                                                                            length)
                                                                    .slice()
                                                                    .asReadOnlyBuffer());
                                                }

                                                /**
                                                 * No cleanup is required for this in-memory
                                                 * fixture.
                                                 */
                                                @Override
                                                public void close() {}
                                            });
            AtomicInteger propertyChunks = new AtomicInteger();
            AtomicInteger tupleChunks = new AtomicInteger();
            AtomicInteger emitted = new AtomicInteger();
            var outcome =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                            List.of(input),
                            record -> {
                                emitted.incrementAndGet();
                                if (record instanceof DeviceTreeRecord.PropertyChunk chunk
                                        && chunk.path().equals("/device")
                                        && chunk.name().equals("reg")) {
                                    assertTrue(chunk.bytes().remaining() <= KernelResource.MAX_READ_BYTES);
                                    propertyChunks.incrementAndGet();
                                }
                                if (record instanceof DeviceTreeRecord.RegTupleChunk chunk) {
                                    assertTrue(chunk.bytes().remaining() <= KernelResource.MAX_READ_BYTES);
                                    tupleChunks.incrementAndGet();
                                }
                            });
            AnalysisSummary summary =
                    ((ExtractionOutcome.Completed<AnalysisSummary>)
                                    assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                            .report();
            assertEquals(windows + 1, propertyChunks.get());
            assertEquals(windows + 1, tupleChunks.get());
            assertEquals(emitted.get(), summary.emittedRecordCount());
            assertTrue(maxRead.get() <= KernelResource.MAX_READ_BYTES);
        }
    }

    /**
     * Checks that raw scan second property and tuple chunks fail without summary and close once.
     */
    @Test
    void rawScanSecondPropertyAndTupleChunksFailWithoutSummaryAndCloseOnce() {
        int addressCells = (KernelResource.MAX_READ_BYTES / 4) + 1;
        byte[] reg = new byte[addressCells * 4];
        byte[] fdt =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(
                                        "#address-cells",
                                        beCell(addressCells),
                                        "#size-cells",
                                        beCell(0)),
                                fdtNode("device", Map.of("reg", reg))));
        KernelInput.RawFdt baselineInput = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdt));
        ArrayList<DeviceTreeRecord> baseline = new ArrayList<>();
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(baselineInput, 0)),
                        List.of(baselineInput),
                        baseline::add));
        long regValueOffset =
                baseline.stream()
                        .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                        .map(DeviceTreeRecord.PropertyBegin.class::cast)
                        .filter(
                                record ->
                                        record.path().equals("/device")
                                                && record.name().equals("reg"))
                        .mapToLong(record -> record.location().leafViewOffset().toBits())
                        .findFirst()
                        .orElseThrow();

        for (boolean failOnRead : List.of(true, false)) {
            AtomicInteger closes = new AtomicInteger();
            AtomicInteger matchingReads = new AtomicInteger();
            KernelInput.RawFdt input =
                    (KernelInput.RawFdt)
                            TestSources.inputRawFdt(
                                    () ->
                                            new ArtifactSource.ReadLease() {
                                                /**
                                                 * Returns the size declared by this test artifact
                                                 * source.
                                                 */
                                                @Override
                                                public long size() {
                                                    return fdt.length;
                                                }

                                                /**
                                                 * Reads the requested bounded range from this test
                                                 * artifact source.
                                                 */
                                                @Override
                                                public ByteBuffer readFully(long offset, int length)
                                                        throws java.io.IOException {
                                                    if (offset
                                                            == regValueOffset
                                                                    + KernelResource.MAX_READ_BYTES) {
                                                        int ordinal =
                                                                matchingReads.incrementAndGet();
                                                        // Property streaming reaches this offset
                                                        // first; tuple streaming
                                                        // reaches it after both property chunks
                                                        // have been delivered.
                                                        int wanted = failOnRead ? 1 : 2;
                                                        if (ordinal == wanted)
                                                            throw new java.io.IOException(
                                                                    "second chunk read");
                                                    }
                                                    return ModelSupport.copyBytes(
                                                            ByteBuffer.wrap(
                                                                            fdt,
                                                                            Math.toIntExact(offset),
                                                                            length)
                                                                    .slice()
                                                                    .asReadOnlyBuffer());
                                                }

                                                /**
                                                 * Closes this test artifact source and applies its
                                                 * configured cleanup behavior.
                                                 */
                                                @Override
                                                public void close() {
                                                    closes.incrementAndGet();
                                                }
                                            });
            AtomicInteger eventCount = new AtomicInteger();
            var outcome =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                            List.of(input),
                            record -> eventCount.incrementAndGet());
            ExtractionOutcome.Failed<?> failed =
                    assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
            assertEquals(FailureStage.COORDINATION, failed.stage());
            assertEquals("input.read_failed", failed.failure().detailCode().value());
            assertTrue(eventCount.get() > 0);
            assertEquals(1, closes.get());
            assertTrue(matchingReads.get() >= 1);
        }

        AtomicInteger sinkCloses = new AtomicInteger();
        KernelInput.RawFdt sinkInput =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return fdt.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        fdt,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() {
                                                sinkCloses.incrementAndGet();
                                            }
                                        });
        AtomicInteger acceptedBeforeSinkFailure = new AtomicInteger();
        var sinkFailure =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(sinkInput, 0)),
                        List.of(sinkInput),
                        record -> {
                            acceptedBeforeSinkFailure.incrementAndGet();
                            if (record instanceof DeviceTreeRecord.PropertyChunk chunk
                                    && chunk.propertyOffset().toBits() == KernelResource.MAX_READ_BYTES)
                                throw new java.io.IOException("second property chunk");
                        });
        ExtractionOutcome.Failed<?> sinkFailed =
                assertInstanceOf(ExtractionOutcome.Failed.class, sinkFailure);
        assertEquals("device_tree.sink_failed", sinkFailed.failure().detailCode().value());
        assertEquals(1, sinkCloses.get());
        assertTrue(acceptedBeforeSinkFailure.get() > 0);

        AtomicInteger interruptCloses = new AtomicInteger();
        KernelInput.RawFdt interruptInput =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return fdt.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        fdt,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() {
                                                interruptCloses.incrementAndGet();
                                            }
                                        });
        try {
            var interrupted =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(interruptInput, 0)),
                            List.of(interruptInput),
                            record -> {
                                if (record instanceof DeviceTreeRecord.RegTupleChunk chunk
                                        && chunk.tupleOffset().toBits() == KernelResource.MAX_READ_BYTES)
                                    Thread.currentThread().interrupt();
                            });
            assertInstanceOf(ExtractionOutcome.Cancelled.class, interrupted);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, interruptCloses.get());
    }

    /**
     * Checks that scan maps read cleanup and interrupt failures without completing partial events.
     */
    @Test
    void scanMapsReadCleanupAndInterruptFailuresWithoutCompletingPartialEvents() {
        KernelInput.RawFdt readFailure =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return 64;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length)
                                                    throws java.io.IOException {
                                                throw new java.io.IOException("read");
                                            }

                                            /**
                                             * No cleanup is required for this in-memory fixture.
                                             */
                                            @Override
                                            public void close() {}
                                        });
        var unreadable =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(readFailure, 0)),
                        List.of(readFailure),
                        record -> fail("no event"));
        ExtractionOutcome.Failed<?> readFailed =
                assertInstanceOf(ExtractionOutcome.Failed.class, unreadable);
        assertEquals(FailureStage.COORDINATION, readFailed.stage());
        assertEquals("input.read_failed", readFailed.failure().detailCode().value());

        KernelInput.RawFdt closeFailure =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            private final byte[] bytes = rawFdtFixture();

                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return bytes.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        bytes,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() throws java.io.IOException {
                                                throw new java.io.IOException("close");
                                            }
                                        });
        var unclosed =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(closeFailure, 0)),
                        List.of(closeFailure),
                        record -> {});
        ExtractionOutcome.Failed<?> cleanup =
                assertInstanceOf(ExtractionOutcome.Failed.class, unclosed);
        assertEquals(FailureStage.CLEANUP, cleanup.stage());
        assertEquals("resource.cleanup_failed", cleanup.failure().detailCode().value());

        KernelInput.RawFdt input =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(rawFdtFixture()));
        try {
            var interrupted =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                            List.of(input),
                            record -> Thread.currentThread().interrupt());
            assertInstanceOf(ExtractionOutcome.Cancelled.class, interrupted);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks that final sink and lease close interrupts cancel after cleanup. */
    @Test
    void finalSinkAndLeaseCloseInterruptsCancelAfterCleanup() {
        byte[] bytes = rawFdtFixture();
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(bytes));
        ArrayList<DeviceTreeRecord> expectedRecords = new ArrayList<>();
        var baseline =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                        List.of(input),
                        expectedRecords::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, baseline);
        AtomicInteger delivered = new AtomicInteger();
        try {
            var interruptedByLastSink =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(input, 0)),
                            List.of(input),
                            record -> {
                                if (delivered.incrementAndGet() == expectedRecords.size())
                                    Thread.currentThread().interrupt();
                            });
            assertInstanceOf(ExtractionOutcome.Cancelled.class, interruptedByLastSink);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        AtomicInteger closes = new AtomicInteger();
        KernelInput.RawFdt closeInterrupt =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                () ->
                                        new ArtifactSource.ReadLease() {
                                            /**
                                             * Returns the size declared by this test artifact
                                             * source.
                                             */
                                            @Override
                                            public long size() {
                                                return bytes.length;
                                            }

                                            /**
                                             * Reads the requested bounded range from this test
                                             * artifact source.
                                             */
                                            @Override
                                            public ByteBuffer readFully(long offset, int length) {
                                                return ModelSupport.copyBytes(
                                                        ByteBuffer.wrap(
                                                                        bytes,
                                                                        Math.toIntExact(offset),
                                                                        length)
                                                                .slice()
                                                                .asReadOnlyBuffer());
                                            }

                                            /**
                                             * Closes this test artifact source and applies its
                                             * configured cleanup behavior.
                                             */
                                            @Override
                                            public void close() {
                                                closes.incrementAndGet();
                                                Thread.currentThread().interrupt();
                                            }
                                        });
        try {
            var interruptedByClose =
                    LegacyDeviceTreeScanTestAccess.scan(
                            DeviceTreeView.base(DeviceTreeChild.index(closeInterrupt, 0)),
                            List.of(closeInterrupt),
                            record -> {});
            assertInstanceOf(ExtractionOutcome.Cancelled.class, interruptedByClose);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, closes.get());
    }

    /** Checks that public scan keeps malformed reg raw and continues with completed summary. */
    @Test
    void publicScanKeepsMalformedRegRawAndContinuesWithCompletedSummary() {
        byte[] rawReg = new byte[16];
        for (int index = 0; index < rawReg.length; index++) rawReg[index] = (byte) (index + 1);
        byte[] bytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode("soc", Map.of("reg", rawReg)),
                                fdtNode("later", Map.of())));
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(bytes));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        ArrayList<DeviceTreeRecord> records = new ArrayList<>();
        var outcome = LegacyDeviceTreeScanTestAccess.scan(view, List.of(input), records::add);
        AnalysisSummary summary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        DeviceTreeRecord.PropertyBegin regBegin =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                        .map(DeviceTreeRecord.PropertyBegin.class::cast)
                        .filter(
                                record ->
                                        record.path().equals("/soc") && record.name().equals("reg"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(16, regBegin.byteLength().toBits());
        byte[] streamed =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                        .map(DeviceTreeRecord.PropertyChunk.class::cast)
                        .filter(
                                record ->
                                        record.path().equals("/soc") && record.name().equals("reg"))
                        .map(DeviceTreeRecord.PropertyChunk::bytes)
                        .reduce(
                                new ByteArrayOutputStream(),
                                (output, chunk) -> {
                                    ByteBuffer viewBytes = chunk.asReadOnlyBuffer();
                                    byte[] part = new byte[viewBytes.remaining()];
                                    viewBytes.get(part);
                                    output.writeBytes(part);
                                    return output;
                                },
                                (left, right) -> {
                                    left.writeBytes(right.toByteArray());
                                    return left;
                                })
                        .toByteArray();
        assertArrayEquals(rawReg, streamed);
        List<DeviceTreeRecord.RegTupleUnavailable> unavailable =
                records.stream()
                        .filter(DeviceTreeRecord.RegTupleUnavailable.class::isInstance)
                        .map(DeviceTreeRecord.RegTupleUnavailable.class::cast)
                        .toList();
        assertEquals(1, unavailable.size());
        assertEquals("/soc", unavailable.get(0).path());
        assertEquals("fdt.reg.tuple", unavailable.get(0).reason().value());
        assertEquals(regBegin.location(), unavailable.get(0).location());
        assertTrue(
                records.stream()
                        .noneMatch(
                                record ->
                                        record instanceof DeviceTreeRecord.RegTupleBegin tuple
                                                && tuple.path().equals("/soc")));
        assertTrue(
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .anyMatch(node -> node.path().equals("/later")));
        assertEquals(records.size(), summary.emittedRecordCount());

        FactQuery.DeviceTreeProperty exactRaw = FactQuery.deviceTreeProperty(view, "/soc", "reg");
        var analyzed = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(exactRaw), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed))
                        .report();
        assertEquals(FactState.VALUE, report.result(exactRaw).state());
        assertArrayEquals(rawReg, report.result(exactRaw).candidates().get(0).value().bytes());
    }

    /**
     * Checks that many selected roots open iteratively and close once in reverse order on late open
     * failure.
     */
    @Test
    void manySelectedRootsOpenIterativelyAndCloseOnceInReverseOrderOnLateOpenFailure() {
        int rootCount = 1501;
        ArrayList<Integer> closed = new ArrayList<>();
        ArrayList<KernelInput> inputs = new ArrayList<>(rootCount);
        ArrayList<DeviceTreeChild> children = new ArrayList<>(rootCount);
        for (int index = 0; index < rootCount; index++) {
            int sourceIndex = index;
            ArtifactSource source =
                    () -> {
                        if (sourceIndex == rootCount - 1)
                            throw new java.io.IOException("last root open failure");
                        return new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return 0;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                throw new AssertionError(
                                        "scan must stop before reads when the final open fails");
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closed.add(sourceIndex);
                            }
                        };
                    };
            KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(source);
            inputs.add(input);
            children.add(DeviceTreeChild.index(input, 0));
        }
        DeviceTreeView view =
                DeviceTreeView.overlay(children.get(0), children.subList(1, rootCount));
        var outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        view, inputs, record -> fail("no event before all roots open"));
        ExtractionOutcome.Failed<?> failure =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals("input.open_failed", failure.failure().detailCode().value());
        assertEquals(rootCount - 1, closed.size());
        for (int position = 0; position < closed.size(); position++)
            assertEquals(rootCount - 2 - position, closed.get(position));
    }

    /** Checks that selected container and ELF scans map leaf bytes to root coordinates. */
    @Test
    void selectedContainerAndElfScansMapLeafBytesToRootCoordinates() {
        byte[] tree = rawFdtFixture();
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(tree, tree)));
        ArrayList<DeviceTreeRecord> vendorRecords = new ArrayList<>();
        var vendorOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(vendor, 1)),
                        List.of(vendor),
                        vendorRecords::add);
        AnalysisSummary vendorSummary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, vendorOutcome))
                        .report();
        DeviceTreeRecord.PropertyBegin vendorModel =
                vendorRecords.stream()
                        .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                        .map(DeviceTreeRecord.PropertyBegin.class::cast)
                        .filter(
                                record ->
                                        record.path().equals("/soc")
                                                && record.name().equals("model"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                8192L + tree.length,
                vendorModel.location().rootOffset().toBits()
                        - vendorModel.location().leafViewOffset().toBits());
        assertEquals(Map.of(SourceState.READY, 2L), vendorSummary.sourceCounts());

        KernelInput.Dtbo dtbo = (KernelInput.Dtbo) TestSources.inputDtbo(byteSource(dtboFixture(tree)));
        ArrayList<DeviceTreeRecord> dtboRecords = new ArrayList<>();
        var dtboOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(dtbo, 0)),
                        List.of(dtbo),
                        dtboRecords::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, dtboOutcome);
        DeviceTreeRecord.Node dtboRoot =
                dtboRecords.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(120, dtboRoot.location().rootOffset().toBits());

        KernelInput.ElfWithDeviceTrees elf =
                (KernelInput.ElfWithDeviceTrees)
                        TestSources.inputElfWithDeviceTrees(byteSource(elfFdtFixture(tree)));
        ArrayList<DeviceTreeRecord> elfRecords = new ArrayList<>();
        var elfOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(
                                DeviceTreeChild.elfOffset(
                                        elf, UInt64.fromBits(4096), UInt64.fromBits(tree.length))),
                        List.of(elf),
                        elfRecords::add);
        assertInstanceOf(ExtractionOutcome.Completed.class, elfOutcome);
        DeviceTreeRecord.Node elfRoot =
                elfRecords.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .findFirst()
                        .orElseThrow();
        assertEquals(4152, elfRoot.location().rootOffset().toBits());
    }

    /** Checks that public container scan rejects malformed vendor boot DTBO and ELF selection. */
    @Test
    void publicContainerScanRejectsMalformedVendorBootDtboAndElfSelection() {
        byte[] tree = rawFdtFixture();

        byte[] badVendorBytes = vendorBootFixture(tree, tree);
        ByteBuffer.wrap(badVendorBytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(
                        2100,
                        badVendorBytes
                                .length); // dtb_size extends past the vendor_boot child region.
        KernelInput.VendorBoot badVendor =
                (KernelInput.VendorBoot) TestSources.inputVendorBoot(byteSource(badVendorBytes));
        ArrayList<DeviceTreeRecord> vendorEvents = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> vendorOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(badVendor, 0)),
                        List.of(badVendor),
                        vendorEvents::add);
        ExtractionOutcome.Failed<?> vendorFailure =
                assertInstanceOf(ExtractionOutcome.Failed.class, vendorOutcome);
        assertEquals("vendor_boot.dtb_range", vendorFailure.failure().detailCode().value());
        assertTrue(vendorEvents.isEmpty());

        byte[] badDtboBytes = dtboFixture(tree);
        ByteBuffer.wrap(badDtboBytes)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(36, badDtboBytes.length - 1);
        KernelInput.Dtbo badDtbo = (KernelInput.Dtbo) TestSources.inputDtbo(byteSource(badDtboBytes));
        ArrayList<DeviceTreeRecord> dtboEvents = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> dtboOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(DeviceTreeChild.index(badDtbo, 0)),
                        List.of(badDtbo),
                        dtboEvents::add);
        ExtractionOutcome.Failed<?> dtboFailure =
                assertInstanceOf(ExtractionOutcome.Failed.class, dtboOutcome);
        assertEquals("dtbo.payload_range", dtboFailure.failure().detailCode().value());
        assertTrue(dtboEvents.isEmpty());

        byte[] shortLoadElfBytes = elfFdtFixture(tree);
        ByteBuffer.wrap(shortLoadElfBytes)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(96, tree.length - 1L);
        KernelInput.ElfWithDeviceTrees shortLoadElf =
                (KernelInput.ElfWithDeviceTrees)
                        TestSources.inputElfWithDeviceTrees(byteSource(shortLoadElfBytes));
        ArrayList<DeviceTreeRecord> elfEvents = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> elfOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(
                                DeviceTreeChild.elfOffset(
                                        shortLoadElf,
                                        UInt64.fromBits(4096),
                                        UInt64.fromBits(tree.length))),
                        List.of(shortLoadElf),
                        elfEvents::add);
        ExtractionOutcome.Failed<?> elfFailure =
                assertInstanceOf(ExtractionOutcome.Failed.class, elfOutcome);
        assertEquals("device_tree.child_out_of_range", elfFailure.failure().detailCode().value());
        assertTrue(elfEvents.isEmpty());
    }

    /**
     * Checks that public overlay scan failure is atomic closes in reverse and preserves child
     * queries.
     */
    @Test
    void publicOverlayScanFailureIsAtomicClosesInReverseAndPreservesChildQueries() {
        byte[] baseBytes = rawFdtFixture();
        byte[] firstBytes = overlayFixture("/soc", "model", "first-overlay");
        byte[] secondBytes = overlayFixture("/missing", "model", "second-overlay");
        ArrayList<Integer> closeOrder = new ArrayList<>();
        AtomicInteger[] closeCounts = {
            new AtomicInteger(), new AtomicInteger(), new AtomicInteger()
        };
        KernelInput.RawFdt base =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(countedSource(baseBytes, 0, closeCounts, closeOrder));
        KernelInput.RawFdt first =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(countedSource(firstBytes, 1, closeCounts, closeOrder));
        KernelInput.RawFdt second =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(countedSource(secondBytes, 2, closeCounts, closeOrder));
        DeviceTreeChild baseChild = DeviceTreeChild.index(base, 0);
        DeviceTreeChild firstChild = DeviceTreeChild.index(first, 0);
        DeviceTreeChild secondChild = DeviceTreeChild.index(second, 0);
        DeviceTreeView composite =
                DeviceTreeView.overlay(baseChild, List.of(firstChild, secondChild));
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();

        ExtractionOutcome<AnalysisSummary> outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        composite, List.of(base, first, second), events::add);
        ExtractionOutcome.Failed<?> failure =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(
                "device_tree.overlay.target_path_missing", failure.failure().detailCode().value());
        assertTrue(events.isEmpty());
        assertEquals(List.of(2, 1, 0), closeOrder);
        for (AtomicInteger count : closeCounts) assertEquals(1, count.get());

        FactQuery.DeviceTreeProperty baseFact =
                FactQuery.deviceTreeProperty(DeviceTreeView.base(baseChild), "/soc", "model");
        FactQuery.DeviceTreeProperty firstFact =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(firstChild), "/fragment@0/__overlay__", "model");
        var childOutcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(baseFact, firstFact), base, first);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, childOutcome))
                        .report();
        assertEquals(FactState.VALUE, report.result(baseFact).state());
        assertEquals(FactState.VALUE, report.result(firstFact).state());
    }

    /** Checks that overlay scan uses preorder and synthetic symbols node begin token origin. */
    @Test
    void overlayScanUsesPreorderAndSyntheticSymbolsNodeBeginTokenOrigin() {
        KernelInput.RawFdt base =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(rawFdtFixture()));
        byte[] symbolOverlayBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of("model", nulText("overlay-model")),
                                                fdtNode("added", Map.of()))),
                                fdtNode(
                                        "__symbols__",
                                        Map.of(
                                                "overlay_label",
                                                nulText("/fragment@0/__overlay__/added")))));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(symbolOverlayBytes));
        DeviceTreeChild baseChild = DeviceTreeChild.index(base, 0);
        DeviceTreeChild overlayChild = DeviceTreeChild.index(overlay, 0);
        DeviceTreeView view = DeviceTreeView.overlay(baseChild, List.of(overlayChild));
        ArrayList<DeviceTreeRecord> records = new ArrayList<>();
        var outcome =
                LegacyDeviceTreeScanTestAccess.scan(view, List.of(base, overlay), records::add);
        AnalysisSummary summary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        List<String> paths =
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .map(DeviceTreeRecord.Node::path)
                        .toList();
        assertEquals(List.of("/", "/soc", "/soc/added", "/__symbols__"), paths);
        DeviceTreeRecord.Node symbols =
                records.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .filter(node -> node.path().equals("/__symbols__"))
                        .findFirst()
                        .orElseThrow();
        long expectedToken = nodeBeginToken(symbolOverlayBytes, "/__symbols__");
        assertEquals(overlayChild, symbols.location().leaf());
        assertEquals(expectedToken, symbols.location().leafViewOffset().toBits());
        assertEquals(expectedToken, symbols.location().rootOffset().toBits());
        assertEquals("device_tree.overlay.overlay", symbols.location().recipeCode().value());
        assertEquals(Map.of(SourceState.READY, 2L), summary.sourceCounts());
        DeviceTreeRecord.PropertyBegin symbol =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                        .map(DeviceTreeRecord.PropertyBegin.class::cast)
                        .filter(property -> property.path().equals("/__symbols__"))
                        .findFirst()
                        .orElseThrow();
        assertNotEquals(symbol.location().leafViewOffset().toBits(), expectedToken);
        DeviceTreeRecord.PropertyBegin finalModel =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                        .map(DeviceTreeRecord.PropertyBegin.class::cast)
                        .filter(
                                property ->
                                        property.path().equals("/soc")
                                                && property.name().equals("model"))
                        .findFirst()
                        .orElseThrow();
        ByteBuffer finalModelWindow =
                records.stream()
                        .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                        .map(DeviceTreeRecord.PropertyChunk.class::cast)
                        .filter(
                                property ->
                                        property.path().equals("/soc")
                                                && property.name().equals("model"))
                        .findFirst()
                        .orElseThrow()
                        .bytes()
                        .asReadOnlyBuffer();
        byte[] finalModelBytes = new byte[finalModelWindow.remaining()];
        finalModelWindow.get(finalModelBytes);
        assertArrayEquals(nulText("overlay-model"), finalModelBytes);
        assertSame(overlayChild, finalModel.location().leaf());
        assertEquals("device_tree.overlay.overlay", finalModel.location().recipeCode().value());
    }

    /** Checks that overlay source counts deduplicate container root identity. */
    @Test
    void overlaySourceCountsDeduplicateContainerRootIdentity() {
        byte[] baseBytes = rawFdtFixture();
        byte[] overlayBytes = overlayFixture("/soc", "model", "overlay-model");
        KernelInput.VendorBoot sameRoot =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(
                                byteSource(vendorBootFixture(baseBytes, overlayBytes)));
        DeviceTreeView sameRootView =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(sameRoot, 0),
                        List.of(DeviceTreeChild.index(sameRoot, 1)));
        var sameRootOutcome =
                LegacyDeviceTreeScanTestAccess.scan(sameRootView, List.of(sameRoot), record -> {});
        AnalysisSummary sameRootSummary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class, sameRootOutcome))
                        .report();
        assertEquals(Map.of(SourceState.READY, 3L), sameRootSummary.sourceCounts());

        KernelInput.VendorBoot firstRoot =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(baseBytes, baseBytes)));
        KernelInput.Dtbo secondRoot =
                (KernelInput.Dtbo) TestSources.inputDtbo(byteSource(dtboFixture(overlayBytes)));
        DeviceTreeView differentRoots =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(firstRoot, 0),
                        List.of(DeviceTreeChild.index(secondRoot, 0)));
        var differentRootsOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        differentRoots, List.of(firstRoot, secondRoot), record -> {});
        AnalysisSummary differentRootsSummary =
                ((ExtractionOutcome.Completed<AnalysisSummary>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class, differentRootsOutcome))
                        .report();
        assertEquals(Map.of(SourceState.READY, 4L), differentRootsSummary.sourceCounts());
    }

    /**
     * Checks that selected vendor boot DTBO and ELF children produce independent facts and root
     * coordinates.
     */
    @Test
    void selectedVendorBootDtboAndElfChildrenProduceIndependentFactsAndRootCoordinates() {
        byte[] tree = rawFdtFixture();
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(tree, tree)));
        KernelInput.Dtbo dtbo = (KernelInput.Dtbo) TestSources.inputDtbo(byteSource(dtboFixture(tree)));
        KernelInput.ElfWithDeviceTrees elf =
                (KernelInput.ElfWithDeviceTrees)
                        TestSources.inputElfWithDeviceTrees(byteSource(elfFdtFixture(tree)));
        FactQuery.DeviceTreeProperty vendorProperty =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(DeviceTreeChild.index(vendor, 1)), "/soc", "model");
        FactQuery.DeviceTreeCompatible dtboCompatible =
                FactQuery.deviceTreeCompatible(
                        DeviceTreeView.base(DeviceTreeChild.index(dtbo, 0)), "/");
        FactQuery.DeviceTreeProperty elfProperty =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(
                                DeviceTreeChild.elfOffset(
                                        elf, UInt64.fromBits(4096), UInt64.fromBits(tree.length))),
                        "/soc",
                        "model");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(vendorProperty, dtboCompatible, elfProperty),
                        vendor,
                        dtbo,
                        elf);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcomeDetail(outcome)))
                        .report();
        assertEquals(FactState.VALUE, report.result(vendorProperty).state());
        assertEquals(FactState.VALUE, report.result(dtboCompatible).state());
        assertEquals(FactState.VALUE, report.result(elfProperty).state());
        assertEquals(
                SourceKind.RAW_FDT,
                report.result(vendorProperty).candidates().get(0).evidence().get(0).sourceKind());
        assertEquals(
                SourceKind.RAW_FDT,
                report.result(dtboCompatible).candidates().get(0).evidence().get(0).sourceKind());
        assertEquals(
                SourceKind.RAW_FDT,
                report.result(elfProperty).candidates().get(0).evidence().get(0).sourceKind());
        EvidenceLocation.ViewAndLeaf vendorLocation =
                assertInstanceOf(
                        EvidenceLocation.ViewAndLeaf.class,
                        report.result(vendorProperty)
                                .candidates()
                                .get(0)
                                .evidence()
                                .get(0)
                                .location());
        EvidenceLocation.ArtifactByteRange vendorRoot =
                assertInstanceOf(
                        EvidenceLocation.ArtifactByteRange.class, vendorLocation.leafLocation());
        assertEquals(
                Long.toString(8192L + tree.length + 120L), vendorRoot.offset().toUnsignedString());
        EvidenceLocation.ViewAndLeaf elfLocation =
                assertInstanceOf(
                        EvidenceLocation.ViewAndLeaf.class,
                        report.result(elfProperty)
                                .candidates()
                                .get(0)
                                .evidence()
                                .get(0)
                                .location());
        EvidenceLocation.ArtifactByteRange elfRoot =
                assertInstanceOf(
                        EvidenceLocation.ArtifactByteRange.class, elfLocation.leafLocation());
        assertEquals(Long.toString(4096L + 120L), elfRoot.offset().toUnsignedString());
        assertTrue(
                elfLocation.provenance() instanceof ViewProvenance.SingleSourcePath path
                        && path.steps().get(0).operation()
                                == ArtifactConversionOperation.ELF_PT_LOAD_FDT_SLICE);
    }

    /**
     * Checks that selected overlay projects merged facts with ordered required lineage and last
     * writer leaf.
     */
    @Test
    void selectedOverlayProjectsMergedFactsWithOrderedRequiredLineageAndLastWriterLeaf() {
        byte[] baseBytes = rawFdtFixture();
        byte[] overlayBytes = overlayFixture("/soc", "model", "overlay-model");
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(baseBytes));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(overlayBytes));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(view, "/soc", "model");
        FactQuery.DeviceTreeNode node = FactQuery.deviceTreeNode(view, "/soc");
        FactQuery.DeviceTreeCompatible compatible = FactQuery.deviceTreeCompatible(view, "/");
        byte[] originalSymbolPath = nulText("/fragment@0/__overlay__/added");
        KernelInput.RawFdt symbolOverlay =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "fragment@0",
                                                                Map.of(
                                                                        "target-path",
                                                                        nulText("/soc")),
                                                                fdtNode(
                                                                        "__overlay__",
                                                                        Map.of(),
                                                                        fdtNode(
                                                                                "added",
                                                                                Map.of()))),
                                                        fdtNode(
                                                                "__symbols__",
                                                                Map.of(
                                                                        "overlay_label",
                                                                        originalSymbolPath))))));
        DeviceTreeView symbolView =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0),
                        List.of(DeviceTreeChild.index(symbolOverlay, 0)));
        FactQuery.DeviceTreeProperty translatedSymbol =
                FactQuery.deviceTreeProperty(symbolView, "/__symbols__", "overlay_label");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(property, node, compatible, translatedSymbol),
                        base,
                        overlay,
                        symbolOverlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();

        assertEquals(FactState.VALUE, report.result(property).state());
        assertEquals(
                "overlay-model\0",
                new String(
                        report.result(property).candidates().get(0).value().bytes(),
                        java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(FactState.VALUE, report.result(node).state());
        assertEquals(FactState.VALUE, report.result(compatible).state());
        CandidateEvidence propertyEvidence =
                (CandidateEvidence) report.result(property).candidates().get(0).evidence().get(0);
        assertSame(
                propertyEvidence.source(),
                report.result(property).attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .filter(attempt -> attempt.state() == FactAttempt.State.CANDIDATE)
                        .findFirst()
                        .orElseThrow()
                        .source());
        assertEquals("device_tree.overlay.overlay", propertyEvidence.method().recipeCode().value());
        assertEquals(1, propertyEvidence.supports().size());
        SupportObservation targetSupport =
                propertyEvidence.supports().stream()
                        .filter(
                                support ->
                                        support.query()
                                                        instanceof
                                                        FactQuery.DeviceTreeProperty control
                                                && control.path().equals("/fragment@0")
                                                && control.propertyName().equals("target-path"))
                        .findFirst()
                        .orElseThrow();
        assertArrayEquals(
                nulText("/soc"),
                ((FactValue.DeviceTreePropertyValue) targetSupport.value()).bytes());
        assertEquals(SourceKind.RAW_FDT, targetSupport.source().orElseThrow().sourceKind());
        assertTrue(
                report.result(compatible)
                        .candidates()
                        .get(0)
                        .evidence()
                        .get(0)
                        .supports()
                        .isEmpty());
        EvidenceLocation.ViewAndLeaf location =
                assertInstanceOf(EvidenceLocation.ViewAndLeaf.class, propertyEvidence.location());
        ViewProvenance.CompositeView provenance =
                assertInstanceOf(ViewProvenance.CompositeView.class, location.provenance());
        assertEquals(2, provenance.contributions().size());
        assertEquals(ContributionRole.BASE, provenance.contributions().get(0).role());
        assertEquals(ContributionRole.OVERLAY, provenance.contributions().get(1).role());
        assertInstanceOf(ViewTerminal.Completed.class, provenance.terminal());
        assertSame(
                propertyEvidence.source(),
                provenance.contributions().get(1).source().orElseThrow());
        EvidenceLocation.ArtifactByteRange leaf =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.leafLocation());
        EvidenceLocation.ArtifactByteRange viewRange =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.viewLocation());
        assertEquals(
                "overlay-model\0".getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                leaf.length().toBits());
        assertEquals(leaf, viewRange);
        assertTrue(leaf.offset().toBits() >= 0);
        EvidenceLocation.ViewAndLeaf translatedLocation =
                assertInstanceOf(
                        EvidenceLocation.ViewAndLeaf.class,
                        report.result(translatedSymbol)
                                .candidates()
                                .get(0)
                                .evidence()
                                .get(0)
                                .location());
        EvidenceLocation.ArtifactByteRange translatedView =
                assertInstanceOf(
                        EvidenceLocation.ArtifactByteRange.class,
                        translatedLocation.viewLocation());
        assertEquals(originalSymbolPath.length, translatedView.length().toBits());
        assertTrue(
                translatedView.length().toBits()
                        > report.result(translatedSymbol)
                                .candidates()
                                .get(0)
                                .value()
                                .bytes()
                                .length);
        assertTrue(
                report.sources().stream()
                        .anyMatch(
                                source ->
                                        source.sourceKind() == SourceKind.RAW_FDT
                                                && source.detectedFormat() == DetectedFormat.FDT
                                                && source.state() == SourceState.READY));
    }

    /**
     * Checks that failed later overlay has no composite candidate and leaves independent children
     * queryable.
     */
    @Test
    void failedLaterOverlayHasNoCompositeCandidateAndLeavesIndependentChildrenQueryable() {
        KernelInput.RawFdt base =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(rawFdtFixture()));
        KernelInput.RawFdt first =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(overlayFixture("/soc", "model", "first-overlay")));
        KernelInput.RawFdt second =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(overlayFixture("/missing", "model", "second-overlay")));
        DeviceTreeChild baseChild = DeviceTreeChild.index(base, 0);
        DeviceTreeChild firstChild = DeviceTreeChild.index(first, 0);
        DeviceTreeChild secondChild = DeviceTreeChild.index(second, 0);
        DeviceTreeView composite =
                DeviceTreeView.overlay(baseChild, List.of(firstChild, secondChild));
        FactQuery.DeviceTreeProperty merged =
                FactQuery.deviceTreeProperty(composite, "/soc", "model");
        FactQuery.DeviceTreeProperty baseFact =
                FactQuery.deviceTreeProperty(DeviceTreeView.base(baseChild), "/soc", "model");
        FactQuery.DeviceTreeProperty firstOverlayFact =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(firstChild), "/fragment@0/__overlay__", "model");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(merged, baseFact, firstOverlayFact),
                        base,
                        first,
                        second);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();

        assertEquals(FactState.FAILED, report.result(merged).state());
        assertTrue(report.result(merged).candidates().isEmpty());
        FactAttempt.FromSource failed =
                report.result(merged).attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .filter(attempt -> attempt.state() == FactAttempt.State.FAILED)
                        .findFirst()
                        .orElseThrow();
        assertSame(
                failed.source(),
                ((ViewProvenance.CompositeView) failed.viewProvenance().orElseThrow())
                        .contributions()
                        .get(2)
                        .source()
                        .orElseThrow());
        assertEquals(SourceState.READY, failed.source().state());
        assertEquals("device_tree.overlay.target_path_missing", failed.reason().value());
        ViewProvenance.CompositeView failedView =
                assertInstanceOf(
                        ViewProvenance.CompositeView.class, failed.viewProvenance().orElseThrow());
        assertInstanceOf(ViewTerminal.Failed.class, failedView.terminal());
        assertEquals(3, failedView.contributions().size());
        assertEquals(FactState.VALUE, report.result(baseFact).state());
        assertEquals(FactState.VALUE, report.result(firstOverlayFact).state());
        assertTrue(
                report.attempts().stream()
                        .anyMatch(
                                attempt ->
                                        attempt.kind() == ProviderKind.DEVICE_TREE
                                                && attempt.terminal()
                                                        == ProviderTerminalState.FAILED
                                                && attempt.reason()
                                                        .value()
                                                        .equals(
                                                                "device_tree.overlay.target_path_missing")));
    }

    /** Checks that external fixup candidate carries only its target and fixup control leaves. */
    @Test
    void externalFixupCandidateCarriesOnlyItsTargetAndFixupControlLeaves() {
        KernelInput.RawFdt base =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "soc",
                                                                Map.of("phandle", beCell(5))),
                                                        fdtNode(
                                                                "__symbols__",
                                                                Map.of("soc", nulText("/soc")))))));
        byte[] overlayBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode("__overlay__", Map.of("link", beCell(0)))),
                                fdtNode(
                                        "__fixups__",
                                        Map.of("soc", nulText("/fragment@0/__overlay__:link:0")))));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(overlayBytes));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.DeviceTreeProperty query = FactQuery.deviceTreeProperty(view, "/soc", "link");

        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), base, overlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();

        assertEquals(FactState.VALUE, report.result(query).state());
        assertArrayEquals(beCell(5), report.result(query).candidates().get(0).value().bytes());
        CandidateEvidence evidence =
                (CandidateEvidence) report.result(query).candidates().get(0).evidence().get(0);
        assertEquals(
                "device_tree.overlay.overlay_external_fixup",
                evidence.method().recipeCode().value());
        assertEquals(4, evidence.supports().size());
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.path().equals("/fragment@0")
                                                && control.propertyName().equals("target-path")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.path().equals("/__fixups__")
                                                && control.propertyName().equals("soc")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.path().equals("/__symbols__")
                                                && control.propertyName().equals("soc")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.path().equals("/soc")
                                                && control.propertyName().equals("phandle")));
    }

    /**
     * Checks that external fixup through earlier overlay symbol retains both overlay control
     * chains.
     */
    @Test
    void externalFixupThroughEarlierOverlaySymbolRetainsBothOverlayControlChains() {
        KernelInput.RawFdt base =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "soc",
                                                                Map.of("phandle", beCell(5)))))));
        byte[] firstOverlayBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of(),
                                                fdtNode(
                                                        "new-device",
                                                        Map.of("phandle", beCell(1))))),
                                fdtNode(
                                        "__symbols__",
                                        Map.of(
                                                "new_device",
                                                nulText("/fragment@0/__overlay__/new-device")))));
        byte[] secondOverlayBytes =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/soc")),
                                        fdtNode("__overlay__", Map.of("link", beCell(0)))),
                                fdtNode(
                                        "__fixups__",
                                        Map.of(
                                                "new_device",
                                                nulText("/fragment@0/__overlay__:link:0")))));
        KernelInput.RawFdt firstOverlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(firstOverlayBytes));
        KernelInput.RawFdt secondOverlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(secondOverlayBytes));
        DeviceTreeChild baseChild = DeviceTreeChild.index(base, 0);
        DeviceTreeChild firstChild = DeviceTreeChild.index(firstOverlay, 0);
        DeviceTreeChild secondChild = DeviceTreeChild.index(secondOverlay, 0);
        DeviceTreeView view = DeviceTreeView.overlay(baseChild, List.of(firstChild, secondChild));
        FactQuery.DeviceTreeProperty query = FactQuery.deviceTreeProperty(view, "/soc", "link");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(query), base, firstOverlay, secondOverlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();

        assertEquals(FactState.VALUE, report.result(query).state());
        assertArrayEquals(beCell(6), report.result(query).candidates().get(0).value().bytes());
        CandidateEvidence evidence =
                (CandidateEvidence) report.result(query).candidates().get(0).evidence().get(0);
        assertEquals(
                "device_tree.overlay.overlay_external_fixup",
                evidence.method().recipeCode().value());
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.view()
                                                        instanceof DeviceTreeView.Base selected
                                                && selected.baseChild().input() == firstOverlay
                                                && control.path().equals("/fragment@0")
                                                && control.propertyName().equals("target-path")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.view()
                                                        instanceof DeviceTreeView.Base selected
                                                && selected.baseChild().input() == secondOverlay
                                                && control.path().equals("/__fixups__")
                                                && control.propertyName().equals("new_device")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.view()
                                                        instanceof DeviceTreeView.Base selected
                                                && selected.baseChild().input() == firstOverlay
                                                && control.path().equals("/__symbols__")
                                                && control.propertyName().equals("new_device")));
        assertTrue(
                evidence.supports().stream()
                        .anyMatch(
                                item ->
                                        item.query() instanceof FactQuery.DeviceTreeProperty control
                                                && control.view()
                                                        instanceof DeviceTreeView.Base selected
                                                && selected.baseChild().input() == firstOverlay
                                                && control.path()
                                                        .equals(
                                                                "/fragment@0/__overlay__/new-device")
                                                && control.propertyName().equals("phandle")));
    }

    /**
     * Checks that malformed selected container child fails locally and keeps valid sibling
     * queryable.
     */
    @Test
    void malformedSelectedContainerChildFailsLocallyAndKeepsValidSiblingQueryable() {
        byte[] malformed = rawFdtFixture();
        ByteBuffer.wrap(malformed).order(ByteOrder.BIG_ENDIAN).putInt(56, 0x12345678);
        byte[] valid = rawFdtFixture();
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(malformed, valid)));
        FactQuery.DeviceTreeNode badChild =
                FactQuery.deviceTreeNode(
                        DeviceTreeView.base(DeviceTreeChild.index(vendor, 0)), "/");
        FactQuery.DeviceTreeNode goodChild =
                FactQuery.deviceTreeNode(
                        DeviceTreeView.base(DeviceTreeChild.index(vendor, 1)), "/");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(badChild, goodChild), vendor);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.FAILED, report.result(badChild).state());
        assertEquals(FactState.VALUE, report.result(goodChild).state());
        SourceAttempt badSource =
                ((FactAttempt.FromSource) report.result(badChild).attempts().get(0)).source();
        SourceAttempt goodSource =
                ((FactAttempt.FromSource) report.result(goodChild).attempts().get(0)).source();
        assertEquals(SourceState.SOURCE_CORRUPT, badSource.state());
        assertEquals(SourceState.READY, goodSource.state());
        ViewProvenance.SingleSourcePath badPath =
                assertInstanceOf(
                        ViewProvenance.SingleSourcePath.class,
                        ((FactAttempt.FromSource) report.result(badChild).attempts().get(0))
                                .viewProvenance()
                                .orElseThrow());
        assertInstanceOf(ViewTerminal.Failed.class, badPath.terminal());
        assertNotSame(badPath.root(), badPath.source());
        assertEquals(SourceKind.VENDOR_BOOT, badPath.root().sourceKind());
        assertEquals(SourceKind.RAW_FDT, badPath.source().sourceKind());
        ViewProvenance.SingleSourcePath goodPath =
                assertInstanceOf(
                        ViewProvenance.SingleSourcePath.class,
                        ((FactAttempt.FromSource) report.result(goodChild).attempts().get(0))
                                .viewProvenance()
                                .orElseThrow());
        assertInstanceOf(ViewTerminal.Completed.class, goodPath.terminal());
        assertTrue(
                report.attempts().stream()
                        .anyMatch(
                                attempt ->
                                        attempt.kind() == ProviderKind.DEVICE_TREE
                                                && attempt.terminal()
                                                        == ProviderTerminalState.FAILED));
    }

    /** Checks that valid container with out of range selection is not reported as corrupt. */
    @Test
    void validContainerWithOutOfRangeSelectionIsNotReportedAsCorrupt() {
        byte[] tree = rawFdtFixture();
        KernelInput.VendorBoot vendor =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(tree, tree)));
        FactQuery.DeviceTreeNode outOfRange =
                FactQuery.deviceTreeNode(
                        DeviceTreeView.base(DeviceTreeChild.index(vendor, 2)), "/");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(outOfRange), vendor);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.NO_CANDIDATE, report.result(outOfRange).state());
        assertEquals(
                "analysis.no_input", report.result(outOfRange).attempts().get(0).reason().value());
    }

    /** Checks that malformed compatible does not invalidate raw property query. */
    @Test
    void malformedCompatibleDoesNotInvalidateRawPropertyQuery() {
        KernelInput.RawFdt input =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(rawFdtFixture(true)));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeProperty raw = FactQuery.deviceTreeProperty(view, "/", "compatible");
        FactQuery.DeviceTreeCompatible decoded = FactQuery.deviceTreeCompatible(view, "/");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(raw, decoded), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.VALUE, report.result(raw).state());
        assertArrayEquals(
                "vendor,board".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                report.result(raw).candidates().get(0).value().bytes());
        assertEquals(FactState.INVALID, report.result(decoded).state());
        assertEquals(
                "fdt.compatible.termination", report.result(decoded).diagnostics().get(0).value());
    }

    /**
     * Checks that memory facts select root nodes and only explicit reserved reg while keeping zero
     * size.
     */
    @Test
    void memoryFactsSelectRootNodesAndOnlyExplicitReservedRegWhileKeepingZeroSize() {
        byte[] regMemory =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x1000)
                        .putInt(0x2000)
                        .array();
        byte[] regReserved =
                ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(0x3000).putInt(0).array();
        byte[] fdt =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of("#address-cells", beCell(1), "#size-cells", beCell(1)),
                                fdtNode(
                                        "memory@0",
                                        Map.of("device_type", nulText("memory"), "reg", regMemory)),
                                fdtNode(
                                        "memory@wrong",
                                        Map.of("device_type", nulText("other"), "reg", regMemory)),
                                fdtNode(
                                        "soc",
                                        Map.of(),
                                        fdtNode(
                                                "memory@nested",
                                                Map.of(
                                                        "device_type",
                                                        nulText("memory"),
                                                        "reg",
                                                        regMemory))),
                                fdtNode(
                                        "reserved-memory",
                                        Map.of(
                                                "#address-cells",
                                                beCell(1),
                                                "#size-cells",
                                                beCell(1)),
                                        fdtNode("static@0", Map.of("reg", regReserved)),
                                        fdtNode("dynamic@0", Map.of("size", beCell(0x4000))))));
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdt));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);
        FactQuery.DeviceTreeReservedMemory reserved = FactQuery.deviceTreeReservedMemory(view);

        var outcome =
                PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(memory, reserved), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.VALUE, report.result(memory).state());
        assertEquals(
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/memory@0", UInt64.fromBits(0x1000), UInt64.fromBits(0x2000))),
                report.result(memory).candidates().get(0).value().ranges());
        assertEquals(FactState.VALUE, report.result(reserved).state());
        assertEquals(
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/reserved-memory/static@0",
                                UInt64.fromBits(0x3000),
                                UInt64.fromBits(0))),
                report.result(reserved).candidates().get(0).value().ranges());
        var merged = remerge(report);
        assertEquals(report.result(memory), merged.result(memory));
        assertEquals(report.result(reserved), merged.result(reserved));
    }

    /** Checks that malformed reg is structured invalid but raw property remains queryable. */
    @Test
    void malformedRegIsStructuredInvalidButRawPropertyRemainsQueryable() {
        byte[] malformedReg = new byte[11];
        KernelInput.RawFdt input =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "memory@0",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("memory"),
                                                                        "reg",
                                                                        malformedReg))))));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);
        FactQuery.DeviceTreeProperty raw = FactQuery.deviceTreeProperty(view, "/memory@0", "reg");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(memory, raw), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.INVALID, report.result(memory).state());
        assertEquals("fdt.reg.tuple", report.result(memory).diagnostics().get(0).value());
        assertEquals(FactState.VALUE, report.result(raw).state());
        assertArrayEquals(malformedReg, report.result(raw).candidates().get(0).value().bytes());
    }

    /** Checks that size cells zero is unsupported without breaking raw reg. */
    @Test
    void sizeCellsZeroIsUnsupportedWithoutBreakingRawReg() {
        byte[] reg = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(0x1000).array();
        KernelInput.RawFdt input =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(
                                                                "#address-cells",
                                                                beCell(1),
                                                                "#size-cells",
                                                                beCell(0)),
                                                        fdtNode(
                                                                "memory@0",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("memory"),
                                                                        "reg",
                                                                        reg))))));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);
        FactQuery.DeviceTreeProperty raw = FactQuery.deviceTreeProperty(view, "/memory@0", "reg");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(memory, raw), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.UNSUPPORTED, report.result(memory).state());
        assertEquals(
                "fdt.size_cells_zero_no_range",
                report.result(memory).attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .findFirst()
                        .orElseThrow()
                        .reason()
                        .value());
        assertEquals(FactState.VALUE, report.result(raw).state());
        assertArrayEquals(reg, report.result(raw).candidates().get(0).value().bytes());
    }

    /** Checks that memory query has no candidate when no root node qualifies. */
    @Test
    void memoryQueryHasNoCandidateWhenNoRootNodeQualifies() {
        KernelInput.RawFdt input =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "memory@0",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("other"),
                                                                        "reg",
                                                                        beCell(1))),
                                                        fdtNode(
                                                                "soc",
                                                                Map.of(),
                                                                fdtNode(
                                                                        "memory@1",
                                                                        Map.of(
                                                                                "device_type",
                                                                                nulText("memory"),
                                                                                "reg",
                                                                                beCell(2))))))));
        FactQuery.DeviceTreeMemory query =
                FactQuery.deviceTreeMemory(DeviceTreeView.base(DeviceTreeChild.index(input, 0)));
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
        assertTrue(report.result(query).candidates().isEmpty());
    }

    /** Checks that memory query uses the explicit overlay view. */
    @Test
    void memoryQueryUsesTheExplicitOverlayView() {
        byte[] originalReg =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x1000)
                        .putInt(0x2000)
                        .array();
        byte[] overlayReg =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x5000)
                        .putInt(0x6000)
                        .array();
        KernelInput.RawFdt base =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(
                                                                "#address-cells",
                                                                beCell(1),
                                                                "#size-cells",
                                                                beCell(1)),
                                                        fdtNode(
                                                                "memory@0",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("memory"),
                                                                        "reg",
                                                                        originalReg))))));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(),
                                                        fdtNode(
                                                                "fragment@0",
                                                                Map.of(
                                                                        "target-path",
                                                                        nulText("/memory@0")),
                                                                fdtNode(
                                                                        "__overlay__",
                                                                        Map.of(
                                                                                "reg",
                                                                                overlayReg)))))));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);
        var outcome =
                PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(memory), base, overlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/memory@0", UInt64.fromBits(0x5000), UInt64.fromBits(0x6000))),
                report.result(memory).candidates().get(0).value().ranges());
        assertInstanceOf(
                ViewProvenance.CompositeView.class,
                report.result(memory).attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .findFirst()
                        .orElseThrow()
                        .viewProvenance()
                        .orElseThrow());
    }

    /** Checks that structured memory evidence uses composite last writer and fixup recipe. */
    @Test
    void structuredMemoryEvidenceUsesCompositeLastWriterAndFixupRecipe() {
        byte[] reg =
                ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(0x1000).array();
        FdtNodeSpec baseTree =
                fdtNode(
                        "",
                        Map.of("#address-cells", beCell(1), "#size-cells", beCell(1)),
                        fdtNode("soc", Map.of("phandle", beCell(0x5000))),
                        fdtNode("__symbols__", Map.of("ram", nulText("/soc"))),
                        fdtNode(
                                "memory@0",
                                Map.of("device_type", nulText("memory"), "reg", beCell(0x1000))));
        KernelInput.RawFdt base =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdtImage(baseTree)));
        FdtNodeSpec overlayTree =
                fdtNode(
                        "",
                        Map.of(),
                        fdtNode(
                                "fragment@0",
                                Map.of("target-path", nulText("/memory@0")),
                                fdtNode("__overlay__", Map.of("reg", reg))),
                        fdtNode(
                                "__fixups__",
                                Map.of("ram", nulText("/fragment@0/__overlay__:reg:0"))));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(fdtImage(overlayTree)));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);

        var outcome =
                PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(memory), base, overlay);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(
                FactState.VALUE, report.result(memory).state(), report.result(memory).toString());
        ValueCandidate<?> candidate = report.result(memory).candidates().get(0);
        FactValue.DeviceTreeMemoryValue value = (FactValue.DeviceTreeMemoryValue) candidate.value();
        assertEquals(
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/memory@0", UInt64.fromBits(0x5000), UInt64.fromBits(0x1000))),
                value.ranges());
        CandidateEvidence regEvidence =
                (CandidateEvidence)
                        candidate.evidence().stream()
                                .filter(
                                        item ->
                                                item.location()
                                                                instanceof
                                                                EvidenceLocation.ViewAndLeaf leaf
                                                        && leaf.source() == item.source()
                                                        && item.source().sourceKind()
                                                                == SourceKind.RAW_FDT
                                                        && ((EvidenceLocation.ArtifactByteRange)
                                                                        leaf.leafLocation())
                                                                .length()
                                                                .equals(
                                                                        UInt64.fromBits(
                                                                                reg.length)))
                                .filter(
                                        item ->
                                                item.method()
                                                        .recipeCode()
                                                        .value()
                                                        .equals(
                                                                "device_tree.overlay.overlay_external_fixup"))
                                .findFirst()
                                .orElseThrow();
        assertInstanceOf(
                ViewProvenance.CompositeView.class,
                ((EvidenceLocation.ViewAndLeaf) regEvidence.location()).provenance());
        assertSame(
                regEvidence.source(),
                ((EvidenceLocation.ViewAndLeaf) regEvidence.location()).source());
    }

    /**
     * Checks that structured memory tuple order is stable across base and unrelated overlay views.
     */
    @Test
    void structuredMemoryTupleOrderIsStableAcrossBaseAndUnrelatedOverlayViews() {
        byte[] first =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x1000)
                        .putInt(0x100)
                        .array();
        byte[] second =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x2000)
                        .putInt(0x200)
                        .array();
        byte[] third =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x3000)
                        .putInt(0x300)
                        .array();
        byte[] fourth =
                ByteBuffer.allocate(8)
                        .order(ByteOrder.BIG_ENDIAN)
                        .putInt(0x4000)
                        .putInt(0x400)
                        .array();
        KernelInput.RawFdt base =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(
                                byteSource(
                                        fdtImage(
                                                fdtNode(
                                                        "",
                                                        Map.of(
                                                                "#address-cells",
                                                                beCell(1),
                                                                "#size-cells",
                                                                beCell(1)),
                                                        fdtNode(
                                                                "memory@1",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("memory"),
                                                                        "reg",
                                                                        first)),
                                                        fdtNode(
                                                                "memory@2",
                                                                Map.of(
                                                                        "device_type",
                                                                        nulText("memory"),
                                                                        "reg",
                                                                        second)),
                                                        fdtNode(
                                                                "reserved-memory",
                                                                Map.of(
                                                                        "#address-cells",
                                                                        beCell(1),
                                                                        "#size-cells",
                                                                        beCell(1)),
                                                                fdtNode(
                                                                        "reserved@3",
                                                                        Map.of("reg", third)),
                                                                fdtNode(
                                                                        "reserved@4",
                                                                        Map.of("reg", fourth))),
                                                        fdtNode("soc", Map.of())))));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt)
                        TestSources.inputRawFdt(byteSource(overlayFixture("/soc", "status", "okay")));
        DeviceTreeView baseView = DeviceTreeView.base(DeviceTreeChild.index(base, 0));
        DeviceTreeView compositeView =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.DeviceTreeMemory baseMemory = FactQuery.deviceTreeMemory(baseView);
        FactQuery.DeviceTreeReservedMemory baseReserved =
                FactQuery.deviceTreeReservedMemory(baseView);
        FactQuery.DeviceTreeMemory compositeMemory = FactQuery.deviceTreeMemory(compositeView);
        FactQuery.DeviceTreeReservedMemory compositeReserved =
                FactQuery.deviceTreeReservedMemory(compositeView);

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(
                                baseMemory, baseReserved, compositeMemory, compositeReserved),
                        base,
                        overlay);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        List<FactValue.DeviceTreeRange> expectedMemory =
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/memory@1", UInt64.fromBits(0x1000), UInt64.fromBits(0x100)),
                        new FactValue.DeviceTreeRange(
                                "/memory@2", UInt64.fromBits(0x2000), UInt64.fromBits(0x200)));
        List<FactValue.DeviceTreeRange> expectedReserved =
                List.of(
                        new FactValue.DeviceTreeRange(
                                "/reserved-memory/reserved@3",
                                UInt64.fromBits(0x3000),
                                UInt64.fromBits(0x300)),
                        new FactValue.DeviceTreeRange(
                                "/reserved-memory/reserved@4",
                                UInt64.fromBits(0x4000),
                                UInt64.fromBits(0x400)));
        assertEquals(
                expectedMemory, report.result(baseMemory).candidates().get(0).value().ranges());
        assertEquals(
                expectedMemory,
                report.result(compositeMemory).candidates().get(0).value().ranges());
        assertEquals(
                expectedReserved, report.result(baseReserved).candidates().get(0).value().ranges());
        assertEquals(
                expectedReserved,
                report.result(compositeReserved).candidates().get(0).value().ranges());
    }

    /** Checks that raw FDT selection must be declared and use its only child. */
    @Test
    void rawFdtSelectionMustBeDeclaredAndUseItsOnlyChild() {
        KernelInput.RawFdt input =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(rawFdtFixture()));
        FactQuery.DeviceTreeNode undeclared =
                FactQuery.deviceTreeNode(DeviceTreeView.base(DeviceTreeChild.index(input, 0)), "/");
        var missingInput =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(undeclared), List.of(), List.of());
        assertInstanceOf(ExtractionOutcome.Rejected.class, missingInput);
        assertEquals(
                "device_tree.input_not_declared",
                ((ExtractionOutcome.Rejected<CombinedFactReport>) missingInput)
                        .failure()
                        .detailCode()
                        .value());

        FactQuery.DeviceTreeNode outOfRange =
                FactQuery.deviceTreeNode(DeviceTreeView.base(DeviceTreeChild.index(input, 1)), "/");
        var invalidChild =
                PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(outOfRange), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, invalidChild))
                        .report();
        assertEquals(FactState.NO_CANDIDATE, report.result(outOfRange).state());
        assertEquals(
                "analysis.no_input", report.result(outOfRange).attempts().get(0).reason().value());
    }

    /** Checks that physical layout selection is validated before any source opens. */
    @Test
    void physicalLayoutSelectionIsValidatedBeforeAnySourceOpens() {
        AtomicInteger selectedOpens = new AtomicInteger();
        AtomicInteger unrelatedOpens = new AtomicInteger();
        ArtifactSource selectedSource =
                () -> {
                    selectedOpens.incrementAndGet();
                    throw new UnsupportedOperationException("selection must be rejected first");
                };
        ArtifactSource unrelatedSource =
                () -> {
                    unrelatedOpens.incrementAndGet();
                    throw new UnsupportedOperationException("unrelated input must not open");
                };
        KernelInput.RawFdt selected = (KernelInput.RawFdt) TestSources.inputRawFdt(selectedSource);
        KernelInput.RawBtf unrelated =
                (KernelInput.RawBtf) TestSources.inputRawBtf(unrelatedSource, BtfTarget.AARCH64_LE);
        FactQuery.PhysicalRegion query =
                FactQuery.physicalRegion(
                        DeviceTreeView.base(DeviceTreeChild.index(selected, 0)), "Kernel");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(query), List.of(unrelated), List.of());

        ExtractionOutcome.Rejected<CombinedFactReport> rejected =
                assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals("device_tree.input_not_declared", rejected.failure().detailCode().value());
        assertEquals(0, selectedOpens.get());
        assertEquals(0, unrelatedOpens.get());
    }

    /** Checks that physical layout uses f1 property and owns its evidence graph. */
    @Test
    void physicalLayoutUsesF1PropertyAndOwnsItsEvidenceGraph() {
        byte[] payload =
                ("[MemoryMap]\n"
                                + "0xA8000000, 0x10000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN\n"
                                + "0xA8000000, 0x10000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN\n"
                                + "[Config]\nignored\n")
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] tree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode("uefiplat", Map.of("payload", payload))))));
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(tree));
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(region, load, offset), input);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();

        FactResult<FactValue.PhysicalRegionValue> result = report.result(region);
        assertEquals(FactState.VALUE, result.state(), String.valueOf(input));
        assertEquals(1, result.candidates().size());
        assertEquals(2, result.candidates().get(0).evidence().size());
        assertEquals(
                "2818572288", result.candidates().get(0).value().range().base().toUnsignedString());
        assertEquals(
                "268435456", result.candidates().get(0).value().range().size().toUnsignedString());
        var merged = remerge(report);
        assertEquals(result, merged.result(region));
        assertEquals(FactState.NO_CANDIDATE, merged.result(load).state());
        assertEquals(FactState.NO_CANDIDATE, merged.result(offset).state());
        var mergedSupport = merged.result(region).supportingFacts().get(0);
        assertEquals(FactKind.DEVICE_TREE_PROPERTY, mergedSupport.query().factKind());
        assertArrayEquals(
                payload,
                ((FactValue.DeviceTreePropertyValue)
                                mergedSupport.result().candidates().get(0).value())
                        .bytes());
        assertEquals(FactState.NO_CANDIDATE, report.result(load).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(offset).state());
        assertTrue(report.result(load).complete());
        assertTrue(report.result(offset).complete());
        CandidateEvidence evidence =
                (CandidateEvidence) result.candidates().get(0).evidence().get(0);
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, evidence.providerKind());
        assertNotSame(
                result.supportingFacts()
                        .get(0)
                        .result()
                        .candidates()
                        .get(0)
                        .evidence()
                        .get(0)
                        .source(),
                evidence.source());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, evidence.source().providerAttempt().kind());
        assertEquals(
                ProviderKind.PHYSICAL_LAYOUT,
                ((FactAttempt.FromSource) result.attempts().get(0))
                        .source()
                        .providerAttempt()
                        .kind());
        assertEquals(1, result.supportingFacts().size());
        assertEquals(
                ProviderKind.DEVICE_TREE,
                result.supportingFacts().get(0).result().attempts().get(0)
                                instanceof FactAttempt.FromSource from
                        ? from.source().providerAttempt().kind()
                        : ProviderKind.PHYSICAL_LAYOUT);
        String payloadText = new String(payload, java.nio.charset.StandardCharsets.US_ASCII);
        EvidenceLocation.ViewAndLeaf propertyLocation =
                (EvidenceLocation.ViewAndLeaf)
                        result.supportingFacts()
                                .get(0)
                                .result()
                                .candidates()
                                .get(0)
                                .evidence()
                                .get(0)
                                .location();
        long propertyViewOffset =
                ((EvidenceLocation.ArtifactByteRange) propertyLocation.viewLocation())
                        .offset()
                        .toBits();
        int rowStart = payloadText.indexOf("0xA8000000");
        int rowLength = payloadText.substring(rowStart).indexOf('\n');
        List<Long> expectedOffsets =
                List.of((long) rowStart, (long) payloadText.indexOf("0xA8000000", rowStart + 1));
        for (int index = 0; index < result.candidates().get(0).evidence().size(); index++) {
            EvidenceLocation.ViewAndLeaf rowLocation =
                    (EvidenceLocation.ViewAndLeaf)
                            result.candidates().get(0).evidence().get(index).location();
            EvidenceLocation.ArtifactByteRange rowView =
                    (EvidenceLocation.ArtifactByteRange) rowLocation.viewLocation();
            EvidenceLocation.ArtifactByteRange rowLeaf =
                    (EvidenceLocation.ArtifactByteRange) rowLocation.leafLocation();
            assertEquals(
                    propertyViewOffset + expectedOffsets.get(index), rowView.offset().toBits());
            assertEquals(rowView.offset(), rowLeaf.offset());
            assertEquals(rowLength, rowView.length().toBits());
            assertEquals(rowView.length(), rowLeaf.length());
        }
    }

    /** Checks that conflicting hidden properties make an agreed region unusable after close. */
    @Test
    void conflictingHiddenPropertiesMakeAnAgreedRegionUnusableAfterClose() throws Exception {
        var input =
                TestSources.inputRawFdt(
                        () -> {
                            throw new AssertionError("unexpected source open");
                        });
        var child = DeviceTreeChild.index(input, 0);
        var region = FactQuery.physicalRegion(DeviceTreeView.base(child), "Kernel");
        var request = AnalysisRequest.of(region);
        var reports = new java.util.ArrayList<CombinedFactReport>();
        String row = "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n";
        for (String text : List.of(row, row + "\n")) {
            byte[] payload = text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            byte[] tree =
                    fdtImage(
                            fdtNode(
                                    "",
                                    Map.of(),
                                    fdtNode(
                                            "sw",
                                            Map.of(),
                                            fdtNode(
                                                    "uefi",
                                                    Map.of(),
                                                    fdtNode(
                                                            "uefiplat",
                                                            Map.of("payload", payload))))));
            var ready =
                    assertInstanceOf(
                            PreparationOutcome.Ready.class,
                            KernelResources.prepare(TestSources.rawFdt(byteSource(tree))));
            try (var owner = ready.resources()) {
                var blob = (FdtBlob) owner.resources().get(0);
                var outcome =
                        KernelExtractors.analyzer()
                                .analyzePrepared(
                                        request,
                                        List.of(),
                                        Map.of(),
                                        Map.of(child, blob),
                                        List.of());
                if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
                    throw new AssertionError(outcomeDetail(outcome));
                assertTrue(completed.report().result(region).usable());
                reports.add(completed.report());
            }
        }
        for (var pair : List.of(reports, List.of(reports.get(1), reports.get(0)))) {
            var merged = CombinedFactReport.merge(request, pair.get(0).producer(), pair);
            var result = merged.result(region);
            assertEquals(1, result.candidates().size());
            assertEquals(2, result.candidates().get(0).evidence().size());
            var support = result.supportingFacts().get(0).result();
            assertEquals(2, support.candidates().size());
            assertEquals(FactState.CONFLICT, support.state());
            assertEquals(FactState.CONFLICT, result.state());
            assertFalse(result.usable());
        }
    }

    /**
     * Checks that prepared raw FDT projects typed property and physical layout after owner close.
     */
    @Test
    void preparedRawFdtProjectsTypedPropertyAndPhysicalLayoutAfterOwnerClose() throws Exception {
        String memoryMap =
                "[MemoryMap]\n"
                        + "0xA8000000, 0x10000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN\n";
        byte[] tree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                memoryMap.getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .US_ASCII)))))));
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size declared by this test artifact source. */
                        @Override
                        public long size() {
                            return tree.length;
                        }

                        /** Reads the requested bounded range from this test artifact source. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(tree, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /** No cleanup is required for this in-memory fixture. */
                        @Override
                        public void close() {}
                    };
                };
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(source);
        DeviceTreeChild child = DeviceTreeChild.index(input, 0);
        DeviceTreeView view = DeviceTreeView.base(child);
        FactQuery.DeviceTreeProperty property =
                FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload");
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(source)));
        PreparedResources owner = ready.resources();
        FdtBlob blob =
                owner.resources().stream().map(FdtBlob.class::cast).findFirst().orElseThrow();
        assertEquals(1, opens.get());

        ExtractionOutcome<CombinedFactReport> outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(region, property),
                                List.of(),
                                Map.of(),
                                Map.of(child, blob),
                                List.of());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcomeDetail(outcome)))
                        .report();
        assertEquals(1, opens.get(), "prepared analysis must not reopen the root source");
        FactResult<?> propertyResult = report.result(property);
        assertEquals(FactState.VALUE, propertyResult.state());
        assertSame(property, propertyResult.attempts().get(0).query());
        FactResult<FactValue.PhysicalRegionValue> regionResult = report.result(region);
        assertEquals(FactState.VALUE, regionResult.state());
        assertEquals(
                "2818572288",
                regionResult.candidates().get(0).value().range().base().toUnsignedString());
        SupportingFact<?> support = regionResult.supportingFacts().get(0);
        assertSame(property, support.query());
        assertSame(property, support.result().attempts().get(0).query());
        owner.close();
        assertEquals(
                memoryMap.trim(),
                new String(
                                ((FactValue.DeviceTreePropertyValue)
                                                propertyResult.candidates().get(0).value())
                                        .bytes(),
                                java.nio.charset.StandardCharsets.US_ASCII)
                        .trim());
        var merged = remerge(report);
        var mergedSupport = merged.result(region).supportingFacts().get(0);
        assertSame(property, mergedSupport.query());
        assertEquals(merged.result(property), mergedSupport.result());
        assertSame(
                propertyResult.candidates().get(0).evidence().get(0).source(),
                mergedSupport.result().candidates().get(0).evidence().get(0).source());
        assertEquals(1, opens.get());
        assertEquals(
                "2818572288",
                report.result(region)
                        .candidates()
                        .get(0)
                        .value()
                        .range()
                        .base()
                        .toUnsignedString());
    }

    /** Checks that prepared overlay retains caller property identity and owner root attempt. */
    @Test
    void preparedOverlayRetainsCallerPropertyIdentityAndOwnerRootAttempt() throws Exception {
        String baseMap = "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n";
        String overlayMap = "[MemoryMap]\n0x2000, 0x1000, \"Kernel\", A, B, C, D, E\n";
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                baseMap.getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .US_ASCII)))))));
        byte[] overlayTree = overlayFixture("/sw/uefi/uefiplat", "payload", overlayMap);
        byte[] vendorImage = vendorBootFixture(baseTree, overlayTree);
        ArtifactSource source = byteSource(vendorImage);
        KernelInput.VendorBoot input = (KernelInput.VendorBoot) TestSources.inputVendorBoot(source);
        DeviceTreeChild base = DeviceTreeChild.index(input, 0);
        DeviceTreeChild overlay = DeviceTreeChild.index(input, 1);
        DeviceTreeView view = DeviceTreeView.overlay(base, List.of(overlay));
        DeviceTreeView equalView =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(input, 0), List.of(DeviceTreeChild.index(input, 1)));
        assertNotSame(view, equalView);
        assertEquals(view, equalView);
        FactQuery.DeviceTreeProperty property =
                FactQuery.deviceTreeProperty(equalView, "/sw/uefi/uefiplat", "payload");
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.vendorBoot(source)));
        try (PreparedResources owner = ready.resources()) {
            List<FdtBlob> blobs = owner.resources().stream().map(FdtBlob.class::cast).toList();
            Map<DeviceTreeChild, FdtBlob> bindings =
                    Map.of(base, blobs.get(0), overlay, blobs.get(1));
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(region, property),
                                    List.of(),
                                    Map.of(),
                                    bindings,
                                    List.of());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            () -> outcomeDetail(outcome)))
                            .report();
            assertEquals(FactState.VALUE, report.result(region).state());
            assertEquals(
                    "8192",
                    report.result(region)
                            .candidates()
                            .get(0)
                            .value()
                            .range()
                            .base()
                            .toUnsignedString());
            assertSame(property, report.result(property).attempts().get(0).query());
            assertSame(property, report.result(region).supportingFacts().get(0).query());
            FactAttempt.FromSource propertyAttempt =
                    assertInstanceOf(
                            FactAttempt.FromSource.class,
                            report.result(property).attempts().get(0));
            ViewProvenance.CompositeView provenance =
                    assertInstanceOf(
                            ViewProvenance.CompositeView.class,
                            propertyAttempt.viewProvenance().orElseThrow());
            assertEquals(2, provenance.contributions().size());
            ViewProvenance.SingleSourcePath basePath =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            provenance.contributions().get(0).inputProvenance());
            ViewProvenance.SingleSourcePath overlayPath =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            provenance.contributions().get(1).inputProvenance());
            assertSame(
                    basePath.root(),
                    overlayPath.root(),
                    "two selected children share their prepared owner root");
            assertEquals(
                    "8192",
                    report.result(region)
                            .candidates()
                            .get(0)
                            .value()
                            .range()
                            .base()
                            .toUnsignedString());
        }
    }

    /** Checks that prepared DTBO physical layout maps only the effective FDT prefix. */
    @Test
    void preparedDtboPhysicalLayoutMapsOnlyTheEffectiveFdtPrefix() throws Exception {
        String memoryMap = "[MemoryMap]\n0x3000, 0x1000, \"Kernel\", A, B, C, D, E\n";
        byte[] fdt =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                memoryMap.getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .US_ASCII)))))));
        int padding = 19;
        byte[] dtbo = java.util.Arrays.copyOf(dtboFixture(fdt), 64 + fdt.length + padding);
        ByteBuffer.wrap(dtbo)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(4, dtbo.length)
                .putInt(32, fdt.length + padding);
        ArtifactSource source = byteSource(dtbo);
        KernelInput.Dtbo input = (KernelInput.Dtbo) TestSources.inputDtbo(source);
        DeviceTreeChild child = DeviceTreeChild.index(input, 0);
        DeviceTreeView view = DeviceTreeView.base(child);
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.dtbo(source)));
        try (PreparedResources owner = ready.resources()) {
            FdtBlob blob =
                    owner.resources().stream().map(FdtBlob.class::cast).findFirst().orElseThrow();
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(region),
                                    List.of(),
                                    Map.of(),
                                    Map.of(child, blob),
                                    List.of());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            () -> outcomeDetail(outcome)))
                            .report();
            FactResult<FactValue.PhysicalRegionValue> result = report.result(region);
            assertEquals(FactState.VALUE, result.state());
            FactResult<?> property = result.supportingFacts().get(0).result();
            FactAttempt.FromSource attempt =
                    assertInstanceOf(FactAttempt.FromSource.class, property.attempts().get(0));
            ViewProvenance.SingleSourcePath path =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            attempt.viewProvenance().orElseThrow());
            assertNotSame(
                    path.root(),
                    path.source(),
                    "container-backed base views retain root and leaf attempts");
            assertEquals(SourceKind.DTBO, path.root().sourceKind());
            assertEquals(DetectedFormat.DTBO, path.root().detectedFormat());
            assertEquals(dtbo.length, path.root().sourceByteCount().toBits());
            assertEquals(SourceKind.RAW_FDT, path.source().sourceKind());
            assertEquals(DetectedFormat.FDT, path.source().detectedFormat());
            assertEquals(fdt.length, path.source().sourceByteCount().toBits());
            FactAttempt.FromSource physicalAttempt =
                    assertInstanceOf(FactAttempt.FromSource.class, result.attempts().get(0));
            ViewProvenance.SingleSourcePath physicalPath =
                    assertInstanceOf(
                            ViewProvenance.SingleSourcePath.class,
                            physicalAttempt.viewProvenance().orElseThrow());
            assertEquals(
                    SourceKind.DTBO,
                    physicalPath.root().sourceKind(),
                    "F2 provenance copies the selected F1 container root");
            assertEquals(dtbo.length, physicalPath.root().sourceByteCount().toBits());
            assertEquals(SourceKind.RAW_FDT, physicalPath.source().sourceKind());
            assertEquals(fdt.length, physicalPath.source().sourceByteCount().toBits());
            ViewProvenance.Conversion conversion = path.steps().get(0);
            assertEquals((long) fdt.length + padding, conversion.inputLength().toBits());
            assertEquals(fdt.length, conversion.outputByteCount().toBits());
            CoordinateMapping.Exact mapping =
                    assertInstanceOf(CoordinateMapping.Exact.class, conversion.mapping());
            assertEquals(fdt.length, mapping.length().toBits());
            EvidenceLocation.ViewAndLeaf line =
                    assertInstanceOf(
                            EvidenceLocation.ViewAndLeaf.class,
                            result.candidates().get(0).evidence().get(0).location());
            EvidenceLocation.ArtifactByteRange leaf =
                    assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, line.leafLocation());
            assertTrue(leaf.offset().toBits() + leaf.length().toBits() <= 64L + fdt.length);
            assertEquals(
                    64L
                            + ((EvidenceLocation.ArtifactByteRange) line.viewLocation())
                                    .offset()
                                    .toBits(),
                    leaf.offset().toBits());
        }
    }

    @Test
    void preparedTreeReadFailuresKeepTheCallerOwnerAndSourceState() throws Exception {
        for (var fault : List.of(PreparedResourcesAccess.ReadFaultKind.READ,
                PreparedResourcesAccess.ReadFaultKind.DENIED)) {
            var owner = faultyPrepared(fault, rawFdtFixture());
            var blob = (FdtBlob) owner.resources().get(0);
            var child = DeviceTreeChild.index(KernelInput.rawFdt(blob.origin().root()), 0);
            var node = FactQuery.deviceTreeNode(DeviceTreeView.base(child), "/");
            try (owner) {
                var outcome = KernelExtractors.analyzer().analyzePrepared(
                        AnalysisRequest.of(node), List.of(), Map.of(), Map.of(child, blob), List.of());
                var completed = assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
                var result = ((CombinedFactReport) completed.report()).result(node);
                assertFalse(result.usable());
                var attempt = assertInstanceOf(FactAttempt.FromSource.class, result.attempts().get(0));
                boolean denied = fault == PreparedResourcesAccess.ReadFaultKind.DENIED;
                assertEquals(denied ? SourceState.DENIED : SourceState.READ_FAILED, attempt.source().state());
                assertEquals(denied ? "input.denied" : "input.read_failed", attempt.source().reason().value());
                assertThrows(java.io.IOException.class, () -> blob.readFully(0, 1));
            }
            assertThrows(IllegalStateException.class, () -> blob.readFully(0, 1));
        }
    }

    /** Checks that prepared binding conflict is rejected before typed reads. */
    @Test
    void preparedBindingConflictIsRejectedBeforeTypedReads() throws Exception {
        byte[] bytes = rawFdtFixture();
        AtomicInteger reads = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                reads.incrementAndGet();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(source);
        DeviceTreeChild selected = DeviceTreeChild.index(input, 0);
        FactQuery.DeviceTreeNode query =
                FactQuery.deviceTreeNode(DeviceTreeView.base(selected), "/");
        PreparationOutcome.Ready firstReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(source)));
        PreparationOutcome.Ready secondReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(source)));
        try (PreparedResources first = firstReady.resources();
                PreparedResources second = secondReady.resources()) {
            FdtBlob firstBlob =
                    first.resources().stream().map(FdtBlob.class::cast).findFirst().orElseThrow();
            FdtBlob secondBlob =
                    second.resources().stream().map(FdtBlob.class::cast).findFirst().orElseThrow();
            long afterPreparation = reads.get();
            java.util.IdentityHashMap<DeviceTreeChild, FdtBlob> conflicts =
                    new java.util.IdentityHashMap<>();
            conflicts.put(selected, firstBlob);
            conflicts.put(DeviceTreeChild.index(input, 0), secondBlob);
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(query),
                                    List.of(),
                                    Map.of(),
                                    conflicts,
                                    List.of());
            ExtractionOutcome.Rejected<CombinedFactReport> rejected =
                    assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
            assertEquals(
                    "request.invalid/device_tree.binding_conflict",
                    rejected.failure().detailCode().value());
            assertEquals(afterPreparation, reads.get());
        }
    }

    /** Checks that missing prepared overlay binding skips every child read. */
    @Test
    void missingPreparedOverlayBindingSkipsEveryChildRead() throws Exception {
        byte[] baseBytes =
                fdtImage(fdtNode("", Map.of(), fdtNode("base", Map.of("model", nulText("base")))));
        byte[] overlayBytes = overlayFixture("/base", "model", "overlay");
        AtomicInteger baseReads = new AtomicInteger();
        AtomicInteger overlayReads = new AtomicInteger();
        ArtifactSource baseSource = countingSource(baseBytes, baseReads);
        ArtifactSource overlaySource = countingSource(overlayBytes, overlayReads);
        KernelInput.RawFdt baseInput = (KernelInput.RawFdt) TestSources.inputRawFdt(baseSource);
        KernelInput.RawFdt overlayInput = (KernelInput.RawFdt) TestSources.inputRawFdt(overlaySource);
        DeviceTreeChild base = DeviceTreeChild.index(baseInput, 0);
        DeviceTreeChild overlay = DeviceTreeChild.index(overlayInput, 0);
        FactQuery.DeviceTreeProperty query =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.overlay(base, List.of(overlay)), "/base", "model");
        PreparationOutcome.Ready baseReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(baseSource)));
        PreparationOutcome.Ready overlayReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.rawFdt(overlaySource)));
        try (PreparedResources baseOwner = baseReady.resources();
                PreparedResources overlayOwner = overlayReady.resources()) {
            FdtBlob baseBlob =
                    baseOwner.resources().stream()
                            .map(FdtBlob.class::cast)
                            .findFirst()
                            .orElseThrow();
            long baseBefore = baseReads.get();
            long overlayBefore = overlayReads.get();
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(query),
                                    List.of(),
                                    Map.of(),
                                    Map.of(base, baseBlob),
                                    List.of());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            outcome,
                                            () -> outcomeDetail(outcome)))
                            .report();
            assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
            assertEquals(
                    "analysis.no_input", report.result(query).attempts().get(0).reason().value());
            assertEquals(baseBefore, baseReads.get());
            assertEquals(overlayBefore, overlayReads.get());
        }
    }

    /** Checks that physical layout public analyzer matches real a301 selected ELF child. */
    @Test
    void physicalLayoutPublicAnalyzerMatchesRealA301SelectedElfChild() throws Exception {
        String configured = System.getenv("KSE_TEST_XBL_CONFIG_IMAGE");
        Assumptions.assumeTrue(configured != null && Files.isRegularFile(Path.of(configured)));
        Path image = Path.of(configured);
        byte[] imageBytes = Files.readAllBytes(image);
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(imageBytes);
        assertEquals(
                "79d535f4228e01ff76b38154bbe350da1d89fedcdf05bbe1efe66e19846d0dca",
                java.util.HexFormat.of().formatHex(digest),
                "A301SO xbl_config oracle image identity");

        KernelInput.ElfWithDeviceTrees input =
                (KernelInput.ElfWithDeviceTrees) TestSources.inputElfWithDeviceTrees(fileSource(image));
        DeviceTreeChild selected =
                DeviceTreeChild.elfOffset(input, UInt64.fromBits(0xff5c), UInt64.fromBits(0xdc65));
        DeviceTreeView view = DeviceTreeView.base(selected);
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(region, load, offset), input);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<FactValue.PhysicalRegionValue> result = report.result(region);
        assertEquals(FactState.VALUE, result.state());
        assertTrue(result.complete());
        assertEquals(1, result.candidates().size());
        assertEquals(
                "2818572288", result.candidates().get(0).value().range().base().toUnsignedString());
        assertEquals(
                "268435456", result.candidates().get(0).value().range().size().toUnsignedString());
        assertEquals(FactState.NO_CANDIDATE, report.result(load).state());
        assertTrue(report.result(load).complete());
        assertEquals(FactState.NO_CANDIDATE, report.result(offset).state());
        assertTrue(report.result(offset).complete());

        assertEquals(1, result.supportingFacts().size());
        SupportingFact<?> payloadSupport = result.supportingFacts().get(0);
        assertEquals(FactKind.DEVICE_TREE_PROPERTY, payloadSupport.query().factKind());
        assertEquals(
                selected,
                ((FactQuery.DeviceTreeProperty) payloadSupport.query()).view().baseChild());
        assertEquals(
                "/sw/uefi/uefiplat",
                ((FactQuery.DeviceTreeProperty) payloadSupport.query()).path());
        assertEquals(
                "payload", ((FactQuery.DeviceTreeProperty) payloadSupport.query()).propertyName());
        assertEquals(FactState.VALUE, payloadSupport.result().state());
        FactValue.DeviceTreePropertyValue payload =
                assertInstanceOf(
                        FactValue.DeviceTreePropertyValue.class,
                        payloadSupport.result().candidates().get(0).value());
        byte[] payloadBytes = payload.bytes();
        assertEquals(8342, payloadBytes.length);
        assertEquals(
                "2adc494b0325278c5709f63e52cb4c9e7b2cf29812f67710ee40d2e719c77d12",
                java.util.HexFormat.of()
                        .formatHex(
                                java.security.MessageDigest.getInstance("SHA-256")
                                        .digest(payloadBytes)),
                "A301SO selected property byte identity");
        String payloadText = new String(payloadBytes, java.nio.charset.StandardCharsets.US_ASCII);
        int rowStart = payloadText.indexOf("0xA8000000");
        assertEquals(2523, rowStart, payloadText.substring(2480, 2640));
        String row =
                "0xA8000000, 0x10000000, \"Kernel\",            AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN";
        assertEquals(row, payloadText.substring(rowStart, 2619));
        assertEquals(2619, payloadText.indexOf('\n', rowStart));

        CandidateEvidence evidence =
                (CandidateEvidence) result.candidates().get(0).evidence().get(0);
        EvidenceLocation.ViewAndLeaf location =
                assertInstanceOf(EvidenceLocation.ViewAndLeaf.class, evidence.location());
        EvidenceLocation.ArtifactByteRange viewLine =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.viewLocation());
        EvidenceLocation.ArtifactByteRange leafLine =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.leafLocation());
        assertEquals(0x93bbL, viewLine.offset().toBits());
        assertEquals(0x19317L, leafLine.offset().toBits());
        assertEquals(0x60, viewLine.length().toBits());
        assertEquals(viewLine.length(), leafLine.length());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, evidence.providerKind());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, evidence.source().providerAttempt().kind());
    }

    /** Checks that physical layout uses selected vendor boot child across root batches. */
    @Test
    void physicalLayoutUsesSelectedVendorBootChildAcrossRootBatches() {
        byte[] unrelatedTree = fdtImage(fdtNode("", Map.of(), fdtNode("unrelated", Map.of())));
        byte[] childZero =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        byte[] childOne =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x2000, 0x2000, \"Kernel\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        KernelInput.RawFdt firstRoot =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(unrelatedTree));
        KernelInput.VendorBoot selectedRoot =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(childZero, childOne)));
        DeviceTreeView firstView = DeviceTreeView.base(DeviceTreeChild.index(firstRoot, 0));
        DeviceTreeView selectedView = DeviceTreeView.base(DeviceTreeChild.index(selectedRoot, 1));
        FactQuery.PhysicalRegion first = FactQuery.physicalRegion(firstView, "Kernel");
        FactQuery.PhysicalRegion selected = FactQuery.physicalRegion(selectedView, "Kernel");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(first, selected),
                        List.of(firstRoot, selectedRoot),
                        List.of());

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () ->
                                                outcome instanceof ExtractionOutcome.Failed<?> f
                                                        ? f.failure().detailCode().value()
                                                        : outcome.toString()))
                        .report();
        assertEquals(FactState.NO_CANDIDATE, report.result(first).state());
        FactResult<FactValue.PhysicalRegionValue> result = report.result(selected);
        assertEquals(FactState.VALUE, result.state());
        assertEquals("8192", result.candidates().get(0).value().range().base().toUnsignedString());
        assertEquals("8192", result.candidates().get(0).value().range().size().toUnsignedString());
        assertEquals(1, result.supportingFacts().size());
        FactValue.DeviceTreePropertyValue payload =
                assertInstanceOf(
                        FactValue.DeviceTreePropertyValue.class,
                        result.supportingFacts().get(0).result().candidates().get(0).value());
        assertTrue(
                new String(payload.bytes(), java.nio.charset.StandardCharsets.US_ASCII)
                        .contains("0x2000"));
    }

    /** Checks that physical layout provider terminal is scoped to selected child. */
    @Test
    void physicalLayoutProviderTerminalIsScopedToSelectedChild() {
        byte[] malformed = rawFdtFixture();
        ByteBuffer.wrap(malformed).order(ByteOrder.BIG_ENDIAN).putInt(56, 0x12345678);
        byte[] healthy =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x3000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        KernelInput.VendorBoot input =
                (KernelInput.VendorBoot)
                        TestSources.inputVendorBoot(byteSource(vendorBootFixture(malformed, healthy)));
        DeviceTreeView badView = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        DeviceTreeView healthyView = DeviceTreeView.base(DeviceTreeChild.index(input, 1));
        FactQuery.PhysicalRegion bad = FactQuery.physicalRegion(badView, "Kernel");
        FactQuery.PhysicalRegion good = FactQuery.physicalRegion(healthyView, "Kernel");

        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(bad, good), input);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        assertEquals(FactState.FAILED, report.result(bad).state());
        FactAttempt.FromSource badAttempt =
                assertInstanceOf(
                        FactAttempt.FromSource.class, report.result(bad).attempts().get(0));
        assertEquals(
                ProviderTerminalState.FAILED, badAttempt.source().providerAttempt().terminal());
        assertEquals("fdt.token", badAttempt.source().providerAttempt().reason().value());

        FactResult<FactValue.PhysicalRegionValue> goodResult = report.result(good);
        assertEquals(FactState.VALUE, goodResult.state());
        assertTrue(goodResult.complete());
        FactAttempt.FromSource goodAttempt =
                assertInstanceOf(FactAttempt.FromSource.class, goodResult.attempts().get(0));
        assertEquals(SourceState.READY, goodAttempt.source().state());
        assertEquals(
                ProviderTerminalState.COMPLETED, goodAttempt.source().providerAttempt().terminal());
        assertEquals("none", goodAttempt.source().providerAttempt().reason().value());
        assertEquals(
                "12288", goodResult.candidates().get(0).value().range().base().toUnsignedString());
    }

    /**
     * Checks that physical layout FDT read failure terminates preparation without partial report.
     */
    @Test
    void physicalLayoutFdtReadFailureTerminatesPreparationWithoutPartialReport() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(readFailureSource());
        PreparationOutcome.Failed failed =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.rawFdt(input.source())));
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.read_failed", failed.failure().detailCode().value());
    }

    /** Checks that physical layout overlay exact bytes map lines to last writer leaf. */
    @Test
    void physicalLayoutOverlayExactBytesMapLinesToLastWriterLeaf() {
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        byte[] overlayTree =
                overlayFixture(
                        "/sw/uefi/uefiplat",
                        "payload",
                        "[MemoryMap]\n0x2000, 0x1000, \"Kernel\", A, B, C, D, E\n");
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(baseTree));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(overlayTree));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.PhysicalRegion query = FactQuery.physicalRegion(view, "Kernel");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), base, overlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<FactValue.PhysicalRegionValue> result = report.result(query);
        assertEquals(FactState.VALUE, result.state());
        assertTrue(result.complete());
        assertEquals(1, result.candidates().size());
        CandidateEvidence evidence =
                (CandidateEvidence) result.candidates().get(0).evidence().get(0);
        FactResult<?> propertyResult = result.supportingFacts().get(0).result();
        CandidateEvidence propertyEvidence =
                (CandidateEvidence) propertyResult.candidates().get(0).evidence().get(0);
        assertEquals(propertyEvidence.source().scope(), evidence.source().scope());
        assertEquals(SourceState.READY, evidence.source().state());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, evidence.source().providerAttempt().kind());
        EvidenceLocation.ViewAndLeaf propertyLocation =
                (EvidenceLocation.ViewAndLeaf) propertyEvidence.location();
        EvidenceLocation.ViewAndLeaf lineLocation =
                (EvidenceLocation.ViewAndLeaf) evidence.location();
        EvidenceLocation.ArtifactByteRange propertyView =
                (EvidenceLocation.ArtifactByteRange) propertyLocation.viewLocation();
        EvidenceLocation.ArtifactByteRange propertyLeaf =
                (EvidenceLocation.ArtifactByteRange) propertyLocation.leafLocation();
        EvidenceLocation.ArtifactByteRange lineView =
                (EvidenceLocation.ArtifactByteRange) lineLocation.viewLocation();
        EvidenceLocation.ArtifactByteRange lineLeaf =
                (EvidenceLocation.ArtifactByteRange) lineLocation.leafLocation();
        long lineStart = "[MemoryMap]\n".length();
        long lineLength = "0x2000, 0x1000, \"Kernel\", A, B, C, D, E".length();
        assertEquals(propertyView.offset().toBits() + lineStart, lineView.offset().toBits());
        assertEquals(propertyLeaf.offset().toBits() + lineStart, lineLeaf.offset().toBits());
        assertEquals(lineLength, lineView.length().toBits());
        assertEquals(lineView.length(), lineLeaf.length());
        assertSame(report.result(query).supportingFacts().get(0).result().state(), FactState.VALUE);
        assertTrue(
                report.result(query).supportingFacts().get(0).result().attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .allMatch(
                                item ->
                                        item.viewProvenance().orElseThrow()
                                                instanceof ViewProvenance.CompositeView));
    }

    /** Checks that physical layout overlay transformed payload has no invented line candidate. */
    @Test
    void physicalLayoutOverlayTransformedPayloadHasNoInventedLineCandidate() {
        byte[] memoryMap =
                "[MemoryMap]\n0x2000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] payload =
                ByteBuffer.allocate(4 + memoryMap.length).put(beCell(1)).put(memoryMap).array();
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of("phandle", beCell(5)))))));
        byte[] overlayTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of("target-path", nulText("/sw/uefi/uefiplat")),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of("payload", payload),
                                                fdtNode(
                                                        "reference",
                                                        Map.of("phandle", beCell(1))))),
                                fdtNode(
                                        "__local_fixups__",
                                        Map.of(),
                                        fdtNode(
                                                "fragment@0",
                                                Map.of(),
                                                fdtNode(
                                                        "__overlay__",
                                                        Map.of("payload", beCell(0)))))));
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(baseTree));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(overlayTree));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.PhysicalRegion query = FactQuery.physicalRegion(view, "Kernel");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), base, overlay);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<FactValue.PhysicalRegionValue> result = report.result(query);
        assertEquals(FactState.UNSUPPORTED, result.state());
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        FactAttempt.FromSource attempt = (FactAttempt.FromSource) result.attempts().get(0);
        assertEquals(
                "physical_layout.transformed_property_no_exact_line", attempt.reason().value());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, attempt.source().providerAttempt().kind());
        assertEquals(
                ProviderTerminalState.COMPLETED, attempt.source().providerAttempt().terminal());
        assertEquals("none", attempt.source().providerAttempt().reason().value());
        assertEquals(SourceState.READY, attempt.source().state());
        assertInstanceOf(
                ViewProvenance.CompositeView.class, attempt.viewProvenance().orElseThrow());
        FactValue.DeviceTreePropertyValue finalPayload =
                (FactValue.DeviceTreePropertyValue)
                        result.supportingFacts().get(0).result().candidates().get(0).value();
        assertEquals(6, ByteBuffer.wrap(finalPayload.bytes()).getInt());

        // The same property in sibling views has different provenance and availability.
        var exactInput = TestSources.inputRawFdt(byteSource(overlayFixture(
                "/sw/uefi/uefiplat", "payload", new String(memoryMap, java.nio.charset.StandardCharsets.US_ASCII))));
        var exactView = DeviceTreeView.overlay(DeviceTreeChild.index(base, 0),
                List.of(DeviceTreeChild.index(exactInput, 0)));
        var exact = FactQuery.physicalRegion(exactView, "Kernel");
        var missing = FactQuery.physicalRegion(DeviceTreeView.base(DeviceTreeChild.index(base, 0)), "Kernel");
        var together = PreparedAnalyzerTestSupport.analyze(
                AnalysisRequest.of(exact, query, missing), base, overlay, exactInput);
        var mixed = assertInstanceOf(CombinedFactReport.class,
                assertInstanceOf(ExtractionOutcome.Completed.class, together).report());
        assertEquals(FactState.VALUE, mixed.result(exact).state());
        assertEquals(FactState.NO_CANDIDATE, mixed.result(missing).state());
        assertEquals(FactState.UNSUPPORTED, mixed.result(query).state());
        assertEquals("physical_layout.transformed_property_no_exact_line",
                mixed.result(query).attempts().get(0).reason().value());
    }

    private static byte[] kernelRegionTree() {
        return fdtImage(fdtNode("", Map.of(), fdtNode("sw", Map.of(),
                fdtNode("uefi", Map.of(), fdtNode("uefiplat", Map.of("payload",
                        "[MemoryMap]\n0x2000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                                .getBytes(java.nio.charset.StandardCharsets.US_ASCII)))))));
    }

    @Test
    void derivedBindingsReplaceOnlyTheirOwnPhase() throws Exception {
        var input = TestSources.inputRawFdt(byteSource(kernelRegionTree()));
        var child = DeviceTreeChild.index(input, 0);
        var view = DeviceTreeView.base(child);
        var property = FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload");
        var region = FactQuery.physicalRegion(view, "Kernel");
        var code = FactQuery.codePredicate("unconfigured");
        var request = AnalysisRequest.of(property, region, code);
        var defaults = KernelExtractors.preparedBindings();
        try (var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                PreparedAnalyzerTestSupport.prepare(input)).resources()) {
            var blob = assertInstanceOf(FdtBlob.class, owner.resources().get(0));
            for (var replaced : List.of(ProviderKind.DEVICE_TREE, ProviderKind.PHYSICAL_LAYOUT,
                    ProviderKind.ARM64_DISASSEMBLY)) {
                var calls = new AtomicInteger();
                AnalysisBindings.TreeRead tree = (planned, selected, borrow, checkpoint, properties, loader) -> {
                    calls.incrementAndGet();
                    assertSame(blob, selected.get(child));
                    assertNotNull(borrow);
                    assertTrue(properties.isEmpty());
                    return List.of();
                };
                AnalysisBindings.PhysicalRead physical = (planned, properties, checkpoint, loader) -> {
                    calls.incrementAndGet();
                    assertEquals(1, properties.size());
                    assertSame(property, properties.get(0).query());
                    assertTrue(properties.get(0).exactSourceBytes());
                    assertEquals(FactState.VALUE, properties.get(0).result().state());
                    return List.of();
                };
                AnalysisBindings.CodeRead rules = (demands, resources, dependencies, borrow) -> {
                    calls.incrementAndGet();
                    assertEquals(1, demands.size());
                    assertSame(code, demands.get(0).query());
                    assertEquals(FactState.VALUE, dependencies.result(region).state());
                    return List.of();
                };
                var bindings = new AnalysisBindings(defaults.operations(), defaults.staticData(),
                        defaults.staticRead(),
                        replaced == ProviderKind.DEVICE_TREE ? tree : defaults.treeRead(),
                        replaced == ProviderKind.PHYSICAL_LAYOUT ? physical : defaults.physicalRead(),
                        replaced == ProviderKind.ARM64_DISASSEMBLY ? rules : defaults.codeRead());
                var analyzer = new KernelAnalyzer(new CodeRuleSet(List.of()), bindings);
                var outcome = analyzer.analyzePrepared(request, List.of(), Map.of(),
                        Map.of(child, blob), List.of());
                var report = assertInstanceOf(CombinedFactReport.class,
                        assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report());
                assertEquals(1, calls.get());
                var kinds = report.attempts().stream().map(ProviderAttempt::kind).toList();
                // Without a tree observation the physical phase runs but has nothing to emit.
                if (replaced == ProviderKind.DEVICE_TREE)
                    assertEquals(List.of(ProviderKind.ARM64_DISASSEMBLY), kinds);
                else if (replaced == ProviderKind.PHYSICAL_LAYOUT)
                    assertEquals(List.of(ProviderKind.DEVICE_TREE, ProviderKind.ARM64_DISASSEMBLY), kinds);
                else assertEquals(List.of(ProviderKind.DEVICE_TREE, ProviderKind.PHYSICAL_LAYOUT), kinds);
            }
        }
    }

    @Test
    void externalPayloadCannotSupplyAnUnboundPhysicalView() throws Exception {
        byte[] tree = kernelRegionTree();
        var externalInput = TestSources.inputRawFdt(byteSource(tree));
        var externalView = DeviceTreeView.base(DeviceTreeChild.index(externalInput, 0));
        var property = FactQuery.deviceTreeProperty(externalView, "/sw/uefi/uefiplat", "payload");
        var previous = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(property), externalInput);
        var prior = assertInstanceOf(CombinedFactReport.class,
                assertInstanceOf(ExtractionOutcome.Completed.class, previous).report());
        var external = new KernelEvidenceProvider<String>() {
            @Override public ProviderKind kind() { return ProviderKind.DEVICE_TREE; }
            @Override public boolean supports(FactQuery<?> q, String input) { return q == property; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Completed<>(new ProviderFactReport(
                        request, prior.producer(), kind(), List.of(new FactEntry<>(property, prior.result(property))),
                        prior.sources(), prior.attempts().get(0)));
            }
        };

        var localInput = TestSources.inputRawFdt(byteSource(tree));
        var localChild = DeviceTreeChild.index(localInput, 0);
        var local = FactQuery.physicalRegion(DeviceTreeView.base(localChild), "Kernel");
        var unbound = FactQuery.physicalRegion(externalView, "Kernel");
        try (var owner = assertInstanceOf(PreparationOutcome.Ready.class,
                PreparedAnalyzerTestSupport.prepare(localInput)).resources()) {
            var blob = assertInstanceOf(FdtBlob.class, owner.resources().get(0));
            var outcome = KernelExtractors.analyzer().analyzePrepared(
                    AnalysisRequest.of(property, unbound, local), List.of(), Map.of(),
                    Map.of(localChild, blob), List.of(new ProviderCall<>(external, "external")));
            var report = assertInstanceOf(CombinedFactReport.class,
                    assertInstanceOf(ExtractionOutcome.Completed.class, outcome).report());
            assertEquals(FactState.VALUE, report.result(property).state());
            assertEquals(FactState.VALUE, report.result(local).state());
            assertTrue(report.result(unbound).candidates().isEmpty());
            assertEquals(1, report.attempts().stream()
                    .filter(it -> it.kind() == ProviderKind.PHYSICAL_LAYOUT).count());
        }
    }

    /**
     * Checks that physical layout overlay failure attempt keeps failing contribution as its leaf.
     */
    @Test
    void physicalLayoutOverlayFailureAttemptKeepsFailingContributionAsItsLeaf() {
        String memoryMap = "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n";
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                memoryMap.getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .US_ASCII)))))));
        byte[] firstOverlay = overlayFixture("/sw/uefi/uefiplat", "unused", "first");
        byte[] failingOverlay = overlayFixture("/missing", "unused", "later");
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(baseTree));
        KernelInput.RawFdt first =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(firstOverlay));
        KernelInput.RawFdt failing =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(failingOverlay));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0),
                        List.of(
                                DeviceTreeChild.index(first, 0),
                                DeviceTreeChild.index(failing, 0)));
        FactQuery.PhysicalRegion query = FactQuery.physicalRegion(view, "Kernel");

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(query), base, first, failing);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<FactValue.PhysicalRegionValue> result = report.result(query);
        assertEquals(FactState.FAILED, result.state());
        assertFalse(result.complete());
        assertTrue(result.candidates().isEmpty());
        FactAttempt.FromSource attempt = (FactAttempt.FromSource) result.attempts().get(0);
        assertEquals("device_tree.overlay.target_path_missing", attempt.reason().value());
        assertEquals(ProviderKind.PHYSICAL_LAYOUT, attempt.source().providerAttempt().kind());
        assertEquals(ProviderTerminalState.FAILED, attempt.source().providerAttempt().terminal());
        assertEquals(
                "device_tree.overlay.target_path_missing",
                attempt.source().providerAttempt().reason().value());
        assertEquals(SourceState.READY, attempt.source().state());
        assertEquals(failingOverlay.length, attempt.source().sourceByteCount().toBits());
        ViewProvenance.CompositeView provenance =
                (ViewProvenance.CompositeView) attempt.viewProvenance().orElseThrow();
        assertEquals(attempt.source(), provenance.contributions().get(2).source().orElseThrow());
        assertInstanceOf(ViewTerminal.Failed.class, provenance.terminal());
    }

    /** Checks that physical layout unsupported f1 view carries device tree provider terminal. */
    @Test
    void physicalLayoutUnsupportedF1ViewCarriesDeviceTreeProviderTerminal() {
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of("phandle", beCell(1)),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x1000, 0x1000, \\\"Kernel\\\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        byte[] unsupportedOverlay =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "fragment@0",
                                        Map.of(
                                                "target-path",
                                                nulText("/sw/uefi/uefiplat"),
                                                "target",
                                                beCell(1)),
                                        fdtNode(
                                                "__overlay__",
                                                Map.of("unused", nulText("value"))))));
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(baseTree));
        KernelInput.RawFdt overlay =
                (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(unsupportedOverlay));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.PhysicalRegion query = FactQuery.physicalRegion(view, "Kernel");

        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), base, overlay);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<?> result = report.result(query);
        assertEquals(FactState.UNSUPPORTED, result.state());
        FactAttempt.FromSource attempt = (FactAttempt.FromSource) result.attempts().get(0);
        assertEquals("device_tree.overlay.dual_target_selector", attempt.reason().value());
        assertEquals(ProviderTerminalState.FAILED, attempt.source().providerAttempt().terminal());
        assertEquals(
                "device_tree.overlay.dual_target_selector",
                attempt.source().providerAttempt().reason().value());
    }

    /** Checks that physical layout parser failure fails its provider attempt. */
    @Test
    void physicalLayoutParserFailureFailsItsProviderAttempt() {
        byte[] tree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\nnot a memory map row\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(byteSource(tree));
        FactQuery.PhysicalRegion query =
                FactQuery.physicalRegion(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)), "Kernel");

        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), input);

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () -> outcome.toString()))
                        .report();
        FactResult<?> result = report.result(query);
        assertEquals(FactState.INVALID, result.state());
        FactAttempt.FromSource attempt = (FactAttempt.FromSource) result.attempts().get(0);
        assertEquals("physical_layout.memory_map_line", attempt.reason().value());
        assertEquals(ProviderTerminalState.FAILED, attempt.source().providerAttempt().terminal());
        assertEquals(
                "physical_layout.memory_map_line",
                attempt.source().providerAttempt().reason().value());
    }

    /**
     * Checks that physical layout overlay cancellation closes opened roots and publishes no report.
     */
    @Test
    void physicalLayoutOverlayCancellationClosesOpenedRootsAndPublishesNoReport() {
        byte[] baseTree =
                fdtImage(
                        fdtNode(
                                "",
                                Map.of(),
                                fdtNode(
                                        "sw",
                                        Map.of(),
                                        fdtNode(
                                                "uefi",
                                                Map.of(),
                                                fdtNode(
                                                        "uefiplat",
                                                        Map.of(
                                                                "payload",
                                                                "[MemoryMap]\n0x1000, 0x1000, \"Kernel\", A, B, C, D, E\n"
                                                                        .getBytes(
                                                                                java.nio.charset
                                                                                        .StandardCharsets
                                                                                        .US_ASCII)))))));
        byte[] overlayTree = overlayFixture("/sw/uefi/uefiplat", "unused", "ok");
        AtomicInteger[] closes = {new AtomicInteger(), new AtomicInteger()};
        ArtifactSource baseSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return baseTree.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                Thread.currentThread().interrupt();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(baseTree, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes[0].incrementAndGet();
                            }
                        };
        ArtifactSource overlaySource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return overlayTree.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(
                                                        overlayTree,
                                                        Math.toIntExact(offset),
                                                        length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes[1].incrementAndGet();
                            }
                        };
        KernelInput.RawFdt base = (KernelInput.RawFdt) TestSources.inputRawFdt(baseSource);
        KernelInput.RawFdt overlay = (KernelInput.RawFdt) TestSources.inputRawFdt(overlaySource);
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0), List.of(DeviceTreeChild.index(overlay, 0)));
        FactQuery.PhysicalRegion query = FactQuery.physicalRegion(view, "Kernel");

        ExtractionOutcome<CombinedFactReport> outcome;
        try {
            outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), base, overlay);
        } finally {
            Thread.interrupted();
        }

        assertInstanceOf(ExtractionOutcome.Cancelled.class, outcome);
        assertEquals(1, closes[0].get());
        assertEquals(0, closes[1].get());
    }

    /** Checks that raw FDT read failure terminates preparation without partial report. */
    @Test
    void rawFdtReadFailureTerminatesPreparationWithoutPartialReport() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(readFailureSource());
        PreparationOutcome.Failed failed =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(TestSources.rawFdt(input.source())));
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.read_failed", failed.failure().detailCode().value());
    }

    /** Checks that oversized selected raw FDT property maps to resource output capacity. */
    @Test
    void oversizedSelectedRawFdtPropertyMapsToResourceOutputCapacity() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(oversizedFdtSource());
        FactQuery.DeviceTreeProperty query =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(DeviceTreeChild.index(input, 0)), "/", "large");
        var outcome = PreparedAnalyzerTestSupport.analyze(AnalysisRequest.of(query), input);
        ExtractionOutcome.Failed<CombinedFactReport> failed =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.output_capacity", failed.failure().detailCode().value());
    }

    /** Checks that same kernel input source uses one lease on caller thread. */
    @Test
    void sameKernelInputSourceUsesOneLeaseOnCallerThread() {
        FactQuery.TypeSize query =
                FactQuery.typeSize(
                        "task_struct", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        AtomicReference<Thread> openThread = new AtomicReference<>();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    openThread.set(Thread.currentThread());
                    byte[] bytes = new byte[16];
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size declared by this test artifact source. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads the requested bounded range from this test artifact source. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test artifact source and applies its configured cleanup
                         * behavior.
                         */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };
        KernelSource selected = TestSources.rawBtf(source, BtfTarget.AARCH64_LE);
        Thread caller = Thread.currentThread();
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        TestSources.inputRawBtf(selected, BtfTarget.AARCH64_LE),
                        TestSources.inputRawBtf(selected, BtfTarget.AARCH64_LE));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        assertSame(caller, openThread.get());
        assertEquals(
                0,
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome)
                        .report()
                        .attempts()
                        .size());
    }

    /** Checks that analyzer plans hidden object dependencies and returns caller only request. */
    @Test
    void analyzerPlansHiddenObjectDependenciesAndReturnsCallerOnlyRequest() {
        var object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(object);
        byte[] invalidBoot = new byte[16];
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size declared by this test artifact source. */
                        @Override
                        public long size() {
                            return invalidBoot.length;
                        }

                        /** Reads the requested bounded range from this test artifact source. */
                        @Override
                        public ByteBuffer readFully(long offset, int length) {
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(invalidBoot, Math.toIntExact(offset), length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test artifact source and applies its configured cleanup
                         * behavior.
                         */
                        @Override
                        public void close() {
                            closes.incrementAndGet();
                        }
                    };
                };

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        TestSources.inputAndroidBoot(source, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () ->
                                                outcome instanceof ExtractionOutcome.Failed<?> f
                                                        ? f.stage()
                                                                + ":"
                                                                + f.failure().code().value()
                                                                + ":"
                                                                + f.failure().detailCode().value()
                                                        : outcome.toString()))
                        .report();
        assertEquals(request, report.request());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        var supporting = report.result(object).supportingFacts();
        assertEquals(
                List.of(layoutQuery(object), symbolQuery(object)),
                supporting.stream().map(SupportingFact::query).toList());
        assertFalse(request.queries().contains(layoutQuery(object)));
        assertFalse(request.queries().contains(symbolQuery(object)));
        assertTrue(supporting.stream().allMatch(item -> item.result() != null));
        assertEquals(
                List.of(FactKind.STRUCT_LAYOUT, FactKind.SYMBOL_LOOKUP),
                supporting.stream().map(item -> item.query().factKind()).toList());
    }

    /**
     * Checks that external provider is filtered once for hidden dependencies before object
     * projection.
     */
    @Test
    void externalProviderIsFilteredOnceForHiddenDependenciesBeforeObjectProjection() {
        var object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        var layout = layoutQuery(object);
        var symbol = symbolQuery(object);
        AnalysisRequest callerRequest = AnalysisRequest.of(object);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<AnalysisRequest> seen = new AtomicReference<>();
        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return query.equals(layout) || query.equals(symbol);
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        calls.incrementAndGet();
                        seen.set(request);
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("source.unavailable"),
                                        new StableCode("source.test")));
                    }
                };
        ArtifactSource invalidBoot =
                () ->
                        new ArtifactSource.ReadLease() {
                            private final byte[] bytes = new byte[16];

                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };

        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        callerRequest,
                        List.of(
                                TestSources.inputAndroidBoot(
                                        invalidBoot, BtfTarget.AARCH64_LE, UInt64.fromBits(0))),
                        List.of(new ProviderCall<>(provider, "external")));

        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(
                                        ExtractionOutcome.Completed.class,
                                        outcome,
                                        () ->
                                                outcome instanceof ExtractionOutcome.Failed<?> f
                                                        ? f.stage()
                                                                + ":"
                                                                + f.failure().code().value()
                                                                + ":"
                                                                + f.failure().detailCode().value()
                                                        : outcome.toString()))
                        .report();
        assertEquals(1, calls.get());
        assertEquals(List.of(layout, symbol), seen.get().queries());
        assertEquals(callerRequest, report.request());
        assertTrue(
                report.attempts().stream()
                        .anyMatch(
                                a ->
                                        a.kind() == ProviderKind.BTF
                                                && a.terminal() == ProviderTerminalState.FAILED));
        assertEquals(
                List.of(layout, symbol),
                report.result(object).supportingFacts().stream()
                        .map(SupportingFact::query)
                        .toList());
    }

    /**
     * Checks that analyzer accepts closed hidden dependency with distinct provenance root and leaf.
     */
    @Test
    void analyzerAcceptsClosedHiddenDependencyWithDistinctProvenanceRootAndLeaf() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.SymbolLookup hidden =
                FactQuery.symbol(query.scope(), "init_task", AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractorBuildIdentity producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var topAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var topSource =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        topAttempt);
        var leafAttempt =
                new ProviderAttempt(
                        ProviderKind.SYMBOL,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var leafSource =
                new SourceAttempt(
                        hidden.scope(),
                        SourceKind.ELF_VMLINUX,
                        DetectedFormat.ELF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        leafAttempt);
        var rootAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var rootSource =
                new SourceAttempt(
                        hidden.scope(),
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(128),
                        rootAttempt);
        assertNotSame(rootSource, leafSource);
        var location =
                new EvidenceLocation.ViewAndLeaf(
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(24), UInt64.fromBits(8)),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(40), UInt64.fromBits(8)),
                        new ViewProvenance.SingleSourcePath(
                                rootSource, leafSource, List.of(), ViewTerminal.completed()),
                        leafSource);
        var hiddenMethod = EvidenceMethod.forQuery(ProviderKind.SYMBOL, hidden);
        var hiddenEvidence =
                new CandidateEvidence(
                        FactKind.SYMBOL_LOOKUP, hiddenMethod, leafSource, location, List.of());
        var hiddenValue =
                new FactValue.AddressValue(UInt64.fromBits(0x1000), AddressSpace.STATIC_VIRTUAL);
        var hiddenCandidate =
                new ValueCandidate<>(
                        hiddenValue,
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(hiddenEvidence));
        FactResult<FactValue.AddressValue> hiddenResult =
                new FactResult<>(
                        FactState.VALUE, true, List.of(hiddenCandidate), List.of(), List.of());
        var dependencyLink = new DependencyLink(hidden, hiddenCandidate);
        var hiddenSupport =
                new SupportObservation(
                        hidden,
                        hiddenValue,
                        hiddenMethod,
                        location,
                        leafSource,
                        List.of(),
                        java.util.Optional.of(dependencyLink));
        var topEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        topSource,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(8), UInt64.fromBits(4)),
                        List.of(hiddenSupport));
        var topValue = new FactValue.OffsetValue(UInt64.fromBits(16), OffsetBase.TYPE_SIZE);
        var topCandidate =
                new ValueCandidate<>(
                        topValue, VerificationLevel.SINGLE_SOURCE, true, List.of(topEvidence));
        var topResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(topCandidate),
                        List.of(),
                        List.of(),
                        List.of(new SupportingFact<>(hidden, hiddenResult)));
        var providerReport =
                new ProviderFactReport(
                        request,
                        producer,
                        ProviderKind.BTF,
                        List.of(new FactEntry<>(query, topResult)),
                        List.of(topSource),
                        topAttempt);
        assertTrue(providerReport.sources().stream().anyMatch(source -> source == rootSource));

        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> candidate, String input) {
                        return query.equals(candidate);
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest ignored, String input) {
                        return new ExtractionOutcome.Completed<>(providerReport);
                    }
                };
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request, List.of(), List.of(new ProviderCall<>(provider, "closed")));
        CombinedFactReport analyzed =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertEquals(request, analyzed.request());
        assertTrue(analyzed.sources().stream().anyMatch(source -> source == rootSource));
        var analyzedSupport =
                analyzed.result(query).candidates().get(0).evidence().get(0).supports().get(0);
        var analyzedView = (EvidenceLocation.ViewAndLeaf) analyzedSupport.location();
        assertSame(
                rootSource, ((ViewProvenance.SingleSourcePath) analyzedView.provenance()).root());
        assertSame(leafSource, analyzedView.source());
    }

    /** Checks that provider report rejects unreachable cross source support reference. */
    @Test
    void providerReportRejectsUnreachableCrossSourceSupportReference() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize orphanQuery = FactQuery.typeSize("bar", policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        var producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var attempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var source =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        attempt);
        var unrelatedProvider =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var unrelatedSource =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        unrelatedProvider);
        var support =
                new SupportObservation(
                        orphanQuery,
                        new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                        EvidenceMethod.forQuery(ProviderKind.BTF, orphanQuery),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(8), UInt64.fromBits(4)),
                        unrelatedSource,
                        List.of());
        var evidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        source,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(16), UInt64.fromBits(4)),
                        List.of(support));
        var candidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(evidence));
        var result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new ProviderFactReport(
                                request,
                                producer,
                                ProviderKind.BTF,
                                List.of(new FactEntry<>(query, result)),
                                List.of(source),
                                attempt));
    }

    /**
     * Checks that observation batch rejects orphan support sources and unclosed dependency
     * provenance.
     */
    @Test
    void observationBatchRejectsOrphanSupportSourcesAndUnclosedDependencyProvenance() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize query = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize hidden = FactQuery.typeSize("bar", policy);
        AnalysisRequest request = AnalysisRequest.of(query);
        var producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var localAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var localSource =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        localAttempt);
        var orphanAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var orphanSource =
                new SourceAttempt(
                        hidden.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        orphanAttempt);
        var hiddenMethod = EvidenceMethod.forQuery(ProviderKind.BTF, hidden);
        var orphanSupport =
                new SupportObservation(
                        hidden,
                        new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                        hiddenMethod,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(8), UInt64.fromBits(4)),
                        orphanSource,
                        List.of());
        var localEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        localSource,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(16), UInt64.fromBits(4)),
                        List.of(orphanSupport));
        var candidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(localEvidence));
        var result =
                new FactResult<>(FactState.VALUE, true, List.of(candidate), List.of(), List.of());
        List<FactEntry<?>> entries = List.of(new FactEntry<>(query, result));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ObservationBatch(
                                request,
                                producer,
                                ProviderKind.BTF,
                                entries,
                                List.of(localAttempt),
                                List.of(localSource)));

        var orphanRootAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var orphanRoot =
                new SourceAttempt(
                        query.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        orphanRootAttempt);
        var orphanRootProvenance =
                new ViewProvenance.SingleSourcePath(
                        orphanRoot, localSource, List.of(), ViewTerminal.completed());
        var orphanRootLocation =
                new EvidenceLocation.ViewAndLeaf(
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(48), UInt64.fromBits(4)),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(16), UInt64.fromBits(4)),
                        orphanRootProvenance,
                        localSource);
        var orphanRootEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        localSource,
                        orphanRootLocation,
                        List.of());
        var orphanRootCandidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(orphanRootEvidence));
        var orphanRootResult =
                new FactResult<>(
                        FactState.VALUE, true, List.of(orphanRootCandidate), List.of(), List.of());
        IllegalArgumentException orphanRootFailure =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                new ObservationBatch(
                                        request,
                                        producer,
                                        ProviderKind.BTF,
                                        List.of(new FactEntry<>(query, orphanRootResult)),
                                        List.of(localAttempt),
                                        List.of(localSource)));
        assertEquals("orphan view provenance source", orphanRootFailure.getMessage());

        var linkedAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var linkedSource =
                new SourceAttempt(
                        hidden.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        linkedAttempt);
        var linkedOrphanRootAttempt =
                new ProviderAttempt(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("fixture.provider_completed"),
                        producer,
                        List.of());
        var linkedOrphanRoot =
                new SourceAttempt(
                        hidden.scope(),
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        new StableCode("fixture.source_ready"),
                        UInt64.fromBits(64),
                        linkedOrphanRootAttempt);
        var linkedOrphanProvenance =
                new ViewProvenance.SingleSourcePath(
                        linkedOrphanRoot, linkedSource, List.of(), ViewTerminal.completed());
        var linkedOrphanLocation =
                new EvidenceLocation.ViewAndLeaf(
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(24), UInt64.fromBits(4)),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(20), UInt64.fromBits(4)),
                        linkedOrphanProvenance,
                        linkedSource);
        var linkedEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        hiddenMethod,
                        linkedSource,
                        linkedOrphanLocation,
                        List.of());
        var linkedCandidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(4), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(linkedEvidence));
        var link = new DependencyLink(hidden, linkedCandidate);
        var linkedSupport =
                new SupportObservation(
                        hidden,
                        linkedCandidate.value(),
                        hiddenMethod,
                        linkedEvidence.location(),
                        linkedSource,
                        linkedEvidence.supports(),
                        java.util.Optional.of(link));
        var linkedLocalEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        EvidenceMethod.forQuery(ProviderKind.BTF, query),
                        localSource,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(40), UInt64.fromBits(4)),
                        List.of(linkedSupport));
        var linkedLocalCandidate =
                new ValueCandidate<>(
                        new FactValue.OffsetValue(UInt64.fromBits(12), OffsetBase.TYPE_SIZE),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(linkedLocalEvidence));
        var authorizedHiddenEvidence =
                new CandidateEvidence(
                        FactKind.TYPE_SIZE,
                        hiddenMethod,
                        linkedSource,
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(24), UInt64.fromBits(4)),
                        List.of());
        var authorizedHiddenCandidate =
                new ValueCandidate<>(
                        linkedCandidate.value(),
                        VerificationLevel.SINGLE_SOURCE,
                        true,
                        List.of(authorizedHiddenEvidence));
        FactResult<FactValue.OffsetValue> linkedFactResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(authorizedHiddenCandidate),
                        List.of(),
                        List.of());
        var linkedResult =
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(linkedLocalCandidate),
                        List.of(),
                        List.of(),
                        List.of(new SupportingFact<>(hidden, linkedFactResult)));
        IllegalArgumentException linkedFailure =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                new ObservationBatch(
                                        request,
                                        producer,
                                        ProviderKind.BTF,
                                        List.of(new FactEntry<>(query, linkedResult)),
                                        List.of(localAttempt),
                                        List.of(localSource)));
        assertEquals("orphan view provenance source", linkedFailure.getMessage());
    }

    /**
     * Checks that observation batch rejects equal but non request entry and unclosed attempt
     * identity.
     */
    @Test
    void observationBatchRejectsEqualButNonRequestEntryAndUnclosedAttemptIdentity() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize requested = FactQuery.typeSize("foo", policy);
        FactQuery.TypeSize equalButDistinct = FactQuery.typeSize("foo", policy);
        assertNotSame(requested, equalButDistinct);
        AnalysisRequest request = AnalysisRequest.of(requested);
        var producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        FactResult<FactValue> result =
                new FactResult<>(FactState.NO_CANDIDATE, false, List.of(), List.of(), List.of());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ObservationBatch(
                                request,
                                producer,
                                ProviderKind.BTF,
                                List.of(new FactEntry(equalButDistinct, result)),
                                List.of(),
                                List.of()));
    }

    /**
     * Checks that the analyzer recomputes verification from merged candidate evidence using the
     * public merge semantics.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("verificationCases")
    void analyzerRecomputesVerificationFromMergedCandidateEvidenceLikePublicMerge(
            String name,
            VerificationPolicy policy,
            List<EvidenceMethod> methods,
            VerificationLevel level,
            boolean satisfied) {
        var query = FactQuery.typeSize("foo", policy);
        var producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        var pooled = typeSizeReport(producer, query, methods, level, satisfied);
        var evidence = pooled.result(query).candidates().get(0).evidence();
        assertEquals(satisfied, ProviderProjection.policySatisfied(query, evidence));
        assertEquals(
                "entries",
                assertThrows(
                                ModelConstructionException.class,
                                () -> typeSizeReport(producer, query, methods, level, !satisfied))
                        .fieldName());
        var wrongLevel =
                level == VerificationLevel.SINGLE_SOURCE
                        ? VerificationLevel.SAME_METHOD
                        : VerificationLevel.SINGLE_SOURCE;
        assertEquals(
                "entries",
                assertThrows(
                                ModelConstructionException.class,
                                () ->
                                        typeSizeReport(
                                                producer, query, methods, wrongLevel, satisfied))
                        .fieldName());

        // Each separate report carries one source and one recipe, regardless of the pooled result.
        boolean singleSatisfied =
                policy.equals(new VerificationPolicy.RequireIndependentFamilies(1));
        var reports =
                methods.stream()
                        .map(
                                method ->
                                        typeSizeReport(
                                                producer,
                                                query,
                                                List.of(method),
                                                VerificationLevel.SINGLE_SOURCE,
                                                singleSatisfied))
                        .toList();
        var calls = reports.stream().map(report -> providerCall(query, report)).toList();
        var request = pooled.request();
        var merged = KernelExtractors.merge(request, reports);
        var analyzed = KernelExtractors.analyzer().analyzePrepared(request, List.of(), calls);
        for (var outcome : List.of(merged, analyzed)) {
            String path = outcome == merged ? "merge" : "analyzePrepared";
            if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
                throw new AssertionError(path + " " + outcomeDetail(outcome));
            var result = completed.report().result(query);
            assertEquals(FactState.VALUE, result.state(), path);
            assertTrue(result.complete(), path);
            assertEquals(satisfied, result.usable(), path);
            assertEquals(1, result.candidates().size(), path);
            var candidate = result.candidates().get(0);
            assertEquals(pooled.result(query).candidates().get(0).value(), candidate.value(), path);
            assertEquals(level, candidate.evidenceLevel(), path);
            assertEquals(satisfied, candidate.policySatisfied(), path);
            assertEquals(reports.size(), candidate.evidence().size(), path);
            for (var report : reports) {
                var original = report.result(query).candidates().get(0).evidence().get(0);
                assertTrue(
                        candidate.evidence().stream()
                                .anyMatch(
                                        item ->
                                                item.source() == original.source()
                                                        && item.method().equals(original.method())),
                        path);
            }
        }
    }

    /** Checks that recipe policy rejects minimum below two. */
    @Test
    void recipePolicyRejectsMinimumBelowTwo() {
        for (int minimum : List.of(0, 1))
            assertThrows(
                    ModelConstructionException.class,
                    () ->
                            new VerificationPolicy.AllowIndependentRecipes(
                                    EvidenceFamily.TYPE_INFO, minimum));
    }

    /** Checks that empty evidence cannot produce avalue candidate. */
    @Test
    void emptyEvidenceCannotProduceAValueCandidate() {
        var query = FactQuery.typeSize("foo");
        assertFalse(ProviderProjection.policySatisfied(query, List.of()));
        var value = new FactValue.OffsetValue(UInt64.fromBits(8), OffsetBase.TYPE_SIZE);
        assertEquals(
                "evidence",
                assertThrows(
                                ModelConstructionException.class,
                                () ->
                                        new ValueCandidate<>(
                                                value,
                                                VerificationLevel.SINGLE_SOURCE,
                                                false,
                                                List.of()))
                        .fieldName());
    }

    /** Checks that synthetic layout conflict makes object conflict without opening an image. */
    @Test
    void syntheticLayoutConflictMakesObjectConflictWithoutOpeningAnImage() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        var layout = layoutQuery(object);
        var producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        KernelEvidenceProvider<String> first =
                layoutProvider(layout, producer, UInt64.fromBits(64));
        KernelEvidenceProvider<String> second =
                layoutProvider(layout, producer, UInt64.fromBits(72));
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        AnalysisRequest.of(object),
                        List.of(),
                        List.of(
                                new ProviderCall<>(first, "first"),
                                new ProviderCall<>(second, "second")));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertEquals(FactState.CONFLICT, report.result(object).state());
        assertEquals(
                FactState.CONFLICT,
                report.result(object).supportingFacts().stream()
                        .filter(support -> support.query().equals(layout))
                        .findFirst()
                        .orElseThrow()
                        .result()
                        .state());
        assertFalse(report.result(object).complete());
        assertTrue(
                report.result(object).supportingFacts().stream()
                        .anyMatch(support -> support.query().equals(layout)));
    }

    /** Checks that preparation source contracts and empty image are explicit caller terminals. */
    @Test
    void preparationSourceContractsAndEmptyImageAreExplicitCallerTerminals() {
        PreparationOutcome.Failed badSize =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawBtf(
                                        () ->
                                                new ArtifactSource.ReadLease() {
                                                    /**
                                                     * Returns the size declared by this test
                                                     * artifact source.
                                                     */
                                                    @Override
                                                    public long size() {
                                                        throw new IllegalStateException("bad size");
                                                    }

                                                    /**
                                                     * Reads the requested bounded range from this
                                                     * test artifact source.
                                                     */
                                                    @Override
                                                    public ByteBuffer readFully(
                                                            long offset, int length) {
                                                        throw new AssertionError();
                                                    }

                                                    /**
                                                     * No cleanup is required for this in-memory
                                                     * fixture.
                                                     */
                                                    @Override
                                                    public void close() {}
                                                },
                                        BtfTarget.AARCH64_LE)));
        assertEquals(FailureStage.COORDINATION, badSize.stage());
        assertEquals("input.source_contract", badSize.failure().detailCode().value());

        PreparationOutcome.Failed shortRead =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawBtf(
                                        () ->
                                                new ArtifactSource.ReadLease() {
                                                    /**
                                                     * Returns the size declared by this test
                                                     * artifact source.
                                                     */
                                                    @Override
                                                    public long size() {
                                                        return 64;
                                                    }

                                                    /**
                                                     * Reads the requested bounded range from this
                                                     * test artifact source.
                                                     */
                                                    @Override
                                                    public ByteBuffer readFully(
                                                            long offset, int length) {
                                                        return ModelSupport.copyBytes(
                                                                ByteBuffer.allocate(
                                                                        Math.max(1, length - 1)));
                                                    }

                                                    /**
                                                     * No cleanup is required for this in-memory
                                                     * fixture.
                                                     */
                                                    @Override
                                                    public void close() {}
                                                },
                                        BtfTarget.AARCH64_LE)));
        assertEquals(FailureStage.COORDINATION, shortRead.stage());
        assertEquals("input.source_contract", shortRead.failure().detailCode().value());

        PreparationOutcome.Ready empty =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.arm64Image(
                                        () ->
                                                new ArtifactSource.ReadLease() {
                                                    /**
                                                     * Returns the size declared by this test
                                                     * artifact source.
                                                     */
                                                    @Override
                                                    public long size() {
                                                        return 0;
                                                    }

                                                    /**
                                                     * Reads the requested bounded range from this
                                                     * test artifact source.
                                                     */
                                                    @Override
                                                    public ByteBuffer readFully(
                                                            long offset, int length) {
                                                        throw new AssertionError();
                                                    }

                                                    /**
                                                     * No cleanup is required for this in-memory
                                                     * fixture.
                                                     */
                                                    @Override
                                                    public void close() {}
                                                })));
        try (PreparedResources owner = empty.resources()) {
            assertTrue(
                    owner.attempts().stream()
                            .anyMatch(
                                    attempt -> attempt.state() == SourceState.FORMAT_UNSUPPORTED));
            FactQuery.SymbolLookup symbol =
                    FactQuery.symbol(
                            "init_task",
                            AddressSpace.STATIC_VIRTUAL,
                            new VerificationPolicy.RequireIndependentFamilies(1));
            var analyzed =
                    KernelExtractors.analyzer()
                            .analyzePrepared(AnalysisRequest.of(symbol), owner.resources());
            CombinedFactReport report =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(ExtractionOutcome.Completed.class, analyzed))
                            .report();
            assertTrue(report.sources().isEmpty());
            assertEquals(FactState.NO_CANDIDATE, report.result(symbol).state());
        } catch (java.io.IOException failure) {
            throw new AssertionError("prepared owner close failed", failure);
        }
    }

    /** Checks that preparation open failure and caller owned close failure are terminal. */
    @Test
    void preparationOpenFailureAndCallerOwnedCloseFailureAreTerminal() {
        ArtifactSource openFailure =
                () -> {
                    throw new java.io.IOException("unavailable");
                };
        PreparationOutcome.Failed opened =
                assertInstanceOf(
                        PreparationOutcome.Failed.class,
                        KernelResources.prepare(
                                TestSources.rawBtf(openFailure, BtfTarget.AARCH64_LE)));
        assertEquals(FailureStage.RESOURCE, opened.stage());
        assertEquals("resource.open_failed", opened.failure().detailCode().value());

        AtomicInteger closes = new AtomicInteger();
        ArtifactSource closeFailure =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return 0;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                throw new AssertionError();
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() throws java.io.IOException {
                                closes.incrementAndGet();
                                throw new java.io.IOException("cleanup failure");
                            }
                        };
        PreparationOutcome.Ready ready =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.rawBtf(closeFailure, BtfTarget.AARCH64_LE)));
        java.io.IOException closed =
                assertThrows(java.io.IOException.class, ready.resources()::close);
        assertEquals("cleanup failure", closed.getMessage());
        assertEquals(1, closes.get());
    }

    /** Checks that failed applicable provider does not contaminate unsupported fact. */
    @Test
    void failedApplicableProviderDoesNotContaminateUnsupportedFact() {
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.TypeSize size = FactQuery.typeSize("foo", policy);
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(size, symbol);
        KernelEvidenceProvider<String> failedSymbols =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.SYMBOL;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return query instanceof FactQuery.SymbolLookup;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest ignored, String input) {
                        return new ExtractionOutcome.Failed<>(
                                FailureStage.RESOURCE,
                                new ExtractionFailure(
                                        new StableCode("resource.failed"),
                                        new StableCode("resource.allocation_failed")));
                    }
                };
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request, List.of(), List.of(new ProviderCall<>(failedSymbols, "symbols")));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                assertInstanceOf(ExtractionOutcome.Completed.class, outcome))
                        .report();
        assertEquals(FactState.NO_CANDIDATE, report.result(size).state());
        assertEquals(
                List.of(FactAttempt.State.NO_INPUT),
                report.result(size).attempts().stream().map(FactAttempt::state).toList());
        assertEquals(FactState.FAILED, report.result(symbol).state());
        assertEquals(
                List.of(FactAttempt.State.FAILED),
                report.result(symbol).attempts().stream().map(FactAttempt::state).toList());
    }

    /** Checks that analyzer maps input snapshot allocation failure to resource. */
    @Test
    void analyzerMapsInputSnapshotAllocationFailureToResource() {
        AnalysisRequest request =
                AnalysisRequest.of(
                        FactQuery.typeSize(
                                "foo", new VerificationPolicy.RequireIndependentFamilies(1)));
        List<ProviderCall<?>> calls =
                new java.util.AbstractList<>() {
                    /** Returns the provider call at the requested position. */
                    @Override
                    public ProviderCall<?> get(int index) {
                        throw new OutOfMemoryError(
                                "controlled request snapshot allocation failure");
                    }

                    /** Returns the size declared by this test artifact source. */
                    @Override
                    public int size() {
                        return 1;
                    }
                };
        var outcome = PreparedAnalyzerTestSupport.analyze(request, List.of(), calls);
        var failed = assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.RESOURCE, failed.stage());
        assertEquals("resource.allocation_failed", failed.failure().detailCode().value());
    }

    /** Checks that real a301 object direct and analyzer return same facts. */
    @Test
    void realA301ObjectDirectAndAnalyzerReturnSameFacts() throws Exception {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        AnalysisRequest request = objectRequest(object);
        ProviderFactReport btf;
        ProviderFactReport symbol;
        BtfMaterial material =
                ((BtfConversionOutcome.Completed)
                                TestSources.convertBoot(source, BtfTarget.AARCH64_LE))
                        .material();
        ByteBuffer btfBytes = material.data().asReadOnlyBuffer();
        ArtifactSource standaloneBtf =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return btfBytes.remaining();
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                ByteBuffer view = btfBytes.asReadOnlyBuffer();
                                view.position(Math.toIntExact(offset));
                                view.limit(Math.toIntExact(offset) + length);
                                return ModelSupport.copyBytes(view.slice().asReadOnlyBuffer());
                            }

                            /** No cleanup is required for this in-memory fixture. */
                            @Override
                            public void close() {}
                        };
        PreparationOutcome.Ready btfReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(
                                TestSources.rawBtf(standaloneBtf, BtfTarget.AARCH64_LE)));
        try (PreparedResources btfOwner = btfReady.resources()) {
            BtfTable table = assertInstanceOf(BtfTable.class, btfOwner.resources().get(0));
            btf =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.btf().extract(request, table))
                            .report();
        }
        PreparationOutcome.Ready dependencyReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        try (PreparedResources dependencyOwner = dependencyReady.resources()) {
            Arm64Image image =
                    dependencyOwner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            symbol =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.symbols().extract(request, image))
                            .report();
        }
        var dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btf, symbol)))
                        .report();
        var data =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                KernelExtractors.staticData()
                                        .extract(
                                                request,
                                                TestSources.staticBoot(
                                                        source, UInt64.fromBits(0), dependencies)))
                        .report();
        PreparationOutcome.Ready preparedReady =
                assertInstanceOf(
                        PreparationOutcome.Ready.class,
                        KernelResources.prepare(TestSources.androidBoot(source)));
        ProviderFactReport preparedData;
        byte[] independentObjectBytes;
        try (PreparedResources prepared = preparedReady.resources()) {
            Arm64Image image = assertInstanceOf(Arm64Image.class, prepared.resources().get(0));
            preparedData =
                    ((ExtractionOutcome.Completed<ProviderFactReport>)
                                    KernelExtractors.extractStaticData(
                                            request, image, dependencies, UInt64.fromBits(0)))
                            .report();
            independentObjectBytes = new byte[176];
            image.readFully(46_126_472L, independentObjectBytes.length)
                    .asReadOnlyBuffer()
                    .get(independentObjectBytes);
        }
        FactResult<?> legacyObject = data.result(object);
        FactResult<?> preparedObject = preparedData.result(object);
        assertEquals(legacyObject.state(), preparedObject.state());
        assertEquals(legacyObject.complete(), preparedObject.complete());
        assertEquals(
                legacyObject.candidates().stream().map(ValueCandidate::value).toList(),
                preparedObject.candidates().stream().map(ValueCandidate::value).toList());
        assertEquals(
                legacyObject.candidates().get(0).evidence().stream()
                        .flatMap(evidence -> evidence.supports().stream())
                        .map(KernelAnalyzerTest::supportSemantics)
                        .toList(),
                preparedObject.candidates().get(0).evidence().stream()
                        .flatMap(evidence -> evidence.supports().stream())
                        .map(KernelAnalyzerTest::supportSemantics)
                        .toList());
        assertEquals(
                176L,
                preparedData
                        .result(object)
                        .candidates()
                        .get(0)
                        .value()
                        .value()
                        .byteSize()
                        .toBits());
        CandidateEvidence preparedEvidence =
                (CandidateEvidence)
                        preparedData.result(object).candidates().get(0).evidence().get(0);
        EvidenceLocation.ViewAndLeaf preparedLocation =
                assertInstanceOf(EvidenceLocation.ViewAndLeaf.class, preparedEvidence.location());
        assertInstanceOf(EvidenceLocation.InitializedObject.class, preparedLocation.viewLocation());
        assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, preparedLocation.leafLocation());
        assertEquals(SourceKind.ANDROID_BOOT, preparedEvidence.source().sourceKind());
        assertEquals(47_517_696L, preparedEvidence.source().sourceByteCount().toBits());
        // The ELF/symbol oracle fixes init_cred at this Image byte offset. Read the
        // bytes independently of StaticData's candidate location and verify the ABI prefix.
        {
            ByteBuffer oracle =
                    ByteBuffer.wrap(independentObjectBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            assertEquals(176, oracle.remaining());
            FactValue.InitializedObjectValue decoded =
                    (FactValue.InitializedObjectValue) preparedObject.candidates().get(0).value();
            LayoutType.StructType cred =
                    dependencies
                            .result(FactQuery.structLayout(object.scope(), "cred", policy))
                            .candidates()
                            .get(0)
                            .value()
                            .layout();
            assertEquals(176L, cred.byteSize().toBits());
            for (String memberName : List.of("securebits", "jit_keyring")) {
                LayoutMember member =
                        cred.members().stream()
                                .filter(item -> item.name().equals(memberName))
                                .findFirst()
                                .orElseThrow();
                long offset = member.byteOffset().toBits();
                LayoutType.IntegerType integerType =
                        assertInstanceOf(
                                LayoutType.IntegerType.class,
                                member.type(),
                                "independent byte oracle layout " + memberName);
                int width = integerType.widthBits();
                assertTrue(
                        width == 8 || width == 32, "independent byte oracle width " + memberName);
                int byteCount = width / 8;
                assertTrue(offset >= 0 && offset + byteCount <= 176);
                long raw =
                        width == 8
                                ? Byte.toUnsignedLong(oracle.get(Math.toIntExact(offset)))
                                : Integer.toUnsignedLong(oracle.getInt(Math.toIntExact(offset)));
                MemberResult memberResult =
                        decoded.value().members().stream()
                                .filter(item -> item.layout().name().equals(memberName))
                                .findFirst()
                                .orElseThrow();
                MemberResult.Value valueResult =
                        assertInstanceOf(
                                MemberResult.Value.class,
                                memberResult.read(),
                                "independent byte oracle member " + memberName);
                InitializedValue.IntegerValue integer =
                        assertInstanceOf(
                                InitializedValue.IntegerValue.class,
                                valueResult.value(),
                                "independent byte oracle integer " + memberName);
                assertEquals(
                        raw, integer.bits().toBits(), "independent byte oracle: " + memberName);
            }
        }
        var direct =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btf, symbol, data)))
                        .report();
        PreparationOutcome preparedOutcome =
                KernelResources.prepare(TestSources.androidBoot(source));
        PreparationOutcome.Ready analysisReady =
                assertInstanceOf(PreparationOutcome.Ready.class, preparedOutcome);
        CombinedFactReport analyzed;
        try (PreparedResources preparedOwner = analysisReady.resources()) {
            Arm64Image preparedImage =
                    preparedOwner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .findFirst()
                            .orElseThrow();
            ExtractionOutcome<CombinedFactReport> analyzedOutcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    preparedOwner.resources(),
                                    Map.of(preparedImage, UInt64.fromBits(0)),
                                    List.of());
            analyzed =
                    ((ExtractionOutcome.Completed<CombinedFactReport>)
                                    assertInstanceOf(
                                            ExtractionOutcome.Completed.class,
                                            analyzedOutcome,
                                            () -> outcomeDetail(analyzedOutcome)))
                            .report();
        }
        assertTrue(direct.result(object).usable());
        assertEquals(
                176L,
                direct.result(object).candidates().get(0).value().value().byteSize().toBits());
        for (FactQuery<?> query : request.queries()) {
            assertEquals(
                    direct.result(query).state(), analyzed.result(query).state(), query.toString());
            assertEquals(
                    direct.result(query).complete(),
                    analyzed.result(query).complete(),
                    query.toString());
            assertEquals(
                    direct.result(query).candidates().stream().map(ValueCandidate::value).toList(),
                    analyzed.result(query).candidates().stream()
                            .map(ValueCandidate::value)
                            .toList(),
                    query.toString());
        }
        SourceAttempt dataSource =
                data.result(object).candidates().get(0).evidence().get(0).source();
        ProviderAttempt dataAttempt =
                data.attempts().stream()
                        .filter(attempt -> attempt.kind() == ProviderKind.STATIC_DATA)
                        .findFirst()
                        .orElseThrow();
        assertSame(dataAttempt, dataSource.providerAttempt());
        assertTrue(data.sources().stream().anyMatch(sourceAttempt -> sourceAttempt == dataSource));
    }

    /** Checks that real a301 partial object keeps other object complete. */
    @Test
    void realA301PartialObjectKeepsOtherObjectComplete() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var good = FactQuery.initializedObject("init_cred", "cred", policy);
        var missing = FactQuery.initializedObject("init_cred", "kse_missing_type", policy);
        AnalysisRequest request = objectRequest(good, missing);
        var material =
                ((BtfConversionOutcome.Completed)
                                TestSources.convertBoot(source, BtfTarget.AARCH64_LE))
                        .material();
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        TestSources.inputAndroidBoot(source, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                outcome,
                () ->
                        "Unexpected outcome: "
                                + (outcome instanceof ExtractionOutcome.Rejected<?> r
                                        ? r.failure().detailCode().value()
                                        : outcome));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.result(good).usable());
        assertEquals(FactState.NO_CANDIDATE, report.result(missing).state());
        assertFalse(report.result(missing).complete());
        assertEquals(SourceState.READY, report.sources().get(report.sources().size() - 1).state());
        assertEquals(ProviderTerminalState.COMPLETED, report.attempts().get(2).terminal());
    }

    /** Checks that conflicting real layouts keep candidates and close prepared owners. */
    @Test
    void conflictingRealLayoutsKeepCandidatesAndClosePreparedOwners() throws Exception {
        String bootText = System.getenv("KSE_TEST_BOOT_IMAGE");
        String elfText = System.getenv("KSE_TEST_ELF_VMLINUX");
        Assumptions.assumeTrue(
                bootText != null
                        && elfText != null
                        && Files.isRegularFile(Path.of(bootText))
                        && Files.isRegularFile(Path.of(elfText)));
        AtomicInteger bootOpens = new AtomicInteger();
        AtomicInteger bootCloses = new AtomicInteger();
        AtomicInteger elfOpens = new AtomicInteger();
        AtomicInteger elfCloses = new AtomicInteger();
        ArtifactSource boot = fileSource(Path.of(bootText), bootOpens, bootCloses);
        ArtifactSource elf = fileSource(Path.of(elfText), elfOpens, elfCloses);
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        AnalysisRequest request = objectRequest(object);
        PreparationOutcome bootOutcome = KernelResources.prepare(TestSources.androidBoot(boot));
        PreparedResources bootOwner =
                assertInstanceOf(PreparationOutcome.Ready.class, bootOutcome).resources();
        try (bootOwner) {
            PreparationOutcome elfOutcome = KernelResources.prepare(TestSources.elfVmlinux(elf));
            PreparedResources elfOwner =
                    assertInstanceOf(PreparationOutcome.Ready.class, elfOutcome).resources();
            try (elfOwner) {
                Arm64Image bootImage =
                        bootOwner.resources().stream()
                                .filter(Arm64Image.class::isInstance)
                                .map(Arm64Image.class::cast)
                                .findFirst()
                                .orElseThrow();
                List<KernelResource> selected = new ArrayList<>(bootOwner.resources());
                selected.addAll(elfOwner.resources());
                ExtractionOutcome<CombinedFactReport> outcome =
                        KernelExtractors.analyzer()
                                .analyzePrepared(
                                        request,
                                        selected,
                                        Map.of(bootImage, UInt64.fromBits(0)),
                                        List.of());
                CombinedFactReport report =
                        ((ExtractionOutcome.Completed<CombinedFactReport>)
                                        assertInstanceOf(
                                                ExtractionOutcome.Completed.class,
                                                outcome,
                                                () -> outcomeDetail(outcome)))
                                .report();
                var layout = layoutQuery(object);
                assertEquals(FactState.CONFLICT, report.result(layout).state());
                assertTrue(report.result(layout).candidates().size() >= 2);
                assertEquals(FactState.CONFLICT, report.result(object).state());
            }
        }
        assertTrue(bootOpens.get() > 0);
        assertEquals(bootOpens.get(), bootCloses.get());
        assertTrue(elfOpens.get() > 0);
        assertEquals(elfOpens.get(), elfCloses.get());
    }

    /** Checks that later preparation failure closes earlier owner. */
    @Test
    void laterPreparationFailureClosesEarlierOwner() throws Exception {
        AtomicInteger closes = new AtomicInteger();
        byte[] tree = rawFdtFixture();
        ArtifactSource firstSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return tree.length;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(tree, Math.toIntExact(offset), length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                closes.incrementAndGet();
                            }
                        };
        PreparationOutcome firstOutcome = KernelResources.prepare(TestSources.rawFdt(firstSource));
        PreparedResources firstOwner =
                assertInstanceOf(PreparationOutcome.Ready.class, firstOutcome).resources();
        try (firstOwner) {
            PreparationOutcome laterOutcome =
                    KernelResources.prepare(
                            TestSources.elfVmlinux(
                                    () -> {
                                        throw new java.io.IOException(
                                                "injected later root open failure");
                                    }));
            assertInstanceOf(
                    PreparationOutcome.Failed.class,
                    laterOutcome,
                    "later root acquisition failure must remain a preparation terminal");
        }
        assertEquals(1, closes.get(), "an earlier owner closes when a later preparation fails");
    }

    /** Checks that real510 without BTF keeps symbol and does not open image. */
    @Test
    void real510WithoutBtfKeepsSymbolAndDoesNotOpenImage() {
        String text = System.getenv("KSE_TEST_510_BOOT_IMAGE");
        Assumptions.assumeTrue(text != null && Files.isRegularFile(Path.of(text)));
        ArtifactSource boot = fileSource(Path.of(text));
        var object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = objectRequest(object);
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        TestSources.inputAndroidBoot(boot, BtfTarget.AARCH64_LE, UInt64.fromBits(0)));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.VALUE, report.result(symbolQuery(object)).state());
        FactAttempt.FromSource layoutAttempt =
                assertInstanceOf(
                        FactAttempt.FromSource.class,
                        report.result(layoutQuery(object)).attempts().get(0));
        assertEquals(FactAttempt.State.UNAVAILABLE, layoutAttempt.state());
        assertEquals(SourceState.BTF_ABSENT, layoutAttempt.source().state());
        assertEquals("btf.no_table", layoutAttempt.source().reason().value());
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertTrue(
                report.sources().stream()
                        .anyMatch(
                                source ->
                                        source.providerAttempt().kind() == ProviderKind.STATIC_DATA
                                                && source.state() == SourceState.NOT_OPENED));
    }

    /** Checks that analyzer rejects external provider fact outside its input bound capability. */
    @Test
    void analyzerRejectsExternalProviderFactOutsideItsInputBoundCapability() {
        FactQuery.TypeSize supported =
                FactQuery.typeSize("cred", new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery.TypeSize unsupported =
                FactQuery.typeSize(
                        "task_struct", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(supported, unsupported);
        ExtractorBuildIdentity producer =
                new ExtractorBuildIdentity(
                        DistributionKind.LOCAL,
                        "test:capability",
                        "0.1.0",
                        null,
                        SourceTreeState.UNKNOWN);
        FactValue.OffsetValue forgedValue =
                new FactValue.OffsetValue(UInt64.fromBits(4096), OffsetBase.TYPE_SIZE);
        ProviderFactReport report =
                EngineFactReportFixtures.report(
                        request,
                        producer,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        query -> query.equals(unsupported) ? forgedValue : null);
        KernelEvidenceProvider<String> provider =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return "only-cred".equals(input) && supported.equals(query);
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest requested, String input) {
                        return new ExtractionOutcome.Completed<>(report);
                    }
                };

        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request, List.of(), List.of(new ProviderCall<>(provider, "only-cred")));
        assertInstanceOf(ExtractionOutcome.Rejected.class, outcome);
        assertEquals(
                new StableCode("provider.report_capability_mismatch"),
                ((ExtractionOutcome.Rejected<CombinedFactReport>) outcome).failure().detailCode());
    }

    /** Checks that image read failure invalidates every ready object. */
    @Test
    void imageReadFailureInvalidatesEveryReadyObject() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource boot = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var first = FactQuery.initializedObject("init_cred", "cred", policy);
        var second = FactQuery.initializedObject("init_cred", "kse_missing_type", policy);
        AnalysisRequest request = objectRequest(first, second);
        var material =
                ((BtfConversionOutcome.Completed)
                                TestSources.convertBoot(boot, BtfTarget.AARCH64_LE))
                        .material();
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource brokenImage =
                () -> {
                    opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size declared by this test artifact source. */
                        @Override
                        public long size() {
                            return 4096;
                        }

                        /** Reads the requested bounded range from this test artifact source. */
                        @Override
                        public ByteBuffer readFully(long offset, int length)
                                throws java.io.IOException {
                            throw new java.io.IOException("injected read failure");
                        }

                        /** No cleanup is required for this in-memory fixture. */
                        @Override
                        public void close() {}
                    };
                };
        ProviderFactReport btfReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess
                                        .provider()
                                        .extract(
                                                request, new BtfInput.Materials(List.of(material))))
                        .report();
        ProviderFactReport symbolReport =
                ((ExtractionOutcome.Completed<ProviderFactReport>)
                                LegacySymbolOracle.symbols()
                                        .extract(request, TestSources.symbolAndroidBoot(boot)))
                        .report();
        CombinedFactReport dependencies =
                ((ExtractionOutcome.Completed<CombinedFactReport>)
                                KernelExtractors.merge(request, List.of(btfReport, symbolReport)))
                        .report();
        var outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(),
                        List.of(
                                new ProviderCall<>(
                                        io.github.nickji2019.kernelsymbolextractor
                                                .LegacyBtfTestAccess.provider(),
                                        new BtfInput.Materials(List.of(material))),
                                new ProviderCall<>(
                                        LegacySymbolOracle.symbols(),
                                        TestSources.symbolAndroidBoot(boot)),
                                new ProviderCall<>(
                                        KernelExtractors.staticData(),
                                        TestSources.staticBoot(
                                                brokenImage, UInt64.fromBits(0), dependencies))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(1, opens.get());
        SourceAttempt failedImage =
                report.sources().stream()
                        .filter(
                                source ->
                                        source.providerAttempt().kind() == ProviderKind.STATIC_DATA)
                        .findFirst()
                        .orElseThrow();
        assertEquals(SourceState.READ_FAILED, failedImage.state());
        assertEquals(FactState.NO_CANDIDATE, report.result(first).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(second).state());
        assertFalse(report.result(first).complete());
        assertFalse(report.result(second).complete());
    }

    /** Checks that empty provider selection has explicit no input result. */
    @Test
    void emptyProviderSelectionHasExplicitNoInputResult() {
        ExtractionOutcome<CombinedFactReport> outcome =
                KernelExtractors.analyzer().analyzePrepared(request(), List.of());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        var result = report.result(memberQuery());
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(1, result.attempts().size());
        assertEquals(FactAttempt.State.NO_INPUT, result.attempts().get(0).state());
        assertEquals("analysis.no_input", result.attempts().get(0).reason().value());
        assertFalse(report.result(memberQuery()).usable());
    }

    /** Checks that failed provider calls remain ordered observations. */
    @Test
    void failedProviderCallsRemainOrderedObservations() {
        KernelEvidenceProvider<String> unavailable =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return query instanceof FactQuery.MemberOffset;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("source.unavailable"),
                                        new StableCode("source.test")));
                    }
                };
        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request(),
                        List.of(),
                        List.of(
                                new ProviderCall<>(unavailable, "first"),
                                new ProviderCall<>(unavailable, "second")));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(2, report.attempts().size());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(0).terminal());
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(1).terminal());
        assertEquals(FactState.FAILED, report.result(memberQuery()).state());
    }

    /** Checks that external static provider exception has no partial report. */
    @Test
    void externalStaticProviderExceptionHasNoPartialReport() {
        var object =
                FactQuery.initializedObject(
                        "init_cred", "cred", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = objectRequest(object);
        KernelEvidenceProvider<StaticDataInput> broken =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.STATIC_DATA;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, StaticDataInput input) {
                        return query instanceof FactQuery.InitializedObject;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest query, StaticDataInput input) {
                        throw new IllegalStateException("injected provider failure");
                    }
                };
        ArtifactSource forbidden =
                () -> {
                    throw new AssertionError("image must not open");
                };
        ExtractorBuildIdentity producer =
                BuildIdentityProvider.INSTANCE.current(KernelAnalyzerTest.class.getClassLoader());
        CombinedFactReport dependencies = CombinedFactReport.merge(request, producer, List.of());
        var result =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(),
                        List.of(
                                new ProviderCall<>(
                                        broken,
                                        TestSources.staticBoot(
                                                forbidden, UInt64.fromBits(0), dependencies))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) result).report();
        assertEquals(ProviderTerminalState.FAILED, report.attempts().get(0).terminal());
        assertTrue(report.sources().isEmpty());
    }

    /** Checks that raw BTF and symbol calls sharing one source have sequential leases. */
    @Test
    void rawBtfAndSymbolCallsSharingOneSourceHaveSequentialLeases() throws Exception {
        byte[] btf = tinyBtf();
        byte[] systemMap =
                "ffffffc000000000 T _text\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstRead = new CountDownLatch(1);
        CountDownLatch releaseRead = new CountDownLatch(1);
        CountDownLatch secondOpen = new CountDownLatch(1);
        ArtifactSource source =
                () -> {
                    int ordinal = opens.incrementAndGet();
                    if (ordinal == 2) secondOpen.countDown();
                    byte[] bytes = ordinal == 1 ? btf : systemMap;
                    events.add("open:" + ordinal);
                    int current = active.incrementAndGet();
                    maximum.accumulateAndGet(current, Math::max);
                    return new ArtifactSource.ReadLease() {
                        /** Returns the size declared by this test artifact source. */
                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        /** Reads the requested bounded range from this test artifact source. */
                        @Override
                        public ByteBuffer readFully(long offset, int length)
                                throws java.io.IOException {
                            if (ordinal == 1) {
                                firstRead.countDown();
                                try {
                                    releaseRead.await();
                                } catch (InterruptedException stopped) {
                                    Thread.currentThread().interrupt();
                                    throw new java.io.IOException(stopped);
                                }
                            }
                            if (offset < 0
                                    || length < 1
                                    || offset > bytes.length
                                    || length > bytes.length - offset)
                                throw new java.io.IOException("range");
                            return ModelSupport.copyBytes(
                                    ByteBuffer.wrap(bytes, (int) offset, length)
                                            .slice()
                                            .asReadOnlyBuffer());
                        }

                        /**
                         * Closes this test artifact source and applies its configured cleanup
                         * behavior.
                         */
                        @Override
                        public void close() {
                            events.add("close:" + ordinal);
                            active.decrementAndGet();
                        }
                    };
                };
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var offsetQuery = FactQuery.memberOffset("foo", List.of("bar"), policy);
        var textQuery = FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, policy);
        AnalysisRequest request = AnalysisRequest.of(offsetQuery, textQuery);
        var calls =
                List.of(
                        new ProviderCall<>(
                                io.github.nickji2019.kernelsymbolextractor.LegacyBtfTestAccess
                                        .provider(),
                                TestSources.rawInput(source, BtfTarget.AARCH64_LE)),
                        new ProviderCall<>(
                                LegacySymbolOracle.symbols(), TestSources.symbolSystemMap(source)));
        AtomicReference<ExtractionOutcome<CombinedFactReport>> result = new AtomicReference<>();
        Thread runner =
                new Thread(
                        () ->
                                result.set(
                                        PreparedAnalyzerTestSupport.analyze(
                                                request, List.of(), calls)));
        runner.start();
        try {
            assertTrue(firstRead.await(5, TimeUnit.SECONDS), "first source lease did not read");
            assertFalse(
                    secondOpen.await(300, TimeUnit.MILLISECONDS),
                    "analyzer opened the shared source before the first lease closed");
        } finally {
            releaseRead.countDown();
            runner.join(5_000);
        }
        assertFalse(runner.isAlive(), "analyzer worker did not finish");
        assertInstanceOf(ExtractionOutcome.Completed.class, result.get());
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) result.get()).report();
        assertEquals(List.of("open:1", "close:1", "open:2", "close:2"), events);
        assertEquals(1, maximum.get());
        assertEquals(2, report.attempts().size());
        assertNotSame(report.attempts().get(0), report.attempts().get(1));
        assertSame(report.attempts().get(0), report.sources().get(0).providerAttempt());
        assertSame(report.attempts().get(1), report.sources().get(1).providerAttempt());
        assertEquals(SourceState.READY, report.sources().get(0).state());
        assertEquals(SourceState.READY, report.sources().get(1).state());
        assertTrue(report.result(offsetQuery).usable(), report.result(offsetQuery).toString());
        assertTrue(report.result(textQuery).usable());
    }

    /** Checks that calls sharing one source are serialized. */
    @Test
    void callsSharingOneSourceAreSerialized() {
        ArtifactSource source =
                () -> {
                    throw new AssertionError("mock source must not open");
                };
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        KernelEvidenceProvider<SymbolInput> provider =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.SYMBOL;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, SymbolInput input) {
                        return query instanceof FactQuery.SymbolLookup
                                || query instanceof FactQuery.SymbolNeighbor;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, SymbolInput input) {
                        int current = active.incrementAndGet();
                        maximum.accumulateAndGet(current, Math::max);
                        active.decrementAndGet();
                        return new ExtractionOutcome.Rejected<>(
                                RejectionStage.INPUT_ACQUISITION,
                                new ExtractionFailure(
                                        new StableCode("source.unavailable"),
                                        new StableCode("source.test")));
                    }
                };
        var calls =
                List.of(
                        new ProviderCall<>(provider, TestSources.symbolSystemMap(source)),
                        new ProviderCall<>(provider, TestSources.symbolProcKallsyms(source)));
        AnalysisRequest symbolRequest =
                AnalysisRequest.of(
                        FactQuery.symbol(
                                "init_cred",
                                AddressSpace.TEXT_RELATIVE,
                                new VerificationPolicy.RequireIndependentFamilies(1)));
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                PreparedAnalyzerTestSupport.analyze(symbolRequest, List.of(), calls));
        assertEquals(1, maximum.get());
    }

    /** Checks that external providers can declare shared query capabilities. */
    @Test
    void externalProvidersCanDeclareSharedQueryCapabilities() {
        FactQuery.TypeSize query =
                FactQuery.typeSize(
                        "shared_type", new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        var btf =
                typedProvider(query, ProviderKind.BTF, SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        var external =
                typedProvider(
                        query,
                        ProviderKind.SYMBOL,
                        SourceKind.ANDROID_BOOT,
                        DetectedFormat.ANDROID_BOOT);
        assertTrue(btf.supports(query, "first"));
        assertTrue(external.supports(query, "second"));

        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(),
                        List.of(
                                new ProviderCall<>(btf, "first"),
                                new ProviderCall<>(external, "second")));
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        ValueCandidate<FactValue.OffsetValue> candidate = report.result(query).candidates().get(0);
        assertEquals(VerificationLevel.CROSS_METHOD, candidate.evidenceLevel());
        assertEquals(2, candidate.evidence().size());
    }

    /** Checks that preexisting interrupt cancels without starting provider. */
    @Test
    void preexistingInterruptCancelsWithoutStartingProvider() {
        Thread.currentThread().interrupt();
        try {
            assertInstanceOf(
                    ExtractionOutcome.Cancelled.class,
                    PreparedAnalyzerTestSupport.analyze(request(), List.of(), List.of()));
        } finally {
            Thread.interrupted();
        }
    }

    /** Checks that compact symbol allocation failure is resource and close failure wins. */
    @Test
    void compactSymbolAllocationFailureIsResourceAndCloseFailureWins() {
        var query =
                FactQuery.symbol(
                        "init_cred",
                        AddressSpace.STATIC_VIRTUAL,
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        for (boolean closeFails : List.of(false, true)) {
            AtomicInteger closes = new AtomicInteger();
            ArtifactSource source =
                    () ->
                            new ArtifactSource.ReadLease() {
                                /** Returns the size declared by this test artifact source. */
                                @Override
                                public long size() {
                                    return 128;
                                }

                                /**
                                 * Reads the requested bounded range from this test artifact source.
                                 */
                                @Override
                                public ByteBuffer readFully(long offset, int length) {
                                    throw new OutOfMemoryError(
                                            "controlled symbol allocation failure");
                                }

                                /**
                                 * Closes this test artifact source and applies its configured
                                 * cleanup behavior.
                                 */
                                @Override
                                public void close() throws java.io.IOException {
                                    closes.incrementAndGet();
                                    if (closeFails)
                                        throw new java.io.IOException(
                                                "controlled lease close failure");
                                }
                            };

            ExtractionOutcome<ProviderFactReport> direct =
                    LegacySymbolOracle.symbols()
                            .extract(request, TestSources.symbolAndroidBoot(source));
            assertInstanceOf(ExtractionOutcome.Failed.class, direct);
            assertEquals(
                    closeFails ? FailureStage.CLEANUP : FailureStage.RESOURCE,
                    ((ExtractionOutcome.Failed<ProviderFactReport>) direct).stage());
            assertEquals(1, closes.get());

            AtomicInteger analyzerCloses = new AtomicInteger();
            ArtifactSource analyzerSource =
                    () ->
                            new ArtifactSource.ReadLease() {
                                /** Returns the size declared by this test artifact source. */
                                @Override
                                public long size() {
                                    return 128;
                                }

                                /**
                                 * Reads the requested bounded range from this test artifact source.
                                 */
                                @Override
                                public ByteBuffer readFully(long offset, int length) {
                                    throw new OutOfMemoryError(
                                            "controlled symbol allocation failure");
                                }

                                /**
                                 * Closes this test artifact source and applies its configured
                                 * cleanup behavior.
                                 */
                                @Override
                                public void close() throws java.io.IOException {
                                    analyzerCloses.incrementAndGet();
                                    if (closeFails)
                                        throw new java.io.IOException(
                                                "controlled lease close failure");
                                }
                            };
            ExtractionOutcome<CombinedFactReport> analyzed =
                    PreparedAnalyzerTestSupport.analyze(
                            request,
                            List.of(),
                            List.of(
                                    new ProviderCall<>(
                                            LegacySymbolOracle.symbols(),
                                            TestSources.symbolAndroidBoot(analyzerSource))));
            if (closeFails) {
                assertInstanceOf(ExtractionOutcome.Failed.class, analyzed);
                assertEquals(
                        FailureStage.CLEANUP,
                        ((ExtractionOutcome.Failed<CombinedFactReport>) analyzed).stage());
            } else {
                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport report =
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                ProviderAttempt stopped = report.attempts().get(0);
                assertEquals(ProviderTerminalState.FAILED, stopped.terminal());
                assertEquals("resource.allocation_failed", stopped.reason().value());
                assertEquals(FactState.FAILED, report.result(query).state());
                assertTrue(report.result(query).candidates().isEmpty());
                assertFalse(report.result(query).usable());
            }
            assertEquals(1, analyzerCloses.get());
        }
    }

    /**
     * Checks that compact symbol read failure is soft and source contract failure stops attempt.
     */
    @Test
    void compactSymbolReadFailureIsSoftAndSourceContractFailureStopsAttempt() {
        var query =
                FactQuery.symbol(
                        "init_cred",
                        AddressSpace.STATIC_VIRTUAL,
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        for (boolean contractViolation : List.of(false, true)) {
            AtomicInteger directCloses = new AtomicInteger();
            ArtifactSource directSource =
                    () ->
                            new ArtifactSource.ReadLease() {
                                /** Returns the size declared by this test artifact source. */
                                @Override
                                public long size() {
                                    return 128;
                                }

                                /**
                                 * Reads the requested bounded range from this test artifact source.
                                 */
                                @Override
                                public ByteBuffer readFully(long offset, int length)
                                        throws java.io.IOException {
                                    if (!contractViolation)
                                        throw new java.io.IOException(
                                                "controlled source read failure");
                                    return ModelSupport.copyBytes(
                                            ByteBuffer.wrap(new byte[length - 1])
                                                    .asReadOnlyBuffer());
                                }

                                /**
                                 * Closes this test artifact source and applies its configured
                                 * cleanup behavior.
                                 */
                                @Override
                                public void close() {
                                    directCloses.incrementAndGet();
                                }
                            };
            ExtractionOutcome<ProviderFactReport> direct =
                    LegacySymbolOracle.symbols()
                            .extract(request, TestSources.symbolAndroidBoot(directSource));

            AtomicInteger analyzerCloses = new AtomicInteger();
            ArtifactSource analyzerSource =
                    () ->
                            new ArtifactSource.ReadLease() {
                                /** Returns the size declared by this test artifact source. */
                                @Override
                                public long size() {
                                    return 128;
                                }

                                /**
                                 * Reads the requested bounded range from this test artifact source.
                                 */
                                @Override
                                public ByteBuffer readFully(long offset, int length)
                                        throws java.io.IOException {
                                    if (!contractViolation)
                                        throw new java.io.IOException(
                                                "controlled source read failure");
                                    return ModelSupport.copyBytes(
                                            ByteBuffer.wrap(new byte[length - 1])
                                                    .asReadOnlyBuffer());
                                }

                                /**
                                 * Closes this test artifact source and applies its configured
                                 * cleanup behavior.
                                 */
                                @Override
                                public void close() {
                                    analyzerCloses.incrementAndGet();
                                }
                            };
            ExtractionOutcome<CombinedFactReport> analyzed =
                    PreparedAnalyzerTestSupport.analyze(
                            request,
                            List.of(),
                            List.of(
                                    new ProviderCall<>(
                                            LegacySymbolOracle.symbols(),
                                            TestSources.symbolAndroidBoot(analyzerSource))));

            if (contractViolation) {
                assertInstanceOf(ExtractionOutcome.Failed.class, direct);
                assertEquals(
                        FailureStage.COORDINATION,
                        ((ExtractionOutcome.Failed<ProviderFactReport>) direct).stage());
                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport report =
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                ProviderAttempt stopped = report.attempts().get(0);
                assertEquals(ProviderTerminalState.FAILED, stopped.terminal());
                assertEquals("input.source_contract", stopped.reason().value());
                assertTrue(report.sources().isEmpty());
                assertEquals(FactState.FAILED, report.result(query).state());
                assertTrue(report.result(query).candidates().isEmpty());
            } else {
                assertInstanceOf(ExtractionOutcome.Completed.class, direct);
                ProviderFactReport report =
                        ((ExtractionOutcome.Completed<ProviderFactReport>) direct).report();
                assertEquals(SourceState.READ_FAILED, report.sources().get(0).state());
                assertEquals(
                        ProviderTerminalState.NOT_APPLICABLE, report.attempts().get(0).terminal());
                assertEquals(FactState.NO_CANDIDATE, report.result(query).state());
                assertFalse(report.result(query).complete());

                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                CombinedFactReport analyzedReport =
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                assertEquals(
                        ProviderTerminalState.NOT_APPLICABLE,
                        analyzedReport.attempts().get(0).terminal());
                assertEquals(SourceState.READ_FAILED, analyzedReport.sources().get(0).state());
                assertEquals(FactState.NO_CANDIDATE, analyzedReport.result(query).state());
                assertFalse(analyzedReport.result(query).complete());
            }
            assertEquals(1, directCloses.get());
            assertEquals(1, analyzerCloses.get());
        }
    }

    /** Checks that compact symbol cancellation closes direct and analyzer leases. */
    @Test
    void compactSymbolCancellationClosesDirectAndAnalyzerLeases() {
        var query =
                FactQuery.symbol(
                        "init_cred",
                        AddressSpace.STATIC_VIRTUAL,
                        new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = new AnalysisRequest(List.of(query));

        AtomicInteger directCloses = new AtomicInteger();
        ArtifactSource directSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return 128;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                Thread.currentThread().interrupt();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.allocate(length).asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                directCloses.incrementAndGet();
                            }
                        };
        ExtractionOutcome<ProviderFactReport> direct;
        try {
            direct =
                    LegacySymbolOracle.symbols()
                            .extract(request, TestSources.symbolAndroidBoot(directSource));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertInstanceOf(ExtractionOutcome.Cancelled.class, direct);
        assertEquals(1, directCloses.get());

        AtomicInteger analyzerCloses = new AtomicInteger();
        ArtifactSource analyzerSource =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size declared by this test artifact source. */
                            @Override
                            public long size() {
                                return 128;
                            }

                            /** Reads the requested bounded range from this test artifact source. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                Thread.currentThread().interrupt();
                                return ModelSupport.copyBytes(
                                        ByteBuffer.allocate(length).asReadOnlyBuffer());
                            }

                            /**
                             * Closes this test artifact source and applies its configured cleanup
                             * behavior.
                             */
                            @Override
                            public void close() {
                                analyzerCloses.incrementAndGet();
                            }
                        };
        ExtractionOutcome<CombinedFactReport> analyzed =
                PreparedAnalyzerTestSupport.analyze(
                        request,
                        List.of(),
                        List.of(
                                new ProviderCall<>(
                                        LegacySymbolOracle.symbols(),
                                        TestSources.symbolAndroidBoot(analyzerSource))));
        assertInstanceOf(ExtractionOutcome.Cancelled.class, analyzed);
        assertEquals(1, analyzerCloses.get());
    }

    /** Checks that provider cancellation and cleanup failure have no partial report. */
    @Test
    void providerCancellationAndCleanupFailureHaveNoPartialReport() {
        KernelEvidenceProvider<String> cancelled =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return query instanceof FactQuery.MemberOffset;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    }
                };
        assertInstanceOf(
                ExtractionOutcome.Cancelled.class,
                PreparedAnalyzerTestSupport.analyze(
                        request(), List.of(), List.of(new ProviderCall<>(cancelled, "input"))));
        KernelEvidenceProvider<String> cleanupFailed =
                new KernelEvidenceProvider<>() {
                    /** Returns the provider kind declared by this test fixture. */
                    @Override
                    public ProviderKind kind() {
                        return ProviderKind.BTF;
                    }

                    /**
                     * Reports whether this provider fixture accepts the supplied query and input.
                     */
                    @Override
                    public boolean supports(FactQuery<?> query, String input) {
                        return query instanceof FactQuery.MemberOffset;
                    }

                    /**
                     * Returns this provider fixture’s configured outcome for the supplied request.
                     */
                    @Override
                    public ExtractionOutcome<ProviderFactReport> extract(
                            AnalysisRequest request, String input) {
                        return new ExtractionOutcome.Failed<>(
                                FailureStage.CLEANUP,
                                new ExtractionFailure(
                                        new StableCode("cleanup.failed"),
                                        new StableCode("cleanup.test")));
                    }
                };
        ExtractionOutcome<CombinedFactReport> outcome =
                PreparedAnalyzerTestSupport.analyze(
                        request(), List.of(), List.of(new ProviderCall<>(cleanupFailed, "input")));
        assertEquals(
                FailureStage.CLEANUP,
                ((ExtractionOutcome.Failed<CombinedFactReport>) outcome).stage());
    }

    /** Stores one immutable device-tree fixture node with its properties and children. */
    private record FdtNodeSpec(
            String name, Map<String, byte[]> properties, List<FdtNodeSpec> children) {}
}
