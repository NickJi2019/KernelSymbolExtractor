package io.github.nickji2019.kernelsymbolextractor.api;

/** Width of an unsigned bit-vector pattern; signed extension is an explicit operation. */
public enum ScalarWidth {
    U32(4), U64(8);
    private final int byteCount;
    ScalarWidth(int byteCount) { this.byteCount = byteCount; }
    public int byteCount() { return byteCount; }
}
