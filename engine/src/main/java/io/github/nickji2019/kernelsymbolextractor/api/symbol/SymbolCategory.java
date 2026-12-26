/*
 * Classifies kernel symbols by their broad semantic category.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

/** Category proven by the source format; UNKNOWN is never inferred as a match. */
public enum SymbolCategory {
    /** The symbol denotes a function. */
    FUNCTION,
    /** The symbol denotes data. */
    DATA,
    /** The symbol denotes an absolute address. */
    ABSOLUTE,
    /** The symbol denotes per-CPU data. */
    PERCPU,
    /** The symbol has another known category. */
    OTHER,
    /** The symbol category could not be determined. */
    UNKNOWN
}
