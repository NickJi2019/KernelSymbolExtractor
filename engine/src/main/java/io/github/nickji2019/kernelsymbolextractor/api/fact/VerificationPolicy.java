package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

public sealed interface VerificationPolicy permits VerificationPolicy.RequireIndependentFamilies,
        VerificationPolicy.AllowIndependentRecipes {

    record RequireIndependentFamilies(int minimum) implements VerificationPolicy {
        public RequireIndependentFamilies {
            if (minimum < 1 || minimum > 5) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof RequireIndependentFamilies that && minimum == that.minimum;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(minimum);
        }
    }

    record AllowIndependentRecipes(EvidenceFamily family, int minimum) implements VerificationPolicy {
        public AllowIndependentRecipes(EvidenceFamily family, int minimum) {
            this.family = ModelSupport.require(family, "family");
            if (family == EvidenceFamily.DERIVED || minimum < 2) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
            this.minimum = minimum;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof AllowIndependentRecipes that && minimum == that.minimum && family == that.family;
        }
    }
}
