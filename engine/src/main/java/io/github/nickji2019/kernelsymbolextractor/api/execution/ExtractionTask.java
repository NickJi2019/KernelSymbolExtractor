package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;

/** One automatically cleaned-up extraction. Keep source backing resources available until terminal.
 * On a UI thread, use {@link #progress()} and {@link #cancel()} only.
 * The task releases its resources even if nobody waits for it. Dropping the handle does
 * not cancel work. Leaving a try-with-resources block calls {@link #close()} immediately.
 * @since 1.1.0
 */
public final class ExtractionTask implements AutoCloseable {
    private final ExtractionExecution execution;
    ExtractionTask(ExtractionExecution execution) { this.execution = execution; }

    /** Reads a coherent snapshot without performing I/O or driving the task.
     * @return an immutable snapshot that remains valid after later updates. Readers may skip revisions
     */
    public ExtractionProgress progress() { return execution.progress(); }

    /** Waits for cleanup and then returns the report or throws its terminal extraction exception.
     * Interrupting this wait does not cancel the task. Concurrent and repeated waits are supported.
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException if cancelled
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException if rejected or failed
     * @throws IllegalStateException if an executing task thread would wait for itself
     * @return immutable terminal report
     * @throws InterruptedException if the waiting thread is interrupted, clearing its interrupt flag
     */
    public CombinedFactReport await() throws InterruptedException { return execution.await(); }

    /** Requests cancellation without waiting for cleanup. An accepted request may still be
     * followed by a failure. Check the terminal state before releasing input resources.
     * @return true only for the first accepted request before terminal publication
     */
    public boolean cancel() { return execution.cancel(); }

    /** Cancels if active and waits for cleanup, restoring any interrupt received while waiting.
     * Only cleanup failure is rethrown; inspect the extraction result with await.
     * Keep this blocking call off the UI thread and out of the task's own source callbacks.
     * @throws IllegalStateException if an executing task thread would wait for itself
     * @throws io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException if cleanup failed
     */
    @Override public void close() { execution.close(); }
}
