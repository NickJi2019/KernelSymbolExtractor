/*
 * Compares prepared device-tree records against an independent oracle ledger.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Public prepared-scan comparison against the independent DTC/libfdt FDT ledger. */
final class PreparedDeviceTreeOracleTest {
    private static final String DEFAULT_FIXTURE =
            "/Users/nickji/Downloads/ghostlock-kse-caller-parity-fixtures";
    private static final Path VENDOR_BOOT =
            Path.of(
                    "/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img-complete-2026-12-04/images/vendor_boot.img");
    private static final Path DTBO =
            Path.of(
                    "/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img-complete-2026-12-04/images/dtbo.img");
    private static final Path ELF =
            Path.of(
                    "/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img-complete-2026-12-04/images/bootloader_X_BOOT_SM8550_LA1_1_U_110_X-FLASH-ALL-25B1_segments/xbl_config.img");
    private static final String VENDOR_SHA =
            "3d36db28b21ad097379b5d90b047a41e959b2f4f6b07a1b93ec7948a469e6b74";
    private static final String DTBO_SHA =
            "7e4e0bc9199f2a26c52c0c1081b95a2c5e151cc2949cb4d4fd4f055c9a66f77d";
    private static final String ELF_SHA =
            "79d535f4228e01ff76b38154bbe350da1d89fedcdf05bbe1efe66e19846d0dca";
    private static final String ORACLE_EXPORT =
            """
            import base64,gzip,json,sys
            def b(s): return base64.urlsafe_b64encode(s.encode()).decode().rstrip('=')
            with gzip.open(sys.argv[1], 'rt', encoding='utf-8') as f:
                for line in f:
                    r=json.loads(line)
                    print('H\\t'+b(r['selector'])+'\\t'+str(r['root_offset'])+'\\t'+str(r['declared_bytes'])+'\\t'+r['raw_fdt_sha256']+'\\t'+str(r['expected_source_count'])+'\\t'+str(r['node_count'])+'\\t'+str(r['property_count'])+'\\t'+str(len(r['reg_tuples']))+'\\t'+str(len(r['reg_unavailable']))+'\\t'+r['position_basis'])
                    for n in r['nodes']:
                        print('N\\t'+b(n['path'])+'\\t'+str(n['token_offset'])+'\\t'+str(n['root_token_offset']))
                    for p in r['properties']:
                        print('P\\t'+b(p['node_path'])+'\\t'+b(p['name'])+'\\t'+str(p['leaf_value_offset'])+'\\t'+str(p['root_value_offset'])+'\\t'+str(p['value_length'])+'\\t'+p['value_sha256'])
                    for t in r['reg_tuples']:
                        print('T\\t'+b(t['node_path'])+'\\t'+str(t['tuple_index'])+'\\t'+str(t['address_cells'])+'\\t'+str(t['size_cells'])+'\\t'+str(t['leaf_value_offset'])+'\\t'+str(t['root_value_offset'])+'\\t'+str(t['stride'])+'\\t'+t['tuple_sha256'])
                    for u in r['reg_unavailable']:
                        print('U\\t'+b(u['node_path'])+'\\t'+u['reason']+'\\t'+str(u['leaf_value_offset'])+'\\t'+str(u['root_value_offset'])+'\\t'+str(u['value_length']))
            """;

    /** Checks records for one selected child against the oracle and source bytes. */
    private static void verifySelected(
            Oracle oracle, FdtBlob blob, KernelSource root, DeviceTreeChild selected)
            throws Exception {
        assertSame(root, blob.origin().root(), oracle.selector);
        assertEquals(oracle.rootOffset, blob.origin().sourceOffset().toBits(), oracle.selector);
        assertEquals(oracle.bytes, blob.size(), oracle.selector);
        assertEquals(oracle.sha, sha256(blob), oracle.selector);
        Verifier verifier = new Verifier(oracle, false);
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scanDeviceTree(blob, verifier);
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome, oracle.selector);
        AnalysisSummary summary = ((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report();
        verifier.finish();
        assertEquals(
                oracle.sourceCount, summary.sourceCounts().get(SourceState.READY), oracle.selector);
        assertEquals(verifier.events, summary.emittedRecordCount(), oracle.selector);

        PropertyExpected property = oracle.properties.get(0);
        FactQuery.DeviceTreeProperty query =
                FactQuery.deviceTreeProperty(
                        DeviceTreeView.base(selected), property.path(), property.name());
        ExtractionOutcome<CombinedFactReport> typed =
                KernelExtractors.analyzer()
                        .analyzePrepared(
                                AnalysisRequest.of(query),
                                List.of(),
                                java.util.Map.of(),
                                java.util.Map.of(selected, blob),
                                List.of());
        assertInstanceOf(ExtractionOutcome.Completed.class, typed, oracle.selector);
        FactResult<?> result =
                ((ExtractionOutcome.Completed<CombinedFactReport>) typed).report().result(query);
        assertEquals(FactState.VALUE, result.state(), oracle.selector);
        FactValue.DeviceTreePropertyValue value =
                assertInstanceOf(
                        FactValue.DeviceTreePropertyValue.class,
                        result.candidates().get(0).value(),
                        oracle.selector);
        assertEquals(
                property.sha(),
                HexFormat.of().formatHex(digest().digest(value.bytes())),
                oracle.selector);
        EvidenceLocation.ViewAndLeaf location =
                assertInstanceOf(
                        EvidenceLocation.ViewAndLeaf.class,
                        result.candidates().get(0).evidence().get(0).location(),
                        oracle.selector);
        EvidenceLocation.ArtifactByteRange leaf =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.leafLocation());
        EvidenceLocation.ArtifactByteRange view =
                assertInstanceOf(EvidenceLocation.ArtifactByteRange.class, location.viewLocation());
        assertEquals(property.leaf(), view.offset().toBits(), oracle.selector);
        assertEquals(property.root(), leaf.offset().toBits(), oracle.selector);
        assertEquals(property.length(), view.length().toBits(), oracle.selector);
        assertEquals(view.length(), leaf.length(), oracle.selector);
    }

    /** Checks composite base and overlay records against the oracle. */
    private static void verifyComposite(
            Oracle oracle,
            FdtBlob base,
            FdtBlob overlay,
            KernelSource vendorRoot,
            KernelSource dtboRoot)
            throws Exception {
        assertEquals(4, oracle.sourceCount);
        assertEquals(vendorRoot, base.origin().root());
        assertEquals(dtboRoot, overlay.origin().root());
        Verifier verifier = new Verifier(oracle, true);
        ArrayList<DeviceTreeRecord> preparedRecords = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scanDeviceTree(
                        base,
                        List.of(overlay),
                        record -> {
                            verifier.accept(record);
                            preparedRecords.add(record);
                        });
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome, oracle.selector);
        AnalysisSummary summary = ((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report();
        verifier.finish();
        assertEquals(oracle.sourceCount, summary.sourceCounts().get(SourceState.READY));
        assertEquals(verifier.events, summary.emittedRecordCount());

        KernelInput legacyBase = TestSources.inputVendorBoot(vendorRoot);
        KernelInput legacyOverlay = TestSources.inputDtbo(dtboRoot);
        ArrayList<DeviceTreeRecord> legacyRecords = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> legacyOutcome =
                LegacyDeviceTreeScanTestAccess.scan(
                        DeviceTreeView.overlay(
                                DeviceTreeChild.index(legacyBase, 0),
                                List.of(DeviceTreeChild.index(legacyOverlay, 0))),
                        List.of(legacyBase, legacyOverlay),
                        legacyRecords::add);
        assertInstanceOf(
                ExtractionOutcome.Completed.class, legacyOutcome, "legacy F1 " + oracle.selector);
        assertEquals(
                recordSignatures(legacyRecords),
                recordSignatures(preparedRecords),
                "prepared scan must preserve the legacy F1 event order and leaf provenance");
    }

    /** Converts device-tree records to stable signatures for comparison. */
    private static List<String> recordSignatures(List<DeviceTreeRecord> records) {
        return records.stream()
                .map(
                        record -> {
                            if (record instanceof DeviceTreeRecord.Node node)
                                return "N|"
                                        + node.path()
                                        + "|"
                                        + locationSignature(node.location());
                            if (record instanceof DeviceTreeRecord.PropertyBegin begin)
                                return "P|"
                                        + begin.path()
                                        + "|"
                                        + begin.name()
                                        + "|"
                                        + begin.byteLength().toBits()
                                        + "|"
                                        + locationSignature(begin.location());
                            if (record instanceof DeviceTreeRecord.PropertyChunk chunk)
                                return "C|"
                                        + chunk.path()
                                        + "|"
                                        + chunk.name()
                                        + "|"
                                        + chunk.propertyOffset().toBits()
                                        + "|"
                                        + chunk.bytes().remaining()
                                        + "|"
                                        + HexFormat.of()
                                                .formatHex(digest().digest(bytes(chunk.bytes())));
                            if (record instanceof DeviceTreeRecord.RegTupleBegin begin)
                                return "T|"
                                        + begin.path()
                                        + "|"
                                        + begin.tupleIndex().toBits()
                                        + "|"
                                        + begin.addressCells()
                                        + "|"
                                        + begin.sizeCells()
                                        + "|"
                                        + begin.byteLength().toBits()
                                        + "|"
                                        + locationSignature(begin.location());
                            if (record instanceof DeviceTreeRecord.RegTupleChunk chunk)
                                return "Q|"
                                        + chunk.path()
                                        + "|"
                                        + chunk.tupleIndex().toBits()
                                        + "|"
                                        + chunk.tupleOffset().toBits()
                                        + "|"
                                        + chunk.bytes().remaining()
                                        + "|"
                                        + HexFormat.of()
                                                .formatHex(digest().digest(bytes(chunk.bytes())));
                            DeviceTreeRecord.RegTupleUnavailable unavailable =
                                    (DeviceTreeRecord.RegTupleUnavailable) record;
                            return "U|"
                                    + unavailable.path()
                                    + "|"
                                    + unavailable.reason().value()
                                    + "|"
                                    + locationSignature(unavailable.location());
                        })
                .toList();
    }

    /** Copies the bytes represented by a chunk. */
    private static byte[] bytes(ByteBuffer chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    /** Builds a stable signature for a device-tree location. */
    private static String locationSignature(DeviceTreeLocation location) {
        DeviceTreeChild child = location.leaf();
        String selector =
                child.usesElfSpan()
                        ? child.elfOffset().toBits() + ":" + child.elfTotalSize().toBits()
                        : String.valueOf(child.childIndex());
        return child.input().getClass().getSimpleName()
                + ":"
                + selector
                + ":"
                + location.leafViewOffset().toBits()
                + ":"
                + location.rootOffset().toBits()
                + ":"
                + location.sourceByteLength().toBits()
                + ":"
                + location.recipeCode().value();
    }

    /** Loads oracle entries from the independent ledger file. */
    private static List<Oracle> exportOracle(Path ledger) throws Exception {
        Path output = Files.createTempFile("a3d-oracle-", ".tsv");
        try {
            Process process =
                    new ProcessBuilder("python3", "-c", ORACLE_EXPORT, ledger.toString())
                            .redirectOutput(output.toFile())
                            .redirectError(ProcessBuilder.Redirect.INHERIT)
                            .start();
            assertEquals(0, process.waitFor(), "independent ledger TSV export");
            ArrayList<Oracle> rows = new ArrayList<>();
            Oracle current = null;
            try (BufferedReader reader = Files.newBufferedReader(output, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] f = line.split("\\t", -1);
                    switch (f[0]) {
                        case "H" -> {
                            current = new Oracle();
                            current.selector = unb64(f[1]);
                            current.rootOffset = Long.parseLong(f[2]);
                            current.bytes = Long.parseLong(f[3]);
                            current.sha = f[4];
                            current.sourceCount = Long.parseLong(f[5]);
                            current.nodeCount = Long.parseLong(f[6]);
                            current.propertyCount = Long.parseLong(f[7]);
                            current.tupleCount = Long.parseLong(f[8]);
                            current.unavailableCount = Long.parseLong(f[9]);
                            current.positionBasis = f[10];
                            rows.add(current);
                        }
                        case "N" -> {
                            requireCurrent(current);
                            current.nodes.add(
                                    new NodeExpected(
                                            unb64(f[1]),
                                            Long.parseLong(f[2]),
                                            Long.parseLong(f[3])));
                        }
                        case "P" -> {
                            requireCurrent(current);
                            current.properties.add(
                                    new PropertyExpected(
                                            unb64(f[1]),
                                            unb64(f[2]),
                                            Long.parseLong(f[3]),
                                            Long.parseLong(f[4]),
                                            Long.parseLong(f[5]),
                                            f[6]));
                        }
                        case "T" -> {
                            requireCurrent(current);
                            current.tuples.add(
                                    new TupleExpected(
                                            unb64(f[1]),
                                            Long.parseLong(f[2]),
                                            Long.parseLong(f[3]),
                                            Long.parseLong(f[4]),
                                            Long.parseLong(f[5]),
                                            Long.parseLong(f[6]),
                                            Long.parseLong(f[7]),
                                            f[8]));
                        }
                        case "U" -> {
                            requireCurrent(current);
                            current.unavailable.add(
                                    new UnavailableExpected(
                                            unb64(f[1]),
                                            f[2],
                                            Long.parseLong(f[3]),
                                            Long.parseLong(f[4]),
                                            Long.parseLong(f[5])));
                        }
                        default -> fail("unknown oracle row " + f[0]);
                    }
                }
            }
            return rows;
        } finally {
            Files.deleteIfExists(output);
        }
    }

    /** Ensures the current oracle entry is available before verification. */
    private static void requireCurrent(Oracle current) {
        assertNotNull(current);
    }

    /** Decodes a base64 ledger field as text. */
    private static String unb64(String value) {
        return new String(
                Base64.getUrlDecoder().decode(value + "=".repeat((4 - value.length() % 4) % 4)),
                StandardCharsets.UTF_8);
    }

    /** Creates a SHA-256 message digest. */
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Adds a byte chunk to the supplied digest. */
    private static void update(MessageDigest digest, ByteBuffer chunk) {
        ByteBuffer bytes = chunk.asReadOnlyBuffer();
        digest.update(bytes);
    }

    /** Returns FDT blobs owned by the prepared resources. */
    private static List<FdtBlob> blobs(PreparedResources owner) {
        return owner.resources().stream()
                .filter(FdtBlob.class::isInstance)
                .map(FdtBlob.class::cast)
                .toList();
    }

    /** Finds the blob at the requested index. */
    private static FdtBlob findIndex(List<FdtBlob> blobs, int index) {
        return blobs.stream()
                .filter(
                        blob ->
                                blob.childIndex().isPresent()
                                        && blob.childIndex().getAsInt() == index)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing prepared FDT selector " + index));
    }

    /** Prepares a kernel source and returns its owned resources. */
    private static PreparedResources ready(KernelSource source) {
        PreparationOutcome outcome = KernelResources.prepare(source);
        assertInstanceOf(PreparationOutcome.Ready.class, outcome, source.kind().toString());
        return ((PreparationOutcome.Ready) outcome).resources();
    }

    /** Creates an artifact source backed by a file path. */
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

                /** Reads bytes from the file source at the requested range. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    if (offset < 0 || length < 1 || offset > size || length > size - offset)
                        throw new IOException("range");
                    ByteBuffer buffer = ByteBuffer.allocate(length);
                    while (buffer.hasRemaining()) {
                        int count = channel.read(buffer, offset + buffer.position());
                        if (count < 0) throw new IOException("short read");
                        if (count == 0) continue;
                    }
                    buffer.flip();
                    return ModelSupport.copyBytes(buffer.asReadOnlyBuffer());
                }

                /** Closes the file-backed artifact source. */
                @Override
                public void close() throws IOException {
                    channel.close();
                }
            };
        };
    }

    /** Computes the SHA-256 digest of a file. */
    private static String sha256(Path path) throws Exception {
        MessageDigest digest = digest();
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0)
                if (count > 0) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Computes the SHA-256 digest of an FDT blob. */
    private static String sha256(FdtBlob blob) throws Exception {
        MessageDigest digest = digest();
        long offset = 0;
        while (offset < blob.size()) {
            int length = (int) Math.min(KernelResource.MAX_READ_BYTES, blob.size() - offset);
            digest.update(blob.readFully(offset, length).asReadOnlyBuffer());
            offset += length;
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Checks every prepared FDT selector against the independent A301 oracle ledger. */
    @Test
    void allA301PreparedFdtSelectorsMatchIndependentOracleLedger() throws Exception {
        Path fixtureRoot =
                Path.of(
                        System.getenv()
                                .getOrDefault("GHOSTLOCK_CALLER_PARITY_FIXTURES", DEFAULT_FIXTURE));
        Path ledger = fixtureRoot.resolve("a3d-oracle/selector-ledger.jsonl.gz");
        assumeTrue(
                Files.isRegularFile(ledger)
                        && Files.isRegularFile(VENDOR_BOOT)
                        && Files.isRegularFile(DTBO)
                        && Files.isRegularFile(ELF),
                "A3d external fixtures unavailable");
        List<Oracle> expected = exportOracle(ledger);
        assertEquals(29, expected.size());
        assertEquals(
                28,
                expected.stream().filter(row -> !row.selector.startsWith("composite:")).count());
        assertEquals(VENDOR_SHA, sha256(VENDOR_BOOT));
        assertEquals(DTBO_SHA, sha256(DTBO));
        assertEquals(ELF_SHA, sha256(ELF));

        KernelSource vendorSource = KernelSource.vendorBoot(VENDOR_BOOT);
        KernelSource dtboSource = KernelSource.dtbo(DTBO);
        KernelSource elfSource = KernelSource.elfWithDeviceTrees(ELF);
        PreparedResources vendorOwner = ready(TestSources.vendorBoot(vendorSource));
        PreparedResources dtboOwner = ready(TestSources.dtbo(dtboSource));
        PreparedResources elfOwner = ready(TestSources.elfWithDeviceTrees(elfSource));
        try {
            List<FdtBlob> vendor = blobs(vendorOwner),
                    dtbo = blobs(dtboOwner),
                    elf = blobs(elfOwner);
            int original = 0;
            for (Oracle oracle : expected) {
                if (oracle.selector.startsWith("composite:")) {
                    verifyComposite(oracle, vendor.get(0), dtbo.get(0), vendorSource, dtboSource);
                    continue;
                }
                FdtBlob blob;
                KernelSource root;
                if (oracle.selector.startsWith("vendor_boot child ")) {
                    int index =
                            Integer.parseInt(
                                    oracle.selector.substring("vendor_boot child ".length()));
                    blob = findIndex(vendor, index);
                    root = vendorSource;
                    verifySelected(
                            oracle,
                            blob,
                            root,
                            DeviceTreeChild.index(TestSources.inputVendorBoot(root), index));
                } else if (oracle.selector.startsWith("DTBO entry ")) {
                    int index = Integer.parseInt(oracle.selector.substring("DTBO entry ".length()));
                    blob = findIndex(dtbo, index);
                    root = dtboSource;
                    verifySelected(
                            oracle,
                            blob,
                            root,
                            DeviceTreeChild.index(TestSources.inputDtbo(root), index));
                } else {
                    int index =
                            Integer.parseInt(
                                    oracle.selector.substring("xbl_config ELF child ".length()));
                    blob =
                            elf.stream()
                                    .filter(
                                            item ->
                                                    item.origin().sourceOffset().toBits()
                                                            == oracle.rootOffset)
                                    .findFirst()
                                    .orElseThrow();
                    root = elfSource;
                    assertTrue(blob.origin().sourceLength().toBits() >= blob.size());
                    assertTrue(index >= 0);
                    verifySelected(
                            oracle,
                            blob,
                            root,
                            DeviceTreeChild.elfOffset(
                                    TestSources.inputElfWithDeviceTrees(root),
                                    UInt64.fromBits(oracle.rootOffset),
                                    UInt64.fromBits(blob.size())));
                }
                original++;
            }
            assertEquals(28, original);
            assertEquals(VENDOR_SHA, sha256(VENDOR_BOOT));
            assertEquals(DTBO_SHA, sha256(DTBO));
            assertEquals(ELF_SHA, sha256(ELF));
        } finally {
            elfOwner.close();
            dtboOwner.close();
            vendorOwner.close();
        }
    }

    /** Stores the expected path and leaf and root offsets for a node. */
    private record NodeExpected(String path, long leaf, long root) {}

    /** Stores expected property identity, offsets, length, and content digest. */
    private record PropertyExpected(
            String path, String name, long leaf, long root, long length, String sha) {}

    /** Stores expected tuple identity, cell counts, offsets, length, and digest. */
    private record TupleExpected(
            String path,
            long index,
            long addressCells,
            long sizeCells,
            long leaf,
            long root,
            long length,
            String sha) {}

    /** Stores expected unavailable-node metadata and its source location. */
    private record UnavailableExpected(
            String path, String reason, long leaf, long root, long length) {}

    /** Holds one independent oracle ledger entry and its expected records. */
    private static final class Oracle {
        final List<NodeExpected> nodes = new ArrayList<>();
        final List<PropertyExpected> properties = new ArrayList<>();
        final List<TupleExpected> tuples = new ArrayList<>();
        final List<UnavailableExpected> unavailable = new ArrayList<>();
        String selector, sha, positionBasis;
        long rootOffset, bytes, sourceCount, nodeCount, propertyCount, tupleCount, unavailableCount;
    }

    /** Validates emitted device-tree records against an oracle entry. */
    private static final class Verifier implements DeviceTreeRecordSink {
        private final Oracle oracle;
        private final boolean generatedPositions;
        private final Set<String> seenNodes = new HashSet<>();
        private final Set<String> seenProperties = new HashSet<>();
        private final Set<String> seenTuples = new HashSet<>();
        private final Set<String> seenUnavailable = new HashSet<>();
        long events;
        private int nodeIndex, propertyIndex, tupleIndex, unavailableIndex;
        private PropertyExpected activeProperty;
        private MessageDigest propertyDigest;
        private long propertyBytes;
        private TupleExpected activeTuple;
        private MessageDigest tupleDigest;
        private long tupleBytes;

        /** Creates a verifier for the oracle entry and generated-position mode. */
        Verifier(Oracle oracle, boolean generatedPositions) {
            this.oracle = oracle;
            this.generatedPositions = generatedPositions;
        }

        /** Accepts and validates one emitted device-tree record. */
        @Override
        public void accept(DeviceTreeRecord record) {
            events++;
            if (record instanceof DeviceTreeRecord.Node node) {
                NodeExpected expected;
                if (generatedPositions) {
                    expected =
                            oracle.nodes.stream()
                                    .filter(item -> item.path().equals(node.path()))
                                    .findFirst()
                                    .orElseThrow(
                                            () ->
                                                    new AssertionError(
                                                            "unexpected node " + node.path()));
                    assertTrue(seenNodes.add(node.path()), "duplicate node " + node.path());
                } else expected = oracle.nodes.get(nodeIndex);
                nodeIndex++;
                assertEquals(expected.path(), node.path());
                position(expected.leaf(), expected.root(), node.location());
            } else if (record instanceof DeviceTreeRecord.PropertyBegin begin) {
                PropertyExpected expected;
                String key = begin.path() + "\u0000" + begin.name();
                if (generatedPositions) {
                    expected =
                            oracle.properties.stream()
                                    .filter(
                                            item ->
                                                    item.path().equals(begin.path())
                                                            && item.name().equals(begin.name()))
                                    .findFirst()
                                    .orElseThrow(
                                            () -> new AssertionError("unexpected property " + key));
                    assertTrue(seenProperties.add(key), "duplicate property " + key);
                } else expected = oracle.properties.get(propertyIndex);
                propertyIndex++;
                assertEquals(expected.path(), begin.path());
                assertEquals(expected.name(), begin.name());
                assertEquals(expected.length(), begin.byteLength().toBits());
                position(expected.leaf(), expected.root(), begin.location());
                activeProperty = expected;
                propertyDigest = digest();
                propertyBytes = 0;
                if (expected.length() == 0) finishProperty();
            } else if (record instanceof DeviceTreeRecord.PropertyChunk chunk) {
                assertNotNull(activeProperty);
                assertEquals(activeProperty.path(), chunk.path());
                assertEquals(activeProperty.name(), chunk.name());
                assertEquals(propertyBytes, chunk.propertyOffset().toBits());
                update(propertyDigest, chunk.bytes());
                propertyBytes += chunk.bytes().remaining();
                if (propertyBytes == activeProperty.length()) finishProperty();
            } else if (record instanceof DeviceTreeRecord.RegTupleBegin begin) {
                TupleExpected expected;
                String key = begin.path() + "\u0000" + begin.tupleIndex().toBits();
                if (generatedPositions) {
                    expected =
                            oracle.tuples.stream()
                                    .filter(
                                            item ->
                                                    item.path().equals(begin.path())
                                                            && item.index()
                                                                    == begin.tupleIndex().toBits())
                                    .findFirst()
                                    .orElseThrow(
                                            () -> new AssertionError("unexpected tuple " + key));
                    assertTrue(seenTuples.add(key), "duplicate tuple " + key);
                } else expected = oracle.tuples.get(tupleIndex);
                tupleIndex++;
                assertEquals(expected.path(), begin.path());
                assertEquals(expected.index(), begin.tupleIndex().toBits());
                assertEquals(expected.addressCells(), begin.addressCells());
                assertEquals(expected.sizeCells(), begin.sizeCells());
                assertEquals(expected.length(), begin.byteLength().toBits());
                position(expected.leaf(), expected.root(), begin.location());
                activeTuple = expected;
                tupleDigest = digest();
                tupleBytes = 0;
            } else if (record instanceof DeviceTreeRecord.RegTupleChunk chunk) {
                assertNotNull(activeTuple);
                assertEquals(activeTuple.path(), chunk.path());
                assertEquals(tupleBytes, chunk.tupleOffset().toBits());
                update(tupleDigest, chunk.bytes());
                tupleBytes += chunk.bytes().remaining();
                if (tupleBytes == activeTuple.length()) finishTuple();
            } else if (record instanceof DeviceTreeRecord.RegTupleUnavailable unavailable) {
                UnavailableExpected expected;
                if (generatedPositions) {
                    expected =
                            oracle.unavailable.stream()
                                    .filter(item -> item.path().equals(unavailable.path()))
                                    .findFirst()
                                    .orElseThrow(
                                            () ->
                                                    new AssertionError(
                                                            "unexpected unavailable "
                                                                    + unavailable.path()));
                    assertTrue(
                            seenUnavailable.add(unavailable.path()),
                            "duplicate unavailable " + unavailable.path());
                } else expected = oracle.unavailable.get(unavailableIndex);
                unavailableIndex++;
                assertEquals(expected.path(), unavailable.path());
                assertEquals(expected.reason(), unavailable.reason().value());
                position(expected.leaf(), expected.root(), unavailable.location());
                assertEquals(expected.length(), unavailable.location().sourceByteLength().toBits());
            } else fail("unknown DeviceTree event " + record.getClass());
        }

        /** Checks the record position against expected leaf and root offsets. */
        private void position(long leaf, long root, DeviceTreeLocation location) {
            if (generatedPositions) return;
            assertEquals(leaf, location.leafViewOffset().toBits());
            assertEquals(root, location.rootOffset().toBits());
        }

        /** Finishes validation of the current property record. */
        private void finishProperty() {
            assertEquals(activeProperty.sha(), HexFormat.of().formatHex(propertyDigest.digest()));
            activeProperty = null;
            propertyDigest = null;
        }

        /** Finishes validation of the current tuple record. */
        private void finishTuple() {
            assertEquals(activeTuple.sha(), HexFormat.of().formatHex(tupleDigest.digest()));
            activeTuple = null;
            tupleDigest = null;
        }

        /** Checks that all expected records for the oracle entry were consumed. */
        void finish() {
            assertEquals(oracle.nodeCount, nodeIndex, oracle.selector);
            assertEquals(oracle.propertyCount, propertyIndex, oracle.selector);
            assertEquals(oracle.tupleCount, tupleIndex, oracle.selector);
            assertEquals(oracle.unavailableCount, unavailableIndex, oracle.selector);
            if (generatedPositions) {
                assertEquals(oracle.nodes.size(), seenNodes.size());
                assertEquals(oracle.properties.size(), seenProperties.size());
                assertEquals(oracle.tuples.size(), seenTuples.size());
                assertEquals(oracle.unavailable.size(), seenUnavailable.size());
            }
            assertNull(activeProperty);
            assertNull(activeTuple);
        }
    }
}
