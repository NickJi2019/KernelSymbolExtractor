/*
 * Provides a cooperative cancellation checkpoint for long model merges.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import java.util.concurrent.CancellationException;

/** One-call cancellation checkpoint for typed report projection. */
final class MergeCheckpoint {
    /** Runs the checkpoint and propagates cancellation when requested. */
    void check() {
        if (Thread.currentThread().isInterrupted()) throw new MergeCancelledException();
    }

    /** Signals that an in-progress merge was cancelled at a checkpoint. */
    static final class MergeCancelledException extends RuntimeException {
        /** Creates the internal merge-cancellation signal. */
        private MergeCancelledException() {
            super(null, null, false, false);
        }

        /** Converts the internal cancellation signal to the public cancellation exception. */
        CancellationException asCancellationException() {
            return new CancellationException("report projection cancelled");
        }
    }
}
