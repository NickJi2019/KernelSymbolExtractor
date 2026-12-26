/*
 * Names kinds of kernel artifacts accepted by the resource API.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

/** Caller-selected source route, not a claim that sources share one kernel. */
public enum SourceKind {
    /** The caller supplied an artifact expected to contain raw BTF. */
    RAW_BTF,
    /** The caller selected the running system's sysfs vmlinux BTF route. */
    SYSFS_BTF_VMLINUX,
    /** The caller selected an Android boot image route. */
    ANDROID_BOOT,
    /** The caller selected an ARM64 kernel image route. */
    ARM64_IMAGE,
    /** The caller selected an ELF vmlinux route. */
    ELF_VMLINUX,
    /** The caller selected a System.map symbol listing route. */
    SYSTEM_MAP,
    /** The caller selected a text kallsyms listing route. */
    KALLSYMS_TEXT,
    /** The caller selected the proc kallsyms route. */
    PROC_KALLSYMS,
    /** The caller supplied a raw flattened device-tree route. */
    RAW_FDT,
    /** The caller selected an Android vendor boot image route. */
    VENDOR_BOOT,
    /** The caller selected a DTBO overlay image route. */
    DTBO,
    /** The caller selected device trees embedded in an ELF file. */
    ELF_DEVICE_TREES,
    /** The caller selected textual I/O memory mapping data. */
    IOMEM
}
