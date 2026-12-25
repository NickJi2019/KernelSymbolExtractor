package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Objects;

public final class ExtractionFailure {
    private final StableCode code;
    private final StableCode detailCode;
    public ExtractionFailure(StableCode code, StableCode detailCode) {
        this.code = ModelSupport.require(code, "code");
        this.detailCode = ModelSupport.require(detailCode, "detailCode");
    }
    public StableCode code() { return code; }
    public StableCode detailCode() { return detailCode; }
    @Override public boolean equals(Object other) { return this == other || other instanceof ExtractionFailure that && code.equals(that.code) && detailCode.equals(that.detailCode); }
    @Override public int hashCode() { return Objects.hash(code, detailCode); }
}
