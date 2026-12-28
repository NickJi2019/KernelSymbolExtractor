package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Source analysis state; FINISHED does not imply its lease has closed. */
public enum SourceExecutionState {
    /** queued state. */
    QUEUED,
    /** preparing state. */
    PREPARING,
    /** ready state. */
    READY,
    /** analyzing state. */
    ANALYZING,
    /** finished state. */
    FINISHED,
    /** stopped state. */
    STOPPED
}
