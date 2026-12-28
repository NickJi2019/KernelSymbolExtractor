package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import java.util.*;
import java.util.function.BinaryOperator;

/** Immutable factored AND/OR alternatives; a product is enumerated, never materialized in advance. */
final class AlternativeGraph<T> implements Iterable<T> {
    private final Iterable<T> left, right;
    private final BinaryOperator<T> product;
    private final Runnable checkpoint;
    private final long size;

    AlternativeGraph(Iterable<T> left, Iterable<T> right, BinaryOperator<T> product, Runnable checkpoint) {
        this.left = left; this.right = right; this.product = product; this.checkpoint = checkpoint;
        long a = size(left), b = size(right);
        this.size = product == null ? (a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b)
                : a == 0 || b == 0 ? 0 : a > Long.MAX_VALUE / b ? Long.MAX_VALUE : a * b;
    }

    static long size(Iterable<?> alternatives) {
        if (alternatives instanceof AlternativeGraph<?> graph) return graph.size;
        return ((Collection<?>) alternatives).size();
    }

    @Override public Iterator<T> iterator() {
        return new Iterator<>() {
            final Iterator<T> a = left.iterator();
            Iterator<T> b = Collections.emptyIterator();
            T current;
            boolean unionRight;
            @Override public boolean hasNext() {
                checkpoint.run();
                if (product == null) {
                    if (!unionRight && a.hasNext()) return true;
                    if (!unionRight) { b = right.iterator(); unionRight = true; }
                    return b.hasNext();
                }
                if (size == 0) return false;
                while (!b.hasNext() && a.hasNext()) { current = a.next(); b = right.iterator(); }
                return b.hasNext();
            }
            @Override public T next() {
                if (!hasNext()) throw new NoSuchElementException();
                return product == null ? (unionRight ? b.next() : a.next()) : product.apply(current, b.next());
            }
        };
    }
}
