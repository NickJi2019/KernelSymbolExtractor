/* Shares Maven coordinates and publication repositories across KSE modules. */

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

allprojects {
    group = providers.gradleProperty("GROUP").get()
    version = providers.gradleProperty("VERSION_NAME").get()
}

subprojects {
    pluginManager.withPlugin("maven-publish") {
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "Consumer"
                url = rootProject.layout.buildDirectory.dir("consumer-repository").get().asFile.toURI()
            }
            repositories.maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor")
                credentials(PasswordCredentials::class)
            }
        }
    }
}
