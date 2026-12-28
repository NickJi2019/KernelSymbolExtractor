package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import java.util.Objects;
import java.util.OptionalLong;

/** Immutable source snapshot; contains no paths or input bytes.
 * Counts exclude preparation, shared steps, reconciliation and cleanup. Use
 * {@link ExtractionProgress#completedUnits()} for overall progress.
 * @param inputIndex zero-based first index of this source object in the caller's list
 * @param kind selected source route
 * @param state preparation or analysis state, not resource ownership
 * @param completedSteps completed analysis steps
 * @param totalSteps planned analysis steps, absent before planning
 * @since 1.1.0
 */
public record SourceProgress(int inputIndex, SourceKind kind, SourceExecutionState state,
        long completedSteps, OptionalLong totalSteps) {
    /** Validates a progress value. */
    public SourceProgress {
        Objects.requireNonNull(kind); Objects.requireNonNull(state); Objects.requireNonNull(totalSteps);
        if (inputIndex < 0 || completedSteps < 0
                || (totalSteps.isPresent() && totalSteps.getAsLong() < completedSteps))
            throw new IllegalArgumentException("invalid source progress");
    }
}
