package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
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
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var pid = FactQuery.memberOffset("task_struct", List.of("pid"), policy);
        var size = FactQuery.typeSize("cred", policy);
        var layout = FactQuery.structLayout("cred", policy);
        var symbol = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, policy);
        var object = FactQuery.initializedObject("init_cred", "cred", policy);
        AnalysisRequest request = AnalysisRequest.of(pid, size, layout, symbol, object);
        var outcome = analyzePreparedBoot(request, boot);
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
        var policy = new VerificationPolicy.RequireIndependentFamilies(1);
        var object = FactQuery.initializedObject("init_cred", "kse_absent_type", policy);
        var layout = FactQuery.structLayout("kse_absent_type", policy);
        var symbol = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE, policy);
        AnalysisRequest request = AnalysisRequest.of(object, layout, symbol);
        var outcome = analyzePreparedBoot(request, boot);
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        var report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(FactState.NO_CANDIDATE, report.result(object).state());
        assertEquals(FactState.VALUE, report.result(symbol).state());
        assertEquals(request, report.request());
    }

    @Test public void preInterruptedCallDoesNotOpenSource() {
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source = () -> { opens.incrementAndGet(); throw new AssertionError(); };
        AnalysisRequest request = AnalysisRequest.of(FactQuery.symbol("init_cred",
                AddressSpace.TEXT_RELATIVE, new VerificationPolicy.RequireIndependentFamilies(1)));
        Thread.currentThread().interrupt();
        try {
            assertTrue(analyzePreparedBoot(request, source) instanceof ExtractionOutcome.Cancelled<?>);
            assertEquals(0, opens.get());
        } finally {
            Thread.interrupted();
        }
    }

    private static ExtractionOutcome<CombinedFactReport> analyzePreparedBoot(
            AnalysisRequest request, ArtifactSource source) {
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        if (!(preparation instanceof PreparationOutcome.Ready ready)) {
            if (preparation instanceof PreparationOutcome.Cancelled cancelled)
                return new ExtractionOutcome.Cancelled<>(cancelled.reason());
            if (preparation instanceof PreparationOutcome.Rejected rejected)
                return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
            if (preparation instanceof PreparationOutcome.Failed failed)
                return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
            throw new AssertionError(preparation);
        }
        try (PreparedResources owner = ready.resources()) {
            List<KernelResource> resources = owner.resources();
            var offsets = resources.stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).collect(java.util.stream.Collectors.toMap(
                            image -> image, image -> UInt64.fromBits(0)));
            return AndroidKernelExtractors.analyzer().analyzePrepared(request, resources, offsets, List.of());
        } catch (java.io.IOException failure) {
            return new ExtractionOutcome.Failed<>(FailureStage.CLEANUP,
                    new ExtractionFailure(new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                            "analysis.cleanup_failed"), new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                            "test.owner_close_failed")));
        }
    }
}
