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
     * Prepares the resources represented by the supplied kernel source.
     *
     * @param source source input
     * @return preparation outcome for the kernel source
     */
    public static PreparationOutcome prepare(KernelSource source) {
        return EngineBridge.prepareResources(source);
    }
}
