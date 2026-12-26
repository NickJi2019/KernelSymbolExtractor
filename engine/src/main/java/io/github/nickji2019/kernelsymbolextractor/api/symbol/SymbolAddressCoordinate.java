/*
 * Names coordinate systems used for symbol addresses.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

/** Coordinate in which a caller supplied symbol address is expressed. */
public enum SymbolAddressCoordinate {
    /** The symbol address is a kernel virtual address. */
    KERNEL_VIRTUAL,
    /** The symbol address is relative to the kernel text section. */
    TEXT_RELATIVE,
    /** The symbol address is an offset within the kernel image. */
    IMAGE_OFFSET
}
