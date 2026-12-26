plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

allprojects {
    group = providers.gradleProperty("GROUP").get()
    version = providers.gradleProperty("VERSION_NAME").get()
}

apply(from = "code-consumer-verification.gradle.kts")
apply(from = "android-consumer-runtime.gradle.kts")

subprojects {
    pluginManager.withPlugin("maven-publish") {
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor")
                credentials(PasswordCredentials::class)
            }
        }
    }
}
