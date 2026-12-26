/*
 * Owns prepared resources for an extraction session and aggregates failures raised while closing
 * them.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.session;

import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;

import java.util.ArrayList;
import java.util.List;

/** Per-call owner for prepared roots acquired by the direct extraction facade. */
public final class ExtractionResourceScope implements AutoCloseable {
    private final ArrayList<PreparedResources> owners = new ArrayList<>();
    private final ArrayList<Throwable> closeFailures = new ArrayList<>();
    private boolean closed;

    /** Registers a prepared-resource owner for closure when the scope ends. */
    public void own(PreparedResources owner) {
        if (closed) throw new IllegalStateException("scope is closed");
        java.util.Objects.requireNonNull(owner);
        for (PreparedResources acquired : owners) if (acquired == owner) return;
        try {
            owners.add(owner);
        } catch (RuntimeException | Error failure) {
            try {
                owner.close();
            } catch (Throwable cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** Closes all owned resources and reports any cleanup failures. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Error fatal = null;
        for (int index = owners.size() - 1; index >= 0; index--) {
            try {
                owners.get(index).close();
            } catch (Error failure) {
                if (fatal == null) fatal = failure;
                else if (fatal != failure) fatal.addSuppressed(failure);
            } catch (Exception failure) {
                closeFailures.add(failure);
            }
        }
        if (fatal != null) {
            for (Throwable failure : closeFailures) fatal.addSuppressed(failure);
            throw fatal;
        }
    }

    /** Returns the failures recorded while closing owned resources. */
    public List<Throwable> closeFailures() {
        return List.copyOf(closeFailures);
    }
}
