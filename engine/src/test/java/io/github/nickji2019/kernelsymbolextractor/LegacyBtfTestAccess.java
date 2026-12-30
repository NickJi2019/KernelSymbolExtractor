/*
 * Provides package-local access to the legacy BTF provider for tests.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelStreamingProvider;

/** Test-only access to the package-private old provider during the A3a compatibility pass. */
public final class LegacyBtfTestAccess {
    /** Prevents construction of this test access utility. */
    private LegacyBtfTestAccess() {}

    /** Returns the legacy BTF streaming provider used by tests. */
    public static KernelStreamingProvider<BtfInput> provider() {
        return KernelExtractors.legacyBtf();
    }
}
