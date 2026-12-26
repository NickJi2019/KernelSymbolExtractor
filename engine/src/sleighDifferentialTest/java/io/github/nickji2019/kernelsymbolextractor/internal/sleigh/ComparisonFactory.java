package io.github.nickji2019.kernelsymbolextractor.internal.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;

/** Sole service in the differential-test JVM; each test explicitly sets one backend. */
public final class ComparisonFactory implements Aarch64Decoder.Factory {
    static Aarch64Decoder.Factory selected = new SleighDecoderFactory();
    @Override public Aarch64Decoder.OpenResult open() { return selected.open(); }
}
