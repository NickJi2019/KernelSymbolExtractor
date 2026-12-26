/*
 * Identifies the kernel image or a named kernel module to which a fact applies.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Caller-declared namespace for a kernel fact. */
public sealed interface FactScope permits FactScope.KernelImage, FactScope.KernelModule {
    /**
     * Returns the singleton scope for facts about the kernel image.
     *
     * @return kernel image scope
     */
    static KernelImage kernelImage() {
        return KernelImage.INSTANCE;
    }

    /**
     * Creates a scope for facts associated with the named kernel module.
     *
     * @param moduleName kernel module name
     * @return scope for the named kernel module
     */
    static KernelModule kernelModule(String moduleName) {
        return new KernelModule(moduleName);
    }

    /** Represents facts attached to the kernel image as a whole. */
    final class KernelImage implements FactScope {
        private static final KernelImage INSTANCE = new KernelImage();

        /** Constructs the singleton kernel-image scope. */
        private KernelImage() {}

        /**
         * Compares kernel-image scopes by their scope identity.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof KernelImage;
        }

        /**
         * Returns a stable hash for the kernel-image scope.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return KernelImage.class.hashCode();
        }

        /**
         * Returns the canonical display name of the kernel-image scope.
         *
         * @return string representation of this scope
         */
        @Override
        public String toString() {
            return "KernelImage";
        }
    }

    /**
     * Represents facts associated with one named kernel module.
     *
     * @param moduleName kernel module name
     */
    record KernelModule(String moduleName) implements FactScope {
        /** Validates and stores a nonblank module name. */
        public KernelModule {
            ModelSupport.requireSymbolText(moduleName, "moduleName");
        }
    }
}
