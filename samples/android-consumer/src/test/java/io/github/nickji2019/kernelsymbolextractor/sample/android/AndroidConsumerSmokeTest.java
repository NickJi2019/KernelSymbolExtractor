package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidBtfConversions;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidBtfProvider;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AndroidConsumerSmokeTest {
    @Test public void stagedMemberAnalysisRejectsNullInputBeforeNativeWork() {
        var outcome = AndroidKernelExtractors.analyzeCodeMemberRelations(null, null);
        assertTrue(outcome instanceof ExtractionOutcome.Rejected<?>);
        var rejected = (ExtractionOutcome.Rejected<?>) outcome;
        assertEquals(RejectionStage.REQUEST_VALIDATION, rejected.stage());
        assertEquals("code_member_relation.null", rejected.failure().detailCode().value());
    }

    private enum CapabilityGap { RELATION, BINDINGS, UNCLASSIFIED }

    private static CapabilityGap classify(CodeMemberRelationResult result) {
        if (result.usable() || result.status() != CodeRelationStatus.INSUFFICIENT_EVIDENCE)
            return CapabilityGap.UNCLASSIFIED;
        for (var diagnostic : result.diagnostics()) {
            switch (diagnostic.code().value()) {
                case "code_member_relation.recipe_not_implemented": return CapabilityGap.RELATION;
                case "code_member_relation.symbol_binding_pending": return CapabilityGap.BINDINGS;
            }
        }
        return CapabilityGap.UNCLASSIFIED;
    }

    @Test public void stagedMemberDiagnosticsClassifyByCodeEvenWithMisleadingText() {
        String missing = "code_member_relation.recipe_not_implemented";
        String pending = "code_member_relation.symbol_binding_pending";
        var cases = java.util.Map.of(missing, CapabilityGap.RELATION, pending, CapabilityGap.BINDINGS,
                "code_member_relation.incomplete", CapabilityGap.UNCLASSIFIED,
                "example.unknown", CapabilityGap.UNCLASSIFIED);
        cases.forEach((code, expected) -> {
            var diagnostic = new CodeRelationDiagnostic(new StableCode(code),
                    code.equals(missing) ? pending : missing, null, null, null);
            var result = new CodeMemberRelationResult(CodeMemberRelationId.PID,
                    CodeRelationStatus.INSUFFICIENT_EVIDENCE, List.of(), List.of(diagnostic), false);
            assertEquals(code, expected, classify(result));
        });
    }

    @Test public void stagedDeviceTreeScanUsesBlockingAndroidFacade() {
        AndroidConsumerSmoke.verifyDeviceTreeScanContract();
    }

    @Test public void stagedResourcePreparationUsesAndroidConsumerApi() {
        AndroidConsumerSmoke.verifyKernelResourcePreparationContract();
    }

    @Test public void stagedMetadataAvailabilityDistinguishesMissingInputsAfterClose() {
        AndroidConsumerSmoke.verifyMetadataAvailability();
    }

    @Test public void stagedPhysicalLayoutUsesBlockingAndroidFacade() {
        AndroidConsumerSmoke.verifyPhysicalLayoutContract();
    }

    @Test public void stagedPreparedStaticDataFacadeIsLinked() {
        AndroidConsumerSmoke.verifyPreparedStaticDataFacade();
    }

    @Test public void stagedAnalyzerFacadeIsLinked() {
        var object = FactQuery.initializedObject("init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(object);
        AtomicInteger opens = new AtomicInteger();
        byte[] invalidBoot = new byte[16];
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return invalidBoot.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                            invalidBoot, Math.toIntExact(offset), Math.toIntExact(offset) + length))
                            .asReadOnlyBuffer());
                }
                @Override public void close() { }
            };
        };
        PreparationOutcome outcome = KernelResources.prepare(KernelSource.androidBoot(source));
        if (outcome instanceof PreparationOutcome.Ready ready) {
            try (PreparedResources owner = ready.resources()) {
                ExtractionOutcome<CombinedFactReport> analyzed = AndroidKernelExtractors.analyzer()
                        .analyzePrepared(request, owner.resources());
                assertTrue(analyzed instanceof ExtractionOutcome.Completed<?>);
                assertEquals(FactState.NO_CANDIDATE,
                        ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report().result(object).state());
            } catch (java.io.IOException failure) {
                throw new AssertionError("prepared resource close failed", failure);
            }
        } else {
            assertTrue(outcome instanceof PreparationOutcome.Rejected
                    || outcome instanceof PreparationOutcome.Failed
                    || outcome instanceof PreparationOutcome.Cancelled);
        }
        assertEquals(1, opens.get());
    }

    @Test public void stagedNewFactFacadeUsesSharedAnalyzer() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("cred", List.of("usage"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        ExtractionOutcome<CombinedFactReport> outcome = AndroidKernelExtractors.analyzer()
                .analyzePrepared(request, List.of());
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.UNSUPPORTED, report.result(query).state());
        assertFalse(report.result(query).usable());
        assertEquals(FactAttempt.State.UNAVAILABLE, report.result(query).attempts().get(0).state());
        assertEquals("code.rule_unsupported", report.result(query).attempts().get(0).reason().value());
    }

    @Test public void stagedSymbolScanUsesMainArtifact() throws Exception {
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
        PreparationOutcome prepared = KernelResources.prepare(KernelSource.systemMap(source));
        assertTrue(String.valueOf(prepared), prepared instanceof PreparationOutcome.Ready);
        try (PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources()) {
            ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(
                    owner.resources().get(0),
                    new SymbolSelection.ExactName("init_task", SymbolFilter.any()), records::add);
            assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
            assertEquals(1, records.stream().filter(KernelRecord.SymbolMatch.class::isInstance).count());
        }
    }

    @Test public void stagedCompressedImagePreparationFeedsSymbolScan() throws Exception {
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
        PreparationOutcome prepared = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue(String.valueOf(prepared), prepared instanceof PreparationOutcome.Ready);
        try (PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources()) {
            KernelResource resource = owner.resources().stream().filter(Arm64Image.class::isInstance)
                    .findFirst().orElseThrow();
            ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(resource,
                    new SymbolSelection.ExactName("missing", SymbolFilter.any()), record -> { });
            assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        }
        try (var files = java.nio.file.Files.list(temp)) {
            assertEquals(before, files.filter(path -> path.getFileName().toString()
                    .startsWith("kse-image-")).count());
        }
    }

    @Test public void stagedCallArgumentFacadeIsLinkedInPackagedAndroidArtifact() {
        AndroidConsumerSmoke.verifyCodeCallArgumentFacadeIsLinked();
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

    @Test public void stagedFacadeConvertsExtractsAndMergesJavaObjects() throws Exception {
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
        FactQuery.MemberOffset query = FactQuery.memberOffset("foo", List.of("bar"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(query);
        PreparationOutcome converted = KernelResources.prepare(
                KernelSource.rawBtf(source, BtfTarget.AARCH64_LE));
        assertTrue(converted instanceof PreparationOutcome.Ready);
        PreparedResources owner = ((PreparationOutcome.Ready) converted).resources();
        assertEquals(SourceState.READY, owner.attempts().get(0).state());
        ExtractionOutcome<ProviderFactReport> extracted;
        try {
            extracted = new AndroidBtfProvider().extract(request, (BtfTable) owner.resources().get(0));
        } finally {
            owner.close();
        }
        assertTrue(extracted instanceof ExtractionOutcome.Completed<?>);
        ProviderFactReport report = ((ExtractionOutcome.Completed<ProviderFactReport>) extracted).report();
        FactResult<FactValue.OffsetValue> result = report.result(query);
        assertTrue(result.usable());
        assertEquals(UInt64.fromBits(4), result.candidates().get(0).value().value());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        assertEquals(1, report.attempts().size());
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

    @Test public void stagedSymbolProviderAndBtfProviderMergeFacts() throws Exception {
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
        FactQuery.MemberOffset btfQuery = FactQuery.memberOffset("foo", List.of("bar"),
                new VerificationPolicy.RequireIndependentFamilies(1));
        FactQuery.SymbolLookup symbolQuery = FactQuery.symbol("init_task", AddressSpace.STATIC_VIRTUAL,
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.of(btfQuery, symbolQuery);
        ArtifactSource btfSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return tinyBtf().length; }
            @Override public ByteChunk readFully(long offset, int length) {
                byte[] data = tinyBtf();
                return ByteChunk.copyOf(ByteBuffer.wrap(java.util.Arrays.copyOfRange(
                        data, (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        PreparationOutcome btfPreparation = KernelResources.prepare(
                KernelSource.rawBtf(btfSource, BtfTarget.AARCH64_LE));
        PreparationOutcome symbolPreparation = KernelResources.prepare(KernelSource.systemMap(textSource));
        assertTrue(btfPreparation instanceof PreparationOutcome.Ready);
        assertTrue(symbolPreparation instanceof PreparationOutcome.Ready);
        PreparedResources btfOwner = ((PreparationOutcome.Ready) btfPreparation).resources();
        PreparedResources symbolOwner = ((PreparationOutcome.Ready) symbolPreparation).resources();
        ExtractionOutcome<CombinedFactReport> outcome;
        try (btfOwner; symbolOwner) {
            outcome = AndroidKernelExtractors.analyzer().analyzePrepared(request,
                    List.of(btfOwner.resources().get(0), symbolOwner.resources().get(0)));
        }
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        CombinedFactReport merged = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(UInt64.fromBits(4), merged.result(btfQuery).candidates().get(0).value().value());
        assertEquals(UInt64.fromBits(0x1200),
                merged.result(symbolQuery).candidates().get(0).value().value());
        assertSame(merged.attempts().get(0), merged.sources().get(0).providerAttempt());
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
