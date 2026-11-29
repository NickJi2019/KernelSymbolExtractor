package io.github.nickji2019.kernelsymbolextractor.api;

/** Format recognized from source bytes, independent of any caller label. */
public enum DetectedFormat {
    UNKNOWN, ANDROID_BOOT, ARM64_IMAGE, RAW_BTF, ELF, GZIP, LZ4_LEGACY,
    SYMBOL_TEXT
}
