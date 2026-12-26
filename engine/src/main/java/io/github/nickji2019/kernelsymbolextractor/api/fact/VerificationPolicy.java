/*
 * Defines policies for counting independent evidence that qualifies a value.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Selects a minimum count of evidence families or recipes within one family. */
public sealed interface VerificationPolicy
        permits VerificationPolicy.RequireIndependentFamilies,
                VerificationPolicy.AllowIndependentRecipes {

    /**
     * Requires a minimum number of distinct evidence families.
     *
     * @param minimum minimum number of distinct evidence families required for verification
     */
    record RequireIndependentFamilies(int minimum) implements VerificationPolicy {
        /** Requires a positive minimum number of independent families. */
        public RequireIndependentFamilies {
            if (minimum < 1 || minimum > 5) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
        }

        /**
         * Compares family policies by their minimum count.
         *
         * @param other object to compare with this policy
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof RequireIndependentFamilies that && minimum == that.minimum;
        }

        /**
         * Hashes the family policy minimum.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return Integer.hashCode(minimum);
        }
    }

    /**
     * Requires a minimum number of distinct recipes in one evidence family.
     *
     * @param family evidence family allowed by the policy
     * @param minimum minimum number of distinct recipes required within the selected evidence
     *     family
     */
    record AllowIndependentRecipes(EvidenceFamily family, int minimum)
            implements VerificationPolicy {
        /**
         * Requires a non-derived evidence family and at least two recipes.
         *
         * @param family evidence family allowed by the policy
         * @param minimum minimum number of distinct recipes required within the selected evidence
         *     family
         */
        public AllowIndependentRecipes(EvidenceFamily family, int minimum) {
            this.family = ModelSupport.require(family, "family");
            if (family == EvidenceFamily.DERIVED || minimum < 2) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "minimum");
            }
            this.minimum = minimum;
        }

        /**
         * Compares recipe policies by family and minimum.
         *
         * @param other object to compare with this policy
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof AllowIndependentRecipes that
                            && minimum == that.minimum
                            && family == that.family;
        }
    }
}
