package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Immutable allowed providers for one query. Empty varargs select all applicable providers.
 */
public final class ProviderSelection {
    private static final ProviderSelection ALL = new ProviderSelection(EnumSet.allOf(ProviderKind.class));
    private final Set<ProviderKind> kinds;

    private ProviderSelection(EnumSet<ProviderKind> kinds) {
        this.kinds = Collections.unmodifiableSet(kinds);
    }

    public static ProviderSelection allApplicable() {
        return ALL;
    }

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

    public boolean allows(ProviderKind kind) {
        return kinds.contains(kind);
    }

    public Set<ProviderKind> kinds() {
        return kinds;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ProviderSelection selection && kinds.equals(selection.kinds);
    }

    @Override
    public int hashCode() {
        return kinds.hashCode();
    }

    @Override
    public String toString() {
        return kinds.toString();
    }
}
