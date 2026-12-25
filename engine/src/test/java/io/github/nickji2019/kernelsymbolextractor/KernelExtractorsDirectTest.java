package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionPhase;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionTerminalKind;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class KernelExtractorsDirectTest {
    @Test void directSingleSourceClosesItsLeaseBeforeReturningMaterializedReport() {
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        byte[] btf = tinyBtf();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return btf.length; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (offset < 0 || length < 1 || offset > btf.length || length > btf.length - offset)
                        throw new java.io.IOException("range");
                    return ByteChunk.copyOf(ByteBuffer.wrap(btf, (int) offset, length).slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        FactQuery.TypeSize query = FactQuery.typeSize("int");

        CombinedFactReport report = KernelExtractors.extract(KernelSource.rawBtf(
                source, BtfTarget.AARCH64_LE), query);

        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
        assertTrue(report.result(query).usable());
        assertEquals(4, report.result(query).candidates().get(0).value().value().toBits());
    }

    @Test void directMultiSourceDeduplicatesOnlyRepeatedSourceObjectAndClosesEarlierOwnerOnFailure() {
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        byte[] btf = tinyBtf();
        ArtifactSource source = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return btf.length; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (offset < 0 || length < 1 || offset > btf.length || length > btf.length - offset)
                        throw new java.io.IOException("range");
                    return ByteChunk.copyOf(ByteBuffer.wrap(btf, (int) offset, length).slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        KernelSource root = KernelSource.rawBtf(source, BtfTarget.AARCH64_LE);
        var query = FactQuery.typeSize("int");
        var report = KernelExtractors.extract(java.util.List.of(root, root), query);
        assertTrue(report.result(query).usable());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());

        AtomicInteger firstClosed = new AtomicInteger();
        ArtifactSource first = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return btf.length; }
            @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                if (offset < 0 || length < 1 || offset > btf.length || length > btf.length - offset)
                    throw new java.io.IOException("range");
                return ByteChunk.copyOf(ByteBuffer.wrap(btf, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() { firstClosed.incrementAndGet(); }
        };
        ArtifactSource secondFails = () -> { throw new java.io.IOException("open failed"); };
        KernelExtractionException failure = assertThrows(KernelExtractionException.class,
                () -> KernelExtractors.extract(java.util.List.of(
                        KernelSource.rawBtf(first, BtfTarget.AARCH64_LE),
                        KernelSource.rawBtf(secondFails, BtfTarget.AARCH64_LE)), query));
        assertEquals(KernelExtractionPhase.PREPARATION, failure.phase());
        assertEquals(1, firstClosed.get());
    }

    @Test void directInputValidationHappensBeforeOpeningSources() {
        AtomicInteger opens = new AtomicInteger();
        ArtifactSource source = () -> { opens.incrementAndGet(); throw new java.io.IOException(); };
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                KernelSource.rawBtf(source, BtfTarget.AARCH64_LE)));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                java.util.Collections.singletonList(null), FactQuery.typeSize("int")));
        assertEquals(0, opens.get());
    }

    @Test void everyInvalidRequestIsCheckedBeforeAnyRootOpens() {
        AtomicInteger opens = new AtomicInteger();
        KernelSource root = KernelSource.rawBtf(() -> {
            opens.incrementAndGet();
            throw new java.io.IOException("must not open");
        }, BtfTarget.AARCH64_LE);
        var query = FactQuery.typeSize("int");
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                (KernelSource) null, query));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                (java.util.List<KernelSource>) null, query));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                java.util.List.of(), query));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                java.util.Arrays.asList(root, null), query));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                root, (FactQuery<?>[]) null));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.extract(
                root, query, null));
        assertEquals(0, opens.get());
    }

    @Test void preInterruptedCallPreservesFlagAndNeverOpens() {
        AtomicInteger opens = new AtomicInteger();
        KernelSource root = KernelSource.rawBtf(() -> {
            opens.incrementAndGet();
            throw new java.io.IOException("must not open");
        }, BtfTarget.AARCH64_LE);
        Thread.currentThread().interrupt();
        try {
            var cancelled = assertThrows(KernelExtractionCancelledException.class,
                    () -> KernelExtractors.extract(root, FactQuery.typeSize("int")));
            assertEquals(KernelExtractionPhase.PREPARATION, cancelled.phase());
            assertEquals(CancellationReason.CALLER_REQUEST, cancelled.reason());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, opens.get());
        } finally { Thread.interrupted(); }
    }

    @Test void separateRootsAndRepeatedCallsAcquireIndependentLeases() {
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = countedSource(tinyBtf(), opens, closes, null);
        var first = KernelSource.rawBtf(source, BtfTarget.AARCH64_LE);
        var second = KernelSource.rawBtf(source, BtfTarget.AARCH64_LE);
        var query = FactQuery.typeSize("int");
        var report = KernelExtractors.extract(java.util.List.of(first, second), query, query);
        assertEquals(java.util.List.of(query), report.request().queries());
        assertTrue(report.result(query).usable());
        assertEquals(2, opens.get());
        assertEquals(2, closes.get());
        assertTrue(KernelExtractors.extract(first, query).result(query).usable());
        assertEquals(3, opens.get());
        assertEquals(3, closes.get());
    }

    @Test void successfulAnalysisCannotReturnReportWhenCleanupFailsAndAllOwnersClose() {
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        var first = KernelSource.rawBtf(countedSource(tinyBtf(), opens, closes,
                new java.io.IOException("first close")), BtfTarget.AARCH64_LE);
        var second = KernelSource.rawBtf(countedSource(tinyBtf(), opens, closes,
                new java.io.IOException("second close")), BtfTarget.AARCH64_LE);
        var failure = assertThrows(KernelExtractionException.class, () -> KernelExtractors.extract(
                java.util.List.of(first, second), FactQuery.typeSize("int")));
        assertEquals(KernelExtractionPhase.CLEANUP, failure.phase());
        assertEquals(KernelExtractionTerminalKind.FAILED, failure.terminalKind());
        assertEquals("cleanup.failed", failure.code());
        assertNotNull(failure.getCause());
        assertTrue(failure.getSuppressed().length >= 1);
        assertEquals(2, opens.get());
        assertEquals(2, closes.get());
    }

    @Test void cleanupFailureTakesPriorityOverSecondRootFailure() {
        AtomicInteger closes = new AtomicInteger();
        var first = KernelSource.rawBtf(countedSource(tinyBtf(), new AtomicInteger(), closes,
                new java.io.IOException("close failed")), BtfTarget.AARCH64_LE);
        var second = KernelSource.rawBtf(() -> { throw new java.io.IOException("open failed"); },
                BtfTarget.AARCH64_LE);
        var failure = assertThrows(KernelExtractionException.class, () -> KernelExtractors.extract(
                java.util.List.of(first, second), FactQuery.typeSize("int")));
        assertEquals(KernelExtractionPhase.CLEANUP, failure.phase());
        assertTrue(java.util.Arrays.stream(failure.getSuppressed()).anyMatch(thrown ->
                thrown instanceof KernelExtractionException original
                        && original.phase() == KernelExtractionPhase.PREPARATION));
        assertEquals(1, closes.get());
    }

    @Test void vmErrorFromLaterRootIsNotConvertedAndEarlierOwnerCloses() {
        AtomicInteger closes = new AtomicInteger();
        var first = KernelSource.rawBtf(countedSource(tinyBtf(), new AtomicInteger(), closes, null),
                BtfTarget.AARCH64_LE);
        InternalError fatal = new InternalError("injected VM error");
        var second = KernelSource.rawBtf(() -> { throw fatal; }, BtfTarget.AARCH64_LE);
        assertSame(fatal, assertThrows(InternalError.class, () -> KernelExtractors.extract(
                java.util.List.of(first, second), FactQuery.typeSize("int"))));
        assertEquals(1, closes.get());
    }

    @Test void emptyReadySourceRetainsItsAttemptWithoutThrowing() {
        AtomicInteger closes = new AtomicInteger();
        var query = FactQuery.typeSize("int", ProviderKind.BTF);
        var report = KernelExtractors.extract(KernelSource.rawBtf(countedSource(new byte[0],
                new AtomicInteger(), closes, null), BtfTarget.AARCH64_LE), query);
        assertFalse(report.result(query).complete());
        assertTrue(report.result(query).candidates().isEmpty());
        assertTrue(report.result(query).attempts().stream().anyMatch(attempt ->
                attempt.reason().value().equals("input.empty")), report.result(query).toString());
        assertEquals(1, closes.get());
    }

    @Test void sameFactWithDifferentSelectionsKeepsResultsAndEvidenceSeparate() {
        var btf = FactQuery.typeSize("int", ProviderKind.BTF);
        var symbols = FactQuery.typeSize("int", ProviderKind.SYMBOL);
        var report = KernelExtractors.extract(KernelSource.rawBtf(countedSource(tinyBtf(),
                new AtomicInteger(), new AtomicInteger(), null), BtfTarget.AARCH64_LE),
                btf, symbols, btf);
        assertEquals(java.util.List.of(btf, symbols), report.request().queries());
        assertTrue(report.result(btf).usable());
        assertTrue(report.result(btf).candidates().get(0).evidence().stream().allMatch(
                evidence -> evidence.providerKind() == ProviderKind.BTF));
        assertTrue(report.result(symbols).candidates().isEmpty());
        assertFalse(report.result(symbols).complete());
        assertFalse(report.result(symbols).usable());
    }

    @Test void fatalClosePreservesIdentityAndClosesAllEarlierOwners() {
        InternalError fatal = new InternalError("close fatal");
        AtomicInteger firstCloses = new AtomicInteger();
        AtomicInteger fatalCloses = new AtomicInteger();
        byte[] bytes = tinyBtf();
        ArtifactSource fatalSource = () -> new ArtifactSource.ReadLease() {
            public long size() { return bytes.length; }
            public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer());
            }
            public void close() { fatalCloses.incrementAndGet(); throw fatal; }
        };
        InternalError actual = assertThrows(InternalError.class, () -> KernelExtractors.extract(
                java.util.List.of(KernelSource.rawBtf(countedSource(bytes, new AtomicInteger(),
                        firstCloses, null), BtfTarget.AARCH64_LE),
                        KernelSource.rawBtf(fatalSource, BtfTarget.AARCH64_LE)), FactQuery.typeSize("int")));
        assertSame(fatal, actual);
        assertEquals(1, fatalCloses.get());
        assertEquals(1, firstCloses.get());
    }

    @Test void preparationReportedCleanupFailureMapsToCleanupPhase() {
        ArtifactSource broken = () -> new ArtifactSource.ReadLease() {
            public long size() { return 64; }
            public ByteChunk readFully(long offset, int length) throws java.io.IOException { throw new java.io.IOException("read"); }
            public void close() throws java.io.IOException { throw new java.io.IOException("close"); }
        };
        KernelExtractionException actual = assertThrows(KernelExtractionException.class,
                () -> KernelExtractors.extract(KernelSource.rawBtf(broken, BtfTarget.AARCH64_LE),
                        FactQuery.typeSize("int")));
        assertEquals(KernelExtractionPhase.CLEANUP, actual.phase());
        assertEquals(FailureStage.CLEANUP.name(), actual.stage());
    }

    @Test void excludedExternalProviderIsNeverInvokedOrAllowedToInvalidateTheCall() {
        AtomicInteger calls = new AtomicInteger();
        var query = FactQuery.typeSize("int", ProviderKind.BTF);
        KernelEvidenceProvider<String> excluded = new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.ARM64_DISASSEMBLY; }
            @Override public boolean supports(FactQuery<?> q, String input) { return true; }
            @Override public ExtractionOutcome<ProviderFactReport> extract(AnalysisRequest request, String input) {
                calls.incrementAndGet();
                throw new AssertionError("excluded provider executed");
            }
        };
        var outcome = KernelExtractors.analyzer().analyzePrepared(AnalysisRequest.of(query),
                java.util.List.of(), java.util.List.of(new ProviderCall<>(excluded, "fixture")));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        assertEquals(0, calls.get());
    }

    @Test void readFailureWithFatalPreReadyClosePreservesTheFatalIdentity() {
        InternalError fatal = new InternalError("close VM error");
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return 128; }
            @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                throw new java.io.IOException("read failure");
            }
            @Override public void close() { closes.incrementAndGet(); throw fatal; }
        };
        assertSame(fatal, assertThrows(InternalError.class, () -> KernelExtractors.extract(
                KernelSource.rawBtf(source, BtfTarget.AARCH64_LE), FactQuery.typeSize("int"))));
        assertEquals(1, closes.get());
    }

    @Test void sameFatalCloseObjectFromTwoOwnersDoesNotPreventEitherClose() {
        InternalError fatal = new InternalError("shared close VM error");
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final byte[] bytes = tinyBtf();
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length).slice().asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); throw fatal; }
        };
        assertSame(fatal, assertThrows(InternalError.class, () -> KernelExtractors.extract(
                java.util.List.of(KernelSource.rawBtf(source, BtfTarget.AARCH64_LE),
                        KernelSource.rawBtf(source, BtfTarget.AARCH64_LE)), FactQuery.typeSize("int"))));
        assertEquals(2, closes.get());
    }

    private static ArtifactSource countedSource(byte[] bytes, AtomicInteger opens,
            AtomicInteger closes, java.io.IOException closeFailure) {
        return () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return bytes.length; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    if (offset < 0 || length < 1 || offset > bytes.length || length > bytes.length - offset)
                        throw new java.io.IOException("range");
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length)
                            .slice().asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException {
                    closes.incrementAndGet();
                    if (closeFailure != null) throw closeFailure;
                }
            };
        };
    }

    private static byte[] tinyBtf() {
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0};
        ByteBuffer output = ByteBuffer.allocate(24 + 16 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        output.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        output.putInt(24).putInt(0).putInt(16).putInt(16).putInt(strings.length);
        output.putInt(1).putInt(1 << 24).putInt(4).putInt(32).put(strings);
        return output.array();
    }
}
