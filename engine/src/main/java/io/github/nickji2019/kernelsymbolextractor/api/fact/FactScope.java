package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Caller-declared namespace for a kernel fact.
 */
public sealed interface FactScope permits FactScope.KernelImage, FactScope.KernelModule {
    static KernelImage kernelImage() {
        return KernelImage.INSTANCE;
    }

    static KernelModule kernelModule(String moduleName) {
        return new KernelModule(moduleName);
    }

    final class KernelImage implements FactScope {
        private static final KernelImage INSTANCE = new KernelImage();

        private KernelImage() {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof KernelImage;
        }

        @Override
        public int hashCode() {
            return KernelImage.class.hashCode();
        }

        @Override
        public String toString() {
            return "KernelImage";
        }
    }

    record KernelModule(String moduleName) implements FactScope {
        public KernelModule {
            ModelSupport.requireSymbolText(moduleName, "moduleName");
        }
    }
}
