package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

public final class AnalyzerOutcomeException extends RuntimeException {
    public final ExtractionOutcome<?> outcome;

    public AnalyzerOutcomeException(ExtractionOutcome<?> outcome) {
        this.outcome = outcome;
    }

    public static AnalyzerOutcomeException preparedResourceFailure(String reason) {
        return new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                new ExtractionFailure(new StableCode("resource.failed"), new StableCode(reason))));
    }

    public static AnalyzerOutcomeException preparedCancelled(OperationStop stopped) {
        return new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(stopped.getReason()));
    }

    public static ExtractionOutcome.Failed<CombinedFactReport> resourceFailure() {
        return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                new ExtractionFailure(new StableCode("resource.failed"),
                        new StableCode("resource.allocation_failed")));
    }
}
