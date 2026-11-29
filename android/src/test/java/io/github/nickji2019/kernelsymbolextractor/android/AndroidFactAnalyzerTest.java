package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Android facade uses the same blocking fact report as ordinary JVM callers. */
public final class AndroidFactAnalyzerTest {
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

    @Test public void realA301soReturnsLayoutSymbolAndInitializedObject() {
        String text = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)));
        ArtifactSource boot = fileSource(Path.of(text));
        var material = ((BtfConversionOutcome.Completed) AndroidBtfConversions.fromAndroidBoot(
                boot, BtfTarget.AARCH64_LE)).material();
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var pid = new FactQuery.MemberOffset("task.pid", "task_struct", List.of("pid"), policy);
        var size = new FactQuery.TypeSize("cred.size", "cred", policy);
        var object = new FactQuery.InitializedObject("cred.initialized", "init_cred", "cred", policy);
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(pid, size, object));
        var outcome = AndroidKernelExtractors.analyzer().analyze(request, List.of(
                new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                new ProviderCall<>(new AndroidStaticDataProvider(),
                        new StaticDataInput.AndroidBootForAnalysis(boot, UInt64.fromBits(0)))));
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(1496L, report.result(pid).candidates().get(0).value().value().toBits());
        assertEquals(176L, report.result(size).candidates().get(0).value().value().toBits());
        assertTrue(report.result(object).usable());
        assertEquals(176L, report.result(object).candidates().get(0).value().value().byteSize().toBits());
        assertEquals(3, report.attempts().size());
    }

    @Test public void missingLayoutKeepsSymbolAndDoesNotReadImage() {
        String text = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(text != null && Files.isRegularFile(Path.of(text)));
        ArtifactSource boot = fileSource(Path.of(text));
        var material = ((BtfConversionOutcome.Completed) AndroidBtfConversions.fromAndroidBoot(
                boot, BtfTarget.AARCH64_LE)).material();
        var object = new FactQuery.InitializedObject("missing", "init_cred", "kse_absent_type",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource image = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var outcome = AndroidKernelExtractors.analyzer().analyze(request, List.of(
                new ProviderCall<>(KernelExtractors.btf(), new BtfInput.Materials(List.of(material))),
                new ProviderCall<>(KernelExtractors.symbols(), new SymbolInput.AndroidBoot(boot)),
                new ProviderCall<>(new AndroidStaticDataProvider(),
                        new StaticDataInput.AndroidBootForAnalysis(image, UInt64.fromBits(0)))));
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(FactState.VALUE, report.fact("missing.symbol").state());
        assertEquals(0, opens.get());
        assertEquals(SourceState.NOT_OPENED, report.sources().get(report.sources().size() - 1).state());
    }

    @Test public void analysisOnlyInputIsRejectedBeforeOpen() {
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource image = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        var object = new FactQuery.InitializedObject("object", "init_cred", "cred",
                new VerificationPolicy.RequireIndependentFamilies(1));
        AnalysisRequest request = AnalysisRequest.withObjectDependencies(List.of(object));
        var outcome = new AndroidStaticDataProvider().extract(request,
                new StaticDataInput.AndroidBootForAnalysis(image, UInt64.fromBits(0)));
        assertTrue(outcome instanceof ExtractionOutcome.Rejected<?>);
        assertEquals(0, opens.get());
    }

    @Test public void preInterruptedCallDoesNotOpenSource() {
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        AnalysisRequest request = new AnalysisRequest(List.of(new FactQuery.SymbolLookup(
                "init_cred", "init_cred", AddressSpace.TEXT_RELATIVE,
                new VerificationPolicy.RequireIndependentFamilies(1))));
        Thread.currentThread().interrupt();
        try {
            assertTrue(AndroidKernelExtractors.analyzer().analyze(request, List.of(
                    new ProviderCall<>(KernelExtractors.symbols(),
                            new SymbolInput.AndroidBoot(source)))) instanceof ExtractionOutcome.Cancelled<?>);
            assertEquals(0, opens.get());
        } finally {
            Thread.interrupted();
        }
    }
}
