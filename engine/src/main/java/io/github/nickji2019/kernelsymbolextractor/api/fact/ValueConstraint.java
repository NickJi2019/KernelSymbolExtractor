/*
 * Defines constraints that can be applied to candidate fact values.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Provides exact-value, nonzero, range, and divisibility constraints. */
public sealed interface ValueConstraint
        permits ValueConstraint.EqualTo,
                ValueConstraint.NonZero,
                ValueConstraint.UnsignedRange,
                ValueConstraint.SignedRange,
                ValueConstraint.MultipleOf {

    /**
     * Requires a fact value to equal a specified expected value.
     *
     * @param expected required fact value
     */
    record EqualTo(FactValue expected) implements ValueConstraint {
        /**
         * Requires a non-null expected value.
         *
         * @param expected required fact value
         */
        public EqualTo(FactValue expected) {
            this.expected = ModelSupport.require(expected, "expected");
        }

        /**
         * Compares exact-value constraints by expected value.
         *
         * @param other object to compare with this constraint
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof EqualTo that && expected.equals(that.expected);
        }
    }

    /** Requires an unsigned numeric value to be nonzero. */
    final class NonZero implements ValueConstraint {
        private static final NonZero INSTANCE = new NonZero();

        /** Constructs the singleton nonzero constraint. */
        private NonZero() {}

        /**
         * Returns the singleton nonzero constraint.
         *
         * @return the singleton constraint requiring a nonzero fact value
         */
        public static NonZero instance() {
            return INSTANCE;
        }

        /**
         * Treats all nonzero constraints as equal.
         *
         * @param other object to compare with this constraint
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof NonZero;
        }

        /**
         * Returns the stable hash for a nonzero constraint.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return NonZero.class.hashCode();
        }
    }

    /**
     * Constrains an unsigned number to an inclusive range.
     *
     * @param minimumInclusive inclusive lower bound
     * @param maximumInclusive inclusive upper bound
     */
    record UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive)
            implements ValueConstraint {
        /**
         * Requires ordered non-null inclusive bounds.
         *
         * @param minimumInclusive inclusive lower bound
         * @param maximumInclusive inclusive upper bound
         */
        public UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive) {
            this.minimumInclusive = ModelSupport.require(minimumInclusive, "minimumInclusive");
            this.maximumInclusive = ModelSupport.require(maximumInclusive, "maximumInclusive");
        }

        /**
         * Compares unsigned ranges by both bounds.
         *
         * @param other object to compare with this constraint
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof UnsignedRange that
                            && minimumInclusive.equals(that.minimumInclusive)
                            && maximumInclusive.equals(that.maximumInclusive);
        }
    }

    /**
     * Constrains a signed number to an inclusive range.
     *
     * @param minimumInclusive inclusive lower bound
     * @param maximumInclusive inclusive upper bound
     */
    record SignedRange(long minimumInclusive, long maximumInclusive) implements ValueConstraint {
        /**
         * Compares signed ranges by both bounds.
         *
         * @param other object to compare with this constraint
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof SignedRange that
                            && minimumInclusive == that.minimumInclusive
                            && maximumInclusive == that.maximumInclusive;
        }
    }

    /**
     * Requires an unsigned number to be divisible by a positive divisor.
     *
     * @param divisor required nonzero divisor
     */
    record MultipleOf(UInt64 divisor) implements ValueConstraint {
        /**
         * Requires a non-null nonzero divisor.
         *
         * @param divisor required nonzero divisor
         */
        public MultipleOf(UInt64 divisor) {
            this.divisor = ModelSupport.require(divisor, "divisor");
        }

        /**
         * Compares divisibility constraints by divisor.
         *
         * @param other object to compare with this constraint
         * @return whether the supplied object is equal to this value
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof MultipleOf that && divisor.equals(that.divisor);
        }
    }
}
