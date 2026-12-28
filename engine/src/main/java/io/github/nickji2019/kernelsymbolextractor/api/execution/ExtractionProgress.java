package io.github.nickji2019.kernelsymbolextractor.api.execution;

import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;

/** Atomically published task snapshot. Counts measure steps, not elapsed time or bytes.
 * @param revision increasing snapshot revision
 * @param state task terminal state or RUNNING
 * @param stage current lifecycle stage
 * @param cancellationRequested whether caller cancellation was accepted
 * @param completedUnits completed preparation, analysis, merge and cleanup units
 * @param totalUnits fixed after planning; absent during preparation
 * @param sources immutable snapshots in first-input order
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
