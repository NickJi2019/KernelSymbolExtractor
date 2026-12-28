package io.github.nickji2019.kernelsymbolextractor.sample.android;

import org.junit.Test;

/** Invokes the public consumer entry retained in the shrunk tested application. */
public final class AsyncExtractionInstrumentedTest {
    @Test(timeout = 15000)
    public void multiSourceProgressAndSingleSourceCancellation() throws Exception {
        CodeBackendSmoke.verifyAsync();
    }
}
