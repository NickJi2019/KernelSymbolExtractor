package io.github.nickji2019.kernelsymbolextractor.api.execution;

import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;

/** Atomically published task snapshot. Counts measure steps, not elapsed time or bytes.
 * Check {@link #state()} first. A failed or cancelled task can end without a total.
 * Once the total is present, divide completed units by it to display progress.
 * Reserve 100% for {@link ExtractionState#SUCCEEDED}, even when rounding a fraction.
 * @param revision increasing revision within this task. Readers may miss intermediate revisions
 * @param state task terminal state or RUNNING
 * @param stage current lifecycle stage
 * @param cancellationRequested whether cancellation was accepted, independent of the final outcome
 * @param completedUnits monotonic count including preparation, analysis, merge and successful completion
 * @param totalUnits fixed after planning; absent during preparation
 * @param sources immutable snapshots in first-input order
 * @since 1.1.0
 */
public record ExtractionProgress(long revision, ExtractionState state, ExtractionStage stage,
        boolean cancellationRequested, long completedUnits, OptionalLong totalUnits,
        List<SourceProgress> sources) {
    /** Copies and validates the snapshot. */
    public ExtractionProgress {
        Objects.requireNonNull(state); Objects.requireNonNull(stage); Objects.requireNonNull(totalUnits);
        sources = List.copyOf(sources);
        if (revision < 0 || completedUnits < 0
                || (totalUnits.isPresent() && totalUnits.getAsLong() < completedUnits))
            throw new IllegalArgumentException("invalid extraction progress");
    }
}
