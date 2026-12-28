/*
 * Describes supported kernel artifact inputs and their metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Caller-declared root artifact; its source must remain available for the owning analysis. */
public sealed interface KernelInput
        permits KernelInput.AndroidBoot,
                KernelInput.Arm64Image,
                KernelInput.Vmlinux,
                KernelInput.RawBtf,
                KernelInput.SysfsBtf,
                KernelInput.SystemMap,
                KernelInput.KallsymsText,
                KernelInput.ProcKallsyms,
                KernelInput.RawFdt,
                KernelInput.VendorBoot,
                KernelInput.Dtbo,
                KernelInput.ElfWithDeviceTrees {
    /**
     * Creates an Android boot input with its BTF target and text-image offset.
     *
     * @param source artifact source containing the Android boot image
     * @param target BTF target description
     * @param textImageOffset byte offset of the text image in the source
     * @return kernel input describing an Android boot image
     */
    static KernelInput androidBoot(
            ArtifactSource source, BtfTarget target, UInt64 textImageOffset) {
        return new AndroidBoot(source, target, textImageOffset);
    }

    /**
     * Creates an ARM64 image input for the specified BTF target.
     *
     * @param source artifact source containing the ARM64 image
     * @param target BTF target description
     * @return kernel input describing an ARM64 image
     */
    static KernelInput arm64Image(ArtifactSource source, BtfTarget target) {
        return new Arm64Image(source, target);
    }

    /**
     * Creates a vmlinux input for the specified BTF target.
     *
     * @param source artifact source containing the vmlinux ELF image
     * @param target BTF target description
     * @return kernel input describing a vmlinux ELF image
     */
    static KernelInput vmlinux(ArtifactSource source, BtfTarget target) {
        return new Vmlinux(source, target);
    }

    /**
     * Creates an input containing a raw BTF artifact for the specified target.
     *
     * @param source artifact source containing the raw BTF data
     * @param target BTF target description
     * @return kernel input describing a raw BTF artifact
     */
    static KernelInput rawBtf(ArtifactSource source, BtfTarget target) {
        return new RawBtf(source, target);
    }

    /**
     * Creates an input containing sysfs BTF data for the specified target.
     *
     * @param source artifact source containing the sysfs BTF data
     * @param target BTF target description
     * @return kernel input describing a sysfs BTF artifact
     */
    static KernelInput sysfsBtf(ArtifactSource source, BtfTarget target) {
        return new SysfsBtf(source, target);
    }

    /**
     * Creates a system map input.
     *
     * @param source artifact source containing the System.map data
     * @return kernel input describing a System.map artifact
     */
    static KernelInput systemMap(ArtifactSource source) {
        return new SystemMap(source);
    }

    /**
     * Creates kallsyms text input with the address space declared by its source.
     *
     * @param source artifact source containing the kallsyms text
     * @param space address space declared for the kallsyms text
     * @return kernel input describing kallsyms text in the declared address space
     */
    static KernelInput kallsymsText(ArtifactSource source, AddressSpace space) {
        return new KallsymsText(source, space);
    }

    /**
     * Creates proc-kallsyms input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing proc kallsyms text
     */
    static KernelInput procKallsyms(ArtifactSource source) {
        return new ProcKallsyms(source);
    }

    /**
     * Creates raw flattened device-tree input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a raw FDT artifact
     */
    static KernelInput rawFdt(ArtifactSource source) {
        return new RawFdt(source);
    }

    /**
     * Creates vendor boot image input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a vendor boot artifact
     */
    static KernelInput vendorBoot(ArtifactSource source) {
        return new VendorBoot(source);
    }

    /**
     * Creates a DTBO image input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a DTBO artifact
     */
    static KernelInput dtbo(ArtifactSource source) {
        return new Dtbo(source);
    }

    /**
     * Creates an ELF input from which device trees can be extracted.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing an ELF with device trees
     */
    static KernelInput elfWithDeviceTrees(ArtifactSource source) {
        return new ElfWithDeviceTrees(source);
    }

    /**
     * Returns the artifact source supplied by this kernel input.
     *
     * @return source artifact
     */
    ArtifactSource source();

    /**
     * Describes an Android boot image and the offset of its kernel text within the image.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     * @param textImageOffset byte offset of the text base within the decoded image
     */
    record AndroidBoot(ArtifactSource source, BtfTarget target, UInt64 textImageOffset)
            implements KernelInput {
        /** Validates and stores the boot source, BTF target and text-image offset. */
        public AndroidBoot {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
            ModelSupport.require(textImageOffset, "textImageOffset");
        }
    }

    /**
     * Describes an ARM64 image and its BTF target.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     */
    record Arm64Image(ArtifactSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the image source and BTF target. */
        public Arm64Image {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /**
     * Describes a vmlinux artifact and its BTF target.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     */
    record Vmlinux(ArtifactSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the vmlinux source and BTF target. */
        public Vmlinux {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /**
     * Describes a raw BTF artifact and its target kernel ABI.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     */
    record RawBtf(ArtifactSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the raw BTF source and target. */
        public RawBtf {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /**
     * Describes BTF data exposed through sysfs and its target kernel ABI.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     */
    record SysfsBtf(ArtifactSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the sysfs BTF source and target. */
        public SysfsBtf {
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
        }
    }

    /**
     * Describes a system map artifact.
     *
     * @param source source of stable bytes for this input
     */
    record SystemMap(ArtifactSource source) implements KernelInput {
        /** Requires and stores the system map source. */
        public SystemMap {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes kallsyms text and its declared address space.
     *
     * @param source source of stable bytes for this input
     * @param space address space of the target
     */
    record KallsymsText(ArtifactSource source, AddressSpace space) implements KernelInput {
        /** Validates and stores the text source and address space. */
        public KallsymsText {
            ModelSupport.require(source, "source");
            ModelSupport.require(space, "space");
            if (space != AddressSpace.STATIC_VIRTUAL && space != AddressSpace.RUNTIME_VIRTUAL)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "space");
        }
    }

    /**
     * Describes the proc kallsyms text source.
     *
     * @param source source of stable bytes for this input
     */
    record ProcKallsyms(ArtifactSource source) implements KernelInput {
        /** Requires and stores the proc kallsyms source. */
        public ProcKallsyms {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes a raw flattened device-tree artifact.
     *
     * @param source source of stable bytes for this input
     */
    record RawFdt(ArtifactSource source) implements KernelInput {
        /** Requires and stores the raw FDT source. */
        public RawFdt {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an Android vendor boot artifact.
     *
     * @param source source of stable bytes for this input
     */
    record VendorBoot(ArtifactSource source) implements KernelInput {
        /** Requires and stores the vendor boot source. */
        public VendorBoot {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an Android DTBO artifact.
     *
     * @param source source of stable bytes for this input
     */
    record Dtbo(ArtifactSource source) implements KernelInput {
        /** Requires and stores the DTBO source. */
        public Dtbo {
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an ELF artifact that may contain device-tree data.
     *
     * @param source source of stable bytes for this input
     */
    record ElfWithDeviceTrees(ArtifactSource source) implements KernelInput {
        /** Requires and stores the ELF source. */
        public ElfWithDeviceTrees {
            ModelSupport.require(source, "source");
        }
    }
}
