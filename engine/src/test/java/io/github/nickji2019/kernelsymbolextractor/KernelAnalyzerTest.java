package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import java.util.List;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import static org.junit.jupiter.api.Assertions.*;

final class KernelAnalyzerTest {
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
    }

    @Test void realA301ObjectDirectAndAnalyzerReturnSameFacts() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = new FactQuery.InitializedObject("cred.initialized", "init_cred", "cred", policy);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                source, BtfTarget.AARCH64_LE)).material();
        var btf = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.btf()
                .extract(request, new BtfInput.Materials(List.of(material)))).report();
        var symbol = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.symbols()
                .extract(request, new SymbolInput.AndroidBoot(source))).report();
        var dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol))).report();
        var data = ((ExtractionOutcome.Completed<ProviderFactReport>) KernelExtractors.staticData()
                .extract(request, new StaticDataInput.AndroidBootWithFacts(source,
                        UInt64.fromBits(0), dependencies))).report();
        var direct = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbol, data))).report();
        var analyzed = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.analyzer()
                .analyze(request, List.of(new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                        new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(source)),
                        new ProviderCall<>(KernelExtractors.staticData(),
                                new StaticDataInput.AndroidBootForAnalysis(source, UInt64.fromBits(0)))))).report();
        assertTrue(direct.result(object).usable());
        assertEquals(176L, direct.result(object).candidates().get(0).value().value().byteSize().toBits());
        for (FactQuery<?> query : request.queries())
            assertEquals(direct.fact(query.key()), analyzed.fact(query.key()), query.key());
        assertEquals(direct.attempts(), analyzed.attempts());
        assertEquals(direct.sources(), analyzed.sources());
        ProviderReport raw = data.direct().provider();
        SourceReport original = raw.sources().get(0);
        ProviderObservation.Candidate candidate = (ProviderObservation.Candidate)
                original.observations().get(0);
        var incomplete = new ProviderObservation.Candidate(candidate.factKey(), candidate.probe(),
                candidate.value(), candidate.location(), candidate.supports().subList(1,
                        candidate.supports().size()));
        var forgedSource = new SourceReport(original.sourceKind(), original.detectedFormat(),
                original.state(), original.sourceByteCount(), original.reasonCode(),
                original.conversionSteps(), List.of(incomplete));
        var forgedProvider = new ProviderReport(raw.kind(), raw.terminal(), raw.reasonCode(),
                raw.producer(), raw.diagnostics(), List.of(forgedSource));
        assertThrows(ModelConstructionException.class, () -> new CombinedFactReport(request,
                direct.producer(), List.of(new ProviderAttempt.Completed(0, btf.direct().provider()),
                        new ProviderAttempt.Completed(1, symbol.direct().provider()),
                        new ProviderAttempt.Completed(2, forgedProvider))));
    }

    @Test void realA301PartialObjectKeepsOtherObjectComplete() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource source = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var good = new FactQuery.InitializedObject("good", "init_cred", "cred", policy);
        var missing = new FactQuery.InitializedObject("missing", "init_cred", "kse_missing_type", policy);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(good, missing));
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                source, BtfTarget.AARCH64_LE)).material();
        var outcome = KernelExtractors.analyzer()
                .analyze(request, List.of(new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                        new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(source)),
                        new ProviderCall<>(KernelExtractors.staticData(),
                                new StaticDataInput.AndroidBootForAnalysis(source, UInt64.fromBits(0)))));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome,
                () -> "Unexpected outcome: " + (outcome instanceof ExtractionOutcome.Rejected<?> r
                        ? r.failure().detailCode().value() : outcome));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.result(good).usable());
        assertEquals(FactState.NO_CANDIDATE, report.result(missing).state());
        assertFalse(report.result(missing).complete());
        assertEquals(SourceState.READY, report.sources().get(report.sources().size() - 1).state());
        assertEquals(ProviderTerminalState.COMPLETED,
                ((ProviderAttempt.Completed) report.attempts().get(2)).report().terminal());
    }

    @Test void conflictingRealLayoutsKeepCandidatesWithoutOpeningImage() {
        String bootText = System.getenv("KSE_TEST_BOOT_IMAGE");
        String elfText = System.getenv("KSE_TEST_ELF_VMLINUX");
        Assumptions.assumeTrue(bootText != null && elfText != null
                && Files.isRegularFile(Path.of(bootText)) && Files.isRegularFile(Path.of(elfText)));
        ArtifactSource boot = fileSource(Path.of(bootText));
        ArtifactSource elf = fileSource(Path.of(elfText));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred", policy);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        var bootBtf = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                boot, BtfTarget.AARCH64_LE)).material();
        var elfBtf = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromVmlinux(
                elf, BtfTarget.AARCH64_LE)).material();
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource forbiddenImage = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.analyzer()
                .analyze(request, List.of(new ProviderCall<>(KernelExtractors.btf(),
                                new BtfInput.Materials(List.of(bootBtf, elfBtf))),
                        new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                        new ProviderCall<>(KernelExtractors.staticData(),
                                new StaticDataInput.AndroidBootForAnalysis(forbiddenImage,
                                        UInt64.fromBits(0)))))).report();
        var layout = (FactQuery.StructLayout) request.queries().get(0);
        assertEquals(FactState.CONFLICT, report.result(layout).state());
        assertTrue(report.result(layout).candidates().size() >= 2);
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(0, opens.get());
        assertEquals(SourceState.NOT_OPENED,
                report.sources().get(report.sources().size() - 1).state());
    }

    @Test void real510WithoutBtfKeepsSymbolAndDoesNotOpenImage() {
        String text = System.getenv("KSE_TEST_510_BOOT_IMAGE");
        Assumptions.assumeTrue(text != null && Files.isRegularFile(Path.of(text)));
        ArtifactSource boot = fileSource(Path.of(text));
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource forbidden = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                new ProviderCall<>(KernelExtractors.staticData(),
                        new StaticDataInput.AndroidBootForAnalysis(forbidden, UInt64.fromBits(0)))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.VALUE, report.fact("object.symbol").state());
        assertEquals(FactAttempt.State.NO_INPUT,
                report.fact("object.layout").attempts().get(0).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(SourceState.NOT_OPENED, report.sources().get(report.sources().size() - 1).state());
        assertEquals(0, opens.get());
    }

    @Test void analyzerUsesCallerSelectedStaticProvider() {
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        AtomicInteger calls = new AtomicInteger();
        KernelEvidenceProvider<StaticDataInput> selected = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest query, StaticDataInput input) {
                calls.incrementAndGet();
                assertInstanceOf(StaticDataInput.AndroidBootWithFacts.class, input);
                return KernelExtractors.staticData().extract(query, input);
            }
        };
        ArtifactSource forbidden = () -> { throw new AssertionError("image must not open"); };
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(
                new ProviderCall<>(selected,
                        new StaticDataInput.AndroidBootForAnalysis(forbidden, UInt64.fromBits(0)))));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertEquals(1, calls.get());
        assertEquals(SourceState.NOT_OPENED,
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report().sources().get(0).state());
    }

    @Test void imageReadFailureInvalidatesEveryReadyObject() {
        String value = System.getenv("KSE_TEST_BOOT_IMAGE");
        Assumptions.assumeTrue(value != null && Files.isRegularFile(Path.of(value)));
        ArtifactSource boot = fileSource(Path.of(value));
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var first = new FactQuery.InitializedObject("first", "init_cred", "cred", policy);
        var second = new FactQuery.InitializedObject("second", "init_cred", "cred", policy);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(first, second));
        var material = ((BtfConversionOutcome.Completed) KernelBtfConversions.fromAndroidBoot(
                boot, BtfTarget.AARCH64_LE)).material();
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource brokenImage = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return 4096; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    throw new java.io.IOException("injected read failure");
                }
                @Override public void close() {}
            };
        };
        var outcome = KernelExtractors.analyzer().analyze(request, List.of(
                new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                new ProviderCall<>(KernelExtractors.staticData(),
                        new StaticDataInput.AndroidBootForAnalysis(brokenImage, UInt64.fromBits(0)))));
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(1, opens.get());
        assertEquals(SourceState.READ_FAILED, report.sources().get(report.sources().size() - 1).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(first).state());
        assertEquals(FactState.NO_CANDIDATE, report.result(second).state());
        assertFalse(report.result(first).complete());
        assertFalse(report.result(second).complete());
    }

    @Test void selectedStaticProviderExceptionHasNoPartialReport() {
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        KernelEvidenceProvider<StaticDataInput> broken = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest query, StaticDataInput input) {
                throw new IllegalStateException("injected provider failure");
            }
        };
        ArtifactSource forbidden = () -> { throw new AssertionError("image must not open"); };
        var result = KernelExtractors.analyzer().analyze(request, List.of(new ProviderCall<>(broken,
                new StaticDataInput.AndroidBootForAnalysis(forbidden, UInt64.fromBits(0)))));
        assertEquals(FailureStage.COORDINATION,
                ((ExtractionOutcome.Failed<CombinedFactReport>) result).stage());
    }
    private static AnalysisRequest request() {
        return new AnalysisRequest(List.of(new FactQuery.MemberOffset("cred.usage", "cred",
                List.of("usage"), new VerificationPolicy.RequireIndependentFamilies(1))));
    }

    @Test void emptyProviderSelectionHasExplicitNoInputResult() {
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request(), List.of());
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.attempts().isEmpty());
        assertEquals(FactState.UNSUPPORTED, report.fact("cred.usage").state());
        assertEquals(FactAttempt.State.NO_INPUT, report.fact("cred.usage").attempts().get(0).state());
        assertFalse(report.fact("cred.usage").usable());
    }

    @Test void failedProviderCallsRemainOrderedObservations() {
        KernelEvidenceProvider<String> unavailable = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request(),
                List.of(new ProviderCall<>(unavailable, "first"), new ProviderCall<>(unavailable, "second")));
        CombinedFactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(2, report.attempts().size());
        assertEquals(0, report.attempts().get(0).callOrdinal());
        assertEquals(1, report.attempts().get(1).callOrdinal());
        assertEquals(FactState.FAILED, report.fact("cred.usage").state());
    }

    @Test void callsSharingOneSourceAreSerialized() {
        ArtifactSource source = () -> { throw new AssertionError("mock source must not open"); };
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        KernelEvidenceProvider<SymbolInput> provider = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                int current = active.incrementAndGet();
                maximum.accumulateAndGet(current, Math::max);
                active.decrementAndGet();
                return new ExtractionOutcome.Rejected<>(RejectionStage.INPUT_ACQUISITION,
                        new ExtractionFailure(new StableCode("source.unavailable"),
                                new StableCode("source.test")));
            }
        };
        var calls = List.of(new ProviderCall<>(provider, new SymbolInput.SystemMap(source)),
                new ProviderCall<>(provider, new SymbolInput.ProcKallsyms(source)));
        AnalysisRequest symbolRequest = new AnalysisRequest(List.of(new FactQuery.SymbolLookup(
                "init_cred", "init_cred", AddressSpace.TEXT_RELATIVE,
                new VerificationPolicy.RequireIndependentFamilies(1))));
        assertInstanceOf(ExtractionOutcome.Completed.class,
                KernelExtractors.analyzer().analyze(symbolRequest, calls));
        assertEquals(1, maximum.get());
    }

    @Test void preexistingInterruptCancelsWithoutStartingProvider() {
        Thread.currentThread().interrupt();
        try {
            assertInstanceOf(ExtractionOutcome.Cancelled.class,
                    KernelExtractors.analyzer().analyze(request(), List.of()));
        } finally {
            Thread.interrupted();
        }
    }

    @Test void providerCancellationAndCleanupFailureHaveNoPartialReport() {
        KernelEvidenceProvider<String> cancelled = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            }
        };
        assertInstanceOf(ExtractionOutcome.Cancelled.class,
                KernelExtractors.analyzer().analyze(request(), List.of(new ProviderCall<>(cancelled, "input"))));
        KernelEvidenceProvider<String> cleanupFailed = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                return new ExtractionOutcome.Failed<>(FailureStage.CLEANUP,
                        new ExtractionFailure(new StableCode("cleanup.failed"),
                                new StableCode("cleanup.test")));
            }
        };
        ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer().analyze(request(),
                List.of(new ProviderCall<>(cleanupFailed, "input")));
        assertEquals(FailureStage.CLEANUP, ((ExtractionOutcome.Failed<CombinedFactReport>) outcome).stage());
    }
}
