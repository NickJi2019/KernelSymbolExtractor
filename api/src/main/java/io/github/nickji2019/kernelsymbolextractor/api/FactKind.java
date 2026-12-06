package io.github.nickji2019.kernelsymbolextractor.api;

/** Stable semantic category of a typed fact query. */
public enum FactKind {
    MEMBER_OFFSET,
    TYPE_SIZE,
    STRUCT_LAYOUT,
    ENUM_VALUE,
    SYMBOL_LOOKUP,
    SYMBOL_NEIGHBOR,
    INITIALIZED_OBJECT
}
