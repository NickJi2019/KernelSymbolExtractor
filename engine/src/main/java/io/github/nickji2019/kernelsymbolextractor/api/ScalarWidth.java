/*
 * Defines scalar byte widths supported by fact and code-expression values.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

/** Width of an unsigned bit-vector pattern; signed extension is an explicit operation. */
public enum ScalarWidth {
    /** A 32-bit unsigned scalar width occupying four bytes. */
    U32(4),
    /** A 64-bit unsigned scalar width occupying eight bytes. */
    U64(8);
    private final int byteCount;

    /** Stores the byte count for this scalar width. */
    ScalarWidth(int byteCount) {
        this.byteCount = byteCount;
    }

    /**
     * Returns the scalar width in bytes.
     *
     * @return scalar width in bytes
     */
    public int byteCount() {
        return byteCount;
    }
}
