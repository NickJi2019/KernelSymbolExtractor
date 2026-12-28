package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;

/** One automatically cleaned-up extraction. Keep source backing resources available until terminal.
 * UI threads should only read progress or request cancellation; await and close may block.
 */
public final class ExtractionTask implements AutoCloseable {
    private final ExtractionExecution execution;
    ExtractionTask(ExtractionExecution execution) { this.execution = execution; }

    /** Reads a coherent snapshot without performing I/O or driving the task.
     * @return latest progress
     */
    public ExtractionProgress progress() { return execution.progress(); }

    /** Waits for cleanup and then returns the report or throws its terminal extraction exception.
     * Interrupting this wait does not cancel the task. Multiple waits are supported.
     * @return immutable terminal report
     * @throws InterruptedException if the waiting thread is interrupted, clearing its interrupt flag
     */
    public CombinedFactReport await() throws InterruptedException { return execution.await(); }

    /** Requests cancellation, without waiting for cleanup.
     * @return true only for the first accepted request before terminal publication
     */
    public boolean cancel() { return execution.cancel(); }

    /** Cancels if active and waits for cleanup, restoring any interrupt received while waiting.
     * Only cleanup failure is rethrown; inspect the extraction result with await.
     * Must not be called on the UI thread or from the task's own source callbacks.
     */
    @Override public void close() { execution.close(); }
}
