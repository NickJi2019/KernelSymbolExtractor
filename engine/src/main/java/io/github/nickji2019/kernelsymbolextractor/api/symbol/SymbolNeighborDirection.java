/*
 * Specifies which neighboring symbol to select relative to a target address.
 */

package io.github.nickji2019.kernelsymbolextractor.api.symbol;

/** Strict unsigned address relation to a target. */
public enum SymbolNeighborDirection {
    /** Select the nearest symbol located before the reference address. */
    BEFORE,
    /** Select the nearest symbol located after the reference address. */
    AFTER
}
