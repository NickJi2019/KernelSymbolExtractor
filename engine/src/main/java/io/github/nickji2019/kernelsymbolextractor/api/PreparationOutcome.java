package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

/** Terminal result of classifying one caller-selected root source. */
public sealed interface PreparationOutcome permits PreparationOutcome.Ready,
        PreparationOutcome.Rejected, PreparationOutcome.Failed, PreparationOutcome.Cancelled {
    record Ready(PreparedResources resources) implements PreparationOutcome {
        public Ready { ModelSupport.require(resources, "resources"); }
    }
    record Rejected(RejectionStage stage, ExtractionFailure failure) implements PreparationOutcome {
        public Rejected { ModelSupport.require(stage, "stage"); ModelSupport.require(failure, "failure"); }
    }
    record Failed(FailureStage stage, ExtractionFailure failure) implements PreparationOutcome {
        public Failed { ModelSupport.require(stage, "stage"); ModelSupport.require(failure, "failure"); }
    }
    record Cancelled(CancellationReason reason) implements PreparationOutcome {
        public Cancelled { ModelSupport.require(reason, "reason"); }
    }
}
