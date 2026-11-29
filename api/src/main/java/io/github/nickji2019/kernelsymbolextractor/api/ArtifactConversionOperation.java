package io.github.nickji2019.kernelsymbolextractor.api;

public enum ArtifactConversionOperation {
    BOOT_KERNEL_SLICE,
    IMAGE_BTF_SLICE,
    ELF_BTF_SECTION,
    GZIP_DECOMPRESS,
    LZ4_LEGACY_DECOMPRESS
}
