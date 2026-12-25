package io.github.nickji2019.kernelsymbolextractor.android.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class CapstoneNativeUnavailableTest {
    @Test public void hostWithoutAndroidDsoReturnsTypedFailure() {
        Aarch64Decoder.OpenResult result = new AndroidDecoderFactory().open();
        assertTrue(result instanceof Aarch64Decoder.OpenResult.Failed);
        assertEquals(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE,
                ((Aarch64Decoder.OpenResult.Failed) result).failure());
    }
}
