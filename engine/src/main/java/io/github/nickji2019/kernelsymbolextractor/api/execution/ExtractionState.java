package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Only {@link #RUNNING} permits further changes. All other states follow cleanup,
 * including any failed cleanup attempts.
 * @since 1.1.0
 */
public enum ExtractionState {
    /** Work or cleanup is in progress, even after an accepted cancellation request. */
    RUNNING,
    /** A report is available. Check each query for a usable answer. */
    SUCCEEDED,
    /** Extraction rejected the request. Inspect the exception from {@link ExtractionTask#await()}. */
    REJECTED,
    /** Extraction or cleanup failed. Call {@link ExtractionTask#await()} for details. */
    FAILED,
    /** Cancellation has completed and the task has finished cleanup. No report is available. */
    CANCELLED
}
