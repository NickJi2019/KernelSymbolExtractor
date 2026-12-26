/*
 * Names the conversion operations that can produce an extracted artifact view.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

/** Identifies one kind of artifact conversion step. */
public enum ArtifactConversionOperation {
    /** A byte slice was selected from an Android boot kernel payload. */
    BOOT_KERNEL_SLICE,
    /** A BTF byte slice was selected from an ARM64 image. */
    IMAGE_BTF_SLICE,
    /** A BTF payload was selected from an ELF section. */
    ELF_BTF_SECTION,
    /** A gzip-compressed artifact was decompressed. */
    GZIP_DECOMPRESS,
    /** A legacy LZ4-compressed artifact was decompressed. */
    LZ4_LEGACY_DECOMPRESS,
    /** A device-tree blob was selected from a vendor boot image. */
    VENDOR_BOOT_DTB_SLICE,
    /** A device-tree overlay entry was selected from a DTBO image. */
    DTBO_ENTRY_SLICE,
    /** A flattened device tree was selected from an ELF load segment. */
    ELF_PT_LOAD_FDT_SLICE,
    /** A byte slice was selected from an ELF section. */
    ELF_SECTION_SLICE
}
