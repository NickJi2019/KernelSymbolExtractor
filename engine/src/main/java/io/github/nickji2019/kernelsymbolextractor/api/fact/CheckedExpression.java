package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;

public sealed interface CheckedExpression permits CheckedExpression.Constant, CheckedExpression.Reference,
        CheckedExpression.Add, CheckedExpression.Subtract, CheckedExpression.Multiply, CheckedExpression.BitAnd,
        CheckedExpression.ShiftLeft, CheckedExpression.ShiftRight {

    final class Constant implements CheckedExpression {
        private final FactValue value;
        public Constant(FactValue value) { this.value = ModelSupport.require(value, "value"); }
        public FactValue value() { return value; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    final class Reference implements CheckedExpression {
        private final String key;
        public Reference(String key) { this.key = ModelSupport.requireFactKey(key, "key"); }
        public String key() { return key; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    final class Add implements CheckedExpression {
        private final CheckedExpression left, right;
        public Add(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    final class Subtract implements CheckedExpression {
        private final CheckedExpression left, right;
        public Subtract(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    final class Multiply implements CheckedExpression {
        private final CheckedExpression left, right;
        public Multiply(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    final class BitAnd implements CheckedExpression {
        private final CheckedExpression left, right;
        public BitAnd(CheckedExpression left, CheckedExpression right) {
            this.left = ModelSupport.require(left, "left");
            this.right = ModelSupport.require(right, "right");
        }
        public CheckedExpression left() { return left; }
        public CheckedExpression right() { return right; }
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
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
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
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
        @Override public boolean equals(Object other) { return structuralEquals(this, other); }
        @Override public int hashCode() { return structuralHash(this); }
    }

    private static boolean structuralEquals(Object left, Object right) {
        if (left == right) return true;
        if (!(right instanceof CheckedExpression expression) || left.getClass() != right.getClass()) return false;
        ArrayDeque<Object[]> pending = new ArrayDeque<>();
        IdentityHashMap<CheckedExpression, IdentityHashMap<CheckedExpression, Boolean>> seen = new IdentityHashMap<>();
        pending.push(new Object[] {(CheckedExpression) left, expression});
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
                else if (node instanceof Add value) hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof Subtract value) hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof Multiply value) hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof BitAnd value) hash = binaryHash(hashes, value.left(), value.right());
                else if (node instanceof ShiftLeft value) hash = 31 * (31 + hashes.get(value.value())) + value.bits();
                else hash = 31 * (31 + hashes.get(((ShiftRight) node).value())) + ((ShiftRight) node).bits();
                hashes.put(node, hash);
                continue;
            }
            if (active.put(node, Boolean.TRUE) != null)
                throw new IllegalStateException("cyclic CheckedExpression");
            pending.push(new Object[] {node, true});
            if (node instanceof Add value) pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof Subtract value) pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof Multiply value) pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof BitAnd value) pushChildren(pending, active, hashes, value.left(), value.right());
            else if (node instanceof ShiftLeft value) pushChild(pending, active, hashes, value.value());
            else if (node instanceof ShiftRight value) pushChild(pending, active, hashes, value.value());
        }
        return hashes.get(root);
    }

    private static int binaryHash(IdentityHashMap<CheckedExpression, Integer> hashes,
            CheckedExpression left, CheckedExpression right) {
        return 31 * (31 + hashes.get(left)) + hashes.get(right);
    }

    private static void pushChildren(ArrayDeque<Object[]> pending,
            IdentityHashMap<CheckedExpression, Boolean> active,
            IdentityHashMap<CheckedExpression, Integer> hashes,
            CheckedExpression left, CheckedExpression right) {
        pushChild(pending, active, hashes, right);
        pushChild(pending, active, hashes, left);
    }

    private static void pushChild(ArrayDeque<Object[]> pending,
            IdentityHashMap<CheckedExpression, Boolean> active,
            IdentityHashMap<CheckedExpression, Integer> hashes, CheckedExpression child) {
        if (active.containsKey(child)) throw new IllegalStateException("cyclic CheckedExpression");
        if (!hashes.containsKey(child)) pending.push(new Object[] {child, false});
    }
}
