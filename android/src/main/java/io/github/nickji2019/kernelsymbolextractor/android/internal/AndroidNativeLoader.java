package io.github.nickji2019.kernelsymbolextractor.android.internal;

/** Loads the decoder DSO through Android's library search path on first use. */
final class AndroidNativeLoader {
    private enum State { UNTRIED, LOADED, UNAVAILABLE }
    private static State state = State.UNTRIED;

    private AndroidNativeLoader() {}

    static synchronized boolean load() {
        if (state == State.UNTRIED) {
            try {
                System.loadLibrary("kernel_symbol_extractor_decoder");
                state = State.LOADED;
            } catch (LinkageError | SecurityException failure) {
                state = State.UNAVAILABLE;
            }
        }
        return state == State.LOADED;
    }
}
