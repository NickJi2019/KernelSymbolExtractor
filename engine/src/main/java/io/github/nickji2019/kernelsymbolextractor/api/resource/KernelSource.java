/*
 * Binds a source artifact to its kind and optional BTF or address-space metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;

/**
 * Caller-selected source route and the declarations that interpretation requires. Choosing a route
 * selects a parser; it does not assert that the bytes are valid or that they describe a supported
 * kernel. Symbol text routes require the caller to declare address space, while standalone BTF
 * routes require the caller to declare target byte order and ABI details.
 */
public final class KernelSource {
    private final SourceKind kind;
    private final ArtifactSource source;
    private final BtfTarget btfTarget;
    private final AddressSpace addressSpace;

    /** Creates a source descriptor with validated metadata for the source kind. */
    private KernelSource(
            SourceKind kind,
            ArtifactSource source,
            BtfTarget btfTarget,
            AddressSpace addressSpace) {
        this.kind = ModelSupport.require(kind, "kind");
        this.source = ModelSupport.require(source, "source");
        this.btfTarget = btfTarget;
        this.addressSpace = addressSpace;
    }

    /**
     * Selects an Android boot v3/v4 container source.
     *
     * @param source source bytes to inspect
     * @return a route that classifies the bytes as an Android boot container
     */
    public static KernelSource androidBoot(ArtifactSource source) {
        return new KernelSource(SourceKind.ANDROID_BOOT, source, null, null);
    }

    /**
     * Selects a raw ARM64 Linux Image source.
     *
     * @param source source bytes to inspect
     * @return a route that classifies the bytes as an ARM64 Image
     */
    public static KernelSource arm64Image(ArtifactSource source) {
        return new KernelSource(SourceKind.ARM64_IMAGE, source, null, null);
    }

    /**
     * Selects standalone raw BTF with caller-declared target details.
     *
     * @param source BTF bytes to inspect
     * @param target caller-declared target ABI and byte order
     * @return a route for standalone BTF
     */
    public static KernelSource rawBtf(ArtifactSource source, BtfTarget target) {
        return new KernelSource(
                SourceKind.RAW_BTF, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Selects a caller-snapshotted sysfs vmlinux BTF table.
     *
     * @param source snapshot bytes to inspect
     * @param target caller-declared target ABI and byte order
     * @return a route for a sysfs vmlinux BTF table
     */
    public static KernelSource sysfsBtf(ArtifactSource source, BtfTarget target) {
        return new KernelSource(
                SourceKind.SYSFS_BTF_VMLINUX, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Selects System.map text with static virtual addresses.
     *
     * @param source text bytes to inspect
     * @return a route whose symbols use static virtual addresses
     */
    public static KernelSource systemMap(ArtifactSource source) {
        return new KernelSource(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL);
    }

    /**
     * Selects saved kallsyms text and declares its address coordinates.
     *
     * @param source text bytes to inspect
     * @param addressSpace must be {@link AddressSpace#STATIC_VIRTUAL} or {@link
     *     AddressSpace#RUNTIME_VIRTUAL}; this declaration does not translate addresses
     * @return a route for kallsyms text in the declared address space
     * @throws ModelConstructionException if the address space is null or not virtual
     */
    public static KernelSource kallsymsText(ArtifactSource source, AddressSpace addressSpace) {
        ModelSupport.require(addressSpace, "addressSpace");
        if (addressSpace != AddressSpace.STATIC_VIRTUAL
                && addressSpace != AddressSpace.RUNTIME_VIRTUAL)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "addressSpace");
        return new KernelSource(SourceKind.KALLSYMS_TEXT, source, null, addressSpace);
    }

    /**
     * Selects a caller-snapshotted proc kallsyms source with runtime virtual addresses.
     *
     * @param source snapshot bytes to inspect
     * @return a route whose symbols use runtime virtual addresses
     */
    public static KernelSource procKallsyms(ArtifactSource source) {
        return new KernelSource(
                SourceKind.PROC_KALLSYMS, source, null, AddressSpace.RUNTIME_VIRTUAL);
    }

    /**
     * Selects an ELF64 AArch64 vmlinux container.
     *
     * @param source ELF bytes to inspect
     * @return a route for an ELF vmlinux container
     */
    public static KernelSource elfVmlinux(ArtifactSource source) {
        return new KernelSource(SourceKind.ELF_VMLINUX, source, null, null);
    }

    /**
     * Selects a raw flattened device tree beginning at root offset zero.
     *
     * @param source FDT bytes to inspect
     * @return a route for a raw FDT blob
     */
    public static KernelSource rawFdt(ArtifactSource source) {
        return new KernelSource(SourceKind.RAW_FDT, source, null, null);
    }

    /**
     * Selects an Android vendor_boot v3/v4 container.
     *
     * @param source container bytes to inspect
     * @return a route for a vendor_boot container
     */
    public static KernelSource vendorBoot(ArtifactSource source) {
        return new KernelSource(SourceKind.VENDOR_BOOT, source, null, null);
    }

    /**
     * Selects an Android DT table version 0 container.
     *
     * @param source container bytes to inspect
     * @return a route for a DT table
     */
    public static KernelSource dtbo(ArtifactSource source) {
        return new KernelSource(SourceKind.DTBO, source, null, null);
    }

    /**
     * Selects an ELF container whose file-backed PT_LOAD ranges may contain FDTs.
     *
     * @param source ELF bytes to inspect
     * @return a route for searching file-backed load ranges for FDTs
     */
    public static KernelSource elfWithDeviceTrees(ArtifactSource source) {
        return new KernelSource(SourceKind.ELF_DEVICE_TREES, source, null, null);
    }

    /**
     * Selects saved {@code /proc/iomem} range text without assigning load-address semantics to its
     * labels.
     *
     * @param source range text bytes to inspect
     * @return a route for iomem range text
     */
    public static KernelSource iomem(ArtifactSource source) {
        return new KernelSource(SourceKind.IOMEM, source, null, null);
    }

    /**
     * Identifies the input format family selected by the caller.
     *
     * @return the explicitly selected source family
     */
    public SourceKind kind() {
        return kind;
    }

    /**
     * Exposes the bytes supplied for this input.
     *
     * @return the caller-provided byte source, which must provide stable read leases
     */
    public ArtifactSource source() {
        return source;
    }

    /**
     * Identifies the target supplied for a standalone BTF table.
     *
     * @return a BTF target only for standalone BTF sources
     */
    public Optional<BtfTarget> btfTarget() {
        return Optional.ofNullable(btfTarget);
    }

    /**
     * Identifies the address space assigned to text symbols.
     *
     * @return the declared coordinates for symbol text sources
     */
    public Optional<AddressSpace> addressSpace() {
        return Optional.ofNullable(addressSpace);
    }
}
