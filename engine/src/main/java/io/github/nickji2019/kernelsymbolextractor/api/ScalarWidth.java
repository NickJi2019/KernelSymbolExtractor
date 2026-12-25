package io.github.nickji2019.kernelsymbolextractor.api;



/** Width of the direct scalar read proved by a structural code rule. */
public enum ScalarWidth {
    U8(1), U16(2), U32(4), U64(8);
    private final int byteCount;
    ScalarWidth(int byteCount) { this.byteCount = byteCount; }
    public int byteCount() { return byteCount; }
}
