/*
 * Provides preparation entry points for kernel sources.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/** Explicit entry point for preparing caller-selected kernel resources. */
public final class KernelResources {
    /** Prevents instantiation of the kernel-resource utility class. */
    private KernelResources() {}

    /**
     * Enumerates the resources of one source synchronously. The caller must close the
     * resources returned by a {@link PreparationOutcome.Ready} after all borrowers finish.
     *
     * @param source source input
     * @return preparation outcome for the kernel source
     * @deprecated Since 1.1.0, use
     *     {@link KernelExtractors#extract(KernelSource, io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery...) KernelExtractors.extract}
     *     for supported fact queries so that only the required resources are prepared.
     *     Keep using this method for explicit enumeration, view selection or reuse across calls.
     *     No removal is planned.
     */
    @Deprecated(since = "1.1.0")
    public static PreparationOutcome prepare(KernelSource source) {
        return EngineBridge.prepareResources(source);
    }
}
