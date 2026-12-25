package io.github.nickji2019.kernelsymbolextractor.api.resource;



/** Format recognized from source bytes, independent of any caller label. */
public enum DetectedFormat {
    UNKNOWN, ANDROID_BOOT, ARM64_IMAGE, RAW_BTF, ELF, GZIP, LZ4_LEGACY,
    SYMBOL_TEXT, FDT, VENDOR_BOOT, DTBO,
    ELF_SYMBOL_TABLE, ELF_CODE_REGION, ELF_DATA_REGION, IOMEM_TEXT
}
