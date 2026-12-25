package io.github.nickji2019.kernelsymbolextractor.api.resource;



public enum ArtifactConversionOperation {
    BOOT_KERNEL_SLICE,
    IMAGE_BTF_SLICE,
    ELF_BTF_SECTION,
    GZIP_DECOMPRESS,
    LZ4_LEGACY_DECOMPRESS,
    VENDOR_BOOT_DTB_SLICE,
    DTBO_ENTRY_SLICE,
    ELF_PT_LOAD_FDT_SLICE,
    ELF_SECTION_SLICE
}
