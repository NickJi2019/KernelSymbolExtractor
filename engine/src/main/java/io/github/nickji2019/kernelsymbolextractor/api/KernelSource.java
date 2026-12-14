package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.Optional;

/** Caller-selected source route and its source-specific declarations. */
public final class KernelSource {
    private final SourceKind kind;
    private final ArtifactSource source;
    private final BtfTarget btfTarget;
    private final AddressSpace addressSpace;

    private KernelSource(SourceKind kind, ArtifactSource source, BtfTarget btfTarget,
            AddressSpace addressSpace) {
        this.kind = ModelSupport.require(kind, "kind");
        this.source = ModelSupport.require(source, "source");
        this.btfTarget = btfTarget;
        this.addressSpace = addressSpace;
    }
    /** @return the explicitly selected source family */
    public SourceKind kind() { return kind; }
    /** @return the caller-provided stable source */
    public ArtifactSource source() { return source; }
    /** @return a BTF target only for standalone BTF sources */
    public Optional<BtfTarget> btfTarget() { return Optional.ofNullable(btfTarget); }
    /** @return the declared coordinates for symbol text sources */
    public Optional<AddressSpace> addressSpace() { return Optional.ofNullable(addressSpace); }

    /**
     * Selects an Android boot v3/v4 source.
     * @param source stable source bytes
     */
    public static KernelSource androidBoot(ArtifactSource source) {
        return new KernelSource(SourceKind.ANDROID_BOOT, source, null, null);
    }
    /**
     * Selects a raw ARM64 Linux Image source.
     * @param source stable source bytes
     */
    public static KernelSource arm64Image(ArtifactSource source) {
        return new KernelSource(SourceKind.ARM64_IMAGE, source, null, null);
    }
    /**
     * Selects standalone raw BTF and declares its target byte order.
     * @param source stable BTF source bytes
     * @param target caller-declared target
     */
    public static KernelSource rawBtf(ArtifactSource source, BtfTarget target) {
        return new KernelSource(SourceKind.RAW_BTF, source, ModelSupport.require(target, "target"), null);
    }
    /**
     * Selects a caller-snapshotted sysfs vmlinux BTF table.
     * @param source stable snapshot bytes
     * @param target caller-declared target
     */
    public static KernelSource sysfsBtf(ArtifactSource source, BtfTarget target) {
        return new KernelSource(SourceKind.SYSFS_BTF_VMLINUX, source,
                ModelSupport.require(target, "target"), null);
    }
    /**
     * Selects System.map text with static virtual addresses.
     * @param source stable text bytes
     */
    public static KernelSource systemMap(ArtifactSource source) {
        return new KernelSource(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL);
    }
    /**
     * Selects saved kallsyms text and declares its address coordinates.
     * @param source stable text bytes
     * @param addressSpace STATIC_VIRTUAL or RUNTIME_VIRTUAL
     */
    public static KernelSource kallsymsText(ArtifactSource source, AddressSpace addressSpace) {
        ModelSupport.require(addressSpace, "addressSpace");
        if (addressSpace != AddressSpace.STATIC_VIRTUAL && addressSpace != AddressSpace.RUNTIME_VIRTUAL)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "addressSpace");
        return new KernelSource(SourceKind.KALLSYMS_TEXT, source, null, addressSpace);
    }
    /**
     * Selects a caller-snapshotted proc kallsyms source with runtime virtual addresses.
     * @param source stable snapshot bytes
     */
    public static KernelSource procKallsyms(ArtifactSource source) {
        return new KernelSource(SourceKind.PROC_KALLSYMS, source, null, AddressSpace.RUNTIME_VIRTUAL);
    }

    /** Selects an ELF64 AArch64 vmlinux container. */
    public static KernelSource elfVmlinux(ArtifactSource source) {
        return new KernelSource(SourceKind.ELF_VMLINUX, source, null, null);
    }

    /** Selects a raw flattened device tree beginning at root offset zero. */
    public static KernelSource rawFdt(ArtifactSource source) {
        return new KernelSource(SourceKind.RAW_FDT, source, null, null);
    }

    /** Selects an Android vendor_boot v3/v4 container. */
    public static KernelSource vendorBoot(ArtifactSource source) {
        return new KernelSource(SourceKind.VENDOR_BOOT, source, null, null);
    }

    /** Selects an Android DT table version 0 container. */
    public static KernelSource dtbo(ArtifactSource source) {
        return new KernelSource(SourceKind.DTBO, source, null, null);
    }

    /** Selects an ELF container whose file-backed PT_LOAD ranges may contain FDTs. */
    public static KernelSource elfWithDeviceTrees(ArtifactSource source) {
        return new KernelSource(SourceKind.ELF_DEVICE_TREES, source, null, null);
    }
}
