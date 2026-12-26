/*
 * Defines typed expressions used to compute checked fact values.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;

/** Compares expression trees structurally without relying on recursive record equality. */
public sealed interface CheckedExpression
        permits CheckedExpression.Constant,
                CheckedExpression.Reference,
                CheckedExpression.Add,
                CheckedExpression.Subtract,
                CheckedExpression.Multiply,
                CheckedExpression.BitAnd,
                CheckedExpression.ShiftLeft,
                CheckedExpression.ShiftRight {

    /** Compares two expression trees by node type and contained values. */
    private static boolean structuralEquals(Object left, Object right) {
        if (left == right) return true;
        if (!(right instanceof CheckedExpression expression) || left.getClass() != right.getClass())
            return false;
        ArrayDeque<Object[]> pending = new ArrayDeque<>();
        IdentityHashMap<CheckedExpression, IdentityHashMap<CheckedExpression, Boolean>> seen =
                new IdentityHashMap<>();
        pending.push(new Object[] {left, expression});
        while (!pending.isEmpty()) {
            Object[] pair = pending.pop();
            CheckedExpression pairLeft = (CheckedExpression) pair[0];
            CheckedExpression pairRight = (CheckedExpression) pair[1];
            if (pairLeft == pairRight) continue;
            IdentityHashMap<CheckedExpression, Boolean> rights =
                    seen.computeIfAbsent(pairLeft, ignored -> new IdentityHashMap<>());
            if (rights.put(pairRight, Boolean.TRUE) != null) continue;
            CheckedExpression a = pairLeft, b = pairRight;
            if (a.getClass() != b.getClass()) return false;
            if (a instanceof Constant x) {
                if (!x.value().equals(((Constant) b).value())) return false;
            } else if (a instanceof Reference x) {
                if (!x.key().equals(((Reference) b).key())) return false;
            } else if (a instanceof Add x) {
                pending.push(new Object[] {x.right(), ((Add) b).right()});
                pending.push(new Object[] {x.left(), ((Add) b).left()});
            } else if (a instanceof Subtract x) {
                pending.push(new Object[] {x.right(), ((Subtract) b).right()});
                pending.push(new Object[] {x.left(), ((Subtract) b).left()});
            } else if (a instanceof Multiply x) {
                pending.push(new Object[] {x.right(), ((Multiply) b).right()});
                pending.push(new Object[] {x.left(), ((Multiply) b).left()});
            } else if (a instanceof BitAnd x) {
                pending.push(new Object[] {x.right(), ((BitAnd) b).right()});
                pending.push(new Object[] {x.left(), ((BitAnd) b).left()});
            } else if (a instanceof ShiftLeft x) {
                ShiftLeft y = (ShiftLeft) b;
                if (x.bits() != y.bits()) return false;
                pending.push(new Object[] {x.value(), y.value()});
            } else if (a instanceof ShiftRight x) {
                ShiftRight y = (ShiftRight) b;
                if (x.bits() != y.bits()) return false;
                pending.push(new Object[] {x.value(), y.value()});
            }
        }
        return true;
    }

    /**
     * Computes a structural hash iteratively so deeply nested expressions do not recurse on the
     * call stack.
     */
    private static int structuralHash(CheckedExpression root) {
        IdentityHashMap<CheckedExpression, Integer> hashes = new IdentityHashMap<>();
        IdentityHashMap<CheckedExpression, Boolean> active = new IdentityHashMap<>();
        ArrayDeque<Object[]> pending = new ArrayDeque<>();
        pending.push(new Object[] {root, false});
        while (!pending.isEmpty()) {
            Object[] frame = pending.pop();
            CheckedExpression node = (CheckedExpression) frame[0];
            if (hashes.containsKey(node)) continue;
            if ((boolean) frame[1]) {
                active.remove(node);
                int hash;
                if (node instanceof Constant value) hash = 31 + value.value().hashCode();
                else if (node instanceof Reference value) hash = 31 + value.key().hashCode();
                else if (node instanceof Add value)
                    hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof Subtract value)
                    hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof Multiply value)
                    hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof BitAnd value)
                    hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof ShiftLeft value)
                    hash = 31 * (31 + hashes.get(value.value())) + value.bits();
                else
                    hash =
                            31 * (31 + hashes.get(((ShiftRight) node).value()))
                                    + ((ShiftRight) node).bits();
                hashes.put(node, hash);
                continue;
            }
            if (active.put(node, Boolean.TRUE) != null)
                throw new IllegalStateException("cyclic CheckedExpression");
            pending.push(new Object[] {node, true});
            if (node instanceof Add value)
                pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof Subtract value)
                pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof Multiply value)
                pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof BitAnd value)
                pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof ShiftLeft value)
                pushChild(pending, active, hashes, value.value());
            else if (node instanceof ShiftRight value)
                pushChild(pending, active, hashes, value.value());
        }
        return hashes.get(root);
    }

    /** Combines the cached structural hashes of a binary node's operands. */
    private static int binaryHash(
            IdentityHashMap<CheckedExpression, Integer> hashes,
            CheckedExpression left,
            CheckedExpression right) {
        return 31 * (31 + hashes.get(left)) + hashes.get(right);
    }

    /** Adds unfinished child comparisons to the iterative structural equality traversal. */
    private static void pushChildren(
            ArrayDeque<Object[]> pending,
            IdentityHashMap<CheckedExpression, Boolean> active,
            IdentityHashMap<CheckedExpression, Integer> hashes,
            CheckedExpression left,
            CheckedExpression right) {
        pushChild(pending, active, hashes, right);
        pushChild(pending, active, hashes, left);
    }

    /**
     * Adds an expression child to the pending traversal unless it is already complete or cyclic.
     */
    private static void pushChild(
            ArrayDeque<Object[]> pending,
            IdentityHashMap<CheckedExpression, Boolean> active,
            IdentityHashMap<CheckedExpression, Integer> hashes,
            CheckedExpression child) {
        if (active.containsKey(child)) throw new IllegalStateException("cyclic CheckedExpression");
        if (!hashes.containsKey(child)) pending.push(new Object[] {child, false});
    }

    /**
     * Produces a fact value directly as a constant expression.
     *
     * @param value expression value
     */
    record Constant(FactValue value) implements CheckedExpression {
        /**
         * Requires a non-null fact value.
         *
         * @param value expression value
         */
        public Constant(FactValue value) {
            this.value = ModelSupport.require(value, "value");
        }

        /**
         * Compares constants by their fact values.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns the fact value's hash code.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * References the value associated with a stable dependency key.
     *
     * @param key fact or predicate key
     */
    record Reference(String key) implements CheckedExpression {
        /**
         * Requires a valid nonblank reference key.
         *
         * @param key fact or predicate key
         */
        public Reference(String key) {
            this.key = ModelSupport.requireFactKey(key, "key");
        }

        /**
         * Compares references by their dependency keys.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns the reference key's hash code.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Adds two checked expressions using their fact-value arithmetic rules.
     *
     * @param left left operand
     * @param right right operand
     */
    record Add(CheckedExpression left, CheckedExpression right) implements CheckedExpression {
        /**
         * Requires valid left and right expressions.
         *
         * @param left left operand
         * @param right right operand
         */
        public Add(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }

        /**
         * Compares addition nodes structurally.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the addition node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Subtracts the right checked expression from the left.
     *
     * @param left left operand
     * @param right right operand
     */
    record Subtract(CheckedExpression left, CheckedExpression right) implements CheckedExpression {
        /**
         * Requires valid left and right expressions.
         *
         * @param left left operand
         * @param right right operand
         */
        public Subtract(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }

        /**
         * Compares subtraction nodes structurally.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the subtraction node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Multiplies two checked expressions using their fact-value arithmetic rules.
     *
     * @param left left operand
     * @param right right operand
     */
    record Multiply(CheckedExpression left, CheckedExpression right) implements CheckedExpression {
        /**
         * Requires valid left and right expressions.
         *
         * @param left left operand
         * @param right right operand
         */
        public Multiply(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }

        /**
         * Compares multiplication nodes structurally.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the multiplication node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Combines two checked expressions with bitwise AND.
     *
     * @param left left operand
     * @param right right operand
     */
    record BitAnd(CheckedExpression left, CheckedExpression right) implements CheckedExpression {
        /**
         * Requires valid left and right expressions.
         *
         * @param left left operand
         * @param right right operand
         */
        public BitAnd(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }

        /**
         * Compares bitwise-AND nodes structurally.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the bitwise-AND node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Shifts a checked expression left by a fixed bit count.
     *
     * @param value expression value
     * @param bits bit pattern
     */
    record ShiftLeft(CheckedExpression value, int bits) implements CheckedExpression {
        /**
         * Requires a valid expression and a supported shift count.
         *
         * @param value expression value
         * @param bits bit pattern
         */
        public ShiftLeft(CheckedExpression value, int bits) {
            this.value = ModelSupport.require(value, "value");
            this.bits = bits;
        }

        /**
         * Compares shift-left nodes by expression and bit count.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the shift-left node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }

    /**
     * Shifts a checked expression right by a fixed bit count.
     *
     * @param value expression value
     * @param bits bit pattern
     */
    record ShiftRight(CheckedExpression value, int bits) implements CheckedExpression {
        /**
         * Requires a valid expression and a supported shift count.
         *
         * @param value expression value
         * @param bits bit pattern
         */
        public ShiftRight(CheckedExpression value, int bits) {
            this.value = ModelSupport.require(value, "value");
            this.bits = bits;
        }

        /**
         * Compares shift-right nodes by expression and bit count.
         *
         * @param other object to compare with this value
         * @return whether the objects are equal
         */
        @Override
        public boolean equals(Object other) {
            return structuralEquals(this, other);
        }

        /**
         * Returns a structural hash for the shift-right node.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return structuralHash(this);
        }
    }
}
