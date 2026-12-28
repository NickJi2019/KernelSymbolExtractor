package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Source analysis state; FINISHED does not imply its lease has closed.
 * @since 1.1.0
 */
public enum SourceExecutionState {
    /** This source is waiting for preparation. */
    QUEUED,
    /** The task is opening or preparing this input. */
    PREPARING,
    /** Preparation succeeded and the source is waiting for planning or another analysis step. */
    READY,
    /** An analysis step for this source is running. */
    ANALYZING,
    /** No analysis steps remain for this source. Keep the input available until the task ends. */
    FINISHED,
    /** The task ended before this source finished its work. */
    STOPPED
}
