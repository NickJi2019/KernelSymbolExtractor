/*
 * Models whether an artifact view completed or failed with a stable reason.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Terminal state for one immutable source or composite view. */
public sealed interface ViewTerminal permits ViewTerminal.Completed, ViewTerminal.Failed {
    /**
     * Creates the completed terminal state.
     *
     * @return completed terminal state
     */
    static Completed completed() {
        return new Completed();
    }

    /**
     * Creates a failed terminal state with a stable reason code.
     *
     * @param reason stable explanation code
     * @return stable reason code for the failure
     */
    static Failed failed(StableCode reason) {
        return new Failed(reason);
    }

    /** Marks a view conversion as completed. */
    record Completed() implements ViewTerminal {}

    /**
     * Marks a view conversion as failed for a stable reason.
     *
     * @param reason failed terminal state
     */
    record Failed(StableCode reason) implements ViewTerminal {
        /** Requires a non-null failure reason code. */
        public Failed {
            ModelSupport.require(reason, "reason");
        }
    }
}
