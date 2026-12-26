package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;

/**
 * Test-only access to the package-private old provider during the A3a compatibility pass.
 */
public final class LegacyBtfTestAccess {
    private LegacyBtfTestAccess() {
    }

    public static KernelStreamingProvider<BtfInput> provider() {
        return KernelExtractors.legacyBtf();
    }
}
