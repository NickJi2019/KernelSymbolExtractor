package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.concurrent.CancellationException;

/**
 * Cancellation terminal from the blocking convenience extraction API.
 */
public final class KernelExtractionCancelledException extends CancellationException {
    private final KernelExtractionPhase phase;
    private final CancellationReason reason;

    public KernelExtractionCancelledException(KernelExtractionPhase phase, CancellationReason reason) {
        super("Extraction cancelled during " + phase + " (" + reason + ")");
        this.phase = ModelSupport.require(phase, "phase");
        this.reason = ModelSupport.require(reason, "reason");
    }

    public KernelExtractionPhase phase() {
        return phase;
    }

    public CancellationReason reason() {
        return reason;
    }
}
