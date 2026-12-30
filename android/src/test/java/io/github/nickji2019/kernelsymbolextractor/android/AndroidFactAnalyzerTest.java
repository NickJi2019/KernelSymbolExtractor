/*
 * Tests Android fact analysis over prepared artifacts and checks cancellation and independent
 * provider behavior.
 */

package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import java.nio.ByteBuffer;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import org.junit.Test;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Android facade uses the same blocking fact report as ordinary JVM callers. */
public final class AndroidFactAnalyzerTest {
    /** Creates an artifact source backed by the specified test path. */
    private static ArtifactSource fileSource(Path path) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                /** Returns the file size exposed by this source. */
                @Override
                public long size() {
                    return size;
                }

                /** Reads the requested file range. */
                @Override
                public ByteBuffer readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ModelSupport.copyBytes(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }

                /** Closes the file-backed source. */
                @Override
                public void close() throws java.io.IOException {
                    file.close();
                }
            };
        };
    }

    /** Analyzes a prepared boot source with the supplied request. */
    private static ExtractionOutcome<CombinedFactReport> analyzePreparedBoot(
            AnalysisRequest request, ArtifactSource source) {
        PreparationOutcome preparation = KernelResources.prepare(KernelSourceAccess.create(SourceKind.ANDROID_BOOT, source, null, null));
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
            var offsets =
                    resources.stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .collect(
                                    java.util.stream.Collectors.toMap(
                                            image -> image, image -> UInt64.fromBits(0)));
            return AndroidKernelExtractors.analyzer()
                    .analyzePrepared(request, resources, offsets, List.of());
        } catch (java.io.IOException failure) {
            return new ExtractionOutcome.Failed<>(
                    FailureStage.CLEANUP,
                    new ExtractionFailure(
                            new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                    "analysis.cleanup_failed"),
                            new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                    "test.owner_close_failed")));
        }
    }

    /** Checks that the real A301SO input yields layout, symbol, and initialized-object facts. */
    @Test
    public void realA301soReturnsLayoutSymbolAndInitializedObject() {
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
        assertEquals(
                176L,
                report.result(object).candidates().get(0).value().value().byteSize().toBits());
        assertEquals(3, report.attempts().size());
    }

    /** Checks that a missing layout preserves symbol facts and avoids reading the image. */
    @Test
    public void missingLayoutKeepsSymbolAndDoesNotReadImage() {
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

    /** Checks that an already-interrupted call returns without opening its source. */
    @Test
    public void preInterruptedCallDoesNotOpenSource() {
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source =
                () -> {
                    opens.incrementAndGet();
                    throw new AssertionError();
                };
        AnalysisRequest request =
                AnalysisRequest.of(
                        FactQuery.symbol(
                                "init_cred",
                                AddressSpace.TEXT_RELATIVE,
                                new VerificationPolicy.RequireIndependentFamilies(1)));
        Thread.currentThread().interrupt();
        try {
            assertTrue(
                    analyzePreparedBoot(request, source) instanceof ExtractionOutcome.Cancelled<?>);
            assertEquals(0, opens.get());
        } finally {
            Thread.interrupted();
        }
    }
}
