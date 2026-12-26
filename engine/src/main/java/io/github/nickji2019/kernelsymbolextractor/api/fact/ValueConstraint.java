package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

public sealed interface ValueConstraint permits ValueConstraint.EqualTo, ValueConstraint.NonZero,
        ValueConstraint.UnsignedRange, ValueConstraint.SignedRange, ValueConstraint.MultipleOf {

    record EqualTo(FactValue expected) implements ValueConstraint {
        public EqualTo(FactValue expected) {
            this.expected = ModelSupport.require(expected, "expected");
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof EqualTo that && expected.equals(that.expected);
        }
    }

    final class NonZero implements ValueConstraint {
        private static final NonZero INSTANCE = new NonZero();

        private NonZero() {
        }

        public static NonZero instance() {
            return INSTANCE;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof NonZero;
        }

        @Override
        public int hashCode() {
            return NonZero.class.hashCode();
        }
    }

    record UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive) implements ValueConstraint {
        public UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive) {
            this.minimumInclusive = ModelSupport.require(minimumInclusive, "minimumInclusive");
            this.maximumInclusive = ModelSupport.require(maximumInclusive, "maximumInclusive");
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof UnsignedRange that && minimumInclusive.equals(that.minimumInclusive) && maximumInclusive.equals(that.maximumInclusive);
        }
    }

    record SignedRange(long minimumInclusive, long maximumInclusive) implements ValueConstraint {
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof SignedRange that && minimumInclusive == that.minimumInclusive && maximumInclusive == that.maximumInclusive;
        }
    }

    record MultipleOf(UInt64 divisor) implements ValueConstraint {
        public MultipleOf(UInt64 divisor) {
            this.divisor = ModelSupport.require(divisor, "divisor");
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof MultipleOf that && divisor.equals(that.divisor);
        }
    }
}
