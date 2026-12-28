package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Task state; only RUNNING permits further changes. */
public enum ExtractionState {
    /** running state. */
    RUNNING,
    /** succeeded state. */
    SUCCEEDED,
    /** rejected state. */
    REJECTED,
    /** failed state. */
    FAILED,
    /** cancelled state. */
    CANCELLED
}
