/*
 * Defines stable semantic categories for typed fact queries.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Stable semantic category of a typed fact query. */
public enum FactKind {
    /** A structure member's offset within its containing type. */
    MEMBER_OFFSET,
    /** The byte size of a type. */
    TYPE_SIZE,
    /** The complete member layout of a structure type. */
    STRUCT_LAYOUT,
    /** The numeric value of an enumerator. */
    ENUM_VALUE,
    /** A named kernel symbol and its address metadata. */
    SYMBOL_LOOKUP,
    /** A symbol located immediately before or after a reference address. */
    SYMBOL_NEIGHBOR,
    /** The location and size of an initialized object in an image. */
    INITIALIZED_OBJECT,
    /** The path and location of a selected device-tree node. */
    DEVICE_TREE_NODE,
    /** The value and location of a device-tree property. */
    DEVICE_TREE_PROPERTY,
    /** A device-tree node's compatible string data. */
    DEVICE_TREE_COMPATIBLE,
    /** A device-tree-described physical memory range. */
    DEVICE_TREE_MEMORY,
    /** A device-tree-described reserved memory range. */
    DEVICE_TREE_RESERVED_MEMORY,
    /** A physical memory region identified from kernel data. */
    PHYSICAL_REGION,
    /** The physical load address of the kernel image. */
    KERNEL_PHYSICAL_LOAD,
    /** The kernel's physical offset relative to its image base. */
    KERNEL_PHYSICAL_OFFSET,
    /** A boolean predicate evaluated from kernel code. */
    CODE_PREDICATE
}
