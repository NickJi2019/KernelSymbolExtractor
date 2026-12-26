package io.github.nickji2019.kernelsymbolextractor.api.symbol;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;

/**
 * A caller-declared symbol source. The provider detects its byte format separately.
 */
public sealed interface SymbolInput permits SymbolInput.SystemMap, SymbolInput.KallsymsText,
        SymbolInput.ProcKallsyms, SymbolInput.AndroidBoot, SymbolInput.Arm64Image,
        SymbolInput.Vmlinux {

    ArtifactSource source();

    record SystemMap(ArtifactSource source) implements SymbolInput {
        public SystemMap {
            ModelSupport.require(source, "source");
        }
    }

    record KallsymsText(ArtifactSource source, AddressSpace declaredSpace) implements SymbolInput {
        public KallsymsText {
            ModelSupport.require(source, "source");
            ModelSupport.require(declaredSpace, "declaredSpace");
            if (declaredSpace != AddressSpace.STATIC_VIRTUAL &&
                    declaredSpace != AddressSpace.RUNTIME_VIRTUAL) {
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "declaredSpace");
            }
        }
    }

    record ProcKallsyms(ArtifactSource source) implements SymbolInput {
        public ProcKallsyms {
            ModelSupport.require(source, "source");
        }
    }

    record AndroidBoot(ArtifactSource source) implements SymbolInput {
        public AndroidBoot {
            ModelSupport.require(source, "source");
        }
    }

    record Arm64Image(ArtifactSource source) implements SymbolInput {
        public Arm64Image {
            ModelSupport.require(source, "source");
        }
    }

    record Vmlinux(ArtifactSource source) implements SymbolInput {
        public Vmlinux {
            ModelSupport.require(source, "source");
        }
    }
}
