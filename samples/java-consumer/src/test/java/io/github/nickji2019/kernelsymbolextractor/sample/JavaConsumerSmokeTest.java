/*
 * Checks the staged Java consumer artifact through its public-facing smoke tests.
 */

package io.github.nickji2019.kernelsymbolextractor.sample;

import org.junit.Test;

/** Runs the same staged-artifact checks from Gradle test and from the standalone launcher. */
public final class JavaConsumerSmokeTest {
    /** Verifies that staged artifacts satisfy the Java consumer contracts. */
    @Test
    public void stagedArtifactsSatisfyConsumerContracts() {
        JavaConsumerSmoke.main(new String[0]);
    }
}
