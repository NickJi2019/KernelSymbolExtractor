package io.github.nickji2019.kernelsymbolextractor.internal.identity

import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class BuildIdentityProviderTest {
    private companion object {
        const val MAIN_IDENTITY =
            "META-INF/kernel-symbol-extractor/kernel-symbol-extractor/build-identity.json"
        const val OLD_ENGINE_IDENTITY =
            "META-INF/kernel-symbol-extractor/kernel-symbol-extractor-engine/build-identity.json"
    }

    @Test
    fun `embedded build metadata is the only production identity source`() {
        val identity = BuildIdentityProvider.current()
        assertEquals("io.github.nickji2019:kernel-symbol-extractor", identity.rootCoordinate())
        assertEquals(System.getProperty("kse.test.version"), identity.version())
        assertEquals(DistributionKind.LOCAL, identity.distributionKind())
        assertTrue(identity.sourceTreeState() in SourceTreeState.values())
        identity.sourceCommit()?.let { commit -> assertTrue(commit.length == 40 || commit.length == 64) }
        assertFalse(identity.rootCoordinate().isBlank())
    }

    @Test
    fun `main artifact identity is read from its exact embedded resource path`() {
        val identity = BuildIdentityProvider.current(resourceClassLoader(MAIN_IDENTITY, identityJson()))

        assertEquals("io.github.nickji2019:kernel-symbol-extractor", identity.rootCoordinate())
        assertEquals("0.1.0-test", identity.version())
    }

    @Test
    fun `retired engine identity path alone is rejected`() {
        val error = assertThrows(IllegalStateException::class.java) {
            BuildIdentityProvider.current(resourceClassLoader(OLD_ENGINE_IDENTITY, identityJson()))
        }

        assertEquals("Embedded engine build identity is missing", error.message)
    }

    @Test
    fun `identity with a missing required coordinate is rejected`() {
        val error = assertThrows(IllegalStateException::class.java) {
            BuildIdentityProvider.current(resourceClassLoader(MAIN_IDENTITY, """{"version":"0.1.0-test"}"""))
        }

        assertEquals("Embedded engine build identity has no groupId", error.message)
    }

    private fun resourceClassLoader(path: String, contents: String): ClassLoader =
        object : ClassLoader(null) {
            override fun getResourceAsStream(name: String) =
                if (name == path) ByteArrayInputStream(contents.toByteArray(StandardCharsets.UTF_8)) else null
        }

    private fun identityJson() =
        """{"groupId":"io.github.nickji2019","rootArtifactId":"kernel-symbol-extractor","version":"0.1.0-test","distributionKind":"LOCAL","sourceTreeState":"DIRTY","sourceCommit":null}"""
}
