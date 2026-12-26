/*
 * Exercises device-tree scan behavior through the Android sample facade.
 */

package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Public blocking DeviceTree scan examples, compiled against the staged Maven artifact. */
final class DeviceTreeScanSmoke {
    /** Prevents instantiation of the device-tree smoke utility. */
    private DeviceTreeScanSmoke() {}

    /** Checks device-tree scan event ordering, overlays, and blocking facade behavior. */
    static void verify() {
        verifyBlockingSurface();
        byte[] raw = fdt("device-tree-model\0");
        KernelInput.RawFdt rawInput = new KernelInput.RawFdt(source(raw));
        scan(
                DeviceTreeView.base(DeviceTreeChild.index(rawInput, 0)),
                List.of(rawInput),
                rawInput,
                0,
                "device-tree-model\0",
                1);

        byte[] vendor = vendorBoot(raw);
        KernelInput.VendorBoot vendorInput = new KernelInput.VendorBoot(source(vendor));
        scan(
                DeviceTreeView.base(DeviceTreeChild.index(vendorInput, 0)),
                List.of(vendorInput),
                vendorInput,
                8192,
                "device-tree-model\0",
                2);

        byte[] overlay = overlayContainer(overlay("dtbo-model\0"));
        KernelInput.Dtbo dtboInput = new KernelInput.Dtbo(source(overlay));
        scan(
                DeviceTreeView.base(DeviceTreeChild.index(dtboInput, 0)),
                List.of(dtboInput),
                dtboInput,
                64,
                "dtbo-model\0",
                2,
                "/fragment@0/__overlay__",
                List.of("/", "/fragment@0", "/fragment@0/__overlay__"));

        byte[] elf = elf(raw);
        KernelInput.ElfWithDeviceTrees elfInput = new KernelInput.ElfWithDeviceTrees(source(elf));
        scan(
                DeviceTreeView.base(
                        DeviceTreeChild.elfOffset(
                                elfInput, UInt64.fromBits(4096), UInt64.fromBits(raw.length))),
                List.of(elfInput),
                elfInput,
                4096,
                "device-tree-model\0",
                2);

        byte[] first = overlay("first\0"), second = overlay("second\0");
        KernelInput.RawFdt baseInput = new KernelInput.RawFdt(source(raw));
        KernelInput.RawFdt firstInput = new KernelInput.RawFdt(source(first));
        KernelInput.RawFdt secondInput = new KernelInput.RawFdt(source(second));
        List<DeviceTreeChild> ordered =
                List.of(
                        DeviceTreeChild.index(firstInput, 0),
                        DeviceTreeChild.index(secondInput, 0));
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                scanOutcome(
                        DeviceTreeView.overlay(DeviceTreeChild.index(baseInput, 0), ordered),
                        List.of(baseInput, firstInput, secondInput),
                        events::add);
        if (!(outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed))
            throw new IllegalStateException(
                    "ordered overlay scan did not complete: " + outcome.getClass());
        assertEvents(events, completed.report(), "second\0", 3, "/board", List.of("/", "/board"));
        DeviceTreeRecord.PropertyBegin model = property(events, "/board");
        if (model.location().leaf().input().source() != secondInput.source()
                || !"device_tree.overlay.overlay".equals(model.location().recipeCode().value()))
            throw new IllegalStateException(
                    "overlay final property did not retain last-writer location");

        verifySecondOverlayFailure();
    }

    /** Checks that a failure in a later overlay is preserved by the scan outcome. */
    private static void verifySecondOverlayFailure() {
        ArrayList<Integer> closed = new ArrayList<>();
        KernelInput.RawFdt base =
                new KernelInput.RawFdt(source(fdt("base\0"), () -> closed.add(0)));
        KernelInput.RawFdt first =
                new KernelInput.RawFdt(source(overlay("first\0"), () -> closed.add(1)));
        KernelInput.RawFdt second =
                new KernelInput.RawFdt(source(overlay("bad\0", "/missing"), () -> closed.add(2)));
        DeviceTreeView view =
                DeviceTreeView.overlay(
                        DeviceTreeChild.index(base, 0),
                        List.of(DeviceTreeChild.index(first, 0), DeviceTreeChild.index(second, 0)));
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                scanOutcome(view, List.of(base, first, second), events::add);
        if (!(outcome instanceof ExtractionOutcome.Failed<?> failed)
                || !"device_tree.overlay.target_path_missing"
                        .equals(failed.failure().detailCode().value()))
            throw new IllegalStateException("second overlay failure was not typed: " + outcome);
        if (!events.isEmpty()
                || !closed.stream().sorted().collect(Collectors.toList()).equals(List.of(0, 1, 2)))
            throw new IllegalStateException(
                    "failed composite emitted events or preparation leases were not each closed once: "
                            + closed);
    }

    /** Checks the blocking scan entry point and its observable events. */
    private static void verifyBlockingSurface() {
        for (var method : AndroidKernelExtractors.class.getMethods()) {
            if (method.getName().toLowerCase().contains("scandevicetree")
                    && (method.getName().toLowerCase().contains("async")
                            || java.util.concurrent.Future.class.isAssignableFrom(
                                    method.getReturnType())
                            || java.util.concurrent.CompletionStage.class.isAssignableFrom(
                                    method.getReturnType())))
                throw new IllegalStateException(
                        "unexpected asynchronous DeviceTree facade: " + method);
        }
    }

    /** Runs a scan and checks the expected property value and source count. */
    private static void scan(
            DeviceTreeView view,
            List<KernelInput> inputs,
            KernelInput leaf,
            long rootBase,
            String expected,
            long sourceCount) {
        scan(view, inputs, leaf, rootBase, expected, sourceCount, "/board", List.of("/", "/board"));
    }

    /** Runs a scan and checks the expected property, path, and node sequence. */
    private static void scan(
            DeviceTreeView view,
            List<KernelInput> inputs,
            KernelInput leaf,
            long rootBase,
            String expected,
            long sourceCount,
            String path,
            List<String> expectedNodes) {
        ArrayList<DeviceTreeRecord> events = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome = scanOutcome(view, inputs, events::add);
        if (!(outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> completed))
            throw new IllegalStateException("scan did not complete: " + outcome.getClass());
        assertEvents(events, completed.report(), expected, sourceCount, path, expectedNodes);
        DeviceTreeRecord.PropertyBegin begin = property(events, path);
        if (begin.location().leaf().input().source() != leaf.source()
                || begin.location().rootOffset().toBits()
                        != rootBase + begin.location().leafViewOffset().toBits()
                || begin.byteLength().toBits()
                        != expected.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
            throw new IllegalStateException("source location did not map leaf bytes to root bytes");
    }

    /** Executes a device-tree scan while collecting records into the supplied sink. */
    private static ExtractionOutcome<AnalysisSummary> scanOutcome(
            DeviceTreeView view, List<KernelInput> inputs, DeviceTreeRecordSink sink) {
        java.util.IdentityHashMap<KernelInput, PreparedResources> owners =
                new java.util.IdentityHashMap<>();
        try {
            for (KernelInput input : inputs)
                owners.computeIfAbsent(input, DeviceTreeScanSmoke::prepare);
            FdtBlob base = select(owners.get(view.baseChild().input()), view.baseChild());
            if (view instanceof DeviceTreeView.Base)
                return AndroidKernelExtractors.scanDeviceTree(base, sink);
            DeviceTreeView.Overlay overlay = (DeviceTreeView.Overlay) view;
            List<FdtBlob> overlays =
                    overlay.overlays().stream()
                            .map(child -> select(owners.get(child.input()), child))
                            .collect(
                                    Collectors.collectingAndThen(
                                            Collectors.toList(), Collections::unmodifiableList));
            return AndroidKernelExtractors.scanDeviceTree(base, overlays, sink);
        } finally {
            java.util.ArrayList<PreparedResources> opened =
                    new java.util.ArrayList<>(owners.values());
            for (int i = opened.size() - 1; i >= 0; i--)
                try {
                    opened.get(i).close();
                } catch (java.io.IOException failure) {
                    throw new IllegalStateException(failure);
                }
        }
    }

    /** Prepares a kernel input and returns its owned resources. */
    private static PreparedResources prepare(KernelInput input) {
        KernelSource source;
        if (input instanceof KernelInput.RawFdt raw) source = KernelSource.rawFdt(raw.source());
        else if (input instanceof KernelInput.VendorBoot vendor)
            source = KernelSource.vendorBoot(vendor.source());
        else if (input instanceof KernelInput.Dtbo dtbo) source = KernelSource.dtbo(dtbo.source());
        else if (input instanceof KernelInput.ElfWithDeviceTrees elf)
            source = KernelSource.elfWithDeviceTrees(elf.source());
        else throw new IllegalArgumentException("unsupported DeviceTree source");
        PreparationOutcome outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("preparation failed: " + outcome.getClass());
        return ready.resources();
    }

    /** Selects the FDT child from the prepared owner. */
    private static FdtBlob select(PreparedResources owner, DeviceTreeChild child) {
        return owner.resources().stream()
                .filter(FdtBlob.class::isInstance)
                .map(FdtBlob.class::cast)
                .filter(
                        blob ->
                                child.usesElfSpan()
                                        ? blob.origin().sourceOffset().toBits()
                                                        == child.elfOffset().toBits()
                                                && blob.size() == child.elfTotalSize().toBits()
                                        : blob.origin().sourceKind() == SourceKind.RAW_FDT
                                                || blob.childIndex().isPresent()
                                                        && blob.childIndex().getAsInt()
                                                                == child.childIndex())
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("selected FDT not prepared"));
    }

    /** Checks scan events, summary, source count, and optional path and node sequence. */
    private static void assertEvents(
            List<DeviceTreeRecord> events,
            AnalysisSummary summary,
            String expected,
            long sourceCount,
            String path,
            List<String> expectedNodes) {
        List<String> nodes =
                events.stream()
                        .filter(DeviceTreeRecord.Node.class::isInstance)
                        .map(DeviceTreeRecord.Node.class::cast)
                        .map(DeviceTreeRecord.Node::path)
                        .collect(Collectors.toList());
        if (!nodes.equals(expectedNodes)) throw new IllegalStateException("node order: " + nodes);
        int beginIndex = events.indexOf(property(events, path));
        if (beginIndex < 1 || !(events.get(beginIndex - 1) instanceof DeviceTreeRecord.Node))
            throw new IllegalStateException("property was not emitted after its node");
        List<DeviceTreeRecord.PropertyChunk> chunks =
                events.stream()
                        .filter(DeviceTreeRecord.PropertyChunk.class::isInstance)
                        .map(DeviceTreeRecord.PropertyChunk.class::cast)
                        .filter(chunk -> chunk.path().equals(path) && chunk.name().equals("model"))
                        .collect(Collectors.toList());
        if (chunks.size() != 1
                || chunks.get(0).propertyOffset().toBits() != 0
                || !chunkText(chunks.get(0).bytes()).equals(expected))
            throw new IllegalStateException("property bytes/order mismatch");
        if (summary.emittedRecordCount() != events.size()
                || summary.sourceCounts().get(SourceState.READY) != sourceCount)
            throw new IllegalStateException(
                    "summary did not match accepted events or selected sources");
    }

    /** Finds the property-begin event for the requested path. */
    private static DeviceTreeRecord.PropertyBegin property(
            List<DeviceTreeRecord> events, String path) {
        return events.stream()
                .filter(DeviceTreeRecord.PropertyBegin.class::isInstance)
                .map(DeviceTreeRecord.PropertyBegin.class::cast)
                .filter(event -> event.path().equals(path) && event.name().equals("model"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing model event at " + path));
    }

    /** Decodes a byte chunk as UTF-8 text. */
    private static String chunkText(ByteChunk chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Builds an FDT fixture with the requested model property. */
    private static byte[] fdt(String model) {
        ByteArrayOutputStream structure = new ByteArrayOutputStream();
        word(structure, 1);
        write(structure, text("\0"));
        align(structure);
        word(structure, 1);
        write(structure, text("board\0"));
        align(structure);
        word(structure, 3);
        word(structure, text(model).length);
        word(structure, 0);
        write(structure, text(model));
        align(structure);
        word(structure, 2);
        word(structure, 2);
        word(structure, 9);
        return image(structure.toByteArray(), text("model\0"));
    }

    /** Builds an overlay fixture that sets the requested value. */
    private static byte[] overlay(String value) {
        return overlay(value, "/board");
    }

    /** Builds an overlay fixture with an explicit target path. */
    private static byte[] overlay(String value, String target) {
        ByteArrayOutputStream structure = new ByteArrayOutputStream();
        word(structure, 1);
        write(structure, text("\0"));
        align(structure);
        word(structure, 1);
        write(structure, text("fragment@0\0"));
        align(structure);
        byte[] targetBytes = text(target + "\0");
        word(structure, 3);
        word(structure, targetBytes.length);
        word(structure, 0);
        write(structure, targetBytes);
        align(structure);
        word(structure, 1);
        write(structure, text("__overlay__\0"));
        align(structure);
        word(structure, 3);
        word(structure, text(value).length);
        word(structure, 12);
        write(structure, text(value));
        align(structure);
        word(structure, 2);
        word(structure, 2);
        word(structure, 2);
        word(structure, 9);
        return image(structure.toByteArray(), text("target-path\0model\0"));
    }

    /** Assembles an FDT image from its structure and strings blocks. */
    private static byte[] image(byte[] structure, byte[] strings) {
        int structureOffset = 56, stringsOffset = structureOffset + structure.length;
        int total = stringsOffset + strings.length;
        return ByteBuffer.allocate(total)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(0xd00dfeed)
                .putInt(total)
                .putInt(structureOffset)
                .putInt(stringsOffset)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(strings.length)
                .putInt(structure.length)
                .putLong(0)
                .putLong(0)
                .put(structure)
                .put(strings)
                .array();
    }

    /** Pads the output to the required four-byte boundary. */
    private static void align(ByteArrayOutputStream out) {
        while ((out.size() & 3) != 0) out.write(0);
    }

    /** Writes a 32-bit big-endian word to the output. */
    private static void word(ByteArrayOutputStream out, int value) {
        write(out, ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array());
    }

    /** Appends the supplied bytes to the output stream. */
    private static void write(ByteArrayOutputStream out, byte[] bytes) {
        out.write(bytes, 0, bytes.length);
    }

    /** Encodes text as a NUL-terminated UTF-8 property value. */
    private static byte[] text(String value) {
        return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Wraps an FDT payload in a vendor boot image fixture. */
    private static byte[] vendorBoot(byte[] fdt) {
        byte[] result = new byte[8192 + fdt.length];
        writeAt(result, 0, text("VNDRBOOT"));
        putLe(result, 8, 3);
        putLe(result, 12, 4096);
        putLe(result, 24, 1);
        putLe(result, 2096, 2112);
        putLe(result, 2100, fdt.length);
        System.arraycopy(fdt, 0, result, 8192, fdt.length);
        return result;
    }

    /** Wraps an FDT payload in an overlay-container fixture. */
    private static byte[] overlayContainer(byte[] fdt) {
        byte[] result = new byte[64 + fdt.length];
        ByteBuffer out = ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN);
        out.putInt(0, 0xd7b7ab1e)
                .putInt(4, result.length)
                .putInt(8, 32)
                .putInt(12, 32)
                .putInt(16, 1)
                .putInt(20, 32)
                .putInt(24, 4096)
                .putInt(28, 0);
        out.putInt(32, fdt.length).putInt(36, 64).putInt(40, 7).putInt(44, 2);
        System.arraycopy(fdt, 0, result, 64, fdt.length);
        return result;
    }

    /** Embeds an FDT payload in an ELF fixture. */
    private static byte[] elf(byte[] fdt) {
        byte[] result = new byte[4096 + fdt.length];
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
                .putLong(72, 4096)
                .putLong(80, 0)
                .putLong(88, 0)
                .putLong(96, fdt.length)
                .putLong(104, fdt.length)
                .putLong(112, 4096);
        System.arraycopy(fdt, 0, result, 4096, fdt.length);
        return result;
    }

    /** Creates a byte-array artifact source. */
    private static ArtifactSource source(byte[] bytes) {
        return source(bytes, () -> {});
    }

    /** Creates a byte-array source that invokes the supplied action when closed. */
    private static ArtifactSource source(byte[] bytes, Runnable onClose) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the byte-array size. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads the requested byte-array range. */
                    @Override
                    public ByteChunk readFully(long offset, int length) {
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Invokes the configured close action for the source. */
                    @Override
                    public void close() {
                        onClose.run();
                    }
                };
    }

    /** Writes a 32-bit little-endian integer at the requested byte offset. */
    private static void putLe(byte[] bytes, int offset, int value) {
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(offset, value);
    }

    /** Copies bytes into the requested destination offset. */
    private static void writeAt(byte[] bytes, int offset, byte[] value) {
        System.arraycopy(value, 0, bytes, offset, value.length);
    }
}
