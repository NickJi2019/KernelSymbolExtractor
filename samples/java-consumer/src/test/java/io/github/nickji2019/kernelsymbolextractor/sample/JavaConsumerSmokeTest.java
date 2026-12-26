package io.github.nickji2019.kernelsymbolextractor.sample;

import org.junit.Test;

/**
 * Runs the same staged-artifact checks from Gradle test and from the standalone launcher.
 */
public final class JavaConsumerSmokeTest {
    @Test
    public void stagedArtifactsSatisfyConsumerContracts() {
        JavaConsumerSmoke.main(new String[0]);
    }
}
