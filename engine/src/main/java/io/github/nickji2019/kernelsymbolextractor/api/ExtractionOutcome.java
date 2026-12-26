package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Terminal outcome of one extraction or scan call. A completed outcome carries a report; rejected,
 * failed, and cancelled outcomes do not carry a partial report through this type.
 *
 * @param <R> report type produced on completion
 */
public sealed interface ExtractionOutcome<R> permits ExtractionOutcome.Completed, ExtractionOutcome.Rejected,
        ExtractionOutcome.Failed, ExtractionOutcome.Cancelled {

    /**
     * A call that reached a report-producing terminal state.
     */
    record Completed<R>(R report) implements ExtractionOutcome<R> {
        /**
         * @param report completed report; must not be null
         */
        public Completed(R report) {
            this.report = ModelSupport.require(report, "report");
        }

        /**
         * @return the completed report
         */
        @Override
        public R report() {
            return report;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Completed that && report.equals(that.report);
        }
    }

    /**
     * A call rejected before it could produce a report.
     */
    record Rejected<R>(RejectionStage stage, ExtractionFailure failure) implements ExtractionOutcome<R> {
        /**
         * @param stage   stage that rejected the request or input
         * @param failure stable rejection reason and detail code
         */
        public Rejected(RejectionStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }

        /**
         * @return stage at which the call was rejected
         */
        @Override
        public RejectionStage stage() {
            return stage;
        }

        /**
         * @return stable rejection reason and detail code
         */
        @Override
        public ExtractionFailure failure() {
            return failure;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Rejected that && stage == that.stage && failure.equals(that.failure);
        }
    }

    /**
     * A call that started but could not finish successfully.
     */
    record Failed<R>(FailureStage stage, ExtractionFailure failure) implements ExtractionOutcome<R> {
        /**
         * @param stage   stage at which the failure was reported
         * @param failure stable failure reason and detail code
         */
        public Failed(FailureStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }

        /**
         * @return stage at which the failure was reported
         */
        @Override
        public FailureStage stage() {
            return stage;
        }

        /**
         * @return stable failure reason and detail code
         */
        @Override
        public ExtractionFailure failure() {
            return failure;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Failed that && stage == that.stage && failure.equals(that.failure);
        }
    }

    /**
     * A call stopped in response to cancellation.
     */
    record Cancelled<R>(CancellationReason reason) implements ExtractionOutcome<R> {
        /**
         * @param reason reason the call was cancelled
         */
        public Cancelled(CancellationReason reason) {
            this.reason = ModelSupport.require(reason, "reason");
        }

        /**
         * @return reason the call was cancelled
         */
        @Override
        public CancellationReason reason() {
            return reason;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Cancelled that && reason == that.reason;
        }
    }
}
