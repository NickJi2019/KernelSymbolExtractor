package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.io.IOException;
import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Public caller tests using event-controlled sources rather than elapsed-time performance claims. */
@Timeout(20)
final class ExtractionTaskTest {
    static final FactQuery.SymbolLookup QUERY = FactQuery.symbol("sample", AddressSpace.STATIC_VIRTUAL);
    static final byte[] MAP = "ffffff8008001000 T sample\n".getBytes(StandardCharsets.US_ASCII);

    static ArtifactSource.ReadLease lease(AtomicInteger closed, boolean failClose) {
        return new ArtifactSource.ReadLease() {
            public long size() { return MAP.length; }
            public ByteBuffer readFully(long offset, int length) {
                return ModelSupport.copyBytes(ByteBuffer.wrap(MAP, (int) offset, length).slice().asReadOnlyBuffer());
            }
            public void close() throws IOException {
                closed.incrementAndGet();
                if (failClose) throw new IOException("test cleanup failure");
            }
        };
    }

    @Test void unselectedRootsFinishWithoutOpeningEvenWhenTheyShareTheSelectedInput() throws Exception {
        AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();
        ArtifactSource shared = () -> {
            opens.incrementAndGet();
            return lease(closes, false);
        };
        var unused = TestSources.rawBtf(shared, BtfTarget.AARCH64_LE);
        var map = TestSources.systemMap(shared);
        var broken = TestSources.rawBtf(() -> {
            throw new AssertionError("unrelated source opened");
        }, BtfTarget.AARCH64_LE);
        try (var task = KernelExtractors.extractAsync(List.of(unused, unused, map, broken), QUERY)) {
            assertTrue(task.await().result(QUERY).usable());
            var progress = task.progress();
            assertEquals(List.of(0, 2, 3), progress.sources().stream().map(SourceProgress::inputIndex).toList());
            assertEquals(List.of(0L, 1L, 0L), progress.sources().stream().map(SourceProgress::completedSteps).toList());
            assertTrue(progress.sources().stream().allMatch(s -> s.state() == SourceExecutionState.FINISHED));
            assertEquals(6, progress.completedUnits());
            assertEquals(progress.totalUnits().orElseThrow(), progress.completedUnits());
        }
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    @Test void allSkippedStillMergeAndCleanUpWithoutFabricatingAttempts() throws Exception {
        var unused = TestSources.rawBtf(() -> {
            throw new AssertionError("empty selection opened");
        }, BtfTarget.AARCH64_LE);
        try (var task = KernelExtractors.extractAsync(unused, QUERY)) {
            var report = task.await();
            assertTrue(report.sources().isEmpty());
            assertTrue(report.attempts().isEmpty());
            assertFalse(report.result(QUERY).usable());
            var progress = task.progress();
            assertEquals(3, progress.totalUnits().orElseThrow());
            assertEquals(3, progress.completedUnits());
            assertEquals(0, progress.sources().get(0).totalSteps().orElseThrow());
        }
    }

    @Test void unavailableCodeDoesNotOpenSymbolRootOrLoseCallerResult() {
        var onlyCode = FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY);
        var unused = TestSources.systemMap(() -> { throw new AssertionError("no consuming Image"); });
        var report = KernelExtractors.withCodeRules(example.TaskRules.create()).extract(unused, onlyCode);
        assertFalse(report.result(onlyCode).usable());
        assertFalse(report.result(onlyCode).attempts().isEmpty());
    }

    @Test void selectedFailureStillStopsAfterSkippedSlotsAndClosesPreviousOwner() {
        AtomicInteger opens = new AtomicInteger(), closes = new AtomicInteger();
        var good = TestSources.systemMap(() -> lease(closes, false));
        var unused = TestSources.rawBtf(() -> { throw new AssertionError("unselected"); }, BtfTarget.AARCH64_LE);
        var broken = TestSources.systemMap(() -> {
            opens.incrementAndGet();
            throw new IOException("selected");
        });
        var failure = assertThrows(KernelExtractionException.class, () ->
                KernelExtractors.extract(List.of(unused, good, unused, broken), new ExtractionOptions(1), QUERY));
        assertEquals(KernelExtractionPhase.PREPARATION, failure.phase());
        assertEquals("resource.open_failed", failure.detailCode());
        assertEquals(1, opens.get());
        assertEquals(1, closes.get());
    }

    @Test void emptySelectedRootDoesNotClaimUnrelatedFacts() {
        var types = FactQuery.typeSize("int");
        var empty = TestSources.rawBtf(ByteBuffer.allocate(0), BtfTarget.AARCH64_LE);
        var report = KernelExtractors.extract(empty, types, QUERY);
        assertEquals(List.of(ProviderKind.BTF), report.attempts().stream().map(a -> a.kind()).toList());
        assertTrue(report.result(types).attempts().stream().anyMatch(a -> a.reason().value().equals("input.empty")));
        assertFalse(report.result(QUERY).attempts().stream().anyMatch(a -> a.reason().value().equals("input.empty")));
    }

    @Test void taskReturnsBeforeIoAndSnapshotsArguments() throws Exception {
        CountDownLatch opened = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source = () -> {
            opened.countDown();
            try { release.await(); } catch (InterruptedException ex) {
                Thread.currentThread().interrupt(); throw new IOException(ex);
            }
            return lease(closed, false);
        };
        var root = TestSources.systemMap(source);
        var sources = new ArrayList<>(List.of(root, root));
        FactQuery<?>[] queries = { QUERY };
        try (var task = KernelExtractors.extractAsync(sources, queries)) {
            sources.clear(); queries[0] = null;
            assertTrue(opened.await(5, TimeUnit.SECONDS));
            var before = task.progress();
            assertEquals(ExtractionState.RUNNING, before.state());
            assertTrue(before.totalUnits().isEmpty());
            assertEquals(1, before.sources().size());
            release.countDown();
            var report = task.await();
            assertTrue(report.result(QUERY).usable());
            assertSame(report, task.await());
            assertEquals(1, closed.get());
            var after = task.progress();
            assertEquals(ExtractionState.SUCCEEDED, after.state());
            assertEquals(after.totalUnits().orElseThrow(), after.completedUnits());
            assertTrue(after.revision() > before.revision());
            assertFalse(task.cancel());
        } finally { release.countDown(); }
    }

    @Test void cancelInterruptsSingleSourceCoordinatorAndWaitsForCleanup() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source = () -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); } catch (InterruptedException ex) {
                interrupted.countDown(); Thread.currentThread().interrupt();
            }
            return lease(closed, false);
        };
        try (var task = KernelExtractors.extractAsync(TestSources.systemMap(source), QUERY)) {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(task.cancel()); assertFalse(task.cancel());
            assertTrue(interrupted.await(5, TimeUnit.SECONDS));
            assertThrows(KernelExtractionCancelledException.class, task::await);
            assertEquals(1, closed.get());
            assertEquals(ExtractionState.CANCELLED, task.progress().state());
        }
    }

    @Test void interruptedWaitDoesNotCancelAndCleanupExceptionsAreIndependent() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source = () -> {
            entered.countDown();
            try { release.await(); } catch (InterruptedException ex) {
                Thread.currentThread().interrupt(); throw new IOException(ex);
            }
            return lease(closed, true);
        };
        var task = KernelExtractors.extractAsync(TestSources.systemMap(source), QUERY);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class, task::await);
            assertFalse(Thread.currentThread().isInterrupted());
            assertFalse(task.progress().cancellationRequested());
            release.countDown();
            var first = assertThrows(KernelExtractionException.class, task::await);
            var second = assertThrows(KernelExtractionException.class, task::await);
            assertNotSame(first, second);
            assertEquals(KernelExtractionPhase.CLEANUP, first.phase());
            var fromTry = assertThrows(KernelExtractionException.class, () -> {
                try (task) { task.await(); }
            });
            assertEquals(1, fromTry.getSuppressed().length);
            assertNotSame(fromTry, fromTry.getSuppressed()[0]);
            assertEquals(1, closed.get());
        } finally {
            release.countDown();
            try { task.close(); } catch (KernelExtractionException expected) { }
        }
    }

    @Test void independentSourcesOverlapPreparationAndAnalysisButRespectLimit() throws Exception {
        CountDownLatch preparing = new CountDownLatch(2), releasePrepare = new CountDownLatch(1);
        CountDownLatch analyzing = new CountDownLatch(2), releaseAnalyze = new CountDownLatch(1);
        AtomicReference<ExtractionTask> handle = new AtomicReference<>();
        AtomicInteger active = new AtomicInteger(), maximum = new AtomicInteger(), closes = new AtomicInteger();
        List<KernelSource> roots = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            roots.add(TestSources.systemMap(new ArtifactSource() {
                public ReadLease openRead() throws IOException {
                    maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
                    preparing.countDown();
                    waitFor(releasePrepare);
                    active.decrementAndGet();
                    return new ReadLease() {
                        boolean firstAnalysisRead = true;
                        public long size() { return MAP.length; }
                        public ByteBuffer readFully(long offset, int length) throws IOException {
                            if (firstAnalysisRead && handle.get() != null
                                    && handle.get().progress().stage() == ExtractionStage.ANALYZING) {
                                firstAnalysisRead = false;
                                analyzing.countDown(); waitFor(releaseAnalyze);
                            }
                            return ModelSupport.copyBytes(ByteBuffer.wrap(MAP, (int) offset, length).slice().asReadOnlyBuffer());
                        }
                        public void close() { closes.incrementAndGet(); }
                    };
                }
            }));
        }
        try (var task = KernelExtractors.extractAsync(roots, new ExtractionOptions(2), QUERY)) {
            handle.set(task);
            assertTrue(preparing.await(5, TimeUnit.SECONDS));
            assertEquals(2, maximum.get());
            releasePrepare.countDown();
            assertTrue(analyzing.await(5, TimeUnit.SECONDS));
            var progress = task.progress();
            assertEquals(ExtractionStage.ANALYZING, progress.stage());
            assertEquals(10, progress.totalUnits().orElseThrow()); // four roots + four steps + merge + cleanup
            assertEquals(4, progress.completedUnits());
            assertEquals(2, progress.sources().stream().filter(x -> x.state() == SourceExecutionState.ANALYZING).count());
            releaseAnalyze.countDown();
            var parallel = task.await();
            assertEquals(4, closes.get());
            var serial = KernelExtractors.extract(roots, new ExtractionOptions(1), QUERY);
            assertEquals(serial.result(QUERY), parallel.result(QUERY));
            assertEquals(serial.sources(), parallel.sources());
        } finally { releasePrepare.countDown(); releaseAnalyze.countDown(); }
    }

    @Test void oneWorkerOptionKeepsAllSourcesOnSynchronousCaller() {
        Thread caller = Thread.currentThread();
        AtomicInteger closed = new AtomicInteger();
        List<KernelSource> roots = new ArrayList<>();
        for (int i = 0; i < 3; i++) roots.add(TestSources.systemMap(new ArtifactSource() {
            public ReadLease openRead() {
                assertSame(caller, Thread.currentThread());
                return lease(closed, false);
            }
        }));
        assertTrue(KernelExtractors.extract(roots, new ExtractionOptions(1), QUERY).result(QUERY).usable());
        assertEquals(3, closed.get());
    }

    @Test void sharedSourceDescriptorsDoNotOverlapAndCloseInReverseInputOrder() throws Exception {
        AtomicInteger opened = new AtomicInteger(), active = new AtomicInteger();
        List<Integer> closed = Collections.synchronizedList(new ArrayList<>());
        ArtifactSource shared = () -> {
            assertEquals(1, active.incrementAndGet());
            int id = opened.getAndIncrement();
            active.decrementAndGet();
            return new ArtifactSource.ReadLease() {
                public long size() { return MAP.length; }
                public ByteBuffer readFully(long offset, int length) {
                    assertEquals(1, active.incrementAndGet());
                    try { return ModelSupport.copyBytes(ByteBuffer.wrap(MAP, (int) offset, length).slice().asReadOnlyBuffer()); }
                    finally { active.decrementAndGet(); }
                }
                public void close() { closed.add(id); }
            };
        };
        try (var task = KernelExtractors.extractAsync(List.of(TestSources.systemMap(shared),
                TestSources.kallsymsText(shared, AddressSpace.STATIC_VIRTUAL)), new ExtractionOptions(2), QUERY)) {
            task.await();
            assertEquals(List.of(1, 0), closed);
            assertEquals(2, opened.get());
        }
    }

    @Test void cancellationDuringCleanupDoesNotInterruptOrPublishPrematureTerminal() throws Exception {
        CountDownLatch cleaning = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            public long size() { return MAP.length; }
            public ByteBuffer readFully(long offset, int length) {
                return ModelSupport.copyBytes(ByteBuffer.wrap(MAP, (int) offset, length).slice().asReadOnlyBuffer());
            }
            public void close() throws IOException {
                cleaning.countDown(); waitFor(release); closed.incrementAndGet();
            }
        };
        var task = KernelExtractors.extractAsync(TestSources.systemMap(source), QUERY);
        try {
            assertTrue(cleaning.await(5, TimeUnit.SECONDS));
            assertTrue(task.cancel());
            assertEquals(ExtractionState.RUNNING, task.progress().state());
            assertEquals(ExtractionStage.CLEANING, task.progress().stage());
            release.countDown();
            assertThrows(KernelExtractionCancelledException.class, task::await);
            assertEquals(1, closed.get());
            assertTrue(task.progress().completedUnits() < task.progress().totalUnits().orElseThrow());
        } finally { release.countDown(); task.close(); }
    }

    @Test void failureJoinsOtherPreparationsAndClosesLateReadyOwner() throws Exception {
        CountDownLatch opened = new CountDownLatch(1);
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource slow = () -> {
            opened.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            return lease(closed, false);
        };
        ArtifactSource broken = () -> { waitFor(opened); throw new IOException("unavailable"); };
        try (var task = KernelExtractors.extractAsync(List.of(TestSources.systemMap(slow),
                TestSources.systemMap(broken)), new ExtractionOptions(2), QUERY)) {
            var failure = assertThrows(KernelExtractionException.class, task::await);
            assertEquals("resource.open_failed", failure.detailCode());
            assertEquals(1, closed.get());
            assertEquals(ExtractionState.FAILED, task.progress().state());
        }
    }


    @Test void cancelReachesCodeRunningOnCoordinatorAfterParallelBaseSteps() throws Exception {
        var image = ByteBuffer.allocate(512).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 512).putInt(56, 0x644d5241)
                .putInt(256, 0xb9408400).putInt(260, 0x51019000).putInt(264, 0xd65f03c0);
        byte[] symbols = "ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                .getBytes(StandardCharsets.US_ASCII);
        CountDownLatch codeRead = new CountDownLatch(1), start = new CountDownLatch(1);
        AtomicReference<ExtractionTask> handle = new AtomicReference<>();
        AtomicInteger closed = new AtomicInteger();
        ArtifactSource source = () -> {
            waitFor(start);
            return new ArtifactSource.ReadLease() {
                public long size() { return 512; }
                public ByteBuffer readFully(long at, int length) throws IOException {
                    var p = handle.get().progress();
                    if (at >= 256 && p.sources().stream().allMatch(x -> x.state() == SourceExecutionState.FINISHED)) {
                        codeRead.countDown();
                        waitFor(new CountDownLatch(1));
                    }
                    return ModelSupport.copyBytes(ByteBuffer.wrap(image.array(), (int) at, length).slice().asReadOnlyBuffer());
                }
                public void close() { closed.incrementAndGet(); }
            };
        };
        var query = FactQuery.memberOffset("task_struct", "prio",
                io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind.ARM64_DISASSEMBLY);
        try (var task = KernelExtractors.withCodeRules(example.TaskRules.create()).extractAsync(
                List.of(TestSources.arm64Image(source), TestSources.systemMap(
                        io.github.nickji2019.kernelsymbolextractor.testing.CodeSources.bytes(symbols))),
                new ExtractionOptions(2), query)) {
            handle.set(task); start.countDown();
            assertTrue(codeRead.await(5, TimeUnit.SECONDS));
            assertTrue(task.cancel());
            assertThrows(KernelExtractionCancelledException.class, task::await);
            assertEquals(1, closed.get());
        } finally { start.countDown(); }
    }

    static void waitFor(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IOException("test event timeout");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt(); throw new IOException(stopped);
        }
    }
}
