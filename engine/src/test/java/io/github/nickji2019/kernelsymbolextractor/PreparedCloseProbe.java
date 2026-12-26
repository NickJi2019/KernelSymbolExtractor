package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * White-box synchronization for tests which hold a read, borrow or release open.
 */
public final class PreparedCloseProbe {
    private final CountDownLatch entered = new CountDownLatch(1);
    private final Object monitor;
    private final Thread closer;
    private boolean finished;
    private Throwable failure;
    private boolean interruptedOnExit;

    public PreparedCloseProbe(PreparedResources owner) throws ReflectiveOperationException {
        this(owner, false);
    }

    public PreparedCloseProbe(PreparedResources owner, boolean initiallyInterrupted)
            throws ReflectiveOperationException {
        var field = PreparedResources.class.getDeclaredField("lock");
        assertTrue(field.trySetAccessible(), "owner monitor unavailable");
        monitor = field.get(owner);
        closer = new Thread(() -> {
            synchronized (monitor) {
                entered.countDown();
                try {
                    if (initiallyInterrupted) Thread.currentThread().interrupt();
                    owner.close();
                } catch (Throwable thrown) {
                    failure = thrown;
                } finally {
                    interruptedOnExit = Thread.currentThread().isInterrupted();
                    finished = true;
                }
            }
        }, "prepared-close-probe");
    }

    public void startAndAwaitWait() {
        closer.start();
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS), "closer did not acquire the owner monitor");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new AssertionError(stopped);
        }
        // The closer holds this monitor from the signal through its finally block.
        // Only Object.wait releases every reentrant hold before close has finished.
        synchronized (monitor) {
            assertFalse(finished, "owner close finished instead of waiting");
            assertFalse(closer.isInterrupted(), "pending interrupt was not consumed by wait");
        }
    }

    public void interrupt() {
        closer.interrupt();
    }

    public void awaitCompletion() throws InterruptedException, IOException {
        closer.join(5000);
        assertFalse(closer.isAlive(), "owner close did not finish");
        assertTrue(finished, "owner close never ran");
        if (failure instanceof IOException io) throw io;
        if (failure != null) throw new AssertionError("owner close failed", failure);
    }

    public boolean interruptedOnExit() {
        return interruptedOnExit;
    }
}
