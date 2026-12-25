package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Objects;

public sealed interface VerificationPolicy permits VerificationPolicy.RequireIndependentFamilies,
        VerificationPolicy.AllowIndependentRecipes {

    final class RequireIndependentFamilies implements VerificationPolicy {
        private final int minimum;
        public RequireIndependentFamilies(int minimum) {
            if (minimum < 1 || minimum > 5) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
            this.minimum = minimum;
        }
        public int minimum() { return minimum; }
        @Override public boolean equals(Object other) { return this == other || other instanceof RequireIndependentFamilies that && minimum == that.minimum; }
        @Override public int hashCode() { return Integer.hashCode(minimum); }
    }

    final class AllowIndependentRecipes implements VerificationPolicy {
        private final EvidenceFamily family;
        private final int minimum;
        public AllowIndependentRecipes(EvidenceFamily family, int minimum) {
            this.family = ModelSupport.require(family, "family");
            if (family == EvidenceFamily.DERIVED || minimum < 2) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
            this.minimum = minimum;
        }
        public EvidenceFamily family() { return family; }
        public int minimum() { return minimum; }
        @Override public boolean equals(Object other) { return this == other || other instanceof AllowIndependentRecipes that && minimum == that.minimum && family == that.family; }
        @Override public int hashCode() { return Objects.hash(family, minimum); }
    }
}
