/*
 * Defines the terminal categories that distinguish completed, rejected, failed, and cancelled
 * extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Terminal category represented by {@link KernelExtractionException}. */
public enum KernelExtractionTerminalKind {
    /** The operation was rejected before extraction could complete. */
    REJECTED,
    /** The operation failed after it had been accepted. */
    FAILED
}
