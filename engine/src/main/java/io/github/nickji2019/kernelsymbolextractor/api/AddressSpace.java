/*
 * Defines address-space identifiers used to distinguish kernel address domains.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the address domain in which an address value is interpreted. */
public enum AddressSpace {
    /** An address resolved in the running kernel's virtual address space. */
    RUNTIME_VIRTUAL,
    /** An address in the kernel's static virtual address domain. */
    STATIC_VIRTUAL,
    /** An offset measured from the start of a loaded image. */
    IMAGE_RELATIVE,
    /** An offset measured from the start of the kernel text section. */
    TEXT_RELATIVE,
    /** A physical memory address. */
    PHYSICAL,
    /** An offset measured from the start of a named section. */
    SECTION_RELATIVE
}
