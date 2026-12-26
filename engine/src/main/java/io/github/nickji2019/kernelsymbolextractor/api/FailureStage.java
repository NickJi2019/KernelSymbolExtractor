/*
 * Defines the stage at which an accepted extraction attempt failed.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the processing stage associated with a failure outcome. */
public enum FailureStage {
    /** Failure while checking the integrity of native components. */
    NATIVE_INTEGRITY,
    /** Failure while initializing native components. */
    NATIVE_INITIALIZATION,
    /** Failure coordinating providers or scan work. */
    COORDINATION,
    /** Failure reconciling provider output with the extraction contract. */
    RECONCILIATION,
    /** Failure while releasing resources or other owned state. */
    CLEANUP,
    /** Failure caused by resource access or resource limits. */
    RESOURCE,
    /** Failure caused by an internal invariant violation. */
    INTERNAL_INVARIANT
}
