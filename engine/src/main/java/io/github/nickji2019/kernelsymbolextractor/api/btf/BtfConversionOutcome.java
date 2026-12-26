package io.github.nickji2019.kernelsymbolextractor.api.btf;

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Terminal outcome of one blocking source-specific BTF conversion.
 */
public sealed interface BtfConversionOutcome permits BtfConversionOutcome.Completed,
        BtfConversionOutcome.Rejected, BtfConversionOutcome.Failed, BtfConversionOutcome.Cancelled {
    record Completed(BtfMaterial material) implements BtfConversionOutcome {
        public Completed {
            ModelSupport.require(material, "material");
        }
    }

    record Rejected(RejectionStage stage, ExtractionFailure failure) implements BtfConversionOutcome {
        public Rejected {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    record Failed(FailureStage stage, ExtractionFailure failure) implements BtfConversionOutcome {
        public Failed {
            ModelSupport.require(stage, "stage");
            ModelSupport.require(failure, "failure");
        }
    }

    record Cancelled(CancellationReason reason) implements BtfConversionOutcome {
        public Cancelled {
            ModelSupport.require(reason, "reason");
        }
    }
}
