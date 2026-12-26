package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

public record ExtractionFailure(StableCode code, StableCode detailCode) {
    public ExtractionFailure(StableCode code, StableCode detailCode) {
        this.code = ModelSupport.require(code, "code");
        this.detailCode = ModelSupport.require(detailCode, "detailCode");
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof ExtractionFailure that && code.equals(that.code) && detailCode.equals(that.detailCode);
    }
}
