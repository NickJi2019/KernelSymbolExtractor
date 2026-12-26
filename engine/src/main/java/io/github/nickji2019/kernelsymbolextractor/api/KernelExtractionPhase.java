/*
 * Defines the phases through which an extraction operation can proceed.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Phase in which a direct extraction call reached a terminal outcome. */
public enum KernelExtractionPhase {
    /** The operation ended while preparing input resources. */
    PREPARATION,
    /** The operation ended while analyzing prepared kernel data. */
    ANALYSIS,
    /** The operation ended while cleaning up after extraction. */
    CLEANUP
}
