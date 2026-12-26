/*
 * Defines byte orders supported when interpreting kernel artifacts.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Identifies the byte order used by an artifact or value encoding. */
public enum Endianness {
    /** The artifact uses little-endian byte order. */
    LITTLE,
    /** The artifact uses big-endian byte order. */
    BIG
}
