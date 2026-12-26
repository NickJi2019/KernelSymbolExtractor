package io.github.nickji2019.kernelsymbolextractor.api.resource;


/**
 * Caller-selected source route, not a claim that sources share one kernel.
 */
public enum SourceKind {
    RAW_BTF, SYSFS_BTF_VMLINUX, ANDROID_BOOT, ARM64_IMAGE, ELF_VMLINUX,
    SYSTEM_MAP, KALLSYMS_TEXT, PROC_KALLSYMS, RAW_FDT, VENDOR_BOOT, DTBO, ELF_DEVICE_TREES, IOMEM
}
