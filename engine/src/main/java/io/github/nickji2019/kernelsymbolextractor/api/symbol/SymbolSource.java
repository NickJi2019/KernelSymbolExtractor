/*
 * Defines a source that can answer symbol lookup requests.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

/** Provenance of a symbol address assertion. */
public enum SymbolSource {
    /** The symbol evidence comes from an embedded kallsyms table. */
    EMBEDDED_KALLSYMS,
    /** The symbol evidence comes from an assertion supplied by the caller. */
    CALLER_ASSERTION,
    /** The symbol evidence comes from a provider's analysis of an input source. */
    PROVIDER_EVIDENCE
}
