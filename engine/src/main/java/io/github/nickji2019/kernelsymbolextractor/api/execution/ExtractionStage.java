package io.github.nickji2019.kernelsymbolextractor.api.execution;

/** Current lifecycle stage, independent of the terminal result. */
public enum ExtractionStage {
    /** queued state. */
    QUEUED,
    /** preparing state. */
    PREPARING,
    /** analyzing state. */
    ANALYZING,
    /** reconciling state. */
    RECONCILING,
    /** cleaning state. */
    CLEANING,
    /** terminal state. */
    TERMINAL
}
