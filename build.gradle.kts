/* Shares Maven coordinates and publication repositories across KSE modules. */

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

// Only the explicitly approved CLI opt-in may move these two JVM output directories.
val externalJvmBuild = gradle.startParameter.projectProperties["kse.externalJvmBuild"]
require(externalJvmBuild == null || externalJvmBuild == "true" || externalJvmBuild == "false") {
    "kse.externalJvmBuild must be true or false; custom output paths are not supported"
}
if (externalJvmBuild == "true") {
    require(rootDir.canonicalFile == file("/Users/nickji/Documents/Program/Project/KernelSymbolExtractor").canonicalFile) {
        "kse.externalJvmBuild is only supported in the canonical KernelSymbolExtractor checkout"
    }
    layout.buildDirectory.set(file("/Users/nickji/.codex/builds/KernelSymbolExtractor/root"))
    project(":engine").layout.buildDirectory.set(file("/Users/nickji/.codex/builds/KernelSymbolExtractor/engine"))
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
                url = rootProject.layout.projectDirectory.dir("build/consumer-repository").asFile.toURI()
            }
            repositories.maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/nickji2019/KernelSymbolExtractor")
                credentials(PasswordCredentials::class)
            }
        }
    }
}
