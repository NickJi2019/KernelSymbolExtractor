package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Objects;

public sealed interface ValueConstraint permits ValueConstraint.EqualTo, ValueConstraint.NonZero,
        ValueConstraint.UnsignedRange, ValueConstraint.SignedRange, ValueConstraint.MultipleOf {

    final class EqualTo implements ValueConstraint {
        private final FactValue expected;
        public EqualTo(FactValue expected) { this.expected = ModelSupport.require(expected, "expected"); }
        public FactValue expected() { return expected; }
        @Override public boolean equals(Object other) { return this == other || other instanceof EqualTo that && expected.equals(that.expected); }
        @Override public int hashCode() { return Objects.hash(expected); }
    }

    final class NonZero implements ValueConstraint {
        private static final NonZero INSTANCE = new NonZero();
        private NonZero() {}
        public static NonZero instance() { return INSTANCE; }
        @Override public boolean equals(Object other) { return other instanceof NonZero; }
        @Override public int hashCode() { return NonZero.class.hashCode(); }
    }

    final class UnsignedRange implements ValueConstraint {
        private final UInt64 minimumInclusive;
        private final UInt64 maximumInclusive;

        public UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive) {
            this.minimumInclusive = ModelSupport.require(minimumInclusive, "minimumInclusive");
            this.maximumInclusive = ModelSupport.require(maximumInclusive, "maximumInclusive");
        }

        public UInt64 minimumInclusive() { return minimumInclusive; }
        public UInt64 maximumInclusive() { return maximumInclusive; }
        @Override public boolean equals(Object other) { return this == other || other instanceof UnsignedRange that && minimumInclusive.equals(that.minimumInclusive) && maximumInclusive.equals(that.maximumInclusive); }
        @Override public int hashCode() { return Objects.hash(minimumInclusive, maximumInclusive); }
    }

    final class SignedRange implements ValueConstraint {
        private final long minimumInclusive;
        private final long maximumInclusive;

        public SignedRange(long minimumInclusive, long maximumInclusive) {
            this.minimumInclusive = minimumInclusive;
            this.maximumInclusive = maximumInclusive;
        }

        public long minimumInclusive() { return minimumInclusive; }
        public long maximumInclusive() { return maximumInclusive; }
        @Override public boolean equals(Object other) { return this == other || other instanceof SignedRange that && minimumInclusive == that.minimumInclusive && maximumInclusive == that.maximumInclusive; }
        @Override public int hashCode() { return Objects.hash(minimumInclusive, maximumInclusive); }
    }

    final class MultipleOf implements ValueConstraint {
        private final UInt64 divisor;
        public MultipleOf(UInt64 divisor) { this.divisor = ModelSupport.require(divisor, "divisor"); }
        public UInt64 divisor() { return divisor; }
        @Override public boolean equals(Object other) { return this == other || other instanceof MultipleOf that && divisor.equals(that.divisor); }
        @Override public int hashCode() { return Objects.hash(divisor); }
    }
}
