package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

/** JNI symbols are private to this adapter and retained by the Android consumer rules. */
final class NativeBindings {
    private NativeBindings() {}
    static native long[] openNative(byte[] language);
    static native long[] liftNative(long pointer, int[] words, long pc, int maxOps);
    static native void closeNative(long pointer);
    static native int liveNative();
    static native int revisionNative();
    static native String identityNative();
}
