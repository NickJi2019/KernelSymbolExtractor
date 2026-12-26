/*
 * Defines broad provenance families for evidence methods.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Identifies the evidence family used to qualify candidate provenance. */
public enum EvidenceFamily {
    /** The evidence comes from type information such as BTF. */
    TYPE_INFO,
    /** The evidence comes from a symbol table or symbol listing. */
    SYMBOL_TABLE,
    /** The evidence comes from a runtime observation. */
    RUNTIME_OBSERVATION,
    /** The evidence comes from metadata describing a kernel image. */
    IMAGE_METADATA,
    /** The evidence comes from bytes or structures within a kernel image. */
    IMAGE_DATA,
    /** The evidence was derived from other recorded evidence. */
    DERIVED,
    /** The evidence was produced by analysis of machine code. */
    CODE_ANALYSIS
}
