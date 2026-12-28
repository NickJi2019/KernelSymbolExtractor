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
            KernelSource source, BtfTarget target, UInt64 textImageOffset) {
        return new AndroidBoot(source, target, textImageOffset);
    }

    /**
     * Creates an ARM64 image input for the specified BTF target.
     *
     * @param source artifact source containing the ARM64 image
     * @param target BTF target description
     * @return kernel input describing an ARM64 image
     */
    static KernelInput arm64Image(KernelSource source, BtfTarget target) {
        return new Arm64Image(source, target);
    }

    /**
     * Creates a vmlinux input for the specified BTF target.
     *
     * @param source artifact source containing the vmlinux ELF image
     * @param target BTF target description
     * @return kernel input describing a vmlinux ELF image
     */
    static KernelInput vmlinux(KernelSource source, BtfTarget target) {
        return new Vmlinux(source, target);
    }

    /**
     * Creates an input containing a raw BTF artifact for the specified target.
     *
     * @param source artifact source containing the raw BTF data
     * @param target BTF target description
     * @return kernel input describing a raw BTF artifact
     */
    static KernelInput rawBtf(KernelSource source, BtfTarget target) {
        return new RawBtf(source, target);
    }

    /**
     * Creates an input containing sysfs BTF data for the specified target.
     *
     * @param source artifact source containing the sysfs BTF data
     * @param target BTF target description
     * @return kernel input describing a sysfs BTF artifact
     */
    static KernelInput sysfsBtf(KernelSource source, BtfTarget target) {
        return new SysfsBtf(source, target);
    }

    /**
     * Creates a system map input.
     *
     * @param source artifact source containing the System.map data
     * @return kernel input describing a System.map artifact
     */
    static KernelInput systemMap(KernelSource source) {
        return new SystemMap(source);
    }

    /**
     * Creates kallsyms text input with the address space declared by its source.
     *
     * @param source artifact source containing the kallsyms text
     * @param space address space declared for the kallsyms text
     * @return kernel input describing kallsyms text in the declared address space
     */
    static KernelInput kallsymsText(KernelSource source, AddressSpace space) {
        return new KallsymsText(source, space);
    }

    /**
     * Creates proc-kallsyms input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing proc kallsyms text
     */
    static KernelInput procKallsyms(KernelSource source) {
        return new ProcKallsyms(source);
    }

    /**
     * Creates raw flattened device-tree input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a raw FDT artifact
     */
    static KernelInput rawFdt(KernelSource source) {
        return new RawFdt(source);
    }

    /**
     * Creates vendor boot image input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a vendor boot artifact
     */
    static KernelInput vendorBoot(KernelSource source) {
        return new VendorBoot(source);
    }

    /**
     * Creates a DTBO image input.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing a DTBO artifact
     */
    static KernelInput dtbo(KernelSource source) {
        return new Dtbo(source);
    }

    /**
     * Creates an ELF input from which device trees can be extracted.
     *
     * @param source source of stable bytes for this input
     * @return kernel input describing an ELF with device trees
     */
    static KernelInput elfWithDeviceTrees(KernelSource source) {
        return new ElfWithDeviceTrees(source);
    }

    /**
     * Returns the artifact source supplied by this kernel input.
     *
     * @return source artifact
     */
    KernelSource source();

    /**
     * Describes an Android boot image and the offset of its kernel text within the image.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     * @param textImageOffset byte offset of the text base within the decoded image
     */
    record AndroidBoot(KernelSource source, BtfTarget target, UInt64 textImageOffset)
            implements KernelInput {
        /** Validates and stores the boot source, BTF target and text-image offset. */
        public AndroidBoot {
            ModelSupport.requireSourceKind(source, SourceKind.ANDROID_BOOT);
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
    record Arm64Image(KernelSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the image source and BTF target. */
        public Arm64Image {
            ModelSupport.requireSourceKind(source, SourceKind.ARM64_IMAGE);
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
    record Vmlinux(KernelSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the vmlinux source and BTF target. */
        public Vmlinux {
            ModelSupport.requireSourceKind(source, SourceKind.ELF_VMLINUX);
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
    record RawBtf(KernelSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the raw BTF source and target. */
        public RawBtf {
            ModelSupport.requireSourceKind(source, SourceKind.RAW_BTF);
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
            if (!source.btfTarget().orElseThrow().equals(target))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "target");
        }
    }

    /**
     * Describes BTF data exposed through sysfs and its target kernel ABI.
     *
     * @param source source of stable bytes for this input
     * @param target BTF target description
     */
    record SysfsBtf(KernelSource source, BtfTarget target) implements KernelInput {
        /** Validates and stores the sysfs BTF source and target. */
        public SysfsBtf {
            ModelSupport.requireSourceKind(source, SourceKind.SYSFS_BTF_VMLINUX);
            ModelSupport.require(source, "source");
            ModelSupport.require(target, "target");
            if (!source.btfTarget().orElseThrow().equals(target))
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "target");
        }
    }

    /**
     * Describes a system map artifact.
     *
     * @param source source of stable bytes for this input
     */
    record SystemMap(KernelSource source) implements KernelInput {
        /** Requires and stores the system map source. */
        public SystemMap {
            ModelSupport.requireSourceKind(source, SourceKind.SYSTEM_MAP);
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes kallsyms text and its declared address space.
     *
     * @param source source of stable bytes for this input
     * @param space address space of the target
     */
    record KallsymsText(KernelSource source, AddressSpace space) implements KernelInput {
        /** Validates and stores the text source and address space. */
        public KallsymsText {
            ModelSupport.requireSourceKind(source, SourceKind.KALLSYMS_TEXT);
            ModelSupport.require(source, "source");
            ModelSupport.require(space, "space");
            if (space != AddressSpace.STATIC_VIRTUAL && space != AddressSpace.RUNTIME_VIRTUAL)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "space");
            if (source.addressSpace().orElseThrow() != space)
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "space");
        }
    }

    /**
     * Describes the proc kallsyms text source.
     *
     * @param source source of stable bytes for this input
     */
    record ProcKallsyms(KernelSource source) implements KernelInput {
        /** Requires and stores the proc kallsyms source. */
        public ProcKallsyms {
            ModelSupport.requireSourceKind(source, SourceKind.PROC_KALLSYMS);
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes a raw flattened device-tree artifact.
     *
     * @param source source of stable bytes for this input
     */
    record RawFdt(KernelSource source) implements KernelInput {
        /** Requires and stores the raw FDT source. */
        public RawFdt {
            ModelSupport.requireSourceKind(source, SourceKind.RAW_FDT);
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an Android vendor boot artifact.
     *
     * @param source source of stable bytes for this input
     */
    record VendorBoot(KernelSource source) implements KernelInput {
        /** Requires and stores the vendor boot source. */
        public VendorBoot {
            ModelSupport.requireSourceKind(source, SourceKind.VENDOR_BOOT);
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an Android DTBO artifact.
     *
     * @param source source of stable bytes for this input
     */
    record Dtbo(KernelSource source) implements KernelInput {
        /** Requires and stores the DTBO source. */
        public Dtbo {
            ModelSupport.requireSourceKind(source, SourceKind.DTBO);
            ModelSupport.require(source, "source");
        }
    }

    /**
     * Describes an ELF artifact that may contain device-tree data.
     *
     * @param source source of stable bytes for this input
     */
    record ElfWithDeviceTrees(KernelSource source) implements KernelInput {
        /** Requires and stores the ELF source. */
        public ElfWithDeviceTrees {
            ModelSupport.requireSourceKind(source, SourceKind.ELF_DEVICE_TREES);
            ModelSupport.require(source, "source");
        }
    }
}
