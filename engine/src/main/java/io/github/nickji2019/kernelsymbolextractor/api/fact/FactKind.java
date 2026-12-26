package io.github.nickji2019.kernelsymbolextractor.api.fact;


/**
 * Stable semantic category of a typed fact query.
 */
public enum FactKind {
    MEMBER_OFFSET,
    TYPE_SIZE,
    STRUCT_LAYOUT,
    ENUM_VALUE,
    SYMBOL_LOOKUP,
    SYMBOL_NEIGHBOR,
    INITIALIZED_OBJECT,
    DEVICE_TREE_NODE,
    DEVICE_TREE_PROPERTY,
    DEVICE_TREE_COMPATIBLE,
    DEVICE_TREE_MEMORY,
    DEVICE_TREE_RESERVED_MEMORY,
    PHYSICAL_REGION,
    KERNEL_PHYSICAL_LOAD,
    KERNEL_PHYSICAL_OFFSET,
    CODE_PREDICATE
}
