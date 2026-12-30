/*
 * Binds a source artifact to its kind and optional BTF or address-space metadata.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.internal.input.JdkSources;

/**
 * Caller-selected source route and the declarations that interpretation requires. Choosing a route
 * selects a parser; it does not assert that the bytes are valid or that they describe a supported
 * kernel. Symbol text routes require the caller to declare address space, while standalone BTF
 * routes require the caller to declare target byte order and ABI details.
 *
 * <p>ByteBuffer factories capture the remaining window without copying or changing the caller's
 * position, limit, mark or byte order. Keep its contents and all writable aliases unchanged until
 * a blocking call returns, an asynchronous task reaches its terminal state after cleanup, or a
 * prepared owner closes. Submission does not snapshot bytes; cancellation only requests a stop.
 * A read-only view does not prevent
 * writes through other aliases. Each library reader has an independent cursor.
 *
 * <p>Path factories do no I/O. Each use opens a library-owned read channel and captures its length;
 * this is not a file snapshot. Keep the file contents stable during use. The library closes its
 * channel on failure or when its prepared owner closes. It does not close caller-owned buffers or
 * mappings. Source descriptors and report provenance can retain the selected input window.
 */
public final class KernelSource {
    @Override public String toString() { return "KernelSource[kind=" + kind + "]"; }

    private final SourceKind kind;
    private final ArtifactSource source;
    private final BtfTarget btfTarget;
    private final AddressSpace addressSpace;

    /** Creates a source descriptor with validated metadata for the source kind. */
    KernelSource(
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
     * @param path source bytes to inspect
     * @return a route that classifies the bytes as an Android boot container
     */
    public static KernelSource androidBoot(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.ANDROID_BOOT, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource androidBoot(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.ANDROID_BOOT, source, null, null);
    }

    /**
     * Selects a raw ARM64 Linux Image source.
     *
     * @param path source bytes to inspect
     * @return a route that classifies the bytes as an ARM64 Image
     */
    public static KernelSource arm64Image(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.ARM64_IMAGE, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource arm64Image(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.ARM64_IMAGE, source, null, null);
    }

    /**
     * Selects standalone raw BTF with caller-declared target details.
     *
     * @param path BTF bytes to inspect
     * @param target caller-declared target ABI and byte order
     * @return a route for standalone BTF
     */
    public static KernelSource rawBtf(Path path, BtfTarget target) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(
                SourceKind.RAW_BTF, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @param target declared BTF target
     * @return selected source descriptor
     */
    public static KernelSource rawBtf(ByteBuffer bytes, BtfTarget target) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(
                SourceKind.RAW_BTF, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Selects a caller-snapshotted sysfs vmlinux BTF table.
     *
     * @param path snapshot bytes to inspect
     * @param target caller-declared target ABI and byte order
     * @return a route for a sysfs vmlinux BTF table
     */
    public static KernelSource sysfsBtf(Path path, BtfTarget target) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(
                SourceKind.SYSFS_BTF_VMLINUX, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @param target declared BTF target
     * @return selected source descriptor
     */
    public static KernelSource sysfsBtf(ByteBuffer bytes, BtfTarget target) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(
                SourceKind.SYSFS_BTF_VMLINUX, source, ModelSupport.require(target, "target"), null);
    }

    /**
     * Selects System.map text with static virtual addresses.
     *
     * @param path text bytes to inspect
     * @return a route whose symbols use static virtual addresses
     */
    public static KernelSource systemMap(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource systemMap(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.SYSTEM_MAP, source, null, AddressSpace.STATIC_VIRTUAL);
    }

    /**
     * Selects saved kallsyms text and declares its address coordinates.
     *
     * @param path text bytes to inspect
     * @param addressSpace must be {@link AddressSpace#STATIC_VIRTUAL} or {@link
     *     AddressSpace#RUNTIME_VIRTUAL}; this declaration does not translate addresses
     * @return a route for kallsyms text in the declared address space
     * @throws ModelConstructionException if the address space is null or not virtual
     */
    public static KernelSource kallsymsText(Path path, AddressSpace addressSpace) {
        ArtifactSource source = JdkSources.from(path);
        ModelSupport.require(addressSpace, "addressSpace");
        if (addressSpace != AddressSpace.STATIC_VIRTUAL
                && addressSpace != AddressSpace.RUNTIME_VIRTUAL)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "addressSpace");
        return new KernelSource(SourceKind.KALLSYMS_TEXT, source, null, addressSpace);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @param addressSpace static or runtime virtual address space of the text values
     * @return selected source descriptor
     */
    public static KernelSource kallsymsText(ByteBuffer bytes, AddressSpace addressSpace) {
        ArtifactSource source = JdkSources.from(bytes);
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
     * @param path snapshot bytes to inspect
     * @return a route whose symbols use runtime virtual addresses
     */
    public static KernelSource procKallsyms(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(
                SourceKind.PROC_KALLSYMS, source, null, AddressSpace.RUNTIME_VIRTUAL);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource procKallsyms(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(
                SourceKind.PROC_KALLSYMS, source, null, AddressSpace.RUNTIME_VIRTUAL);
    }

    /**
     * Selects an ELF64 AArch64 vmlinux container.
     *
     * @param path ELF bytes to inspect
     * @return a route for an ELF vmlinux container
     */
    public static KernelSource elfVmlinux(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.ELF_VMLINUX, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource elfVmlinux(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.ELF_VMLINUX, source, null, null);
    }

    /**
     * Selects a raw flattened device tree beginning at root offset zero.
     *
     * @param path FDT bytes to inspect
     * @return a route for a raw FDT blob
     */
    public static KernelSource rawFdt(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.RAW_FDT, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource rawFdt(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.RAW_FDT, source, null, null);
    }

    /**
     * Selects an Android vendor_boot v3/v4 container.
     *
     * @param path container bytes to inspect
     * @return a route for a vendor_boot container
     */
    public static KernelSource vendorBoot(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.VENDOR_BOOT, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource vendorBoot(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.VENDOR_BOOT, source, null, null);
    }

    /**
     * Selects an Android DT table version 0 container.
     *
     * @param path container bytes to inspect
     * @return a route for a DT table
     */
    public static KernelSource dtbo(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.DTBO, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource dtbo(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.DTBO, source, null, null);
    }

    /**
     * Selects an ELF container whose file-backed PT_LOAD ranges may contain FDTs.
     *
     * @param path ELF bytes to inspect
     * @return a route for searching file-backed load ranges for FDTs
     */
    public static KernelSource elfWithDeviceTrees(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.ELF_DEVICE_TREES, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource elfWithDeviceTrees(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
        return new KernelSource(SourceKind.ELF_DEVICE_TREES, source, null, null);
    }

    /**
     * Selects saved {@code /proc/iomem} range text without assigning load-address semantics to its
     * labels.
     *
     * @param path range text bytes to inspect
     * @return a route for iomem range text
     */
    public static KernelSource iomem(Path path) {
        ArtifactSource source = JdkSources.from(path);
        return new KernelSource(SourceKind.IOMEM, source, null, null);
    }

    /**
     * Borrows the remaining window under the class-level lifetime contract.
     *
     * @param bytes remaining input bytes
     * @return selected source descriptor
     */
    public static KernelSource iomem(ByteBuffer bytes) {
        ArtifactSource source = JdkSources.from(bytes);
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
    ArtifactSource input() {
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
