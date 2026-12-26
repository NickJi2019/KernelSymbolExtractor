/*
 * Carries stable machine-readable codes describing an extraction failure.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Requires a stable failure code and a stable detail code.
 *
 * @param code stable code
 * @param detailCode stable detail code
 */
public record ExtractionFailure(StableCode code, StableCode detailCode) {
    /**
     * Requires both codes and rejects values that do not satisfy the stable-code contract.
     *
     * @param code stable code
     * @param detailCode stable detail code
     */
    public ExtractionFailure(StableCode code, StableCode detailCode) {
        this.code = ModelSupport.require(code, "code");
        this.detailCode = ModelSupport.require(detailCode, "detailCode");
    }

    /**
     * Compares failures by their code and detail code values.
     *
     * @param other object to compare with this value
     * @return whether the objects are equal
     */
    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ExtractionFailure that
                        && code.equals(that.code)
                        && detailCode.equals(that.detailCode);
    }
}
