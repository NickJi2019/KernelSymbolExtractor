package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import java.util.*;
import org.pcollections.PSet;

/** Immutable instruction evidence with lazy, correlated alternatives for loop checks. */
final class GuardedHistory<G> extends AbstractSet<Long> {
    final PSet<Long> sites, suffix;
    final G guard;
    final GuardedHistory<G> yes, no;

    private GuardedHistory(PSet<Long> sites, PSet<Long> suffix, G guard,
            GuardedHistory<G> yes, GuardedHistory<G> no) {
        this.sites = sites; this.suffix = suffix; this.guard = guard;
        this.yes = yes; this.no = no;
    }

    @SuppressWarnings("unchecked")
    static <G> GuardedHistory<G> freeze(Set<Long> source) {
        if (source instanceof GuardedHistory<?> history) return (GuardedHistory<G>) history;
        if (source instanceof Builder<?> builder) return (GuardedHistory<G>) builder.root;
        var sites = SharedState.set(source);
        return new GuardedHistory<>(sites, sites, null, null, null);
    }

    static <G> GuardedHistory<G> choice(G guard, Set<Long> yes, Set<Long> no) {
        GuardedHistory<G> a = freeze(yes), b = freeze(no);
        return new GuardedHistory<>(a.sites.plusAll(b.sites), SharedState.set(Set.of()),
                Objects.requireNonNull(guard), a, b);
    }

    GuardedHistory<G> append(long site) {
        return new GuardedHistory<>(sites.plus(site), suffix.plus(site), guard, yes, no);
    }
    @Override public int size() { return sites.size(); }
    @Override public boolean contains(Object site) { return sites.contains(site); }
    @Override public Iterator<Long> iterator() { return sites.iterator(); }

    static final class Builder<G> extends AbstractSet<Long> {
        private GuardedHistory<G> root;
        Builder(Set<Long> source) { root = freeze(source); }
        @Override public boolean add(Long site) {
            boolean changed = !root.contains(site); root = root.append(site); return changed;
        }
        @Override public int size() { return root.size(); }
        @Override public boolean contains(Object site) { return root.contains(site); }
        @Override public Iterator<Long> iterator() { return root.iterator(); }
    }
}
