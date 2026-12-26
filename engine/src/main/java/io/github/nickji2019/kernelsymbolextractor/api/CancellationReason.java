/*
 * Defines why an extraction operation was cancelled.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/**
 * Identifies whether cancellation came from the caller or another supported cancellation source.
 */
public enum CancellationReason {
    /** The caller requested cancellation of the extraction operation. */
    CALLER_REQUEST
}
