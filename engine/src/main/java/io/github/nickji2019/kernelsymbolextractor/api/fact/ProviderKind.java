/*
 * Identifies a fact provider such as BTF, kallsyms, or derived evaluation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Identifies one built-in fact provider. */
public enum ProviderKind {
    /** The BTF provider supplies type and enumerator facts. */
    BTF,
    /** The symbol provider supplies kernel symbol facts. */
    SYMBOL,
    /** The static-data provider supplies facts from fixed kernel data regions. */
    STATIC_DATA,
    /** The device-tree provider supplies facts from tree nodes and properties. */
    DEVICE_TREE,
    /** The physical-layout provider supplies physical memory layout facts. */
    PHYSICAL_LAYOUT,
    /** The AArch64 disassembly provider evaluates code rules. */
    ARM64_DISASSEMBLY
}
