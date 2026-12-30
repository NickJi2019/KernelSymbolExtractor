/*
 * Generates synthetic device-tree inputs and runs heap-profile scans against them.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Repeatable external-heap-dump harness. Test source only; never included in the engine artifact.
 */
public final class DeviceTreeHeapProfileMain {
    private static final int SMALL_GROUPS = 32_768;
    private static final int LARGE_GROUPS = 262_144;
    private static final int GROUP_DIGITS = 5;

    /** Prevents construction of the heap-profile command-line utility. */
    private DeviceTreeHeapProfileMain() {}

    /** Parses command-line arguments and runs fixture generation or scan mode. */
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("generate")) {
            generate(Path.of(args[1]));
            return;
        }
        if (args.length != 8 || !args[0].equals("scan")) {
            throw new IllegalArgumentException(
                    "generate <directory> | scan <raw|vendor> <file> "
                            + "<case> <node-total> <node-ratio> <barrier-file> <release-file>");
        }
        scan(args);
    }

    /** Generates the device-tree and container fixtures used by the profile scan. */
    private static void generate(Path directory) throws IOException {
        Files.createDirectories(directory);
        for (String scale : new String[] {"small", "large"}) {
            int groups = scale.equals("small") ? SMALL_GROUPS : LARGE_GROUPS;
            Path structure = Files.createTempFile(directory, "fdt-structure-", ".tmp");
            Path raw = directory.resolve("raw-" + scale + ".dtb");
            try {
                try (DataOutputStream out =
                        new DataOutputStream(
                                new BufferedOutputStream(
                                        Files.newOutputStream(
                                                structure,
                                                StandardOpenOption.TRUNCATE_EXISTING)))) {
                    writeFdtStructure(out, groups);
                }
                writeFdtFile(raw, structure, groups);
                Path vendor = directory.resolve("vendor-" + scale + ".img");
                writeVendorBoot(vendor, raw);
                System.out.printf(
                        Locale.ROOT,
                        "FIXTURE scale=%s groups=%d nodes=%d maxDepth=%d maxDirectSiblings=8 "
                                + "rawBytes=%d vendorBytes=%d raw=%s vendor=%s%n",
                        scale,
                        groups,
                        expectedNodes(groups),
                        GROUP_DIGITS + 1,
                        Files.size(raw),
                        Files.size(vendor),
                        raw,
                        vendor);
            } finally {
                Files.deleteIfExists(structure);
            }
        }
    }

    /** Writes a synthetic FDT structure containing the requested number of node groups. */
    private static void writeFdtStructure(DataOutputStream out, int groups) throws IOException {
        beginNode(out, "");
        property(out, 0, 2);
        property(out, 15, 1);
        int perBranch = groups / 8;
        if (perBranch * 8 != groups)
            throw new IllegalArgumentException("group count must divide by eight");
        for (int branch = 0; branch < 8; branch++) {
            beginNode(out, "b" + branch);
            emitPartition(out, perBranch, GROUP_DIGITS);
            word(out, 2);
        }
        word(out, 2); // FDT_END_NODE
        word(out, 9); // FDT_END
    }

    /** Emits one partition of leaf nodes using the requested remaining depth and name width. */
    private static void emitPartition(DataOutputStream out, int remaining, int digits)
            throws IOException {
        if (digits == 1) {
            for (int child = 0; child < remaining; child++) {
                beginNode(out, "item@" + child);
                property(out, 27, 1);
                property(out, 38, 1);
                word(out, 2);
            }
            return;
        }
        int capacity = powerOfEight(digits - 1);
        for (int child = 0; child < 8; child++) {
            int inChild = Math.min(capacity, Math.max(0, remaining - child * capacity));
            if (inChild == 0) break;
            beginNode(out, "b" + child);
            emitPartition(out, inChild, digits - 1);
            word(out, 2);
        }
    }

    /** Writes a complete FDT file from the supplied structure stream. */
    private static void writeFdtFile(Path target, Path structure, int groups) throws IOException {
        long structSize = Files.size(structure);
        byte[] strings =
                "#address-cells\0#size-cells\0compatible\0status\0"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        long offStruct = 56;
        long offStrings = offStruct + structSize;
        long total = offStrings + strings.length;
        try (OutputStream raw =
                        new BufferedOutputStream(
                                Files.newOutputStream(
                                        target,
                                        StandardOpenOption.CREATE,
                                        StandardOpenOption.TRUNCATE_EXISTING));
                DataOutputStream out = new DataOutputStream(raw)) {
            be32(out, 0xd00dfeed);
            be32(out, Math.toIntExact(total));
            be32(out, Math.toIntExact(offStruct));
            be32(out, Math.toIntExact(offStrings));
            be32(out, 40);
            be32(out, 17);
            be32(out, 16);
            be32(out, 0);
            be32(out, strings.length);
            be32(out, Math.toIntExact(structSize));
            out.write(new byte[16]); // empty reserve map terminator
            try (var input = Files.newInputStream(structure)) {
                input.transferTo(out);
            }
            out.write(strings);
        }
        if (groups <= 0) throw new IllegalArgumentException("groups must be positive");
    }

    /** Builds a vendor_boot container that carries the generated raw FDT payload. */
    private static void writeVendorBoot(Path target, Path rawFdt) throws IOException {
        int pageSize = 4096;
        int dtbOffset = pageSize;
        long total = dtbOffset + Files.size(rawFdt);
        try (FileChannel channel =
                FileChannel.open(
                        target,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE)) {
            ByteBuffer header = ByteBuffer.allocate(dtbOffset).order(ByteOrder.LITTLE_ENDIAN);
            header.put("VNDRBOOT".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            header.putInt(3).putInt(pageSize);
            header.position(2096).putInt(2112).putInt(Math.toIntExact(Files.size(rawFdt)));
            header.flip();
            writeFully(channel, header, 0);
            try (FileChannel source = FileChannel.open(rawFdt, StandardOpenOption.READ)) {
                long position = 0;
                while (position < source.size())
                    position +=
                            source.transferTo(
                                    position,
                                    source.size() - position,
                                    channel.position(dtbOffset + position));
            }
            if (channel.size() != total) throw new IOException("vendor_boot size mismatch");
        }
    }

    /** Runs the analyzer scan and reports heap-profile measurements for the selected inputs. */
    private static void scan(String[] args) throws Exception {
        String kind = args[1];
        Path inputPath = Path.of(args[2]);
        String caseName = args[3];
        long totalNodes = Long.parseLong(args[4]);
        double ratio = Double.parseDouble(args[5]);
        Path barrierFile = Path.of(args[6]);
        Path releaseFile = Path.of(args[7]);
        long targetNodes = Math.max(1, (long) Math.floor(totalNodes * ratio));
        KernelInput input =
                kind.equals("raw")
                        ? TestSources.inputRawFdt(fileSource(inputPath))
                        : TestSources.inputVendorBoot(fileSource(inputPath));
        DeviceTreeChild child = DeviceTreeChild.index(input, 0);
        AtomicLong nodes = new AtomicLong();
        AtomicLong events = new AtomicLong();
        AtomicLong properties = new AtomicLong();
        AtomicLong chunks = new AtomicLong();
        String[] activePath = new String[1];
        boolean[] barrierCaptured = {false};
        ExtractionOutcome<?> outcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.base(child),
                        java.util.List.of(input),
                        record -> {
                            events.incrementAndGet();
                            if (record instanceof DeviceTreeRecord.Node node) {
                                activePath[0] = node.path();
                                long currentNodes = nodes.incrementAndGet();
                                if (!barrierCaptured[0]
                                        && currentNodes >= targetNodes
                                        && activePath[0].contains("/item@")) {
                                    barrierCaptured[0] = true;
                                    Files.writeString(
                                            barrierFile,
                                            "case="
                                                    + caseName
                                                    + "\n"
                                                    + "pid="
                                                    + ProcessHandle.current().pid()
                                                    + "\n"
                                                    + "time="
                                                    + Instant.now()
                                                    + "\n"
                                                    + "nodeRatioTarget="
                                                    + ratio
                                                    + "\n"
                                                    + "nodeCount="
                                                    + currentNodes
                                                    + "\n"
                                                    + "nodeTotal="
                                                    + totalNodes
                                                    + "\n"
                                                    + "nodeRatioActual="
                                                    + ((double) currentNodes / totalNodes)
                                                    + "\n"
                                                    + "eventCount="
                                                    + events.get()
                                                    + "\n"
                                                    + "propertyCount="
                                                    + properties.get()
                                                    + "\n"
                                                    + "chunkCount="
                                                    + chunks.get()
                                                    + "\n"
                                                    + "activePath="
                                                    + activePath[0]
                                                    + "\n"
                                                    + "depth="
                                                    + depth(activePath[0])
                                                    + "\n"
                                                    + "activeSiblingOrdinal="
                                                    + siblingOrdinal(activePath[0])
                                                    + "\n"
                                                    + "activeSiblingTotal=8\nphase=node\n");
                                    while (!Files.exists(releaseFile)) Thread.sleep(25);
                                }
                            } else if (record instanceof DeviceTreeRecord.PropertyBegin) {
                                properties.incrementAndGet();
                            } else if (record instanceof DeviceTreeRecord.PropertyChunk
                                    || record instanceof DeviceTreeRecord.RegTupleChunk) {
                                chunks.incrementAndGet();
                            }
                        });
        System.out.printf(
                Locale.ROOT,
                "RESULT case=%s outcome=%s nodes=%d events=%d "
                        + "properties=%d chunks=%d retainedSinkRecords=0%n",
                caseName,
                outcome.getClass().getSimpleName(),
                nodes.get(),
                events.get(),
                properties.get(),
                chunks.get());
        if (!(outcome instanceof ExtractionOutcome.Completed<?>))
            throw new IllegalStateException("scan did not complete: " + outcome);
    }

    /** Opens a file as a closeable, random-access artifact source. */
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
            long size = channel.size();
            return new ArtifactSource.ReadLease() {
                /** Returns the file source size. */
                @Override
                public long size() {
                    return size;
                }

                /** Reads a bounded byte range from the file source at the requested offset. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    if (offset < 0
                            || length < 1
                            || length > KernelResource.MAX_READ_BYTES
                            || offset > size
                            || length > size - offset)
                        throw new IOException("read outside file-backed lease");
                    ByteBuffer buffer = ByteBuffer.allocate(length);
                    while (buffer.hasRemaining()) {
                        int count = channel.read(buffer, offset + buffer.position());
                        if (count < 0) throw new IOException("unexpected EOF");
                    }
                    buffer.flip();
                    return ModelSupport.copyBytes(buffer.asReadOnlyBuffer());
                }

                /** Closes the file channel owned by this source. */
                @Override
                public void close() throws IOException {
                    channel.close();
                }
            };
        };
    }

    /** Computes the number of nodes expected in the generated grouped tree. */
    private static long expectedNodes(int groups) {
        return 8 * countNodes(groups / 8, GROUP_DIGITS)
                + 9; // root plus eight equal first-level branches
    }

    /** Counts leaves and ancestor nodes for the requested branching depth. */
    private static long countNodes(int leaves, int digits) {
        if (digits == 1) return leaves;
        int capacity = powerOfEight(digits - 1);
        long count = 0;
        for (int child = 0; child < 8; child++) {
            int inChild = Math.min(capacity, Math.max(0, leaves - child * capacity));
            if (inChild == 0) break;
            count += 1 + countNodes(inChild, digits - 1);
        }
        return count;
    }

    /** Returns the number of path components in a node path. */
    private static int depth(String path) {
        if (path.equals("/")) return 0;
        return (int) path.chars().filter(ch -> ch == '/').count();
    }

    /** Returns the sibling index encoded by the final path component. */
    private static int siblingOrdinal(String path) {
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        int at = name.lastIndexOf('@');
        return at >= 0 && at + 1 < name.length() && Character.isDigit(name.charAt(at + 1))
                ? name.charAt(at + 1) - '0'
                : 0;
    }

    /** Computes eight raised to the supplied exponent for fixture sizing. */
    private static int powerOfEight(int exponent) {
        int value = 1;
        for (int i = 0; i < exponent; i++) value = Math.multiplyExact(value, 8);
        return value;
    }

    /** Writes an FDT begin-node token and its terminated node name. */
    private static void beginNode(DataOutputStream out, String name) throws IOException {
        word(out, 1);
        byte[] bytes = name.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.write(bytes);
        out.writeByte(0);
        while ((bytes.length + 1) % 4 != 0) {
            out.writeByte(0);
            bytes = appendZero(bytes);
        }
    }

    /** Returns a copy of the byte array with one trailing zero byte. */
    private static byte[] appendZero(byte[] value) {
        byte[] next = new byte[value.length + 1];
        System.arraycopy(value, 0, next, 0, value.length);
        return next;
    }

    /** Writes an FDT property token with the supplied name offset and cell value. */
    private static void property(DataOutputStream out, int nameOffset, int value)
            throws IOException {
        word(out, 3);
        byte[] bytes =
                nameOffset == 27
                        ? new byte[] {
                            'o', 'r', 'g', '.', 'e', 'x', 'a', 'm', 'p', 'l', 'e', ',', 'h', 'e',
                            'a', 'p', 0
                        }
                        : nameOffset == 38 ? new byte[] {'o', 'k', 'a', 'y', 0} : null;
        be32(out, bytes == null ? 4 : bytes.length);
        be32(out, nameOffset);
        if (bytes == null) be32(out, value);
        else {
            out.write(bytes);
            while (bytes.length % 4 != 0) {
                out.writeByte(0);
                bytes = appendZero(bytes);
            }
        }
    }

    /** Writes a four-byte FDT structure word. */
    private static void word(DataOutputStream out, int value) throws IOException {
        be32(out, value);
    }

    /** Writes a 32-bit integer in big-endian order. */
    private static void be32(DataOutputStream out, int value) throws IOException {
        out.writeInt(value);
    }

    /** Writes the buffer fully to the file channel at the requested position. */
    private static void writeFully(FileChannel channel, ByteBuffer buffer, long position)
            throws IOException {
        while (buffer.hasRemaining()) position += channel.write(buffer, position);
    }
}
