/*
 * Represents cancellation with both the extraction phase and cancellation reason.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.concurrent.CancellationException;

/** Cancellation terminal from the blocking convenience extraction API. */
public final class KernelExtractionCancelledException extends CancellationException {
    /** Extraction phase active when cancellation was observed. */
    private final KernelExtractionPhase phase;

    /** Reason for terminating the operation. */
    private final CancellationReason reason;

    /**
     * Creates a cancellation exception carrying the phase and reason that ended extraction.
     *
     * @param phase extraction phase
     * @param reason reason code
     */
    public KernelExtractionCancelledException(
            KernelExtractionPhase phase, CancellationReason reason) {
        super("Extraction cancelled during " + phase + " (" + reason + ")");
        this.phase = ModelSupport.require(phase, "phase");
        this.reason = ModelSupport.require(reason, "reason");
    }

    /**
     * Returns the phase in which extraction was cancelled.
     *
     * @return extraction phase associated with the exception
     */
    public KernelExtractionPhase phase() {
        return phase;
    }

    /**
     * Returns the reason extraction was cancelled.
     *
     * @return stable reason code
     */
    public CancellationReason reason() {
        return reason;
    }
}
