package io.github.nickji2019.kernelsymbolextractor.internal.identity

import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

final class BuildIdentityProviderTest {
    @Test
    fun `embedded build metadata is the only production identity source`() {
        val identity = BuildIdentityProvider.current()
        assertEquals("io.github.nickji2019:kernel-symbol-extractor", identity.rootCoordinate())
        assertEquals("0.1.0-SNAPSHOT", identity.version())
        assertEquals(DistributionKind.LOCAL, identity.distributionKind())
        assertTrue(identity.sourceTreeState() in SourceTreeState.values())
        identity.sourceCommit()?.let { commit -> assertTrue(commit.length == 40 || commit.length == 64) }
        assertFalse(identity.rootCoordinate().isBlank())
    }
}
