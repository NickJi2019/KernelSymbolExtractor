/*
 * Provides a repeatable symbol-scan timing runner for sample kernel resources.
 */

package io.github.nickji2019.kernelsymbolextractor.sample;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolRecord;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;

/** Direct-process performance runner; compiled only with the Java consumer test sources. */
public final class SymbolScanPerfRunner {
    /** Prevents instantiation of the performance runner utility. */
    private SymbolScanPerfRunner() {}

    /** Runs symbol and text-anchor scans for the configured sample artifacts. */
    public static void main(String[] args) throws Exception {
        if (args.length != 9) {
            throw new IllegalArgumentException(
                    "usage: <android-boot|arm64-image> <path> "
                            + "<sha256> <expected-format> <exact|a301-neighbor-before|text-relative-exact> "
                            + "<expected-name> <expected-unsigned-hex-address> <warmups> <iterations>");
        }
        String inputKind = args[0];
        Path path = Path.of(args[1]).toAbsolutePath().normalize();
        String expectedSha256 = args[2].toLowerCase();
        DetectedFormat expectedFormat = DetectedFormat.valueOf(args[3]);
        String selectionKind = args[4];
        String expectedName = args[5];
        long expectedAddress = Long.parseUnsignedLong(args[6], 16);
        int warmups = Integer.parseInt(args[7]);
        int iterations = Integer.parseInt(args[8]);
        if (warmups < 0 || iterations < 5) {
            throw new IllegalArgumentException("warmups must be >= 0 and iterations >= 5");
        }

        long inputSize = java.nio.file.Files.size(path);
        String beforeHash = sha256(path);
        if (!beforeHash.equals(expectedSha256)) {
            throw new IllegalStateException(
                    "input SHA-256 mismatch: expected=" + expectedSha256 + " actual=" + beforeHash);
        }
        KernelSource source =
                switch (inputKind) {
                    case "android-boot" -> KernelSource.androidBoot(fileSource(path));
                    case "arm64-image" -> KernelSource.arm64Image(fileSource(path));
                    default ->
                            throw new IllegalArgumentException(
                                    "unsupported input kind: " + inputKind);
                };
        PreparationOutcome prepared = KernelResources.prepare(source);
        if (!(prepared instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("symbol input preparation failed: " + prepared);
        try (PreparedResources owner = ready.resources()) {
            KernelResource input =
                    owner.resources().stream()
                            .filter(
                                    resource ->
                                            resource instanceof Arm64Image
                                                    || resource instanceof SymbolText
                                                    || resource instanceof ElfSymbolTable)
                            .findFirst()
                            .orElseThrow();
            SymbolSelection selection =
                    switch (selectionKind) {
                        case "exact" ->
                                new SymbolSelection.ExactName(expectedName, SymbolFilter.any());
                        case "text-relative-exact" ->
                                new SymbolSelection.ExactName(expectedName, SymbolFilter.any());
                        case "a301-neighbor-before" ->
                                new SymbolSelection.Neighbor(
                                        UInt64.fromBits(46_412_801L),
                                        AddressSpace.TEXT_RELATIVE,
                                        SymbolNeighborDirection.BEFORE,
                                        SymbolFilter.any());
                        default ->
                                throw new IllegalArgumentException(
                                        "unsupported selection: " + selectionKind);
                    };
            boolean relativeExpected =
                    selectionKind.equals("a301-neighbor-before")
                            || selectionKind.equals("text-relative-exact");
            long expectedBaseAddress =
                    relativeExpected ? scanTextAnchor(input, inputSize, expectedFormat) : 0L;
            long expectedSelectedAddress =
                    relativeExpected ? expectedBaseAddress + expectedAddress : expectedAddress;

            System.out.printf(
                    "input kind=%s bytes=%d sha256=%s selection=%s "
                            + "expectedName=%s expectedAddress=0x%s referenceAddress=0x%s warmups=%d iterations=%d%n",
                    inputKind,
                    inputSize,
                    beforeHash,
                    selectionKind,
                    expectedName,
                    Long.toUnsignedString(expectedAddress, 16),
                    Long.toUnsignedString(expectedBaseAddress, 16),
                    warmups,
                    iterations);
            for (int i = 0; i < warmups; i++) {
                scanOnce(
                        input,
                        selection,
                        expectedName,
                        expectedSelectedAddress,
                        inputSize,
                        expectedFormat);
            }

            long[] durations = new long[iterations];
            for (int i = 0; i < iterations; i++) {
                durations[i] =
                        scanOnce(
                                input,
                                selection,
                                expectedName,
                                expectedSelectedAddress,
                                inputSize,
                                expectedFormat);
                System.out.printf("sample=%d elapsed_ns=%d%n", i + 1, durations[i]);
            }
            String afterHash = sha256(path);
            if (!beforeHash.equals(afterHash) || java.nio.file.Files.size(path) != inputSize) {
                throw new IllegalStateException("input changed during measurement");
            }
            java.util.Arrays.sort(durations);
            System.out.printf(
                    "summary iterations=%d min_ns=%d median_ns=%d max_ns=%d "
                            + "input_sha256=%s bytes=%d%n",
                    iterations,
                    durations[0],
                    durations[durations.length / 2],
                    durations[durations.length - 1],
                    afterHash,
                    inputSize);
        }
    }

    /**
     * Scans for one expected symbol and returns the measured elapsed time after validating the
     * result.
     */
    private static long scanOnce(
            KernelResource input,
            SymbolSelection selection,
            String expectedName,
            long expectedAddress,
            long inputSize,
            DetectedFormat expectedFormat) {
        ArrayList<SymbolRecord> matches = new ArrayList<>(1);
        KernelRecord.SourceEnd[] sourceEnd = new KernelRecord.SourceEnd[1];
        KernelRecord.ProviderEnd[] providerEnd = new KernelRecord.ProviderEnd[1];
        KernelRecordSink sink =
                event -> {
                    if (event instanceof KernelRecord.SymbolMatch match)
                        matches.add(match.record());
                    else if (event instanceof KernelRecord.SourceEnd end) sourceEnd[0] = end;
                    else if (event instanceof KernelRecord.ProviderEnd end) providerEnd[0] = end;
                };

        long started = System.nanoTime();
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scanSymbols(input, selection, sink);
        long elapsed = System.nanoTime() - started;

        if (!(outcome instanceof ExtractionOutcome.Completed<?>)) {
            throw new IllegalStateException(
                    "scan did not complete: " + outcome.getClass().getSimpleName());
        }
        if (sourceEnd[0] == null || sourceEnd[0].state() != SourceState.READY) {
            throw new IllegalStateException("source did not reach READY");
        }
        if (sourceEnd[0].format() != expectedFormat
                || sourceEnd[0].sourceByteCount().toBits() != inputSize) {
            throw new IllegalStateException(
                    "source metadata mismatch: format="
                            + sourceEnd[0].format()
                            + " bytes="
                            + sourceEnd[0].sourceByteCount());
        }
        if (expectedFormat == DetectedFormat.GZIP
                && (sourceEnd[0].conversionSteps().size() != 1
                        || sourceEnd[0].conversionSteps().get(0).operation()
                                != ArtifactConversionOperation.GZIP_DECOMPRESS)) {
            throw new IllegalStateException("gzip source did not report one decompression step");
        }
        if (providerEnd[0] == null
                || providerEnd[0].terminal() != ProviderTerminalState.COMPLETED) {
            throw new IllegalStateException("provider did not complete");
        }
        if (matches.size() != 1)
            throw new IllegalStateException(
                    "expected exactly one selected record, got " + matches.size());
        SymbolRecord match = matches.get(0);
        if (!match.name().equals(expectedName) || match.address().toBits() != expectedAddress) {
            throw new IllegalStateException(
                    "selected value mismatch: "
                            + match.name()
                            + "@0x"
                            + Long.toUnsignedString(match.address().toBits(), 16));
        }
        System.out.printf(
                "terminal sourceFormat=%s sourceBytes=%s conversions=%s "
                        + "providerTerminal=%s selected=%s@0x%s%n",
                sourceEnd[0].format(),
                sourceEnd[0].sourceByteCount(),
                sourceEnd[0].conversionSteps().stream()
                        .map(ArtifactConversionStep::operation)
                        .toList(),
                providerEnd[0].terminal(),
                match.name(),
                Long.toUnsignedString(match.address().toBits(), 16));
        return elapsed;
    }

    /** Scans the text-relative anchor case and returns its measured elapsed time. */
    private static long scanTextAnchor(
            KernelResource input, long inputSize, DetectedFormat expectedFormat) {
        ArrayList<SymbolRecord> matches = new ArrayList<>(1);
        KernelRecord.SourceEnd[] sourceEnd = new KernelRecord.SourceEnd[1];
        KernelRecord.ProviderEnd[] providerEnd = new KernelRecord.ProviderEnd[1];
        KernelRecordSink sink =
                event -> {
                    if (event instanceof KernelRecord.SymbolMatch match)
                        matches.add(match.record());
                    else if (event instanceof KernelRecord.SourceEnd end) sourceEnd[0] = end;
                    else if (event instanceof KernelRecord.ProviderEnd end) providerEnd[0] = end;
                };
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scanSymbols(
                        input, new SymbolSelection.ExactName("_text", SymbolFilter.any()), sink);
        if (!(outcome instanceof ExtractionOutcome.Completed<?>)) {
            throw new IllegalStateException("anchor scan did not complete");
        }
        if (sourceEnd[0] == null
                || sourceEnd[0].state() != SourceState.READY
                || sourceEnd[0].format() != expectedFormat
                || sourceEnd[0].sourceByteCount().toBits() != inputSize) {
            throw new IllegalStateException("anchor source metadata mismatch");
        }
        if (providerEnd[0] == null
                || providerEnd[0].terminal() != ProviderTerminalState.COMPLETED
                || matches.size() != 1
                || !matches.get(0).name().equals("_text")) {
            throw new IllegalStateException("anchor scan did not return one completed _text match");
        }
        long address = matches.get(0).address().toBits();
        System.out.printf(
                "reference sourceFormat=%s sourceBytes=%s address=0x%s%n",
                sourceEnd[0].format(),
                sourceEnd[0].sourceByteCount(),
                Long.toUnsignedString(address, 16));
        return address;
    }

    /** Opens a file as a random-access kernel resource source. */
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
            FileChannel channel = file.getChannel();
            return new ArtifactSource.ReadLease() {
                /** Returns the opened file size. */
                @Override
                public long size() {
                    try {
                        return channel.size();
                    } catch (IOException failure) {
                        throw new java.io.UncheckedIOException(failure);
                    }
                }

                /** Reads the requested file bytes into a chunk. */
                @Override
                public ByteChunk readFully(long offset, int length) throws IOException {
                    ByteBuffer buffer = ByteBuffer.allocate(length);
                    long cursor = offset;
                    while (buffer.hasRemaining()) {
                        int read = channel.read(buffer, cursor);
                        if (read < 0) throw new IOException("unexpected EOF");
                        if (read == 0) continue;
                        cursor += read;
                    }
                    buffer.flip();
                    return ByteChunk.copyOf(buffer.asReadOnlyBuffer());
                }

                /** Closes the file-backed lease. */
                @Override
                public void close() throws IOException {
                    file.close();
                }
            };
        };
    }

    /** Computes the lowercase hexadecimal SHA-256 digest for a file. */
    private static String sha256(Path path) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = java.nio.file.Files.newInputStream(path)) {
            byte[] buffer = new byte[1024 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
