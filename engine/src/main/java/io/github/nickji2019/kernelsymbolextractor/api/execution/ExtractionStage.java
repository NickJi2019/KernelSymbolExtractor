package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Current lifecycle stage, independent of the terminal result.
 * @since 1.1.0
 */
public enum ExtractionStage {
    /** The task has been created and preparation has not started. */
    QUEUED,
    /** The task is opening sources and discovering resources. The overall total is unknown. */
    PREPARING,
    /** The analysis steps are planned and the overall total is fixed. */
    ANALYZING,
    /** The coordinator is combining evidence into a report. */
    RECONCILING,
    /** The task is releasing resources. It is still running. */
    CLEANING,
    /** Cleanup has ended. Read {@link ExtractionProgress#state()} for the outcome. */
    TERMINAL
}
