package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import java.util.*;
import java.util.function.Consumer;

/** Invocation-local ownership of predecessor proofs; edges always point to earlier nodes. */
final class ExecutionDependencies<T> {
    static final class Node<T> {
        private long users = 1;
        private T value;
        private List<Node<T>> parents;
        private Node(T value, List<Node<T>> parents) { this.value = value; this.parents = parents; }
    }
    private final Consumer<T> settled;
    private long created, released, live;
    ExecutionDependencies(Consumer<T> settled) { this.settled = settled; }

    /** Returns one creator-owned ticket. Null and identical parents do not add duplicate edges. */
    @SafeVarargs final Node<T> create(T value, Node<T>... parents) {
        var unique = new ArrayList<Node<T>>();
        for (Node<T> parent : parents) if (parent != null && !unique.contains(parent)) {
            retain(parent); unique.add(parent);
        }
        created++; live++;
        return new Node<>(value, unique);
    }
    static void retain(Node<?> node) {
        if (node == null) return;
        if (node.users <= 0) throw new IllegalStateException("settled execution dependency");
        node.users++;
    }
    void release(Node<T> node) {
        if (node == null) return;
        var work = new ArrayDeque<Node<T>>(); work.add(node);
        while (!work.isEmpty()) {
            Node<T> current = work.removeLast();
            if (current.users <= 0) throw new IllegalStateException("execution dependency released twice");
            if (--current.users != 0) continue;
            T value = current.value;
            List<Node<T>> parents = current.parents;
            current.value = null; current.parents = List.of();
            released++; live--;
            if (value != null) settled.accept(value);
            work.addAll(parents);
        }
    }
    long live() { return live; }
}
