package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import java.util.*;
import org.pcollections.*;

/** Instruction-local mutable facades over persistent roots; snapshots never retain a mutable owner. */
final class SharedState {
    private SharedState() {}

    @SuppressWarnings("unchecked")
    static <K, V> PMap<K, V> map(Map<K, V> source) {
        if (source instanceof MapBuilder<?, ?> builder) return (PMap<K, V>) builder.root;
        if (source instanceof PMap<?, ?> persistent) return (PMap<K, V>) persistent;
        return HashTreePMap.from(source);
    }

    @SuppressWarnings("unchecked")
    static <E> PSet<E> set(Set<E> source) {
        if (source instanceof SetBuilder<?> builder) return (PSet<E>) builder.root;
        if (source instanceof PSet<?> persistent) return (PSet<E>) persistent;
        return HashTreePSet.from(source);
    }

    static final class MapBuilder<K, V> extends AbstractMap<K, V> {
        private PMap<K, V> root;
        MapBuilder(Map<K, V> source) { root = map(source); }
        @Override public int size() { return root.size(); }
        @Override public boolean containsKey(Object key) { return root.containsKey(key); }
        @Override public V get(Object key) { return root.get(key); }
        @Override public V put(K key, V value) {
            Objects.requireNonNull(key); Objects.requireNonNull(value);
            V previous = root.get(key);
            if (!Objects.equals(previous, value)) root = root.plus(key, value);
            return previous;
        }
        @Override public V remove(Object key) {
            V previous = root.get(key);
            root = root.minus(key);
            return previous;
        }
        @Override public void clear() { root = HashTreePMap.empty(); }
        @Override public Set<Entry<K, V>> entrySet() {
            return new AbstractSet<>() {
                @Override public int size() { return root.size(); }
                @Override public Iterator<Entry<K, V>> iterator() {
                    Iterator<Entry<K, V>> source = root.entrySet().iterator();
                    return new Iterator<>() {
                        private Entry<K, V> current;
                        @Override public boolean hasNext() { return source.hasNext(); }
                        @Override public Entry<K, V> next() { return current = source.next(); }
                        @Override public void remove() {
                            if (current == null) throw new IllegalStateException();
                            MapBuilder.this.remove(current.getKey()); current = null;
                        }
                    };
                }
            };
        }
    }

    static final class SetBuilder<E> extends AbstractSet<E> {
        private PSet<E> root;
        SetBuilder(Set<E> source) { root = set(source); }
        @Override public int size() { return root.size(); }
        @Override public boolean contains(Object value) { return root.contains(value); }
        @Override public boolean add(E value) {
            Objects.requireNonNull(value);
            if (root.contains(value)) return false;
            root = root.plus(value); return true;
        }
        @Override public boolean remove(Object value) {
            if (!root.contains(value)) return false;
            root = root.minus(value); return true;
        }
        @Override public Iterator<E> iterator() {
            Iterator<E> source = root.iterator();
            return new Iterator<>() {
                private E current;
                @Override public boolean hasNext() { return source.hasNext(); }
                @Override public E next() { return current = source.next(); }
                @Override public void remove() {
                    if (current == null) throw new IllegalStateException();
                    SetBuilder.this.remove(current); current = null;
                }
            };
        }
    }
}
