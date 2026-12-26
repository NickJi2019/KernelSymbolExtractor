/*
 * Loads build metadata into the producer identity attached to extraction reports.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.identity

import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState
import java.nio.charset.StandardCharsets

/** Provides the build identity associated with a loaded engine artifact. */
internal object BuildIdentityProvider {
    private const val RESOURCE =
        "META-INF/kernel-symbol-extractor/kernel-symbol-extractor/build-identity.json"

    /** Reads and validates the current build identity using the supplied class loader. */
    fun current(
        classLoader: ClassLoader = BuildIdentityProvider::class.java.classLoader
    ): ExtractorBuildIdentity {
        val bytes =
            classLoader.getResourceAsStream(RESOURCE)?.use { it.readBytes() }
                ?: error("Embedded engine build identity is missing")
        val text = bytes.toString(StandardCharsets.UTF_8)
        val groupId = requiredString(text, "groupId")
        val artifactId = requiredString(text, "rootArtifactId")
        val version = requiredString(text, "version")
        val distribution = DistributionKind.valueOf(requiredString(text, "distributionKind"))
        val treeState = SourceTreeState.valueOf(requiredString(text, "sourceTreeState"))
        val sourceCommit = nullableString(text, "sourceCommit")
        return ExtractorBuildIdentity(
            distribution,
            "$groupId:$artifactId",
            version,
            sourceCommit,
            treeState,
        )
    }

    /** Reads a required JSON string field and fails when it is missing or malformed. */
    private fun requiredString(text: String, key: String): String =
        Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
            .find(text)
            ?.groupValues
            ?.get(1) ?: error("Embedded engine build identity has no $key")

    /** Reads an optional JSON string field, returning null when absent. */
    private fun nullableString(text: String, key: String): String? {
        val value =
            Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*(null|\\\"([^\\\"]+)\\\")").find(text)
                ?: error("Embedded engine build identity has no $key")
        return if (value.groupValues[1] == "null") null else value.groupValues[2]
    }
}
