package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Caller-declared root artifact for one blocking analysis call.
 */
public sealed interface KernelInput permits KernelInput.AndroidBoot, KernelInput.Arm64Image,
        KernelInput.Vmlinux, KernelInput.RawBtf, KernelInput.SysfsBtf,
        KernelInput.SystemMap, KernelInput.KallsymsText, KernelInput.ProcKallsyms,
        KernelInput.RawFdt, KernelInput.VendorBoot, KernelInput.Dtbo, KernelInput.ElfWithDeviceTrees {
    static KernelInput androidBoot(ArtifactSource source, BtfTarget target, UInt64 textImageOffset) {
        return new AndroidBoot(source, target, textImageOffset);
    }

    static KernelInput arm64Image(ArtifactSource source, BtfTarget target) {
        return new Arm64Image(source, target);
    }

    static KernelInput vmlinux(ArtifactSource source, BtfTarget target) {
        return new Vmlinux(source, target);
    }

    static KernelInput rawBtf(ArtifactSource source, BtfTarget target) {
        return new RawBtf(source, target);
    }

    static KernelInput sysfsBtf(ArtifactSource source, BtfTarget target) {
        return new SysfsBtf(source, target);
    }

    static KernelInput systemMap(ArtifactSource source) {
        return new SystemMap(source);
    }

    static KernelInput kallsymsText(ArtifactSource source, AddressSpace space) {
        return new KallsymsText(source, space);
    }

    static KernelInput procKallsyms(ArtifactSource source) {
        return new ProcKallsyms(source);
    }

    static KernelInput rawFdt(ArtifactSource source) {
        return new RawFdt(source);
    }

    static KernelInput vendorBoot(ArtifactSource source) {
        return new VendorBoot(source);
    }

    static KernelInput dtbo(ArtifactSource source) {
        return new Dtbo(source);
    }

    static KernelInput elfWithDeviceTrees(ArtifactSource source) {
        return new ElfWithDeviceTrees(source);
    }

    ArtifactSource source();

    record AndroidBoot(ArtifactSource source, BtfTarget target, UInt64 textImageOffset)
            implements KernelInput {
        public AndroidBoot {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
            ModelSupport.require(textImageOffset, "textImageOffset");
        }
    }

    record Arm64Image(ArtifactSource source, BtfTarget target) implements KernelInput {
        public Arm64Image {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    record Vmlinux(ArtifactSource source, BtfTarget target) implements KernelInput {
        public Vmlinux {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    record RawBtf(ArtifactSource source, BtfTarget target) implements KernelInput {
        public RawBtf {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    record SysfsBtf(ArtifactSource source, BtfTarget target) implements KernelInput {
        public SysfsBtf {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    record SystemMap(ArtifactSource source) implements KernelInput {
        public SystemMap {
            ModelSupport.require(source, "source");
        }
    }

    record KallsymsText(ArtifactSource source, AddressSpace space) implements KernelInput {
        public KallsymsText {
            ModelSupport.require(source, "source");
            ModelSupport.require(space, "space");
            if (space != AddressSpace.STATIC_VIRTUAL && space != AddressSpace.RUNTIME_VIRTUAL)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "space");
        }
    }

    record ProcKallsyms(ArtifactSource source) implements KernelInput {
        public ProcKallsyms {
            ModelSupport.require(source, "source");
        }
    }

    record RawFdt(ArtifactSource source) implements KernelInput {
        public RawFdt {
            ModelSupport.require(source, "source");
        }
    }

    record VendorBoot(ArtifactSource source) implements KernelInput {
        public VendorBoot {
            ModelSupport.require(source, "source");
        }
    }

    record Dtbo(ArtifactSource source) implements KernelInput {
        public Dtbo {
            ModelSupport.require(source, "source");
        }
    }

    record ElfWithDeviceTrees(ArtifactSource source) implements KernelInput {
        public ElfWithDeviceTrees {
            ModelSupport.require(source, "source");
        }
    }
}
