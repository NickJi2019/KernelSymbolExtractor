/*
 * Models the mutually exclusive completed, rejected, failed, and cancelled outcomes of
 * extraction.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Terminal outcome of one extraction or scan call. A completed outcome carries a report; rejected,
 * failed, and cancelled outcomes do not carry a partial report through this type.
 *
 * @param <R> report type produced on completion
 */
public sealed interface ExtractionOutcome<R>
        permits ExtractionOutcome.Completed,
                ExtractionOutcome.Rejected,
                ExtractionOutcome.Failed,
                ExtractionOutcome.Cancelled {

    /**
     * A call that reached a report-producing terminal state.
     *
     * @param <R> type of the report value
     * @param report report value
     */
    record Completed<R>(R report) implements ExtractionOutcome<R> {
        /**
         * Wraps the report produced by a completed call.
         *
         * @param report completed report; must not be null
         */
        public Completed(R report) {
            this.report = ModelSupport.require(report, "report");
        }

        /**
         * Exposes the report for per-query inspection.
         *
         * @return the completed report
         */
        @Override
        public R report() {
            return report;
        }

        /**
         * Compares completed outcomes by their report value.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Completed that && report.equals(that.report);
        }
    }

    /**
     * A call rejected before it could produce a report.
     *
     * @param <R> type of the report value
     * @param stage failure stage
     * @param failure failure detail
     */
    record Rejected<R>(RejectionStage stage, ExtractionFailure failure)
            implements ExtractionOutcome<R> {
        /**
         * Records a rejection before a usable report was produced.
         *
         * @param stage stage that rejected the request or input
         * @param failure stable rejection reason and detail code
         */
        public Rejected(RejectionStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }

        /**
         * Identifies the stage that rejected the call.
         *
         * @return stage at which the call was rejected
         */
        @Override
        public RejectionStage stage() {
            return stage;
        }

        /**
         * Explains why the request or input was rejected.
         *
         * @return stable rejection reason and detail code
         */
        @Override
        public ExtractionFailure failure() {
            return failure;
        }

        /**
         * Compares rejected outcomes by their rejection stage and failure.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof Rejected that
                            && stage == that.stage
                            && failure.equals(that.failure);
        }
    }

    /**
     * A call that started but could not finish successfully.
     *
     * @param <R> type of the report value
     * @param stage failure stage
     * @param failure failure detail
     */
    record Failed<R>(FailureStage stage, ExtractionFailure failure)
            implements ExtractionOutcome<R> {
        /**
         * Associates a failure with the stage that encountered it.
         *
         * @param stage stage at which the failure was reported
         * @param failure stable failure reason and detail code
         */
        public Failed(FailureStage stage, ExtractionFailure failure) {
            this.stage = ModelSupport.require(stage, "stage");
            this.failure = ModelSupport.require(failure, "failure");
        }

        /**
         * Identifies where execution failed.
         *
         * @return stage at which the failure was reported
         */
        @Override
        public FailureStage stage() {
            return stage;
        }

        /**
         * Describes the failure without exposing the originating exception.
         *
         * @return stable failure reason and detail code
         */
        @Override
        public ExtractionFailure failure() {
            return failure;
        }

        /**
         * Compares failed outcomes by their failure stage and failure.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof Failed that
                            && stage == that.stage
                            && failure.equals(that.failure);
        }
    }

    /**
     * A call stopped in response to cancellation.
     *
     * @param <R> type of the report value
     * @param reason reason code
     */
    record Cancelled<R>(CancellationReason reason) implements ExtractionOutcome<R> {
        /**
         * Records cancellation without a report.
         *
         * @param reason reason the call was cancelled
         */
        public Cancelled(CancellationReason reason) {
            this.reason = ModelSupport.require(reason, "reason");
        }

        /**
         * Explains why the call stopped.
         *
         * @return reason the call was cancelled
         */
        @Override
        public CancellationReason reason() {
            return reason;
        }

        /**
         * Compares cancelled outcomes by their cancellation reason.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Cancelled that && reason == that.reason;
        }
    }
}
