/*
 * Selects which providers may be used for a query.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Immutable allowed providers for one query. Empty varargs select all applicable providers. */
public final class ProviderSelection {
    private static final ProviderSelection ALL =
            new ProviderSelection(EnumSet.allOf(ProviderKind.class));
    private final Set<ProviderKind> kinds;

    /** Wraps the selected provider kinds in an unmodifiable set. */
    private ProviderSelection(EnumSet<ProviderKind> kinds) {
        this.kinds = Collections.unmodifiableSet(kinds);
    }

    /**
     * Selects every provider applicable to a query.
     *
     * @return selection of all applicable providers
     */
    public static ProviderSelection allApplicable() {
        return ALL;
    }

    /**
     * Creates a selection containing exactly the supplied providers.
     *
     * @param providers provider kinds to select
     * @return provider selection containing the supplied providers
     */
    public static ProviderSelection of(ProviderKind... providers) {
        ModelSupport.require(providers, "providers");
        if (providers.length == 0) return ALL;
        EnumSet<ProviderKind> kinds = EnumSet.noneOf(ProviderKind.class);
        for (ProviderKind provider : providers) {
            ModelSupport.require(provider, "provider");
            kinds.add(provider);
        }
        return kinds.size() == ProviderKind.values().length ? ALL : new ProviderSelection(kinds);
    }

    /**
     * Checks whether the selection includes a provider kind.
     *
     * @param kind provider kind
     * @return whether the provider is selected
     */
    public boolean allows(ProviderKind kind) {
        return kinds.contains(kind);
    }

    /**
     * Returns the selected provider kinds as an immutable set.
     *
     * @return selected provider kinds
     */
    public Set<ProviderKind> kinds() {
        return kinds;
    }

    /**
     * Compares selections by their provider kinds.
     *
     * @param other object to compare with this selection
     * @return whether the supplied object is equal to this value
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof ProviderSelection selection && kinds.equals(selection.kinds);
    }

    /**
     * Hashes the selected provider kinds.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return kinds.hashCode();
    }

    /**
     * Returns a readable representation of the selected providers.
     *
     * @return string representation of this value
     */
    @Override
    public String toString() {
        return kinds.toString();
    }
}
