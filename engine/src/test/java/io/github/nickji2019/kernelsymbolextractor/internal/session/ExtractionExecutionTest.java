package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.util.*;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Fault-injects thread creation at the internal owner boundary; consumer API is unchanged. */
@Timeout(15)
final class ExtractionExecutionTest {
    private static KernelSource root() {
        return TestSources.systemMap(() -> { throw new AssertionError("unexpected input access"); });
    }

    @Test void coordinatorStartFailureIsSynchronousWithoutCallingBody() {
        var execution = new ExtractionExecution(List.of(root()), new ExtractionOptions(1),
                action -> { throw new IllegalStateException("thread start denied"); });
        var failure = assertThrows(KernelExtractionException.class,
                () -> execution.start(() -> { throw new AssertionError("body must not start"); }));
        assertEquals("resource.execution_start_failed", failure.detailCode());
    }

    @Test void laterWorkerStartFailureJoinsAlreadyExecutingWorker() throws Exception {
        AtomicInteger created = new AtomicInteger(), closed = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1);
        ThreadFactory factory = action -> {
            if (created.incrementAndGet() == 3) {
                try { assertTrue(entered.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { throw new AssertionError(ex); }
                throw new IllegalStateException("second worker unavailable");
            }
            return new Thread(action);
        };
        var execution = new ExtractionExecution(List.of(root(), root()), new ExtractionOptions(2), factory);
        try (var task = execution.start(() -> {
            execution.map(List.of(0, 1), i -> i, i -> {
                try {
                    entered.countDown();
                    new CountDownLatch(1).await();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } finally { closed.incrementAndGet(); }
                return i;
            });
            throw new AssertionError("worker startup must fail");
        })) {
            var failure = assertThrows(KernelExtractionException.class, task::await);
            assertEquals("resource.execution_start_failed", failure.detailCode());
            assertEquals(1, closed.get());
            assertEquals(ExtractionState.FAILED, task.progress().state());
        }
    }
}
