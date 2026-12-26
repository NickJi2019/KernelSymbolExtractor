package io.github.nickji2019.kernelsymbolextractor.api.fact;


/**
 * Selects exactly one built-in extraction method for a blocking call.
 */
public enum ProviderKind {
    BTF,
    SYMBOL,
    STATIC_DATA,
    DEVICE_TREE,
    PHYSICAL_LAYOUT,
    ARM64_DISASSEMBLY
}
