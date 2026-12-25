package io.github.nickji2019.kernelsymbolextractor.jvm.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.CapstoneAarch64Decoder;

/** Same-version provider for the JVM native decoder packaged with this artifact. */
public final class JvmDecoderFactory implements Aarch64Decoder.Factory {
    @Override public Aarch64Decoder.OpenResult open() {
        Aarch64Decoder.Failure failure = JvmNativeLoader.load();
        if (failure != null) return new Aarch64Decoder.OpenResult.Failed(failure);
        return CapstoneAarch64Decoder.open();
    }
}
