/*
 * Names the detected format of a source or converted artifact.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

/** Format recognized from source bytes, independent of any caller label. */
public enum DetectedFormat {
    /** The artifact format could not be identified. */
    UNKNOWN,
    /** The artifact is an Android boot image. */
    ANDROID_BOOT,
    /** The artifact is an ARM64 kernel image. */
    ARM64_IMAGE,
    /** The artifact contains raw BTF data. */
    RAW_BTF,
    /** The artifact is an ELF file. */
    ELF,
    /** The artifact is gzip-compressed data. */
    GZIP,
    /** The artifact uses the legacy LZ4 frame format. */
    LZ4_LEGACY,
    /** The artifact is text containing symbol records. */
    SYMBOL_TEXT,
    /** The artifact is a flattened device tree. */
    FDT,
    /** The artifact is an Android vendor boot image. */
    VENDOR_BOOT,
    /** The artifact is a device-tree overlay container. */
    DTBO,
    /** The artifact is an ELF symbol table. */
    ELF_SYMBOL_TABLE,
    /** The artifact is an ELF data region. */
    ELF_DATA_REGION,
    /** The artifact is textual I/O memory mapping data. */
    IOMEM_TEXT
}
