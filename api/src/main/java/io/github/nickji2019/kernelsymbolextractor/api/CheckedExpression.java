package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Objects;

public sealed interface CheckedExpression permits CheckedExpression.Constant, CheckedExpression.Reference,
        CheckedExpression.Add, CheckedExpression.Subtract, CheckedExpression.Multiply, CheckedExpression.BitAnd,
        CheckedExpression.ShiftLeft, CheckedExpression.ShiftRight {

    final class Constant implements CheckedExpression {
        private final FactValue value;
        public Constant(FactValue value) { this.value = ModelSupport.require(value, "value"); }
        public FactValue value() { return value; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Constant that && value.equals(that.value); }
        @Override public int hashCode() { return Objects.hash(value); }
    }

    final class Reference implements CheckedExpression {
        private final String key;
        public Reference(String key) { this.key = ModelSupport.requireFactKey(key, "key"); }
        public String key() { return key; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Reference that && key.equals(that.key); }
        @Override public int hashCode() { return Objects.hash(key); }
    }

    final class Add implements CheckedExpression {
        private final CheckedExpression left;
        private final CheckedExpression right;
        public Add(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Add that && left.equals(that.left) && right.equals(that.right); }
        @Override public int hashCode() { return Objects.hash(left, right); }
    }

    final class Subtract implements CheckedExpression {
        private final CheckedExpression left;
        private final CheckedExpression right;
        public Subtract(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Subtract that && left.equals(that.left) && right.equals(that.right); }
        @Override public int hashCode() { return Objects.hash(left, right); }
    }

    final class Multiply implements CheckedExpression {
        private final CheckedExpression left;
        private final CheckedExpression right;
        public Multiply(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Multiply that && left.equals(that.left) && right.equals(that.right); }
        @Override public int hashCode() { return Objects.hash(left, right); }
    }

    final class BitAnd implements CheckedExpression {
        private final CheckedExpression left;
        private final CheckedExpression right;
        public BitAnd(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return this == other || other instanceof BitAnd that && left.equals(that.left) && right.equals(that.right); }
        @Override public int hashCode() { return Objects.hash(left, right); }
    }

    final class ShiftLeft implements CheckedExpression {
        private final CheckedExpression value;
        private final int bits;
        public ShiftLeft(CheckedExpression value, int bits) {
            this.value = ModelSupport.require(value, "value");
            this.bits = bits;
        }
        public CheckedExpression value() { return value; }
        public int bits() { return bits; }
        @Override public boolean equals(Object other) { return this == other || other instanceof ShiftLeft that && bits == that.bits && value.equals(that.value); }
        @Override public int hashCode() { return Objects.hash(value, bits); }
    }

    final class ShiftRight implements CheckedExpression {
        private final CheckedExpression value;
        private final int bits;
        public ShiftRight(CheckedExpression value, int bits) {
            this.value = ModelSupport.require(value, "value");
            this.bits = bits;
        }
        public CheckedExpression value() { return value; }
        public int bits() { return bits; }
        @Override public boolean equals(Object other) { return this == other || other instanceof ShiftRight that && bits == that.bits && value.equals(that.value); }
        @Override public int hashCode() { return Objects.hash(value, bits); }
    }
}
