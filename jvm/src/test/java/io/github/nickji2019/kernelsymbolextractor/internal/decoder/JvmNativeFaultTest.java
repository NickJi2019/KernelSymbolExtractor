package io.github.nickji2019.kernelsymbolextractor.internal.decoder;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.jvm.internal.JvmDecoderFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class JvmNativeFaultTest {
    @Test void nativeOpenFaultsRetainTypedFailures() {
        Aarch64Decoder decoder = assertInstanceOf(
                Aarch64Decoder.OpenResult.Ready.class, new JvmDecoderFactory().open()).decoder();
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertEquals(Aarch64Decoder.Failure.OPEN_FAILED,
                ((Aarch64Decoder.OpenResult.Failed) CapstoneAarch64Decoder.openForTest(1)).failure());
        assertEquals(Aarch64Decoder.Failure.OPTION_FAILED,
                ((Aarch64Decoder.OpenResult.Failed) CapstoneAarch64Decoder.openForTest(2)).failure());
        assertEquals(Aarch64Decoder.Failure.ALLOCATION_FAILED,
                ((Aarch64Decoder.OpenResult.Failed) CapstoneAarch64Decoder.openForTest(3)).failure());
    }
}
