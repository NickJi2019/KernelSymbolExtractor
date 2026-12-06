package io.github.nickji2019.kernelsymbolextractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits;
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults;
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed;
import io.github.nickji2019.kernelsymbolextractor.internal.staticdata.StaticDataExtractionCoordinator;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

final class StaticDataStreamingScaleTest {
    private static final long PAYLOAD_SIZE = 600L * 1024 * 1024;
    private static final long IMAGE_OFFSET = 2L * 1024 * 1024;
    private static final long OBJECT_SIZE = 1_048_577L;
    private static final ExtractorBuildIdentity PRODUCER = BuildIdentityProvider.INSTANCE.current(
            StaticDataStreamingScaleTest.class.getClassLoader());

    private static AnalysisRequest objectRequest(String symbol, String type) {
        FactQuery.InitializedObject object = FactQuery.initializedObject(symbol, type,
                new VerificationPolicy.RequireIndependentFamilies(1));
        return new AnalysisRequest(List.of(FactQuery.structLayout(object.scope(), type, object.verification()),
                FactQuery.symbol(object.scope(), symbol, AddressSpace.TEXT_RELATIVE, object.verification()),
                object));
    }

    @Test void directAndAnalyzerReadLargeImageAndObjectPastFormerLimits() {
        AnalysisRequest request = objectRequest("init_large", "large");
        LayoutType.IntegerType byteType = new LayoutType.IntegerType(8, false);
        LayoutType nestedType = byteType;
        for (int depth = 0; depth < 20; depth++) {
            LayoutMember nestedMember = new LayoutMember("child", UInt64.fromBits(0), 0, nestedType);
            nestedType = new LayoutType.StructType("nested_" + depth, UInt64.fromBits(1),
                    List.of(nestedMember));
        }
        List<LayoutMember> members = new ArrayList<>(4097);
        for (int index = 0; index < 4097; index++) {
            LayoutType type = index == 1 ? new LayoutType.ArrayType(byteType, 65)
                    : index == 2 ? nestedType : byteType;
            long offset = index == 4096 ? OBJECT_SIZE - 1 : index;
            members.add(new LayoutMember("field_" + index, UInt64.fromBits(offset), 0, type));
        }
        LayoutType.StructType layout = new LayoutType.StructType("large", UInt64.fromBits(OBJECT_SIZE), members);
        ArtifactSource image = largeBootSource(PAYLOAD_SIZE + 4096L);
        KernelEvidenceProvider<BtfInput> btf = provider(ProviderKind.BTF, image,
                new ProbeSpec.BtfStructLayout("large"), new FactValue.StructLayoutValue(layout),
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols = provider(ProviderKind.SYMBOL, image,
                new ProbeSpec.SymbolAddress("init_large", AddressSpace.TEXT_RELATIVE),
                new FactValue.AddressValue(UInt64.fromBits(IMAGE_OFFSET), AddressSpace.TEXT_RELATIVE),
                SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT);

        ProviderFactReport btfReport = ((ExtractionOutcome.Completed<ProviderFactReport>) btf.extract(
                request, new BtfInput.Raw(image, BtfTarget.AARCH64_LE))).report();
        ProviderFactReport symbolReport = ((ExtractionOutcome.Completed<ProviderFactReport>) symbols.extract(
                request, new SymbolInput.AndroidBoot(image))).report();
        CombinedFactReport dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.merge(request, List.of(btfReport, symbolReport))).report();
        ExtractionOutcome<ProviderFactReport> directOutcome = KernelExtractors.staticData().extract(request,
                new StaticDataInput.AndroidBootWithFacts(image, UInt64.fromBits(0), dependencies));
        assertInstanceOf(ExtractionOutcome.Completed.class, directOutcome, () -> outcomeText(directOutcome));
        ProviderFactReport direct = ((ExtractionOutcome.Completed<ProviderFactReport>) directOutcome).report();
        CombinedFactReport merged = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btfReport, symbolReport, direct))).report();

        ExtractionOutcome<CombinedFactReport> analyzedOutcome = KernelExtractors.analyzer().analyze(request,
                List.of(), List.of(new ProviderCall<>(btf, new BtfInput.Raw(image, BtfTarget.AARCH64_LE)),
                        new ProviderCall<>(symbols, new SymbolInput.AndroidBoot(image)),
                        new ProviderCall<>(KernelExtractors.staticData(),
                                new StaticDataInput.AndroidBootWithFacts(image, UInt64.fromBits(0), dependencies))));
        assertInstanceOf(ExtractionOutcome.Completed.class, analyzedOutcome, () -> outcomeText(analyzedOutcome));
        CombinedFactReport analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzedOutcome).report();
        FactQuery.InitializedObject object = (FactQuery.InitializedObject) request.queries().stream()
                .filter(query -> query instanceof FactQuery.InitializedObject).findFirst().orElseThrow();
        FactValue.InitializedObjectValue directValue = direct.result(object).candidates().get(0).value();
        FactValue.InitializedObjectValue analyzedValue = analyzed.result(object).candidates().get(0).value();
        assertEquals(directValue, analyzedValue);
        assertEquals(directValue, merged.result(object).candidates().get(0).value());
        assertEquals(OBJECT_SIZE, directValue.value().byteSize().toBits());
        assertEquals(4097, directValue.value().members().size());
        assertEquals(65, ((InitializedValue.ArrayValue) ((MemberResult.Value)
                directValue.value().members().get(1).read()).value()).elements().size());
    }

    @Test void directAndAnalyzerPreserveScratchResourceCleanupAndSourceFailureOwners() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        LayoutType.IntegerType byteType = new LayoutType.IntegerType(8, false);
        LayoutType.StructType layout = new LayoutType.StructType("small", UInt64.fromBits(1),
                List.of(new LayoutMember("byte", UInt64.fromBits(0), 0, byteType)));
        ArtifactSource source = compressedBootSource(false, false);
        KernelEvidenceProvider<BtfInput> btf = provider(ProviderKind.BTF, source,
                new ProbeSpec.BtfStructLayout("small"), new FactValue.StructLayoutValue(layout),
                SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
        KernelEvidenceProvider<SymbolInput> symbols = provider(ProviderKind.SYMBOL, source,
                new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT);
        ProviderFactReport btfReport = ((ExtractionOutcome.Completed<ProviderFactReport>) btf.extract(
                request, new BtfInput.Raw(source, BtfTarget.AARCH64_LE))).report();
        ProviderFactReport symbolReport = ((ExtractionOutcome.Completed<ProviderFactReport>) symbols.extract(
                request, new SymbolInput.AndroidBoot(source))).report();
        CombinedFactReport dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>)
                KernelExtractors.merge(request, List.of(btfReport, symbolReport))).report();

        AtomicInteger cleanupCalls = new AtomicInteger();
        List<ScratchImageFaults> faults = List.of(
                new ScratchImageFaults() { @Override public void beforeCreate() { throw injected("scratch.create_failed"); } },
                new ScratchImageFaults() { @Override public void beforeAppend() { throw injected("scratch.write_failed"); } },
                new ScratchImageFaults() { @Override public void beforeRead() { throw injected("scratch.read_failed"); } },
                new ScratchImageFaults() { @Override public void beforeAppend() { throw injected("scratch.space_exhausted"); } },
                new ScratchImageFaults() {
                    @Override public void beforeAppend() { throw injected("scratch.write_failed"); }
                    @Override public void beforeDelete() {
                        cleanupCalls.incrementAndGet();
                        throw new java.io.UncheckedIOException(new IOException("delete"));
                    }
                },
                new ScratchImageFaults() {
                    @Override public void beforeDelete() {
                        cleanupCalls.incrementAndGet();
                        throw new java.io.UncheckedIOException(new IOException("delete"));
                    }
                },
                new ScratchImageFaults() {
                    @Override public void beforeRead() { Thread.currentThread().interrupt(); }
                    @Override public void beforeDelete() {
                        cleanupCalls.incrementAndGet();
                        throw new java.io.UncheckedIOException(new IOException("delete"));
                    }
                },
                new ScratchImageFaults() { @Override public void beforeRead() { Thread.currentThread().interrupt(); } });
        FailureStage[] stages = {FailureStage.RESOURCE, FailureStage.RESOURCE,
                FailureStage.RESOURCE, FailureStage.RESOURCE, FailureStage.CLEANUP,
                FailureStage.CLEANUP, FailureStage.CLEANUP, null};
        String[] failureReasons = {"resource.scratch_failed", "resource.scratch_failed",
                "resource.scratch_failed", "resource.scratch_failed", "scratch.write_failed",
                "static.cleanup_failed", "static.cleanup_failed", null};
        for (int index = 0; index < faults.size(); index++) {
            ScratchImageFaults fault = faults.get(index);
            FaultingStaticProvider staticProvider = new FaultingStaticProvider(fault);
            StaticDataInput.AndroidBootWithFacts bound = new StaticDataInput.AndroidBootWithFacts(
                    source, UInt64.fromBits(0), dependencies);
            try {
                ExtractionOutcome<ProviderReport> direct = staticProvider.runRaw(request, bound);
                if (index == 7) assertInstanceOf(ExtractionOutcome.Cancelled.class, direct,
                        () -> outcomeText(direct));
                else assertFailureStage(stages[index], direct);
                if (index >= 6) assertTrue(Thread.interrupted());
                ExtractionOutcome<CombinedFactReport> analyzed = KernelExtractors.analyzer().analyze(request,
                        List.of(), List.of(new ProviderCall<>(btf, new BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
                                new ProviderCall<>(symbols, new SymbolInput.AndroidBoot(source)),
                                new ProviderCall<>(staticProvider,
                                        bound)));
                if (index == 7) assertInstanceOf(ExtractionOutcome.Cancelled.class, analyzed);
                else if (stages[index] == FailureStage.RESOURCE) {
                    assertInstanceOf(ExtractionOutcome.Completed.class, analyzed);
                    CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed).report();
                    assertEquals(ProviderTerminalState.FAILED, report.attempts().get(2).terminal());
                    assertEquals(failureReasons[index], report.attempts().get(2).reason().value());
                    assertEquals(FactState.FAILED,
                            report.result((FactQuery.InitializedObject) request.queries().get(2)).state());
                } else assertFailureStage(stages[index], analyzed);
                if (index >= 6) assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
        }
        assertEquals(6, cleanupCalls.get());

        for (boolean contract : List.of(false, true)) {
            ArtifactSource failedSource = compressedBootSource(true, contract);
            KernelEvidenceProvider<BtfInput> localBtf = provider(ProviderKind.BTF, failedSource,
                    new ProbeSpec.BtfStructLayout("small"), new FactValue.StructLayoutValue(layout),
                    SourceKind.RAW_BTF, DetectedFormat.RAW_BTF);
            KernelEvidenceProvider<SymbolInput> localSymbols = provider(ProviderKind.SYMBOL, failedSource,
                    new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                    new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                    SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT);
            ProviderFactReport localBtfReport = ((ExtractionOutcome.Completed<ProviderFactReport>)
                    localBtf.extract(request, new BtfInput.Raw(failedSource, BtfTarget.AARCH64_LE))).report();
            ProviderFactReport localSymbolReport = ((ExtractionOutcome.Completed<ProviderFactReport>)
                    localSymbols.extract(request, new SymbolInput.AndroidBoot(failedSource))).report();
            CombinedFactReport localDependencies = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.merge(request, List.of(localBtfReport, localSymbolReport))).report();
            FaultingStaticProvider noFault = new FaultingStaticProvider(new ScratchImageFaults() {});
            ExtractionOutcome<ProviderFactReport> direct = noFault.extract(request,
                    new StaticDataInput.AndroidBootWithFacts(failedSource, UInt64.fromBits(0), localDependencies));
            ExtractionOutcome<CombinedFactReport> analyzed = KernelExtractors.analyzer().analyze(request,
                    List.of(), List.of(new ProviderCall<>(localBtf, new BtfInput.Raw(failedSource, BtfTarget.AARCH64_LE)),
                            new ProviderCall<>(localSymbols, new SymbolInput.AndroidBoot(failedSource)),
                            new ProviderCall<>(noFault, new StaticDataInput.AndroidBootWithFacts(
                                    failedSource, UInt64.fromBits(0), localDependencies))));
            if (contract) {
                assertSourceContractFailure(direct);
                assertSourceContractFailure(analyzed);
            } else {
                assertInstanceOf(ExtractionOutcome.Completed.class, direct, () -> outcomeText(direct));
                ProviderFactReport directReport = ((ExtractionOutcome.Completed<ProviderFactReport>) direct)
                        .report();
                SourceAttempt directSource = directReport.sources().get(0);
                assertEquals(SourceState.READ_FAILED, directSource.state());
                assertFalse(directReport.result((FactQuery.InitializedObject) request.queries().get(2)).usable());
                assertInstanceOf(ExtractionOutcome.Completed.class, analyzed, () -> outcomeText(analyzed));
                CombinedFactReport analyzedReport = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzed)
                        .report();
                assertEquals(SourceState.READ_FAILED, analyzedReport.sources().get(2).state());
                assertFalse(analyzedReport.result((FactQuery.InitializedObject) request.queries().get(2))
                        .usable());
            }
        }
    }

    private static void assertSourceContractFailure(ExtractionOutcome<?> outcome) {
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome, () -> outcomeText(outcome));
        ExtractionOutcome.Failed<?> failed = (ExtractionOutcome.Failed<?>) outcome;
        assertEquals(FailureStage.COORDINATION, failed.stage());
        assertEquals("input.source_contract", failed.failure().detailCode().value());
    }

    @Test void directAndAnalyzerDecodeGzipAndLegacyLz4Images() throws Exception {
        AnalysisRequest request = objectRequest("init_small", "small");
        LayoutType.StructType layout = new LayoutType.StructType("small", UInt64.fromBits(1), List.of(
                new LayoutMember("byte", UInt64.fromBits(0), 0,
                        new LayoutType.IntegerType(8, false))));
        for (boolean lz4 : List.of(false, true)) {
            ArtifactSource source = compressedBootSource(lz4);
            long sourceSize = sourceSize(source);
            KernelEvidenceProvider<BtfInput> btf = provider(ProviderKind.BTF, source,
                    new ProbeSpec.BtfStructLayout("small"), new FactValue.StructLayoutValue(layout),
                    SourceKind.RAW_BTF, DetectedFormat.RAW_BTF, sourceSize);
            KernelEvidenceProvider<SymbolInput> symbols = provider(ProviderKind.SYMBOL, source,
                    new ProbeSpec.SymbolAddress("init_small", AddressSpace.TEXT_RELATIVE),
                    new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE),
                    SourceKind.ANDROID_BOOT, DetectedFormat.ANDROID_BOOT, sourceSize);
            ProviderFactReport btfReport = ((ExtractionOutcome.Completed<ProviderFactReport>) btf.extract(
                    request, new BtfInput.Raw(source, BtfTarget.AARCH64_LE))).report();
            ProviderFactReport symbolReport = ((ExtractionOutcome.Completed<ProviderFactReport>) symbols.extract(
                    request, new SymbolInput.AndroidBoot(source))).report();
            CombinedFactReport dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>)
                    KernelExtractors.merge(request, List.of(btfReport, symbolReport))).report();
            ExtractionOutcome<ProviderFactReport> directOutcome = KernelExtractors.staticData().extract(request,
                    new StaticDataInput.AndroidBootWithFacts(source, UInt64.fromBits(0), dependencies));
            assertInstanceOf(ExtractionOutcome.Completed.class, directOutcome, () -> outcomeText(directOutcome));
            ProviderFactReport direct = ((ExtractionOutcome.Completed<ProviderFactReport>) directOutcome).report();
            FactQuery.InitializedObject query = (FactQuery.InitializedObject) request.queries().get(2);
            SourceAttempt directSource = direct.sources().get(0);
            assertEquals(SourceState.READY, directSource.state(), directSource::toString);
            assertSame(direct.attempts().get(0), directSource.providerAttempt());
            assertTrue(direct.result(query).candidates().get(0).evidence().stream()
                    .allMatch(evidence -> evidence.source() == directSource));

            ExtractionOutcome<CombinedFactReport> analyzedOutcome = KernelExtractors.analyzer().analyze(request,
                    List.of(), List.of(new ProviderCall<>(btf, new BtfInput.Raw(source, BtfTarget.AARCH64_LE)),
                            new ProviderCall<>(symbols, new SymbolInput.AndroidBoot(source)),
                            new ProviderCall<>(KernelExtractors.staticData(),
                                    new StaticDataInput.AndroidBootWithFacts(source, UInt64.fromBits(0), dependencies))));
            assertInstanceOf(ExtractionOutcome.Completed.class, analyzedOutcome, () -> outcomeText(analyzedOutcome));
            CombinedFactReport analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>) analyzedOutcome)
                    .report();
            FactValue directValue = direct.result(query).candidates().get(0).value();
            assertEquals(directValue, analyzed.result(query).candidates().get(0).value());
            assertEquals(SourceState.READY, analyzed.sources().get(2).state());
        }
    }

    private static InputFailed injected(String code) { return new InputFailed(new StableCode(code)); }

    private static void assertFailureStage(FailureStage expected, ExtractionOutcome<?> outcome) {
        assertInstanceOf(ExtractionOutcome.Failed.class, outcome, () -> outcomeText(outcome));
        assertEquals(expected, ((ExtractionOutcome.Failed<?>) outcome).stage());
    }

    private static final class FaultingStaticProvider implements KernelEvidenceProvider<StaticDataInput> {
        private final ScratchImageFaults faults;
        FaultingStaticProvider(ScratchImageFaults faults) { this.faults = faults; }
        @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
        @Override public boolean supports(FactQuery<?> query, StaticDataInput input) {
            return query instanceof FactQuery.InitializedObject;
        }
        @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request,
                StaticDataInput input) {
            if (!(input instanceof StaticDataInput.AndroidBootWithFacts bound))
                throw new IllegalArgumentException("analyzer must bind dependencies first");
            ExtractionOutcome<ProviderReport> outcome = runRaw(request, bound);
            if (outcome instanceof ExtractionOutcome.Completed<ProviderReport>)
                return KernelExtractors.staticData().extract(request, bound);
            if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
                return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
            if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
                return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
            return new ExtractionOutcome.Cancelled<>(((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
        }

        ExtractionOutcome<ProviderReport> runRaw(AnalysisRequest request,
                StaticDataInput.AndroidBootWithFacts bound) {
            ExtractionLimits limits = StandardLimits.INSTANCE.getBtf();
            return StaticDataExtractionCoordinator.INSTANCE.extract(
                    AnalysisRequestAdapter.toLegacy(request), bound, limits,
                    () -> BuildIdentityProvider.INSTANCE.current(
                            StaticDataStreamingScaleTest.class.getClassLoader()), faults);
        }
    }

    private static <I> KernelEvidenceProvider<I> provider(ProviderKind kind, ArtifactSource source,
            ProbeSpec probe, FactValue value, SourceKind sourceKind, DetectedFormat format) {
        return provider(kind, source, probe, value, sourceKind, format, PAYLOAD_SIZE + 4096L);
    }

    private static <I> KernelEvidenceProvider<I> provider(ProviderKind kind, ArtifactSource source,
            ProbeSpec probe, FactValue value, SourceKind sourceKind, DetectedFormat format, long sourceSize) {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return kind; }
            @Override public boolean supports(FactQuery<?> query, I input) {
                return queryMatches(query, probe);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, I input) {
                return new ExtractionOutcome.Completed<>(EngineFactReportFixtures.report(request, PRODUCER,
                        kind, sourceKind, format, UInt64.fromBits(sourceSize),
                        query -> queryMatches(query, probe),
                        query -> queryMatches(query, probe) ? value : null));
            }
        };
    }

    private static boolean queryMatches(FactQuery<?> query, ProbeSpec probe) {
        if (probe instanceof ProbeSpec.BtfStructLayout layout)
            return query instanceof FactQuery.StructLayout fact && fact.typeName().equals(layout.typeName());
        if (probe instanceof ProbeSpec.SymbolAddress symbol)
            return query instanceof FactQuery.SymbolLookup fact && fact.symbolName().equals(symbol.symbolName())
                    && fact.addressSpace() == symbol.requestedSpace();
        return false;
    }

    private static String outcomeText(ExtractionOutcome<?> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
            return "Rejected " + rejected.stage() + " " + rejected.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Failed<?> failed)
            return "Failed " + failed.stage() + " " + failed.failure().detailCode().value();
        if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled)
            return "Cancelled " + cancelled.reason();
        return outcome.toString();
    }

    private static ArtifactSource largeBootSource(long size) {
        AtomicInteger closes = new AtomicInteger();
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return size; }
            @Override public ByteChunk readFully(long offset, int length) {
                if (offset < 0 || length < 1 || offset > size || length > size - offset)
                    throw new IllegalArgumentException("range");
                byte[] bytes = new byte[length];
                if (offset == 0 && length >= 44) {
                    System.arraycopy("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                            0, bytes, 0, 8);
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                            .putInt(8, (int) PAYLOAD_SIZE).putInt(20, 1580).putInt(40, 4);
                } else if (offset == 4096 && length >= 64) {
                    System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                            0, bytes, 56, 4);
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(16, PAYLOAD_SIZE);
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
    }

    private static ArtifactSource compressedBootSource(boolean failRead, boolean contractFailure)
            throws IOException {
        return compressedBootSource(false, failRead, contractFailure);
    }

    private static ArtifactSource compressedBootSource(boolean lz4) throws IOException {
        return compressedBootSource(lz4, false, false);
    }

    private static ArtifactSource compressedBootSource(boolean lz4, boolean failRead, boolean contractFailure)
            throws IOException {
        byte[] image = new byte[256];
        System.arraycopy("ARMd".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, image, 56, 4);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putLong(16, image.length);
        byte[] payload;
        if (lz4) {
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(new byte[] {2, 0x21, 0x4c, 0x18});
            ByteArrayOutputStream literalBlock = new ByteArrayOutputStream();
            literalBlock.write(0xf0);
            literalBlock.write(image.length - 15);
            literalBlock.write(image);
            byte[] encodedBlock = literalBlock.toByteArray();
            writeLittleEndianInt(frame, encodedBlock.length);
            frame.write(encodedBlock);
            writeLittleEndianInt(frame, 0);
            payload = frame.toByteArray();
        } else {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) { gzip.write(image); }
            payload = compressed.toByteArray();
            try (GZIPInputStream decoded = new GZIPInputStream(new ByteArrayInputStream(payload))) {
                assertArrayEquals(image, decoded.readAllBytes());
            }
        }
        byte[] boot = new byte[4096 + payload.length];
        System.arraycopy("ANDROID!".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, boot, 0, 8);
        ByteBuffer.wrap(boot).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(8, payload.length).putInt(20, 1580).putInt(40, 4);
        System.arraycopy(payload, 0, boot, 4096, payload.length);
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return boot.length; }
            @Override public ByteChunk readFully(long offset, int length) throws IOException {
                if (failRead && offset == 4096) {
                    if (contractFailure) throw new IllegalStateException("source contract");
                    throw new IOException("source read");
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(boot, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() {}
        };
    }

    private static void writeLittleEndianInt(ByteArrayOutputStream output, int value) {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
        output.write((value >>> 16) & 0xff);
        output.write((value >>> 24) & 0xff);
    }

    private static long sourceSize(ArtifactSource source) throws IOException {
        try (ArtifactSource.ReadLease lease = source.openRead()) { return lease.size(); }
    }
}
