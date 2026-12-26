/*
 * Represents extraction outcomes that must be surfaced as analyzer exceptions.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

/** Defines the exception used to carry an extraction outcome through internal analyzer calls. */
public final class AnalyzerOutcomeException extends RuntimeException {
    public final ExtractionOutcome<?> outcome;

    /**
     * Wraps a failed extraction outcome for propagation through APIs that throw exceptions
     * internally.
     */
    public AnalyzerOutcomeException(ExtractionOutcome<?> outcome) {
        this.outcome = outcome;
    }

    /** Creates an analyzer exception describing a prepared-resource failure. */
    public static AnalyzerOutcomeException preparedResourceFailure(String reason) {
        return new AnalyzerOutcomeException(
                new ExtractionOutcome.Failed<>(
                        FailureStage.RESOURCE,
                        new ExtractionFailure(
                                new StableCode("resource.failed"), new StableCode(reason))));
    }

    /** Creates an analyzer exception carrying a cancelled operation's stop reason. */
    public static AnalyzerOutcomeException preparedCancelled(OperationStop stopped) {
        return new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(stopped.getReason()));
    }

    /** Creates the standard failed outcome for a prepared-resource failure. */
    public static ExtractionOutcome.Failed<CombinedFactReport> resourceFailure() {
        return new ExtractionOutcome.Failed<>(
                FailureStage.RESOURCE,
                new ExtractionFailure(
                        new StableCode("resource.failed"),
                        new StableCode("resource.allocation_failed")));
    }
}
