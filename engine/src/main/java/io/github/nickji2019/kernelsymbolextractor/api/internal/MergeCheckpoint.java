package io.github.nickji2019.kernelsymbolextractor.api.internal;

import java.util.concurrent.CancellationException;

/**
 * One-call cancellation checkpoint for typed report projection.
 */
final class MergeCheckpoint {
    void check() {
        if (Thread.currentThread().isInterrupted()) throw new MergeCancelledException();
    }

    static final class MergeCancelledException extends RuntimeException {
        private MergeCancelledException() {
            super(null, null, false, false);
        }

        CancellationException asCancellationException() {
            return new CancellationException("report projection cancelled");
        }
    }
}
