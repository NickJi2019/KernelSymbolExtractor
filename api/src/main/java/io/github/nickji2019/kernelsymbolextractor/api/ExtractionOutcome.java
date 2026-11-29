package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

public sealed interface ExtractionOutcome<R> permits ExtractionOutcome.Completed, ExtractionOutcome.Rejected,
        ExtractionOutcome.Failed, ExtractionOutcome.Cancelled {

    final class Completed<R> implements ExtractionOutcome<R> {
        private final R report;
        public Completed(R report) {
            this.report = ModelSupport.require(report, "report");
        }
        public R report() { return report; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Completed that && report.equals(that.report); }
        @Override public int hashCode() { return report.hashCode(); }
    }

    final class Rejected<R> implements ExtractionOutcome<R> {
        private final RejectionStage stage;
        private final ExtractionFailure failure;
        public Rejected(RejectionStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }
        public RejectionStage stage() { return stage; }
        public ExtractionFailure failure() { return failure; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Rejected that && stage == that.stage && failure.equals(that.failure); }
        @Override public int hashCode() { return Objects.hash(stage, failure); }
    }

    final class Failed<R> implements ExtractionOutcome<R> {
        private final FailureStage stage;
        private final ExtractionFailure failure;
        public Failed(FailureStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }
        public FailureStage stage() { return stage; }
        public ExtractionFailure failure() { return failure; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Failed that && stage == that.stage && failure.equals(that.failure); }
        @Override public int hashCode() { return Objects.hash(stage, failure); }
    }

    final class Cancelled<R> implements ExtractionOutcome<R> {
        private final CancellationReason reason;
        public Cancelled(CancellationReason reason) { this.reason = ModelSupport.require(reason, "reason"); }
        public CancellationReason reason() { return reason; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Cancelled that && reason == that.reason; }
        @Override public int hashCode() { return Objects.hash(reason); }
    }
}
