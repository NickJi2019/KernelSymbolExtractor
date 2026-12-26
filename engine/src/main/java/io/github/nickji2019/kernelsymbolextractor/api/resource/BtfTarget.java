/*
 * Identifies the target kernel ABI used when interpreting BTF data.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

/** A caller declaration for attributes not encoded in a standalone BTF table. */
public enum BtfTarget {
    /** BTF is expected to target little-endian AArch64. */
    AARCH64_LE,
    /** BTF is expected to target big-endian AArch64. */
    AARCH64_BE
}
