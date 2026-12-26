/*
 * Defines the reference point used to interpret a relative offset.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the base from which a relative offset is measured. */
public enum OffsetBase {
    /** The offset is measured from the start of a structure member. */
    STRUCT_MEMBER,
    /** The value represents a type's size rather than a member offset. */
    TYPE_SIZE,
    /** The offset is measured from the instruction program counter. */
    INSTRUCTION_PC,
    /** The offset is measured from the kernel image base. */
    IMAGE_BASE
}
