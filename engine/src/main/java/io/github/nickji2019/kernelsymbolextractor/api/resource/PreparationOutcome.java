/*
 * Reports resource preparation success or a stable failure outcome.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Terminal result of preparing one caller-selected root source. */
public sealed interface PreparationOutcome
        permits PreparationOutcome.Ready,
                PreparationOutcome.Rejected,
                PreparationOutcome.Failed,
                PreparationOutcome.Cancelled {
    /**
     * Preparation completed and returned an owner and recorded attempts. The owner's resource list
     * may be empty when the source contains no recognized artifacts.
     *
     * @param resources prepared resources whose owner the caller must close
     */
    record Ready(PreparedResources resources) implements PreparationOutcome {
        /**
         * Transfers responsibility for closing the prepared resources to the caller.
         *
         * @param resources caller-owned prepared lease
         */
        public Ready {
            ModelSupport.require(resources, "resources");
        }
    }

    /**
     * The selected source or request could not be used for preparation.
     *
     * @param stage stage at which preparation or extraction ended
     * @param failure extraction failure details
     */
    record Rejected(RejectionStage stage, ExtractionFailure failure) implements PreparationOutcome {
        /**
         * Records why preparation could not accept this source.
         *
         * @param stage point at which preparation was rejected
         * @param failure stable reason and detail code
         */
        public Rejected {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Preparation began but ended with a resource or coordination failure.
     *
     * @param stage stage at which preparation or extraction ended
     * @param failure extraction failure details
     */
    record Failed(FailureStage stage, ExtractionFailure failure) implements PreparationOutcome {
        /**
         * Associates a preparation failure with its stage.
         *
         * @param stage point at which preparation failed
         * @param failure stable reason and detail code
         */
        public Failed {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Preparation stopped because the call was cancelled.
     *
     * @param reason reason preparation was cancelled
     */
    record Cancelled(CancellationReason reason) implements PreparationOutcome {
        /**
         * Records the reason preparation stopped.
         *
         * @param reason reason the preparation was cancelled
         */
        public Cancelled {
            ModelSupport.require(reason, "reason");
        }
    }
}
