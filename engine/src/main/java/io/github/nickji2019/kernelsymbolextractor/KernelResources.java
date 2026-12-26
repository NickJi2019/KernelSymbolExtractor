package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;

/**
 * Explicit entry point for preparing caller-selected kernel resources.
 */
public final class KernelResources {
    private KernelResources() {
    }

    public static PreparationOutcome prepare(KernelSource source) {
        return EngineBridge.prepareResources(source);
    }
}
