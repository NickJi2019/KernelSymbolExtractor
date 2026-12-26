package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Terminal result of preparing one caller-selected root source.
 */
public sealed interface PreparationOutcome permits PreparationOutcome.Ready,
        PreparationOutcome.Rejected, PreparationOutcome.Failed, PreparationOutcome.Cancelled {
    /**
     * Preparation completed and returned an owner and recorded attempts.
     * The owner's resource list may be empty when the source contains no recognized artifacts.
     */
    record Ready(PreparedResources resources) implements PreparationOutcome {
        /**
         * @param resources caller-owned prepared lease
         */
        public Ready {
            ModelSupport.require(resources, "resources");
        }
    }

    /**
     * The selected source or request could not be used for preparation.
     */
    record Rejected(RejectionStage stage, ExtractionFailure failure) implements PreparationOutcome {
        /**
         * @param stage   point at which preparation was rejected
         * @param failure stable reason and detail code
         */
        public Rejected {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Preparation began but ended with a resource or coordination failure.
     */
    record Failed(FailureStage stage, ExtractionFailure failure) implements PreparationOutcome {
        /**
         * @param stage   point at which preparation failed
         * @param failure stable reason and detail code
         */
        public Failed {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Preparation stopped because the call was cancelled.
     */
    record Cancelled(CancellationReason reason) implements PreparationOutcome {
        /**
         * @param reason reason the preparation was cancelled
         */
        public Cancelled {
            ModelSupport.require(reason, "reason");
        }
    }
}
