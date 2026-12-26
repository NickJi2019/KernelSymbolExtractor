/*
 * Models success, input rejection, processing failure, or cancellation during BTF conversion.
 */

package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Terminal outcome of one blocking source-specific BTF conversion. */
public sealed interface BtfConversionOutcome
        permits BtfConversionOutcome.Completed,
                BtfConversionOutcome.Rejected,
                BtfConversionOutcome.Failed,
                BtfConversionOutcome.Cancelled {
    /**
     * Represents successful conversion and carries the produced BTF material.
     *
     * @param material BTF material
     */
    record Completed(BtfMaterial material) implements BtfConversionOutcome {
        /** Requires a non-null converted BTF material. */
        public Completed {
            ModelSupport.require(material, "material");
        }
    }

    /**
     * Represents a conversion rejection and identifies its rejection stage and stable failure.
     *
     * @param stage failure stage
     * @param failure failure detail
     */
    record Rejected(RejectionStage stage, ExtractionFailure failure)
            implements BtfConversionOutcome {
        /** Requires a rejection stage and failure detail. */
        public Rejected {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Represents a conversion failure and identifies its failure stage and stable failure.
     *
     * @param stage failure stage
     * @param failure failure detail
     */
    record Failed(FailureStage stage, ExtractionFailure failure) implements BtfConversionOutcome {
        /** Requires a failure stage and failure detail. */
        public Failed {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    /**
     * Represents a BTF conversion cancelled for the supplied reason.
     *
     * @param reason reason code
     */
    record Cancelled(CancellationReason reason) implements BtfConversionOutcome {
        /** Requires a cancellation reason. */
        public Cancelled {
            ModelSupport.require(reason, "reason");
        }
    }
}
