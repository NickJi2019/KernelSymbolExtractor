/* Selects the signing backend and applies the release signing policy to Maven publications. */

import org.gradle.api.publish.PublishingExtension
import org.gradle.plugins.signing.SigningExtension

val signingBackend = providers.gradleProperty("kse.signingBackend").orElse("inMemory").get()
require(signingBackend in setOf("inMemory", "gpg")) { "kse.signingBackend must be inMemory or gpg" }
val releaseSigning = providers.gradleProperty("releaseSigning").orNull
require(releaseSigning == null || releaseSigning in setOf("true", "false")) { "releaseSigning must be true or false" }
extensions.configure<SigningExtension> {
    if (signingBackend == "gpg") {
        useGpgCmd()
    } else {
        useInMemoryPgpKeys(
            providers.gradleProperty("signingKey").orNull,
            providers.gradleProperty("signingPassword").orNull ?: "",
        )
    }
    setRequired(releaseSigning == "true")
    sign(extensions.getByType<PublishingExtension>().publications)
}
