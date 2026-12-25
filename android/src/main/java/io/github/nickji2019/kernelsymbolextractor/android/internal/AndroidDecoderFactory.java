package io.github.nickji2019.kernelsymbolextractor.android.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.CapstoneAarch64Decoder;

/** Private-package bridge from the public facade to its native adapter. */
public final class AndroidDecoderFactory implements Aarch64Decoder.Factory {
    @Override public Aarch64Decoder.OpenResult open() {
        if (!AndroidNativeLoader.load()) {
            return new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE);
        }
        return CapstoneAarch64Decoder.open();
    }
}
