/*
 * Verifies the Android-shrunk production backend through an instrumentation test.
 */

package io.github.nickji2019.kernelsymbolextractor.sample.android;

import org.junit.Test;

/** Runs Android instrumentation checks against the consumer sample's production code backend. */
public final class CodeBackendInstrumentedTest {
    /** Checks repeated extraction of three fields through the shrunk production backend. */
    @Test
    public void shrunkProductionBackendExtractsThreeFieldsRepeatedly() {
        CodeBackendSmoke.verify();
        CodeBackendSmoke.verify();
    }
}
