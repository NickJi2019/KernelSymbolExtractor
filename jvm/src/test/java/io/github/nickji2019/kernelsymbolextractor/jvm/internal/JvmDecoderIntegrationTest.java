package io.github.nickji2019.kernelsymbolextractor.jvm.internal;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class JvmDecoderIntegrationTest {
    @Test void unsupportedPlatformsAreRejectedBeforeResourceLookup() {
        assertNull(JvmNativeLoader.resourceFor("Linux", "aarch64"));
        assertNull(JvmNativeLoader.resourceFor("Mac OS X", "x86_64"));
        assertNull(JvmNativeLoader.resourceFor("Windows 11", "arm64"));
        assertTrue(JvmNativeLoader.resourceFor("Mac OS X", "aarch64")
                .endsWith("/META-INF/native/macos-aarch64/libkernel_symbol_extractor_decoder.dylib"));
        assertTrue(JvmNativeLoader.resourceFor("macOS", "arm64")
                .endsWith("/META-INF/native/macos-aarch64/libkernel_symbol_extractor_decoder.dylib"));
    }

    @Test void missingAndInvalidResourcesReturnTypedUnavailable() {
        assertEquals(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE,
                JvmNativeLoader.loadResourceForTest("/META-INF/native/missing.dylib"));
        assertEquals(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE,
                JvmNativeLoader.loadResourceForTest("/native/not-a-library.dylib"));
    }

    @Test void packagedNativeLibraryOpensDecodesAndCloses() {
        Aarch64Decoder.OpenResult opened = new JvmDecoderFactory().open();
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class, opened).decoder();
        try {
            Aarch64Decoder.Step decoded = decoder.decodeOne(0xd65f03c0, 0x1000L); // ret
            Aarch64Decoder.Step.Decoded instruction = assertInstanceOf(Aarch64Decoder.Step.Decoded.class, decoded);
            assertEquals(Aarch64Decoder.Mnemonic.RET, instruction.instruction().mnemonic());
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }


}
