/*
 * Describes the supported artifact forms used as symbol sources.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;

/** A caller-declared symbol source. The provider detects its byte format separately. */
public sealed interface SymbolInput
        permits SymbolInput.SystemMap,
                SymbolInput.KallsymsText,
                SymbolInput.ProcKallsyms,
                SymbolInput.AndroidBoot,
                SymbolInput.Arm64Image,
                SymbolInput.Vmlinux {

    /**
     * Returns the artifact source represented by this symbol input.
     *
     * @return source artifact
     */
    ArtifactSource source();

    /**
     * Describes symbols supplied in a Linux System.map file.
     *
     * @param source source of stable bytes for this input
     */
    record SystemMap(ArtifactSource source) implements SymbolInput {
        /** Requires and stores the System.map artifact source. */
        public SystemMap {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes kallsyms text and the address space declared by its records.
     *
     * @param source source of stable bytes for this input
     * @param declaredSpace address space declared for the symbols
     */
    record KallsymsText(ArtifactSource source, AddressSpace declaredSpace) implements SymbolInput {
        /** Validates and stores the text source and declared address space. */
        public KallsymsText {
            ModelSupport.require(source, "source");
            ModelSupport.require(declaredSpace, "declaredSpace");
            if (declaredSpace != AddressSpace.STATIC_VIRTUAL
                    && declaredSpace != AddressSpace.RUNTIME_VIRTUAL) {
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "declaredSpace");
            }
        }
    }

    /**
     * Describes symbol text from the running kernel's proc kallsyms interface.
     *
     * @param source source of stable bytes for this input
     */
    record ProcKallsyms(ArtifactSource source) implements SymbolInput {
        /** Requires and stores the proc kallsyms source. */
        public ProcKallsyms {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an Android boot image used to locate kernel symbols.
     *
     * @param source source of stable bytes for this input
     */
    record AndroidBoot(ArtifactSource source) implements SymbolInput {
        /** Requires and stores the Android boot source. */
        public AndroidBoot {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes symbols extracted from an ARM64 kernel image.
     *
     * @param source source of stable bytes for this input
     */
    record Arm64Image(ArtifactSource source) implements SymbolInput {
        /** Requires and stores the ARM64 image source. */
        public Arm64Image {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes symbols extracted from a vmlinux ELF image.
     *
     * @param source source of stable bytes for this input
     */
    record Vmlinux(ArtifactSource source) implements SymbolInput {
        /** Requires and stores the vmlinux source. */
        public Vmlinux {
            ModelSupport.require(source, "source");
        }
    }
}
