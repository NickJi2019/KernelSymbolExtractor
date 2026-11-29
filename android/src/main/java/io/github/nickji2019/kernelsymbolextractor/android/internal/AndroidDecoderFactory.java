package io.github.nickji2019.kernelsymbolextractor.android.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;

/** Private-package bridge from the public facade to its native adapter. */
public final class AndroidDecoderFactory implements Aarch64Decoder.Factory {
    @Override public Aarch64Decoder.OpenResult open() {
        return CapstoneAarch64Decoder.open();
    }
}
