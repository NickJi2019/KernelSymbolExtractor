package io.github.nickji2019.kernelsymbolextractor.sample.android;

import static org.junit.Assert.*;

import io.github.nickji2019.kernelsymbolextractor.android.AndroidBtfConversions;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidBtfProvider;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelReports;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelRecognizer;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidSymbolProvider;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;

public final class AndroidConsumerSmokeTest {
    @Test public void stagedAnalyzerFacadeIsLinked() {
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        ExtractionOutcome<CombinedFactReport> outcome = AndroidKernelExtractors.analyzer().analyze(
                request, List.of(new ProviderCall<>(KernelExtractors.staticData(),
                        new StaticDataInput.AndroidBootForAnalysis(source, UInt64.fromBits(0)))));
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(0, opens.get());
    }

    @Test public void stagedNewFactFacadeUsesSharedAnalyzer() {
        AnalysisRequest request = new AnalysisRequest(List.of(new FactQuery.MemberOffset(
                "cred.usage", "cred", List.of("usage"),
                new VerificationPolicy.RequireIndependentFamilies(1))));
        ExtractionOutcome<CombinedFactReport> outcome = AndroidKernelExtractors.analyzer()
                .analyze(request, List.of());
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactAttempt.State.NO_INPUT, report.fact("cred.usage").attempts().get(0).state());
    }

    @Test public void stagedSymbolScanUsesMainArtifact() {
        byte[] bytes = "1000 T _text\n1200 D init_task\n".getBytes(
                java.nio.charset.StandardCharsets.US_ASCII);
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        bytes, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        java.util.ArrayList<KernelRecord> records = new java.util.ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(
                new SymbolInput.SystemMap(source),
                new SymbolSelection.ExactName("init_task", SymbolFilter.any()), records::add);
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, records.stream().filter(KernelRecord.SymbolMatch.class::isInstance).count());
    }

    @Test public void stagedCompressedSymbolScanCleansScratch() throws Exception {
        byte[] image = new byte[128];
        System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, 128);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) { gzip.write(image); }
        byte[] encoded = output.toByteArray();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return encoded.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        encoded, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        java.nio.file.Path temp = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"));
        long before;
        try (var files = java.nio.file.Files.list(temp)) {
            before = files.filter(path -> path.getFileName().toString().startsWith("kse-image-")).count();
        }
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(
                new SymbolInput.Arm64Image(source),
                new SymbolSelection.ExactName("missing", SymbolFilter.any()), record -> { });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        try (var files = java.nio.file.Files.list(temp)) {
            assertEquals(before, files.filter(path -> path.getFileName().toString()
                    .startsWith("kse-image-")).count());
        }
    }

    @Test public void stagedCodeFacadeIsCallableWithoutNativeHostLibrary() {
        byte[] image = new byte[128];
        System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putInt(64, 0xd5384100);
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return image.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        image, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        ExtractionOutcome<CodeScanSummary> scanned = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)), record -> {});
        assertEquals(FailureStage.NATIVE_INITIALIZATION,
                ((ExtractionOutcome.Failed<CodeScanSummary>) scanned).stage());
        assertEquals("code.native_unavailable",
                ((ExtractionOutcome.Failed<CodeScanSummary>) scanned).failure().detailCode().value());
        assertEquals(1, closes.get());

        byte[] boot = new byte[4096 + image.length];
        System.arraycopy("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                0, boot, 0, 8);
        ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, image.length).putInt(20, 1580).putInt(40, 4);
        System.arraycopy(image, 0, boot, 4096, image.length);
        AtomicInteger bootCloses = new AtomicInteger();
        ArtifactSource bootSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return boot.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        boot, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { bootCloses.incrementAndGet(); }
        };
        CodeInput bootInput = new CodeInput.AndroidBoot(bootSource, UInt64.fromBits(0));
        ExtractionOutcome<CodeScanSummary> bootOutcome = AndroidKernelExtractors.scanCode(
                bootInput, new CodeRange(UInt64.fromBits(64), UInt64.fromBits(68)), record -> {});
        assertEquals(FailureStage.NATIVE_INITIALIZATION,
                ((ExtractionOutcome.Failed<CodeScanSummary>) bootOutcome).stage());
        assertEquals(1, bootCloses.get());
    }

    @Test public void stagedFacadeConvertsExtractsAndMergesJavaObjects() {
        byte[] bytes = tinyBtf();
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(
                            java.util.Arrays.copyOfRange(bytes, (int) offset, (int) offset + length))
                            .asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        FactRequirement fact = new FactRequirement("task_struct.cred",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(new ProbeSpec.BtfMemberOffset("foo", List.of("bar"))),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(fact));
        LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport> extractor = new AndroidBtfProvider();
        BtfConversionOutcome converted = AndroidBtfConversions.fromRaw(source, BtfTarget.AARCH64_LE);
        assertTrue(converted instanceof BtfConversionOutcome.Completed);
        BtfMaterial table = ((BtfConversionOutcome.Completed) converted).material();
        assertEquals(SourceState.READY, table.state());
        ExtractionOutcome extracted = extractor.extract(request, List.of(table));
        assertTrue(extracted instanceof ExtractionOutcome.Completed);
        BtfReport direct = (BtfReport) ((ExtractionOutcome.Completed<?>) extracted).report();
        MemberOffsetResults memberOffsets = direct;
        assertTrue(memberOffsets.memberOffset("foo", List.of("bar")).candidateResolution()
                instanceof ProbeLookup.Value);
        ExtractionOutcome merged = AndroidKernelReports.merge(request, List.of(direct));
        assertTrue(merged instanceof ExtractionOutcome.Completed);
        MergedReport report = (MergedReport) ((ExtractionOutcome.Completed<?>) merged).report();
        FactResolution resolution = report.facts().get(fact.key()).resolution();
        assertTrue(resolution instanceof FactResolution.Value);
        assertEquals(UInt64.fromBits(4),
                ((FactValue.OffsetValue) ((FactResolution.Value) resolution).value()).value());
        assertTrue(((FactResolution.Value) resolution).policySatisfied());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        assertEquals(1, report.providers().size());
    }

    @Test public void stagedFacadeConvertsElfVmlinux() {
        byte[] bytes = tinyElf();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(
                        java.util.Arrays.copyOfRange(bytes, (int) offset, (int) offset + length))
                        .asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        BtfConversionOutcome converted = AndroidBtfConversions.fromVmlinux(source, BtfTarget.AARCH64_LE);
        assertTrue(converted instanceof BtfConversionOutcome.Completed);
        BtfMaterial material = ((BtfConversionOutcome.Completed) converted).material();
        assertEquals(SourceKind.ELF_VMLINUX, material.sourceKind());
        assertEquals(DetectedFormat.ELF, material.detectedFormat());
        assertEquals(SourceState.READY, material.state());
        assertEquals(1, closes.get());
    }

    @Test public void stagedFacadeConvertsGzipImage() throws Exception {
        byte[] btf = tinyBtf();
        byte[] image = new byte[128 + btf.length];
        System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                0, image, 56, 4);
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(image);
        }
        byte[] bytes = compressed.toByteArray();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        bytes, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        BtfConversionOutcome converted = AndroidBtfConversions.fromArm64Image(source, BtfTarget.AARCH64_LE);
        assertTrue(converted instanceof BtfConversionOutcome.Completed);
        BtfMaterial material = ((BtfConversionOutcome.Completed) converted).material();
        assertEquals(SourceState.READY, material.state());
        assertEquals(DetectedFormat.GZIP, material.detectedFormat());
        assertEquals(SourceKind.ARM64_IMAGE, material.sourceKind());
        assertEquals(ArtifactConversionOperation.GZIP_DECOMPRESS,
                material.conversionSteps().get(0).operation());
        assertEquals(ArtifactConversionOperation.IMAGE_BTF_SLICE,
                material.conversionSteps().get(1).operation());
        assertEquals(btf.length, material.data().size());
        assertEquals(1, closes.get());
    }

    @Test public void stagedSymbolProviderAndBtfProviderMergeFacts() {
        byte[] text = "0000000000001000 T _text\n0000000000001200 D init_task\n"
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource textSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return text.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        text, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        FactRequirement btfFact = new FactRequirement("task_struct.cred",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(new ProbeSpec.BtfMemberOffset("foo", List.of("bar"))),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        FactRequirement symbolFact = new FactRequirement("init_task",
                new FactValueType.AddressType(AddressSpace.STATIC_VIRTUAL), true,
                List.of(new ProbeSpec.SymbolAddress("init_task", AddressSpace.STATIC_VIRTUAL)),
                List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(btfFact, symbolFact));
        ArtifactSource btfSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return tinyBtf().length; }
            @Override public ByteChunk readFully(long offset, int length) {
                byte[] data = tinyBtf();
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        data, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        BtfMaterial material = ((BtfConversionOutcome.Completed) AndroidBtfConversions
                .fromRaw(btfSource, BtfTarget.AARCH64_LE)).material();
        LegacyKernelEvidenceProvider<List<BtfMaterial>, BtfReport> btf = new AndroidBtfProvider();
        LegacyKernelEvidenceProvider<SymbolInput, SymbolReport> symbols = new AndroidSymbolProvider();
        BtfReport btfReport = (BtfReport) ((ExtractionOutcome.Completed<?>) btf
                .extract(request, List.of(material))).report();
        SymbolReport symbolReport = (SymbolReport) ((ExtractionOutcome.Completed<?>) symbols
                .extract(request, new SymbolInput.SystemMap(textSource))).report();
        MergedReport merged = (MergedReport) ((ExtractionOutcome.Completed<?>) AndroidKernelReports
                .merge(request, List.of(btfReport, symbolReport))).report();
        assertEquals(2, merged.providers().size());
        assertEquals(UInt64.fromBits(4), ((FactValue.OffsetValue) ((FactResolution.Value)
                merged.facts().get("task_struct.cred").resolution()).value()).value());
        assertEquals(UInt64.fromBits(0x1200), ((FactValue.AddressValue) ((FactResolution.Value)
                merged.facts().get("init_task").resolution()).value()).value());
        assertEquals(1, closes.get());
    }

    private static byte[] tinyElf() {
        byte[] btf = tinyBtf();
        byte[] names = new byte[] {0, '.', 's', 'h', 's', 't', 'r', 't', 'a', 'b', 0,
                '.', 'B', 'T', 'F', 0};
        ByteBuffer elf = ByteBuffer.allocate(512 + btf.length).order(ByteOrder.LITTLE_ENDIAN);
        elf.put(0, (byte) 0x7f).put(1, (byte) 'E').put(2, (byte) 'L').put(3, (byte) 'F');
        elf.put(4, (byte) 2).put(5, (byte) 1).put(6, (byte) 1);
        elf.putShort(16, (short) 3).putShort(18, (short) 183).putInt(20, 1)
                .putLong(40, 64).putShort(52, (short) 64).putShort(58, (short) 64)
                .putShort(60, (short) 3).putShort(62, (short) 1);
        elf.putInt(128, 1).putInt(132, 3).putLong(152, 256).putLong(160, names.length);
        elf.putInt(192, 11).putInt(196, 1).putLong(216, 512).putLong(224, btf.length);
        elf.position(256);
        elf.put(names);
        elf.position(512);
        elf.put(btf);
        return elf.array();
    }

    private static byte[] tinyBtf() {
        ByteBuffer types = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN);
        types.putInt(1).putInt(1 << 24).putInt(4).putInt(0);
        types.putInt(5).putInt((4 << 24) | 1).putInt(16);
        types.putInt(9).putInt(1).putInt(32);
        byte[] strings = new byte[] { 0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0 };
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0)
                .putInt(24).putInt(0).putInt(types.capacity())
                .putInt(types.capacity()).putInt(strings.length);
        ByteBuffer blob = ByteBuffer.allocate(24 + types.capacity() + strings.length);
        blob.put(header.array()).put(types.array()).put(strings);
        return blob.array();
    }
}
